package dev.guisousa.minhatv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.guisousa.minhatv.core.AbaEventos
import dev.guisousa.minhatv.core.CanalDoJogo
import dev.guisousa.minhatv.core.Emissora
import dev.guisousa.minhatv.core.EstadoJogo
import dev.guisousa.minhatv.core.Eventos
import dev.guisousa.minhatv.core.Jogo
import dev.guisousa.minhatv.core.OndeAssistir
import dev.guisousa.minhatv.core.Time
import dev.guisousa.minhatv.core.qualidadeCanal
import dev.guisousa.minhatv.data.Library
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Aba Eventos da TV, igual à do app LG Sports: os jogos à esquerda e, à direita, o jogo em foco com o placar, a
 * transmissão oficial e os canais. A parte que busca os jogos e casa com os canais está no core (Eventos).
 *
 * Controle: andar na lista troca o jogo do painel; ▶ ou OK vão para os canais dele; ◀ ou VOLTAR voltam para o jogo.
 */

/** Entrada do foco na aba (▼ na barra de cima): vai para o jogo escolhido, não para os filtros. */
object EventosFocus {
    var entrar: (() -> Boolean)? = null
}

private val TOPO_EVENTOS = 92.dp

/** Linha da lista: título de seção ("Ao vivo agora") ou jogo. */
private sealed class LinhaEv(val chave: String) {
    class Titulo(val texto: String) : LinhaEv("secao:$texto")
    class Partida(val jogo: Jogo) : LinhaEv("jogo:${jogo.id}")
}

