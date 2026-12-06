package dev.guisousa.minhatv.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Dados do TMDB para as telas no estilo W4LLE (o site usa os mesmos endpoints): fileiras (em alta, populares,
 * lançamentos, gêneros), logo oficial do título, trailer etc. O que dá para assistir continua vindo do nosso
 * catálogo (pelo código do TMDB, ver tmdb.json) e, como reserva, do Fenix.
 */
class TmdbCore(private val apiKey: String) {

    /** Um filme ou série de uma fileira. [tipo] = "movie" ou "tv". */
    data class Item(
        val id: Long,
        val tipo: String,
        val titulo: String,
        val poster: String?,
        val fundo: String?,
        val nota: Double,
        val data: String?,
        val generos: List<Int>,
        val sinopse: String,
    ) {
        val ano: String? get() = data?.take(4)?.takeIf { it.length == 4 }
        val serie: Boolean get() = tipo == "tv"
    }

    val temChave: Boolean get() = apiKey.isNotBlank()

    private val json = Json { ignoreUnknownKeys = true }
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .dns(DohDns)
        .build()

    private class Guardado(val em: Long, val valor: Any?)
    private val cache = ConcurrentHashMap<String, Guardado>()

    private fun get(caminho: String): JsonObject? {
        if (!temChave) return null
        val sep = if ('?' in caminho) '&' else '?'
        val url = "$BASE$caminho${sep}api_key=$apiKey" + if ("language=" in caminho) "" else "&language=pt-BR"
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            return json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> memo(chave: String, validadeMs: Long, f: () -> T?): T? {
        val agora = System.currentTimeMillis()
        cache[chave]?.takeIf { agora - it.em < validadeMs }?.let { return it.valor as T? }
        val v = f() ?: return null
        cache[chave] = Guardado(agora, v)
        return v
    }

    /**
     * Uma fileira (ex.: "/trending/movie/week", "/discover/movie?with_genres=28&sort_by=popularity.desc").
     * [tipoPadrao] vale para endpoints sem "media_type" na resposta (tudo que não é /trending/all).
     */
    fun lista(caminho: String, paginas: Int = 1, tipoPadrao: String? = null): List<Item> =
        memo("lista:$caminho:$paginas", 30 * 60_000L) {
            val tipo = tipoPadrao ?: when {
                "/tv" in caminho -> "tv"
                "/movie" in caminho -> "movie"
                else -> null
            }
            val out = ArrayList<Item>()
            for (p in 1..paginas) {
                val sep = if ('?' in caminho) '&' else '?'
                val o = get("$caminho${sep}page=$p") ?: break
                out += itens(o["results"] as? JsonArray, tipo)
            }
            out.distinctBy { it.tipo + it.id }.takeIf { it.isNotEmpty() }
        }.orEmpty()

    internal fun itens(arr: JsonArray?, tipoPadrao: String?): List<Item> = arr.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val tipo = o.str("media_type") ?: tipoPadrao ?: return@mapNotNull null
        if (tipo != "movie" && tipo != "tv") return@mapNotNull null
        Item(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null,
            tipo = tipo,
            titulo = o.str("title") ?: o.str("name") ?: return@mapNotNull null,
            poster = o.str("poster_path"),
            fundo = o.str("backdrop_path"),
            nota = o["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            data = o.str("release_date") ?: o.str("first_air_date"),
            generos = (o["genre_ids"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.intOrNull },
            sinopse = o.str("overview").orEmpty(),
        )
    }

    /** Logo oficial do título (português, depois inglês, depois qualquer), como o pickLogo do W4LLE. */
    fun logo(tipo: String, id: Long): String? = memo("logo:$tipo:$id", 24 * 3600_000L) {
        val o = get("/$tipo/$id/images?include_image_language=pt,en,null&language=") ?: return@memo null
        val logos = (o["logos"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val escolhida = logos.firstOrNull { it.str("iso_639_1") == "pt" }
            ?: logos.firstOrNull { it.str("iso_639_1") == "en" }
            ?: logos.firstOrNull()
        escolhida?.str("file_path") ?: ""
    }?.takeIf { it.isNotEmpty() }

    private fun JsonObject.str(k: String): String? = this[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        const val BASE = "https://api.themoviedb.org/3"
        const val IMG = "https://image.tmdb.org/t/p/"

        /** Endereço da imagem. Tamanhos usados pelo W4LLE: w300 (miniatura), w500 (logo/pôster), w780 (pôster grande), original. */
        fun img(caminho: String?, tamanho: String): String? = caminho?.takeIf { it.isNotBlank() }?.let { IMG + tamanho + it }

        /** Gêneros do TMDB em português (mesma lista do lib/genres.js do W4LLE). */
        val GENEROS: Map<Int, String> = mapOf(
            28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia", 80 to "Crime", 99 to "Documentário",
            18 to "Drama", 10751 to "Família", 14 to "Fantasia", 36 to "História", 27 to "Terror", 10402 to "Música",
            9648 to "Mistério", 10749 to "Romance", 878 to "Ficção científica", 10770 to "Filme de TV", 53 to "Suspense",
            10752 to "Guerra", 37 to "Faroeste", 10759 to "Ação e Aventura", 10762 to "Kids", 10763 to "Notícias",
            10764 to "Reality", 10765 to "Sci-Fi e Fantasia", 10766 to "Novela", 10767 to "Talk Show", 10768 to "Guerra e Política",
        )
    }
}
