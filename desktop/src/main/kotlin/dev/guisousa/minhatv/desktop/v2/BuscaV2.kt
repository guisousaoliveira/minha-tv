package dev.guisousa.minhatv.desktop.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.ui.LocalNav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Busca do Windows no visual do W4LLE (SearchScreen de Views.jsx no PC), igual à do celular:
 * campo em pílula, buscas recentes removíveis uma a uma, modo explorar (Em Alta e gêneros), canais ao vivo,
 * barra de filtros em menus (como a FilterSortBar do site no PC) e grade de pôsteres.
 * A busca junta o TMDB com o nosso catálogo: assim acha também o que ainda não temos (abre os Detalhes do TMDB,
 * que procuram fonte no Fenix) — antes a busca antiga só achava o que estava na lista.
 */

private class GeneroExplorar(val nome: String, val filme: Int, val serie: Int)

// os mesmos 6 gêneros combinados do SearchScreen do site
private val GENEROS_EXPLORAR = listOf(
    GeneroExplorar("Ação/Aventura", 28, 10759),
    GeneroExplorar("Comédia", 35, 35),
    GeneroExplorar("Ficção/Fantasia", 878, 10765),
    GeneroExplorar("Terror/Suspense", 27, 9648),
    GeneroExplorar("Drama", 18, 18),
    GeneroExplorar("Animação", 16, 16),
)

private enum class TipoFiltro(val rotulo: String) { TUDO("Tipo: tudo"), FILMES("Filmes"), SERIES("Séries") }

private enum class OrdemFiltro(val rotulo: String) {
    RELEVANCIA("Ordem: relevância"), NOTA("Melhor nota"), RECENTE("Mais recente"), TITULO("Título (A-Z)"),
}

private val NOTAS_FILTRO = listOf(0 to "Nota: todas", 6 to "Nota 6+", 7 to "Nota 7+", 8 to "Nota 8+", 9 to "Nota 9+")

// grade do site no PC: repeat(auto-fill, minmax(180px, 1fr)) com 20 entre colunas
private val CELULA_MIN = 180.dp
private val GAP_X = 20.dp
private val GAP_Y = 28.dp

/** Item da grade: título vindo do TMDB ou direto do catálogo (quando o TMDB não trouxe). */
private sealed class Resultado {
    abstract val chave: String
    abstract val titulo: String
    abstract val ano: String?
    abstract val data: String?
    abstract val nota: Double
    abstract val serie: Boolean

    class Tmdb(val item: TmdbCore.Item) : Resultado() {
        override val chave = "t:${item.tipo}:${item.id}"
        override val titulo = item.titulo
        override val ano = item.ano
        override val data = item.data
        override val nota = item.nota
        override val serie = item.serie
    }

    class Catalogo(
        override val chave: String,
        override val titulo: String,
        val imagem: String?,
        override val ano: String?,
        override val serie: Boolean,
        val alvo: Any,
    ) : Resultado() {
        override val data = ano?.let { "$it-01-01" }
        override val nota = 0.0
    }
}

