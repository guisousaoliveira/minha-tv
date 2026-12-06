package dev.guisousa.badwolf.mobile.v2

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.data.Show
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.badwolf.mobile.ui.Nav
import java.text.Normalizer

/*
 * Tela Minha Lista do app Beta no visual do W4LLE (WatchlistView de Views.jsx no celular):
 * cabeçalho com ícone + pílula de vidro ("Para Assistir" / "Já Assistidos"), chips de gênero,
 * barra de filtros (tipo, ano e ordenação) com gaveta, canais salvos e grade de 2 colunas.
 */

private class GeneroLista(val rotulo: String, val palavras: List<String>)

// mesma lista de gêneros do WatchlistView do site, casando com os nomes em português do catálogo
private val GENEROS_LISTA = listOf(
    GeneroLista("Todos", emptyList()),
    GeneroLista("Ação/Aventura", listOf("acao", "aventura")),
    GeneroLista("Comédia", listOf("comedia")),
    GeneroLista("Terror/Suspense", listOf("terror", "suspense", "misterio")),
    GeneroLista("Ficção/Fantasia", listOf("ficcao", "fantasia", "sci-fi")),
    GeneroLista("Drama", listOf("drama")),
    GeneroLista("Animação", listOf("animacao", "anime")),
)

private enum class AbaLista(val rotulo: String) {
    ASSISTIR("Para Assistir"),
    ASSISTIDOS("Já Assistidos"),
}

private enum class TipoLista(val rotulo: String) {
    TUDO("Todos"), FILMES("Filmes"), SERIES("Séries"),
}

private enum class OrdemLista(val rotulo: String) {
    PADRAO("Padrão"), RECENTE("Mais recente"), TITULO("A-Z"),
}

private class ItemLista(
    val chave: String,
    val titulo: String,
    val imagem: String?,
    val ano: Int?,
    val generos: List<String>,
    val serie: Boolean,
    val progresso: Float?,
    val alvo: Any,
)

