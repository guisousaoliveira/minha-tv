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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Detalhes no visual W4LLE para a TV. Título fora do nosso catálogo: filme lançado procura fontes no Fenix;
 * sem fonte (ou série), a TV não abre navegador, então mostra "Não disponível na TV" com um QR Code do
 * endereço no site — a pessoa aponta a câmera do celular e assiste por lá.
 */

/** Imagem do TMDB: aceita endereço completo (ficha do catálogo) ou só o caminho ("/abc.jpg" ou "abc.jpg"). */
internal fun urlImagemTv(f: String?, tamanho: String): String? = when {
    f.isNullOrBlank() -> null
    f.startsWith("http") -> f
    f.startsWith("/") -> img(f, tamanho)
    else -> img("/$f", tamanho)
}

internal const val SITE_W4LLE = "https://w4lle-tv.vercel.app"

internal fun enderecoSite(t: TmdbCore.Item): String =
    if (t.serie) "$SITE_W4LLE/streaming/detalhes/tv/${t.id}" else "$SITE_W4LLE/streaming/assistir/movie/${t.id}"

@Composable
internal fun rememberDetalhesTmdb(tipo: String, id: Long?): TmdbCore.Detalhes? {
    val d by produceState<TmdbCore.Detalhes?>(null, tipo, id) {
        if (id != null) value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.detalhes(tipo, id) }.getOrNull() }
    }
    return d
}

