package dev.guisousa.minhatv.desktop.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.core.ContaCore
import dev.guisousa.minhatv.data.Conta

/**
 * Cartão avisando que a conta saiu sem a pessoa pedir. Fica até ela entrar de novo ou fechar, inclusive depois de
 * fechar e abrir o app: se sumisse sozinho, quem não estava olhando nunca saberia por que parou de sincronizar.
 */
@Composable
fun ContaSaiuAviso(onEntrar: () -> Unit, modifier: Modifier = Modifier) {
    val nome = Conta.saiuSozinho.collectAsState().value ?: return
    Column(
        modifier.width(380.dp)
            .background(W4.SurfaceRaised, W4.RadiusLg)
            .border(1.dp, W4.BorderStrong, W4.RadiusLg)
            .padding(20.dp),
    ) {
        Text(ContaCore.tituloSaiu(nome), color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(ContaCore.TEXTO_SAIU, color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotaoPrimario("Entrar de novo", null, compacto = true) { Conta.avisoVisto(); onEntrar() }
            BotaoVidro("Agora não", null, Modifier.height(40.dp)) { Conta.avisoVisto() }
        }
    }
}
