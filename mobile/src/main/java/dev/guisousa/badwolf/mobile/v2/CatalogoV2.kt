package dev.guisousa.badwolf.mobile.v2

import androidx.compose.runtime.collectAsState
import dev.guisousa.badwolf.mobile.data.LocalStore
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.ui.Nav
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Filmes / Séries no visual do W4LLE (CategoryView.jsx): capa com um dos 5 mais em alta da semana, chips de gênero,
// "Destaques" com fileiras temáticas e, num gênero, grade de 3 colunas com ordenação e rolagem infinita.

private class Genero(val id: Int, val nome: String)

private val GENEROS_FILME = listOf(
    Genero(28, "Ação"), Genero(12, "Aventura"), Genero(16, "Animação"), Genero(35, "Comédia"), Genero(80, "Crime"),
    Genero(99, "Documentário"), Genero(18, "Drama"), Genero(10751, "Família"), Genero(14, "Fantasia"),
    Genero(878, "Ficção científica"), Genero(10752, "Guerra"), Genero(10749, "Romance"), Genero(53, "Suspense"),
    Genero(27, "Terror"),
)

private val GENEROS_SERIE = listOf(
    Genero(10759, "Ação e aventura"), Genero(16, "Animação"), Genero(35, "Comédia"), Genero(80, "Crime"),
    Genero(99, "Documentário"), Genero(18, "Drama"), Genero(10751, "Família"), Genero(10762, "Infantil"),
    Genero(9648, "Mistério"), Genero(10766, "Novela"), Genero(10764, "Reality"), Genero(10765, "Sci-fi e fantasia"),
    Genero(10768, "Guerra e política"),
)

// telejornais (10763) e talk shows (10767) poluem as listas de séries, igual ao site
private const val SEM_TV = "10763,10767"

private fun generos(serie: Boolean) = if (serie) GENEROS_SERIE else GENEROS_FILME

private fun fileiraGenero(serie: Boolean, id: Int): Fileira {
    val g = generos(serie).first { it.id == id }
    val tipo = if (serie) "tv" else "movie"
    return Fileira(g.nome, "/discover/$tipo?with_genres=$id&sort_by=popularity.desc" + if (serie) "&without_genres=$SEM_TV" else "", genero = id)
}

/** Fileiras do "Destaques", as mesmas do site e na mesma ordem. */
private fun fileiras(serie: Boolean): List<Fileira> = if (!serie) listOf(
    Fileira("Nos cinemas", "/movie/now_playing?region=BR"),
    Fileira("Em alta na semana", "/trending/movie/week"),
    fileiraGenero(false, 28),
    Fileira("Chegando em breve", "/movie/upcoming?region=BR"),
    Fileira("Cinema nacional", "/discover/movie?with_origin_country=BR&sort_by=popularity.desc"),
    fileiraGenero(false, 878),
    Fileira("Populares", "/movie/popular"),
    fileiraGenero(false, 27),
    fileiraGenero(false, 35),
    fileiraGenero(false, 16),
    Fileira("Os mais bem avaliados", "/movie/top_rated"),
) else listOf(
    Fileira("Em alta na semana", "/trending/tv/week"),
    Fileira("No ar esta semana", "/tv/on_the_air"),
    fileiraGenero(true, 80),
    Fileira("Populares", "/tv/popular"),
    Fileira("Animes", "/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc"),
    fileiraGenero(true, 35),
    Fileira("Séries nacionais", "/discover/tv?with_origin_country=BR&without_genres=$SEM_TV&sort_by=popularity.desc"),
    fileiraGenero(true, 10765),
    fileiraGenero(true, 18),
    Fileira("Aclamadas pela crítica", "/tv/top_rated"),
)

private enum class Ordem(val rotulo: String) { POPULARES("Populares"), NOTAS("Melhores notas"), NOVOS("Recentes") }

