package dev.guisousa.badwolf.mobile.player

import android.annotation.SuppressLint
import android.app.AlertDialog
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
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.guisousa.badwolf.mobile.R
import dev.guisousa.minhatv.core.FontesWeb

/**
 * Toca uma das [FontesWeb] dentro do app. É a página do player de outro site, sozinha na tela: sem as outras abas do
 * navegador e sem as janelas que os anúncios abrem, que jogam o filme para trás.
 *
 * O app não enxerga o vídeo (é a página que toca), então aqui não há "continuar assistindo" nem escolha de áudio.
 */
class WebPlayerActivity : ComponentActivity() {
    private lateinit var raiz: FrameLayout
    private lateinit var barra: LinearLayout
    private lateinit var carregando: ProgressBar
    private lateinit var botaoFonte: TextView
    private var web: WebView? = null
    private var telaCheia: View? = null
    private var aoSairDaTelaCheia: WebChromeClient.CustomViewCallback? = null
    private var fonte = FontesWeb.todas.first()
    private val esconder = Runnable { barra.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fonte = FontesWeb.porId(savedInstanceState?.getString(FONTE) ?: intent.getStringExtra(FONTE))
        raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        carregando = ProgressBar(this)
        botaoFonte = botao("") { trocarFonte() }
        barra = LinearLayout(this).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(botao("‹  Voltar") { finish() })
            addView(botaoFonte, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
        }
        raiz.addView(carregando, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        raiz.addView(barra, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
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
        webViewClient = Navegacao()
        webChromeClient = Janelas()
    }

    private fun abrirFonte() {
        sairDaTelaCheia()
        botaoFonte.text = "Fonte: ${fonte.nome}  ▾"
        carregando.visibility = View.VISIBLE
        mostrarBarra()
        val temporada = intent.getIntExtra(TEMPORADA, -1).takeIf { it >= 0 }
        val episodio = intent.getIntExtra(EPISODIO, -1).takeIf { it >= 0 }
        val endereco = fonte.endereco(intent.getLongExtra(TMDB, 0), temporada, episodio)
        web?.loadDataWithBaseURL(FontesWeb.SITE, FontesWeb.pagina(endereco), "text/html", "utf-8", null)
    }

    private fun trocarFonte() {
        val nomes = FontesWeb.todas.map { "${it.nome} · ${it.audio.nome}" }.toTypedArray()
        AlertDialog.Builder(this, R.style.Theme_BadWolf_Dialog)
            .setTitle("Fontes da web")
            .setSingleChoiceItems(nomes, FontesWeb.todas.indexOf(fonte)) { d, i ->
                d.dismiss()
                fonte = FontesWeb.todas[i]
                abrirFonte()
            }
            .setNegativeButton("Cancelar", null)
            .setOnDismissListener { esconderBarrasDoSistema() }
            .show()
    }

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
            carregando.visibility = View.GONE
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

    override fun onPause() { web?.onPause(); super.onPause() }

    override fun onResume() { super.onResume(); web?.onResume() }

    override fun onDestroy() {
        barra.removeCallbacks(esconder)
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
        private val PAGINAS = setOf("https", "http")
        private val INTERNOS = setOf("about", "blob", "data") // pedaços que o próprio player monta
        private const val TMDB = "tmdb"
        private const val TEMPORADA = "temporada"
        private const val EPISODIO = "episodio"
        private const val FONTE = "fonte"

        /** Sem temporada e episódio é filme. */
        fun abrir(context: Context, fonte: FontesWeb.Fonte, tmdb: Long, temporada: Int? = null, episodio: Int? = null) {
            context.startActivity(
                Intent(context, WebPlayerActivity::class.java)
                    .putExtra(FONTE, fonte.id)
                    .putExtra(TMDB, tmdb)
                    .putExtra(TEMPORADA, temporada ?: -1)
                    .putExtra(EPISODIO, episodio ?: -1),
            )
        }
    }
}
