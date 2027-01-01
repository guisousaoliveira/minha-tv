package dev.guisousa.badwolf.mobile.v2

import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.LocalStore
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.R
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.badwolf.mobile.ui.Nav
import dev.guisousa.minhatv.core.FontesWeb
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fileiras da tela Início, as mesmas do W4LLE (Views.jsx > HomeView), na mesma ordem. */
internal class Fileira(val titulo: String, val caminho: String, val top10: Boolean = false, val genero: Int? = null)

private val FILEIRAS = listOf(
    Fileira("Top 10 do Brasil Hoje", "/trending/all/day", top10 = true),
    Fileira("Lançamentos", "/movie/now_playing"),
    Fileira("Filmes em Alta", "/trending/movie/week"),
    Fileira("Séries em Alta", "/trending/tv/week"),
    Fileira("Ação e Adrenalina", "/discover/movie?with_genres=28&sort_by=popularity.desc"),
    Fileira("Para dar Risada", "/discover/movie?with_genres=35&sort_by=popularity.desc"),
    Fileira("Animações e Família", "/discover/movie?with_genres=16&sort_by=popularity.desc"),
    Fileira("Filmes com as Melhores Notas", "/movie/top_rated"),
    Fileira("Séries Aclamadas pela Crítica", "/tv/top_rated"),
)

private const val HERO_INTERVALO_MS = 8_000L

/** Início no visual do W4LLE: banner rotativo com a logo do título, Top 10 e fileiras do TMDB. */
@Composable
fun HomeV2(nav: Nav, onSearch: () -> Unit, onConta: () -> Unit) {
    val tmdb = Repository.tmdb
    val abrir = rememberAbrirTitulo(nav)
    if (!tmdb.temChave) {
        Aviso("Falta a chave do TMDB neste build.", "O app Beta precisa dela para montar as telas.")
        return
    }
    val destaques by produceState<List<TmdbCore.Item>?>(null) {
        value = withContext(Dispatchers.IO) {
            tmdb.lista("/trending/all/week").filter { it.fundo != null && it.poster != null }.take(5)
        }
    }
    val lista = rememberLazyListState()
    val opacidadeTopo by remember { derivedStateOf { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 400f).coerceIn(0f, 1f) } }
    // refaz a fileira ao voltar do player, ao tirar um título e quando a conta traz algo de outro aparelho
    val versao by LocalStore.recentsVersion.collectAsState()
    val continuar = remember(versao) { Repository.continueWatching().take(20) }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(state = lista, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                val d = destaques
                when {
                    d == null -> Box(Modifier.fillMaxWidth().height(alturaHero()).background(W4.Surface))
                    d.isEmpty() -> Aviso("Não foi possível carregar a tela inicial.", "Confira a internet.")
                    else -> Hero(d, abrir)
                }
            }
            // mesma ordem do HomeView do site: o Top 10 vem logo abaixo do banner, antes do Continue Assistindo
            item(key = FILEIRAS[0].caminho) { FileiraTmdb(FILEIRAS[0], abrir) }
            if (continuar.isNotEmpty()) item { ContinuarAssistindo(continuar) }
            FILEIRAS.drop(1).forEach { f -> item(key = f.caminho) { FileiraTmdb(f, abrir) } }
        }
        Topo(opacidadeTopo, onSearch, onConta)
    }
}

@Composable
internal fun alturaHero() = (LocalConfiguration.current.screenHeightDp * 0.72f).dp

// ---------------------------------------------------------------------------------------------------------------------
// Topo de vidro (logo, busca, conta), transparente sobre o banner e fosco depois de rolar
// ---------------------------------------------------------------------------------------------------------------------

@Composable
internal fun Topo(opacidade: Float, onSearch: () -> Unit, onConta: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            // o Android não desfoca o que passa por trás como o backdrop-filter do site; com o vidro claro o botão
            // branco aparecia nítido atrás do topo, então o fundo fica quase opaco depois de rolar
            .background(W4.Bg.copy(alpha = 0.94f * opacidade))
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(R.drawable.logo_lobo_vazado, null, Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Text("BAD WOLF", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, letterSpacing = (-0.3).sp, color = W4.Text)
        }
        Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoIcone(Lucide.Search, "Buscar", onSearch)
            BotaoIcone(Lucide.User, "Conta e ajustes", onConta)
        }
    }
}

@Composable
private fun BotaoIcone(icone: List<String>, descricao: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(W4.Glass).border(1.dp, W4.Border, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, W4.Text, size = 19.dp, descricao = descricao) }
}

