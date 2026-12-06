package dev.guisousa.badwolf.mobile.v2

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fileiras da tela Início, as mesmas do W4LLE (Views.jsx > HomeView), na mesma ordem. */
private class Fileira(val titulo: String, val caminho: String, val top10: Boolean = false)

private val FILEIRAS = listOf(
    Fileira("Top 10 hoje", "/trending/all/day", top10 = true),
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
    val continuar = remember { Repository.continueWatching().take(20) }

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
            if (continuar.isNotEmpty()) item { ContinuarAssistindo(continuar) }
            FILEIRAS.forEach { f -> item(key = f.caminho) { FileiraTmdb(f, abrir) } }
        }
        Topo(opacidadeTopo, onSearch, onConta)
    }
}

@Composable
private fun alturaHero() = (LocalConfiguration.current.screenHeightDp * 0.72f).dp

// ---------------------------------------------------------------------------------------------------------------------
// Topo de vidro (logo, busca, conta), transparente sobre o banner e fosco depois de rolar
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun Topo(opacidade: Float, onSearch: () -> Unit, onConta: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .background(W4.Glass.copy(alpha = W4.Glass.alpha * opacidade))
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(R.drawable.logo_lobo, null, Modifier.size(28.dp))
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
            // a imagem some aos poucos embaixo (como o .hero-fade-mobile do site), sem corte seco no preto
            AsyncImage(
                img(it.poster, "w780"), null,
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

        AnimatedContent(atual, Modifier.align(Alignment.BottomCenter), transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(300)) }, label = "texto") { i ->
            HeroTexto(itens[i], i, abrir)
        }
        Pontos(itens.size, atual, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) { atual = it; toques++ }
    }
}

@Composable
private fun HeroTexto(it: TmdbCore.Item, posicao: Int, abrir: (TmdbCore.Item) -> Unit) {
    val context = LocalContext.current
    val logo by produceState<String?>(null, it.id) { value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.logo(it.tipo, it.id) }.getOrNull() } }
    val favs by Repository.favorites.collectAsState()
    val nosso = remember(it.id, it.tipo) { Repository.porTmdb(it.id, it.serie) }
    val naLista = nosso != null && Repository.naLista(nosso, favs)
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "EM ALTA · #${posicao + 1} NA SEMANA", color = W4.TextSecondary, fontSize = 11.sp,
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
        Spacer(Modifier.height(18.dp))
        Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BotaoPrimario("Assistir", Lucide.Play, Modifier.fillMaxWidth()) { abrir(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BotaoVidro(if (naLista) "Na lista" else "Minha lista", if (naLista) Lucide.Check else Lucide.Plus, Modifier.weight(1f)) {
                    if (nosso == null) Toast.makeText(context, "Este título não está disponível no catálogo.", Toast.LENGTH_SHORT).show()
                    else {
                        val agora = Repository.alternarLista(nosso)
                        Toast.makeText(context, if (agora) "Adicionado à Minha lista" else "Removido da Minha lista", Toast.LENGTH_SHORT).show()
                    }
                }
                BotaoVidro("Detalhes", Lucide.Info, Modifier.weight(1f)) { abrir(it) }
            }
        }
    }
}

@Composable
private fun Ponto() = Text("·", color = W4.TextMuted, fontSize = 13.sp)

@Composable
private fun Pontos(total: Int, atual: Int, modifier: Modifier, onClick: (Int) -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            Box(
                Modifier.height(4.dp).width(if (i == atual) 18.dp else 6.dp).clip(W4.Pill)
                    .background(if (i == atual) W4.Text else W4.Text.copy(alpha = 0.3f)).clickable { onClick(i) },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Botões (.btn-primary e .btn-glass do site)
// ---------------------------------------------------------------------------------------------------------------------

@Composable
fun BotaoPrimario(texto: String, icone: List<String>?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).clip(W4.Pill).background(W4.Action).clickable(onClick = onClick).padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let { LucideIcon(it, W4.OnAction, size = 18.dp, preenchido = it === Lucide.Play); Spacer(Modifier.width(8.dp)) }
        Text(texto, color = W4.OnAction, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
private fun TituloSecao(texto: String) {
    Text(
        texto, color = W4.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
    )
}

@Composable
private fun FileiraTmdb(f: Fileira, abrir: (TmdbCore.Item) -> Unit) {
    val itens by produceState<List<TmdbCore.Item>?>(null, f.caminho) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.lista(f.caminho) }.getOrDefault(emptyList()) }
            .filter { it.poster != null }.let { if (f.top10) it.take(10) else it }
    }
    val l = itens
    if (l != null && l.isEmpty()) return
    TituloSecao(f.titulo)
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(if (f.top10) 4.dp else 10.dp)) {
        if (l == null) {
            items(6) { Box(Modifier.width(112.dp).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) }
        } else if (f.top10) {
            itemsIndexed(l, key = { _, it -> it.tipo + it.id }) { i, it -> Top10Card(i + 1, it) { abrir(it) } }
        } else {
            itemsIndexed(l, key = { _, it -> it.tipo + it.id }) { _, it -> Poster(it) { abrir(it) } }
        }
    }
}

