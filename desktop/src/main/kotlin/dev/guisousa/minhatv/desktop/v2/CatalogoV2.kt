package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.ui.LocalNav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Abas Filmes e Séries do app de Windows no visual do W4LLE para PC (CategoryView.jsx):
 * - Capa panorâmica com um dos 5 mais em alta da semana (sorteado a cada visita), logo, nota, sinopse e botões;
 * - Chips de gênero que quebram linha e sobem um pouco sobre o fim da capa;
 * - "Destaques": Continue assistindo, Top 10 de hoje e as mesmas fileiras temáticas do site;
 * - Num gênero: título + ordem (Populares / Melhores notas / Recentes) e grade que carrega mais ao rolar.
 * A lógica (listas, ordens e filtros) é a mesma do CatalogoV2 do celular, para os dois apps mostrarem o mesmo catálogo.
 */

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

/** Fileira de "Destaques"; quando é de um gênero, guarda o id para o "Ver tudo" abrir a grade dele. */
private class FileiraCatalogo(val f: FileiraDesktop, val genero: Int? = null)

private fun fileiraGenero(serie: Boolean, id: Int): FileiraCatalogo {
    val g = generos(serie).first { it.id == id }
    val tipo = if (serie) "tv" else "movie"
    val caminho = "/discover/$tipo?with_genres=$id&sort_by=popularity.desc" + if (serie) "&without_genres=$SEM_TV" else ""
    return FileiraCatalogo(FileiraDesktop(g.nome, caminho), genero = id)
}

private fun fixa(titulo: String, caminho: String) = FileiraCatalogo(FileiraDesktop(titulo, caminho))

