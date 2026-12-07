package dev.guisousa.minhatv.desktop.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.desktop.BarraJanela
import dev.guisousa.minhatv.desktop.ui.LocalNav
import dev.guisousa.minhatv.desktop.ui.relogio
import dev.guisousa.minhatv.desktop.v2.BotaoIconeVidro
import dev.guisousa.minhatv.desktop.v2.BotaoPrimario
import dev.guisousa.minhatv.desktop.v2.BotaoVidro
import dev.guisousa.minhatv.desktop.v2.Lucide
import dev.guisousa.minhatv.desktop.v2.LucideIcon
import dev.guisousa.minhatv.desktop.v2.W4
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** Desenha o vídeo do player com faixas pretas para manter a proporção. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoView(player: PlayerController, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onDoubleClick: (() -> Unit)? = null) {
    val tick = player.frameTick
    Box(
        modifier.background(W4.BgDeep).then(
            if (onClick != null || onDoubleClick != null)
                Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onClick?.invoke() },
                    onDoubleClick = onDoubleClick,
                )
            else Modifier,
        ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") tick // recompõe a cada quadro novo
            player.frames.withFront { bmp ->
                val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
                if (w <= 0 || h <= 0) return@withFront
                val s = minOf(size.width / w, size.height / h)
                val dw = w * s; val dh = h * s
                val x = (size.width - dw) / 2; val y = (size.height - dh) / 2
                val img = Image.makeFromBitmap(bmp)
                // ampliando usa cúbica (Mitchell), reduzindo usa linear
                val sampling = if (s > 1f) SamplingMode.MITCHELL else FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
                drawIntoCanvas {
                    it.nativeCanvas.drawImageRect(img, Rect.makeWH(w, h), Rect.makeXYWH(x, y, dw, dh), sampling, null, true)
                }
                img.close()
            }
        }
        if (player.item != null && player.error == null && (!player.hasVideo || player.buffering)) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(44.dp), color = W4.Action, strokeWidth = 3.dp)
        }
        if (player.error != null && onDoubleClick != null) {
            Column(
                Modifier.align(Alignment.Center).padding(16.dp).widthIn(max = 360.dp)
                    .clip(W4.RadiusLg).background(W4.Glass).border(1.dp, W4.Border, W4.RadiusLg).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(player.error ?: "", color = W4.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                BotaoPrimario("Tentar de novo", Lucide.RefreshCw, compacto = true) { player.retry() }
            }
        }
    }
}

private enum class PainelPlayer { NENHUM, FONTES, FAIXAS }

