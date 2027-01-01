@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.guisousa.minhatv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Library
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Início da TV no visual W4LLE (igual ao do Windows e do celular): destaque grande que troca sozinho com os
 * títulos em alta da semana, Top 10 do dia, "Continuar assistindo" e as fileiras do catálogo inteiro do TMDB.
 * O que temos no catálogo abre a nossa tela; o resto abre os Detalhes do TMDB (Fenix ou QR Code para o site).
 */

private val FILEIRAS_INICIO_TV = listOf(
    FileiraTmdb("Top 10 do Brasil Hoje", "/trending/all/day", top10 = true),
    FileiraTmdb("Lançamentos", "/movie/now_playing"),
    FileiraTmdb("Filmes em Alta", "/trending/movie/week"),
    FileiraTmdb("Séries em Alta", "/trending/tv/week"),
    FileiraTmdb("Ação e Adrenalina", "/discover/movie?with_genres=28&sort_by=popularity.desc"),
    FileiraTmdb("Para dar Risada", "/discover/movie?with_genres=35&sort_by=popularity.desc"),
    FileiraTmdb("Animações e Família", "/discover/movie?with_genres=16&sort_by=popularity.desc"),
    FileiraTmdb("Filmes com as Melhores Notas", "/movie/top_rated"),
    FileiraTmdb("Séries Aclamadas pela Crítica", "/tv/top_rated"),
)

private const val HERO_INTERVALO_MS = 8_000L
internal val HERO_ALTURA = 470.dp
/** Onde a fileira em foco para: logo abaixo do menu de cima. */
internal val ANCORA_FILEIRA = 60.dp

@Composable
fun HomeTv(lib: Library, nav: Nav) {
    // sem a chave do TMDB (build caseiro): fica o Início antigo, só com o nosso catálogo
    if (!Repository.tmdb.temChave) { HomeScreen(lib, nav); return }

    val destaques by produceState<List<TmdbCore.Item>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.lista("/trending/all/week") }.getOrDefault(emptyList()) }
            .filter { it.fundo != null && it.sinopse.isNotBlank() }.take(5)
    }
    val cont = remember(lib.version) { Repository.continueWatching() }
    val assistir = remember { FocusRequester() }
    val primeiraFileira = remember { FocusRequester() }

    // foco inicial no "Assistir" do destaque (uma vez por abertura do app)
    var temFoco by remember { mutableStateOf(false) }
    val focoLiberado = LocalFocusEnabled.current
    LaunchedEffect(destaques != null) {
        if (!focoLiberado) HomeFocus.done = true
        if (HomeFocus.done || destaques == null) return@LaunchedEffect
        repeat(15) {
            if (temFoco || HomeFocus.done) return@repeat
            runCatching { if (destaques!!.isNotEmpty()) assistir.requestFocus() else primeiraFileira.requestFocus() }
            delay(100)
        }
        if (!temFoco && !HomeFocus.done) HomeFocus.fallback?.invoke()
        HomeFocus.done = true
    }

    val rolagem = androidx.compose.foundation.lazy.rememberLazyListState()
    val escopo = androidx.compose.runtime.rememberCoroutineScope()
    // ▼ na aba do Início: volta ao topo e entra pelo "Assistir" do destaque (ou pela primeira fileira)
    androidx.compose.runtime.DisposableEffect(destaques) {
        HomeFocus.entrar = {
            escopo.launch {
                rolagem.scrollToItem(0)
                repeat(6) {
                    if (temFoco) return@launch
                    runCatching { if (!destaques.isNullOrEmpty()) assistir.requestFocus() else primeiraFileira.requestFocus() }
                    delay(60)
                }
            }
            true
        }
        onDispose { HomeFocus.entrar = null }
    }

    // fileira em foco sobe e fica logo abaixo do menu, inteira: com a rolagem mínima o cartão do Top 10 em foco
    // (que cresce um pouco) ficava cortado na beira de baixo da tela
    val ancora = with(androidx.compose.ui.platform.LocalDensity.current) { ANCORA_FILEIRA.roundToPx() }
    val Ancorada: @Composable (Int, @Composable () -> Unit) -> Unit = { indice, conteudo ->
        // Column: título da seção e capas um embaixo do outro (num Box ficavam sobrepostos)
        androidx.compose.foundation.layout.Column(Modifier.onFocusChanged { f ->
            if (f.hasFocus) escopo.launch { rolagem.animateScrollToItem(indice, -ancora) }
        }) { conteudo() }
    }

    // a rolagem de cima a baixo é só nossa (destaque no topo, fileira abaixo do menu): a rolagem automática do foco
    // brigava com ela e às vezes cancelava a subida até o destaque. As fileiras rolam para os lados por conta própria.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides SemRolagemAutomatica) {
        LazyColumn(
            Modifier.fillMaxSize().background(W4.Bg).onFocusChanged { temFoco = it.hasFocus },
            state = rolagem,
            contentPadding = PaddingValues(bottom = 56.dp),
        ) {
            // foco em qualquer botão do destaque: mostra o destaque inteiro (a rolagem mínima parava nos botões)
            item("hero", contentType = "hero") {
              Box(Modifier.onFocusChanged { if (it.hasFocus && (rolagem.firstVisibleItemIndex != 0 || rolagem.firstVisibleItemScrollOffset != 0)) escopo.launch { rolagem.animateScrollToItem(0) } }) {
                val l = destaques
                when {
                    l == null -> Box(Modifier.fillMaxWidth().height(HERO_ALTURA).background(W4.Surface))
                    l.isEmpty() -> Spacer(Modifier.height(96.dp))
                    else -> HeroTv(l, nav, assistir)
                }
              }
            }
            item(FILEIRAS_INICIO_TV[0].caminho) { Ancorada(1) { FileiraTmdbTv(FILEIRAS_INICIO_TV[0], nav, primeiraFileira) } }
            if (cont.isNotEmpty()) item("continuar") { Ancorada(2) { ContinuarTv(cont, nav) } }
            val base = if (cont.isNotEmpty()) 3 else 2
            FILEIRAS_INICIO_TV.drop(1).forEachIndexed { n, f -> item(f.caminho) { Ancorada(base + n) { FileiraTmdbTv(f, nav) } } }
        }
    }
}

