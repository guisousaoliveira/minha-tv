// Copiado de app/src/main/java/dev/guisousa/minhatv/data/Repository.kt (vai para o módulo core depois)
// Adaptado: o que é do usuário foi para LocalStore.kt; sem limpeza de versões antigas.
package dev.guisousa.badwolf.mobile.data

import dev.guisousa.minhatv.core.SourceHealthCore
import dev.guisousa.minhatv.core.CanalDoJogo
import dev.guisousa.minhatv.core.CatalogoBase
import dev.guisousa.minhatv.core.Emissora
import dev.guisousa.minhatv.core.Eventos
import dev.guisousa.minhatv.core.GuiaPrograma
import dev.guisousa.minhatv.core.Jogo
import dev.guisousa.minhatv.core.OndeAssistir
import dev.guisousa.minhatv.core.Transmissao
import dev.guisousa.minhatv.core.FenixAddon
import dev.guisousa.minhatv.core.FontesWeb
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.badwolf.mobile.BuildConfig
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Tudo o que as telas e o player precisam. Os dados vêm prontos do servidor ([Catalogo]): canais com as
 * fontes em ordem, filmes e séries já juntos, capas, sinopses e guia. O que é do usuário (Minha lista,
 * onde parou, recentes, versão) fica guardado em [LocalStore]; aqui só repassa.
 */
object Repository {

    const val DEFAULT_UA = Catalogo.UA
    private const val SYNC_EVERY_MS = 10 * 60_000L

    private lateinit var app: Context
    private lateinit var catalogo: Catalogo
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncLock = Mutex()
    @Volatile private var lastSync = 0L

    /** true enquanto um vídeo toca (a atualização em segundo plano espera). */
    @Volatile var playbackActive = false

    private val _library = MutableStateFlow(Library.EMPTY)
    val library: StateFlow<Library> = _library
    private val _epg = MutableStateFlow(EpgData.EMPTY)
    val epg: StateFlow<EpgData> = _epg
    val favorites: StateFlow<Set<String>> get() = LocalStore.favorites
    private val _status = MutableStateFlow<String?>(null)
    /** Mensagem de progresso (ex.: "Baixando o catálogo…"), null quando não há nada acontecendo. */
    val status: StateFlow<String?> = _status
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading

    // ---------- Dados em memória ----------

    private class Dados(
        val canais: List<Canal>,
        val canalPorId: Map<Long, Canal>,
        val canaisPorCat: Map<String, List<Canal>>,
        val filmesPorCat: Map<String, List<CardFilme>>,
        val filmePorId: Map<Long, Pair<CardFilme, String>>,
        val seriesPorCat: Map<String, List<CardSerie>>,
        val seriePorId: Map<Long, Pair<CardSerie, String>>,
        val inicio: List<Linha>,
        /** id da categoria -> nome para mostrar */
        val nomeCat: Map<String, String>,
        val catLive: Map<String, String>,
        val catFilme: Map<String, String>,
        val catSerie: Map<String, String>,
        val todosFilmes: List<CardFilme>,
        val todasSeries: List<CardSerie>,
        /** Canais que passam esporte e quem transmite cada jogo (aba Eventos). */
        val esporte: List<Canal>,
        val transmissoes: List<Transmissao>,
    )

    @Volatile private var dados: Dados? = null
    private var libVersion = 0L

    /** "Filmes · Ação" -> "Ação" (a aba já diz que é filme). "24h · Novelas" fica como está. */
    private fun nomeCurto(nome: String) =
        if (nome.startsWith("Filmes · ") || nome.startsWith("Séries · ")) nome.substringAfter(" · ") else nome

    private fun carregar(): Boolean {
        val cats = catalogo.categorias() ?: return false
        val canais = catalogo.canais().orEmpty()
        val nomeCat = HashMap<String, String>()
        (cats.canais + cats.filmes + cats.series).forEach { nomeCat[it.id] = nomeCurto(it.nome) }
        val filmesPorCat = LinkedHashMap<String, List<CardFilme>>()
        // o mesmo título aparece em várias categorias (em média 2): guarda um objeto só por id (menos memória)
        val umFilme = HashMap<Long, CardFilme>()
        cats.filmes.forEach { c -> filmesPorCat[c.id] = catalogo.filmes(c.id).orEmpty().map { umFilme.getOrPut(it.id) { it } } }
        val seriesPorCat = LinkedHashMap<String, List<CardSerie>>()
        val umaSerie = HashMap<Long, CardSerie>()
        cats.series.forEach { c -> seriesPorCat[c.id] = catalogo.series(c.id).orEmpty().map { umaSerie.getOrPut(it.id) { it } } }
        // (getOrPut e não putIfAbsent, que não existe no Android 6)
        // categoria de cada título: a primeira de gênero/serviço (Lançamentos e Em Alta por último)
        val filmePorId = HashMap<Long, Pair<CardFilme, String>>()
        (cats.filmes.drop(1) + cats.filmes.take(1)).forEach { c -> filmesPorCat[c.id]?.forEach { filmePorId.getOrPut(it.id) { it to c.id } } }
        val seriePorId = HashMap<Long, Pair<CardSerie, String>>()
        (cats.series.drop(1) + cats.series.take(1)).forEach { c -> seriesPorCat[c.id]?.forEach { seriePorId.getOrPut(it.id) { it to c.id } } }
        val vistosF = HashSet<Long>()
        val todosFilmes = filmesPorCat.values.flatten().filter { vistosF.add(it.id) }
        val vistosS = HashSet<Long>()
        val todasSeries = seriesPorCat.values.flatten().filter { vistosS.add(it.id) }
        val canalPorId = canais.associateBy { it.id }
        val catsLiveOrd = ordemAoVivo(cats.canais)
        val canaisPorCat = canais.groupBy { it.c }.toMutableMap()
        catsLiveOrd.forEach { cat ->
            if (cat.ids != null) canaisPorCat[cat.id] = canaisPorIds(cat.ids!!, canalPorId)
        }
        val d = Dados(
            canais = canais,
            canalPorId = canalPorId,
            canaisPorCat = canaisPorCat,
            filmesPorCat = filmesPorCat,
            filmePorId = filmePorId,
            seriesPorCat = seriesPorCat,
            seriePorId = seriePorId,
            inicio = catalogo.inicio().orEmpty(),
            nomeCat = nomeCat,
            catLive = catsLiveOrd.associate { nomeCurto(it.nome) to it.id },
            catFilme = cats.filmes.associate { nomeCurto(it.nome) to it.id },
            catSerie = cats.series.associate { nomeCurto(it.nome) to it.id },
            todosFilmes = todosFilmes,
            todasSeries = todasSeries,
            esporte = Eventos.canaisDeEsporte(cats.canais, canais),
            transmissoes = catalogo.transmissoes().orEmpty(),
        )
        dados = d
        // código do TMDB <-> nosso id, para a sincronização com a conta
        catalogo.tmdbIds()?.let { t ->
            tmdbFilme = t.f.entries.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
            tmdbSerie = t.s.entries.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
            filmeTmdb = tmdbFilme.entries.associate { (k, v) -> v to k }
            serieTmdb = tmdbSerie.entries.associate { (k, v) -> v to k }
        }
        searchIndex = null
        favCache = null
        catalogo.clearFichaCache()
        _epg.value = EpgData(catalogo.guia())
        _library.value = Library(
            ++libVersion,
            catsLiveOrd.map { GroupInfo(nomeCurto(it.nome), d.canaisPorCat[it.id]?.size ?: 0) }.filter { it.count > 0 },
            cats.filmes.map { GroupInfo(nomeCurto(it.nome), filmesPorCat[it.id]?.size ?: 0) }.filter { it.count > 0 },
            cats.series.map { GroupInfo(nomeCurto(it.nome), seriesPorCat[it.id]?.size ?: 0) }.filter { it.count > 0 },
        )
        android.util.Log.i("MinhaTV", "catálogo ${catalogo.manifesto.versao}: ${canais.size} canais, ${todosFilmes.size} filmes, ${todasSeries.size} séries")
        return true
    }

