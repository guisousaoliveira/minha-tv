@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.guisousa.minhatv.ui

import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.data.Updater
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var autoplayDone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repository.init(this)
        autoplayDone = savedInstanceState != null
        setContent { MinhaTvTheme { AppRoot(::maybeAutoplay) } }
    }

    private var resumedOnce = false

    override fun onResume() {
        super.onResume()
        // voltou do player: devolve o foco ao item que estava selecionado
        if (resumedOnce) FocusMemory.restore.intValue++
        resumedOnce = true
        Repository.refreshIfChanged()
        checkUpdate(force = false)
    }

    /** Confere atualização do app (no máximo a cada 3 horas, ou na hora se [force]). */
    fun checkUpdate(force: Boolean) {
        val prefs = getSharedPreferences("minhatv", MODE_PRIVATE)
        val last = prefs.getLong("last_update_check", 0)
        if (!force && System.currentTimeMillis() - last < 3 * 3_600_000L) return
        prefs.edit().putLong("last_update_check", System.currentTimeMillis()).apply()
        lifecycleScope.launch {
            val r = Updater.check()
            if (r != null && !isFinishing) Updater.offer(this@MainActivity, r) { block -> lifecycleScope.launch { block() } }
            else if (force) Toast.makeText(this@MainActivity, "Você já está na versão mais nova (${Updater.currentName}).", Toast.LENGTH_SHORT).show()
        }
    }

    /** Se ligado nos ajustes, abre direto no último canal assistido. */
    private fun maybeAutoplay() {
        if (autoplayDone) return
        autoplayDone = true
        if (!Repository.autoplayLast) return
        lifecycleScope.launch {
            val (list, i) = Repository.lastChannelQueue() ?: return@launch
            PlaybackQueue.start(this@MainActivity, list, i)
        }
    }
}

enum class Tab(val title: String) {
    HOME("Início"), LIVE("Ao vivo"), EVENTS("Eventos"), MOVIES("Filmes"), SERIES("Séries"), MYLIST("Minha lista"), SEARCH("Buscar"), SETTINGS("Ajustes")
}

/** Telas abertas por cima das abas (voltar fecha a de cima). */
sealed class Detail {
    data class OfShow(val show: Show) : Detail()
    data class OfMovie(val entry: dev.guisousa.minhatv.data.Entry) : Detail()
    data class Category(val type: ContentType, val group: String) : Detail()
    /** Título do catálogo do TMDB que não temos (Detalhes com Fenix ou QR Code para o site). */
    data class OfTmdb(val item: dev.guisousa.minhatv.core.TmdbCore.Item) : Detail()
}

/** Lê o status sozinho: assim só este texto se redesenha durante a importação, não a tela toda. */
@Composable
private fun StatusText() {
    val status by Repository.status.collectAsState()
    androidx.compose.animation.AnimatedVisibility(
        visible = status != null,
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut(),
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Palette.Surface).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spinner(12.dp)
            Spacer(Modifier.width(8.dp))
            Text(status.orEmpty(), fontSize = 14.sp, color = Palette.TextDim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 280.dp))
        }
    }
}

