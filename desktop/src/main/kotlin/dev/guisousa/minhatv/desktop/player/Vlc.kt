package dev.guisousa.minhatv.desktop.player

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import dev.guisousa.minhatv.data.Log
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.nio.ByteBuffer

/**
 * Carrega o libVLC que vai junto com o app (pasta "vlc" nos recursos do instalador).
 * Se não achar (rodando de um jeito estranho), tenta o VLC instalado no Windows.
 */
object Vlc {
    @Volatile var erro: String? = null
        private set

    val factory: MediaPlayerFactory? by lazy {
        try {
            val res = System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }
            if (res != null && File(res, "libvlc.dll").exists()) {
                System.setProperty("jna.library.path", res.absolutePath)
                Log.i("VLC embutido em $res")
            } else {
                Log.w("VLC embutido não encontrado ($res); procurando o VLC instalado")
            }
            if (!NativeDiscovery().discover()) Log.w("NativeDiscovery não achou o VLC")
            // DirectSound pausa/retoma na hora sem o engasgo/sobra de áudio do buffer WASAPI (mmdevice) no VLC 3.
            val base = arrayOf(
                "--quiet", "--no-video-title-show", "--no-osd", "--no-snapshot-preview", "--no-stats",
                "--no-sub-autodetect-file", "--avcodec-hw=any", "--aout=directsound,mmdevice",
            )
            // Filme com áudio Dolby (AC3/E-AC3/DTS): sem isto o VLC manda o som "cru" para a saída (passthrough) e
            // monitor/TV no HDMI que diz aceitar mas não decodifica fica mudo. Assim o VLC sempre decodifica.
            val semPassthrough = arrayOf("--mmdevice-passthrough=0", "--no-spdif")
            // Sem o índice (plugins.dat) o VLC carrega as 300 DLLs uma a uma toda vez que o app abre. Na primeira
            // abertura de cada versão instalada ele grava o índice; a data igual à da DLL diz de qual versão ele é.
            val dll = res?.let { File(it, "libvlc.dll") }?.takeIf { it.exists() }
            val indice = res?.let { File(it, "plugins/plugins.dat") }
            val refazer = dll != null && indice != null && indice.lastModified() != dll.lastModified()
            val extra = if (refazer) arrayOf("--reset-plugins-cache") else emptyArray()
            runCatching { MediaPlayerFactory(*base, *semPassthrough, *extra) }
                .onFailure { Log.w("VLC não aceitou as opções de áudio; abrindo sem elas", it) }
                .getOrElse { MediaPlayerFactory(*base) }
                .also { if (refazer && indice!!.exists()) indice.setLastModified(dll!!.lastModified()) }
                .also { Log.i("libVLC ${it.application().version()}") }
        } catch (t: Throwable) {
            Log.e("não consegui carregar o VLC", t)
            erro = "Não consegui iniciar o player (VLC): ${t.message}"
            null
        }
    }
}

private interface CLib : Library {
    fun memcpy(dst: Pointer, src: Pointer, n: Long): Pointer
    companion object { val I: CLib = Native.load("msvcrt", CLib::class.java) }
}

/**
 * Recebe os quadros do VLC (BGRA) e guarda em dois Bitmaps do Skia (um sendo escrito, outro na tela).
 * Assim o vídeo é desenhado pelo próprio Compose e os controles ficam por cima.
 * Em mosaico (vários canais ao mesmo tempo), [maxWidth] reduz a resolução para economizar CPU/memória.
 */
class VideoFrames(private val maxWidth: Int = 1920, private val onFrame: () -> Unit) {
    @Volatile var front: Bitmap? = null
        private set
    @Volatile var width = 0
        private set
    @Volatile var height = 0
        private set
    @Volatile var frames = 0L
        private set

    private var back: Bitmap? = null
    private val lock = Any()

    val formatCallback = object : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            // limita a largura máxima: menos memória e cópia por quadro (o VLC reduz sozinho)
            var w = sourceWidth.coerceAtLeast(2)
            var h = sourceHeight.coerceAtLeast(2)
            if (w > maxWidth) { h = (h * maxWidth.toLong() / w).toInt(); w = maxWidth }
            w = w and 1.inv(); h = h and 1.inv()
            synchronized(lock) {
                val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                back = Bitmap().apply { allocPixels(info) }
                front = Bitmap().apply { allocPixels(info) }
                width = w; height = h
            }
            return RV32BufferFormat(w, h)
        }

        override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
    }

    val renderCallback = object : RenderCallback {
        override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat) {
            val src = nativeBuffers.firstOrNull() ?: return
            synchronized(lock) {
                val b = back ?: return
                val pm = b.peekPixels() ?: return
                val n = minOf(src.capacity().toLong(), pm.rowBytes.toLong() * height)
                CLib.I.memcpy(Pointer(pm.addr), Native.getDirectBufferPointer(src), n)
                b.notifyPixelsChanged()
                back = front
                front = b
                frames++
            }
            onFrame()
        }
    }

    /** Usa o quadro da frente sem o VLC trocar no meio do desenho. */
    fun <T> withFront(block: (Bitmap) -> T): T? = synchronized(lock) { front?.let(block) }

    fun clear() = synchronized(lock) {
        front?.close(); back?.close()
        front = null; back = null; width = 0; height = 0; frames = 0
    }
}
