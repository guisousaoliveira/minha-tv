package dev.guisousa.minhatv.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/**
 * Página de uma pessoa (ator, diretor...), igual ao PersonView do W4LLE: biografia, "Conhecido por" e a
 * filmografia inteira separada por área (atuação, direção...). As regras de peso e de tradução são as do site,
 * para os dois mostrarem os mesmos destaques.
 */
data class PerfilPessoa(
    val id: Long,
    val nome: String,
    val foto: String?,
    /** 1 = mulher, 2 = homem, 0/3 = não informado (usa o nome da área: "Atuação"). */
    val genero: Int,
    /** "Ator · Produtor": a área principal e até duas outras com 3 títulos ou mais. */
    val profissoes: String,
    val biografia: String,
    val nascimento: String?,
    val falecimento: String?,
    val local: String?,
    val outrosNomes: List<String>,
    /** (rótulo, endereço): IMDb, Instagram, X, TikTok, site oficial. */
    val links: List<Pair<String, String>>,
    val creditos: List<CreditoPessoa>,
    /** Áreas com o número de títulos: a principal primeiro, "Participações" por último. */
    val areas: List<Pair<String, Int>>,
    val areaPadrao: String?,
    val conhecidoPor: List<TmdbCore.Item>,
) {
    /** Filmes e séries em que trabalhou (participação como "ele mesmo" não conta, igual ao site). */
    val trabalhos: List<CreditoPessoa> get() = creditos.filter { c -> c.areas.keys.any { it != "Self" } }
    val tituloConhecido: String get() = arrayOf("Conhecida por", "Conhecido por", "Mais conhecidos")[indiceGenero(genero)]
    /** Fundo do topo: o primeiro destaque com imagem larga. */
    val fundo: String? get() = (conhecidoPor + creditos.map { it.item }).firstOrNull { it.fundo != null }?.fundo

    /** Idade em anos completos (até a morte, se houver). [hoje] = "aaaa-mm-dd". */
    fun idade(hoje: String): Int? {
        val n = data(nascimento) ?: return null
        val f = data(falecimento) ?: data(hoje) ?: return null
        var anos = f[0] - n[0]
        if (f[1] < n[1] || (f[1] == n[1] && f[2] < n[2])) anos--
        return anos.takeIf { it in 0..130 }
    }

    companion object {
        val ROTULO_AREA = mapOf(
            "Acting" to "Atuação", "Self" to "Participações", "Creator" to "Criação", "Directing" to "Direção",
            "Writing" to "Roteiro", "Production" to "Produção", "Sound" to "Música e som", "Camera" to "Fotografia",
            "Editing" to "Edição", "Art" to "Direção de arte", "Costume & Make-Up" to "Figurino e maquiagem",
            "Visual Effects" to "Efeitos visuais", "Lighting" to "Iluminação", "Crew" to "Equipe",
        )
        fun rotuloArea(a: String): String = ROTULO_AREA[a] ?: a

        internal fun indiceGenero(g: Int) = when (g) { 1 -> 0; 2 -> 1; else -> 2 }
        private fun data(s: String?): IntArray? =
            s?.split('-')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.toIntArray()
    }
}

/** Um título da filmografia, com o que a pessoa fez nele em cada área. [data] = primeira participação. */
data class CreditoPessoa(val item: TmdbCore.Item, val data: String, val votos: Int, val areas: Map<String, PapelPessoa>) {
    /** "2019 · Tony Stark · 12 ep." embaixo do pôster. */
    fun detalhe(area: String): String {
        val p = areas[area]
        return listOfNotNull(
            data.take(4).takeIf { it.length == 4 },
            p?.papeis?.joinToString(", ")?.takeIf { it.isNotBlank() },
            if (item.serie && (p?.episodios ?: 0) > 0) "${p!!.episodios} ep." else null,
        ).joinToString(" · ")
    }
}

data class PapelPessoa(val papeis: List<String>, val episodios: Int, val peso: Double)