    // ---------- Conta (sincronização) ----------

    @Volatile private var tmdbFilme: Map<Long, Long> = emptyMap() // TMDB -> filme
    @Volatile private var tmdbSerie: Map<Long, Long> = emptyMap()
    @Volatile private var filmeTmdb: Map<Long, Long> = emptyMap() // filme -> TMDB
    @Volatile private var serieTmdb: Map<Long, Long> = emptyMap()

    /** "v2:e:<id>:T:E" (como o celular guarda a série na Minha lista) -> "v2:e:<id>" (como a nuvem e a TV). */
    private fun serieDaUrl(url: String): String = if (url.startsWith(E)) E + url.removePrefix(E).substringBefore(':') else url

    /** O que a [Nuvem] lê e grava no aparelho (sem mandar de volta para a nuvem). */
    private val localNuvem = object : Nuvem.Local {
        override fun pronto() = dados != null && filmeTmdb.isNotEmpty()
        override fun tmdbDoFilme(id: Long) = filmeTmdb[id]
        override fun tmdbDaSerie(id: Long) = serieTmdb[id]
        override fun filmeDoTmdb(tmdb: Long) = tmdbFilme[tmdb]
        override fun serieDoTmdb(tmdb: Long) = tmdbSerie[tmdb]
        override fun foraDoCatalogo(titulo: FontesWeb.Titulo, nome: String?, capa: String?): String? {
            // sem o nome não há o que mostrar no card (linha antiga do site, de antes de ele guardar o nome)
            val n = nome?.takeIf { it.isNotBlank() } ?: webDe(titulo.chave)?.let { it.seriesName ?: it.name } ?: return null
            return webEntry(titulo, n, TmdbCore.img(capa, "w500")).url
        }
        override fun tituloECapa(url: String): Pair<String, String?>? {
            if (FontesWeb.ehWeb(url)) return webDe(url)?.let { (it.seriesName ?: it.name) to it.logo }
            val d = dados ?: return null
            return when {
                url.startsWith(F) -> idOf(url, F)?.let { d.filmePorId[it]?.first }?.let { it.t to it.p }
                url.startsWith(E) -> idOf(url, E)?.let { d.seriePorId[it]?.first }?.let { it.t to it.p }
                else -> null
            }
        }
        override fun onde(url: String) = LocalStore.ondeComHora(url)
        override fun aplicarOnde(url: String, posicaoMs: Long, duracaoMs: Long, emMs: Long) = LocalStore.aplicarOnde(url, posicaoMs, duracaoMs, emMs)
        override fun removerOnde(url: String) = LocalStore.removerDoContinuar(listOf(url))
        override fun visto(url: String) = LocalStore.isWatched(url)
        // a série vai para a nuvem como série; aqui fica guardada como um episódio dela (o 1º)
        override fun favoritos(): Set<String> = LocalStore.favorites.value.map { serieDaUrl(it) }.toSet()
        override fun aplicarFavorito(url: String, ligado: Boolean) {
            val now = LocalStore.favorites.value
            val novo = if (url.startsWith(E)) {
                val p = "$url:"
                if (ligado) { if (now.any { it.startsWith(p) }) now else now + "${p}1:1" } else now.filterNot { it.startsWith(p) }.toSet()
            } else if (ligado) now + url else now - url
            if (novo != now) { LocalStore.setFavorites(novo); favCache = null }
        }
        override fun aplicarVisto(url: String) = LocalStore.aplicarVisto(url)
        override fun recentesVod(): List<String> = LocalStore.recentVod().map { it.url }
        override fun aplicarRecentes(urls: List<String>) {
            val d = dados ?: return
            urls.asReversed().forEach { u -> (webDe(u) ?: entryOf(d, u))?.let { LocalStore.addRecent(it) } }
        }
        override fun ler(chave: String) = LocalStore.lerTexto(chave)
        override fun gravar(chave: String, valor: String?) = LocalStore.gravarTexto(chave, valor)
    }

