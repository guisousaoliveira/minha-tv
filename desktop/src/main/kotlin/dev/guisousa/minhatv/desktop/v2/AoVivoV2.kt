package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.EpgData
import dev.guisousa.minhatv.data.Programme
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Settings
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.BarraJanela
import dev.guisousa.minhatv.desktop.player.PlayerController
import dev.guisousa.minhatv.desktop.player.PreviewPlayer
import dev.guisousa.minhatv.desktop.player.VideoView
import dev.guisousa.minhatv.desktop.player.volumeNaRodinha
import dev.guisousa.minhatv.desktop.ui.LocalNav
import dev.guisousa.minhatv.desktop.ui.Tab
import dev.guisousa.minhatv.desktop.ui.campoDeTextoFocado
import dev.guisousa.minhatv.desktop.ui.hora
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/*
 * Ao vivo do Windows no formato do W4LLE para PC (TvSectionBeta.jsx + MosaicGrid.jsx):
 * - Esquerda: painel retrátil com voltar/logo/relógio, busca, atalhos por grupo e carrosséis de canais com EPG;
 * - Direita: barra de ferramentas (ocultar lista, fonte, Tela única / Mosaico, layouts Auto/Duo/Quad/Focus,
 *   Editar, Tela cheia) e área do player (ou grade Mosaico para até 4 canais simultâneos).
 * - Otimização nativa: Tela 1 reutiliza o player principal (sem reconectar ao alternar modos); Telas 2–4
 *   são criadas sob demanda em 960px de largura máxima e começam mudas, com troca rápida de áudio em 1 clique.
 */

private const val ABA_RECENTES = "Recentes"
private const val ABA_FAVORITOS = "Minha lista"

private enum class ModoAoVivo { UNICA, MOSAICO }
private enum class LayoutMosaico(val rotulo: String) {
    AUTO("Automático"),
    DUO("2 telas lado a lado"),
    QUAD("4 telas iguais"),
    FOCUS("1 grande + 3 pequenas"),
}

