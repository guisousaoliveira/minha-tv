package dev.guisousa.badwolf.mobile.data

import dev.guisousa.minhatv.core.FontesWeb
import dev.guisousa.minhatv.core.NuvemCore
import dev.guisousa.minhatv.core.SourceHealthCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sincroniza com a conta W4LLE (o mesmo Supabase do site): onde parou, Minha lista e "já assisti".
 * Assistiu na TV, abre no celular (ou no site) e está no mesmo ponto.
 *
 * Usa as mesmas tabelas e o mesmo formato do site W4LLE, que identifica tudo pelo código do TMDB:
 * - watch_progress: media_id (TMDB), media_type ("movie" | "tv"), season/episode, playback_time e duration
 *   em segundos, percentage, updated_at;
 * - user_lists: list_type "watchlist" (Minha lista) ou "watched" (já assisti; episódio com season/episode).
 * Título sem código do TMDB fica só no aparelho (o site espera um número em media_id).
 *
 * Regras: o mais recente vence (updated_at da nuvem x hora em que o aparelho guardou); o que muda no aparelho
 * sobe na hora (Minha lista, visto) ou a cada poucos segundos (onde parou). Sem conta, nada disso roda.
 *
 * O mesmo arquivo vai no app da TV e no do celular; cada um liga o seu armazenamento em [Local].
 */
object Nuvem {

    /** O que o app guarda no aparelho (Repository da TV, LocalStore do celular). */
    interface Local {
        /** Catálogo e mapa do TMDB carregados (antes disso nada é sincronizado, para não perder a 1ª junção). */
        fun pronto(): Boolean
        /** Código do TMDB a partir do nosso id (filme / série), e o contrário. */
        fun tmdbDoFilme(id: Long): Long?
        fun tmdbDaSerie(id: Long): Long?
        fun filmeDoTmdb(tmdb: Long): Long?
        fun serieDoTmdb(tmdb: Long): Long?
        /** Nome e capa (endereço completo) para o site mostrar. */
        fun tituloECapa(url: String): Pair<String, String?>?
        /** Título que não está no catálogo: a chave com que o app o guarda, ou null se este app não o mostra. */
        fun foraDoCatalogo(titulo: FontesWeb.Titulo, nome: String?, capa: String?): String? = null
        /** Onde parou: posição e duração em ms, e quando foi guardado (ms). null = não começou. */
        fun onde(url: String): Triple<Long, Long, Long>?
        /** Aplica o que veio da nuvem (sem mandar de volta). */
        fun aplicarOnde(url: String, posicaoMs: Long, duracaoMs: Long, emMs: Long)
        /** Foi tirado do "Continuar assistindo" em outro lugar: sai daqui também (sem mandar de volta). */
        fun removerOnde(url: String)
        fun visto(url: String): Boolean
        fun favoritos(): Set<String>
        fun aplicarFavorito(url: String, ligado: Boolean)
        fun aplicarVisto(url: String)
        /** Filmes/episódios do "Continuar assistindo" (para subir no 1º login). */
        fun recentesVod(): List<String>
        /** O que veio da nuvem entra no "Continuar assistindo" (o mais recente primeiro). */
        fun aplicarRecentes(urls: List<String>)
        /** Guarda pequenas informações da sincronização (o que já está na nuvem). */
        fun ler(chave: String): String?
        fun gravar(chave: String, valor: String?)
    }

    private const val F = "v2:f:"
    private const val E = "v2:e:"
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var local: Local? = null

    private val _ultima = MutableStateFlow(0L)
    /** Última sincronização completa (ms; 0 = nunca). */
    val ultima: StateFlow<Long> = _ultima
    private val _sincronizando = MutableStateFlow(false)
    val sincronizando: StateFlow<Boolean> = _sincronizando

    fun ligar(l: Local) {
        local = l
        SourceHealth.aoLembrar(::fonteMudou)
        _ultima.value = l.ler("nuvem_ultima")?.toLongOrNull() ?: 0L
    }

    // ---------- url <-> TMDB ----------