/** Mesmo /discover do site (discoverUrl): cada ordem tem um piso de votos pra não encher de título obscuro. */
private fun caminhoGrade(serie: Boolean, genero: Int, ordem: Ordem): String {
    val tipo = if (serie) "tv" else "movie"
    val campoData = if (serie) "first_air_date" else "primary_release_date"
    val ordemParams = when (ordem) {
        Ordem.POPULARES -> "sort_by=popularity.desc"
        Ordem.NOTAS -> "sort_by=vote_average.desc&vote_count.gte=" + if (serie) 150 else 300
        Ordem.NOVOS -> {
            // data local (não UTC), senão à noite apareciam estreias de "amanhã"
            val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            "sort_by=$campoData.desc&$campoData.lte=$hoje&vote_count.gte=" + if (serie) 10 else 20
        }
    }
    return "/discover/$tipo?include_adult=false&with_genres=$genero&$ordemParams" + if (serie) "&without_genres=$SEM_TV" else ""
}

/** Grade de um gênero: vai juntando páginas do TMDB conforme a pessoa rola. */
private class Grade(val caminho: String) {
    val itens = mutableStateListOf<TmdbCore.Item>()
    var pagina by mutableIntStateOf(0)
    var totalPaginas by mutableIntStateOf(0)
    var total by mutableStateOf<Int?>(null)
    var carregando by mutableStateOf(false)
    var falhou by mutableStateOf(false)
    val temMais get() = pagina == 0 || pagina < totalPaginas

    suspend fun carregar() {
        if (carregando || !temMais) return
        carregando = true
        falhou = false
        val p = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.pagina(caminho, pagina + 1) }.getOrNull() }
        if (p == null) {
            falhou = true
        } else {
            val vistos = itens.mapTo(HashSet()) { it.id }
            itens += p.itens.filter { it.poster != null && it.id !in vistos }
            pagina++
            totalPaginas = p.totalPaginas
            total = p.total
        }
        carregando = false
    }
}

@Composable
fun CatalogoV2(nav: Nav, serie: Boolean, onSearch: () -> Unit, onConta: () -> Unit) {
    val tmdb = Repository.tmdb
    if (!tmdb.temChave) {
        Aviso("Falta a chave do TMDB neste build.", "O app Beta precisa dela para montar as telas.")
        return
    }
    val abrir = rememberAbrirTitulo(nav)
    val tipo = if (serie) "tv" else "movie"
    val titulo = if (serie) "Séries" else "Filmes"
    var genero by rememberSaveable(serie) { mutableStateOf<Int?>(null) }
    var ordem by rememberSaveable(serie) { mutableStateOf(Ordem.POPULARES) }
    var recarga by remember { mutableIntStateOf(0) }

    // capa: sorteia um dos 5 mais em alta da semana a cada visita, como o site
    val destaque by produceState<Pair<TmdbCore.Item, Int>?>(null, serie, recarga) {
        value = null
        value = withContext(Dispatchers.IO) {
            val todos = runCatching { tmdb.lista("/trending/$tipo/week") }.getOrDefault(emptyList())
            todos.filter { it.fundo != null && it.poster != null }.take(5).randomOrNull()?.let { it to todos.indexOf(it) + 1 }
        } ?: Pair(VAZIO, 0)
    }

    val lista = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val escolherGenero: (Int?) -> Unit = { g ->
        if (g != genero) {
            genero = g
            if (g == null) ordem = Ordem.POPULARES
        }
        scope.launch { lista.scrollToItem(0) }
    }
    val opacidadeTopo by remember {
        derivedStateOf { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 400f).coerceIn(0f, 1f) }
    }
    val versao by LocalStore.recentsVersion.collectAsState()
    val continuar = remember(serie, versao) {
        Repository.continueWatching().filter { (it.type == ContentType.SERIES) == serie }.take(20)
    }
    val grade = genero?.let { g -> remember(serie, g, ordem) { Grade(caminhoGrade(serie, g, ordem)) } }
    grade?.let { RolagemInfinita(lista, it) }

    val d = destaque
    val falhouCapa = d != null && d.first === VAZIO
    val mostrarCapa = genero == null && !falhouCapa

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(state = lista, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "capa") {
                if (mostrarCapa) Capa(titulo, serie, d, abrir)
                else Text(
                    // sem capa o título fica no topo (o header pt-[88px] do site)
                    titulo, color = W4.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp,
                    modifier = Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 64.dp),
                )
            }
            item(key = "chips") {
                Chips(generos(serie), genero, Modifier.padding(top = if (mostrarCapa) 4.dp else 20.dp), escolherGenero)
            }
            val g = genero
            when {
                g != null && grade != null -> {
                    item(key = "cab") { CabecalhoGenero(generos(serie).first { it.id == g }.nome, ordem) { ordem = it } }
                    item(key = "total") {
                        Text(
                            grade.total?.let { "${NumberFormat.getInstance(Locale("pt", "BR")).format(it)} ${if (serie) "séries" else "filmes"}" }.orEmpty(),
                            color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp).height(20.dp),
                        )
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                    linhasGrade(grade, abrir)
                }
                falhouCapa -> item {
                    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Não foi possível carregar ${if (serie) "as séries" else "os filmes"}.", color = W4.TextSecondary, fontSize = 15.sp)
                        Spacer(Modifier.height(16.dp))
                        BotaoVidro("Tentar de novo", null) { recarga++ }
                    }
                }
                else -> {
                    item { Spacer(Modifier.height(4.dp)) }
                    if (continuar.isNotEmpty()) item(key = "continuar") { ContinuarAssistindo(continuar, "Continue assistindo") }
                    item(key = "top10") {
                        FileiraTmdb(Fileira(if (serie) "Top 10 séries hoje" else "Top 10 filmes hoje", "/trending/$tipo/day", top10 = true), abrir)
                    }
                    fileiras(serie).forEach { f ->
                        item(key = f.caminho) { FileiraTmdb(f, abrir, onVerTudo = f.genero?.let { id -> { escolherGenero(id) } }) }
                    }
                }
            }
        }
        Topo(if (mostrarCapa) opacidadeTopo else 1f, onSearch, onConta)
    }
}