internal object PessoaTmdb {
    private val OCULTOS = setOf(10763, 10767) // telejornal e talk show: só poluem a lista
    private val SELF = Regex("^(self|himself|herself|themselves|themself)\\b", RegexOption.IGNORE_CASE)
    private val LATINO = Regex("^[\\p{IsLatin}\\s.'’-]+$")
    private val EYEBROW = listOf("Acting", "Directing", "Writing", "Production", "Creator")
    private val PRINCIPAIS = setOf("Director", "Creator", "Screenplay", "Writer", "Novel", "Original Music Composer", "Director of Photography", "Editor")
    private val PROFISSAO = mapOf(
        "Acting" to listOf("Atriz", "Ator", "Atuação"),
        "Self" to listOf("Personalidade", "Personalidade", "Personalidade"),
        "Directing" to listOf("Diretora", "Diretor", "Direção"),
        "Writing" to listOf("Roteirista", "Roteirista", "Roteiro"),
        "Production" to listOf("Produtora", "Produtor", "Produção"),
        "Creator" to listOf("Criadora de séries", "Criador de séries", "Criação de séries"),
        "Camera" to listOf("Diretora de fotografia", "Diretor de fotografia", "Fotografia"),
        "Editing" to listOf("Editora", "Editor", "Edição"),
        "Sound" to listOf("Compositora", "Compositor", "Música"),
    )
    private val FUNCAO = mapOf(
        "Director" to "Direção", "Co-Director" to "Codireção", "Assistant Director" to "Assistente de direção",
        "Screenplay" to "Roteiro", "Writer" to "Roteiro", "Teleplay" to "Roteiro", "Story" to "Argumento",
        "Novel" to "Livro original", "Characters" to "Personagens", "Producer" to "Produção",
        "Executive Producer" to "Produção executiva", "Co-Producer" to "Coprodução", "Associate Producer" to "Produção associada",
        "Original Music Composer" to "Música original", "Music" to "Música", "Songs" to "Canções",
        "Director of Photography" to "Direção de fotografia", "Editor" to "Edição", "Creator" to "Criação",
        "Casting" to "Seleção de elenco", "Production Design" to "Design de produção", "Art Direction" to "Direção de arte",
        "Costume Design" to "Figurino", "Visual Effects Supervisor" to "Supervisão de efeitos visuais", "Stunts" to "Dublê", "Sound" to "Som",
    )

