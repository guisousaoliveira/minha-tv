package dev.guisousa.minhatv.desktop.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.BarraJanela
import dev.guisousa.minhatv.desktop.ui.LocalNav
import dev.guisousa.minhatv.desktop.ui.hora
import dev.guisousa.minhatv.desktop.ui.relogio
import dev.guisousa.minhatv.desktop.v2.BotaoIconeVidro
import dev.guisousa.minhatv.desktop.v2.BotaoPrimario
import dev.guisousa.minhatv.desktop.v2.BotaoVidro
import dev.guisousa.minhatv.desktop.v2.Lucide
import dev.guisousa.minhatv.desktop.v2.LucideIcon
import dev.guisousa.minhatv.desktop.v2.W4
import dev.guisousa.minhatv.desktop.v2.W4Ease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val formato = dev.guisousa.minhatv.data.Settings.state.collectAsState().value.formatoImagem
    Box(
        modifier.clipToBounds().background(W4.BgDeep).then(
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
                // formato da imagem (Ajustes): 0 = original com faixas, 1 = preencher cortando as bordas, 2 = esticar
                val sx = size.width / w; val sy = size.height / h
                val s = if (formato == 1) maxOf(sx, sy) else minOf(sx, sy)
                val dw = if (formato == 2) size.width else w * s
                val dh = if (formato == 2) size.height else h * s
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

private enum class PainelPlayer { NENHUM, FONTES, AUDIO, LEGENDAS, VERSAO, VELOCIDADE, EPISODIOS, CANAIS }

private val VELOCIDADES = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * Player em tela cheia no visual do W4LLE, espelhando o PlayerV2 do celular:
 * - Topo com logo oficial do TMDB, pílula T1 · E2 + nome real do episódio, classificação/nota/meta e seletor de Fonte;
 * - Centro com -10s, Play/Pause branco cheio e +10s (ou canal anterior/próximo no Ao vivo);
 * - Base com linha do tempo em ciano, volume e pílulas de vidro (Episódios, Áudio/Legendas, Dublado/Legendado,
 *   Velocidade, Minha lista, Episódio anterior/próximo e Tela cheia);
 * - Painéis laterais deslizantes à direita (inclusive lista completa de episódios com capas do TMDB) e cartão "A seguir".
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen() {
    val nav = LocalNav.current
    val p = nav.player
    val e = p.item
    val lib by Repository.library.collectAsState()
    val epg by Repository.epg.collectAsState()
    val user by UserLibrary.state.collectAsState()

    var lastMove by remember { mutableStateOf(System.currentTimeMillis()) }
    var visible by remember { mutableStateOf(true) }
    var painel by remember { mutableStateOf(PainelPlayer.NENHUM) }
    val menuOpen = painel != PainelPlayer.NENHUM

    // Carrega detalhes do TMDB (logo, classificação, nota, gêneros, duração) para filme ou série
    val showAtual = remember(e?.url, lib.version) { e?.let { Repository.showOf(it) } }
    val tmdbIdCatalogo = remember(e?.url, showAtual?.key, lib.version) {
        when (e?.type) {
            ContentType.MOVIE -> Repository.tmdbDe(e)
            ContentType.SERIES -> showAtual?.let { Repository.tmdbDe(it) } ?: Repository.tmdbDe(e)
            else -> null
        }
    }
    // se o título não veio mapeado no tmdb.json (ou é do Fenix), acha o código no TMDB pelo nome
    val tmdbId by produceState<Long?>(tmdbIdCatalogo, tmdbIdCatalogo, e?.url, e?.type) {
        if (tmdbIdCatalogo != null) { value = tmdbIdCatalogo; return@produceState }
        if (e == null || e.type == ContentType.LIVE || !Repository.tmdb.temChave) { value = null; return@produceState }
        val querSerie = e.type == ContentType.SERIES
        val consulta = (if (querSerie) (showAtual?.name ?: e.seriesName ?: e.name) else e.name)
            .replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()
        value = if (consulta.length < 2) null else withContext(Dispatchers.IO) {
            runCatching { Repository.tmdb.buscar(consulta) }.getOrNull()
                ?.itens?.firstOrNull { it.serie == querSerie }?.id
        }
    }
    val detalhes by produceState<TmdbCore.Detalhes?>(null, tmdbId, e?.type) {
        value = if (tmdbId == null || !Repository.tmdb.temChave) null
        else withContext(Dispatchers.IO) {
            val tipo = if (e?.type == ContentType.SERIES) "tv" else "movie"
            runCatching { Repository.tmdb.detalhes(tipo, tmdbId!!) }.getOrNull()
        }
    }

    // Cache de episódios do TMDB por temporada (nome, sinopse, imagem e duração)
    val tmdbTemporadas = remember(tmdbId) { mutableStateMapOf<Int, Map<Int, TmdbCore.Episodio>>() }
    LaunchedEffect(tmdbId, e?.season, p.nextEpisode?.season) {
        val id = tmdbId ?: return@LaunchedEffect
        if (!Repository.tmdb.temChave) return@LaunchedEffect
        val temps = listOfNotNull(e?.season, p.nextEpisode?.season).filter { it > 0 }.distinct()
        temps.forEach { t ->
            if (t !in tmdbTemporadas) {
                val lista = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.temporada(id, t) }.getOrDefault(emptyList()) }
                if (lista.isNotEmpty()) tmdbTemporadas[t] = lista.associateBy { it.numero }
            }
        }
    }

    val epTmdbAtual = e?.season?.let { t -> e.episode?.let { n -> tmdbTemporadas[t]?.get(n) } }
    val epTmdbProximo = p.awaitingNext?.season?.let { t -> p.awaitingNext?.episode?.let { n -> tmdbTemporadas[t]?.get(n) } }

    // Contagem regressiva do cartão "A seguir" quando um episódio termina
    var segundosProximo by remember(p.awaitingNext?.url) { mutableIntStateOf(8) }
    LaunchedEffect(p.awaitingNext?.url) {
        val prox = p.awaitingNext ?: return@LaunchedEffect
        segundosProximo = 8
        while (segundosProximo > 0) {
            delay(1000)
            segundosProximo--
        }
        if (p.awaitingNext?.url == prox.url) p.open(prox)
    }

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

    val versoesDisponiveis = remember(p.sources) {
        p.sources.mapNotNull { it.version }.distinct()
    }
    val versaoAtual = p.sources.getOrNull(p.sourceIndex)?.version
        ?: e?.let { Repository.versionFor(it) }
    val itemLista: Any? = showAtual ?: e
    val naLista = remember(itemLista, user.minhaLista) {
        itemLista != null && Repository.naLista(itemLista, user.minhaLista)
    }

    val paddingTopo = if (!nav.fullscreen && BarraJanela.ativa) (BarraJanela.ALTURA_DP + 6).dp else 20.dp
    val carregando = p.item != null && p.error == null && (!p.hasVideo || p.buffering)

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

        // Card de erro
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
        } else if (p.status != null && !visible) {
            Box(
                Modifier.align(Alignment.Center).offset(y = 54.dp).clip(W4.Pill)
                    .background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(p.status ?: "", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Controles (topo com logo/ep/meta + centro + base com barra ciano e pílulas)
        AnimatedVisibility(
            visible = (visible || p.error != null) && p.awaitingNext == null,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(200, easing = W4Ease)),
            exit = fadeOut(tween(220, easing = W4Ease)),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Degradês de proteção do topo e da base
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(0.42f).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent))),
                )
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(0.42f).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f)))),
                )

                // =============================================================================================
                // TOPO: Voltar + Logo oficial do TMDB (ou título) + T1 · E2 + Nome do Ep + Nota/Meta + Fonte
                // =============================================================================================
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = paddingTopo),
                    verticalAlignment = Alignment.Top,
                ) {
                    BotaoIconeVidro(Lucide.ArrowLeft, "Voltar") { nav.back() }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f).padding(top = 1.dp)) {
                        val tituloPrincipal = when (e?.type) {
                            ContentType.SERIES -> detalhes?.titulo ?: e.seriesName ?: e.name
                            else -> detalhes?.titulo ?: e?.name ?: ""
                        }
                        val logoPath = detalhes?.logo
                        if (logoPath != null) {
                            AsyncImage(
                                model = TmdbCore.img(logoPath, "w500"),
                                contentDescription = tituloPrincipal,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.CenterStart,
                                modifier = Modifier.heightIn(max = 50.dp).widthIn(max = 260.dp),
                            )
                        } else {
                            if (e?.group?.isNotBlank() == true && e.type != ContentType.SERIES) {
                                Text(e.group, color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                tituloPrincipal, color = W4.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Episódio: pílula "T1 · E2" + nome do episódio do TMDB (ou fallback limpo)
                        if (e?.type == ContentType.SERIES && e.season != null && e.episode != null) {
                            val nomeEp = epTmdbAtual?.nome?.takeIf { it.isNotBlank() }
                                ?: nomeEpisodioLimpo(e)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.height(24.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.14f))
                                        .border(1.dp, W4.Border, W4.Pill).padding(horizontal = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("T${e.season} · E${e.episode}", color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                if (!nomeEp.isNullOrBlank()) {
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        nomeEp, color = W4.Text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        // Ao vivo: o que está passando agora no guia EPG
                        if (e?.type == ContentType.LIVE) {
                            val agoraProg = epg.current(e, System.currentTimeMillis())
                            if (agoraProg != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "${agoraProg.title}  ·  ${hora(agoraProg.start)} – ${hora(agoraProg.stop)}",
                                    color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // Classificação indicativa + Nota + Ano / Duração / Gêneros (igual ao celular)
                        val d = detalhes
                        if (d != null && e?.type != ContentType.LIVE) {
                            val durMin = epTmdbAtual?.duracao ?: d.duracao
                            val meta = listOfNotNull(
                                d.ano,
                                TmdbCore.duracaoTexto(durMin),
                                d.generos.take(2).joinToString(", ").takeIf { it.isNotBlank() },
                            ).joinToString(" · ").takeIf { it.isNotBlank() }
                            if (d.classificacao != null || d.nota > 0 || meta != null) {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    d.classificacao?.let { SeloClassificacaoPlayer(it) }
                                    if (d.nota > 0) PilulaNotaPlayer(d.nota)
                                    meta?.let {
                                        Text(it, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(16.dp))

                    // Seletor de fonte no topo direito (igual ao PlayerV2 do celular / site)
                    if (p.sources.isNotEmpty()) {
                        val hoverFonte = remember { MutableInteractionSource() }
                        val sobFonte by hoverFonte.collectIsHoveredAsState()
                        val rotuloFonte = if (p.sources.size > 1) "Fonte ${p.sourceIndex + 1}/${p.sources.size}" else "Fonte 1"
                        Row(
                            Modifier.height(38.dp).clip(W4.Pill)
                                .background(if (painel == PainelPlayer.FONTES) W4.Action else if (sobFonte) Color(0xDD1E2028) else W4.Glass)
                                .border(1.dp, if (painel == PainelPlayer.FONTES) W4.Action else W4.BorderStrong, W4.Pill)
                                .hoverable(hoverFonte).pointerHoverIcon(PointerIcon.Hand)
                                .clickable(interactionSource = hoverFonte, indication = null) {
                                    painel = if (painel == PainelPlayer.FONTES) PainelPlayer.NENHUM else PainelPlayer.FONTES
                                    lastMove = System.currentTimeMillis()
                                }
                                .padding(start = 13.dp, end = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val corF = if (painel == PainelPlayer.FONTES) W4.OnAction else W4.Text
                            LucideIcon(Lucide.MonitorPlay, corF, size = 16.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(rotuloFonte, color = corF, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Spacer(Modifier.width(4.dp))
                            LucideIcon(Lucide.ChevronDown, if (painel == PainelPlayer.FONTES) W4.OnAction else W4.TextSecondary, size = 15.dp)
                        }
                    }
                }

                // =============================================================================================
                // CENTRO: -10s / Play-Pause branco cheio / +10s (ou Canal anterior / próximo no Ao vivo)
                // =============================================================================================
                if (p.error == null) {
                    Row(
                        Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(36.dp),
                    ) {
                        if (p.live) {
                            BotaoRedondoCentro(Lucide.SkipBack, "Canal anterior") { zap(-1); lastMove = System.currentTimeMillis() }
                            if (carregando) {
                                Box(Modifier.size(64.dp).clip(CircleShape).background(W4.Action), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(28.dp), color = W4.OnAction, strokeWidth = 2.8.dp)
                                }
                            }
                            BotaoRedondoCentro(Lucide.SkipForward, "Próximo canal") { zap(1); lastMove = System.currentTimeMillis() }
                        } else {
                            BotaoPular10(Lucide.RotateCcw, "Voltar 10 segundos") { p.seekBy(-10_000); lastMove = System.currentTimeMillis() }
                            Box(
                                Modifier.size(68.dp).clip(CircleShape).background(W4.Action)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { p.togglePause(); lastMove = System.currentTimeMillis() },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (carregando) {
                                    CircularProgressIndicator(Modifier.size(28.dp), color = W4.OnAction, strokeWidth = 2.8.dp)
                                } else {
                                    LucideIcon(
                                        if (p.playing) Lucide.Pause else Lucide.Play,
                                        W4.OnAction, size = 28.dp, preenchido = true,
                                        modifier = Modifier.offset(x = if (p.playing) 0.dp else 2.dp),
                                        descricao = if (p.playing) "Pausar" else "Continuar",
                                    )
                                }
                            }
                            BotaoPular10(Lucide.RotateCw, "Avançar 10 segundos") { p.seekBy(10_000); lastMove = System.currentTimeMillis() }
                        }
                    }
                }

                // =============================================================================================
                // BASE: Linha do tempo ciano + Volume + Pílulas de vidro (Episódios, Faixas, Versão, Velocidade...)
                // =============================================================================================
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, bottom = 18.dp),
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
                            Text(relogio(p.length), color = W4.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Volume + mudo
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
                            Modifier.width(42.dp),
                            color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        )

                        if (p.live) {
                            Box(Modifier.clip(W4.RadiusXs).background(W4.Live).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text("AO VIVO", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp)
                            }
                        }

                        // Pílulas de ações (mesmas do PlayerV2 do celular)
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Ao vivo: lista dos canais da mesma categoria, para trocar sem sair da tela cheia
                            if (e?.type == ContentType.LIVE) {
                                BotaoPilulaPlayer("Canais", Lucide.Tv, ativo = painel == PainelPlayer.CANAIS) {
                                    painel = if (painel == PainelPlayer.CANAIS) PainelPlayer.NENHUM else PainelPlayer.CANAIS
                                }
                            }
                            if (p.allEpisodes.isNotEmpty()) {
                                BotaoPilulaPlayer("Episódios", Lucide.ListVideo, ativo = painel == PainelPlayer.EPISODIOS) {
                                    painel = if (painel == PainelPlayer.EPISODIOS) PainelPlayer.NENHUM else PainelPlayer.EPISODIOS
                                    lastMove = System.currentTimeMillis()
                                }
                            }
                            if (p.temLegendas) {
                                BotaoPilulaPlayer("Legendas", Lucide.Captions, ativo = painel == PainelPlayer.LEGENDAS) {
                                    painel = if (painel == PainelPlayer.LEGENDAS) PainelPlayer.NENHUM else PainelPlayer.LEGENDAS
                                    lastMove = System.currentTimeMillis()
                                }
                            }
                            if (p.temAudios) {
                                BotaoPilulaPlayer("Áudio", Lucide.Volume2, ativo = painel == PainelPlayer.AUDIO) {
                                    painel = if (painel == PainelPlayer.AUDIO) PainelPlayer.NENHUM else PainelPlayer.AUDIO
                                    lastMove = System.currentTimeMillis()
                                }
                            }
                            if (versoesDisponiveis.size > 1 && versaoAtual != null) {
                                BotaoPilulaPlayer(Repository.versionName(versaoAtual), Lucide.Languages, ativo = painel == PainelPlayer.VERSAO) {
                                    painel = if (painel == PainelPlayer.VERSAO) PainelPlayer.NENHUM else PainelPlayer.VERSAO
                                    lastMove = System.currentTimeMillis()
                                }
                            }
                            if (!p.live) {
                                val velTxt = if (p.rate == 1f) "Velocidade" else "${p.rate.toString().removeSuffix(".0").replace('.', ',')}x"
                                BotaoPilulaPlayer(velTxt, Lucide.Gauge, ativo = painel == PainelPlayer.VELOCIDADE) {
                                    painel = if (painel == PainelPlayer.VELOCIDADE) PainelPlayer.NENHUM else PainelPlayer.VELOCIDADE
                                    lastMove = System.currentTimeMillis()
                                }
                            }
                            if (itemLista != null) {
                                BotaoPilulaPlayer(
                                    texto = if (naLista) "Na lista" else "Minha lista",
                                    icone = if (naLista) Lucide.Check else Lucide.Plus,
                                ) {
                                    Repository.alternarLista(itemLista)
                                    lastMove = System.currentTimeMillis()
                                }
                            }
                            if (!p.live && p.resumedFrom > 0 && p.time < p.resumedFrom + 60_000) {
                                BotaoPilulaPlayer("Do início", Lucide.RefreshCw) { p.seekTo(0); lastMove = System.currentTimeMillis() }
                            }
                        }

                        // Episódio anterior / Próximo episódio + Tela cheia
                        if (!p.live && p.prevEpisode != null) {
                            BotaoIconeVidro(Lucide.SkipBack, "Episódio anterior") { p.prevEpisode?.let { p.open(it) } }
                        }
                        p.nextEpisode?.let { prox ->
                            val rotuloProx = if (e?.season != null && prox.season != null && prox.season != e.season) {
                                "Próxima temporada"
                            } else "Próximo episódio"
                            BotaoPilulaPlayer(rotuloProx, Lucide.SkipForward, primario = true) { p.open(prox) }
                        }
                        BotaoIconeVidro(
                            icone = if (nav.fullscreen) Lucide.Minimize else Lucide.Maximize,
                            descricao = if (nav.fullscreen) "Sair da tela cheia (F)" else "Tela cheia (F)",
                        ) { nav.fullscreen = !nav.fullscreen }
                    }
                }
            }
        }

        // Cartão "A seguir" no fim do episódio (igual ao PlayerV2 do celular)
        p.awaitingNext?.let { prox ->
            Box(Modifier.fillMaxSize().padding(end = 28.dp, bottom = 28.dp), contentAlignment = Alignment.BottomEnd) {
                CartaoASeguirDesktop(
                    rotulo = if (prox.season != null && prox.episode != null) "T${prox.season} · E${prox.episode}" else "",
                    nome = epTmdbProximo?.nome?.takeIf { it.isNotBlank() } ?: nomeEpisodioLimpo(prox) ?: prox.name,
                    imagem = TmdbCore.img(epTmdbProximo?.imagem, "w300") ?: prox.logo,
                    segundos = segundosProximo,
                    onAssistir = { p.open(prox) },
                    onCancelar = { p.cancelarProximo() },
                )
            }
        }

        // Fundo escuro ao abrir qualquer painel lateral
        AnimatedVisibility(menuOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                    .clickable(remember { MutableInteractionSource() }, null) { painel = PainelPlayer.NENHUM },
            )
        }

        // Painel lateral deslizante à direita (Episódios / Fontes / Áudio e legendas / Versão / Velocidade)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            AnimatedVisibility(
                visible = menuOpen,
                enter = slideInHorizontally(tween(240, easing = W4Ease)) { it / 3 } + fadeIn(tween(200)),
                exit = slideOutHorizontally(tween(150, easing = W4Ease)) { it / 3 } + fadeOut(tween(150)),
            ) {
                var ultimoPainel by remember { mutableStateOf(painel) }
                if (menuOpen) ultimoPainel = painel
                when (ultimoPainel) {
                    PainelPlayer.EPISODIOS -> PainelEpisodiosDesktop(
                        tituloSerie = detalhes?.titulo ?: e?.seriesName ?: e?.name ?: "Episódios",
                        episodios = p.allEpisodes,
                        atualUrl = e?.url,
                        tmdbId = tmdbId,
                        tmdbTemporadas = tmdbTemporadas,
                        progresso = user.progresso,
                        jaAssisti = user.jaAssisti,
                        paddingTopo = paddingTopo,
                        onEscolher = { ep -> painel = PainelPlayer.NENHUM; p.open(ep) },
                        onFechar = { painel = PainelPlayer.NENHUM },
                    )
                    PainelPlayer.FONTES -> PainelLateralSimples(
                        titulo = "Fontes",
                        paddingTopo = paddingTopo,
                        onFechar = { painel = PainelPlayer.NENHUM },
                    ) {
                        itemsIndexed(p.sources) { i, src ->
                            val label = listOfNotNull("Fonte ${i + 1}", src.quality?.takeIf { it.isNotBlank() }).joinToString(" · ")
                            val detalhe = src.version?.let { Repository.versionName(it) }
                            LinhaOpcaoPainel(label, detalhe, i == p.sourceIndex) {
                                p.escolherFonte(i)
                                painel = PainelPlayer.NENHUM
                            }
                        }
                    }
                    PainelPlayer.VERSAO -> PainelLateralSimples(
                        titulo = "Idioma da versão",
                        paddingTopo = paddingTopo,
                        onFechar = { painel = PainelPlayer.NENHUM },
                    ) {
                        items(versoesDisponiveis) { v ->
                            val qtd = p.sources.count { it.version == v }
                            LinhaOpcaoPainel(
                                titulo = Repository.versionName(v),
                                detalhe = "$qtd fonte${if (qtd == 1) "" else "s"}",
                                selecionado = v == versaoAtual,
                            ) {
                                p.trocarVersao(v)
                                painel = PainelPlayer.NENHUM
                            }
                        }
                    }
                    PainelPlayer.VELOCIDADE -> PainelLateralSimples(
                        titulo = "Velocidade",
                        paddingTopo = paddingTopo,
                        onFechar = { painel = PainelPlayer.NENHUM },
                    ) {
                        items(VELOCIDADES) { vel ->
                            val label = if (vel == 1f) "Normal (1x)" else "${vel.toString().removeSuffix(".0").replace('.', ',')}x"
                            LinhaOpcaoPainel(label, null, p.rate == vel) {
                                p.definirVelocidade(vel)
                                painel = PainelPlayer.NENHUM
                            }
                        }
                    }
                    PainelPlayer.AUDIO -> PainelAudioLateral(
                        p = p,
                        paddingTopo = paddingTopo,
                        onFechar = { painel = PainelPlayer.NENHUM },
                    )
                    PainelPlayer.LEGENDAS -> PainelLegendasLateral(
                        p = p,
                        paddingTopo = paddingTopo,
                        onFechar = { painel = PainelPlayer.NENHUM },
                    )
                    PainelPlayer.CANAIS -> PainelCanaisDesktop(
                        atual = e,
                        epg = epg,
                        paddingTopo = paddingTopo,
                        onEscolher = { c -> painel = PainelPlayer.NENHUM; if (c.url != e?.url) p.open(c) },
                        onFechar = { painel = PainelPlayer.NENHUM },
                    )
                    PainelPlayer.NENHUM -> {}
                }
            }
        }
    }
}

private fun nomeEpisodioLimpo(e: Entry): String? {
    val serie = e.seriesName
    val bruto = e.name.trim()
    if (bruto.isEmpty() || bruto == serie) return null
    // ignora formato sintético "Série · T1 E2" quando o catálogo não trouxe nome próprio do episódio
    if (Regex("""·\s*T\d+\s*E\d+$""").containsMatchIn(bruto)) return null
    return bruto
}

// =====================================================================================================================
// Selos e botões do Player (mesmo sistema visual do PlayerV2 / DetalhesV2)
// =====================================================================================================================

@Composable
private fun SeloClassificacaoPlayer(c: String) {
    val cor = when (c) {
        "L" -> Color(0xFF0C9447)
        "10" -> Color(0xFF007DC5)
        "12" -> Color(0xFFE5B400)
        "14" -> Color(0xFFE67817)
        "16" -> Color(0xFFD92323)
        "18" -> Color(0xFF1A1A1D)
        else -> W4.SurfaceRaised
    }
    val textoCor = if (c == "12") Color.Black else Color.White
    Box(
        Modifier.height(22.dp).widthIn(min = 24.dp).clip(W4.RadiusXs)
            .background(cor).border(1.dp, Color.White.copy(alpha = 0.25f), W4.RadiusXs)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(c, color = textoCor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun PilulaNotaPlayer(nota: Double) {
    Row(
        Modifier.height(22.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LucideIcon(Lucide.Star, W4.Warning, size = 11.dp, preenchido = true)
        Text("%.1f".format(nota).replace('.', ','), color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BotaoRedondoCentro(icone: List<String>, descricao: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.size(54.dp).clip(CircleShape)
            .background(if (sob) Color(0xDD22242E) else W4.Glass)
            .border(1.dp, W4.BorderStrong, CircleShape)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LucideIcon(icone, W4.Text, size = 22.dp, descricao = descricao)
    }
}

@Composable
private fun BotaoPular10(icone: List<String>, descricao: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.size(54.dp).clip(CircleShape)
            .background(if (sob) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LucideIcon(icone, W4.Text, size = 32.dp, traco = 1.8f, descricao = descricao)
        Text("10", color = W4.Text, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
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
        Modifier.height(38.dp).clip(W4.Pill).background(fundo)
            .border(1.dp, if (destaque) W4.Action else W4.BorderStrong, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        LucideIcon(icone, cor, size = 15.dp, traco = 2.1f, preenchido = primario)
        Text(texto, color = cor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// =====================================================================================================================
// Painéis laterais deslizantes (Episódios com capas TMDB, Fontes, Faixas, Versão, Velocidade)
// =====================================================================================================================

@Composable
private fun PainelLateralSimples(
    titulo: String,
    paddingTopo: Dp,
    onFechar: () -> Unit,
    conteudo: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxHeight().width(360.dp).background(Color(0xF2111216))
            .border(1.dp, W4.Border)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(top = paddingTopo, bottom = 18.dp, start = 14.dp, end = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                titulo.uppercase(), color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp, modifier = Modifier.weight(1f),
            )
            BotaoControlePlayer(Lucide.X, "Fechar", tamanho = 34.dp, iconeTamanho = 17.dp, onClick = onFechar)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp), content = conteudo)
    }
}

/**
 * Lista de canais da mesma categoria do canal que está tocando (como o "Escolher canal" do site):
 * logo, nome e o que passa agora no guia; o canal atual fica marcado e a lista já abre nele.
 */
@Composable
private fun PainelCanaisDesktop(
    atual: Entry?,
    epg: dev.guisousa.minhatv.data.EpgData,
    paddingTopo: Dp,
    onEscolher: (Entry) -> Unit,
    onFechar: () -> Unit,
) {
    val fila by produceState<Pair<List<Entry>, Int>?>(null, atual?.url) {
        value = atual?.let { Repository.channelQueue(it.url) }
    }
    var termo by remember { mutableStateOf("") }
    val lista = fila?.first.orEmpty()
    val filtrados = remember(lista, termo) {
        val t = termo.trim()
        if (t.isEmpty()) lista else lista.filter { it.name.contains(t, ignoreCase = true) }
    }
    val estadoLista = rememberLazyListState()
    // abre já mostrando o canal atual (com dois acima, para dar contexto)
    LaunchedEffect(fila) {
        val i = fila?.second ?: return@LaunchedEffect
        estadoLista.scrollToItem((i - 2).coerceAtLeast(0))
    }
    val agora = remember(fila) { System.currentTimeMillis() }

    Column(
        Modifier.fillMaxHeight().width(400.dp).background(Color(0xF2111216))
            .border(1.dp, W4.Border)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(top = paddingTopo, bottom = 18.dp, start = 14.dp, end = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CANAIS", color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                atual?.group?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            BotaoControlePlayer(Lucide.X, "Fechar", tamanho = 34.dp, iconeTamanho = 17.dp, onClick = onFechar)
        }
        // campo "Procurar canal..." em pílula
        Row(
            Modifier.padding(horizontal = 4.dp).padding(bottom = 12.dp).fillMaxWidth().height(42.dp).clip(W4.Pill)
                .background(Color.White.copy(alpha = 0.07f)).border(1.dp, W4.Border, W4.Pill)
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(Lucide.Search, W4.TextMuted, size = 16.dp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (termo.isEmpty()) Text("Procurar canal...", color = W4.TextMuted, fontSize = 14.sp, maxLines = 1)
                androidx.compose.foundation.text.BasicTextField(
                    value = termo,
                    onValueChange = { termo = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = W4.Text, fontSize = 14.sp, fontFamily = W4.Inter),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(W4.Action),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (termo.isNotEmpty()) {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).pointerHoverIcon(PointerIcon.Hand).clickable { termo = "" },
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.X, W4.TextMuted, size = 14.dp) }
            }
        }
        when {
            fila == null -> Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                Text("Carregando canais...", color = W4.TextMuted, fontSize = 13.sp)
            }
            filtrados.isEmpty() -> Column(
                Modifier.fillMaxWidth().padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LucideIcon(Lucide.Search, W4.TextMuted, size = 24.dp)
                Spacer(Modifier.height(8.dp))
                Text("Nenhum canal encontrado", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Tente outro nome.", color = W4.TextMuted, fontSize = 12.5.sp)
            }
            else -> LazyColumn(state = estadoLista, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(filtrados, key = { i, c -> "${c.url}:$i" }) { _, c ->
                    LinhaCanalPainel(c, epg.current(c, agora)?.title, c.url == atual?.url) { onEscolher(c) }
                }
            }
        }
    }
}

@Composable
private fun LinhaCanalPainel(c: Entry, programa: String?, aqui: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().clip(W4.RadiusSm)
            .background(
                when {
                    aqui -> Color.White.copy(alpha = 0.12f)
                    sob -> Color.White.copy(alpha = 0.07f)
                    else -> Color.Transparent
                },
            )
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 64.dp, height = 40.dp).clip(W4.RadiusSm).background(Color.Black.copy(alpha = 0.4f))
                .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusSm),
            contentAlignment = Alignment.Center,
        ) {
            if (!c.logo.isNullOrBlank()) {
                AsyncImage(c.logo, c.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
            } else {
                LucideIcon(Lucide.Radio, W4.TextMuted, size = 18.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(programa ?: "Sem guia disponível", color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (aqui) {
            Spacer(Modifier.width(8.dp))
            LucideIcon(Lucide.Check, W4.Text, size = 14.dp, traco = 2.8f)
            Spacer(Modifier.width(4.dp))
            Text("Agora", color = W4.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LinhaOpcaoPainel(titulo: String, detalhe: String?, selecionado: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(W4.RadiusSm)
            .background(
                when {
                    selecionado -> Color.White.copy(alpha = 0.14f)
                    sob -> Color.White.copy(alpha = 0.08f)
                    else -> Color.Transparent
                },
            )
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = W4.Text, fontSize = 14.sp, fontWeight = if (selecionado) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detalhe?.let { Text(it, color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (selecionado) {
            Spacer(Modifier.width(8.dp))
            LucideIcon(Lucide.Check, W4.Text, size = 16.dp)
        }
    }
}

@Composable
private fun PainelAudioLateral(p: PlayerController, paddingTopo: Dp, onFechar: () -> Unit) {
    val audios = p.faixasAudio.ifEmpty { p.audioTracks().filter { it.id >= 0 } }
    var curA by remember { mutableIntStateOf(p.audioTrack()) }

    PainelLateralSimples("Áudio", paddingTopo, onFechar) {
        items(audios, key = { "a:${it.id}" }) { t ->
            LinhaOpcaoPainel(t.name, null, t.id == curA) { curA = t.id; p.setAudioTrack(t.id); onFechar() }
        }
    }
}

@Composable
private fun PainelLegendasLateral(p: PlayerController, paddingTopo: Dp, onFechar: () -> Unit) {
    val subs = p.faixasLegenda.ifEmpty { p.subtitleTracks() }
    var curS by remember { mutableIntStateOf(p.subtitleTrack()) }

    PainelLateralSimples("Legendas", paddingTopo, onFechar) {
        items(subs, key = { "s:${it.id}" }) { t ->
            val nome = if (t.id < 0) "Desligadas" else t.name
            LinhaOpcaoPainel(nome, null, t.id == curS) { curS = t.id; p.setSubtitleTrack(t.id); onFechar() }
        }
    }
}

@Composable
private fun PainelEpisodiosDesktop(
    tituloSerie: String,
    episodios: List<Entry>,
    atualUrl: String?,
    tmdbId: Long?,
    tmdbTemporadas: MutableMap<Int, Map<Int, TmdbCore.Episodio>>,
    progresso: Map<String, dev.guisousa.minhatv.data.Progresso>,
    jaAssisti: Map<String, Long>,
    paddingTopo: Dp,
    onEscolher: (Entry) -> Unit,
    onFechar: () -> Unit,
) {
    val temporadas = remember(episodios) { episodios.map { it.season ?: -1 }.distinct().sorted() }
    val tempAtual = remember(episodios, atualUrl) {
        episodios.firstOrNull { it.url == atualUrl }?.season ?: temporadas.firstOrNull() ?: -1
    }
    var temporada by remember(tempAtual) { mutableIntStateOf(tempAtual) }
    val daTemporada = remember(episodios, temporada) { episodios.filter { (it.season ?: -1) == temporada } }
    val lista = rememberLazyListState()

    // Busca nomes, capas e sinopses do TMDB quando troca de aba de temporada
    LaunchedEffect(tmdbId, temporada) {
        val id = tmdbId ?: return@LaunchedEffect
        if (temporada > 0 && temporada !in tmdbTemporadas && Repository.tmdb.temChave) {
            val eps = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.temporada(id, temporada) }.getOrDefault(emptyList()) }
            if (eps.isNotEmpty()) tmdbTemporadas[temporada] = eps.associateBy { it.numero }
        }
    }
    LaunchedEffect(temporada) {
        lista.scrollToItem(daTemporada.indexOfFirst { it.url == atualUrl }.coerceAtLeast(0))
    }

    Column(
        Modifier.fillMaxHeight().width(470.dp).background(W4.Surface.copy(alpha = 0.97f))
            .border(1.dp, W4.Border)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(top = paddingTopo),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("EPISÓDIOS", color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Text(tituloSerie, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BotaoControlePlayer(Lucide.X, "Fechar", tamanho = 36.dp, iconeTamanho = 18.dp, onClick = onFechar)
        }
        if (temporadas.size > 1) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(temporadas) { t ->
                    val ativo = t == temporada
                    val hover = remember { MutableInteractionSource() }
                    val sob by hover.collectIsHoveredAsState()
                    Box(
                        Modifier.height(34.dp).clip(W4.Pill)
                            .background(if (ativo) W4.Action else Color.White.copy(alpha = if (sob) 0.14f else 0.08f))
                            .border(1.dp, if (ativo) Color.Transparent else W4.BorderStrong, W4.Pill)
                            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                            .clickable(interactionSource = hover, indication = null) { temporada = t }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            when (t) { -1 -> "Outros"; 0 -> "Extras"; else -> "Temporada $t" },
                            color = if (ativo) W4.OnAction else W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Text(
            "${daTemporada.size} episódio${if (daTemporada.size == 1) "" else "s"}",
            color = W4.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp),
        )
        LazyColumn(
            state = lista,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp),
        ) {
            items(daTemporada, key = { it.url }) { ep ->
                val info = ep.episode?.let { tmdbTemporadas[temporada]?.get(it) }
                val prog = progresso[ep.url]?.let { pr -> if (pr.dur > 0) (pr.pos.toFloat() / pr.dur).coerceIn(0f, 1f) else null }
                val visto = ep.url in jaAssisti
                val atual = ep.url == atualUrl
                val hover = remember { MutableInteractionSource() }
                val sob by hover.collectIsHoveredAsState()
                Row(
                    Modifier.fillMaxWidth().clip(W4.RadiusMd)
                        .background(
                            when {
                                atual -> Color.White.copy(alpha = 0.11f)
                                sob -> Color.White.copy(alpha = 0.06f)
                                else -> Color.Transparent
                            },
                        )
                        .border(1.dp, if (atual) W4.BorderStrong else Color.Transparent, W4.RadiusMd)
                        .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null) { onEscolher(ep) }
                        .padding(8.dp),
                ) {
                    Box(Modifier.width(142.dp).aspectRatio(16f / 9f).clip(W4.RadiusSm).background(W4.SurfaceRaised)) {
                        val imgUrl = TmdbCore.img(info?.imagem, "w300")
                        if (imgUrl != null) {
                            AsyncImage(imgUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(
                                ep.episode?.toString() ?: "", color = W4.TextSecondary, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                        if (atual) {
                            Box(
                                Modifier.align(Alignment.Center).size(32.dp).clip(CircleShape).background(W4.Action),
                                contentAlignment = Alignment.Center,
                            ) { LucideIcon(Lucide.Play, W4.OnAction, size = 14.dp, preenchido = true, modifier = Modifier.offset(x = 1.dp)) }
                        }
                        if (prog != null && !visto) {
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(prog).height(3.dp).background(W4.Brand))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(top = 2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                listOfNotNull(ep.episode?.let { "EPISÓDIO $it" }, TmdbCore.duracaoTexto(info?.duracao)).joinToString(" · "),
                                color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
                                maxLines = 1, modifier = Modifier.weight(1f, fill = false),
                            )
                            if (visto) {
                                Spacer(Modifier.width(8.dp))
                                LucideIcon(Lucide.Check, W4.Success, size = 13.dp, traco = 2.6f, descricao = "Visto")
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            info?.nome?.takeIf { it.isNotBlank() } ?: nomeEpisodioLimpo(ep) ?: "Episódio ${ep.episode ?: ""}",
                            color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        info?.sinopse?.takeIf { it.isNotBlank() }?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, color = W4.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CartaoASeguirDesktop(
    rotulo: String,
    nome: String,
    imagem: String?,
    segundos: Int,
    onAssistir: () -> Unit,
    onCancelar: () -> Unit,
) {
    Column(
        Modifier.width(360.dp).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, W4.BorderStrong, W4.RadiusMd)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(128.dp).height(72.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
                imagem?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Box(Modifier.size(34.dp).clip(CircleShape).background(W4.Action), contentAlignment = Alignment.Center) {
                    LucideIcon(Lucide.Play, W4.OnAction, size = 15.dp, preenchido = true, modifier = Modifier.offset(x = 1.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    listOfNotNull("A SEGUIR", rotulo.takeIf { it.isNotBlank() }).joinToString(" · "),
                    color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(nome, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
                Spacer(Modifier.height(2.dp))
                Text("Começa em $segundos s", color = W4.TextSecondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoPrimario("Assistir agora", Lucide.Play, compacto = true, modifier = Modifier.weight(1f).height(40.dp), onClick = onAssistir)
            BotaoVidro("Cancelar", Lucide.X, onClick = onCancelar)
        }
    }
}

// =====================================================================================================================
// Barra de tempo (ciano), Volume e Prévia embutida do Ao vivo
// =====================================================================================================================

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SeekBar(time: Long, length: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    var hover by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier.height(26.dp).pointerHoverIcon(PointerIcon.Hand)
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
            Box(Modifier.fillMaxWidth(frac).height(alturaTrilha).clip(W4.Pill).background(W4.Brand))
            Box(
                Modifier.offset(x = (fullW * frac - 7.dp).coerceIn(0.dp, (fullW - 14.dp).coerceAtLeast(0.dp)))
                    .size(14.dp).clip(CircleShape).background(W4.Action),
            )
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

/** Rodinha do mouse em cima do vídeo muda o volume (de 5 em 5). */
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
                if (p.temLegendas) {
                    BotaoControlePlayer(
                        icone = Lucide.Captions,
                        descricao = "Legendas",
                        ativo = painel == PainelPlayer.LEGENDAS,
                        tamanho = 36.dp,
                        iconeTamanho = 17.dp,
                    ) { painel = if (painel == PainelPlayer.LEGENDAS) PainelPlayer.NENHUM else PainelPlayer.LEGENDAS }
                }
                if (p.temAudios) {
                    BotaoControlePlayer(
                        icone = Lucide.Volume2,
                        descricao = "Áudio",
                        ativo = painel == PainelPlayer.AUDIO,
                        tamanho = 36.dp,
                        iconeTamanho = 17.dp,
                    ) { painel = if (painel == PainelPlayer.AUDIO) PainelPlayer.NENHUM else PainelPlayer.AUDIO }
                }
                BotaoControlePlayer(
                    icone = Lucide.Maximize,
                    descricao = "Tela cheia",
                    tamanho = 36.dp,
                    iconeTamanho = 17.dp,
                ) { onFullscreen() }
            }
        }

        if (painel == PainelPlayer.FONTES && p.sources.size > 1) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 56.dp)
                    .width(240.dp).heightIn(max = 260.dp).clip(W4.RadiusMd)
                    .background(Color(0xEE111216)).border(1.dp, W4.BorderStrong, W4.RadiusMd).padding(8.dp),
            ) {
                Text("FONTES", color = W4.TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                LazyColumn {
                    itemsIndexed(p.sources) { i, src ->
                        val label = listOfNotNull("Fonte ${i + 1}", src.quality?.takeIf { it.isNotBlank() }).joinToString(" · ")
                        LinhaOpcaoPainel(label, null, i == p.sourceIndex) { p.escolherFonte(i); painel = PainelPlayer.NENHUM }
                    }
                }
            }
        }
        if (painel == PainelPlayer.AUDIO) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                PainelAudioLateral(p, paddingTopo = 14.dp) { painel = PainelPlayer.NENHUM }
            }
        }
        if (painel == PainelPlayer.LEGENDAS) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                PainelLegendasLateral(p, paddingTopo = 14.dp) { painel = PainelPlayer.NENHUM }
            }
        }
    }
}
