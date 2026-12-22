package dev.guisousa.badwolf.mobile.v2

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.minhatv.core.AbaEventos
import dev.guisousa.minhatv.core.CanalDoJogo
import dev.guisousa.minhatv.core.Emissora
import dev.guisousa.minhatv.core.EstadoJogo
import dev.guisousa.minhatv.core.Eventos
import dev.guisousa.minhatv.core.Jogo
import dev.guisousa.minhatv.core.OndeAssistir
import dev.guisousa.minhatv.core.Time
import dev.guisousa.minhatv.core.qualidadeCanal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Aba Eventos: os jogos de futebol de hoje, dos próximos dias e os que acabaram, com o placar ao vivo e os canais
 * que passam cada um. É a mesma aba do app LG Sports; a parte que busca e casa jogo com canal está no core (Eventos).
 */

private val ALTURA_TOPO = 56.dp

@Composable
fun EventosV2(onSearch: () -> Unit, onConta: () -> Unit) {
    val jogos by Eventos.jogos.collectAsState()
    val biblioteca by Repository.library.collectAsState()
    var aba by rememberSaveable { mutableStateOf(AbaEventos.HOJE) }
    var abertoId by rememberSaveable { mutableStateOf<String?>(null) }
    // "agora" anda junto com a atualização: um jogo muda de seção (Mais tarde -> Ao vivo) sem reabrir a tela
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var buscou by remember { mutableStateOf(false) }
    var buscouSemana by remember { mutableStateOf(false) }
    var falhou by remember { mutableStateOf(false) }

    val dono = LocalLifecycleOwner.current
    LaunchedEffect(dono) {
        // só com a tela à vista: no player ou com o app em segundo plano o placar não gasta internet
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                falhou = !Eventos.atualizarHoje()
                buscou = true
                agora = System.currentTimeMillis()
                // depois do de hoje, que é o que a pessoa está olhando (as duas buscas usam a mesma fila)
                launch { Eventos.atualizarSemana(); buscouSemana = true }
                delay(60_000)
            }
        }
    }

    val secoes = remember(jogos, aba, agora) { Eventos.secoes(aba, jogos.values, agora) }
    val emissoras by produceState(emptyMap<String, List<Emissora>>(), jogos, biblioteca) { value = Repository.emissoras(jogos.values) }
    // cada sub-aba guarda a própria posição da lista
    val listas = AbaEventos.entries.associateWith { rememberLazyListState() }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = ALTURA_TOPO)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            ) {
                items(AbaEventos.entries) { a ->
                    val sel = a == aba
                    Text(
                        a.titulo, color = if (sel) W4.OnAction else W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(W4.Pill)
                            .background(if (sel) W4.Action else Color.White.copy(alpha = 0.06f))
                            .border(1.dp, if (sel) W4.Action else W4.Border, W4.Pill)
                            .clickable { aba = a }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (secoes.isEmpty()) {
                val carregando = if (aba == AbaEventos.HOJE) !buscou else !buscouSemana
                val (titulo, detalhe) = when {
                    carregando -> "Buscando os jogos…" to "Isso leva alguns segundos."
                    falhou -> "Não deu para buscar os jogos." to "Confira a internet. A tela tenta de novo sozinha."
                    aba == AbaEventos.HOJE -> aba.vazio to "Veja em Próximos o que vem por aí."
                    else -> aba.vazio to "A lista se atualiza sozinha."
                }
                AvisoEventos(titulo, detalhe)
            } else {
                LazyColumn(
                    state = listas.getValue(aba), modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    secoes.forEach { s ->
                        item(key = "secao:" + s.titulo) { TituloSecao(s.titulo, topo = 20.dp) }
                        items(s.jogos, key = { it.id }) { j -> LinhaJogo(j, emissoras[j.id].orEmpty()) { abertoId = j.id } }
                    }
                }
            }
        }
        Topo(1f, onSearch, onConta)

        // pega sempre a versão nova do jogo: o placar anda com o painel aberto
        abertoId?.let { jogos[it] }?.let { j ->
            BackHandler { abertoId = null }
            PainelJogo(j, agora) { abertoId = null }
        }
    }
}

