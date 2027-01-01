package dev.guisousa.minhatv.desktop.v2

import dev.guisousa.minhatv.data.ContentType
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.ui.LocalNav
import dev.guisousa.minhatv.desktop.ui.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Tela Início do app de Windows no visual do W4LLE para PC (Views.jsx > HomeView):
 * - Banner panorâmico com Ken Burns, degradê à esquerda/embaixo, logo oficial, sinopse e miniaturas 16:9 no canto direito;
 * - Top 10 do Brasil Hoje com números grandes em degradê;
 * - Continue Assistindo com linha de progresso em ciano;
 * - Fileiras temáticas do TMDB com cartões que revelam informações no hover e setas laterais de rolagem.
 */

internal class FileiraDesktop(val titulo: String, val caminho: String, val top10: Boolean = false)

private val FILEIRAS_INICIO = listOf(
    FileiraDesktop("Top 10 do Brasil Hoje", "/trending/all/day", top10 = true),
    FileiraDesktop("Lançamentos", "/movie/now_playing"),
    FileiraDesktop("Filmes em Alta", "/trending/movie/week"),
    FileiraDesktop("Séries em Alta", "/trending/tv/week"),
    FileiraDesktop("Ação e Adrenalina", "/discover/movie?with_genres=28&sort_by=popularity.desc"),
    FileiraDesktop("Para dar Risada", "/discover/movie?with_genres=35&sort_by=popularity.desc"),
    FileiraDesktop("Animações e Família", "/discover/movie?with_genres=16&sort_by=popularity.desc"),
    FileiraDesktop("Filmes com as Melhores Notas", "/movie/top_rated"),
    FileiraDesktop("Séries Aclamadas pela Crítica", "/tv/top_rated"),
)

private const val HERO_INTERVALO_MS = 8_000L
internal val MARGEM_ESQ = 104.dp
internal val MARGEM_DIR = 40.dp

