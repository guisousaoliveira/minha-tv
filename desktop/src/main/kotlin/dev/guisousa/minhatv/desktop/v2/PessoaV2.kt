package dev.guisousa.minhatv.desktop.v2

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.core.CreditoPessoa
import dev.guisousa.minhatv.core.PerfilPessoa
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.desktop.ui.LocalNav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Página de uma pessoa no Windows (PersonView do site / PessoaV2 do celular): fundo com uma cena conhecida, retrato
 * ao lado do nome, profissões, idade e número de títulos, links, biografia com "Ler mais", "Conhecido por",
 * filmografia por área (atuação, direção...) e tipo (filmes/séries) e o painel de informações. Clicar num título
 * abre os Detalhes dele no nosso catálogo, igual às recomendações.
 */

private const val PAGINA_PC = 42 // títulos por vez na grade ("Mostrar mais" soma outro tanto)

private class CargaPessoaPc(val p: PerfilPessoa?)

private enum class TipoObraPc(val rotulo: String) { TODOS("Todos"), FILMES("Filmes"), SERIES("Séries") }

private class FiltroPc(area: String?) {
    var area by mutableStateOf(area)
    var tipo by mutableStateOf(TipoObraPc.TODOS)
    var limite by mutableIntStateOf(PAGINA_PC)
}

@Composable
fun PessoaDesktop(id: Long, nome: String, foto: String?, onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    var tentativa by remember { mutableIntStateOf(0) }
    val carga by produceState<CargaPessoaPc?>(null, id, tentativa) {
        value = null
        value = CargaPessoaPc(withContext(Dispatchers.IO) { runCatching { Repository.tmdb.pessoa(id) }.getOrNull() })
    }
    val abrir = rememberAbrirTitulo(nav)
    val lista = rememberLazyListState()
    val rolou = lista.firstVisibleItemIndex > 0 || lista.firstVisibleItemScrollOffset > 320
    LaunchedEffect(rolou) { onOpacidadeTopo(if (rolou) 1f else 0f) }
    val p = carga?.p
    val filtro = remember(p) { p?.let { FiltroPc(it.areaPadrao) } }

    BoxWithConstraints(Modifier.fillMaxSize().background(W4.Bg)) {
        // colunas da grade conforme a largura da janela (pôster de ~170dp)
        val colunas = ((maxWidth - MARGEM_ESQ - MARGEM_DIR) / 186.dp).toInt().coerceIn(3, 9)
        LazyColumn(Modifier.fillMaxSize(), state = lista, contentPadding = PaddingValues(bottom = 56.dp)) {
            item("topo") { TopoPessoa(p, nome, foto) }
            when {
                carga == null -> item("carregando") {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(30.dp), color = W4.TextSecondary, strokeWidth = 2.5.dp)
                    }
                }
                p == null -> item("erro") {
                    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Não foi possível carregar esta pessoa.", color = W4.TextSecondary, fontSize = 15.sp)
                        Spacer(Modifier.height(16.dp))
                        BotaoVidro("Tentar de novo", Lucide.RefreshCw) { tentativa++ }
                    }
                }
                else -> {
                    // "Conhecido por" só quando há o bastante para não repetir a filmografia (regra do site)
                    if (p.conhecidoPor.size >= 4 && p.creditos.size > 8) item("conhecido") {
                        TituloSecaoDesktop(p.tituloConhecido, topo = 48.dp)
                        LazyRow(contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(p.conhecidoPor, key = { it.tipo + it.id }) { t -> PosterDesktop(t) { abrir(t) } }
                        }
                    }
                    if (p.creditos.isNotEmpty() && filtro != null) filmografiaPc(p, filtro, colunas, abrir)
                    item("info") { InformacoesPessoa(p) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Topo
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun TopoPessoa(p: PerfilPessoa?, nome: String, foto: String?) {
    val hoje = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    Box(Modifier.fillMaxWidth()) {
        // fundo: cena de um trabalho conhecido, apagada e sumindo no preto
        Box(Modifier.fillMaxWidth().height(520.dp)) {
            p?.fundo?.let { AsyncImage(img(it, "w1280"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.32f)) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.6f), 0.3f to Color.Transparent, 1f to W4.Bg)))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to W4.Bg.copy(alpha = 0.7f), 0.6f to Color.Transparent)))
        }
        Row(
            Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 128.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Box(
                Modifier.width(240.dp).aspectRatio(2f / 3f).clip(W4.RadiusLg).background(W4.SurfaceRaised)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), W4.RadiusLg),
                contentAlignment = Alignment.Center,
            ) {
                val retrato = p?.foto ?: foto
                if (retrato != null) AsyncImage(img(retrato, "h632"), nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else LucideIcon(Lucide.User, W4.TextMuted, size = 56.dp)
            }
            Column(Modifier.weight(1f).widthIn(max = 760.dp).padding(top = 12.dp)) {
                if (!p?.profissoes.isNullOrBlank()) {
                    Text(p!!.profissoes.uppercase(), color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
                    Spacer(Modifier.height(10.dp))
                }
                Text(p?.nome ?: nome, color = W4.Text, fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp)
                if (p != null) {
                    val meta = remember(p) { metaPessoaPc(p, hoje) }
                    if (meta.isNotEmpty()) {
                        Text(meta.joinToString("  ·  "), color = W4.TextSecondary, fontSize = 15.sp, modifier = Modifier.padding(top = 14.dp))
                    }
                    if (p.links.isNotEmpty()) {
                        Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            p.links.forEach { (rotulo, endereco) -> PilulaLink(rotulo) { abrirNavegador(endereco) } }
                        }
                    }
                    BiografiaPc(p.biografia)
                }
            }
        }
    }
}

