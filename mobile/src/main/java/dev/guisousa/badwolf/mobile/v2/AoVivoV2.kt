package dev.guisousa.badwolf.mobile.v2

import android.widget.Toast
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.badwolf.mobile.data.Programme
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.badwolf.mobile.ui.Nav
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/*
 * Tela Ao vivo do app Beta no visual do W4LLE (TvSectionBeta.jsx no celular):
 * cabeçalho com selo AO VIVO e relógio, campo rápido para procurar em todos os canais,
 * chips de categorias (Recentes, Minha lista e grupos do catálogo) e cartões com
 * spotlight no logo, programa atual, barrinha de progresso em ciano e próximo programa.
 */

private const val ABA_RECENTES = "Recentes"
private const val ABA_FAVORITOS = "Minha lista"

private val HORA_FMT = SimpleDateFormat("HH:mm", Locale.US)

@Composable
fun AoVivoV2(nav: Nav, onSearch: () -> Unit, onConta: () -> Unit) {
    val context = LocalContext.current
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
    val opcoes = remember(lib.version, recentLive.isNotEmpty(), favLive.isNotEmpty()) {
        listOfNotNull(
            ABA_RECENTES.takeIf { recentLive.isNotEmpty() },
            ABA_FAVORITOS.takeIf { favLive.isNotEmpty() },
        ) + lib.liveGroups.map { it.name }
    }

    var grupo by rememberSaveable { mutableStateOf<String?>(null) }
    var filtro by rememberSaveable { mutableStateOf("") }
    var focado by remember { mutableStateOf(false) }
    val atual = grupo?.takeIf { it in opcoes } ?: opcoes.firstOrNull()
    val termo = filtro.trim()
    val filtrando = termo.isNotEmpty()

    // atualiza o relógio e a barra de progresso do EPG a cada minuto
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            agora = System.currentTimeMillis()
        }
    }

    val canais by produceState<List<Entry>?>(null, atual, termo, lib.version, recents, favLive) {
        if (filtrando) {
            delay(180)
            value = Repository.searchLive(termo)
        } else {
            value = when (atual) {
                null -> emptyList()
                ABA_RECENTES -> recentLive
                ABA_FAVORITOS -> favLive
                else -> Repository.entries(ContentType.LIVE, atual)
            }
        }
    }

    val lista = rememberLazyListState()
    val opacidadeTopo by remember {
        derivedStateOf { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 240f).coerceIn(0f, 1f) }
    }

    val alternarFavorito: (Entry) -> Unit = { e ->
        val ligado = Repository.toggleFavorite(e.url)
        Toast.makeText(context, if (ligado) "Adicionado à Minha lista" else "Removido da Minha lista", Toast.LENGTH_SHORT).show()
    }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(
            state = lista,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 36.dp),
        ) {
            // Cabeçalho: "Ao vivo" + selo AO VIVO + relógio
            item("cabecalho") {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 66.dp, bottom = 14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Ao vivo", color = W4.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp, modifier = Modifier.weight(1f),
                        )
                        SeloAoVivo()
                        Spacer(Modifier.width(10.dp))
                        Text(
                            HORA_FMT.format(Date(agora)), color = W4.TextSecondary,
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    // campo rápido de filtro em pílula (.field rounded-full do TvSectionBeta)
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).clip(W4.Pill)
                            .background(Color.White.copy(alpha = if (focado) 0.10f else 0.06f))
                            .border(1.dp, if (focado) W4.BorderStrong else W4.Border, W4.Pill)
                            .padding(start = 16.dp, end = 8.dp),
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
                                Modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                    .clickable { filtro = "" },
                                contentAlignment = Alignment.Center,
                            ) { LucideIcon(Lucide.X, W4.TextSecondary, size = 14.dp, descricao = "Limpar filtro") }
                        }
                    }
                }
            }

            // Catálogo ainda carregando ou sem canais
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

            // Chips das categorias (escondidos enquanto filtra pelo nome)
            if (!filtrando && opcoes.isNotEmpty()) {
                item("chips") {
                    ChipsCategorias(opcoes, atual) { escolhida ->
                        grupo = escolhida
                        scope.launch { lista.scrollToItem(0) }
                    }
                }
            }

            // Título da seção + contagem
            item("secao") {
                val n = canais?.size
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    if (filtrando) {
                        Text(
                            "${n ?: 0} resultado${if (n == 1) "" else "s"} para \"$termo\"",
                            color = W4.TextMuted, fontSize = 13.sp,
                        )
                    } else if (atual != null) {
                        Text(
                            atual, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (n != null) {
                            Spacer(Modifier.width(8.dp))
                            Text("$n", color = W4.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            val l = canais
            when {
                l == null -> items(6, key = { "sk$it" }) {
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
                            .height(82.dp).clip(W4.RadiusLg).background(W4.Surface),
                    )
                }
                l.isEmpty() -> item("vazio") {
                    PainelAvisoAoVivo(
                        icone = if (filtrando) Lucide.Search else Lucide.Tv,
                        titulo = "Nenhum canal encontrado",
                        detalhe = if (filtrando) "Tente outro nome ou confira a grafia." else "Não há canais nesta categoria.",
                    )
                }
                else -> itemsIndexed(l, key = { i, e -> "${e.url}#$i" }) { i, e ->
                    CartaoCanalV2(
                        e = e,
                        numero = i + 1,
                        passando = epg.current(e, agora),
                        proximo = epg.next(e, agora),
                        agora = agora,
                        favorito = e.url in favs,
                        onFavorito = { alternarFavorito(e) },
                        onClick = {
                            keyboard?.hide()
                            if (filtrando || atual == ABA_RECENTES || atual == ABA_FAVORITOS) {
                                PlaybackQueue.start(context, l, i)
                            } else {
                                PlaybackQueue.startLoadingGroup(context, l, i) { Repository.entries(ContentType.LIVE, atual) }
                            }
                        },
                    )
                }
            }
        }

        Topo(opacidadeTopo, onSearch, onConta)
    }
}

// =====================================================================================================================
// Componentes do Ao vivo
// =====================================================================================================================

/** Selo "AO VIVO" sólido com pontinho branco pulsando (sem brilho colorido, igual ao TvSectionBeta). */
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
private fun ChipsCategorias(opcoes: List<String>, ativa: String?, onSelect: (String) -> Unit) {
    val estado = rememberLazyListState()
    LaunchedEffect(ativa) {
        val i = opcoes.indexOf(ativa).coerceAtLeast(0)
        val tela = estado.layoutInfo.viewportSize.width
        estado.animateScrollToItem(i, -(tela / 3))
    }
    LazyRow(
        state = estado,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 14.dp),
    ) {
        itemsIndexed(opcoes, key = { _, nome -> nome }) { _, nome ->
            val sel = nome == ativa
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
                    .padding(horizontal = 15.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icone?.let { LucideIcon(it, cor, size = 13.dp); Spacer(Modifier.width(6.dp)) }
                Text(nome, color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CartaoCanalV2(
    e: Entry,
    numero: Int,
    passando: Programme?,
    proximo: Programme?,
    agora: Long,
    favorito: Boolean,
    onFavorito: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(W4.RadiusLg).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusLg)
            .combinedClickable(onClick = onClick, onLongClick = onFavorito)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // caixa do logo com spotlight radial sutil, igual ao renderChannelCard do W4LLE
        Box(
            Modifier.size(92.dp, 62.dp).clip(W4.RadiusMd)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.55f)),
                        center = Offset(130f, 38f),
                        radius = 190f,
                    ),
                )
                .border(1.dp, W4.Border, W4.RadiusMd),
            contentAlignment = Alignment.Center,
        ) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(
                    e.logo, e.name, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                )
            } else {
                Text(
                    e.name.trim().take(3).uppercase(),
                    color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp,
                    modifier = Modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (passando != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(7.dp)
                        .clip(CircleShape).background(W4.Live),
                )
            }
        }

        Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$numero", color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(end = 6.dp),
                )
                Text(
                    e.name, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }

            when {
                passando != null -> {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        passando.title, color = W4.TextSecondary, fontSize = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    val duracao = (passando.stop - passando.start).coerceAtLeast(1L)
                    val pct = ((agora - passando.start).toFloat() / duracao).coerceIn(0f, 1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // linha fina de progresso em cyan (um dos 2 usos permitidos do cyan)
                        Box(Modifier.weight(1f).height(3.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.12f))) {
                            Box(Modifier.fillMaxWidth(pct).fillMaxHeight().background(W4.Brand))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("até ${HORA_FMT.format(Date(passando.stop))}", color = W4.TextMuted, fontSize = 11.sp)
                    }
                    if (proximo != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "A seguir: ${HORA_FMT.format(Date(proximo.start))} · ${proximo.title}",
                            color = W4.TextMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                proximo != null -> {
                    Spacer(Modifier.height(4.dp))
                    val dia = if (mesmoDia(proximo.start, agora)) "Hoje" else "Amanhã"
                    Text(
                        "$dia · ${HORA_FMT.format(Date(proximo.start))}",
                        color = W4.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        proximo.title, color = W4.TextMuted, fontSize = 12.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        e.quality?.takeIf { it.isNotBlank() } ?: "Sem guia disponível",
                        color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // botão discreto de salvar/remover da Minha lista (sem cyan: branco neutro quando ativo)
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(if (favorito) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
                .border(1.dp, if (favorito) W4.BorderStrong else W4.Border, CircleShape)
                .clickable(onClick = onFavorito),
            contentAlignment = Alignment.Center,
        ) {
            LucideIcon(
                Lucide.Bookmark,
                tint = if (favorito) W4.Text else W4.TextMuted,
                size = 16.dp,
                preenchido = favorito,
                descricao = if (favorito) "Remover da Minha lista" else "Adicionar à Minha lista",
            )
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
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(icone, W4.TextMuted, size = 24.dp) }
        Spacer(Modifier.height(14.dp))
        Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(detalhe, color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
