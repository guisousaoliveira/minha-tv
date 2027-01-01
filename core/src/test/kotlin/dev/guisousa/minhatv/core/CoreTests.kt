package dev.guisousa.minhatv.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTests {
    private class MemStorage : HealthStorage {
        private val map = LinkedHashMap<String, Long>()
        override fun getLong(key: String): Long = map[key] ?: 0L
        override fun putLongs(entries: Map<String, Long>) { map.putAll(entries) }
        override fun removeKeys(keys: Collection<String>) { keys.forEach { map.remove(it) } }
        override fun allEntries(): Map<String, Long> = HashMap(map)
    }

    @Test
    fun sourceHealthDoesNotCollideOnMalformedUrl() {
        var now = 1_000_000L
        val health = SourceHealthCore { now }
        health.attach(MemStorage())

        assertNull(health.host("http://bad url with spaces/live/1.ts"))
        health.markFailed("http://bad url with spaces/live/1.ts")
        // Outra URL malformada diferente não deve herdar penalidade de host vazio
        assertEquals(2, health.score("http://another bad url/live/2.ts"))
        assertEquals(4, health.score("http://bad url with spaces/live/1.ts"))
    }

    @Test
    fun sourceHealthOrdersWorkingFirstAndPersistsTsOnly() {
        var now = 1_000_000L
        val health = SourceHealthCore { now }
        health.attach(MemStorage())

        val u1 = "http://srv1.test/live/1.ts"
        val u2 = "http://srv2.test/live/2.ts"
        val u3 = "http://srv3.test/live/3.ts"
        health.markFailed(u1)
        health.markWorking(u3)
        health.markTsOnly(u3)

        assertTrue(health.tsOnly(u3))
        assertFalse(health.tsOnly(u2))
        assertEquals(listOf(u3, u2, u1), health.order(listOf(u1, u2, u3)) { it })
    }

    private class F(val u: String, val v: String? = null)
    private fun SourceHealthCore.em(chave: String, vararg f: F) = orderFor(chave, f.toList(), { it.u }, { it.v }).map { it.u }

    @Test
    fun ultimaFonteDoCanalVaiNaFrente() {
        var now = 1_000_000_000_000L
        val mem = MemStorage()
        val s = SourceHealthCore { now }.apply { attach(mem) }
        val a = F("http://a.test/1.ts"); val b = F("http://b.test/1.ts"); val c = F("http://c.test/1.ts")
        assertEquals(listOf(a.u, b.u, c.u), s.em("v2:c:1", a, b, c))
        s.markWorking(b.u); now += 1000
        s.markWorking(c.u); now += 1000
        assertEquals(listOf(c.u, a.u, b.u), s.em("v2:c:1", a, b, c))
        assertEquals(listOf(a.u, b.u), s.em("v2:c:2", a, b)) // outro canal não muda
        // falhou agora: não insiste nela; quando a falha vence, volta
        s.em("v2:c:1", a, b, c); s.markFailed(c.u)
        assertEquals(a.u, s.em("v2:c:1", a, b, c).first())
        // continua lembrando depois de fechar o app, até bem depois dos 7 dias da saúde das fontes
        now += 30L * 24 * 3600_000
        val depois = SourceHealthCore { now }.apply { attach(mem) }
        assertEquals(c.u, depois.em("v2:c:1", a, b, c).first())
        now += 200L * 24 * 3600_000
        assertEquals(a.u, SourceHealthCore { now }.apply { attach(mem) }.em("v2:c:1", a, b, c).first())
    }

    @Test
    fun ultimaFonteDaSerieValeParaOProximoEpisodio() {
        var now = 1_000_000_000_000L
        val s = SourceHealthCore { now }.apply { attach(MemStorage()) }
        val chave = SourceHealthCore.chaveDe("v2:e:5:1:2")!!
        assertEquals("v2:e:5", chave)
        assertNull(SourceHealthCore.chaveDe("http://a.test/1.mp4"))
        val avisos = ArrayList<String>(); s.aoLembrar = { avisos += it.chave + "=" + it.valor }
        s.em(chave, F("http://a.test/e2", "dub"), F("http://b.test/e2", "dub"), F("http://a.test/l2", "leg"), F("http://b.test/l2", "leg"))
        s.markWorking("http://b.test/l2"); now += 1000
        // voltou ao mesmo episódio: o mesmo link, mesmo legendado
        assertEquals("http://b.test/l2", s.em(chave, F("http://a.test/e2", "dub"), F("http://b.test/e2", "dub"), F("http://b.test/l2", "leg")).first())
        // episódio 3: links novos. Ninguém escolheu Legendado, então é Dublado, no mesmo servidor
        val e3 = arrayOf(F("http://a.test/e3", "dub"), F("http://b.test/e3", "dub"), F("http://a.test/l3", "leg"), F("http://b.test/l3", "leg"))
        assertEquals(listOf("http://b.test/e3", "http://a.test/e3", "http://a.test/l3", "http://b.test/l3"), s.em(chave, *e3))
        // escolheu Legendado: vale a escolha, e continua valendo depois de tocar
        s.lembrarVersao(chave, "leg"); now += 1000
        assertEquals(listOf("http://a.test/l3", "http://b.test/l3", "http://a.test/e3", "http://b.test/e3"), s.em(chave, *e3))
        s.markWorking("http://b.test/l3"); now += 1000
        assertEquals("leg", s.versaoEscolhida(chave))
        assertEquals(listOf("http://b.test/l3", "http://a.test/l3", "http://a.test/e3", "http://b.test/e3"), s.em(chave, *e3))
        // a conta só recebe resumos, nunca o endereço
        assertEquals(3, avisos.size); assertTrue(avisos.none { "test" in it || "http" in it })
        // o que veio da conta só entra se for mais novo
        assertFalse(s.lembrar(chave, "x|y|leg|", now - 60_000)); assertTrue(s.lembrar(chave, "x|y|leg|", now + 1, avisar = false))
        assertEquals(3, avisos.size)
        s.lembrar("v2:c:9", "x|y||"); s.esquecerTitulos()
        assertEquals(listOf("v2:c:9"), s.ultimas().map { it.chave })
    }

    @Test
    fun resumoIgualAoDaLg() {
        assertEquals("811c9dc5", SourceHealthCore.resumo(""))
        assertEquals("bf9cf968", SourceHealthCore.resumo("foobar"))
    }

    @Test
    fun liveBackoffRespects401AndProgressiveDelay() {
        assertEquals(2_500L, LiveBackoff.delayMs(1, 401))
        assertEquals(2_500L, LiveBackoff.delayMs(1, 403))
        // as 3 primeiras reaberturas são na hora (servidor que corta o .ts a cada poucos segundos)
        assertEquals(0L, LiveBackoff.delayMs(1))
        assertEquals(0L, LiveBackoff.delayMs(3))
        assertEquals(1_000L, LiveBackoff.delayMs(4))
        assertEquals(2_000L, LiveBackoff.delayMs(5))
        assertEquals(5_000L, LiveBackoff.delayMs(8))
    }

    @Test
    fun ordemAoVivoPutsPrincipaisFirst() {
        val cats = listOf(
            Cat("esportes", "Esportes"),
            Cat("principais", "Principais", ids = listOf(10L, 20L)),
            Cat("filmes", "Filmes"),
        )
        assertEquals(listOf("principais", "esportes", "filmes"), ordemAoVivo(cats).map { it.id })
        assertEquals(listOf("B", "A"), canaisPorIds(listOf(20L, 10L, 99L, 20L), mapOf(10L to "A", 20L to "B")))
    }

    @Test
    fun updaterParsesCorrectAssetPerPlatform() {
        val sample = """
            {
              "tag_name": "v1.0.160",
              "html_url": "https://github.com/guisousaoliveira/minha-tv/releases/tag/v1.0.160",
              "body": "Melhorias no ao vivo",
              "assets": [
                {"name": "MinhaTV.apk", "browser_download_url": "https://ex/MinhaTV.apk"},
                {"name": "Mobile-BadWolfTV.apk", "browser_download_url": "https://ex/Mobile.apk"},
                {"name": "BadWolfTV-Windows.exe", "browser_download_url": "https://ex/Win.exe"},
                {"name": "BadWolfTV-LG.ipk", "browser_download_url": "https://ex/LG.ipk"},
                {"name": "BadWolfEsportes-LG.ipk", "browser_download_url": "https://ex/Esportes.ipk"}
              ]
            }
        """.trimIndent()
        assertEquals("https://ex/MinhaTV.apk", UpdaterCore.parseRelease(sample, AppPlatform.ANDROID_TV, "1.0.150", 150)?.downloadUrl)
        assertEquals("https://ex/Mobile.apk", UpdaterCore.parseRelease(sample, AppPlatform.ANDROID_MOBILE, "1.0.150", 150)?.downloadUrl)
        assertEquals("https://ex/Win.exe", UpdaterCore.parseRelease(sample, AppPlatform.WINDOWS, "1.0.150")?.downloadUrl)
        assertEquals("https://ex/LG.ipk", UpdaterCore.parseRelease(sample, AppPlatform.WEBOS_TV, "1.0.150")?.downloadUrl)
        assertEquals("https://ex/Esportes.ipk", UpdaterCore.parseRelease(sample, AppPlatform.WEBOS_ESPORTES, "1.0.150")?.downloadUrl)
        assertNull(UpdaterCore.parseRelease(sample, AppPlatform.WINDOWS, "1.0.160"))
        assertTrue(UpdaterCore.compareVersions("1.0.160", "1.0.99") > 0)
    }

    @Test
    fun updaterCore_soAvisaQuemMudou() {
        // publicação 200 com só o celular novo; a TV e o Windows são os mesmos arquivos da 195
        val sample = """{"tag_name":"v1.0.200","body":"Mudou: Celular.\n\n<!-- versoes {\"BadWolfTV-Windows.exe\": \"1.0.195\", \"MinhaTV.apk\": \"1.0.195\", \"Mobile-BadWolfTV.apk\": \"1.0.200\"} -->\n",
            "assets":[{"name":"MinhaTV.apk","browser_download_url":"https://ex/tv"},{"name":"Mobile-BadWolfTV.apk","browser_download_url":"https://ex/cel"},
            {"name":"BadWolfTV-Windows.exe","browser_download_url":"https://ex/win"},{"name":"BadWolfTV-LG.ipk","browser_download_url":"https://ex/lg"}]}"""
        assertNull(UpdaterCore.parseRelease(sample, AppPlatform.ANDROID_TV, "1.0.195", 195))
        assertNull(UpdaterCore.parseRelease(sample, AppPlatform.WINDOWS, "1.0.195"))
        val celular = UpdaterCore.parseRelease(sample, AppPlatform.ANDROID_MOBILE, "1.0.195", 195)
        assertEquals("1.0.200", celular?.name)
        assertEquals("Mudou: Celular.", celular?.notes)
        // quem está atrasado recebe, com o número certo
        assertEquals("1.0.195", UpdaterCore.parseRelease(sample, AppPlatform.ANDROID_TV, "1.0.190", 190)?.name)
        // arquivo sem versão anotada: vale a da publicação. Notas vazias (null) também
        assertEquals("1.0.200", UpdaterCore.parseRelease(sample, AppPlatform.WEBOS_TV, "1.0.195")?.name)
        val semNotas = """{"tag_name":"v1.0.200","body":null,"assets":[{"name":"MinhaTV.apk","browser_download_url":"https://ex/tv"}]}"""
        assertEquals("1.0.200", UpdaterCore.parseRelease(semNotas, AppPlatform.ANDROID_TV, "1.0.195", 195)?.name)
    }

    @Test
    fun tmdbClassificacaoEDuracao() {
        assertEquals("14", TmdbCore.normalizarClassificacao("A14"))
        assertEquals("L", TmdbCore.normalizarClassificacao("AL"))
        assertEquals("L", TmdbCore.normalizarClassificacao("Livre"))
        assertNull(TmdbCore.normalizarClassificacao("PG-13"))
        // filme: a classificação do cinema (tipo 3) vale mais que a do streaming
        val filme = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"type":3,"certification":"R"}]},""" +
                """{"iso_3166_1":"BR","release_dates":[{"type":4,"certification":"12"},{"type":3,"certification":"16"}]}]}}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals("16", TmdbCore.classificacaoBr(filme))
        val serie = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"content_ratings":{"results":[{"iso_3166_1":"BR","rating":"A12"}]}}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals("12", TmdbCore.classificacaoBr(serie))
        assertEquals("2h 11min", TmdbCore.duracaoTexto(131))
        assertEquals("48min", TmdbCore.duracaoTexto(48))
        assertEquals("2h", TmdbCore.duracaoTexto(120))
        assertNull(TmdbCore.duracaoTexto(0))
    }

    @Test
    fun tmdbBuscaMultiPriorizaObrasDaPessoa() {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(
            """[
                {"id":10,"media_type":"person","name":"Robert Downey Jr.","profile_path":"/rdj.jpg",
                 "known_for":[{"id":1726,"media_type":"movie","title":"Homem de Ferro","poster_path":"/im.jpg","vote_average":7.7,"release_date":"2008-04-30"}]},
                {"id":1726,"media_type":"movie","title":"Homem de Ferro","poster_path":"/im.jpg","vote_average":7.7,"release_date":"2008-04-30"},
                {"id":200,"media_type":"tv","name":"Outra Série","poster_path":"/tv.jpg","vote_average":8.1,"first_air_date":"2022-01-01"}
            ]""",
        ) as kotlinx.serialization.json.JsonArray
        val b = TmdbCore("").parseBusca(arr)
        assertEquals(2, b.itens.size)
        assertEquals(1726L, b.itens.first().id)
        assertEquals(1, b.pessoas.size)
        assertEquals("Homem de Ferro", b.pessoas.first().papel)
    }

    @Test
    fun instaladorUsadoSaiEORecemBaixadoFica() {
        val dir = java.nio.file.Files.createTempDirectory("updates").toFile()
        val velho = java.io.File(dir, "velho.apk").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 7_200_000) }
        val novo = java.io.File(dir, "novo.apk").apply { writeText("x") }
        UpdaterCore.limparBaixados(dir)
        assertEquals(false, velho.exists())
        assertEquals(true, novo.exists())
        dir.deleteRecursively()
    }

    @Test
    fun semCatalogoTentaDeNovoEmSegundosENuncaPassaDeUmMinuto() {
        val esperas = (0..5).map { CatalogoBase.esperaSemCatalogo(it) }
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L), esperas)
        assertEquals(60_000L, CatalogoBase.esperaSemCatalogo(1_000)) // horas sem internet
    }
}
