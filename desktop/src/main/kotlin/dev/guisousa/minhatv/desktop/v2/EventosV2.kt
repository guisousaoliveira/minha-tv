package dev.guisousa.minhatv.desktop.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.core.AbaEventos
import dev.guisousa.minhatv.core.CanalDoJogo
import dev.guisousa.minhatv.core.Emissora
import dev.guisousa.minhatv.core.EstadoJogo
import dev.guisousa.minhatv.core.Eventos
import dev.guisousa.minhatv.core.Jogo
import dev.guisousa.minhatv.core.OndeAssistir
import dev.guisousa.minhatv.core.Time
import dev.guisousa.minhatv.core.qualidadeCanal
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.desktop.ui.LocalNav
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Aba Eventos do Windows, igual à do app LG Sports: jogos de futebol à esquerda (hoje, próximos e encerrados, com o
 * placar ao vivo) e, à direita, o jogo escolhido com a transmissão oficial e os canais para abrir.
 */

/** Fica fora da tela porque ela é desmontada ao abrir o player: na volta, a aba e o jogo continuam escolhidos. */
private object EstadoEventos {
    var aba by mutableStateOf(AbaEventos.HOJE)
    var jogo by mutableStateOf<String?>(null)
}

@Composable
fun EventosDesktop(onOpacidadeTopo: (Float) -> Unit) {
    val jogos by Eventos.jogos.collectAsState()
    val lib by Repository.library.collectAsState()
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var buscou by remember { mutableStateOf(false) }
    var buscouSemana by remember { mutableStateOf(false) }
    var falhou by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onOpacidadeTopo(0f)
        while (true) {
            falhou = !Eventos.atualizarHoje()
            buscou = true
            agora = System.currentTimeMillis()
            // depois do de hoje, que é o que a pessoa está olhando
            launch { Eventos.atualizarSemana(); buscouSemana = true }
            delay(60_000)
        }
    }

    val aba = EstadoEventos.aba
    val secoes = remember(jogos, aba, agora) { Eventos.secoes(aba, jogos.values, agora) }
    val emissoras by produceState(emptyMap<String, List<Emissora>>(), jogos, lib.version) { value = Repository.emissoras(jogos.values) }
    val naLista = secoes.flatMap { it.jogos }
    // sem escolha (ou se o jogo saiu desta aba), mostra o primeiro
    val aberto = naLista.firstOrNull { it.id == EstadoEventos.jogo } ?: naLista.firstOrNull()

    Column(Modifier.fillMaxSize().background(W4.Bg).padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 104.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            LucideIcon(Lucide.Trophy, W4.Text, size = 28.dp)
            Spacer(Modifier.width(12.dp))
            Text("Eventos", color = W4.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
            Spacer(Modifier.width(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AbaEventos.entries.forEach { a -> ChipBusca(a.titulo, a == aba) { EstadoEventos.aba = a } }
            }
        }
        if (aberto == null) {
            val carregando = if (aba == AbaEventos.HOJE) !buscou else !buscouSemana
            val (titulo, detalhe) = when {
                carregando -> "Buscando os jogos…" to "Isso leva alguns segundos."
                falhou -> "Não deu para buscar os jogos." to "Confira a internet. A tela tenta de novo sozinha."
                aba == AbaEventos.HOJE -> aba.vazio to "Veja em Próximos o que vem por aí."
                else -> aba.vazio to "A lista se atualiza sozinha."
            }
            Column(Modifier.fillMaxWidth().padding(top = 110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LucideIcon(Lucide.Trophy, W4.TextMuted, size = 34.dp)
                Spacer(Modifier.height(14.dp))
                Text(titulo, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(detalhe, color = W4.TextMuted, fontSize = 14.sp)
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                val lista = rememberLazyListState()
                LaunchedEffect(aba) { lista.scrollToItem(0) }
                LazyColumn(Modifier.weight(1.35f).fillMaxHeight(), state = lista, contentPadding = PaddingValues(bottom = 40.dp)) {
                    secoes.forEachIndexed { i, s ->
                        item("secao:" + s.titulo) {
                            Text(
                                s.titulo, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = if (i == 0) 0.dp else 20.dp, bottom = 10.dp),
                            )
                        }
                        items(s.jogos, key = { it.id }) { j ->
                            LinhaJogo(j, emissoras[j.id].orEmpty(), j.id == aberto.id) { EstadoEventos.jogo = j.id }
                        }
                    }
                }
                PainelJogo(aberto, agora, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/** Uma partida em uma linha: hora ou relógio do jogo, times com o placar no meio, campeonato e emissoras. */
@Composable
private fun LinhaJogo(j: Jogo, emissoras: List<Emissora>, ativo: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val vivo = j.estado == EstadoJogo.AO_VIVO
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(W4.RadiusMd)
            .background(if (ativo || sob) W4.SurfaceRaised else W4.Surface)
            .border(1.dp, if (ativo) W4.Text.copy(alpha = 0.55f) else if (sob) W4.BorderStrong else W4.Border, W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Eventos.quando(j), color = if (vivo) W4.Live else W4.TextSecondary, fontSize = if (j.estado == EstadoJogo.ANTES) 15.sp else 13.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.width(66.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NomeTime(j.casa.nome, TextAlign.End, Modifier.weight(1f))
                Spacer(Modifier.width(9.dp))
                Escudo(j.casa, 24.dp)
                Text(
                    j.placar, color = if (j.placar == "x") W4.TextMuted else W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(62.dp),
                )
                Escudo(j.fora, 24.dp)
                Spacer(Modifier.width(9.dp))
                NomeTime(j.fora.nome, TextAlign.Start, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                (listOf(j.liga) + emissoras.take(2).map { it.n }).joinToString("  ·  "), color = W4.TextMuted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun NomeTime(nome: String, lado: TextAlign, modifier: Modifier) = Text(
    nome, color = W4.Text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, textAlign = lado, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

/** Escudo do time; sem imagem, as 3 primeiras letras do nome. */
@Composable
private fun Escudo(t: Time, tamanho: Dp) {
    if (t.logo != null) {
        AsyncImage(t.logo, null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium, modifier = Modifier.size(tamanho))
    } else {
        Box(Modifier.size(tamanho).clip(CircleShape).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            Text(t.nome.take(3).uppercase(), color = W4.TextSecondary, fontSize = (tamanho.value * 0.32f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PainelJogo(j: Jogo, agora: Long, modifier: Modifier) {
    val nav = LocalNav.current
    val epg by Repository.epg.collectAsState()
    // refaz quando muda o jogo, o estado dele ou chega guia novo, não a cada gol
    val achado by produceState<Pair<String, OndeAssistir?>?>(null, j.id, j.estado, epg) { value = j.id to Repository.ondeAssistir(j) }
    // enquanto o do jogo novo não chega, não mostra os canais do anterior
    val o = achado?.takeIf { it.first == j.id }?.second
    val vivo = j.estado == EstadoJogo.AO_VIVO

    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 40.dp)) {
        item("placar") {
            Column(
                Modifier.fillMaxWidth().clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    j.ligaLogo?.let {
                        AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(9.dp))
                    }
                    Text(j.liga, color = W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(22.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TimeGrande(j.casa, Modifier.weight(1f))
                    Text(j.placar, color = W4.Text, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp))
                    TimeGrande(j.fora, Modifier.weight(1f))
                }
                Spacer(Modifier.height(20.dp))
                Text(Eventos.legenda(j, agora), color = if (vivo) W4.Live else W4.TextSecondary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (o == null) return@LazyColumn
        if (o.oficiais.isNotEmpty()) item("oficiais") {
            Rotulo("Transmissão oficial")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                o.oficiais.forEach { em ->
                    Row(
                        Modifier.clip(W4.Pill).background(Color.White.copy(alpha = 0.06f)).border(1.dp, W4.Border, W4.Pill).padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        em.i?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
                        Text(em.n, color = W4.Text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        if (o.canais.isNotEmpty()) {
            item("onde") { Rotulo(if (o.relacionados) "Canais relacionados" else "Onde assistir") }
            items(o.canais, key = { "canal:" + it.nome }) { c ->
                LinhaCanalDoJogo(c) { i -> Repository.opcoesDoCanal(c).getOrNull(i)?.let { nav.play(it) } }
            }
        }
        o.aviso?.let { a -> item("aviso") { Text(a, color = W4.TextMuted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 22.dp)) } }
    }
}

@Composable
private fun Rotulo(texto: String) =
    Text(texto, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 24.dp, bottom = 12.dp))

@Composable
private fun TimeGrande(t: Time, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Escudo(t, 76.dp)
        Spacer(Modifier.height(12.dp))
        Text(t.nome, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Um canal: clicar na linha abre a melhor opção; com mais de uma, as qualidades (FHD, HD...) viram botões. */
@Composable
private fun LinhaCanalDoJogo(canal: CanalDoJogo, onAbrir: (Int) -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(W4.RadiusMd).background(if (sob) W4.SurfaceRaised else W4.Surface)
            .border(1.dp, if (sob) W4.BorderStrong else W4.Border, W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null) { onAbrir(0) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(62.dp).height(40.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            if (canal.logo != null) AsyncImage(canal.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.dp))
            else LucideIcon(Lucide.Radio, W4.TextMuted, size = 18.dp)
        }
        Spacer(Modifier.width(13.dp))
        Text(canal.nome, color = W4.Text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (canal.opcoes.size > 1) {
            canal.opcoes.forEachIndexed { i, c ->
                Spacer(Modifier.width(6.dp))
                ChipBusca(qualidadeCanal(c).ifEmpty { "Opção ${i + 1}" }, false) { onAbrir(i) }
            }
        } else {
            LucideIcon(Lucide.Play, W4.Text, size = 18.dp, preenchido = true, descricao = "Assistir")
        }
    }
}
