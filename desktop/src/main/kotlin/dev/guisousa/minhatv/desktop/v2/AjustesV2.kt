package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.data.AppDirs
import dev.guisousa.minhatv.data.Conta
import dev.guisousa.minhatv.data.Nuvem
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Settings
import dev.guisousa.minhatv.data.SourceHealth
import dev.guisousa.minhatv.data.Updater
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.ui.LocalNav
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale

/*
 * Ajustes do Windows no visual novo, igual ao do celular (SettingsView do W4LLE): cartão de perfil com números e
 * gêneros favoritos, seções em cartões escuros (Reprodução, Conta, Catálogo e versão, Meus dados com confirmação em
 * dois cliques e Sobre). Mantém as opções que só existem no PC: último canal ao abrir, volume inicial e o registro.
 */

private class EstatisticasPerfil(val naLista: Int, val filmesVistos: Int, val seriesVistas: Int, val generosTop: List<String>)

private val FORMATOS = listOf(0 to "Original", 1 to "Preencher", 2 to "Esticar")

@Composable
fun AjustesDesktop(onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val s by Settings.state.collectAsState()
    val user by UserLibrary.state.collectAsState()
    val lib by Repository.library.collectAsState()
    val status by Repository.status.collectAsState()
    val usuario by Conta.usuario.collectAsState()
    val ultimaSync by Nuvem.ultima.collectAsState()
    val sincronizando by Nuvem.sincronizando.collectAsState()
    val updAvail by Updater.available.collectAsState()
    val updStatus by Updater.status.collectAsState()
    val updBusy by Updater.busy.collectAsState()
    var confirmandoSair by remember { mutableStateOf(false) }
    var fontesLimpas by remember { mutableStateOf(false) }
    val nf = remember { NumberFormat.getInstance(Locale("pt", "BR")) }

    // números do cartão: filmes pela chave do filme, séries pela série de cada episódio visto
    val stats = remember(user.minhaLista, user.jaAssisti, lib.version) {
        val vistos = user.jaAssisti.keys
        val filmes = vistos.filter { it.startsWith("v2:f:") }
        val series = vistos.filter { it.startsWith("v2:e:") }.map { "v2:e:" + it.removePrefix("v2:e:").substringBefore(':') }.distinct()
        val refs = (user.minhaLista.filter { it.startsWith("v2:f:") || it.startsWith("v2:e:") }
            .map { if (it.startsWith("v2:e:")) "v2:e:" + it.removePrefix("v2:e:").substringBefore(':') else it } + filmes + series).distinct()
        val porTitulo = refs.mapNotNull { r -> Repository.destaque(r)?.generos?.takeIf { it.isNotEmpty() } }
        val generosTop = if (porTitulo.size < 3) emptyList() else porTitulo.flatMap { it.distinct() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }
        EstatisticasPerfil(user.minhaLista.size, filmes.size, series.size, generosTop)
    }

    val lista = rememberLazyListState()
    val rolou = lista.firstVisibleItemIndex > 0 || lista.firstVisibleItemScrollOffset > 24
    LaunchedEffect(rolou) { onOpacidadeTopo(if (rolou) 1f else 0f) }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(
            state = lista,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR, top = 112.dp, bottom = 48.dp),
        ) {
            item("titulo") {
                Row(Modifier.padding(bottom = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    LucideIcon(Lucide.Settings, W4.Text, size = 28.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Ajustes", color = W4.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                }
            }
            item("conteudo") {
                Column(Modifier.widthIn(max = 820.dp).fillMaxWidth()) {
                    CartaoPerfil(usuario?.nome, sincronizando, ultimaSync, stats) { nav.openAuth(0) }

                    SecaoAjustes("REPRODUÇÃO") {
                        LinhaAjuste("Versão preferida", "Para títulos que você ainda não escolheu. Em cada filme ou série dá para trocar no botão Versão.") {
                            PilulaOpcao(Repository.versionName(s.versaoPreferida)) {
                                Settings.edit { it.copy(versaoPreferida = if (it.versaoPreferida == Repository.DUB) Repository.LEG else Repository.DUB) }
                            }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Formato da imagem", "Como o vídeo ocupa a tela no player.") {
                            PilulaOpcao(FORMATOS.firstOrNull { it.first == s.formatoImagem }?.second ?: "Original") {
                                Settings.edit { a ->
                                    val i = FORMATOS.indexOfFirst { it.first == a.formatoImagem }
                                    a.copy(formatoImagem = FORMATOS[(i + 1) % FORMATOS.size].first)
                                }
                            }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Próximo episódio sozinho", "Ao terminar um episódio, começa o seguinte.") {
                            InterruptorW4(s.proximoEpisodio) { Settings.edit { it.copy(proximoEpisodio = !it.proximoEpisodio) } }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Abrir no último canal", "Ao entrar em Ao vivo, já toca o último canal visto.") {
                            InterruptorW4(s.abrirNoUltimoCanal) { Settings.edit { it.copy(abrirNoUltimoCanal = !it.abrirNoUltimoCanal) } }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Volume inicial", "${s.volume}%") {
                            Slider(
                                s.volume.toFloat(), { v -> Settings.edit { it.copy(volume = v.toInt()) } },
                                Modifier.width(220.dp), valueRange = 0f..150f,
                                colors = SliderDefaults.colors(thumbColor = W4.Action, activeTrackColor = W4.Action, inactiveTrackColor = Color.White.copy(alpha = 0.14f)),
                            )
                        }
                    }

                    // só aparece logado: visitante entra pelo botão branco do cartão de perfil
                    if (usuario != null) {
                        SecaoAjustes("CONTA", "Sua lista, o progresso e os assistidos ficam sincronizados entre TV, celular, PC e web.") {
                            LinhaAcao(Lucide.RefreshCw, if (sincronizando) "Sincronizando…" else "Sincronizar agora") { Nuvem.sincronizar(forcar = true) }
                            DivisorAjuste()
                            if (!confirmandoSair) {
                                LinhaAcao(Lucide.LogOut, "Sair da conta", perigo = true) { confirmandoSair = true }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Sair da conta?", color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        Text("O que está neste computador continua; só para de sincronizar.", color = W4.TextMuted, fontSize = 12.sp)
                                    }
                                    TextoBotao("Cancelar") { confirmandoSair = false }
                                    PilulaPerigo("Sair", cheia = true) { Conta.sair(); confirmandoSair = false }
                                }
                            }
                        }
                    }

                    SecaoAjustes("CATÁLOGO E VERSÃO") {
                        LinhaAjuste(
                            "Atualizar o catálogo",
                            status ?: "${nf.format(lib.liveTotal)} canais · ${nf.format(lib.movieTotal)} filmes · ${nf.format(lib.showTotal)} séries",
                        ) { BotaoPilulaVidro("Atualizar", Lucide.RefreshCw) { Repository.refreshAllAsync() } }
                        DivisorAjuste()
                        LinhaAjuste("Atualização automática", "Ao abrir, confere se saiu versão nova e oferece para instalar.") {
                            InterruptorW4(s.atualizarSozinho) { Settings.edit { it.copy(atualizarSozinho = !it.atualizarSozinho) } }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Procurar atualização agora", updStatus ?: "Versão instalada: ${Updater.currentVersion}") {
                            val rel = updAvail
                            if (rel != null) {
                                BotaoPrimario(if (updBusy) "Baixando…" else "Instalar ${rel.name}", Lucide.RefreshCw, compacto = true) { Updater.installNow() }
                            } else {
                                BotaoPilulaVidro("Conferir") { Updater.checkAsync(manual = true) }
                            }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Esquecer fontes", if (fontesLimpas) "Pronto." else "Apaga a memória de quais links tocam ou falham neste computador.") {
                            BotaoPilulaVidro("Limpar") { SourceHealth.clear(); fontesLimpas = true }
                        }
                    }

                    SecaoAjustes("MEUS DADOS", "Não dá pra desfazer.") {
                        val qtd = user.buscas.size
                        LinhaLimpar("Buscas recentes", if (qtd == 0) "Vazio" else "$qtd ${if (qtd == 1) "busca" else "buscas"}") { UserLibrary.limparBuscas() }
                        DivisorAjuste()
                        LinhaLimpar("Histórico e marcas de visto", "Continuar assistindo, canais recentes e vistos (a Minha lista fica). Com a conta conectada, apaga também no site e nos outros aparelhos.") { UserLibrary.limparHistorico() }
                    }

                    SecaoAjustes("SOBRE") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).background(W4.SurfaceRaised).border(1.dp, W4.Border, CircleShape).padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) { Image(painterResource("logo_lobo_vazado.png"), null, Modifier.fillMaxSize()) }
                            Column(Modifier.weight(1f)) {
                                Text("Bad Wolf TV para Windows", color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("Versão ${Updater.currentVersion} · player VLC embutido", color = W4.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Seus dados", AppDirs.data.absolutePath) {
                            BotaoPilulaVidro("Abrir pasta", Lucide.ExternalLink) { abrirPasta(AppDirs.data) }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Registro (para suporte)", java.io.File(AppDirs.cache, "log.txt").absolutePath) {
                            BotaoPilulaVidro("Abrir pasta", Lucide.ExternalLink) { abrirPasta(AppDirs.cache) }
                        }
                        DivisorAjuste()
                        LinhaAjuste("Dados de filmes e séries", "Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB.") {
                            BotaoPilulaVidro("TMDB", Lucide.ExternalLink) {
                                runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("https://www.themoviedb.org/")) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun abrirPasta(dir: java.io.File) {
    runCatching { java.awt.Desktop.getDesktop().open(dir.also { it.mkdirs() }) }
}

// ============================================================================================================
// Componentes
// ============================================================================================================

@Composable
private fun CartaoPerfil(nome: String?, sincronizando: Boolean, ultimaSync: Long, stats: EstatisticasPerfil, onEntrar: () -> Unit) {
    val logado = nome != null
    val subtitulo = when {
        !logado -> "Entre para levar sua lista e o progresso para qualquer aparelho."
        sincronizando -> "Sincronizando agora…"
        ultimaSync > 0L -> "Sincronizado às " + java.time.Instant.ofEpochMilli(ultimaSync).atZone(java.time.ZoneId.systemDefault())
            .toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        else -> "Sincronização ativa na sua conta"
    }
    Column(
        Modifier.fillMaxWidth().padding(bottom = 30.dp).clip(W4.RadiusXl).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusXl).padding(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(72.dp)) {
                Box(
                    Modifier.fillMaxSize().clip(CircleShape).background(W4.SurfaceRaised).border(1.dp, W4.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (logado) Text(nome!!.trim().firstOrNull()?.uppercase() ?: "W", color = W4.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    else LucideIcon(Lucide.User, W4.TextSecondary, size = 32.dp, traco = 1.6f)
                }
                if (logado) Box(Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape).background(W4.Success).border(3.dp, W4.Surface, CircleShape))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (logado) nome!!.ifBlank { "Sua conta" } else "Visitante",
                    color = W4.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(subtitulo, color = W4.TextMuted, fontSize = 13.sp)
            }
            if (!logado) BotaoPrimario("Entrar ou criar conta", Lucide.LogIn, compacto = true, onClick = onEntrar)
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EstatisticaBloco(stats.naLista, "Na minha lista", Modifier.weight(1f))
            EstatisticaBloco(stats.filmesVistos, "Filmes vistos", Modifier.weight(1f))
            EstatisticaBloco(stats.seriesVistas, "Séries vistas", Modifier.weight(1f))
        }
        if (stats.generosTop.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                buildAnnotatedString {
                    append("Você curte mais ")
                    stats.generosTop.forEachIndexed { i, g ->
                        if (i > 0) append(if (i == stats.generosTop.lastIndex) " e " else ", ")
                        withStyle(SpanStyle(color = W4.Text, fontWeight = FontWeight.SemiBold)) { append(g) }
                    }
                    append(".")
                },
                color = W4.TextSecondary, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun EstatisticaBloco(valor: Int, rotulo: String, modifier: Modifier) {
    val nf = remember { NumberFormat.getInstance(Locale("pt", "BR")) }
    Column(
        modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.04f)).padding(horizontal = 8.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(nf.format(valor), color = W4.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(4.dp))
        Text(rotulo, color = W4.TextMuted, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SecaoAjustes(rotulo: String, rodape: String? = null, conteudo: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 30.dp)) {
        Text(rotulo, color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp, modifier = Modifier.padding(start = 16.dp, bottom = 10.dp))
        Column(
            Modifier.fillMaxWidth().clip(W4.RadiusXl).background(W4.Surface).border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusXl),
            content = conteudo,
        )
        if (!rodape.isNullOrBlank()) {
            Text(rodape, color = W4.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        }
    }
}

@Composable
private fun DivisorAjuste() = Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))

@Composable
private fun LinhaAjuste(titulo: String, descricao: String? = null, acao: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!descricao.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(descricao, color = W4.TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        acao()
    }
}

@Composable
private fun LinhaAcao(icone: List<String>, texto: String, perigo: Boolean = false, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val cor = if (perigo) W4.Danger else W4.Text
    Row(
        Modifier.fillMaxWidth().background(if (sob) Color.White.copy(alpha = 0.04f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LucideIcon(icone, cor, size = 18.dp)
        Text(texto, color = cor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** Pílula com o valor atual: cada clique passa para a próxima opção. */
@Composable
private fun PilulaOpcao(valor: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.height(36.dp).clip(W4.Pill).background(Color.White.copy(alpha = if (sob) 0.14f else 0.08f))
            .border(1.dp, W4.Border, W4.Pill).hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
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
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.height(36.dp).clip(W4.Pill).background(Color.White.copy(alpha = if (sob) 0.16f else 0.08f))
            .border(1.dp, W4.BorderStrong, W4.Pill).hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(texto, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        icone?.let { LucideIcon(it, W4.TextSecondary, size = 13.dp) }
    }
}

@Composable
private fun TextoBotao(texto: String, onClick: () -> Unit) {
    Text(
        texto, color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(W4.Pill).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun PilulaPerigo(texto: String, cheia: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(34.dp).clip(W4.Pill).background(if (cheia) W4.Danger else Color.Transparent)
            .border(1.dp, if (cheia) W4.Danger else W4.Danger.copy(alpha = 0.45f), W4.Pill)
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(texto, color = if (cheia) Color.White else W4.Danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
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
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onToggle)
            .padding(3.dp),
    ) { Box(Modifier.offset(x = desloc).size(22.dp).clip(CircleShape).background(bolinha)) }
}

/** Linha destrutiva com confirmação em dois cliques (ClearRow do site). */
@Composable
private fun LinhaLimpar(titulo: String, descricao: String, onConfirmar: () -> Unit) {
    var confirmando by remember { mutableStateOf(false) }
    var limpo by remember { mutableStateOf(false) }
    LaunchedEffect(limpo) { if (limpo) { delay(2500); limpo = false } }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(descricao, color = W4.TextMuted, fontSize = 12.sp)
        }
        if (limpo) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LucideIcon(Lucide.Check, W4.Success, size = 15.dp)
                Text("Limpo", color = W4.Success, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (confirmando) TextoBotao("Cancelar") { confirmando = false }
                PilulaPerigo(if (confirmando) "Confirmar" else "Limpar", cheia = confirmando) {
                    if (!confirmando) confirmando = true else { onConfirmar(); confirmando = false; limpo = true }
                }
            }
        }
    }
}
