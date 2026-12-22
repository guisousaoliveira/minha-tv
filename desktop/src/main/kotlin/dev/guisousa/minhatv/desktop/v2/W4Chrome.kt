package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.data.Conta
import dev.guisousa.minhatv.data.Updater
import dev.guisousa.minhatv.desktop.ui.Nav
import dev.guisousa.minhatv.desktop.ui.Tab

/*
 * Moldura flutuante do W4LLE no PC (StreamingSection.jsx):
 * - Menu lateral esquerdo (rail estilo Apple TV): ícones soltos sobre degradê escuro; ao passar o mouse,
 *   o degradê abre e os nomes das abas aparecem. Item ativo em pílula branca (W4.Action).
 * - Barra do topo transparente sobre o banner, ganhando fundo escuro suave ao rolar, com logo,
 *   botão de busca em pílula e menu de perfil/conta.
 */

private class ItemRail(
    val tab: Tab,
    val rotulo: String,
    val icone: List<String>,
    val vivo: Boolean = false,
)

private val ITENS_RAIL = listOf(
    ItemRail(Tab.HOME, "Início", Lucide.House),
    ItemRail(Tab.SEARCH, "Buscar", Lucide.Search),
    ItemRail(Tab.MOVIES, "Filmes", Lucide.Film),
    ItemRail(Tab.SHOWS, "Séries", Lucide.Tv),
    ItemRail(Tab.MYLIST, "Minha Lista", Lucide.Bookmark),
)

private val ITEM_VIVO = ItemRail(Tab.LIVE, "TV ao Vivo", Lucide.Radio, vivo = true)
private val ITEM_EVENTOS = ItemRail(Tab.EVENTS, "Eventos", Lucide.Trophy)

@Composable
fun W4Rail(nav: Nav, modifier: Modifier = Modifier) {
    val hoverRail = remember { MutableInteractionSource() }
    val aberto by hoverRail.collectIsHoveredAsState()
    val larguraFundo by animateDpAsState(if (aberto) 340.dp else 104.dp, tween(340, easing = W4Ease), label = "rail_w")
    val alphaFundo by animateFloatAsState(if (aberto) 0.98f else 0.72f, tween(340, easing = W4Ease), label = "rail_a")

    Box(modifier.fillMaxHeight()) {
        // degradê escuro que protege os ícones sobre o banner e expande quando o mouse passa por cima
        Box(
            Modifier.fillMaxHeight().width(larguraFundo).background(
                Brush.horizontalGradient(
                    0f to W4.Bg.copy(alpha = alphaFundo),
                    0.62f to W4.Bg.copy(alpha = if (aberto) 0.92f else 0.32f),
                    1f to Color.Transparent,
                ),
            ),
        )

        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 20.dp)
                .hoverable(hoverRail)
                .padding(end = 24.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            ITENS_RAIL.forEach { item ->
                BotaoRail(
                    item = item,
                    ativo = nav.top == null && nav.tab == item.tab,
                    aberto = aberto,
                ) { nav.selectTab(item.tab) }
            }
            Box(
                Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp)
                    .width(24.dp).height(1.dp).background(Color.White.copy(alpha = 0.15f)),
            )
            BotaoRail(
                item = ITEM_VIVO,
                ativo = nav.top == null && nav.tab == Tab.LIVE,
                aberto = aberto,
            ) { nav.selectTab(Tab.LIVE) }
            BotaoRail(
                item = ITEM_EVENTOS,
                ativo = nav.top == null && nav.tab == Tab.EVENTS,
                aberto = aberto,
            ) { nav.selectTab(Tab.EVENTS) }
        }
    }
}

