package dev.guisousa.badwolf.mobile.v2

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.ui.Nav
import dev.guisousa.minhatv.core.CreditoPessoa
import dev.guisousa.minhatv.core.PerfilPessoa
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Página de uma pessoa (PersonView do site no celular): fundo com uma cena conhecida, retrato no centro, profissões,
 * nome, idade e número de títulos, links, biografia com "Ler mais", "Conhecido por", filmografia por área
 * (atuação, direção...) e tipo (filmes/séries), e o painel de informações. Tocar num título abre os Detalhes
 * dele no nosso catálogo, igual às recomendações.
 */

private const val PAGINA = 36 // títulos por vez na grade ("Mostrar mais" soma outro tanto), igual ao site

/** null = carregando; [falhou] = sem internet ou TMDB fora. */
private class CargaPessoa(val p: PerfilPessoa?, val falhou: Boolean)

@Composable
fun PessoaV2(id: Long, nome: String, foto: String?, nav: Nav) {
    var tentativa by remember { mutableIntStateOf(0) }
    val carga by produceState<CargaPessoa?>(null, id, tentativa) {
        value = null
        val p = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.pessoa(id) }.getOrNull() }
        value = CargaPessoa(p, p == null)
    }
    val abrir = rememberAbrirTitulo(nav)
    val estado = rememberLazyListState()
    val p = carga?.p
    val filtro = remember(p) { p?.let { FiltroFilmografia(it.areaPadrao) } }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(Modifier.fillMaxSize(), state = estado, contentPadding = PaddingValues(bottom = 48.dp)) {
            item("topo") { Topo(p, nome, foto) }
            when {
                carga == null -> item("carregando") {
                    Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) { Girando(W4.TextSecondary) }
                }
                p == null -> item("erro") {
                    Column(Modifier.fillMaxWidth().padding(top = 32.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Não foi possível carregar esta pessoa.", color = W4.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(16.dp))
                        BotaoVidro("Tentar de novo", Lucide.RefreshCw) { tentativa++ }
                    }
                }
                else -> {
                    // "Conhecido por" só quando há o bastante para não repetir a filmografia (regra do site)
                    if (p.conhecidoPor.size >= 4 && p.creditos.size > 8) item("conhecido") {
                        TituloSecao(p.tituloConhecido, topo = 36.dp)
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(p.conhecidoPor, key = { it.tipo + it.id }) { t -> Poster(t) { abrir(t) } }
                        }
                    }
                    if (p.creditos.isNotEmpty() && filtro != null) filmografia(p, filtro, abrir)
                    item("info") { Informacoes(p) }
                }
            }
        }
        BarraPessoa(estado, p?.nome ?: nome) { nav.back() }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Topo
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun Topo(p: PerfilPessoa?, nome: String, foto: String?) {
    val context = LocalContext.current
    val hoje = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    Box(Modifier.fillMaxWidth()) {
        // fundo: cena de um trabalho conhecido, apagada (35%) e sumindo no preto, como o hero-fade-mobile
        val fundo = p?.fundo
        Box(Modifier.fillMaxWidth().height(380.dp)) {
            if (fundo != null) {
                AsyncImage(
                    img(fundo, "w1280"), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.35f),
                )
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.7f), 0.35f to Color.Transparent, 1f to W4.Bg)))
        }
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 72.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.width(150.dp).aspectRatio(2f / 3f).clip(W4.RadiusLg).background(W4.SurfaceRaised)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), W4.RadiusLg),
                contentAlignment = Alignment.Center,
            ) {
                val retrato = p?.foto ?: foto
                if (retrato != null) AsyncImage(img(retrato, "h632"), nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else LucideIcon(Lucide.User, W4.TextMuted, size = 44.dp)
            }
            if (!p?.profissoes.isNullOrBlank()) {
                Text(
                    p!!.profissoes.uppercase(), color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.3.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 24.dp),
                )
            }
            Text(
                p?.nome ?: nome, color = W4.Text, fontSize = 32.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = if (p?.profissoes.isNullOrBlank()) 24.dp else 8.dp),
            )
            if (p != null) {
                val meta = remember(p) { metaPessoa(p, hoje) }
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString("  ·  "), color = W4.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                }
                if (p.links.isNotEmpty()) {
                    Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        p.links.forEach { (rotulo, endereco) ->
                            Row(
                                Modifier.height(36.dp).clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
                                    .clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(endereco))) } }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(rotulo, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(4.dp))
                                LucideIcon(Lucide.ArrowUpRight, W4.Text, size = 14.dp)
                            }
                        }
                    }
                }
                Biografia(p.biografia)
            }
        }
    }
}