// marcador de "a capa não carregou" (o produceState usa null pra "ainda carregando")
private val VAZIO = TmdbCore.Item(0, "", "", null, null, 0.0, null, emptyList(), "")

@Composable
private fun Capa(titulo: String, serie: Boolean, d: Pair<TmdbCore.Item, Int>?, abrir: (TmdbCore.Item) -> Unit) {
    // h-[70vh] min-h-[480px] do site no celular
    val altura = maxOf(LocalConfiguration.current.screenHeightDp * 0.70f, 480f).dp
    val ken by rememberInfiniteTransition(label = "ken").animateFloat(
        1f, 1.08f, infiniteRepeatable(tween(20_000, easing = LinearEasing), RepeatMode.Reverse), label = "ken",
    )
    Box(Modifier.fillMaxWidth().height(altura)) {
        d?.first?.let { item ->
            // mesmo cuidado do banner do Início: pôster sem o título escrito, para não repetir o nome sob a logo
            val imagem by produceState<String?>(null, item.id) {
                value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.posterSemTexto(item.tipo, item.id) }.getOrNull() } ?: item.poster
            }
            if (imagem != null) AsyncImage(
                img(imagem, "w780"), null,
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { scaleX = ken; scaleY = ken; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    },
            )
        }
        // escurece o topo (atrás do título da página) e a base (atrás do texto), como o SCRIM.mobile do site
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.6f), 0.28f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.38f to Color.Transparent, 0.68f to W4.Bg.copy(alpha = 0.5f), 1f to W4.Bg.copy(alpha = 0.88f))))

        Text(
            titulo, color = W4.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp,
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 16f)),
            modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 64.dp),
        )

        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = altura * 0.02f)) {
            if (d == null) EsqueletoCapa()
            else HeroTexto(d.first, "EM ALTA · #${d.second} ${if (serie) "ENTRE AS SÉRIES" else "ENTRE OS FILMES"} DA SEMANA", abrir)
        }
    }
}

@Composable
private fun EsqueletoCapa() {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(176.dp).height(12.dp).clip(W4.Pill).background(W4.Surface))
        Spacer(Modifier.height(12.dp))
        Box(Modifier.width(224.dp).height(64.dp).clip(W4.RadiusMd).background(W4.Surface))
        Spacer(Modifier.height(12.dp))
        Box(Modifier.width(208.dp).height(12.dp).clip(W4.Pill).background(W4.Surface))
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth(0.85f).height(44.dp).clip(W4.Pill).background(W4.Surface))
    }
}