// ---------------------------------------------------------------------------------------------------------------------
// Banner rotativo
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun Hero(itens: List<TmdbCore.Item>, abrir: (TmdbCore.Item) -> Unit) {
    var atual by rememberSaveable { mutableIntStateOf(0) }
    var toques by remember { mutableIntStateOf(0) } // reinicia o tempo quando a pessoa troca na mão
    LaunchedEffect(atual, toques, itens.size) {
        delay(HERO_INTERVALO_MS)
        atual = (atual + 1) % itens.size
    }
    val altura = alturaHero()
    val ken by rememberInfiniteTransition(label = "ken").animateFloat(
        1f, 1.08f, infiniteRepeatable(tween(20_000, easing = LinearEasing), RepeatMode.Reverse), label = "ken",
    )
    Box(
        Modifier.fillMaxWidth().height(altura).pointerInput(itens.size) {
            var arrasto = 0f
            detectHorizontalDragGestures(
                onDragStart = { arrasto = 0f },
                onDragEnd = {
                    if (arrasto < -60) { atual = (atual + 1) % itens.size; toques++ }
                    if (arrasto > 60) { atual = (atual - 1 + itens.size) % itens.size; toques++ }
                },
            ) { _, d -> arrasto += d }
        },
    ) {
        AnimatedContent(atual, transitionSpec = { fadeIn(tween(700)) togetherWith fadeOut(tween(700)) }, label = "hero") { i ->
            val it = itens[i]
            // pôster sem o título escrito, para não repetir o nome embaixo da logo; espera a resposta antes de
            // mostrar, senão a imagem trocaria na frente da pessoa (sem pôster limpo, fica o normal)
            val imagem by produceState<String?>(null, it.id) {
                value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.posterSemTexto(it.tipo, it.id) }.getOrNull() } ?: it.poster
            }
            // a imagem some aos poucos embaixo (como o .hero-fade-mobile do site), sem corte seco no preto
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
        // escurece em cima (atrás do topo) e embaixo (atrás do texto), igual ao gradiente do W4LLE no celular
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.55f), 0.22f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.38f to Color.Transparent, 0.7f to W4.Bg.copy(alpha = 0.5f), 1f to W4.Bg.copy(alpha = 0.85f))))

        // texto, botões e pontinhos num bloco só, a 6% do fim do banner (como o site no celular)
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = altura * 0.06f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(atual, transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(300)) }, label = "texto") { i ->
                HeroTexto(itens[i], "EM ALTA · #${i + 1} NA SEMANA", abrir)
            }
            Pontos(itens.size, atual) { atual = it; toques++ }
        }
    }
}

