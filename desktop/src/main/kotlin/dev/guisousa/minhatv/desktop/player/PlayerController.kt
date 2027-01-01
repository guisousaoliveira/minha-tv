package dev.guisousa.minhatv.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Log
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Settings
import dev.guisousa.minhatv.data.SourceHealth
import dev.guisousa.minhatv.data.UserLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer

/** UA padrão para os vídeos (o mesmo do app da TV). */
const val SAFARI_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"

/**
 * Versão HLS de um link .ts do Xtream (mesma regra do app da TV): o HLS costuma abrir mais rápido e
 * aguentar melhor quedas; se falhar, volta para o .ts.
 */
fun isHls(url: String): Boolean =
    runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("").let { it.endsWith(".m3u8") || it.endsWith(".m3u") }

fun hlsVariant(url: String): String? {
    val u = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val path = u.path ?: return null
    val seg = path.trim('/').split('/')
    val base = "${u.scheme}://${u.authority}"
    return when {
        seg.size >= 4 && seg[seg.size - 4] == "live" && seg.last().endsWith(".ts") ->
            base + "/" + seg.dropLast(1).joinToString("/") + "/" + seg.last().removeSuffix(".ts") + ".m3u8"
        seg.size == 3 && seg.last().all { it.isDigit() } -> "$base/live/${seg[0]}/${seg[1]}/${seg[2]}.m3u8"
        seg.size == 3 && seg.last().endsWith(".ts") && seg.last().removeSuffix(".ts").all { it.isDigit() } ->
            "$base/live/${seg[0]}/${seg[1]}/${seg[2].removeSuffix(".ts")}.m3u8"
        else -> null
    }
}

/**
 * Detecta quando um filme ou episódio terminou cedo demais (ex.: aviso de manutenção de 10s do servidor
 * ou queda de conexão no meio), para tentar outra fonte em vez de marcar como visto e pular pro próximo.
 */
internal fun fimPrematuroVod(duracaoMs: Long, posicaoMs: Long): String? = when {
    duracaoMs in 1..60_000L -> "vídeo curto demais (${duracaoMs / 1000}s — possível manutenção)"
    duracaoMs <= 0L && posicaoMs < 60_000L -> "vídeo terminou cedo demais"
    duracaoMs > 120_000L && posicaoMs in 1 until (duracaoMs - 30_000L) -> "vídeo interrompido antes do fim"
    else -> null
}

/**
 * Estado do player e a lógica de tentar as fontes uma a uma (mesma ideia do app da TV):
 * sem imagem depois de um tempo ou erro → próxima fonte; ao vivo que acabou → reabre.
 */
