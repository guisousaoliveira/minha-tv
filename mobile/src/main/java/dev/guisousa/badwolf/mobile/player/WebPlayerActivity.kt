package dev.guisousa.badwolf.mobile.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Message
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.v2.AbrindoPelaWeb
import dev.guisousa.badwolf.mobile.v2.FolhaDeFontes
import dev.guisousa.badwolf.mobile.v2.NaoEstaTocando
import dev.guisousa.badwolf.mobile.v2.W4Theme
import dev.guisousa.badwolf.mobile.v2.fontesDoCanal
import dev.guisousa.badwolf.mobile.v2.proximaFonte
import dev.guisousa.minhatv.core.CanaisWeb
import dev.guisousa.minhatv.core.FontesWeb
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Toca uma das [FontesWeb] dentro do app. É a página do player de outro site, sozinha na tela: sem as outras abas do
 * navegador e sem as janelas que os anúncios abrem, que jogam o filme para trás.
 *
 * Quem toca o vídeo é a página. O minuto chega de dois jeitos ([Ponte]): há fontes que avisam sozinhas, como no site, e
 * nas outras o [FontesWeb.OLHEIRO] acha o vídeo na página. Com ele o título entra no "Continuar assistindo".
 *
 * Serve também os canais ao vivo ([abrirCanal]), que não têm minuto: o olheiro só avisa que a imagem está passando.
 */
