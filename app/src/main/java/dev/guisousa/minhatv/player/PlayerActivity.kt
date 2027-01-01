package dev.guisousa.minhatv.player

import dev.guisousa.minhatv.ui.Lucide
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.TrackSelectionDialogBuilder
import coil.load
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.SourceHealth
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lista que o player vai tocar (fica em memória para não estourar o limite do Intent). */
object PlaybackQueue {
    var items: List<Entry> = emptyList()
    var index: Int = 0
    /** Muda quando a lista é trocada por uma mais completa enquanto o player já está aberto. */
    var version: Int = 0
        private set
    /** Nome da lista de onde o canal foi aberto (ex.: "Principais"); null = a categoria do próprio canal. */
    var groupName: String? = null
        private set

    fun start(context: Context, items: List<Entry>, index: Int, groupName: String? = null) {
        if (items.isEmpty()) return
        // filme/série: fecha o vídeo do ao vivo antes (o servidor conta cada conexão como uma tela).
        // Canal ao vivo: o player de tela cheia aproveita o vídeo da prévia (ver LiveSession)
        val live = items.getOrNull(index.coerceIn(0, items.size - 1))?.type == ContentType.LIVE
        if (live) {
            // marca já: a tela de canais "pausa" antes de a tela cheia abrir, e a prévia não pode parar o vídeo nessa hora
            LiveSession.fullscreen = true
        } else {
            LivePreview.stop()
        }
        this.items = items
        this.index = index.coerceIn(0, items.size - 1)
        this.groupName = groupName
        version++
        context.startActivity(Intent(context, PlayerActivity::class.java))
    }

