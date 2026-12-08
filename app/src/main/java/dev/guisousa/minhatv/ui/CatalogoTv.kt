@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.guisousa.minhatv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Library
import dev.guisousa.minhatv.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Filmes e Séries da TV no visual W4LLE (igual ao celular): destaque com os títulos em alta da semana, gêneros
 * logo abaixo e as fileiras do catálogo inteiro do TMDB. Escolher um gênero troca as fileiras por uma grade
 * daquele gênero (com ordem: populares, melhores notas ou recentes) que vai carregando mais ao descer.
 */

private val GENEROS_FILME = listOf(
    28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia", 80 to "Crime", 99 to "Documentário",
    18 to "Drama", 10751 to "Família", 14 to "Fantasia", 878 to "Ficção científica", 10752 to "Guerra",
    10749 to "Romance", 53 to "Suspense", 27 to "Terror",
)
private val GENEROS_SERIE = listOf(
    10759 to "Ação e aventura", 16 to "Animação", 35 to "Comédia", 80 to "Crime", 99 to "Documentário",
    18 to "Drama", 10751 to "Família", 10762 to "Infantil", 9648 to "Mistério", 10766 to "Novela",
    10764 to "Reality", 10765 to "Sci-fi e fantasia", 10768 to "Guerra e política",
)

/** Telejornal e talk show: entulham as listas de séries (o celular e o site também tiram). */
private const val SEM_TV = "10763,10767"

private fun fileirasFilmes(): List<FileiraTmdb> {
    fun g(id: Int, t: String) = FileiraTmdb(t, "/discover/movie?with_genres=$id&sort_by=popularity.desc")
    return listOf(
        FileiraTmdb("Nos cinemas", "/movie/now_playing?region=BR"),
        FileiraTmdb("Em alta na semana", "/trending/movie/week"),
        g(28, "Ação"),
        FileiraTmdb("Chegando em breve", "/movie/upcoming?region=BR"),
        FileiraTmdb("Cinema nacional", "/discover/movie?with_origin_country=BR&sort_by=popularity.desc"),
        g(878, "Ficção científica"),
        FileiraTmdb("Populares", "/movie/popular"),
        g(27, "Terror"), g(35, "Comédia"), g(16, "Animação"),
        FileiraTmdb("Os mais bem avaliados", "/movie/top_rated"),
    )
}

private fun fileirasSeries(): List<FileiraTmdb> {
    fun g(id: Int, t: String) = FileiraTmdb(t, "/discover/tv?with_genres=$id&without_genres=$SEM_TV&sort_by=popularity.desc")
    return listOf(
        FileiraTmdb("Em alta na semana", "/trending/tv/week"),
        FileiraTmdb("No ar esta semana", "/tv/on_the_air"),
        g(80, "Crime"),
        FileiraTmdb("Populares", "/tv/popular"),
        FileiraTmdb("Animes", "/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc"),
        g(35, "Comédia"),
        FileiraTmdb("Séries nacionais", "/discover/tv?with_origin_country=BR&without_genres=$SEM_TV&sort_by=popularity.desc"),
        g(10765, "Sci-fi e fantasia"), g(18, "Drama"),
        FileiraTmdb("Aclamadas pela crítica", "/tv/top_rated"),
    )
}

private enum class Ordem(val rotulo: String) { POPULARES("Populares"), NOTAS("Melhores notas"), NOVOS("Recentes") }

/** Endereço da grade de um gênero, na ordem escolhida (as mesmas regras do celular e do site). */
private fun caminhoGrade(serie: Boolean, genero: Int, ordem: Ordem): String {
    val tipo = if (serie) "tv" else "movie"
    val base = "/discover/$tipo?include_adult=false&with_genres=$genero" + if (serie) "&without_genres=$SEM_TV" else ""
    val campo = if (serie) "first_air_date" else "primary_release_date"
    return base + when (ordem) {
        Ordem.POPULARES -> "&sort_by=popularity.desc"
        // sem um mínimo de votos, o topo das "melhores notas" vira títulos com 1 voto nota 10
        Ordem.NOTAS -> "&sort_by=vote_average.desc&vote_count.gte=${if (serie) 150 else 300}"
        // só o que já estreou (senão a lista abre com estreias de daqui a anos, sem capa nem nota)
        Ordem.NOVOS -> "&sort_by=$campo.desc&$campo.lte=${java.time.LocalDate.now()}&vote_count.gte=${if (serie) 10 else 20}"
    }
}

