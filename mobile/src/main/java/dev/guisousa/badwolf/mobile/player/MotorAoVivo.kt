package dev.guisousa.badwolf.mobile.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.data.SourceHealth
import dev.guisousa.minhatv.core.LiveBackoff
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * ExoPlayer montado do mesmo jeito para a prévia do Ao vivo e para a tela cheia.
 * Ao vivo igual ao Saimo: 32 s / 120 s / 1,5 s / 5 s e 96 MB; aparelho com pouca memória: 15/30/1,5/3 e 32 MB.
 * Mínimo alto = o player nunca para de puxar o sinal; se parasse, a conexão ficava ociosa e o servidor derrubava.
 */
@OptIn(UnstableApi::class)
internal fun criarExoPlayer(context: Context, live: Boolean): ExoPlayer {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val lowRam = am.isLowRamDevice || mem.totalMem <= 1_610_612_736L
    val loadControl = DefaultLoadControl.Builder()
        .apply {
            when {
                live && lowRam -> setBufferDurationsMs(15_000, 30_000, 1_500, 3_000).setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false)
                live -> setBufferDurationsMs(32_000, 120_000, 1_500, 5_000).setTargetBufferBytes(96 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(true)
                lowRam -> setBufferDurationsMs(15_000, 30_000, 1_500, 3_000).setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false)
                else -> setBufferDurationsMs(30_000, 50_000, 1_500, 3_000).setTargetBufferBytes(96 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(true)
            }
        }
        .build()
    val exo = ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .setRenderersFactory(RenderizadoresBadWolf(context).setEnableDecoderFallback(true))
        .setBandwidthMeter(androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(context).setInitialBitrateEstimate(8_000_000L).build())
        .setLivePlaybackSpeedControl(
            androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl.Builder()
                .setFallbackMinPlaybackSpeed(1.0f).setFallbackMaxPlaybackSpeed(1.04f).build(),
        )
        .build()
    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
        .setPreferredAudioLanguages("pt", "por", "pt-BR")
        .build()
    // TVs que trocam a taxa de quadros sem piscar passam a mostrar filme 24 fps sem "tremidas"
    exo.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
    // versão de teste: registra cada passo do player (carregamentos, erros, estados) para achar travamentos
    return exo
}

/**
 * O decodificador do emulador (goldfish) aceita trocar de superfície mas congela a imagem, e a passagem
 * prévia -> tela cheia troca a superfície. Para esses, o player recria o decodificador na troca (pisca até o próximo
 * quadro-chave, sem reconectar no servidor). Os demais aparelhos seguem a troca direta, que é instantânea.
 */
@OptIn(UnstableApi::class)
private class RenderizadoresBadWolf(context: Context) : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<androidx.media3.exoplayer.Renderer>,
    ) {
        out.add(
            object : androidx.media3.exoplayer.video.MediaCodecVideoRenderer(
                context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback,
                eventHandler, eventListener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
            ) {
                override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean =
                    name.contains("goldfish") || super.codecNeedsSetOutputSurfaceWorkaround(name)
            },
        )
    }
}

/** http://host/live/user/pass/123.ts ou http://host/user/pass/123 -> http://host/live/user/pass/123.m3u8 */
internal fun variacaoHls(url: String): String? {
    val u = android.net.Uri.parse(url)
    val segs = u.pathSegments ?: return null
    val base = "${u.scheme}://${u.encodedAuthority}"
    val q = u.encodedQuery?.let { "?$it" } ?: ""
    val last = segs.lastOrNull() ?: return null
    return when {
        segs.size == 4 && segs[0] == "live" && last.endsWith(".ts") -> "$base/live/${segs[1]}/${segs[2]}/${last.removeSuffix(".ts")}.m3u8$q"
        segs.size == 3 && last.all { it.isDigit() } -> "$base/live/${segs[0]}/${segs[1]}/$last.m3u8$q"
        segs.size == 3 && last.endsWith(".ts") && last.removeSuffix(".ts").all { it.isDigit() } -> "$base/live/${segs[0]}/${segs[1]}/${last.removeSuffix(".ts")}.m3u8$q"
        else -> null
    }
}

