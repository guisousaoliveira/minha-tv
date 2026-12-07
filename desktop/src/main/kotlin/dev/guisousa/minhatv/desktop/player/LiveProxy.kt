package dev.guisousa.minhatv.desktop.player

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.guisousa.minhatv.data.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Ao vivo em HLS: o servidor redireciona o link do canal (.m3u8) para um endereço com senha
 * temporária e cada atualização na origem pode levar 2–5 segundos.
 *
 * Se o VLC esperar esses 3 segundos toda vez que atualiza a lista, o relógio interno dele atrasa
 * em relação aos pedaços do canal até travar ou achar que a transmissão terminou (~60s).
 *
 * Aqui o proxy mantém a lista de cada canal ativo atualizada em segundo plano (reaproveitando o
 * servidor final quando válido e voltando ao link original quando o token expira) e responde ao
 * VLC na hora (< 1 ms).
 *
 * Os pedaços (.ts) também passam por aqui: o link de cada pedaço tem senha temporária e o servidor às vezes
 * corta a conexão no meio do download; quando o VLC tenta de novo, o link já expirou (404), ele perde o pedaço
 * e ~10s depois acha que a transmissão terminou (reabre e a imagem congela). O proxy baixa cada pedaço novo
 * assim que ele aparece na lista e, se falhar, tenta de novo com o link mais recente da lista.
 */
object LiveProxy {
    private class ListaCache(val alvoOriginal: String) {
        @Volatile var bytes: ByteArray? = null
        @Volatile var contentType: String = "application/vnd.apple.mpegurl"
        @Volatile var ultimaUrl: String = alvoOriginal
        @Volatile var ultimaAtualizacao: Long = 0L
        @Volatile var ultimoAcesso: Long = System.currentTimeMillis()
        @Volatile var ultimoCodigoErro: Int = 502
        @Volatile var intervaloMs: Long = 3_500L
        @Volatile var ultimoSeq: String? = null
        @Volatile var seqRepetido: Int = 0
        @Volatile var encerrada: Boolean = false
        @Volatile var tarefa: ScheduledFuture<*>? = null
        /** nome curto desta lista nos endereços dos pedaços */
        val lid = Integer.toHexString(alvoOriginal.hashCode())
        val atualizando = AtomicBoolean(false)
        val primeiraVez = CountDownLatch(1)

        fun cancelar() {
            encerrada = true
            tarefa?.cancel(false)
            tarefa = null
            primeiraVez.countDown()
        }
    }

    /** Um pedaço do vídeo: o link muda a cada atualização da lista (senha nova), o conteúdo não. */
    private class Segmento(@Volatile var url: String) {
        @Volatile var download: CompletableFuture<ByteArray?>? = null
        @Volatile var entregueEm: Long = 0L
    }

    private class Canal(val id: Int, val url: String, val ua: String, val referrer: String?) {
        val listas = ConcurrentHashMap<String, ListaCache>()
        /** chave "<lista>:<número do pedaço>" */
        val segmentos = ConcurrentHashMap<String, Segmento>()
        @Volatile var ativo = true
        fun encerrar() {
            ativo = false
            listas.values.forEach { it.cancelar() }
            listas.clear()
            segmentos.clear()
        }
    }

    private val canais = ConcurrentHashMap<Int, Canal>()
    private val proximo = AtomicInteger(1)

    /** Tempo máximo sem o VLC pedir atualização antes de pausar o refresh em segundo plano. */
    private const val INATIVIDADE_MS = 28_000L

    /** Tempo máximo que servimos uma lista em cache se a origem falhar temporariamente. */
    private const val VALIDADE_CACHE_MS = 30_000L

    private val http = OkHttpClient.Builder()
        .dns(dev.guisousa.minhatv.core.DohDns)
        .followRedirects(true).followSslRedirects(true)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Pedaços são maiores (FHD ~5 MB): mais tempo de leitura. */
    private val httpSeg = http.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()

