package dev.guisousa.badwolf.mobile.v2

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Item da barra inferior do Beta (pontoVivo desenha o indicador vermelho no ícone do Ao vivo, como o site). */
class AbaBarra(val rotulo: String, val icone: List<String>, val pontoVivo: Boolean = false)

/**
 * Barra de baixo do W4LLE no celular (BottomNav.jsx): vidro escuro com linha fina em cima; a aba ativa tem o ícone
 * em cyan (um dos 2 lugares do cyan) com um pontinho em cima, e o texto em branco.
 */
@Composable
fun W4BottomBar(abas: List<AbaBarra>, selecionada: Int, temSobreposicao: Boolean, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(W4.Bg.copy(alpha = 0.92f)).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            abas.forEachIndexed { i, aba ->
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
                    Box {
                        LucideIcon(aba.icone, cor, size = 22.dp, traco = if (ativa) 2.3f else 1.8f, descricao = aba.rotulo)
                        if (aba.pontoVivo) {
                            Box(
                                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(9.dp)
                                    .clip(CircleShape).background(W4.Live).border(1.5.dp, W4.Bg, CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        aba.rotulo, fontSize = 10.5.sp, letterSpacing = (-0.2).sp,
                        fontWeight = if (ativa) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (ativa) W4.Text else W4.TextMuted,
                    )
                }
            }
        }
    }
}
