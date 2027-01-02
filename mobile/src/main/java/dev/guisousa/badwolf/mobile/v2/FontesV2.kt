package dev.guisousa.badwolf.mobile.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.minhatv.core.CanaisWeb
import dev.guisousa.minhatv.core.FontesWeb
import dev.guisousa.minhatv.core.TmdbCore
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale

private const val FAVORITAS = "fontes_favoritas"
private val FILTROS = listOf("Todas" to null, "Dublado" to FontesWeb.Audio.DUBLADO, "Legendado" to FontesWeb.Audio.LEGENDADO)

private fun favoritasGuardadas() = LocalStore.lerTexto(FAVORITAS).orEmpty().split(',').filter { it.isNotBlank() }

/** A próxima a tentar, na mesma ordem da folha (favoritas primeiro). */
fun proximaFonte(atual: String, testadas: Set<String>, canal: String? = null): FontesWeb.Fonte =
    FontesWeb.proxima(if (canal != null) fontesDoCanal(canal) else FontesWeb.lista(favoritasGuardadas()), atual, testadas)

/** As fontes da web de um canal ao vivo, favoritas primeiro. Vazio = o canal não tem. */
fun fontesDoCanal(canal: String): List<FontesWeb.Fonte> = CanaisWeb.fontes(canal, favoritasGuardadas())