@Composable
private fun Poster(it: TmdbCore.Item, largura: androidx.compose.ui.unit.Dp = 112.dp, onClick: () -> Unit) {
    Box(
        Modifier.width(largura).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd).clickable(onClick = onClick),
    ) {
        AsyncImage(img(it.poster, "w342"), it.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Top 10: número grande vazado atrás do pôster, como o Top10Carousel do site. */
@Composable
private fun Top10Card(numero: Int, it: TmdbCore.Item, onClick: () -> Unit) {
    Box(Modifier.width(if (numero == 10) 176.dp else 150.dp).height(168.dp)) {
        Text(
            numero.toString(),
            modifier = Modifier.align(Alignment.BottomStart).offset(y = 18.dp),
            style = TextStyle(
                fontFamily = W4.Inter, fontWeight = FontWeight.ExtraBold, fontSize = 128.sp, letterSpacing = (-8).sp,
                color = W4.Bg, drawStyle = Stroke(width = 5f),
            ),
            color = W4.TextMuted,
        )
        Box(Modifier.align(Alignment.BottomEnd)) { Poster(it, 106.dp, onClick) }
    }
}

@Composable
private fun ContinuarAssistindo(itens: List<Entry>) {
    val context = LocalContext.current
    TituloSecao("Continue Assistindo")
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(itens, key = { _, e -> e.url }) { i, e ->
            val pos = Repository.getResume(e.url)
            val dur = Repository.getDuration(e.url)
            Column(Modifier.width(112.dp).clickable { PlaybackQueue.start(context, itens, i) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) {
                    AsyncImage(e.logo, e.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (dur > 0) {
                        // a linha fina de progresso é um dos 2 lugares do cyan
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((pos.toFloat() / dur).coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(e.seriesName ?: e.name, color = W4.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Aviso(texto: String, detalhe: String) {
    Column(Modifier.fillMaxWidth().padding(32.dp).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(80.dp))
        Text(texto, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Abrir um título do TMDB: nosso catálogo, depois o Fenix, senão "Título não disponível"
// ---------------------------------------------------------------------------------------------------------------------

@Composable
fun rememberAbrirTitulo(nav: Nav): (TmdbCore.Item) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var indisponivel by remember { mutableStateOf<TmdbCore.Item?>(null) }
    var procurando by remember { mutableStateOf(false) }
    indisponivel?.let { t ->
        AlertDialog(
            onDismissRequest = { indisponivel = null },
            containerColor = W4.Surface,
            title = { Text("Título não disponível", color = W4.Text, fontWeight = FontWeight.Bold) },
            text = { Text("Não achamos \"${t.titulo}\" no nosso catálogo nem nas fontes extras agora. Tente de novo mais tarde.", color = W4.TextSecondary) },
            confirmButton = { TextButton(onClick = { indisponivel = null }) { Text("Ok", color = W4.Text, fontWeight = FontWeight.SemiBold) } },
        )
    }
    return remember(nav) {
        { t: TmdbCore.Item ->
            val nosso = Repository.porTmdb(t.id, t.serie)
            when {
                nosso != null -> nav.open(nosso)
                procurando -> Unit
                t.serie -> indisponivel = t
                else -> {
                    procurando = true
                    scope.launch {
                        val extra = withContext(Dispatchers.IO) { Repository.fenixFilme(t.id, t.titulo, img(t.poster, "w342")) }
                        procurando = false
                        if (extra.isNotEmpty()) PlaybackQueue.start(context, extra.take(1), 0) else indisponivel = t
                    }
                }
            }
        }
    }
}
