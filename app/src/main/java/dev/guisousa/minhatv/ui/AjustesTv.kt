package dev.guisousa.minhatv.ui

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.R
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Conta
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Nuvem
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.data.Updater
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Ajustes no visual W4 (o mesmo do celular, adaptado ao controle).
 * À esquerda fica o cartão da conta, que não rola: quem é você, se está sincronizado e os números da sua lista.
 * À direita, as seções em cartões (Reprodução, Catálogo e versão, Meus dados), que rolam com o ▲▼.
 * Tudo que a tela antiga fazia continua aqui, com as mesmas chamadas (Repository, Conta, Nuvem, Updater).
 */

/** Entrada pelo menu: o ▼ no ícone de Ajustes cai na versão preferida (o primeiro ajuste), sempre no mesmo lugar. */
internal object AjustesFocus {
    var entrar: (() -> Boolean)? = null
}

private val TOPO_AJUSTES = 92.dp
private val HORA_SYNC = SimpleDateFormat("HH:mm", Locale.getDefault())

@Composable
fun AjustesTv() {
    val context = LocalContext.current
    val status by Repository.status.collectAsState()
    val lib by Repository.library.collectAsState()
    val usuario by Conta.usuario.collectAsState()
    val ultimaSync by Nuvem.ultima.collectAsState()
    val sincronizando by Nuvem.sincronizando.collectAsState()
    val favs by Repository.favorites.collectAsState()
    val vistos by Repository.watched.collectAsState()

    var versao by remember { mutableStateOf(Repository.preferredVersion) }
    var autoplay by remember { mutableStateOf(Repository.autoplayLast) }
    var arrowsZap by remember { mutableStateOf(Repository.arrowsZap) }
    var smoothVod by remember { mutableStateOf(Repository.smoothVod && !Repository.tunnelBroken) }
    var entrando by remember { mutableStateOf(false) }
    var buscasVersao by remember { mutableIntStateOf(0) }
    val qtdBuscas = remember(buscasVersao) { Repository.recentSearches().size }

    // filmes e séries vistos: a conta pesa (passa pelo catálogo), então sai fora da tela principal
    val contagemVistos by produceState(0 to 0, vistos, lib.version) {
        val itens = Repository.watchedItems()
        value = itens.count { it is Entry && it.type == ContentType.MOVIE } to itens.count { it is Show }
    }

    val nf = remember { NumberFormat.getInstance(Locale("pt", "BR")) }
    val versaoFoco = remember { FocusRequester() }
    val contaFoco = remember { FocusRequester() }
    // ◀ nas linhas da direita vai para o botão da conta (sem isso a busca do foco subia ou descia na própria lista)
    val paraConta = Modifier.focusProperties { left = contaFoco }
    DisposableEffect(Unit) {
        AjustesFocus.entrar = { runCatching { versaoFoco.requestFocus() }.isSuccess }
        onDispose { AjustesFocus.entrar = null }
    }

    Row(
        Modifier.fillMaxSize().background(W4.Bg).padding(top = TOPO_AJUSTES, start = MARGEM_TV, end = MARGEM_TV),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        // ---------- coluna fixa: título, conta e "sobre" ----------
        Column(Modifier.width(330.dp)) {
            Text("Ajustes", color = W4.Text, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
            Spacer(Modifier.height(16.dp))
            CartaoContaTv(
                nome = usuario?.nome,
                sincronizando = sincronizando,
                ultimaSync = ultimaSync,
                naLista = favs.size,
                filmesVistos = contagemVistos.first,
                seriesVistas = contagemVistos.second,
                contaFoco = contaFoco,
                versaoFoco = versaoFoco,
                onEntrar = { entrando = true },
                onSincronizar = {
                    Nuvem.sincronizar(forcar = true)
                    Toast.makeText(context, "Sincronizando…", Toast.LENGTH_SHORT).show()
                },
                onSair = {
                    confirm(context, "Sair da conta?", "O app continua funcionando nesta TV, só para de sincronizar.", "Sair") { Conta.sair() }
                },
            )
            Spacer(Modifier.height(18.dp))
            SobreTv()
        }

        // ---------- coluna que rola: as seções ----------
        LazyColumn(
            Modifier.weight(1f).fillMaxSize(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item("reproducao") {
                SecaoTv("REPRODUÇÃO") {
                    LinhaTv(
                        titulo = "Versão preferida",
                        descricao = "Para filmes e séries que você ainda não escolheu. Em cada título dá para trocar no botão Versão.",
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(Repository.DUB, Repository.LEG).forEach { v ->
                                PilulaW4(
                                    Repository.versionName(v), if (v == versao) Lucide.Check else null, selecionada = v == versao,
                                    chave = "ajustes:versao:$v",
                                    // o foco de entrada fica na versão escolhida, que é onde a pessoa espera estar
                                    modifier = when {
                                        v == versao && v == Repository.DUB -> Modifier.focusRequester(versaoFoco).then(paraConta)
                                        v == versao -> Modifier.focusRequester(versaoFoco)
                                        v == Repository.DUB -> paraConta
                                        else -> Modifier
                                    },
                                ) { versao = v; Repository.preferredVersion = v }
                            }
                        }
                    }
                    DivisorTv()
                    LinhaInterruptorTv(
                        paraConta, "Abrir no último canal", "Ao abrir o app, já começa a tocar o último canal assistido.", autoplay,
                    ) { autoplay = !autoplay; Repository.autoplayLast = autoplay }
                    DivisorTv()
                    LinhaInterruptorTv(
                        paraConta, "Setas ▲▼ trocam de canal", "No canal ao vivo, ▲ volta um canal e ▼ passa para o próximo.", arrowsZap,
                    ) { arrowsZap = !arrowsZap; Repository.arrowsZap = arrowsZap }
                    DivisorTv()
                    LinhaInterruptorTv(
                        paraConta, "Filmes mais lisos",
                        if (Repository.tunnelBroken && Repository.smoothVod) "Esta TV não aceitou: o app desligou sozinho. Ligue para tentar de novo."
                        else "Os quadros do filme saem no ritmo certo da TV, sem pulinhos. Se a imagem não aparecer, desligue.",
                        smoothVod,
                    ) { smoothVod = !smoothVod; Repository.smoothVod = smoothVod }
                }
            }

            item("catalogo") {
                SecaoTv(
                    "CATÁLOGO E VERSÃO",
                    rodape = "Os canais, filmes e séries chegam prontos do servidor e se atualizam sozinhos.",
                ) {
                    LinhaTv(
                        titulo = "Atualizar o catálogo",
                        descricao = "${nf.format(lib.liveTotal)} canais · ${nf.format(lib.movieTotal)} filmes · ${nf.format(lib.showTotal)} séries" +
                            (status?.let { "\n$it" } ?: ""),
                    ) {
                        BotaoVidroTv("Atualizar", Lucide.RefreshCw, paraConta) {
                            Toast.makeText(context, "Atualizando…", Toast.LENGTH_SHORT).show()
                            Repository.refreshAllAsync()
                        }
                    }
                    DivisorTv()
                    LinhaTv(
                        titulo = "Procurar atualização",
                        descricao = "Versão instalada: ${Updater.currentName}. O app também confere sozinho ao abrir.",
                    ) {
                        BotaoVidroTv("Procurar", null, paraConta) { (context as? MainActivity)?.checkUpdate(force = true) }
                    }
                }
            }

            item("dados") {
                SecaoTv("MEUS DADOS", rodape = "Apaga o que está salvo nesta TV. Não dá para desfazer.") {
                    LinhaTv(
                        titulo = "Buscas recentes",
                        descricao = if (qtdBuscas == 0) "Vazio" else "$qtdBuscas ${if (qtdBuscas == 1) "busca salva" else "buscas salvas"}",
                    ) {
                        BotaoLimparTv(paraConta, vazio = qtdBuscas == 0) {
                            Repository.clearRecentSearches()
                            buscasVersao++
                        }
                    }
                }
            }
        }
    }

    if (entrando) EntrarDialog(onClose = { entrando = false }, boasVindas = false)
}

/** Cartão da conta (o ProfileCard do celular): avatar, nome, situação da sincronização, números e os botões da conta. */
@Composable
private fun CartaoContaTv(
    nome: String?,
    sincronizando: Boolean,
    ultimaSync: Long,
    naLista: Int,
    filmesVistos: Int,
    seriesVistas: Int,
    contaFoco: FocusRequester,
    versaoFoco: FocusRequester,
    onEntrar: () -> Unit,
    onSincronizar: () -> Unit,
    onSair: () -> Unit,
) {
    val logado = nome != null
    val subtitulo = when {
        !logado -> "Entre para levar sua lista e onde parou para o celular, o PC e o site."
        sincronizando -> "Sincronizando agora…"
        ultimaSync > 0L -> "Sincronizado às ${HORA_SYNC.format(Date(ultimaSync))}"
        else -> "Ainda não sincronizou"
    }
    Column(
        Modifier.fillMaxWidth().clip(W4.RadiusXl).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusXl).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(60.dp)) {
                Box(
                    Modifier.fillMaxSize().clip(CircleShape).background(W4.SurfaceRaised).border(1.dp, W4.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (logado) {
                        Text(nome!!.trim().firstOrNull()?.uppercase() ?: "W", color = W4.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    } else {
                        LucideIcon(Lucide.User, W4.TextSecondary, size = 28.dp)
                    }
                }
                // bolinha verde = conta conectada e sincronizando
                if (logado) {
                    Box(Modifier.align(Alignment.BottomEnd).size(15.dp).clip(CircleShape).background(W4.Success).border(3.dp, W4.Surface, CircleShape))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (logado) nome!!.ifBlank { "Sua conta" } else "Visitante",
                    color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(subtitulo, color = W4.TextMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumeroTv(naLista, "Na lista", Modifier.weight(1f))
            NumeroTv(filmesVistos, "Filmes vistos", Modifier.weight(1f))
            NumeroTv(seriesVistas, "Séries vistas", Modifier.weight(1f))
        }

        Spacer(Modifier.height(16.dp))
        if (!logado) {
            BotaoPrimarioTv(
                "Entrar ou criar conta", Lucide.UserPlus,
                Modifier.fillMaxWidth().focusRequester(contaFoco).focusProperties { right = versaoFoco }, onClick = onEntrar,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BotaoVidroTv("Sincronizar", Lucide.RefreshCw, Modifier.weight(1f).focusRequester(contaFoco), onClick = onSincronizar)
                BotaoVidroTv("Sair", Lucide.LogOut, Modifier.focusProperties { right = versaoFoco }, onClick = onSair)
            }
        }
    }
}

@Composable
private fun NumeroTv(valor: Int, rotulo: String, modifier: Modifier) {
    val nf = remember { NumberFormat.getInstance(Locale("pt", "BR")) }
    Column(
        modifier.clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.04f)).padding(horizontal = 6.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(nf.format(valor), color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(rotulo, color = W4.TextMuted, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Sobre" fica fixo na coluna da esquerda: na lista que rola ele nunca apareceria, porque não recebe foco. */
@Composable
private fun SobreTv() {
    Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(W4.SurfaceRaised).border(1.dp, W4.Border, CircleShape).padding(6.dp),
            contentAlignment = Alignment.Center,
        ) { Image(painterResource(R.drawable.logo_lobo), null, Modifier.fillMaxSize()) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Bad Wolf TV · versão ${Updater.currentName}", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Dados de filmes e séries do TMDB, que não endossa nem certifica este app.",
                color = W4.TextMuted, fontSize = 11.sp, lineHeight = 15.sp,
            )
        }
    }
}

@Composable
private fun SecaoTv(rotulo: String, rodape: String? = null, conteudo: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            rotulo, color = W4.TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.3.sp, modifier = Modifier.padding(start = 16.dp, bottom = 9.dp),
        )
        Column(
            Modifier.fillMaxWidth().clip(W4.RadiusXl).background(W4.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusXl).padding(6.dp),
            content = conteudo,
        )
        if (!rodape.isNullOrBlank()) {
            Text(rodape, color = W4.TextMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        }
    }
}

@Composable
private fun DivisorTv() = Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(1.dp).background(W4.Border))

/** Linha com texto à esquerda e os botões à direita (só os botões recebem o foco). */
@Composable
private fun LinhaTv(titulo: String, descricao: String?, acao: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (!descricao.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(descricao, color = W4.TextMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }
        Spacer(Modifier.width(18.dp))
        acao()
    }
}

/** Liga/desliga: a linha inteira recebe o foco (fica branca) e o OK troca, como nos ajustes da própria TV. */
@Composable
private fun LinhaInterruptorTv(modifier: Modifier, titulo: String, descricao: String, ligado: Boolean, onToggle: () -> Unit) {
    FocusBox(onClick = onToggle, modifier = modifier.fillMaxWidth(), focusScale = 1.015f, shape = W4.RadiusLg, background = Color.Transparent) { f ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titulo, color = if (f) W4.OnAction else W4.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(3.dp))
                Text(descricao, color = if (f) W4.OnAction.copy(alpha = 0.65f) else W4.TextMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(18.dp))
            InterruptorTv(ligado, f)
        }
    }
}