/**
 * Destaque do topo: fundo com zoom lento, logo, nota, sinopse e botões; miniaturas à direita trocam o destaque.
 * Usado no Início e em Filmes/Séries: [rotulo] é o texto ao lado do "EM ALTA" e [prefixo] separa as chaves de foco
 * de cada tela (as abas ficam montadas juntas e o foco que volta dos Detalhes não pode cair no destaque da outra).
 */
@Composable
internal fun HeroTv(
    lista: List<TmdbCore.Item>, nav: Nav, assistir: FocusRequester,
    rotulo: (Int) -> String = { "#${it + 1} NA SEMANA" }, prefixo: String = "hero",
) {
    val context = LocalContext.current
    var idx by rememberSaveable { mutableIntStateOf(0) }
    var pausado by remember { mutableStateOf(false) }
    var focoLista by remember { mutableStateOf(false) }
    val t = lista[idx.coerceIn(lista.indices)]

    // troca sozinho a cada 8 s (parado enquanto uma miniatura está em foco)
    LaunchedEffect(idx, pausado, focoLista) {
        if (pausado || focoLista) return@LaunchedEffect
        delay(HERO_INTERVALO_MS)
        idx = (idx + 1) % lista.size
    }

    Box(Modifier.fillMaxWidth().height(HERO_ALTURA).clipToBounds()) {
        Crossfade(t, animationSpec = tween(700), label = "hero") { item ->
            // Ken Burns: o fundo cresce devagar enquanto o destaque está na tela
            val zoom = remember(item.id) { Animatable(1f) }
            LaunchedEffect(item.id) { zoom.animateTo(1.08f, tween(HERO_INTERVALO_MS.toInt() + 1500, easing = LinearEasing)) }
            AsyncImage(
                img(item.fundo, "w1280"), null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value },
            )
        }
        // degradês: escuro na esquerda (texto) e embaixo (emenda com as fileiras), leve no topo (menu)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to W4.Bg.copy(alpha = 0.95f), 0.45f to W4.Bg.copy(alpha = 0.55f), 0.8f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.55f), 0.22f to Color.Transparent, 0.62f to Color.Transparent, 1f to W4.Bg)))

        Column(Modifier.align(Alignment.BottomStart).padding(start = MARGEM_TV, bottom = 34.dp).width(470.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(W4.Pill).background(W4.Brand).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text("EM ALTA", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Spacer(Modifier.width(8.dp))
                Text(rotulo(idx), color = W4.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
            Spacer(Modifier.height(12.dp))
            LogoOuTitulo(t)
            Spacer(Modifier.height(12.dp))
            MetaTv(t)
            Spacer(Modifier.height(10.dp))
            Text(
                t.sinopse, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(18.dp))
            val nosso = remember(t.id, t.tipo) { Repository.porTmdb(t.id, t.serie) }
            val favs by Repository.favorites.collectAsState()
            val ref = when (nosso) {
                is Show -> Repository.showRef(nosso)
                is Entry -> nosso.url
                else -> null
            }
            // ◀ no primeiro botão não pula para o menu do topo
            Row(
                Modifier.focusGroup().focusProperties { exit = { d -> if (d == FocusDirection.Left) FocusRequester.Cancel else FocusRequester.Default } },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // um botão só que muda de cara (Assistir / Em breve): o foco não se perde quando o destaque troca sozinho
                val saiu = lancado(t.data)
                FocusBox(
                    onClick = {
                        when {
                            !saiu -> abrirTitulo(nav, t)
                            nosso is Entry -> PlaybackQueue.start(context, listOf(nosso), 0)
                            else -> abrirTitulo(nav, t)
                        }
                    },
                    modifier = Modifier.height(46.dp).focusRequester(assistir)
                        .then(if (saiu) Modifier else Modifier.border(1.dp, W4.Border, W4.Pill)),
                    shape = W4.Pill, background = if (saiu) W4.Action else Color.White.copy(alpha = 0.1f),
                    frame = saiu, focusScale = 1.06f, focusKey = "$prefixo:assistir",
                ) { f ->
                    val cor = if (saiu || f) W4.OnAction else W4.TextSecondary
                    Row(Modifier.align(Alignment.Center).padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                        LucideIcon(if (saiu) Lucide.Play else Lucide.Clock, cor, size = 18.dp, preenchido = saiu)
                        Spacer(Modifier.width(9.dp))
                        Text(if (saiu) "Assistir" else "Em breve", color = cor, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                BotaoIconeTv(Lucide.Info, "Mais informações", focusKey = "$prefixo:info") { abrirTitulo(nav, t) }
                if (ref != null) {
                    val naLista = remember(favs, ref) { Repository.isFavorite(ref) }
                    // em foco segura o destaque (o botão some se o próximo título não está no catálogo)
                    BotaoIconeTv(
                        if (naLista) Lucide.Check else Lucide.Plus, "Minha lista", Modifier.onFocusChanged { focoLista = it.isFocused }, focusKey = "$prefixo:lista",
                    ) { toggleFavRef(context, ref) }
                }
            }
        }

        // miniaturas dos destaques: focar uma mostra aquele título; OK escolhe e leva o foco para o "Assistir"
        // (antes o OK abria o título e o ◀ só trocava de miniatura, então para assistir era preciso subir e descer)
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = MARGEM_TV, bottom = 36.dp)
                .onFocusChanged { pausado = it.hasFocus },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            lista.forEachIndexed { i, item ->
                val ativo = i == idx
                FocusBox(
                    onClick = { idx = i; runCatching { assistir.requestFocus() } }, onFocused = { idx = i },
                    frame = true, focusScale = 1.08f, shape = W4.RadiusSm, background = W4.Surface,
                    modifier = Modifier.width(96.dp).aspectRatio(16f / 9f)
                        // ◀ na primeira miniatura vai direto para o "Assistir"
                        .then(if (i == 0) Modifier.focusProperties { left = assistir } else Modifier)
                        .then(if (ativo) Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), W4.RadiusSm) else Modifier),
                    focusKey = "$prefixo:mini:$i",
                ) {
                    AsyncImage(
                        img(item.fundo, "w300"), item.titulo, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (ativo) 1f else 0.55f },
                    )
                }
            }
        }
    }
}