@Composable
private fun PilulaLink(rotulo: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.height(38.dp).clip(W4.Pill).background(if (sob) Color.White.copy(alpha = 0.16f) else W4.Glass)
            .border(1.dp, W4.BorderStrong, W4.Pill).hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(rotulo, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(5.dp))
        LucideIcon(Lucide.ExternalLink, W4.Text, size = 13.dp)
    }
}

/** "61 anos · 98 filmes · 23 séries" (ou "1956–2016" se já morreu), como o metaItems do site. */
private fun metaPessoaPc(p: PerfilPessoa, hoje: String): List<String> {
    val nasc = p.nascimento?.take(4)?.takeIf { it.length == 4 }
    val morte = p.falecimento?.take(4)?.takeIf { it.length == 4 }
    val vida = when {
        morte != null -> if (nasc != null) "$nasc–$morte" else "Faleceu em $morte"
        else -> p.idade(hoje)?.let { "$it anos" }
    }
    val filmes = p.trabalhos.count { !it.item.serie }
    val series = p.trabalhos.size - filmes
    return listOfNotNull(
        vida,
        filmes.takeIf { it > 0 }?.let { "$it ${if (it == 1) "filme" else "filmes"}" },
        series.takeIf { it > 0 }?.let { "$it ${if (it == 1) "série" else "séries"}" },
    )
}