/**
 * Player do Ao vivo que vive fora da tela: a prévia do topo da aba Ao vivo e a tela cheia usam o MESMO ExoPlayer.
 *
 * Por quê: o servidor IPTV só aceita uma conexão por vez. Antes a prévia tinha um player próprio que só pausava
 * ao abrir a tela cheia; a conexão dela continuava aberta, a tela cheia levava recusa (401/403) e todos os canais
 * pareciam travados. Também não tinha vigia nenhum: quando a imagem parava, ficava parada.
 *
 * Agora a tela cheia pega este player emprestado ([emprestar]) — a imagem continua de onde estava, sem reconectar —
 * e devolve ao fechar ([devolver]), já no canal que estiver tocando. A prévia usa as mesmas regras de recuperação
 * do player principal: 12 s sem imagem vai para a próxima fonte, imagem parada 12 s reabre a mesma fonte (até 8
 * vezes), .ts que não abre tenta a versão HLS, e quando todas as fontes falham tenta de novo esperando cada vez mais.
 */
@OptIn(UnstableApi::class)
object MotorAoVivo {
    var canal by mutableStateOf<Entry?>(null); private set
    var fontes by mutableStateOf<List<Entry>>(emptyList()); private set
    var fonteIdx by mutableIntStateOf(0); private set
    var carregando by mutableStateOf(false); private set
    var erro by mutableStateOf<String?>(null); private set
    var pausado by mutableStateOf(false); private set
    var mudo by mutableStateOf(false); private set
    /** O player está emprestado para a tela cheia: a prévia não mexe nele. */
    var naTelaCheia by mutableStateOf(false); private set
    /** Muda a cada player novo, para a tela trocar o player da PlayerView. */
    var versaoPlayer by mutableIntStateOf(0); private set

    var exo: ExoPlayer? = null; private set
    private var app: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var job: Job? = null
    private var visivel = false
    private var emprestavel = false
    private var liberarAoDevolver = false

    private var tocando: Entry? = null
    private var usandoHls = false
    private val tsFalhou = HashSet<String>()
    private var marcadaBoa: String? = null
    private var primeiraImagem = false
    private var abertaEm = 0L
    private var ultimaPos = -1L
    private var paradoMs = 0L
    private var reaberturas = 0
    private var rodadas = 0
    private var limiteTentado = false
    private var ultimoTocandoEm = 0L
    private var pendente: Runnable? = null
    private val janela = androidx.media3.common.Timeline.Window()
    /** Fontes .ts que vêm em pedaços de ~40 s: pede o próximo antes de acabar (ver [EmendaAoVivo]). */
    private val emenda = EmendaAoVivo()