/** Logo oficial do título (do TMDB); sem logo, o nome em letras grandes. */
@Composable
internal fun LogoOuTitulo(t: TmdbCore.Item, alturaMax: androidx.compose.ui.unit.Dp = 96.dp, larguraMax: androidx.compose.ui.unit.Dp = 380.dp) {
    val logo by produceState<String?>(null, t.tipo, t.id) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.logo(t.tipo, t.id) }.getOrNull() }
    }
    var falhou by remember(logo) { mutableStateOf(false) }
    // logo preta ou escura (Duna, por exemplo) some no fundo escuro: nesses casos ela é pintada de branco
    var escura by remember(logo) { mutableStateOf(false) }
    val context = LocalContext.current
    if (logo != null && !falhou) {
        val pedido = remember(logo) {
            // allowHardware(false): a imagem precisa ficar legível para medir o quanto ela é escura
            coil.request.ImageRequest.Builder(context).data(img(logo, "w500")).allowHardware(false).build()
        }
        AsyncImage(
            pedido, t.titulo, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
            onError = { falhou = true },
            onSuccess = { r -> escura = logoEscura(r.result.drawable) },
            colorFilter = if (escura) androidx.compose.ui.graphics.ColorFilter.tint(Color.White) else null,
            modifier = Modifier.heightIn(max = alturaMax).widthIn(max = larguraMax),
        )
    } else {
        Text(
            t.titulo, color = W4.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = W4.Inter, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
        )
    }
}

