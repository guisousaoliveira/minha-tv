package dev.guisousa.minhatv.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import dev.guisousa.minhatv.data.Log
import java.awt.Window

/**
 * Pinta a barra de título do Windows com as cores do app (fundo quase preto, texto claro), para ela parecer
 * parte da tela em vez daquela faixa branca padrão. Usa o próprio Windows (DWM), então arrastar, encaixar
 * nas laterais, minimizar e maximizar continuam funcionando igual a qualquer janela.
 * No Windows 11 a cor fica exata; no Windows 10 o máximo possível é o tema escuro (barra preta).
 */
object BarraJanela {
    @Suppress("FunctionName")
    private interface Dwm : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: Pointer, attr: Int, value: IntByReference, size: Int): Int
    }

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun FindWindowW(className: String?, title: String?): Pointer?
    }

    private const val DWMWA_USE_IMMERSIVE_DARK_MODE_ANTIGO = 19 // Windows 10 antes da versão 20H1
    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWA_CAPTION_COLOR = 35
    private const val DWMWA_TEXT_COLOR = 36

    /** Cores no formato do Windows (0x00BBGGRR): fundo W4.Bg (#050507), texto W4.Text (#F5F5F7). */
    private const val COR_FUNDO = 0x00070505
    private const val COR_TEXTO = 0x00F7F5F5

    private val dwm: Dwm? by lazy {
        runCatching { Native.load("dwmapi", Dwm::class.java, W32APIOptions.DEFAULT_OPTIONS) }.getOrNull()
    }
    private val user32: User32? by lazy {
        runCatching { Native.load("user32", User32::class.java, W32APIOptions.DEFAULT_OPTIONS) }.getOrNull()
    }

    fun pintar(janela: Window, titulo: String?) {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        val d = dwm ?: return
        val hwnd = runCatching { Native.getWindowPointer(janela) }.getOrNull()
            ?: titulo?.let { t -> runCatching { user32?.FindWindowW(null, t) }.getOrNull() }
            ?: return
        runCatching {
            // tema escuro primeiro (vale também no Windows 10); depois a cor exata (só Windows 11 aceita)
            if (d.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, IntByReference(1), 4) != 0) {
                d.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE_ANTIGO, IntByReference(1), 4)
            }
            d.DwmSetWindowAttribute(hwnd, DWMWA_CAPTION_COLOR, IntByReference(COR_FUNDO), 4)
            d.DwmSetWindowAttribute(hwnd, DWMWA_TEXT_COLOR, IntByReference(COR_TEXTO), 4)
            d.DwmSetWindowAttribute(hwnd, DWMWA_BORDER_COLOR, IntByReference(COR_FUNDO), 4)
        }.onFailure { Log.w("não deu para pintar a barra da janela: ${it.message}") }
    }
}
