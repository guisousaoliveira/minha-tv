package dev.guisousa.minhatv.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
            assertTrue(filme.startsWith("https://") && "27205" in filme && '{' !in filme, f.nome)
            assertTrue(ep.startsWith("https://") && ("/1396/2/5" in ep || Regex("tmdb=1396&\\w+=2&\\w+=5$").containsMatchIn(ep)) && '{' !in ep, f.nome)
        }
    }

    @Test
    fun favoritasPrimeiroEFiltroDeAudioTrazAsDeVariosIdiomas() {
        val l = FontesWeb.lista(listOf("vidcore", "sumiu", "pomfy"))
        assertEquals(listOf("vidcore", "pomfy"), l.take(2).map { it.id })
        assertEquals(FontesWeb.todas.size, l.size)
        val dub = FontesWeb.lista(audio = FontesWeb.Audio.DUBLADO).map { it.id }
        assertTrue("superflix" in dub && "1embed" in dub && "vidfast" !in dub)
    }

    @Test
    fun aProximaPulaAsJaTestadas() {
        val l = FontesWeb.lista()
        assertEquals(l[2], FontesWeb.proxima(l, l[0].id, setOf(l[0].id, l[1].id)))
        assertEquals(l[1], FontesWeb.proxima(l, l[0].id, l.map { it.id }.toSet()))
        assertEquals(l[0], FontesWeb.proxima(l, l.last().id, l.map { it.id }.toSet()))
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

    @Test
    fun comecaDoPontoSoEmQuemAceita() {
        assertTrue(FontesWeb.porId("videasy").endereco(27205, inicioSeg = 90).endsWith("&progress=90"))
        assertTrue(FontesWeb.porId("vidnest").endereco(27205, inicioSeg = 90).endsWith("/27205?startAt=90"))
        assertTrue(FontesWeb.porId("vidfast").endereco(1396, 2, 5, 90).endsWith("&startAt=90"))
        assertTrue(FontesWeb.porId("vidcore").endereco(27205, inicioSeg = 90).endsWith("&startAt=90"))
        FontesWeb.todas.filterNot { it.avisaTempo }.forEach { assertEquals(it.endereco(27205), it.endereco(27205, inicioSeg = 90)) }
        FontesWeb.todas.forEach { assertEquals(it.endereco(27205), it.endereco(27205, inicioSeg = 0), it.nome) }
    }

    @Test
    fun entendeOsDoisAvisosDeTempo() {
        assertEquals(
            FontesWeb.Tempo(61.5, 7200.0, 2, 5),
            FontesWeb.tempoDe("""{"type":"PLAYER_EVENT","data":{"event":"timeupdate","currentTime":61.5,"duration":7200,"season":2,"episode":5}}"""),
        )
        assertEquals(
            FontesWeb.Tempo(61.0, 7200.0, 2, 5),
            FontesWeb.tempoDe("""{"type":"streambetter:progress","currentTime":61,"duration":7200,"season":2,"episode":5}"""),
        )
        assertEquals(FontesWeb.Tempo(61.0, 7200.0), FontesWeb.tempoDe("""{"id":27205,"type":"movie","timestamp":61,"duration":7200}"""))
    }

    @Test
    fun recadoEstranhoNaoViraTempo() {
        listOf(
            "", "oi", "[]", "null", """{"type":"PLAYER_EVENT"}""", """{"type":"PLAYER_EVENT","data":[1]}""",
            """{"timestamp":{},"duration":7200}""", """{"timestamp":10}""", """{"timestamp":-1,"duration":7200}""",
            """{"timestamp":10,"duration":30}""", """{"timestamp":9000,"duration":7200}""", """{"timestamp":10,"duration":999999}""",
            """{"timestamp":10,"duration":7200,"x":"${"a".repeat(5000)}"}""",
        ).forEach { assertNull(FontesWeb.tempoDe(it), it.take(40)) }
        assertNull(FontesWeb.tempo(Double.NaN, 7200.0))
        assertNull(FontesWeb.tempo(1.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun chaveDoTituloVaiEVolta() {
        listOf(FontesWeb.Titulo(27205), FontesWeb.Titulo(1396, 2, 5)).forEach {
            assertTrue(FontesWeb.ehWeb(it.chave))
            assertEquals(it, FontesWeb.tituloDe(it.chave))
        }
        listOf("v2:f:10", "v2:e:10:1:2", "v2:we:10", "v2:we:10:1", "v2:wf:x", "").forEach { assertNull(FontesWeb.tituloDe(it), it) }
    }
}
