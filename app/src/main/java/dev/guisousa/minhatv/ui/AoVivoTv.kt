package dev.guisousa.minhatv.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Library
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.player.LivePreviewVideo
import dev.guisousa.minhatv.player.LiveSession
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Entrada do foco na aba Ao vivo (▼ na barra de cima): vai direto para o canal, não para a lista de categorias. */
object AoVivoFocus {
    var entrar: (() -> Boolean)? = null
}

// "categorias" que não vêm da lista do servidor: os últimos canais vistos e os canais salvos na Minha lista
private const val GRUPO_RECENTES = "\u0001recentes"
private const val GRUPO_MINHA = "\u0001minha"
private val TOPO_AO_VIVO = 92.dp
private val horaFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

private fun nomeGrupo(g: String?) = when (g) {
    null -> "Todos"
    GRUPO_RECENTES -> "Recentes"
    GRUPO_MINHA -> "Minha lista"
    else -> g
}

/** Hora atual, que muda na virada de cada minuto (relógio do cabeçalho e barras de progresso). */
@Composable
private fun agoraPorMinuto(): Long {
    val agora by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            value = System.currentTimeMillis()
        }
    }
    return agora
}

/**
 * Aba Ao vivo no visual W4 (igual ao celular): cabeçalho com o selo AO VIVO e o relógio, categorias à esquerda,
 * os canais no meio e a prévia à direita. O jeito de usar continua o mesmo de antes: OK num canal mostra a prévia
 * (com o vídeo tocando), OK de novo no mesmo canal abre a tela cheia.
 */
@Composable
fun AoVivoTv(lib: Library) {
    if (lib.liveTotal == 0) {
        Box(Modifier.fillMaxSize().background(W4.Bg).padding(top = TOPO_AO_VIVO)) {
            AvisoW4(Lucide.Radio, "Nenhum canal ao vivo", "As listas adicionadas não têm canais ao vivo (ou ainda estão carregando).")
        }
        return
    }
    val context = LocalContext.current
    val favs by Repository.favorites.collectAsState()
    var grupo by rememberSaveable(lib.version) { mutableStateOf(grupoInicial(lib)) }
    val canais = load(lib.version, grupo, if (grupo == GRUPO_MINHA) favs else null) {
        when (grupo) {
            GRUPO_RECENTES -> Repository.recentLive()
            GRUPO_MINHA -> Repository.favoriteEntries().filter { it.type == ContentType.LIVE }
            else -> Repository.entries(ContentType.LIVE, grupo)
        }
    }
    // os atalhos só aparecem quando têm algo dentro
    val temRecentes = remember(lib.version) { Repository.recentLive().isNotEmpty() }
    val temMinha = load(lib.version, favs) { Repository.favoriteEntries().any { it.type == ContentType.LIVE } } == true

    var focado by remember(grupo) { mutableStateOf<Entry?>(null) }
    // canal na prévia: só muda com OK (andar com as setas não carrega nada). OK de novo nele: tela cheia
    var previa by remember { mutableStateOf<Entry?>(null) }
    val focusEnabled = LocalFocusEnabled.current
    LaunchedEffect(focusEnabled) { if (!focusEnabled) previa = null }
    // voltou da tela cheia num canal trocado com ▲▼: a prévia fica nele (o vídeo continua, sem recarregar)
    val restoreTick = FocusMemory.restore.intValue
    LaunchedEffect(restoreTick, canais) {
        if (!focusEnabled) return@LaunchedEffect
        val u = LiveSession.channelUrl ?: return@LaunchedEffect
        if (previa?.url != u) canais?.firstOrNull { it.url == u }?.let { previa = it }
    }

    // ▼ na barra de cima: foco no canal da prévia (ou no primeiro da lista)
    val lista = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val alvoFoco = remember { FocusRequester() }
    val idxAlvo = canais?.indexOfFirst { it.url == previa?.url }?.takeIf { it >= 0 } ?: 0
    // se os canais ainda estão carregando, o foco espera por eles (antes caía na lista de categorias)
    var focarQuandoCarregar by remember { mutableStateOf(false) }
    val focarCanal: () -> Unit = {
        scope.launch {
            lista.scrollToItem(idxAlvo)
            delay(40)
            runCatching { alvoFoco.requestFocus() }
        }
    }
    LaunchedEffect(canais, focarQuandoCarregar) {
        if (focarQuandoCarregar && canais != null) {
            focarQuandoCarregar = false
            if (canais.isNotEmpty()) focarCanal()
        }
    }
    DisposableEffect(canais, idxAlvo) {
        AoVivoFocus.entrar = {
            when {
                canais == null -> { focarQuandoCarregar = true; true }
                canais.isEmpty() -> false
                else -> { focarCanal(); true }
            }
        }
        onDispose { AoVivoFocus.entrar = null }
    }

    val agora = agoraPorMinuto()
    Column(Modifier.fillMaxSize().background(W4.Bg).padding(top = TOPO_AO_VIVO)) {
        CabecalhoAoVivo(agora)
        Row(Modifier.fillMaxSize()) {
            ColunaGrupos(lib, grupo, temRecentes, temMinha) { g ->
                grupo = g
                // só as categorias de verdade ficam guardadas para a próxima vez
                if (g != GRUPO_RECENTES && g != GRUPO_MINHA) Repository.lastLiveGroup = g ?: ""
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    canais == null -> Loading()
                    canais.isEmpty() -> AvisoW4(Lucide.Tv, "Nada aqui", "Esta categoria está vazia.")
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        state = lista,
                        contentPadding = PaddingValues(start = 6.dp, end = 20.dp, top = 6.dp, bottom = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(canais, key = { i, e -> "$i:${e.url}" }) { i, e ->
                            CartaoCanalTv(
                                e, i, agora,
                                tocando = previa?.url == e.url,
                                salvo = e.url in favs,
                                modifier = if (i == idxAlvo) Modifier.focusRequester(alvoFoco) else Modifier,
                                onFocado = { focado = e },
                                onClick = {
                                    if (previa?.url == e.url) PlaybackQueue.start(context, canais, i, nomeGrupo(grupo)) else previa = e
                                },
                                onLongClick = { toggleFav(context, e) },
                            )
                        }
                    }
                }
            }
            PainelPrevia(previa ?: focado, video = previa != null, telaCheia = previa != null && previa?.url == focado?.url, agora = agora)
        }
    }
}