@Composable
fun AppRoot(onLoaded: () -> Unit) {
    val context = LocalContext.current
    val loading by Repository.isLoading.collectAsState()
    val library by Repository.library.collectAsState()
    val status by Repository.status.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // telas abertas por cima: guardadas mesmo se o Android fechar o app no fundo enquanto o vídeo toca
    val stack = rememberSaveable(saver = detailSaver) { mutableStateListOf<Detail>() }
    val tabRequesters = remember { Tab.entries.map { FocusRequester() } }
    val firstTab = tabRequesters[0]
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    // o foco está no menu do topo? (VOLTAR nas fileiras sobe para o menu; no menu, sai)
    var topFocused by remember { mutableStateOf(false) }
    // aba com o foco agora (trocar de tela depois de parar um pouco nela)
    var focusedTab by remember { mutableStateOf<Int?>(null) }

    /** Abre a aba [i] (OK, foco parado ou ▼): fecha as telas por cima e esquece o cartão de antes. */
    fun openTab(i: Int) {
        if (tab != i) FocusMemory.last = null
        // já mexeu nas abas: o Início não puxa mais o foco para o primeiro cartão
        HomeFocus.done = true
        tab = i; stack.clear(); FocusMemory.clear()
    }
    /** Cada aba do menu: guarda quem está com o foco e trata o ▼. */
    fun tabModifier(i: Int): Modifier = Modifier.focusRequester(tabRequesters[i])
        .onFocusChanged { if (it.isFocused) focusedTab = i else if (focusedTab == i) focusedTab = null }
        // ▼ numa aba que ainda não abriu: abre na hora e desce para o conteúdo DELA
        // (sem isso o foco desceria para a tela antiga, que some em seguida)
        .onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && tab != i) {
                openTab(i)
                scope.launch {
                    delay(120) // espera a tela nova aparecer
                    // Busca: entra pela primeira tecla do teclado
                    val entrou = (i == Tab.SEARCH.ordinal && BuscaFocus.entrar?.invoke() == true) ||
                        (i == Tab.MYLIST.ordinal && ListaFocus.entrar?.invoke() == true) ||
                        (i == Tab.LIVE.ordinal && AoVivoFocus.entrar?.invoke() == true) ||
                        (i == Tab.EVENTS.ordinal && EventosFocus.entrar?.invoke() == true) ||
                        (i == Tab.SETTINGS.ordinal && AjustesFocus.entrar?.invoke() == true)
                    if (!entrou)
                        focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                }
                true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && i == Tab.HOME.ordinal && stack.isEmpty()) {
                HomeFocus.entrar?.invoke() == true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && stack.isEmpty() && (i == Tab.MOVIES.ordinal || i == Tab.SERIES.ordinal)) {
                // Filmes/Séries novos: mesma entrada do Início (topo da lista e foco no destaque)
                CatalogoFocus.entrar[i == Tab.SERIES.ordinal]?.invoke() == true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && stack.isEmpty() && i == Tab.SEARCH.ordinal) {
                BuscaFocus.entrar?.invoke() == true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && stack.isEmpty() && i == Tab.MYLIST.ordinal) {
                ListaFocus.entrar?.invoke() == true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && stack.isEmpty() && i == Tab.LIVE.ordinal) {
                // Ao vivo: ▼ vai para o canal da prévia (ou o primeiro), não para a lista de categorias
                AoVivoFocus.entrar?.invoke() == true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && stack.isEmpty() && i == Tab.EVENTS.ordinal) {
                EventosFocus.entrar?.invoke() == true
            } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && stack.isEmpty() && i == Tab.SETTINGS.ordinal) {
                // Ajustes: ▼ cai sempre na versão preferida (o ícone fica na ponta direita e o foco iria para qualquer lado)
                AjustesFocus.entrar?.invoke() == true
            } else false
        }
    // se o Início não tiver cartão para focar, o foco fica na aba
    androidx.compose.runtime.SideEffect { HomeFocus.fallback = { runCatching { tabRequesters[Tab.HOME.ordinal].requestFocus() } } }

    // Boas-vindas opcional na 1ª abertura (1 toque em OK pula e nunca mais aparece)
    var showWelcomeAuth by rememberSaveable { mutableStateOf(false) }
    var welcomeChecked by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(loading) {
        if (!loading) {
            onLoaded()
            if (!welcomeChecked) {
                welcomeChecked = true
                if (!dev.guisousa.minhatv.data.Conta.conectado && !dev.guisousa.minhatv.data.Conta.jaViuBoasVindas) {
                    showWelcomeAuth = true
                }
            }
            // o Início pega o foco no primeiro cartão (HomeScreen); nas outras abas, ou sem catálogo, fica na aba
            if (Tab.entries[tab] != Tab.HOME || Repository.library.value.isEmpty || HomeFocus.done) runCatching { tabRequesters[tab].requestFocus() }
        }
    }

    // A conta saiu sozinha: avisa uma vez, depois de carregar e nunca por cima das boas-vindas
    var entrarDeNovo by rememberSaveable { mutableStateOf(false) }
    val saiuSozinho by dev.guisousa.minhatv.data.Conta.saiuSozinho.collectAsState()
    LaunchedEffect(saiuSozinho, loading, showWelcomeAuth) {
        val nome = saiuSozinho ?: return@LaunchedEffect
        if (loading || showWelcomeAuth) return@LaunchedEffect
        avisarContaSaiu(context, nome, onEntrar = { entrarDeNovo = true }, onVisto = { dev.guisousa.minhatv.data.Conta.avisoVisto() })
    }

    // focou uma aba e ficou ~300 ms parado nela: troca a tela (sem precisar de OK)
    LaunchedEffect(focusedTab) {
        val f = focusedTab ?: return@LaunchedEffect
        if (f == tab) return@LaunchedEffect
        delay(300)
        if (focusedTab == f && f != tab) openTab(f)
    }

    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex); FocusMemory.pop() }
    // dentro da tela: VOLTAR sobe para a aba aberta; no menu: vai para o Início e, no Início, precisa apertar de novo para sair
    var lastBack by remember { mutableStateOf(0L) }
    BackHandler(enabled = stack.isEmpty()) {
        val now = System.currentTimeMillis()
        when {
            !topFocused -> runCatching { tabRequesters[tab].requestFocus() }
            tab != Tab.HOME.ordinal -> { openTab(Tab.HOME.ordinal); runCatching { firstTab.requestFocus() } }
            now - lastBack < 4000 -> (context as? android.app.Activity)?.finish()
            else -> {
                lastBack = now
                Toast.makeText(context, "Aperte VOLTAR de novo para sair", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val nav = Nav(
        openShow = { FocusMemory.push(); stack.add(Detail.OfShow(it)) },
        openMovie = { FocusMemory.push(); stack.add(Detail.OfMovie(it)) },
        openCategory = { type, group -> FocusMemory.push(); stack.add(Detail.Category(type, group)) },
        openTmdb = { FocusMemory.push(); stack.add(Detail.OfTmdb(it)) },
    )

    val top = stack.lastOrNull()
    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        Box(Modifier.fillMaxSize()) {
            // guarda o estado de cada tela (termo da busca, rolagem, temporada...) quando ela sai da frente,
            // para o Voltar devolver exatamente onde você estava
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            when {
                loading -> Box(Modifier.padding(top = TOP_BAR)) { Message("Carregando…") }
                library.isEmpty && Tab.entries[tab] != Tab.SETTINGS -> Box(Modifier.padding(top = TOP_BAR)) { Message(status ?: "Baixando o catálogo…") }
                else -> {
                // a aba continua montada (invisível e sem foco) por baixo dos detalhes: ao voltar,
                // a lista, a busca e a rolagem estão do mesmo jeito e o foco volta para o cartão
                androidx.compose.runtime.CompositionLocalProvider(LocalFocusEnabled provides (top == null)) {
                Box(Modifier.fillMaxSize().placedIf(top == null)) {
                // Início, Ao vivo, Filmes e Séries ficam montadas depois da primeira visita (invisíveis e sem foco):
                // voltar para elas é na hora, sem recarregar as fileiras nem as imagens
                val cur = Tab.entries[tab]
                val kept = remember { mutableSetOf<Tab>() }
                if (cur in KEEP) kept += cur
                Tab.entries.filter { it == cur || it in kept }.forEach { t ->
                    androidx.compose.runtime.key(t) {
                    val on = t == cur
                    androidx.compose.runtime.CompositionLocalProvider(LocalFocusEnabled provides (top == null && on)) {
                    // Início, Filmes, Séries e Ao vivo vão até o topo (o menu fica por cima); o resto começa abaixo do menu
                    Box(Modifier.fillMaxSize().placedIf(on).padding(top = if (t in FULL_BLEED) 0.dp else TOP_BAR)) {
                    holder.SaveableStateProvider("tab:${t.name}") { when (t) {
                        Tab.HOME -> HomeTv(library, nav)
                        Tab.LIVE -> AoVivoTv(library)
                        Tab.EVENTS -> EventosTv(library)
                        Tab.MOVIES -> CatalogoTv(library, serie = false, nav)
                        Tab.SERIES -> CatalogoTv(library, serie = true, nav)
                        Tab.MYLIST -> MinhaListaTv(library, nav)
                        Tab.SEARCH -> BuscaTv(library, nav)
                        Tab.SETTINGS -> AjustesTv()
                    } }
                    }
                    }
                    }
                }
                }
                }
                // as telas de baixo da pilha (ex.: a grade "Todos de A a Z" sob os detalhes) também continuam
                // montadas: ao voltar, a grade está na mesma rolagem e o foco volta para a capa que você abriu
                stack.forEachIndexed { i, d ->
                    androidx.compose.runtime.key(i, d) {
                        val isTop = i == stack.lastIndex
                        androidx.compose.runtime.CompositionLocalProvider(LocalFocusEnabled provides isTop) {
                            // Detalhes de filme/série vão até o topo (o fundo grande fica atrás do menu, como no Início)
                            Box(Modifier.fillMaxSize().placedIf(isTop).background(Palette.Background).padding(top = if (d is Detail.Category) TOP_BAR else 0.dp)) {
                                when (d) {
                                    is Detail.OfShow -> holder.SaveableStateProvider("show:${d.show.key}") { DetalhesSerieTv(d.show, nav) }
                                    is Detail.OfMovie -> holder.SaveableStateProvider("movie:${d.entry.url}") { DetalhesFilmeTv(d.entry, nav) }
                                    is Detail.Category -> holder.SaveableStateProvider("cat:${d.type}:${d.group}") { CategoryScreen(library, d.type, d.group, nav) }
                                    is Detail.OfTmdb -> holder.SaveableStateProvider("tmdb:${d.item.tipo}:${d.item.id}") { DetalhesTmdbTv(d.item, nav) }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                // o menu fica por cima da tela (o fundo do destaque passa por trás dele)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.92f), 0.6f to W4.Bg.copy(alpha = 0.6f), 1f to androidx.compose.ui.graphics.Color.Transparent))
                // subindo da tela para o menu, o foco cai na aba aberta (e não sempre no Início)
                .focusProperties { enter = { tabRequesters[tab] } }
                .onFocusChanged { topFocused = it.hasFocus }
                .focusGroup()
                .padding(start = 48.dp, end = 48.dp, top = 18.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BrandMark()
            Spacer(Modifier.width(28.dp))
            // abas numa pílula de vidro, como a barra do celular/Windows
            Row(
                Modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Tab.entries.forEachIndexed { i, t ->
                    if (t == Tab.SEARCH || t == Tab.SETTINGS) return@forEachIndexed
                    NavItem(
                        t.title,
                        selected = tab == i,
                        onClick = { openTab(i) },
                        modifier = tabModifier(i),
                        icon = when (t) {
                            Tab.HOME -> Lucide.House
                            Tab.LIVE -> Lucide.Tv
                            Tab.EVENTS -> Lucide.Trophy
                            Tab.MOVIES -> Lucide.Film
                            Tab.SERIES -> Lucide.Clapperboard
                            else -> Lucide.Bookmark
                        },
                    )
                }
            }
            // o aviso ocupa só o que sobra: com mais uma aba ele poderia empurrar a lupa e a engrenagem para fora
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { StatusText() }
            Spacer(Modifier.width(12.dp))
            // busca (lupa) e ajustes (engrenagem) como ícones, à direita
            IconNav(Lucide.Search, "Buscar", selected = Tab.entries[tab] == Tab.SEARCH, modifier = tabModifier(Tab.SEARCH.ordinal)) { openTab(Tab.SEARCH.ordinal) }
            Spacer(Modifier.width(8.dp))
            IconNav(Lucide.Settings, "Ajustes", selected = Tab.entries[tab] == Tab.SETTINGS, modifier = tabModifier(Tab.SETTINGS.ordinal)) { openTab(Tab.SETTINGS.ordinal) }
        }

        if (showWelcomeAuth) {
            EntrarDialog(onClose = { showWelcomeAuth = false }, boasVindas = true)
        }
        if (entrarDeNovo) EntrarDialog(onClose = { entrarDeNovo = false }, boasVindas = false)
    }
}

private val TOP_BAR = 64.dp
private val FULL_BLEED = setOf(Tab.HOME, Tab.LIVE, Tab.EVENTS, Tab.MOVIES, Tab.SERIES, Tab.MYLIST, Tab.SEARCH, Tab.SETTINGS)
/** Abas que ficam montadas depois da primeira visita (trocar de aba é na hora). */
private val KEEP = setOf(Tab.HOME, Tab.LIVE, Tab.MOVIES, Tab.SERIES, Tab.SEARCH)

/** Marca no canto do menu: lobo + BAD WOLF TV (TV no ciano do W4LLE). */
@Composable
private fun BrandMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(dev.guisousa.minhatv.R.drawable.logo_lobo), contentDescription = null,
            modifier = Modifier.size(30.dp),
        )
        Spacer(Modifier.width(10.dp))
        // marca como no celular/Windows: BAD WOLF em ExtraBold, sem o "TV" ciano
        Text("BAD WOLF", style = TextStyle(fontFamily = W4.Inter, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp), color = Palette.Text)
    }
}

private val detailJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

/** Guarda a pilha de telas como texto (sobrevive se o Android recriar a tela do app). */
private val detailSaver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Detail>, String>(
    save = { list ->
        list.map { d ->
            when (d) {
                is Detail.OfShow -> "s" + detailJson.encodeToString(Show.serializer(), d.show)
                is Detail.OfMovie -> "m" + detailJson.encodeToString(dev.guisousa.minhatv.data.Entry.serializer(), d.entry)
                is Detail.Category -> "c" + d.type.ordinal + "|" + d.group
                // só o básico: a tela busca o resto (ficha, elenco) no TMDB de novo
                is Detail.OfTmdb -> "t" + d.item.tipo + "|" + d.item.id + "|" + d.item.data.orEmpty() + "|" + d.item.titulo
            }
        }
    },
    restore = { saved ->
        val out = mutableStateListOf<Detail>()
        saved.forEach { s ->
            runCatching {
                when (s[0]) {
                    's' -> Detail.OfShow(detailJson.decodeFromString(Show.serializer(), s.substring(1)))
                    'm' -> Detail.OfMovie(detailJson.decodeFromString(dev.guisousa.minhatv.data.Entry.serializer(), s.substring(1)))
                    't' -> s.substring(1).split('|', limit = 4).let { (tipo, id, data, titulo) ->
                        Detail.OfTmdb(dev.guisousa.minhatv.core.TmdbCore.Item(id.toLong(), tipo, titulo, null, null, 0.0, data.ifBlank { null }, emptyList(), ""))
                    }
                    else -> s.substring(1).let { r -> Detail.Category(ContentType.entries[r.substringBefore('|').toInt()], r.substringAfter('|')) }
                }
            }.getOrNull()?.let { out += it }
        }
        out
    },
)

class Nav(
    val openShow: (Show) -> Unit,
    val openMovie: (dev.guisousa.minhatv.data.Entry) -> Unit,
    val openCategory: (ContentType, String) -> Unit,
    val openTmdb: (dev.guisousa.minhatv.core.TmdbCore.Item) -> Unit = {},
)

@Composable
private fun IconNav(icon: List<String>, description: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // botão redondo de vidro (como a busca/perfil do W4LLE); com o foco vira um círculo branco
    FocusBox(
        onClick = onClick, modifier = modifier.border(1.dp, if (selected) W4.BorderStrong else W4.Border, androidx.compose.foundation.shape.CircleShape),
        focusScale = 1.06f, background = if (selected) W4.SurfaceRaised else W4.Glass, shape = androidx.compose.foundation.shape.CircleShape,
    ) { focused ->
        LucideIcon(
            icon, tint = if (focused) Palette.OnFocus else if (selected) Palette.Text else Palette.TextDim,
            modifier = Modifier.padding(11.dp), size = 22.dp, traco = if (selected || focused) 2.4f else 2f, descricao = description,
        )
    }
}

/**
 * Aba do menu, no estilo W4LLE: ícone + nome numa pílula. Aberta: pílula de vidro clara, texto branco.
 * Com o foco do controle: pílula branca, texto escuro. As outras: cinza claro.
 */
@Composable
private fun NavItem(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: List<String>) {
    FocusBox(
        onClick = onClick, modifier = modifier, focusScale = 1f,
        background = if (selected) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent,
        shape = W4.Pill,
    ) { focused ->
        val cor = if (focused) Palette.OnFocus else if (selected) Palette.Text else Palette.TextDim
        Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            LucideIcon(icon, cor, size = 18.dp, traco = if (selected || focused) 2.4f else 2f)
            Spacer(Modifier.width(9.dp))
            Text(
                title,
                fontSize = 15.sp,
                maxLines = 1,
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                color = cor,
            )
        }
    }
}

/**
 * Mede a tela escondida (ela continua pronta) mas não coloca ela na tela: assim ela não desenha
 * e a busca de foco do controle não entra nas listas dela (antes o app travava montando milhares de itens).
 */
private fun Modifier.placedIf(show: Boolean): Modifier = layout { m, c ->
    val p = m.measure(c)
    layout(p.width, p.height) { if (show) p.place(0, 0) }
}