@Composable
fun EventosTv(lib: Library) {
    val jogos by Eventos.jogos.collectAsState()
    var aba by rememberSaveable { mutableStateOf(AbaEventos.HOJE) }
    var escolhido by rememberSaveable { mutableStateOf<String?>(null) }
    // "agora" anda junto com a atualização: um jogo muda de seção (Mais tarde -> Ao vivo) sem reabrir a tela
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var buscou by remember { mutableStateOf(false) }
    var buscouSemana by remember { mutableStateOf(false) }
    var falhou by remember { mutableStateOf(false) }

    val dono = LocalLifecycleOwner.current
    LaunchedEffect(dono) {
        // só com a tela à vista: com o player aberto por cima o placar não gasta internet
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                falhou = !Eventos.atualizarHoje()
                buscou = true
                agora = System.currentTimeMillis()
                launch { Eventos.atualizarSemana(); buscouSemana = true }
                delay(60_000)
            }
        }
    }

    val linhas = remember(jogos, aba, agora) {
        Eventos.secoes(aba, jogos.values, agora).flatMap { s -> listOf<LinhaEv>(LinhaEv.Titulo(s.titulo)) + s.jogos.map { LinhaEv.Partida(it) } }
    }
    val emissoras by produceState(emptyMap<String, List<Emissora>>(), jogos, lib.version) { value = Repository.emissoras(jogos.values) }
    val partidas = linhas.filterIsInstance<LinhaEv.Partida>()
    // sem escolha (ou se o jogo saiu desta aba), mostra o primeiro
    val aberto = (partidas.firstOrNull { it.jogo.id == escolhido } ?: partidas.firstOrNull())?.jogo
    val carregando = if (aba == AbaEventos.HOJE) !buscou else !buscouSemana

    val scope = rememberCoroutineScope()
    val lista = rememberLazyListState()
    val focoJogo = remember { FocusRequester() }
    val focoCanal = remember { FocusRequester() }
    val focoFiltro = remember { FocusRequester() }
    var noPainel by remember { mutableStateOf(false) }
    var temCanais by remember { mutableStateOf(false) }

    val idxAberto = linhas.indexOfFirst { it is LinhaEv.Partida && it.jogo.id == aberto?.id }
    val focarJogo: () -> Unit = {
        scope.launch {
            // só rola se o jogo não estiver na tela (voltando do painel ele está, e a lista não pode pular)
            if (idxAberto >= 0 && lista.layoutInfo.visibleItemsInfo.none { it.index == idxAberto }) {
                lista.scrollToItem((idxAberto - 1).coerceAtLeast(0))
                delay(40)
            }
            runCatching { focoJogo.requestFocus() }
        }
    }
    val irParaCanais: () -> Boolean = { temCanais && runCatching { focoCanal.requestFocus() }.isSuccess }

    // ▼ no menu antes de os jogos chegarem: o foco espera por eles
    var focarQuandoCarregar by remember { mutableStateOf(false) }
    LaunchedEffect(aberto == null, carregando, focarQuandoCarregar) {
        if (!focarQuandoCarregar || (aberto == null && carregando)) return@LaunchedEffect
        focarQuandoCarregar = false
        if (aberto != null) focarJogo() else runCatching { focoFiltro.requestFocus() }
    }
    DisposableEffect(aberto?.id, idxAberto, carregando) {
        EventosFocus.entrar = {
            when {
                aberto != null -> focarJogo()
                carregando -> focarQuandoCarregar = true
                else -> runCatching { focoFiltro.requestFocus() }
            }
            true
        }
        onDispose { EventosFocus.entrar = null }
    }
    // nos canais, VOLTAR volta para o jogo (na lista, sobe para o menu como nas outras abas)
    BackHandler(enabled = noPainel) { focarJogo() }

    Column(Modifier.fillMaxSize().background(W4.Bg).padding(top = TOPO_EVENTOS)) {
        Row(
            Modifier.fillMaxWidth().padding(start = MARGEM_TV, end = MARGEM_TV, top = 8.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Eventos", color = W4.Text,
                style = TextStyle(fontFamily = W4.Inter, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            )
            Spacer(Modifier.width(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AbaEventos.entries.forEach { a ->
                    FiltroTv(
                        a.titulo, sel = a == aba, chave = "evento:filtro:${a.name}",
                        // ▼ num filtro: vai para o jogo escolhido (sem isso o foco cairia no que estiver logo abaixo)
                        modifier = (if (a == aba) Modifier.focusRequester(focoFiltro) else Modifier).aoApertar(Key.DirectionDown) {
                            if (aberto == null) false else { focarJogo(); true }
                        },
                    ) {
                        if (aba != a) {
                            aba = a
                            escolhido = null
                            scope.launch { lista.scrollToItem(0) }
                        }
                    }
                }
            }
        }
        if (aberto == null) {
            when {
                carregando -> AvisoW4(Lucide.Trophy, "Buscando os jogos…", "Isso leva alguns segundos.")
                falhou -> AvisoW4(Lucide.Trophy, "Não deu para buscar os jogos.", "Confira a internet da TV. A tela tenta de novo sozinha.")
                aba == AbaEventos.HOJE -> AvisoW4(Lucide.Trophy, aba.vazio, "Veja em Próximos o que vem por aí.")
                else -> AvisoW4(Lucide.Trophy, aba.vazio, "A lista se atualiza sozinha.")
            }
            return@Column
        }
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(), state = lista,
                contentPadding = PaddingValues(start = MARGEM_TV, end = 26.dp, top = 4.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(linhas, key = { _, l -> l.chave }) { i, l ->
                    when (l) {
                        is LinhaEv.Titulo -> Text(
                            l.texto, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = if (i == 0) 0.dp else 14.dp, bottom = 2.dp),
                        )
                        is LinhaEv.Partida -> LinhaJogoTv(
                            l.jogo, emissoras[l.jogo.id].orEmpty(), ativo = l.jogo.id == aberto.id,
                            modifier = (if (l.jogo.id == aberto.id) Modifier.focusRequester(focoJogo) else Modifier)
                                // ▶ com os canais ainda chegando: segura o foco aqui em vez de deixar ele fugir para o menu
                                .aoApertar(Key.DirectionRight) { irParaCanais(); true },
                            onFocado = {
                                escolhido = l.jogo.id
                                // no primeiro jogo mostra também o título da seção, que fica acima dele
                                if (i <= 1) scope.launch { lista.animateScrollToItem(0) }
                            },
                            onClick = { irParaCanais() },
                        )
                    }
                }
            }
            PainelJogoTv(
                aberto, agora, focoCanal,
                Modifier.width(440.dp).fillMaxHeight().onFocusChanged { noPainel = it.hasFocus },
                onVoltar = focarJogo,
                onCanais = { tem ->
                    // o jogo acabou com o foco num canal: a lista de canais some e o foco volta para o jogo
                    if (!tem && noPainel) focarJogo()
                    temCanais = tem
                },
            )
        }
    }
}

