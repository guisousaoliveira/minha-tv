package dev.guisousa.minhatv.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource

/**
 * Fontes ao vivo em .ts que o servidor entrega em pedaços: cada pedido devolve só uns 40 s de vídeo e fecha
 * (visto no ESPN FHD, Chapolin 24h e outros). O player achava que a transmissão tinha acabado: aparecia
 * "reconectando" a cada 40 s e, às vezes, a imagem parava de vez no fim do pedaço (o som acabava, o vídeo ficava
 * esperando e nenhum aviso chegava, então o vigia não percebia).
 *
 * Agora, quando faltam poucos segundos para o pedaço acabar, o próximo já é pedido e entra na fila do player, que
 * passa de um para o outro sem parar a imagem. Se mesmo assim a imagem empacar no fim, pula para o próximo na hora.
 * Uma só para a prévia ([LivePreviewVideo]) e a tela cheia ([PlayerActivity]): as duas usam o mesmo player ([LiveSession.emenda]).
 */
@OptIn(UnstableApi::class)
internal class EmendaAoVivo {
    /** Monta de novo a fonte que está tocando agora (definido por quem abriu a fonte). */
    var montar: (() -> MediaSource)? = null
    private val janela = Timeline.Window()
    private var quadros = -1
    private var quadrosParadoMs = 0L

    /** Nova fonte aberta: esquece o que sabia da anterior. */
    fun zerar(m: (() -> MediaSource)?) {
        montar = m
        quadros = -1
        quadrosParadoMs = 0L
    }

    enum class Acao { NADA, REABRIR }

    /**
     * Chamar a cada 2 s enquanto deveria estar tocando. Põe o próximo pedaço na fila quando está acabando e
     * devolve [Acao.REABRIR] quando a imagem empacou (no fim do pedaço ou com o vídeo parado e o som seguindo).
     */
    fun conferir(p: ExoPlayer): Acao {
        val tl = p.currentTimeline
        if (tl.isEmpty || p.playbackState != Player.STATE_READY) { quadrosParadoMs = 0; return Acao.NADA }
        val w = tl.getWindow(p.currentMediaItemIndex, janela)
        val emPedacos = !w.isDynamic && w.durationMs != C.TIME_UNSET && w.durationMs > 0
        if (emPedacos) {
            val temProximo = p.currentMediaItemIndex < p.mediaItemCount - 1
            val falta = w.durationMs - p.currentPosition
            // só depois que o pedaço terminou de baixar: enquanto baixa, a duração ainda está crescendo
            if (!temProximo && falta <= 6_000 && !p.isLoading && p.bufferedPosition >= w.durationMs) {
                montar?.invoke()?.let {
                    android.util.Log.i("MinhaTV", "ao vivo: pedaço de ${w.durationMs / 1000} s acabando, já pedindo o próximo")
                    p.addMediaSource(it)
                }
            }
            // o relógio passou do fim e o player não trocou sozinho: o vídeo ficou esperando um quadro que não vem
            if (falta < -2_000) {
                android.util.Log.w("MinhaTV", "ao vivo: passou do fim do pedaço sem trocar")
                if (temProximo) { p.seekToNextMediaItem(); return Acao.NADA }
                return Acao.REABRIR
            }
        }
        // imagem congelada com o som andando: o contador de quadros mostrados não sobe por 10 s
        if (p.videoFormat == null) { quadrosParadoMs = 0; return Acao.NADA }
        val c = p.videoDecoderCounters ?: return Acao.NADA
        c.ensureUpdated()
        val agora = c.renderedOutputBufferCount
        if (agora != quadros) { quadros = agora; quadrosParadoMs = 0; return Acao.NADA }
        quadrosParadoMs += 2000
        if (quadrosParadoMs >= 10_000) {
            quadrosParadoMs = 0
            android.util.Log.w("MinhaTV", "ao vivo: imagem congelada 10 s (som seguindo), reabrindo")
            return Acao.REABRIR
        }
        return Acao.NADA
    }

    /** Passou para o próximo pedaço: tira os anteriores da fila e recomeça a contagem de quadros. */
    fun aposTroca(p: ExoPlayer) {
        val i = p.currentMediaItemIndex
        if (i > 0) p.removeMediaItems(0, i)
        quadros = -1
        quadrosParadoMs = 0L
    }
}