@Composable
fun HomeV2(onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val tmdb = Repository.tmdb
    val abrir = rememberAbrirTitulo(nav)
    val userData by UserLibrary.state.collectAsState()

    if (!tmdb.temChave) {
        onOpacidadeTopo(1f)
        AvisoDesktop(
            "Falta a chave do TMDB neste build.",
            "Rode o app com a variável de ambiente TMDB_KEY para carregar as telas no visual W4LLE.",
        )
        return
    }

    val destaques by produceState<List<TmdbCore.Item>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { tmdb.lista("/trending/all/week") }.getOrDefault(emptyList())
                .filter { it.fundo != null }
                .take(5)
        }
    }

    val lista = rememberLazyListState()
    val opacidade by remember {
        derivedStateOf {
            if (lista.firstVisibleItemIndex > 0) 1f
            else (lista.firstVisibleItemScrollOffset / 360f).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(opacidade) { onOpacidadeTopo(opacidade) }

    val continuar = remember(userData) { Repository.continueWatching().take(20) }

    LazyColumn(
        state = lista,
        modifier = Modifier.fillMaxSize().background(W4.Bg),
        contentPadding = PaddingValues(bottom = 56.dp),
    ) {
        item("hero") {
            val d = destaques
            when {
                d == null -> Box(Modifier.fillMaxWidth().height(640.dp).background(W4.Surface))
                d.isEmpty() -> AvisoDesktop("Não foi possível carregar a tela inicial.", "Confira sua conexão com a internet.")
                else -> HeroDesktop(d, abrir)
            }
        }
        // Top 10 sobe levemente sobre o fim do degradê do banner (como o -mt-16 do W4LLE no PC)
        item(key = FILEIRAS_INICIO[0].caminho) {
            Box(Modifier.offset(y = (-44).dp)) {
                FileiraTmdbDesktop(FILEIRAS_INICIO[0], abrir, topo = 0.dp)
            }
        }
        if (continuar.isNotEmpty()) {
            item("continuar") { ContinuarDesktop(continuar, nav) }
        }
        FILEIRAS_INICIO.drop(1).forEach { f ->
            item(key = f.caminho) { FileiraTmdbDesktop(f, abrir) }
        }
    }
}

// =====================================================================================================================
// Banner panorâmico de desktop (16:9, texto à esquerda + 5 miniaturas à direita)
// =====================================================================================================================

@Composable
private fun HeroDesktop(itens: List<TmdbCore.Item>, abrir: (TmdbCore.Item) -> Unit) {
    var atual by remember { mutableIntStateOf(0) }
    var toques by remember { mutableIntStateOf(0) }
    val progresso = remember { Animatable(0f) }

    LaunchedEffect(atual, toques, itens.size) {
        progresso.snapTo(0f)
        progresso.animateTo(1f, tween(HERO_INTERVALO_MS.toInt(), easing = LinearEasing))
        atual = (atual + 1) % itens.size
    }

    val ken by rememberInfiniteTransition(label = "ken").animateFloat(
        1f, 1.07f, infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Reverse), label = "ken",
    )

    // clipToBounds: o zoom lento (Ken Burns) aumenta a imagem e, sem o corte, ela vazava por baixo do degradê
    Box(Modifier.fillMaxWidth().height(650.dp).clipToBounds().background(W4.Bg)) {
        AnimatedContent(
            targetState = atual,
            transitionSpec = { fadeIn(tween(700)) togetherWith fadeOut(tween(700)) },
            label = "hero_img",
        ) { i ->
            val it = itens[i]
            AsyncImage(
                model = img(it.fundo, "w1280"),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = ken; scaleY = ken },
            )
        }

        // degradês em camadas (topo, esquerda e base) exatamente como o HomeView do W4LLE no PC
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.55f), 0.20f to Color.Transparent),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to W4.Bg.copy(alpha = 0.92f),
                    0.28f to W4.Bg.copy(alpha = 0.62f),
                    0.48f to W4.Bg.copy(alpha = 0.22f),
                    0.68f to Color.Transparent,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.48f to Color.Transparent,
                    0.76f to W4.Bg.copy(alpha = 0.55f),
                    0.94f to W4.Bg.copy(alpha = 0.94f),
                    1f to W4.Bg,
                ),
            ),
        )

        // Bloco de texto e ações à esquerda
        Box(
            Modifier.align(Alignment.BottomStart)
                .padding(start = MARGEM_ESQ, bottom = 84.dp)
                .widthIn(max = 560.dp),
        ) {
            AnimatedContent(
                targetState = atual,
                transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(250)) },
                label = "hero_txt",
            ) { i ->
                HeroConteudoDesktop(itens[i], i + 1, abrir)
            }
        }

        // 5 miniaturas 16:9 no canto inferior direito (a ativa cresce e mostra o progresso do tempo)
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = MARGEM_DIR, bottom = 88.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            itens.forEachIndexed { idx, item ->
                val ativa = idx == atual
                val largura by animateDpAsState(if (ativa) 160.dp else 104.dp, tween(420, easing = W4Ease), label = "thumb_w")
                val hover = remember { MutableInteractionSource() }
                val sob by hover.collectIsHoveredAsState()
                val opacidade by animateFloatAsState(if (ativa || sob) 1f else 0.58f, tween(220), label = "thumb_a")

                Box(
                    Modifier.width(largura).aspectRatio(16f / 9f).clip(W4.RadiusSm)
                        .alpha(opacidade)
                        .background(W4.Surface)
                        .border(1.dp, if (ativa) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.12f), W4.RadiusSm)
                        .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null) { atual = idx; toques++ },
                ) {
                    AsyncImage(img(item.fundo, "w300"), item.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))))
                    if (ativa) {
                        Box(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp).height(3.dp)
                                .clip(W4.Pill).background(Color.White.copy(alpha = 0.25f)),
                        ) {
                            Box(Modifier.fillMaxWidth(progresso.value).fillMaxHeight().background(W4.Action))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroConteudoDesktop(it: TmdbCore.Item, pos: Int, abrir: (TmdbCore.Item) -> Unit) {
    val userData by UserLibrary.state.collectAsState()
    val logo by produceState<String?>(null, it.id) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.logo(it.tipo, it.id) }.getOrNull() }
    }
    val nosso = remember(it.id, it.tipo) { Repository.porTmdb(it.id, it.serie) }
    val naLista = nosso != null && Repository.naLista(nosso, userData.minhaLista)
    var avisoLista by remember(it.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(avisoLista) { if (avisoLista != null) { delay(2200); avisoLista = null } }

    Column(horizontalAlignment = Alignment.Start) {
        Text(
            "EM ALTA · #$pos NA SEMANA", color = W4.TextSecondary, fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp,
        )
        Spacer(Modifier.height(14.dp))
        if (logo != null) {
            AsyncImage(
                model = img(logo, "w500"),
                contentDescription = it.titulo,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier.heightIn(max = 124.dp).widthIn(max = 440.dp),
            )
        } else {
            Text(
                it.titulo, color = W4.Text, fontSize = 46.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-1.2).sp, lineHeight = 50.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 22f)),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (it.nota > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LucideIcon(Lucide.Star, W4.Text, size = 13.dp, preenchido = true)
                    Spacer(Modifier.width(5.dp))
                    Text("%.1f".format(it.nota), color = W4.Text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                }
            }
            it.ano?.let { a ->
                if (it.nota > 0) Text("·", color = W4.TextMuted, fontSize = 14.sp)
                Text(a, color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
            if (it.nota > 0 || it.ano != null) Text("·", color = W4.TextMuted, fontSize = 14.sp)
            Text(if (it.serie) "Série" else "Filme", color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        }
        val generos = it.generos.mapNotNull { g -> TmdbCore.GENEROS[g] }.take(3)
        if (generos.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                generos.forEachIndexed { i, g ->
                    if (i > 0) Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(12.dp).background(Color.White.copy(alpha = 0.3f)))
                    Text(g, color = W4.Text.copy(alpha = 0.9f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (it.sinopse.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(
                it.sinopse, color = W4.TextSecondary, fontSize = 14.5.sp, lineHeight = 22.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 510.dp),
            )
        }
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // igual ao site (heroReleased): quem ainda não estreou mostra "Em breve" no lugar do Assistir
            if (lancado(it.data)) BotaoPrimario("Assistir", Lucide.Play) { abrir(it) } else EmBreve()
            BotaoIconeVidro(Lucide.Info, "Ver detalhes", size = 48.dp) { abrir(it) }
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
            avisoLista?.let { msg ->
                Text(msg, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

// =====================================================================================================================
// Fileiras de desktop com setas laterais e cartões com hover
// =====================================================================================================================

@Composable
internal fun TituloSecaoDesktop(texto: String, topo: Dp = 36.dp) {
    Text(
        texto, color = W4.Text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
        modifier = Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = topo, bottom = 16.dp),
    )
}

@Composable
internal fun FileiraTmdbDesktop(
    f: FileiraDesktop,
    abrir: (TmdbCore.Item) -> Unit,
    topo: Dp = 36.dp,
    onVerTudo: (() -> Unit)? = null, // nas abas Filmes/Séries, leva para a grade completa do gênero
) {
    val itens by produceState<List<TmdbCore.Item>?>(null, f.caminho) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.lista(f.caminho) }.getOrDefault(emptyList()) }
            .filter { it.poster != null }.let { if (f.top10) it.take(10) else it }
    }
    val l = itens
    if (l != null && l.isEmpty()) return

    val hoverRow = remember { MutableInteractionSource() }
    val sobRow by hoverRow.collectIsHoveredAsState()

    Column(Modifier.fillMaxWidth().hoverable(hoverRow)) {
        if (onVerTudo == null) TituloSecaoDesktop(f.titulo, topo = topo)
        else Row(
            Modifier.fillMaxWidth().padding(end = MARGEM_DIR),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TituloSecaoDesktop(f.titulo, topo = topo)
            val hv = remember { MutableInteractionSource() }
            val sobV by hv.collectIsHoveredAsState()
            Row(
                Modifier.padding(top = topo, bottom = 16.dp).hoverable(hv).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = hv, indication = null, onClick = onVerTudo),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Ver tudo", color = if (sobV) W4.Text else W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                LucideIcon(Lucide.ChevronRight, if (sobV) W4.Text else W4.TextSecondary, size = 15.dp)
            }
        }
        CarrosselDesktop(espaco = if (f.top10) 0.dp else 14.dp, sobFileira = sobRow) {
            if (l == null) {
                items(7) {
                    Box(Modifier.width(if (f.top10) 190.dp else 184.dp).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface))
                }
            } else if (f.top10) {
                itemsIndexed(l, key = { _, it -> it.tipo + it.id }) { i, it -> Top10CardDesktop(i + 1, it) { abrir(it) } }
            } else {
                itemsIndexed(l, key = { _, it -> it.tipo + it.id }) { _, it -> PosterDesktop(it) { abrir(it) } }
            }
        }
    }
}

/**
 * Fileira horizontal com as setas laterais que aparecem no hover (igual ao GenericCarousel do W4LLE no PC).
 * Usada no Início, em Filmes/Séries e nos Detalhes, para todo carrossel ter as setas.
 * [sobFileira]: quem chama pode passar o hover da fileira inteira (com o título); senão vale o hover do próprio carrossel.
 */
@Composable
internal fun CarrosselDesktop(espaco: Dp = 14.dp, sobFileira: Boolean? = null, conteudo: LazyListScope.() -> Unit) {
    val rowState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hover = remember { MutableInteractionSource() }
    val sobProprio by hover.collectIsHoveredAsState()
    val sob = sobFileira ?: sobProprio
    Box(Modifier.fillMaxWidth().hoverable(hover)) {
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
            horizontalArrangement = Arrangement.spacedBy(espaco),
            content = conteudo,
        )
        val podeEsq = rowState.firstVisibleItemIndex > 0 || rowState.firstVisibleItemScrollOffset > 20
        val podeDir = rowState.canScrollForward
        androidx.compose.animation.AnimatedVisibility(
            visible = sob && podeEsq,
            enter = fadeIn(tween(180)), exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = MARGEM_ESQ + 8.dp), // fora da barra lateral
        ) {
            BotaoIconeVidro(Lucide.ChevronLeft, "Rolar para a esquerda", size = 42.dp) {
                scope.launch { rowState.animateScrollToItem((rowState.firstVisibleItemIndex - 4).coerceAtLeast(0)) }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = sob && podeDir,
            enter = fadeIn(tween(180)), exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
        ) {
            BotaoIconeVidro(Lucide.ChevronRight, "Rolar para a direita", size = 42.dp) {
                scope.launch { rowState.animateScrollToItem(rowState.firstVisibleItemIndex + 4) }
            }
        }
    }
}