class PlayerController(
    maxWidth: Int = 1920,
    private val salvarHistorico: Boolean = true,
    iniciarMudo: Boolean = false,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    var item by mutableStateOf<Entry?>(null); private set
    var sources by mutableStateOf<List<Entry>>(emptyList()); private set
    var sourceIndex by mutableStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var buffering by mutableStateOf(true); private set
    var hasVideo by mutableStateOf(false); private set
    var time by mutableLongStateOf(0L); private set
    var length by mutableLongStateOf(0L); private set
    var status by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var frameTick by mutableLongStateOf(0L); private set
    var volume by mutableStateOf(Settings.value.volume); private set
    var muted by mutableStateOf(iniciarMudo); private set
    /** Posição em que retomou (para o botão "Do início"). */
    var resumedFrom by mutableLongStateOf(0L); private set
    var prevEpisode by mutableStateOf<Entry?>(null); private set
    var nextEpisode by mutableStateOf<Entry?>(null); private set
    var allEpisodes by mutableStateOf<List<Entry>>(emptyList()); private set
    var rate by mutableStateOf(1f); private set
    /** Episódio que acabou e está esperando a contagem regressiva "A seguir". */
    var awaitingNext by mutableStateOf<Entry?>(null); private set
    /** Faixas detectadas pelo VLC: os botões Áudio e Legendas só aparecem quando há escolha real. */
    var faixasAudio by mutableStateOf<List<Track>>(emptyList()); private set
    var faixasLegenda by mutableStateOf<List<Track>>(emptyList()); private set
    val temAudios get() = faixasAudio.size > 1
    val temLegendas get() = faixasLegenda.any { it.id >= 0 }

    val live get() = item?.type == ContentType.LIVE

    val frames = VideoFrames(maxWidth) { scope.launch { frameTick++ } }
    private var attempt: Job? = null
    private var watchdog: Job? = null
    private var saver: Job? = null
    /**
     * Links da fonte atual a tentar: HLS primeiro (pelo proxy local), depois o .ts. No VLC o .ts direto cai a cada
     * poucos segundos em muitos servidores; com o HLS ele toca liso (ver "ao vivo não para mais depois de alguns segundos").
     */
    private var variants: List<String> = emptyList()
    private var variantIndex = 0
    private var currentUrl: String? = null
    private var currentProxyUrl: String? = null
    private var gotFrame = false
    private var playedOnce = false
    private var somAplicado = false
    @Volatile private var pausadoPeloUsuario = false
    private var liveRetries = 0

    var onFinished: (() -> Unit)? = null
    var onPlayItem: ((Entry) -> Unit)? = null

    @Volatile private var mp: EmbeddedMediaPlayer? = null
    private val lock = Any()

    /**
     * Cria o VLC e o player. Demora alguns segundos na primeira vez (carrega as DLLs e os plugins),
     * por isso roda fora da tela: no começo do app com [preparar] e, se ainda não estiver pronto, antes do play.
     */
    private fun criar(): EmbeddedMediaPlayer? = synchronized(lock) {
        mp?.let { return it }
        val f = Vlc.factory ?: return null
        val p = f.mediaPlayers().newEmbeddedMediaPlayer()
        p.videoSurface().set(f.videoSurfaces().newVideoSurface(frames.formatCallback, frames.renderCallback, true))
        p.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) = ui {
                playing = true; buffering = false
                // só aplica volume/faixa uma vez por mídia aberta (evita travadinha no som ao despausar)
                if (!somAplicado) {
                    somAplicado = true
                    aplicarSom()
                }
                if (!live && rate != 1f) mediaPlayer.submit { runCatching { mediaPlayer.controls().setRate(rate) } }
            }
            override fun paused(mediaPlayer: MediaPlayer) = ui { playing = false }
            override fun stopped(mediaPlayer: MediaPlayer) = ui { playing = false }
            override fun finished(mediaPlayer: MediaPlayer) = ui { onEnd() }
            override fun error(mediaPlayer: MediaPlayer) = ui { onError("erro do VLC") }
            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) = ui { time = newTime }
            override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) = ui {
                length = newLength
                // aviso de manutenção do servidor (ex.: vídeo de 10s no lugar do filme/episódio): pula logo pra próxima fonte
                if (!live && newLength in 1..45_000L && (variantIndex + 1 < variants.size || sourceIndex + 1 < sources.size)) {
                    onError("vídeo curto demais (${newLength / 1000}s — possível manutenção)")
                }
            }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = ui { buffering = newCache < 100f }
            override fun videoOutput(mediaPlayer: MediaPlayer, newCount: Int) = ui { if (newCount > 0) onFirstFrame() }
        })
        p.audio().setVolume(volume.coerceAtMost(100))
        mp = p
        p
    }

    /** Deixa o VLC pronto em segundo plano (chamado quando o app abre). */
    fun preparar() {
        scope.launch(Dispatchers.IO) {
            val t = System.currentTimeMillis()
            val p = runCatching { criar() }.onFailure { Log.e("VLC não iniciou", it) }.getOrNull()
            Log.i("VLC pronto em ${System.currentTimeMillis() - t} ms (${if (p != null) "ok" else "falhou"})")
        }
    }

    private fun ui(f: () -> Unit) { scope.launch { f() } }

    /** Abre um item (filme, episódio ou canal). */
    fun open(e: Entry) {
        saveProgress()
        item = e
        error = null
        status = "Abrindo…"
        sources = emptyList()
        prevEpisode = null
        nextEpisode = null
        allEpisodes = emptyList()
        awaitingNext = null
        liveRetries = 0
        Repository.playbackActive = true
        if (salvarHistorico) {
            UserLibrary.adicionarRecente(e)
            if (e.type == ContentType.LIVE) Settings.edit { it.copy(ultimoCanal = e.url) }
        }
        scope.launch {
            val list = runCatching { withContext(Dispatchers.IO) { Repository.sources(e) } }.getOrDefault(emptyList())
            if (item !== e) return@launch
            if (list.isEmpty()) { error = "Nenhuma fonte para este título"; status = null; return@launch }
            sources = list
            val start = if (e.type == ContentType.LIVE) 0L else UserLibrary.posicao(e.url).let { p ->
                val d = UserLibrary.duracao(e.url)
                if (p > 0 && (d <= 0 || p < d - 120_000)) p else 0L
            }
            resumedFrom = start
            playSource(0, start)
            if (e.type == ContentType.SERIES) launch { carregarEpisodios(e) }
        }
        saver?.cancel()
        saver = scope.launch { while (isActive) { delay(5_000); saveProgress() } }
    }

    private suspend fun carregarEpisodios(e: Entry) {
        val eps = withContext(Dispatchers.IO) {
            val show = Repository.showOf(e) ?: return@withContext emptyList()
            Repository.episodes(show).list
        }
        if (item !== e) return
        allEpisodes = eps
        val i = eps.indexOfFirst { it.url == e.url }
        prevEpisode = if (i > 0) eps[i - 1] else null
        nextEpisode = if (i >= 0) eps.getOrNull(i + 1) else null
    }

    /** Escolheu a fonte na mão. Se é da outra versão (Dublado/Legendado), os próximos episódios seguem nela. */
    fun escolherFonte(i: Int) {
        val e = item; val v = sources.getOrNull(i)?.version
        if (e != null && !live && v != null && v != Repository.versionFor(e)) Repository.setVersionFor(e, v)
        playSource(i)
    }

    /** Troca para a fonte [i] (botão "Fonte" ou porque a anterior falhou). */
    fun playSource(i: Int, startMs: Long = if (live) 0 else time) {
        val src = sources.getOrNull(i) ?: run { giveUp(); return }
        sourceIndex = i
        playedOnce = false
        liveRetries = 0
        val url = src.url
        val hls = if (live && !SourceHealth.tsOnly(url)) hlsVariant(url) else null
        variants = listOfNotNull(hls, url).distinct()
        variantIndex = 0
        start(src, startMs)
    }

    private fun start(src: Entry, startMs: Long) {
        val p = mp
        if (p == null) {
            // VLC ainda carregando: mostra "Preparando…" com a bolinha girando em vez de travar a tela
            val dono = item
            hasVideo = false
            buffering = true
            status = "Preparando o player…"
            scope.launch {
                val novo = runCatching { withContext(Dispatchers.IO) { criar() } }.getOrNull()
                if (item !== dono || dono == null) return@launch
                if (novo == null) { status = null; error = Vlc.erro ?: "Player indisponível"; return@launch }
                start(src, startMs)
            }
            return
        }
        val url = variants[variantIndex]
        currentUrl = url
        gotFrame = false
        hasVideo = false
        buffering = true
        somAplicado = false
        pausadoPeloUsuario = false
        faixasAudio = emptyList()
        faixasLegenda = emptyList()
        length = 0
        time = 0L
        frames.clear()
        status = if (sources.size > 1) "Abrindo fonte ${sourceIndex + 1} de ${sources.size}…" else "Abrindo…"
        val opts = buildList {
            add(":http-user-agent=${src.userAgent ?: SAFARI_UA}")
            src.referrer?.let { add(":http-referrer=$it") }
            add(":network-caching=${if (live) 3000 else 2500}")
            add(":http-reconnect")
            // Ao vivo HLS com pedaços de 10s: por padrão o VLC começa a ~15s da ponta e fica com só 1 pedaço de folga.
            // Aí, a cada pedaço novo, ele espera a lista atualizar e baixar o próximo, e a imagem para ~1s ("travadinha").
            // Começando 30s atrás ele tem 3 pedaços guardados e a troca de pedaço fica invisível.
            if (live) { add(":adaptive-livedelay=30000"); add(":adaptive-maxbuffer=60000") }
            if (startMs > 0) add(":start-time=${startMs / 1000.0}")
        }
        Log.i("tocando ${item?.name} fonte ${sourceIndex + 1}/${sources.size}: $url")
        attempt?.cancel()
        watchdog?.cancel()
        val myUrl = url
        // HLS ao vivo passa pelo proxy local, que mantém a lista atualizada em segundo plano sem travar o VLC
        LiveProxy.fechar(currentProxyUrl)
        val playUrl = if (live && isHls(url)) {
            LiveProxy.endereco(url, src.userAgent ?: SAFARI_UA, src.referrer).also { currentProxyUrl = it }
        } else {
            currentProxyUrl = null
            url
        }
        p.submit { p.media().play(playUrl, *opts.toTypedArray()) }
        attempt = scope.launch {
            val limite = if (live) 12_000 else 25_000
            var passou = 0
            var somSemImagem = 0
            var empurroes = 0
            while (passou < limite) {
                delay(1_000); passou += 1_000
                if (currentUrl != myUrl || gotFrame) return@launch
                // Filme/episódio às vezes começa só com o som e a tela preta (o VLC fica esperando um quadro-chave
                // do vídeo, comum ao retomar do meio). Se o som já anda há 4s sem imagem, pula para o mesmo ponto:
                // isso faz o VLC recomeçar o vídeo do quadro-chave mais próximo em vez de esperar o próximo.
                if (!live && playing && !pausadoPeloUsuario && time > 0) somSemImagem += 1_000 else somSemImagem = 0
                if (somSemImagem >= 4_000 && empurroes < 3) {
                    empurroes++
                    somSemImagem = 0
                    val t = time
                    Log.w("som sem imagem há 4s em ${item?.name}: reposicionando em ${t / 1000}s (tentativa $empurroes)")
                    p.submit { runCatching { p.controls().setTime(t) } }
                }
            }
            if (currentUrl == myUrl && !gotFrame) onError("sem imagem depois do tempo limite")
        }
    }

    private fun onFirstFrame() {
        if (gotFrame) return
        gotFrame = true
        playedOnce = true
        hasVideo = true
        status = null
        liveRetries = 0
        attempt?.cancel()
        aplicarSom()
        // o som do VLC às vezes só fica pronto um pouco depois da imagem (não mexe se a pessoa já pausou)
        scope.launch { delay(1500); if (!pausadoPeloUsuario) aplicarSom() }
        if (live) {
            val myUrl = currentUrl
            watchdog?.cancel()
            watchdog = scope.launch {
                var lastFrames = frames.frames
                var frozenMs = 0L
                while (isActive && currentUrl == myUrl) {
                    delay(2_000)
                    if (!playing) { frozenMs = 0L; lastFrames = frames.frames; continue }
                    val cur = frames.frames
                    if (cur != lastFrames) {
                        lastFrames = cur
                        frozenMs = 0L
                    } else {
                        frozenMs += 2_000
                        if (frozenMs >= 10_000) {
                            onError("imagem parada 10s")
                            break
                        }
                    }
                }
            }
        }
        val url = sources.getOrNull(sourceIndex)?.url ?: return
        SourceHealth.markWorking(url)
        // o HLS não abriu e o .ts sim: da próxima vez vai direto no .ts
        if (variants.size > 1 && variantIndex == variants.size - 1) SourceHealth.markTsOnly(url)
    }

    private fun onError(why: String) {
        val e = item ?: return
        watchdog?.cancel()
        Log.w("falhou ${e.name} fonte ${sourceIndex + 1} (${currentUrl}): $why")
        val src = sources.getOrNull(sourceIndex) ?: return
        if (playedOnce && live && liveRetries < 8) {
            // canal que já estava tocando e caiu: reabre a mesma fonte com backoff progressivo
            liveRetries++
            val waitMs = dev.guisousa.minhatv.core.LiveBackoff.delayMs(liveRetries)
            status = "Reconectando ($liveRetries/8)…"
            attempt?.cancel()
            attempt = scope.launch {
                delay(waitMs)
                if (item === e) start(src, 0)
            }
            return
        }
        if (variantIndex + 1 < variants.size) { variantIndex++; start(src, 0); return }
        SourceHealth.markFailed(src.url)
        val retomarEm = when {
            live -> 0L
            length in 1..60_000L -> resumedFrom // não usa o tempo de um vídeo curto de manutenção
            else -> time
        }
        if (sourceIndex + 1 < sources.size) playSource(sourceIndex + 1, retomarEm) else giveUp()
    }

    private fun giveUp() {
        status = null
        error = if (sources.size > 1) "Nenhuma das ${sources.size} fontes abriu agora. Tente de novo daqui a pouco." else "Este vídeo não abriu agora. Tente de novo daqui a pouco."
    }

    private fun onEnd() {
        val e = item ?: return
        if (live) { onError("transmissão terminou"); return }
        // servidor devolveu página em vez de vídeo (ou caiu antes da 1ª imagem): é erro, não fim
        if (!gotFrame) { onError("terminou sem imagem"); return }
        // vídeo curto de manutenção (ex.: 10s) ou queda no meio do episódio: não marca visto nem pula pro próximo
        fimPrematuroVod(length, time)?.let { motivo -> onError(motivo); return }
        if (length > 0) UserLibrary.salvarPosicao(e.url, length, length)
        val next = nextEpisode
        if (next != null && Settings.value.proximoEpisodio) {
            awaitingNext = next
        } else {
            onFinished?.invoke()
        }
    }

    fun cancelarProximo() { awaitingNext = null }

    fun definirVelocidade(r: Float) {
        rate = r
        mp?.let { p -> p.submit { runCatching { p.controls().setRate(r) } } }
    }

    /** Troca entre Dublado e Legendado no mesmo ponto em que o vídeo estava. */
    fun trocarVersao(v: String) {
        val e = item ?: return
        Repository.setVersionFor(e, v)
        val idx = sources.indexOfFirst { it.version == v }
        if (idx >= 0) playSource(idx, time)
    }

    fun retry() { if (sources.isEmpty()) item?.let { open(it) } else playSource(0, if (live) 0 else time) }
    fun nextSource() { if (sources.size > 1) playSource((sourceIndex + 1) % sources.size) }

    fun togglePause() {
        val p = mp ?: return
        val querPausar = playing
        pausadoPeloUsuario = querPausar
        playing = !querPausar
        p.submit { p.controls().setPause(querPausar) }
    }
    fun seekTo(ms: Long) {
        if (live) return
        val t = ms.coerceIn(0, (length - 1000).coerceAtLeast(0))
        time = t
        mp?.let { p -> p.submit { p.controls().setTime(t) } }
    }
    fun seekBy(ms: Long) = seekTo(time + ms)

    fun changeVolume(v: Int) {
        volume = v.coerceIn(0, 150)
        muted = false
        mp?.audio()?.setVolume(volume)
        mp?.audio()?.isMute = false
        Settings.edit { it.copy(volume = volume) }
    }
    fun toggleMute() = definirMudo(!muted)
    fun definirMudo(m: Boolean) {
        muted = m
        mp?.let { p -> p.submit { runCatching { p.audio().isMute = m } } }
    }

    /**
     * Reaplica volume e mudo quando o vídeo começa. Antes disso o VLC ignora o volume, e o Windows guarda
     * o volume/mudo do app no mixer de uma vez para outra: sem isso o app podia abrir mudo ou sem som.
     */
    private fun aplicarSom() {
        val p = mp ?: return
        val v = volume
        val m = muted
        p.submit {
            runCatching {
                p.audio().setVolume(v)
                p.audio().isMute = m
                // áudio desligado (faixa -1) num arquivo que tem áudio: liga a primeira faixa
                if (p.audio().track() == -1) p.audio().trackDescriptions().firstOrNull { it.id() >= 0 }?.let { p.audio().setTrack(it.id()) }
                val faixas = p.media().info()?.audioTracks().orEmpty()
                    .joinToString { "${it.codecName() ?: it.codec()} ${it.channels()}ch ${it.rate()}Hz" }
                val aLista = p.audio().trackDescriptions().orEmpty().filter { it.id() >= 0 }.map { Track(it.id(), it.description()) }
                val sLista = p.subpictures().trackDescriptions().orEmpty().map { Track(it.id(), it.description()) }
                ui {
                    faixasAudio = aLista
                    faixasLegenda = sLista
                }
                Log.i("som: pedido $v% mudo=$m, VLC diz ${p.audio().volume()}% mudo=${p.audio().isMute}; " +
                    "faixa ${p.audio().track()} de ${p.audio().trackCount()} [$faixas]")
            }.onFailure { Log.w("não consegui ajustar o som", it) }
        }
    }

    class Track(val id: Int, val name: String)
    fun audioTracks(): List<Track> = mp?.audio()?.trackDescriptions().orEmpty().map { Track(it.id(), it.description()) }
    fun audioTrack(): Int = mp?.audio()?.track() ?: -1
    fun setAudioTrack(id: Int) { mp?.audio()?.setTrack(id) }
    fun subtitleTracks(): List<Track> = mp?.subpictures()?.trackDescriptions().orEmpty().map { Track(it.id(), it.description()) }
    fun subtitleTrack(): Int = mp?.subpictures()?.track() ?: -1
    fun setSubtitleTrack(id: Int) { mp?.subpictures()?.setTrack(id) }

    fun saveProgress() {
        val e = item ?: return
        if (e.type == ContentType.LIVE || !gotFrame) return
        // não salva posição de vídeo curto de manutenção/erro
        if (length in 1..60_000L) return
        if (time > 0 && length > 0) UserLibrary.salvarPosicao(e.url, time, length)
    }

    /** Sai do player (para o vídeo, guarda onde parou). */
    fun stop() {
        saveProgress()
        saver?.cancel()
        attempt?.cancel()
        watchdog?.cancel()
        item = null
        currentUrl = null
        LiveProxy.fechar(currentProxyUrl)
        currentProxyUrl = null
        playing = false
        faixasAudio = emptyList()
        faixasLegenda = emptyList()
        if (salvarHistorico) Repository.playbackActive = false
        mp?.let { p -> p.submit { p.controls().stop() } }
        frames.clear()
    }

    fun release() {
        stop()
        scope.cancel()
        runCatching { mp?.release() }
        mp = null
    }
}