@Composable
internal fun HeroTexto(it: TmdbCore.Item, rotulo: String, abrir: (TmdbCore.Item) -> Unit) {
    val context = LocalContext.current
    val logo by produceState<String?>(null, it.id) { value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.logo(it.tipo, it.id) }.getOrNull() } }
    val favs by Repository.favorites.collectAsState()
    val nosso = remember(it.id, it.tipo) { Repository.porTmdb(it.id, it.serie) }
    val naLista = nosso != null && Repository.naLista(nosso, favs)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            rotulo, color = W4.TextSecondary, fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (logo != null) {
            AsyncImage(
                img(logo, "w500"), it.titulo, contentScale = ContentScale.Fit,
                modifier = Modifier.height(72.dp).fillMaxWidth(0.8f),
            )
        } else {
            Text(
                it.titulo, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, lineHeight = 34.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 18f)),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (it.nota > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LucideIcon(Lucide.Star, W4.Text, size = 12.dp, preenchido = true)
                    Spacer(Modifier.width(4.dp))
                    Text("%.1f".format(it.nota), color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            // "·" só entre itens (sem nota, a linha não começa com um ponto solto)
            it.ano?.let { a -> if (it.nota > 0) Ponto(); Text(a, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            if (it.nota > 0 || it.ano != null) Ponto()
            Text(if (it.serie) "Série" else "Filme", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        val generos = it.generos.mapNotNull { g -> TmdbCore.GENEROS[g] }.take(3)
        if (generos.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                generos.forEachIndexed { i, g ->
                    if (i > 0) Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(12.dp).background(Color.White.copy(alpha = 0.3f)))
                    Text(g, color = W4.Text.copy(alpha = 0.9f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // no celular o site usa: Assistir ocupando a largura toda e, embaixo, dois botões redondos (Detalhes e Minha lista)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.widthIn(max = 340.dp).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // igual ao site (heroReleased): quem ainda não estreou mostra "Em breve" no lugar do Assistir
            val hoje = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
            if (it.data != null && it.data!!.take(10) > hoje) EmBreve(Modifier.fillMaxWidth(), compacto = true)
            else BotaoPrimario("Assistir", Lucide.Play, Modifier.fillMaxWidth(), compacto = true) { abrir(it) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BotaoRedondo(Lucide.Info, "Ver detalhes") { abrir(it) }
                BotaoRedondo(if (naLista) Lucide.Check else Lucide.Plus, if (naLista) "Remover da Minha lista" else "Adicionar à Minha lista") {
                    if (nosso == null) Toast.makeText(context, "Este título não está disponível no catálogo.", Toast.LENGTH_SHORT).show()
                    else {
                        val agora = Repository.alternarLista(nosso)
                        Toast.makeText(context, if (agora) "Adicionado à Minha lista" else "Removido da Minha lista", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}

/** .btn-icon do site: redondo, vidro claro (branco 8%) com borda. */
@Composable
fun BotaoRedondo(icone: List<String>, descricao: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, W4.Text, size = 18.dp, descricao = descricao) }
}

@Composable
internal fun Ponto() = Text("·", color = W4.TextMuted, fontSize = 13.sp)

@Composable
private fun Pontos(total: Int, atual: Int, onClick: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(total) { i ->
            // o ativo estica (5 → 28) em 420 ms, como o "duration-slow" do site
            val largura by animateDpAsState(if (i == atual) 28.dp else 5.dp, tween(420, easing = W4Ease), label = "ponto")
            Box(Modifier.clip(W4.Pill).clickable { onClick(i) }.padding(4.dp)) {
                Box(
                    Modifier.height(5.dp).width(largura).clip(W4.Pill)
                        .background(if (i == atual) W4.Text else W4.Text.copy(alpha = 0.35f)),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Botões (.btn-primary e .btn-glass do site)
// ---------------------------------------------------------------------------------------------------------------------

@Composable
fun BotaoPrimario(texto: String, icone: List<String>?, modifier: Modifier = Modifier, compacto: Boolean = false, onClick: () -> Unit) {
    // compacto = tamanho do site no celular (h-11, texto 14, ícone 16)
    Row(
        modifier.height(if (compacto) 44.dp else 48.dp).clip(W4.Pill).background(W4.Action).clickable(onClick = onClick)
            .padding(horizontal = if (compacto) 20.dp else 22.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let { LucideIcon(it, W4.OnAction, size = if (compacto) 16.dp else 18.dp, preenchido = it === Lucide.Play); Spacer(Modifier.width(8.dp)) }
        Text(texto, color = W4.OnAction, fontSize = if (compacto) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun BotaoVidro(texto: String, icone: List<String>?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let { LucideIcon(it, W4.Text, size = 17.dp); Spacer(Modifier.width(7.dp)) }
        Text(texto, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Fileiras
// ---------------------------------------------------------------------------------------------------------------------

@Composable
internal fun TituloSecao(texto: String, topo: androidx.compose.ui.unit.Dp = 32.dp, onVerTudo: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = topo, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // .section-title do site no celular: 18px, semibold, tracking-tight
        Text(
            texto, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        // "Ver tudo" do GenericCarousel do site: leva pra grade completa daquele gênero
        if (onVerTudo != null) {
            Row(Modifier.clip(W4.Pill).clickable(onClick = onVerTudo).padding(start = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ver tudo", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                LucideIcon(Lucide.ChevronRight, W4.TextSecondary, size = 16.dp)
            }
        }
    }
}

@Composable
internal fun FileiraTmdb(f: Fileira, abrir: (TmdbCore.Item) -> Unit, onVerTudo: (() -> Unit)? = null) {
    val itens by produceState<List<TmdbCore.Item>?>(null, f.caminho) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.lista(f.caminho) }.getOrDefault(emptyList()) }
            .filter { it.poster != null }.let { if (f.top10) it.take(10) else it }
    }
    val l = itens
    if (l != null && l.isEmpty()) return
    // logo abaixo do banner o site deixa só o mt-2; as outras fileiras ficam mais espaçadas
    TituloSecao(f.titulo, topo = if (f.top10) 8.dp else 32.dp, onVerTudo = onVerTudo)
    // pôster de 130 com 10 de espaço e 16 de margem, como o MediaCarousel do site no celular
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(if (f.top10) 0.dp else 10.dp)) {
        if (l == null) {
            items(6) { Box(Modifier.width(if (f.top10) 160.dp else 130.dp).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) }
        } else if (f.top10) {
            itemsIndexed(l, key = { _, it -> it.tipo + it.id }) { i, it -> Top10Card(i + 1, it) { abrir(it) } }
        } else {
            itemsIndexed(l, key = { _, it -> it.tipo + it.id }) { _, it -> Poster(it) { abrir(it) } }
        }
    }
}

@Composable
internal fun Poster(it: TmdbCore.Item, largura: androidx.compose.ui.unit.Dp? = 130.dp, onClick: () -> Unit) {
    Box(
        (if (largura != null) Modifier.width(largura) else Modifier.fillMaxWidth()).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd).clickable(onClick = onClick),
    ) {
        AsyncImage(img(it.poster, "w342"), it.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/**
 * Top 10 como o Top10Carousel do site no celular: pôster de 160 e, à esquerda, o número de 110 preenchido com
 * degradê branco (50% → 6%), sem contorno, encostando no pôster. 52 de espaço antes (90 no 10) e 25 depois.
 */
@Composable
private fun Top10Card(numero: Int, it: TmdbCore.Item, onClick: () -> Unit) {
    val antes = if (numero >= 10) 90.dp else 52.dp
    Box(Modifier.padding(start = antes, end = if (numero == 10) 0.dp else 25.dp, bottom = 10.dp).width(160.dp).aspectRatio(2f / 3f)) {
        Text(
            numero.toString(),
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart)
                .layout { medida, restricoes ->
                    // ancorado pela direita: o fim do número fica 6 dp dentro do pôster e 10 dp abaixo dele
                    val p = medida.measure(restricoes.copy(minWidth = 0, maxWidth = Int.MAX_VALUE))
                    layout(0, 0) { p.place(-p.width + 6.dp.roundToPx(), -p.height + 10.dp.roundToPx()) }
                },
            style = TextStyle(
                fontFamily = W4.Inter, fontWeight = FontWeight.ExtraBold, fontSize = 110.sp, lineHeight = 110.sp,
                letterSpacing = if (numero >= 10) (-6).sp else (-2).sp,
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.5f), 0.5f to Color.White.copy(alpha = 0.25f), 1f to Color.White.copy(alpha = 0.06f),
                ),
            ),
        )
        Poster(it, 160.dp, onClick)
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
internal fun ContinuarAssistindo(itens: List<Entry>, titulo: String = "Continue Assistindo") {
    val context = LocalContext.current
    val assistirWeb = rememberAssistirWeb(aviso = false)
    val abrirWeb = rememberAbrirWeb(aviso = false)
    TituloSecao(titulo)
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(itens, key = { _, e -> e.url }) { i, e ->
            Column(
                Modifier.animateItem().width(240.dp).clip(W4.RadiusMd).background(W4.Surface)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), W4.RadiusMd)
                    .clickable {
                        // o que não está no catálogo toca por outra tela, e fica fora da fila do player
                        val parou = Repository.parouNaWeb(e)
                        if (FontesWeb.ehWeb(e.url)) assistirWeb(e)
                        else if (parou != null) abrirWeb(parou.first, e, parou.second)
                        else PlaybackQueue.start(context, itens.filterNot { FontesWeb.ehWeb(it.url) }, itens.take(i).count { !FontesWeb.ehWeb(it.url) })
                    },
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    AsyncImage(rememberImagemDeitada(e), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to W4.Bg.copy(alpha = 0.15f), 1f to W4.Bg.copy(alpha = 0.7f))))
                    Box(
                        Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))
                            .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { LucideIcon(Lucide.Play, W4.Text, size = 20.dp, preenchido = true) }
                    // o alvo do dedo (44dp) é maior que o botão desenhado, para não abrir o filme sem querer
                    Box(
                        Modifier.align(Alignment.TopEnd).size(44.dp).clickable { Repository.removerDoContinuar(e) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(W4.Glass).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { LucideIcon(Lucide.X, W4.Text, size = 14.dp, traco = 3f, descricao = "Tirar do Continue Assistindo") }
                    }
                    Repository.progress(e.url)?.let { frac ->
                        // a linha fina de progresso é um dos 2 lugares do cyan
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
    }
}

/** A imagem deitada do card. Fora do catálogo ela é buscada no TMDB; até chegar (ou sem internet), fica a capa. */
@Composable
private fun rememberImagemDeitada(e: Entry): String? {
    val web = FontesWeb.tituloDe(e.url) ?: return Repository.imagemDeitada(e)
    return produceState(e.logo, e.url) {
        val fundo = withContext(Dispatchers.IO) {
            runCatching { Repository.tmdb.detalhes(if (web.serie) "tv" else "movie", web.tmdb)?.fundo }.getOrNull()
        }
        value = TmdbCore.img(fundo, "w780") ?: e.logo
    }.value
}

@Composable
internal fun Aviso(texto: String, detalhe: String) {
    Column(Modifier.fillMaxWidth().padding(32.dp).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(80.dp))
        Text(texto, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Abrir um título do TMDB: nosso catálogo, senão os Detalhes do TMDB (que procuram no Fenix ou mandam ao site)
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Todo título abre os Detalhes. Se está no nosso catálogo, a tela de sempre; se não, [DetalhesTmdbV2], que procura
 * no Fenix e, se não achar, oferece assistir no site W4LLE TV. Antes o filme tocava direto (sem mostrar a sinopse) ou
 * aparecia "Título não disponível".
 */
@Composable
fun rememberAbrirTitulo(nav: Nav): (TmdbCore.Item) -> Unit = remember(nav) {
    { t: TmdbCore.Item -> Repository.porTmdb(t.id, t.serie)?.let { nav.open(it) } ?: nav.openTmdb(t) }
}
