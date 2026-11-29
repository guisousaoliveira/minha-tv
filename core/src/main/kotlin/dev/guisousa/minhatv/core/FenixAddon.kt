package dev.guisousa.minhatv.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Fonte extra de filmes e episódios: o addon "Fenix Plus" do Stremio (formato público do Stremio:
 * /stream/movie/<id>.json e /stream/series/<imdb>:<temporada>:<episódio>.json).
 * Entra como reserva, depois das fontes do nosso catálogo. É serviço de terceiros: se cair ou demorar,
 * o app simplesmente não mostra estas fontes.
 */
object FenixAddon {
    /** Endereço do addon já configurado (qualidades 4K a CAM, dublado e legendado). */
    const val BASE = "https://fenixflix.fenixhub.online/" +
        "qualities=4k,1080p,720p,sd,cam%7Caudio=dublado,legendado%7C" +
        "catalogs=populares_movie,populares_series,recentes_movie,recentes_series,episodios_novos%7Cfallback=1"

    /** Uma fonte: link, qualidade no nosso padrão ("4K", "FHD", "HD", "SD", "CAM"), se é legendada e o provedor. */
    data class Fonte(val url: String, val qualidade: String?, val legendado: Boolean, val provedor: String?)

    private val json = Json { ignoreUnknownKeys = true }
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .dns(DohDns)
        .build()

    private class Guardado(val em: Long, val fontes: List<Fonte>)
    private val cache = ConcurrentHashMap<String, Guardado>()
    private val imdbDaSerie = ConcurrentHashMap<Long, String>()
    private const val CACHE_MS = 20 * 60_000L

    /** Fontes de um filme pelo código do TMDB. Lista vazia se o addon não tiver ou não responder. */
    fun filme(tmdb: Long): List<Fonte> = buscar("movie/tmdb:$tmdb")

    /** Fontes de um episódio pelo código do TMDB da série (o addon pede o IMDb: descobre pela ficha dele). */
    fun episodio(tmdbSerie: Long, temporada: Int, episodio: Int): List<Fonte> {
        val imdb = imdbDaSerie[tmdbSerie] ?: runCatching {
            val o = get("$BASE/meta/series/tmdb:$tmdbSerie.json") ?: return emptyList()
            o["meta"]?.jsonObject?.get("imdb_id")?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.takeIf { it.startsWith("tt") }?.also { imdbDaSerie[tmdbSerie] = it } ?: return emptyList()
        return buscar("series/$imdb:$temporada:$episodio")
    }

    private fun buscar(caminho: String): List<Fonte> {
        val agora = System.currentTimeMillis()
        cache[caminho]?.takeIf { agora - it.em < CACHE_MS }?.let { return it.fontes }
        val fontes = runCatching { get("$BASE/stream/$caminho.json")?.let { ler(it) } }.getOrNull() ?: return emptyList()
        cache[caminho] = Guardado(agora, fontes)
        return fontes
    }

    private fun get(url: String): JsonObject? {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            return json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
        }
    }

    /** Lê a resposta do Stremio: "name" traz a qualidade ("FenixFlix 1080p"), "title" o idioma e o provedor. */
    internal fun ler(o: JsonObject): List<Fonte> = o["streams"]?.jsonArray.orEmpty().mapNotNull { el ->
        val s = el.jsonObject
        val url = s["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
        val nome = s["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val titulo = s["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val linhas = titulo.lines().map { it.trim() }.filter { it.isNotEmpty() }
        Fonte(
            url = url,
            qualidade = qualidade(nome),
            legendado = linhas.any { it.contains("Legendado", ignoreCase = true) },
            provedor = linhas.lastOrNull()?.replace(Regex("^[^\\p{L}\\p{N}]+"), "")?.takeIf { it.isNotBlank() },
        )
    }.distinctBy { it.url }

    internal fun qualidade(nome: String): String? {
        val n = nome.lowercase()
        return when {
            "4k" in n || "2160" in n -> "4K"
            "1080" in n -> "FHD"
            "720" in n -> "HD"
            "480" in n || Regex("\\bsd\\b").containsMatchIn(n) -> "SD"
            "cam" in n -> "CAM"
            else -> null
        }
    }
}