/** Chips de gênero (.chip / .chip-active do site): rolam de lado e o ativo fica centralizado. */
@Composable
private fun Chips(lista: List<Genero>, ativo: Int?, modifier: Modifier, onSelect: (Int?) -> Unit) {
    val estado = rememberLazyListState()
    LaunchedEffect(ativo) {
        val i = if (ativo == null) 0 else lista.indexOfFirst { it.id == ativo } + 1
        val tela = estado.layoutInfo.viewportSize.width
        estado.animateScrollToItem(i, -(tela / 3))
    }
    LazyRow(state = estado, modifier = modifier, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Chip("Destaques", ativo == null, Lucide.Sparkles) { onSelect(null) } }
        items(lista, key = { it.id }) { g -> Chip(g.nome, ativo == g.id) { onSelect(g.id) } }
    }
}

@Composable
private fun Chip(texto: String, ativo: Boolean, icone: List<String>? = null, onClick: () -> Unit) {
    val cor = if (ativo) W4.OnAction else W4.TextSecondary
    Row(
        Modifier.clip(W4.Pill)
            .background(if (ativo) W4.Action else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let { LucideIcon(it, cor, size = 14.dp); Spacer(Modifier.width(6.dp)) }
        Text(texto, color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Nome do gênero e, embaixo, a barra de ordem (SegmentedTabs compacto do site: vidro com a opção ativa em branco). */
@Composable
private fun CabecalhoGenero(nome: String, ordem: Ordem, onOrdem: (Ordem) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 16.dp)) {
        Text(nome, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(4.dp)) {
            Ordem.entries.forEach { o ->
                val ativa = o == ordem
                Box(
                    Modifier.weight(1f).clip(W4.Pill).background(if (ativa) W4.Action else Color.Transparent)
                        .clickable { onOrdem(o) }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(o.rotulo, color = if (ativa) W4.OnAction else W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Pede a próxima página quando o fim da grade chega perto (o IntersectionObserver com 900px de folga do site). */
@Composable
private fun RolagemInfinita(lista: LazyListState, grade: Grade) {
    LaunchedEffect(grade) {
        snapshotFlow {
            val info = lista.layoutInfo
            val perto = (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 4
            Triple(perto, grade.itens.size, grade.falhou)
        }.collect { (perto, _, falhou) -> if (perto && !falhou) grade.carregar() }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.linhasGrade(grade: Grade, abrir: (TmdbCore.Item) -> Unit) {
    val colunas = 3
    val linhas = grade.itens.chunked(colunas)
    if (grade.pagina > 0 && grade.itens.isEmpty() && !grade.carregando) {
        item {
            Text(
                "Nenhum título encontrado aqui. Tente outra ordem.", color = W4.TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp, horizontal = 16.dp),
            )
        }
        return
    }
    items(linhas.size, key = { i -> "l" + linhas[i].first().id + "-" + i }) { i ->
        LinhaGrade(colunas) { col ->
            linhas[i].getOrNull(col)?.let { Poster(it, largura = null) { abrir(it) } }
        }
    }
    if (grade.carregando) {
        // esqueletos: 4 linhas na primeira carga, 2 nas seguintes
        items(if (grade.pagina == 0) 4 else 2) {
            LinhaGrade(colunas) { Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) }
        }
    }
    if (grade.falhou) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (grade.itens.isEmpty()) "Não foi possível carregar esta lista." else "Não deu pra carregar mais títulos.",
                    color = W4.TextMuted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                val scope = rememberCoroutineScope()
                BotaoVidro("Tentar de novo", null) { scope.launch { grade.carregar() } }
            }
        }
    }
}

/** Uma linha da grade: 3 colunas iguais, 10 de espaço entre elas e 16 entre linhas (grid-cols-3 gap-x-2.5 gap-y-4). */
@Composable
private fun LinhaGrade(colunas: Int, celula: @Composable (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(colunas) { c -> Box(Modifier.weight(1f)) { celula(c) } }
    }
}
