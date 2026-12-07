package dev.guisousa.badwolf.mobile.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException

/**
 * Ao vivo em .ts de servidor que entrega em "pacotes" (Chapolin 24h, ESPN...): cada pedido devolve só os últimos
 * ~30 s do canal e fecha. Pedido de novo, o pacote seguinte começa ALGUNS SEGUNDOS ANTES do fim do anterior (os dois
 * se sobrepõem). Colando um pacote no outro, o vídeo voltava no tempo a cada emenda e ficava uns segundos sem imagem
 * (o pedaço repetido começa no meio de uma cena, sem o quadro inicial que o vídeo precisa) — o "Chapolin estranho".
 *
 * Esta fonte fica entre o player e o servidor: quando um pacote acaba ela pede o próximo e joga fora tudo o que já
 * foi entregue (compara o relógio interno de cada quadro de vídeo e de som). O player recebe uma transmissão única e
 * contínua, e como os quadros novos continuam exatamente de onde os anteriores pararam, a imagem não quebra.
 *
 * Cada quadro (PES) é segurado até o próximo começar: se a conexão fechar no meio de um quadro, esse quadro cortado
 * é descartado e vem inteiro no pacote seguinte. Para não baixar o mesmo trecho várias vezes, o próximo pedido espera
 * o servidor juntar conteúdo novo (até 15 s depois do pedido anterior, com folga antes de acabar o que está guardado),
 * e se o servidor recusar o pedido (502) tenta de novo na hora.
 *
 * Se o que chega não parecer .ts, só repassa os bytes, sem mexer.
 */
