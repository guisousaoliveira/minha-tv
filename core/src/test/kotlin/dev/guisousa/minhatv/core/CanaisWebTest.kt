package dev.guisousa.minhatv.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanaisWebTest {
    private fun nomes(canal: String) = CanaisWeb.fontes(canal).map { it.nome }

    @Test fun `acha o canal com ou sem a qualidade no nome`() {
        assertEquals("https://w7.embedtv.lat/espn2", CanaisWeb.fontes("ESPN 2 FHD").first().endereco(0))
        assertEquals(CanaisWeb.fontes("SporTV").map { it.endereco(0) }, CanaisWeb.fontes("SporTV HD").map { it.endereco(0) })
        assertEquals("EmbedTV", nomes("Globo SP").first())
        assertTrue(nomes("Curta!").isNotEmpty())
    }

    @Test fun `nao troca um canal por outro parecido`() {
        assertEquals("https://w7.embedtv.lat/premiere", CanaisWeb.fontes("Premiere Clubes").first().endereco(0))
        assertEquals("https://w7.embedtv.lat/premiere2", CanaisWeb.fontes("Premiere 2").first().endereco(0))
        assertEquals("https://w7.embedtv.lat/espn", CanaisWeb.fontes("ESPN").first().endereco(0))
        assertTrue(nomes("Globo EPTV Campinas").isEmpty())
        assertTrue(nomes("Canal que não existe").isEmpty())
    }

    @Test fun `favorita vem primeiro e a que pede verificacao fica por ultimo`() {
        assertEquals("StreamBetter", nomes("ESPN").last())
        assertEquals("RedeFlix", CanaisWeb.fontes("ESPN", listOf("canal-redeflix")).first().nome)
    }

    @Test fun `todo endereco fica completo e https`() {
        listOf("ESPN", "SporTV", "Globo SP", "HBO", "RedeTV!", "Band SP").flatMap { CanaisWeb.fontes(it) }.forEach {
            assertTrue(it.endereco(0).startsWith("https://") && '{' !in it.endereco(0), it.endereco(0))
        }
    }
}
