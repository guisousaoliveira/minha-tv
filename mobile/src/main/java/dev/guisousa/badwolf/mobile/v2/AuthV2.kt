package dev.guisousa.badwolf.mobile.v2

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.R
import dev.guisousa.badwolf.mobile.data.Conta
import dev.guisousa.badwolf.mobile.data.Nuvem
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.minhatv.core.TmdbCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Entrar / Criar conta do Beta, igual à tela nova do site (Auth.jsx): mural de pôsteres em alta andando no fundo,
 * o lobo vazado (sem o quadrado preto da logo antiga) e o formulário embaixo, no degradê escuro.
 * A lógica de conta é a mesma da tela antiga (Conta.entrarComSenha / cadastrarComSenha); só o visual mudou.
 */
@Composable
fun AuthV2(isOnboarding: Boolean, onDone: () -> Unit) {
    val usuarioAtual by Conta.usuario.collectAsState()
    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        MuralPosters()
        // escurece o mural: deixa ver os pôsteres em cima e o formulário embaixo no preto
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to W4.Bg.copy(alpha = 0.35f), 0.24f to W4.Bg.copy(alpha = 0.6f),
                    0.46f to W4.Bg.copy(alpha = 0.95f), 0.62f to W4.Bg,
                ),
            ),
        )
        val conectado = usuarioAtual
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            // altura mínima = a tela: o botão fica em cima e o resto encosta embaixo; com o teclado aberto, rola
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 40.dp)) {
                    BotaoVidro(if (isOnboarding && conectado == null) "Continuar sem conta" else "Voltar", Lucide.ArrowLeft) {
                        if (isOnboarding) Conta.jaViuBoasVindas = true
                        onDone()
                    }
                }
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Marca(conectado == null)
                    Spacer(Modifier.height(28.dp))
                    if (conectado != null) ContaConectada(conectado.nome) else Formulario(onDone)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------