    private val baixador = Executors.newCachedThreadPool { r ->
        Thread(r, "live-proxy-seg").apply { isDaemon = true }
    }

    private val agendador = Executors.newScheduledThreadPool(4) { r ->
        Thread(r, "live-proxy-refresh").apply { isDaemon = true }
    }

    private val server: HttpServer? by lazy {
        runCatching {
            HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 32).apply {
                executor = Executors.newCachedThreadPool { r -> Thread(r, "live-proxy").apply { isDaemon = true } }
                createContext("/c/") { ex ->
                    runCatching { atender(ex) }.onFailure {
                        Log.w("proxy ao vivo", it)
                        runCatching { ex.sendResponseHeaders(502, -1); ex.close() }
                    }
                }
                start()
                Log.i("proxy do ao vivo em 127.0.0.1:${address.port}")
            }
        }.onFailure { Log.w("não consegui abrir o proxy do ao vivo", it) }.getOrNull()
    }

    /** Endereço local para o VLC tocar este canal HLS (ou o próprio link, se o proxy não abriu). */
    fun endereco(url: String, ua: String, referrer: String?): String {
        val s = server ?: return url
        val id = proximo.getAndIncrement()
        val canal = Canal(id, url, ua, referrer)
        canais[id] = canal
        // guarda só os últimos canais abertos e encerra os antigos
        canais.keys.filter { it < id - 20 }.forEach { antigo ->
            canais.remove(antigo)?.encerrar()
        }
        // já começa a buscar a 1ª lista em paralelo enquanto o VLC abre a conexão
        val prefixo = "/c/$id"
        val cache = canal.listas.computeIfAbsent("root") { ListaCache(url) }
        dispararAtualizacao(canal, cache, prefixo, s.address.port, agendarProximo = true)
        return "http://127.0.0.1:${s.address.port}$prefixo/lista.m3u8"
    }

    /** Para a atualização em segundo plano de um canal que não está mais tocando. */
    fun fechar(localUrl: String?) {
        val u = localUrl ?: return
        val m = Regex("/c/([0-9]+)/").find(u) ?: return
        val id = m.groupValues[1].toIntOrNull() ?: return
        canais.remove(id)?.encerrar()
    }

    private fun atender(ex: HttpExchange) {
        // /c/<id>/lista.m3u8  ou  /c/<id>/sub.m3u8?u=<link>  ou  /c/<id>/seg/<lista>/<n>.ts
        val partes = ex.requestURI.path.trim('/').split('/')
        val id = partes.getOrNull(1)?.toIntOrNull()
        val canal = id?.let { canais[it] }
        if (canal == null) { ex.sendResponseHeaders(404, -1); ex.close(); return }
        if (partes.getOrNull(2) == "seg") { entregarSegmento(ex, canal, partes); return }

        val ehSub = partes.getOrNull(2) == "sub.m3u8"
        val alvo = if (ehSub) {
            ex.requestURI.rawQuery?.split('&')?.firstOrNull { it.startsWith("u=") }
                ?.let { URLDecoder.decode(it.substring(2), "UTF-8") }
        } else canal.url
        if (alvo == null) { ex.sendResponseHeaders(400, -1); ex.close(); return }

        val chave = if (ehSub) "sub:$alvo" else "root"
        val prefixo = "/c/${canal.id}"
        val porta = server?.address?.port ?: 0
        val cache = canal.listas.computeIfAbsent(chave) { ListaCache(alvo) }
        cache.ultimoAcesso = System.currentTimeMillis()

        // primeira chamada: espera o prefetch em andamento (ou dispara agora)
        if (cache.bytes == null) {
            dispararAtualizacao(canal, cache, prefixo, porta, agendarProximo = true)
            cache.primeiraVez.await(16, TimeUnit.SECONDS)
        } else if (cache.tarefa == null || cache.tarefa?.isDone == true) {
            // canal voltou a ser pedido depois de pausa: retoma o ciclo em segundo plano
            reagendar(canal, cache, prefixo, porta, 0L)
        }

        val agora = System.currentTimeMillis()
        val saida = cache.bytes
        if (saida != null && agora - cache.ultimaAtualizacao <= VALIDADE_CACHE_MS) {
            ex.responseHeaders.add("Content-Type", cache.contentType)
            ex.responseHeaders.add("Cache-Control", "no-cache")
            ex.sendResponseHeaders(200, saida.size.toLong())
            ex.responseBody.use { it.write(saida) }
        } else {
            ex.sendResponseHeaders(cache.ultimoCodigoErro, -1)
            ex.close()
        }
    }

    private fun dispararAtualizacao(canal: Canal, cache: ListaCache, prefixo: String, porta: Int, agendarProximo: Boolean) {
        if (cache.encerrada) return
        if (!cache.atualizando.compareAndSet(false, true)) return
        agendador.execute {
            try {
                buscarUmaVez(canal, cache, prefixo, porta)
            } finally {
                cache.primeiraVez.countDown()
                cache.atualizando.set(false)
                if (agendarProximo && !cache.encerrada) {
                    val ocioso = System.currentTimeMillis() - cache.ultimoAcesso
                    if (ocioso < INATIVIDADE_MS && canais[canal.id] === canal) {
                        reagendar(canal, cache, prefixo, porta, cache.intervaloMs)
                    } else {
                        cache.tarefa = null
                    }
                }
            }
        }
    }

    private fun reagendar(canal: Canal, cache: ListaCache, prefixo: String, porta: Int, atrasoMs: Long) {
        if (cache.encerrada || canais[canal.id] !== canal) return
        cache.tarefa?.cancel(false)
        cache.tarefa = agendador.schedule(
            { dispararAtualizacao(canal, cache, prefixo, porta, agendarProximo = true) },
            atrasoMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun buscarUmaVez(canal: Canal, cache: ListaCache, prefixo: String, porta: Int) {
        fun pedir(u: String) = Request.Builder().url(u)
            .header("User-Agent", canal.ua).header("Accept", "*/*")
            .apply { canal.referrer?.let { header("Referer", it) } }
            .build()

        fun executar(u: String) = runCatching { http.newCall(pedir(u)).execute() }.getOrNull()

        // tenta primeiro a URL final resolvida (evita o atraso do redirecionamento); se expirar ou falhar, volta ao link original
        val primeiraUrl = cache.ultimaUrl
        var resp = executar(primeiraUrl)
        val precisaRenovar = resp == null || (!resp.isSuccessful && resp.code in setOf(401, 403, 404, 410))
        if (precisaRenovar && primeiraUrl != canal.url) {
            resp?.close()
            resp = executar(canal.url)
        }
        if (resp == null) {
            cache.ultimoCodigoErro = 502
            return
        }
        resp.use { r ->
            val corpo = r.body?.bytes() ?: ByteArray(0)
            if (!r.isSuccessful) {
                Log.w("proxy ao vivo: HTTP ${r.code} em ${r.request.url}")
                cache.ultimoCodigoErro = r.code
                return
            }
            val texto = String(corpo, Charsets.UTF_8)
            val ehM3u = texto.trimStart().startsWith("#EXTM3U")
            val lid = cache.lid
            val novos = ArrayList<Pair<Long, Segmento>>()
            val numeros = ArrayList<Long>()
            val saida = if (ehM3u) {
                reescrever(texto, r.request.url.toString(), prefixo, porta, lid) { n, link ->
                    numeros.add(n)
                    val existente = canal.segmentos["$lid:$n"]
                    if (existente != null) existente.url = link
                    else Segmento(link).also { canal.segmentos["$lid:$n"] = it; novos.add(n to it) }
                }.toByteArray(Charsets.UTF_8)
            } else corpo
            if (numeros.isNotEmpty()) {
                // já baixa os pedaços novos enquanto a senha deles vale; na 1ª lista, só os últimos (o VLC começa ~30s atrás)
                val primeiraLista = cache.bytes == null
                novos.filter { !primeiraLista || it.first >= numeros.max() - 3 }.forEach { baixarSegmento(canal, it.second) }
                limparSegmentos(canal, lid, numeros.min())
            }
            cache.bytes = saida
            cache.contentType = r.header("Content-Type") ?: "application/vnd.apple.mpegurl"
            val seq = mediaSeqRegex.find(texto)?.groupValues?.get(1)
            if (seq != null && seq == cache.ultimoSeq) {
                cache.seqRepetido++
            } else {
                cache.ultimoSeq = seq
                cache.seqRepetido = 0
            }
            // se a sequência travou várias vezes seguidas no servidor final, volta ao link original na próxima
            cache.ultimaUrl = if (cache.seqRepetido >= 4) canal.url else r.request.url.toString()
            cache.ultimaAtualizacao = System.currentTimeMillis()
            // ajusta a frequência conforme a duração dos pedaços (ex: 10s -> atualiza a cada 3,5s; 4s -> a cada 2s)
            val target = targetDurationRegex.find(texto)?.groupValues?.get(1)?.toLongOrNull()
            if (target != null && target > 0) {
                cache.intervaloMs = (target * 350L).coerceIn(1_500L, 4_000L)
            }
            // master playlist não muda: não precisa ficar atualizando em segundo plano
            if (ehM3u && texto.contains("#EXT-X-STREAM-INF") && !texto.contains("#EXTINF")) {
                cache.intervaloMs = 20_000L
            }
        }
    }

    private val targetDurationRegex = Regex("#EXT-X-TARGETDURATION:([0-9]+)")
    private val mediaSeqRegex = Regex("#EXT-X-MEDIA-SEQUENCE:([0-9]+)")
    private val uriAttr = Regex("""URI="([^"]+)"""")

    /**
     * Deixa todo endereço da lista completo; sub-listas (.m3u8) também passam pelo proxy.
     * Com [registrar], os pedaços também viram endereços locais (`/seg/<lid>/<n>.ts`) e o link real de cada
     * número de pedaço é avisado para o proxy baixar. Listas com BYTERANGE (vários pedaços no mesmo arquivo)
     * continuam com os links diretos.
     */
    internal fun reescrever(
        lista: String, base: String, prefixo: String, porta: Int = server?.address?.port ?: 0,
        lid: String? = null, registrar: ((Long, String) -> Unit)? = null,
    ): String {
        val baseUrl = base.toHttpUrlOrNull() ?: return lista
        val proxiarPedacos = registrar != null && lid != null && lista.contains("#EXTINF") && !lista.contains("#EXT-X-BYTERANGE")
        var numero = mediaSeqRegex.find(lista)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        fun absoluto(u: String) = baseUrl.resolve(u.trim())?.toString() ?: u
        fun ehLista(abs: String): Boolean {
            val caminho = abs.toHttpUrlOrNull()?.encodedPath ?: abs
            return caminho.endsWith(".m3u8") || caminho.endsWith(".m3u")
        }
        fun mapear(u: String): String {
            val abs = absoluto(u)
            return if (ehLista(abs)) "http://127.0.0.1:$porta$prefixo/sub.m3u8?u=" + URLEncoder.encode(abs, "UTF-8") else abs
        }
        return lista.lineSequence().joinToString("\n") { linha ->
            val l = linha.trim()
            when {
                l.isEmpty() -> linha
                l.startsWith("#") -> uriAttr.replace(linha) { m -> "URI=\"" + mapear(m.groupValues[1]) + "\"" }
                proxiarPedacos && !ehLista(absoluto(l)) -> {
                    val abs = absoluto(l)
                    val n = numero++
                    registrar!!(n, abs)
                    val ext = abs.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.substringAfterLast('.', "")
                        ?.takeIf { it.length in 1..4 } ?: "ts"
                    "http://127.0.0.1:$porta$prefixo/seg/$lid/$n.$ext"
                }
                else -> mapear(l)
            }
        }
    }

    private fun baixarSegmento(canal: Canal, seg: Segmento): CompletableFuture<ByteArray?> = synchronized(seg) {
        seg.download?.takeIf { !it.isDone || it.getNow(null) != null }?.let { return it }
        CompletableFuture.supplyAsync({ baixarComRepeticao(canal, seg) }, baixador).also { seg.download = it }
    }

    /**
     * Baixa o pedaço inteiro. Se a conexão cair ou o link expirar (401/403/404/410), espera a lista
     * ser atualizada em segundo plano (senha nova) e tenta de novo com o link mais recente.
     */
    private fun baixarComRepeticao(canal: Canal, seg: Segmento): ByteArray? {
        repeat(6) { tentativa ->
            if (!canal.ativo) return null
            val link = seg.url
            val req = Request.Builder().url(link)
                .header("User-Agent", canal.ua).header("Accept", "*/*")
                .apply { canal.referrer?.let { header("Referer", it) } }
                .build()
            val erro = runCatching {
                httpSeg.newCall(req).execute().use { r ->
                    if (r.isSuccessful) return r.body?.bytes()?.takeIf { it.isNotEmpty() } ?: return@use "vazio"
                    "HTTP ${r.code}"
                }
            }.getOrElse { it.javaClass.simpleName }
            Log.w("proxy ao vivo: pedaço falhou ($erro), tentativa ${tentativa + 1}")
            Thread.sleep(if (tentativa == 0) 300L else 1_500L)
        }
        return null
    }

    private fun entregarSegmento(ex: HttpExchange, canal: Canal, partes: List<String>) {
        val lid = partes.getOrNull(3)
        val n = partes.getOrNull(4)?.substringBefore('.')?.toLongOrNull()
        val seg = if (lid != null && n != null) canal.segmentos["$lid:$n"] else null
        if (seg == null) { ex.sendResponseHeaders(404, -1); ex.close(); return }
        val bytes = runCatching { baixarSegmento(canal, seg).get(40, TimeUnit.SECONDS) }.getOrNull()
        if (bytes == null) { ex.sendResponseHeaders(502, -1); ex.close(); return }
        seg.entregueEm = System.currentTimeMillis()
        // o VLC pode retomar do meio (Range: bytes=N-)
        val inicio = ex.requestHeaders.getFirst("Range")?.let { Regex("bytes=([0-9]+)-").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            ?.takeIf { it in 1 until bytes.size } ?: 0
        ex.responseHeaders.add("Content-Type", "video/mp2t")
        ex.responseHeaders.add("Accept-Ranges", "bytes")
        if (inicio > 0) ex.responseHeaders.add("Content-Range", "bytes $inicio-${bytes.size - 1}/${bytes.size}")
        if (ex.requestMethod.equals("HEAD", true)) {
            ex.sendResponseHeaders(if (inicio > 0) 206 else 200, -1); ex.close(); return
        }
        ex.sendResponseHeaders(if (inicio > 0) 206 else 200, (bytes.size - inicio).toLong())
        runCatching { ex.responseBody.use { it.write(bytes, inicio, bytes.size - inicio) } }
    }

    /** Esquece pedaços que saíram da lista e libera a memória dos já entregues há mais de 20s. */
    private fun limparSegmentos(canal: Canal, lid: String, menorNaLista: Long) {
        val agora = System.currentTimeMillis()
        canal.segmentos.entries.removeIf { (k, s) ->
            val (l, n) = k.split(':').let { it[0] to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
            if (l == lid && s.entregueEm > 0 && agora - s.entregueEm > 20_000) s.download = null
            l == lid && n < menorNaLista - 2
        }
    }
}
