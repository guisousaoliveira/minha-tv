package dev.guisousa.badwolf.mobile.v2

import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.R
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.EpgData
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.badwolf.mobile.data.Programme
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.player.MotorAoVivo
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.badwolf.mobile.player.PlayerHttp
import dev.guisousa.badwolf.mobile.player.StableRedirectDataSource
import dev.guisousa.badwolf.mobile.player.WebPlayerActivity
import dev.guisousa.badwolf.mobile.ui.Nav
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/*
 * Tela Ao vivo do app Beta igual ao TvSectionBeta.jsx do W4LLE no celular:
 * em cima fica o player de prévia fixo (com barra de fonte/mudo/tela cheia e estado "Aguardando sinal")
 * e embaixo rola a lista de canais com cabeçalho AO VIVO + relógio, busca rápida, chips de atalho por grupo
 * e fileiras horizontais de cartões de 164dp destacando o canal que está tocando.
 */

private const val ABA_RECENTES = "Recentes"
private const val ABA_FAVORITOS = "Minha lista"

private val HORA_FMT = SimpleDateFormat("HH:mm", Locale.US)

private class GrupoExibido(val nome: String, val canais: List<Entry>)

@OptIn(UnstableApi::class)
@Composable
fun AoVivoV2(nav: Nav, onSearch: () -> Unit, onConta: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val lib by Repository.library.collectAsState()
    val carregandoCatalogo by Repository.isLoading.collectAsState()
    val favs by Repository.favorites.collectAsState()
    val recents by LocalStore.recentsVersion.collectAsState()
    val epg by Repository.epg.collectAsState()

    val recentLive = remember(recents, lib.version) { Repository.recentLive() }
    val favLive by produceState(emptyList<Entry>(), favs, lib.version) {
        value = Repository.favoriteEntries().filter { it.type == ContentType.LIVE }
    }
    val gruposBase = remember(lib.version, recentLive.isNotEmpty(), favLive.isNotEmpty()) {
        listOfNotNull(
            ABA_RECENTES.takeIf { recentLive.isNotEmpty() },
            ABA_FAVORITOS.takeIf { favLive.isNotEmpty() },
        ) + lib.liveGroups.map { it.name }
    }

    var filtro by rememberSaveable { mutableStateOf("") }
    var focado by remember { mutableStateOf(false) }
    var chipAtivo by rememberSaveable { mutableStateOf<String?>(null) }
    val termo = filtro.trim()
    val filtrando = termo.isNotEmpty()

    // estado do player de prévia no topo
    // quem toca é o MotorAoVivo: o mesmo player passa para a tela cheia e volta, sem reconectar
    val motor = MotorAoVivo
    val canalAtual = motor.canal
    val fontes = motor.fontes
    val fonteIdx = motor.fonteIdx
    val carregandoSinal = motor.carregando
    val erroSinal = motor.erro
    val mudo = motor.mudo
    val pausado = motor.pausado
    // controles da prévia: aparecem com um toque e somem sozinhos em 3 s (pausado, ficam na tela)
    var controles by remember { mutableStateOf(false) }
    var toqueControles by remember { mutableIntStateOf(0) }
    LaunchedEffect(controles, pausado, toqueControles) {
        if (controles && !pausado) {
            delay(3_000)
            controles = false
        }
    }
    var filaAtual by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var indiceAtual by remember { mutableIntStateOf(0) }
    var grupoAtual by remember { mutableStateOf<String?>(null) }

    // atualiza relógio e progresso do EPG a cada minuto
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            agora = System.currentTimeMillis()
        }
    }

    // a prévia solta a conexão quando a aba some ou o app vai para o fundo, e retoma ao voltar
    val exo = remember(motor.versaoPlayer) { motor.player(context) }
    DisposableEffect(lifecycleOwner) {
        val lifeObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> motor.aoAparecer(context)
                Lifecycle.Event.ON_STOP -> motor.aoSumir()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifeObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifeObserver)
            motor.sair()
        }
    }

    val buscaResultados by produceState<List<GrupoExibido>?>(null, termo, lib.version) {
        if (!filtrando) {
            value = null
            return@produceState
        }
        delay(180)
        val encontrados = Repository.searchLive(termo)
        value = encontrados.groupBy { it.group.ifBlank { "Canais" } }
            .entries.map { (g, l) -> GrupoExibido(g, l) }
    }

    val selecionarCanal: (Entry, List<Entry>, Int, String?) -> Unit = { canal, fila, i, nomeGrupo ->
        keyboard?.hide()
        motor.tocar(context, canal)
        filaAtual = fila
        indiceAtual = i
        grupoAtual = nomeGrupo
    }

    val abrirTelaCheia = {
        val c = canalAtual
        if (c != null) {
            motor.prepararTelaCheia()
            val fila = filaAtual.ifEmpty { listOf(c) }
            val i = indiceAtual.coerceIn(0, fila.lastIndex)
            val g = grupoAtual
            if (g != null && g != ABA_RECENTES && g != ABA_FAVORITOS && !filtrando) {
                PlaybackQueue.startLoadingGroup(context, fila, i) { Repository.entries(ContentType.LIVE, g) }
            } else {
                PlaybackQueue.start(context, fila, i)
            }
        }
    }

    val alternarFavorito: (Entry) -> Unit = { e ->
        val ligado = Repository.toggleFavorite(e.url)
        Toast.makeText(context, if (ligado) "Adicionado à Minha lista" else "Removido da Minha lista", Toast.LENGTH_SHORT).show()
    }

    val lista = rememberLazyListState()
    val chipSelecionado = chipAtivo?.takeIf { it in gruposBase } ?: gruposBase.firstOrNull()

    Column(Modifier.fillMaxSize().background(W4.Bg)) {
        // =========================================================================================================
        // TOPO: Barra do player + Prévia ao vivo (order-1 do TvSectionBeta no celular)
        // =========================================================================================================
        Column(Modifier.fillMaxWidth().background(W4.BgDeep).statusBarsPadding()) {
            // Barra fina acima do vídeo (fonte + controles + tela cheia)
            Row(
                Modifier.fillMaxWidth().height(50.dp).background(W4.Bg.copy(alpha = 0.96f))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val c = canalAtual
                if (c != null) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            c.name, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        epg.current(c, agora)?.let { prog ->
                            Text(
                                prog.title, color = W4.TextMuted, fontSize = 11.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (fontes.size > 1) {
                        Box(
                            Modifier.height(32.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, W4.Border, W4.Pill)
                                .clickable { motor.trocarFonte() }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Fonte ${fonteIdx + 1}/${fontes.size}",
                                color = W4.Text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    BotaoPlayerTopo(if (mudo) Lucide.VolumeX else Lucide.Volume2, if (mudo) "Ativar som" else "Mudo") { motor.alternarMudo() }
                    val eFav = c.url in favs
                    BotaoPlayerTopo(Lucide.Bookmark, if (eFav) "Remover da Minha lista" else "Adicionar à Minha lista", preenchido = eFav) {
                        alternarFavorito(c)
                    }
                    BotaoPlayerTopo(Lucide.Maximize, "Tela cheia", onClick = abrirTelaCheia)
                } else {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(R.drawable.logo_lobo_vazado, null, Modifier.size(26.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("BAD WOLF", color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
                    }
                    BotaoPlayerTopo(Lucide.Search, "Buscar", onClick = onSearch)
                    BotaoPlayerTopo(Lucide.User, "Conta e ajustes", onClick = onConta)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))

            // Área de vídeo 16:9 (ou "Aguardando sinal" quando nenhum canal foi escolhido)
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(W4.BgDeep)) {
                if (canalAtual == null) {
                    AguardandoSinal()
                } else {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exo
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            }
                        },
                        // na tela cheia a imagem vai para lá; ao voltar, a prévia reconecta a imagem no mesmo player
                        update = { view ->
                            val alvo = if (motor.naTelaCheia) null else exo
                            if (view.player !== alvo) view.player = alvo
                        },
                        // toque no vídeo mostra/esconde os controles (como no YouTube); pausar é no botão do meio
                        modifier = Modifier.fillMaxSize().clickable {
                            controles = !controles
                            toqueControles++
                        },
                    )
                    if (carregandoSinal) {
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Girando(W4.Text, tamanho = 28.dp)
                                Spacer(Modifier.height(8.dp))
                                Text("Carregando sinal…", color = W4.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    } else if (erroSinal != null) {
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                                Text(erroSinal!!, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(10.dp))
                                BotaoVidro("Tentar de novo", Lucide.RefreshCw) { motor.tentarDeNovo(context) }
                            }
                        }
                    } else {
                        ControlesPrevia(
                            visivel = controles || pausado,
                            pausado = pausado,
                            mudo = mudo,
                            onEsconder = { if (!pausado) controles = false },
                            onPausa = { motor.alternarPausa(); toqueControles++ },
                            onMudo = { motor.alternarMudo(); toqueControles++ },
                            onTelaCheia = { controles = false; abrirTelaCheia() },
                        )
                    }
                    // selo AO VIVO discreto no canto superior esquerdo do vídeo
                    Box(Modifier.align(Alignment.TopStart).padding(10.dp)) {
                        SeloAoVivoCompacto()
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
            canalAtual?.let { c ->
                val daWeb = remember(c.name) { fontesDoCanal(c.name).size }
                if (daWeb > 0) FaixaPelaWeb(daWeb) { WebPlayerActivity.abrirCanal(context, c.name) }
            }
        }

        // =========================================================================================================
        // EMBAIXO: Cabeçalho AO VIVO + busca + chips de atalho + carrosséis horizontais de 164dp (order-2)
        // =========================================================================================================
        LazyColumn(
            state = lista,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            // Cabeçalho: "Ao vivo" + selo AO VIVO + relógio + campo de busca
            item("topo_lista") {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Ao vivo", color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f),
                        )
                        SeloAoVivo()
                        Spacer(Modifier.width(10.dp))
                        Text(HORA_FMT.format(Date(agora)), color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().height(42.dp).clip(W4.Pill)
                            .background(Color.White.copy(alpha = if (focado) 0.10f else 0.06f))
                            .border(1.dp, if (focado) W4.BorderStrong else W4.Border, W4.Pill)
                            .padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LucideIcon(Lucide.Search, W4.TextMuted, size = 16.dp)
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (filtro.isEmpty()) {
                                Text(
                                    "Procurar em todos os canais...", color = W4.TextMuted,
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = filtro,
                                onValueChange = { filtro = it },
                                singleLine = true,
                                textStyle = TextStyle(color = W4.Text, fontSize = 14.sp, fontFamily = W4.Inter),
                                cursorBrush = SolidColor(W4.Action),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                                modifier = Modifier.fillMaxWidth().onFocusChanged { focado = it.isFocused },
                            )
                        }
                        if (filtro.isNotEmpty()) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                    .clickable { filtro = "" },
                                contentAlignment = Alignment.Center,
                            ) { LucideIcon(Lucide.X, W4.TextSecondary, size = 14.dp, descricao = "Limpar filtro") }
                        }
                    }
                }
            }

            if (lib.liveGroups.isEmpty() && !filtrando) {
                item("sem_catalogo") {
                    PainelAvisoAoVivo(
                        icone = Lucide.Radio,
                        titulo = if (carregandoCatalogo) "Carregando canais..." else "Nenhum canal disponível agora",
                        detalhe = if (carregandoCatalogo) "Buscando a lista de TV ao vivo." else "Confira sua conexão ou tente novamente em instantes.",
                    )
                }
                return@LazyColumn
            }

            // Atalhos para cada grupo (scroll suave até a fileira, como o scrollToGroup do TvSectionBeta)
            if (!filtrando && gruposBase.isNotEmpty()) {
                item("chips_grupos") {
                    ChipsAtalhoGrupos(gruposBase, chipSelecionado) { escolhido ->
                        chipAtivo = escolhido
                        val idx = gruposBase.indexOf(escolhido)
                        if (idx >= 0) {
                            // 2 itens antes dos grupos: "topo_lista" e "chips_grupos"
                            scope.launch { lista.animateScrollToItem(idx + 2) }
                        }
                    }
                }
            }

            if (filtrando) {
                val res = buscaResultados
                if (res == null) {
                    item("buscando") {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(3) { Box(Modifier.width(164.dp).height(136.dp).clip(W4.RadiusLg).background(W4.Surface)) }
                        }
                    }
                } else if (res.isEmpty()) {
                    item("vazio_busca") {
                        PainelAvisoAoVivo(
                            icone = Lucide.Search,
                            titulo = "Nenhum canal encontrado",
                            detalhe = "Tente outro nome ou confira a grafia.",
                        )
                    }
                } else {
                    val total = res.sumOf { it.canais.size }
                    item("contagem_busca") {
                        Text(
                            "$total resultado${if (total == 1) "" else "s"} para \"$termo\"",
                            color = W4.TextMuted, fontSize = 13.sp,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        )
                    }
                    res.forEach { g ->
                        item("busca:${g.nome}") {
                            FileiraCanaisW4(
                                titulo = g.nome,
                                canais = g.canais,
                                tocandoUrl = canalAtual?.url,
                                favs = favs,
                                epg = epg,
                                agora = agora,
                                onTocar = { e, i -> selecionarCanal(e, g.canais, i, g.nome) },
                                onFavorito = alternarFavorito,
                            )
                        }
                    }
                }
            } else {
                // Fileiras horizontais por grupo (cada uma carrega seus canais sob demanda ao entrar na tela)
                gruposBase.forEach { nomeGrupo ->
                    item("grupo:$nomeGrupo") {
                        FileiraGrupoAoVivo(
                            nome = nomeGrupo,
                            recentes = recentLive,
                            favoritos = favLive,
                            versaoLib = lib.version,
                            tocandoUrl = canalAtual?.url,
                            favs = favs,
                            epg = epg,
                            agora = agora,
                            onTocar = { e, fila, i -> selecionarCanal(e, fila, i, nomeGrupo) },
                            onFavorito = alternarFavorito,
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================================================================
// Prévia: "Aguardando sinal" e botões da barra do player
// =====================================================================================================================

/** O mesmo canal no player de outro site, para quando as fontes do app não abrem. Só nos canais que têm. */
@Composable
private fun FaixaPelaWeb(fontes: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).background(W4.Surface).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Globe, W4.Text, size = 16.dp)
        Spacer(Modifier.width(10.dp))
        Text("Assistir pela web", Modifier.weight(1f), color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("$fontes fonte${if (fontes > 1) "s" else ""}", color = W4.TextMuted, fontSize = 12.sp)
        Spacer(Modifier.width(4.dp))
        LucideIcon(Lucide.ChevronRight, W4.TextMuted, size = 16.dp)
    }
}

/** Estado inicial do player igual ao TvSectionBeta.jsx (fundo radial suave + ícone TV + "Aguardando sinal"). */
@Composable
private fun AguardandoSinal() {
    val pulso by rememberInfiniteTransition(label = "espera").animateFloat(
        initialValue = 0.6f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "brilho",
    )
    val escala by rememberInfiniteTransition(label = "espera_s").animateFloat(
        initialValue = 1f, targetValue = 1.14f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "escala",
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(colors = listOf(Color(0xFF15161B), W4.Bg)),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(160.dp)
                .graphicsLayer { scaleX = escala; scaleY = escala; alpha = pulso }
                .background(Brush.radialGradient(colors = listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)), CircleShape),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(64.dp).clip(W4.RadiusLg).background(W4.Surface)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), W4.RadiusLg),
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.Tv, W4.TextSecondary, size = 30.dp, traco = 1.8f) }
            Spacer(Modifier.height(10.dp))
            Text("Aguardando sinal", color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            Spacer(Modifier.height(2.dp))
            Text("Selecione um canal na lista abaixo", color = W4.TextMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BotaoPlayerTopo(icone: List<String>, descricao: String, preenchido: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, W4.Border, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, W4.Text, size = 16.dp, preenchido = preenchido, descricao = descricao) }
}