/** Lobo vazado + nome, e a chamada (só quando ainda não tem conta). */
@Composable
private fun Marca(comChamada: Boolean) {
    Image(painterResource(R.drawable.logo_lobo_vazado), null, Modifier.height(56.dp))
    Spacer(Modifier.height(14.dp))
    Text("BAD WOLF TV", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
    if (comChamada) {
        Spacer(Modifier.height(22.dp))
        Text(
            "Filmes, séries e TV ao vivo.\nTudo num lugar só.", color = W4.Text, textAlign = TextAlign.Center,
            fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Entre para ver sua lista e continuar de onde parou, em qualquer tela.", color = W4.TextSecondary,
            textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.widthIn(max = 320.dp),
        )
    }
}

/**
 * Colunas de pôsteres do que está em alta, inclinadas e andando devagar (umas sobem, outras descem), como no site.
 * A lista de cada coluna vem duas vezes seguidas: quando anda metade, recomeça sem dar para notar o pulo.
 */
@Composable
private fun MuralPosters() {
    val posters by produceState<List<String>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { Repository.tmdb.lista("/trending/all/week") }.getOrDefault(emptyList())
        }.mapNotNull { TmdbCore.img(it.poster, "w342") }
    }
    if (posters.size < 6) return
    val tempo = rememberInfiniteTransition(label = "mural")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val largura = maxWidth * 0.36f
        val espaco = 12.dp
        val porColuna = maxOf(6, posters.size / 2)
        val alturaLista = with(LocalDensity.current) { ((largura * 1.5f + espaco) * porColuna).toPx() }
        Row(
            Modifier.requiredSize(maxWidth * 1.4f, maxHeight * 1.4f).align(Alignment.Center)
                .graphicsLayer { rotationZ = -8f },
            horizontalArrangement = Arrangement.spacedBy(espaco, Alignment.CenterHorizontally),
        ) {
            repeat(4) { c ->
                val desce = c % 2 == 1
                val andou by tempo.animateFloat(
                    0f, 1f, infiniteRepeatable(tween(80_000 + c * 13_000, easing = LinearEasing), RepeatMode.Restart), label = "c$c",
                )
                val lista = List(porColuna) { posters[(c * 5 + it) % posters.size] }
                Column(
                    Modifier.width(largura).fillMaxHeight().wrapContentHeight(Alignment.Top, unbounded = true)
                        .graphicsLayer { translationY = -alturaLista * (if (desce) 1f - andou else andou) },
                    verticalArrangement = Arrangement.spacedBy(espaco),
                ) {
                    (lista + lista).forEach { url ->
                        AsyncImage(
                            url, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun Formulario(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var aba by rememberSaveable { mutableIntStateOf(0) } // 0 = Entrar, 1 = Criar conta
    var usuario by rememberSaveable { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var confirmar by remember { mutableStateOf("") }
    var erro by remember { mutableStateOf<String?>(null) }
    var carregando by remember { mutableStateOf(false) }
    val criando = aba == 1

    fun enviar() {
        if (carregando) return
        keyboard?.hide()
        erro = when {
            criando && usuario.trim().length < 3 -> "O usuário precisa ter pelo menos 3 caracteres."
            criando && senha.length < 6 -> "A senha precisa ter pelo menos 6 caracteres."
            criando && senha != confirmar -> "As senhas não coincidem."
            else -> null
        }
        if (erro != null) return
        carregando = true
        scope.launch {
            val res = if (criando) Conta.cadastrarComSenha(usuario, senha) else Conta.entrarComSenha(usuario, senha)
            carregando = false
            if (res == null) {
                Conta.jaViuBoasVindas = true
                senha = ""; confirmar = ""
                Toast.makeText(context, if (criando) "Conta criada! Sincronizando…" else "Conectado! Sincronizando sua lista…", Toast.LENGTH_SHORT).show()
                onDone()
            } else erro = res
        }
    }

    Abas(listOf("Entrar", "Criar conta"), aba) { aba = it; erro = null }
    Spacer(Modifier.height(20.dp))

    AnimatedVisibility(criando, enter = fadeIn(tween(240, easing = W4Ease)) + expandVertically(tween(240, easing = W4Ease)), exit = fadeOut(tween(150)) + shrinkVertically(tween(240, easing = W4Ease))) {
        Row(
            Modifier.padding(bottom = 16.dp).fillMaxWidth().clip(W4.RadiusSm).background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusSm).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LucideIcon(Lucide.Info, W4.TextSecondary, size = 20.dp)
            Text(
                "100% anônimo. Sem e-mail: usuário e senha servem só para sincronizar sua lista entre aparelhos.",
                color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }

    Campo(usuario, { usuario = it; erro = null }, if (criando) "Crie um nome de usuário" else "Seu usuário", Lucide.User, ImeAction.Next)
    Spacer(Modifier.height(14.dp))
    Campo(
        senha, { senha = it; erro = null }, if (criando) "Crie uma senha (mínimo 6)" else "Sua senha", Lucide.Lock,
        if (criando) ImeAction.Next else ImeAction.Done, senha = true, aoConcluir = { if (!criando) enviar() },
    )
    AnimatedVisibility(criando, enter = fadeIn(tween(240, easing = W4Ease)) + expandVertically(tween(240, easing = W4Ease)), exit = fadeOut(tween(150)) + shrinkVertically(tween(240, easing = W4Ease))) {
        Campo(
            confirmar, { confirmar = it; erro = null }, "Repita a senha", Lucide.Check, ImeAction.Done,
            senha = true, aoConcluir = { enviar() }, modifier = Modifier.padding(top = 14.dp),
        )
    }

    AnimatedVisibility(erro != null, enter = fadeIn(tween(240)) + expandVertically(tween(240, easing = W4Ease)), exit = fadeOut(tween(150)) + shrinkVertically(tween(240, easing = W4Ease))) {
        Text(
            erro.orEmpty(), color = W4.Danger, fontSize = 13.5.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(W4.RadiusSm).background(W4.Danger.copy(alpha = 0.1f)).padding(10.dp),
        )
    }

    Spacer(Modifier.height(22.dp))
    BotaoGrande(
        if (criando) "Criar e sincronizar" else "Acessar conta", if (criando) Lucide.UserPlus else Lucide.Play, carregando,
    ) { enviar() }
}

/** Abas em pílula de vidro com a parte ativa branca deslizando (SegmentedTabs do site). */
@Composable
private fun Abas(rotulos: List<String>, ativa: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(4.dp),
    ) {
        val cada = maxWidth / rotulos.size
        val x by animateDpAsState(cada * ativa, tween(240, easing = W4Ease), label = "aba")
        Box(Modifier.offset(x = x).width(cada).height(42.dp).clip(W4.Pill).background(W4.Action))
        Row {
            rotulos.forEachIndexed { i, r ->
                Box(
                    Modifier.width(cada).height(42.dp).clip(W4.Pill).clickable { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(r, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (i == ativa) W4.OnAction else W4.TextSecondary)
                }
            }
        }
    }
}

private val CampoShape = RoundedCornerShape(14.dp)

/** Campo .field do site: 52 de altura, ícone à esquerda, fundo branco 6% (10% com foco) e olho para mostrar a senha. */
@Composable
private fun Campo(
    valor: String, onChange: (String) -> Unit, dica: String, icone: List<String>, acao: ImeAction,
    modifier: Modifier = Modifier, senha: Boolean = false, aoConcluir: () -> Unit = {},
) {
    val foco = remember { MutableInteractionSource() }
    val focado by foco.collectIsFocusedAsState()
    var mostrar by remember { mutableStateOf(false) }
    BasicTextField(
        valor, onChange, singleLine = true, interactionSource = foco,
        textStyle = TextStyle(fontFamily = W4.Inter, color = W4.Text, fontSize = 16.sp),
        cursorBrush = SolidColor(W4.Text),
        visualTransformation = if (senha && !mostrar) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = acao, keyboardType = if (senha) KeyboardType.Password else KeyboardType.Text),
        keyboardActions = KeyboardActions(onDone = { aoConcluir() }),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { campo ->
            Row(
                Modifier.fillMaxWidth().height(52.dp).clip(CampoShape)
                    .background(Color.White.copy(alpha = if (focado) 0.1f else 0.06f))
                    .border(1.dp, if (focado) W4.BorderStrong else W4.Border, CampoShape).padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LucideIcon(icone, W4.TextMuted, size = 18.dp)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (valor.isEmpty()) Text(dica, color = W4.TextMuted, fontSize = 16.sp, maxLines = 1)
                    campo()
                }
                if (senha) {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable { mostrar = !mostrar }, contentAlignment = Alignment.Center) {
                        LucideIcon(if (mostrar) Lucide.EyeOff else Lucide.Eye, W4.TextMuted, size = 18.dp, descricao = if (mostrar) "Esconder senha" else "Mostrar senha")
                    }
                } else Spacer(Modifier.width(16.dp))
            }
        },
    )
}

/** Botão branco de 52 (o "Acessar conta" do site), com rodinha enquanto espera o servidor. */
@Composable
private fun BotaoGrande(texto: String, icone: List<String>, carregando: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(W4.Pill).background(W4.Action.copy(alpha = if (carregando) 0.6f else 1f))
            .clickable(enabled = !carregando, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (carregando) CircularProgressIndicator(color = W4.OnAction, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        else {
            LucideIcon(icone, W4.OnAction, size = 18.dp, preenchido = icone === Lucide.Play)
            Spacer(Modifier.width(10.dp))
            Text(texto, color = W4.OnAction, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------

private val horaFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

/** Já conectado (aberto pelo perfil): quem está na conta, quando sincronizou, sincronizar e sair. */
@Composable
private fun ContaConectada(nome: String) {
    val context = LocalContext.current
    val ultima by Nuvem.ultima.collectAsState()
    val sincronizando by Nuvem.sincronizando.collectAsState()
    var confirmarSair by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().clip(W4.RadiusXl).background(W4.Glass).border(1.dp, W4.Border, W4.RadiusXl).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)).border(1.dp, W4.BorderStrong, CircleShape), contentAlignment = Alignment.Center) {
            Text(nome.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "W", color = W4.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(W4.Success))
            Text(nome.ifBlank { "Sua conta" }, color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                sincronizando -> "Sincronizando agora…"
                ultima == 0L -> "Sincronização ativa"
                else -> "Sincronizado às ${horaFmt.format(Date(ultima))}"
            },
            color = W4.TextSecondary, fontSize = 13.sp,
        )
        Spacer(Modifier.height(22.dp))
        BotaoGrande("Sincronizar agora", Lucide.RefreshCw, false) {
            Nuvem.sincronizar(forcar = true)
            Toast.makeText(context, "Sincronizando…", Toast.LENGTH_SHORT).show()
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(W4.Pill).clickable { confirmarSair = true },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(Lucide.LogOut, W4.Danger, size = 17.dp)
            Spacer(Modifier.width(8.dp))
            Text("Sair da conta", color = W4.Danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    if (confirmarSair) {
        AlertDialog(
            onDismissRequest = { confirmarSair = false },
            title = { Text("Sair da conta?", color = W4.Text) },
            text = { Text("O app continua funcionando neste celular, só para de sincronizar.", color = W4.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    Conta.sair()
                    confirmarSair = false
                    Toast.makeText(context, "Você saiu da conta.", Toast.LENGTH_SHORT).show()
                }) { Text("Sair", color = W4.Danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirmarSair = false }) { Text("Cancelar", color = W4.TextSecondary) } },
            containerColor = W4.SurfaceRaised,
        )
    }
}
