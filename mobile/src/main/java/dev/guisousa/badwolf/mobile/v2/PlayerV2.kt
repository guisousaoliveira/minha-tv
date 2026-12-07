package dev.guisousa.badwolf.mobile.v2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.player.PlayerControls
import dev.guisousa.minhatv.core.TmdbCore

/*
 * Player do Beta no visual do W4LLE (PlayerView.jsx do site, adaptado ao celular deitado).
 * Só desenha: quem toca o vídeo, troca fonte, guarda posição etc. continua sendo o PlayerActivity,
 * que empurra o estado para cá (PlayerV2Estado) e recebe os toques pelas ações (PlayerV2Acoes).
 */

/** Painel do lado direito (fonte, legendas, episódios...). [fechavel] = tocar fora fecha. */
class PainelV2(
    val titulo: String,
    val itens: List<PlayerControls.Choice>,
    val fechavel: Boolean,
    val escolher: (Int) -> Unit,
    val fechar: () -> Unit,
    /** Só na lista de episódios: desenha abas de temporada e cartões no lugar das linhas simples. */
    val episodios: EpisodiosV2? = null,
)

/** Um episódio da lista do player. [indice] = posição na fila do player (é o que [PainelV2.escolher] recebe). */
data class EpisodioV2(
    val indice: Int,
    /** -1 = a lista não diz a temporada */
    val temporada: Int,
    val numero: Int?,
    val nome: String,
    val sinopse: String?,
    val imagem: String?,
    val duracao: String?,
    val progresso: Float?,
    val visto: Boolean,
    val atual: Boolean,
)

/** Os episódios mudam depois de abertos: os nomes e imagens do TMDB chegam alguns instantes depois. */
class EpisodiosV2(itens: List<EpisodioV2>) {
    var itens by mutableStateOf(itens)
}

/** Cartão "A seguir" do fim do episódio, com a contagem regressiva. */
data class ASeguirV2(val rotulo: String, val nome: String, val imagem: String?, val segundos: Int)

class PlayerV2Estado {
    var visivel by mutableStateOf(false)
    var aoVivo by mutableStateOf(false)
    var tocando by mutableStateOf(true)
    var titulo by mutableStateOf("")
    var logo by mutableStateOf<String?>(null)
    /** Categoria (filme) ou "3 · Esportes" (canal). Some quando há logo/episódio para não lotar o topo. */
    var grupo by mutableStateOf("")
    /** "T1 · E2" */
    var episodio by mutableStateOf<String?>(null)
    var nomeEpisodio by mutableStateOf<String?>(null)
    var classificacao by mutableStateOf<String?>(null)
    var nota by mutableStateOf(0.0)
    var votos by mutableStateOf(0)
    /** "2024 · 2h 10min · Ação, Drama" */
    var meta by mutableStateOf<String?>(null)
    /** Ao vivo: o que está passando agora. */
    var agora by mutableStateOf<String?>(null)
    var posicao by mutableLongStateOf(0L)
    var duracao by mutableLongStateOf(0L)
    var fonte by mutableStateOf("Fonte")
    var versao by mutableStateOf<String?>(null)
    var naLista by mutableStateOf(false)
    var temEpisodios by mutableStateOf(false)
    /** Só mostra Legendas/Áudio quando há legenda / mais de um áudio para escolher. */
    var temLegendas by mutableStateOf(false)
    var temAudios by mutableStateOf(false)
    var temAnterior by mutableStateOf(false)
    /** null = não tem próximo; senão o texto do botão ("Próximo episódio" / "Próxima temporada"). */
    var proximo by mutableStateOf<String?>(null)
    var painel by mutableStateOf<PainelV2?>(null)
    var aSeguir by mutableStateOf<ASeguirV2?>(null)
    /** Carregando (abrindo, buffer ou reconectando). Um aviso só: vira o botão de play quando os controles estão na tela. */
    var carregando by mutableStateOf(false)
    var textoCarregando by mutableStateOf("Carregando…")
    var fonteCarregando by mutableStateOf("")
}

class PlayerV2Acoes(
    val voltar: () -> Unit,
    val tocarNaTela: () -> Unit,
    val playPause: () -> Unit,
    val pular: (Long) -> Unit,
    val buscar: (Float) -> Unit,
    val mexeu: () -> Unit,
    val fonte: () -> Unit,
    val versao: () -> Unit,
    val legendas: () -> Unit,
    val audio: () -> Unit,
    val tela: () -> Unit,
    val velocidade: () -> Unit,
    val episodios: () -> Unit,
    val canais: () -> Unit,
    val lista: () -> Unit,
    val anterior: () -> Unit,
    val proximo: () -> Unit,
    val assistirAgora: () -> Unit,
    val cancelarProximo: () -> Unit,
)