@Composable
private fun BotaoRail(item: ItemRail, ativo: Boolean, aberto: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val larguraTexto by animateDpAsState(if (aberto) 150.dp else 0.dp, tween(320, easing = W4Ease), label = "lbl_w")
    val alphaTexto by animateFloatAsState(if (aberto) 1f else 0f, tween(260, easing = W4Ease), label = "lbl_a")
    val fundo = when {
        ativo -> W4.Action
        sob -> Color.White.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val cor = when {
        ativo -> W4.OnAction
        sob -> W4.Text
        else -> W4.TextSecondary
    }
    Row(
        Modifier
            .height(44.dp)
            .clip(W4.Pill)
            .background(fundo)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            LucideIcon(item.icone, cor, size = 20.dp, traco = if (ativo) 2.4f else 2f, descricao = item.rotulo)
            if (item.vivo) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(9.dp)
                        .clip(CircleShape).background(W4.Live)
                        .border(1.5.dp, if (ativo) W4.Action else W4.Bg, CircleShape),
                )
            }
        }
        if (larguraTexto > 1.dp) {
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(larguraTexto).alpha(alphaTexto)) {
                Text(
                    item.rotulo, color = cor, fontSize = 15.sp,
                    fontWeight = if (ativo) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

@Composable
fun W4TopBar(nav: Nav, opacidadeFundo: Float, modifier: Modifier = Modifier) {
    val usuario by Conta.usuario.collectAsState()
    val upd by Updater.available.collectAsState()
    val updBusy by Updater.busy.collectAsState()
    var menuAberto by remember { mutableStateOf(false) }

    Box(modifier.fillMaxWidth()) {
        // fundo escuro com degradê que some embaixo (sem linha seca cortando o banner)
        Box(
            Modifier.fillMaxWidth().height(104.dp).alpha(opacidadeFundo).background(
                Brush.verticalGradient(
                    0f to W4.Bg.copy(alpha = 0.98f),
                    0.62f to W4.Bg.copy(alpha = 0.88f),
                    1f to Color.Transparent,
                ),
            ),
        )

        Row(
            // sem a barra do Windows, desce um pouco para dar espaço aos botões da janela e à faixa de arrastar
            Modifier.fillMaxWidth().padding(top = if (dev.guisousa.minhatv.desktop.BarraJanela.ativa) 10.dp else 0.dp).height(72.dp).padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (nav.stack.isNotEmpty()) {
                BotaoIconeVidro(Lucide.ArrowLeft, "Voltar") { menuAberto = false; nav.back() }
                Spacer(Modifier.width(12.dp))
            }

            Row(
                Modifier.clip(W4.RadiusSm).pointerHoverIcon(PointerIcon.Hand)
                    .clickable { menuAberto = false; nav.selectTab(Tab.HOME) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource("logo_lobo_vazado.png"), null, Modifier.size(30.dp))
                Spacer(Modifier.width(9.dp))
                Text("BAD WOLF", color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
            }

            Spacer(Modifier.weight(1f))

            upd?.let { rel ->
                BotaoPrimario(
                    texto = if (updBusy) "Baixando…" else "Atualizar ${rel.name}",
                    icone = Lucide.RefreshCw,
                    compacto = true,
                ) { Updater.installNow() }
                Spacer(Modifier.width(12.dp))
            }

            // Pílula de busca no topo (como o header do W4LLE no PC)
            val buscaHover = remember { MutableInteractionSource() }
            val buscaSob by buscaHover.collectIsHoveredAsState()
            Row(
                Modifier.height(40.dp).clip(W4.Pill)
                    .background(if (buscaSob) Color(0xCC1E222E) else W4.Glass)
                    .border(1.dp, if (buscaSob) W4.BorderStrong else W4.Border, W4.Pill)
                    .hoverable(buscaHover)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = buscaHover, indication = null) {
                        menuAberto = false
                        nav.selectTab(Tab.SEARCH)
                    }
                    .padding(start = 14.dp, end = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LucideIcon(Lucide.Search, if (buscaSob) W4.Text else W4.TextSecondary, size = 16.dp)
                Text("Buscar", color = if (buscaSob) W4.Text else W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            Spacer(Modifier.width(10.dp))

            // Botão redondo de perfil/conta (abre o menu suspenso igual ao site)
            val perfilHover = remember { MutableInteractionSource() }
            val perfilSob by perfilHover.collectIsHoveredAsState()
            val u = usuario
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (perfilSob) Color(0xCC1E222E) else W4.Glass)
                    .border(1.dp, if (u != null || perfilSob) W4.BorderStrong else W4.Border, CircleShape)
                    .hoverable(perfilHover)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = perfilHover, indication = null) { menuAberto = !menuAberto },
                contentAlignment = Alignment.Center,
            ) {
                if (u != null) {
                    Text(
                        u.nome.trim().firstOrNull()?.uppercase() ?: "W",
                        color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(2.dp).size(9.dp)
                            .clip(CircleShape).background(W4.Success).border(1.5.dp, W4.Bg, CircleShape),
                    )
                } else {
                    LucideIcon(Lucide.User, W4.TextSecondary, size = 18.dp, descricao = "Perfil")
                }
            }
        }

        // Menu suspenso de perfil (glass dropdown no canto superior direito)
        AnimatedVisibility(
            visible = menuAberto,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 68.dp, end = 32.dp),
        ) {
            val u = usuario
            Column(
                Modifier.width(240.dp).clip(W4.RadiusLg).background(W4.Surface)
                    .border(1.dp, W4.BorderStrong, W4.RadiusLg).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (u != null) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text("CONECTADO COMO", color = W4.TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Spacer(Modifier.height(3.dp))
                        Text(u.nome.ifBlank { "Sua conta" }, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
                    Spacer(Modifier.height(4.dp))
                }
                ItemMenuPerfil(Lucide.Settings, "Configurações") {
                    menuAberto = false
                    nav.selectTab(Tab.SETTINGS)
                }
                if (u != null) {
                    ItemMenuPerfil(Lucide.LogOut, "Sair da conta", perigo = true) {
                        menuAberto = false
                        Conta.sair()
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                    BotaoPrimario("Entrar", Lucide.LogIn, Modifier.fillMaxWidth(), compacto = true) {
                        menuAberto = false
                        nav.openAuth(0)
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemMenuPerfil(icone: List<String>, rotulo: String, perigo: Boolean = false, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val fundo = when {
        perigo && sob -> W4.Danger.copy(alpha = 0.14f)
        sob -> Color.White.copy(alpha = 0.08f)
        else -> Color.Transparent
    }
    val cor = if (perigo) W4.Danger else W4.Text
    Row(
        Modifier.fillMaxWidth().clip(W4.RadiusSm).background(fundo)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LucideIcon(icone, if (perigo) W4.Danger else W4.TextSecondary, size = 16.dp)
        Text(rotulo, color = cor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun BotaoIconeVidro(icone: List<String>, descricao: String, size: androidx.compose.ui.unit.Dp = 40.dp, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (sob) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, W4.BorderStrong, CircleShape)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, W4.Text, size = 18.dp, descricao = descricao) }
}

@Composable
fun BotaoPrimario(
    texto: String,
    icone: List<String>?,
    modifier: Modifier = Modifier,
    compacto: Boolean = false,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        modifier.height(if (compacto) 40.dp else 48.dp).clip(W4.Pill)
            .background(if (sob) Color.White else W4.Action)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = if (compacto) 18.dp else 26.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let {
            LucideIcon(it, W4.OnAction, size = if (compacto) 15.dp else 18.dp, preenchido = it === Lucide.Play)
            Spacer(Modifier.width(8.dp))
        }
        Text(texto, color = W4.OnAction, fontSize = if (compacto) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun BotaoVidro(
    texto: String,
    icone: List<String>?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        modifier.height(44.dp).clip(W4.Pill)
            .background(if (sob) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, W4.BorderStrong, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icone?.let { LucideIcon(it, W4.Text, size = 17.dp); Spacer(Modifier.width(8.dp)) }
        Text(texto, color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
