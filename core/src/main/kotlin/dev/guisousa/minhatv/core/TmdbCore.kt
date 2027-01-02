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
import java.net.URLEncoder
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
        val popularidade: Double = 0.0,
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

    // só o parâmetro "language" de verdade: "include_image_language=" também contém "language=" e fazia a ficha vir em inglês
    private val IDIOMA = Regex("[?&]language=")

    private fun get(caminho: String): JsonObject? {
        if (!temChave) return null
        val sep = if ('?' in caminho) '&' else '?'
        val url = "$BASE$caminho${sep}api_key=$apiKey" + if (IDIOMA.containsMatchIn(caminho)) "" else "&language=pt-BR"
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

    /** Uma página só, com o total: a grade de um gênero mostra "12.345 filmes" e vai pedindo mais ao rolar. */
    data class Pagina(val itens: List<Item>, val totalPaginas: Int, val total: Int?)

    fun pagina(caminho: String, numero: Int, tipoPadrao: String? = null): Pagina? = memo("pagina:$caminho:$numero", 30 * 60_000L) {
        val tipo = tipoPadrao ?: when {
            "/tv" in caminho -> "tv"
            "/movie" in caminho -> "movie"
            else -> null
        }
        val sep = if ('?' in caminho) '&' else '?'
        val o = get("$caminho${sep}page=$numero") ?: return@memo null
        // a API do TMDB não entrega nada depois da página 500
        Pagina(itens(o["results"] as? JsonArray, tipo), minOf(o.int("total_pages") ?: 0, 500), o.int("total_results"))
    }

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
            popularidade = o["popularity"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
        )
    }

    /** Resultado de /search/multi: títulos (filmes e séries) e pessoas com a obra mais conhecida em [Pessoa.papel]. */
    data class Busca(val itens: List<Item>, val pessoas: List<Pessoa>)

    /** Busca geral no TMDB (mesmo /search/multi do W4LLE: se o primeiro resultado for pessoa, seus trabalhos vêm antes). */
    fun buscar(consulta: String): Busca? {
        val limpa = consulta.trim()
        if (limpa.length < 2) return Busca(emptyList(), emptyList())
        return memo("busca:${limpa.lowercase()}", 15 * 60_000L) {
            val q = URLEncoder.encode(limpa, "UTF-8")
            val o = get("/search/multi?include_adult=false&query=$q") ?: return@memo null
            parseBusca(o["results"] as? JsonArray)
        }
    }

    /** Filmes (ou séries) com este nome: serve para os títulos do catálogo que vieram sem o código do TMDB. null = não deu para procurar. */
    fun porNome(nome: String, serie: Boolean): List<Item>? {
        val limpo = nomeLimpo(nome)
        val tipo = if (serie) "tv" else "movie"
        return memo("nome:$tipo:${limpo.lowercase()}", 6 * 3600_000L) {
            val o = get("/search/$tipo?include_adult=false&query=${URLEncoder.encode(limpo, "UTF-8")}") ?: return@memo null
            itens(o["results"] as? JsonArray, tipo)
        }
    }

    internal fun parseBusca(arr: JsonArray?): Busca {
        val todos = arr.orEmpty().mapNotNull { it as? JsonObject }
        // igual ao W4LLE: se a busca bateu primeiro numa pessoa, traz os trabalhos conhecidos dela pro topo
        val daPessoa = if (todos.firstOrNull()?.str("media_type") == "person") {
            itens(todos.first()["known_for"] as? JsonArray, null)
        } else emptyList()
        val titulos = (daPessoa + itens(arr, null)).distinctBy { it.tipo + it.id }
        val pessoas = todos.filter { it.str("media_type") == "person" && it.str("profile_path") != null }
            .take(12)
            .mapNotNull { p ->
                val id = p.long("id") ?: return@mapNotNull null
                val nome = p.str("name") ?: return@mapNotNull null
                val obra = (p["known_for"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                    .firstNotNullOfOrNull { it.str("title") ?: it.str("name") }.orEmpty()
                Pessoa(id, nome, obra, p.str("profile_path"))
            }
        return Busca(titulos, pessoas)
    }

    /** Filmografia de uma pessoa (sem talk shows/telejornais nem participações como "ele mesmo", igual ao PersonView do site). */
    fun trabalhosDaPessoa(id: Long): List<Item> = memo("pessoa:$id", 6 * 3600_000L) {
        val o = get("/person/$id/combined_credits") ?: return@memo null
        val ocultar = setOf(10763, 10767, 10764)
        val self = Regex("^(self|himself|herself|themselves|themself)\\b", RegexOption.IGNORE_CASE)
        fun extrair(arr: JsonArray?, checarPapel: Boolean): List<Pair<Item, Int>> =
            arr.orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { obj ->
                if (checarPapel && self.containsMatchIn(obj.str("character").orEmpty())) return@mapNotNull null
                val item = itens(JsonArray(listOf(obj)), null).firstOrNull() ?: return@mapNotNull null
                if (item.poster == null || item.generos.any { it in ocultar }) return@mapNotNull null
                item to (obj.int("vote_count") ?: 0)
            }
        (extrair(o["cast"] as? JsonArray, checarPapel = true) + extrair(o["crew"] as? JsonArray, checarPapel = false))
            .sortedByDescending { it.second }
            .distinctBy { it.first.tipo + it.first.id }
            .map { it.first }
            .take(30)
    }.orEmpty()

    /**
     * Página de uma pessoa: ficha, filmografia e links num pedido só (igual ao site).
     * Sem biografia em português, usa a em inglês, que quase sempre existe.
     */
    fun pessoa(id: Long): PerfilPessoa? = memo("perfil:$id", 6 * 3600_000L) {
        val o = get("/person/$id?append_to_response=combined_credits,external_ids") ?: return@memo null
        val bio = o.str("biography") ?: runCatching { get("/person/$id?language=en-US")?.str("biography") }.getOrNull()
        PessoaTmdb.montar(o, bio.orEmpty().trim()) { c -> itens(JsonArray(listOf(c)), null).firstOrNull() }
    }

    /** Logo oficial do título (português, depois inglês, depois qualquer), como o pickLogo do W4LLE. */
    fun logo(tipo: String, id: Long): String? = memo("logo:$tipo:$id", 24 * 3600_000L) {
        val o = imagens(tipo, id) ?: return@memo null
        val logos = (o["logos"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val escolhida = logos.firstOrNull { it.str("iso_639_1") == "pt" }
            ?: logos.firstOrNull { it.str("iso_639_1") == "en" }
            ?: logos.firstOrNull()
        escolhida?.str("file_path") ?: ""
    }?.takeIf { it.isNotEmpty() }

    /**
     * Pôster sem o título escrito (idioma "null" no TMDB). O banner do Início põe a logo por cima da imagem; com o
     * pôster normal o nome do filme aparecia duas vezes, um em cima do outro.
     */
    fun posterSemTexto(tipo: String, id: Long): String? = memo("limpo:$tipo:$id", 24 * 3600_000L) {
        val o = imagens(tipo, id) ?: return@memo null
        val posters = (o["posters"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        posters.firstOrNull { it.str("iso_639_1") == null }?.str("file_path") ?: ""
    }?.takeIf { it.isNotEmpty() }

    // uma chamada só serve a logo e o pôster limpo
    private fun imagens(tipo: String, id: Long): JsonObject? =
        memo("imagens:$tipo:$id", 24 * 3600_000L) { get("/$tipo/$id/images?include_image_language=pt,en,null&language=") }

    /** Pessoa do elenco ou da equipe. [papel] = personagem (elenco) ou função (equipe). */
    data class Pessoa(val id: Long, val nome: String, val papel: String, val foto: String?)

    /** Vídeo do YouTube (trailer, teaser, bastidores...). */
    data class Video(val chave: String, val nome: String, val tipo: String) {
        val miniatura: String get() = "https://i.ytimg.com/vi/$chave/hqdefault.jpg"
    }

    /** Episódio de uma temporada do TMDB (nome, imagem e sinopse para os cartões). */
    data class Episodio(
        val temporada: Int, val numero: Int, val nome: String, val sinopse: String,
        val imagem: String?, val duracao: Int?, val data: String?,
    )

    /**
     * Tudo que a tela de Detalhes do W4LLE mostra, numa chamada só (como o DetailsView do site): ficha, elenco,
     * imagens sem texto, vídeos, classificação indicativa do Brasil e recomendações.
     */
    data class Detalhes(
        val id: Long,
        val tipo: String,
        val titulo: String,
        val tituloOriginal: String?,
        val idiomaOriginal: String?,
        val sinopse: String,
        /** A sinopse veio em inglês (não há em português no TMDB): o app prefere a do catálogo, que é em português. */
        val sinopseIngles: Boolean,
        val slogan: String?,
        /** Pôster sem texto (o site usa no topo do celular); cai no pôster comum. */
        val poster: String?,
        val fundo: String?,
        val logo: String?,
        val nota: Double,
        val votos: Int,
        val data: String?,
        /** Minutos (filme) ou duração típica do episódio (série). */
        val duracao: Int?,
        val temporadas: Int?,
        val episodios: Int?,
        val status: String?,
        val generos: List<String>,
        /** "L", "10", "12", "14", "16" ou "18" (ClassInd); null se o TMDB não tem. */
        val classificacao: String?,
        val elenco: List<Pessoa>,
        /** Direção (filme) ou criação (série). */
        val direcao: List<String>,
        val videos: List<Video>,
        val recomendacoes: List<Item>,
        val emissoras: List<String>,
        val paises: List<String>,
        val produtoras: List<String>,
        val orcamento: Long,
        val bilheteria: Long,
        /** Próximo episódio da série: temporada, número e data (aaaa-mm-dd). */
        val proximo: Triple<Int, Int, String?>?,
    ) {
        val ano: String? get() = data?.take(4)?.takeIf { it.length == 4 }
        val serie: Boolean get() = tipo == "tv"
        /** Trailer principal: trailer oficial, depois qualquer trailer, depois teaser. */
        val trailer: Video? get() = videos.firstOrNull { it.tipo == "Trailer" } ?: videos.firstOrNull { it.tipo == "Teaser" }
    }

    fun detalhes(tipo: String, id: Long): Detalhes? = memo("detalhes:$tipo:$id", 6 * 3600_000L) {
        val tv = tipo == "tv"
        val extra = if (tv) "aggregate_credits,images,videos,content_ratings,recommendations"
        else "credits,images,videos,release_dates,recommendations"
        val o = get("/$tipo/$id?append_to_response=$extra&include_image_language=pt,en,null&include_video_language=pt,en,null")
            ?: return@memo null
        // sem sinopse em português: usa a em inglês, como o site
        val sinopsePt = o.str("overview")
        val sinopse = sinopsePt ?: get("/$tipo/$id?language=en-US")?.str("overview").orEmpty()
        val imagens = o["images"] as? JsonObject
        val semTexto = { k: String -> (imagens?.get(k) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.str("iso_639_1") == null } }
        val logos = (imagens?.get("logos") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val logo = (logos.firstOrNull { it.str("iso_639_1") == "pt" } ?: logos.firstOrNull { it.str("iso_639_1") == "en" } ?: logos.firstOrNull())
            ?.str("file_path")
        val fundos = semTexto("backdrops")
        val fundo = o.str("backdrop_path")?.takeIf { b -> fundos.isEmpty() || fundos.any { it.str("file_path") == b } }
            ?: fundos.firstOrNull()?.str("file_path") ?: o.str("backdrop_path")

        val creditos = (o[if (tv) "aggregate_credits" else "credits"] as? JsonObject)
        val elenco = (creditos?.get("cast") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.take(20).mapNotNull { p ->
            val papel = if (tv) (p["roles"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.str("character") } else p.str("character")
            Pessoa(p.long("id") ?: return@mapNotNull null, p.str("name") ?: return@mapNotNull null, papel.orEmpty(), p.str("profile_path"))
        }
        val direcao = if (tv) (o["created_by"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }
        else (creditos?.get("crew") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.str("job") == "Director" }.mapNotNull { it.str("name") }.distinct()

        val videos = ((o["videos"] as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.str("site") == "YouTube" }
            .mapNotNull { v -> Video(v.str("key") ?: return@mapNotNull null, v.str("name").orEmpty(), v.str("type").orEmpty()) }
            // trailers primeiro, depois teasers e o resto (bastidores, clipes...)
            .sortedBy { when (it.tipo) { "Trailer" -> 0; "Teaser" -> 1; else -> 2 } }

        val nomes = { k: String -> (o[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("name") } }
        val proximo = (o["next_episode_to_air"] as? JsonObject)?.let { n ->
            val t = n.int("season_number"); val e = n.int("episode_number")
            if (t != null && e != null) Triple(t, e, n.str("air_date")) else null
        }
        Detalhes(
            id = id,
            tipo = tipo,
            titulo = o.str("title") ?: o.str("name") ?: return@memo null,
            tituloOriginal = o.str("original_title") ?: o.str("original_name"),
            idiomaOriginal = o.str("original_language"),
            sinopse = sinopse,
            sinopseIngles = sinopsePt == null && sinopse.isNotBlank(),
            slogan = o.str("tagline"),
            poster = semTexto("posters").firstOrNull()?.str("file_path") ?: o.str("poster_path"),
            fundo = fundo,
            logo = logo,
            nota = o["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            votos = o.int("vote_count") ?: 0,
            data = o.str("release_date") ?: o.str("first_air_date"),
            duracao = o.int("runtime")?.takeIf { it > 0 }
                ?: (o["episode_run_time"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
                ?: (o["last_episode_to_air"] as? JsonObject)?.int("runtime")?.takeIf { tv && it > 0 },
            temporadas = o.int("number_of_seasons"),
            episodios = o.int("number_of_episodes"),
            status = o.str("status"),
            generos = (o["genres"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("name") },
            classificacao = classificacaoBr(o),
            elenco = elenco,
            direcao = direcao,
            videos = videos,
            recomendacoes = itens(((o["recommendations"] as? JsonObject)?.get("results") as? JsonArray), tipo).filter { it.poster != null },
            emissoras = nomes("networks"),
            paises = (o["production_countries"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("iso_3166_1") },
            produtoras = nomes("production_companies"),
            orcamento = o.long("budget") ?: 0,
            bilheteria = o.long("revenue") ?: 0,
            proximo = proximo,
        )
    }

    /** Episódios de uma temporada (nome, imagem, sinopse). Sem sinopse em português, fica vazio. */
    fun temporada(id: Long, numero: Int): List<Episodio> = memo("temporada:$id:$numero", 6 * 3600_000L) {
        val o = get("/tv/$id/season/$numero") ?: return@memo null
        (o["episodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
            Episodio(
                temporada = numero,
                numero = e.int("episode_number") ?: return@mapNotNull null,
                nome = e.str("name").orEmpty(),
                sinopse = e.str("overview").orEmpty(),
                imagem = e.str("still_path"),
                duracao = e.int("runtime"),
                data = e.str("air_date"),
            )
        }.takeIf { it.isNotEmpty() }
    }.orEmpty()

    private fun JsonObject.int(k: String): Int? = this[k]?.jsonPrimitive?.intOrNull
    private fun JsonObject.long(k: String): Long? = this[k]?.jsonPrimitive?.longOrNull

    private fun JsonObject.str(k: String): String? = this[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        const val BASE = "https://api.themoviedb.org/3"
        const val IMG = "https://image.tmdb.org/t/p/"

        /** Endereço da imagem. Tamanhos usados pelo W4LLE: w300 (miniatura), w500 (logo/pôster), w780 (pôster grande), original. */
        private val ENTRE_PARENTESES = Regex("""[\[(][^\])]*[\])]""")
        private val ANO_NO_NOME = Regex("""[\[(]((?:19|20)\d{2})[\])]""")

        /** "Duna (2021) [4K]" -> "Duna": o que está entre parênteses é marca do catálogo e atrapalha a busca. */
        fun nomeLimpo(nome: String): String =
            nome.replace(ENTRE_PARENTESES, " ").replace(Regex("""\s+"""), " ").trim().ifEmpty { nome.trim() }

        private fun chaveDoNome(nome: String) = java.text.Normalizer.normalize(nomeLimpo(nome), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "").lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

        /**
         * O que é com certeza o mesmo título: nome igual e, sabendo o ano, estreia no mesmo ano ou no vizinho.
         * Com mais de um candidato devolve null (quem escolhe é a pessoa): abrir o filme errado é pior que perguntar.
         */
        fun oMesmo(nome: String, ano: Int?, achados: List<Item>): Item? {
            val quando = ano ?: ANO_NO_NOME.find(nome)?.groupValues?.get(1)?.toInt()
            val iguais = chaveDoNome(nome).let { k -> achados.filter { chaveDoNome(it.titulo) == k } }
            if (quando == null) return iguais.singleOrNull()
            return iguais.filter { it.ano?.toIntOrNull() == quando }.let { if (it.isEmpty()) null else return it.singleOrNull() }
                ?: iguais.singleOrNull { i -> i.ano?.toIntOrNull()?.let { it in quando - 1..quando + 1 } == true }
        }

        fun img(caminho: String?, tamanho: String): String? = caminho?.takeIf { it.isNotBlank() }?.let { IMG + tamanho + it }

        private val CLASSIND = setOf("L", "10", "12", "14", "16", "18")

        /** "A14" -> "14", "AL"/"Livre" -> "L"; o resto (ex.: "PG-13") não vale para o Brasil. */
        fun normalizarClassificacao(bruta: String?): String? {
            var v = bruta?.trim()?.uppercase() ?: return null
            if (v.length > 1 && v[0] == 'A' && (v[1] == 'L' || v[1].isDigit())) v = v.substring(1)
            if (v == "LIVRE") v = "L"
            return v.takeIf { it in CLASSIND }
        }

        /** Classificação do Brasil: filme pelo release_dates (prefere a do cinema, tipo 3), série pelo content_ratings. */
        internal fun classificacaoBr(o: JsonObject): String? {
            val rd = ((o["release_dates"] as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            rd.firstOrNull { it["iso_3166_1"]?.jsonPrimitive?.contentOrNull == "BR" }?.let { br ->
                val datas = (br["release_dates"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                val ordem = datas.filter { it["type"]?.jsonPrimitive?.intOrNull == 3 } + datas.filter { it["type"]?.jsonPrimitive?.intOrNull != 3 }
                ordem.firstNotNullOfOrNull { normalizarClassificacao(it["certification"]?.jsonPrimitive?.contentOrNull) }?.let { return it }
            }
            val cr = ((o["content_ratings"] as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            return normalizarClassificacao(cr.firstOrNull { it["iso_3166_1"]?.jsonPrimitive?.contentOrNull == "BR" }?.get("rating")?.jsonPrimitive?.contentOrNull)
        }

        /** 131 -> "2h 11min", 48 -> "48min", 120 -> "2h" (formatRuntime do site). */
        fun duracaoTexto(min: Int?): String? {
            val m = min?.takeIf { it > 0 } ?: return null
            val h = m / 60; val r = m % 60
            return when { h == 0 -> "${r}min"; r == 0 -> "${h}h"; else -> "${h}h ${r}min" }
        }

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