    /** O que a url é na nuvem: (media_id, media_type, season, episode). */
    private data class Item(val tmdb: Long, val tipo: String, val temporada: Int?, val episodio: Int?)

    private fun itemDe(l: Local, url: String): Item? = when {
        url.startsWith(F) -> url.removePrefix(F).toLongOrNull()?.let { l.tmdbDoFilme(it) }?.let { Item(it, "movie", null, null) }
        url.startsWith(E) -> {
            val p = url.removePrefix(E).split(':')
            val tmdb = p.getOrNull(0)?.toLongOrNull()?.let { l.tmdbDaSerie(it) }
            when {
                tmdb == null -> null
                p.size >= 3 -> Item(tmdb, "tv", p[1].toIntOrNull(), p[2].toIntOrNull())
                else -> Item(tmdb, "tv", null, null) // a série inteira (Minha lista)
            }
        }
        else -> FontesWeb.tituloDe(url)?.let { Item(it.tmdb, if (it.serie) "tv" else "movie", it.temporada, it.episodio) }
    }

    private fun urlDe(l: Local, tmdb: Long, tipo: String, temporada: Int?, episodio: Int?): String? = when (tipo) {
        "movie" -> l.filmeDoTmdb(tmdb)?.let { "$F$it" }
        "tv" -> l.serieDoTmdb(tmdb)?.let { sid -> if (temporada != null && episodio != null) "$E$sid:$temporada:$episodio" else "$E$sid" }
        else -> null
    }

    /** Como [urlDe], e o que não está no catálogo vira título das fontes da web, nos apps que tocam por elas. */
    private fun urlOuWeb(l: Local, o: JsonObject, tmdb: Long, tipo: String): String? {
        val temporada = o.int("season"); val episodio = o.int("episode")
        urlDe(l, tmdb, tipo, temporada, episodio)?.let { return it }
        val titulo = when {
            tipo == "movie" -> FontesWeb.Titulo(tmdb)
            tipo == "tv" && temporada != null && episodio != null -> FontesWeb.Titulo(tmdb, temporada, episodio)
            else -> return null
        }
        return l.foraDoCatalogo(titulo, o.str("title"), o.str("poster_path"))
    }

    /** "https://image.tmdb.org/t/p/w342/abc.jpg" -> "/abc.jpg" (o site monta o endereço sozinho). */
    private fun capaTmdb(url: String?): String? = url?.let { Regex("""image\.tmdb\.org/t/p/[^/]+(/[^/?]+)""").find(it)?.groupValues?.get(1) }

    // ---------- HTTP (Supabase REST) ----------

