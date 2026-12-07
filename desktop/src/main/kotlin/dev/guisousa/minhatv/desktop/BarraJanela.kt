package dev.guisousa.minhatv.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.guisousa.minhatv.data.Log
import java.awt.Window

/**
 * Janela sem a barra de título do Windows: o app ocupa a janela inteira (o banner vai até o topo) e os botões
 * de minimizar/maximizar/fechar são desenhados pelo próprio app (BotoesJanela).
 *
 * Não usamos "janela sem borda" do Java porque ela perde o redimensionar pelas bordas, o encaixe nas laterais
 * (Aero Snap) e a sombra. Em vez disso a janela continua normal para o Windows, e só respondemos duas perguntas
 * dele: "qual o tamanho da área do app?" (a janela toda, sem barra) e "o que tem neste ponto?" (borda para
 * redimensionar, faixa do topo para arrastar, ou o app). Assim arrastar, dois cliques para maximizar,
 * encaixar e redimensionar continuam do jeito do Windows.
 */
object BarraJanela {
    /** Altura e largura dos 3 botões, em dp (iguais ao BotoesJanela). */
    const val ALTURA_DP = 32
    /**
     * Faixa do topo que arrasta a janela. Mais fina que os botões porque o que fica nela não recebe clique:
     * assim não rouba o clique do Voltar, da Busca e do perfil, que ficam um pouco mais abaixo.
     */
    const val ALTURA_ARRASTAR_DP = 16
    const val LARGURA_BOTOES_DP = 3 * 46