class WebPlayerActivity : ComponentActivity() {
    private lateinit var raiz: FrameLayout
    private lateinit var barra: LinearLayout
    private lateinit var botaoFonte: TextView
    private var web: WebView? = null
    private var telaCheia: View? = null
    private var aoSairDaTelaCheia: WebChromeClient.CustomViewCallback? = null
    private var fonte = FontesWeb.todas.first()
    private lateinit var titulo: FontesWeb.Titulo
    private var canal: String? = null // nome do canal; null = filme ou episódio
    private var canalSeg = 0 // segundos de canal no ar nesta fonte
    private val chave get() = canal?.let { "canal:" + CanaisWeb.chave(it) } ?: titulo.chave
    private var entrada: Entry? = null // sem ela o app toca, mas não tem onde guardar o minuto
    private val inicio = AtomicLong() // segundos: o ponto que o olheiro ainda vai pedir (lido em outra linha de execução)
    private var retomarMs = 0L
    private var ultimo: FontesWeb.Tempo? = null
    private var tocadoSeg = 0.0
    private var lembrada: String? = null // a fonte que já ficou guardada como a última deste título
    private var guardadoMs = 0L
    private var escolhendo by mutableStateOf(false) // a folha de fontes está aberta
    private var recado by mutableStateOf(Recado.NADA)
    private val conferir = Runnable { conferirSeTocou() }
    private val esconder = Runnable { barra.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        titulo = FontesWeb.Titulo(
            intent.getLongExtra(TMDB, 0),
            intent.getIntExtra(TEMPORADA, -1).takeIf { it >= 0 },
            intent.getIntExtra(EPISODIO, -1).takeIf { it >= 0 },
        )
        canal = intent.getStringExtra(CANAL)
        val pedida = savedInstanceState?.getString(FONTE) ?: intent.getStringExtra(FONTE)
        fonte = canal?.let { c ->
            val lista = fontesDoCanal(c)
            val id = pedida ?: LocalStore.lerTexto(FONTE_DO_CANAL + chave)
            lista.firstOrNull { it.id == id } ?: lista.firstOrNull() ?: run { finish(); return }
        } ?: FontesWeb.porId(pedida ?: ultimaFonte(titulo))
        entrada = intent.getStringExtra(ENTRADA)?.let { runCatching { json.decodeFromString(Entry.serializer(), it) }.getOrNull() }
        retomarMs = entrada?.let { Repository.getResume(it.url) } ?: 0L
        raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        botaoFonte = botao("") { escolhendo = true }
        barra = LinearLayout(this).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(botao("‹  Voltar") { finish() })
            addView(botaoFonte, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
        }
        // antes da barra: fica por baixo dela e da tela cheia do player
        raiz.addView(recados(), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        raiz.addView(barra, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
        raiz.addView(folha(), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        setContentView(raiz)
        esconderBarrasDoSistema()
        onBackPressedDispatcher.addCallback(this) { if (telaCheia != null) sairDaTelaCheia() else finish() }

        // aparelho sem o componente que abre páginas (raro, mas existe): avisa em vez de fechar o app
        val w = runCatching { criarWeb() }.getOrNull()
        if (w == null) {
            Toast.makeText(this, "Este celular não consegue abrir as fontes da web", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        web = w
        raiz.addView(w, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        abrirFonte()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun criarWeb() = WebView(this).apply {
        setBackgroundColor(Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // Ligado para o pedido de janela nova chegar em onCreateWindow, que recusa. Desligado, o anúncio abriria aqui
        // mesmo, no lugar do filme.
        settings.setSupportMultipleWindows(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        addJavascriptInterface(Ponte(), FontesWeb.PONTE)
        // o player fica num quadro de outro site: só um código posto antes de a página abrir chega lá dentro
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, FontesWeb.OLHEIRO, setOf("*"))
        }
        webViewClient = Navegacao()
        webChromeClient = Janelas()
    }

    private fun abrirFonte() {
        sairDaTelaCheia()
        botaoFonte.text = "Pela web: ${fonte.nome}  ▾"
        recado = Recado.ABRINDO
        raiz.removeCallbacks(conferir)
        raiz.postDelayed(conferir, PACIENCIA)
        mostrarBarra()
        ultimo = null
        tocadoSeg = 0.0
        canalSeg = 0
        testadas[chave] = testadas(chave) + fonte.id
        val ponto = retomarMs / 1000
        inicio.set(if (fonte.avisaTempo) 0 else ponto)
        val endereco = fonte.endereco(titulo.tmdb, titulo.temporada, titulo.episodio, ponto)
        web?.loadDataWithBaseURL(FontesWeb.SITE, FontesWeb.pagina(endereco), "text/html", "utf-8", null)
    }

    private fun folha() = ComposeView(this).apply {
        setContent {
            W4Theme {
                if (escolhendo) FolhaDeFontes(
                    atual = fonte.id,
                    testadas = testadas(chave),
                    canal = canal,
                    serie = titulo.serie,
                    onFechar = { escolhendo = false },
                ) { nova -> escolhendo = false; trocar(nova) }
            }
        }
    }

    private fun recados() = ComposeView(this).apply {
        setContent {
            W4Theme {
                when (recado) {
                    Recado.ABRINDO -> AbrindoPelaWeb(fonte.nome)
                    Recado.PARADO -> {
                        val proxima = proximaFonte(fonte.id, testadas(chave), canal)
                        NaoEstaTocando(proxima.nome, { trocar(proxima) }) { recado = Recado.NADA }
                    }
                    Recado.NADA -> Unit
                }
            }
        }
    }

    private fun trocar(nova: FontesWeb.Fonte) {
        guardar() // a outra fonte começa de onde esta parou
        fonte = nova
        if (canal == null) LocalStore.gravarTexto(FONTE_USADA, nova.id)
        abrirFonte()
    }

    /** Passou um tempo e o vídeo não andou: oferece a próxima fonte. Com a folha aberta ou o app atrás, espera mais. */
    private fun conferirSeTocou() {
        // sem o olheiro não dá para saber se as fontes que não avisam o minuto estão tocando: não incomoda à toa
        if (ultimo != null || canalSeg > 0 || !(fonte.avisaTempo || WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))) return
        if (escolhendo || !Repository.playbackActive) raiz.postDelayed(conferir, 5_000)
        else { Log.i(TAG, "não começou: ${fonte.id}"); recado = Recado.PARADO }
    }

    /**
     * O que a página pode chamar no app. Qualquer quadro dela alcança isto, até o de um anúncio: por isso só recebe o
     * minuto, que é conferido antes de ser guardado, e só devolve o ponto de onde começar.
     */
    private inner class Ponte {
        /** O aviso de tempo das fontes que o mandam, igual o site recebe. */
        @JavascriptInterface
        fun mensagem(texto: String) {
            val t = FontesWeb.tempoDe(texto) ?: return
            runOnUiThread { if (fonte.avisaTempo) anotar(t) }
        }

        /** O olheiro achou o filme e pergunta de onde começar. Só a primeira vez: depois a pessoa pode ter voltado a cena. */
        @JavascriptInterface
        fun inicio(): Double = inicio.getAndSet(0).toDouble()

        @JavascriptInterface
        fun video(posicao: Double, duracao: Double) {
            val t = FontesWeb.tempo(posicao, duracao) ?: return
            runOnUiThread { if (canal != null) noAr() else if (!fonte.avisaTempo) anotar(t) }
        }

        /** Tem imagem passando num vídeo que não é filme. Só interessa quando o que se abriu foi um canal. */
        @JavascriptInterface
        fun canal() = runOnUiThread { if (canal != null) noAr() }
    }

    /** Mais um segundo de canal no ar. Passou de um minuto, é a fonte que abre da próxima vez neste canal. */
    private fun noAr() {
        recado = Recado.NADA
        if (++canalSeg == 1) Log.i(TAG, "canal com imagem: ${fonte.id}")
        if (canalSeg != 60) return
        Log.i(TAG, "canal no ar: ${fonte.id}")
        testadas[chave] = testadas(chave) - fonte.id
        LocalStore.gravarTexto(FONTE_DO_CANAL + chave, fonte.id)
    }

    private fun anotar(t: FontesWeb.Tempo) {
        if (canal != null) return
        if (isDestroyed) return
        // o player passou sozinho para outro episódio: o minuto não é deste
        if (t.episodio != null && (t.episodio != titulo.episodio || (t.temporada ?: titulo.temporada) != titulo.temporada)) return
        val andou = t.posicao - (ultimo?.posicao ?: t.posicao)
        if (andou > 0 && andou < 20) tocadoSeg += andou
        // tocou de verdade: não é uma das que "já foram testadas" sem sucesso
        if (tocadoSeg > 60) {
            testadas[chave] = testadas(chave) - fonte.id
            if (lembrada != fonte.id) {
                lembrada = fonte.id
                Repository.lembrarFonteWeb(titulo, entrada, fonte)
            }
        }
        ultimo = t
        recado = Recado.NADA
        // A cada 10 s basta. O pulo na barra do player também cai aqui.
        if (abs(t.posicao * 1000 - guardadoMs) >= 10_000) guardar()
    }

    private fun guardar() {
        val t = ultimo ?: return
        val posMs = (t.posicao * 1000).toLong()
        // A fonte não obedeceu o ponto e abriu do começo: guardar agora apagaria onde a pessoa estava. Só depois de um
        // minuto vendo dali é que o novo ponto vale.
        if (posMs < retomarMs - 30_000 && tocadoSeg < 60) return
        if (posMs == guardadoMs) return
        Log.i(TAG, "tocando: ${fonte.id} ${t.posicao.toInt()}/${t.duracao.toInt()} s")
        guardadoMs = posMs
        retomarMs = posMs
        val e = entrada ?: return
        if (posMs < 5_000) return
        Repository.addRecent(e)
        Repository.saveResume(e.url, posMs, (t.duracao * 1000).toLong())
    }

    private enum class Recado { NADA, ABRINDO, PARADO }

    private inner class Navegacao : WebViewClient() {
        /**
         * A página de fora é nossa e nunca muda de endereço: quem tenta é anúncio, levando a tela inteira embora.
         * Dentro do quadro o player navega à vontade, mas só em páginas (nada de abrir loja ou outro aplicativo).
         */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val bloqueia = request.isForMainFrame || request.url.scheme !in PAGINAS + INTERNOS
            if (bloqueia) Log.i(TAG, "saída bloqueada")
            return bloqueia
        }

        // Android 6: só avisa das trocas da página inteira e dos endereços de aplicativo, os dois casos que se bloqueia
        @Deprecated("Android 6")
        override fun shouldOverrideUrlLoading(view: WebView, url: String) = url.substringBefore(':') !in INTERNOS

        override fun onPageFinished(view: WebView, url: String?) {
            Log.i(TAG, "página pronta: ${fonte.id}")
            if (recado == Recado.ABRINDO) recado = Recado.NADA
        }

        /** Faltou memória e o Android derrubou a página. Sem tratar isto, ele derrubaria o app junto. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "a página caiu")
            raiz.removeView(view)
            view.destroy()
            web = null
            Toast.makeText(this@WebPlayerActivity, "A fonte parou de responder. Tente outra.", Toast.LENGTH_LONG).show()
            finish()
            return true
        }
    }

    private inner class Janelas : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            Log.i(TAG, "janela bloqueada")
            return false
        }

        // avisos que travam a tela ("você ganhou um prêmio") são só de anúncio: responde "cancelar" sem mostrar
        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }

        /** Câmera, microfone e afins: nunca. Só o vídeo protegido, que alguns players usam. */
        override fun onPermissionRequest(request: PermissionRequest) {
            val video = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
            if (video in request.resources) request.grant(arrayOf(video)) else request.deny()
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (telaCheia != null) { callback.onCustomViewHidden(); return }
            telaCheia = view
            aoSairDaTelaCheia = callback
            view.setBackgroundColor(Color.BLACK)
            // por cima da página e por baixo da nossa barra
            raiz.addView(view, raiz.indexOfChild(barra), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            esconderBarrasDoSistema()
        }

        override fun onHideCustomView() = sairDaTelaCheia()
    }

    private fun sairDaTelaCheia() {
        val v = telaCheia ?: return
        telaCheia = null // antes do aviso, que chama esta função de novo
        raiz.removeView(v)
        aoSairDaTelaCheia?.onCustomViewHidden()
        aoSairDaTelaCheia = null
    }

    /** O toque vai para a página, mas passa por aqui antes: é a deixa para mostrar o Voltar e a troca de fonte. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) mostrarBarra()
        return super.dispatchTouchEvent(ev)
    }

    private fun mostrarBarra() {
        barra.visibility = View.VISIBLE
        barra.removeCallbacks(esconder)
        barra.postDelayed(esconder, 4_000)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) esconderBarrasDoSistema()
    }

    private fun esconderBarrasDoSistema() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(FONTE, fonte.id)
    }

    override fun onPause() {
        guardar()
        Repository.playbackActive = false
        web?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        Repository.playbackActive = true // o guia de TV espera: baixar aquilo tudo agora disputaria a internet com o filme
        web?.onResume()
    }

    override fun onDestroy() {
        // canal sem player fecha antes de montar a tela
        if (::barra.isInitialized) barra.removeCallbacks(esconder)
        if (::raiz.isInitialized) raiz.removeCallbacks(conferir)
        // fora da tela antes de destruir: senão o som continua por um instante e o Android reclama
        web?.let { raiz.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun botao(texto: String, aoTocar: () -> Unit) = TextView(this).apply {
        text = texto
        setTextColor(Color.WHITE)
        textSize = 14f
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0xB8111216.toInt()) }
        setOnClickListener { aoTocar() }
    }

    companion object {
        private const val TAG = "FontesWeb"
        private const val PACIENCIA = 25_000L // tempo para a página abrir e o vídeo começar
        private val PAGINAS = setOf("https", "http")
        private val INTERNOS = setOf("about", "blob", "data") // pedaços que o próprio player monta
        private const val TMDB = "tmdb"
        private const val TEMPORADA = "temporada"
        private const val EPISODIO = "episodio"
        private const val FONTE = "fonte"
        private const val ENTRADA = "entrada"
        private const val FONTE_USADA = "fonte_web"
        private const val CANAL = "canal"
        private const val FONTE_DO_CANAL = "fonte_web_" // + a chave do canal
        private val json = Json { ignoreUnknownKeys = true }
        private val testadas = HashMap<String, Set<String>>() // só até o app fechar: amanhã a mesma fonte pode abrir

        /** As fontes já abertas neste título que não chegaram a tocar. */
        fun testadas(titulo: FontesWeb.Titulo): Set<String> = testadas(titulo.chave)
        private fun testadas(chave: String): Set<String> = testadas[chave].orEmpty()

        /** A última que tocou este título; sem ela, a última escolhida em qualquer um. */
        fun ultimaFonte(titulo: FontesWeb.Titulo): String? =
            Repository.fonteWebDe(titulo) ?: LocalStore.lerTexto(FONTE_USADA)

        /** Canal ao vivo pelo nome do catálogo. Abre na última fonte que funcionou nele. */
        fun abrirCanal(context: Context, canal: String) =
            context.startActivity(Intent(context, WebPlayerActivity::class.java).putExtra(CANAL, canal))

        /**
         * [entrada] é o título como o app o guarda (do catálogo ou de [Repository.webEntry]): é nela que fica o minuto.
         * Sem [fonte], abre a [ultimaFonte].
         */
        fun abrir(context: Context, titulo: FontesWeb.Titulo, entrada: Entry, fonte: FontesWeb.Fonte? = null) {
            if (fonte != null) LocalStore.gravarTexto(FONTE_USADA, fonte.id)
            context.startActivity(
                Intent(context, WebPlayerActivity::class.java)
                    .putExtra(FONTE, fonte?.id)
                    .putExtra(TMDB, titulo.tmdb)
                    .putExtra(TEMPORADA, titulo.temporada ?: -1)
                    .putExtra(EPISODIO, titulo.episodio ?: -1)
                    .putExtra(ENTRADA, json.encodeToString(Entry.serializer(), entrada)),
            )
        }
    }
}