private class GrupoCanais(val nome: String, val canais: List<Entry>)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AoVivoDesktop(onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val playerPrincipal = nav.player
    val scope = rememberCoroutineScope()

    val lib by Repository.library.collectAsState()
    val epg by Repository.epg.collectAsState()
    val user by UserLibrary.state.collectAsState()
    val status by Repository.status.collectAsState()

    LaunchedEffect(Unit) { onOpacidadeTopo(0f) }

    // Estado da barra lateral e do Mosaico
    var painelAberto by rememberSaveable { mutableStateOf(true) }
    var modo by rememberSaveable { mutableStateOf(ModoAoVivo.UNICA) }
    var layout by rememberSaveable { mutableStateOf(LayoutMosaico.AUTO) }
    var editando by rememberSaveable { mutableStateOf(false) }
    var telaAtiva by rememberSaveable { mutableIntStateOf(1) }
    var telaComSom by rememberSaveable { mutableIntStateOf(1) }
    var menuFonteAberto by remember { mutableStateOf<Int?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }

    // Canais nos 4 espaços do mosaico (1..4). Tela 1 acompanha o playerPrincipal.
    val canaisSlot = remember { mutableStateMapOf<Int, Entry>() }
    // Players extras (Telas 2, 3 e 4) criados sob demanda com largura limitada a 960px para tocar 4 FHD liso
    val playersExtras = remember { mutableStateMapOf<Int, PlayerController>() }

    fun playerDoSlot(slot: Int): PlayerController =
        if (slot == 1) playerPrincipal
        else playersExtras.getOrPut(slot) {
            PlayerController(maxWidth = 960, salvarHistorico = false, iniciarMudo = true)
        }

    fun mostrarAviso(msg: String) {
        aviso = msg
    }
    LaunchedEffect(aviso) {
        if (aviso != null) {
            delay(2600)
            aviso = null
        }
    }

    // Sincroniza o canal do player principal na Tela 1
    LaunchedEffect(playerPrincipal.item?.url) {
        val atual = playerPrincipal.item?.takeIf { it.type == ContentType.LIVE }
        if (atual != null) canaisSlot[1] = atual
    }

    // Foco de áudio no mosaico: só 1 tela toca som por vez para não misturar 4 narrações
    fun focarSom(slot: Int) {
        telaComSom = slot
        (1..4).forEach { s ->
            val p = if (s == 1) playerPrincipal else playersExtras[s]
            p?.definirMudo(s != slot)
        }
    }

    fun limparSlot(slot: Int) {
        canaisSlot.remove(slot)
        if (slot == 1) playerPrincipal.stop() else playersExtras[slot]?.stop()
        if (menuFonteAberto == slot) menuFonteAberto = null
        if (telaComSom == slot) {
            val proximo = (1..4).firstOrNull { canaisSlot[it] != null }
            if (proximo != null) focarSom(proximo)
        }
    }

    fun pararExtras() {
        listOf(2, 3, 4).forEach { s ->
            canaisSlot.remove(s)
            playersExtras[s]?.stop()
        }
        playerPrincipal.definirMudo(false)
        telaComSom = 1
    }

    // Limpeza ao sair da tela Ao vivo (libera players extras e sai de tela cheia do mosaico)
    DisposableEffect(Unit) {
        onDispose {
            campoDeTextoFocado = false
            playersExtras.values.forEach { runCatching { it.release() } }
            playersExtras.clear()
            playerPrincipal.definirMudo(false)
        }
    }

    // Abre no último canal ao entrar, se configurado nos ajustes
    LaunchedEffect(Unit) {
        if (playerPrincipal.item == null && Settings.value.abrirNoUltimoCanal) {
            Settings.value.ultimoCanal?.let { Repository.itemOf(it) as? Entry }?.let {
                canaisSlot[1] = it
                playerPrincipal.open(it)
            }
        }
    }

    val slotsDoLayout = if (layout == LayoutMosaico.DUO) listOf(1, 2) else listOf(1, 2, 3, 4)

    // Abre um canal na Tela única ou no próximo espaço livre / selecionado do Mosaico
    var fila by remember { mutableStateOf<List<Entry>>(emptyList()) }
    fun tocarCanal(e: Entry, deOnde: List<Entry>, slotForcado: Int? = null) {
        fila = deOnde
        menuFonteAberto = null
        if (modo == ModoAoVivo.UNICA) {
            canaisSlot[1] = e
            if (playerPrincipal.item?.url != e.url) playerPrincipal.open(e)
            playerPrincipal.definirMudo(false)
            telaComSom = 1
            return
        }
        val primeiroVazio = slotsDoLayout.firstOrNull { canaisSlot[it] == null }
        val ativaValida = telaAtiva in slotsDoLayout
        val destino = slotForcado ?: when {
            editando && ativaValida -> telaAtiva
            primeiroVazio != null -> primeiroVazio
            ativaValida -> telaAtiva
            else -> slotsDoLayout.first()
        }
        val jaEmOutro = canaisSlot.entries.firstOrNull { (s, c) -> s != destino && c.url == e.url }?.key
        if (jaEmOutro != null) {
            mostrarAviso("Este canal já está aberto na Tela $jaEmOutro")
            return
        }
        canaisSlot[destino] = e
        val p = playerDoSlot(destino)
        if (p.item?.url != e.url) p.open(e)
        // se era a única tela tocando, liga o som nela; senão mantém o som onde estava
        val ativas = slotsDoLayout.count { canaisSlot[it] != null }
        if (ativas == 1 || canaisSlot[telaComSom] == null) focarSom(destino) else p.definirMudo(destino != telaComSom)
        // avança a seleção automaticamente para o próximo espaço vazio
        val proximoVazio = slotsDoLayout.firstOrNull { it != destino && canaisSlot[it] == null }
        telaAtiva = proximoVazio ?: destino
    }

    fun abrirTelaCheiaSolo(slot: Int) {
        val e = canaisSlot[slot] ?: return
        pararExtras()
        modo = ModoAoVivo.UNICA
        editando = false
        nav.fullscreen = false
        nav.play(e)
    }

    // Listas de grupos, recentes, favoritos e busca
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

    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); agora = System.currentTimeMillis() } }

    val resultados by produceState<List<GrupoCanais>?>(null, termo, lib.version) {
        if (termo.length < 2) { value = null; return@produceState }
        value = null
        delay(180)
        val achados = Repository.search(termo).channels
        value = achados.groupBy { it.group.ifBlank { "Canais" } }.map { (g, l) -> GrupoCanais(g, l) }
    }

    val foco = remember { FocusRequester() }
    val listaCanais = rememberLazyListState()
    var alturaCabecalho by remember { mutableIntStateOf(0) }
    val chipSelecionado = chipAtivo?.takeIf { it in grupos } ?: grupos.firstOrNull()

    val emTelaCheia = nav.fullscreen
    val canalUnico = canaisSlot[1] ?: playerPrincipal.item?.takeIf { it.type == ContentType.LIVE }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(W4.Bg)
            // espaço da barra lateral do app (Main.kt); na tela cheia ela some e o vídeo usa a janela toda
            .padding(start = if (emTelaCheia) 0.dp else 76.dp)
            .focusRequester(foco).focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown || focado) return@onPreviewKeyEvent false
                if (modo != ModoAoVivo.UNICA) return@onPreviewKeyEvent false
                val atual = canalUnico ?: return@onPreviewKeyEvent false
                val l = fila.ifEmpty { listOf(atual) }
                val i = l.indexOfFirst { it.url == atual.url }
                when (ev.key) {
                    Key.DirectionDown, Key.DirectionRight -> {
                        l.getOrNull(if (i < 0) 0 else (i + 1).coerceAtMost(l.lastIndex))?.let { tocarCanal(it, l) }; true
                    }
                    Key.DirectionUp, Key.DirectionLeft -> {
                        l.getOrNull(if (i <= 0) 0 else i - 1)?.let { tocarCanal(it, l) }; true
                    }
                    Key.Enter -> { nav.play(atual); true }
                    else -> false
                }
            },
    ) {
        val larguraPainelAlvo = if (painelAberto && !emTelaCheia) (maxWidth * 0.40f).coerceIn(390.dp, 540.dp) else 0.dp
        val larguraPainel by animateDpAsState(larguraPainelAlvo, tween(280, easing = W4Ease), label = "painel_w")

        Row(Modifier.fillMaxSize()) {
            // =================================================================================================
            // PAINEL ESQUERDO: voltar, busca, grupos e carrosséis de canais (igual ao TvSectionBeta.jsx)
            // =================================================================================================
            if (larguraPainel > 4.dp) {
                Column(
                    Modifier.width(larguraPainel).fillMaxHeight().background(W4.Bg)
                        .border(width = 0.dp, color = Color.Transparent),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            // Cabeçalho do painel esquerdo
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(
                                        top = if (BarraJanela.ativa && !emTelaCheia) 20.dp else 16.dp,
                                        start = 18.dp, end = 18.dp, bottom = 12.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BotaoIconeVidro(Lucide.ArrowLeft, "Voltar") {
                                    nav.fullscreen = false
                                    nav.selectTab(Tab.HOME)
                                }
                                Row(
                                    Modifier.clip(W4.RadiusSm).pointerHoverIcon(PointerIcon.Hand)
                                        .clickable { nav.fullscreen = false; nav.selectTab(Tab.HOME) }
                                        .padding(horizontal = 2.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Image(painterResource("logo_lobo_vazado.png"), null, Modifier.size(24.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text("BAD WOLF", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.2).sp)
                                }
                                Spacer(Modifier.weight(1f))
                                SeloAoVivo()
                                Text(hora(agora), color = W4.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }

                            // Busca + chips de grupos
                            Column(
                                Modifier.fillMaxWidth()
                                    .onSizeChanged { alturaCabecalho = it.height }
                                    .padding(horizontal = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CampoBuscaCanais(
                                    filtro, focado,
                                    onMudar = { filtro = it },
                                    onFoco = { focado = it; campoDeTextoFocado = it },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (!filtrando && grupos.isNotEmpty()) {
                                    ChipsGrupos(grupos, chipSelecionado, Modifier.fillMaxWidth()) { escolhido ->
                                        chipAtivo = escolhido
                                        val idx = grupos.indexOf(escolhido)
                                        if (idx >= 0) scope.launch { listaCanais.animateScrollToItem(idx) }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            // Lista rolável de fileiras de canais
                            LazyColumn(
                                state = listaCanais,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                            ) {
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
                                                    color = W4.TextMuted, fontSize = 12.5.sp,
                                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                                                )
                                            }
                                            res.forEach { g ->
                                                item("busca:${g.nome}") {
                                                    FileiraCanais(
                                                        titulo = g.nome,
                                                        canais = g.canais,
                                                        modo = modo,
                                                        editando = editando,
                                                        telaAtiva = telaAtiva,
                                                        canaisSlot = canaisSlot,
                                                        minhaLista = user.minhaLista,
                                                        epg = epg,
                                                        agora = agora,
                                                        onTocar = { e -> tocarCanal(e, g.canais) },
                                                        onTelaCheia = { e ->
                                                            if (modo == ModoAoVivo.UNICA) {
                                                                tocarCanal(e, g.canais)
                                                                nav.play(e)
                                                            } else tocarCanal(e, g.canais)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    grupos.forEach { nome ->
                                        item("grupo:$nome") {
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
                                                l.isNotEmpty() -> FileiraCanais(
                                                    titulo = nome,
                                                    canais = l,
                                                    modo = modo,
                                                    editando = editando,
                                                    telaAtiva = telaAtiva,
                                                    canaisSlot = canaisSlot,
                                                    minhaLista = user.minhaLista,
                                                    epg = epg,
                                                    agora = agora,
                                                    onTocar = { e -> tocarCanal(e, l) },
                                                    onTelaCheia = { e ->
                                                        if (modo == ModoAoVivo.UNICA) {
                                                            tocarCanal(e, l)
                                                            nav.play(e)
                                                        } else tocarCanal(e, l)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // divisória direita fina
                        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(1.dp).background(W4.Border))
                    }
                }
            }

            // =================================================================================================
            // ÁREA DIREITA: barra superior + player (Tela única ou Mosaico 2/4 telas)
            // =================================================================================================
            Column(Modifier.weight(1f).fillMaxHeight().background(W4.BgDeep)) {
                if (!emTelaCheia) {
                    BarraTopoPlayer(
                        painelAberto = painelAberto,
                        modo = modo,
                        layout = layout,
                        editando = editando,
                        canalUnico = canalUnico,
                        playerUnico = playerPrincipal,
                        favorito = canalUnico != null && canalUnico.url in user.minhaLista,
                        menuFonteAberto = menuFonteAberto == 1 && modo == ModoAoVivo.UNICA,
                        onVoltar = { nav.fullscreen = false; nav.selectTab(Tab.HOME) },
                        onTogglePainel = { painelAberto = !painelAberto },
                        onToggleFonteMenu = { menuFonteAberto = if (menuFonteAberto == 1) null else 1 },
                        onEscolherFonte = { idx -> playerPrincipal.playSource(idx); menuFonteAberto = null },
                        onFavorito = { canalUnico?.let { UserLibrary.alternarLista(it.url) } },
                        onModo = { novo ->
                            menuFonteAberto = null
                            if (novo == ModoAoVivo.UNICA) {
                                modo = ModoAoVivo.UNICA
                                editando = false
                                pararExtras()
                            } else {
                                modo = ModoAoVivo.MOSAICO
                                editando = true
                                val vazio = slotsDoLayout.firstOrNull { canaisSlot[it] == null }
                                telaAtiva = vazio ?: 1
                            }
                        },
                        onLayout = { novo ->
                            layout = novo
                            if (novo == LayoutMosaico.DUO) {
                                // ao passar para 2 telas, para as telas 3 e 4 para economizar CPU/rede
                                listOf(3, 4).forEach { s -> limparSlot(s) }
                                if (telaAtiva > 2) telaAtiva = 1
                            }
                        },
                        onToggleEditar = { editando = !editando },
                        onTelaCheia = {
                            if (modo == ModoAoVivo.UNICA && canalUnico != null) {
                                nav.play(canalUnico)
                            } else {
                                nav.fullscreen = true
                            }
                        },
                    )
                }

                // Palco do vídeo
                Box(Modifier.weight(1f).fillMaxWidth().background(W4.BgDeep)) {
                    if (modo == ModoAoVivo.UNICA) {
                        if (canalUnico == null) {
                            AguardandoSinal(
                                painelOculto = !painelAberto,
                                onMostrarPainel = { painelAberto = true },
                            )
                        } else {
                            Box(Modifier.fillMaxSize()) {
                                PreviewPlayer(
                                    p = playerPrincipal,
                                    onFullscreen = { nav.play(canalUnico) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                // Pílula flutuante do canal no canto superior direito (igual ao MosaicGrid.jsx em single)
                                if (!emTelaCheia) {
                                    PilulaCanalTopo(
                                        nome = canalUnico.name,
                                        programa = epg.current(canalUnico, agora)?.title,
                                        onFechar = { limparSlot(1) },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(14.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        GradeMosaico(
                            slotsDisponiveis = slotsDoLayout,
                            layout = layout,
                            editando = editando,
                            telaAtiva = telaAtiva,
                            telaComSom = telaComSom,
                            canaisSlot = canaisSlot,
                            menuFonteAberto = menuFonteAberto,
                            playerDoSlot = ::playerDoSlot,
                            onSelecionarSlot = { slot ->
                                telaAtiva = slot
                                if (canaisSlot[slot] == null) {
                                    painelAberto = true
                                } else if (!editando) {
                                    focarSom(slot)
                                    mostrarAviso("Som na Tela $slot · ${canaisSlot[slot]?.name.orEmpty()}")
                                }
                            },
                            onFocarSom = { slot ->
                                val p = playerDoSlot(slot)
                                if (telaComSom == slot && !p.muted) {
                                    p.definirMudo(true)
                                } else {
                                    focarSom(slot)
                                    mostrarAviso("Som na Tela $slot")
                                }
                            },
                            onTrocarCanal = { slot ->
                                telaAtiva = slot
                                editando = true
                                painelAberto = true
                                menuFonteAberto = null
                            },
                            onToggleFonte = { slot ->
                                menuFonteAberto = if (menuFonteAberto == slot) null else slot
                            },
                            onSelecionarFonte = { slot, idx ->
                                playerDoSlot(slot).playSource(idx)
                                menuFonteAberto = null
                            },
                            onTelaCheiaSlot = { slot -> abrirTelaCheiaSolo(slot) },
                            onFecharSlot = { slot -> limparSlot(slot) },
                        )
                    }

                    // Menu de fonte suspenso no modo Tela única (aparece acima do vídeo)
                    if (modo == ModoAoVivo.UNICA && menuFonteAberto == 1 && playerPrincipal.sources.size > 1) {
                        MenuFontesVidro(
                            fontes = playerPrincipal.sources,
                            indiceAtual = playerPrincipal.sourceIndex,
                            onEscolher = { idx -> playerPrincipal.playSource(idx); menuFonteAberto = null },
                            onFechar = { menuFonteAberto = null },
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 64.dp, top = 8.dp),
                        )
                    }

                    // Botão flutuante para sair da tela cheia do Mosaico / Ao vivo
                    if (emTelaCheia) {
                        Box(Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
                            BotaoIconeVidro(Lucide.Minimize, "Sair da tela cheia") { nav.fullscreen = false }
                        }
                    }

                    // Toast suave na base
                    androidx.compose.animation.AnimatedVisibility(
                        visible = aviso != null,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(180)),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
                    ) {
                        Box(
                            Modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            Text(aviso.orEmpty(), color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================================================================
// Barra superior da área do player (igual ao TvSectionBeta.jsx)
// =====================================================================================================================

@Composable
private fun BarraTopoPlayer(
    painelAberto: Boolean,
    modo: ModoAoVivo,
    layout: LayoutMosaico,
    editando: Boolean,
    canalUnico: Entry?,
    playerUnico: PlayerController,
    favorito: Boolean,
    menuFonteAberto: Boolean,
    onVoltar: () -> Unit,
    onTogglePainel: () -> Unit,
    onToggleFonteMenu: () -> Unit,
    onEscolherFonte: (Int) -> Unit,
    onFavorito: () -> Unit,
    onModo: (ModoAoVivo) -> Unit,
    onLayout: (LayoutMosaico) -> Unit,
    onToggleEditar: () -> Unit,
    onTelaCheia: () -> Unit,
) {
    // abaixo da faixa dos botões de janela (32dp) quando sem barra do Windows, para nunca apertar os controles do Mosaico
    val paddingDireita = 14.dp
    val paddingTopo = if (BarraJanela.ativa) (BarraJanela.ALTURA_DP + 4).dp else 10.dp

    Column(Modifier.fillMaxWidth().background(W4.Bg.copy(alpha = 0.92f))) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = paddingDireita, top = paddingTopo, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!painelAberto) {
                BotaoIconeVidro(Lucide.ArrowLeft, "Voltar", onClick = onVoltar)
            }
            BotaoIconeVidro(
                icone = if (painelAberto) Lucide.PanelLeftClose else Lucide.PanelLeftOpen,
                descricao = if (painelAberto) "Ocultar canais" else "Mostrar canais",
                onClick = onTogglePainel,
            )

            // Controles rápidos do canal no modo Tela única
            if (modo == ModoAoVivo.UNICA && canalUnico != null) {
                if (playerUnico.sources.size > 1) {
                    BotaoToolbarPilula(
                        texto = "Fonte ${playerUnico.sourceIndex + 1}/${playerUnico.sources.size}",
                        icone = Lucide.SlidersHorizontal,
                        ativo = menuFonteAberto,
                        onClick = onToggleFonteMenu,
                    )
                }
                BotaoIconeToolbar(
                    icone = Lucide.Bookmark,
                    descricao = if (favorito) "Tirar da Minha lista" else "Salvar na Minha lista",
                    ativo = favorito,
                    preenchido = favorito,
                    onClick = onFavorito,
                )
            }

            Spacer(Modifier.weight(1f))

            // Seletor segmentado: Tela única / Mosaico
            Row(
                Modifier.height(38.dp).clip(W4.Pill).background(W4.Glass)
                    .border(1.dp, W4.Border, W4.Pill).padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BotaoSegmentoModo(
                    texto = "Tela única",
                    icone = Lucide.Tv,
                    ativo = modo == ModoAoVivo.UNICA,
                    onClick = { onModo(ModoAoVivo.UNICA) },
                )
                BotaoSegmentoModo(
                    texto = "Mosaico",
                    icone = Lucide.LayoutGrid,
                    ativo = modo == ModoAoVivo.MOSAICO,
                    onClick = { onModo(ModoAoVivo.MOSAICO) },
                )
            }

            // Controles de layout e edição do Mosaico
            if (modo == ModoAoVivo.MOSAICO) {
                Row(
                    Modifier.height(38.dp).clip(W4.Pill).background(W4.Glass)
                        .border(1.dp, W4.Border, W4.Pill).padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    LayoutMosaico.entries.forEach { l ->
                        BotaoLayoutMosaico(l, ativo = layout == l) { onLayout(l) }
                    }
                }
                BotaoToolbarPilula(
                    texto = if (editando) "Concluir" else "Editar",
                    icone = if (editando) Lucide.Check else Lucide.Edit3,
                    ativo = editando,
                    onClick = onToggleEditar,
                )
            }

            BotaoIconeVidro(Lucide.Maximize, "Tela cheia", onClick = onTelaCheia)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
    }
    @Suppress("UNUSED_EXPRESSION") onEscolherFonte
}

@Composable
private fun BotaoSegmentoModo(texto: String, icone: List<String>, ativo: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val fundo = when {
        ativo -> W4.Action
        sob -> Color.White.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val cor = if (ativo) W4.OnAction else W4.Text
    Row(
        Modifier.fillMaxHeight().clip(W4.Pill).background(fundo)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LucideIcon(icone, cor, size = 15.dp, traco = if (ativo) 2.4f else 2f)
        Text(texto, color = cor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun BotaoLayoutMosaico(layout: LayoutMosaico, ativo: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val fundo = when {
        ativo -> W4.Action
        sob -> Color.White.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val cor = if (ativo) W4.OnAction else if (sob) W4.Text else W4.TextSecondary
    Box(
        Modifier.fillMaxHeight().widthIn(min = 36.dp).clip(W4.Pill).background(fundo)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (layout) {
            LayoutMosaico.AUTO -> Text("Auto", color = cor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            LayoutMosaico.DUO -> Row(Modifier.size(18.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(cor))
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(cor))
            }
            LayoutMosaico.QUAD -> Column(Modifier.size(18.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(2) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(cor))
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(cor))
                    }
                }
            }
            LayoutMosaico.FOCUS -> Row(Modifier.size(18.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.weight(2f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(cor))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                    repeat(3) { Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(1.5.dp)).background(cor)) }
                }
            }
        }
    }
}

@Composable
private fun BotaoToolbarPilula(texto: String, icone: List<String>, ativo: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val fundo = when {
        ativo -> W4.Action
        sob -> Color.White.copy(alpha = 0.16f)
        else -> W4.Glass
    }
    val cor = if (ativo) W4.OnAction else W4.Text
    Row(
        Modifier.height(38.dp).clip(W4.Pill).background(fundo)
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        LucideIcon(icone, cor, size = 15.dp, traco = if (ativo) 2.4f else 2f)
        Text(texto, color = cor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun BotaoIconeToolbar(
    icone: List<String>,
    descricao: String,
    ativo: Boolean = false,
    preenchido: Boolean = false,
    perigo: Boolean = false,
    tamanho: Int = 38,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val fundo = when {
        perigo && sob -> W4.Danger
        ativo -> W4.Action
        sob -> Color.White.copy(alpha = 0.16f)
        else -> Color.Transparent
    }
    val cor = when {
        perigo && sob -> Color.White
        ativo -> W4.OnAction
        else -> W4.Text
    }
    Box(
        Modifier.size(tamanho.dp).clip(CircleShape).background(fundo)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LucideIcon(icone, cor, size = (tamanho * 0.44f).dp, traco = if (ativo) 2.4f else 2f, preenchido = preenchido, descricao = descricao)
    }
}

// =====================================================================================================================
// Grade do Mosaico (Auto, 2 telas, 4 telas e 1 grande + 3 pequenas — igual ao MosaicGrid.jsx)
// =====================================================================================================================

@Composable
private fun GradeMosaico(
    slotsDisponiveis: List<Int>,
    layout: LayoutMosaico,
    editando: Boolean,
    telaAtiva: Int,
    telaComSom: Int,
    canaisSlot: Map<Int, Entry>,
    menuFonteAberto: Int?,
    playerDoSlot: (Int) -> PlayerController,
    onSelecionarSlot: (Int) -> Unit,
    onFocarSom: (Int) -> Unit,
    onTrocarCanal: (Int) -> Unit,
    onToggleFonte: (Int) -> Unit,
    onSelecionarFonte: (Int, Int) -> Unit,
    onTelaCheiaSlot: (Int) -> Unit,
    onFecharSlot: (Int) -> Unit,
) {
    val ativos = slotsDisponiveis.filter { canaisSlot[it] != null }
    // Fora da edição, layout fixo com espaço vazio se ajusta automaticamente aos canais abertos (como no site)
    val layoutIncompleto = layout != LayoutMosaico.AUTO && !editando && slotsDisponiveis.any { canaisSlot[it] == null }
    val efetivo = if (layoutIncompleto) LayoutMosaico.AUTO else layout

    @Composable
    fun Celula(slot: Int, modifier: Modifier) {
        CelulaMosaico(
            slot = slot,
            canal = canaisSlot[slot],
            player = if (canaisSlot[slot] != null) playerDoSlot(slot) else null,
            ativa = telaAtiva == slot,
            comSom = telaComSom == slot,
            editando = editando,
            menuFonteAberto = menuFonteAberto == slot,
            onClick = { onSelecionarSlot(slot) },
            onFocarSom = { onFocarSom(slot) },
            onTrocarCanal = { onTrocarCanal(slot) },
            onToggleFonte = { onToggleFonte(slot) },
            onSelecionarFonte = { idx -> onSelecionarFonte(slot, idx) },
            onTelaCheia = { onTelaCheiaSlot(slot) },
            onFechar = { onFecharSlot(slot) },
            modifier = modifier,
        )
    }

    val espaco = 6.dp
    Box(Modifier.fillMaxSize().background(W4.BgDeep).padding(espaco)) {
        when {
            efetivo == LayoutMosaico.DUO -> {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                    Celula(1, Modifier.weight(1f).fillMaxHeight())
                    Celula(2, Modifier.weight(1f).fillMaxHeight())
                }
            }
            efetivo == LayoutMosaico.QUAD || (efetivo == LayoutMosaico.AUTO && editando) -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(espaco)) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                        Celula(1, Modifier.weight(1f).fillMaxHeight())
                        Celula(2, Modifier.weight(1f).fillMaxHeight())
                    }
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                        Celula(3, Modifier.weight(1f).fillMaxHeight())
                        Celula(4, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
            efetivo == LayoutMosaico.FOCUS -> {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                    Celula(1, Modifier.weight(2.6f).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(espaco)) {
                        Celula(2, Modifier.weight(1f).fillMaxWidth())
                        Celula(3, Modifier.weight(1f).fillMaxWidth())
                        Celula(4, Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
            else -> {
                // AUTO fora da edição: adapta para 1, 2, 3 (2 em cima + 1 larga embaixo) ou 4 canais
                when (ativos.size) {
                    0 -> {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(espaco)) {
                            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                                Celula(1, Modifier.weight(1f).fillMaxHeight())
                                Celula(2, Modifier.weight(1f).fillMaxHeight())
                            }
                            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                                Celula(3, Modifier.weight(1f).fillMaxHeight())
                                Celula(4, Modifier.weight(1f).fillMaxHeight())
                            }
                        }
                    }
                    1 -> Celula(ativos[0], Modifier.fillMaxSize())
                    2 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                        Celula(ativos[0], Modifier.weight(1f).fillMaxHeight())
                        Celula(ativos[1], Modifier.weight(1f).fillMaxHeight())
                    }
                    3 -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(espaco)) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                            Celula(ativos[0], Modifier.weight(1f).fillMaxHeight())
                            Celula(ativos[1], Modifier.weight(1f).fillMaxHeight())
                        }
                        Celula(ativos[2], Modifier.weight(1f).fillMaxWidth())
                    }
                    else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(espaco)) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                            Celula(ativos[0], Modifier.weight(1f).fillMaxHeight())
                            Celula(ativos[1], Modifier.weight(1f).fillMaxHeight())
                        }
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(espaco)) {
                            Celula(ativos[2], Modifier.weight(1f).fillMaxHeight())
                            Celula(ativos[3], Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CelulaMosaico(
    slot: Int,
    canal: Entry?,
    player: PlayerController?,
    ativa: Boolean,
    comSom: Boolean,
    editando: Boolean,
    menuFonteAberto: Boolean,
    onClick: () -> Unit,
    onFocarSom: () -> Unit,
    onTrocarCanal: () -> Unit,
    onToggleFonte: () -> Unit,
    onSelecionarFonte: (Int) -> Unit,
    onTelaCheia: () -> Unit,
    onFechar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var hover by remember { mutableStateOf(false) }
    val bordaCor = when {
        ativa && editando -> W4.Text
        canal != null && comSom && player != null && !player.muted -> W4.BorderStrong
        else -> Color.White.copy(alpha = 0.06f)
    }
    val bordaLargura = if (ativa && editando) 2.5.dp else 1.dp

    Box(
        modifier
            .clip(W4.RadiusMd)
            .background(Brush.radialGradient(listOf(Color(0xFF111216), Color.Black)))
            .border(bordaLargura, bordaCor, W4.RadiusMd)
            .onPointerEvent(PointerEventType.Enter) { hover = true }
            .onPointerEvent(PointerEventType.Exit) { hover = false }
            .then(if (player != null) Modifier.volumeNaRodinha(player) else Modifier)
            .clickable(onClick = onClick),
    ) {
        if (canal == null || player == null) {
            // Espaço vazio do Mosaico
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(if (editando) 64.dp else 52.dp).clip(W4.RadiusLg)
                        .background(if (ativa && editando) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
                        .border(1.dp, if (ativa && editando) Color.White.copy(alpha = 0.30f) else W4.Border, W4.RadiusLg),
                    contentAlignment = Alignment.Center,
                ) {
                    LucideIcon(Lucide.Plus, if (ativa && editando) W4.Text else W4.TextMuted, size = 28.dp, traco = 1.8f)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Adicionar canal na Tela $slot",
                    color = if (ativa && editando) W4.Text else W4.TextSecondary,
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Clique aqui e escolha um canal na lista à esquerda",
                    color = W4.TextMuted, fontSize = 12.sp, textAlign = TextAlign.Center,
                )
            }
        } else {
            VideoView(player, Modifier.fillMaxSize(), onClick = onClick, onDoubleClick = onTelaCheia)

            if (player.error != null) {
                Column(
                    Modifier.align(Alignment.Center).padding(16.dp)
                        .clip(W4.RadiusMd).background(W4.Glass).border(1.dp, W4.Border, W4.RadiusMd)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(player.error.orEmpty(), color = W4.TextSecondary, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    BotaoPrimario("Tentar de novo", Lucide.RefreshCw, compacto = true) { player.retry() }
                }
            } else if (!player.hasVideo || player.buffering) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(34.dp), color = W4.Action, strokeWidth = 2.5.dp)
                    player.status?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = W4.TextSecondary, fontSize = 11.5.sp)
                    }
                }
            }

            // Controles do topo da célula (aparecem no hover, em edição ou quando o menu de fonte está aberto)
            val mostrarControles = hover || editando || menuFonteAberto
            val somLigado = comSom && !player.muted
            AnimatedVisibility(
                visible = mostrarControles,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            ) {
                Box(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                        .padding(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        // Etiqueta "1 | Nome do canal"
                        Row(
                            Modifier.weight(1f, fill = false).clip(W4.Pill).background(W4.Glass)
                                .border(1.dp, W4.Border, W4.Pill).padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.size(22.dp).clip(CircleShape).background(W4.Action),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("$slot", color = W4.OnAction, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(canal.name, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        // Barra de ações da célula
                        Row(
                            Modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            BotaoIconeToolbar(
                                icone = if (somLigado) Lucide.Volume2 else Lucide.VolumeX,
                                descricao = if (somLigado) "Silenciar Tela $slot" else "Ouvir só a Tela $slot",
                                ativo = somLigado,
                                tamanho = 30,
                                onClick = onFocarSom,
                            )
                            BotaoIconeToolbar(
                                icone = Lucide.ArrowLeftRight,
                                descricao = "Trocar canal da Tela $slot",
                                tamanho = 30,
                                onClick = onTrocarCanal,
                            )
                            if (player.sources.size > 1) {
                                BotaoIconeToolbar(
                                    icone = Lucide.SlidersHorizontal,
                                    descricao = "Fonte da Tela $slot",
                                    ativo = menuFonteAberto,
                                    tamanho = 30,
                                    onClick = onToggleFonte,
                                )
                            }
                            BotaoIconeToolbar(
                                icone = Lucide.Maximize,
                                descricao = "Abrir Tela $slot em tela cheia",
                                tamanho = 30,
                                onClick = onTelaCheia,
                            )
                            BotaoIconeToolbar(
                                icone = Lucide.X,
                                descricao = "Fechar Tela $slot",
                                perigo = true,
                                tamanho = 30,
                                onClick = onFechar,
                            )
                        }
                    }
                }
            }

            // Indicador discreto de qual tela está com o áudio ligado mesmo sem hover
            if (somLigado && !mostrarControles) {
                Row(
                    Modifier.align(Alignment.BottomStart).padding(10.dp).clip(W4.Pill)
                        .background(W4.Glass).border(1.dp, W4.Border, W4.Pill)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    LucideIcon(Lucide.Volume2, W4.Text, size = 12.dp)
                    Text(canal.name, color = W4.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }

            // Menu suspenso de fontes dentro da célula
            if (menuFonteAberto && player.sources.size > 1) {
                MenuFontesVidro(
                    fontes = player.sources,
                    indiceAtual = player.sourceIndex,
                    onEscolher = onSelecionarFonte,
                    onFechar = onToggleFonte,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 50.dp, end = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun MenuFontesVidro(
    fontes: List<Entry>,
    indiceAtual: Int,
    onEscolher: (Int) -> Unit,
    onFechar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.width(230.dp).heightIn(max = 260.dp).clip(W4.RadiusMd)
            .background(Color(0xEE111216)).border(1.dp, W4.BorderStrong, W4.RadiusMd)
            .padding(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("FONTES DO CANAL", color = W4.TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(22.dp).clip(CircleShape).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onFechar), contentAlignment = Alignment.Center) {
                LucideIcon(Lucide.X, W4.TextMuted, size = 12.dp)
            }
        }
        Spacer(Modifier.height(4.dp))
        LazyColumn {
            itemsIndexed(fontes) { i, f ->
                val atual = i == indiceAtual
                val hover = remember { MutableInteractionSource() }
                val sob by hover.collectIsHoveredAsState()
                val label = listOfNotNull("Fonte ${i + 1}", f.quality?.takeIf { it.isNotBlank() }).joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth().clip(W4.RadiusSm)
                        .background(if (sob) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                        .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null) { onEscolher(i) }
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
private fun PilulaCanalTopo(nome: String, programa: String?, onFechar: () -> Unit, modifier: Modifier = Modifier) {
    val hoverX = remember { MutableInteractionSource() }
    val sobX by hoverX.collectIsHoveredAsState()
    Row(
        modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LucideIcon(Lucide.Play, W4.Text, size = 11.dp, preenchido = true)
        Column(Modifier.widthIn(max = 260.dp)) {
            Text(nome, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!programa.isNullOrBlank()) {
                Text(programa, color = W4.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.size(24.dp).clip(CircleShape)
                .background(if (sobX) W4.Danger else Color.White.copy(alpha = 0.10f))
                .hoverable(hoverX).pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = hoverX, indication = null, onClick = onFechar),
            contentAlignment = Alignment.Center,
        ) {
            LucideIcon(Lucide.X, W4.Text, size = 13.dp, traco = 2.6f, descricao = "Limpar tela")
        }
    }
}

/** Estado inicial do palco quando nenhum canal foi selecionado (igual ao TvSectionBeta.jsx). */
@Composable
private fun AguardandoSinal(painelOculto: Boolean, onMostrarPainel: () -> Unit) {
    val t = rememberInfiniteTransition(label = "espera")
    val brilho by t.animateFloat(0.6f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "brilho")
    val escala by t.animateFloat(1f, 1.14f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "escala")
    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF15161B), W4.Bg))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(260.dp).graphicsLayer { scaleX = escala; scaleY = escala; alpha = brilho }
                .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)), CircleShape),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).clip(W4.RadiusLg).background(W4.Surface).border(1.dp, Color.White.copy(alpha = 0.08f), W4.RadiusLg),
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.Tv, W4.TextSecondary, size = 32.dp, traco = 1.8f) }
            Spacer(Modifier.height(14.dp))
            Text("Aguardando sinal", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            Spacer(Modifier.height(4.dp))
            Text("Selecione um canal na lista à esquerda", color = W4.TextMuted, fontSize = 13.sp)
            if (painelOculto) {
                Spacer(Modifier.height(14.dp))
                BotaoVidro("Mostrar lista de canais", Lucide.PanelLeftOpen, onClick = onMostrarPainel)
            }
        }
    }
}

@Composable
private fun SeloAoVivo() {
    val pulso by rememberInfiniteTransition(label = "vivo")
        .animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulso")
    Row(
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.92f)).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).alpha(pulso).clip(CircleShape).background(Color.White))
        Text("AO VIVO", color = W4.Text, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
    }
}

@Composable
private fun BarraProgresso(p: Programme, agora: Long, modifier: Modifier = Modifier) {
    val dur = (p.stop - p.start).coerceAtLeast(1L)
    val pct = ((agora - p.start).toFloat() / dur).coerceIn(0f, 1f)
    Box(modifier.height(3.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.12f))) {
        Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(W4.Brand))
    }
}

// =====================================================================================================================
// Busca, atalhos e carrosséis do painel esquerdo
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
        modifier.height(40.dp).clip(W4.Pill)
            .background(Color.White.copy(alpha = if (focado) 0.10f else 0.06f))
            .border(1.dp, if (focado) W4.BorderStrong else W4.Border, W4.Pill)
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Search, W4.TextMuted, size = 15.dp)
        Spacer(Modifier.width(9.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (texto.isEmpty()) {
                Text("Procurar em todos os canais...", color = W4.TextMuted, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = texto,
                onValueChange = onMudar,
                singleLine = true,
                textStyle = TextStyle(color = W4.Text, fontSize = 13.5.sp, fontFamily = W4.Inter),
                cursorBrush = SolidColor(W4.Action),
                modifier = Modifier.fillMaxWidth().onFocusChanged { onFoco(it.isFocused) },
            )
        }
        if (texto.isNotEmpty()) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                    .pointerHoverIcon(PointerIcon.Hand).clickable { onMudar("") },
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.X, W4.TextSecondary, size = 13.dp, descricao = "Limpar") }
        }
    }
}

@Composable
private fun ChipsGrupos(opcoes: List<String>, ativo: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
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
                Modifier.height(32.dp).clip(W4.Pill)
                    .background(if (sel) W4.Action else Color.White.copy(alpha = if (sob) 0.12f else 0.06f))
                    .border(1.dp, if (sel) W4.Action else W4.Border, W4.Pill)
                    .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = hover, indication = null) { onSelect(nome) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icone?.let { LucideIcon(it, cor, size = 12.dp); Spacer(Modifier.width(5.dp)) }
                Text(nome, color = cor, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

private val LARGURA_CARTAO = 164.dp

@Composable
private fun TituloFileira(titulo: String, quantidade: Int?) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            titulo, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (quantidade != null) {
            Spacer(Modifier.width(7.dp))
            Text("$quantidade", color = W4.TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun FileiraEsqueleto(titulo: String?) {
    Column(Modifier.padding(bottom = 22.dp)) {
        if (titulo != null) TituloFileira(titulo, null)
        Row(Modifier.padding(start = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { Box(Modifier.width(LARGURA_CARTAO).height(144.dp).clip(W4.RadiusMd).background(W4.Surface)) }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FileiraCanais(
    titulo: String,
    canais: List<Entry>,
    modo: ModoAoVivo,
    editando: Boolean,
    telaAtiva: Int,
    canaisSlot: Map<Int, Entry>,
    minhaLista: Collection<String>,
    epg: EpgData,
    agora: Long,
    onTocar: (Entry) -> Unit,
    onTelaCheia: (Entry) -> Unit,
) {
    val rowState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var hoverLinha by remember { mutableStateOf(false) }

    Column(
        Modifier.padding(bottom = 24.dp)
            .onPointerEvent(PointerEventType.Enter) { hoverLinha = true }
            .onPointerEvent(PointerEventType.Exit) { hoverLinha = false },
    ) {
        TituloFileira(titulo, canais.size)
        Box(Modifier.fillMaxWidth()) {
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(canais, key = { i, e -> "${e.url}#$i" }) { _, e ->
                    val slotsDeste = canaisSlot.entries.filter { it.value.url == e.url }.map { it.key }.sorted()
                    CartaoCanal(
                        e = e,
                        passando = epg.current(e, agora),
                        proximo = epg.next(e, agora),
                        agora = agora,
                        modo = modo,
                        editando = editando,
                        telaAtiva = telaAtiva,
                        slotsAbertos = slotsDeste,
                        favorito = e.url in minhaLista,
                        onClick = { onTocar(e) },
                        onDoubleClick = { onTelaCheia(e) },
                        onFavorito = { UserLibrary.alternarLista(e.url) },
                    )
                }
            }
            if (hoverLinha && rowState.canScrollBackward) {
                SetaCarrosselCanais(Lucide.ChevronLeft, Alignment.CenterStart) {
                    scope.launch { rowState.animateScrollToItem((rowState.firstVisibleItemIndex - 2).coerceAtLeast(0)) }
                }
            }
            if (hoverLinha && rowState.canScrollForward) {
                SetaCarrosselCanais(Lucide.ChevronRight, Alignment.CenterEnd) {
                    scope.launch { rowState.animateScrollToItem((rowState.firstVisibleItemIndex + 2).coerceAtMost(canais.lastIndex)) }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.SetaCarrosselCanais(
    icone: List<String>,
    alinhamento: Alignment,
    onClick: () -> Unit,
) {
    val esquerda = alinhamento == Alignment.CenterStart
    Box(
        Modifier.align(alinhamento).fillMaxHeight().width(34.dp)
            .background(
                Brush.horizontalGradient(
                    if (esquerda) listOf(W4.Bg.copy(alpha = 0.92f), Color.Transparent)
                    else listOf(Color.Transparent, W4.Bg.copy(alpha = 0.92f)),
                ),
            )
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LucideIcon(icone, W4.Text, size = 20.dp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CartaoCanal(
    e: Entry,
    passando: Programme?,
    proximo: Programme?,
    agora: Long,
    modo: ModoAoVivo,
    editando: Boolean,
    telaAtiva: Int,
    slotsAbertos: List<Int>,
    favorito: Boolean,
    onClick: () -> Unit,
    onDoubleClick: () -> Unit,
    onFavorito: () -> Unit,
) {
    val tocando = slotsAbertos.isNotEmpty()
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(LARGURA_CARTAO).clip(W4.RadiusMd)
            .background(if (tocando || sob) W4.SurfaceRaised else W4.Surface)
            .border(
                width = if (tocando) 2.dp else 1.dp,
                color = if (tocando) W4.Text else if (sob) W4.BorderStrong else Color.White.copy(alpha = 0.06f),
                shape = W4.RadiusMd,
            )
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .combinedClickable(interactionSource = hover, indication = null, onClick = onClick, onDoubleClick = onDoubleClick)
            .padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(W4.RadiusSm)
                .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.55f)))),
            contentAlignment = Alignment.Center,
        ) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
            } else {
                Text(
                    e.name.trim().take(3).uppercase(), color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            if (modo == ModoAoVivo.MOSAICO && editando && !tocando && sob) {
                Row(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.68f)),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LucideIcon(Lucide.Plus, W4.Text, size = 13.dp, traco = 2.6f)
                    Spacer(Modifier.width(4.dp))
                    Text("Tela $telaAtiva", color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (tocando) {
                val textoBadge = if (modo == ModoAoVivo.MOSAICO) "TELA ${slotsAbertos.joinToString(",")}" else "AO VIVO"
                val fundoBadge = if (modo == ModoAoVivo.MOSAICO) W4.Action else W4.Live
                val corBadge = if (modo == ModoAoVivo.MOSAICO) W4.OnAction else W4.Text
                Text(
                    textoBadge, color = corBadge, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(W4.Pill)
                        .background(fundoBadge).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (sob || favorito) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = if (sob) 0.58f else 0f))
                        .clickable(onClick = onFavorito),
                    contentAlignment = Alignment.Center,
                ) {
                    LucideIcon(
                        Lucide.Bookmark, if (favorito) W4.Text else W4.TextSecondary, size = 12.dp, preenchido = favorito,
                        descricao = if (favorito) "Tirar da Minha lista" else "Salvar na Minha lista",
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(e.name, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        when {
            passando != null -> {
                Text(passando.title, color = W4.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                BarraProgresso(passando, agora, Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(
                    proximo?.let { "A seguir: ${it.title}" } ?: "Até ${hora(passando.stop)}",
                    color = W4.TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            proximo != null -> {
                val dia = if (mesmoDia(proximo.start, agora)) "Hoje" else "Amanhã"
                Text("$dia · ${hora(proximo.start)}", color = W4.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(proximo.title, color = W4.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
            }
            else -> {
                Text(
                    e.quality?.takeIf { it.isNotBlank() } ?: "Sem guia disponível",
                    color = W4.TextMuted, fontSize = 11.sp, fontStyle = FontStyle.Italic, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(24.dp))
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
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
            .padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            LucideIcon(icone, W4.TextMuted, size = 20.dp)
        }
        Spacer(Modifier.height(10.dp))
        Text(titulo, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 12.5.sp, textAlign = TextAlign.Center)
    }
}
