package dev.guisousa.badwolf.mobile.v2

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Barra de baixo do W4LLE no celular (BottomNav.jsx): vidro escuro com linha fina em cima; a aba ativa tem o ícone
 * em cyan (um dos 2 lugares do cyan) com um pontinho em cima, e o texto em branco.
 */
@Composable
fun W4BottomBar(abas: List<Pair<String, List<String>>>, selecionada: Int, temSobreposicao: Boolean, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(W4.Bg.copy(alpha = 0.92f)).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            abas.forEachIndexed { i, (rotulo, icone) ->
                val ativa = i == selecionada && !temSobreposicao
                val cor by animateColorAsState(if (ativa) W4.Brand else W4.TextMuted, label = "cor")
                Column(
                    Modifier.weight(1f).height(64.dp)
                        .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(4.dp).background(if (ativa) W4.Brand else W4.Bg.copy(alpha = 0f), CircleShape))
                    Spacer(Modifier.height(4.dp))
                    LucideIcon(icone, cor, size = 22.dp, traco = if (ativa) 2.3f else 1.8f, descricao = rotulo)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        rotulo, fontSize = 10.5.sp, letterSpacing = (-0.2).sp,
                        fontWeight = if (ativa) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (ativa) W4.Text else W4.TextMuted,
                    )
                }
            }
        }
    }
}