/** Player em tela cheia no visual do W4LLE (W4llePlayer.jsx). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen() {
    val nav = LocalNav.current
    val p = nav.player
    val e = p.item
    var lastMove by remember { mutableStateOf(System.currentTimeMillis()) }
    var visible by remember { mutableStateOf(true) }
    var painel by remember { mutableStateOf(PainelPlayer.NENHUM) }
    val menuOpen = painel != PainelPlayer.NENHUM

    LaunchedEffect(lastMove, menuOpen, p.playing) {
        visible = true
        if (menuOpen || !p.playing) return@LaunchedEffect
        delay(3200)
        visible = false
    }
    LaunchedEffect(Unit) {
        p.onFinished = { nav.back() }
        p.onPlayItem = { next -> p.open(next) }
    }
    val scope = rememberCoroutineScope()
    fun zap(dir: Int) {
        val cur = p.item ?: return
        scope.launch {
            val (list, i) = Repository.channelQueue(cur.url) ?: return@launch
            if (list.isEmpty()) return@launch
            p.open(list[(i + dir + list.size) % list.size])
        }
    }

    val paddingTopo = if (!nav.fullscreen && BarraJanela.ativa) 22.dp else 16.dp
    val paddingDir = if (!nav.fullscreen && BarraJanela.ativa) (BarraJanela.LARGURA_BOTOES_DP + 16).dp else 24.dp

    Box(
        Modifier.fillMaxSize().background(W4.BgDeep)
            .onPointerEvent(PointerEventType.Move) { lastMove = System.currentTimeMillis() }
            .onPointerEvent(PointerEventType.Press) { lastMove = System.currentTimeMillis() }
            .volumeNaRodinha(p) { lastMove = System.currentTimeMillis() },
    ) {
        VideoView(
            player = p,
            modifier = Modifier.fillMaxSize(),
            onClick = {
                if (menuOpen) painel = PainelPlayer.NENHUM
                else {
                    if (!p.live) p.togglePause()
                    lastMove = System.currentTimeMillis()
                }
            },
            onDoubleClick = { nav.fullscreen = !nav.fullscreen },
        )

        // Play grande no centro quando pausado (igual ao W4llePlayer.jsx)
        AnimatedVisibility(
            visible = !p.live && !p.playing && p.hasVideo && !p.buffering && p.error == null && !menuOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(W4.Glass)
                    .border(1.dp, W4.BorderStrong, CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand).clickable { p.togglePause(); lastMove = System.currentTimeMillis() },
                contentAlignment = Alignment.Center,
            ) {
                LucideIcon(Lucide.Play, W4.Text, size = 30.dp, preenchido = true, modifier = Modifier.offset(x = 2.dp))
            }
        }

        // Card de erro ou texto de status
        if (p.error != null) {
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 460.dp)
                    .clip(W4.RadiusLg).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.RadiusLg)
                    .padding(horizontal = 28.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Não conseguimos tocar agora", color = W4.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
                Spacer(Modifier.height(8.dp))
                Text(p.error ?: "", color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BotaoPrimario("Tentar de novo", Lucide.RefreshCw, compacto = true) { p.retry() }
                    BotaoVidro("Voltar", Lucide.ArrowLeft) { nav.back() }
                }
            }
        } else if (p.status != null) {
            Box(
                Modifier.align(Alignment.Center).offset(y = 52.dp).clip(W4.Pill)
                    .background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(p.status ?: "", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Controles do topo e da base
        AnimatedVisibility(
            visible = visible || p.error != null,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(220)),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Topo com degradê suave
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)))
                        .padding(start = 24.dp, end = paddingDir, top = paddingTopo, bottom = 36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotaoIconeVidro(Lucide.ArrowLeft, "Voltar") { nav.back() }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        val title = when (e?.type) {
                            ContentType.SERIES -> e.seriesName ?: e.name
                            else -> e?.name ?: ""
                        }
                        Text(
                            title, color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val sub = when (e?.type) {
                            ContentType.SERIES -> "Temporada ${e.season} · Episódio ${e.episode}" + (e.name.takeIf { it != e.seriesName }?.let { " — $it" } ?: "")
                            ContentType.LIVE -> e.group.takeIf { it.isNotBlank() }
                            else -> e?.group?.takeIf { it.isNotBlank() }
                        }
                        if (sub != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(sub, color = W4.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (p.live) {
                        Spacer(Modifier.width(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BotaoIconeVidro(Lucide.ChevronUp, "Canal anterior") { zap(-1) }
                            BotaoIconeVidro(Lucide.ChevronDown, "Próximo canal") { zap(1) }
                        }
                    }
                }

                // Base com linha do tempo e barra de controles
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
                        .padding(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 18.dp),
                ) {
                    if (!p.live && p.length > 0) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(relogio(p.time), color = W4.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                            SeekBar(
                                time = p.time,
                                length = p.length,
                                onSeek = { p.seekTo(it); lastMove = System.currentTimeMillis() },
                                modifier = Modifier.weight(1f),
                            )
                            Text("-" + relogio((p.length - p.time).coerceAtLeast(0)), color = W4.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BotaoControlePlayer(
                            icone = if (p.playing) Lucide.Pause else Lucide.Play,
                            descricao = if (p.playing) "Pausar (Espaço)" else "Assistir (Espaço)",
                            preenchido = true,
                            tamanho = 42.dp,
                            iconeTamanho = 22.dp,
                        ) { p.togglePause(); lastMove = System.currentTimeMillis() }

                        if (!p.live) {
                            BotaoControlePlayer(Lucide.RotateCcw, "Voltar 10s") { p.seekBy(-10_000); lastMove = System.currentTimeMillis() }
                            BotaoControlePlayer(Lucide.RotateCw, "Avançar 10s") { p.seekBy(10_000); lastMove = System.currentTimeMillis() }
                        }

                        val volIcon = when {
                            p.muted || p.volume == 0 -> Lucide.VolumeX
                            p.volume < 50 -> Lucide.Volume1
                            else -> Lucide.Volume2
                        }
                        BotaoControlePlayer(volIcon, if (p.muted) "Ativar som (M)" else "Silenciar (M)") {
                            p.toggleMute(); lastMove = System.currentTimeMillis()
                        }
                        VolumeBar(if (p.muted) 0 else p.volume) { p.changeVolume(it); lastMove = System.currentTimeMillis() }
                        Text(
                            if (p.muted) "Mudo" else "${p.volume}%",
                            Modifier.padding(start = 6.dp).width(44.dp),
                            color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        )

                        if (p.live) {
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.clip(W4.RadiusXs).background(W4.Live).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                Text("AO VIVO", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp)
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (!p.live && p.resumedFrom > 0 && p.time < p.resumedFrom + 60_000) {
                            BotaoPilulaPlayer("Do início", Lucide.RefreshCw) { p.seekTo(0); lastMove = System.currentTimeMillis() }
                            Spacer(Modifier.width(6.dp))
                        }
                        p.nextEpisode?.let { n ->
                            BotaoPilulaPlayer("Próximo episódio", Lucide.SkipForward, primario = true) { p.open(n) }
                            Spacer(Modifier.width(6.dp))
                        }
                        if (p.sources.size > 1) {
                            BotaoPilulaPlayer(
                                texto = "Fonte ${p.sourceIndex + 1}/${p.sources.size}",
                                icone = Lucide.SlidersHorizontal,
                                ativo = painel == PainelPlayer.FONTES,
                            ) {
                                painel = if (painel == PainelPlayer.FONTES) PainelPlayer.NENHUM else PainelPlayer.FONTES
                                lastMove = System.currentTimeMillis()
                            }
                            Spacer(Modifier.width(4.dp))
                        }

                        BotaoControlePlayer(
                            icone = Lucide.Captions,
                            descricao = "Áudio e legendas",
                            ativo = painel == PainelPlayer.FAIXAS,
                        ) {
                            painel = if (painel == PainelPlayer.FAIXAS) PainelPlayer.NENHUM else PainelPlayer.FAIXAS
                            lastMove = System.currentTimeMillis()
                        }
                        BotaoControlePlayer(
                            icone = if (nav.fullscreen) Lucide.Minimize else Lucide.Maximize,
                            descricao = if (nav.fullscreen) "Sair da tela cheia (F)" else "Tela cheia (F)",
                        ) { nav.fullscreen = !nav.fullscreen }
                    }
                }

                // Painéis suspensos em vidro (Fontes / Áudio e legendas)
                if (painel == PainelPlayer.FONTES && p.sources.size > 1) {
                    PainelFontesPlayer(
                        p = p,
                        onFechar = { painel = PainelPlayer.NENHUM },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 78.dp),
                    )
                }
                if (painel == PainelPlayer.FAIXAS) {
                    PainelFaixasPlayer(
                        p = p,
                        onFechar = { painel = PainelPlayer.NENHUM },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 78.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BotaoControlePlayer(
    icone: List<String>,
    descricao: String,
    ativo: Boolean = false,
    preenchido: Boolean = false,
    tamanho: Dp = 40.dp,
    iconeTamanho: Dp = 19.dp,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val fundo = when {
        ativo -> W4.Action
        sob -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val cor = if (ativo) W4.OnAction else if (sob) W4.Text else W4.Text.copy(alpha = 0.90f)
    Box(
        Modifier.size(tamanho).clip(CircleShape).background(fundo)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LucideIcon(icone, cor, size = iconeTamanho, traco = 2f, preenchido = preenchido, descricao = descricao)
    }
}

@Composable
private fun BotaoPilulaPlayer(
    texto: String,
    icone: List<String>,
    primario: Boolean = false,
    ativo: Boolean = false,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val destaque = primario || ativo
    val fundo = when {
        destaque -> W4.Action
        sob -> Color.White.copy(alpha = 0.18f)
        else -> W4.Glass
    }
    val cor = if (destaque) W4.OnAction else W4.Text
    Row(
        Modifier.height(36.dp).clip(W4.Pill).background(fundo)
            .border(1.dp, if (destaque) W4.Action else W4.Border, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        LucideIcon(icone, cor, size = 14.dp, traco = 2.2f, preenchido = primario)
        Text(texto, color = cor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun PainelFontesPlayer(p: PlayerController, onFechar: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.width(250.dp).heightIn(max = 300.dp).clip(W4.RadiusMd)
            .background(Color(0xEE111216)).border(1.dp, W4.BorderStrong, W4.RadiusMd).padding(8.dp),
    ) {
        Text(
            "FONTES",
            color = W4.TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
        LazyColumn {
            itemsIndexed(p.sources) { i, src ->
                val atual = i == p.sourceIndex
                val hover = remember { MutableInteractionSource() }
                val sob by hover.collectIsHoveredAsState()
                val label = listOfNotNull("Fonte ${i + 1}", src.quality?.takeIf { it.isNotBlank() }).joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth().clip(W4.RadiusSm)
                        .background(if (sob) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                        .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null) { p.playSource(i); onFechar() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        color = if (atual) W4.Text else W4.TextSecondary,
                        fontSize = 13.sp, fontWeight = if (atual) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (atual) LucideIcon(Lucide.Check, W4.Text, size = 15.dp)
                }
            }
        }
    }
}

@Composable
private fun PainelFaixasPlayer(p: PlayerController, onFechar: () -> Unit, modifier: Modifier = Modifier) {
    val audios = remember(p.item?.url, p.sourceIndex) { p.audioTracks().filter { it.id >= 0 } }
    val subs = remember(p.item?.url, p.sourceIndex) { p.subtitleTracks() }
    var curA by remember { mutableIntStateOf(p.audioTrack()) }
    var curS by remember { mutableIntStateOf(p.subtitleTrack()) }

    Column(
        modifier.width(260.dp).heightIn(max = 340.dp).clip(W4.RadiusMd)
            .background(Color(0xEE111216)).border(1.dp, W4.BorderStrong, W4.RadiusMd).padding(8.dp),
    ) {
        LazyColumn {
            item("h_audio") {
                Text(
                    "ÁUDIO", color = W4.TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            if (audios.isEmpty()) {
                item("no_audio") {
                    Text("Apenas uma faixa disponível", color = W4.TextMuted, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            } else {
                items(audios, key = { "a:${it.id}" }) { t ->
                    ItemFaixa(t.name, t.id == curA) {
                        curA = t.id
                        p.setAudioTrack(t.id)
                        onFechar()
                    }
                }
            }
            item("sep") {
                Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 8.dp).height(1.dp).background(W4.Border))
            }
            item("h_sub") {
                Text(
                    "LEGENDAS", color = W4.TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            if (subs.isEmpty()) {
                item("no_sub") {
                    Text("Sem legendas disponíveis", color = W4.TextMuted, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            } else {
                items(subs, key = { "s:${it.id}" }) { t ->
                    val nome = if (t.id < 0) "Desligadas" else t.name
                    ItemFaixa(nome, t.id == curS) {
                        curS = t.id
                        p.setSubtitleTrack(t.id)
                        onFechar()
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemFaixa(nome: String, atual: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().clip(W4.RadiusSm)
            .background(if (sob) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            nome,
            color = if (atual) W4.Text else W4.TextSecondary,
            fontSize = 13.sp, fontWeight = if (atual) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (atual) LucideIcon(Lucide.Check, W4.Text, size = 15.dp)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SeekBar(time: Long, length: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    var hover by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier.height(24.dp).pointerHoverIcon(PointerIcon.Hand)
            .onPointerEvent(PointerEventType.Enter) { hover = true }
            .onPointerEvent(PointerEventType.Exit) { hover = false },
    ) {
        val wPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullW = maxWidth
        val frac = dragging ?: (time.toFloat() / length).coerceIn(0f, 1f)
        val alturaTrilha = if (hover || dragging != null) 6.dp else 4.dp
        Box(
            Modifier.fillMaxSize()
                .pointerInput(length) {
                    detectTapGestures { o -> onSeek(((o.x / wPx).coerceIn(0f, 1f) * length).toLong()) }
                }
                .pointerInput(length) {
                    detectDragGestures(
                        onDragStart = { o -> dragging = (o.x / wPx).coerceIn(0f, 1f) },
                        onDragEnd = { dragging?.let { onSeek((it * length).toLong()) }; dragging = null },
                        onDragCancel = { dragging = null },
                    ) { change, _ -> dragging = (change.position.x / wPx).coerceIn(0f, 1f) }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(alturaTrilha).clip(W4.Pill).background(Color.White.copy(alpha = 0.22f)))
            // Ciano (W4.Brand) reservado para barras de progresso
            Box(Modifier.fillMaxWidth(frac).height(alturaTrilha).clip(W4.Pill).background(W4.Brand))
            if (hover || dragging != null) {
                Box(Modifier.offset(x = (fullW * frac - 7.dp).coerceIn(0.dp, (fullW - 14.dp).coerceAtLeast(0.dp))).size(14.dp).clip(CircleShape).background(W4.Action))
            }
        }
        if (dragging != null) {
            Box(
                Modifier.offset(x = (fullW * (dragging ?: 0f) - 28.dp).coerceIn(0.dp, (fullW - 56.dp).coerceAtLeast(0.dp)), y = (-28).dp)
                    .clip(W4.RadiusSm).background(W4.Glass).border(1.dp, W4.Border, W4.RadiusSm)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(relogio(((dragging ?: 0f) * length).toLong()), color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Volume máximo (%): acima de 100 o VLC amplifica o som. */
