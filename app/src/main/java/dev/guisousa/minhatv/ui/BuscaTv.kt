@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.guisousa.minhatv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Library
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Busca no visual W4 (igual à do celular, adaptada ao controle): teclado na tela à esquerda e, à direita,
 * as buscas recentes, as pílulas (Em Alta e gêneros para explorar, ou o tipo quando há busca), os canais ao vivo
 * e a grade de resultados. Os resultados juntam o TMDB (capas bonitas, título certo) com o nosso catálogo
 * (o que o TMDB não conhece, como filmes nacionais com nome diferente).
 */

/** ▼ na aba da Busca: o foco entra pela primeira tecla (e não cai num lugar qualquer). */
internal object BuscaFocus {
    var entrar: (() -> Boolean)? = null
}

/** Os mesmos 6 gêneros "duplos" do celular: um código para filmes e outro para séries. */
private class GeneroExplorar(val nome: String, val filme: Int, val serie: Int)

private val GENEROS_EXPLORAR = listOf(
    GeneroExplorar("Ação e Aventura", 28, 10759),
    GeneroExplorar("Comédia", 35, 35),
    GeneroExplorar("Ficção e Fantasia", 878, 10765),
    GeneroExplorar("Terror e Suspense", 27, 9648),
    GeneroExplorar("Drama", 18, 18),
    GeneroExplorar("Animação", 16, 16),
)

/** Um cartão da grade: título do TMDB ou um título só do nosso catálogo (filme ou série). */
private class CartaoBusca(val chave: String, val serie: Boolean, val tmdb: TmdbCore.Item? = null, val filme: Entry? = null, val show: Show? = null)

/** O que a tela mostra. [falhou] = sem internet/servidor fora (aparece "Tentar de novo"). */
private class ResultadoBusca(val cartoes: List<CartaoBusca>, val canais: List<Entry>, val falhou: Boolean = false)

private enum class TipoBusca(val rotulo: String) { TUDO("Tudo"), FILMES("Filmes"), SERIES("Séries"), CANAIS("Canais") }

private val KEYS_W4 = listOf("abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890")
private const val COLUNAS = 6
private val LARGURA_TECLADO = 372.dp
private val TOPO = 92.dp