/** Fileiras do "Destaques", as mesmas do site e na mesma ordem. */
private fun fileiras(serie: Boolean): List<FileiraCatalogo> = if (!serie) listOf(
    fixa("Nos cinemas", "/movie/now_playing?region=BR"),
    fixa("Em alta na semana", "/trending/movie/week"),
    fileiraGenero(false, 28),
    fixa("Chegando em breve", "/movie/upcoming?region=BR"),
    fixa("Cinema nacional", "/discover/movie?with_origin_country=BR&sort_by=popularity.desc"),
    fileiraGenero(false, 878),
    fixa("Populares", "/movie/popular"),
    fileiraGenero(false, 27),
    fileiraGenero(false, 35),
    fileiraGenero(false, 16),
    fixa("Os mais bem avaliados", "/movie/top_rated"),
) else listOf(
    fixa("Em alta na semana", "/trending/tv/week"),
    fixa("No ar esta semana", "/tv/on_the_air"),
    fileiraGenero(true, 80),
    fixa("Populares", "/tv/popular"),
    fixa("Animes", "/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc"),
    fileiraGenero(true, 35),
    fixa("Séries nacionais", "/discover/tv?with_origin_country=BR&without_genres=$SEM_TV&sort_by=popularity.desc"),
    fileiraGenero(true, 10765),
    fileiraGenero(true, 18),
    fixa("Aclamadas pela crítica", "/tv/top_rated"),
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

// marcador de "a capa não carregou" (o produceState usa null pra "ainda carregando")
private val VAZIO = TmdbCore.Item(0, "", "", null, null, 0.0, null, emptyList(), "")

// grade do site no PC: repeat(auto-fill, minmax(180px, 1fr)) com 20 de espaço entre colunas e 32 entre linhas
private val CELULA_MIN = 180.dp
private val GRADE_GAP_X = 20.dp
private val GRADE_GAP_Y = 32.dp

@Composable
fun CatalogoDesktop(serie: Boolean, onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val tmdb = Repository.tmdb
    if (!tmdb.temChave) {
        onOpacidadeTopo(1f)
        AvisoDesktop(
            "Falta a chave do TMDB neste build.",
            "Rode o app com a variável de ambiente TMDB_KEY para carregar as telas no visual W4LLE.",
        )
        return
    }
    val abrir = rememberAbrirTitulo(nav)
    val userData by UserLibrary.state.collectAsState()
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

    // a lista é recriada ao trocar de aba (serie), para Filmes e Séries não dividirem a mesma rolagem
    val lista = remember(serie) { LazyListState() }
    val scope = rememberCoroutineScope()
    val escolherGenero: (Int?) -> Unit = { g ->
        if (g != genero) {
            genero = g
            if (g == null) ordem = Ordem.POPULARES
        }
        scope.launch { lista.scrollToItem(0) }
    }
    val continuar = remember(serie, userData) {
        Repository.continueWatching().filter { (it.type == ContentType.SERIES) == serie }.take(20)
    }
    val grade = genero?.let { g -> remember(serie, g, ordem) { Grade(caminhoGrade(serie, g, ordem)) } }
    grade?.let { RolagemInfinita(lista, it) }

    val d = destaque
    val falhouCapa = d != null && d.first === VAZIO
    val mostrarCapa = genero == null && !falhouCapa

    // topo flutuante: transparente sobre a capa e escurecendo ao rolar; sem capa fica sempre escuro
    val opacidade by remember(mostrarCapa) {
        derivedStateOf {
            if (!mostrarCapa || lista.firstVisibleItemIndex > 0) 1f
            else (lista.firstVisibleItemScrollOffset / 360f).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(opacidade) { onOpacidadeTopo(opacidade) }

    BoxWithConstraints(Modifier.fillMaxSize().background(W4.Bg)) {
        // h-[82vh] min-h-[560px] do site
        val alturaCapa = maxOf(maxHeight * 0.82f, 560.dp)
        val larguraUtil = maxWidth - MARGEM_ESQ - MARGEM_DIR
        val colunas = ((larguraUtil + GRADE_GAP_X) / (CELULA_MIN + GRADE_GAP_X)).toInt().coerceAtLeast(2)

        LazyColumn(state = lista, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 56.dp)) {
            item(key = "capa") {
                if (mostrarCapa) CapaDesktop(titulo, serie, d, alturaCapa, abrir)
                else Text(
                    // sem capa o título fica no topo, logo abaixo da barra flutuante (o header pt-[100px] do site)
                    titulo, color = W4.Text, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
                    modifier = Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 100.dp),
                )
            }
            item(key = "chips") {
                // com capa, os chips sobem sobre o fim do degradê (o -mt-12 do site)
                ChipsDesktop(
                    generos(serie), genero,
                    Modifier.padding(top = if (mostrarCapa) 0.dp else 24.dp)
                        .let { if (mostrarCapa) it.subir(48.dp) else it },
                    escolherGenero,
                )
            }
            val g = genero
            when {
                g != null && grade != null -> {
                    item(key = "cab") {
                        CabecalhoGeneroDesktop(generos(serie).first { it.id == g }.nome, ordem, grade.total, serie) { ordem = it }
                    }
                    linhasGrade(grade, colunas, abrir)
                }
                falhouCapa -> item {
                    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Não foi possível carregar ${if (serie) "as séries" else "os filmes"}.", color = W4.TextSecondary, fontSize = 15.sp)
                        Spacer(Modifier.height(16.dp))
                        BotaoVidro("Tentar de novo", null) { recarga++ }
                    }
                }
                else -> {
                    if (continuar.isNotEmpty()) item(key = "continuar") {
                        ContinuarDesktop(continuar, nav, "Continue assistindo")
                    }
                    item(key = "top10") {
                        FileiraTmdbDesktop(
                            FileiraDesktop(if (serie) "Top 10 séries hoje" else "Top 10 filmes hoje", "/trending/$tipo/day", top10 = true),
                            abrir, topo = if (continuar.isEmpty()) 12.dp else 36.dp,
                        )
                    }
                    fileiras(serie).forEach { fc ->
                        item(key = fc.f.caminho) {
                            FileiraTmdbDesktop(fc.f, abrir, onVerTudo = fc.genero?.let { id -> { escolherGenero(id) } })
                        }
                    }
                }
            }
        }
    }
}

/** Sobe o conteúdo e também encolhe o espaço que ele ocupa, para o que vem depois subir junto (o margin negativo do site). */
private fun Modifier.subir(quanto: Dp) = layout { medida, restricoes ->
    val p = medida.measure(restricoes)
    val d = quanto.roundToPx()
    layout(p.width, (p.height - d).coerceAtLeast(0)) { p.place(0, -d) }
}

// =====================================================================================================================
// Capa panorâmica
// =====================================================================================================================

