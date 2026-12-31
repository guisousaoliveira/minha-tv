package dev.guisousa.minhatv.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FontesWebTest {
    @Test
    fun filmeESerieTemEnderecosDiferentes() {
        val f = FontesWeb.porId("videasy")
        assertEquals("https://player.videasy.ws/embed/movie/27205?color=00E5FF&overlay=true", f.endereco(27205))
        assertEquals("https://player.videasy.ws/embed/tv/1396/2/5?color=00E5FF&overlay=true", f.endereco(1396, 2, 5))
    }

    @Test
    fun todasUsamOCodigoCertoEConexaoSegura() {
        assertEquals(FontesWeb.todas.size, FontesWeb.todas.map { it.id }.toSet().size)
        FontesWeb.todas.forEach { f ->
            val filme = f.endereco(27205)
            val ep = f.endereco(1396, 2, 5)
            assertTrue(filme.startsWith("https://") && "/27205" in filme, f.nome)
            assertTrue(ep.startsWith("https://") && "/1396/2/5" in ep, f.nome)
        }
    }

    @Test
    fun fonteDesconhecidaCaiNaPrimeira() {
        assertEquals(FontesWeb.todas.first().id, FontesWeb.porId("sumiu").id)
        assertEquals(FontesWeb.todas.first().id, FontesWeb.porId(null).id)
    }

    @Test
    fun paginaNaoDeixaOEnderecoSairDoAtributo() {
        assertTrue("src=\"https://a.b/c?x=1&amp;y=2\"" in FontesWeb.pagina("https://a.b/c?x=1&y=2"))
        assertFalse("\"><script" in FontesWeb.pagina("https://a.b/\"><script>"))
    }
}
