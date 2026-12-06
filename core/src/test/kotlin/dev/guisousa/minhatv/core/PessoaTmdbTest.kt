package dev.guisousa.minhatv.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PessoaTmdbTest {
    private val tmdb = TmdbCore("")

    private fun perfil(json: String): PerfilPessoa {
        val o = Json.parseToJsonElement(json).jsonObject
        return PessoaTmdb.montar(o, "bio") { c -> tmdb.itens(JsonArray(listOf(c)), null).firstOrNull() }!!
    }

    @Test
    fun juntaAreasDestacaProtagonistaETraduz() {
        val p = perfil(
            """
            {"id":3223,"name":"Robert Downey Jr.","gender":2,"known_for_department":"Acting","birthday":"1965-04-04",
             "also_known_as":["RDJ","Роберт Дауни"],"external_ids":{"imdb_id":"nm0000375"},
             "combined_credits":{
               "cast":[
                 {"id":1726,"media_type":"movie","title":"Homem de Ferro","poster_path":"/a.jpg","release_date":"2008-04-30","character":"Tony Stark","order":0,"vote_count":20000},
                 {"id":2,"media_type":"movie","title":"Ponta","poster_path":"/b.jpg","release_date":"2010-01-01","character":"Garçom (voice)","order":30,"vote_count":25000},
                 {"id":3,"media_type":"tv","name":"Talk show","poster_path":"/c.jpg","genre_ids":[10767],"character":"Himself","vote_count":999},
                 {"id":4,"media_type":"movie","title":"Sem pôster","character":"X","vote_count":1}
               ],
               "crew":[
                 {"id":1726,"media_type":"movie","title":"Homem de Ferro","poster_path":"/a.jpg","release_date":"2008-04-30","job":"Executive Producer","department":"Production","vote_count":20000},
                 {"id":5,"media_type":"movie","title":"Agradecido","poster_path":"/d.jpg","job":"Thanks","department":"Crew"}
               ]}}
            """,
        )
        assertEquals(2, p.creditos.size) // talk show, sem pôster e "Thanks" ficam de fora
        assertEquals("Acting", p.areaPadrao)
        assertEquals(listOf("Acting" to 2, "Production" to 1), p.areas)
        // protagonista (peso 1) vence a ponta com mais votos (peso 0,3)
        assertEquals(1726L, p.conhecidoPor.first().id)
        assertEquals("Ator", p.profissoes)
        assertEquals("2010 · Garçom (voz)", p.creditos.first().detalhe("Acting"))
        assertEquals(listOf("RDJ"), p.outrosNomes)
        assertEquals("IMDb" to "https://www.imdb.com/name/nm0000375/", p.links.single())
        assertEquals(61, p.idade("2026-12-06"))
        assertTrue(p.creditos.first { it.item.id == 1726L }.areas.keys.containsAll(listOf("Acting", "Production")))
    }
}