    /** Abre já com [partial] e troca pela categoria completa assim que carregar (para ▲▼ funcionar em tudo). */
    fun startLoadingGroup(context: Context, partial: List<Entry>, index: Int, loader: suspend () -> List<Entry>) {
        start(context, partial, index)
        val mine = version
        val url = partial.getOrNull(index)?.url
        MainScope().launch {
            val full = runCatching { loader() }.getOrNull() ?: return@launch
            val i = full.indexOfFirst { it.url == url }
            if (version == mine && i >= 0) {
                items = full
                this@PlaybackQueue.index = i
                version++
            }
        }
    }
}

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    /** Ao vivo: o player é o da prévia ([LiveSession]); ao sair, os ouvintes saem e o vídeo continua na prévia. */
    private var sharedLive = false
    private var analyticsListener: androidx.media3.exoplayer.analytics.AnalyticsListener? = null
    private var playerListener: Player.Listener? = null
    /** Na abertura, o canal que já está tocando na prévia é aproveitado (uma vez só). */
    private var adoptOnce = true
    private lateinit var playerView: PlayerView
    private lateinit var infoPanel: LinearLayout
    private lateinit var infoLogo: android.widget.ImageView
    private lateinit var infoNumber: TextView
    private lateinit var infoTitle: TextView
    private lateinit var infoNow: TextView
    private lateinit var infoNext: TextView
    private lateinit var loadingBox: LinearLayout
    private lateinit var loadingText: TextView
    /** Linha de baixo do "Carregando": qual fonte está sendo aberta. */
    private lateinit var toast: TextView
    private lateinit var controls: PlayerControls
    private var btnPlay: TextView? = null
    private var btnSource: TextView? = null
    private var btnVersion: TextView? = null
    private var btnFav: TextView? = null
    private var firstButton: View? = null

    private val handler = Handler(Looper.getMainLooper())
    private val hideInfo = Runnable { if (zapIndex < 0) infoPanel.visibility = View.GONE }
    private val hideToast = Runnable { toast.visibility = View.GONE }
    // com um painel aberto (ex.: "Continuar de..."), o aviso de carregando não aparece por cima do título dele
    private val showLoading = Runnable { if (!controls.panelVisible) loadingBox.visibility = View.VISIBLE }
    /** Carregando no meio do vídeo (depois de um pulo, ou o servidor segurou um pouco): só um círculo pequeno. */
    private lateinit var miniSpinner: View
    private val showMiniSpinner = Runnable { if (!controls.panelVisible && !controls.visible) miniSpinner.visibility = View.VISIBLE }
    private val stallCheck = Runnable { onStall() }

    /**
     * Vigia de imagem congelada: algumas fontes dizem que estão tocando, mas a imagem para e não volta.
     * A cada 2 s confere se o vídeo andou; se ficar 8 s parado, troca de fonte sozinho.
     */
    private var lastPos = -1L
    private var lastFrames = -1
    private var frozenFor = 0L
    private val freezeWatch = object : Runnable {
        override fun run() {
            val exo = player
            val state = exo?.playbackState
            if (exo != null && exo.playWhenReady && !reconnecting) {
                if (isLive) {
                    liveWatch(exo)
                } else if (state == Player.STATE_READY) {
                    // só a posição decide: o contador de quadros não é confiável em todas as TVs
                    val pos = exo.currentPosition
                    if (lastPos >= 0 && pos == lastPos) frozenFor += 2000 else if (frozenFor > 0 || lastPos >= 0) frozenFor = 0
                    lastPos = pos
                } else {
                    frozenFor = 0
                }
                if (!isLive && frozenFor >= 8000) {
                    frozenFor = 0
                    android.util.Log.w("MinhaTV", "player: imagem parada (estado $state), reconectando")
                    reconnect("O vídeo travou, reconectando…")
                }
            } else {
                frozenFor = 0
            }
            handler.postDelayed(this, 2000)
        }
    }

    /** Evita que o vigia e o fim da transmissão reconectem duas vezes ao mesmo tempo. */
    private var reconnecting = false
    /** Se a fonte atual já chegou a tocar (para saber se o erro foi na abertura). */
    private var readyOnce = false
    /** Alguma fonte deste canal já mostrou imagem (então erro depois é sessão vencida, não canal morto). */
    private var sourcePlayed = false
    private var markedWorking: String? = null
    private var reopenFails = 0
    private var wraps = 0
    @Volatile private var lastReopenAt = 0L
    private var lastReconnectAt = 0L
    private var limitRetried = false
    private val liveEnds = ArrayDeque<Long>()

    // ---- Ao vivo, regras copiadas do player do Saimo TV ----
    /** Reaberturas seguidas da mesma fonte (máx. 8). Zera quando fica pronto ou o vídeo anda. */
    private var sameReopens = 0
    /** Última vez que o canal estava tocando (pronto ou posição andando). */
    private var lastPlayingAt = 0L
    /** Já apareceu a primeira imagem desta fonte. */
    private var firstFrame = false

    /** Filme/série tocando em modo túnel (ver Repository.smoothVod). */
    private var tunnelOn = false

    /** Liga/desliga o modo túnel. Só em filme/série, a 1x (o túnel não aceita outra velocidade). */
    private fun setTunnel(on: Boolean) {
        val sel = player?.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector ?: return
        tunnelOn = on
        sel.setParameters(sel.buildUponParameters().setTunnelingEnabled(on))
        android.util.Log.i("MinhaTV", "player: modo túnel ${if (on) "ligado" else "desligado"}")
    }

    private fun wantTunnel() = !isLive && Repository.smoothVod && !Repository.tunnelBroken &&
        (player?.playbackParameters?.speed ?: 1f) == 1f

    /** O túnel não deu imagem (ou deu erro de vídeo): desliga de vez nesta TV e reabre a mesma fonte, do mesmo ponto. */
    private fun tunnelFailed(why: String): Boolean {
        if (!tunnelOn || firstFrame) return false
        android.util.Log.w("MinhaTV", "player: modo túnel sem imagem ($why), desligando nesta TV")
        Repository.tunnelBroken = true
        setTunnel(false)
        val pos = player?.currentPosition ?: 0L
        playing?.let { playSource(it, resume = false); if (pos > 0) player?.seekTo(pos) } ?: play(index)
        return true
    }

    /** 8 s com o som tocando e sem nenhuma imagem: o túnel não funciona nesta TV. */
    private val tunnelCheck = Runnable {
        if (tunnelOn && !firstFrame && !isFinishing && player?.playbackState == Player.STATE_READY) tunnelFailed("8 s sem imagem")
    }
    /** Rodadas em que todas as fontes falharam (máx. 6, espera min(1,6^n s, 15 s)). */
    private var rounds = 0
    private var livePos = -1L
    private var liveStillMs = 0L
    private val tlWindow = androidx.media3.common.Timeline.Window()

    /** Bytes de vídeo que chegaram da internet (para saber se o servidor está respondendo, mesmo devagar). */
    private val bytesIn = java.util.concurrent.atomic.AtomicLong()
    private val transfer = object : androidx.media3.datasource.TransferListener {
        override fun onTransferInitializing(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, net: Boolean) {}
        override fun onTransferStart(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, net: Boolean) {}
        override fun onBytesTransferred(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, net: Boolean, n: Int) { if (net) bytesIn.addAndGet(n.toLong()) }
        override fun onTransferEnd(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, net: Boolean) {}
    }
    private var firstWaitStart = 0L
    private var stallBytes = 0L
    private var stallExtends = 0
    private var bytesAtCheck = 0L
    /** Filme/série: rodadas extras quando nenhuma fonte abriu sem erro claro (servidor lento, não morto). */
    private var vodRounds = 0

    /** Ao vivo: 12 s sem a primeira imagem vai para a próxima fonte. Filme: 20 s (35 s na 2ª rodada),
     *  e enquanto o vídeo estiver chegando continua esperando, até 45 s (60 s na 2ª rodada). */
    private val firstFrameWatch: Runnable = Runnable {
        if (firstFrame || isFinishing) return@Runnable
        if (isLive) {
            android.util.Log.w("MinhaTV", "player: 12 s sem imagem, próxima fonte")
            nextOrRound(frozen = true)
        } else {
            val waited = System.currentTimeMillis() - firstWaitStart
            val now = bytesIn.get()
            val arriving = now > bytesAtCheck
            bytesAtCheck = now
            val limit = if (vodRounds > 0) 60_000L else 45_000L
            if (arriving && waited < limit) {
                android.util.Log.w("MinhaTV", "player: filme ${waited / 1000} s sem imagem, mas o vídeo está chegando: espera mais")
                loadingText.text = "Ainda carregando…"
                loadingBox.visibility = View.VISIBLE
                handler.postDelayed(firstFrameWatch, 5_000L)
                return@Runnable
            }
            android.util.Log.w("MinhaTV", "player: filme ${waited / 1000} s sem imagem, próxima fonte")
            if (!nextSource(frozen = true)) vodRetryOrGiveUp("Não foi possível abrir este conteúdo.")
        }
    }

    /** Filme/série: acabaram as fontes sem erro claro. Tenta todas mais uma vez, com mais paciência, antes de desistir. */
    private fun vodRetryOrGiveUp(message: String) {
        if (vodRounds >= 1 || sources.isEmpty()) { android.util.Log.w("MinhaTV", "player: $message"); showErrorCard(); return }
        vodRounds++
        android.util.Log.w("MinhaTV", "player: nenhuma fonte abriu, tentando todas de novo com mais tempo")
        loadingText.text = "Carregando…"
        loadingBox.visibility = View.VISIBLE
        val mine = index
        handler.postDelayed({
            if (index != mine || isFinishing) return@postDelayed
            sourceIndex = -1
            retries = 0
            if (!nextSource()) showErrorCard()
        }, 2_000L)
    }
    /** Filme/série: quantas vezes já reabriu na mesma posição depois de ter tocado (máx. 3). */
    private var vodReprepares = 0

    /** A cada 2 s: se deveria estar tocando e a posição não andou mais de 0,5 s por 12 s, reabre a mesma fonte. */
    private fun liveWatch(exo: ExoPlayer) {
        if (!firstFrame) return // quem cuida da abertura é o vigia da primeira imagem
        // fonte .ts em pedaços: já pede o próximo antes de acabar; imagem empacada no fim ou congelada com som, reabre
        if (LiveSession.emenda.conferir(exo) == EmendaAoVivo.Acao.REABRIR) {
            livePos = -1L; liveStillMs = 0
            if (!reopenSame("O vídeo travou, reconectando…")) nextOrRound(frozen = true)
            return
        }
        val tl = exo.currentTimeline
        val offset = if (tl.isEmpty) 0L else tl.getWindow(exo.currentMediaItemIndex, tlWindow).positionInFirstPeriodMs.coerceAtLeast(0)
        val pos = exo.currentPosition + offset
        if (livePos < 0 || pos - livePos > 500) {
            if (livePos >= 0) { sameReopens = 0; lastPlayingAt = System.currentTimeMillis() }
            livePos = pos; liveStillMs = 0
            return
        }
        liveStillMs += 2000
        if (liveStillMs >= 12_000) {
            liveStillMs = 0
            android.util.Log.w("MinhaTV", "player: imagem parada 12 s, reabrindo a mesma fonte")
            if (!reopenSame("O vídeo travou, reconectando…")) nextOrRound(frozen = true)
        }
    }

    /** Reabre a mesma fonte do zero: as 3 primeiras na hora, depois com uma pequena espera ([LiveBackoff]). Devolve false se já tentou 8 vezes seguidas. */
    private fun reopenSame(message: String, httpCode: Int = 0): Boolean {
        if (sameReopens >= 8) return false
        sameReopens++
        val waitMs = dev.guisousa.minhatv.core.LiveBackoff.delayMs(sameReopens, httpCode)
        android.util.Log.w("MinhaTV", "player: reabrindo a mesma fonte ($sameReopens de 8) em ${waitMs}ms")
        loadingText.text = message
        loadingBox.visibility = View.VISIBLE
        val src = playing ?: current
        val mine = index
        handler.postDelayed({ if (!isFinishing && index == mine) playSource(src, resume = false) }, waitMs)
        return true
    }

    /** Próxima fonte; se acabaram, nova rodada desde a primeira com espera min(1,6^n s, 15 s), até 6 rodadas. */
    private fun nextOrRound(frozen: Boolean) {
        sameReopens = 0
        if (nextSource(frozen)) return
        if (rounds >= 6) {
            android.util.Log.w("MinhaTV", "player: canal não abriu em nenhuma fonte")
            showErrorCard()
            return
        }
        rounds++
        val wait = (Math.pow(1.6, rounds.toDouble()) * 1000).toLong().coerceAtMost(15_000L)
        android.util.Log.w("MinhaTV", "player: todas as fontes falharam, rodada $rounds de 6 em ${wait}ms")
        loadingText.text = "Canal instável, tentando de novo em ${(wait + 999) / 1000} s"
        loadingBox.visibility = View.VISIBLE
        val mine = index
        handler.postDelayed({
            if (index != mine || isFinishing) return@postDelayed
            sourceIndex = -1
            if (!nextSource(frozen)) playSource(current, resume = false)
        }, wait)
    }

    /**
     * Abre a fonte de novo do zero (conexão nova). Se a mesma fonte cair 3 vezes em 1 minuto,
     * passa para a próxima; se não houver outra, volta para a primeira.
     */
    private fun reconnect(message: String) {
        val now = System.currentTimeMillis()
        liveEnds.addLast(now)
        while (liveEnds.isNotEmpty() && now - liveEnds.first() > 60_000) liveEnds.removeFirst()
        if (liveEnds.size >= 3) {
            liveEnds.clear()
            if (nextSource(frozen = true)) return
            if (sources.size > 1) { sourceIndex = -1; if (nextSource(frozen = true)) return }
        }
        reconnecting = true
        lastReconnectAt = now
        loadingText.text = message
        loadingBox.visibility = View.VISIBLE
        val src = playing ?: current
        handler.postDelayed({ reconnecting = false; playSource(src, resume = !isLive) }, 300)
    }

    private var items: List<Entry> = emptyList()
    private var index = 0
    private var queueVersion = 0
    /** Nome da lista que ▲▼ percorrem (ver PlaybackQueue.groupName). */
    private var groupName: String? = null

    /** Fonte tocando agora: o próprio item ou uma alternativa (mesmo nome em outra lista). */
    private var playing: Entry? = null
    private var sources: List<Entry> = emptyList()
    private var sourceIndex = 0
    /** Última fonte que já foi marcada como boa (para marcar uma vez só). */
    private var sourcesJob: Job? = null
    private var retries = 0

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val current get() = items[index]
    private val isLive get() = current.type == ContentType.LIVE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        items = PlaybackQueue.items
        index = PlaybackQueue.index
        queueVersion = PlaybackQueue.version
        groupName = PlaybackQueue.groupName
        if (items.isEmpty()) { finish(); return }
        buildViews()

        // ao vivo: o MESMO player da prévia (abrir o canal que já está na prévia só amplia o vídeo, sem recarregar;
        // voltar devolve ele para a prévia). Filme/série: um player próprio, liberado ao sair.
        val live = items[index].type == ContentType.LIVE
        sharedLive = live
        val exo = if (live) LiveSession.player(this).also { LiveSession.fullscreen = true } else buildPlayer(this, live = false)
        player = exo
        if (wantTunnel()) setTunnel(true)
        analyticsListener = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, dropped: Int, elapsedMs: Long) {
                android.util.Log.w("MinhaTV", "player: $dropped quadros perdidos em ${elapsedMs}ms")
            }
            override fun onVideoInputFormatChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, d: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                matchFrameRate(f.frameRate)
                android.util.Log.w("MinhaTV", "player: vídeo ${f.width}x${f.height} ${f.frameRate} fps ${f.sampleMimeType}")
            }
            override fun onLoadError(
                t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                info: androidx.media3.exoplayer.source.LoadEventInfo,
                data: androidx.media3.exoplayer.source.MediaLoadData,
                error: java.io.IOException,
                wasCanceled: Boolean,
            ) {
                val kind = when (data.dataType) {
                    C.DATA_TYPE_MANIFEST -> "playlist"
                    C.DATA_TYPE_MEDIA -> "pedaço de vídeo"
                    C.DATA_TYPE_MEDIA_INITIALIZATION -> "início do vídeo"
                    else -> "tipo ${data.dataType}"
                }
                val code = (error as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
                android.util.Log.w("MinhaTV", "player: falha ao baixar $kind (http=$code ${error.javaClass.simpleName})")
            }
            override fun onTracksChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, tracks: androidx.media3.common.Tracks) {
                fun count(type: Int) = tracks.groups.filter { it.type == type }.sumOf { it.length }
                val p = playing ?: current
                android.util.Log.i("MinhaTV", "player: faixas de áudio ${count(C.TRACK_TYPE_AUDIO)}, legendas ${count(C.TRACK_TYPE_TEXT)} · versão escolhida ${Repository.versionFor(current)}, versão do item ${Repository.versionOf(p) ?: "?"}")
            }

            override fun onPlaybackStateChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, state: Int) {
                if (state == Player.STATE_BUFFERING) android.util.Log.w("MinhaTV", "player: carregando (buffer)")
            }
        }
        exo.addAnalyticsListener(analyticsListener!!)
        player = exo
        playerView.player = exo
        if (live) LiveSession.onPreview = false // a imagem agora é desenhada aqui
        playerListener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = handleError(error)

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                updateTrackButtons()
            }

            // passou para o próximo pedaço da fonte .ts: limpa a fila e recomeça a conta da imagem parada
            // (a posição volta a zero no pedaço novo, o vigia acharia que o vídeo voltou no tempo)
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!isLive) return
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) return
                val exo = player ?: return
                LiveSession.emenda.aposTroca(exo)
                livePos = -1L; liveStillMs = 0
            }

            override fun onRenderedFirstFrame() {
                firstFrame = true
                handler.removeCallbacks(firstFrameWatch)
            }

            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        // já estava tocando esta fonte (pulo, buffer no meio): círculo discreto, sem caixa nem texto.
                        // A caixa "Abrindo…" só aparece antes da 1ª imagem ou ao trocar de fonte.
                        if (readyOnce) handler.postDelayed(showMiniSpinner, 300) else handler.postDelayed(showLoading, 400)
                        handler.removeCallbacks(stallCheck)
                        if (!isLive) { stallBytes = bytesIn.get(); handler.postDelayed(stallCheck, 12_000) }
                    }
                    Player.STATE_READY -> {
                        retries = 0
                        limitRetried = false
                        readyOnce = true
                        stallExtends = 0
                        sourcePlayed = true
                        playing?.url?.let { if (it != markedWorking) { markedWorking = it; SourceHealth.markWorking(it); } }
                        reopenFails = 0
                        wraps = 0
                        sameReopens = 0
                        rounds = 0
                        lastPlayingAt = System.currentTimeMillis()
                        hideLoading()
                        hideErrorCard()
                    }
                    Player.STATE_ENDED -> {
                        if (exo.mediaItemCount == 0) return
                        if (isLive) {
                            // o servidor encerrou a transmissão: ao vivo não tem fim, então reconecta na hora
                            android.util.Log.w("MinhaTV", "player: transmissão ao vivo encerrada pelo servidor, reconectando")
                            if (!reopenSame("Reconectando…")) nextOrRound(frozen = true)
                        } else {
                            hideLoading()
                            saveResume()
                            onVodEnded()
                        }
                    }
                    Player.STATE_IDLE -> hideLoading()
                }
            }
        }
        exo.addListener(playerListener!!)
        play(index)
        playerView.requestFocus()
        handler.postDelayed(freezeWatch, 4000)
    }

    // ---------------- Interface ----------------

    private fun buildViews() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView = PlayerView(this).apply {
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            useController = false
            keepScreenOn = true
            // sempre começa no formato original do vídeo
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            subtitleView?.apply {
                setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.15f)
                setStyle(CaptionStyleCompat(Color.WHITE, 0x99000000.toInt(), Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, Typeface.DEFAULT_BOLD))
            }
        }
        root.addView(playerView, match())

        // painel de informações do canal (parte de baixo)
        infoPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // mesmo degradê e margens da barra do player (visual W4): faixa e controles são a mesma tela
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xF0000000.toInt(), 0xB3000000.toInt(), 0x00000000))
            setPadding(dp(48), dp(120), dp(48), dp(32))
            visibility = View.GONE
        }
        // faixa do canal: logo à esquerda, número, nome, "Agora" e "A seguir" (também usada ao trocar com ▲▼)
        val infoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // logo num quadro de vidro arredondado, como os cartões de canal do resto do app
        infoLogo = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply { setColor(0xC2111216.toInt()); setStroke(dp(1), 0x14FFFFFF); cornerRadius = dp(16).toFloat() }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            visibility = View.GONE
        }
        infoRow.addView(infoLogo, LinearLayout.LayoutParams(dp(132), dp(80)).apply { marginEnd = dp(20) })
        val infoTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // mesmas letras do topo dos controles: linha pequena, título 26 negrito, programação clara
        infoNumber = text(13f, 0xB8EBEBF5.toInt())
        infoTitle = text(26f, 0xFFF5F5F7.toInt(), bold = true)
        infoNow = text(15f, 0xFFF5F5F7.toInt())
        infoNext = text(14f, 0x73EBEBF5)
        infoTexts.addView(infoNumber)
        listOf(infoTitle to 2, infoNow to 6, infoNext to 4).forEach { (v, top) ->
            infoTexts.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
        }
        infoRow.addView(infoTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        infoPanel.addView(infoRow)
        root.addView(infoPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        controls = PlayerControls(this, root)

        // "Abrindo <título>…" no meio da tela (domínio e formato só no painel da Fonte)
        // sem caixa à parte: o círculo e o texto ficam no meio da própria tela do player, e
        // avisam os controles para tirarem os botões do meio enquanto carrega (uma tela só)
        loadingBox = object : LinearLayout(this) {
            override fun setVisibility(v: Int) {
                super.setVisibility(v)
                if (::controls.isInitialized) controls.loading = v == View.VISIBLE
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(dp(36), dp(24), dp(36), dp(22))
            addView(SpinnerView(this@PlayerActivity), LinearLayout.LayoutParams(dp(60), dp(60)))
        }
        loadingText = text(16f, 0xB8EBEBF5.toInt()).apply {
            setShadowLayer(dp(6).toFloat(), 0f, 0f, 0xCC000000.toInt())
            maxLines = 1
            setSingleLine(true)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
            text = "Carregando…"
        }
        loadingBox.addView(loadingText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(loadingBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        // círculo pequeno, sem fundo nem texto: carregando depois de um pulo ou no meio do vídeo
        miniSpinner = SpinnerView(this).apply { visibility = View.GONE; alpha = 0.85f }
        root.addView(miniSpinner, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))

        // avisos curtos (canto superior)
        toast = text(15f, Color.WHITE).apply {
            background = GradientDrawable().apply { setColor(0xE6111216.toInt()); setStroke(dp(1), 0x26FFFFFF); cornerRadius = dp(14).toFloat() }
            setPadding(dp(18), dp(10), dp(18), dp(10))
            visibility = View.GONE
        }
        toast.maxLines = 3
        root.addView(toast, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            setMargins(dp(320), dp(88), dp(40), 0)
        })
        buildNextCard(root)
        buildErrorCard(root)
        setContentView(root)
    }

    private fun text(sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        setTextColor(color)
        textSizeUi(sp)
        typeface = if (bold) interBold else interRegular
        maxLines = 2
    }

    // Inter, a mesma fonte do resto do app (se falhar, fica a do sistema)
    private val interBold: Typeface by lazy { runCatching { androidx.core.content.res.ResourcesCompat.getFont(this, dev.guisousa.minhatv.R.font.inter_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD }
    private val interRegular: Typeface by lazy { runCatching { androidx.core.content.res.ResourcesCompat.getFont(this, dev.guisousa.minhatv.R.font.inter_regular) }.getOrNull() ?: Typeface.DEFAULT }

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    /** A faixa do canal foi aberta por uma tecla (VOLTAR só esconde ela); false = a que aparece sozinha ao abrir o canal. */
    private var infoManual = false

    /** Nome da lista do canal: a de onde foi aberto (ex.: "Principais") ou a categoria dele. */
    private fun listName(e: Entry) = groupName ?: e.group

    /** Faixa do canal [e] (posição [pos] na lista): logo, número, nome, "Agora" e "A seguir". */
    private fun showInfo(ms: Long = 5000, e: Entry = current, pos: Int = index, manual: Boolean = true) {
        infoManual = manual
        val now = System.currentTimeMillis()
        val epg = Repository.epg.value
        val live = e.type == ContentType.LIVE
        infoNumber.text = if (live) "${pos + 1} · ${listName(e)}" else e.group
        infoTitle.text = e.name
        val cur = if (live) epg.current(e, now) else null
        val next = if (live) epg.next(e, now) else null
        infoNow.text = cur?.let { "Agora · ${it.title}  (${timeFmt.format(Date(it.start))} – ${timeFmt.format(Date(it.stop))})" } ?: ""
        infoNow.visibility = if (cur != null) View.VISIBLE else View.GONE
        val extra = mutableListOf<String>()
        next?.let { extra += "A seguir · ${timeFmt.format(Date(it.start))}  ${it.title}" }
        if (Repository.isFavorite(e.url)) extra += "Na Minha lista"
        infoNext.text = extra.joinToString("\n")
        infoNext.visibility = if (extra.isEmpty()) View.GONE else View.VISIBLE
        val logo = e.logo?.takeIf { it.isNotBlank() && live }
        if (logo != null) { infoLogo.load(logo); infoLogo.visibility = View.VISIBLE } else { infoLogo.setImageDrawable(null); infoLogo.visibility = View.GONE }
        infoPanel.visibility = View.VISIBLE
        handler.removeCallbacks(hideInfo)
        handler.postDelayed(hideInfo, ms)
    }

    private fun notice(text: String, ms: Long = 3000) {
        toast.text = text
        toast.visibility = View.VISIBLE
        handler.removeCallbacks(hideToast)
        handler.postDelayed(hideToast, ms)
    }

    private fun hideLoading() {
        handler.removeCallbacks(showLoading)
        handler.removeCallbacks(showMiniSpinner)
        handler.removeCallbacks(stallCheck)
        loadingBox.visibility = View.GONE
        miniSpinner.visibility = View.GONE
        // antes de tocar: "Abrindo <título>…"; depois, um carregando no meio do vídeo
        loadingText.text = if (readyOnce) "Carregando…" else "Abrindo ${items.getOrNull(index)?.name ?: ""}…"
    }

    // ---------------- Reprodução ----------------

    private fun play(i: Int) {
        saveResume()
        syncQueue()
        index = ((i % items.size) + items.size) % items.size
        retries = 0
        sourcePlayed = false; reopenFails = 0; wraps = 0; sameReopens = 0; rounds = 0; lastPlayingAt = 0L; vodReprepares = 0; vodRounds = 0
        readyOnce = false
        handler.removeCallbacks(zapTune); zapIndex = -1
        cancelSeekTarget()
        hideNextCard()
        hideErrorCard()
        val e = current
        Repository.addRecent(e)
        if (isLive) Repository.lastChannelUrl = e.url
        sourcesJob?.cancel()
        // abriu o canal que já está tocando na prévia: continua o mesmo vídeo (sem parar nem carregar de novo)
        val adopt = adoptOnce && isLive && LiveSession.isPlaying(e.url)
        adoptOnce = false
        if (!adopt) player?.stop()
        loadingText.text = "Abrindo ${e.name}…"
        if (!e.url.startsWith("v2:")) {
            sources = listOf(e)
            sourceIndex = 0
            playSource(e, resume = true)
        } else {
            // as fontes (links reais, já em ordem e com a versão escolhida primeiro) vêm do catálogo
            sources = emptyList()
            sourceIndex = 0
            playing = null
            if (adopt) adoptPreview() else loadingBox.visibility = View.VISIBLE
        }
        setupControls()
        if (isLive) showInfo(manual = false) else { infoPanel.visibility = View.GONE; showControls() }
        if (!e.url.startsWith("v2:")) return
        val wanted = index
        sourcesJob = lifecycleScope.launch {
            val list = runCatching { Repository.sources(e) }.getOrDefault(emptyList())
            if (index != wanted) return@launch
            if (list.isEmpty()) {
                android.util.Log.w("MinhaTV", "player: sem fonte para ${e.url} (sem internet ou saiu do catálogo)")
                showErrorCard()
                return@launch
            }
            sources = list
            sourceIndex = 0
            if (adopt) {
                // a fonte que a prévia está tocando passa a ser a atual (as outras ficam de reserva)
                sourceIndex = list.indexOfFirst { it.url == LiveSession.sourceUrl }.coerceAtLeast(0)
                playing = list[sourceIndex]
                usingHlsVariant = LiveSession.playedUrl != null && LiveSession.playedUrl != LiveSession.sourceUrl
                updateButtons()
                return@launch
            }
            playSource(list[0], resume = true)
            updateButtons()
            // filme/série: a versão escolhida (Dublado/Legendado) não existe: avisa em vez de trocar calado
            if (!isLive) {
                val want = Repository.versionFor(e)
                val have = list.map { Repository.versionOrDub(it) }.toSet()
                if (want !in have) {
                    notice("Não tem a versão ${Repository.versionName(want)} deste título. Está tocando ${Repository.versionName(have.first())}.", 7000)
                }
            }
        }
    }

    /** Formato que está tocando agora (só no painel da Fonte, nunca na mensagem principal). */
    private fun formatName(): String {
        if (usingHlsVariant) return "HLS"
        val p = (playing?.url ?: "").lowercase().substringBefore('?')
        return when {
            p.endsWith(".m3u8") || p.contains("/hls/") -> "HLS"
            p.endsWith(".mpd") -> "DASH"
            p.endsWith(".mp4") -> "MP4"
            p.endsWith(".mkv") -> "MKV"
            else -> "TS"
        }
    }

    /**
     * Links em que o .ts direto não abriu: usa a versão HLS (.m3u8) do canal.
     * O ao vivo vai primeiro pelo .ts, como os apps de IPTV (TiviMate, Smarters): é uma conexão só e contínua.
     * No HLS o servidor manda cada atualização da lista para uma máquina diferente, cada uma num ponto da
     * transmissão: a imagem "voltava no tempo" e ficava piscando o carregando em jogo com muita gente.
     */
    private val tsFailed = HashSet<String>()
    private var usingHlsVariant = false

    /**
     * Leitor de .ts. Sem FLAG_DETECT_ACCESS_UNITS (igual ao celular): ele fazia o leitor "adivinhar" onde cada
     * quadro começa e, nos pacotes emendados, errava e a imagem engasgava; aceitar quadro-chave fora do padrão basta.
     */
    private fun leitorTs() = androidx.media3.extractor.DefaultExtractorsFactory().setTsExtractorFlags(
        androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES,
    )

    /** http://host/live/user/pass/123.ts ou http://host/user/pass/123 -> http://host/live/user/pass/123.m3u8 */
    private fun hlsVariant(url: String): String? {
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

    /** Herdou o vídeo da prévia: já está tocando, então nada de "Abrindo…" nem vigia da primeira imagem. */
    private fun adoptPreview() {
        val exo = player ?: return
        firstFrame = true
        sourcePlayed = true
        readyOnce = exo.playbackState == Player.STATE_READY
        lastPos = -1L; lastFrames = -1; frozenFor = -4000
        livePos = -1L; liveStillMs = 0
        exo.playWhenReady = true
        hideLoading()
        android.util.Log.i("MinhaTV", "player: continuando o vídeo da prévia (${LiveSession.playedUrl})")
    }

    private fun playSource(src: Entry, resume: Boolean) {
        handler.removeCallbacks(tunnelCheck)
        if (tunnelOn) handler.postDelayed(tunnelCheck, 8_000)
        // item do catálogo (v2:...) não é link: toca a primeira fonte dele (ou busca as fontes de novo)
        if (src.url.startsWith("v2:")) {
            val first = sources.firstOrNull()
            if (first == null) play(index) else playSource(first, resume)
            return
        }
        val exo = player ?: return
        playing = src
        lastPos = -1L; lastFrames = -1; frozenFor = -4000 // dá uns segundos para começar
        readyOnce = false
        firstFrame = false
        livePos = -1L; liveStillMs = 0
        handler.removeCallbacks(firstFrameWatch)
        firstWaitStart = System.currentTimeMillis()
        bytesAtCheck = bytesIn.get()
        handler.postDelayed(firstFrameWatch, if (isLive) 12_000L else if (vodRounds > 0) 35_000L else 20_000L)
        // conexão igual à do Saimo: OkHttp, UA do Safari (se a lista não definir outro) e Accept */*
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(PlayerHttp.client)
            .setUserAgent(src.userAgent ?: PlayerHttp.SAFARI_UA)
            .setDefaultRequestProperties(buildMap {
                put("Accept", "*/*")
                src.referrer?.let { put("Referer", it) }
            })
        // ao vivo de servidor Xtream: toca a versão HLS (.m3u8) do mesmo canal, como os apps de IPTV.
        // O .ts direto é cortado pelo servidor a cada poucos segundos; se o HLS não abrir, volta para o .ts.
        val hls = if (isLive && tsFailed.contains(src.url)) hlsVariant(src.url) else null
        usingHlsVariant = hls != null
        val url = hls ?: src.url
        val path = url.lowercase().substringBefore('?')
        // ao vivo em .ts direto: costura os pacotes que o servidor manda repetidos/sobrepostos (ver CosturaTs);
        // sem isso a imagem dava um tranco a cada ~4 s. HLS/DASH já vêm em pedaços certos.
        val costurar = isLive && hls == null && !path.endsWith(".m3u8") && !path.endsWith(".m3u") && !path.endsWith(".mpd")
        val rede = StableRedirectDataSource.Factory(http)
        val base = DefaultDataSource.Factory(this, if (costurar) CosturaTs.Factory(rede) else rede).setTransferListener(transfer)
        // ao vivo: playlist que dá 404/403/410 não volta repetindo o mesmo endereço (é link com prazo).
        // Desiste na hora para reabrir o canal pelo link original, em vez de ficar ~24 s tentando com a tela parada.
        val retry404 = object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val code = (info.exception as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
                if (isLive && code != null && code in 400..499 && info.mediaLoadData.dataType == C.DATA_TYPE_MANIFEST) return C.TIME_UNSET
                // versão HLS que o servidor não consegue montar (502/503 do outro lado): volta logo para o .ts, sem ~14 s de tentativas
                if (hls != null && !firstFrame && code != null && code >= 500 && info.mediaLoadData.dataType == C.DATA_TYPE_MANIFEST) return C.TIME_UNSET
                // filme/série: link que dá 404/403 não volta; desiste na hora para ir à próxima fonte (antes: ~15 s de tela preta)
                if (!isLive && code != null && code in 400..499) return C.TIME_UNSET
                return super.getRetryDelayMsFor(info)
            }
        }
        val factory = DefaultMediaSourceFactory(base, leitorTs()).setLoadErrorHandlingPolicy(retry404)
        val item = MediaItem.Builder()
            .setUri(url)
            .apply {
                // ao vivo: sem atraso fixo (igual ao Saimo), quem decide é a própria playlist;
                // só nunca desacelera e acelera no máximo 4% para alcançar o vivo
                if (isLive) setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1.0f).setMaxPlaybackSpeed(1.04f).build(),
                )
            }

            .setMediaMetadata(MediaMetadata.Builder().setTitle(src.name).build())
            .apply {
                when {
                    path.endsWith(".m3u8") -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    path.endsWith(".mpd") -> setMimeType(MimeTypes.APPLICATION_MPD)
                }
            }
            .build()
        if (isLive) LiveSession.emenda.zerar { factory.createMediaSource(item) }
        exo.setMediaSource(factory.createMediaSource(item))
        exo.prepare()
        if (isLive) LiveSession.loaded(current.url, src.url, url)
        var ask = false
        if (resume && !isLive) {
            val pos = Repository.getResume(current.url)
            if (pos > 0) { exo.seekTo(pos); ask = true }
        }
        exo.playWhenReady = !ask
        if (ask) askResume(Repository.getResume(current.url))
        handler.postDelayed(showLoading, 400)
        updateButtons()
    }

    private fun handleError(error: PlaybackException) {
        val exo = player ?: return
        if (isLive) { handleLiveError(error); return }
        if (error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED &&
            tunnelFailed(error.errorCodeName)) return
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            exo.seekToDefaultPosition(); exo.prepare(); return
        }
        // link morto (403/404/410, arquivo não existe, formato inválido): vai direto para a próxima fonte
        val http = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        val dead = http in setOf(404, 410) ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && (http == null || http in 400..499) ||
            error.errorCode in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
        android.util.Log.w("MinhaTV", "player: erro ${error.errorCodeName} http=$http morto=$dead")
        // já estava tocando: reabre na mesma posição até 3 vezes, depois tenta outra fonte (igual ao Saimo)
        if (readyOnce) {
            if (vodReprepares < 3) {
                vodReprepares++
                android.util.Log.w("MinhaTV", "player: erro no meio do filme, reabrindo na mesma posição ($vodReprepares de 3)")
                loadingText.text = "Reconectando…"
                loadingBox.visibility = View.VISIBLE
                handler.postDelayed({ player?.prepare() }, 1000)
                return
            }
            if (nextSource()) return
            showErrorCard()
            return
        }
        // ao vivo que já estava tocando e dá qualquer erro (404, playlist estranha, rede): é sessão vencida
        // no servidor, não canal morto. Reabre a MESMA fonte do zero. Só troca de fonte se a reabertura
        // falhar duas vezes seguidas antes de mostrar imagem.
        if (isLive && (readyOnce || (sourcePlayed && reopenFails < 2))) {
            if (!readyOnce) reopenFails++
            android.util.Log.w("MinhaTV", "player: erro no meio do ao vivo (${error.errorCodeName}), reabrindo a mesma fonte (tentativa ${reopenFails + 1})")
            loadingText.text = "Reconectando…"
            loadingBox.visibility = View.VISIBLE
            val src = playing ?: current
            handler.postDelayed({ playSource(src, resume = false) }, if (reopenFails == 0) 300L else 1500L)
            return
        }
        // a versão HLS não abriu: tenta o link original (.ts) antes de qualquer outra coisa
        if (isLive && !usingHlsVariant && !readyOnce && playing?.let { it.url !in tsFailed && hlsVariant(it.url) != null } == true) {
            playing?.let { tsFailed += it.url; android.util.Log.w("MinhaTV", "player: .ts não abriu (${error.errorCodeName}), tentando o HLS"); playSource(it, resume = false) }
            return
        }
        // recusa (401/403) logo depois de reconectar: é o limite de telas do servidor contando a conexão velha.
        // Espera e tenta de novo, sem marcar a fonte como quebrada.
        val justReconnected = System.currentTimeMillis() - maxOf(lastReopenAt, lastReconnectAt) < 15_000
        if (http in setOf(401, 403) && justReconnected && !limitRetried) {
            limitRetried = true
            loadingText.text = "Reconectando…"
            loadingBox.visibility = View.VISIBLE
            handler.postDelayed({ playing?.let { playSource(it, resume = false) } }, 2500)
            return
        }
        if (dead) {
            if (nextSource()) return
            if (isLive) { retryFromStart(); return }
            android.util.Log.w("MinhaTV", "player: fora do ar em todas as fontes")
            showErrorCard()
            return
        }
        if (retries < 2) {
            retries++
            loadingText.text = "Reconectando…"
            loadingBox.visibility = View.VISIBLE
            handler.postDelayed({ player?.prepare() }, 1200L * retries)
            return
        }
        if (nextSource()) return
        if (isLive) { retryFromStart(); return }
        vodRetryOrGiveUp("Não foi possível abrir este conteúdo.")
    }

    /**
     * Erro no ao vivo, regra do Saimo: se o canal estava tocando há menos de 30 s (ou ficou para trás
     * da janela ao vivo), reabre a MESMA fonte na hora, até 8 vezes. Senão, próxima fonte.
     */
    private fun handleLiveError(error: PlaybackException) {
        val http = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        android.util.Log.w("MinhaTV", "player: erro ao vivo ${error.errorCodeName} http=$http")
        handler.removeCallbacks(firstFrameWatch)
        if (error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED &&
            tunnelFailed(error.errorCodeName)) return
        // recusa (401/403) logo depois de trocar/reconectar: limite de 1 tela do painel liberando a conexão velha
        val justReconnected = System.currentTimeMillis() - maxOf(lastReopenAt, lastReconnectAt) < 15_000
        if (http in setOf(401, 403) && justReconnected && !limitRetried) {
            limitRetried = true
            val waitMs = dev.guisousa.minhatv.core.LiveBackoff.delayMs(1, http ?: 403)
            android.util.Log.w("MinhaTV", "player: HTTP $http logo após reconectar, aguardando ${waitMs}ms")
            loadingText.text = "Reconectando…"
            loadingBox.visibility = View.VISIBLE
            val mine = index
            handler.postDelayed({ if (!isFinishing && index == mine) playing?.let { playSource(it, resume = false) } }, waitMs)
            return
        }
        val recent = lastPlayingAt > 0 && System.currentTimeMillis() - lastPlayingAt < 30_000
        // HLS com a lista indo e voltando (servidores diferentes a cada atualização): reabre do zero em vez de travar
        val listaPerdida = error.cause is androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistResetException ||
            error.cause is androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistStuckException
        if ((recent || listaPerdida || error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) && reopenSame("Reconectando…", http ?: 0)) return
        // o .ts do canal não abriu: tenta a versão HLS (.m3u8) da mesma fonte antes de trocar de fonte
        if (!usingHlsVariant && !readyOnce && playing?.let { it.url !in tsFailed && hlsVariant(it.url) != null } == true) {
            playing?.let { tsFailed += it.url; android.util.Log.w("MinhaTV", "player: .ts não abriu, tentando o HLS"); playSource(it, resume = false) }
            return
        }
        nextOrRound(frozen = false)
    }

    /** Todas as fontes do canal falharam: nunca fica tela preta parada. Recomeça da primeira, esperando cada vez mais. */
    private fun retryFromStart() {
        wraps++
        val wait = (5_000L * wraps).coerceAtMost(30_000L)
        android.util.Log.w("MinhaTV", "player: todas as fontes falharam, tentando de novo em ${wait / 1000}s")
        loadingText.text = "Canal instável, tentando de novo em ${wait / 1000} s"
        loadingBox.visibility = View.VISIBLE
        notice("Aperte OK e escolha outro em Canais, se preferir.", 6000)
        val mine = index
        handler.postDelayed({
            if (index != mine || isFinishing) return@postDelayed
            sourceIndex = -1
            reopenFails = 0
            if (!nextSource()) playSource(current, resume = false)
        }, wait)
    }

    /** Fontes da versão escolhida primeiro, depois as que não dizem, por último a outra versão. */
    private fun byVersion(list: List<Entry>, v: String): List<Entry> =
        list.sortedBy { if (Repository.versionOrDub(it) == v) 0 else 1 }

    /** Troca de fonte mantendo a posição (e a pausa, se a pergunta de continuar estiver aberta). */
    private fun switchSource(i: Int) {
        val exo = player ?: return
        val wasPaused = !exo.playWhenReady
        val pos = if (readyOnce) exo.currentPosition else Repository.getResume(current.url)
        sourceIndex = i
        retries = 0
        vodReprepares = 0
        playSource(sources[i], resume = false)
        if (!isLive && pos > 0) exo.seekTo(pos)
        if (wasPaused && controls.panelVisible) exo.playWhenReady = false
    }

    /** Escolheu na mão uma fonte da outra versão (Dublado/Legendado): os próximos episódios seguem nela. */
    private fun chooseSource(i: Int) {
        val v = sources[i].version
        if (!isLive && v != null && v != Repository.versionFor(current)) Repository.setVersionFor(current, v)
        switchSource(i)
    }

    private fun versionPanel() {
        // As listas só marcam o legendado: fonte sem marca conta como dublada
        fun ver(e: Entry) = Repository.versionOrDub(e)
        val have = sources.map { ver(it) }.toSet()
        val now = ver(playing ?: current)
        // só uma versão: não tem o que escolher (antes abria a lista e deixava "trocar" para a que não existe)
        if (have.size < 2) { notice("Este título só tem a versão ${Repository.versionName(have.firstOrNull() ?: now)}."); return }
        val options = listOf(Repository.DUB, Repository.LEG)
        controls.showPanel("Versão", options.map { v ->
            PlayerControls.Choice(Repository.versionName(v), if (v in have) null else "Não achei nesta lista", selected = v == now)
        }) { i ->
            val v = options[i]
            Repository.setVersionFor(current, v)
            val target = sources.indexOfFirst { ver(it) == v }
            if (target < 0) { notice("Não achei a versão ${Repository.versionName(v)} deste título."); return@showPanel }
            sources = byVersion(sources, v)
            switchSource(0)
            updateButtons()
        }
    }

    /** Pula para a próxima fonte do mesmo item. Devolve false se não houver mais. */
    private fun nextSource(frozen: Boolean = false): Boolean {
        // a fonte saiu sem nunca mostrar imagem: vai para o fim da fila nas próximas vezes
        sources.getOrNull(sourceIndex)?.url?.let { if (it != markedWorking && !it.startsWith("v2:")) SourceHealth.markFailed(it) }
        if (sourceIndex >= sources.size - 1) return false
        vodReprepares = 0
        handler.post { updateButtons() }
        sourceIndex++
        retries = 0
        val pos = player?.currentPosition ?: 0
        android.util.Log.w("MinhaTV", "player: " + (if (frozen) "vídeo travou" else "fonte fora do ar") + ", indo para a fonte ${sourceIndex + 1} de ${sources.size}")
        loadingText.text = "Carregando…"
        loadingBox.visibility = View.VISIBLE
        playSource(sources[sourceIndex], resume = false)
        if (!isLive && pos > 0) player?.seekTo(pos)
        return true
    }

    /** Ficou carregando tempo demais: reconecta ou tenta outra fonte. */
    private fun onStall() {
        val exo = player ?: return
        if (exo.playbackState != Player.STATE_BUFFERING) return
        // antes da primeira imagem quem decide é o vigia da abertura (que espera mais por servidor lento)
        if (!firstFrame) return
        // o vídeo continua chegando, só devagar: espera mais um pouco antes de trocar de fonte (até ~1 min)
        val got = bytesIn.get()
        if (got > stallBytes && stallExtends < 4) {
            stallBytes = got; stallExtends++
            android.util.Log.w("MinhaTV", "player: carregando há muito tempo, mas o vídeo está chegando: espera mais")
            handler.postDelayed(stallCheck, 12_000)
            return
        }
        stallExtends = 0
        if (!nextSource()) {
            reconnect("Reconectando…")
            handler.postDelayed(stallCheck, 20_000)
        }
    }

    /** Se a lista foi completada depois de abrir (ver PlaybackQueue), passa a usar a completa. */
    private fun syncQueue() {
        if (PlaybackQueue.version == queueVersion || items.isEmpty()) return
        val url = items.getOrNull(index)?.url
        val full = PlaybackQueue.items
        val i = full.indexOfFirst { it.url == url }
        if (i >= 0) { items = full; index = i }
        queueVersion = PlaybackQueue.version
    }

    // ---------------- Menu de opções ----------------

    private fun showOptions() {
        val exo = player ?: return
        val fav = Repository.isFavorite(current.url)
        val options = mutableListOf<Pair<PlayerControls.Choice, () -> Unit>>()
        if (isLive) options += PlayerControls.Choice("Canais", current.group) to { channelsPanel() }
        options += PlayerControls.Choice("Legendas") to { pickTrack(C.TRACK_TYPE_TEXT) }
        options += PlayerControls.Choice("Áudio") to { pickTrack(C.TRACK_TYPE_AUDIO) }
        options += PlayerControls.Choice("Formato da tela", resizeName(playerView.resizeMode)) to { resizePanel() }
        if (!isLive) options += PlayerControls.Choice("Velocidade", speedName(exo.playbackParameters.speed)) to { speedDialog() }
        options += PlayerControls.Choice("Trocar fonte", if (sources.size > 1) "Fonte ${sourceIndex + 1} de ${sources.size}" else "Só tem uma") to { sourceDialog() }
        options += PlayerControls.Choice(if (fav) "Tirar da Minha lista" else "Adicionar à Minha lista") to {
            val added = Repository.toggleFavorite(current.url)
            notice(if (added) "Adicionado à Minha lista" else "Removido da Minha lista")
        }
        if (isLive) options += PlayerControls.Choice("Recarregar canal") to { play(index) }
        controls.showPanel(current.name, options.map { it.first }) { options[it].second() }
    }

    /** Lista as faixas de legenda ou áudio num painel do lado (sem o diálogo padrão do Android). */
    private fun trackDialog(title: String, type: Int) {
        val exo = player ?: return
        data class Opt(val group: androidx.media3.common.Tracks.Group?, val track: Int)
        val opts = mutableListOf<Pair<PlayerControls.Choice, Opt>>()
        val disabled = exo.trackSelectionParameters.disabledTrackTypes.contains(type)
        if (type == C.TRACK_TYPE_TEXT) opts += PlayerControls.Choice("Desligadas", selected = disabled || exo.currentTracks.groups.none { it.type == type && it.isSelected }) to Opt(null, -1)
        exo.currentTracks.groups.filter { it.type == type }.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val lang = f.language?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale("pt", "BR")).replaceFirstChar { c -> c.uppercase() } }
                val name = f.label ?: lang ?: "Faixa ${opts.size + 1}"
                val detail = listOfNotNull(
                    if (f.label != null) lang else null,
                    if (f.channelCount > 0 && type == C.TRACK_TYPE_AUDIO) (if (f.channelCount >= 6) "5.1" else "Estéreo") else null,
                ).joinToString(" · ").ifBlank { null }
                opts += PlayerControls.Choice(name, detail, selected = !disabled && g.isTrackSelected(i)) to Opt(g, i)
            }
        }
        controls.showPanel(title, opts.map { it.first }) { which ->
            val o = opts[which].second
            val b = exo.trackSelectionParameters.buildUpon()
            if (o.group == null) b.setTrackTypeDisabled(type, true)
            else b.setTrackTypeDisabled(type, false).setOverrideForType(androidx.media3.common.TrackSelectionOverride(o.group.mediaTrackGroup, o.track))
            exo.trackSelectionParameters = b.build()
        }
    }

    /** Canais da mesma categoria, com o que está passando agora. */
    private fun channelsPanel(onClosed: (() -> Unit)? = null) {
        val epg = Repository.epg.value
        val now = System.currentTimeMillis()
        val choices = items.mapIndexed { i, e ->
            PlayerControls.Choice("${i + 1}   ${e.name}", epg.current(e, now)?.title, selected = i == index)
        }
        controls.showPanel(listName(current), choices, onClosed) { i -> if (i != index) play(i) }
    }

    private val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
    )

    private fun resizeName(mode: Int) = when (mode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Preencher (corta as bordas)"
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Esticar"
        else -> "Original"
    }

    private fun resizePanel() {
        controls.showPanel("Formato da tela", resizeModes.map { PlayerControls.Choice(resizeName(it), selected = it == playerView.resizeMode) }) { i ->
            playerView.resizeMode = resizeModes[i]
        }
    }

    private val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    private fun speedName(s: Float) = if (s == 1f) "normal" else "${s}x"

    private fun speedDialog() {
        val cur = player?.playbackParameters?.speed ?: 1f
        controls.showPanel("Velocidade", speeds.map { PlayerControls.Choice(speedName(it), selected = it == cur) }) { i ->
            player?.playbackParameters = PlaybackParameters(speeds[i])
            if (!isLive && Repository.smoothVod && !Repository.tunnelBroken) setTunnel(speeds[i] == 1f)
        }
    }

    /** Painel da Fonte: o único lugar com os detalhes técnicos (qualidade, formato e servidor). */
    private fun sourceDialog() {
        if (sources.isEmpty()) { notice("Ainda procurando onde tocar este item."); return }
        val labels = sources.mapIndexed { i, s ->
            val host = runCatching { android.net.Uri.parse(s.url).host }.getOrNull()?.removePrefix("www.")
            val detail = listOfNotNull(s.quality, if (i == sourceIndex) formatName() else null, host)
                .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }
            val label = "Fonte ${i + 1} de ${sources.size}" + (if (i == sourceIndex) "  (tocando)" else "")
            PlayerControls.Choice(label, detail, selected = i == sourceIndex)
        }
        controls.showPanel(if (sources.size > 1) "Trocar fonte" else "Fonte", labels) { i ->
            if (i != sourceIndex) { chooseSource(i); updateButtons() }
        }
    }

    // ---------------- Controles na tela ----------------

    // igual ao Saimo: some 5 s depois da última tecla, e nunca com o vídeo pausado
    private val hideControlsTask = Runnable { if (isLive || player?.playWhenReady != false) controls.hide() }
    /** O Voltar que fechou um painel não pode, ao soltar a tecla, fechar o player também. */
    private var backConsumed = false
    private var lastBackAt = 0L
    private var exitOnUp = false
    private val tick = object : Runnable {
        override fun run() {
            updateTime()
            if (controls.visible) handler.postDelayed(this, 500)
        }
    }

    private fun setupControls() {
        val c = controls
        // meio da tela (igual ao celular): no ao vivo, canal anterior/próximo; no filme/episódio, -10 s · play · +10 s
        val middle = mutableListOf<View>()
        if (isLive) {
            middle += c.roundButton(Lucide.SkipBack, "Canal anterior") { play(index - 1) }
            middle += c.roundButton(Lucide.SkipForward, "Próximo canal") { play(index + 1) }
            btnPlay = null
        } else {
            middle += c.skipButton(back = true, "Voltar 10 segundos") { seekBy(-10_000) }
            btnPlay = c.playButton { togglePlay() }.also { middle += it }
            middle += c.skipButton(back = false, "Avançar 10 segundos") { seekBy(10_000) }
        }
        c.setCenter(middle)
        // embaixo: as pílulas de vidro, na mesma ordem do celular
        val left = mutableListOf<View>()
        if (isLive) left += c.pill("Canais", Lucide.Tv) { channelsPanel() }
        if (current.type == ContentType.SERIES && items.size > 1) left += c.pill("Episódios", Lucide.ListVideo) { episodesPanel() }
        // só aparecem quando há o que escolher (ver updateTrackButtons)
        btnLegendas = c.pill("Legendas", Lucide.Captions) { pickTrack(C.TRACK_TYPE_TEXT) }.also { left += it }
        btnAudio = c.pill("Áudio", Lucide.Volume2) { pickTrack(C.TRACK_TYPE_AUDIO) }.also { left += it }
        updateTrackButtons()
        // "Versão" só aparece quando o título tem Dublado e Legendado (ver updateButtons)
        btnVersion = if (isLive) null else c.pill("Versão", Lucide.Languages) { versionPanel() }.also { left += it }
        btnSource = c.pill("Fonte", Lucide.MonitorPlay) { sourceDialog() }.also { left += it }
        left += c.pill("Tela", Lucide.Maximize) { resizePanel() }
        if (!isLive) left += c.pill("Velocidade", Lucide.Gauge) { speedDialog() }
        btnFav = c.pill("Minha lista", Lucide.Plus) {
            val added = Repository.toggleFavorite(current.url)
            notice(if (added) "Adicionado à Minha lista" else "Removido da Minha lista")
            updateButtons()
        }.also { left += it }
        // série: episódio anterior e "Próximo episódio" no canto direito, como no celular
        val right = mutableListOf<View>()
        if (!isLive && current.type == ContentType.SERIES) {
            val prev = items.getOrNull(index - 1)
            if (prev != null && prev.type == ContentType.SERIES && (current.seriesName == null || prev.seriesName == current.seriesName)) {
                right += c.roundButton(Lucide.SkipBack, "Episódio anterior", size = 46, iconSize = 18) { play(index - 1) }
            }
            if (nextEpisodeIndex() != null) right += c.primaryPill("Próximo episódio", Lucide.SkipForward) { playNext(auto = false) }
        }
        c.setButtons(left, right)
        firstButton = btnPlay ?: middle.firstOrNull()
        controls.mainButton = firstButton
        c.timeRow.visibility = if (isLive) View.GONE else View.VISIBLE
        // filme/episódio: a barra de tempo recebe foco (entre o meio e as pílulas)
        c.timeRow.isFocusable = !isLive
        c.seekLabel.visibility = if (isLive) View.GONE else View.INVISIBLE
        updateButtons()
    }

    private fun updateButtons() {
        val exo = player
        btnPlay?.let { b ->
            val playing = exo?.playWhenReady == true
            controls.setIcon(b, controls.playIcon(playing))
            b.contentDescription = if (playing) "Pausar" else "Continuar"
        }
        btnVersion?.let { b ->
            val both = sources.map { Repository.versionOrDub(it) }.toSet().size > 1
            b.visibility = if (both) View.VISIBLE else View.GONE
            // como no celular: a pílula mostra a versão de agora (Dublado / Legendado)
            if (both) b.text = Repository.versionName(Repository.versionOrDub(playing ?: current))
        }
        btnFav?.let { b ->
            val fav = items.isNotEmpty() && Repository.isFavorite(current.url)
            controls.setIcon(b, LucideDrawable(if (fav) Lucide.Check else Lucide.Plus, dp(17)))
        }
        val e = items.getOrNull(index) ?: return
        val ep = if (isLive) "" else epLabel(e)
        controls.kicker.text = when {
            isLive -> "${index + 1}  ·  ${listName(e)}"
            ep.isNotEmpty() -> listOfNotNull(e.seriesName?.takeIf { it.isNotBlank() }, ep).joinToString("  ·  ")
            else -> e.group
        }
        controls.title.text = e.name
        val cur = if (isLive) Repository.epg.value.current(e, System.currentTimeMillis()) else null
        controls.epgLine.text = cur?.let { "Agora · ${it.title}  (${timeFmt.format(Date(it.start))} – ${timeFmt.format(Date(it.stop))})" } ?: ""
        controls.epgLine.visibility = if (cur != null) View.VISIBLE else View.GONE
    }

    /** O botão do meio que recebe o foco ao subir: o play (filme/episódio) ou o primeiro (ao vivo). */
    private fun centerFocus(): View? = btnPlay ?: controls.centerViews().firstOrNull()

    private fun updateTime() {
        val exo = player ?: return
        val dur = exo.duration
        // com um ponto escolhido na barra (◀▶), mostra o ponto, não onde o vídeo está
        val pos = if (seekTarget >= 0) seekTarget else exo.currentPosition
        controls.position.text = fmtTime(pos)
        controls.duration.text = if (dur > 0) fmtTime(dur) else "--:--"
        controls.progress.progress = if (dur > 0) (pos * 1000 / dur).toInt() else 0
    }

    private fun fmtTime(ms: Long): String {
        val t = ms / 1000
        val h = t / 3600
        val m = (t % 3600) / 60
        val sec = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    private fun showControls(ms: Long = 5000, focus: View? = firstButton) {
        // com um painel aberto (ex.: "Continuar de...") ou o cartão de erro, a barra não pode roubar o foco
        if (controls.panelVisible || errorVisible) return
        infoPanel.visibility = View.GONE
        updateButtons()
        val wasVisible = controls.visible
        controls.show(focus)
        if (!wasVisible) { handler.removeCallbacks(tick); handler.post(tick) }
        handler.removeCallbacks(hideControlsTask)
        handler.postDelayed(hideControlsTask, ms)
    }

    /** Esconde a barra na hora (VOLTAR com a barra aberta). */
    private fun hideControlsNow() {
        cancelSeekTarget()
        handler.removeCallbacks(hideControlsTask)
        controls.hide()
        playerView.requestFocus()
    }

    // ---------------- Barra de tempo navegável (filme/episódio) ----------------

    /** Ponto escolhido com ◀▶ na barra de tempo, ainda sem pular (-1 = nenhum). */
    private var seekTarget = -1L
    private val commitSeek = Runnable { commitSeekTarget() }

    /** ◀▶ com a barra de tempo em foco: anda o ponto (10 s; segurando, 30 s, 1 min, 5 min) sem pular ainda. */
    private var seekHoldStart = 0L

    private fun moveSeekTarget(dir: Int, repeat: Int) {
        val exo = player ?: return
        val dur = exo.duration
        if (dur <= 0) { seekBy(dir * 10_000L); return } // sem duração conhecida: pula 10 s direto
        val agora = android.os.SystemClock.uptimeMillis()
        if (repeat == 0) seekHoldStart = agora
        val base = if (seekTarget >= 0) seekTarget else exo.currentPosition
        seekTarget = SeekStep.target(base, dir * SeekStep.stepForHeld(agora - seekHoldStart), dur)
        controls.showSeekLabel("Ir para ${fmtTime(seekTarget)}", seekTarget.toFloat() / dur)
        updateTime()
        // parou de apertar por 1,2 s: pula
        handler.removeCallbacks(commitSeek)
        handler.postDelayed(commitSeek, 1200)
    }

    private fun commitSeekTarget() {
        handler.removeCallbacks(commitSeek)
        val t = seekTarget
        seekTarget = -1L
        controls.hideSeekLabel()
        if (t >= 0) player?.seekTo(t)
        updateTime()
    }

    private fun cancelSeekTarget() {
        handler.removeCallbacks(commitSeek)
        seekTarget = -1L
        controls.hideSeekLabel()
        updateTime()
    }

    // ---------------- Troca de canal com ▲▼ (ao vivo) ----------------

    /** Canal escolhido com ▲▼ que ainda não foi sintonizado (-1 = nenhum). */
    private var zapIndex = -1
    private val zapTune = Runnable { tuneZapNow() }

    /** Anda [delta] canais na lista e mostra a faixa do canal; só sintoniza depois de 700 ms sem tecla. */
    private fun zap(delta: Int) {
        if (controls.panelVisible || errorVisible) { play(index + delta); return }
        if (zapIndex < 0) syncQueue()
        if (items.size < 2) { showInfo(8000); return }
        val base = if (zapIndex >= 0) zapIndex else index
        zapIndex = Zap.wrap(base + delta, items.size)
        if (controls.visible) hideControlsNow()
        showInfo(8000, items[zapIndex], zapIndex)
        handler.removeCallbacks(zapTune)
        handler.postDelayed(zapTune, 700)
    }

    private fun tuneZapNow() {
        handler.removeCallbacks(zapTune)
        val i = zapIndex
        zapIndex = -1
        if (i < 0) return
        if (i != index) play(i) else showInfo(manual = false)
    }

    /** VOLTAR durante a troca: fica no canal de agora. */
    private fun cancelZap() {
        handler.removeCallbacks(zapTune)
        if (zapIndex < 0) return
        zapIndex = -1
        infoPanel.visibility = View.GONE
    }

    private fun togglePlay() {
        val exo = player ?: return
        exo.playWhenReady = !exo.playWhenReady
        updateButtons()
        if (exo.playWhenReady && controls.visible) { handler.removeCallbacks(hideControlsTask); handler.postDelayed(hideControlsTask, 5000) }
    }

    /** ±10 s (e ⏪⏩): apertos seguidos somam e o vídeo pula UMA vez, 600 ms depois do último (sem recarregar a cada aperto). */
    private fun seekBy(delta: Long) {
        val exo = player ?: return
        if (isLive) return
        val dur = exo.duration
        val base = if (seekTarget >= 0) seekTarget else exo.currentPosition
        seekTarget = SeekStep.target(base, delta, dur)
        if (dur > 0) controls.showSeekLabel("Ir para ${fmtTime(seekTarget)}", seekTarget.toFloat() / dur)
        updateTime()
        handler.removeCallbacks(commitSeek)
        handler.postDelayed(commitSeek, 600)
    }

    private var btnLegendas: TextView? = null
    private var btnAudio: TextView? = null

    /** Legendas: aparece se o vídeo tem alguma legenda. Áudio: se tem mais de uma faixa de áudio. */
    private fun updateTrackButtons() {
        val groups = player?.currentTracks?.groups.orEmpty()
        val legendas = groups.any { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
        val audios = groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }
        btnLegendas?.visibility = if (legendas) View.VISIBLE else View.GONE
        btnAudio?.visibility = if (audios > 1) View.VISIBLE else View.GONE
    }

    private fun pickTrack(type: Int) {
        val exo = player ?: return
        val has = exo.currentTracks.groups.any { it.type == type }
        if (!has) {
            notice(if (type == C.TRACK_TYPE_TEXT) "Este conteúdo não tem legendas embutidas." else "Sem outras faixas de áudio.")
            return
        }
        trackDialog(if (type == C.TRACK_TYPE_TEXT) "Legendas" else "Áudio", type)
    }

    // ---------------- Controle remoto ----------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (items.isEmpty()) return super.dispatchKeyEvent(event)
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val center = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER

        // teclas de mídia funcionam sempre
        if (down) when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { togglePlay(); showControls(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); showControls(); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-30_000); showControls(); return true }
            // CH±: no ao vivo, igual a ▼▲ (faixa do canal e sintoniza depois de 700 ms); no filme/série, o próximo/anterior
            KeyEvent.KEYCODE_CHANNEL_UP -> { if (isLive) zap(1) else play(index + 1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (isLive) zap(-1) else play(index - 1); return true }
            // PAGE±: alguns controles mandam isso no lugar de CH± (só no ao vivo; nos painéis rola a lista)
            KeyEvent.KEYCODE_PAGE_UP -> if (isLive && !controls.panelVisible) { zap(1); return true }
            KeyEvent.KEYCODE_PAGE_DOWN -> if (isLive && !controls.panelVisible) { zap(-1); return true }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> { showOptions(); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { pickTrack(C.TRACK_TYPE_TEXT); return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE -> { showControls(8000); return true }
        }

        if (down) autoEpisodes = 0
        if (::nextCard.isInitialized && nextCard.visibility == View.VISIBLE && !controls.panelVisible) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (!down) { hideNextCard(); finish() }
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        if (controls.panelVisible) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (!down) controls.hidePanel()
                return true
            }
            // o painel é uma lista vertical: ◀ ▶ não deixam o foco sair dele
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) return true
            return super.dispatchKeyEvent(event)
        }

        // nada abriu: o cartão de erro fica com o foco (setas andam entre os botões); VOLTAR fecha o player
        if (errorVisible) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (!down) { saveResume(); finish() }
                return true
            }
            // os botões ficam numa linha: ▲▼ não tiram o foco do cartão
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) return true
            return super.dispatchKeyEvent(event)
        }

        // trocando de canal com ▲▼: OK sintoniza já, VOLTAR desiste e fica no canal de agora
        if (zapIndex >= 0) {
            if (code == KeyEvent.KEYCODE_BACK) {
                // o soltar da tecla é engolido (backConsumed), para não fechar o player
                if (down) { cancelZap(); backConsumed = true }
                return true
            }
            if (center) {
                if (down) tuneZapNow()
                return true
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) return true
        }

        if (controls.visible) {
            // VOLTAR com a barra aberta só esconde a barra (e desiste do ponto escolhido na barra de tempo)
            if (code == KeyEvent.KEYCODE_BACK) {
                if (!down) { if (seekTarget >= 0) cancelSeekTarget() else hideControlsNow() }
                return true
            }
            if (down) { handler.removeCallbacks(hideControlsTask); handler.postDelayed(hideControlsTask, 5000) }
            // barra de tempo em foco: ◀▶ escolhem o ponto, OK pula (sem ponto escolhido, pausa/continua)
            if (controls.timeRow.isFocused) {
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down) moveSeekTarget(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, event.repeatCount)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (down && event.repeatCount == 0) { if (seekTarget >= 0) commitSeekTarget() else togglePlay() }
                        return true
                    }
                    // ▲ sobe para o play do meio, ▼ desce para as pílulas
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (down) { commitSeekTarget(); centerFocus()?.requestFocus() }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (down) { commitSeekTarget(); controls.bottomViews().firstOrNull()?.requestFocus() }
                        return true
                    }
                }
                return super.dispatchKeyEvent(event)
            }
            // três andares: meio (play) → barra de tempo → pílulas. ◀▶ andam só dentro do andar.
            val focused = currentFocus
            val floor = controls.floorOf(focused)
            val timeBar = !isLive && controls.timeRow.visibility == View.VISIBLE
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (floor >= 0 && focused != null) {
                    if (down) controls.moveInFloor(focused, if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down && floor == 2) { if (timeBar) controls.timeRow.requestFocus() else centerFocus()?.requestFocus() }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down && floor == 0) { if (timeBar) controls.timeRow.requestFocus() else controls.bottomViews().firstOrNull()?.requestFocus() }
                    return true
                }
            }
            // o foco se perdeu (nenhum botão em foco): ◀▶ voltam para o play
            if (floor < 0 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                if (down) centerFocus()?.requestFocus()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // barra fechada
        if (!down) {
            if (code == KeyEvent.KEYCODE_BACK && exitOnUp) { exitOnUp = false; saveResume(); finish(); return true }
            if (code == KeyEvent.KEYCODE_BACK && backConsumed) { backConsumed = false; return true }
            return center || super.dispatchKeyEvent(event)
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { showControls(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val up = code == KeyEvent.KEYCODE_DPAD_UP
                when {
                    // ao vivo: ▲ canal anterior, ▼ próximo (desligável em Ajustes: aí só mostram o que está passando)
                    isLive && Repository.arrowsZap -> zap(if (up) -1 else 1)
                    isLive -> showInfo(8000)
                    // ▼ na série abre a lista de episódios (como no Saimo)
                    !up && current.type == ContentType.SERIES && items.size > 1 -> episodesPanel()
                    else -> showControls()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                // filme: ◀▶ voltam/avançam 10 s direto e mostram a barra com o foco no tempo; ao vivo: o que está passando
                if (isLive) showInfo()
                else {
                    seekBy(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 10_000L else -10_000L)
                    showControls(3000, focus = controls.timeRow)
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                // faixa do canal aberta por uma tecla: VOLTAR só esconde ela
                if (infoPanel.visibility == View.VISIBLE && infoManual) {
                    handler.removeCallbacks(hideInfo)
                    infoPanel.visibility = View.GONE
                    backConsumed = true
                    return true
                }
                infoPanel.visibility = View.GONE
                // um VOLTAR só sai do vídeo; sai ao SOLTAR a tecla (se saísse ao apertar, o soltar
                // chegava na tela de trás e fechava ela também)
                exitOnUp = true
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Filme em 24 quadros numa tela em 60 Hz dá aquela "tremidinha". Se a TV tiver um modo
     * de tela compatível (24, 48, 25, 50...), troca para ele enquanto o vídeo toca, como Netflix e Kodi.
     */
    private fun matchFrameRate(fps: Float) {
        if (fps <= 0f || android.os.Build.VERSION.SDK_INT < 23) return
        val display = window.decorView.display ?: return
        val current = display.mode
        fun fits(rate: Float): Boolean {
            val ratio = rate / fps
            val n = Math.round(ratio)
            return n >= 1 && kotlin.math.abs(ratio - n) < 0.01f
        }
        val modes = display.supportedModes.filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        android.util.Log.w("MinhaTV", "player: vídeo a $fps fps, modos da tela: " + modes.joinToString { "%.2f".format(it.refreshRate) })
        if (fits(current.refreshRate) && Math.round(current.refreshRate / fps) <= 2) return
        val best = modes.filter { fits(it.refreshRate) }.minByOrNull { Math.round(it.refreshRate / fps) } ?: return
        window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId }
        android.util.Log.w("MinhaTV", "player: tela trocada para %.2f Hz".format(best.refreshRate))
    }

    private fun clock(ms: Long): String {
        val t = ms / 1000
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%02d:%02d".format(t / 60, t % 60)
    }

    /** Ao abrir algo já começado: "Continuar de mm:ss" ou "Começar do início" (igual ao Saimo). */
    private fun askResume(pos: Long) {
        controls.showPanel(
            current.name,
            listOf(PlayerControls.Choice("Continuar de ${clock(pos)}"), PlayerControls.Choice("Começar do início")),
            // VOLTAR aqui desiste de assistir e sai do vídeo
            onClosed = { saveResume(); finish() },
        ) { i ->
            if (i == 1) player?.seekTo(0)
            player?.playWhenReady = true
            updateButtons()
        }
    }

    private fun epLabel(e: Entry): String =
        if (e.season != null && e.episode != null) "T${e.season} E${e.episode}" else ""

    private fun nextEpisodeIndex(): Int? {
        val e = current
        if (e.type != ContentType.SERIES || index >= items.size - 1) return null
        val n = items[index + 1]
        return if (n.type == ContentType.SERIES && (e.seriesName == null || n.seriesName == e.seriesName)) index + 1 else null
    }

    /** Episódios tocados em sequência sem ninguém mexer no controle. */
    private var autoEpisodes = 0
    private var nextCountdown = 0
    private lateinit var nextCard: LinearLayout
    private lateinit var nextTitle: TextView
    private lateinit var nextTimer: TextView
    private var nextPlay: TextView? = null
    private val nextTick = object : Runnable {
        override fun run() {
            if (nextCard.visibility != View.VISIBLE) return
            nextCountdown--
            if (nextCountdown <= 0) { playNext(auto = true); return }
            nextTimer.text = "Começa em $nextCountdown s"
            handler.postDelayed(this, 1000)
        }
    }

    private fun onVodEnded() {
        val next = nextEpisodeIndex()
        if (next == null) { finish(); return }
        if (autoEpisodes >= 7) {
            // depois de 7 episódios seguidos sem tocar no controle, pergunta antes de continuar
            controls.showPanel(
                "Ainda está assistindo?",
                listOf(PlayerControls.Choice("Continuar assistindo"), PlayerControls.Choice("Sair")),
                onClosed = { finish() },
            ) { i -> if (i == 0) { autoEpisodes = 0; play(next) } else finish() }
            return
        }
        showNextCard(next)
    }

    private fun showNextCard(next: Int) {
        val n = items[next]
        nextTitle.text = listOf(epLabel(n), n.name).filter { it.isNotBlank() }.joinToString(" · ")
        nextCountdown = 10
        nextTimer.text = "Começa em 10 s"
        nextCard.visibility = View.VISIBLE
        nextPlay?.requestFocus()
        handler.removeCallbacks(nextTick)
        handler.postDelayed(nextTick, 1000)
    }

    private fun hideNextCard() {
        if (!::nextCard.isInitialized) return
        handler.removeCallbacks(nextTick)
        nextCard.visibility = View.GONE
    }

    private fun playNext(auto: Boolean) {
        val next = nextEpisodeIndex() ?: run { hideNextCard(); return }
        hideNextCard()
        if (auto) autoEpisodes++ else autoEpisodes = 0
        play(next)
    }

    private fun buildNextCard(root: FrameLayout) {
        nextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xF0111216.toInt()); setStroke(dp(1), 0x33FFFFFF); cornerRadius = dp(20).toFloat() }
            setPadding(dp(20), dp(16), dp(20), dp(16))
            visibility = View.GONE
        }
        nextCard.addView(text(12f, 0xFFB3B3B3.toInt()).apply { text = "PRÓXIMO EPISÓDIO" })
        nextTitle = text(17f, Color.WHITE, bold = true).apply { maxLines = 2; maxWidth = dp(420) }
        nextCard.addView(nextTitle)
        nextTimer = text(13f, 0xFFB3B3B3.toInt())
        nextCard.addView(nextTimer)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        nextPlay = controls.textButton("Assistir agora") { playNext(auto = false) }
        row.addView(nextPlay)
        row.addView(controls.textButton("Cancelar") { hideNextCard(); autoEpisodes = 0 }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(10) })
        nextCard.addView(row)
        root.addView(nextCard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(48), dp(56))
        })
    }

    // ---------------- Cartão de erro (nada abriu) ----------------

    private lateinit var errorCard: LinearLayout
    private lateinit var errorButtons: LinearLayout
    private val errorVisible get() = ::errorCard.isInitialized && errorCard.visibility == View.VISIBLE

    private fun buildErrorCard(root: FrameLayout) {
        errorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply { setColor(0xF2111216.toInt()); setStroke(dp(1), 0x33FFFFFF); cornerRadius = dp(20).toFloat() }
            setPadding(dp(44), dp(32), dp(44), dp(28))
            visibility = View.GONE
        }
        errorCard.addView(text(24f, Color.WHITE, bold = true).apply { text = "Este conteúdo não está abrindo agora"; gravity = Gravity.CENTER })
        errorCard.addView(text(17f, 0xFFD0D0D0.toInt()).apply { text = "Tente de novo ou escolha outro."; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        errorButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0) }
        errorCard.addView(errorButtons)
        root.addView(errorCard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    /** Nenhuma fonte abriu: para de tentar e mostra o cartão com saída. Foco em [Tentar de novo]. */
    private fun showErrorCard() {
        if (isFinishing) return
        handler.removeCallbacks(firstFrameWatch)
        handler.removeCallbacks(stallCheck)
        handler.removeCallbacks(hideControlsTask)
        hideLoading()
        player?.stop()
        cancelZap()
        cancelSeekTarget()
        controls.hide()
        infoPanel.visibility = View.GONE
        errorButtons.removeAllViews()
        val buttons = mutableListOf<View>()
        // recomeça da 1ª fonte
        val retry = controls.textButton("Tentar de novo") { hideErrorCard(); play(index) }
        buttons += retry
        if (isLive && items.size > 1) {
            // VOLTAR na lista de canais traz o cartão de volta
            buttons += controls.textButton("Outro canal") { hideErrorCard(); channelsPanel(onClosed = { showErrorCard() }) }
        }
        if (nextEpisodeIndex() != null) buttons += controls.textButton("Próximo episódio") { hideErrorCard(); playNext(auto = false) }
        buttons += controls.textButton("Voltar") { saveResume(); finish() }
        buttons.forEachIndexed { i, b ->
            errorButtons.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(12) })
        }
        errorCard.visibility = View.VISIBLE
        retry.requestFocus()
    }

    private fun hideErrorCard() {
        if (::errorCard.isInitialized) errorCard.visibility = View.GONE
    }

    /** Episódios da série dentro do player. */
    private fun episodesPanel() {
        val choices = items.mapIndexed { i, e ->
            val p = Repository.progress(e.url)
            val detail = when {
                Repository.isWatched(e.url) -> "Visto"
                p != null -> "Parou em ${(p * 100).toInt()}%"
                else -> null
            }
            PlayerControls.Choice(listOf(epLabel(e), e.name).filter { it.isNotBlank() }.joinToString("  "), detail, selected = i == index)
        }
        controls.showPanel(current.seriesName ?: "Episódios", choices) { i -> if (i != index) { autoEpisodes = 0; play(i) } }
    }

    private fun saveResume() {
        val exo = player ?: return
        if (items.isEmpty() || isLive) return
        Repository.saveResume(current.url, exo.currentPosition, exo.duration)
    }

    override fun onStart() {
        super.onStart()
        Repository.playbackActive = true
        // sem vídeo ainda (fontes do catálogo carregando): prepare() vazio daria "fim do vídeo" e fecharia o player
        player?.let { if (it.mediaItemCount == 0) return; if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.playWhenReady = true }
    }

    /** Saindo para a lista de canais (que tem a prévia): o vídeo continua lá. Saindo para outra tela: para. */
    private var backToPreview = false

    override fun onPause() {
        super.onPause()
        if (sharedLive && isFinishing) {
            // aberto pela lista do Ao vivo (foco num canal "l:..."): a prévia pega o vídeo de volta, sem recarregar.
            // Se o canal foi trocado com ▲▼, a lista põe o foco nele (assim a prévia continua o mesmo canal)
            // (a lista de uma categoria aberta pela tela inicial não tem prévia: aí o vídeo para)
            backToPreview = dev.guisousa.minhatv.ui.FocusMemory.last?.startsWith("l:") == true && items.isNotEmpty() &&
                LiveSession.previews > 0
            if (backToPreview) dev.guisousa.minhatv.ui.FocusMemory.last = "l:${current.url}" else LiveSession.stop()
            LiveSession.fullscreen = false
            releaseSharedLive()
        }
    }

    /**
     * Solta o player do ao vivo na hora em que a tela cheia fecha. O Android só chama onStop/onDestroy depois
     * (às vezes ~10 s, enquanto a lista anima): até lá os vigias daqui continuavam mexendo no vídeo e a
     * imagem da tela cheia continuava presa a ele, e a prévia ficava dando travadinhas com o som normal.
     */
    private fun releaseSharedLive() {
        handler.removeCallbacksAndMessages(null)
        val exo = player ?: return
        analyticsListener?.let { exo.removeAnalyticsListener(it) }
        playerListener?.let { exo.removeListener(it) }
        analyticsListener = null; playerListener = null
        // a imagem vai direto para o quadro da prévia (sem passar por "sem imagem", que obriga o vídeo a esperar
        // o próximo quadro-chave); depois disso tirar o player daqui não mexe mais na imagem
        if (backToPreview) LiveSession.showOnPreview()
        playerView.player = null
        player = null
    }

    override fun onStop() {
        super.onStop()
        Repository.playbackActive = false
        cancelZap()
        saveResume()
        // ao vivo voltando para a lista: continua tocando (agora na prévia). App em segundo plano: pausa
        if (!(sharedLive && isFinishing)) player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        val exo = player
        if (sharedLive && exo != null) {
            analyticsListener?.let { exo.removeAnalyticsListener(it) }
            playerListener?.let { exo.removeListener(it) }
            playerView.player = null
            LiveSession.fullscreen = false
        } else {
            exo?.release()
            // fechou antes de montar o player (lista vazia): a prévia volta a cuidar do vídeo
            if (items.isEmpty()) LiveSession.fullscreen = false
        }
        player = null
    }

    private fun dp(v: Int) = ui(v)

    @Suppress("unused")
    private fun unusedToast() = Toast.LENGTH_SHORT
}


/** Bolinha de carregando que gira mesmo com as animações do sistema desligadas (o ProgressBar padrão fica parado). */
class SpinnerView(context: Context) : View(context) {
    private val track = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = 0x33FFFFFF }
    private val arc = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = Color.WHITE; strokeCap = android.graphics.Paint.Cap.ROUND }
    private val rect = android.graphics.RectF()
    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width * 0.12f
        track.strokeWidth = w; arc.strokeWidth = w
        rect.set(w / 2, w / 2, width - w / 2, height - w / 2)
        canvas.drawArc(rect, 0f, 360f, false, track)
        val angle = (android.os.SystemClock.uptimeMillis() % 900L) / 900f * 360f
        canvas.drawArc(rect, angle, 100f, false, arc)
        if (isShown) postInvalidateOnAnimation()
    }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }
}
