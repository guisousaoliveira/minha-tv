package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.EpgData
import dev.guisousa.minhatv.data.Programme
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Settings
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.player.PreviewPlayer
import dev.guisousa.minhatv.desktop.ui.LocalNav
import dev.guisousa.minhatv.desktop.ui.campoDeTextoFocado
import dev.guisousa.minhatv.desktop.ui.hora
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/*
 * Ao vivo do Windows no visual novo, igual ao do celular (TvSectionBeta do site):
 * em cima fica fixa a prévia do canal ao lado do guia (o que passa agora, a seguir, botões de tela cheia,
 * fonte e Minha lista); embaixo rolam a busca rápida, os atalhos por grupo e as fileiras de cartões de canal
 * com o que está passando e a barrinha de progresso.
 * Um clique troca o canal da prévia; dois cliques (ou Enter) abrem em tela cheia; setas trocam de canal.
 */

private const val ABA_RECENTES = "Recentes"
private const val ABA_FAVORITOS = "Minha lista"

private class GrupoCanais(val nome: String, val canais: List<Entry>)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AoVivoDesktop(onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val player = nav.player
    val scope = rememberCoroutineScope()

    val lib by Repository.library.collectAsState()
    val epg by Repository.epg.collectAsState()
    val user by UserLibrary.state.collectAsState()
    val status by Repository.status.collectAsState()

    // a prévia fica fixa e a lista rola embaixo dela: a barra do topo não precisa escurecer
    LaunchedEffect(Unit) { onOpacidadeTopo(0f) }

    val recentes = remember(user.recentesAoVivo, lib.version) { UserLibrary.recentesAoVivo() }
    val favoritos = remember(user.minhaLista, lib.version) {
        user.minhaLista.mapNotNull { Repository.itemOf(it) as? Entry }.filter { it.type == ContentType.LIVE }
    }
    val grupos = remember(lib.version, recentes.isNotEmpty(), favoritos.isNotEmpty()) {
        listOfNotNull(
            ABA_RECENTES.takeIf { recentes.isNotEmpty() },
            ABA_FAVORITOS.takeIf { favoritos.isNotEmpty() },
        ) + lib.liveGroups.map { it.name }
    }

    var filtro by rememberSaveable { mutableStateOf("") }
    var focado by remember { mutableStateOf(false) }
    var chipAtivo by rememberSaveable { mutableStateOf<String?>(null) }
    val termo = filtro.trim()
    val filtrando = termo.length >= 2

    // fila de canais de onde veio o canal tocando: as setas andam nela
    var fila by remember { mutableStateOf<List<Entry>>(emptyList()) }

    // relógio e progresso do guia, de 30 em 30 s
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); agora = System.currentTimeMillis() } }

    // abre no último canal, se a pessoa pediu isso nos ajustes
    LaunchedEffect(Unit) {
        if (player.item == null && Settings.value.abrirNoUltimoCanal) {
            Settings.value.ultimoCanal?.let { Repository.itemOf(it) as? Entry }?.let { player.open(it) }
        }
    }
    // o campo de busca avisa o app que está digitando (para M/Backspace não virarem atalho)
    DisposableEffect(Unit) { onDispose { campoDeTextoFocado = false } }

    val canal = player.item?.takeIf { it.type == ContentType.LIVE }

    val resultados by produceState<List<GrupoCanais>?>(null, termo, lib.version) {
        if (termo.length < 2) { value = null; return@produceState }
        value = null
        delay(200) // espera parar de digitar
        val achados = Repository.search(termo).channels
        value = achados.groupBy { it.group.ifBlank { "Canais" } }.map { (g, l) -> GrupoCanais(g, l) }
    }

    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }

    val tocar: (Entry, List<Entry>) -> Unit = { e, deOnde ->
        fila = deOnde
        if (player.item?.url != e.url) player.open(e)
        runCatching { foco.requestFocus() }
    }
    val telaCheia: (Entry) -> Unit = { e -> nav.play(e) }

    val lista = rememberLazyListState()
    // altura da faixa presa (busca + atalhos): ao pular para um grupo, ele fica logo abaixo dela
    var alturaCabecalho by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val chipSelecionado = chipAtivo?.takeIf { it in grupos } ?: grupos.firstOrNull()

    BoxWithConstraints(
        Modifier.fillMaxSize().background(W4.Bg)
            .focusRequester(foco).focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown || focado) return@onPreviewKeyEvent false
                val atual = canal ?: return@onPreviewKeyEvent false
                val l = fila.ifEmpty { listOf(atual) }
                val i = l.indexOfFirst { it.url == atual.url }
                when (ev.key) {
                    Key.DirectionDown, Key.DirectionRight -> {
                        l.getOrNull(if (i < 0) 0 else (i + 1).coerceAtMost(l.lastIndex))?.let { player.open(it) }; true
                    }
                    Key.DirectionUp, Key.DirectionLeft -> {
                        l.getOrNull(if (i <= 0) 0 else i - 1)?.let { player.open(it) }; true
                    }
                    Key.Enter -> { telaCheia(atual); true }
                    else -> false
                }
            },
    ) {
        val larguraUtil = maxWidth - MARGEM_ESQ - MARGEM_DIR
        // prévia em 16:9 ocupando pouco mais da metade da largura, sem passar de ~45% da altura
        val alturaPrevia = min(larguraUtil * 0.56f * 9f / 16f, maxHeight * 0.45f)
        val larguraPrevia = alturaPrevia * 16f / 9f

        Column(Modifier.fillMaxSize()) {
            // =================================================================================================
            // TOPO FIXO: prévia + guia do canal
            // =================================================================================================
            Row(
                Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 96.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                Box(
                    Modifier.width(larguraPrevia).height(alturaPrevia).clip(W4.RadiusLg).background(W4.BgDeep)
                        .border(1.dp, W4.Border, W4.RadiusLg),
                ) {
                    if (canal == null) AguardandoSinal()
                    else {
                        PreviewPlayer(player, onFullscreen = { telaCheia(canal) }, modifier = Modifier.fillMaxSize())
                        Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { SeloAoVivoCompacto() }
                    }
                }
                PainelCanal(
                    canal = canal,
                    epg = epg,
                    agora = agora,
                    fontes = player.sources.size,
                    fonteIdx = player.sourceIndex,
                    naLista = canal != null && canal.url in user.minhaLista,
                    onTelaCheia = { canal?.let(telaCheia) },
                    onFonte = { player.nextSource() },
                    onLista = { canal?.let { UserLibrary.alternarLista(it.url) } },
                    modifier = Modifier.weight(1f).height(alturaPrevia),
                )
            }

            // =================================================================================================
            // EMBAIXO: busca + atalhos + fileiras de canais
            // =================================================================================================
            LazyColumn(
                state = lista,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                // busca e atalhos ficam presos no topo da lista: dá para pular de grupo sem rolar de volta
                stickyHeader("busca") {
                    Row(
                        Modifier.fillMaxWidth().background(W4.Bg)
                            .onSizeChanged { alturaCabecalho = it.height }
                            .padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CampoBuscaCanais(
                            filtro, focado,
                            onMudar = { filtro = it },
                            onFoco = { focado = it; campoDeTextoFocado = it },
                            modifier = Modifier.width(360.dp),
                        )
                        if (!filtrando && grupos.isNotEmpty()) {
                            ChipsGrupos(grupos, chipSelecionado, Modifier.weight(1f)) { escolhido ->
                                chipAtivo = escolhido
                                val idx = grupos.indexOf(escolhido)
                                if (idx >= 0) scope.launch { lista.animateScrollToItem(idx + 1, -alturaCabecalho) } // +1: a linha da busca
                            }
                        }
                    }
                }

                if (lib.liveGroups.isEmpty() && !filtrando) {
                    item("sem_catalogo") {
                        PainelAviso(
                            Lucide.Radio,
                            if (lib.isEmpty) "Carregando canais..." else "Nenhum canal disponível agora",
                            if (lib.isEmpty) (status ?: "Buscando a lista de TV ao vivo.") else "Confira sua conexão ou tente de novo em instantes.",
                        )
                    }
                    return@LazyColumn
                }

                if (filtrando) {
                    val res = resultados
                    when {
                        res == null -> item("buscando") { FileiraEsqueleto(null) }
                        res.isEmpty() -> item("vazio") {
                            PainelAviso(Lucide.Search, "Nenhum canal encontrado", "Tente outro nome ou confira a grafia.")
                        }
                        else -> {
                            val total = res.sumOf { it.canais.size }
                            item("contagem") {
                                Text(
                                    "$total resultado${if (total == 1) "" else "s"} para \"$termo\"",
                                    color = W4.TextMuted, fontSize = 13.sp,
                                    modifier = Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 12.dp),
                                )
                            }
                            res.forEach { g ->
                                item("busca:${g.nome}") {
                                    FileiraCanais(g.nome, g.canais, canal?.url, user.minhaLista, epg, agora,
                                        onTocar = { e -> tocar(e, g.canais) }, onTelaCheia = telaCheia)
                                }
                            }
                        }
                    }
                } else {
                    grupos.forEach { nome ->
                        item("grupo:$nome") {
                            // cada fileira carrega os canais do seu grupo só quando aparece na tela
                            val canais by produceState<List<Entry>?>(null, nome, lib.version, recentes, favoritos) {
                                value = when (nome) {
                                    ABA_RECENTES -> recentes
                                    ABA_FAVORITOS -> favoritos
                                    else -> Repository.entries(ContentType.LIVE, nome)
                                }
                            }
                            val l = canais
                            when {
                                l == null -> FileiraEsqueleto(nome)
                                l.isNotEmpty() -> FileiraCanais(nome, l, canal?.url, user.minhaLista, epg, agora,
                                    onTocar = { e -> tocar(e, l) }, onTelaCheia = telaCheia)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================================================================
// Topo: guia do canal ao lado da prévia
// =====================================================================================================================

@Composable
private fun PainelCanal(
    canal: Entry?,
    epg: EpgData,
    agora: Long,
    fontes: Int,
    fonteIdx: Int,
    naLista: Boolean,
    onTelaCheia: () -> Unit,
    onFonte: () -> Unit,
    onLista: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ao vivo", color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
            Spacer(Modifier.width(10.dp))
            SeloAoVivo()
            Spacer(Modifier.weight(1f))
            Text(hora(agora), color = W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(18.dp))
        if (canal == null) {
            Text("Escolha um canal", color = W4.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Um clique mostra o canal aqui. Dois cliques abrem em tela cheia.\nAs setas do teclado trocam de canal.",
                color = W4.TextMuted, fontSize = 14.sp, lineHeight = 21.sp,
            )
            return@Column
        }
        Text(
            canal.name, color = W4.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val infos = listOfNotNull(canal.group.takeIf { it.isNotBlank() }, canal.quality?.takeIf { it.isNotBlank() })
        if (infos.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(infos.joinToString("  ·  "), color = W4.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(16.dp))

        val passando = epg.current(canal, agora)
        val proximo = epg.next(canal, agora)
        Column(Modifier.weight(1f, fill = false)) {
            if (passando != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("AGORA", color = W4.Live, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("${hora(passando.start)} – ${hora(passando.stop)}", color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    passando.title, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                passando.desc?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                BarraProgresso(passando, agora, Modifier.fillMaxWidth(0.7f))
                if (proximo != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "A seguir  ${hora(proximo.start)}  ${proximo.title}", color = W4.TextMuted, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (proximo != null) {
                Text("A seguir  ${hora(proximo.start)}", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(proximo.title, color = W4.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Sem guia de programação para este canal.", color = W4.TextMuted, fontSize = 13.sp, fontStyle = FontStyle.Italic)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BotaoPrimario("Tela cheia", Lucide.Maximize, compacto = true, onClick = onTelaCheia)
            if (fontes > 1) BotaoVidro("Fonte ${fonteIdx + 1}/$fontes", Lucide.RefreshCw, onClick = onFonte)
            BotaoVidro(if (naLista) "Na Minha lista" else "Minha lista", if (naLista) Lucide.Check else Lucide.Bookmark, onClick = onLista)
        }
    }
}

/** Estado inicial da prévia igual ao TvSectionBeta.jsx: fundo radial suave + ícone de TV + "Aguardando sinal". */
@Composable
private fun AguardandoSinal() {
    val t = rememberInfiniteTransition(label = "espera")
    val brilho by t.animateFloat(0.6f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "brilho")
    val escala by t.animateFloat(1f, 1.14f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "escala")
    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF15161B), W4.Bg))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(200.dp).graphicsLayer { scaleX = escala; scaleY = escala; alpha = brilho }
                .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)), CircleShape),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(64.dp).clip(W4.RadiusLg).background(W4.Surface).border(1.dp, Color.White.copy(alpha = 0.08f), W4.RadiusLg),
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.Tv, W4.TextSecondary, size = 30.dp, traco = 1.8f) }
            Spacer(Modifier.height(12.dp))
            Text("Aguardando sinal", color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            Spacer(Modifier.height(2.dp))
            Text("Selecione um canal na lista abaixo", color = W4.TextMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SeloAoVivo() {
    val pulso by rememberInfiniteTransition(label = "vivo")
        .animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulso")
    Row(
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.92f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).alpha(pulso).clip(CircleShape).background(Color.White))
        Text("AO VIVO", color = W4.Text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
    }
}

@Composable
private fun SeloAoVivoCompacto() {
    Row(
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.9f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
        Text("AO VIVO", color = W4.Text, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

@Composable
private fun BarraProgresso(p: Programme, agora: Long, modifier: Modifier = Modifier) {
    val dur = (p.stop - p.start).coerceAtLeast(1L)
    val pct = ((agora - p.start).toFloat() / dur).coerceIn(0f, 1f)
    // barrinha em ciano (um dos poucos lugares onde o ciano aparece, como no site)
    Box(modifier.height(3.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.12f))) {
        Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(W4.Brand))
    }
}

// =====================================================================================================================
// Busca rápida e atalhos por grupo
// =====================================================================================================================

@Composable
private fun CampoBuscaCanais(
    texto: String,
    focado: Boolean,
    onMudar: (String) -> Unit,
    onFoco: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.height(42.dp).clip(W4.Pill)
            .background(Color.White.copy(alpha = if (focado) 0.10f else 0.06f))
            .border(1.dp, if (focado) W4.BorderStrong else W4.Border, W4.Pill)
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Search, W4.TextMuted, size = 16.dp)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (texto.isEmpty()) {
                Text("Procurar em todos os canais...", color = W4.TextMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = texto,
                onValueChange = onMudar,
                singleLine = true,
                textStyle = TextStyle(color = W4.Text, fontSize = 14.sp, fontFamily = W4.Inter),
                cursorBrush = SolidColor(W4.Action),
                modifier = Modifier.fillMaxWidth().onFocusChanged { onFoco(it.isFocused) },
            )
        }
        if (texto.isNotEmpty()) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                    .pointerHoverIcon(PointerIcon.Hand).clickable { onMudar("") },
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.X, W4.TextSecondary, size = 14.dp, descricao = "Limpar") }
        }
    }
}

@Composable
private fun ChipsGrupos(opcoes: List<String>, ativo: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(opcoes, key = { _, nome -> nome }) { _, nome ->
            val sel = nome == ativo
            val hover = remember { MutableInteractionSource() }
            val sob by hover.collectIsHoveredAsState()
            val cor = if (sel) W4.OnAction else if (sob) W4.Text else W4.TextSecondary
            val icone = when (nome) {
                ABA_RECENTES -> Lucide.History
                ABA_FAVORITOS -> Lucide.Bookmark
                else -> null
            }
            Row(
                Modifier.height(36.dp).clip(W4.Pill)
                    .background(if (sel) W4.Action else Color.White.copy(alpha = if (sob) 0.12f else 0.06f))
                    .border(1.dp, if (sel) W4.Action else W4.Border, W4.Pill)
                    .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = hover, indication = null) { onSelect(nome) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icone?.let { LucideIcon(it, cor, size = 13.dp); Spacer(Modifier.width(6.dp)) }
                Text(nome, color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

// =====================================================================================================================
// Fileiras e cartão de canal (renderChannelCard do TvSectionBeta.jsx)
// =====================================================================================================================

private val LARGURA_CARTAO = 196.dp

@Composable
private fun TituloFileira(titulo: String, quantidade: Int?) {
    Row(Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            titulo, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (quantidade != null) {
            Spacer(Modifier.width(8.dp))
            Text("$quantidade", color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun FileiraEsqueleto(titulo: String?) {
    Column(Modifier.padding(bottom = 28.dp)) {
        if (titulo != null) TituloFileira(titulo, null)
        Row(Modifier.padding(start = MARGEM_ESQ), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(5) { Box(Modifier.width(LARGURA_CARTAO).height(158.dp).clip(W4.RadiusLg).background(W4.Surface)) }
        }
    }
}

@Composable
private fun FileiraCanais(
    titulo: String,
    canais: List<Entry>,
    tocandoUrl: String?,
    minhaLista: Collection<String>,
    epg: EpgData,
    agora: Long,
    onTocar: (Entry) -> Unit,
    onTelaCheia: (Entry) -> Unit,
) {
    Column(Modifier.padding(bottom = 28.dp)) {
        TituloFileira(titulo, canais.size)
        LazyRow(
            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(canais, key = { i, e -> "${e.url}#$i" }) { _, e ->
                CartaoCanal(
                    e = e,
                    passando = epg.current(e, agora),
                    proximo = epg.next(e, agora),
                    agora = agora,
                    tocando = e.url == tocandoUrl,
                    favorito = e.url in minhaLista,
                    onClick = { onTocar(e) },
                    onDoubleClick = { onTocar(e); onTelaCheia(e) },
                    onFavorito = { UserLibrary.alternarLista(e.url) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CartaoCanal(
    e: Entry,
    passando: Programme?,
    proximo: Programme?,
    agora: Long,
    tocando: Boolean,
    favorito: Boolean,
    onClick: () -> Unit,
    onDoubleClick: () -> Unit,
    onFavorito: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(LARGURA_CARTAO).clip(W4.RadiusLg)
            .background(if (tocando || sob) W4.SurfaceRaised else W4.Surface)
            .border(
                width = if (tocando) 2.dp else 1.dp,
                color = if (tocando) W4.Text else if (sob) W4.BorderStrong else Color.White.copy(alpha = 0.06f),
                shape = W4.RadiusLg,
            )
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .combinedClickable(interactionSource = hover, indication = null, onClick = onClick, onDoubleClick = onDoubleClick)
            .padding(12.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(76.dp).clip(W4.RadiusMd)
                .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.55f)))),
            contentAlignment = Alignment.Center,
        ) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(10.dp))
            } else {
                Text(
                    e.name.trim().take(3).uppercase(), color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (tocando) {
                Text(
                    "AO VIVO", color = W4.Text, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp).clip(W4.Pill)
                        .background(W4.Live).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            // salvar na Minha lista: aparece ao passar o mouse (ou fica marcado quando já está salvo)
            if (sob || favorito) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = if (sob) 0.55f else 0f))
                        .clickable(onClick = onFavorito),
                    contentAlignment = Alignment.Center,
                ) {
                    LucideIcon(
                        Lucide.Bookmark, if (favorito) W4.Text else W4.TextSecondary, size = 13.dp, preenchido = favorito,
                        descricao = if (favorito) "Tirar da Minha lista" else "Salvar na Minha lista",
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(e.name, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        when {
            passando != null -> {
                Text(passando.title, color = W4.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                BarraProgresso(passando, agora, Modifier.fillMaxWidth())
                Spacer(Modifier.height(5.dp))
                Text(
                    proximo?.let { "A seguir: ${it.title}" } ?: "Até ${hora(passando.stop)}",
                    color = W4.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            proximo != null -> {
                val dia = if (mesmoDia(proximo.start, agora)) "Hoje" else "Amanhã"
                Text("$dia · ${hora(proximo.start)}", color = W4.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(proximo.title, color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
            }
            else -> {
                Text(
                    e.quality?.takeIf { it.isNotBlank() } ?: "Sem guia disponível",
                    color = W4.TextMuted, fontSize = 11.5.sp, fontStyle = FontStyle.Italic, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

private fun mesmoDia(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

@Composable
private fun PainelAviso(icone: List<String>, titulo: String, detalhe: String) {
    Column(
        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 8.dp)
            .clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            LucideIcon(icone, W4.TextMuted, size = 22.dp)
        }
        Spacer(Modifier.height(12.dp))
        Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