private class EstadoBusca(
    val carregando: Boolean = true,
    val falhou: Boolean = false,
    val titulos: List<Resultado> = emptyList(),
    val canais: List<Entry> = emptyList(),
    val pessoas: List<TmdbCore.Pessoa> = emptyList(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuscaDesktop(onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val lib by Repository.library.collectAsState()
    val user by UserLibrary.state.collectAsState()
    val abrir = rememberAbrirTitulo(nav)
    val tmdb = Repository.tmdb
    val focus = remember { FocusRequester() }

    var query by rememberSaveable { mutableStateOf("") }
    var focado by remember { mutableStateOf(false) }
    var generoIdx by rememberSaveable { mutableIntStateOf(-1) } // -1 = Em Alta
    var tipoFiltro by rememberSaveable { mutableStateOf(TipoFiltro.TUDO) }
    var ordemFiltro by rememberSaveable { mutableStateOf(OrdemFiltro.RELEVANCIA) }
    var notaMinima by rememberSaveable { mutableIntStateOf(0) }
    var anoFiltro by rememberSaveable { mutableStateOf<String?>(null) }
    var recarga by remember { mutableIntStateOf(0) }
    val lista = rememberLazyListState()

    val termo = query.trim()
    val buscando = termo.length >= 2
    val generoAtual = GENEROS_EXPLORAR.getOrNull(generoIdx)

    // a barra do topo fica opaca quando a lista sai do começo (como nas outras telas novas)
    val rolou = lista.firstVisibleItemIndex > 0 || lista.firstVisibleItemScrollOffset > 24
    LaunchedEffect(rolou) { onOpacidadeTopo(if (rolou) 1f else 0f) }

    val salvar = { t: String -> UserLibrary.adicionarBusca(t) }

    val estado by produceState(EstadoBusca(), termo, generoIdx, lib.version, recarga) {
        value = EstadoBusca(carregando = true)
        if (buscando) {
            delay(300) // espera parar de digitar
            try {
                val (cat, tm) = coroutineScope {
                    val catDef = async { Repository.search(termo) }
                    val tmDef = async(Dispatchers.IO) {
                        if (tmdb.temChave) runCatching { tmdb.buscar(termo) }.getOrNull() else null
                    }
                    catDef.await() to tmDef.await()
                }
                val doTmdb = tm?.itens.orEmpty().filter { it.poster != null }.map { Resultado.Tmdb(it) }
                val vistos = doTmdb.mapTo(HashSet()) { "${it.serie}:${it.item.id}" }
                // acrescenta o que é do catálogo e não veio no TMDB, para ninguém ficar sem achar o título
                val filmesCat = cat.movies.mapNotNull { e ->
                    val tid = Repository.tmdbDe(e)
                    if (tid != null && "false:$tid" in vistos) null
                    else Resultado.Catalogo("cf:${e.url}", e.name, e.logo, e.year?.toString(), serie = false, alvo = e)
                }
                val seriesCat = cat.shows.mapNotNull { s ->
                    val tid = Repository.tmdbDe(s)
                    if (tid != null && "true:$tid" in vistos) null
                    else Resultado.Catalogo("cs:${s.key}", s.name, s.logo, null, serie = true, alvo = s)
                }
                val todos = doTmdb + filmesCat + seriesCat
                val canais = cat.channels.take(40)
                value = EstadoBusca(
                    carregando = false,
                    falhou = tm == null && tmdb.temChave && todos.isEmpty() && canais.isEmpty(),
                    titulos = todos,
                    canais = canais,
                    pessoas = tm?.pessoas.orEmpty(),
                )
            } catch (_: Exception) {
                value = EstadoBusca(carregando = false, falhou = true)
            }
        } else if (!tmdb.temChave) {
            value = EstadoBusca(carregando = false)
        } else {
            val g = generoAtual
            val itens = withContext(Dispatchers.IO) {
                runCatching {
                    if (g == null) tmdb.lista("/trending/all/week").filter { it.poster != null }
                    else coroutineScope {
                        val f = async { tmdb.lista("/discover/movie?with_genres=${g.filme}&sort_by=popularity.desc", tipoPadrao = "movie") }
                        val s = async { tmdb.lista("/discover/tv?with_genres=${g.serie}&without_genres=10763,10767&sort_by=popularity.desc", tipoPadrao = "tv") }
                        (f.await() + s.await()).filter { it.poster != null }.sortedByDescending { it.popularidade }
                    }
                }.getOrNull()
            }
            value = if (itens == null) EstadoBusca(carregando = false, falhou = true)
            else EstadoBusca(carregando = false, titulos = itens.map { Resultado.Tmdb(it) })
        }
    }

    val anosDisponiveis = remember(estado.titulos) { estado.titulos.mapNotNull { it.ano }.distinct().sortedDescending() }
    val filtrados = remember(estado.titulos, tipoFiltro, anoFiltro, notaMinima, ordemFiltro) {
        aplicarFiltros(estado.titulos, tipoFiltro, anoFiltro, notaMinima, ordemFiltro)
    }
    val temFiltro = tipoFiltro != TipoFiltro.TUDO || anoFiltro != null || notaMinima > 0 || ordemFiltro != OrdemFiltro.RELEVANCIA
    val limparFiltros = {
        tipoFiltro = TipoFiltro.TUDO; ordemFiltro = OrdemFiltro.RELEVANCIA; notaMinima = 0; anoFiltro = null
    }
    val abrirResultado: (Resultado) -> Unit = { r ->
        if (buscando) salvar(termo)
        when (r) {
            is Resultado.Tmdb -> abrir(r.item)
            is Resultado.Catalogo -> nav.open(r.alvo)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(W4.Bg)) {
        val larguraUtil = maxWidth - MARGEM_ESQ - MARGEM_DIR
        val colunas = ((larguraUtil + GAP_X) / (CELULA_MIN + GAP_X)).toInt().coerceAtLeast(2)

        LazyColumn(state = lista, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 112.dp, bottom = 56.dp)) {
            // campo de busca em pílula (.field rounded-full py-4 do site)
            item("campo") {
                Row(
                    Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 30.dp).fillMaxWidth().height(58.dp)
                        .clip(W4.Pill)
                        .background(Color.White.copy(alpha = if (focado) 0.10f else 0.06f))
                        .border(1.dp, if (focado) W4.BorderStrong else W4.Border, W4.Pill)
                        .padding(start = 18.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LucideIcon(Lucide.Search, W4.TextSecondary, size = 22.dp)
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text("Buscar filmes, séries, canais...", color = W4.TextMuted, fontSize = 16.5.sp, maxLines = 1)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = W4.Text, fontSize = 16.5.sp, fontFamily = W4.Inter),
                            cursorBrush = SolidColor(W4.Action),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { salvar(query) }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focado = it.isFocused },
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { query = ""; runCatching { focus.requestFocus() } },
                            contentAlignment = Alignment.Center,
                        ) { LucideIcon(Lucide.X, W4.TextSecondary, size = 16.dp, descricao = "Limpar busca") }
                    }
                }
            }

            // buscas recentes: só com o campo vazio
            if (query.isBlank() && user.buscas.isNotEmpty()) {
                item("recentes") {
                    Column(Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 32.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "BUSCAS RECENTES", color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.3.sp, modifier = Modifier.weight(1f),
                            )
                            Text(
                                "Limpar", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(W4.Pill).pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { UserLibrary.limparBuscas() }.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            user.buscas.forEach { s ->
                                ChipRecente(s, onClick = { query = s; salvar(s) }, onRemover = { UserLibrary.removerBusca(s) })
                            }
                        }
                    }
                }
            }

            // modo explorar: Em Alta + gêneros combinados
            if (!buscando) {
                item("generos") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ChipBusca("Em Alta", generoIdx == -1) { generoIdx = -1 }
                        GENEROS_EXPLORAR.forEachIndexed { i, g -> ChipBusca(g.nome, generoIdx == i) { generoIdx = i } }
                    }
                }
            }

            // canais ao vivo encontrados no catálogo (o site não tem; aqui é a lista IPTV)
            if (buscando && !estado.carregando && estado.canais.isNotEmpty()) {
                item("canais") {
                    Column(Modifier.padding(bottom = 36.dp)) {
                        Row(Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Canais ao vivo", color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
                            Spacer(Modifier.width(8.dp))
                            Text("${estado.canais.size}", color = W4.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        LazyRow(
                            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(estado.canais, key = { i, e -> "c:${e.url}:$i" }) { _, e ->
                                CartaoCanal(e) { salvar(termo); nav.play(e) }
                            }
                        }
                    }
                }
            }

            // pessoas (atores/diretores) que o TMDB achou: clicar abre a tela da pessoa, como no celular
            if (buscando && !estado.carregando && estado.pessoas.isNotEmpty()) {
                item("pessoas") {
                    Column(Modifier.padding(bottom = 36.dp)) {
                        Text(
                            "Pessoas", color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
                            modifier = Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 14.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(estado.pessoas, key = { it.id }) { p ->
                                CartaoPessoaBusca(p) { salvar(termo); nav.openPessoa(p.id, p.nome, p.foto) }
                            }
                        }
                    }
                }
            }

            item("titulo") {
                Text(
                    when {
                        buscando -> "Resultados para \"$termo\""
                        generoAtual != null -> "Explorando: ${generoAtual.nome}"
                        else -> "Em Alta Nesta Semana"
                    },
                    color = W4.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 20.dp),
                )
            }

            // filtros em menus, como a FilterSortBar do site no PC (só quando há resultados)
            if (!estado.carregando && !estado.falhou && estado.titulos.isNotEmpty()) {
                item("filtros") {
                    Row(
                        Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LucideIcon(Lucide.SlidersHorizontal, W4.TextMuted, size = 16.dp)
                        MenuFiltro(tipoFiltro.rotulo, TipoFiltro.entries.map { it.rotulo }) { tipoFiltro = TipoFiltro.entries[it] }
                        MenuFiltro(anoFiltro ?: "Ano: todos", listOf("Ano: todos") + anosDisponiveis) { anoFiltro = anosDisponiveis.getOrNull(it - 1) }
                        MenuFiltro(NOTAS_FILTRO.first { it.first == notaMinima }.second, NOTAS_FILTRO.map { it.second }) { notaMinima = NOTAS_FILTRO[it].first }
                        MenuFiltro(ordemFiltro.rotulo, OrdemFiltro.entries.map { it.rotulo }) { ordemFiltro = OrdemFiltro.entries[it] }
                        if (temFiltro) {
                            Text(
                                "Limpar filtros", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(W4.Pill).pointerHoverIcon(PointerIcon.Hand).clickable { limparFiltros() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            when {
                estado.carregando -> items(2) {
                    LinhaBusca(colunas) { Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) }
                }
                estado.falhou -> item("erro") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Não foi possível buscar agora.", color = W4.TextSecondary, fontSize = 16.sp)
                        Spacer(Modifier.height(16.dp))
                        BotaoVidro("Tentar de novo", null) { recarga++ }
                    }
                }
                !buscando && !tmdb.temChave -> item("sem_chave") {
                    Text(
                        "Digite pelo menos 2 letras do filme, série ou canal.", color = W4.TextMuted, fontSize = 15.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                    )
                }
                filtrados.isNotEmpty() -> {
                    val linhas = filtrados.chunked(colunas)
                    items(linhas.size, key = { i -> "g$colunas:${linhas[i].first().chave}:$i" }) { i ->
                        LinhaBusca(colunas) { c -> linhas[i].getOrNull(c)?.let { r -> CelulaResultado(r) { abrirResultado(r) } } }
                    }
                }
                buscando && estado.canais.isNotEmpty() && estado.titulos.isEmpty() -> Unit // só canais: a fileira de cima basta
                else -> item("vazio") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (estado.titulos.isNotEmpty()) "Nenhum resultado com os filtros selecionados."
                            else "Nenhum resultado encontrado para a sua busca.",
                            color = W4.TextSecondary, fontSize = 17.sp, textAlign = TextAlign.Center,
                        )
                        if (estado.titulos.isNotEmpty() && temFiltro) {
                            Spacer(Modifier.height(16.dp))
                            BotaoVidro("Limpar filtros", null) { limparFiltros() }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
}

private fun aplicarFiltros(lista: List<Resultado>, tipo: TipoFiltro, ano: String?, notaMinima: Int, ordem: OrdemFiltro): List<Resultado> {
    var out = lista
    if (tipo == TipoFiltro.FILMES) out = out.filter { !it.serie } else if (tipo == TipoFiltro.SERIES) out = out.filter { it.serie }
    if (ano != null) out = out.filter { it.ano == ano }
    if (notaMinima > 0) out = out.filter { it.nota >= notaMinima }
    return when (ordem) {
        OrdemFiltro.RELEVANCIA -> out
        OrdemFiltro.NOTA -> out.sortedByDescending { it.nota }
        OrdemFiltro.RECENTE -> out.sortedByDescending { it.data.orEmpty() }
        OrdemFiltro.TITULO -> out.sortedBy { it.titulo.lowercase() }
    }
}

// =====================================================================================================================
// Componentes
// =====================================================================================================================

@Composable
private fun LinhaBusca(colunas: Int, celula: @Composable (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = GAP_Y),
        horizontalArrangement = Arrangement.spacedBy(GAP_X),
    ) { repeat(colunas) { c -> Box(Modifier.weight(1f)) { celula(c) } } }
}

@Composable
private fun CelulaResultado(r: Resultado, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val largura = maxWidth
        Column {
            when (r) {
                is Resultado.Tmdb -> PosterDesktop(r.item, largura = largura, onClick = onClick)
                is Resultado.Catalogo -> PosterCatalogo(r, onClick)
            }
            Spacer(Modifier.height(10.dp))
            Text(r.titulo, color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Pôster de um título só do catálogo (sem dados do TMDB): mesma moldura e hover do MediaCard. */
@Composable
private fun PosterCatalogo(r: Resultado.Catalogo, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val escala by animateFloatAsState(if (sob) 1.04f else 1f, tween(220), label = "cat_s")
    Box(
        Modifier.fillMaxWidth().aspectRatio(2f / 3f)
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, if (sob) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f), W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        if (!r.imagem.isNullOrBlank()) {
            AsyncImage(r.imagem, r.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.fillMaxSize().background(W4.SurfaceRaised).padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                LucideIcon(Lucide.Film, W4.TextMuted, size = 28.dp, traco = 1.6f)
                Spacer(Modifier.height(10.dp))
                Text(
                    r.titulo, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
internal fun ChipBusca(texto: String, ativo: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.clip(W4.Pill)
            .background(if (ativo) W4.Action else Color.White.copy(alpha = if (sob) 0.12f else 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(texto, color = if (ativo) W4.OnAction else if (sob) W4.Text else W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ChipRecente(texto: String, onClick: () -> Unit, onRemover: () -> Unit) {
    Row(
        Modifier.clip(W4.Pill).background(Color.White.copy(alpha = 0.06f)).border(1.dp, W4.Border, W4.Pill)
            .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(Lucide.History, W4.TextMuted, size = 13.dp)
            Spacer(Modifier.width(6.dp))
            Text(texto, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier.size(24.dp).clip(CircleShape).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onRemover),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.X, W4.TextMuted, size = 12.dp, descricao = "Remover $texto") }
    }
}

/** Menu de filtro em pílula (o <Select> da FilterSortBar do site). */
@Composable
internal fun MenuFiltro(rotulo: String, opcoes: List<String>, onEscolher: (Int) -> Unit) {
    var aberto by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box {
        Row(
            Modifier.clip(W4.Pill).background(Color.White.copy(alpha = if (sob || aberto) 0.10f else 0.06f))
                .border(1.dp, W4.Border, W4.Pill)
                .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = hover, indication = null) { aberto = true }
                .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(rotulo, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            LucideIcon(Lucide.ChevronDown, W4.TextMuted, size = 14.dp)
        }
        DropdownMenu(aberto, { aberto = false }, Modifier.heightIn(max = 360.dp).background(W4.SurfaceRaised)) {
            opcoes.forEachIndexed { i, o ->
                DropdownMenuItem(
                    text = { Text(o, color = if (o == rotulo) W4.Text else W4.TextSecondary, fontSize = 13.5.sp, fontWeight = if (o == rotulo) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = { aberto = false; onEscolher(i) },
                )
            }
        }
    }
}

/** Foto redonda da pessoa com nome e obra mais conhecida; no hover ganha um anel branco. */
@Composable
private fun CartaoPessoaBusca(p: TmdbCore.Pessoa, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val emCima by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(118.dp).hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(104.dp).clip(CircleShape).background(W4.SurfaceRaised)
                .border(if (emCima) 2.dp else 1.dp, if (emCima) Color.White else Color.White.copy(alpha = 0.06f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (p.foto != null) {
                AsyncImage(TmdbCore.Companion.img(p.foto, "w185"), p.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                LucideIcon(Lucide.User, W4.TextMuted, size = 32.dp, traco = 1.6f)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            p.nome, color = W4.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        if (p.papel.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                p.papel, color = W4.TextMuted, fontSize = 12.sp, lineHeight = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun CartaoCanal(e: Entry, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(176.dp).clip(W4.RadiusMd).background(if (sob) W4.SurfaceRaised else W4.Surface)
            .border(1.dp, if (sob) W4.BorderStrong else W4.Border, W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick).padding(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(72.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(10.dp))
            } else {
                LucideIcon(Lucide.Radio, W4.TextMuted, size = 24.dp)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(7.dp).clip(CircleShape).background(W4.Live))
        }
        Spacer(Modifier.height(10.dp))
        Text(e.name, color = W4.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (e.group.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(e.group, color = W4.TextMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
