package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.ui.LocalNav
import java.text.Normalizer

/*
 * Minha Lista do Windows no visual novo, igual à do celular (WatchlistView do site no PC): título com ícone,
 * pílula "Para Assistir" / "Já Assistidos", chips de gênero, filtros em menu (tipo, ano, ordem), canais salvos
 * numa fileira e a grade de pôsteres ocupando a largura da janela.
 */

private class GeneroLista(val rotulo: String, val palavras: List<String>)

// mesma lista de gêneros do site, casando com os nomes em português que vêm no catálogo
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
    val chave: String,
    val titulo: String,
    val imagem: String?,
    val ano: Int?,
    val generos: List<String>,
    val serie: Boolean,
    val progresso: Float?,
    val alvo: Any,
)

private val CELULA_MIN = 180.dp
private val GAP_X = 20.dp
private val GAP_Y = 28.dp

private fun semAcento(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

private fun casaGenero(item: ItemLista, g: GeneroLista): Boolean {
    if (g.palavras.isEmpty()) return true
    return item.generos.any { nome -> val n = semAcento(nome); g.palavras.any { it in n } }
}

/** Filme, episódio ou série guardados viram um cartão; canais ficam de fora (eles vão para "Canais salvos"). */
private fun paraItemLista(alvo: Any): ItemLista? = when (alvo) {
    is Entry -> if (alvo.type == ContentType.LIVE) null else {
        val d = Repository.destaque(alvo.url)
        ItemLista("f:${alvo.url}", alvo.name, alvo.logo, d?.ano ?: alvo.year, d?.generos.orEmpty(),
            serie = alvo.type == ContentType.SERIES, progresso = UserLibrary.fracao(alvo.url), alvo = alvo)
    }
    is Show -> {
        val d = Repository.destaque(Repository.showRef(alvo))
        ItemLista("s:${alvo.key}", alvo.name, alvo.logo, d?.ano, d?.generos.orEmpty(), serie = true, progresso = null, alvo = alvo)
    }
    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListaDesktop(onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val user by UserLibrary.state.collectAsState()
    val lib by Repository.library.collectAsState()

    var aba by rememberSaveable { mutableStateOf(AbaLista.ASSISTIR) }
    var generoIdx by rememberSaveable { mutableIntStateOf(0) }
    var tipo by rememberSaveable { mutableStateOf(TipoLista.TUDO) }
    var ano by rememberSaveable { mutableStateOf<Int?>(null) }
    var ordem by rememberSaveable { mutableStateOf(OrdemLista.PADRAO) }

    // a lista guarda só as chaves: transforma em itens do catálogo (some quem saiu do catálogo)
    val guardados = remember(user.minhaLista, lib.version) { user.minhaLista.mapNotNull { Repository.itemOf(it) } }
    val canaisSalvos = remember(guardados) { guardados.mapNotNull { it as? Entry }.filter { it.type == ContentType.LIVE } }
    // filme já marcado como assistido sai de "Para Assistir" e fica só em "Já Assistidos" (como no site)
    val paraAssistir = remember(guardados, user.jaAssisti, user.progresso) {
        guardados.mapNotNull { alvo ->
            if (alvo is Entry && alvo.type == ContentType.MOVIE && alvo.url in user.jaAssisti) null else paraItemLista(alvo)
        }
    }
    val jaAssistidos = remember(user.jaAssisti, lib.version) {
        user.jaAssisti.entries.sortedByDescending { it.value }.mapNotNull { Repository.itemOf(it.key) }.mapNotNull { paraItemLista(it) }
    }

    val base = if (aba == AbaLista.ASSISTIR) paraAssistir else jaAssistidos
    val generoAtual = GENEROS_LISTA.getOrElse(generoIdx) { GENEROS_LISTA[0] }
    val anosDisponiveis = remember(base) { base.mapNotNull { it.ano }.distinct().sortedDescending() }
    val filtrados = remember(base, generoIdx, tipo, ano, ordem) {
        var out = base.filter { casaGenero(it, generoAtual) }
        if (tipo == TipoLista.FILMES) out = out.filter { !it.serie } else if (tipo == TipoLista.SERIES) out = out.filter { it.serie }
        if (ano != null) out = out.filter { it.ano == ano }
        when (ordem) {
            OrdemLista.PADRAO -> out
            OrdemLista.RECENTE -> out.sortedByDescending { it.ano ?: 0 }
            OrdemLista.TITULO -> out.sortedBy { it.titulo.lowercase() }
        }
    }
    val temFiltro = generoIdx != 0 || tipo != TipoLista.TUDO || ano != null || ordem != OrdemLista.PADRAO
    val limparFiltros = { tipo = TipoLista.TUDO; ano = null; ordem = OrdemLista.PADRAO; generoIdx = 0 }

    val lista = rememberLazyListState()
    val rolou = lista.firstVisibleItemIndex > 0 || lista.firstVisibleItemScrollOffset > 24
    LaunchedEffect(rolou) { onOpacidadeTopo(if (rolou) 1f else 0f) }

    BoxWithConstraints(Modifier.fillMaxSize().background(W4.Bg)) {
        val larguraUtil = maxWidth - MARGEM_ESQ - MARGEM_DIR
        val colunas = ((larguraUtil + GAP_X) / (CELULA_MIN + GAP_X)).toInt().coerceAtLeast(2)

        LazyColumn(state = lista, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 112.dp, bottom = 48.dp)) {
            // Cabeçalho: ícone + "Minha Lista" à esquerda, pílula de vidro com as 2 abas à direita (layout do site no PC)
            item("cabecalho") {
                Row(
                    Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 26.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LucideIcon(Lucide.Bookmark, W4.Text, size = 28.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Minha Lista", color = W4.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(4.dp)) {
                        AbaLista.entries.forEach { a ->
                            val ativa = a == aba
                            val qtd = if (a == AbaLista.ASSISTIR) paraAssistir.size else jaAssistidos.size
                            Box(
                                Modifier.clip(W4.Pill).background(if (ativa) W4.Action else Color.Transparent)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { if (aba != a) { aba = a; generoIdx = 0; ano = null } }
                                    .padding(horizontal = 18.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (qtd > 0) "${a.rotulo}  $qtd" else a.rotulo,
                                    color = if (ativa) W4.OnAction else W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Chips de gênero + filtros (só quando há títulos na aba)
            if (base.isNotEmpty()) {
                item("generos") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GENEROS_LISTA.forEachIndexed { i, g -> ChipBusca(g.rotulo, i == generoIdx) { generoIdx = i } }
                    }
                }
                item("filtros") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 26.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LucideIcon(Lucide.SlidersHorizontal, W4.TextMuted, size = 16.dp)
                        MenuFiltro(if (tipo == TipoLista.TUDO) "Tipo: todos" else tipo.rotulo, TipoLista.entries.map { it.rotulo }) { tipo = TipoLista.entries[it] }
                        if (anosDisponiveis.isNotEmpty()) {
                            MenuFiltro(ano?.let { "Ano: $it" } ?: "Ano: todos", listOf("Todos") + anosDisponiveis.map { it.toString() }) { i ->
                                ano = if (i == 0) null else anosDisponiveis[i - 1]
                            }
                        }
                        MenuFiltro(if (ordem == OrdemLista.PADRAO) "Ordem: padrão" else ordem.rotulo, OrdemLista.entries.map { it.rotulo }) { ordem = OrdemLista.entries[it] }
                        if (temFiltro) {
                            Text(
                                "Limpar filtros", color = W4.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(W4.Pill).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = limparFiltros)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text("${filtrados.size} título${if (filtrados.size == 1) "" else "s"}", color = W4.TextMuted, fontSize = 13.sp)
                    }
                }
            }

            // Canais ao vivo salvos (só em "Para Assistir" e sem filtro, que não vale para canal)
            if (aba == AbaLista.ASSISTIR && canaisSalvos.isNotEmpty() && !temFiltro) {
                item("canais_salvos") {
                    Column(Modifier.padding(bottom = 30.dp)) {
                        Text(
                            "Canais salvos", color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
                            modifier = Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 14.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(canaisSalvos, key = { i, e -> "cl:${e.url}:$i" }) { _, e -> CartaoCanal(e) { nav.play(e) } }
                        }
                    }
                }
            }

            when {
                filtrados.isEmpty() -> {
                    if (aba != AbaLista.ASSISTIR || canaisSalvos.isEmpty() || base.isNotEmpty()) {
                        item("vazio") { PainelVazio(aba, filtrado = base.isNotEmpty(), onLimpar = limparFiltros) }
                    }
                }
                else -> {
                    val linhas = filtrados.chunked(colunas)
                    items(count = linhas.size, key = { i -> "l:${linhas[i].first().chave}:$colunas:$i" }) { i ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = GAP_Y),
                            horizontalArrangement = Arrangement.spacedBy(GAP_X),
                        ) {
                            repeat(colunas) { c ->
                                Box(Modifier.weight(1f)) {
                                    linhas[i].getOrNull(c)?.let { item -> CelulaLista(item) { nav.open(item.alvo) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CelulaLista(item: ItemLista, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val escala by animateFloatAsState(if (sob) 1.04f else 1f, tween(220), label = "lista_s")
    Column {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .graphicsLayer { scaleX = escala; scaleY = escala }
                .clip(W4.RadiusMd).background(W4.Surface)
                .border(1.dp, if (sob) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f), W4.RadiusMd)
                .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = hover, indication = null, onClick = onClick),
        ) {
            if (!item.imagem.isNullOrBlank()) {
                AsyncImage(item.imagem, item.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Column(
                    Modifier.fillMaxSize().background(W4.SurfaceRaised).padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    LucideIcon(Lucide.Film, W4.TextMuted, size = 28.dp, traco = 1.6f)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        item.titulo, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 17.sp,
                    )
                }
            }
            item.progresso?.let { p ->
                // linha fina de progresso em cyan (um dos usos permitidos do cyan)
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(item.titulo, color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Aviso de lista vazia (o .panel do site com ícone redondo). */
@Composable
private fun PainelVazio(aba: AbaLista, filtrado: Boolean, onLimpar: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR).clip(W4.RadiusLg).background(W4.Surface)
            .border(1.dp, W4.Border, W4.RadiusLg).padding(horizontal = 24.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            LucideIcon(Lucide.Bookmark, W4.TextSecondary, size = 30.dp)
        }
        Spacer(Modifier.height(18.dp))
        Text(
            when {
                filtrado -> "Nenhum título com os filtros selecionados."
                aba == AbaLista.ASSISTIR -> "Sua lista está vazia. Na página de um filme ou série, clique em \"Minha lista\"."
                else -> "Nada marcado como assistido ainda."
            },
            color = W4.TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        if (filtrado) {
            Spacer(Modifier.height(16.dp))
            BotaoVidro("Limpar filtros", null, onClick = onLimpar)
        }
    }
}