private val tempoRapido = tween<Float>(240, easing = W4Ease)

@Composable
fun PlayerV2(estado: PlayerV2Estado, acoes: PlayerV2Acoes) {
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { acoes.tocarNaTela() } },
    ) {
        AnimatedVisibility(estado.visivel, enter = fadeIn(tempoRapido), exit = fadeOut(tempoRapido)) {
            Controles(estado, acoes)
        }
        // sem os controles, o carregando fica sozinho no mesmo lugar e tamanho do botão de play:
        // quando os controles aparecem, a bolinha continua girando dentro do botão (antes um sumia e o outro aparecia)
        AnimatedVisibility(
            estado.carregando && !estado.visivel && estado.painel == null,
            enter = fadeIn(tempoRapido), exit = fadeOut(tempoRapido),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).border(1.dp, W4.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Girando(W4.Text) }
                Column(
                    Modifier.padding(top = 64.dp + 16.dp + 64.dp).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(estado.textoCarregando, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    if (estado.fonteCarregando.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(estado.fonteCarregando, color = W4.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        estado.aSeguir?.let { s ->
            Box(Modifier.fillMaxSize().padding(end = 24.dp, bottom = 24.dp), contentAlignment = Alignment.BottomEnd) {
                CartaoASeguir(s, acoes)
            }
        }
        val painel = estado.painel
        AnimatedVisibility(painel != null, enter = fadeIn(tempoRapido), exit = fadeOut(tempoRapido)) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                    .clickable(remember { MutableInteractionSource() }, null) { if (estado.painel?.fechavel == true) estado.painel?.fechar?.invoke() },
            )
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            AnimatedVisibility(
                painel != null,
                enter = slideInHorizontally(tween(240, easing = W4Ease)) { it / 3 } + fadeIn(tempoRapido),
                exit = slideOutHorizontally(tween(150, easing = W4Ease)) { it / 3 } + fadeOut(tween(150)),
            ) {
                // guarda o último painel enquanto ele sai, para a animação não ficar vazia
                var ultimo by remember { mutableStateOf(painel) }
                if (painel != null) ultimo = painel
                ultimo?.let { Painel(it) }
            }
        }
    }
}

/**
 * Bolinha de carregando. Gira pelo relógio dos quadros, e não por animação do Compose:
 * com as animações do sistema desligadas, a animação padrão fica parada (igual ao ProgressBar antigo).
 */
@Composable
internal fun Girando(cor: Color, tamanho: androidx.compose.ui.unit.Dp = 26.dp, traco: androidx.compose.ui.unit.Dp = 2.5.dp) {
    var angulo by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val inicio = androidx.compose.runtime.withFrameNanos { it }
        while (true) androidx.compose.runtime.withFrameNanos { agora -> angulo = ((agora - inicio) / 1_000_000L % 900L) * 360f / 900f }
    }
    androidx.compose.foundation.Canvas(Modifier.size(tamanho)) {
        val s = traco.toPx()
        drawCircle(cor.copy(alpha = 0.2f), radius = (size.minDimension - s) / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(s))
        drawArc(
            cor, angulo, 100f, false,
            topLeft = androidx.compose.ui.geometry.Offset(s / 2, s / 2),
            size = androidx.compose.ui.geometry.Size(size.width - s, size.height - s),
            style = androidx.compose.ui.graphics.drawscope.Stroke(s, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Controles (topo com a logo, centro com play, baixo com a barra de tempo e os botões)
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun Controles(estado: PlayerV2Estado, acoes: PlayerV2Acoes) {
    Box(Modifier.fillMaxSize()) {
        // escurece só em cima e embaixo, onde ficam os textos (sem brilho colorido)
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.55f).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent))),
        )
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.5f).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))),
        )
        Topo(estado, acoes, Modifier.align(Alignment.TopStart))
        Centro(estado, acoes, Modifier.align(Alignment.Center))
        Baixo(estado, acoes, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Topo(estado: PlayerV2Estado, acoes: PlayerV2Acoes, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp), verticalAlignment = Alignment.Top) {
        BotaoRedondo(Lucide.ArrowLeft, "Voltar", onClick = acoes.voltar)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            val logo = estado.logo
            if (logo != null) {
                AsyncImage(
                    TmdbCore.img(logo, "w500"), estado.titulo, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                    modifier = Modifier.heightIn(max = 44.dp).widthIn(max = 220.dp),
                )
            } else {
                if (estado.grupo.isNotBlank() && estado.episodio == null) {
                    Text(estado.grupo, color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(estado.titulo, color = W4.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 26.sp)
            }
            estado.episodio?.let { ep ->
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.height(24.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.1f)).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        Text(ep, color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    estado.nomeEpisodio?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(it, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            estado.agora?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (estado.classificacao != null || estado.nota > 0 || estado.meta != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    estado.classificacao?.let { SeloClassificacao(it); Spacer(Modifier.width(8.dp)) }
                    if (estado.nota > 0) { PilulaNota(estado.nota, estado.votos); Spacer(Modifier.width(8.dp)) }
                    estado.meta?.let { Text(it, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        // seletor de fonte do site: pílula de vidro com o nome e a seta
        Row(
            Modifier.height(36.dp).clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
                .clickable(onClick = acoes.fonte).padding(start = 12.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(Lucide.MonitorPlay, W4.Text, size = 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(estado.fonte, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            LucideIcon(Lucide.ChevronDown, W4.TextSecondary, size = 16.dp)
        }
    }
}

@Composable
private fun Centro(estado: PlayerV2Estado, acoes: PlayerV2Acoes, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        if (estado.aoVivo) {
            BotaoRedondo(Lucide.SkipBack, "Canal anterior", tamanho = 52.dp, tamanhoIcone = 22.dp, onClick = acoes.anterior)
            // canal carregando com os controles abertos: a bolinha fica entre os dois botões
            if (estado.carregando) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(W4.Action), contentAlignment = Alignment.Center) { Girando(W4.OnAction) }
            }
            BotaoRedondo(Lucide.SkipForward, "Próximo canal", tamanho = 52.dp, tamanhoIcone = 22.dp, onClick = acoes.proximo)
        } else {
            BotaoPular(Lucide.RotateCcw, "Voltar 10 segundos") { acoes.pular(-10_000) }
            // o branco é a cor de ação: play/pause é o único botão cheio do centro
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(W4.Action).clickable(onClick = acoes.playPause),
                contentAlignment = Alignment.Center,
            ) {
                if (estado.carregando) Girando(W4.OnAction)
                else LucideIcon(
                    if (estado.tocando) Lucide.Pause else Lucide.Play, W4.OnAction, size = 26.dp, preenchido = true,
                    modifier = Modifier.padding(start = if (estado.tocando) 0.dp else 3.dp),
                    descricao = if (estado.tocando) "Pausar" else "Continuar",
                )
            }
            BotaoPular(Lucide.RotateCw, "Avançar 10 segundos") { acoes.pular(10_000) }
        }
    }
}

@Composable
private fun BotaoPular(icone: List<String>, descricao: String, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        LucideIcon(icone, W4.Text, size = 30.dp, traco = 1.8f, descricao = descricao)
        Text("10", color = W4.Text, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun Baixo(estado: PlayerV2Estado, acoes: PlayerV2Acoes, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
        if (!estado.aoVivo) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(relogioPlayer(estado.posicao), color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                BarraTempo(estado, acoes, Modifier.weight(1f).padding(horizontal = 12.dp))
                Text(if (estado.duracao > 0) relogioPlayer(estado.duracao) else "--:--", color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (estado.aoVivo) PilulaVidro("Canais", Lucide.Tv, acoes.canais)
                if (estado.temEpisodios) PilulaVidro("Episódios", Lucide.ListVideo, acoes.episodios)
                if (estado.temLegendas) PilulaVidro("Legendas", Lucide.Captions, acoes.legendas)
                if (estado.temAudios) PilulaVidro("Áudio", Lucide.Volume2, acoes.audio)
                estado.versao?.let { PilulaVidro(it, Lucide.Languages, acoes.versao) }
                PilulaVidro("Tela", Lucide.Maximize, acoes.tela)
                if (!estado.aoVivo) PilulaVidro("Velocidade", Lucide.Gauge, acoes.velocidade)
                PilulaVidro("Minha lista", if (estado.naLista) Lucide.Check else Lucide.Plus, acoes.lista)
            }
            if (!estado.aoVivo && (estado.temAnterior || estado.proximo != null)) {
                Spacer(Modifier.width(12.dp))
                if (estado.temAnterior) {
                    BotaoRedondo(Lucide.SkipBack, "Episódio anterior", tamanho = 40.dp, tamanhoIcone = 18.dp, onClick = acoes.anterior)
                    Spacer(Modifier.width(8.dp))
                }
                estado.proximo?.let { BotaoPrimario(it, Lucide.SkipForward, compacto = true, modifier = Modifier.height(40.dp), onClick = acoes.proximo) }
            }
        }
    }
}

/** Barra de tempo: linha fina em cyan (cor de progresso do site) que engrossa ao arrastar. */
@Composable
private fun BarraTempo(estado: PlayerV2Estado, acoes: PlayerV2Acoes, modifier: Modifier) {
    var arrastando by remember { mutableStateOf(false) }
    var fracaoArraste by remember { mutableFloatStateOf(0f) }
    val fracao = if (arrastando) fracaoArraste
    else if (estado.duracao > 0) (estado.posicao.toFloat() / estado.duracao).coerceIn(0f, 1f) else 0f
    BoxWithConstraints(
        modifier.height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> acoes.buscar((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> arrastando = true; fracaoArraste = (o.x / size.width).coerceIn(0f, 1f); acoes.mexeu() },
                    onDragEnd = { arrastando = false; acoes.buscar(fracaoArraste) },
                    onDragCancel = { arrastando = false },
                ) { mudanca, _ -> fracaoArraste = (mudanca.position.x / size.width).coerceIn(0f, 1f); acoes.mexeu() }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val altura = if (arrastando) 6.dp else 4.dp
        Box(Modifier.fillMaxWidth().height(altura).clip(W4.Pill).background(Color.White.copy(alpha = 0.2f)))
        Box(Modifier.fillMaxWidth(fracao).height(altura).clip(W4.Pill).background(W4.Brand))
        Box(
            Modifier.padding(start = (maxWidth * fracao - 7.dp).coerceAtLeast(0.dp)).size(14.dp).clip(CircleShape).background(W4.Text),
        )
    }
}

@Composable
private fun BotaoRedondo(icone: List<String>, descricao: String, tamanho: androidx.compose.ui.unit.Dp = 40.dp, tamanhoIcone: androidx.compose.ui.unit.Dp = 20.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(tamanho).clip(CircleShape).background(W4.Glass).border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, W4.Text, size = tamanhoIcone, descricao = descricao) }
}

@Composable
private fun PilulaVidro(texto: String, icone: List<String>, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(icone, W4.Text, size = 16.dp)
        Spacer(Modifier.width(7.dp))
        Text(texto, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Painel lateral e cartão "A seguir"
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun Painel(p: PainelV2) {
    p.episodios?.let { PainelEpisodios(p, it); return }
    val selecionado = p.itens.indexOfFirst { it.selected }.coerceAtLeast(0)
    val lista = rememberLazyListState(initialFirstVisibleItemIndex = (selecionado - 2).coerceAtLeast(0))
    // 46% da tela, até 380dp (widthIn antes de fillMaxWidth deixava o painel com 46% de 380dp, estreito demais)
    val largura = minOf(380f, LocalConfiguration.current.screenWidthDp * 0.46f).dp
    Column(
        Modifier.fillMaxHeight().width(largura).background(W4.Glass)
            .border(1.dp, W4.Border).clickable(remember { MutableInteractionSource() }, null) {}
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                p.titulo.uppercase(), color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (p.fechavel) {
                Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = p.fechar), contentAlignment = Alignment.Center) {
                    LucideIcon(Lucide.X, W4.TextSecondary, size = 18.dp, descricao = "Fechar")
                }
            }
        }
        LazyColumn(state = lista, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(p.itens) { i, c ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(W4.RadiusSm)
                        .background(if (c.selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { p.escolher(i) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.label, color = W4.Text, fontSize = 14.sp, fontWeight = if (c.selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        c.detail?.let { Text(it, color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    if (c.selected) { Spacer(Modifier.width(8.dp)); LucideIcon(Lucide.Check, W4.Text, size = 16.dp) }
                }
            }
        }
    }
}

/**
 * Episódios: abas de temporada em cima (começa na que está tocando) e um cartão por episódio, com imagem,
 * número, duração, nome e sinopse, como a seção de episódios da tela de Detalhes.
 */
@Composable
private fun PainelEpisodios(p: PainelV2, eps: EpisodiosV2) {
    val itens = eps.itens
    val temporadas = remember(itens) { itens.map { it.temporada }.distinct().sorted() }
    var temporada by remember { mutableStateOf(itens.firstOrNull { it.atual }?.temporada ?: temporadas.firstOrNull() ?: -1) }
    val daTemporada = remember(itens, temporada) { itens.filter { it.temporada == temporada } }
    val lista = rememberLazyListState()
    // ao abrir (e ao trocar de aba), o episódio que está tocando já aparece
    LaunchedEffect(temporada) { lista.scrollToItem(daTemporada.indexOfFirst { it.atual }.coerceAtLeast(0)) }
    val largura = minOf(460f, LocalConfiguration.current.screenWidthDp * 0.55f).dp
    // fundo quase fechado: com sinopse e imagens, o vídeo aparecendo por trás atrapalhava a leitura
    Column(
        Modifier.fillMaxHeight().width(largura).background(W4.Surface.copy(alpha = 0.96f))
            .border(1.dp, W4.Border).clickable(remember { MutableInteractionSource() }, null) {}
            .padding(top = 16.dp),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("EPISÓDIOS", color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Text(p.titulo, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = p.fechar), contentAlignment = Alignment.Center) {
                LucideIcon(Lucide.X, W4.TextSecondary, size = 20.dp, descricao = "Fechar")
            }
        }
        if (temporadas.size > 1) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(temporadas) { t ->
                    val ativo = t == temporada
                    Box(
                        Modifier.height(34.dp).clip(W4.Pill)
                            .background(if (ativo) W4.Action else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (ativo) Color.Transparent else W4.BorderStrong, W4.Pill)
                            .clickable { temporada = t }.padding(horizontal = 14.dp),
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
            state = lista, verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        ) {
            items(daTemporada, key = { it.indice }) { ep -> LinhaEpisodio(ep) { p.escolher(ep.indice) } }
        }
    }
}

@Composable
private fun LinhaEpisodio(ep: EpisodioV2, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(W4.RadiusMd)
            .background(if (ep.atual) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .border(1.dp, if (ep.atual) W4.BorderStrong else Color.Transparent, W4.RadiusMd)
            .clickable(onClick = onClick).padding(8.dp),
    ) {
        Box(Modifier.width(136.dp).aspectRatio(16f / 9f).clip(W4.RadiusSm).background(W4.SurfaceRaised)) {
            if (ep.imagem != null) {
                AsyncImage(ep.imagem, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    ep.numero?.toString() ?: "", color = W4.TextSecondary, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            if (ep.atual) {
                // o que está tocando agora: play branco no meio da imagem
                Box(
                    Modifier.align(Alignment.Center).size(32.dp).clip(CircleShape).background(W4.Action),
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.Play, W4.OnAction, size = 14.dp, preenchido = true, modifier = Modifier.padding(start = 2.dp)) }
            }
            if (ep.progresso != null && !ep.visto) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(ep.progresso.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(ep.numero?.let { "EPISÓDIO $it" }, ep.duracao).joinToString(" · "),
                    color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
                    maxLines = 1, modifier = Modifier.weight(1f, fill = false),
                )
                if (ep.visto) {
                    Spacer(Modifier.width(8.dp))
                    LucideIcon(Lucide.Check, W4.Success, size = 13.dp, traco = 2.6f, descricao = "Visto")
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                ep.nome, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            ep.sinopse?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = W4.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CartaoASeguir(s: ASeguirV2, acoes: PlayerV2Acoes) {
    Column(
        Modifier.width(340.dp).clip(W4.RadiusMd).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusMd)
            .clickable(remember { MutableInteractionSource() }, null) {}.padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(120.dp).height(68.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
                s.imagem?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Box(Modifier.size(32.dp).clip(CircleShape).background(W4.Action), contentAlignment = Alignment.Center) {
                    LucideIcon(Lucide.Play, W4.OnAction, size = 14.dp, preenchido = true, modifier = Modifier.padding(start = 2.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("A SEGUIR · ${s.rotulo}".trimEnd(' ', '·'), color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(s.nome, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
                Spacer(Modifier.height(2.dp))
                Text("Começa em ${s.segundos} s", color = W4.TextSecondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoPrimario("Assistir agora", Lucide.Play, compacto = true, modifier = Modifier.weight(1f).height(40.dp), onClick = acoes.assistirAgora)
            Row(
                Modifier.height(40.dp).clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
                    .clickable(onClick = acoes.cancelarProximo).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Text("Cancelar", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

private fun relogioPlayer(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%02d:%02d".format(t / 60, t % 60)
}

/** "2h 10min" a partir dos minutos do TMDB. */
fun duracaoPlayer(min: Int?): String? = when {
    min == null || min <= 0 -> null
    min < 60 -> "${min}min"
    min % 60 == 0 -> "${min / 60}h"
    else -> "${min / 60}h ${min % 60}min"
}