// =====================================================================================================================
// Fileiras horizontais e cartão 164dp (renderChannelCard do TvSectionBeta.jsx)
// =====================================================================================================================

@Composable
private fun FileiraGrupoAoVivo(
    nome: String,
    recentes: List<Entry>,
    favoritos: List<Entry>,
    versaoLib: Long,
    tocandoUrl: String?,
    favs: Set<String>,
    epg: EpgData,
    agora: Long,
    onTocar: (Entry, List<Entry>, Int) -> Unit,
    onFavorito: (Entry) -> Unit,
) {
    val canais by produceState<List<Entry>?>(null, nome, versaoLib, recentes, favoritos) {
        value = when (nome) {
            ABA_RECENTES -> recentes
            ABA_FAVORITOS -> favoritos
            else -> Repository.entries(ContentType.LIVE, nome)
        }
    }
    val l = canais
    if (l != null && l.isEmpty()) return
    if (l == null) {
        Column(Modifier.padding(bottom = 20.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
                Text(nome, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) { Box(Modifier.width(164.dp).height(136.dp).clip(W4.RadiusLg).background(W4.Surface)) }
            }
        }
        return
    }
    FileiraCanaisW4(
        titulo = nome,
        canais = l,
        tocandoUrl = tocandoUrl,
        favs = favs,
        epg = epg,
        agora = agora,
        onTocar = { e, i -> onTocar(e, l, i) },
        onFavorito = onFavorito,
    )
}