/** Cartão de pôster no PC (MediaCard do W4LLE): 2:3, escala suave no hover e sobreposição com título, nota e ano. */
@Composable
internal fun PosterDesktop(it: TmdbCore.Item, largura: Dp = 184.dp, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val escala by animateFloatAsState(if (sob) 1.04f else 1f, tween(220, easing = W4Ease), label = "card_s")
    val infoAlpha by animateFloatAsState(if (sob) 1f else 0f, tween(200), label = "card_i")

    Box(
        Modifier.width(largura).aspectRatio(2f / 3f)
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, if (sob) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f), W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        AsyncImage(img(it.poster, "w500"), it.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (infoAlpha > 0.01f) {
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().alpha(infoAlpha)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to W4.Bg.copy(alpha = 0.85f),
                            1f to W4.Bg.copy(alpha = 0.98f),
                        ),
                    )
                    .padding(start = 12.dp, end = 12.dp, top = 32.dp, bottom = 12.dp),
            ) {
                Text(it.titulo, color = W4.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (it.nota > 0) {
                        LucideIcon(Lucide.Star, W4.Text, size = 10.dp, preenchido = true)
                        Text("%.1f".format(it.nota), color = W4.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }
                    it.ano?.let { a -> Text(a, color = W4.TextSecondary, fontSize = 11.5.sp) }
                    Text(
                        if (it.serie) "Série" else "Filme", color = W4.TextSecondary, fontSize = 10.sp,
                        modifier = Modifier.clip(W4.Pill).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Top10CardDesktop(numero: Int, it: TmdbCore.Item, onClick: () -> Unit) {
    val antes = if (numero >= 10) 118.dp else 66.dp
    Box(Modifier.padding(start = antes, end = if (numero == 10) 0.dp else 28.dp, bottom = 12.dp).width(176.dp).aspectRatio(2f / 3f)) {
        Text(
            numero.toString(),
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart)
                .layout { medida, restricoes ->
                    val p = medida.measure(restricoes.copy(minWidth = 0, maxWidth = Int.MAX_VALUE))
                    layout(0, 0) { p.place(-p.width + 8.dp.roundToPx(), -p.height + 12.dp.roundToPx()) }
                },
            style = TextStyle(
                fontFamily = W4.Inter, fontWeight = FontWeight.ExtraBold, fontSize = 138.sp, lineHeight = 138.sp,
                letterSpacing = if (numero >= 10) (-8).sp else (-2).sp,
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.50f),
                    0.5f to Color.White.copy(alpha = 0.25f),
                    1f to Color.White.copy(alpha = 0.06f),
                ),
            ),
        )
        PosterDesktop(it, largura = 176.dp, onClick = onClick)
    }
}

/** "T1 : E3" ou "Filme", a linha de baixo do card do site. */
private fun episodioDe(e: Entry): String {
    val p = e.url.split(':')
    val t = e.season ?: p.getOrNull(3)?.toIntOrNull()
    val ep = e.episode ?: p.getOrNull(4)?.toIntOrNull()
    return if (e.type == ContentType.SERIES && t != null && ep != null) "T$t : E$ep" else if (e.type == ContentType.SERIES) "Série" else "Filme"
}

/** Continue Assistindo igual ao do site: imagem deitada, play no meio, "x" para tirar e o episódio embaixo. */
@Composable
internal fun ContinuarDesktop(itens: List<Entry>, nav: Nav, titulo: String = "Continue Assistindo") {
    val abrir = rememberAbrirTitulo(nav)
    TituloSecaoDesktop(titulo)
    CarrosselDesktop(espaco = 16.dp) {
        itemsIndexed(itens, key = { _, e -> e.url }) { _, e ->
            CardContinuar(e, Modifier.animateItem(), onRemover = { Repository.removerDoContinuar(e) }) {
                // fora do catálogo: Detalhes do TMDB, que procura no Fenix ou abre o site
                Repository.itemTmdb(e)?.let(abrir) ?: nav.play(e)
            }
        }
    }
}

/** O fundo do título; o que está fora do catálogo só tem a capa em pé, então pede o fundo ao TMDB. */
@Composable
private fun rememberImagemDeitada(e: Entry): String? {
    val t = Repository.itemTmdb(e) ?: return Repository.imagemDeitada(e)
    return produceState(e.logo, e.url) {
        val fundo = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.detalhes(t.tipo, t.id)?.fundo }.getOrNull() }
        value = img(fundo, "w780") ?: e.logo
    }.value
}

