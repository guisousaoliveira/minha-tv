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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Peças do visual W4LLE para a TV (as mesmas do celular e do Windows, adaptadas ao controle remoto):
 * no lugar do "hover" do mouse, o foco do controle. Botão em foco fica branco; capa em foco ganha borda
 * branca com brilho e cresce um pouco.
 */

/** Margem lateral das telas novas (a mesma do menu do topo). */
internal val MARGEM_TV = 48.dp

/** Fileira do TMDB numa tela (Início, Filmes, Séries). */
internal class FileiraTmdb(val titulo: String, val caminho: String, val top10: Boolean = false)

/** Botão principal: pílula branca (Assistir). Em foco cresce e ganha brilho. */
@Composable
internal fun BotaoPrimarioTv(texto: String, icone: List<String>?, modifier: Modifier = Modifier, focusKey: String? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick, modifier = modifier.height(46.dp), shape = W4.Pill, background = W4.Action,
        frame = true, focusScale = 1.06f, focusKey = focusKey,
    ) {
        Row(Modifier.align(Alignment.Center).padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icone != null) {
                LucideIcon(icone, W4.OnAction, size = 18.dp, preenchido = icone === Lucide.Play)
                Spacer(Modifier.width(9.dp))
            }
            Text(texto, color = W4.OnAction, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Botão secundário: pílula de vidro com ícone e texto. Em foco vira pílula branca. */
@Composable
internal fun BotaoVidroTv(texto: String, icone: List<String>?, modifier: Modifier = Modifier, focusKey: String? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick, modifier = modifier.height(46.dp).border(1.dp, W4.BorderStrong, W4.Pill),
        shape = W4.Pill, background = W4.Glass, focusScale = 1.05f, focusKey = focusKey,
    ) { f ->
        val cor = if (f) W4.OnAction else W4.Text
        Row(Modifier.align(Alignment.Center).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icone != null) {
                LucideIcon(icone, cor, size = 18.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(texto, color = cor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Botão redondo de vidro só com ícone (detalhes, Minha lista). */
@Composable
internal fun BotaoIconeTv(icone: List<String>, descricao: String, modifier: Modifier = Modifier, tamanho: Dp = 46.dp, focusKey: String? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick, modifier = modifier.size(tamanho).border(1.dp, W4.BorderStrong, CircleShape),
        shape = CircleShape, background = W4.Glass, focusScale = 1.08f, focusKey = focusKey,
    ) { f ->
        LucideIcon(icone, if (f) W4.OnAction else W4.Text, Modifier.align(Alignment.Center), size = 20.dp, descricao = descricao)
    }
}

/** "Em breve" (quem ainda não estreou): pílula sem clique no lugar do Assistir. */
@Composable
internal fun EmBreveTv() {
    Row(
        Modifier.height(46.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.1f)).border(1.dp, W4.Border, W4.Pill)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Clock, W4.TextSecondary, size = 17.dp)
        Spacer(Modifier.width(8.dp))
        Text("Em breve", color = W4.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Hoje em "2026-12-22". Sem java.time, que não existe antes do Android 8 (o app instala a partir do 6 e fechava aqui). */
internal fun hojeIso(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

/** Já estreou? Sem data conta como lançado (igual ao site). */
internal fun lancado(data: String?): Boolean =
    data.isNullOrBlank() || data.take(10) <= hojeIso()

@Composable
internal fun TituloSecaoTv(texto: String, modifier: Modifier = Modifier) {
    Text(
        texto, color = W4.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
        modifier = modifier.padding(start = MARGEM_TV, end = MARGEM_TV, top = 22.dp, bottom = 4.dp),
    )
}

/** Fileira horizontal das telas novas: ◀ ▶ param no fim (não pulam para o menu). */
@Composable
internal fun FileiraTv(espaco: Dp = 14.dp, conteudo: LazyListScope.() -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalScrollSpec) {
        LazyRow(
            modifier = Modifier.focusProperties {
                exit = { dir -> if (dir == FocusDirection.Left || dir == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
            },
            // espaço em cima e embaixo para o zoom e o brilho do foco não serem cortados
            contentPadding = PaddingValues(horizontal = MARGEM_TV, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(espaco),
            content = conteudo,
        )
    }
}

/** Capa 2:3 de um título do TMDB. Em foco: borda branca com brilho; o nome aparece embaixo. */
@Composable
internal fun PosterTmdbTv(
    it: TmdbCore.Item,
    largura: Dp = 128.dp,
    chave: String,
    requester: FocusRequester? = null,
    onFocado: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick, onFocused = onFocado, frame = true, focusScale = 1.07f, shape = W4.RadiusMd, background = W4.Surface,
        modifier = Modifier.width(largura).aspectRatio(2f / 3f).then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
        focusKey = chave,
    ) { f ->
        AsyncImage(img(it.poster, "w342"), it.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (f) {
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to W4.Bg.copy(alpha = 0.85f), 1f to W4.Bg.copy(alpha = 0.98f)))
                    .padding(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 10.dp),
            ) {
                Text(it.titulo, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (it.nota > 0) {
                        LucideIcon(Lucide.Star, W4.Text, size = 9.dp, preenchido = true)
                        Text("%.1f".format(it.nota), color = W4.Text, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    }
                    it.ano?.let { a -> Text(a, color = W4.TextSecondary, fontSize = 10.5.sp) }
                    Text(if (it.serie) "Série" else "Filme", color = W4.TextSecondary, fontSize = 10.sp)
                }
            }
        }
    }
}

/** Cartão do Top 10: número enorme em degradê atrás da capa (como no site). */
@Composable
internal fun Top10CardTv(numero: Int, it: TmdbCore.Item, chave: String, requester: FocusRequester? = null, onFocado: (() -> Unit)? = null, onClick: () -> Unit) {
    val antes = if (numero >= 10) 92.dp else 52.dp
    Box(Modifier.padding(start = antes, end = 8.dp).width(122.dp).aspectRatio(2f / 3f)) {
        Text(
            numero.toString(), softWrap = false, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart).layout { m, c ->
                val p = m.measure(c.copy(minWidth = 0, maxWidth = Int.MAX_VALUE))
                layout(0, 0) { p.place(-p.width + 6.dp.roundToPx(), -p.height + 10.dp.roundToPx()) }
            },
            style = TextStyle(
                fontFamily = W4.Inter, fontWeight = FontWeight.ExtraBold, fontSize = 104.sp, lineHeight = 104.sp,
                letterSpacing = if (numero >= 10) (-6).sp else (-2).sp,
                brush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.5f), 0.5f to Color.White.copy(alpha = 0.25f), 1f to Color.White.copy(alpha = 0.06f)),
            ),
        )
        PosterTmdbTv(it, largura = 122.dp, chave = chave, requester = requester, onFocado = onFocado, onClick = onClick)
    }
}

/** Itens de uma fileira do TMDB (null enquanto carrega). */
@Composable
internal fun rememberFileiraTmdb(f: FileiraTmdb): List<TmdbCore.Item>? {
    val itens by produceState<List<TmdbCore.Item>?>(null, f.caminho) {
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.lista(f.caminho) }.getOrDefault(emptyList()) }
            .filter { it.poster != null }.let { if (f.top10) it.take(10) else it }
    }
    return itens
}

/**
 * Abre um título do TMDB: se está no nosso catálogo, abre a tela dele; senão abre os Detalhes só com o TMDB
 * (que procura no Fenix e, sem fonte, mostra o QR Code para assistir no site pelo celular).
 */
internal fun abrirTitulo(nav: Nav, t: TmdbCore.Item) {
    when (val nosso = Repository.porTmdb(t.id, t.serie)) {
        is dev.guisousa.minhatv.data.Show -> nav.openShow(nosso)
        is dev.guisousa.minhatv.data.Entry -> nav.openMovie(nosso)
        else -> nav.openTmdb(t)
    }
}

/** Fileira inteira do TMDB: título + capas (some se vier vazia). */
@Composable
internal fun FileiraTmdbTv(f: FileiraTmdb, nav: Nav, requesterPrimeiro: FocusRequester? = null) {
    val l = rememberFileiraTmdb(f)
    if (l != null && l.isEmpty()) return
    TituloSecaoTv(f.titulo)
    FileiraTv(if (f.top10) 0.dp else 14.dp) {
        if (l == null) {
            items(8) { Box(Modifier.width(128.dp).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)) }
        } else if (f.top10) {
            items(l.size, key = { i -> l[i].tipo + l[i].id }) { i ->
                Top10CardTv(i + 1, l[i], chave = "t10:${l[i].tipo}${l[i].id}", requester = if (i == 0) requesterPrimeiro else null) { abrirTitulo(nav, l[i]) }
            }
        } else {
            items(l.size, key = { i -> l[i].tipo + l[i].id }) { i ->
                PosterTmdbTv(l[i], chave = "${f.caminho}:${l[i].tipo}${l[i].id}", requester = if (i == 0) requesterPrimeiro else null) { abrirTitulo(nav, l[i]) }
            }
        }
    }
}