@OptIn(UnstableApi::class)
class CosturaTs(private val upstream: DataSource) : DataSource {

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = CosturaTs(upstream.createDataSource())
    }

    private var spec: DataSpec? = null
    private var passaDireto = false
    private var jaChegouAlgo = false

    private val entrada = ByteArray(TAM * 128)
    private var entradaTam = 0
    private var saida = ByteArray(TAM * 256)
    private var saidaIni = 0
    private var saidaFim = 0

    // por PID de vídeo/som: último relógio (DTS, ou PTS) já entregue, quadro sendo segurado e se o atual vale
    private val pes = HashSet<Int>()
    private val ultimo = HashMap<Int, Long>()
    private val segurando = HashMap<Int, ByteArrayOutputStream>()
    private val tempoSegurado = HashMap<Int, Long?>()
    private val manter = HashMap<Int, Boolean>()
    private val contador = HashMap<Int, Int>()

    // do pacote atual
    private var abertoEm = 0L
    private var primeiroTempo: Long? = null
    private var ultimoTempo: Long? = null
    private var novos = 0
    private var vazios = 0

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        abrir()
        return C.LENGTH_UNSET.toLong()
    }

    private fun abrir() {
        val s = spec ?: throw IOException("sem endereço")
        // o servidor não volta em posição: sempre pede do começo, o filtro tira o que já foi entregue
        upstream.open(if (s.position != 0L || s.length != C.LENGTH_UNSET.toLong()) s.buildUpon().setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build() else s)
        abertoEm = SystemClock.elapsedRealtime()
        primeiroTempo = null; ultimoTempo = null; novos = 0
        entradaTam = 0
        // reabertura: o primeiro pedaço de cada quadro pode vir pela metade, então só aceita a partir de um começo
        for (pid in pes) manter[pid] = false
        for (b in segurando.values) b.reset()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (saidaIni == saidaFim) {
            if (passaDireto) return upstream.read(buffer, offset, length)
            val n = upstream.read(entrada, entradaTam, entrada.size - entradaTam)
            if (n == C.RESULT_END_OF_INPUT) {
                if (!emendar()) return C.RESULT_END_OF_INPUT
                continue
            }
            entradaTam += n
            if (!jaChegouAlgo) {
                if (entrada[0] != SYNC) {
                    android.util.Log.i("MinhaTV", "costura: não é .ts, repassando direto")
                    passaDireto = true
                    escrever(entrada, 0, entradaTam); entradaTam = 0
                    break
                }
                jaChegouAlgo = true
            }
            var o = 0
            while (entradaTam - o >= TAM) {
                if (entrada[o] != SYNC) { o++; continue } // perdeu o compasso: procura o próximo começo de pacote
                pacote(o)
                o += TAM
            }
            System.arraycopy(entrada, o, entrada, 0, entradaTam - o)
            entradaTam -= o
        }
        val n = minOf(length, saidaFim - saidaIni)
        System.arraycopy(saida, saidaIni, buffer, offset, n)
        saidaIni += n
        if (saidaIni == saidaFim) { saidaIni = 0; saidaFim = 0 }
        return n
    }

    private fun pacote(o: Int) {
        val b1 = entrada[o + 1].toInt() and 0xFF
        val pid = ((b1 and 0x1F) shl 8) or (entrada[o + 2].toInt() and 0xFF)
        if (pid == 0x1FFF) return
        val inicio = b1 and 0x40 != 0
        val afc = (entrada[o + 3].toInt() shr 4) and 3
        var k = 4
        if (afc and 2 != 0) k += 1 + (entrada[o + 4].toInt() and 0xFF)
        val temDados = afc and 1 != 0 && k < TAM
        if (inicio && temDados && k + 9 <= TAM && entrada[o + k] == 0.toByte() && entrada[o + k + 1] == 0.toByte() && entrada[o + k + 2] == 1.toByte()) {
            val sid = entrada[o + k + 3].toInt() and 0xFF
            if (sid in 0xC0..0xEF || sid == 0xBD) {
                pes.add(pid)
                soltar(pid) // o quadro anterior deste PID terminou: entrega
                val t = tempo(o + k)
                val ult = ultimo[pid]
                val vale = if (t == null) manter[pid] ?: true else ult == null || dif(t, ult) > 0
                manter[pid] = vale
                if (t != null) {
                    if (primeiroTempo == null) primeiroTempo = t
                    if (ultimoTempo == null || dif(t, ultimoTempo!!) > 0) ultimoTempo = t
                }
                if (vale) {
                    tempoSegurado[pid] = t
                    segurando.getOrPut(pid) { ByteArrayOutputStream(64 * 1024) }.reset()
                    novos++
                }
            }
        }
        if (pid !in pes) { escreverPacote(o, pid, temDados); return } // tabelas (PAT/PMT) e afins: passa
        if (manter[pid] != true) return
        val seg = segurando[pid] ?: return
        renumerar(o, pid, temDados)
        seg.write(entrada, o, TAM)
    }

    /** Entrega o quadro segurado do PID (ele está completo) e marca o relógio dele como já entregue. */
    private fun soltar(pid: Int) {
        val seg = segurando[pid] ?: return
        if (seg.size() > 0) {
            val bytes = seg.toByteArray()
            escrever(bytes, 0, bytes.size)
            tempoSegurado[pid]?.let { ultimo[pid] = it }
        }
        seg.reset()
    }

    /**
     * O servidor fechou o pacote. Descarta os quadros cortados no meio, espera o servidor juntar conteúdo novo e pede o
     * próximo. Devolve false para terminar de vez (deixa o player reconectar do jeito antigo).
     */
    private fun emendar(): Boolean {
        if (passaDireto || !jaChegouAlgo) return false
        val span = if (primeiroTempo != null && ultimoTempo != null) dif(ultimoTempo!!, primeiroTempo!!) / 90 else 0L
        if (novos == 0) vazios++ else vazios = 0
        if (vazios >= 8) {
            android.util.Log.w("MinhaTV", "costura: 8 pacotes seguidos sem nada novo, desistindo")
            return false
        }
        try { upstream.close() } catch (_: IOException) {}
        // pede com folga (~15 s antes de acabar o que está guardado): se o servidor recusar (502, visto no ESPN 4K),
        // ainda dá tempo de tentar de novo sem a imagem parar
        val esperar = (span - 15_000L).coerceIn(0L, 15_000L)
        val ate = abertoEm + esperar
        val pausa = maxOf(ate - SystemClock.elapsedRealtime(), if (novos == 0) 1_500L else 0L)
        android.util.Log.i("MinhaTV", "costura: pacote de ${span / 1000} s acabou ($novos quadros novos), próximo em ${pausa / 1000} s")
        if (pausa > 0) try { Thread.sleep(pausa) } catch (e: InterruptedException) {
            Thread.currentThread().interrupt(); throw InterruptedIOException("cancelado")
        }
        // o servidor às vezes recusa o pedido (502) e aceita logo depois: tenta de novo aqui, sem avisar o player
        var tentativa = 0
        while (true) {
            try { abrir(); break } catch (e: IOException) {
                if (e is InterruptedIOException || ++tentativa >= 10) throw e
                android.util.Log.w("MinhaTV", "costura: servidor recusou o próximo pacote (${e.javaClass.simpleName}), tentando de novo ($tentativa)")
                try { upstream.close() } catch (_: IOException) {}
                try { Thread.sleep(800) } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt(); throw InterruptedIOException("cancelado")
                }
            }
        }
        return true
    }

    private fun escreverPacote(o: Int, pid: Int, temDados: Boolean) {
        renumerar(o, pid, temDados)
        escrever(entrada, o, TAM)
    }

    /** Contador de continuidade sequencial por PID: os cortes não aparecem para o leitor de .ts como pacotes perdidos. */
    private fun renumerar(o: Int, pid: Int, temDados: Boolean) {
        val ant = contador[pid]
        val cc = if (ant == null) entrada[o + 3].toInt() and 0x0F else if (temDados) (ant + 1) and 0x0F else ant
        contador[pid] = cc
        entrada[o + 3] = ((entrada[o + 3].toInt() and 0xF0) or cc).toByte()
    }

    private fun escrever(b: ByteArray, ini: Int, n: Int) {
        if (saidaFim + n > saida.size) {
            val usado = saidaFim - saidaIni
            val novo = if (usado + n > saida.size) ByteArray(maxOf(saida.size * 2, usado + n)) else saida
            System.arraycopy(saida, saidaIni, novo, 0, usado)
            saida = novo; saidaIni = 0; saidaFim = usado
        }
        System.arraycopy(b, ini, saida, saidaFim, n)
        saidaFim += n
    }

    /** DTS (ordem de decodificação) se houver, senão PTS, do cabeçalho PES que começa em [p]. */
    private fun tempo(p: Int): Long? {
        val flags = entrada[p + 7].toInt() and 0xFF
        val q = when {
            flags and 0x40 != 0 && p + 19 <= entradaTam -> p + 14
            flags and 0x80 != 0 && p + 14 <= entradaTam -> p + 9
            else -> return null
        }
        fun b(i: Int) = (entrada[q + i].toInt() and 0xFF).toLong()
        return (((b(0) shr 1) and 7) shl 30) or (b(1) shl 22) or ((b(2) shr 1) shl 15) or (b(3) shl 7) or (b(4) shr 1)
    }

    /** a - b no relógio de 33 bits do .ts (que dá a volta). */
    private fun dif(a: Long, b: Long): Long {
        val m = 1L shl 33
        var d = (a - b) % m
        if (d < 0) d += m
        return if (d >= m / 2) d - m else d
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() {
        upstream.close()
    }

    private companion object {
        const val TAM = 188
        const val SYNC: Byte = 0x47
    }
}
