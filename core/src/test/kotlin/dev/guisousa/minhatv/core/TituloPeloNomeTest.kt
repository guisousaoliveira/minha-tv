package dev.guisousa.minhatv.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Título do catálogo sem o código do TMDB: só abre direto quando não há dúvida de qual é. */
class TituloPeloNomeTest {
    private fun t(id: Long, titulo: String, ano: Int?) = TmdbCore.Item(id, "movie", titulo, null, null, 0.0, ano?.let { "$it-05-01" }, emptyList(), "")

    @Test fun `limpa as marcas do catalogo`() {
        assertEquals("Duna", TmdbCore.nomeLimpo("Duna (2021) [4K]"))
        assertEquals("encanto", TmdbCore.nomeLimpo("(Des)encanto"))
        assertEquals("(500)", TmdbCore.nomeLimpo("(500)"))
    }

    @Test fun `nome igual e um so`() {
        assertEquals(1L, TmdbCore.oMesmo("A Casa da Árvore", null, listOf(t(1, "A casa da arvore", 2015), t(2, "A Casa da Árvore 2", 2018)))?.id)
    }

    @Test fun `dois com o mesmo nome e sem ano pergunta`() {
        assertNull(TmdbCore.oMesmo("Duna", null, listOf(t(1, "Duna", 1984), t(2, "Duna", 2021))))
    }

    @Test fun `o ano desempata, tambem quando vem no nome`() {
        val l = listOf(t(1, "Duna", 1984), t(2, "Duna", 2021))
        assertEquals(2L, TmdbCore.oMesmo("Duna", 2021, l)?.id)
        assertEquals(1L, TmdbCore.oMesmo("Duna (1984)", null, l)?.id)
        assertEquals(2L, TmdbCore.oMesmo("Duna", 2022, l)?.id) // estreou aqui no ano seguinte
        assertEquals(3L, TmdbCore.oMesmo("Duna", 2021, l + t(3, "Duna", 2022) - l[1])?.id)
    }

    @Test fun `ano que nao bate ou nome diferente nao abre sozinho`() {
        assertNull(TmdbCore.oMesmo("Duna", 2000, listOf(t(1, "Duna", 1984))))
        assertNull(TmdbCore.oMesmo("Duna", null, listOf(t(1, "Planeta Duna", 2021))))
        assertNull(TmdbCore.oMesmo("Duna", 2021, listOf(t(1, "Duna", 2021), t(2, "Duna", 2021))))
        assertNull(TmdbCore.oMesmo("Duna", null, emptyList()))
    }
}