/** Biografia com 6 linhas e "Ler mais". */
@Composable
private fun BiografiaPc(texto: String) {
    if (texto.isBlank()) return
    var aberta by remember(texto) { mutableStateOf(false) }
    var corta by remember(texto) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(top = 24.dp)
            .then(if (corta || aberta) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(remember { MutableInteractionSource() }, null) { aberta = !aberta } else Modifier),
    ) {
        Text(
            texto, color = W4.TextSecondary, fontSize = 15.sp, lineHeight = 23.sp,
            maxLines = if (aberta) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!aberta) corta = it.hasVisualOverflow },
        )
        if (corta || aberta) {
            Text(if (aberta) "Mostrar menos" else "Ler mais", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Filmografia
// ---------------------------------------------------------------------------------------------------------------------

private fun LazyListScope.filmografiaPc(p: PerfilPessoa, f: FiltroPc, colunas: Int, abrir: (TmdbCore.Item) -> Unit) {
    val naArea = p.creditos.filter { it.areas.containsKey(f.area) }
    val filmes = naArea.count { !it.item.serie }
    val lista = when (f.tipo) {
        TipoObraPc.TODOS -> naArea
        TipoObraPc.FILMES -> naArea.filter { !it.item.serie }
        TipoObraPc.SERIES -> naArea.filter { it.item.serie }
    }
    val area = f.area.orEmpty()
    item("filmografia") {
        Column(Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 52.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("Filmografia", color = W4.Text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
                Text("${lista.size} ${if (lista.size == 1) "título" else "títulos"}", color = W4.TextMuted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.areas.size > 1) p.areas.forEach { (a, n) ->
                    ChipBusca("${PerfilPessoa.rotuloArea(a)}  $n", a == f.area) { f.area = a; f.tipo = TipoObraPc.TODOS; f.limite = PAGINA_PC }
                }
                if (filmes > 0 && filmes < naArea.size) {
                    if (p.areas.size > 1) Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(22.dp).background(W4.Border))
                    TipoObraPc.entries.forEach { t ->
                        val n = when (t) { TipoObraPc.TODOS -> naArea.size; TipoObraPc.FILMES -> filmes; TipoObraPc.SERIES -> naArea.size - filmes }
                        ChipBusca("${t.rotulo}  $n", t == f.tipo) { f.tipo = t; f.limite = PAGINA_PC }
                    }
                }
            }
        }
    }
    // a grade vai em linhas soltas, para a lista só desenhar o que aparece na tela
    val linhas = lista.take(f.limite).chunked(colunas)
    items(linhas.size, key = { "obra:$area:${f.tipo}:$colunas:$it" }) { i ->
        Row(Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (col in 0 until colunas) {
                Box(Modifier.weight(1f)) { linhas[i].getOrNull(col)?.let { c -> ObraPessoaPc(c, area) { abrir(c.item) } } }
            }
        }
    }
    if (lista.size > f.limite) item("mais") {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            BotaoVidro("Mostrar mais (${lista.size - f.limite})", null) { f.limite += PAGINA_PC }
        }
    }
}

/** Pôster com nome e "ano · papel · episódios" embaixo (FilmCaption do site). */
@Composable
private fun ObraPessoaPc(c: CreditoPessoa, area: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Column(
        Modifier.fillMaxWidth().hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
                .border(1.dp, if (sob) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f), W4.RadiusMd),
            contentAlignment = Alignment.Center,
        ) {
            if (c.item.poster != null) AsyncImage(img(c.item.poster, "w342"), c.item.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else LucideIcon(Lucide.Film, W4.TextMuted, size = 28.dp)
        }
        Text(
            c.item.titulo, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val d = c.detalhe(area)
        if (d.isNotBlank()) Text(d, color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Informações
// ---------------------------------------------------------------------------------------------------------------------

private val MESES_PC = listOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")

private fun dataLongaPc(d: String?): String? {
    val p = d?.split('-')?.takeIf { it.size == 3 } ?: return null
    val m = p[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    return "${p[2].toIntOrNull() ?: return null} de ${MESES_PC[m - 1]} de ${p[0]}"
}

@Composable
private fun InformacoesPessoa(p: PerfilPessoa) {
    val hoje = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val linhas = remember(p) {
        val idade = p.idade(hoje)?.let { " ($it anos)" }.orEmpty()
        listOf(
            "Nascimento" to dataLongaPc(p.nascimento)?.let { it + if (p.falecimento == null) idade else "" },
            "Falecimento" to dataLongaPc(p.falecimento)?.let { it + idade },
            "Local de nascimento" to p.local,
            "Outros nomes" to p.outrosNomes.joinToString(", ").ifBlank { null },
        ).mapNotNull { (r, v) -> v?.let { r to it } }
    }
    if (linhas.isEmpty()) return
    TituloSecaoDesktop("Informações", topo = 48.dp)
    Column(
        Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR).widthIn(max = 820.dp).fillMaxWidth().clip(W4.RadiusLg)
            .background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg).padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        linhas.forEachIndexed { i, (rotulo, valor) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                Text(rotulo, color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.width(180.dp))
                Text(valor, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}