@Composable
private fun FileiraCanaisW4(
    titulo: String,
    canais: List<Entry>,
    tocandoUrl: String?,
    favs: Set<String>,
    epg: EpgData,
    agora: Long,
    onTocar: (Entry, Int) -> Unit,
    onFavorito: (Entry) -> Unit,
) {
    Column(Modifier.padding(bottom = 22.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                titulo, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text("${canais.size}", color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(canais, key = { i, e -> "${e.url}#$i" }) { i, e ->
                CartaoCanalCarrossel(
                    e = e,
                    passando = epg.current(e, agora),
                    proximo = epg.next(e, agora),
                    agora = agora,
                    tocando = e.url == tocandoUrl,
                    favorito = e.url in favs,
                    onClick = { onTocar(e, i) },
                    onLongClick = { onFavorito(e) },
                )
            }
        }
    }
}

/** Cartão de 164dp do TvSectionBeta.jsx: spotlight no logo, selo AO VIVO quando tocando, nome, EPG e barra ciano. */
@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CartaoCanalCarrossel(
    e: Entry,
    passando: Programme?,
    proximo: Programme?,
    agora: Long,
    tocando: Boolean,
    favorito: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        Modifier.width(164.dp).clip(W4.RadiusLg)
            .background(if (tocando) W4.SurfaceRaised else W4.Surface)
            .border(
                width = if (tocando) 2.dp else 1.dp,
                color = if (tocando) W4.Text else Color.White.copy(alpha = 0.06f),
                shape = W4.RadiusLg,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(W4.RadiusMd)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.55f)),
                        center = Offset(180f, 36f),
                        radius = 220f,
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
            } else {
                Text(
                    e.name.trim().take(3).uppercase(),
                    color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (tocando) {
                Text(
                    "AO VIVO", color = W4.Text, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(W4.Pill)
                        .background(W4.Live).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            } else if (favorito) {
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) {
                    LucideIcon(Lucide.Bookmark, W4.TextSecondary, size = 12.dp, preenchido = true)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            e.name, color = W4.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(3.dp))
        when {
            passando != null -> {
                Text(
                    passando.title, color = W4.TextSecondary, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                val dur = (passando.stop - passando.start).coerceAtLeast(1L)
                val pct = ((agora - passando.start).toFloat() / dur).coerceIn(0f, 1f)
                // barrinha de progresso em ciano (um dos 2 lugares permitidos do ciano)
                Box(Modifier.fillMaxWidth().height(3.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.12f))) {
                    Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(W4.Brand))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    proximo?.let { "A seguir: ${it.title}" } ?: "Até ${HORA_FMT.format(Date(passando.stop))}",
                    color = W4.TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            proximo != null -> {
                val dia = if (mesmoDia(proximo.start, agora)) "Hoje" else "Amanhã"
                Text(
                    "$dia · ${HORA_FMT.format(Date(proximo.start))}",
                    color = W4.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    proximo.title, color = W4.TextMuted, fontSize = 11.5.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp,
                )
            }
            else -> {
                Text(
                    e.quality?.takeIf { it.isNotBlank() } ?: "Sem guia disponível",
                    color = W4.TextMuted, fontSize = 11.sp, fontStyle = FontStyle.Italic,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun SeloAoVivo() {
    val pulso by rememberInfiniteTransition(label = "vivo").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulso",
    )
    Row(
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.92f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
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
        Modifier.clip(W4.Pill).background(W4.Live.copy(alpha = 0.9f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
        Text("AO VIVO", color = W4.Text, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

@Composable
private fun ChipsAtalhoGrupos(opcoes: List<String>, ativo: String?, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 16.dp),
    ) {
        itemsIndexed(opcoes, key = { _, nome -> nome }) { _, nome ->
            val sel = nome == ativo
            val cor = if (sel) W4.OnAction else W4.TextSecondary
            val icone = when (nome) {
                ABA_RECENTES -> Lucide.History
                ABA_FAVORITOS -> Lucide.Bookmark
                else -> null
            }
            Row(
                Modifier.clip(W4.Pill)
                    .background(if (sel) W4.Action else Color.White.copy(alpha = 0.06f))
                    .border(1.dp, if (sel) W4.Action else W4.Border, W4.Pill)
                    .clickable { onSelect(nome) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icone?.let { LucideIcon(it, cor, size = 13.dp); Spacer(Modifier.width(5.dp)) }
                Text(nome, color = cor, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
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
private fun PainelAvisoAoVivo(icone: List<String>, titulo: String, detalhe: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(icone, W4.TextMuted, size = 22.dp) }
        Spacer(Modifier.height(12.dp))
        Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/**
 * Controles por cima da prévia, no jeito do YouTube: um toque no vídeo mostra, outro toque (ou 3 s parado) esconde.
 * Botão grande de pausar/continuar no meio; som e tela cheia nos cantos de baixo.
 */
@Composable
private fun ControlesPrevia(
    visivel: Boolean,
    pausado: Boolean,
    mudo: Boolean,
    onEsconder: () -> Unit,
    onPausa: () -> Unit,
    onMudo: () -> Unit,
    onTelaCheia: () -> Unit,
) {
    AnimatedVisibility(visivel, enter = fadeIn(tween(150)), exit = fadeOut(tween(250)), modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onEsconder),
        ) {
            Box(
                Modifier.align(Alignment.Center).size(58.dp).clip(CircleShape).background(W4.Glass)
                    .border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = onPausa),
                contentAlignment = Alignment.Center,
            ) {
                LucideIcon(
                    if (pausado) Lucide.Play else Lucide.Pause, W4.Text, size = 24.dp, preenchido = true,
                    descricao = if (pausado) "Continuar" else "Pausar",
                )
            }
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotaoCantoPrevia(if (mudo) Lucide.VolumeX else Lucide.Volume2, if (mudo) "Ativar som" else "Mudo", onMudo)
                Spacer(Modifier.weight(1f))
                BotaoCantoPrevia(Lucide.Maximize, "Tela cheia", onTelaCheia)
            }
        }
    }
}

@Composable
private fun BotaoCantoPrevia(icone: List<String>, descricao: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, W4.Text, size = 20.dp, descricao = descricao) }
}
