package dev.guisousa.minhatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import dev.guisousa.minhatv.desktop.v2.Lucide
import dev.guisousa.minhatv.desktop.v2.LucideIcon

private val Minimizar = listOf("M5 12h14")
private val Maximizar = listOf("M5 5h14v14H5z")
private val Restaurar = listOf("M8 8h11v11H8z", "M5 16V5h11")

/**
 * Minimizar, maximizar e fechar desenhados pelo app (a barra de título do Windows foi tirada, ver BarraJanela).
 * Ficam flutuando no canto, transparentes por cima do banner; ao passar o mouse acendem, e o fechar fica vermelho
 * como no Windows. Os tamanhos batem com a área que o BarraJanela reserva para eles.
 */
@Composable
fun BotoesJanela(state: WindowState, onFechar: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier) {
        BotaoJanela(Minimizar, Color.White.copy(alpha = 0.12f)) { state.isMinimized = true }
        val maximizada = state.placement == WindowPlacement.Maximized
        BotaoJanela(if (maximizada) Restaurar else Maximizar, Color.White.copy(alpha = 0.12f)) {
            state.placement = if (maximizada) WindowPlacement.Floating else WindowPlacement.Maximized
        }
        BotaoJanela(Lucide.X, Color(0xFFC42B1C), onFechar)
    }
}

@Composable
private fun BotaoJanela(icone: List<String>, corHover: Color, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.size(BarraJanela.LARGURA_BOTOES_DP.dp / 3, BarraJanela.ALTURA_DP.dp)
            .background(if (sob) corHover else Color.Transparent)
            .hoverable(hover)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LucideIcon(icone, Color.White.copy(alpha = if (sob) 1f else 0.85f), size = 14.dp, traco = 1.5f)
    }
}