@Composable
fun DetalhesTmdbTv(t: TmdbCore.Item, nav: Nav) {
    val context = LocalContext.current
    val d = rememberDetalhesTmdb(t.tipo, t.id)
    val estreia = d?.data ?: t.data
    val lancado = lancado(estreia)
    // série fora do catálogo: o Fenix só tem filmes, então vai direto para o QR Code
    val fenix by produceState<List<Entry>?>(if (!t.serie && lancado) null else emptyList(), t.id) {
        if (!t.serie && lancado) value = withContext(Dispatchers.IO) {
            runCatching { Repository.fenixFilme(t.id, t.titulo, img(t.poster, "w342")) }.getOrDefault(emptyList())
        }
    }
    val primeiro = remember { FocusRequester() }
    LaunchedEffect(fenix != null) {
        repeat(10) { runCatching { primeiro.requestFocus() }; delay(80) }
    }

    TelaDetalhesTv(fundo = d?.fundo ?: t.fundo) {
        item("topo") {
            Column(Modifier.topoDetalhesTv().padding(start = MARGEM_TV, end = MARGEM_TV, top = 150.dp).width(560.dp)) {
                LogoOuTitulo(t, alturaMax = 110.dp, larguraMax = 420.dp)
                Spacer(Modifier.height(14.dp))
                FichaTv(d, t)
                Spacer(Modifier.height(12.dp))
                val sinopse = d?.sinopse?.ifBlank { null } ?: t.sinopse
                if (sinopse.isNotBlank()) {
                    Text(sinopse, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(20.dp))
                val achou = fenix
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        !lancado -> {
                            EmBreveTv()
                            // sem botão nenhum a tela ficaria sem foco: o trailer ou o elenco recebem
                        }
                        achou == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Spinner(18.dp); Spacer(Modifier.width(10.dp))
                            Text("Procurando onde assistir…", color = W4.TextSecondary, fontSize = 14.sp)
                        }
                        achou.isNotEmpty() -> {
                            BotaoPrimarioTv("Assistir", Lucide.Play, Modifier.focusRequester(primeiro)) {
                                PlaybackQueue.start(context, listOf(achou.first()), 0)
                            }
                            achou.first().quality?.let { q -> Text(q, color = W4.TextMuted, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
        if (lancado && fenix?.isEmpty() == true) {
            item("qr") { NaoDisponivelTv(t) }
        }
        secoesTmdbTv(d, nav, if (!lancado || fenix?.isEmpty() == true) primeiro else null)
    }
}

/**
 * Volta a lista para o topo. O topo (logo, ficha, botões) usa ao receber o foco: a rolagem mínima só garante
 * o botão na tela, então ao subir das fileiras o logo ficava escondido atrás do menu.
 */
internal val LocalSubirDetalhes = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

/** Topo dos Detalhes: com foco em qualquer botão dele, a tela rola até o começo. */
@Composable
internal fun Modifier.topoDetalhesTv(): Modifier {
    val subir = LocalSubirDetalhes.current
    return this.then(Modifier.onFocusChanged { if (it.hasFocus) subir() })
}

/** Fundo grande com degradês e a lista rolando por cima (todas as telas de Detalhes). */
@Composable
internal fun TelaDetalhesTv(fundo: String?, conteudo: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        if (fundo != null) {
            AsyncImage(urlImagemTv(fundo, "w1280"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(500.dp))
            Box(Modifier.fillMaxWidth().height(500.dp).background(Brush.horizontalGradient(0f to W4.Bg, 0.5f to W4.Bg.copy(alpha = 0.6f), 0.9f to Color.Transparent)))
            Box(Modifier.fillMaxWidth().height(500.dp).background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.6f), 0.25f to Color.Transparent, 0.6f to Color.Transparent, 1f to W4.Bg)))
        }
        val rolagem = androidx.compose.foundation.lazy.rememberLazyListState()
        val escopo = androidx.compose.runtime.rememberCoroutineScope()
        val subir: () -> Unit = {
            if (rolagem.firstVisibleItemIndex != 0 || rolagem.firstVisibleItemScrollOffset != 0) escopo.launch { rolagem.animateScrollToItem(0) }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalScrollSpec,
            LocalSubirDetalhes provides subir,
        ) {
            LazyColumn(Modifier.fillMaxSize(), state = rolagem, contentPadding = PaddingValues(bottom = 56.dp), content = conteudo)
        }
    }
}

/** "★ 7,8 · 2025 · 2h 10min · [14] · Ação, Drama" */
@Composable
internal fun FichaTv(d: TmdbCore.Detalhes?, t: TmdbCore.Item?) {
    val nota = d?.nota ?: t?.nota ?: 0.0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (nota > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LucideIcon(Lucide.Star, Color(0xFFFACC15), size = 13.dp, preenchido = true)
                Spacer(Modifier.width(4.dp))
                Text("%.1f".format(nota), color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        val serie = d?.serie ?: t?.serie ?: false
        val partes = listOfNotNull(
            d?.ano ?: t?.ano,
            if (serie) d?.temporadas?.let { if (it == 1) "1 temporada" else "$it temporadas" }
            else TmdbCore.duracaoTexto(d?.duracao),
        )
        partes.forEachIndexed { i, p ->
            if (i > 0 || nota > 0) Text("·", color = W4.TextMuted, fontSize = 13.sp)
            Text(p, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        d?.classificacao?.let { c -> SeloClassificacaoTv(c) }
        val generos = d?.generos?.take(3)?.joinToString(", ") ?: t?.generos?.mapNotNull { TmdbCore.GENEROS[it] }?.take(3)?.joinToString(", ")
        if (!generos.isNullOrBlank()) {
            Text("·", color = W4.TextMuted, fontSize = 13.sp)
            Text(generos, color = W4.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Selo da classificação indicativa com as cores oficiais do Brasil. */
@Composable
internal fun SeloClassificacaoTv(c: String) {
    val cor = when (c) {
        "L" -> Color(0xFF0C9447); "10" -> Color(0xFF0F7DC2); "12" -> Color(0xFFF8C411)
        "14" -> Color(0xFFE67824); "16" -> Color(0xFFDB2827); else -> Color(0xFF1D1815)
    }
    Box(Modifier.size(22.dp).clip(W4.RadiusSm).background(cor), contentAlignment = Alignment.Center) {
        Text(c, color = if (c == "12") Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** Cartão "Não disponível na TV": QR Code do título no site, para assistir pelo celular. */
@Composable
private fun NaoDisponivelTv(t: TmdbCore.Item) {
    Row(
        Modifier.padding(start = MARGEM_TV, top = 4.dp, bottom = 8.dp).clip(W4.RadiusLg).background(W4.Surface.copy(alpha = 0.92f))
            .border(1.dp, W4.Border, W4.RadiusLg).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(132.dp).clip(W4.RadiusMd).background(Color.White).padding(8.dp)) {
            QrCode(enderecoSite(t), Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.width(330.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LucideIcon(Lucide.Tv, W4.TextSecondary, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text("Não disponível na TV", color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (t.serie) "Esta série ainda não está no nosso catálogo. Aponte a câmera do celular para o código e assista no site."
                else "Não achamos este filme para tocar aqui. Aponte a câmera do celular para o código e assista no site.",
                color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text("w4lle-tv.vercel.app", color = W4.TextMuted, fontSize = 12.sp)
        }
    }
}

/** Trailer, elenco e "Você também pode gostar" (abaixo do topo de todos os Detalhes). */
internal fun LazyListScope.secoesTmdbTv(d: TmdbCore.Detalhes?, nav: Nav, requesterPrimeiro: FocusRequester? = null) {
    if (d == null) return
    var primeiroUsado = requesterPrimeiro == null
    fun req(): FocusRequester? = if (!primeiroUsado) { primeiroUsado = true; requesterPrimeiro } else null
    if (d.elenco.isNotEmpty()) {
        val r = req()
        item("elenco") {
            TituloSecaoTv("Elenco")
            FileiraTv(18.dp) {
                items(d.elenco.size, key = { "p${d.elenco[it].id}:$it" }) { i ->
                    PessoaTv(d.elenco[i], if (i == 0) r else null)
                }
            }
        }
    }
    if (d.recomendacoes.isNotEmpty()) {
        val r = req()
        item("recomendacoes") {
            TituloSecaoTv("Você também pode gostar")
            FileiraTv {
                val l = d.recomendacoes.filter { it.poster != null }
                items(l.size, key = { l[it].tipo + l[it].id }) { i ->
                    PosterTmdbTv(l[i], chave = "rec:${l[i].tipo}${l[i].id}", requester = if (i == 0) r else null) { abrirTitulo(nav, l[i]) }
                }
            }
        }
    }
}

/** Foto redonda do ator com nome e personagem (só para ver; o perfil fica para depois). */
@Composable
private fun PessoaTv(p: TmdbCore.Pessoa, requester: FocusRequester?) {
    Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusBox(
            onClick = {}, frame = true, focusScale = 1.08f, shape = CircleShape, background = W4.SurfaceRaised,
            modifier = Modifier.size(80.dp).then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
        ) {
            if (p.foto != null) {
                AsyncImage(img(p.foto, "w185"), p.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    p.nome.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                    color = W4.TextSecondary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(p.nome, color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(p.papel, color = W4.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