    private suspend fun cabecalhos(): Pair<String, String>? {
        val token = Conta.accessToken() ?: return null
        val uid = Conta.usuario.value?.id ?: return null
        return token to uid
    }

    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun pedir(token: String, metodo: String, caminho: String, corpo: String? = null, prefer: String = "return=minimal"): String? {
        val b = Request.Builder().url(Conta.SUPABASE_URL + "/rest/v1/" + caminho)
            .header("apikey", Conta.ANON_KEY).header("Authorization", "Bearer $token")
            .header("Prefer", prefer)
        val body = corpo?.toRequestBody("application/json".toMediaType())
        when (metodo) {
            "GET" -> b.get()
            "POST" -> b.post(body!!)
            "PATCH" -> b.patch(body!!)
            "DELETE" -> b.delete()
        }
        Conta.http.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("Supabase $metodo ${caminho.substringBefore('?')}: HTTP ${r.code}")
            return r.body?.string()
        }
    }

    private fun filtroItem(uid: String, it: Item) = buildString {
        append("user_id=eq.").append(q(uid)).append("&media_id=eq.").append(it.tmdb)
        if (it.temporada != null && it.episodio != null) append("&season=eq.").append(it.temporada).append("&episode=eq.").append(it.episodio)
        else append("&season=is.null&episode=is.null")
    }

    // um formatador por chamada: ThreadLocal.withInitial só existe no Android 8+ e derrubava o app nos mais antigos
    private fun agoraIso(ms: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    /** "2026-11-23T02:56:35.123456+00:00" -> ms. */
    internal fun msDe(s: String?): Long {
        if (s.isNullOrBlank()) return 0
        return runCatching {
            val t = s.replace(' ', 'T')
            val base = t.substring(0, 19)
            val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            var ms = f.parse(base)!!.time
            val frac = Regex("""\.(\d+)""").find(t.substring(19))?.groupValues?.get(1)
            if (frac != null) ms += frac.take(3).padEnd(3, '0').toLong()
            val fuso = Regex("""([+-])(\d{2}):?(\d{2})$""").find(t)
            if (fuso != null) {
                val min = fuso.groupValues[2].toInt() * 60 + fuso.groupValues[3].toInt()
                ms -= (if (fuso.groupValues[1] == "+") 1 else -1) * min * 60_000L
            }
            ms
        }.getOrDefault(0)
    }

    // ---------- Baixar e aplicar ----------

    /**
     * Baixa tudo da conta e aplica no aparelho; sobe o que só está aqui (1º login, ou mudou sem internet).
     * [forcar] ignora o intervalo mínimo de 1 min entre sincronizações.
     */
    fun sincronizar(forcar: Boolean = false) {
        val l = local ?: return
        if (!Conta.conectado || !l.pronto()) return
        if (!forcar && System.currentTimeMillis() - _ultima.value < 60_000) return
        scope.launch {
            lock.withLock {
                _sincronizando.value = true
                try {
                    // sem token (sem internet ou a conta saiu) nada foi conferido: marcar como feito fazia o que andou aqui não subir mais
                    if (!baixar(l)) return@withLock
                    val agora = System.currentTimeMillis()
                    l.gravar("nuvem_ultima", agora.toString())
                    _ultima.value = agora
                } catch (e: Exception) {
                    log("sincronização falhou: ${e.message}")
                } finally {
                    _sincronizando.value = false
                }
            }
        }
    }

    /** false = não deu para falar com a conta. */
    private suspend fun baixar(l: Local): Boolean {
        val (token, uid) = cabecalhos() ?: return false
        val dono = l.ler("nuvem_uid")
        val primeira = dono != uid // conta nova neste aparelho: junta o que já estava aqui
        if (primeira && dono != null) apagarNotas(l) // trocou de conta: as anotações da outra não valem para esta
        // antes de baixar: o que foi tirado aqui sem internet ainda está na nuvem e voltaria para a lista
        apagarRemovidos(token, uid, l)

        val limpoEm = l.ler("nuvem_limpo")?.toLongOrNull() ?: 0L

        // onde parou
        val prog = pedir(token, "GET", "watch_progress?select=media_id,media_type,season,episode,playback_time,duration,percentage,title,poster_path,updated_at&user_id=eq.${q(uid)}&order=updated_at.desc&limit=1000")
        val naNuvem = HashMap<String, Long>() // url -> quando mudou na nuvem
        val aplicados = ArrayList<String>() // em ordem: o mais recente primeiro
        val linhas = (json.parseToJsonElement(prog ?: "[]") as? JsonArray).orEmpty()
        // listas (Minha lista e já assisti). Antes das linhas: o que foi marcado como visto depois de parar não volta
        val listas = pedir(token, "GET", "user_lists?select=media_id,media_type,list_type,season,episode,created_at&user_id=eq.${q(uid)}&limit=5000")
        val linhasListas = (json.parseToJsonElement(listas ?: "[]") as? JsonArray).orEmpty().map { it.jsonObject }
        fun id(o: JsonObject) = "${o.str("media_type")}:${o.str("media_id")}:${o.int("season")}:${o.int("episode")}"
        val vistoLa = linhasListas.filter { it.str("list_type") == "watched" }.groupBy(::id) { msDe(it.str("created_at")) }.mapValues { it.value.max() }
        // os vistos entram antes de onde parou: o que foi reaberto depois de visto volta para a fileira (e "visto" zera a posição)
        linhasListas.filter { it.str("list_type") == "watched" && msDe(it.str("created_at")) > limpoEm }.forEach { o ->
            o.str("media_id")?.toLongOrNull()?.let { urlOuWeb(l, o, it, o.str("media_type") ?: "") }?.let { l.aplicarVisto(it) }
        }
        val titulos = HashSet<String>()
        linhas.forEach { el ->
            val o = el.jsonObject
            titulos += "${o.str("media_type")}:${o.str("media_id")}"
            val tmdb = o.str("media_id")?.toLongOrNull() ?: return@forEach
            val url = urlOuWeb(l, o, tmdb, o.str("media_type") ?: "") ?: return@forEach
            val em = msDe(o.str("updated_at"))
            if (em in 1..limpoEm) return@forEach // de antes de "limpar histórico" aqui: não volta
            naNuvem[url] = maxOf(em, naNuvem[url] ?: 0)
            val pos = ((o.num("playback_time") ?: 0.0) * 1000).toLong()
            val dur = ((o.num("duration") ?: 0.0) * 1000).toLong()
            val pct = o.num("percentage") ?: 0.0
            val aqui = l.onde(url)
            when (NuvemCore.linha(pos, dur, pct, em, vistoLa[id(o)], aqui?.third, l.visto(url))) {
                // já estava marcado aqui e foi reaberto: aplicarVisto não mexe em quem já é visto, então a posição sai à parte
                NuvemCore.Linha.VISTO -> { l.aplicarVisto(url); if (aqui != null) l.removerOnde(url) }
                NuvemCore.Linha.ONDE -> { l.aplicarOnde(url, pos, dur, em); aplicados += url }
                NuvemCore.Linha.COMECADO -> if (titulos.size <= NuvemCore.NO_SITE) { l.aplicarOnde(url, NuvemCore.SEM_MINUTO, 0, em); aplicados += url }
                NuvemCore.Linha.NADA -> Unit
            }
        }
        if (aplicados.isNotEmpty()) l.aplicarRecentes(aplicados)
        val favNuvem = HashSet<String>()
        linhasListas.forEach { o ->
            val tmdb = o.str("media_id")?.toLongOrNull() ?: return@forEach
            val tipo = o.str("media_type") ?: return@forEach
            when (o.str("list_type")) {
                "watchlist" -> urlDe(l, tmdb, tipo, null, null)?.let { favNuvem += it }
            }
        }
        // Minha lista: o que está na nuvem e não aqui entra; o que saiu da nuvem (e já tinha subido) sai daqui;
        // o que só está aqui (novo, sem internet ou 1º login) sobe
        val antes = l.ler("nuvem_favs")?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val aqui = l.favoritos().filter { it.startsWith(F) || (it.startsWith(E) && it.count { c -> c == ':' } == 2) }.toSet()
        for (u in favNuvem - aqui) l.aplicarFavorito(u, true)
        for (u in aqui - favNuvem) {
            if (!primeira && u in antes) l.aplicarFavorito(u, false) else subirFavorito(token, uid, l, u, true)
        }
        l.gravar("nuvem_favs", (favNuvem + aqui.filter { itemDe(l, it) != null }).joinToString("\n"))
        // "Continuar assistindo": sobe o que andou aqui sem internet (ou o que já estava aqui no 1º login) e tira o que
        // foi tirado no site ou em outro aparelho (estava na nuvem na última vez e agora não está mais)
        val conhecidos = lerConhecidos(l)
        val novos = HashMap(naNuvem)
        for (u in (l.recentesVod() + conhecidos.keys).distinct()) {
            val (pos, dur, em) = l.onde(u) ?: continue
            if (itemDe(l, u) == null) continue
            when (NuvemCore.continuar(em, naNuvem[u], conhecidos[u], primeira, _ultima.value, listaInteira = linhas.size < 1000)) {
                NuvemCore.Acao.SUBIR -> { subirOnde(token, uid, l, u, pos, dur, em); novos[u] = em }
                NuvemCore.Acao.TIRAR -> l.removerOnde(u)
                NuvemCore.Acao.DEIXAR -> Unit
            }
        }
        gravarConhecidos(l, novos)
        // a conta pode ainda não ter onde guardar as fontes: o resto da sincronização vale do mesmo jeito
        runCatching { sincronizarFontes(token, uid, limpoEm) }.onFailure { log("fontes só neste aparelho: ${it.message}") }
        if (primeira) l.gravar("nuvem_uid", uid)
        return true
    }

    /** O que já esteve na nuvem ("url|quando"): é o que permite saber que um título foi tirado lá. */
    private fun lerConhecidos(l: Local): Map<String, Long> = l.ler("nuvem_prog").orEmpty().split('\n')
        .mapNotNull { s -> s.substringAfterLast('|').toLongOrNull()?.let { s.substringBeforeLast('|') to it } }.toMap()

    private fun gravarConhecidos(l: Local, m: Map<String, Long>) =
        l.gravar("nuvem_prog", m.entries.joinToString("\n") { "${it.key}|${it.value}" })

    // ---------- Última fonte de cada título e canal ----------

    /** O que já está na conta (chave -> fonte): só sobe o que mudou, e não a cada vez que o vídeo toca. */
    private val fontesNaNuvem = ConcurrentHashMap<String, String>()
    private val fontesPendentes = ConcurrentHashMap<String, SourceHealthCore.Ultima>()
    private val envioMarcado = AtomicBoolean(false)

    /** "v2:" é fonte do catálogo; "web:" é player de outro site, com a mesma chave que o W4LLE TV usa. O resto é só daqui. */
    private fun vaiParaConta(chave: String) = chave.startsWith("v2:") || chave.startsWith("web:")

    private fun sincronizarFontes(token: String, uid: String, limpoEm: Long) {
        val r = pedir(token, "GET", "user_sources?select=chave,fonte,updated_at&user_id=eq.${q(uid)}&order=updated_at.desc&limit=1000")
        val la = HashMap<String, Long>()
        (json.parseToJsonElement(r ?: "[]") as? JsonArray)?.forEach { el ->
            val o = el.jsonObject
            val chave = o.str("chave")?.takeIf { vaiParaConta(it) && it.length <= 100 } ?: return@forEach
            val fonte = o.str("fonte")?.takeIf { it.length <= 100 } ?: return@forEach
            val em = msDe(o.str("updated_at"))
            if (em <= limpoEm && !chave.startsWith("v2:c:")) return@forEach
            la[chave] = em
            fontesNaNuvem[chave] = fonte
            val aqui = SourceHealth.ultima(chave)
            if (aqui == null || (aqui.valor != fonte && em > aqui.em)) SourceHealth.lembrar(chave, fonte, em, avisar = false)
        }
        subirFontes(token, uid, SourceHealth.ultimas().filter { u ->
            vaiParaConta(u.chave) && fontesNaNuvem[u.chave] != u.valor && u.em > (la[u.chave] ?: 0L)
        })
    }

    private fun subirFontes(token: String, uid: String, fontes: List<SourceHealthCore.Ultima>) {
        fontes.chunked(200).forEach { parte ->
            val corpo = JsonArray(parte.map { u ->
                buildJsonObject { put("user_id", uid); put("chave", u.chave); put("fonte", u.valor); put("updated_at", agoraIso(u.em)) }
            })
            pedir(token, "POST", "user_sources?on_conflict=user_id,chave", corpo.toString(), "resolution=merge-duplicates,return=minimal")
            parte.forEach { fontesNaNuvem[it.chave] = it.valor }
        }
    }

    /** Tocou por outra fonte: sobe em 10 s, junto com as outras que mudarem até lá (zapear troca várias). */
    private fun fonteMudou(u: SourceHealthCore.Ultima) {
        if (!Conta.conectado || !vaiParaConta(u.chave) || fontesNaNuvem[u.chave] == u.valor) return
        fontesPendentes[u.chave] = u
        if (!envioMarcado.compareAndSet(false, true)) return
        scope.launch {
            delay(10_000)
            envioMarcado.set(false)
            val lista = fontesPendentes.values.toList()
            lista.forEach { fontesPendentes.remove(it.chave, it) }
            runCatching {
                lock.withLock {
                    val (token, uid) = cabecalhos() ?: return@withLock
                    subirFontes(token, uid, lista)
                }
            }.onFailure { log("fonte não subiu: ${it.message}") } // vai na próxima sincronização
        }
    }

    // ---------- Subir ----------

    private val pendentesOnde = ConcurrentHashMap<String, Job>()

    /** Onde parou mudou: sobe em até 10 s (o player chama várias vezes; só a última vai). */
    fun onde(url: String, posicaoMs: Long, duracaoMs: Long) = agendarOnde(url, posicaoMs, duracaoMs, 10_000)

    /** Chegou ao fim: a nuvem fica com 100%. Sem isto ela guardava os créditos (90 e poucos %) e o título voltava. */
    fun terminou(url: String, duracaoMs: Long) = agendarOnde(url, duracaoMs, duracaoMs, 0)

    private fun agendarOnde(url: String, posicaoMs: Long, duracaoMs: Long, espera: Long) {
        val l = local ?: return
        if (!Conta.conectado || itemDe(l, url) == null) return
        val em = System.currentTimeMillis()
        pendentesOnde.remove(url)?.cancel()
        pendentesOnde[url] = scope.launch {
            delay(espera)
            pendentesOnde.remove(url)
            runCatching {
                lock.withLock {
                    val (token, uid) = cabecalhos() ?: return@withLock
                    subirOnde(token, uid, l, url, posicaoMs, duracaoMs, em)
                    gravarConhecidos(l, lerConhecidos(l) + (url to em))
                }
            }.onFailure { log("onde parou não subiu: ${it.message}") }
        }
    }

    /**
     * Tirou do "Continuar assistindo" (o "x" do card). Como no site, sai o título inteiro: apagar só o episódio do card
     * faria aparecer um episódio anterior no lugar. Sem internet fica anotado e é apagado na próxima sincronização.
     */
    fun removerProgresso(url: String) {
        val l = local ?: return
        val item = itemDe(l, url) ?: return
        val serie = url.split(':').take(3).joinToString(":")
        fun doTitulo(u: String) = u == serie || u.startsWith("$serie:")
        pendentesOnde.keys.filter(::doTitulo).forEach { pendentesOnde.remove(it)?.cancel() }
        if (!Conta.conectado) return
        val em = System.currentTimeMillis()
        scope.launch {
            lock.withLock {
                l.gravar("nuvem_remover", (l.ler("nuvem_remover").orEmpty().lines().filter { it.isNotBlank() } + "${item.tipo}|${item.tmdb}|$em").joinToString("\n"))
                gravarConhecidos(l, lerConhecidos(l).filterKeys { !doTitulo(it) })
                runCatching {
                    val (token, uid) = cabecalhos() ?: return@withLock
                    apagarRemovidos(token, uid, l)
                }.onFailure { log("remoção fica para depois: ${it.message}") }
            }
        }
    }

    /**
     * Limpou o histórico (Ajustes): apaga também na conta, senão continuava aparecendo no site e nos outros aparelhos.
     * Vai tudo de uma vez, inclusive o que só o site mostra (títulos fora do catálogo do app). Sem internet fica anotado
     * e é apagado na próxima sincronização. Sem conta, vale só para este aparelho.
     */
    fun historicoLimpo() {
        val l = local ?: return
        pendentesOnde.values.forEach { it.cancel() }
        pendentesOnde.clear()
        val em = System.currentTimeMillis().toString()
        l.gravar("nuvem_limpo", em)
        l.gravar("nuvem_prog", null)
        SourceHealth.esquecerTitulos()
        fontesPendentes.clear()
        fontesNaNuvem.clear()
        if (!Conta.conectado) return
        l.gravar("nuvem_limpar", em)
        scope.launch {
            lock.withLock {
                // uma sincronização que já estava no meio pode ter anotado de novo o que acabou de ser apagado
                l.gravar("nuvem_prog", null)
                runCatching {
                    val (token, uid) = cabecalhos() ?: return@withLock
                    apagarRemovidos(token, uid, l)
                }.onFailure { log("limpeza fica para depois: ${it.message}") }
            }
        }
    }

    /** O site já gravou linhas sem data: sem incluir essas, o que foi tirado da fileira voltava. */
    private fun ateOuSemData(em: Long) = "or=" + q("(updated_at.lte.\"${agoraIso(em)}\",updated_at.is.null)")

    /** Só apaga o que é de antes da remoção: se voltou a assistir depois (aqui ou em outro aparelho), fica. */
    private fun apagarRemovidos(token: String, uid: String, l: Local) {
        l.ler("nuvem_limpar")?.toLongOrNull()?.let { em ->
            val ate = q(agoraIso(em))
            pedir(token, "DELETE", "watch_progress?user_id=eq.${q(uid)}&${ateOuSemData(em)}")
            pedir(token, "DELETE", "user_lists?user_id=eq.${q(uid)}&list_type=eq.watched&created_at=lte.$ate")
            runCatching {
                for (tipo in listOf("v2:f:", "v2:e:", "web:")) pedir(token, "DELETE", "user_sources?user_id=eq.${q(uid)}&chave=like.${q("$tipo*")}&updated_at=lte.$ate")
            }
            l.gravar("nuvem_limpar", null)
        }
        val fila = l.ler("nuvem_remover").orEmpty().lines().filter { it.isNotBlank() }
        if (fila.isEmpty()) return
        for (linha in fila) {
            val (tipo, tmdb, em) = linha.split('|')
            pedir(token, "DELETE", "watch_progress?user_id=eq.${q(uid)}&media_id=eq.$tmdb&media_type=eq.$tipo&${ateOuSemData(em.toLong())}")
        }
        l.gravar("nuvem_remover", null)
    }

    private fun subirOnde(token: String, uid: String, l: Local, url: String, posMs: Long, durMs: Long, em: Long) {
        val it = itemDe(l, url) ?: return
        val (titulo, capa) = l.tituloECapa(url) ?: ("" to null)
        val seg = posMs / 1000.0
        val dur = (durMs / 1000.0).coerceAtLeast(1.0)
        val existe = pedir(token, "GET", "watch_progress?select=id&${filtroItem(uid, it)}&limit=1")
        val id = (json.parseToJsonElement(existe ?: "[]") as? JsonArray)?.firstOrNull()?.jsonObject?.str("id")
        val dados = buildJsonObject {
            put("playback_time", seg); put("duration", dur); put("percentage", (seg / dur * 100).coerceIn(0.0, 100.0))
            put("updated_at", agoraIso(em))
            if (titulo.isNotBlank()) put("title", titulo)
            capaTmdb(capa)?.let { c -> put("poster_path", c) }
        }
        if (id != null) pedir(token, "PATCH", "watch_progress?id=eq.$id", dados.toString())
        else pedir(token, "POST", "watch_progress", JsonObject(dados + buildJsonObject {
            put("user_id", uid); put("media_id", it.tmdb.toString()); put("media_type", it.tipo)
            put("season", it.temporada?.let { s -> JsonPrimitive(s) } ?: kotlinx.serialization.json.JsonNull)
            put("episode", it.episodio?.let { e -> JsonPrimitive(e) } ?: kotlinx.serialization.json.JsonNull)
            if (titulo.isBlank()) put("title", "Mídia ${it.tmdb}")
        }).toString())
    }

    /** Minha lista mudou no aparelho: sobe na hora. */
    fun favorito(url: String, ligado: Boolean) {
        val l = local ?: return
        if (!Conta.conectado) return
        scope.launch {
            runCatching {
                val (token, uid) = cabecalhos() ?: return@launch
                subirFavorito(token, uid, l, url, ligado)
                val antes = l.ler("nuvem_favs")?.split('\n')?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
                if (ligado) antes += url else antes -= url
                l.gravar("nuvem_favs", antes.joinToString("\n"))
            }.onFailure { log("Minha lista não subiu: ${it.message}") }
        }
    }

    private fun subirFavorito(token: String, uid: String, l: Local, url: String, ligado: Boolean) {
        val it = itemDe(l, url)?.copy(temporada = null, episodio = null) ?: return
        val filtro = "user_id=eq.${q(uid)}&media_id=eq.${it.tmdb}&list_type=eq.watchlist"
        if (!ligado) { pedir(token, "DELETE", "user_lists?$filtro"); return }
        val existe = pedir(token, "GET", "user_lists?select=id&$filtro&limit=1")
        if ((json.parseToJsonElement(existe ?: "[]") as? JsonArray)?.isNotEmpty() == true) return
        val (titulo, capa) = l.tituloECapa(url) ?: ("" to null)
        pedir(token, "POST", "user_lists", buildJsonObject {
            put("user_id", uid); put("media_id", it.tmdb.toString()); put("media_type", it.tipo); put("list_type", "watchlist")
            put("title", titulo.ifBlank { "Mídia ${it.tmdb}" }); capaTmdb(capa)?.let { c -> put("poster_path", c) }
        }.toString())
    }

    /** Marcou ou desmarcou "já assisti" no aparelho: sobe na hora. */
    fun visto(url: String, visto: Boolean) {
        val l = local ?: return
        if (!Conta.conectado) return
        scope.launch {
            runCatching {
                val (token, uid) = cabecalhos() ?: return@launch
                val it = itemDe(l, url) ?: return@launch
                val filtro = filtroItem(uid, it) + "&list_type=eq.watched"
                if (!visto) {
                    pedir(token, "DELETE", "user_lists?$filtro")
                    // o progresso de 100% também conta como visto e marcaria de novo na próxima sincronização
                    pedir(token, "DELETE", "watch_progress?${filtroItem(uid, it)}&percentage=gte.88")
                    return@launch
                }
                val existe = pedir(token, "GET", "user_lists?select=id&$filtro&limit=1")
                if ((json.parseToJsonElement(existe ?: "[]") as? JsonArray)?.isNotEmpty() == true) return@launch
                val (titulo, capa) = l.tituloECapa(url) ?: ("" to null)
                pedir(token, "POST", "user_lists", buildJsonObject {
                    put("user_id", uid); put("media_id", it.tmdb.toString()); put("media_type", it.tipo); put("list_type", "watched")
                    put("season", it.temporada?.let { s -> JsonPrimitive(s) } ?: kotlinx.serialization.json.JsonNull)
                    put("episode", it.episodio?.let { e -> JsonPrimitive(e) } ?: kotlinx.serialization.json.JsonNull)
                    put("title", titulo.ifBlank { "Mídia ${it.tmdb}" }); capaTmdb(capa)?.let { c -> put("poster_path", c) }
                }.toString())
            }.onFailure { log("visto não subiu: ${it.message}") }
        }
    }

    /** Saiu da conta: esquece o que sabia da nuvem (o que está no aparelho fica). */
    suspend fun esquecer() {
        val l = local ?: return
        pendentesOnde.values.forEach { it.cancel() }
        pendentesOnde.clear()
        // espera a sincronização em andamento: senão ela terminava depois e gravava tudo de novo
        lock.withLock { apagarNotas(l) }
    }

    private fun apagarNotas(l: Local) {
        l.gravar("nuvem_uid", null); l.gravar("nuvem_favs", null); l.gravar("nuvem_ultima", null)
        l.gravar("nuvem_prog", null); l.gravar("nuvem_remover", null); l.gravar("nuvem_limpo", null)
        l.gravar("nuvem_limpar", null)
        fontesNaNuvem.clear()
        _ultima.value = 0
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull

    private fun log(msg: String) = runCatching { android.util.Log.w("MinhaTV", "nuvem: $msg") }
}