/** Categoria em que o Ao vivo abre: a última usada; na primeira vez, "Principais" (se houver). */
private fun grupoInicial(lib: Library): String? {
    val salvo = Repository.lastLiveGroup
    if (salvo == "" && lib.liveTotal <= Library.ALL_LIMIT) return null
    if (salvo != null && lib.liveGroups.any { it.name == salvo }) return salvo
    Repository.principaisGroup()?.let { p -> if (lib.liveGroups.any { it.name == p }) return p }
    return defaultGroup(lib.liveGroups, lib.liveTotal)
}

@Composable
private fun CabecalhoAoVivo(agora: Long) {
    Row(
        Modifier.fillMaxWidth().padding(start = MARGEM_TV, end = MARGEM_TV, top = 8.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Ao vivo", color = W4.Text,
            style = TextStyle(fontFamily = W4.Inter, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
        )
        Spacer(Modifier.width(16.dp))
        SeloAoVivoTv()
        Spacer(Modifier.weight(1f))
        Text(horaFmt.format(Date(agora)), color = W4.TextSecondary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Selo vermelho com a bolinha piscando devagar (o mesmo do celular). */
@Composable
private fun SeloAoVivoTv() {
    val pulso by rememberInfiniteTransition(label = "vivo").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulso",
    )
    Row(
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.92f)).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(7.dp).alpha(pulso).clip(CircleShape).background(Color.White))
        Text("AO VIVO", color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
    }
}

/** Selo pequeno, no cartão do canal que está na prévia. */
@Composable
private fun SeloCompacto() {
    Row(
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.92f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
        Text("AO VIVO", color = W4.Text, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

/** Categorias à esquerda: os atalhos (Recentes, Minha lista) em cima, depois Principais, Todos e o resto. */
@Composable
private fun ColunaGrupos(lib: Library, atual: String?, temRecentes: Boolean, temMinha: Boolean, onSelect: (String?) -> Unit) {
    val principais = Repository.principaisGroup()
    val linhas = remember(lib.liveGroups, lib.liveTotal, principais, temRecentes, temMinha) {
        val lista = lib.liveGroups.map<dev.guisousa.minhatv.data.GroupInfo, Pair<String?, Int?>> { it.name to it.count }
        val (topo, resto) = lista.partition { principais != null && it.first == principais }
        val todos = if (lib.liveTotal <= Library.ALL_LIMIT) listOf<Pair<String?, Int?>>(null to lib.liveTotal) else emptyList()
        val atalhos = buildList<Pair<String?, Int?>> {
            if (temRecentes) add(GRUPO_RECENTES to null)
            if (temMinha) add(GRUPO_MINHA to null)
        }
        atalhos + topo + todos + resto
    }
    LazyColumn(
        Modifier.width(250.dp).fillMaxHeight(),
        contentPadding = PaddingValues(start = MARGEM_TV - 8.dp, end = 10.dp, top = 6.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(linhas, key = { _, (g, _) -> g ?: "\u0001todos" }) { _, (g, n) ->
            val sel = g == atual
            FocusBox(
                onClick = { onSelect(g) }, modifier = Modifier.fillMaxWidth(),
                focusScale = 1.03f, shape = W4.Pill,
                background = if (sel) W4.SurfaceRaised else Color.Transparent,
                focusKey = "aovivo:grupo:${g ?: "todos"}",
            ) { f ->
                val cor = when { f -> W4.OnAction; sel -> W4.Text; else -> W4.TextSecondary }
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icone = when (g) { GRUPO_RECENTES -> Lucide.History; GRUPO_MINHA -> Lucide.Bookmark; else -> null }
                    if (icone != null) {
                        LucideIcon(icone, cor, size = 16.dp)
                        Spacer(Modifier.width(9.dp))
                    }
                    Text(
                        nomeGrupo(g), modifier = Modifier.weight(1f), color = cor, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        fontSize = 15.sp, fontWeight = if (sel || f) FontWeight.SemiBold else FontWeight.Medium,
                    )
                    if (n != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "$n", fontSize = 13.sp, maxLines = 1, softWrap = false,
                            color = when { f -> W4.OnAction.copy(alpha = 0.6f); sel -> W4.Brand; else -> W4.TextMuted },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Cartão de um canal (como o do celular): a logo num quadro com luz no meio, o nome, o programa de agora,
 * a barra de quanto já passou e o próximo programa. O canal na prévia fica destacado com o selo AO VIVO.
 */
@Composable
private fun CartaoCanalTv(
    e: Entry, i: Int, agora: Long, tocando: Boolean, salvo: Boolean, modifier: Modifier,
    onFocado: () -> Unit, onClick: () -> Unit, onLongClick: () -> Unit,
) {
    val epg by Repository.epg.collectAsState()
    val progs = epg.forEntry(e).orEmpty()
    val atual = progs.firstOrNull { it.start <= agora && agora < it.stop }
    val proximo = progs.firstOrNull { it.start >= (atual?.stop ?: agora) }
    FocusBox(
        onClick = onClick, onLongClick = onLongClick, onFocused = onFocado,
        modifier = modifier.fillMaxWidth(),
        frame = true, focusScale = 1.03f, shape = W4.RadiusMd,
        background = if (tocando) W4.SurfaceRaised else W4.Surface,
        // a fila do player é esta lista: ▲▼ no player andam nela, e o foco volta para cá depois
        focusKey = "l:${e.url}",
    ) { f ->
        // contorno branco do canal na prévia (em foco o anel de foco já faz esse papel: sem borda dupla)
        if (tocando && !f) Box(Modifier.matchParentSize().border(2.dp, W4.Text, W4.RadiusMd))
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", Modifier.width(34.dp), color = W4.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Box(
                Modifier.size(width = 104.dp, height = 60.dp).clip(W4.RadiusSm)
                    .background(Brush.radialGradient(listOf(Color(0x24FFFFFF), Color(0x06FFFFFF))))
                    .border(1.dp, W4.Border, W4.RadiusSm),
            ) {
                Logo(e.logo, Modifier.align(Alignment.Center).padding(4.dp).fillMaxSize(), fallback = e.name)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        e.name, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    e.quality?.let { q ->
                        Spacer(Modifier.width(8.dp))
                        Text(q, color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    if (salvo) {
                        Spacer(Modifier.width(8.dp))
                        LucideIcon(Lucide.Bookmark, W4.TextSecondary, size = 13.dp)
                    }
                    if (tocando) {
                        Spacer(Modifier.width(10.dp))
                        SeloCompacto()
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    atual?.title ?: e.group.ifBlank { "Sem guia de programação" },
                    color = W4.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (atual != null) {
                    Spacer(Modifier.height(7.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BarraProgresso((agora - atual.start).toFloat() / (atual.stop - atual.start).coerceAtLeast(1), Modifier.width(140.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (proximo != null) "A seguir: ${proximo.title}" else "Até ${horaFmt.format(Date(atual.stop))}",
                            color = W4.TextMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Barra fina de quanto do programa já passou, em ciano (a cor da marca). */
@Composable
private fun BarraProgresso(fracao: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(3.dp).clip(W4.Pill).background(Color(0x26FFFFFF))) {
        Box(Modifier.fillMaxWidth(fracao.coerceIn(0f, 1f)).fillMaxHeight().clip(W4.Pill).background(W4.Brand))
    }
}

/**
 * Painel à direita: o canal na prévia (ou, sem prévia, o canal em foco) num quadro com o vídeo, o programa de agora
 * e os próximos. [video]: toca o canal no quadro. [telaCheia]: o foco está no canal da prévia (OK abre a tela cheia).
 */
@Composable
private fun PainelPrevia(e: Entry?, video: Boolean, telaCheia: Boolean, agora: Long) {
    val epg by Repository.epg.collectAsState()
    Column(Modifier.width(380.dp).fillMaxHeight().padding(end = MARGEM_TV, top = 6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(W4.RadiusLg)
                .background(Brush.verticalGradient(listOf(W4.SurfaceRaised, W4.Surface)))
                .border(1.dp, W4.Border, W4.RadiusLg),
        ) {
            if (e == null) {
                // nada escolhido ainda: o quadro fica "esperando o sinal", como no celular
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    LucideIcon(Lucide.Radio, W4.TextMuted, size = 28.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("Aguardando sinal", color = W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Logo(e.logo, Modifier.align(Alignment.Center).size(width = 180.dp, height = 100.dp), fallback = e.name)
            }
            // o canal tocando de verdade (a logo fica por baixo até a imagem chegar)
            LivePreviewVideo(if (video) e else null, active = LocalFocusEnabled.current, modifier = Modifier.matchParentSize())
            if (e != null) {
                Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { SeloCompacto() }
                e.quality?.let { q ->
                    Text(q, color = W4.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
                }
            }
        }
        if (e == null) {
            Spacer(Modifier.height(12.dp))
            Text("Escolha um canal e aperte OK para ver a prévia aqui.", color = W4.TextMuted, fontSize = 13.sp)
            return@Column
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LucideIcon(if (telaCheia) Lucide.Tv else Lucide.Radio, W4.TextMuted, size = 13.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                when {
                    !video -> "OK: ver a prévia"
                    telaCheia -> "OK de novo: tela cheia"
                    else -> "OK: trocar a prévia para este canal"
                },
                color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(14.dp))
        val progs = epg.forEntry(e).orEmpty()
        val atual = progs.firstOrNull { it.start <= agora && agora < it.stop }
        val seguintes = progs.filter { it.start > agora }.take(3)
        Text(e.name.uppercase(), color = W4.Brand, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            atual?.title ?: e.name, color = W4.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = W4.Inter, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold),
        )
        Spacer(Modifier.height(6.dp))
        if (atual != null) {
            val falta = ((atual.stop - agora) / 60_000).coerceAtLeast(0)
            Text(
                "${horaFmt.format(Date(atual.start))}–${horaFmt.format(Date(atual.stop))}  ·  " +
                    if (falta >= 60) "falta ${falta / 60} h ${falta % 60} min" else "falta $falta min",
                color = W4.TextSecondary, fontSize = 13.sp, maxLines = 1,
            )
            Spacer(Modifier.height(10.dp))
            BarraProgresso((agora - atual.start).toFloat() / (atual.stop - atual.start).coerceAtLeast(1), Modifier.fillMaxWidth())
            atual.desc?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = W4.TextSecondary, fontSize = 13.5.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text(e.group.ifBlank { "Sem guia de programação" }, color = W4.TextSecondary, fontSize = 13.sp)
        }
        if (seguintes.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("A SEGUIR", color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            seguintes.forEach { p ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Text(horaFmt.format(Date(p.start)), Modifier.width(52.dp), color = W4.TextMuted, fontSize = 13.5.sp)
                    Text(p.title, color = W4.TextSecondary, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