/** Interruptor em branco neutro (sem ciano, como no celular); com a linha em foco ele inverte as cores. */
@Composable
private fun InterruptorTv(ligado: Boolean, focado: Boolean) {
    val fundo by animateColorAsState(
        when {
            ligado && focado -> W4.OnAction
            ligado -> W4.Action
            focado -> W4.OnAction.copy(alpha = 0.18f)
            else -> Color.White.copy(alpha = 0.14f)
        }, label = "int_fundo",
    )
    val bolinha by animateColorAsState(
        when {
            ligado && focado -> W4.Action
            ligado -> W4.OnAction
            focado -> W4.OnAction
            else -> W4.Text
        }, label = "int_bolinha",
    )
    val desloc by animateDpAsState(if (ligado) 20.dp else 0.dp, tween(200), label = "int_x")
    Box(Modifier.width(48.dp).height(28.dp).clip(W4.Pill).background(fundo).padding(3.dp)) {
        Box(Modifier.offset(x = desloc).size(22.dp).clip(CircleShape).background(bolinha))
    }
}

/**
 * Limpar com confirmação em dois toques (o ClearRow do celular): o 1º OK pede "Confirmar", o 2º apaga.
 * É o mesmo botão que muda de texto, então o foco não pula; se a pessoa não confirmar em 4 s, volta ao normal.
 */
