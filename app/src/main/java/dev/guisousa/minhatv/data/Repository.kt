package dev.guisousa.minhatv.data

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
import dev.guisousa.minhatv.core.TmdbCore
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import android.content.Context
import android.content.SharedPreferences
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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Tudo o que as telas e o player precisam. Os dados vêm prontos do servidor ([Catalogo]): canais com as
 * fontes em ordem, filmes e séries já juntos, capas, sinopses e guia. Aqui só fica o que é da TV:
 * Minha lista, onde parou, versão preferida e recentes.
 */
object Repository {

    const val DEFAULT_UA = Catalogo.UA
    private const val MIN_RESUME_MS = 5_000L
    private const val SYNC_EVERY_MS = 10 * 60_000L

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var catalogo: Catalogo
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val syncLock = Mutex()
    @Volatile private var lastSync = 0L

    /** true enquanto um vídeo toca (a atualização em segundo plano espera). */
    @Volatile var playbackActive = false

    private val _library = MutableStateFlow(Library.EMPTY)
    val library: StateFlow<Library> = _library
    private val _epg = MutableStateFlow(EpgData.EMPTY)
    val epg: StateFlow<EpgData> = _epg
    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites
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
        /** Nome da lista pronta do ao vivo ("Principais"), se o catálogo tiver uma. */
        val principais: String?,
    )

    @Volatile private var dados: Dados? = null
    private var libVersion = 0L

    /** "Filmes · Ação" -> "Ação" (a aba já diz que é filme). "24h · Novelas" fica como está. */
    private fun nomeCurto(nome: String) =
        if (nome.startsWith("Filmes · ") || nome.startsWith("Séries · ")) nome.substringAfter(" · ") else nome

    private fun carregar(): Boolean {
        val cats = catalogo.categorias() ?: return false
        // libera caches auxiliares antes de montar o novo catálogo (evita pico de RAM em TV Box 1,5 GB)
        searchIndex = null
        favCache = null
        catalogo.clearFichaCache()
        val canais = catalogo.canais().orEmpty()
        // ao vivo: "Principais" (lista pronta de ids) primeiro; os canais dela continuam na categoria normal também
        val catsCanais = ordemAoVivo(cats.canais)
        val canalPorId = canais.associateBy { it.id }
        val canaisPorCat = canais.groupBy { it.c }.toMutableMap()
        catsCanais.forEach { c -> c.ids?.let { canaisPorCat[c.id] = canaisPorIds(it, canalPorId) } }
        val nomeCat = HashMap<String, String>()
        (cats.canais + cats.filmes + cats.series).forEach { nomeCat[it.id] = nomeCurto(it.nome) }
        // o mesmo filme aparece em várias categorias (em média 2): guarda um objeto só por id
        val umFilme = HashMap<Long, CardFilme>()
        val filmesPorCat = LinkedHashMap<String, List<CardFilme>>()
        cats.filmes.forEach { c -> filmesPorCat[c.id] = catalogo.filmes(c.id).orEmpty().map { umFilme.getOrPut(it.id) { it } } }
        val umaSerie = HashMap<Long, CardSerie>()
        val seriesPorCat = LinkedHashMap<String, List<CardSerie>>()
        cats.series.forEach { c -> seriesPorCat[c.id] = catalogo.series(c.id).orEmpty().map { umaSerie.getOrPut(it.id) { it } } }
        // categoria principal de cada título: a que o servidor manda ("c") ou a primeira de gênero/serviço
        // (nunca Lançamentos, Em Alta, Legendados, 4K ou Diversos, a não ser que não sobre outra)
        val filmePorId = principais(cats.filmes, filmesPorCat, nomeCat, { it.id }, { it.c })
        val seriePorId = principais(cats.series, seriesPorCat, nomeCat, { it.id }, { it.c })
        val vistosF = HashSet<Long>()
        val todosFilmes = filmesPorCat.values.flatten().filter { vistosF.add(it.id) }
        val vistosS = HashSet<Long>()
        val todasSeries = seriesPorCat.values.flatten().filter { vistosS.add(it.id) }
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
            catLive = cats.canais.associate { nomeCurto(it.nome) to it.id },
            catFilme = cats.filmes.associate { nomeCurto(it.nome) to it.id },
            catSerie = cats.series.associate { nomeCurto(it.nome) to it.id },
            todosFilmes = todosFilmes,
            todasSeries = todasSeries,
            esporte = Eventos.canaisDeEsporte(cats.canais, canais),
            transmissoes = catalogo.transmissoes().orEmpty(),
            principais = catsCanais.firstOrNull { it.ids != null && canaisPorCat[it.id].orEmpty().isNotEmpty() }?.let { nomeCurto(it.nome) },
        )
        dados = d
        carregarTmdb()
        runCatching { migrarApelidos() }.onFailure { android.util.Log.w("MinhaTV", "apelidos: não migrou", it) }
        searchIndex = null
        favCache = null
        catalogo.clearFichaCache()
        _epg.value = EpgData(catalogo.guia())
        _library.value = Library(
            ++libVersion,
            catsCanais.map { GroupInfo(nomeCurto(it.nome), d.canaisPorCat[it.id]?.size ?: 0) }.filter { it.count > 0 },
            cats.filmes.map { GroupInfo(nomeCurto(it.nome), filmesPorCat[it.id]?.size ?: 0) }.filter { it.count > 0 },
            cats.series.map { GroupInfo(nomeCurto(it.nome), seriesPorCat[it.id]?.size ?: 0) }.filter { it.count > 0 },
            liveTotal = catsCanais.filter { it.ids == null }.sumOf { d.canaisPorCat[it.id]?.size ?: 0 },
        )
        android.util.Log.i("MinhaTV", "catálogo ${catalogo.manifesto.versao}: ${canais.size} canais, ${todosFilmes.size} filmes, ${todasSeries.size} séries")
        return true
    }

    /** Título -> (cartão, id da categoria principal). Ver [CategoriaPrincipal.escolher]. */
    private fun <T> principais(
        cats: List<Cat>, porCat: Map<String, List<T>>, nomeCat: Map<String, String>,
        id: (T) -> Long, sugerida: (T) -> String?,
    ): HashMap<Long, Pair<T, String>> {
        val doTitulo = HashMap<Long, Pair<T, ArrayList<String>>>()
        cats.forEach { c -> porCat[c.id]?.forEach { t -> doTitulo.getOrPut(id(t)) { t to ArrayList<String>(2) }.second.add(c.id) } }
        val validas = cats.mapTo(HashSet()) { it.id }
        val primeira = cats.firstOrNull()?.id
        val out = HashMap<Long, Pair<T, String>>(doTitulo.size * 2)
        for ((k, v) in doTitulo) {
            val (t, lista) = v
            val c = CategoriaPrincipal.escolher(sugerida(t), lista, primeira) { cid -> if (cid in validas) nomeCat[cid] else null } ?: continue
            out[k] = t to c
        }
        return out
    }

    // ---------- Conta (sincronização) ----------

    @Volatile private var tmdbFilme: Map<Long, Long> = emptyMap() // TMDB -> filme
    @Volatile private var tmdbSerie: Map<Long, Long> = emptyMap()
    @Volatile private var filmeTmdb: Map<Long, Long> = emptyMap() // filme -> TMDB
    @Volatile private var serieTmdb: Map<Long, Long> = emptyMap()

    /** Código do TMDB <-> nosso id (tmdb.json), para a sincronização com a conta. */
    private fun carregarTmdb() {
        catalogo.tmdbIds()?.let { t ->
            tmdbFilme = t.f.entries.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
            tmdbSerie = t.s.entries.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
            filmeTmdb = tmdbFilme.entries.associate { (k, v) -> v to k }
            serieTmdb = tmdbSerie.entries.associate { (k, v) -> v to k }
        }
    }

    /** O que a [Nuvem] lê e grava no aparelho (sem mandar de volta para a nuvem). */
    private val localNuvem = object : Nuvem.Local {
        override fun pronto() = dados != null && filmeTmdb.isNotEmpty()
        override fun tmdbDoFilme(id: Long) = filmeTmdb[id]
        override fun tmdbDaSerie(id: Long) = serieTmdb[id]
        override fun filmeDoTmdb(tmdb: Long) = tmdbFilme[tmdb]
        override fun serieDoTmdb(tmdb: Long) = tmdbSerie[tmdb]
        override fun foraDoCatalogo(titulo: FontesWeb.Titulo, nome: String?, capa: String?): String? {
            val n = nome?.takeIf { it.isNotBlank() } ?: webDe(titulo.chave)?.let { it.seriesName ?: it.name } ?: return null
            return webEntry(titulo, n, TmdbCore.img(capa, "w342")).url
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
        override fun onde(url: String): Triple<Long, Long, Long>? {
            val h = url.hashCode()
            val pos = prefs.getLong("resume_$h", 0)
            if (pos <= 0) return null
            return Triple(pos, prefs.getLong("dur_$h", 0), prefs.getLong("resume_t_$h", 0))
        }
        override fun aplicarOnde(url: String, posicaoMs: Long, duracaoMs: Long, emMs: Long) {
            val h = url.hashCode()
            prefs.edit().putLong("resume_$h", posicaoMs).putLong("dur_$h", duracaoMs).putLong("resume_t_$h", emMs).apply()
        }
        override fun removerOnde(url: String) {
            val h = url.hashCode()
            synchronized(recentLock) {
                val fica = readRecent("v2_recent_vod").filterNot { it.url == url }
                prefs.edit().remove("resume_$h").remove("dur_$h").remove("resume_t_$h")
                    .putString("v2_recent_vod", json.encodeToString(ListSerializer(Entry.serializer()), fica)).apply()
            }
        }
        override fun visto(url: String) = isWatched(url)
        override fun favoritos(): Set<String> = _favorites.value
        override fun aplicarFavorito(url: String, ligado: Boolean) {
            val now = _favorites.value.toMutableSet()
            if (ligado) now += url else now -= url
            if (now == _favorites.value) return
            _favorites.value = now
            prefs.edit().putStringSet(FAV_KEY, now).apply()
            favCache = null
        }
        override fun aplicarVisto(url: String) {
            val h = url.hashCode().toString()
            if (h in _watched.value) return
            _watched.value = _watched.value + h
            prefs.edit().putStringSet("watched", _watched.value).remove("resume_${url.hashCode()}").apply()
        }
        override fun recentesVod(): List<String> = readRecent("v2_recent_vod").map { it.url }
        override fun aplicarRecentes(urls: List<String>) {
            val d = dados ?: return
            urls.asReversed().forEach { u -> (webDe(u) ?: entryOf(d, u))?.let { addRecent(it) } }
        }
        override fun ler(chave: String): String? = prefs.getString(chave, null)
        override fun gravar(chave: String, valor: String?) { prefs.edit().apply { if (valor == null) remove(chave) else putString(chave, valor) }.apply() }
    }

    @Synchronized
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("minhatv", Context.MODE_PRIVATE)
        SourceHealth.init(app)
        catalogo = Catalogo(File(app.filesDir, "v2"), Catalogo.defaultHttp(), base = dev.guisousa.minhatv.BuildConfig.CATALOG_URL)
        // Minha lista guarda a série, não um episódio: converte os favoritos antigos ("v2:e:id:T:E" -> "v2:e:id")
        val favsSalvos = prefs.getStringSet(FAV_KEY, emptySet())!!.toSet()
        val favsSerie = FavRefs.converter(favsSalvos)
        if (favsSerie != favsSalvos) prefs.edit().putStringSet(FAV_KEY, favsSerie).apply()
        _favorites.value = favsSerie
        cleanupOld()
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

    /** Arquivos das versões antigas (listas, banco, guia): não são mais usados. */
    private fun cleanupOld() = scope.launch {
        runCatching {
            if (prefs.getBoolean("v2_cleaned", false)) return@runCatching
            app.deleteDatabase("minhatv.db")
            app.filesDir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.endsWith(".json") || f.name.startsWith("epg") || f.name.startsWith("parts_"))) f.delete()
            }
            prefs.edit().remove("favorites").remove("recent_live").remove("recent_vod").putBoolean("v2_cleaned", true).apply()
        }
    }

    private suspend fun sync(force: Boolean = false) = syncLock.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - lastSync < SYNC_EVERY_MS) return@withLock
        try {
            val mudou = catalogo.sync()
            lastSync = now
            if (mudou || dados == null) carregar() else if (catalogo.tmdbMudou) carregarTmdb()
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

    // a categoria mostrada é sempre a principal do título (e não a da fileira em que ele apareceu)
    private fun filmeEntry(d: Dados, f: CardFilme, cat: String? = null) = Entry(
        name = f.t, url = F + f.id, group = d.nomeCat[d.filmePorId[f.id]?.second ?: cat] ?: "", logo = f.p,
        type = ContentType.MOVIE, added = f.ad, year = f.a,
    )

    private fun serieShow(d: Dados, s: CardSerie, cat: String? = null) = Show(
        key = s.id.toString(), name = s.t, group = d.nomeCat[d.seriePorId[s.id]?.second ?: cat] ?: "", logo = s.p, episodeCount = s.ne,
        year = s.a,
    )

    /** Série inteira na Minha lista: um Entry de série sem temporada/episódio (url = [showRef]). */
    private fun serieEntry(d: Dados, s: CardSerie, cat: String) = Entry(
        name = s.t, url = E + s.id, group = d.nomeCat[cat] ?: "", logo = s.p,
        type = ContentType.SERIES, seriesName = s.t, year = s.a,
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
        FavRefs.ehSerie(url) -> url.removePrefix(E).toLongOrNull()?.let { d.seriePorId[it] }?.let { (s, c) -> serieEntry(d, s, c) }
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
        val f = catalogo.ficha(true, id) ?: return@withContext Episodes(emptyList(), catalogo.fichaErro ?: "não consegui baixar a ficha (sem internet?)")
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

    private const val SEARCH_KEY = "recent_searches"
    fun recentSearches(): List<String> = prefs.getString(SEARCH_KEY, "")!!.split('\n').filter { it.isNotBlank() }
    fun addRecentSearch(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        val list = (listOf(t) + recentSearches().filterNot { it.equals(t, ignoreCase = true) }).take(8)
        prefs.edit().putString(SEARCH_KEY, list.joinToString("\n")).apply()
    }
    // A Busca nova tem um "Limpar" nas recentes, como no celular.
    fun clearRecentSearches() { prefs.edit().remove(SEARCH_KEY).apply() }

    // ---------- Minha lista ----------

    private const val FAV_KEY = "v2_favorites"

    /** Liga/desliga na Minha lista. Episódio conta como a série inteira ([FavRefs.normalizar]). */
    fun toggleFavorite(url0: String): Boolean {
        val url = FavRefs.normalizar(url0)
        val now = _favorites.value.toMutableSet()
        val added = if (url in now) { now.remove(url); false } else { now.add(url); true }
        _favorites.value = now
        prefs.edit().putStringSet(FAV_KEY, now).apply()
        Nuvem.favorito(url, added)
        return added
    }

    /** Está na Minha lista? (episódio: olha a série) */
    fun isFavorite(url: String): Boolean = FavRefs.normalizar(url) in _favorites.value

    /** É a série inteira guardada na Minha lista (abrir os detalhes, não tocar)? */
    fun isShowRef(e: Entry): Boolean = FavRefs.ehSerie(e.url)

    /** Série de uma referência "v2:e:<id>" (para abrir os detalhes a partir da Minha lista). */
    // ---------- TMDB (telas no visual W4LLE) ----------

    /** Catálogo do TMDB: as telas mostram tudo de lá; o que tocar vem do nosso catálogo ou do Fenix. */
    val tmdb: dev.guisousa.minhatv.core.TmdbCore by lazy { dev.guisousa.minhatv.core.TmdbCore(dev.guisousa.minhatv.BuildConfig.TMDB_KEY) }

    /** Título do TMDB que temos no catálogo: [Entry] de filme ou [Show]; null se não temos. */
    fun porTmdb(tmdb: Long, serie: Boolean): Any? {
        val d = dados ?: return null
        return if (serie) tmdbSerie[tmdb]?.let { d.seriePorId[it] }?.let { (s, c) -> serieShow(d, s, c) }
        else tmdbFilme[tmdb]?.let { d.filmePorId[it] }?.let { (f, c) -> filmeEntry(d, f, c) }
    }

    /** Código do TMDB de um título nosso ([Entry] de filme/episódio ou [Show]), para os Detalhes buscarem elenco, trailer etc. */
    fun tmdbDe(item: Any): Long? = when (item) {
        is Entry -> when {
            item.url.startsWith(F) -> idOf(item.url, F)?.let { filmeTmdb[it] }
            item.url.startsWith(E) -> idOf(item.url, E)?.let { serieTmdb[it] }
            else -> null
        }
        is Show -> item.key.toLongOrNull()?.let { serieTmdb[it] }
        else -> null
    }

    /** Filme fora do catálogo: procura fontes no Fenix (cobre quase tudo). Vazio = não achou. */
    fun fenixFilme(tmdb: Long, titulo: String, capa: String?): List<Entry> {
        val querLeg = preferredVersion == LEG
        return FenixAddon.filme(tmdb).sortedBy { if (it.legendado == querLeg) 0 else 1 }.map { f ->
            val v = if (f.legendado) LEG else DUB
            Entry(
                name = titulo, url = f.url, group = "Fenix", logo = capa, type = ContentType.MOVIE, version = v,
                quality = listOfNotNull(f.qualidade, "Fenix", versionName(v)).joinToString(" · "),
            )
        }
    }

    fun showOf(ref: String): Show? {
        val d = dados ?: return null
        val id = idOf(ref, E) ?: return null
        return d.seriePorId[id]?.let { (s, c) -> serieShow(d, s, c) }
    }

    @Volatile private var favCache: Pair<Set<String>, List<Entry>>? = null

    suspend fun favoriteEntries(): List<Entry> = withContext(Dispatchers.Default) {
        val favs = _favorites.value
        favCache?.let { (k, v) -> if (k == favs) return@withContext v }
        val d = dados ?: return@withContext emptyList()
        favs.mapNotNull { entryOf(d, it) }.sortedBy { it.type }.also { favCache = favs to it }
    }

    /**
     * Aba "Já Assistidos" da Minha lista (igual ao celular): séries com algum episódio visto (dos recentes e da lista)
     * e os filmes do catálogo marcados como vistos. Devolve [Show] para séries e [Entry] para filmes.
     */
    suspend fun watchedItems(): List<Any> = withContext(Dispatchers.Default) {
        val d = dados ?: return@withContext emptyList()
        val w = _watched.value
        if (w.isEmpty()) return@withContext emptyList()
        val out = ArrayList<Any>()
        val seriesVistas = HashSet<Long>()
        val urls = readRecent("v2_recent_vod").map { it.url } + _favorites.value
        for (url in urls) {
            if (url.startsWith(E) && url.hashCode().toString() in w) {
                val sid = idOf(url, E) ?: continue
                if (seriesVistas.add(sid)) d.seriePorId[sid]?.let { (s, c) -> out += serieShow(d, s, c) }
            }
        }
        for (f in d.todosFilmes) if ((F + f.id).hashCode().toString() in w) out += filmeEntry(d, f)
        out
    }

    // ---------- Onde parou ----------

    fun getResume(url: String): Long = prefs.getLong("resume_" + url.hashCode(), 0).let { if (it > MIN_RESUME_MS) it else 0 }

    /** Está no "Continuar assistindo", mesmo sem saber o minuto (começado no site, numa fonte que não diz onde está). */
    private fun comecado(url: String): Boolean = prefs.getLong("resume_" + url.hashCode(), 0) > 0

    /** Guarda a posição; faltando menos de 2 min para o fim, conta como visto. */
    fun saveResume(url: String, position: Long, duration: Long) {
        val key = "resume_" + url.hashCode()
        val nearEnd = duration > 0 && position >= duration - 120_000
        if (nearEnd && position > 60_000) markWatched(url)
        if (position > MIN_RESUME_MS && !nearEnd) {
            prefs.edit().putLong(key, position).putLong("dur_" + url.hashCode(), duration).putLong("resume_t_" + url.hashCode(), System.currentTimeMillis()).apply()
            Nuvem.onde(url, position, duration)
        } else if (nearEnd && position > 60_000) {
            if (prefs.contains(key)) Nuvem.terminou(url, duration)
            prefs.edit().remove(key).remove("dur_" + url.hashCode()).apply()
        }
    }

    private val _watched by lazy { MutableStateFlow(prefs.getStringSet("watched", emptySet())!!.toSet()) }
    /** Hashes dos itens já vistos até o fim. */
    val watched: StateFlow<Set<String>> get() = _watched
    fun isWatched(url: String) = url.hashCode().toString() in _watched.value
    fun markWatched(url: String) {
        val h = url.hashCode().toString()
        if (h in _watched.value) return
        _watched.value = _watched.value + h
        prefs.edit().putStringSet("watched", _watched.value).apply()
        Nuvem.visto(url, true)
    }

    /** Duração conhecida (ms). 0 = não sei. */
    fun duration(url: String): Long = prefs.getLong("dur_" + url.hashCode(), 0)

    /** Quanto já foi visto (0..1), ou null se não começou. */
    fun progress(url: String): Float? {
        val pos = getResume(url)
        val dur = prefs.getLong("dur_" + url.hashCode(), 0)
        return if (pos <= 0 || dur <= 0) null else pos.toFloat() / dur
    }

    // ---------- Ids trocados pelo servidor ----------

    /**
     * Quando o servidor junta cópias do mesmo título (TMDB), um id some e passa a valer outro (apelidos.json).
     * Leva Minha lista, recentes, onde parou e "visto" do id antigo para o novo. Roda uma vez por versão dos apelidos.
     */
    private fun migrarApelidos() {
        val ap = catalogo.apelidos() ?: return
        if (ap.f.isEmpty() && ap.s.isEmpty()) return
        val assinatura = (ap.f.hashCode() * 31 + ap.s.hashCode()).toString()
        if (prefs.getString("apelidos_sig", null) == assinatura) return
        fun novaUrl(url: String): String? = when {
            url.startsWith(F) -> ap.f[url.removePrefix(F)]?.let { F + it }
            url.startsWith(E) -> {
                val sid = url.removePrefix(E).substringBefore(':')
                ap.s[sid]?.let { E + it + url.removePrefix(E + sid) }
            }
            else -> null
        }
        val ed = prefs.edit()
        val vistos = _watched.value.toMutableSet()
        var trocas = 0
        fun mover(velha: String, nova: String) {
            val hv = velha.hashCode()
            val hn = nova.hashCode()
            if (prefs.contains("resume_$hv")) { ed.putLong("resume_$hn", prefs.getLong("resume_$hv", 0)).remove("resume_$hv"); trocas++ }
            if (prefs.contains("dur_$hv")) { ed.putLong("dur_$hn", prefs.getLong("dur_$hv", 0)).remove("dur_$hv") }
            if (vistos.remove(hv.toString())) { vistos += hn.toString(); trocas++ }
        }
        // Minha lista
        val favs = _favorites.value.map { u -> novaUrl(u)?.also { mover(u, it); trocas++ } ?: u }.toSet()
        // recentes
        for (key in listOf("v2_recent_vod", "v2_recent_live")) {
            val lista = readRecent(key)
            val nova = lista.map { e -> novaUrl(e.url)?.also { mover(e.url, it) }?.let { e.copy(url = it) } ?: e }.distinctBy { it.url }
            if (nova != lista) ed.putString(key, json.encodeToString(ListSerializer(Entry.serializer()), nova))
        }
        // filmes: onde parou e visto ficam na url do filme
        for ((velho, novo) in ap.f) mover(F + velho, F + novo)
        // séries: cada episódio tem a sua url ("v2:e:id:T:E"). Só olha as chaves que existem de fato
        // (onde parou / visto), em vez de tentar todas as temporadas e episódios possíveis
        if (ap.s.isNotEmpty()) {
            val comResume = prefs.all.keys.asSequence().filter { it.startsWith("resume_") }.mapNotNull { it.removePrefix("resume_").toIntOrNull() }.toHashSet()
            val vistosHash = vistos.mapNotNull { it.toIntOrNull() }.toHashSet()
            if (comResume.isNotEmpty() || vistosHash.isNotEmpty()) {
                for ((velho, novo) in ap.s) for (t in 0..30) for (e in 0..300) {
                    val h = "$E$velho:$t:$e".hashCode()
                    if (h in comResume || h in vistosHash) mover("$E$velho:$t:$e", "$E$novo:$t:$e")
                }
            }
        }
        _favorites.value = favs
        _watched.value = vistos
        ed.putStringSet(FAV_KEY, favs).putStringSet("watched", vistos).putString("apelidos_sig", assinatura).apply()
        favCache = null
        if (trocas > 0) android.util.Log.i("MinhaTV", "apelidos: $trocas itens levados para o id novo")
    }

    // ---------- Recentes ----------

    private val recentLock = Any()

    fun addRecent(e: Entry) {
        if (!e.url.startsWith("v2:")) return
        val key = if (e.type == ContentType.LIVE) "v2_recent_live" else "v2_recent_vod"
        synchronized(recentLock) {
            val list = (listOf(e) + readRecent(key).filterNot { it.url == e.url }).take(30)
            prefs.edit().putString(key, json.encodeToString(ListSerializer(Entry.serializer()), list)).apply()
        }
    }

    private fun readRecent(key: String): List<Entry> = runCatching {
        json.decodeFromString(ListSerializer(Entry.serializer()), prefs.getString(key, null) ?: return emptyList())
    }.getOrDefault(emptyList())

    fun recentLive(): List<Entry> = readRecent("v2_recent_live")

    /** Filmes/episódios começados e não terminados. */
    fun continueWatching(): List<Entry> = readRecent("v2_recent_vod").filter { comecado(it.url) }
        // um card por série, do último assistido para o mais antigo, como no site e no celular
        .sortedByDescending { prefs.getLong("resume_t_" + it.url.hashCode(), 0) }
        .distinctBy { it.url.split(':').take(3).joinToString(":") }

    // ---------- Títulos fora do catálogo (começados no site ou no celular) ----------

    /** Os já vistos nesta abertura do app, pela chave. */
    private val web = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    private fun webDe(url: String): Entry? =
        if (!FontesWeb.ehWeb(url)) null else web[url] ?: readRecent("v2_recent_vod").firstOrNull { it.url == url }

    private fun webEntry(t: FontesWeb.Titulo, titulo: String, capa: String?): Entry = Entry(
        name = if (t.serie) "$titulo · T${t.temporada} E${t.episodio}" else titulo,
        url = t.chave,
        logo = capa ?: webDe(t.chave)?.logo,
        type = if (t.serie) ContentType.SERIES else ContentType.MOVIE,
        seriesName = titulo.takeIf { t.serie },
        season = t.temporada,
        episode = t.episodio,
    ).also { web[it.url] = it }

    private val CAPA_TMDB = Regex("""image\.tmdb\.org/t/p/[^/]+(/[^/?]+)""")

    /** O título do TMDB por trás de um card fora do catálogo (abre nos Detalhes do TMDB); null = é do catálogo. */
    fun itemTmdb(e: Entry): TmdbCore.Item? = FontesWeb.tituloDe(e.url)?.let { t ->
        TmdbCore.Item(t.tmdb, if (t.serie) "tv" else "movie", e.seriesName ?: e.name, CAPA_TMDB.find(e.logo.orEmpty())?.groupValues?.get(1), null, 0.0, null, emptyList(), "")
    }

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

    /** Ao abrir o app, já começa a tocar o último canal assistido. */
    var autoplayLast: Boolean
        get() = prefs.getBoolean("autoplay_last", false)
        set(v) { prefs.edit().putBoolean("autoplay_last", v).apply() }

    const val DUB = "dub"
    const val LEG = "leg"

    /** Versão preferida em todo o app (padrão: Dublado). */
    var preferredVersion: String
        get() = prefs.getString("pref_version", DUB) ?: DUB
        set(v) { prefs.edit().putString("pref_version", v).apply() }

    private fun titleKey(e: Entry) = "ver_" + (if (e.type == ContentType.SERIES) e.seriesName ?: e.name else e.name).hashCode()

    /** Versão escolhida para este título (botão "Versão"), ou a preferida do app. */
    fun versionFor(e: Entry): String = SourceHealth.versaoEscolhida(SourceHealthCore.chaveDe(e.url)) ?: prefs.getString(titleKey(e), null) ?: preferredVersion
    fun setVersionFor(e: Entry, v: String) {
        prefs.edit().putString(titleKey(e), v).apply()
        SourceHealthCore.chaveDe(e.url)?.let { SourceHealth.lembrarVersao(it, v) }
    }

    /** Versão de uma fonte (o catálogo diz). null = não diz. */
    fun versionOf(e: Entry): String? = e.version

    fun versionOrDub(e: Entry): String = versionOf(e) ?: DUB

    fun versionName(v: String) = if (v == LEG) "Legendado" else "Dublado"

    /** Formato da tela do player (AspectRatioFrameLayout.RESIZE_MODE_*). */
    var resizeMode: Int
        get() = prefs.getInt("resize_mode", 0)
        set(v) { prefs.edit().putInt("resize_mode", v).apply() }

    var lastChannelUrl: String?
        get() = prefs.getString("last_channel", null)
        set(v) { prefs.edit().putString("last_channel", v).apply() }

    /**
     * Filmes e séries em "modo túnel": o vídeo vai direto para o chip da TV, que decide a hora de cada quadro
     * (como Netflix e YouTube na TV). Filme é 24 quadros/s e a TV 60 Hz: sem isso, em TVs que não trocam a
     * frequência (TCL e outras), os quadros saíam fora do ritmo e a imagem dava "pulinhos".
     */
    var smoothVod: Boolean
        get() = prefs.getBoolean("tunel_vod", true)
        set(v) { prefs.edit().putBoolean("tunel_vod", v).putBoolean("tunel_quebrado", false).apply() }

    /** O modo túnel não funcionou nesta TV (sem imagem ou erro de vídeo): o app desligou sozinho. */
    var tunnelBroken: Boolean
        get() = prefs.getBoolean("tunel_quebrado", false)
        set(v) { prefs.edit().putBoolean("tunel_quebrado", v).apply() }

    /** No canal ao vivo, ▲▼ trocam de canal (desligado: só mostram o que está passando). */
    var arrowsZap: Boolean
        get() = prefs.getBoolean("arrows_zap", true)
        set(v) { prefs.edit().putBoolean("arrows_zap", v).apply() }

    /** Última categoria aberta no Ao vivo ("" = Todos, null = nunca escolheu). */
    var lastLiveGroup: String?
        get() = prefs.getString("last_live_group", null)
        set(v) { prefs.edit().putString("last_live_group", v).apply() }

    /** Nome da lista "Principais" do ao vivo, se o catálogo tiver. */
    fun principaisGroup(): String? = dados?.principais
}