private fun semAcento(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

private fun casaGenero(item: ItemLista, g: GeneroLista): Boolean {
    if (g.palavras.isEmpty()) return true
    return item.generos.any { nome ->
        val n = semAcento(nome)
        g.palavras.any { p -> p in n }
    }
}

private fun paraItemLista(alvo: Any): ItemLista? = when (alvo) {
    is Entry -> {
        if (alvo.type == ContentType.LIVE) null
        else {
            val d = Repository.destaque(alvo.url)
            ItemLista(
                chave = "f:${alvo.url}",
                titulo = alvo.name,
                imagem = alvo.logo,
                ano = d?.ano ?: alvo.year,
                generos = d?.generos.orEmpty(),
                serie = false,
                progresso = Repository.progress(alvo.url),
                alvo = alvo,
            )
        }
    }
    is Show -> {
        val d = Repository.destaque(Repository.showRef(alvo))
        ItemLista(
            chave = "s:${alvo.key}",
            titulo = alvo.name,
            imagem = alvo.logo,
            ano = d?.ano,
            generos = d?.generos.orEmpty(),
            serie = true,
            progresso = null,
            alvo = alvo,
        )
    }
    else -> null
}

@Composable
fun ListaV2(nav: Nav, onSearch: () -> Unit, onConta: () -> Unit) {
    val context = LocalContext.current
    val lib by Repository.library.collectAsState()
    val favs by Repository.favorites.collectAsState()
    val watched by Repository.watched.collectAsState()
    val recents by LocalStore.recentsVersion.collectAsState()

    var aba by rememberSaveable { mutableStateOf(AbaLista.ASSISTIR) }
    var generoIdx by rememberSaveable { mutableIntStateOf(0) }
    var tipo by rememberSaveable { mutableStateOf(TipoLista.TUDO) }
    var ano by rememberSaveable { mutableStateOf<Int?>(null) }
    var ordem by rememberSaveable { mutableStateOf(OrdemLista.PADRAO) }
    var gavetaFiltros by remember { mutableStateOf(false) }

    BackHandler(enabled = gavetaFiltros) { gavetaFiltros = false }

    val itensFav by produceState<List<Any>?>(null, favs, lib.version) {
        value = Repository.favoriteItems()
    }
    val itensVistos by produceState<List<Any>?>(null, watched, recents, favs, lib.version) {
        value = Repository.watchedItems()
    }

    // na aba "Para Assistir", filmes já marcados como assistidos vão só para "Já Assistidos" (como o WatchlistView do site)
    val canaisSalvos = remember(itensFav) {
        itensFav.orEmpty().mapNotNull { it as? Entry }.filter { it.type == ContentType.LIVE }
    }
    val paraAssistir = remember(itensFav, watched, recents) {
        itensFav.orEmpty().mapNotNull { alvo ->
            if (alvo is Entry && alvo.type == ContentType.MOVIE && alvo.url.hashCode().toString() in watched) null
            else paraItemLista(alvo)
        }
    }
    val jaAssistidos = remember(itensVistos, recents) {
        itensVistos.orEmpty().mapNotNull { paraItemLista(it) }
    }

    val carregando = (aba == AbaLista.ASSISTIR && itensFav == null) || (aba == AbaLista.ASSISTIDOS && itensVistos == null)
    val base = if (aba == AbaLista.ASSISTIR) paraAssistir else jaAssistidos
    val generoAtual = GENEROS_LISTA.getOrElse(generoIdx) { GENEROS_LISTA[0] }
    val anosDisponiveis = remember(base) { base.mapNotNull { it.ano }.distinct().sortedDescending() }

    val filtrados = remember(base, generoIdx, tipo, ano, ordem) {
        var out = base.filter { casaGenero(it, generoAtual) }
        if (tipo == TipoLista.FILMES) out = out.filter { !it.serie }
        else if (tipo == TipoLista.SERIES) out = out.filter { it.serie }
        if (ano != null) out = out.filter { it.ano == ano }
        when (ordem) {
            OrdemLista.PADRAO -> out
            OrdemLista.RECENTE -> out.sortedByDescending { it.ano ?: 0 }
            OrdemLista.TITULO -> out.sortedBy { it.titulo.lowercase() }
        }
    }
    val qtdFiltros = listOf(tipo != TipoLista.TUDO, ano != null, ordem != OrdemLista.PADRAO).count { it }
    val limparFiltros = { tipo = TipoLista.TUDO; ano = null; ordem = OrdemLista.PADRAO; generoIdx = 0 }

    val lista = rememberLazyListState()
    val opacidadeTopo by remember {
        derivedStateOf { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 240f).coerceIn(0f, 1f) }
    }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(
            state = lista,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 36.dp),
        ) {
            // Cabeçalho: ícone + "Minha Lista" + pílula de vidro com as 2 abas
            item("cabecalho") {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 66.dp, bottom = 20.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LucideIcon(Lucide.Bookmark, W4.Text, size = 24.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Minha Lista", color = W4.Text, fontSize = 28.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    // pílula segmentada (.glass rounded-full p-1 do WatchlistView)
                    Row(
                        Modifier.clip(W4.Pill).background(W4.Glass)
                            .border(1.dp, W4.Border, W4.Pill).padding(4.dp),
                    ) {
                        AbaLista.entries.forEach { a ->
                            val ativa = a == aba
                            Box(
                                Modifier.clip(W4.Pill)
                                    .background(if (ativa) W4.Action else Color.Transparent)
                                    .clickable {
                                        if (aba != a) {
                                            aba = a
                                            generoIdx = 0
                                            ano = null
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    a.rotulo,
                                    color = if (ativa) W4.OnAction else W4.TextSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Chips de gênero + barra de filtros (só quando há títulos na aba)
            if (base.isNotEmpty()) {
                item("generos") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 14.dp),
                    ) {
                        itemsIndexed(GENEROS_LISTA, key = { _, g -> g.rotulo }) { i, g ->
                            ChipLista(g.rotulo, i == generoIdx) { generoIdx = i }
                        }
                    }
                }
                item("filtros") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 20.dp),
                    ) {
                        item("icone_filtros") {
                            LucideIcon(Lucide.SlidersHorizontal, W4.TextMuted, size = 16.dp)
                        }
                        item("tipo") {
                            PilulaFiltro(
                                texto = if (tipo == TipoLista.TUDO) "Tipo: todos" else tipo.rotulo,
                                ativa = tipo != TipoLista.TUDO,
                            ) { gavetaFiltros = true }
                        }
                        if (anosDisponiveis.isNotEmpty()) {
                            item("ano") {
                                PilulaFiltro(
                                    texto = ano?.let { "Ano: $it" } ?: "Ano: todos",
                                    ativa = ano != null,
                                ) { gavetaFiltros = true }
                            }
                        }
                        item("ordem") {
                            PilulaFiltro(
                                texto = if (ordem == OrdemLista.PADRAO) "Ordem: padrão" else ordem.rotulo,
                                ativa = ordem != OrdemLista.PADRAO,
                            ) { gavetaFiltros = true }
                        }
                    }
                }
            }

            // Canais ao vivo favoritados (na aba Para Assistir)
            if (aba == AbaLista.ASSISTIR && canaisSalvos.isNotEmpty() && generoIdx == 0 && tipo == TipoLista.TUDO && ano == null) {
                item("canais_salvos") {
                    Column(Modifier.padding(bottom = 22.dp)) {
                        Text(
                            "Canais salvos", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(canaisSalvos, key = { i, e -> "cl:${e.url}:$i" }) { i, e ->
                                CartaoCanalSalvo(e) { PlaybackQueue.start(context, canaisSalvos, i) }
                            }
                        }
                    }
                }
            }

            // Conteúdo: carregando, vazio ou grade de 2 colunas
            when {
                carregando -> {
                    items(4, key = { "sk$it" }) {
                        LinhaListaDoisColunas {
                            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface))
                        }
                    }
                }
                filtrados.isEmpty() -> {
                    if (aba != AbaLista.ASSISTIR || canaisSalvos.isEmpty() || base.isNotEmpty()) {
                        item("vazio") {
                            PainelVazio(
                                filtrado = base.isNotEmpty(),
                                onLimpar = limparFiltros,
                            )
                        }
                    }
                }
                else -> {
                    val linhas = filtrados.chunked(2)
                    items(linhas.size, key = { i -> "l:${linhas[i].first().chave}:$i" }) { i ->
                        LinhaListaDoisColunas { col ->
                            linhas[i].getOrNull(col)?.let { item ->
                                CartaoLista(item) { nav.open(item.alvo) }
                            }
                        }
                    }
                }
            }
        }

        Topo(opacidadeTopo, onSearch, onConta)

        GavetaFiltrosLista(
            aberta = gavetaFiltros,
            anos = anosDisponiveis,
            tipo = tipo,
            ordem = ordem,
            ano = ano,
            total = filtrados.size,
            onTipo = { tipo = it },
            onOrdem = { ordem = it },
            onAno = { ano = it },
            onLimpar = { tipo = TipoLista.TUDO; ordem = OrdemLista.PADRAO; ano = null },
            onFechar = { gavetaFiltros = false },
        )
    }
}