    @Suppress("FunctionName")
    private interface Dwm : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: Pointer, attr: Int, value: IntByReference, size: Int): Int
    }

    private interface WndProc : com.sun.jna.win32.StdCallLibrary.StdCallCallback {
        fun callback(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long
    }

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun FindWindowW(className: String?, title: String?): Pointer?
        fun SetWindowLongPtrW(hwnd: Pointer, index: Int, proc: WndProc): Pointer?
        fun GetWindowLongPtrW(hwnd: Pointer, index: Int): Long
        fun CallWindowProcW(prev: Pointer, hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long
        fun GetWindowRect(hwnd: Pointer, rect: TelaCheia.Rect): Boolean
        fun IsZoomed(hwnd: Pointer): Boolean
        fun GetDpiForWindow(hwnd: Pointer): Int
        fun GetSystemMetricsForDpi(index: Int, dpi: Int): Int
        fun SetWindowPos(hwnd: Pointer, after: Pointer?, x: Int, y: Int, cx: Int, cy: Int, flags: Int): Boolean
        fun EnumChildWindows(parent: Pointer, cb: EnumProc, data: Pointer?): Boolean
    }

    private interface EnumProc : com.sun.jna.win32.StdCallLibrary.StdCallCallback {
        fun callback(hwnd: Pointer, data: Pointer?): Boolean
    }

    private const val GWLP_WNDPROC = -4
    private const val GWL_STYLE = -16
    private const val WS_THICKFRAME = 0x00040000L
    private const val WM_NCCALCSIZE = 0x0083
    private const val WM_NCHITTEST = 0x0084
    private const val HTCAPTION = 2L
    private const val HTTRANSPARENT = -1L
    private const val HTLEFT = 10L
    private const val HTRIGHT = 11L
    private const val HTTOP = 12L
    private const val HTTOPLEFT = 13L
    private const val HTTOPRIGHT = 14L
    private const val HTBOTTOM = 15L
    private const val HTBOTTOMLEFT = 16L
    private const val HTBOTTOMRIGHT = 17L
    private const val SM_CXFRAME = 32
    private const val SM_CYFRAME = 33
    private const val SM_CXPADDEDBORDER = 92
    private const val SWP_FRAMECHANGED = 0x0020
    private const val SWP_NOMOVE = 0x0002
    private const val SWP_NOSIZE = 0x0001
    private const val SWP_NOZORDER = 0x0004
    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20

    private val dwm: Dwm? by lazy {
        runCatching { Native.load("dwmapi", Dwm::class.java, W32APIOptions.DEFAULT_OPTIONS) }.getOrNull()
    }
    private val user32: User32? by lazy {
        runCatching { Native.load("user32", User32::class.java, W32APIOptions.DEFAULT_OPTIONS) }.getOrNull()
    }

    // guardados para o coletor de lixo não apagar a função que o Windows chama
    private var proc: WndProc? = null
    private var anterior: Pointer? = null
    private var janelaPrincipal: Pointer? = null
    // a área do Compose é uma janela filha por cima de tudo: ela também precisa ser "ensinada"
    private val filhas = mutableMapOf<Pointer, Pair<WndProc, Pointer>>()

    /** True quando a barra foi tirada: aí o app desenha os botões da janela. */
    var ativa by mutableStateOf(false)
        private set

    fun aplicar(janela: Window, titulo: String?) {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows") || proc != null) return
        val u = user32 ?: return
        val hwnd = runCatching { Native.getWindowPointer(janela) }.getOrNull()
            ?: titulo?.let { t -> runCatching { u.FindWindowW(null, t) }.getOrNull() }
            ?: return
        runCatching {
            // borda e sombra no tema escuro, combinando com o app
            dwm?.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, IntByReference(1), 4)
            val p = object : WndProc {
                override fun callback(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long =
                    runCatching { tratar(u, hwnd, msg, wParam, lParam) }.getOrNull()
                        ?: u.CallWindowProcW(anterior!!, hwnd, msg, wParam, lParam)
            }
            proc = p
            anterior = u.SetWindowLongPtrW(hwnd, GWLP_WNDPROC, p) ?: error("SetWindowLongPtr falhou")
            janelaPrincipal = hwnd
            ensinarFilhas(u, hwnd)
            ativa = true
            // pede para o Windows recalcular a moldura já sem a barra
            u.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FRAMECHANGED or SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER)
        }.onFailure { Log.w("não deu para tirar a barra da janela: ${it.message}"); ativa = false }
    }

    /**
     * O Compose desenha numa janela filha que cobre a janela inteira, então é ela que recebe o mouse primeiro.
     * Nas bordas e na faixa do topo ela responde "transparente", e o Windows pergunta para a janela principal
     * (que responde "borda" ou "arrastar"). No resto, segue normal para o app receber os cliques.
     */
    private fun ensinarFilhas(u: User32, principal: Pointer) {
        val achadas = mutableListOf<Pointer>()
        u.EnumChildWindows(principal, object : EnumProc {
            override fun callback(hwnd: Pointer, data: Pointer?): Boolean { achadas += hwnd; return true }
        }, null)
        for (filha in achadas) {
            if (filhas.containsKey(filha)) continue
            val antRef = arrayOfNulls<Pointer>(1)
            val p = object : WndProc {
                override fun callback(hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long {
                    val ant = antRef[0]
                    if (msg == WM_NCHITTEST) {
                        val dono = janelaPrincipal
                        val zona = runCatching {
                            if (dono != null && u.GetWindowLongPtrW(dono, GWL_STYLE) and WS_THICKFRAME != 0L) ondeEsta(u, dono, lParam) else null
                        }.getOrNull()
                        if (zona != null) return HTTRANSPARENT
                    }
                    return if (ant != null) u.CallWindowProcW(ant, hwnd, msg, wParam, lParam) else 0L
                }
            }
            // guarda o anterior antes de trocar, para nenhuma mensagem chegar sem ter para onde ir
            antRef[0] = Pointer(u.GetWindowLongPtrW(filha, GWLP_WNDPROC))
            val ant = runCatching { u.SetWindowLongPtrW(filha, GWLP_WNDPROC, p) }.getOrNull() ?: continue
            antRef[0] = ant
            filhas[filha] = p to ant
        }
    }

    /** Devolve a resposta para as mensagens que tratamos; null = deixa o Java/Windows responder. */
    private fun tratar(u: User32, hwnd: Pointer, msg: Int, wParam: Long, lParam: Long): Long? = when (msg) {
        WM_NCCALCSIZE -> if (wParam != 0L) {
            // área do app = janela inteira. Maximizada, o Windows põe a janela um pouco para fora da tela
            // (a borda invisível); aí recuamos essa borda para nada ficar cortado.
            if (u.IsZoomed(hwnd)) {
                val dpi = u.GetDpiForWindow(hwnd).takeIf { it > 0 } ?: 96
                val pad = u.GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi)
                val bx = u.GetSystemMetricsForDpi(SM_CXFRAME, dpi) + pad
                val by = u.GetSystemMetricsForDpi(SM_CYFRAME, dpi) + pad
                val r = Pointer(lParam)
                r.setInt(0, r.getInt(0) + bx)
                r.setInt(4, r.getInt(4) + by)
                r.setInt(8, r.getInt(8) - bx)
                r.setInt(12, r.getInt(12) - by)
            }
            0L
        } else null
        WM_NCHITTEST -> {
            val padrao = u.CallWindowProcW(anterior!!, hwnd, msg, wParam, lParam)
            // na tela cheia (sem moldura) não tem borda nem faixa para arrastar
            if (u.GetWindowLongPtrW(hwnd, GWL_STYLE) and WS_THICKFRAME == 0L) padrao
            else ondeEsta(u, hwnd, lParam) ?: padrao
        }
        else -> null
    }

    private fun ondeEsta(u: User32, hwnd: Pointer, lParam: Long): Long? {
        val x = (lParam and 0xFFFF).toShort().toInt()
        val y = ((lParam shr 16) and 0xFFFF).toShort().toInt()
        val r = TelaCheia.Rect()
        if (!u.GetWindowRect(hwnd, r)) return null
        val escala = (u.GetDpiForWindow(hwnd).takeIf { it > 0 } ?: 96) / 96f
        val maximizada = u.IsZoomed(hwnd)
        val borda = if (maximizada) 0 else (6 * escala).toInt()
        val esq = x < r.left + borda
        val dir = x >= r.right - borda
        val cima = y < r.top + borda
        val baixo = y >= r.bottom - borda
        when {
            cima && esq -> return HTTOPLEFT
            cima && dir -> return HTTOPRIGHT
            baixo && esq -> return HTBOTTOMLEFT
            baixo && dir -> return HTBOTTOMRIGHT
            esq -> return HTLEFT
            dir -> return HTRIGHT
            cima -> return HTTOP
            baixo -> return HTBOTTOM
        }
        val topo = r.top + if (maximizada) {
            val dpi = u.GetDpiForWindow(hwnd).takeIf { it > 0 } ?: 96
            u.GetSystemMetricsForDpi(SM_CYFRAME, dpi) + u.GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi)
        } else 0
        val faixa = y < topo + (ALTURA_ARRASTAR_DP * escala).toInt()
        val nosBotoes = x >= r.right - (LARGURA_BOTOES_DP * escala).toInt() - borda
        return if (faixa && !nosBotoes) HTCAPTION else null
    }
}
