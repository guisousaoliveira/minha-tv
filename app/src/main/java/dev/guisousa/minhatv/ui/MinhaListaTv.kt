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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Library
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.player.PlaybackQueue
import java.text.Normalizer

/*
 * Minha lista no visual W4 (igual à do celular, adaptada ao controle): duas abas ("Para Assistir" e "Já Assistidos"),
 * pílulas de gênero e de filtro (no celular os filtros abrem uma gaveta; na TV cada pílula troca a opção a cada OK,
 * que é mais rápido com o controle), os canais salvos e a grade de capas com a barrinha do quanto já foi visto.
 */

private class GeneroLista(val rotulo: String, val palavras: List<String>)

// mesma lista de gêneros do celular (e do site), casando com os nomes em português do catálogo
private val GENEROS_LISTA = listOf(
    GeneroLista("Todos", emptyList()),
    GeneroLista("Ação/Aventura", listOf("acao", "aventura")),
    GeneroLista("Comédia", listOf("comedia")),
    GeneroLista("Terror/Suspense", listOf("terror", "suspense", "misterio")),
    GeneroLista("Ficção/Fantasia", listOf("ficcao", "fantasia", "sci-fi")),
    GeneroLista("Drama", listOf("drama")),
    GeneroLista("Animação", listOf("animacao", "anime")),
)

private enum class AbaLista(val rotulo: String) { ASSISTIR("Para Assistir"), ASSISTIDOS("Já Assistidos") }
private enum class TipoLista(val rotulo: String) { TUDO("Todos"), FILMES("Filmes"), SERIES("Séries") }
private enum class OrdemLista(val rotulo: String) { PADRAO("Padrão"), RECENTE("Mais recente"), TITULO("A-Z") }

private class ItemLista(
    val chave: String, val titulo: String, val imagem: String?, val ano: Int?,
    val generos: List<String>, val serie: Boolean, val progresso: Float?, val alvo: Any,
)

private const val COLUNAS_LISTA = 7
private val TOPO_LISTA = 92.dp