// =====================================================================================================================
// Componentes da tela
// =====================================================================================================================

@Composable
private fun LinhaListaDoisColunas(celula: @Composable (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(2) { col -> Box(Modifier.weight(1f)) { celula(col) } }
    }
}

@Composable
private fun CartaoLista(item: ItemLista, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd).clickable(onClick = onClick),
    ) {
        if (!item.imagem.isNullOrBlank()) {
            AsyncImage(item.imagem, item.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.fillMaxSize().background(W4.SurfaceRaised).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                LucideIcon(Lucide.Film, W4.TextMuted, size = 24.dp, traco = 1.6f)
                Spacer(Modifier.height(8.dp))
                Text(
                    item.titulo, color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 16.sp,
                )
            }
        }
        item.progresso?.let { p ->
            // linha fina de progresso em cyan (um dos 2 usos permitidos do cyan)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
        }
    }
}

@Composable
private fun CartaoCanalSalvo(e: Entry, onClick: () -> Unit) {
    Column(
        Modifier.width(148.dp).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, W4.Border, W4.RadiusMd).clickable(onClick = onClick).padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(56.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised),
            contentAlignment = Alignment.Center,
        ) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
            } else {
                LucideIcon(Lucide.Radio, W4.TextMuted, size = 22.dp)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(7.dp).clip(CircleShape).background(W4.Live))
        }
        Spacer(Modifier.height(8.dp))
        Text(e.name, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (e.group.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(e.group, color = W4.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Estado vazio do WatchlistView (.panel com ícone redondo e aviso centralizado). */
@Composable
private fun PainelVazio(filtrado: Boolean, onLimpar: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(W4.RadiusLg).background(W4.Surface)
            .border(1.dp, W4.Border, W4.RadiusLg).padding(horizontal = 24.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.Bookmark, W4.TextSecondary, size = 28.dp) }
        Spacer(Modifier.height(18.dp))
        Text(
            if (filtrado) "Nenhum título com os filtros selecionados."
            else "Você ainda não tem nenhum título nesta aba.",
            color = W4.TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        if (filtrado) {
            Spacer(Modifier.height(16.dp))
            BotaoVidro("Limpar filtros", null, onClick = onLimpar)
        }
    }
}

@Composable
private fun ChipLista(texto: String, ativo: Boolean, onClick: () -> Unit) {
    val cor = if (ativo) W4.OnAction else W4.TextSecondary
    Box(
        Modifier.clip(W4.Pill)
            .background(if (ativo) W4.Action else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(texto, color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

@Composable
private fun PilulaFiltro(texto: String, ativa: Boolean, onClick: () -> Unit) {
    val cor = if (ativa) W4.OnAction else W4.Text
    Row(
        Modifier.clip(W4.Pill)
            .background(if (ativa) W4.Action else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (ativa) W4.Action else W4.Border, W4.Pill)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(texto, color = cor, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        LucideIcon(Lucide.ChevronDown, if (ativa) W4.OnAction else W4.TextSecondary, size = 14.dp)
    }
}

// =====================================================================================================================
// Gaveta de filtros (mesmo estilo do FilterSheet do site)
// =====================================================================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GavetaFiltrosLista(
    aberta: Boolean,
    anos: List<Int>,
    tipo: TipoLista,
    ordem: OrdemLista,
    ano: Int?,
    total: Int,
    onTipo: (TipoLista) -> Unit,
    onOrdem: (OrdemLista) -> Unit,
    onAno: (Int?) -> Unit,
    onLimpar: () -> Unit,
    onFechar: () -> Unit,
) {
    val formaTopo = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(aberta, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFechar),
            )
        }
        AnimatedVisibility(
            aberta,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(formaTopo).background(W4.Surface)
                    .border(1.dp, W4.Border, formaTopo)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(40.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.25f)))
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Filtros", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, W4.Border, CircleShape).clickable(onClick = onFechar),
                        contentAlignment = Alignment.Center,
                    ) { LucideIcon(Lucide.X, W4.Text, size = 18.dp, descricao = "Fechar filtros") }
                }

                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    GrupoFiltroLista("TIPO") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TipoLista.entries.forEach { t -> ChipLista(t.rotulo, t == tipo) { onTipo(t) } }
                        }
                    }
                    GrupoFiltroLista("ORDENAR POR") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OrdemLista.entries.forEach { o -> ChipLista(o.rotulo, o == ordem) { onOrdem(o) } }
                        }
                    }
                    if (anos.isNotEmpty()) {
                        GrupoFiltroLista("ANO") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item("todos") { ChipLista("Todos", ano == null) { onAno(null) } }
                                items(anos, key = { it }) { a -> ChipLista(a.toString(), ano == a) { onAno(a) } }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotaoVidro("Limpar", null, Modifier.height(48.dp)) { onLimpar() }
                    BotaoPrimario(
                        if (total == 0) "Nenhum título" else "Mostrar $total título${if (total > 1) "s" else ""}",
                        null,
                        Modifier.weight(1f),
                    ) { onFechar() }
                }
            }
        }
    }
}

@Composable
private fun GrupoFiltroLista(titulo: String, conteudo: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 22.dp)) {
        Text(
            titulo, color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.3.sp, modifier = Modifier.padding(bottom = 10.dp),
        )
        conteudo()
    }
}
