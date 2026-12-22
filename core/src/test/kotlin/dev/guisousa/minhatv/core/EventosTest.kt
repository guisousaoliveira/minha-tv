package dev.guisousa.minhatv.core

import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventosTest {
    private val min = 60_000L
    private val hora = 60 * min

    private fun em(dia: Int, h: Int, m: Int = 0) = Calendar.getInstance().apply {
        clear(); set(2026, Calendar.NOVEMBER, dia, h, m)
    }.timeInMillis

    private fun time(nome: String, completo: String = nome) = Time(nome, completo, null)
    private fun jogo(casa: String, fora: String, ini: Long, estado: EstadoJogo = EstadoJogo.ANTES, id: String = casa + ini, liga: Int = 0, situacao: String = "") =
        Jogo(id, "Liga", null, liga, ini, estado, situacao, time(casa), time(fora), null, null)
    private fun ehEle(casa: String, fora: String, titulo: String) = Eventos.tituloDoJogo(titulo, Eventos.chaves(time(casa), time(fora)))

    @Test
    fun leOPlacarDaEspn() {
        fun ev(id: String, nome: String, estado: String, completo: Boolean, relogio: String) = """
            {"id":"$id","date":"2026-11-04T00:30Z","status":{"displayClock":"$relogio","type":{"name":"$nome","state":"$estado","completed":$completo}},
             "competitions":[{"competitors":[
               {"homeAway":"away","score":"1","team":{"displayName":"Coritiba","shortDisplayName":"Coritiba","logo":"b.png"}},
               {"homeAway":"home","score":"2","team":{"displayName":"Internacional","logo":"a.png"}}]}]}"""
        val corpo = """{"leagues":[{"logos":[{"href":"l.png"}]}],"events":[
            ${ev("1", "STATUS_SECOND_HALF", "in", false, "67'")}, ${ev("2", "STATUS_HALFTIME", "in", false, "45'")},
            ${ev("3", "STATUS_FULL_TIME", "post", true, "90'+5'")}, ${ev("4", "STATUS_POSTPONED", "post", false, "0'")},
            ${ev("5", "STATUS_SCHEDULED", "pre", false, "0'")}, {"id":"6","date":"quebrado"}]}"""
        val j = Eventos.lerPlacar(corpo, 0)
        assertEquals(listOf("67'", "Intervalo", "Fim", "Adiado", ""), j.map { it.situacao })
        assertEquals(listOf("2 - 1", "2 - 1", "2 - 1", "x", "x"), j.map { it.placar })
        assertEquals("Internacional", j[0].casa.nome)
        assertEquals("l.png", j[0].ligaLogo)
        assertEquals(1793752200000L, j[0].ini)
    }

    @Test
    fun separaEmHojeProximosEEncerrados() {
        val agora = em(24, 18)
        val todos = listOf(
            jogo("A", "B", em(24, 17), EstadoJogo.AO_VIVO), jogo("C", "D", em(24, 21, 30)), jogo("E", "F", em(24, 19)),
            jogo("G", "H", em(25, 16)), jogo("I", "J", em(26, 16)), jogo("K", "L", em(2, 16)),
            jogo("M", "N", em(24, 11), EstadoJogo.DEPOIS), jogo("O", "P", em(23, 20), EstadoJogo.DEPOIS), jogo("Q", "R", em(20, 20), EstadoJogo.DEPOIS),
        )
        fun ver(a: AbaEventos) = Eventos.secoes(a, todos, agora).map { s -> s.titulo to s.jogos.map { it.casa.nome } }
        assertEquals(listOf("Ao vivo agora" to listOf("A"), "Mais tarde" to listOf("E", "C")), ver(AbaEventos.HOJE))
        assertEquals(listOf("Amanhã" to listOf("G"), "Quinta, 26/11" to listOf("I")), ver(AbaEventos.PROXIMOS))
        assertEquals(listOf("Hoje" to listOf("M"), "Ontem" to listOf("O")), ver(AbaEventos.ENCERRADOS))
    }

    @Test
    fun reconheceOJogoNoTituloDoGuia() {
        assertTrue(ehEle("Santos", "Grêmio", "Brasileirão: Grêmio x Santos"))
        assertTrue(ehEle("PSG", "Marseille", "Ligue 1 - PSG x Olympique de Marselha"))
        assertTrue(ehEle("CRB", "CSA", "Ao vivo - CRB x CSA"))
        assertTrue(ehEle("São Paulo", "Corinthians", "Paulistão: São Paulo x Corinthians"))
        assertTrue(ehEle("Man City", "Man United", "Manchester United x Manchester City".replace("Manchester", "Man")))
        assertFalse(ehEle("Santos", "Grêmio", "VT - Santos x Grêmio"))
        assertFalse(ehEle("Santos", "Grêmio", "Santos x Palmeiras"))
        // clássico de Madri: "Madrid" sozinho não serve para os dois lados
        assertFalse(ehEle("Real Madrid", "Atlético Madrid", "La Liga: Real Madrid x Sevilla"))
        assertTrue(ehEle("Real Madrid", "Atlético Madrid", "La Liga: Atlético de Madrid x Real Madrid"))
    }

    private val canais = listOf(
        Canal(1, "SporTV SD", "7", b = "SporTV"), Canal(2, "SporTV FHD", "7", b = "SporTV"), Canal(3, "ESPN HD", "9", b = "ESPN"),
        Canal(4, "Globo SP HD", "1", b = "Globo SP"), Canal(5, "Globo Minas HD", "1", b = "Globo Minas"), Canal(6, "Telecine HD", "18", b = "Telecine"),
    )
    private val cats = listOf(Cat("principais", "Esporte principais", listOf(6)), Cat("1", "Globo"), Cat("7", "SporTV"), Cat("9", "ESPN"), Cat("18", "Telecine"))
    private val esporte = Eventos.canaisDeEsporte(cats, canais)

    @Test
    fun achaOsCanaisPeloGuia() {
        assertEquals(listOf(1L, 2L, 3L, 4L), esporte.map { it.id })
        val ini = em(24, 16)
        val guia = { c: Canal ->
            if (c.b == "SporTV") listOf(
                // o programa de antes ainda está na janela, e o jogo é o segundo
                GuiaPrograma(ini - hora, ini + 5 * min, "Tá na Área"), GuiaPrograma(ini + 5 * min, ini + 2 * hora, "Santos x Grêmio"),
            ) else emptyList()
        }
        val o = Eventos.onde(jogo("Santos", "Grêmio", ini), esporte, canais, emptyList(), guia, ini)
        assertEquals(listOf("SporTV"), o.canais.map { it.nome })
        assertEquals(listOf(2L, 1L), o.canais[0].opcoes.map { it.id })
        assertNull(o.aviso)
        val fim = Eventos.onde(jogo("Santos", "Grêmio", ini, EstadoJogo.DEPOIS, situacao = "Fim"), esporte, canais, emptyList(), guia, ini + 3 * hora)
        assertEquals("Jogo encerrado.", fim.aviso)
        assertTrue(fim.canais.isEmpty())
    }

    @Test
    fun semGuiaUsaAEmissoraOficial() {
        val ini = em(24, 16)
        val t = listOf(
            Transmissao("2026-11-20", "16:00", "Santos", "Grêmio", t = listOf(Emissora("ESPN"))),
            Transmissao("2026-11-24", "16:00", "Grêmio", "Santos", t = listOf(Emissora("Globo"), Emissora("Rádio X"))),
        )
        val o = Eventos.onde(jogo("Santos", "Grêmio", ini), esporte, canais, t, { emptyList() }, ini)
        assertEquals(listOf("Globo", "Rádio X"), o.oficiais.map { it.n })
        assertTrue(o.relacionados)
        assertEquals(listOf("Globo SP"), o.canais.map { it.nome })
    }

    @Test
    fun escudoViraVersaoEscuraEPequena() {
        assertEquals(
            "https://a.espncdn.com/combiner/i?img=/i/teamlogos/soccer/500-dark/367.png&w=160&h=160",
            Eventos.logoLeve("https://a.espncdn.com/i/teamlogos/soccer/500/367.png"),
        )
        // endereço que não conhecemos passa sem mexer; sem logo continua sem logo
        assertEquals("https://outro.site/x.png", Eventos.logoLeve("https://outro.site/x.png"))
        assertEquals(null, Eventos.logoLeve(null))
    }
}
