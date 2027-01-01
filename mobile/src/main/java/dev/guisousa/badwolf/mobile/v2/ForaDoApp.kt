package dev.guisousa.badwolf.mobile.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.core.FontesWeb

/*
 * O que não está no app e só toca pelo player de outro site. A regra é uma só: botão branco toca no app; botão de vidro
 * com o globo vai para a web.
 */

/** Em cima do botão: diz que o título não está no app antes de a pessoa tocar. */
@Composable
fun AvisoForaDoApp() {
    Row(
        Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(W4.RadiusLg).background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, W4.Border, W4.RadiusLg).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Info, W4.TextSecondary, size = 18.dp)
        Spacer(Modifier.width(11.dp))
        Column {
            Text("Não disponível no app", color = W4.Text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            Text("Dá para assistir pelo player de outro site.", color = W4.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
fun BotaoWeb(texto: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).clip(W4.Pill).background(W4.Glass).border(1.5.dp, Color.White.copy(alpha = 0.34f), W4.Pill)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Globe, W4.Text, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(texto, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Antes de abrir o player de outro site. Aparece até a pessoa marcar "Não mostrar" ([onContinuar] recebe se marcou).
 * [foraDoApp] = o título só existe na web; senão é um título do app em que a pessoa escolheu uma fonte da web.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalWeb(
    foraDoApp: Boolean, serie: Boolean, fonte: FontesWeb.Fonte,
    onTrocar: () -> Unit, onFechar: () -> Unit, onContinuar: (Boolean) -> Unit,
) {
    var naoMostrar by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onFechar,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 480.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = W4.Surface,
        scrimColor = Color.Black.copy(alpha = 0.66f),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 18.dp).width(36.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.2f)))
        },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.09f)), contentAlignment = Alignment.Center) {
                LucideIcon(Lucide.Globe, W4.Text, size = 26.dp)
            }
            Text(
                when { !foraDoApp -> "Assistir pela web"; serie -> "Esta série não está no app"; else -> "Este filme não está no app" },
                Modifier.padding(top = 14.dp), color = W4.Text, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            Text(
                if (serie) "Ela vai abrir no player de outro site, sem sair daqui." else "Ele vai abrir no player de outro site, sem sair daqui.",
                Modifier.padding(top = 6.dp, bottom = 12.dp), color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
            )
            Explica(Lucide.Megaphone, "Pode ter anúncios", "São do outro site. Se aparecer um, é só fechar.")
            Explica(Lucide.RefreshCw, "Não tocou?", "Toque na tela e troque a fonte no alto.")
            Row(
                Modifier.padding(top = 12.dp, bottom = 16.dp).fillMaxWidth().clip(W4.RadiusLg).background(Color.White.copy(alpha = 0.06f))
                    .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Vai abrir em", color = W4.TextMuted, fontSize = 11.5.sp, lineHeight = 15.sp)
                    Text(fonte.nome, color = W4.Text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(fonte.audio.nome, color = W4.TextMuted, fontSize = 11.5.sp, lineHeight = 15.sp)
                }
                Box(
                    Modifier.height(44.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.1f)).clickable(role = Role.Button, onClick = onTrocar).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Trocar", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
            BotaoPrimario("Continuar pela web", Lucide.Globe, Modifier.fillMaxWidth()) { onContinuar(naoMostrar) }
            Box(
                Modifier.padding(top = 4.dp).fillMaxWidth().height(44.dp).clip(W4.Pill).clickable(role = Role.Button, onClick = onFechar),
                contentAlignment = Alignment.Center,
            ) { Text("Agora não", color = W4.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            Row(
                Modifier.height(44.dp).clip(W4.Pill).clickable(role = Role.Checkbox) { naoMostrar = !naoMostrar }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(if (naoMostrar) W4.Action else Color.Transparent)
                        .border(1.5.dp, if (naoMostrar) W4.Action else Color.White.copy(alpha = 0.35f), RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) { if (naoMostrar) LucideIcon(Lucide.Check, W4.OnAction, size = 12.dp, traco = 3.5f, descricao = "Marcado") }
                Spacer(Modifier.width(9.dp))
                Text("Não mostrar este aviso de novo", color = W4.TextSecondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Explica(icone: List<String>, titulo: String, texto: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(W4.RadiusMd).background(Color.White.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
            LucideIcon(icone, W4.Text, size = 18.dp)
        }
        Spacer(Modifier.width(13.dp))
        Column {
            Text(titulo, color = W4.Text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(texto, color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

// ---------- Por cima do player da web ----------

/** Enquanto a página do outro site carrega. Não recebe toque: ele passa para o player. */
@Composable
fun AbrindoPelaWeb(fonte: String) {
    Column(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(Modifier.size(34.dp), color = W4.Action, trackColor = Color.White.copy(alpha = 0.2f), strokeWidth = 3.dp)
        Text("Abrindo pela web…", Modifier.padding(top = 16.dp), color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("$fonte · pode mostrar anúncios antes", Modifier.padding(top = 4.dp), color = W4.TextSecondary, fontSize = 13.sp)
    }
}

/** Passou um tempo e o vídeo não andou. Fica embaixo, para não tampar o play do próprio player, e dá para fechar. */
@Composable
fun NaoEstaTocando(proxima: String, onProxima: () -> Unit, onFechar: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().clip(W4.RadiusXl).background(W4.Surface)
                .border(1.dp, W4.Border, W4.RadiusXl).clickable(interactionSource = null, indication = null) {}
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Não está tocando?", color = W4.Text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Toque no play. Se não abrir, a próxima é $proxima.", color = W4.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(10.dp))
            BotaoPrimario("Tentar outra", Lucide.RefreshCw, compacto = true, onClick = onProxima)
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onFechar), contentAlignment = Alignment.Center) {
                LucideIcon(Lucide.X, W4.TextSecondary, size = 18.dp, descricao = "Fechar")
            }
        }
    }
}