/**
 * A escolha da fonte, igual à do site: folha que sobe de baixo, com filtro de áudio, favoritas e a próxima a tentar.
 * Serve a tela do título (em pé) e o player (deitado). [atual] é a fonte marcada e [testadas] as já abertas neste título.
 * Com [canal] mostra as do canal ao vivo, que não têm filtro de áudio.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaDeFontes(
    atual: String?,
    testadas: Set<String>,
    serie: Boolean,
    onFechar: () -> Unit,
    onNavegador: (() -> Unit)? = null,
    canal: String? = null,
    onEscolher: (FontesWeb.Fonte) -> Unit,
) {
    val tela = LocalConfiguration.current
    val larga = tela.screenWidthDp >= 560
    val colunas = if (larga) 4 else 2
    var audio by remember { mutableStateOf<FontesWeb.Audio?>(null) }
    var favoritas by remember { mutableStateOf(favoritasGuardadas()) }
    // a ordem só muda ao abrir de novo ou trocar o filtro: marcar a estrela não pode fazer o cartão fugir do dedo
    val lista = remember(audio) { if (canal != null) fontesDoCanal(canal) else FontesWeb.lista(favoritas, audio) }
    val (podemFalhar, boas) = remember(lista) { lista.partition { it.instavel && it.id !in favoritas } }

    @Composable
    fun grade(fontes: List<FontesWeb.Fonte>) = fontes.chunked(colunas).forEach { linha ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            linha.forEach { f ->
                CartaoFonte(
                    f, f.id == atual, f.id in testadas, f.id in favoritas, Modifier.weight(1f),
                    detalhe = if (canal != null) "Ao vivo" else f.audio.nome,
                    onFavorita = {
                        favoritas = if (f.id in favoritas) favoritas - f.id else favoritas + f.id
                        LocalStore.gravarTexto(FAVORITAS, favoritas.joinToString(","))
                    },
                ) { onEscolher(f) }
            }
            repeat(colunas - linha.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onFechar,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 760.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = W4.Surface,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        // deitado não sobra altura para o puxador
        dragHandle = if (larga) null else ({
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).width(36.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.2f)))
        }),
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = (tela.screenHeightDp * 0.88f).dp).padding(horizontal = 16.dp)) {
            if (larga) {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Fontes da web", Modifier.weight(1f), color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (canal == null) Abas(audio, Modifier.width(320.dp)) { audio = it }
                }
            } else {
                Text("Fontes da web", Modifier.padding(top = 8.dp), color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Se uma não tocar, tente a próxima.", Modifier.padding(top = 2.dp), color = W4.TextSecondary, fontSize = 13.sp)
                if (canal == null) Abas(audio, Modifier.fillMaxWidth().padding(vertical = 14.dp)) { audio = it }
                else Spacer(Modifier.height(14.dp))
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                grade(boas)
                if (podemFalhar.isNotEmpty()) {
                    Text(
                        "Podem pedir uma verificação ou não abrir", Modifier.padding(top = 8.dp, bottom = 10.dp),
                        color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                    grade(podemFalhar)
                }
                onNavegador?.let { abrir ->
                    Row(
                        Modifier.fillMaxWidth().clip(W4.RadiusMd).clickable(onClick = abrir).padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LucideIcon(Lucide.ExternalLink, W4.TextMuted, size = 14.dp)
                        Spacer(Modifier.width(7.dp))
                        Text("Abrir no navegador", color = W4.TextMuted, fontSize = 13.sp)
                    }
                }
            }
            if (testadas.isNotEmpty()) {
                val proxima = FontesWeb.proxima(lista, atual, testadas)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(W4.RadiusLg).background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, W4.Border, W4.RadiusLg).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Não abriu?", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        val n = testadas.size
                        Text(
                            "$n já testada${if (n > 1) "s" else ""} neste ${if (canal != null) "canal" else if (serie) "episódio" else "filme"}. A próxima é ${proxima.nome}.",
                            color = W4.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    BotaoPrimario("Testar a próxima", null, compacto = true) { onEscolher(proxima) }
                }
            } else Spacer(Modifier.height(8.dp))
        }
    }
}

/** "Qual destes é?": o catálogo não sabe o código deste título e o nome serve para mais de um. [achados] null = procurando. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaDeTitulos(
    nome: String, serie: Boolean, achados: List<TmdbCore.Item>?, falhou: Boolean,
    onFechar: () -> Unit, onTentar: () -> Unit, onEscolher: (TmdbCore.Item) -> Unit,
) {
    val altura = LocalConfiguration.current.screenHeightDp
    ModalBottomSheet(
        onDismissRequest = onFechar,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 560.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = W4.Surface,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).width(36.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.2f)))
        },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = (altura * 0.8f).dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val lista = achados.orEmpty()
            Text(
                if (lista.isEmpty()) "Fontes da web" else if (serie) "Qual destas séries é?" else "Qual destes filmes é?",
                Modifier.padding(top = 8.dp), color = W4.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                when {
                    falhou -> "Não consegui procurar agora. Confira a internet."
                    achados == null -> "Procurando “$nome”…"
                    lista.isEmpty() -> "Não achei “$nome” na web."
                    else -> "Toque no certo. O app lembra da próxima vez."
                },
                Modifier.padding(top = 2.dp, bottom = 14.dp), color = W4.TextSecondary, fontSize = 13.sp,
            )
            if (falhou) BotaoPrimario("Tentar de novo", Lucide.RefreshCw, Modifier.fillMaxWidth(), onClick = onTentar)
            lista.forEach { i ->
                Row(
                    Modifier.fillMaxWidth().clip(W4.RadiusMd).clickable { onEscolher(i) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        TmdbCore.img(i.poster, "w154"), null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(52.dp).height(78.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised),
                    )
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(i.titulo, color = W4.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(i.ano ?: "Sem data", Modifier.padding(top = 2.dp), color = W4.TextMuted, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Abas(ativa: FontesWeb.Audio?, modifier: Modifier, onEscolher: (FontesWeb.Audio?) -> Unit) {
    Row(modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.Border, W4.Pill).padding(4.dp)) {
        FILTROS.forEach { (nome, audio) ->
            val marcada = audio == ativa
            Box(
                Modifier.weight(1f).clip(W4.Pill).background(if (marcada) W4.Action else Color.Transparent)
                    .clickable { onEscolher(audio) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(nome, color = if (marcada) W4.OnAction else W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun CartaoFonte(
    fonte: FontesWeb.Fonte, marcada: Boolean, testada: Boolean, favorita: Boolean, modifier: Modifier, detalhe: String,
    onFavorita: () -> Unit, onClick: () -> Unit,
) {
    val corNome = when { marcada -> W4.OnAction; testada -> W4.TextMuted; else -> W4.Text }
    val corDetalhe = if (marcada) W4.OnAction.copy(alpha = 0.6f) else W4.TextMuted
    Row(
        modifier.height(54.dp).clip(W4.RadiusMd).background(if (marcada) W4.Action else Color.White.copy(alpha = 0.06f)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    fonte.nome, Modifier.weight(1f, fill = false), color = corNome, fontSize = 14.sp, lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (marcada) { Spacer(Modifier.width(5.dp)); LucideIcon(Lucide.Check, W4.OnAction, size = 14.dp, traco = 3f) }
            }
            Text(
                if (testada && !marcada) "Já testada" else detalhe,
                color = corDetalhe, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.width(42.dp).fillMaxHeight().clickable(onClick = onFavorita), contentAlignment = Alignment.Center) {
            LucideIcon(
                Lucide.Star, if (marcada) W4.OnAction else if (favorita) W4.Warning else W4.TextMuted, size = 16.dp, preenchido = favorita,
                descricao = if (favorita) "Tirar ${fonte.nome} das favoritas" else "Favoritar ${fonte.nome}",
            )
        }
    }
}