private fun semAcento(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

private fun casaGenero(item: ItemLista, g: GeneroLista): Boolean =
    g.palavras.isEmpty() || item.generos.any { nome -> semAcento(nome).let { n -> g.palavras.any { it in n } } }

/** Filme ([Entry]) ou série ([Show]) vira um cartão da grade; canal não entra na grade (vai para "Canais salvos"). */
private fun paraItemLista(alvo: Any): ItemLista? = when (alvo) {
    is Entry -> if (alvo.type == ContentType.LIVE) null else {
        val d = Repository.destaque(alvo.url)
        ItemLista("f:${alvo.url}", alvo.name, alvo.logo, d?.ano ?: alvo.year, d?.generos.orEmpty(), false, Repository.progress(alvo.url), alvo)
    }
    is Show -> {
        val d = Repository.destaque(Repository.showRef(alvo))
        ItemLista("s:${alvo.key}", alvo.name, alvo.logo, d?.ano ?: alvo.year, d?.generos.orEmpty(), true, null, alvo)
    }
    else -> null
}

@Composable
fun MinhaListaTv(lib: Library, nav: Nav) {
    val context = LocalContext.current
    val favs by Repository.favorites.collectAsState()
    val watched by Repository.watched.collectAsState()

    var aba by rememberSaveable { mutableStateOf(AbaLista.ASSISTIR) }
    var generoIdx by rememberSaveable { mutableIntStateOf(0) }
    var tipo by rememberSaveable { mutableStateOf(TipoLista.TUDO) }
    var ano by rememberSaveable { mutableStateOf<Int?>(null) }
    var ordem by rememberSaveable { mutableStateOf(OrdemLista.PADRAO) }

    // a série guardada na lista vem como um Entry de série: aqui vira o Show (abre os detalhes, como no celular)
    val itensFav by produceState<List<Any>?>(null, favs, lib.version) {
        value = Repository.favoriteEntries().map { e -> if (Repository.isShowRef(e)) Repository.showOf(e.url) ?: e else e }
    }
    val itensVistos by produceState<List<Any>?>(null, watched, favs, lib.version) { value = Repository.watchedItems() }

    val canaisSalvos = remember(itensFav) { itensFav.orEmpty().filterIsInstance<Entry>().filter { it.type == ContentType.LIVE } }
    // em "Para Assistir" os filmes já vistos saem (ficam só em "Já Assistidos"), como no celular e no site
    val paraAssistir = remember(itensFav, watched) {
        itensFav.orEmpty().mapNotNull { alvo ->
            if (alvo is Entry && alvo.type == ContentType.MOVIE && alvo.url.hashCode().toString() in watched) null else paraItemLista(alvo)
        }
    }
    val jaAssistidos = remember(itensVistos) { itensVistos.orEmpty().mapNotNull { paraItemLista(it) } }

    val carregando = if (aba == AbaLista.ASSISTIR) itensFav == null else itensVistos == null
    val base = if (aba == AbaLista.ASSISTIR) paraAssistir else jaAssistidos
    val genero = GENEROS_LISTA.getOrElse(generoIdx) { GENEROS_LISTA[0] }
    val anos = remember(base) { base.mapNotNull { it.ano }.distinct().sortedDescending() }
    val filtrados = remember(base, generoIdx, tipo, ano, ordem) {
        var out = base.filter { casaGenero(it, genero) }
        if (tipo == TipoLista.FILMES) out = out.filter { !it.serie } else if (tipo == TipoLista.SERIES) out = out.filter { it.serie }
        if (ano != null) out = out.filter { it.ano == ano }
        when (ordem) {
            OrdemLista.PADRAO -> out
            OrdemLista.RECENTE -> out.sortedByDescending { it.ano ?: 0 }
            OrdemLista.TITULO -> out.sortedBy { it.titulo.lowercase() }
        }
    }
    val temFiltro = generoIdx != 0 || tipo != TipoLista.TUDO || ano != null || ordem != OrdemLista.PADRAO
    val limparFiltros = { generoIdx = 0; tipo = TipoLista.TUDO; ano = null; ordem = OrdemLista.PADRAO }

    val lista = rememberLazyListState()
    // trocar de aba volta ao começo (a outra aba tem outra quantidade de linhas)
    LaunchedEffect(aba) { lista.scrollToItem(0) }
    val abaFoco = remember { FocusRequester() }
    // "Limpar" some da tela ao ser clicado; sem isso o foco pularia para a barra lá de cima.
    // Ele volta para a pílula "Ordem", que fica logo ao lado.
    val ordemFoco = remember { FocusRequester() }
    var focarOrdem by remember { mutableStateOf(false) }
    LaunchedEffect(focarOrdem) {
        if (focarOrdem) { runCatching { ordemFoco.requestFocus() }; focarOrdem = false }
    }
    DisposableEffect(Unit) {
        ListaFocus.entrar = { runCatching { abaFoco.requestFocus() }.isSuccess }
        onDispose { ListaFocus.entrar = null }
    }

    val abrir: (ItemLista) -> Unit = { item ->
        when (val a = item.alvo) {
            is Show -> nav.openShow(a)
            is Entry -> if (a.type == ContentType.MOVIE) nav.openMovie(a) else PlaybackQueue.start(context, listOf(a), 0)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(W4.Bg)) {
        val espaco = 16.dp
        // 1 dp a menos por capa: o arredondamento para pixels fazia a última coluna passar da borda e ser cortada
        val larguraCapa = (maxWidth - MARGEM_TV * 2 - espaco * (COLUNAS_LISTA - 1)) / COLUNAS_LISTA - 1.dp

        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalScrollSpec) {
        LazyColumn(
            // começa abaixo do menu do topo: assim a rolagem nunca esconde nada atrás dele
            Modifier.fillMaxSize().padding(top = TOPO_LISTA),
            state = lista,
            contentPadding = PaddingValues(start = MARGEM_TV, end = MARGEM_TV, bottom = 48.dp),
        ) {
            item("cabecalho") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    LucideIcon(Lucide.Bookmark, W4.Text, size = 26.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Minha Lista", color = W4.Text,
                        style = TextStyle(fontFamily = W4.Inter, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
                    )
                    Spacer(Modifier.width(28.dp))
                    AbasLista(aba, abaFoco) { nova -> if (nova != aba) { aba = nova; limparFiltros() } }
                }
            }
            item("filtros") {
                LazyRow(
                    Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                    contentPadding = PaddingValues(top = 2.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(GENEROS_LISTA.size, key = { "g:" + GENEROS_LISTA[it].rotulo }) { i ->
                        PilulaW4(GENEROS_LISTA[i].rotulo, null, i == generoIdx, "lista:genero:$i") { generoIdx = i }
                    }
                    // separador entre os gêneros e os filtros
                    item("sep") { Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(22.dp).background(W4.BorderStrong)) }
                    // cada OK passa para a próxima opção; a pílula fica branca quando o filtro está ligado
                    item("tipo") {
                        PilulaW4(if (tipo == TipoLista.TUDO) "Tipo: todos" else tipo.rotulo, Lucide.Film, tipo != TipoLista.TUDO, "lista:tipo") {
                            tipo = TipoLista.entries[(tipo.ordinal + 1) % TipoLista.entries.size]
                        }
                    }
                    if (anos.isNotEmpty()) item("ano") {
                        PilulaW4(ano?.toString() ?: "Ano: todos", Lucide.Clock, ano != null, "lista:ano") {
                            ano = when (val i = anos.indexOf(ano)) { -1 -> anos.first(); anos.lastIndex -> null; else -> anos[i + 1] }
                        }
                    }
                    item("ordem") {
                        PilulaW4(if (ordem == OrdemLista.PADRAO) "Ordem: padrão" else ordem.rotulo, Lucide.SlidersHorizontal, ordem != OrdemLista.PADRAO, "lista:ordem", modifier = Modifier.focusRequester(ordemFoco)) {
                            ordem = OrdemLista.entries[(ordem.ordinal + 1) % OrdemLista.entries.size]
                        }
                    }
                    if (temFiltro) item("limpar") { PilulaW4("Limpar", Lucide.X, false, "lista:limpar", contorno = false) { limparFiltros(); focarOrdem = true } }
                }
            }
            // canais salvos: só em "Para Assistir" e sem filtro (filtro de gênero/ano não vale para canal)
            if (aba == AbaLista.ASSISTIR && !temFiltro && canaisSalvos.isNotEmpty()) item("canais") {
                Column(Modifier.padding(bottom = 18.dp)) {
                    TituloLista(Lucide.Radio, W4.Live, "Canais salvos", canaisSalvos.size)
                    LazyRow(
                        Modifier.focusProperties { exit = { d -> if (d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                        contentPadding = PaddingValues(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(espaco),
                    ) {
                        items(canaisSalvos.size, key = { canaisSalvos[it].url }) { i ->
                            val e = canaisSalvos[i]
                            Box(Modifier.width(larguraCapa * 1.5f)) {
                                ChannelCard(e.name, e.logo, e.group, key = "lista:${e.url}") { PlaybackQueue.start(context, canaisSalvos, i) }
                            }
                        }
                    }
                }
            }
            if (!carregando && filtrados.isNotEmpty()) item("titulo") {
                Box(Modifier.padding(bottom = 12.dp)) {
                    TituloLista(if (aba == AbaLista.ASSISTIR) Lucide.Bookmark else Lucide.CircleCheck, W4.TextSecondary, if (aba == AbaLista.ASSISTIR) "Filmes e séries" else "Já assistidos", filtrados.size)
                }
            }
            when {
                carregando -> items(2, key = { "esqueleto$it" }) {
                    Row(Modifier.padding(bottom = espaco), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                        repeat(COLUNAS_LISTA) { Box(Modifier.width(larguraCapa).aspectRatio(2f / 3f).background(W4.Surface, W4.RadiusMd)) }
                    }
                }
                filtrados.isEmpty() -> item("vazio") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            base.isNotEmpty() -> AvisoW4(Lucide.Bookmark, "Nenhum título com os filtros selecionados.", null)
                            aba == AbaLista.ASSISTIR -> AvisoW4(
                                Lucide.Bookmark, "Você ainda não tem nenhum título nesta aba.",
                                "Segure o botão OK em um filme, série ou canal para guardar aqui.",
                            )
                            else -> AvisoW4(Lucide.CircleCheck, "Você ainda não tem nenhum título nesta aba.", "Os filmes e séries que você terminar de ver aparecem aqui.")
                        }
                        if (base.isNotEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            BotaoVidroTv("Limpar filtros", Lucide.X, focusKey = "lista:limparvazio") { limparFiltros(); focarOrdem = true }
                        }
                    }
                }
                else -> {
                    val linhas = filtrados.chunked(COLUNAS_LISTA)
                    items(linhas.size, key = { "linha:" + linhas[it].first().chave }) { li ->
                        Row(
                            Modifier.padding(bottom = espaco)
                                // ◀ ▶ nas pontas da linha não pulam para a linha de cima/baixo
                                .focusProperties { exit = { d -> if (d == FocusDirection.Left || d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } },
                            horizontalArrangement = Arrangement.spacedBy(espaco),
                        ) {
                            linhas[li].forEach { item ->
                                PosterListaW4(
                                    item, larguraCapa,
                                    onClick = { abrir(item) },
                                    // segurar OK tira da lista (só em "Para Assistir", que é a lista de fato)
                                    onLongClick = if (aba == AbaLista.ASSISTIR) {
                                        {
                                            when (val a = item.alvo) {
                                                is Show -> toggleFavRef(context, Repository.showRef(a))
                                                is Entry -> toggleFav(context, a)
                                            }
                                        }
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/** ▼ na aba "Minha lista": o foco entra na aba escolhida (Para Assistir/Já Assistidos), não numa qualquer. */
internal object ListaFocus {
    var entrar: (() -> Boolean)? = null
}

/** As duas abas num "segmentado" de vidro, como no celular. */
@Composable
private fun AbasLista(atual: AbaLista, foco: FocusRequester, escolher: (AbaLista) -> Unit) {
    Row(
        Modifier.background(W4.Glass, W4.Pill).border(1.dp, W4.Border, W4.Pill).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AbaLista.entries.forEach { a ->
            val sel = a == atual
            FocusBox(
                onClick = { escolher(a) },
                modifier = Modifier.height(38.dp).then(if (sel) Modifier.focusRequester(foco) else Modifier),
                shape = W4.Pill, background = if (sel) W4.SurfaceRaised else Color.Transparent,
                focusScale = 1.05f, focusKey = "lista:aba:${a.name}",
            ) { f ->
                Text(
                    a.rotulo, color = if (f) W4.OnAction else if (sel) W4.Text else W4.TextSecondary,
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp),
                )
            }
        }
    }
}

@Composable
private fun TituloLista(icone: List<String>, cor: Color, texto: String, n: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LucideIcon(icone, cor, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(texto, color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(n.toString(), color = W4.TextMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Capa da grade: imagem do catálogo, nome e ano em foco e a linha ciano do quanto já foi visto. */
@Composable
private fun PosterListaW4(item: ItemLista, largura: Dp, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    FocusBox(
        onClick = onClick, onLongClick = onLongClick, frame = true, focusScale = 1.07f, shape = W4.RadiusMd, background = W4.Surface,
        modifier = Modifier.width(largura).aspectRatio(2f / 3f), focusKey = "lista:${item.chave}",
    ) { f ->
        Logo(item.imagem, Modifier.fillMaxSize(), fallback = item.titulo, crop = true)
        if (f) {
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to W4.Bg.copy(alpha = 0.85f), 1f to W4.Bg.copy(alpha = 0.98f)))
                    .padding(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 12.dp),
            ) {
                Text(item.titulo, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                Spacer(Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    item.ano?.let { Text(it.toString(), color = W4.TextSecondary, fontSize = 10.5.sp) }
                    Text(if (item.serie) "Série" else "Filme", color = W4.TextSecondary, fontSize = 10.sp)
                }
            }
        }
        item.progresso?.let { p ->
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0.02f, 1f)).background(W4.Brand))
            }
        }
    }
}