    private val ouvinte = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) return
            // entrou no próximo pedaço: a posição volta a zero, então o vigia recomeça a contar
            exo?.let { emenda.aposTroca(it) }
            ultimaPos = -1L
            paradoMs = 0L
        }

        override fun onRenderedFirstFrame() {
            primeiraImagem = true
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> carregando = true
                Player.STATE_READY -> {
                    carregando = false
                    erro = null
                    reaberturas = 0
                    rodadas = 0
                    limiteTentado = false
                    ultimoTocandoEm = System.currentTimeMillis()
                    tocando?.url?.let { if (it != marcadaBoa) { marcadaBoa = it; SourceHealth.markWorking(it) } }
                }
                // ao vivo não tem fim: o servidor encerrou a transmissão, reconecta na hora
                Player.STATE_ENDED -> if (tocando != null && !reabrir()) proximaOuRodada()
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) = tratarErro(error)
    }

    /** O player da prévia (cria na primeira vez). */
    fun player(context: Context): ExoPlayer = exo ?: criarExoPlayer(context.applicationContext, live = true).also {
        app = context.applicationContext
        it.addListener(ouvinte)
        it.volume = if (mudo) 0f else 1f
        exo = it
        versaoPlayer++
    }

    /** Toca [c] na prévia (ou reabre do zero, se [forcar]). */
    fun tocar(context: Context, c: Entry, forcar: Boolean = false) {
        if (naTelaCheia) return
        if (!forcar && c.url == canal?.url && erro == null) return
        val p = player(context)
        cancelarPendente()
        job?.cancel()
        p.stop() // solta a conexão do canal anterior antes de abrir o novo (servidor de 1 tela)
        canal = c
        fontes = emptyList()
        fonteIdx = 0
        tocando = null
        pausado = false
        erro = null
        carregando = true
        rodadas = 0
        reaberturas = 0
        limiteTentado = false
        Repository.addRecent(c)
        Repository.lastChannelUrl = c.url
        job = scope.launch {
            val lista = if (!c.url.startsWith("v2:")) listOf(c)
            else runCatching { Repository.sources(c) }.getOrDefault(emptyList())
            if (canal?.url != c.url || naTelaCheia) return@launch
            if (lista.isEmpty()) {
                carregando = false
                erro = "Nenhuma fonte disponível para este canal."
                return@launch
            }
            fontes = lista
            fonteIdx = 0
            abrirFonte(lista[0])
            iniciarVigia()
        }
    }

    fun tentarDeNovo(context: Context) {
        canal?.let { tocar(context, it, forcar = true) }
    }

    /** Botão "Fonte 2/5": passa para a próxima fonte do canal. */
    fun trocarFonte() {
        if (fontes.size < 2 || naTelaCheia) return
        cancelarPendente()
        reaberturas = 0
        fonteIdx = (fonteIdx + 1) % fontes.size
        abrirFonte(fontes[fonteIdx])
    }

    fun alternarPausa() {
        if (naTelaCheia) return
        pausado = !pausado
        exo?.playWhenReady = !pausado
    }

    fun alternarMudo() {
        mudo = !mudo
        if (!naTelaCheia) exo?.volume = if (mudo) 0f else 1f
    }

    /** A aba Ao vivo apareceu (ou o app voltou): retoma a prévia de onde estava. */
    fun aoAparecer(context: Context) {
        visivel = true
        if (naTelaCheia) return
        player(context)
        val c = canal ?: return
        if (fontes.isEmpty() && erro == null) tocar(context, c, forcar = true) else retomar()
    }

    /** A aba saiu da tela ou o app foi para o fundo: solta a conexão (outro player pode precisar dela). */
    fun aoSumir() {
        visivel = false
        if (naTelaCheia) return
        pararVigia()
        cancelarPendente()
        job?.cancel()
        exo?.stop()
    }

    /** A tela do Ao vivo foi descartada (trocou de aba): libera o player, mas lembra o canal para quando voltar. */
    fun sair() {
        aoSumir()
        if (naTelaCheia) { liberarAoDevolver = true; return }
        exo?.let { it.removeListener(ouvinte); it.release() }
        exo = null
    }

    // ---------------- Tela cheia ----------------

    class Emprestimo(
        val exo: ExoPlayer,
        val fontes: List<Entry>,
        val fonteIdx: Int,
        val usandoHls: Boolean,
        val primeiraImagem: Boolean,
        /** Monta o próximo pedaço da fonte que está tocando (fontes .ts em pedaços). */
        val montar: (() -> androidx.media3.exoplayer.source.MediaSource)?,
    )

    /**
     * Chamado pela prévia logo antes de abrir a tela cheia. Se a prévia está tocando, o player fica separado para a
     * tela cheia pegar; se não (erro, ainda procurando fonte), solta a conexão para a tela cheia abrir a dela.
     */
    fun prepararTelaCheia() {
        pararVigia()
        cancelarPendente()
        job?.cancel()
        naTelaCheia = true
        val p = exo
        emprestavel = p != null && canal != null && fontes.isNotEmpty() && erro == null && tocando != null &&
            p.playbackState != Player.STATE_IDLE
        if (!emprestavel) p?.stop()
    }

    /** A tela cheia pega o player da prévia se for o mesmo canal; senão devolve null e ela cria o dela. */
    fun emprestar(url: String): Emprestimo? {
        val p = exo ?: return null
        if (!naTelaCheia || !emprestavel || canal?.url != url) {
            // abriu a tela cheia por outro caminho: a prévia não pode continuar segurando a conexão
            if (!naTelaCheia) { pararVigia(); cancelarPendente(); job?.cancel(); p.stop(); naTelaCheia = true }
            emprestavel = false
            return null
        }
        emprestavel = false
        p.removeListener(ouvinte)
        p.volume = 1f
        p.playWhenReady = true
        return Emprestimo(p, fontes, fonteIdx, usandoHls, primeiraImagem, emenda.montar)
    }

    /**
     * A tela cheia fechou. [p] é o player emprestado (ou null, se ela usou um próprio); [c], [lista] e [idx] dizem o
     * que estava tocando, para a prévia continuar no mesmo canal (mesmo que tenha trocado na tela cheia).
     */
    fun devolver(
        p: ExoPlayer?, c: Entry?, lista: List<Entry>, idx: Int, hls: Boolean, imagem: Boolean,
        montar: (() -> androidx.media3.exoplayer.source.MediaSource)? = null,
    ) {
        // a tela cheia pode ter trocado de fonte: os próximos pedaços passam a vir da que ela deixou tocando
        emenda.zerar(montar)
        naTelaCheia = false
        emprestavel = false
        if (p != null && p === exo) {
            p.addListener(ouvinte)
            p.volume = if (mudo) 0f else 1f
            if (c != null && lista.isNotEmpty()) {
                canal = c
                fontes = lista
                fonteIdx = idx.coerceIn(0, lista.lastIndex)
                tocando = lista[fonteIdx]
                usandoHls = hls
                if (hls) tsFalhou += lista[fonteIdx].url
                primeiraImagem = imagem
                erro = null
                pausado = false
                carregando = p.playbackState == Player.STATE_BUFFERING
                reaberturas = 0; rodadas = 0; limiteTentado = false
                ultimaPos = -1L; paradoMs = 0L
                ultimoTocandoEm = System.currentTimeMillis()
                abertaEm = System.currentTimeMillis()
            } else {
                p.stop()
            }
            if (liberarAoDevolver) {
                liberarAoDevolver = false
                p.removeListener(ouvinte)
                p.release()
                exo = null
                return
            }
        } else {
            p?.release()
            if (c != null && lista.isNotEmpty() && c.url != canal?.url) {
                // trocou de canal na tela cheia: a prévia passa a mostrar esse canal
                canal = c; fontes = lista; fonteIdx = idx.coerceIn(0, lista.lastIndex); tocando = null; erro = null
            }
        }
        liberarAoDevolver = false
        if (visivel) retomar()
    }

    // ---------------- Reprodução e recuperação ----------------

    private fun retomar() {
        if (naTelaCheia) return
        val p = exo ?: return
        if (canal == null || erro != null) return
        val src = fontes.getOrNull(fonteIdx) ?: return
        if (p.playbackState == Player.STATE_IDLE || tocando == null) abrirFonte(src) else p.playWhenReady = !pausado
        iniciarVigia()
    }

    private fun abrirFonte(src: Entry) {
        val p = exo ?: return
        cancelarPendente()
        tocando = src
        primeiraImagem = false
        abertaEm = System.currentTimeMillis()
        ultimaPos = -1L
        paradoMs = 0L
        carregando = true
        erro = null
        val http = OkHttpDataSource.Factory(PlayerHttp.client)
            .setUserAgent(src.userAgent ?: PlayerHttp.SAFARI_UA)
            .setDefaultRequestProperties(buildMap {
                put("Accept", "*/*")
                src.referrer?.let { put("Referer", it) }
            })
        val hls = if (tsFalhou.contains(src.url)) variacaoHls(src.url) else null
        usandoHls = hls != null
        val url = hls ?: src.url
        val caminho = url.lowercase().substringBefore('?')
        // .ts direto: costura os pacotes que o servidor manda numa transmissão só (ver CosturaTs)
        val ehTs = hls == null && !caminho.endsWith(".m3u8") && !caminho.endsWith(".m3u") && !caminho.endsWith(".mpd")
        val rede = StableRedirectDataSource.Factory(http)
        val base = DefaultDataSource.Factory(app ?: return, if (ehTs) CosturaTs.Factory(rede) else rede)
        // playlist ao vivo que dá 4xx não volta repetindo o mesmo endereço (link com prazo): desiste na hora
        val politica = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val code = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                if (code != null && code in 400..499 && info.mediaLoadData.dataType == C.DATA_TYPE_MANIFEST) return C.TIME_UNSET
                if (hls != null && !primeiraImagem && code != null && code >= 500 && info.mediaLoadData.dataType == C.DATA_TYPE_MANIFEST) return C.TIME_UNSET
                return super.getRetryDelayMsFor(info)
            }
        }
        // leitor de .ts: aceita começar em quadro-chave sem marcação de IDR. Sem FLAG_DETECT_ACCESS_UNITS de
        // propósito: com ela o leitor partia errado o vídeo dos canais em pedaços (ESPN, Chapolin...) e a imagem
        // parava no meio de cada pedaço com o som seguindo
        val ts = DefaultExtractorsFactory().setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
        val item = MediaItem.Builder()
            .setUri(url)
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1.0f).setMaxPlaybackSpeed(1.04f).build())
            .apply {
                when {
                    caminho.endsWith(".m3u8") -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    caminho.endsWith(".mpd") -> setMimeType(MimeTypes.APPLICATION_MPD)
                }
            }
            .build()
        val fabrica = DefaultMediaSourceFactory(base, ts).setLoadErrorHandlingPolicy(politica)
        emenda.zerar { fabrica.createMediaSource(item) }
        p.setMediaSource(fabrica.createMediaSource(item))
        p.prepare()
        p.volume = if (mudo) 0f else 1f
        p.playWhenReady = !pausado
    }

    private fun tratarErro(error: PlaybackException) {
        val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        android.util.Log.w("MinhaTV", "prévia: erro ao vivo ${error.errorCodeName} http=$code")
        val src = tocando ?: return
        // recusa logo depois de trocar de canal: o painel de 1 tela ainda está liberando a conexão anterior
        if ((code == 401 || code == 403) && !limiteTentado) {
            limiteTentado = true
            agendar(LiveBackoff.delayMs(1, code)) { abrirFonte(src) }
            carregando = true
            return
        }
        val recente = ultimoTocandoEm > 0 && System.currentTimeMillis() - ultimoTocandoEm < 30_000
        val listaPerdida = error.cause is HlsPlaylistTracker.PlaylistResetException || error.cause is HlsPlaylistTracker.PlaylistStuckException
        if ((recente || listaPerdida || error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) && reabrir(code ?: 0)) return
        // o .ts não abriu: tenta a versão HLS da mesma fonte antes de trocar de fonte
        if (!usandoHls && !primeiraImagem && src.url !in tsFalhou && variacaoHls(src.url) != null) {
            tsFalhou += src.url
            abrirFonte(src)
            return
        }
        proximaOuRodada()
    }

    /** Reabre a mesma fonte do zero (as 3 primeiras na hora, depois com pequena espera). False se já foram 8. */
    private fun reabrir(code: Int = 0): Boolean {
        if (reaberturas >= 8) return false
        reaberturas++
        val src = tocando ?: return false
        carregando = true
        agendar(LiveBackoff.delayMs(reaberturas, code)) { abrirFonte(src) }
        return true
    }

    /** Próxima fonte; se acabaram, nova rodada desde a primeira esperando min(1,6^n s, 15 s), até 6 rodadas. */
    private fun proximaOuRodada() {
        reaberturas = 0
        tocando?.url?.let { if (it != marcadaBoa && !primeiraImagem) SourceHealth.markFailed(it) }
        if (fonteIdx + 1 < fontes.size) {
            fonteIdx++
            abrirFonte(fontes[fonteIdx])
            return
        }
        if (rodadas >= 6) {
            exo?.stop()
            carregando = false
            erro = "Este canal não abriu em nenhuma fonte agora."
            return
        }
        rodadas++
        val espera = (Math.pow(1.6, rodadas.toDouble()) * 1000).toLong().coerceAtMost(15_000L)
        carregando = true
        agendar(espera) {
            fonteIdx = 0
            fontes.firstOrNull()?.let { abrirFonte(it) }
        }
    }

    /** A cada 2 s: 12 s sem a primeira imagem vai para a próxima fonte; imagem parada 12 s reabre a mesma fonte. */
    private val vigia = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 2000)
            val p = exo ?: return
            if (naTelaCheia || pendente != null || tocando == null || !p.playWhenReady || erro != null) return
            if (!primeiraImagem) {
                if (System.currentTimeMillis() - abertaEm >= 12_000) {
                    android.util.Log.w("MinhaTV", "prévia: 12 s sem imagem, próxima fonte")
                    proximaOuRodada()
                }
                return
            }
            if (emenda.conferir(p) == EmendaAoVivo.Acao.REABRIR) {
                ultimaPos = -1L; paradoMs = 0L
                if (!reabrir()) proximaOuRodada()
                return
            }
            val tl = p.currentTimeline
            val offset = if (tl.isEmpty) 0L else tl.getWindow(p.currentMediaItemIndex, janela).positionInFirstPeriodMs.coerceAtLeast(0)
            val pos = p.currentPosition + offset
            if (ultimaPos < 0 || pos - ultimaPos > 500) {
                if (ultimaPos >= 0) { reaberturas = 0; ultimoTocandoEm = System.currentTimeMillis() }
                ultimaPos = pos
                paradoMs = 0
                return
            }
            paradoMs += 2000
            if (paradoMs >= 12_000) {
                paradoMs = 0
                android.util.Log.w("MinhaTV", "prévia: imagem parada 12 s, reabrindo")
                if (!reabrir()) proximaOuRodada()
            }
        }
    }

    private fun iniciarVigia() {
        handler.removeCallbacks(vigia)
        handler.postDelayed(vigia, 2000)
    }

    private fun pararVigia() = handler.removeCallbacks(vigia)

    private fun agendar(ms: Long, acao: () -> Unit) {
        cancelarPendente()
        val r = Runnable { pendente = null; if (!naTelaCheia) acao() }
        pendente = r
        handler.postDelayed(r, ms)
    }

    private fun cancelarPendente() {
        pendente?.let { handler.removeCallbacks(it) }
        pendente = null
    }
}