    private fun JsonObject.str(k: String): String? = this[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(k: String): Int? = this[k]?.jsonPrimitive?.intOrNull

    // protagonista e muitos episódios valem mais que uma ponta (mesma conta do castWeight do site)
    private fun pesoElenco(c: JsonObject): Double = if (c.str("media_type") == "tv") {
        val ep = c.int("episode_count")
        when { ep == null -> 0.5; ep >= 10 -> 1.0; ep >= 3 -> 0.5; else -> 0.15 }
    } else {
        val ordem = c.int("order")
        when { ordem == null -> 0.5; ordem <= 3 -> 1.0; ordem <= 10 -> 0.6; else -> 0.3 }
    }

    private fun personagem(p: String?, genero: Int): String {
        if (p.isNullOrBlank()) return ""
        if (SELF.containsMatchIn(p)) return listOf("Ela mesma", "Ele mesmo", "Participação")[PerfilPessoa.indiceGenero(genero)]
        return p.replace(Regex("\\(voice\\)", RegexOption.IGNORE_CASE), "(voz)")
            .replace(Regex("\\(uncredited\\)", RegexOption.IGNORE_CASE), "(não creditado)")
            .replace(Regex("\\(archive footage\\)", RegexOption.IGNORE_CASE), "(imagens de arquivo)")
    }

    private class Junta(val item: TmdbCore.Item, var data: String, var votos: Int) {
        val areas = LinkedHashMap<String, Triple<MutableList<String>, Int, Double>>()
    }

    fun montar(o: JsonObject, biografia: String, item: (JsonObject) -> TmdbCore.Item?): PerfilPessoa? {
        val id = o["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return null
        val nome = o.str("name") ?: return null
        val genero = o.int("gender") ?: 0
        val creditos = o["combined_credits"] as? JsonObject

        // junta por título: a mesma pessoa pode atuar e produzir o mesmo filme
        val porTitulo = LinkedHashMap<String, Junta>()
        fun somar(c: JsonObject, area: String, papel: String, peso: Double) {
            if (c.str("poster_path") == null || c["adult"]?.jsonPrimitive?.booleanOrNull == true) return
            val generos = (c["genre_ids"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.intOrNull }
            if (generos.any { it in OCULTOS }) return
            val it = item(c) ?: return
            val data = c.str("first_credit_air_date") ?: c.str("release_date") ?: c.str("first_air_date") ?: ""
            val j = porTitulo.getOrPut(it.tipo + "_" + it.id) { Junta(it, data, 0) }
            if (data.isNotEmpty() && (j.data.isEmpty() || data < j.data)) j.data = data
            j.votos = maxOf(j.votos, c.int("vote_count") ?: 0)
            val atual = j.areas[area] ?: Triple(mutableListOf(), 0, 0.0)
            if (papel.isNotBlank() && papel !in atual.first) atual.first += papel
            j.areas[area] = Triple(atual.first, maxOf(atual.second, c.int("episode_count") ?: 0), maxOf(atual.third, peso))
        }
        (creditos?.get("cast") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { c ->
            val area = if (SELF.containsMatchIn(c.str("character").orEmpty())) "Self" else "Acting"
            somar(c, area, personagem(c.str("character"), genero), pesoElenco(c))
        }
        (creditos?.get("crew") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { c ->
            val funcao = c.str("job").orEmpty()
            if (funcao == "Thanks") return@forEach // "agradecimentos" nos créditos não é trabalho da pessoa
            val area = if (funcao == "Creator") "Creator" else c.str("department") ?: "Crew"
            somar(c, area, FUNCAO[funcao] ?: funcao, if (funcao in PRINCIPAIS) 1.0 else 0.5)
        }
        // do mais recente pro mais antigo; sem data vai pro começo (lançamentos anunciados), como no site
        val lista = porTitulo.values.map { j ->
            CreditoPessoa(j.item, j.data, j.votos, j.areas.mapValues { (_, t) -> PapelPessoa(t.first.toList(), t.second, t.third) })
        }.sortedWith { a, b ->
            when {
                a.data.isEmpty() || b.data.isEmpty() -> if (a.data.isNotEmpty()) -1 else if (b.data.isNotEmpty()) 1 else 0
                else -> b.data.compareTo(a.data)
            }
        }

        val contagem = LinkedHashMap<String, Int>()
        lista.forEach { c -> c.areas.keys.forEach { contagem[it] = (contagem[it] ?: 0) + 1 } }
        val conhecida = o.str("known_for_department")
        val padrao = conhecida?.takeIf { contagem.containsKey(it) }
            ?: contagem.keys.filter { it != "Self" }.maxByOrNull { contagem[it]!! }
            ?: "Self".takeIf { contagem.containsKey(it) }
        val areas = contagem.entries.sortedWith(
            compareBy<Map.Entry<String, Int>> { if (it.key == padrao) 0 else if (it.key == "Self") 2 else 1 }.thenByDescending { it.value },
        ).map { it.key to it.value }

        val conhecidoPor = if (padrao == null) emptyList() else lista.filter { it.areas.containsKey(padrao) }
            .sortedByDescending { it.votos * it.areas[padrao]!!.peso }
            .take(12).map { it.item }

        val g = PerfilPessoa.indiceGenero(genero)
        fun rotulo(a: String) = PROFISSAO[a]?.get(g) ?: PerfilPessoa.rotuloArea(a)
        val extras = areas.map { it.first }.filter { it != padrao && it in EYEBROW && (contagem[it] ?: 0) >= 3 }.take(2)
        val profissoes = (listOfNotNull(padrao) + extras).map(::rotulo).distinct().joinToString(" · ")

        val ext = o["external_ids"] as? JsonObject
        fun cod(k: String) = ext?.str(k)?.let { URLEncoder.encode(it, "UTF-8") }
        val links = listOfNotNull(
            cod("imdb_id")?.let { "IMDb" to "https://www.imdb.com/name/$it/" },
            cod("instagram_id")?.let { "Instagram" to "https://www.instagram.com/$it/" },
            cod("twitter_id")?.let { "X" to "https://x.com/$it" },
            cod("tiktok_id")?.let { "TikTok" to "https://www.tiktok.com/@$it" },
            o.str("homepage")?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }?.let { "Site oficial" to it },
        )
        val outros = (o["also_known_as"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
            .filter { it.isNotBlank() && it != nome && LATINO.matches(it) }.take(3)

        return PerfilPessoa(
            id = id, nome = nome, foto = o.str("profile_path"), genero = genero, profissoes = profissoes,
            biografia = biografia, nascimento = o.str("birthday"), falecimento = o.str("deathday"),
            local = o.str("place_of_birth"), outrosNomes = outros, links = links, creditos = lista,
            areas = areas, areaPadrao = padrao, conhecidoPor = conhecidoPor,
        )
    }
}
