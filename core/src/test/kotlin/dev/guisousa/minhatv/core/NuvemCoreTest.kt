package dev.guisousa.minhatv.core

import dev.guisousa.minhatv.core.NuvemCore.Acao
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NuvemCoreTest {
    private fun faz(em: Long, nuvem: Long? = null, antes: Long? = null, primeira: Boolean = false, ultima: Long = 50_000, inteira: Boolean = true) =
        NuvemCore.continuar(em, nuvem, antes, primeira, ultima, inteira)

    @Test fun `entrar na conta nunca apaga o que esta no aparelho`() {
        // anotação que sobrou de outra conta: antes o título era tirado do "Continuar assistindo"
        assertEquals(Acao.SUBIR, faz(10_000, nuvem = null, antes = 10_000, primeira = true))
        assertEquals(Acao.SUBIR, faz(10_000, nuvem = null, primeira = true))
        assertEquals(Acao.DEIXAR, faz(10_000, nuvem = 20_000, primeira = true))
    }

    @Test fun `tirado em outro aparelho sai daqui`() {
        assertEquals(Acao.TIRAR, faz(10_000, antes = 10_000))
        assertEquals(Acao.DEIXAR, faz(10_000, antes = 10_000, inteira = false)) // veio só parte da lista: não dá para saber
        assertEquals(Acao.SUBIR, faz(20_000, antes = 10_000)) // voltou a assistir aqui depois
    }

    @Test fun `o que andou sem internet sobe`() {
        assertEquals(Acao.SUBIR, faz(60_000))
        assertEquals(Acao.DEIXAR, faz(40_000))
        assertEquals(Acao.SUBIR, faz(60_000, nuvem = 40_000))
        assertEquals(Acao.DEIXAR, faz(60_000, nuvem = 59_000))
    }

    private fun linha(pos: Long, dur: Long, pct: Double, em: Long = 100_000, vistoLa: Long? = null, aqui: Long? = null, visto: Boolean = false) =
        NuvemCore.linha(pos, dur, pct, em, vistoLa, aqui, visto)

    @Test fun `aberto no site numa fonte que nao diz o minuto conta como comecado`() {
        assertEquals(NuvemCore.Linha.COMECADO, linha(0, 100_000, 0.0)) // é assim que o site grava ao abrir
        assertEquals(NuvemCore.Linha.NADA, linha(0, 100_000, 0.0, aqui = 50_000)) // já tem o minuto daqui: fica ele
        assertEquals(NuvemCore.Linha.COMECADO, linha(0, 100_000, 0.0, vistoLa = 50_000, visto = true)) // visto antes e aberto de novo
        assertEquals(NuvemCore.Linha.COMECADO, linha(0, 100_000, 0.0, em = 0)) // o site gravou sem data
        assertEquals(NuvemCore.Linha.VISTO, linha(0, 100_000, 0.0, vistoLa = 150_000, visto = true))
        assertEquals(NuvemCore.Linha.NADA, linha(0, 100_000, 0.0, aqui = 100_000)) // já aplicado
        assertEquals(NuvemCore.Linha.ONDE, linha(600_000, 6_000_000, 10.0, em = 200_000, aqui = 100_000)) // o minuto chegou depois
        assertTrue(NuvemCore.SEM_MINUTO in 1 until NuvemCore.MINIMO)
    }

    @Test fun `terminado sai do continuar`() {
        assertEquals(NuvemCore.Linha.VISTO, linha(5_900_000, 6_000_000, 98.0))
        // parou nos 52% para a fonte, mas a pessoa marcou como visto depois
        assertEquals(NuvemCore.Linha.VISTO, linha(3_120_000, 6_000_000, 52.0, vistoLa = 150_000, visto = true))
        // viu uma vez e está vendo de novo
        assertEquals(NuvemCore.Linha.ONDE, linha(600_000, 6_000_000, 10.0, vistoLa = 50_000, visto = true))
        assertEquals(NuvemCore.Linha.NADA, linha(5_400_000, 6_000_000, 90.0, visto = true))
    }
}