/** Não rola sozinho para mostrar o que ganhou foco (o Início rola por conta própria). */
internal object SemRolagemAutomatica : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Brilho médio dos pontos visíveis da logo (amostra em grade): abaixo de ~0,22 ela não aparece no fundo escuro. */
private fun logoEscura(d: android.graphics.drawable.Drawable): Boolean = runCatching {
    val b = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return false
    var soma = 0.0; var n = 0
    val passoX = (b.width / 48).coerceAtLeast(1); val passoY = (b.height / 24).coerceAtLeast(1)
    for (y in 0 until b.height step passoY) for (x in 0 until b.width step passoX) {
        val c = b.getPixel(x, y)
        if (android.graphics.Color.alpha(c) < 128) continue
        soma += (0.2126 * android.graphics.Color.red(c) + 0.7152 * android.graphics.Color.green(c) + 0.0722 * android.graphics.Color.blue(c)) / 255.0
        n++
    }
    n > 0 && soma / n < 0.22
}.getOrDefault(false)

/** "★ 7,8 · 2025 · Série · Ação, Drama" */
@Composable
internal fun MetaTv(t: TmdbCore.Item) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (t.nota > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LucideIcon(Lucide.Star, Color(0xFFFACC15), size = 13.dp, preenchido = true)
                Spacer(Modifier.width(4.dp))
                Text("%.1f".format(t.nota), color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        val partes = listOfNotNull(
            t.ano, if (t.serie) "Série" else "Filme",
            t.generos.mapNotNull { TmdbCore.GENEROS[it] }.take(2).joinToString(", ").ifBlank { null },
        )
        partes.forEachIndexed { i, p ->
            if (i > 0 || t.nota > 0) Text("·", color = W4.TextMuted, fontSize = 13.sp)
            Text(p, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** "Continuar assistindo": o que você começou, com a barrinha do quanto já viu. */
@Composable
internal fun ContinuarTv(cont: List<Entry>, nav: Nav, prefixo: String = "cont") {
    val context = LocalContext.current
    TituloSecaoTv("Continuar assistindo")
    val nossos = remember(cont) { cont.filter { Repository.itemTmdb(it) == null } }
    FileiraTv {
        items(cont.size, key = { cont[it].url }) { i ->
            val e = cont[i]
            Box(Modifier.width(128.dp)) {
                PosterCard(
                    e.name, e.logo, key = "$prefixo:${e.url}", progress = Repository.progress(e.url) ?: 0f,
                    tmdbTitle = e.seriesName ?: e.name, tv = e.type == ContentType.SERIES,
                    // fora do catálogo: Detalhes do TMDB, que procura no Fenix ou mostra o QR Code do site
                    onClick = { Repository.itemTmdb(e)?.let { abrirTitulo(nav, it) } ?: PlaybackQueue.start(context, nossos, nossos.indexOf(e)) },
                )
            }
        }
    }
}
