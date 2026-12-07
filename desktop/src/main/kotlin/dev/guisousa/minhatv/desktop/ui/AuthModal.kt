package dev.guisousa.minhatv.desktop.ui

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
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.data.Conta
import dev.guisousa.minhatv.data.Nuvem
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.desktop.v2.BotaoVidro
import dev.guisousa.minhatv.desktop.v2.Lucide
import dev.guisousa.minhatv.desktop.v2.LucideIcon
import dev.guisousa.minhatv.desktop.v2.W4
import dev.guisousa.minhatv.desktop.v2.W4Ease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Entrar / Criar conta no visual novo, igual ao app de celular e ao site (Auth.jsx): mural de pôsteres em alta
 * andando devagar no fundo, o lobo vazado e o formulário no meio, em cima de um escurecido.
 * A lógica de conta é a mesma de antes (Conta.entrarComSenha / cadastrarComSenha); só o visual mudou.
 * [initialTab]: 0 = Entrar, 1 = Criar conta. Esc ou "Continuar sem conta" fecham.
 */
@Composable
fun AuthModal(
    initialTab: Int = 0,
    onDismiss: () -> Unit,
) {
    var aba by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, 1)) }
    var usuario by remember { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var confirmar by remember { mutableStateOf("") }
    var erro by remember { mutableStateOf<String?>(null) }
    var carregando by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focoUsuario = remember { FocusRequester() }
    val criando = aba == 1

    LaunchedEffect(aba) {
        erro = null
        runCatching { focoUsuario.requestFocus() }
    }
    DisposableEffect(Unit) {
        onDispose { campoDeTextoFocado = false }
    }

    fun fecharSemConta() {
        if (carregando) return
        Conta.marcarBoasVindasVistas()
        onDismiss()
    }

    fun enviar() {
        if (carregando) return
        // mesmas checagens do celular: avisa na hora em vez de esperar o servidor recusar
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
                senha = ""; confirmar = ""
                Conta.marcarBoasVindasVistas()
                Nuvem.sincronizar(forcar = true)
                onDismiss()
            } else erro = res
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(W4.Bg)
            // engole os cliques para não chegarem na tela de trás
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) { fecharSemConta(); true } else false
            },
    ) {
        MuralPosters()
        // escurece o mural: os pôsteres aparecem nas bordas e o meio fica quase preto para o formulário ler bem
        Box(Modifier.fillMaxSize().background(W4.Bg.copy(alpha = 0.55f)))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val raio = with(LocalDensity.current) { (maxWidth * 0.55f).toPx() }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        0f to W4.Bg, 0.45f to W4.Bg.copy(alpha = 0.92f), 1f to W4.Bg.copy(alpha = 0.2f),
                        radius = raio,
                    ),
                ),
            )
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 48.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Marca()
                Spacer(Modifier.height(28.dp))
                Abas(listOf("Entrar", "Criar conta"), aba) { if (!carregando) { aba = it; erro = null } }
                Spacer(Modifier.height(20.dp))

                AnimatedVisibility(
                    criando,
                    enter = fadeIn(tween(240, easing = W4Ease)) + expandVertically(tween(240, easing = W4Ease)),
                    exit = fadeOut(tween(150)) + shrinkVertically(tween(240, easing = W4Ease)),
                ) {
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

                Campo(
                    usuario, { usuario = it; erro = null }, if (criando) "Crie um nome de usuário" else "Seu usuário", Lucide.User,
                    modifier = Modifier.focusRequester(focoUsuario), aoConcluir = ::enviar,
                )
                Spacer(Modifier.height(14.dp))
                Campo(
                    senha, { senha = it; erro = null }, if (criando) "Crie uma senha (mínimo 6)" else "Sua senha", Lucide.Lock,
                    senha = true, aoConcluir = ::enviar,
                )
                AnimatedVisibility(
                    criando,
                    enter = fadeIn(tween(240, easing = W4Ease)) + expandVertically(tween(240, easing = W4Ease)),
                    exit = fadeOut(tween(150)) + shrinkVertically(tween(240, easing = W4Ease)),
                ) {
                    Campo(
                        confirmar, { confirmar = it; erro = null }, "Repita a senha", Lucide.Check,
                        modifier = Modifier.padding(top = 14.dp), senha = true, aoConcluir = ::enviar,
                    )
                }

                AnimatedVisibility(
                    erro != null,
                    enter = fadeIn(tween(240)) + expandVertically(tween(240, easing = W4Ease)),
                    exit = fadeOut(tween(150)) + shrinkVertically(tween(240, easing = W4Ease)),
                ) {
                    Text(
                        erro.orEmpty(), color = W4.Danger, fontSize = 13.5.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(W4.RadiusSm)
                            .background(W4.Danger.copy(alpha = 0.1f)).padding(10.dp),
                    )
                }

                Spacer(Modifier.height(22.dp))
                BotaoGrande(
                    if (criando) "Criar e sincronizar" else "Acessar conta",
                    if (criando) Lucide.UserPlus else Lucide.Play,
                    carregando,
                    ::enviar,
                )
            }
        }

        // canto de cima, abaixo da barra da janela (que é transparente)
        BotaoVidro("Continuar sem conta", Lucide.ArrowLeft, Modifier.align(Alignment.TopStart).padding(start = 32.dp, top = 44.dp)) {
            fecharSemConta()
        }
    }
}

