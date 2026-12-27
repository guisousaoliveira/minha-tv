package dev.guisousa.badwolf.mobile.v2

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.BuildConfig
import dev.guisousa.badwolf.mobile.R
import dev.guisousa.badwolf.mobile.data.Conta
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.badwolf.mobile.data.Nuvem
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.data.Show
import dev.guisousa.badwolf.mobile.data.Updater
import dev.guisousa.badwolf.mobile.ui.Nav
import dev.guisousa.badwolf.mobile.ui.UpdateState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Tela de Ajustes do app Beta no visual do W4LLE (SettingsView.jsx):
 * cartão de perfil com estatísticas (na minha lista, filmes vistos, séries vistas) e gêneros favoritos,
 * seções em cartões escuros (Reprodução, Conta, Catálogo e versão, Meus dados com confirmação em dois toques e Sobre).
 */

private val HORA_SYNC = SimpleDateFormat("HH:mm", Locale.US)

private class EstatisticasPerfil(
    val naLista: Int = 0,
    val filmesVistos: Int = 0,
    val seriesVistas: Int = 0,
    val generosTop: List<String> = emptyList(),
)

@Composable
fun AjustesV2(update: UpdateState, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lib by Repository.library.collectAsState()
    val favs by Repository.favorites.collectAsState()
    val watched by Repository.watched.collectAsState()
    val recents by LocalStore.recentsVersion.collectAsState()
    val usuario by Conta.usuario.collectAsState()
    val ultimaSync by Nuvem.ultima.collectAsState()
    val sincronizando by Nuvem.sincronizando.collectAsState()

    var pref by remember { mutableStateOf(Repository.preferredVersion) }
    var auto by remember { mutableStateOf(Repository.autoUpdate) }
    var formato by remember { mutableStateOf(Repository.resizeMode) }
    var conferindo by remember { mutableStateOf(false) }
    var buscasVersao by remember { mutableIntStateOf(0) }
    var confirmandoSair by remember { mutableStateOf(false) }

    val formatos = remember { listOf(0 to "Original", 4 to "Preencher", 3 to "Esticar") }
    val qtdBuscas = remember(buscasVersao) { Repository.recentSearches().size }

    val stats by produceState(EstatisticasPerfil(), favs, watched, recents, lib.version) {
        val lista = Repository.favoriteItems()
        val vistos = Repository.watchedItems()
        val filmesV = vistos.count { it is Entry && it.type == ContentType.MOVIE }
        val seriesV = vistos.count { it is Show }
        val porTitulo = LinkedHashMap<String, List<String>>()
        (lista + vistos).forEach { item ->
            val ref = when (item) {
                is Entry -> if (item.type == ContentType.MOVIE) item.url else null
                is Show -> Repository.showRef(item)
                else -> null
            } ?: return@forEach
            val g = Repository.destaque(ref)?.generos.orEmpty()
            if (g.isNotEmpty()) porTitulo[ref] = g
        }
        val generosTop = if (porTitulo.size < 3) emptyList() else {
            val contagem = HashMap<String, Int>()
            porTitulo.values.forEach { gs ->
                gs.distinct().forEach { nome -> contagem[nome] = (contagem[nome] ?: 0) + 1 }
            }
            contagem.entries.sortedByDescending { it.value }.take(3).map { it.key }
        }
        value = EstatisticasPerfil(
            naLista = lista.size,
            filmesVistos = filmesV,
            seriesVistas = seriesV,
            generosTop = generosTop,
        )
    }

    val listaEstado = rememberLazyListState()
    val nf = remember { NumberFormat.getInstance(Locale("pt", "BR")) }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(
            state = listaEstado,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
        ) {
            item("titulo") {
                Text(
                    "Ajustes", color = W4.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp,
                    modifier = Modifier.statusBarsPadding().padding(top = 64.dp, bottom = 20.dp),
                )
            }

            // Cartão de perfil (ProfileCard do site)
            item("perfil") {
                CartaoPerfil(
                    nome = usuario?.nome,
                    sincronizando = sincronizando,
                    ultimaSync = ultimaSync,
                    stats = stats,
                    onEntrar = { nav.openAuth() },
                )
            }

            // REPRODUÇÃO
            item("reproducao") {
                SecaoAjustes("REPRODUÇÃO") {
                    LinhaAjuste(
                        titulo = "Versão preferida",
                        descricao = "Para títulos que você ainda não escolheu. Em cada filme ou série dá para trocar no botão Versão.",
                    ) {
                        PilulaOpcao(Repository.versionName(pref)) {
                            pref = if (pref == Repository.DUB) Repository.LEG else Repository.DUB
                            Repository.preferredVersion = pref
                        }
                    }
                    DivisorAjuste()
                    LinhaAjuste(
                        titulo = "Formato da imagem",
                        descricao = "Como o vídeo ocupa a tela no player.",
                    ) {
                        val atualNome = formatos.firstOrNull { it.first == formato }?.second ?: "Original"
                        PilulaOpcao(atualNome) {
                            val i = formatos.indexOfFirst { it.first == formato }
                            formato = formatos[(i + 1) % formatos.size].first
                            Repository.resizeMode = formato
                        }
                    }
                }
            }

            // CONTA (só quando logado — visitante entra pelo botão branco no cartão do topo)
            if (usuario != null) {
                item("conta") {
                    SecaoAjustes(
                        rotulo = "CONTA",
                        rodape = "Sua lista, o progresso e os assistidos ficam sincronizados entre TV, celular, PC e web.",
                    ) {
                        LinhaAcao(Lucide.RefreshCw, if (sincronizando) "Sincronizando…" else "Sincronizar agora") {
                            Nuvem.sincronizar(forcar = true)
                            Toast.makeText(context, "Sincronizando…", Toast.LENGTH_SHORT).show()
                        }
                        DivisorAjuste()
                        if (!confirmandoSair) {
                            LinhaAcao(Lucide.LogOut, "Sair da conta", perigo = true) { confirmandoSair = true }
                        } else {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Sair da conta?", color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        "O que está no celular continua; só para de sincronizar.",
                                        color = W4.TextMuted, fontSize = 12.sp, lineHeight = 16.sp,
                                    )
                                }
                                Text(
                                    "Cancelar", color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(W4.Pill).clickable { confirmandoSair = false }.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                                Box(
                                    Modifier.height(34.dp).clip(W4.Pill).background(W4.Danger)
                                        .clickable { Conta.sair(); confirmandoSair = false }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text("Sair", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }

            // CATÁLOGO E VERSÃO
            item("catalogo") {
                SecaoAjustes("CATÁLOGO E VERSÃO") {
                    LinhaAjuste(
                        titulo = "Atualizar o catálogo",
                        descricao = "${nf.format(lib.liveTotal)} canais · ${nf.format(lib.movieTotal)} filmes · ${nf.format(lib.showTotal)} séries",
                    ) {
                        BotaoPilulaVidro("Atualizar", Lucide.RefreshCw) {
                            Repository.refreshAllAsync()
                            Toast.makeText(context, "Conferindo o catálogo…", Toast.LENGTH_SHORT).show()
                        }
                    }
                    DivisorAjuste()
                    LinhaAjuste(
                        titulo = "Atualização automática",
                        descricao = "Ao abrir, confere se saiu versão nova e oferece para instalar.",
                    ) {
                        InterruptorW4(auto) {
                            auto = !auto
                            Repository.autoUpdate = auto
                        }
                    }
                    DivisorAjuste()
                    LinhaAjuste(
                        titulo = "Procurar atualização agora",
                        descricao = "Versão instalada: ${Updater.currentName}",
                    ) {
                        BotaoPilulaVidro(if (conferindo) "Conferindo…" else "Conferir") {
                            if (conferindo) return@BotaoPilulaVidro
                            if (BuildConfig.BETA) {
                                Toast.makeText(context, "Este é o app Beta: as versões novas saem como pré-lançamento no GitHub.", Toast.LENGTH_LONG).show()
                                return@BotaoPilulaVidro
                            }
                            conferindo = true
                            scope.launch {
                                val r = Updater.check()
                                conferindo = false
                                if (r != null) update.release = r
                                else Toast.makeText(context, "Você já está na versão mais nova (${Updater.currentName}).", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            // MEUS DADOS (confirmação em dois toques, igual ao ClearRow do W4LLE)
            item("dados") {
                SecaoAjustes(
                    rotulo = "MEUS DADOS",
                    rodape = "Não dá pra desfazer.",
                ) {
                    LinhaLimpar(
                        titulo = "Buscas recentes",
                        descricao = if (qtdBuscas == 0) "Vazio" else "$qtdBuscas ${if (qtdBuscas == 1) "busca" else "buscas"}",
                        onConfirmar = {
                            Repository.clearRecentSearches()
                            buscasVersao++
                        },
                    )
                    DivisorAjuste()
                    LinhaLimpar(
                        titulo = "Histórico e marcas de visto",
                        descricao = "Continuar assistindo, canais recentes e vistos (a Minha lista fica). Com a conta conectada, apaga também no site e nos outros aparelhos.",
                        onConfirmar = { LocalStore.clearHistory() },
                    )
                }
            }

            // SOBRE
            item("sobre") {
                SecaoAjustes("SOBRE") {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(W4.SurfaceRaised)
                                .border(1.dp, W4.Border, CircleShape).padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) { AsyncImage(R.drawable.logo_lobo_vazado, null, Modifier.fillMaxSize()) }
                        Column(Modifier.weight(1f)) {
                            Text("Bad Wolf TV", color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Versão ${Updater.currentName}",
                                color = W4.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    DivisorAjuste()
                    LinhaAjuste(
                        titulo = "Dados de filmes e séries",
                        descricao = "Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB.",
                    ) {
                        BotaoPilulaVidro("TMDB", Lucide.ExternalLink) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/"))) }
                        }
                    }
                }
            }
        }

        BarraTopoAjustes(listaEstado) { nav.back() }
    }
}

// =====================================================================================================================
// Componentes da tela de Ajustes
// =====================================================================================================================

@Composable
private fun BarraTopoAjustes(estado: LazyListState, onVoltar: () -> Unit) {
    val solida by remember { derivedStateOf { estado.firstVisibleItemIndex > 0 || estado.firstVisibleItemScrollOffset > 120 } }
    val a by animateFloatAsState(if (solida) 1f else 0f, tween(240, easing = W4Ease), label = "topo_aj")
    Box(Modifier.fillMaxWidth().background(W4.Bg.copy(alpha = 0.94f * a)).statusBarsPadding().height(56.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(40.dp).clip(CircleShape).background(W4.Glass)
                .border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = onVoltar),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.ArrowLeft, W4.Text, size = 20.dp, descricao = "Voltar") }
        Text(
            "Ajustes", color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 64.dp).alpha(a),
        )
    }
}

@Composable
private fun CartaoPerfil(
    nome: String?,
    sincronizando: Boolean,
    ultimaSync: Long,
    stats: EstatisticasPerfil,
    onEntrar: () -> Unit,
) {
    val logado = nome != null
    val subtitulo = when {
        !logado -> "Entre para levar sua lista e o progresso para qualquer aparelho."
        sincronizando -> "Sincronizando agora…"
        ultimaSync > 0L -> "Sincronizado às ${HORA_SYNC.format(Date(ultimaSync))}"
        else -> "Sincronização ativa na sua conta"
    }
    Column(
        Modifier.fillMaxWidth().padding(bottom = 26.dp).clip(W4.RadiusXl).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusXl).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(68.dp)) {
                Box(
                    Modifier.fillMaxSize().clip(CircleShape).background(W4.SurfaceRaised)
                        .border(1.dp, W4.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (logado) {
                        Text(
                            nome!!.trim().firstOrNull()?.uppercase() ?: "W",
                            color = W4.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                        )
                    } else {
                        LucideIcon(Lucide.User, W4.TextSecondary, size = 30.dp, traco = 1.6f)
                    }
                }
                if (logado) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape)
                            .background(W4.Success).border(3.dp, W4.Surface, CircleShape),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (logado) nome!!.ifBlank { "Sua conta" } else "Visitante",
                    color = W4.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(subtitulo, color = W4.TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }

        if (!logado) {
            Spacer(Modifier.height(18.dp))
            BotaoPrimario("Entrar ou criar conta", Lucide.UserPlus, Modifier.fillMaxWidth(), compacto = true, onClick = onEntrar)
        }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EstatisticaBloco(stats.naLista, "Na minha lista", Modifier.weight(1f))
            EstatisticaBloco(stats.filmesVistos, "Filmes vistos", Modifier.weight(1f))
            EstatisticaBloco(stats.seriesVistas, "Séries vistas", Modifier.weight(1f))
        }

        if (stats.generosTop.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            val texto = buildAnnotatedString {
                append("Você curte mais ")
                stats.generosTop.forEachIndexed { i, g ->
                    if (i > 0) append(if (i == stats.generosTop.lastIndex) " e " else ", ")
                    withStyle(SpanStyle(color = W4.Text, fontWeight = FontWeight.SemiBold)) { append(g) }
                }
                append(".")
            }
            Text(texto, color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun EstatisticaBloco(valor: Int, rotulo: String, modifier: Modifier) {
    val nf = remember { NumberFormat.getInstance(Locale("pt", "BR")) }
    Column(
        modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(nf.format(valor), color = W4.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(4.dp))
        Text(rotulo, color = W4.TextMuted, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SecaoAjustes(rotulo: String, rodape: String? = null, conteudo: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 26.dp)) {
        Text(
            rotulo, color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.3.sp, modifier = Modifier.padding(start = 14.dp, bottom = 10.dp),
        )
        Column(
            Modifier.fillMaxWidth().clip(W4.RadiusXl).background(W4.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusXl),
            content = conteudo,
        )
        if (!rodape.isNullOrBlank()) {
            Text(
                rodape, color = W4.TextMuted, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp),
            )
        }
    }
}

@Composable
private fun DivisorAjuste() = Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))

@Composable
private fun LinhaAjuste(titulo: String, descricao: String? = null, acao: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!descricao.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(descricao, color = W4.TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        acao()
    }
}

@Composable
private fun LinhaAcao(icone: List<String>, texto: String, perigo: Boolean = false, onClick: () -> Unit) {
    val cor = if (perigo) W4.Danger else W4.Text
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LucideIcon(icone, cor, size = 18.dp)
        Text(texto, color = cor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PilulaOpcao(valor: String, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, W4.Border, W4.Pill).clickable(onClick = onClick)
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(valor, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        LucideIcon(Lucide.ChevronDown, W4.TextSecondary, size = 14.dp)
    }
}

@Composable
private fun BotaoPilulaVidro(texto: String, icone: List<String>? = null, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, W4.BorderStrong, W4.Pill).clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(texto, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        icone?.let { LucideIcon(it, W4.TextSecondary, size = 13.dp) }
    }
}

/** Interruptor em branco neutro (sem ciano, seguindo as regras do W4LLE). */
@Composable
private fun InterruptorW4(ligado: Boolean, onToggle: () -> Unit) {
    val fundo by animateColorAsState(if (ligado) W4.Action else Color.White.copy(alpha = 0.14f), label = "sw_bg")
    val bolinha by animateColorAsState(if (ligado) W4.OnAction else W4.Text, label = "sw_dot")
    val desloc by animateDpAsState(if (ligado) 20.dp else 0.dp, tween(200, easing = W4Ease), label = "sw_x")
    Box(
        Modifier.width(48.dp).height(28.dp).clip(W4.Pill).background(fundo)
            .border(1.dp, if (ligado) W4.Action else W4.Border, W4.Pill)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onToggle)
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = desloc).size(22.dp).clip(CircleShape).background(bolinha))
    }
}

/** Linha destrutiva com confirmação em dois toques (ClearRow do SettingsView.jsx). */
@Composable
private fun LinhaLimpar(titulo: String, descricao: String, onConfirmar: () -> Unit) {
    var confirmando by remember { mutableStateOf(false) }
    var limpo by remember { mutableStateOf(false) }
    LaunchedEffect(limpo) {
        if (limpo) {
            delay(2500)
            limpo = false
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(descricao, color = W4.TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        when {
            limpo -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LucideIcon(Lucide.Check, W4.Success, size = 15.dp)
                Text("Limpo", color = W4.Success, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (confirmando) {
                    Text(
                        "Cancelar", color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(W4.Pill).clickable { confirmando = false }.padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                }
                Box(
                    Modifier.height(34.dp).clip(W4.Pill)
                        .background(if (confirmando) W4.Danger else Color.Transparent)
                        .border(1.dp, if (confirmando) W4.Danger else W4.Danger.copy(alpha = 0.45f), W4.Pill)
                        .clickable {
                            if (!confirmando) {
                                confirmando = true
                            } else {
                                onConfirmar()
                                confirmando = false
                                limpo = true
                            }
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (confirmando) "Confirmar" else "Limpar",
                        color = if (confirmando) Color.White else W4.Danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