@Composable
private fun CapaDesktop(titulo: String, serie: Boolean, d: Pair<TmdbCore.Item, Int>?, altura: Dp, abrir: (TmdbCore.Item) -> Unit) {
    val ken by rememberInfiniteTransition(label = "ken").animateFloat(
        1f, 1.07f, infiniteRepeatable(tween(20_000, easing = LinearEasing), RepeatMode.Reverse), label = "ken",
    )
    // clipToBounds: o zoom lento não pode vazar por baixo dos chips (mesmo cuidado do banner do Início)
    Box(Modifier.fillMaxWidth().height(altura).clipToBounds().background(W4.Bg)) {
        d?.first?.takeIf { it !== VAZIO }?.let { item ->
            AsyncImage(
                img(item.fundo, "original"), null,
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = ken; scaleY = ken },
            )
        }
        // degradês do SCRIM.desktop do site: topo (atrás do título da página), esquerda (atrás do texto) e base
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.55f), 0.24f to Color.Transparent)))
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to W4.Bg.copy(alpha = 0.85f),
                    0.26f to W4.Bg.copy(alpha = 0.55f),
                    0.45f to W4.Bg.copy(alpha = 0.2f),
                    0.62f to Color.Transparent,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.52f to Color.Transparent,
                    0.78f to W4.Bg.copy(alpha = 0.35f),
                    0.94f to W4.Bg.copy(alpha = 0.85f),
                    1f to W4.Bg,
                ),
            ),
        )

        Text(
            titulo, color = W4.Text, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 18f)),
            modifier = Modifier.padding(start = MARGEM_ESQ, top = 100.dp),
        )

        Box(
            Modifier.align(Alignment.BottomStart)
                .padding(start = MARGEM_ESQ, bottom = altura * 0.16f)
                .widthIn(max = 600.dp),
        ) {
            if (d == null) EsqueletoCapaDesktop()
            else CapaConteudo(d.first, "EM ALTA · #${d.second} ${if (serie) "ENTRE AS SÉRIES" else "ENTRE OS FILMES"} DA SEMANA", abrir)
        }
    }
}

