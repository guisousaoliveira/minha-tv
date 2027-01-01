package dev.guisousa.minhatv.data

import dev.guisousa.minhatv.core.CardFilme
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.time.Instant
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O "Continue Assistindo" do Windows com o que o site grava, sem internet: a conta é de mentira. */
class ContinuarTest {
    @BeforeTest fun limpo() = UserLibrary.daConta { UserData() }

    private val agora = System.currentTimeMillis()
    private fun ha(min: Int) = Instant.ofEpochMilli(agora - min * 60_000L).toString()
    private fun linha(tmdb: Long, titulo: String, seg: Int, dur: Int, min: Int) =
        """{"media_id":"$tmdb","media_type":"movie","season":null,"episode":null,"playback_time":$seg,"duration":$dur,"percentage":${100.0 * seg / dur},"title":"$titulo","poster_path":"/c$tmdb.jpg","updated_at":"${ha(min)}"}"""

    private fun campo(alvo: Any, nome: String, valor: Any?) =
        alvo.javaClass.getDeclaredField(nome).apply { isAccessible = true }.set(alvo, valor)
    private fun ler(alvo: Any, nome: String): Any? = alvo.javaClass.getDeclaredField(nome).apply { isAccessible = true }.get(alvo)

    /** Catálogo só com os filmes [ids] (nosso id -> código do TMDB). */
    private fun catalogo(ids: Map<Long, Long>) {
        val classe = Repository::class.java.declaredClasses.first { it.simpleName == "Dados" }
        val novo = classe.declaredConstructors.maxBy { it.parameterCount }.apply { isAccessible = true }
        val filmes = ids.keys.associateWith { CardFilme(id = it, t = "Filme $it") to "1" }
        var mapas = 0
        val args = novo.parameterTypes.map { t ->
            when {
                t == Map::class.java -> if (classe.declaredFields.filter { it.type == Map::class.java }[mapas++].name == "filmePorId") filmes else emptyMap<Any, Any>()
                t == List::class.java -> emptyList<Any>()
                else -> null
            }
        }
        campo(Repository, "dados", novo.newInstance(*args.toTypedArray()))
        campo(Repository, "filmeTmdb", ids)
        campo(Repository, "tmdbFilme", ids.entries.associate { (k, v) -> v to k })
    }

    private fun sincronizar() {
        Nuvem.sincronizar(forcar = true)
        Thread.sleep(300)
        repeat(50) { if (Nuvem.sincronizando.value) Thread.sleep(100) }
    }

    @Test fun `o que foi comecado no site aparece aqui e o terminado sai`() {
        var progresso = listOf(
            linha(900, "Bugonia", 0, 100, 10), // fonte que não diz o minuto: é assim que o site grava
            linha(901, "Digger", 3120, 6000, 60), // fora do catálogo
            linha(902, "Marcado como visto depois", 3120, 6000, 30),
            linha(903, "Com minuto", 1500, 6000, 20),
        )
        val visto = """{"media_id":"902","media_type":"movie","list_type":"watched","season":null,"episode":null,"created_at":"${ha(5)}"}"""
        campo(Conta.http, "interceptors", listOf(Interceptor { c ->
            val corpo = when (c.request().url.encodedPath.substringAfterLast('/')) {
                "watch_progress" -> progresso.joinToString(",", "[", "]")
                "user_lists" -> "[$visto]"
                else -> "[]"
            }
            assertEquals("GET", c.request().method, "nada andou aqui: não sobe nem apaga nada")
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(corpo.toResponseBody("application/json".toMediaType())).build()
        }))
        campo(Conta, "sessao", Sessao("a", "r", agora + 3_600_000, "u-teste", "Teste"))
        @Suppress("UNCHECKED_CAST")
        (ler(Conta, "_usuario") as MutableStateFlow<Conta.Usuario?>).value = Conta.Usuario("u-teste", "Teste")
        catalogo(mapOf(1L to 900L, 2L to 902L, 3L to 903L))
        Nuvem.ligar(ler(Repository, "localNuvem") as Nuvem.Local)

        repeat(2) { // a 2ª vez é o que acontece a cada abertura do app: nada pode voltar nem sumir
            sincronizar()
            assertEquals(listOf("v2:f:1", "v2:f:3", "v2:wf:901"), Repository.continueWatching().map { it.url })
        }
        assertEquals(0L, UserLibrary.posicao("v2:f:1")) // sem o minuto: abre do início, sem barrinha
        assertNull(UserLibrary.fracao("v2:f:1"))
        assertEquals(1_500_000L, UserLibrary.posicao("v2:f:3"))
        val digger = assertNotNull(Repository.itemTmdb(Repository.continueWatching().last()))
        assertEquals(listOf<Any?>(901L, "movie", "Digger", "/c901.jpg"), listOf(digger.id, digger.tipo, digger.titulo, digger.poster))
        assertTrue("v2:f:2" in UserLibrary.state.value.jaAssisti)

        // clicou em "Já terminei" no site: o Digger fica com 100% e sai daqui
        progresso = progresso.filterNot { "Digger" in it } + linha(901, "Digger", 6000, 6000, 1)
        sincronizar()
        assertEquals(listOf("v2:f:1", "v2:f:3"), Repository.continueWatching().map { it.url })
    }

    /** Entra na conta de mentira com estas linhas e devolve a fileira, na 1ª e na 2ª sincronização. */
    private fun fileira(usuario: String, progresso: String, listas: String): List<List<String>> {
        campo(Conta.http, "interceptors", listOf(Interceptor { c ->
            val corpo = when (c.request().url.encodedPath.substringAfterLast('/')) {
                "watch_progress" -> "[$progresso]"
                "user_lists" -> "[$listas]"
                else -> "[]"
            }
            assertEquals("GET", c.request().method, "nada andou aqui: não sobe nem apaga nada")
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(corpo.toResponseBody("application/json".toMediaType())).build()
        }))
        campo(Conta, "sessao", Sessao("a", "r", agora + 3_600_000, usuario, "Teste"))
        @Suppress("UNCHECKED_CAST")
        (ler(Conta, "_usuario") as MutableStateFlow<Conta.Usuario?>).value = Conta.Usuario(usuario, "Teste")
        catalogo(mapOf(21L to 921L, 22L to 922L))
        Nuvem.ligar(ler(Repository, "localNuvem") as Nuvem.Local)
        return List(2) { sincronizar(); Repository.continueWatching().map { it.url }.filter { it == "v2:f:21" || it == "v2:f:22" } }
    }

    @Test fun `aberto no site sem data na linha aparece`() {
        val semData = linha(921, "Bugonia", 0, 100, 1).replace(Regex(""""updated_at":"[^"]+""""), """"updated_at":null""")
        assertEquals(List(2) { listOf("v2:f:21") }, fileira("u-sem-data", semData, ""))
    }

    @Test fun `reaberto no site depois de marcado como visto aparece`() {
        val visto = """{"media_id":"922","media_type":"movie","list_type":"watched","season":null,"episode":null,"created_at":"${ha(600)}"}"""
        assertEquals(List(2) { listOf("v2:f:22") }, fileira("u-visto-antes", linha(922, "Bugonia", 0, 100, 5), visto))
    }
}