/** Grade de um gênero: carrega de página em página, sem repetir título e só com quem tem capa. */
private class GradeTv(val caminho: String) {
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

/** ▼ na aba de Filmes ou Séries já aberta: volta ao topo e entra pelo destaque (como no Início). */
internal object CatalogoFocus {
    val entrar = mutableMapOf<Boolean, () -> Boolean>()
}

private const val COLUNAS_GRADE = 7

@Composable
fun CatalogoTv(lib: Library, serie: Boolean, nav: Nav) {
    // sem a chave do TMDB (build caseiro): fica a tela antiga, só com o nosso catálogo
    if (!Repository.tmdb.temChave) { RowsScreen(lib, if (serie) ContentType.SERIES else ContentType.MOVIE, nav); return }

    val tipo = if (serie) "tv" else "movie"
    val pagina = if (serie) "Séries" else "Filmes"
    val prefixo = "cat$tipo"
    val generos = if (serie) GENEROS_SERIE else GENEROS_FILME
    val fileiras = remember(serie) { if (serie) fileirasSeries() else fileirasFilmes() }
    val top10 = remember(serie) { FileiraTmdb(if (serie) "Top 10 séries hoje" else "Top 10 filmes hoje", "/trending/$tipo/day", top10 = true) }

    var genero by rememberSaveable(serie) { mutableStateOf<Int?>(null) }
    var ordem by rememberSaveable(serie) { mutableStateOf(Ordem.POPULARES) }
    var recarga by remember { mutableIntStateOf(0) }

    val destaques by produceState<List<TmdbCore.Item>?>(null, serie) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.lista("/trending/$tipo/week") }.getOrDefault(emptyList()) }
            .filter { it.fundo != null && it.poster != null && it.sinopse.isNotBlank() }.take(5)
    }
    val tipoNosso = if (serie) ContentType.SERIES else ContentType.MOVIE
    val cont = remember(lib.version, serie) { Repository.continueWatching().filter { it.type == tipoNosso } }

    val grade = remember(genero, ordem, recarga) { genero?.let { GradeTv(caminhoGrade(serie, it, ordem)) } }
    LaunchedEffect(grade) { grade?.carregar() }

    val assistir = remember { FocusRequester() }
    val primeiroChip = remember { FocusRequester() }
    var temFoco by remember { mutableStateOf(false) }
    val rolagem = rememberLazyListState()
    val escopo = rememberCoroutineScope()

    DisposableEffect(serie, destaques, genero) {
        CatalogoFocus.entrar[serie] = {
            escopo.launch {
                rolagem.scrollToItem(0)
                repeat(6) {
                    if (temFoco) return@launch
                    runCatching { if (genero == null && !destaques.isNullOrEmpty()) assistir.requestFocus() else primeiroChip.requestFocus() }
                    delay(60)
                }
            }
            true
        }
        onDispose { CatalogoFocus.entrar.remove(serie) }
    }

    // grade: ao chegar perto do fim, carrega a próxima página
    LaunchedEffect(grade) {
        val g = grade ?: return@LaunchedEffect
        snapshotFlow { rolagem.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) to it.totalItemsCount } }
            .collect { (ultimo, total) -> if (ultimo >= total - 3 && !g.falhou) g.carregar() }
    }

    // mesma rolagem do Início: a fileira em foco para logo abaixo do menu (a rolagem automática do foco fica desligada)
    val ancora = with(LocalDensity.current) { ANCORA_FILEIRA.roundToPx() }
    val Ancorada: @Composable (Int, @Composable () -> Unit) -> Unit = { indice, conteudo ->
        Column(Modifier.onFocusChanged { f -> if (f.hasFocus) escopo.launch { rolagem.animateScrollToItem(indice, -ancora) } }) { conteudo() }
    }
    val noTopo: Modifier = Modifier.onFocusChanged {
        if (it.hasFocus && (rolagem.firstVisibleItemIndex != 0 || rolagem.firstVisibleItemScrollOffset != 0)) escopo.launch { rolagem.animateScrollToItem(0) }
    }

    // largura das capas da grade: 7 por linha ocupando a tela entre as margens. A largura vem do espaço que a tela
    // tem de fato (a da configuração do Android não bate com a escala que o app usa e a grade ficava estreita)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val espaco = 16.dp
    val larguraCapa = (maxWidth - MARGEM_TV * 2 - espaco * (COLUNAS_GRADE - 1)) / COLUNAS_GRADE

    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides SemRolagemAutomatica) {
        LazyColumn(
            Modifier.fillMaxSize().background(W4.Bg).onFocusChanged { temFoco = it.hasFocus },
            state = rolagem,
            contentPadding = PaddingValues(bottom = 56.dp),
        ) {
            // 0: destaque (em "Destaques") ou o nome da página (com um gênero escolhido)
            item("topo") {
                Box(noTopo) {
                    val l = destaques
                    when {
                        genero != null -> Text(
                            pagina, color = W4.Text,
                            style = TextStyle(fontFamily = W4.Inter, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
                            modifier = Modifier.padding(start = MARGEM_TV, top = 96.dp, bottom = 4.dp),
                        )
                        l == null -> Box(Modifier.fillMaxWidth().height(HERO_ALTURA).background(W4.Surface))
                        l.isEmpty() -> Spacer(Modifier.height(96.dp))
                        else -> HeroTv(
                            l, nav, assistir, prefixo = "$prefixo:hero",
                            rotulo = { "#${it + 1} ENTRE ${if (serie) "AS SÉRIES" else "OS FILMES"} DA SEMANA" },
                        )
                    }
                }
            }
            // 1: gêneros ("Destaques" volta para as fileiras)
            item("generos") {
                Box(noTopo) {
                    ChipsGeneroTv(generos, genero, primeiroChip, prefixo) { genero = it; ordem = Ordem.POPULARES }
                }
            }
            val g = grade
            if (g == null) {
                var i = 2
                if (cont.isNotEmpty()) { val n = i++; item("continuar") { Ancorada(n) { ContinuarTv(cont, "$prefixo:cont") } } }
                run { val n = i++; item(top10.caminho) { Ancorada(n) { FileiraTmdbTv(top10, nav) } } }
                fileiras.forEach { f -> val n = i++; item(f.caminho) { Ancorada(n) { FileiraTmdbTv(f, nav) } } }
            } else {
                // 2: nome do gênero, ordem e quantos títulos há
                item("cabecalho") {
                    Box(noTopo) {
                        CabecalhoGradeTv(generos.firstOrNull { it.first == genero }?.second ?: pagina, ordem, g.total, serie, prefixo) { ordem = it }
                    }
                }
                val linhas = g.itens.chunked(COLUNAS_GRADE)
                linhas.forEachIndexed { li, linha ->
                    item("linha:$li") {
                        Ancorada(3 + li) {
                            Row(
                                Modifier.padding(horizontal = MARGEM_TV, vertical = 8.dp)
                                    // ◀ ▶ nas pontas da linha não pulam para a linha de cima/baixo
                                    .focusProperties { exit = { d -> if (d == FocusDirection.Left || d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                                horizontalArrangement = Arrangement.spacedBy(espaco),
                            ) {
                                linha.forEach { t ->
                                    PosterTmdbTv(t, largura = larguraCapa, chave = "$prefixo:grade:${t.tipo}${t.id}") { abrirTitulo(nav, t) }
                                }
                            }
                        }
                    }
                }
                when {
                    g.falhou -> item("erro") {
                        AvisoGradeTv("Não foi possível carregar ${if (serie) "as séries" else "os filmes"}.") {
                            BotaoVidroTv("Tentar de novo", Lucide.RotateCw, focusKey = "$prefixo:tentar") { escopo.launch { g.carregar() } }
                        }
                    }
                    g.carregando && g.itens.isEmpty() -> item("carregando") {
                        // capas cinzas no lugar enquanto a primeira página chega
                        Row(Modifier.padding(horizontal = MARGEM_TV, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                            repeat(COLUNAS_GRADE) { Box(Modifier.width(larguraCapa).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) }
                        }
                    }
                    !g.carregando && g.itens.isEmpty() -> item("vazio") {
                        AvisoGradeTv("Nenhum título encontrado aqui. Tente outra ordem.") {}
                    }
                }
            }
        }
    }
    }
}

/** Pílulas dos gêneros. A escolhida fica branca; em foco também. */
@Composable
private fun ChipsGeneroTv(generos: List<Pair<Int, String>>, atual: Int?, primeiro: FocusRequester, prefixo: String, escolher: (Int?) -> Unit) {
    val opcoes = listOf<Pair<Int?, String>>(null to "Destaques") + generos
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalScrollSpec) {
        LazyRow(
            Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Left || d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
            contentPadding = PaddingValues(horizontal = MARGEM_TV, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(opcoes.size, key = { opcoes[it].first ?: -1 }) { i ->
                val (id, nome) = opcoes[i]
                val sel = id == atual
                FocusBox(
                    onClick = { escolher(id) },
                    modifier = Modifier.height(38.dp)
                        .then(if (i == 0) Modifier.focusRequester(primeiro) else Modifier)
                        .then(if (sel) Modifier else Modifier.border(1.dp, W4.BorderStrong, W4.Pill)),
                    shape = W4.Pill, background = if (sel) W4.Action else W4.Glass, focusScale = 1.06f,
                    focusKey = "$prefixo:genero:${id ?: 0}",
                ) { f ->
                    val cor = if (sel || f) W4.OnAction else W4.Text
                    Row(Modifier.align(Alignment.Center).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (id == null) {
                            LucideIcon(Lucide.Sparkles, cor, size = 15.dp)
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(nome, color = cor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Nome do gênero, a ordem (pílulas) e "N filmes"/"N séries". */
@Composable
private fun CabecalhoGradeTv(nome: String, ordem: Ordem, total: Int?, serie: Boolean, prefixo: String, mudar: (Ordem) -> Unit) {
    Column(Modifier.padding(start = MARGEM_TV, end = MARGEM_TV, top = 6.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(nome, color = W4.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, modifier = Modifier.weight(1f))
            Row(
                Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Left || d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Ordem.entries.forEach { o ->
                    val sel = o == ordem
                    FocusBox(
                        onClick = { mudar(o) },
                        modifier = Modifier.height(34.dp).then(if (sel) Modifier else Modifier.border(1.dp, W4.Border, W4.Pill)),
                        shape = W4.Pill, background = if (sel) Color12 else androidx.compose.ui.graphics.Color.Transparent,
                        focusScale = 1.06f, focusKey = "$prefixo:ordem:${o.name}",
                    ) { f ->
                        Text(
                            o.rotulo, color = if (f) W4.OnAction else if (sel) W4.Text else W4.TextSecondary,
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
                        )
                    }
                }
            }
        }
        if (total != null) {
            val n = java.text.NumberFormat.getIntegerInstance(java.util.Locale("pt", "BR")).format(total)
            Text("$n ${if (serie) "séries" else "filmes"}", color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

private val Color12 = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f)

@Composable
private fun AvisoGradeTv(texto: String, acao: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = MARGEM_TV, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(texto, color = W4.TextSecondary, fontSize = 15.sp)
        Spacer(Modifier.height(16.dp))
        acao()
    }
}