    @Synchronized
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        LocalStore.init(app)
        Conta.init(app)
        Nuvem.ligar(localNuvem)
        scope.launch {
            // entrou na conta: sincroniza na hora; saiu: esquece o que sabia da nuvem
            var antes: String? = null
            Conta.usuario.collect { u ->
                if (u != null && u.id != antes) Nuvem.sincronizar(forcar = true)
                if (u == null && antes != null) Nuvem.esquecer()
                antes = u?.id
            }
        }
        SourceHealth.init(app)
        catalogo = Catalogo(File(app.filesDir, "v2"), Catalogo.defaultHttp(), base = dev.guisousa.badwolf.mobile.BuildConfig.CATALOG_URL)
        scope.launch {
            val temLocal = try { runCatching { carregar() }.getOrDefault(false) } finally { _isLoading.value = false }
            if (!temLocal) _status.value = "Baixando o catálogo…"
            sync(force = true)
            // abriu sem internet e sem nada guardado: tenta de novo em segundos, não só daqui a meia hora
            var tentativa = 0
            while (dados == null) { delay(CatalogoBase.esperaSemCatalogo(tentativa++)); sync(force = true) }
            // confere de novo de tempos em tempos enquanto o app está aberto
            while (true) {
                delay(30 * 60_000L)
                while (playbackActive) delay(60_000)
                sync()
            }
        }
    }

    private suspend fun sync(force: Boolean = false) = syncLock.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - lastSync < SYNC_EVERY_MS) return@withLock
        try {
            val mudou = catalogo.sync()
            lastSync = now
            if (mudou || dados == null) carregar()
            _status.value = null
            Nuvem.sincronizar()
        } catch (e: Exception) {
            android.util.Log.w("MinhaTV", "catálogo: não atualizou", e)
            _status.value = if (dados == null) "Não consegui baixar o catálogo. Confira a internet; tento de novo sozinho." else null
        }
    }

    /** Ao voltar para o app: confere se o catálogo mudou (no máximo a cada 10 min) e o que mudou na conta. */
    fun refreshIfChanged() { if (::app.isInitialized) { scope.launch { sync() }; Nuvem.sincronizar() } }

    /** Botão "Atualizar agora". */
    fun refreshAllAsync() { scope.launch { sync(force = true) } }

    // ---------- Entradas ----------

    private const val C = "v2:c:"
    private const val F = "v2:f:"
    private const val E = "v2:e:"

    // ---------- Eventos ----------

    /** Quem transmite oficialmente cada jogo (id do jogo -> emissoras), para as linhas da lista. */
    suspend fun emissoras(jogos: Collection<Jogo>): Map<String, List<Emissora>> = withContext(Dispatchers.Default) {
        val lista = dados?.transmissoes ?: return@withContext emptyMap()
        jogos.associate { it.id to Eventos.oficiais(it, lista) }
    }

    /** Canais que passam o jogo, achados no guia ou pela emissora oficial. */
    suspend fun ondeAssistir(jogo: Jogo): OndeAssistir? = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext null
        val guia = _epg.value.programmes
        Eventos.onde(jogo, d.esporte, d.canais, d.transmissoes, { c ->
            guia[c.id.toString()].orEmpty().map { GuiaPrograma(it.start, it.stop, it.title, it.desc) }
        })
    }

    /** As opções de um canal (FHD, HD...) prontas para o player, a melhor primeiro. */
    fun opcoesDoCanal(c: CanalDoJogo): List<Entry> = dados?.let { d -> c.opcoes.map { canalEntry(d, it) } }.orEmpty()

    private fun canalEntry(d: Dados, c: Canal) = Entry(
        name = c.n, url = C + c.id, group = d.nomeCat[c.c] ?: "", logo = c.l, tvgId = c.id.toString(),
        type = ContentType.LIVE,
        // canal separado por qualidade no servidor ("SporTV FHD"): a etiqueta não repete o que o nome já diz
        quality = c.f.firstOrNull()?.q?.takeUnless { q -> c.n.endsWith(" " + q.substringBefore(' ')) },
    )

    private fun filmeEntry(d: Dados, f: CardFilme, cat: String? = null) = Entry(
        name = f.t, url = F + f.id, group = d.nomeCat[cat ?: d.filmePorId[f.id]?.second] ?: "", logo = f.p,
        type = ContentType.MOVIE, added = f.ad, year = f.a,
    )

    private fun serieShow(d: Dados, s: CardSerie, cat: String? = null) = Show(
        key = s.id.toString(), name = s.t, group = d.nomeCat[cat ?: d.seriePorId[s.id]?.second] ?: "", logo = s.p, episodeCount = s.ne,
    )

    private fun episodioEntry(showId: Long, titulo: String, group: String, logo: String?, temporada: Int, numero: Int) = Entry(
        name = "$titulo · T$temporada E$numero", url = "$E$showId:$temporada:$numero", group = group, logo = logo,
        type = ContentType.SERIES, seriesName = titulo, season = temporada, episode = numero,
    )

    private fun versoesDoCard(v: String) = buildSet { if ('d' in v) add(DUB); if ('l' in v) add(LEG) }.ifEmpty { setOf(DUB) }

    /** Entrada a partir da chave guardada (Minha lista, recentes). */
    private fun entryOf(d: Dados, url: String): Entry? = when {
        url.startsWith(C) -> url.removePrefix(C).toLongOrNull()?.let { d.canalPorId[it] }?.let { canalEntry(d, it) }
        url.startsWith(F) -> url.removePrefix(F).toLongOrNull()?.let { d.filmePorId[it] }?.let { (f, c) -> filmeEntry(d, f, c) }
        url.startsWith(E) -> {
            val p = url.removePrefix(E).split(':')
            val sid = p.getOrNull(0)?.toLongOrNull()
            sid?.let { d.seriePorId[it] }?.let { (s, c) ->
                episodioEntry(s.id, s.t, d.nomeCat[c] ?: "", s.p, p.getOrNull(1)?.toIntOrNull() ?: 0, p.getOrNull(2)?.toIntOrNull() ?: 0)
            }
        }
        else -> null
    }

    // ---------- Telas ----------

    suspend fun entries(type: ContentType, group: String?, limit: Int = Int.MAX_VALUE): List<Entry> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        when (type) {
            ContentType.LIVE -> (if (group == null) d.canais else d.catLive[group]?.let { d.canaisPorCat[it] }.orEmpty())
                .asSequence().take(limit).map { canalEntry(d, it) }.toList()
            ContentType.MOVIE -> {
                val cat = if (group == null) null else d.catFilme[group] ?: return@withContext emptyList()
                (if (cat == null) d.todosFilmes else d.filmesPorCat[cat].orEmpty()).asSequence().take(limit).map { filmeEntry(d, it, cat) }.toList()
            }
            ContentType.SERIES -> emptyList()
        }
    }

    suspend fun shows(group: String?, limit: Int = Int.MAX_VALUE): List<Show> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        val cat = if (group == null) null else d.catSerie[group] ?: return@withContext emptyList()
        (if (cat == null) d.todasSeries else d.seriesPorCat[cat].orEmpty()).asSequence().take(limit).map { serieShow(d, it, cat) }.toList()
    }

    private val marks = Regex("\\p{M}+")

    private fun initialOf(s: String): Char {
        val c = marks.replace(java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD), "")
            .trimStart { !it.isLetterOrDigit() }.firstOrNull() ?: '#'
        return if (c in 'a'..'z') c.uppercaseChar() else '#'
    }

    /** Página da grade: uma letra (null = os mais novos). */
    suspend fun moviesPage(group: String?, letter: Char?, limit: Int = 1500): List<Entry> {
        val all = entries(ContentType.MOVIE, group)
        return withContext(Dispatchers.Default) {
            (if (letter == null) all.sortedByDescending { it.added ?: 0 } else all.filter { initialOf(it.name) == letter }).take(limit)
        }
    }

    suspend fun showsPage(group: String?, letter: Char?, limit: Int = 1500): List<Show> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        val cat = if (group == null) null else d.catSerie[group] ?: return@withContext emptyList()
        val cards = if (cat == null) d.todasSeries else d.seriesPorCat[cat].orEmpty()
        (if (letter == null) cards.sortedByDescending { it.m ?: 0 } else cards.filter { initialOf(it.t) == letter })
            .take(limit).map { serieShow(d, it, cat) }
    }

    /** Fileira da tela inicial já resolvida: cada item é um [Entry] (filme) ou um [Show] (série). */
    class HomeRow(val title: String, val items: List<Any>)

    fun homeRows(): List<HomeRow> {
        val d = dados ?: return emptyList()
        return d.inicio.mapNotNull { l ->
            val items: List<Any> = when (l.tipo) {
                "f" -> l.ids.orEmpty().mapNotNull { id -> d.filmePorId[id]?.let { (f, c) -> filmeEntry(d, f, c) } }
                "s" -> l.ids.orEmpty().mapNotNull { id -> d.seriePorId[id]?.let { (s, c) -> serieShow(d, s, c) } }
                else -> l.itens.orEmpty().mapNotNull { i ->
                    if (i.tipo == "s") d.seriePorId[i.id]?.let { (s, c) -> serieShow(d, s, c) }
                    else d.filmePorId[i.id]?.let { (f, c) -> filmeEntry(d, f, c) }
                }
            }
            if (items.isEmpty()) null else HomeRow(l.t, items)
        }
    }

    /** Fileira "Lançamentos" das páginas de Filmes e Séries. */
    fun recentMovies(): List<Entry> =
        homeRows().firstOrNull { r -> r.items.isNotEmpty() && r.items.all { it is Entry } }?.items?.filterIsInstance<Entry>().orEmpty()

    fun recentShows(): List<Show> =
        homeRows().firstOrNull { r -> r.items.isNotEmpty() && r.items.all { it is Show } }?.items?.filterIsInstance<Show>().orEmpty()

    /** "Em alta no Brasil" (só os filmes). */
    fun popularMovies(limit: Int = 30): List<Entry> =
        homeRows().filter { it.title.contains("alta", ignoreCase = true) }.flatMap { it.items.filterIsInstance<Entry>() }.take(limit)

    /** Filmes parecidos: os da mesma categoria. */
    suspend fun similarMovies(e: Entry): List<Entry> {
        val g = e.group.ifBlank { null } ?: return emptyList()
        return entries(ContentType.MOVIE, g, 40).filter { it.url != e.url }.take(24)
    }

    // ---------- Fichas ----------

    private fun idOf(url: String, prefix: String) = url.removePrefix(prefix).substringBefore(':').toLongOrNull()

    /** Capa, fundo, sinopse e gêneros do filme. */
    suspend fun movieInfo(e: Entry): Ficha? {
        if (!e.url.startsWith(F)) return null
        return catalogo.ficha(false, idOf(e.url, F) ?: return null)
    }

    /** Dados do destaque (tela no estilo cinema): fundo largo, gêneros e versões, tudo do cartão. */
    class Destaque(
        val fundo: String?, val generos: List<String>, val ano: Int?, val versoes: String,
        val serie: Boolean, val temporadas: Int = 0, val episodios: Int = 0, val k4: Boolean = false,
    )

    /** Referência usada no destaque para uma série (mesmo prefixo dos episódios). */
    fun showRef(s: Show) = E + s.key

    private fun fundoUrl(b: String?) = when {
        b.isNullOrBlank() -> null
        b.startsWith("http") -> b
        else -> "https://image.tmdb.org/t/p/w1280/$b"
    }

    fun destaque(ref: String?): Destaque? {
        val d = dados ?: return null
        ref ?: return null
        return when {
            ref.startsWith(F) -> d.filmePorId[idOf(ref, F) ?: return null]?.first?.let { f ->
                Destaque(fundoUrl(f.b), f.g.orEmpty(), f.a, f.v, serie = false, k4 = f.k == "4K")
            }
            ref.startsWith(E) -> d.seriePorId[idOf(ref, E) ?: return null]?.first?.let { s ->
                Destaque(fundoUrl(s.b), s.g.orEmpty(), s.a, s.v, serie = true, temporadas = s.nt, episodios = s.ne)
            }
            else -> null
        }
    }

    /** Sinopse e fundo da ficha (baixa a ficha se ainda não estiver no aparelho). */
    suspend fun fichaDe(ref: String?): Ficha? {
        ref ?: return null
        return runCatching {
            when {
                ref.startsWith(F) -> catalogo.ficha(false, idOf(ref, F) ?: return null)
                ref.startsWith(E) -> catalogo.ficha(true, idOf(ref, E) ?: return null)
                else -> null
            }
        }.getOrNull()
    }

    /** Versões que o filme tem (sem baixar a ficha: vem no cartão). */
    fun movieVersions(e: Entry): Set<String> {
        val d = dados ?: return setOf(DUB)
        val id = idOf(e.url, F) ?: return setOf(DUB)
        return d.filmePorId[id]?.first?.v?.let { versoesDoCard(it) } ?: setOf(DUB)
    }

    class Episodes(val list: List<Entry>, val error: String? = null, val versions: Set<String> = emptySet(), val info: Ficha? = null)

    suspend fun episodes(show: Show): Episodes = withContext(Dispatchers.IO) {
        val id = show.key.toLongOrNull() ?: return@withContext Episodes(emptyList(), "série desconhecida")
        val f = catalogo.ficha(true, id) ?: return@withContext Episodes(emptyList(), "não consegui baixar a ficha (sem internet?)")
        val eps = Catalogo.episodios(f).sortedWith(compareBy({ if (it.temporada == 0) Int.MAX_VALUE else it.temporada }, { it.numero }))
        val logo = show.logo ?: f.p
        val list = eps.map { episodioEntry(id, show.name, show.group, logo, it.temporada, it.numero) }
        val versions = buildSet {
            eps.forEach { if (it.versoes.dub.isNotEmpty()) add(DUB); if (it.versoes.leg.isNotEmpty()) add(LEG) }
        }
        Episodes(list, null, versions, f)
    }

    private fun fonteEntry(e: Entry, f: Fonte, version: String?) = Entry(
        name = e.name, url = f.u, group = e.group, logo = e.logo, tvgId = e.tvgId, type = e.type,
        userAgent = f.h?.get("User-Agent"), referrer = f.h?.get("Referer"),
        seriesName = e.seriesName, season = e.season, episode = e.episode,
        quality = listOfNotNull(f.q, version?.let { versionName(it) }).joinToString(" · ").ifBlank { null },
        version = version,
    )

    /** Fontes do catálogo por versão; as do Fenix ([extra]) entram no fim de cada versão, como reserva. */
    private fun porVersao(e: Entry, v: Versoes, extra: List<FenixAddon.Fonte> = emptyList()): List<Entry> {
        val fx = extra.map { x -> fonteEntry(e, Fonte(x.url, listOfNotNull(x.qualidade, "Fenix").joinToString(" ")), if (x.legendado) LEG else DUB) }
        val dub = SourceHealth.order(v.dub.map { fonteEntry(e, it, DUB) }) { it.url } + fx.filter { it.version == DUB }
        val leg = SourceHealth.order(v.leg.map { fonteEntry(e, it, LEG) }) { it.url } + fx.filter { it.version == LEG }
        val lista = if (versionFor(e) == LEG) leg + dub else dub + leg
        return SourceHealth.orderFor(SourceHealthCore.chaveDe(e.url), lista, { it.url }) { it.version }
    }

    /**
     * Fenix (addon do Stremio, ver [FenixAddon]): busca as fontes extras do filme/episódio junto com a ficha,
     * esperando no máximo 4 s para não atrasar o play. Sem código do TMDB ou sem resposta: nenhuma.
     */
    private fun CoroutineScope.fenixAsync(e: Entry) = async(Dispatchers.IO) {
        withTimeoutOrNull(4_000) {
            runInterruptible {
                runCatching {
                    when {
                        e.url.startsWith(F) -> idOf(e.url, F)?.let { filmeTmdb[it] }?.let { FenixAddon.filme(it) }
                        e.url.startsWith(E) -> {
                            val p = e.url.removePrefix(E).split(':')
                            val tmdb = p.getOrNull(0)?.toLongOrNull()?.let { serieTmdb[it] }
                            val t = p.getOrNull(1)?.toIntOrNull()
                            val n = p.getOrNull(2)?.toIntOrNull()
                            if (tmdb != null && t != null && n != null) FenixAddon.episodio(tmdb, t, n) else null
                        }
                        else -> null
                    }
                }.getOrNull()
            }
        }.orEmpty()
    }

    /**
     * Links para tocar o item, já em ordem: canal na ordem do servidor (com a que já tocou aqui primeiro e as que falharam no fim); filme/episódio com a versão
     * escolhida (Dublado/Legendado) primeiro e a outra depois.
     */
    suspend fun sources(e: Entry): List<Entry> {
        val d = dados
        return when {
            e.url.startsWith(C) -> {
                val c = idOf(e.url, C)?.let { d?.canalPorId?.get(it) } ?: return emptyList()
                SourceHealth.orderFor(SourceHealthCore.chaveDe(e.url), SourceHealth.order(c.f.map { fonteEntry(e, it, null) }) { it.url }, { it.url }) { null }
            }
            e.url.startsWith(F) -> coroutineScope {
                val fx = fenixAsync(e)
                val v = idOf(e.url, F)?.let { catalogo.ficha(false, it) }?.v
                if (v == null) { fx.cancel(); emptyList() } else porVersao(e, v, fx.await())
            }
            e.url.startsWith(E) -> coroutineScope {
                val fx = fenixAsync(e)
                val p = e.url.removePrefix(E).split(':')
                val f = p.getOrNull(0)?.toLongOrNull()?.let { catalogo.ficha(true, it) }
                val t = p.getOrNull(1)?.toIntOrNull()
                val n = p.getOrNull(2)?.toIntOrNull()
                val ep = f?.let { Catalogo.episodios(it).firstOrNull { x -> x.temporada == t && x.numero == n } }
                if (ep == null) { fx.cancel(); emptyList() } else porVersao(e, ep.versoes, fx.await())
            }
            else -> listOf(e)
        }
    }

    /** Quantas fontes o canal tem (para mostrar na tela, sem baixar nada). */
    fun sourceCount(e: Entry): Int =
        if (e.url.startsWith(C)) idOf(e.url, C)?.let { dados?.canalPorId?.get(it) }?.f?.size ?: 0 else 0

    // ---------- Busca ----------

    private class Hit(val key: String, val item: Any)
    @Volatile private var searchIndex: List<Hit>? = null

    private fun index(d: Dados): List<Hit> = searchIndex ?: buildList {
        d.canais.forEach { add(Hit(Normalize.search(it.n), canalEntry(d, it))) }
        d.todosFilmes.forEach { add(Hit(Normalize.search(it.t), filmeEntry(d, it))) }
        d.todasSeries.forEach { add(Hit(Normalize.search(it.t), serieShow(d, it))) }
    }.also { searchIndex = it }

    suspend fun search(q: String, quick: Boolean = false): Pair<List<Entry>, List<Show>> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList<Entry>() to emptyList()
        val k = Normalize.search(q.trim())
        if (k.isEmpty()) return@withContext emptyList<Entry>() to emptyList()
        val idx = index(d)
        val starts = idx.filter { it.key.startsWith(k) || it.key.contains(" $k") }
        val hits = if (quick) starts else starts + idx.filter { k in it.key && !(it.key.startsWith(k) || it.key.contains(" $k")) }
        hits.mapNotNull { it.item as? Entry }.take(300) to hits.mapNotNull { it.item as? Show }.take(150)
    }

    /** Busca rápida só entre canais ao vivo (para o campo de filtro dentro da tela Ao vivo do Beta). */
    suspend fun searchLive(q: String): List<Entry> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        val k = Normalize.search(q.trim())
        if (k.isEmpty()) return@withContext emptyList()
        val comeca = ArrayList<Entry>()
        val contem = ArrayList<Entry>()
        for (c in d.canais) {
            val n = Normalize.search(c.n)
            if (n.startsWith(k) || n.contains(" $k")) comeca += canalEntry(d, c)
            else if (k in n) contem += canalEntry(d, c)
        }
        (comeca + contem).take(150)
    }

    fun recentSearches(): List<String> = LocalStore.recentSearches()
    fun addRecentSearch(q: String) = LocalStore.addRecentSearch(q)
    fun removeRecentSearch(q: String) = LocalStore.removeRecentSearch(q)
    fun clearRecentSearches() = LocalStore.clearRecentSearches()

    // ---------- Minha lista ----------

    fun toggleFavorite(url: String): Boolean = LocalStore.toggleFavorite(url).also { Nuvem.favorito(serieDaUrl(url), it) }

    /** Na TV a Minha lista guarda o episódio da série; aqui a série conta como na lista se algum episódio dela estiver. */
    fun isShowFavorite(s: Show, favs: Set<String> = favorites.value): Boolean {
        val p = E + s.key + ":"
        return favs.any { it.startsWith(p) }
    }

    /** Liga/desliga a série na Minha lista (guarda o episódio [target], como a TV). */
    fun toggleShowFavorite(s: Show, target: String?): Boolean {
        val p = E + s.key + ":"
        val now = favorites.value
        val ligado = if (now.any { it.startsWith(p) }) { LocalStore.setFavorites(now.filterNot { it.startsWith(p) }.toSet()); false }
        else { LocalStore.setFavorites(now + (target ?: "$p" + "1:1")); true }
        Nuvem.favorito(E + s.key, ligado)
        return ligado
    }

    /** Minha lista para mostrar: canais e filmes como [Entry], séries como [Show] (uma vez cada). */
    suspend fun favoriteItems(): List<Any> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        val seen = HashSet<Long>()
        favorites.value.toList().mapNotNull { url ->
            if (url.startsWith(E)) {
                val sid = idOf(url, E) ?: return@mapNotNull null
                if (!seen.add(sid)) null else d.seriePorId[sid]?.let { (s, c) -> serieShow(d, s, c) }
            } else entryOf(d, url)
        }.sortedBy { if (it is Entry) it.type.ordinal else ContentType.SERIES.ordinal }
    }

    /** Filmes e séries já marcados como vistos (usado na aba "Já Assistidos" da Minha lista do Beta). */
    suspend fun watchedItems(): List<Any> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        val w = watched.value
        if (w.isEmpty()) return@withContext emptyList()
        val out = ArrayList<Any>()
        val seriesVistas = HashSet<Long>()
        // séries com algum episódio visto nos recentes ou favoritos
        for (e in LocalStore.recentVod()) {
            if (e.url.startsWith(E) && e.url.hashCode().toString() in w) {
                val sid = idOf(e.url, E) ?: continue
                if (seriesVistas.add(sid)) d.seriePorId[sid]?.let { (s, c) -> out += serieShow(d, s, c) }
            }
        }
        for (url in favorites.value) {
            if (url.startsWith(E) && url.hashCode().toString() in w) {
                val sid = idOf(url, E) ?: continue
                if (seriesVistas.add(sid)) d.seriePorId[sid]?.let { (s, c) -> out += serieShow(d, s, c) }
            }
        }
        // filmes marcados como vistos no catálogo
        for (f in d.todosFilmes) {
            if ((F + f.id).hashCode().toString() in w) out += filmeEntry(d, f)
        }
        out
    }

    @Volatile private var favCache: Pair<Set<String>, List<Entry>>? = null

    suspend fun favoriteEntries(): List<Entry> = withContext(Dispatchers.Default) {
        val favs = favorites.value
        favCache?.let { (k, v) -> if (k == favs) return@withContext v }
        val d = dados ?: return@withContext emptyList()
        favs.mapNotNull { entryOf(d, it) }.sortedBy { it.type }.also { favCache = favs to it }
    }

    // ---------- Onde parou ----------

    fun getResume(url: String): Long = LocalStore.getResume(url)
    fun getDuration(url: String): Long = LocalStore.duration(url)

    // ---------- App Beta (telas no visual do W4LLE, com dados do TMDB) ----------

    /** Cliente do TMDB do app Beta (chave do segredo TMDB_KEY, que entra no build). */
    val tmdb: TmdbCore by lazy { TmdbCore(BuildConfig.TMDB_KEY) }

    /** Título do nosso catálogo pelo código do TMDB: [Entry] do filme ou [Show] da série; null se não temos. */
    fun porTmdb(tmdb: Long, serie: Boolean): Any? {
        val d = dados ?: return null
        return if (serie) tmdbSerie[tmdb]?.let { d.seriePorId[it] }?.let { (s, c) -> serieShow(d, s, c) }
        else tmdbFilme[tmdb]?.let { d.filmePorId[it] }?.let { (f, c) -> filmeEntry(d, f, c) }
    }

    /** Código do TMDB de um título nosso ([Entry] de filme ou [Show]), para a tela de Detalhes buscar elenco, trailer etc. */
    fun tmdbDe(item: Any): Long? = when (item) {
        is Entry -> if (item.url.startsWith(F)) idOf(item.url, F)?.let { filmeTmdb[it] } else null
        is Show -> item.key.toLongOrNull()?.let { serieTmdb[it] }
        else -> null
    }

    /** Player do Beta: tipo e id no TMDB do que está tocando (episódio usa o id da série), para a logo e o nome do episódio. */
    fun tmdbDoPlayer(e: Entry): Pair<String, Long>? = when {
        e.url.startsWith(F) -> idOf(e.url, F)?.let { filmeTmdb[it] }?.let { "movie" to it }
        e.url.startsWith(E) -> idOf(e.url, E)?.let { serieTmdb[it] }?.let { "tv" to it }
        else -> null
    }

    fun naLista(item: Any, favs: Set<String> = favorites.value): Boolean = when (item) {
        is Entry -> item.url in favs
        is Show -> isShowFavorite(item, favs)
        else -> false
    }

    /** Põe/tira da Minha lista (filme ou série). Devolve se ficou na lista. */
    fun alternarLista(item: Any): Boolean = when (item) {
        is Entry -> toggleFavorite(item.url)
        is Show -> toggleShowFavorite(item, null)
        else -> false
    }

    /** Filme que não está no catálogo: fontes do Fenix (a versão preferida primeiro), prontas para o player. */
    fun fenixFilme(tmdb: Long, titulo: String, capa: String?): List<Entry> {
        val querLeg = LocalStore.preferredVersion == LEG
        return FenixAddon.filme(tmdb).sortedBy { if (it.legendado == querLeg) 0 else 1 }.map { f ->
            doFenix[f.url] = tmdb
            val v = if (f.legendado) LEG else DUB
            Entry(
                name = titulo, url = f.url, logo = capa, type = ContentType.MOVIE, version = v,
                quality = listOfNotNull(f.qualidade, "Fenix", versionName(v)).joinToString(" · "),
            )
        }
    }

    // ---------- Fontes da web ----------

    /** Títulos fora do catálogo já vistos nesta abertura do app, pela chave: a conta precisa do nome e da capa deles. */
    private val web = ConcurrentHashMap<String, Entry>()

    private fun webDe(url: String): Entry? =
        if (!FontesWeb.ehWeb(url)) null else web[url] ?: LocalStore.recentVod().firstOrNull { it.url == url }

    /** Título que não está no catálogo, como os outros: serve para tocar por [FontesWeb], guardar o minuto e virar card. */
    fun webEntry(t: FontesWeb.Titulo, titulo: String, capa: String?): Entry = Entry(
        name = if (t.serie) "$titulo · T${t.temporada} E${t.episodio}" else titulo,
        url = t.chave,
        logo = capa ?: webDe(t.chave)?.logo,
        type = if (t.serie) ContentType.SERIES else ContentType.MOVIE,
        seriesName = titulo.takeIf { t.serie },
        season = t.temporada,
        episode = t.episodio,
    ).also { web[it.url] = it }

    /** Filmes que tocam direto do Fenix (link -> TMDB): o player precisa saber qual é para oferecer as fontes da web. */
    private val doFenix = ConcurrentHashMap<String, Long>()

    /** Título do catálogo sem código do TMDB: qual é ele nas fontes da web, achado pelo nome ou escolhido pela pessoa. */
    class EscolhaWeb(val tmdb: Long, val rotulo: String)

    private fun chaveEscolha(e: Entry) = SourceHealthCore.chaveDe(e.url)?.let { "web_de:$it" }

    fun escolhaWeb(e: Entry): EscolhaWeb? = chaveEscolha(e)?.let { LocalStore.lerTexto(it) }?.let { s ->
        s.substringBefore('|').toLongOrNull()?.let { EscolhaWeb(it, s.substringAfter('|')) }
    }

    fun guardarEscolhaWeb(e: Entry, escolha: EscolhaWeb) { chaveEscolha(e)?.let { LocalStore.gravarTexto(it, "${escolha.tmdb}|${escolha.rotulo}") } }

    private fun tituloWeb(e: Entry): FontesWeb.Titulo? {
        val tmdb = tmdbDoPlayer(e)?.second ?: escolhaWeb(e)?.tmdb ?: return null
        if (e.url.startsWith(F)) return FontesWeb.Titulo(tmdb)
        val p = e.url.split(':')
        return FontesWeb.Titulo(tmdb, p.getOrNull(3)?.toIntOrNull() ?: return null, p.getOrNull(4)?.toIntOrNull() ?: return null)
    }

    /** O que abrir nas fontes da web quando nenhuma do app toca [e]: o título e onde fica guardado o minuto. */
    fun naWeb(e: Entry): Pair<FontesWeb.Titulo, Entry>? =
        doFenix[e.url]?.let { FontesWeb.Titulo(it) }?.let { it to webEntry(it, e.name, e.logo) } ?: tituloWeb(e)?.let { it to e }

    // ---------- Última fonte da web ----------

    /** A mesma chave do W4LLE TV: com a conta, o site e o celular abrem o título na mesma fonte. */
    private fun chaveWeb(t: FontesWeb.Titulo) = "web:${if (t.serie) "tv" else "movie"}:${t.tmdb}"
    /** Título do catálogo que aqui foi visto pela web. Não vai para a conta: a TV não abre essas fontes. */
    private fun chaveParouWeb(e: Entry) = SourceHealthCore.chaveDe(e.url)?.let { "aqui:$it" }

    fun fonteWebDe(t: FontesWeb.Titulo): String? = SourceHealth.ultima(chaveWeb(t))?.valor?.takeIf { id -> FontesWeb.todas.any { it.id == id } }

    fun lembrarFonteWeb(t: FontesWeb.Titulo, e: Entry?, fonte: FontesWeb.Fonte) {
        SourceHealth.lembrar(chaveWeb(t), fonte.id)
        e?.let { chaveParouWeb(it) }?.let { SourceHealth.lembrar(it, fonte.id) }
    }

    /** A pessoa parou este título do catálogo numa fonte da web, e não numa do app: continua por lá. */
    fun parouNaWeb(e: Entry): Pair<FontesWeb.Titulo, FontesWeb.Fonte>? {
        val web = chaveParouWeb(e)?.let { SourceHealth.ultima(it) } ?: return null
        val direta = SourceHealth.ultima(SourceHealthCore.chaveDe(e.url) ?: return null)
        if (direta != null && direta.em > web.em) return null
        val t = tituloWeb(e) ?: return null
        return t to FontesWeb.porId(web.valor)
    }

    /** O último episódio aberto de uma série fora do catálogo. */
    fun ultimoWeb(tmdb: Long): Entry? {
        val serie = FontesWeb.Titulo(tmdb, 0, 0).chave.removeSuffix("0:0")
        return LocalStore.recentVod().firstOrNull { it.url.startsWith(serie) }
    }

    fun saveResume(url: String, position: Long, duration: Long) {
        val jaVisto = LocalStore.isWatched(url)
        val comecado = LocalStore.comecado(url)
        LocalStore.saveResume(url, position, duration)
        val parou = LocalStore.getResume(url) > 0
        if (!jaVisto && LocalStore.isWatched(url)) Nuvem.visto(url, true) // chegou perto do fim: conta como visto
        when {
            parou -> Nuvem.onde(url, position, duration)
            comecado -> Nuvem.terminou(url, duration)
        }
    }
    val watched: StateFlow<Set<String>> get() = LocalStore.watched
    fun isWatched(url: String) = LocalStore.isWatched(url)
    fun markWatched(url: String) {
        LocalStore.markWatched(url)
        Nuvem.visto(url, true)
        // marcou como visto no meio: sai do "Continuar assistindo", aqui e na conta
        if (LocalStore.comecado(url)) { Nuvem.terminou(url, LocalStore.duration(url)); LocalStore.clearResume(url) }
    }
    fun unmarkWatched(url: String) { LocalStore.unmarkWatched(url); Nuvem.visto(url, false) }
    fun clearResume(url: String) = LocalStore.clearResume(url)
    fun duration(url: String): Long = LocalStore.duration(url)
    fun progress(url: String): Float? = LocalStore.progress(url)

    // ---------- Recentes ----------

    fun addRecent(e: Entry) = LocalStore.addRecent(e)
    fun recentLive(): List<Entry> = LocalStore.recentLive()

    /** Filmes/episódios começados e não terminados. */
    /** Um card por série (o episódio mais recente), do último assistido para o mais antigo, como no site. */
    fun continueWatching(): List<Entry> = LocalStore.recentVod().filter { LocalStore.comecado(it.url) }
        .sortedByDescending { LocalStore.ondeComHora(it.url)?.third ?: 0L }.distinctBy { tituloDe(it.url) }

    /** "v2:e:45:1:3" -> "v2:e:45"; filme fica igual. */
    private fun tituloDe(url: String) = url.split(':').take(3).joinToString(":")

    /** O "x" do card: tira o filme ou a série inteira do "Continuar assistindo", aqui e na conta (como no site). */
    fun removerDoContinuar(e: Entry) {
        val titulo = tituloDe(e.url)
        Nuvem.removerProgresso(e.url)
        LocalStore.removerDoContinuar(LocalStore.recentVod().map { it.url }.filter { tituloDe(it) == titulo })
    }

    /** Imagem deitada (backdrop) do título, para o card do "Continuar assistindo"; sem ela, a capa. */
    fun imagemDeitada(e: Entry): String? {
        val d = dados ?: return e.logo
        return when {
            e.url.startsWith(F) -> idOf(e.url, F)?.let { d.filmePorId[it]?.first }?.b
            e.url.startsWith(E) -> idOf(e.url, E)?.let { d.seriePorId[it]?.first }?.b
            else -> null
        }.let { fundoUrl(it) }?.replace("/w1280/", "/w780/") ?: e.logo
    }

    /** Série de um episódio (para abrir a tela da série a partir de "Continuar assistindo"). */
    fun showOf(e: Entry): Show? {
        val d = dados ?: return null
        if (!e.url.startsWith(E)) return null
        return d.seriePorId[idOf(e.url, E) ?: return null]?.let { (s, c) -> serieShow(d, s, c) }
    }

    /** Filme a partir da chave (v2:f:id). */
    fun movieOf(url: String): Entry? = dados?.let { entryOf(it, url) }?.takeIf { it.type == ContentType.MOVIE }

    /** Último canal assistido + a categoria dele (para trocar de canal com ▲▼). */
    suspend fun lastChannelQueue(): Pair<List<Entry>, Int>? {
        val url = lastChannelUrl ?: return null
        val d = dados ?: return null
        val c = idOf(url, C)?.let { d.canalPorId[it] } ?: return null
        val list = entries(ContentType.LIVE, d.nomeCat[c.c])
        val i = list.indexOfFirst { it.url == url }
        return if (i < 0) null else list to i
    }

    // ---------- Configurações ----------

    const val DUB = LocalStore.DUB
    const val LEG = LocalStore.LEG

    var preferredVersion: String
        get() = LocalStore.preferredVersion
        set(v) { LocalStore.preferredVersion = v }

    fun versionFor(e: Entry): String = SourceHealth.versaoEscolhida(SourceHealthCore.chaveDe(e.url)) ?: LocalStore.versionFor(e)
    fun setVersionFor(e: Entry, v: String) {
        LocalStore.setVersionFor(e, v)
        SourceHealthCore.chaveDe(e.url)?.let { SourceHealth.lembrarVersao(it, v) }
    }

    /** Versão de uma fonte (o catálogo diz). null = não diz. */
    fun versionOf(e: Entry): String? = e.version

    fun versionOrDub(e: Entry): String = versionOf(e) ?: DUB

    fun versionName(v: String) = if (v == LEG) "Legendado" else "Dublado"

    var resizeMode: Int
        get() = LocalStore.resizeMode
        set(v) { LocalStore.resizeMode = v }

    var autoUpdate: Boolean
        get() = LocalStore.autoUpdate
        set(v) { LocalStore.autoUpdate = v }

    var lastChannelUrl: String?
        get() = LocalStore.lastChannelUrl
        set(v) { LocalStore.lastChannelUrl = v }

    /** Nome da categoria de canais com esse id (tela Ao vivo). */
    fun liveGroupOf(e: Entry): String = e.group
}