/** Trata uma seta antes da busca de foco do Compose; [acao] devolve true se cuidou dela. */
private fun Modifier.aoApertar(tecla: Key, acao: () -> Boolean): Modifier =
    onPreviewKeyEvent { it.type == KeyEventType.KeyDown && it.key == tecla && acao() }

@Composable
private fun FiltroTv(texto: String, sel: Boolean, chave: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick, modifier = modifier.border(1.dp, if (sel) W4.BorderStrong else W4.Border, W4.Pill),
        shape = W4.Pill, background = if (sel) W4.SurfaceRaised else W4.Glass, focusScale = 1.05f, focusKey = chave,
    ) { f ->
        Text(
            texto, color = when { f -> W4.OnAction; sel -> W4.Text; else -> W4.TextSecondary },
            fontSize = 15.sp, fontWeight = if (sel || f) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

/** Uma partida em uma linha: hora ou relógio do jogo, times com o placar no meio, campeonato e emissoras. */
@Composable
private fun LinhaJogoTv(
    j: Jogo, emissoras: List<Emissora>, ativo: Boolean, modifier: Modifier, onFocado: () -> Unit, onClick: () -> Unit,
) {
    val vivo = j.estado == EstadoJogo.AO_VIVO
    FocusBox(
        onClick = onClick, onFocused = onFocado, modifier = modifier.fillMaxWidth(),
        frame = true, focusScale = 1.02f, shape = W4.RadiusMd,
        background = if (ativo) W4.SurfaceRaised else W4.Surface, focusKey = "evento:jogo:${j.id}",
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                Eventos.quando(j), color = if (vivo) W4.Live else W4.TextSecondary,
                fontSize = if (j.estado == EstadoJogo.ANTES) 17.sp else 14.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.width(76.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NomeTimeTv(j.casa.nome, TextAlign.End, Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    EscudoTv(j.casa, 28.dp)
                    Text(
                        j.placar, color = if (j.placar == "x") W4.TextMuted else W4.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(72.dp),
                    )
                    EscudoTv(j.fora, 28.dp)
                    Spacer(Modifier.width(10.dp))
                    NomeTimeTv(j.fora.nome, TextAlign.Start, Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    (listOf(j.liga) + emissoras.take(2).map { it.n }).joinToString("  ·  "), color = W4.TextMuted, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
            // mesmo espaço da hora: o placar fica no meio do cartão
            Spacer(Modifier.width(86.dp))
        }
    }
}

@Composable
private fun NomeTimeTv(nome: String, lado: TextAlign, modifier: Modifier) = Text(
    nome, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = lado,
    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

/** Escudo do time; sem imagem, as 3 primeiras letras do nome. */
@Composable
private fun EscudoTv(t: Time, tamanho: Dp) {
    if (t.logo != null) {
        AsyncImage(t.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(tamanho))
    } else {
        Box(Modifier.size(tamanho).clip(CircleShape).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            Text(t.nome.take(3).uppercase(), color = W4.TextSecondary, fontSize = (tamanho.value * 0.32f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** Painel da direita: placar grande, transmissão oficial e os canais do jogo [j]. */
@Composable
private fun PainelJogoTv(
    j: Jogo, agora: Long, focoCanal: FocusRequester, modifier: Modifier, onVoltar: () -> Unit, onCanais: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val epg by Repository.epg.collectAsState()
    // refaz quando muda o jogo, o estado dele ou chega guia novo, não a cada gol
    val achado by produceState<Pair<String, OndeAssistir?>?>(null, j.id, j.estado, epg) {
        // descendo rápido pela lista não procura os canais de cada jogo por onde o foco só passou
        if (value != null && value?.first != j.id) delay(150)
        value = j.id to Repository.ondeAssistir(j)
    }
    // enquanto o do jogo novo não chega, não mostra os canais do anterior
    val o = achado?.takeIf { it.first == j.id }?.second
    val canais = o?.canais.orEmpty()
    LaunchedEffect(canais.isNotEmpty()) { onCanais(canais.isNotEmpty()) }
    // no player, trocar de canal (▲▼) anda por todos os canais deste jogo
    fun abrir(c: CanalDoJogo, opcao: Int) {
        val alvo = Repository.opcoesDoCanal(c).getOrNull(opcao) ?: return
        val fila = canais.flatMap { Repository.opcoesDoCanal(it) }.distinctBy { it.url }
        PlaybackQueue.start(context, fila, fila.indexOfFirst { it.url == alvo.url }.coerceAtLeast(0), "${j.casa.nome} x ${j.fora.nome}")
    }

    LazyColumn(modifier, contentPadding = PaddingValues(end = MARGEM_TV, top = 4.dp, bottom = 48.dp)) {
        item("placar") { PlacarTv(j, agora) }
        if (o != null && o.oficiais.isNotEmpty()) item("oficiais") {
            Rotulo("Transmissão oficial")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                o.oficiais.take(3).forEach { em ->
                    Row(
                        Modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        em.i?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
                        Text(em.n, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
        if (canais.isNotEmpty()) {
            item("onde") { Rotulo(if (o?.relacionados == true) "Canais relacionados" else "Onde assistir") }
            itemsIndexed(canais, key = { _, c -> "canal:" + c.nome }) { i, c ->
                LinhaCanalTv(c, "evento:canal:${j.id}:${c.nome}", if (i == 0) Modifier.focusRequester(focoCanal) else Modifier, onVoltar) { abrir(c, it) }
            }
        }
        o?.aviso?.let { a ->
            item("aviso") { Text(a, color = W4.TextMuted, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 22.dp)) }
        }
    }
}

@Composable
private fun PlacarTv(j: Jogo, agora: Long) {
    Column(
        Modifier.fillMaxWidth().clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
            .padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            j.ligaLogo?.let {
                AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(9.dp))
            }
            Text(j.liga, color = W4.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TimeGrandeTv(j.casa, Modifier.weight(1f))
            Text(j.placar, color = W4.Text, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp))
            TimeGrandeTv(j.fora, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            Eventos.legenda(j, agora), color = if (j.estado == EstadoJogo.AO_VIVO) W4.Live else W4.TextSecondary,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TimeGrandeTv(t: Time, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        EscudoTv(t, 72.dp)
        Spacer(Modifier.height(10.dp))
        Text(t.nome, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Rotulo(texto: String) =
    Text(texto, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 10.dp))

/** Um canal: OK abre a melhor opção; as outras qualidades (HD, SD...) ficam em botões ao lado, com ▶. */
@Composable
private fun LinhaCanalTv(c: CanalDoJogo, chave: String, modifier: Modifier, onVoltar: () -> Unit, onAbrir: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusBox(
            onClick = { onAbrir(0) }, modifier = modifier.weight(1f).aoApertar(Key.DirectionLeft) { onVoltar(); true },
            frame = true, focusScale = 1.02f, shape = W4.RadiusMd, background = W4.Surface, focusKey = "$chave:0",
        ) {
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(62.dp).height(40.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
                    if (c.logo != null) AsyncImage(c.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.dp))
                    else LucideIcon(Lucide.Radio, W4.TextMuted, size = 18.dp)
                }
                Spacer(Modifier.width(12.dp))
                Text(c.nome, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val q = c.opcoes.firstOrNull()?.let { qualidadeCanal(it) }.orEmpty()
                if (q.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(q, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                LucideIcon(Lucide.Play, W4.Text, size = 17.dp, preenchido = true, descricao = "Assistir")
            }
        }
        c.opcoes.drop(1).forEachIndexed { i, op ->
            FiltroTv(qualidadeCanal(op).ifEmpty { "Opção ${i + 2}" }, sel = false, chave = "$chave:${i + 1}") { onAbrir(i + 1) }
        }
    }
}