/** "61 anos · 98 filmes · 23 séries" (ou "1956–2016" se já morreu), como o metaItems do site. */
private fun metaPessoa(p: PerfilPessoa, hoje: String): List<String> {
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

/** Biografia com 5 linhas e "Ler mais" (ExpandableText do site no celular). */
@Composable
private fun Biografia(texto: String) {
    if (texto.isBlank()) return
    var aberta by rememberSaveable(texto) { mutableStateOf(false) }
    var corta by remember(texto) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp).clickable(enabled = corta || aberta) { aberta = !aberta }) {
        Text(
            texto, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 21.sp,
            maxLines = if (aberta) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!aberta) corta = it.hasVisualOverflow },
        )
        if (corta || aberta) {
            Text(
                if (aberta) "Mostrar menos" else "Ler mais", color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Filmografia
// ---------------------------------------------------------------------------------------------------------------------

private enum class TipoObra(val rotulo: String) { TODOS("Todos"), FILMES("Filmes"), SERIES("Séries") }

private class FiltroFilmografia(area: String?) {
    var area by mutableStateOf(area)
    var tipo by mutableStateOf(TipoObra.TODOS)
    var limite by mutableIntStateOf(PAGINA)
}

private fun androidx.compose.foundation.lazy.LazyListScope.filmografia(
    p: PerfilPessoa,
    f: FiltroFilmografia,
    abrir: (dev.guisousa.minhatv.core.TmdbCore.Item) -> Unit,
) {
    // lido aqui (fora dos itens): ao trocar de área ou tipo a lista se refaz sozinha
    val naArea = p.creditos.filter { it.areas.containsKey(f.area) }
    val filmes = naArea.count { !it.item.serie }
    val lista = filtrar(naArea, f.tipo)
    val area = f.area.orEmpty()
    item("filmografia") {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 36.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
                Text("Filmografia", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
                Text("${lista.size} ${if (lista.size == 1) "título" else "títulos"}", color = W4.TextMuted, fontSize = 13.sp)
            }
            if (p.areas.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(p.areas, key = { it.first }) { (a, n) ->
                        ChipArea(PerfilPessoa.rotuloArea(a), n, a == f.area) {
                            f.area = a; f.tipo = TipoObra.TODOS; f.limite = PAGINA
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (filmes > 0 && filmes < naArea.size) {
                Row(
                    Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp).fillMaxWidth().clip(W4.Pill).background(W4.Glass)
                        .border(1.dp, W4.Border, W4.Pill).padding(4.dp),
                ) {
                    TipoObra.entries.forEach { t ->
                        val n = when (t) { TipoObra.TODOS -> naArea.size; TipoObra.FILMES -> filmes; TipoObra.SERIES -> naArea.size - filmes }
                        val ativa = t == f.tipo
                        Box(
                            Modifier.weight(1f).clip(W4.Pill).background(if (ativa) W4.Action else Color.Transparent)
                                .clickable { f.tipo = t; f.limite = PAGINA }.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${t.rotulo}  $n", color = if (ativa) W4.OnAction else W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
            }
        }
    }
    // a grade de 3 colunas vai em linhas soltas, para a lista só desenhar o que aparece na tela
    val linhas = lista.take(f.limite).chunked(3)
    items(linhas.size, key = { "obra:$area:${f.tipo}:$it" }) { i ->
        Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (col in 0 until 3) {
                Box(Modifier.weight(1f)) { linhas[i].getOrNull(col)?.let { c -> ObraPessoa(c, area) { abrir(c.item) } } }
            }
        }
    }
    if (lista.size > f.limite) item("mais") {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            BotaoVidro("Mostrar mais (${lista.size - f.limite})", null) { f.limite += PAGINA }
        }
    }
}

private fun filtrar(l: List<CreditoPessoa>, t: TipoObra) = when (t) {
    TipoObra.TODOS -> l
    TipoObra.FILMES -> l.filter { !it.item.serie }
    TipoObra.SERIES -> l.filter { it.item.serie }
}

@Composable
private fun ChipArea(texto: String, n: Int, ativo: Boolean, onClick: () -> Unit) {
    val cor = if (ativo) W4.OnAction else W4.TextSecondary
    Row(
        Modifier.clip(W4.Pill).background(if (ativo) W4.Action else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(texto, color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.width(6.dp))
        Text(n.toString(), color = cor.copy(alpha = 0.6f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Pôster com nome e "ano · papel · episódios" embaixo (FilmCaption do site). */
@Composable
private fun ObraPessoa(c: CreditoPessoa, area: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd),
        ) { AsyncImage(img(c.item.poster, "w342"), c.item.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Text(
            c.item.titulo, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val d = c.detalhe(area)
        if (d.isNotBlank()) Text(d, color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Informações e barra de cima
// ---------------------------------------------------------------------------------------------------------------------

private val MESES = listOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")

private fun dataLonga(d: String?): String? {
    val p = d?.split('-')?.takeIf { it.size == 3 } ?: return null
    val m = p[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    return "${p[2].toIntOrNull() ?: return null} de ${MESES[m - 1]} de ${p[0]}"
}

@Composable
private fun Informacoes(p: PerfilPessoa) {
    val hoje = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val linhas = remember(p) {
        val idade = p.idade(hoje)?.let { " ($it anos)" }.orEmpty()
        listOf(
            "Nascimento" to dataLonga(p.nascimento)?.let { it + if (p.falecimento == null) idade else "" },
            "Falecimento" to dataLonga(p.falecimento)?.let { it + idade },
            "Local de nascimento" to p.local,
            "Outros nomes" to p.outrosNomes.joinToString(", ").ifBlank { null },
        ).mapNotNull { (r, v) -> v?.let { r to it } }
    }
    if (linhas.isEmpty()) return
    TituloSecao("Informações", topo = 40.dp)
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(W4.RadiusLg).background(W4.Surface)
            .border(1.dp, W4.Border, W4.RadiusLg).padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        linhas.forEachIndexed { i, (rotulo, valor) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text(rotulo, color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.width(124.dp))
                Text(valor, color = W4.TextSecondary, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Igual à barra dos Detalhes: só o voltar em vidro; ao rolar ganha fundo e o nome. */
@Composable
private fun BarraPessoa(estado: LazyListState, nome: String, onVoltar: () -> Unit) {
    val solida by remember { derivedStateOf { estado.firstVisibleItemIndex > 0 || estado.firstVisibleItemScrollOffset > 600 } }
    val a by animateFloatAsState(if (solida) 1f else 0f, tween(240, easing = W4Ease), label = "topo")
    Box(Modifier.fillMaxWidth().background(W4.Bg.copy(alpha = a)).statusBarsPadding().height(56.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(40.dp).clip(CircleShape).background(W4.Glass)
                .border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = onVoltar),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.ArrowLeft, W4.Text, size = 20.dp, descricao = "Voltar") }
        Text(
            nome, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 64.dp, end = 20.dp).alpha(a),
        )
    }
}