/** Lobo vazado + nome e a chamada. */
@Composable
private fun Marca() {
    Image(painterResource("logo_lobo_vazado.png"), null, Modifier.height(56.dp))
    Spacer(Modifier.height(14.dp))
    Text("BAD WOLF TV", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
    Spacer(Modifier.height(22.dp))
    Text(
        "Filmes, séries e TV ao vivo.\nTudo num lugar só.", color = W4.Text, textAlign = TextAlign.Center,
        fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        "Entre para ver sua lista e continuar de onde parou, em qualquer tela.", color = W4.TextSecondary,
        textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.widthIn(max = 340.dp),
    )
}

/**
 * Colunas de pôsteres do que está em alta, inclinadas e andando devagar (umas sobem, outras descem), como no site.
 * A lista de cada coluna vem duas vezes seguidas: quando anda metade, recomeça sem dar para notar o pulo.
 * O movimento fica só no graphicsLayer, então não recompõe a tela a cada quadro (só redesenha).
 */
@Composable
private fun MuralPosters() {
    val posters by produceState<List<String>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { Repository.tmdb.lista("/trending/all/week") }.getOrDefault(emptyList())
        }.mapNotNull { TmdbCore.Companion.img(it.poster, "w342") }
    }
    if (posters.size < 6) return
    val tempo = rememberInfiniteTransition(label = "mural")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val colunas = 7
        val espaco = 14.dp
        val largura = (maxWidth * 1.3f - espaco * (colunas - 1)) / colunas
        val porColuna = maxOf(6, posters.size / 2)
        val alturaLista = with(LocalDensity.current) { ((largura * 1.5f + espaco) * porColuna).toPx() }
        Row(
            Modifier.requiredSize(maxWidth * 1.3f, maxHeight * 1.5f).align(Alignment.Center)
                .graphicsLayer { rotationZ = -8f },
            horizontalArrangement = Arrangement.spacedBy(espaco, Alignment.CenterHorizontally),
        ) {
            repeat(colunas) { c ->
                val desce = c % 2 == 1
                val andou by tempo.animateFloat(
                    0f, 1f, infiniteRepeatable(tween(90_000 + c * 11_000, easing = LinearEasing), RepeatMode.Restart), label = "c$c",
                )
                val lista = remember(posters, c) { List(porColuna) { posters[(c * 5 + it) % posters.size] } }
                Column(
                    Modifier.width(largura).fillMaxHeight().wrapContentHeight(Alignment.Top, unbounded = true)
                        .graphicsLayer { translationY = -alturaLista * (if (desce) 1f - andou else andou) },
                    verticalArrangement = Arrangement.spacedBy(espaco),
                ) {
                    (lista + lista).forEach { url ->
                        NetImage(url, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface))
                    }
                }
            }
        }
    }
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
                    Modifier.width(cada).height(42.dp).clip(W4.Pill).pointerHoverIcon(PointerIcon.Hand).clickable { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(r, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (i == ativa) W4.OnAction else W4.TextSecondary)
                }
            }
        }
    }
}

private val CampoShape = RoundedCornerShape(14.dp)

/**
 * Campo .field do site: 52 de altura, ícone à esquerda, fundo branco 6% (10% com foco) e olho para mostrar a senha.
 * Enter envia e Tab pula para o próximo campo (no PC é assim que se preenche formulário).
 */
@Composable
private fun Campo(
    valor: String, onChange: (String) -> Unit, dica: String, icone: List<String>,
    modifier: Modifier = Modifier, senha: Boolean = false, aoConcluir: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val foco = remember { MutableInteractionSource() }
    val focado by foco.collectIsFocusedAsState()
    var mostrar by remember { mutableStateOf(false) }
    LaunchedEffect(focado) { campoDeTextoFocado = focado }
    BasicTextField(
        valor, onChange, singleLine = true, interactionSource = foco,
        textStyle = TextStyle(fontFamily = W4.Inter, color = W4.Text, fontSize = 16.sp),
        cursorBrush = SolidColor(W4.Text),
        visualTransformation = if (senha && !mostrar) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (ev.key) {
                Key.Enter, Key.NumPadEnter -> { aoConcluir(); true }
                Key.Tab -> { focusManager.moveFocus(if (ev.isShiftPressed) FocusDirection.Previous else FocusDirection.Next); true }
                else -> false
            }
        },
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
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).pointerHoverIcon(PointerIcon.Hand).clickable { mostrar = !mostrar },
                        contentAlignment = Alignment.Center,
                    ) {
                        LucideIcon(
                            if (mostrar) Lucide.EyeOff else Lucide.Eye, W4.TextMuted, size = 18.dp,
                            descricao = if (mostrar) "Esconder senha" else "Mostrar senha",
                        )
                    }
                } else Spacer(Modifier.width(16.dp))
            }
        },
    )
}

/** Botão branco de 52 (o "Acessar conta" do site), com rodinha enquanto espera o servidor. */
@Composable
private fun BotaoGrande(texto: String, icone: List<String>, carregando: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(W4.Pill)
            .background(W4.Action.copy(alpha = if (carregando) 0.6f else if (sob) 0.88f else 1f))
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, enabled = !carregando, onClick = onClick),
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