@Composable
fun BuscaTv(lib: Library, nav: Nav) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var genero by rememberSaveable { mutableStateOf<String?>(null) }
    var tipo by rememberSaveable { mutableStateOf(TipoBusca.TUDO) }
    var tentativa by remember { mutableIntStateOf(0) }
    var recentes by remember { mutableStateOf(Repository.recentSearches()) }
    val q = query.trim()
    val buscando = q.length >= 2

    // a busca roda enquanto você digita (espera uma pausa curta entre as letras); sem texto, explora o TMDB
    val resultado by produceState<ResultadoBusca?>(null, q, genero, tentativa, lib.version) {
        value = null
        value = if (buscando) { delay(350); buscar(q) } else explorar(GENEROS_EXPLORAR.firstOrNull { it.nome == genero })
    }
    // nova busca: volta para "Tudo" (o tipo escolhido não faz sentido para outro texto)
    androidx.compose.runtime.LaunchedEffect(q) { tipo = TipoBusca.TUDO }
    // a lista segura a linha que estava no topo; ao voltar para "explorar", a linha das recentes entra acima dela e
    // ficaria escondida — então a lista volta ao começo sempre que muda entre buscar e explorar
    val lista = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(buscando) { lista.scrollToItem(0) }

    val salvar = { if (buscando) { Repository.addRecentSearch(q); recentes = Repository.recentSearches() } }
    val primeiraTecla = remember { FocusRequester() }
    DisposableEffect(Unit) {
        BuscaFocus.entrar = { runCatching { primeiraTecla.requestFocus() }.isSuccess }
        onDispose { BuscaFocus.entrar = null }
    }

    Row(Modifier.fillMaxSize().background(W4.Bg)) {
        TecladoW4(
            query, carregando = buscando && resultado == null, primeira = primeiraTecla,
            onQuery = { query = it },
            onSistema = { showSearchDialog(context, query) { query = it; Repository.addRecentSearch(it); recentes = Repository.recentSearches() } },
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val espaco = 14.dp
            val margemDir = MARGEM_TV
            // meio dp a menos por capa: o arredondamento para pixels fazia a última coluna passar da borda e ser cortada
            val larguraCapa = (maxWidth - 28.dp - margemDir - espaco * (COLUNAS - 1)) / COLUNAS - 1.dp
            val r = resultado
            val canais = r?.canais.orEmpty()
            val cartoes = r?.cartoes.orEmpty().filter {
                when (tipo) { TipoBusca.FILMES -> !it.serie; TipoBusca.SERIES -> it.serie; TipoBusca.CANAIS -> false; TipoBusca.TUDO -> true }
            }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalScrollSpec) {
            LazyColumn(
                // começa abaixo do menu do topo: assim a rolagem nunca esconde nada atrás dele
                Modifier.fillMaxSize().padding(top = TOPO),
                state = lista,
                contentPadding = PaddingValues(start = 28.dp, end = margemDir, bottom = 48.dp),
            ) {
                if (!buscando && recentes.isNotEmpty()) item("recentes") {
                    RecentesW4(recentes, onEscolher = { query = it }, onLimpar = { Repository.clearRecentSearches(); recentes = emptyList() })
                }
                item("pilulas") {
                    if (buscando) {
                        val tipos = TipoBusca.entries.filter { it != TipoBusca.CANAIS || canais.isNotEmpty() }
                        PilulasW4(tipos.map { it.name to it.rotulo }, tipo.name, icone = { null }) { tipo = TipoBusca.valueOf(it) }
                    } else if (Repository.tmdb.temChave) {
                        val opcoes = listOf("" to "Em Alta") + GENEROS_EXPLORAR.map { it.nome to it.nome }
                        PilulasW4(opcoes, genero ?: "", icone = { if (it.isEmpty()) Lucide.TrendingUp else null }) { genero = it.ifEmpty { null } }
                    }
                }
                if (buscando && canais.isNotEmpty() && (tipo == TipoBusca.TUDO || tipo == TipoBusca.CANAIS)) item("canais") {
                    Column(Modifier.padding(bottom = 14.dp)) {
                        TituloComContagem("Canais ao vivo", canais.size)
                        LazyRow(
                            Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                            contentPadding = PaddingValues(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(espaco),
                        ) {
                            items(canais.size, key = { canais[it].url }) { i ->
                                val e = canais[i]
                                Box(Modifier.width(larguraCapa * 1.5f)) {
                                    ChannelCard(e.name, e.logo, e.group, key = "busca:${e.url}") { salvar(); PlaybackQueue.start(context, canais, i) }
                                }
                            }
                        }
                    }
                }
                if (tipo != TipoBusca.CANAIS) item("titulo") {
                    val titulo = when {
                        buscando -> "Resultados para \"$q\""
                        genero != null -> "Explorando: $genero"
                        Repository.tmdb.temChave -> "Em Alta Nesta Semana"
                        else -> ""
                    }
                    if (titulo.isNotEmpty()) Text(
                        titulo, color = W4.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                    )
                }
                when {
                    tipo == TipoBusca.CANAIS -> {}
                    !buscando && !Repository.tmdb.temChave -> item("vazio") {
                        AvisoW4(Lucide.Search, "O que você quer assistir?", "Digite com o teclado ao lado: os resultados aparecem enquanto você digita.")
                    }
                    r == null -> items(2, key = { "esqueleto$it" }) {
                        Row(Modifier.padding(bottom = espaco), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                            repeat(COLUNAS) { Box(Modifier.width(larguraCapa).aspectRatio(2f / 3f).background(W4.Surface, W4.RadiusMd)) }
                        }
                    }
                    r.falhou -> item("erro") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            AvisoW4(Lucide.RotateCw, "Não deu para buscar agora", "Confira a internet e tente de novo.")
                            Spacer(Modifier.height(14.dp))
                            BotaoVidroTv("Tentar de novo", Lucide.RotateCw, focusKey = "busca:tentar") { tentativa++ }
                        }
                    }
                    cartoes.isEmpty() -> item("nada") {
                        if (buscando) AvisoW4(Lucide.Search, "Nada encontrado para \"$q\"", "Tente só uma parte do nome (ex.: \"vingad\" em vez do título inteiro).")
                        else AvisoW4(Lucide.Search, "Nada por aqui agora", null)
                    }
                    else -> {
                        val linhas = cartoes.chunked(COLUNAS)
                        items(linhas.size, key = { "linha:" + linhas[it].first().chave }) { li ->
                            Row(Modifier.padding(bottom = espaco), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                                linhas[li].forEach { c ->
                                    val t = c.tmdb
                                    if (t != null) {
                                        PosterTmdbTv(t, largura = larguraCapa, chave = "busca:${c.chave}") { salvar(); abrirTitulo(nav, t) }
                                    } else {
                                        PosterCatalogoW4(c, larguraCapa) {
                                            salvar()
                                            c.show?.let(nav.openShow) ?: c.filme?.let(nav.openMovie)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/** Busca de verdade: nosso catálogo e o TMDB ao mesmo tempo. */
private suspend fun buscar(q: String): ResultadoBusca = withContext(Dispatchers.IO) {
    coroutineScope {
        val nosso = async { runCatching { Repository.search(q) }.getOrNull() }
        val tmdb = async { if (Repository.tmdb.temChave) runCatching { Repository.tmdb.buscar(q) }.getOrNull() else null }
        val (entradas, shows) = nosso.await() ?: (emptyList<Entry>() to emptyList())
        val doTmdb = tmdb.await()
        // TMDB pedido e não respondeu, e o catálogo não achou nada: é falha de conexão, não "nada encontrado"
        if (doTmdb == null && Repository.tmdb.temChave && entradas.isEmpty() && shows.isEmpty()) {
            return@coroutineScope ResultadoBusca(emptyList(), emptyList(), falhou = true)
        }
        val itens = doTmdb?.itens.orEmpty().filter { it.poster != null }
        val jaTem = itens.map { it.serie to it.id }.toHashSet()
        // do catálogo, só o que o TMDB não trouxe (o mesmo filme de várias listas aparece uma vez só)
        val filmes = entradas.filter { it.type == ContentType.MOVIE }
            .distinctBy { dupKey(it.name).ifEmpty { it.url } + "|" + it.year }
            .filter { e -> Repository.tmdbDe(e)?.let { (false to it) !in jaTem } ?: true }
            .map { CartaoBusca("f:${it.url}", serie = false, filme = it) }
        val series = shows.distinctBy { dupKey(it.name).ifEmpty { it.key } }
            .filter { s -> Repository.tmdbDe(s)?.let { (true to it) !in jaTem } ?: true }
            .map { CartaoBusca("s:${it.key}", serie = true, show = it) }
        val canais = entradas.filter { it.type == ContentType.LIVE }.take(30)
        ResultadoBusca(itens.map { CartaoBusca("t:${it.tipo}:${it.id}", it.serie, tmdb = it) } + filmes + series, canais)
    }
}

/** Sem texto: o que está em alta na semana, ou um gênero (filmes e séries juntos, os mais populares primeiro). */
private suspend fun explorar(g: GeneroExplorar?): ResultadoBusca = withContext(Dispatchers.IO) {
    if (!Repository.tmdb.temChave) return@withContext ResultadoBusca(emptyList(), emptyList())
    val itens = runCatching {
        if (g == null) Repository.tmdb.lista("/trending/all/week", paginas = 2)
        else coroutineScope {
            val f = async { Repository.tmdb.lista("/discover/movie?with_genres=${g.filme}&sort_by=popularity.desc", tipoPadrao = "movie") }
            val s = async { Repository.tmdb.lista("/discover/tv?with_genres=${g.serie}&sort_by=popularity.desc", tipoPadrao = "tv") }
            (f.await() + s.await()).sortedByDescending { it.popularidade }
        }
    }.getOrNull()?.filter { it.poster != null }
    if (itens.isNullOrEmpty()) ResultadoBusca(emptyList(), emptyList(), falhou = true)
    else ResultadoBusca(itens.map { CartaoBusca("t:${it.tipo}:${it.id}", it.serie, tmdb = it) }, emptyList())
}

/** Teclado na tela, no visual W4: campo em pílula, teclas de vidro (a em foco fica branca). */
@Composable
private fun TecladoW4(query: String, carregando: Boolean, primeira: FocusRequester, onQuery: (String) -> Unit, onSistema: () -> Unit) {
    Column(
        Modifier.width(LARGURA_TECLADO).fillMaxHeight()
            .background(Brush.horizontalGradient(0f to W4.Surface, 1f to W4.Bg))
            .padding(start = MARGEM_TV, end = 8.dp, top = TOPO)
            // ◀ na beira do teclado não sai da tela; ▶ vai para os resultados
            .focusProperties { exit = { d -> if (d == FocusDirection.Left) FocusRequester.Cancel else FocusRequester.Default } },
    ) {
        // o campo: mostra o que você digitou
        Row(
            Modifier.fillMaxWidth().height(46.dp).background(W4.Glass, W4.Pill).border(1.dp, W4.BorderStrong, W4.Pill).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(Lucide.Search, W4.TextSecondary, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                query.ifEmpty { "Buscar filmes, séries, canais..." }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (query.isEmpty()) W4.TextMuted else W4.Text, fontSize = if (query.isEmpty()) 14.sp else 17.sp,
                fontWeight = if (query.isEmpty()) FontWeight.Normal else FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            if (carregando) Spinner(16.dp)
        }
        Spacer(Modifier.height(14.dp))
        KEYS_W4.forEachIndexed { li, linha ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                linha.forEachIndexed { ci, c ->
                    TeclaW4(
                        Modifier.weight(1f).then(if (li == 0 && ci == 0) Modifier.focusRequester(primeira) else Modifier),
                        chave = "busca:tecla:$c", texto = c.uppercase(),
                    ) { onQuery(query + c) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TeclaW4(Modifier.weight(1f), "busca:tecla:espaco", icone = Lucide.Space, descricao = "Espaço") {
                if (query.isNotEmpty() && !query.endsWith(' ')) onQuery("$query ")
            }
            TeclaW4(Modifier.weight(1f), "busca:tecla:apagar", icone = Lucide.Delete, descricao = "Apagar") { onQuery(query.dropLast(1)) }
            TeclaW4(Modifier.weight(1f), "busca:tecla:limpar", texto = "Limpar") { onQuery("") }
        }
        TeclaW4(Modifier.fillMaxWidth(), "busca:tecla:sistema", texto = "Teclado do sistema / voz", icone = Lucide.Mic, escala = 1.03f) { onSistema() }
    }
}

@Composable
private fun TeclaW4(modifier: Modifier, chave: String, texto: String? = null, icone: List<String>? = null, descricao: String? = null, escala: Float = 1.08f, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick, modifier = modifier.height(38.dp), shape = W4.RadiusSm, background = W4.Glass,
        focusScale = escala, focusKey = chave,
    ) { f ->
        val cor = if (f) W4.OnAction else W4.Text
        Box(Modifier.fillMaxSize().background(if (f) W4.Action else Color.Transparent, W4.RadiusSm))
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            if (icone != null) LucideIcon(icone, cor, size = 17.dp, descricao = descricao)
            if (icone != null && texto != null) Spacer(Modifier.width(8.dp))
            if (texto != null) Text(texto, color = cor, fontSize = if (texto.length == 1) 16.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Buscas recentes: pílulas para repetir com um toque, e "Limpar". */
@Composable
private fun RecentesW4(recentes: List<String>, onEscolher: (String) -> Unit, onLimpar: () -> Unit) {
    Column(Modifier.padding(bottom = 6.dp)) {
        Text("BUSCAS RECENTES", color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
        LazyRow(
            Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
            contentPadding = PaddingValues(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(recentes.size, key = { recentes[it] }) { i ->
                PilulaW4(recentes[i], Lucide.Clock, false, "busca:recente:${recentes[i]}") { onEscolher(recentes[i]) }
            }
            item("limpar") { PilulaW4("Limpar", Lucide.X, false, "busca:recentes:limpar", contorno = false) { onLimpar() } }
        }
    }
}

@Composable
private fun PilulasW4(opcoes: List<Pair<String, String>>, atual: String, icone: (String) -> List<String>?, escolher: (String) -> Unit) {
    LazyRow(
        Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(opcoes.size, key = { opcoes[it].first }) { i ->
            val (id, nome) = opcoes[i]
            PilulaW4(nome, icone(id), id == atual, "busca:pilula:$id") { escolher(id) }
        }
    }
}

/** Pílula do W4: a escolhida fica branca; em foco também. */
@Composable
internal fun PilulaW4(texto: String, icone: List<String>?, selecionada: Boolean, chave: String, contorno: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        modifier = modifier.height(36.dp).then(if (selecionada || !contorno) Modifier else Modifier.border(1.dp, W4.BorderStrong, W4.Pill)),
        shape = W4.Pill, background = if (selecionada) W4.Action else if (contorno) W4.Glass else Color.Transparent,
        focusScale = 1.06f, focusKey = chave,
    ) { f ->
        val cor = if (selecionada || f) W4.OnAction else if (contorno) W4.Text else W4.TextSecondary
        Row(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icone != null) {
                LucideIcon(icone, cor, size = 14.dp)
                Spacer(Modifier.width(7.dp))
            }
            Text(texto, color = cor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun TituloComContagem(texto: String, n: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LucideIcon(Lucide.Radio, W4.Live, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(texto, color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(n.toString(), color = W4.TextMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Capa de um título que só existe no nosso catálogo (sem TMDB): a imagem da lista, com o nome embaixo em foco. */
@Composable
private fun PosterCatalogoW4(c: CartaoBusca, largura: Dp, onClick: () -> Unit) {
    val nome = c.show?.name ?: c.filme?.name.orEmpty()
    val logo = c.show?.logo ?: c.filme?.logo
    val ano = c.show?.year ?: c.filme?.year
    FocusBox(
        onClick = onClick, frame = true, focusScale = 1.07f, shape = W4.RadiusMd, background = W4.Surface,
        modifier = Modifier.width(largura).aspectRatio(2f / 3f), focusKey = "busca:${c.chave}",
    ) { f ->
        Logo(logo, Modifier.fillMaxSize(), fallback = nome, crop = true)
        if (f) {
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to W4.Bg.copy(alpha = 0.85f), 1f to W4.Bg.copy(alpha = 0.98f)))
                    .padding(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 10.dp),
            ) {
                Text(nome, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                Spacer(Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ano?.let { Text(it.toString(), color = W4.TextSecondary, fontSize = 10.5.sp) }
                    Text(if (c.serie) "Série" else "Filme", color = W4.TextSecondary, fontSize = 10.sp)
                }
            }
        }
    }
}

/** Mensagem central (vazio, erro), no visual W4. */
@Composable
internal fun AvisoW4(icone: List<String>, titulo: String, texto: String?) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.background(W4.Glass, W4.Pill).padding(16.dp)) { LucideIcon(icone, W4.TextSecondary, size = 26.dp) }
        Spacer(Modifier.height(14.dp))
        Text(titulo, color = W4.Text, style = TextStyle(fontFamily = W4.Inter, fontSize = 20.sp, fontWeight = FontWeight.Bold), textAlign = TextAlign.Center)
        if (texto != null) {
            Spacer(Modifier.height(6.dp))
            Text(texto, color = W4.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.width(420.dp))
        }
    }
}