@Composable
private fun CardContinuar(e: Entry, modifier: Modifier, onRemover: () -> Unit, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val escala by animateFloatAsState(if (sob) 1.03f else 1f, tween(220, easing = W4Ease), label = "cont_s")
    Column(
        // o respiro de cima e de baixo é para a escala do hover não ser cortada pela fileira
        modifier.padding(vertical = 6.dp).width(300.dp).graphicsLayer { scaleX = escala; scaleY = escala }
            .clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = if (sob) 0.25f else 0.08f), W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AsyncImage(rememberImagemDeitada(e), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to W4.Bg.copy(alpha = 0.15f), 1f to W4.Bg.copy(alpha = 0.7f))))
            Box(
                Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape)
                    .background(if (sob) Color.White else Color.White.copy(alpha = 0.2f))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.Play, if (sob) W4.Bg else W4.Text, size = 20.dp, preenchido = true) }
            val hoverX = remember { MutableInteractionSource() }
            val sobX by hoverX.collectIsHoveredAsState()
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape)
                    .background(if (sobX) W4.Danger.copy(alpha = 0.8f) else W4.Glass)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .hoverable(hoverX).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = hoverX, indication = null, onClick = onRemover),
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.X, W4.Text, size = 14.dp, traco = 3f, descricao = "Tirar do Continue Assistindo") }
            UserLibrary.fracao(e.url)?.let { frac ->
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(frac.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
            }
        }
        Column(Modifier.padding(12.dp)) {
            Text(e.seriesName ?: e.name, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(episodioDe(e), color = W4.TextMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
internal fun AvisoDesktop(titulo: String, detalhe: String) {
    Column(
        Modifier.fillMaxSize().padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(titulo, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/**
 * Abre um título do TMDB: se está no nosso catálogo, abre a tela dele; senão abre os Detalhes só com o TMDB, que
 * procura no Fenix e, sem fonte, oferece o site (igual ao celular). Antes um título fora do catálogo dava "não disponível".
 */
@Composable
fun rememberAbrirTitulo(nav: Nav): (TmdbCore.Item) -> Unit = remember(nav) {
    { t: TmdbCore.Item -> Repository.porTmdb(t.id, t.serie)?.let { nav.open(it) } ?: nav.openTmdb(t) }
}