internal const val VOLUME_MAX = 150

@Composable
internal fun VolumeBar(volume: Int, onChange: (Int) -> Unit) {
    BoxWithConstraints(Modifier.width(96.dp).height(22.dp).pointerHoverIcon(PointerIcon.Hand)) {
        val wPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        fun v(x: Float) = ((x / wPx).coerceIn(0f, 1f) * VOLUME_MAX).toInt()
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onChange(v(it.x)) } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> onChange(v(change.position.x)) } },
            contentAlignment = Alignment.CenterStart,
        ) {
            val f = (volume.coerceIn(0, VOLUME_MAX) / VOLUME_MAX.toFloat())
            Box(Modifier.fillMaxWidth().height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.22f)))
            Box(Modifier.fillMaxWidth(f).height(4.dp).clip(W4.Pill).background(if (volume > 100) W4.Brand else W4.Action))
            Box(
                Modifier.padding(start = with(LocalDensity.current) { (wPx * 100f / VOLUME_MAX).toDp() })
                    .width(1.5.dp).height(10.dp).background(Color.White.copy(alpha = 0.55f)),
            )
        }
    }
}

/**
 * Rodinha do mouse em cima do vídeo muda o volume (de 5 em 5).
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.volumeNaRodinha(p: PlayerController, onChange: () -> Unit = {}): Modifier =
    onPointerEvent(PointerEventType.Scroll) { ev ->
        val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
        if (dy != 0f) {
            val base = if (p.muted) 0 else p.volume
            p.changeVolume(base + if (dy < 0) 5 else -5)
            onChange()
        }
    }

/**
 * Player embutido do Ao vivo (Tela única): controles W4LLE que aparecem ao passar o mouse
 * (pausar, mudo, volume, áudio/legendas, fonte e tela cheia). A rodinha do mouse muda o volume.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PreviewPlayer(p: PlayerController, onFullscreen: () -> Unit, modifier: Modifier = Modifier) {
    var hover by remember { mutableStateOf(false) }
    var lastMove by remember { mutableStateOf(0L) }
    var painel by remember { mutableStateOf(PainelPlayer.NENHUM) }
    val menuOpen = painel != PainelPlayer.NENHUM
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(hover, lastMove, menuOpen, p.playing) {
        visible = hover || menuOpen || !p.playing
        if (!hover || menuOpen || !p.playing) return@LaunchedEffect
        delay(2600)
        visible = false
    }

    Box(
        modifier
            .onPointerEvent(PointerEventType.Enter) { hover = true; lastMove = System.currentTimeMillis() }
            .onPointerEvent(PointerEventType.Exit) { hover = false }
            .onPointerEvent(PointerEventType.Move) { hover = true; lastMove = System.currentTimeMillis() }
            .volumeNaRodinha(p) { lastMove = System.currentTimeMillis() },
    ) {
        VideoView(
            player = p,
            modifier = Modifier.fillMaxSize(),
            onClick = { if (menuOpen) painel = PainelPlayer.NENHUM else lastMove = System.currentTimeMillis() },
            onDoubleClick = onFullscreen,
        )

        if (p.status != null && p.error == null) {
            Box(
                Modifier.align(Alignment.Center).offset(y = 44.dp).clip(W4.Pill)
                    .background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(p.status ?: "", color = W4.TextSecondary, fontSize = 12.sp)
            }
        }

        AnimatedVisibility(
            visible = visible && p.error == null,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(200)),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
                    .padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BotaoControlePlayer(
                    icone = if (p.playing) Lucide.Pause else Lucide.Play,
                    descricao = if (p.playing) "Pausar" else "Assistir",
                    preenchido = true,
                    tamanho = 36.dp,
                    iconeTamanho = 17.dp,
                ) { p.togglePause(); lastMove = System.currentTimeMillis() }

                val volIcon = when {
                    p.muted || p.volume == 0 -> Lucide.VolumeX
                    p.volume < 50 -> Lucide.Volume1
                    else -> Lucide.Volume2
                }
                BotaoControlePlayer(volIcon, if (p.muted) "Ativar som" else "Silenciar", tamanho = 36.dp, iconeTamanho = 17.dp) {
                    p.toggleMute(); lastMove = System.currentTimeMillis()
                }
                VolumeBar(if (p.muted) 0 else p.volume) { p.changeVolume(it); lastMove = System.currentTimeMillis() }
                Text(
                    if (p.muted) "Mudo" else "${p.volume}%",
                    Modifier.padding(start = 6.dp),
                    color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                )

                Spacer(Modifier.weight(1f))

                if (p.sources.size > 1) {
                    BotaoControlePlayer(
                        icone = Lucide.SlidersHorizontal,
                        descricao = "Trocar fonte",
                        ativo = painel == PainelPlayer.FONTES,
                        tamanho = 36.dp,
                        iconeTamanho = 17.dp,
                    ) { painel = if (painel == PainelPlayer.FONTES) PainelPlayer.NENHUM else PainelPlayer.FONTES }
                }
                BotaoControlePlayer(
                    icone = Lucide.Captions,
                    descricao = "Áudio e legendas",
                    ativo = painel == PainelPlayer.FAIXAS,
                    tamanho = 36.dp,
                    iconeTamanho = 17.dp,
                ) { painel = if (painel == PainelPlayer.FAIXAS) PainelPlayer.NENHUM else PainelPlayer.FAIXAS }
                BotaoControlePlayer(
                    icone = Lucide.Maximize,
                    descricao = "Tela cheia",
                    tamanho = 36.dp,
                    iconeTamanho = 17.dp,
                ) { onFullscreen() }
            }
        }

        if (painel == PainelPlayer.FONTES && p.sources.size > 1) {
            PainelFontesPlayer(
                p = p,
                onFechar = { painel = PainelPlayer.NENHUM },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 56.dp),
            )
        }
        if (painel == PainelPlayer.FAIXAS) {
            PainelFaixasPlayer(
                p = p,
                onFechar = { painel = PainelPlayer.NENHUM },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 56.dp),
            )
        }
    }
}