@Composable
private fun CapaConteudo(it: TmdbCore.Item, sobretitulo: String, abrir: (TmdbCore.Item) -> Unit) {
    val userData by UserLibrary.state.collectAsState()
    val logo by produceState<String?>(null, it.id) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.logo(it.tipo, it.id) }.getOrNull() }
    }
    val nosso = remember(it.id, it.tipo) { Repository.porTmdb(it.id, it.serie) }
    val naLista = nosso != null && Repository.naLista(nosso, userData.minhaLista)
    var avisoLista by remember(it.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(avisoLista) { if (avisoLista != null) { delay(2200); avisoLista = null } }

    Column(horizontalAlignment = Alignment.Start) {
        Text(sobretitulo, color = W4.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(14.dp))
        if (logo != null) {
            AsyncImage(
                model = img(logo, "w500"),
                contentDescription = it.titulo,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier.heightIn(max = 130.dp).widthIn(max = 460.dp),
            )
        } else {
            Text(
                it.titulo, color = W4.Text, fontSize = 52.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-1.4).sp, lineHeight = 56.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 22f)),
            )
        }
        Spacer(Modifier.height(16.dp))
        // nota · ano · até 2 gêneros, numa linha só (como no site)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val partes = buildList {
                it.ano?.let { a -> add(a) }
                addAll(it.generos.mapNotNull { g -> TmdbCore.GENEROS[g] }.take(2))
            }
            if (it.nota > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LucideIcon(Lucide.Star, W4.Text, size = 13.dp, preenchido = true)
                    Spacer(Modifier.width(5.dp))
                    Text("%.1f".format(it.nota), color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            partes.forEachIndexed { i, p ->
                if (i > 0 || it.nota > 0) Text("·", color = W4.TextMuted, fontSize = 14.sp)
                Text(p, color = W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (it.sinopse.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(
                it.sinopse, color = W4.TextSecondary, fontSize = 15.sp, lineHeight = 23.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 560.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (lancado(it.data)) BotaoPrimario("Assistir", Lucide.Play, Modifier.widthIn(min = 160.dp)) { abrir(it) }
            else EmBreve(Modifier.widthIn(min = 160.dp))
            BotaoVidro("Detalhes", Lucide.Info, Modifier.height(48.dp)) { abrir(it) }
            BotaoIconeVidro(
                if (naLista) Lucide.Check else Lucide.Plus,
                if (naLista) "Remover da Minha lista" else "Adicionar à Minha lista",
                size = 48.dp,
            ) {
                if (nosso == null) avisoLista = "Título fora do catálogo"
                else {
                    val agora = Repository.alternarLista(nosso)
                    avisoLista = if (agora) "Salvo na Minha lista" else "Removido da Minha lista"
                }
            }
            avisoLista?.let { msg -> Text(msg, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun EsqueletoCapaDesktop() {
    Column {
        Box(Modifier.width(260.dp).height(12.dp).clip(W4.Pill).background(W4.Surface))
        Spacer(Modifier.height(16.dp))
        Box(Modifier.width(340.dp).height(96.dp).clip(W4.RadiusMd).background(W4.Surface))
        Spacer(Modifier.height(16.dp))
        Box(Modifier.width(220.dp).height(12.dp).clip(W4.Pill).background(W4.Surface))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.width(480.dp).height(54.dp).clip(W4.RadiusMd).background(W4.Surface))
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(160.dp).height(48.dp).clip(W4.Pill).background(W4.Surface))
            Box(Modifier.width(120.dp).height(48.dp).clip(W4.Pill).background(W4.Surface))
        }
    }
}

// =====================================================================================================================
// Chips, cabeçalho do gênero e grade
// =====================================================================================================================

/** Chips de gênero (.chip / .chip-active do site): no PC quebram linha em vez de rolar de lado. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipsDesktop(lista: List<Genero>, ativo: Int?, modifier: Modifier, onSelect: (Int?) -> Unit) {
    FlowRow(
        modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChipDesktop("Destaques", ativo == null, Lucide.Sparkles) { onSelect(null) }
        lista.forEach { g -> ChipDesktop(g.nome, ativo == g.id) { onSelect(g.id) } }
    }
}

@Composable
private fun ChipDesktop(texto: String, ativo: Boolean, icone: List<String>? = null, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val cor = if (ativo) W4.OnAction else if (sob) W4.Text else W4.TextSecondary
    Row(
        Modifier.clip(W4.Pill)
            .background(if (ativo) W4.Action else Color.White.copy(alpha = if (sob) 0.12f else 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let { LucideIcon(it, cor, size = 14.dp); Spacer(Modifier.width(6.dp)) }
        Text(texto, color = cor, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Nome do gênero e quantidade à esquerda; à direita, a barra de ordem (SegmentedTabs do site, 380 de largura). */
@Composable
private fun CabecalhoGeneroDesktop(nome: String, ordem: Ordem, total: Int?, serie: Boolean, onOrdem: (Ordem) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 36.dp, bottom = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(nome, color = W4.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
            Spacer(Modifier.height(4.dp))
            Text(
                total?.let { "${NumberFormat.getInstance(Locale("pt", "BR")).format(it)} ${if (serie) "séries" else "filmes"}" }.orEmpty(),
                color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.height(18.dp),
            )
        }
        Row(Modifier.width(380.dp).clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(4.dp)) {
            Ordem.entries.forEach { o ->
                val ativa = o == ordem
                val hover = remember { MutableInteractionSource() }
                val sob by hover.collectIsHoveredAsState()
                Box(
                    Modifier.weight(1f).clip(W4.Pill).background(if (ativa) W4.Action else Color.Transparent)
                        .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null) { onOrdem(o) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        o.rotulo, color = if (ativa) W4.OnAction else if (sob) W4.Text else W4.TextSecondary,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/** Pede a próxima página quando o fim da grade chega perto (o IntersectionObserver com folga do site). */
@Composable
private fun RolagemInfinita(lista: LazyListState, grade: Grade) {
    LaunchedEffect(grade) {
        snapshotFlow {
            val info = lista.layoutInfo
            val perto = (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 3
            Triple(perto, grade.itens.size, grade.falhou)
        }.collect { (perto, _, falhou) -> if (perto && !falhou) grade.carregar() }
    }
}

private fun LazyListScope.linhasGrade(grade: Grade, colunas: Int, abrir: (TmdbCore.Item) -> Unit) {
    if (grade.pagina > 0 && grade.itens.isEmpty() && !grade.carregando) {
        item {
            Text(
                "Nenhum título encontrado aqui. Tente outra ordem.", color = W4.TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp, horizontal = MARGEM_ESQ),
            )
        }
        return
    }
    val linhas = grade.itens.chunked(colunas)
    items(linhas.size, key = { i -> "l$colunas-" + linhas[i].first().id + "-" + i }) { i ->
        LinhaGrade(colunas) { col ->
            linhas[i].getOrNull(col)?.let { CelulaGrade(it) { abrir(it) } }
        }
    }
    if (grade.carregando) {
        // esqueletos: 2 linhas na primeira carga, 1 nas seguintes
        items(if (grade.pagina == 0) 2 else 1) {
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

/** Pôster que ocupa a largura da coluna, com o título embaixo (como a grade do site no PC). */
@Composable
private fun CelulaGrade(it: TmdbCore.Item, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val largura = maxWidth
        Column {
            PosterDesktop(it, largura = largura, onClick = onClick)
            Spacer(Modifier.height(10.dp))
            Text(
                it.titulo, color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LinhaGrade(colunas: Int, celula: @Composable (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = GRADE_GAP_Y),
        horizontalArrangement = Arrangement.spacedBy(GRADE_GAP_X),
    ) {
        repeat(colunas) { c -> Box(Modifier.weight(1f)) { celula(c) } }
    }
}
