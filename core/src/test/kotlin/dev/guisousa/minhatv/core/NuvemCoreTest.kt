package dev.guisousa.minhatv.core

import dev.guisousa.minhatv.core.NuvemCore.Acao
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
