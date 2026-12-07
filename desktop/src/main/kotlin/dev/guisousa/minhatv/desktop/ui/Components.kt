package dev.guisousa.minhatv.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.FilterQuality
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun rememberHover(): Pair<MutableInteractionSource, Boolean> {
    val src = remember { MutableInteractionSource() }
    val h by src.collectIsHoveredAsState()
    return src to h
}

/**
 * Pôster/fundo do TMDB numa resolução boa para tela de PC: o catálogo traz pôster w342 e fundo w1280,
 * que ficam borrados/pixelados esticados numa tela grande ou com escala do Windows.
 */
fun nitida(url: String?, fundo: Boolean = false): String? =
    url?.replace(tmdbTamanho, if (fundo) "/t/p/w1280/" else "/t/p/w500/")

private val tmdbTamanho = Regex("""/t/p/(w\d+(_and_h\d+_bestv2)?|original)/""")

/** Imagem da internet com um nome no lugar quando não abre. */
@Composable
fun NetImage(url: String?, modifier: Modifier = Modifier, crop: Boolean = true, fallback: String? = null, alignment: Alignment = Alignment.Center) {
    var broken by remember(url) { mutableStateOf(false) }
    Box(modifier) {
        if (!url.isNullOrBlank() && !broken) {
            AsyncImage(
                model = nitida(url), contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, alignment = alignment,
                filterQuality = FilterQuality.High,
                onError = { broken = true },
            )
        }
        if ((url.isNullOrBlank() || broken) && fallback != null) {
            Text(
                fallback, Modifier.align(Alignment.Center).padding(8.dp), color = Palette.TextDim, fontSize = 13.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

/** Botão só com ícone (redondo). */
@Composable
fun IconBtn(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 40.dp, tint: Color = Palette.Text, bg: Color = Color.Transparent, enabled: Boolean = true) {
    val (src, hovered) = rememberHover()
    Box(
        modifier.size(size).clip(CircleShape).background(if (hovered && enabled) Color(0x33FFFFFF) else bg).hoverable(src)
            .pointerHoverIcon(PointerIcon.Hand).clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size * 0.6f), tint = if (enabled) tint else Palette.TextFaint) }
}