@Composable
private fun BotaoLimparTv(modifier: Modifier, vazio: Boolean, onConfirmar: () -> Unit) {
    var confirmando by remember { mutableStateOf(false) }
    var limpo by remember { mutableStateOf(false) }
    LaunchedEffect(confirmando, limpo) {
        if (confirmando || limpo) {
            delay(if (limpo) 2500 else 4000)
            confirmando = false
            limpo = false
        }
    }
    val texto = when {
        limpo -> "Limpo"
        confirmando -> "Confirmar"
        else -> "Limpar"
    }
    FocusBox(
        onClick = {
            when {
                limpo || vazio && !confirmando -> Unit
                !confirmando -> confirmando = true
                else -> { onConfirmar(); confirmando = false; limpo = true }
            }
        },
        modifier = modifier.height(46.dp).border(1.dp, if (confirmando) W4.Danger else W4.Danger.copy(alpha = 0.45f), W4.Pill),
        shape = W4.Pill, background = if (confirmando) W4.Danger else Color.Transparent, focusScale = 1.05f,
    ) { f ->
        val cor = when {
            f && confirmando -> W4.Danger
            f -> W4.OnAction
            limpo -> W4.Success
            confirmando -> Color.White
            else -> W4.Danger
        }
        Row(Modifier.align(Alignment.Center).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            if (limpo) {
                LucideIcon(Lucide.Check, cor, size = 16.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(texto, color = cor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