@Composable
private fun AvisoEventos(titulo: String, detalhe: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            LucideIcon(Lucide.Trophy, W4.TextMuted, size = 24.dp)
        }
        Spacer(Modifier.height(14.dp))
        Text(titulo, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/** Uma partida da lista: hora (ou relógio do jogo) à esquerda, um time por linha com os gols, campeonato e emissora. */
@Composable
private fun LinhaJogo(j: Jogo, emissoras: List<Emissora>, onClick: () -> Unit) {
    val vivo = j.estado == EstadoJogo.AO_VIVO
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(W4.RadiusLg).background(W4.Surface)
            .border(1.dp, if (vivo) W4.Live.copy(alpha = 0.45f) else W4.Border, W4.RadiusLg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(62.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (vivo) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(W4.Live))
                Spacer(Modifier.height(5.dp))
            }
            Text(
                Eventos.quando(j), color = if (vivo) W4.Live else W4.TextSecondary, textAlign = TextAlign.Center,
                fontSize = if (j.estado == EstadoJogo.ANTES) 15.sp else 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
            )
        }
        Box(Modifier.padding(horizontal = 12.dp).width(1.dp).height(56.dp).background(W4.Border))
        Column(Modifier.weight(1f)) {
            LadoJogo(j.casa, j.golsCasa)
            Spacer(Modifier.height(7.dp))
            LadoJogo(j.fora, j.golsFora)
            Spacer(Modifier.height(8.dp))
            Text(
                (listOf(j.liga) + emissoras.take(2).map { it.n }).joinToString("  ·  "),
                color = W4.TextMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LadoJogo(t: Time, gols: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Escudo(t, 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(t.nome, color = W4.Text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (gols != null) Text(gols, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

/** Escudo do time; sem imagem, as 3 primeiras letras do nome. */
@Composable
private fun Escudo(t: Time, tamanho: Dp) {
    if (t.logo != null) {
        AsyncImage(t.logo, null, Modifier.size(tamanho), contentScale = ContentScale.Fit)
    } else {
        Box(Modifier.size(tamanho).clip(CircleShape).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            Text(t.nome.take(3).uppercase(), color = W4.TextSecondary, fontSize = (tamanho.value * 0.32f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Painel do jogo: placar grande, transmissão oficial e canais para abrir
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun PainelJogo(j: Jogo, agora: Long, onVoltar: () -> Unit) {
    val context = LocalContext.current
    val epg by Repository.epg.collectAsState()
    // refaz quando o jogo muda de estado (o canal some depois do fim) ou chega guia novo, não a cada gol
    val onde by produceState<OndeAssistir?>(null, j.id, j.estado, epg) { value = Repository.ondeAssistir(j) }
    val vivo = j.estado == EstadoJogo.AO_VIVO

    Column(
        // o clique vazio impede que o toque atravesse para a lista de trás
        Modifier.fillMaxSize().background(W4.Bg).clickable(enabled = true, indication = null, interactionSource = null) {}.statusBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().height(ALTURA_TOPO).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            BotaoRedondo(Lucide.ArrowLeft, "Voltar", onVoltar)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(W4.RadiusXl).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusXl)
                        .padding(horizontal = 16.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (j.ligaLogo != null) {
                            AsyncImage(j.ligaLogo, null, Modifier.size(22.dp), contentScale = ContentScale.Fit)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(j.liga, color = W4.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TimeGrande(j.casa, Modifier.weight(1f))
                        Text(
                            j.placar, color = W4.Text, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp,
                            maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        TimeGrande(j.fora, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(Eventos.legenda(j, agora), color = if (vivo) W4.Live else W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            val o = onde ?: return@LazyColumn
            if (o.oficiais.isNotEmpty()) item {
                Rotulo("Transmissão oficial")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(o.oficiais) { em ->
                        Row(
                            Modifier.clip(W4.Pill).background(Color.White.copy(alpha = 0.06f)).border(1.dp, W4.Border, W4.Pill)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            em.i?.let { AsyncImage(it, null, Modifier.size(20.dp), contentScale = ContentScale.Fit); Spacer(Modifier.width(7.dp)) }
                            Text(em.n, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            if (o.canais.isNotEmpty()) {
                item { Rotulo(if (o.relacionados) "Canais relacionados" else "Onde assistir") }
                // a fila do player leva todos os canais do jogo: dá para trocar de opção sem voltar aqui
                val opcoes = o.canais.map { it to Repository.opcoesDoCanal(it) }
                val fila = opcoes.flatMap { it.second }
                items(opcoes, key = { it.first.nome }) { (canal, entradas) ->
                    CanalDoJogoLinha(canal) { i ->
                        entradas.getOrNull(i)?.let { e -> PlaybackQueue.start(context, fila, fila.indexOf(e)) }
                    }
                }
            }
            o.aviso?.let { a -> item { Text(a, color = W4.TextMuted, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 24.dp)) } }
        }
    }
}

@Composable
private fun Rotulo(texto: String) =
    Text(texto, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 26.dp, bottom = 12.dp))

@Composable
private fun TimeGrande(t: Time, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Escudo(t, 64.dp)
        Spacer(Modifier.height(10.dp))
        Text(t.nome, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Um canal: tocar na linha abre a melhor opção; as qualidades (FHD, HD...) viram botões quando há mais de uma. */
@Composable
private fun CanalDoJogoLinha(canal: CanalDoJogo, onAbrir: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
            .clickable { onAbrir(0) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(60.dp).height(40.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            if (canal.logo != null) AsyncImage(canal.logo, null, Modifier.fillMaxSize().padding(5.dp), contentScale = ContentScale.Fit)
            else LucideIcon(Lucide.Tv, W4.TextMuted, size = 18.dp)
        }
        Spacer(Modifier.width(12.dp))
        Text(canal.nome, color = W4.Text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (canal.opcoes.size > 1) {
            canal.opcoes.forEachIndexed { i, c ->
                Text(
                    qualidadeCanal(c).ifEmpty { "Opção ${i + 1}" }, color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 6.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.08f))
                        .clickable { onAbrir(i) }.padding(horizontal = 11.dp, vertical = 8.dp),
                )
            }
        } else {
            LucideIcon(Lucide.Play, W4.Text, size = 18.dp, preenchido = true, descricao = "Assistir")
        }
    }
}
