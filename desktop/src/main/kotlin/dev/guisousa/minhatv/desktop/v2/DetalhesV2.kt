package dev.guisousa.minhatv.desktop.v2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.guisousa.minhatv.core.NuvemCore
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.ContentType
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Ficha
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.data.UserLibrary
import dev.guisousa.minhatv.desktop.ui.LocalNav
import dev.guisousa.minhatv.desktop.ui.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Tela de Detalhes do Windows no visual do W4LLE (DetailsView do site no PC): fundo panorâmico sem texto ocupando a
 * tela, logo do título embaixo à esquerda, botão branco de Assistir com a linha de progresso e, rolando, as seções
 * Episódios, Elenco, Trailers, Recomendações e Detalhes. O TMDB só enfeita: o que toca, a Minha lista, o "visto" e a
 * versão continuam com a mesma lógica da tela antiga (ui/Details.kt), que fica de reserva.
 */

/** Resultado da busca no TMDB; null = ainda carregando (para não trocar a imagem na frente da pessoa). */
private class Carga(val d: TmdbCore.Detalhes?)

@Composable
private fun rememberDetalhes(tipo: String, tmdb: Long?): Carga? =
    produceState<Carga?>(null, tipo, tmdb) {
        value = Carga(
            if (tmdb == null || !Repository.tmdb.temChave) null
            else withContext(Dispatchers.IO) { runCatching { Repository.tmdb.detalhes(tipo, tmdb) }.getOrNull() },
        )
    }.value

/** Mensagem curta que aparece embaixo ("Adicionado à Minha lista") e some sozinha. */
private class Aviso { var texto by mutableStateOf<String?>(null); var vez by mutableIntStateOf(0) }

private fun Aviso.mostrar(t: String) { texto = t; vez++ }

// =====================================================================================================================
// Filme
// =====================================================================================================================

@Composable
fun DetalhesFilmeDesktop(e: Entry, onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val user by UserLibrary.state.collectAsState()
    val destaque = remember(e.url) { Repository.destaque(e.url) }
    val ficha by produceState<Ficha?>(null, e.url) { value = Repository.fichaDe(e.url) }
    val versoes = remember(e.url) { Repository.movieVersions(e) }
    val tmdbId = remember(e.url) { Repository.tmdbDe(e) }
    val carga = rememberDetalhes("movie", tmdbId)
    val d = carga?.d
    // sem TMDB: "Mais como este" vem do nosso catálogo (mesmos gêneros)
    val parecidos by produceState<List<Entry>>(emptyList(), e.url, carga) {
        value = if (carga != null && d == null) Repository.similarMovies(e) else emptyList()
    }
    val abrir = rememberAbrirTitulo(nav)
    val aviso = remember { Aviso() }
    val pos = user.progresso[e.url]
    val naLista = e.url in user.minhaLista
    val visto = e.url in user.jaAssisti

    TelaDetalhes(e, onOpacidadeTopo, aviso) {
        item("hero") {
            Hero(
                fundo = fundoHero(carga, destaque?.fundo, ficha?.b),
                pronto = carga != null,
                sobre = listOfNotNull("Filme", e.group.takeIf { it.isNotBlank() && d == null }).joinToString(" · "),
                logo = d?.logo,
                titulo = e.name,
                classificacao = d?.classificacao,
                meta = listOfNotNull(
                    anoOuEstreia(d?.data) ?: (ficha?.a ?: destaque?.ano)?.toString(),
                    TmdbCore.duracaoTexto(d?.duracao),
                    (d?.generos ?: destaque?.generos ?: ficha?.g).orEmpty().take(2).joinToString(", ").ifBlank { null },
                    "4K".takeIf { destaque?.k4 == true },
                    versoes.singleOrNull()?.let { Repository.versionName(it) },
                ),
                nota = d?.nota ?: 0.0,
                votos = d?.votos ?: 0,
                slogan = d?.slogan,
                sinopse = escolherSinopse(d, ficha?.s),
            ) {
                val comecado = pos != null && pos.pos > NuvemCore.MINIMO // começado no site sem dizer o minuto: abre do início
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotaoPrimario(if (comecado) "Continuar de ${relogio(pos!!.pos)}" else "Assistir", Lucide.Play) { nav.play(e) }
                    if (comecado) BotaoVidro("Do início", null) { UserLibrary.limparPosicao(e.url); nav.play(e) }
                    d?.trailer?.let { t -> BotaoVidro("Trailer", Lucide.Film) { abrirYoutube(t.chave) } }
                    BotaoRedondo(if (naLista) Lucide.Check else Lucide.Plus, if (naLista) "Tirar da Minha lista" else "Pôr na Minha lista", naLista) {
                        val agora = UserLibrary.alternarLista(e.url)
                        aviso.mostrar(if (agora) "Adicionado à Minha lista" else "Removido da Minha lista")
                    }
                    BotaoRedondo(Lucide.CircleCheck, if (visto) "Desmarcar visto" else "Marcar como visto", visto) {
                        UserLibrary.marcarAssistido(e.url, !visto)
                        aviso.mostrar(if (visto) "Desmarcado como visto" else "Marcado como visto")
                    }
                    // Dublado/Legendado fica só dentro do player, igual ao celular e aos streamings
                }
                if (pos != null && pos.dur > 0 && pos.pos > 0) LinhaProgresso(pos.pos, pos.dur)
            }
        }
        secoesTmdb(d, abrir) { p -> nav.openPessoa(p.id, p.nome, p.foto) }
        if (d == null && parecidos.isNotEmpty()) item("parecidos") {
            TituloSecaoDesktop("Mais como este", topo = 56.dp)
            CarrosselDesktop(espaco = 14.dp) {
                items(parecidos, key = { it.url }) { m -> PosterCatalogo(m.logo, m.name) { nav.openMovie(m) } }
            }
        }
        if (d != null) item("info") { PainelDetalhes(d) }
    }
}

// =====================================================================================================================
// Série
// =====================================================================================================================

@Composable
fun DetalhesSerieDesktop(s: Show, onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val user by UserLibrary.state.collectAsState()
    val ref = Repository.showRef(s)
    val destaque = remember(ref) { Repository.destaque(ref) }
    var tentativa by remember(s.key) { mutableIntStateOf(0) }
    val eps by produceState<Repository.Episodes?>(null, s.key, tentativa) { value = Repository.episodes(s) }
    val tmdbId = remember(s.key) { Repository.tmdbDe(s) }
    val carga = rememberDetalhes("tv", tmdbId)
    val d = carga?.d
    val abrir = rememberAbrirTitulo(nav)
    val aviso = remember { Aviso() }

    val lista = eps?.list.orEmpty()
    val temporadas = remember(lista) { lista.mapNotNull { it.season }.distinct().sorted() }
    // episódio do botão: o que está pela metade, senão o seguinte ao último visto, senão o primeiro não visto
    val alvo = remember(lista, user) {
        val recente = user.recentesVod.firstOrNull { r -> r.url.startsWith("$ref:") && r.url !in user.jaAssisti }
            ?.let { r -> lista.firstOrNull { it.url == r.url } }
        recente
            ?: lista.indexOfLast { it.url in user.jaAssisti }.takeIf { it >= 0 }?.let { lista.getOrNull(it + 1) }
            ?: lista.firstOrNull { it.url !in user.jaAssisti }
            ?: lista.firstOrNull()
    }
    var escolhida by remember(s.key) { mutableStateOf<Int?>(null) }
    val temporada = escolhida ?: alvo?.season ?: temporadas.firstOrNull()
    val episodios = lista.filter { it.season == temporada }
    val naLista = Repository.naLista(s, user.minhaLista)
    val info = eps?.info

    TelaDetalhes(s, onOpacidadeTopo, aviso) {
        item("hero") {
            val nTemp = d?.temporadas ?: temporadas.count { it != 0 }.takeIf { it > 0 } ?: destaque?.temporadas?.takeIf { it > 0 }
            Hero(
                fundo = fundoHero(carga, destaque?.fundo, info?.b),
                pronto = carga != null,
                sobre = listOfNotNull("Série", d?.emissoras?.firstOrNull()).joinToString(" · "),
                logo = d?.logo,
                titulo = s.name,
                classificacao = d?.classificacao,
                meta = listOfNotNull(
                    anoOuEstreia(d?.data) ?: (info?.a ?: destaque?.ano)?.toString(),
                    nTemp?.let { "$it temporada${if (it > 1) "s" else ""}" },
                    (d?.generos ?: destaque?.generos ?: info?.g).orEmpty().take(2).joinToString(", ").ifBlank { null },
                    STATUS_SERIE[d?.status],
                ),
                nota = d?.nota ?: 0.0,
                votos = d?.votos ?: 0,
                slogan = d?.slogan,
                sinopse = escolherSinopse(d, info?.s),
            ) {
                val p = alvo?.let { user.progresso[it.url] }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        eps == null -> BotaoVidro("Buscando episódios…", null) {}
                        alvo == null -> BotaoPrimario("Tentar de novo", Lucide.RefreshCw) { tentativa++ }
                        else -> {
                            val sufixo = if (alvo.season != null && alvo.episode != null) " T${alvo.season} E${alvo.episode}" else ""
                            BotaoPrimario((if ((p?.pos ?: 0) > 0) "Continuar" else "Assistir") + sufixo, Lucide.Play) { nav.play(alvo) }
                        }
                    }
                    d?.trailer?.let { t -> BotaoVidro("Trailer", Lucide.Film) { abrirYoutube(t.chave) } }
                    BotaoRedondo(if (naLista) Lucide.Check else Lucide.Plus, if (naLista) "Tirar da Minha lista" else "Pôr na Minha lista", naLista) {
                        val agora = Repository.alternarLista(s)
                        aviso.mostrar(if (agora) "Adicionado à Minha lista" else "Removido da Minha lista")
                    }
                    // Dublado/Legendado fica só dentro do player, igual ao celular e aos streamings
                }
                if (eps != null && alvo == null) {
                    Text(
                        eps?.error?.let { "Não consegui buscar os episódios: $it" } ?: "Nenhum episódio encontrado",
                        color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
                    )
                }
                if (p != null && p.dur > 0 && p.pos > 0) LinhaProgresso(p.pos, p.dur)
            }
        }
        if (episodios.isNotEmpty()) item("episodios") {
            SecaoEpisodios(
                temporadas = temporadas,
                atual = temporada ?: 0,
                onTemporada = { escolhida = it },
                episodios = episodios,
                tmdbId = tmdbId,
                capaReserva = s.logo,
                proximo = d?.proximo,
                alvo = alvo,
                vistos = user.jaAssisti.keys,
                onTocar = { nav.play(it) },
            )
        }
        secoesTmdb(d, abrir) { p -> nav.openPessoa(p.id, p.nome, p.foto) }
        if (d != null) item("info") { PainelDetalhes(d) }
    }
}

// =====================================================================================================================
// Título que não está no nosso catálogo (igual ao celular): sempre abre os Detalhes, com o que o TMDB tiver
// =====================================================================================================================

private const val SITE_W4LLE = "https://w4lle-tv.vercel.app"

/**
 * Detalhes de um filme ou série que não temos no catálogo. Para filme lançado procura no Fenix (que cobre quase tudo):
 * achou, "Assistir" toca direto. Não achou, oferece abrir no site W4LLE TV, avisando antes que lá tem anúncios.
 * Quem ainda não estreou mostra "Em breve" (como no site).
 */
@Composable
fun DetalhesTmdbDesktop(t: TmdbCore.Item, onOpacidadeTopo: (Float) -> Unit) {
    val nav = LocalNav.current
    val tipo = if (t.serie) "tv" else "movie"
    val carga = rememberDetalhes(tipo, t.id)
    val d = carga?.d
    val abrir = rememberAbrirTitulo(nav)
    val aviso = remember { Aviso() }
    val estreia = d?.data ?: t.data
    val lancado = lancado(estreia)
    // série fora do catálogo: o Fenix só tem filmes, então vai direto para o site
    val fenix by produceState<List<Entry>?>(if (!t.serie && lancado) null else emptyList(), t.id) {
        if (!t.serie && lancado) value = withContext(Dispatchers.IO) {
            runCatching { Repository.fenixFilme(t.id, t.titulo, img(t.poster, "w342")) }.getOrDefault(emptyList())
        }
    }
    var avisoNavegador by remember { mutableStateOf(false) }
    val endereco = if (t.serie) "$SITE_W4LLE/streaming/detalhes/tv/${t.id}" else "$SITE_W4LLE/streaming/assistir/movie/${t.id}"

    if (avisoNavegador) AvisoNavegador(onFechar = { avisoNavegador = false }) {
        avisoNavegador = false
        abrirNavegador(endereco)
    }

    TelaDetalhes(t, onOpacidadeTopo, aviso) {
        item("hero") {
            Hero(
                fundo = if (carga == null) null else (d?.fundo ?: t.fundo)?.let { img(it, "original") },
                pronto = carga != null,
                sobre = listOfNotNull(if (t.serie) "Série" else "Filme", d?.emissoras?.firstOrNull()).joinToString(" · "),
                logo = d?.logo,
                titulo = d?.titulo ?: t.titulo,
                classificacao = d?.classificacao,
                meta = listOfNotNull(
                    anoOuEstreia(estreia),
                    if (t.serie) d?.temporadas?.let { "$it temporada${if (it > 1) "s" else ""}" } else TmdbCore.duracaoTexto(d?.duracao),
                    d?.generos.orEmpty().take(2).joinToString(", ").ifBlank { null },
                ),
                nota = d?.nota ?: t.nota,
                votos = d?.votos ?: 0,
                slogan = d?.slogan,
                sinopse = escolherSinopse(d, t.sinopse.ifBlank { null }),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val achou = fenix
                    when {
                        !lancado -> EmBreve()
                        achou == null -> BotaoVidro("Procurando fontes…", null) {}
                        achou.isNotEmpty() -> BotaoPrimario("Assistir", Lucide.Play) { nav.play(achou.first()) }
                        else -> BotaoPrimario("Assistir no navegador", Lucide.ExternalLink) { avisoNavegador = true }
                    }
                    d?.trailer?.let { tr -> BotaoVidro("Trailer", Lucide.Film) { abrirYoutube(tr.chave) } }
                }
                if (lancado && fenix?.isEmpty() == true) {
                    Text(
                        if (t.serie) "Esta série ainda não está no Bad Wolf." else "Este filme ainda não está no Bad Wolf.",
                        color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
        secoesTmdb(d, abrir) { p -> nav.openPessoa(p.id, p.nome, p.foto) }
        if (d != null) item("info") { PainelDetalhes(d) }
    }
}

/** Já estreou? Sem data conta como lançado (o site faz igual em isReleased). */
internal fun lancado(data: String?): Boolean =
    data.isNullOrBlank() || data.take(10) <= java.time.LocalDate.now().toString()

/** "Em breve" do site (ComingSoon): pílula de vidro sem clique, no lugar do Assistir de quem ainda não estreou. */
@Composable
internal fun EmBreve(modifier: Modifier = Modifier, compacto: Boolean = false) {
    Row(
        modifier.height(if (compacto) 40.dp else 48.dp).clip(W4.Pill)
            .background(Color.White.copy(alpha = 0.1f)).border(1.dp, W4.Border, W4.Pill)
            .padding(horizontal = if (compacto) 18.dp else 26.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Clock, W4.TextSecondary, size = if (compacto) 15.dp else 18.dp)
        Spacer(Modifier.width(8.dp))
        Text("Em breve", color = W4.TextSecondary, fontSize = if (compacto) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Aviso antes de mandar para o site: ele usa players de terceiros, que mostram anúncios. Dicas para fugir deles. */
@Composable
private fun AvisoNavegador(onFechar: () -> Unit, onAbrir: () -> Unit) {
    AlertDialog(
        onDismissRequest = onFechar,
        containerColor = W4.Surface,
        title = { Text("Assistir no navegador", color = W4.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.widthIn(max = 460.dp)) {
                Text(
                    "Vamos abrir o site W4LLE TV. Ele usa players de terceiros, que podem mostrar anúncios e abrir outras abas.",
                    color = W4.TextSecondary, fontSize = 14.sp,
                )
                Spacer(Modifier.height(14.dp))
                Text("Para evitar os anúncios:", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                listOf(
                    "Use o navegador Brave, que já bloqueia os anúncios, ou instale a extensão uBlock Origin no seu navegador.",
                    "Se abrir outra aba ou janela sozinha, é só fechar e voltar para o site.",
                    "Não baixe nada, não aceite notificações e não acredite em avisos de vírus ou de prêmio.",
                    "Se o play não começar de primeira, clique nele de novo.",
                ).forEach { dica ->
                    Row(Modifier.padding(top = 4.dp)) {
                        Text("•", color = W4.TextSecondary, fontSize = 14.sp, modifier = Modifier.width(16.dp))
                        Text(dica, color = W4.TextSecondary, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onAbrir) { Text("Abrir site", color = W4.Text, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onFechar) { Text("Cancelar", color = W4.TextSecondary) } },
    )
}

/** Abre no navegador padrão do Windows (é a pessoa quem escolhe usar o Brave como padrão). */
internal fun abrirNavegador(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
}

// =====================================================================================================================
// Estrutura comum: lista rolável, topo que escurece ao rolar e o aviso
// =====================================================================================================================

@Composable
private fun TelaDetalhes(chave: Any, onOpacidadeTopo: (Float) -> Unit, aviso: Aviso, conteudo: LazyListScope.() -> Unit) {
    // a lista recomeça do topo quando troca o título (ex.: clicar em "Você também pode gostar" nos próprios Detalhes);
    // sem a chave a tela era reaproveitada e só o conteúdo mudava, com a rolagem parada lá embaixo
    val estado = remember(chave) { LazyListState() }
    // o topo flutuante fica transparente sobre o fundo e escurece ao rolar (como na tela Início)
    val opacidade by remember {
        derivedStateOf {
            if (estado.firstVisibleItemIndex > 0) 1f else (estado.firstVisibleItemScrollOffset / 360f).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(opacidade) { onOpacidadeTopo(opacidade) }
    LaunchedEffect(aviso.vez) {
        if (aviso.texto != null) { delay(2200); aviso.texto = null }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(W4.Bg)) {
        CompositionLocalProvider(LocalAlturaTela provides maxHeight) {
            LazyColumn(Modifier.fillMaxSize(), state = estado, contentPadding = PaddingValues(bottom = 64.dp), content = conteudo)
        }
        AnimatedVisibility(
            visible = aviso.texto != null,
            enter = fadeIn(tween(180)), exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
        ) {
            Row(
                Modifier.clip(W4.Pill).background(W4.Glass).border(1.dp, W4.BorderStrong, W4.Pill)
                    .padding(horizontal = 20.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LucideIcon(Lucide.Check, W4.Text, size = 16.dp)
                Text(aviso.texto.orEmpty(), color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

// =====================================================================================================================
// Topo (fundo panorâmico, logo, meta, notas, sinopse e botões)
// =====================================================================================================================

/** Fundo do TMDB (sem texto) e, sem ele, o do nosso catálogo. Espera o TMDB para a imagem não trocar na frente. */
private fun fundoHero(carga: Carga?, destaque: String?, ficha: String?): String? = when {
    carga == null -> null
    carga.d?.fundo != null -> img(carga.d.fundo, "original")
    else -> destaque ?: Repository.fundoUrl(ficha)
}

@Composable
private fun Hero(
    fundo: String?,
    pronto: Boolean,
    sobre: String,
    logo: String?,
    titulo: String,
    classificacao: String?,
    meta: List<String>,
    nota: Double,
    votos: Int,
    slogan: String?,
    sinopse: String?,
    acoes: @Composable () -> Unit,
) {
    val ken by rememberInfiniteTransition(label = "ken").animateFloat(
        1f, 1.06f, infiniteRepeatable(tween(20_000, easing = LinearEasing), RepeatMode.Reverse), label = "ken",
    )
    run {
        // altura do site: max(600px, 86vh) — o topo flutua por cima, então conta a janela inteira
        val altura = max(600.dp, LocalAlturaTela.current * 0.86f)
        // clipToBounds: sem o corte o zoom lento da imagem vaza por baixo do degradê
        Box(Modifier.fillMaxWidth().height(altura).clipToBounds().background(W4.Bg)) {
            if (fundo != null) {
                AsyncImage(
                    fundo, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = ken; scaleY = ken },
                )
            }
            // degradês do DetailsView do site: topo (para o menu), esquerda (para o texto) e base (emenda com a página)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.6f), 0.22f to Color.Transparent)))
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to W4.Bg.copy(alpha = 0.92f), 0.35f to W4.Bg.copy(alpha = 0.55f), 0.7f to Color.Transparent,
                    ),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.5f to Color.Transparent, 0.82f to W4.Bg.copy(alpha = 0.8f), 1f to W4.Bg),
                ),
            )

            Column(
                Modifier.align(Alignment.BottomStart).padding(start = MARGEM_ESQ, end = MARGEM_DIR, bottom = 40.dp)
                    .widthIn(max = 680.dp),
            ) {
                Text(
                    sobre.uppercase(), color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp,
                )
                Spacer(Modifier.height(14.dp))
                when {
                    logo != null -> AsyncImage(
                        img(logo, "w500"), titulo, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                        modifier = Modifier.heightIn(max = 140.dp).widthIn(max = 460.dp),
                    )
                    pronto -> Text(
                        titulo, color = W4.Text, fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1.2).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    // carregando: reserva o espaço da logo para nada pular quando ela chegar
                    else -> Spacer(Modifier.height(110.dp))
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    classificacao?.let { SeloClassificacao(it) }
                    if (meta.isNotEmpty()) {
                        Text(meta.joinToString("  ·  "), color = W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                    if (nota > 0) {
                        Row(
                            Modifier.clip(W4.Pill).background(Color.White.copy(alpha = 0.08f)).border(1.dp, W4.Border, W4.Pill)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LucideIcon(Lucide.Star, W4.Text, size = 12.dp, preenchido = true)
                            Text("%.1f".format(Locale("pt", "BR"), nota), color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            votosTexto(votos)?.let { Text(it, color = W4.TextMuted, fontSize = 12.sp) }
                        }
                    }
                }
                if (!slogan.isNullOrBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text(slogan, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 23.sp)
                }
                if (!sinopse.isNullOrBlank()) {
                    Spacer(Modifier.height(if (slogan.isNullOrBlank()) 16.dp else 8.dp))
                    SinopseTopo(sinopse)
                }
                Spacer(Modifier.height(26.dp))
                acoes()
            }
        }
    }
}

/** Altura da área da tela (dentro da lista rolável a altura é infinita, então ela vem de fora). */
private val LocalAlturaTela = compositionLocalOf { 750.dp }

/** Selo da classificação indicativa nas cores do ClassInd (L verde, 10 azul, 12 amarelo, 14 laranja, 16 vermelho, 18 preto). */
@Composable
private fun SeloClassificacao(c: String) {
    val cor = when (c) {
        "L" -> Color(0xFF0C9447); "10" -> Color(0xFF0F7DC2); "12" -> Color(0xFFF8C411)
        "14" -> Color(0xFFE67824); "16" -> Color(0xFFDB2827); else -> Color(0xFF1D1815)
    }
    Box(
        Modifier.size(26.dp).clip(W4.RadiusXs).background(cor).border(1.dp, Color.White.copy(alpha = 0.25f), W4.RadiusXs),
        contentAlignment = Alignment.Center,
    ) {
        Text(c, color = if (c == "12") Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** Botão redondo de 48 dp (Minha lista, visto); fica branco quando ligado. */
@Composable
private fun BotaoRedondo(icone: List<String>, descricao: String, ligado: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .background(
                when {
                    ligado -> W4.Action
                    sob -> Color.White.copy(alpha = 0.16f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
            )
            .border(1.dp, if (ligado) Color.Transparent else W4.BorderStrong, CircleShape)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LucideIcon(icone, if (ligado) W4.OnAction else W4.Text, size = 20.dp, descricao = descricao) }
}

/**
 * Sinopse do topo: 3 linhas e "Ler mais" quando passa disso (igual ao celular), em vez de cortar sem jeito de ler
 * o resto. Clicar no texto ou no link abre e fecha.
 */
@Composable
private fun SinopseTopo(texto: String) {
    var aberta by remember(texto) { mutableStateOf(false) }
    var corta by remember(texto) { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Column(
        Modifier.hoverable(hover)
            .then(if (corta || aberta) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(interactionSource = hover, indication = null, enabled = corta || aberta) { aberta = !aberta },
    ) {
        Text(
            texto, color = W4.TextSecondary, fontSize = 15.sp, lineHeight = 23.sp,
            maxLines = if (aberta) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!aberta) corta = it.hasVisualOverflow },
        )
        if (corta || aberta) {
            Text(
                if (aberta) "Mostrar menos" else "Ler mais", color = if (sob) W4.Text else W4.Text.copy(alpha = 0.85f),
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp),
                textDecoration = if (sob) TextDecoration.Underline else null,
            )
        }
    }
}

/** Linha de progresso do site: barra ciano de 120 dp e "Faltam X". */
@Composable
private fun LinhaProgresso(pos: Long, dur: Long) {
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(120.dp).height(3.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth((pos.toFloat() / dur).coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
        }
        Spacer(Modifier.width(12.dp))
        // menos de 1 minuto: "Faltam 1 min" enganava (o celular já mostra assim)
        Text(if (dur - pos < 60_000) "Falta menos de 1min" else "Faltam ${faltam(dur - pos)}", color = W4.TextMuted, fontSize = 13.sp)
    }
}

/** Português primeiro: a do TMDB em pt, senão a do catálogo, e só então a do TMDB em inglês. */
private fun escolherSinopse(d: TmdbCore.Detalhes?, catalogo: String?): String? {
    val tmdb = d?.sinopse?.ifBlank { null }
    val cat = catalogo?.ifBlank { null }
    return if (d?.sinopseIngles == true) cat ?: tmdb else tmdb ?: cat
}

// =====================================================================================================================
// Episódios
// =====================================================================================================================

@Composable
private fun SecaoEpisodios(
    temporadas: List<Int>,
    atual: Int,
    onTemporada: (Int) -> Unit,
    episodios: List<Entry>,
    tmdbId: Long?,
    capaReserva: String?,
    proximo: Triple<Int, Int, String?>?,
    alvo: Entry?,
    vistos: Set<String>,
    onTocar: (Entry) -> Unit,
) {
    val doTmdb by produceState<Map<Int, TmdbCore.Episodio>>(emptyMap(), tmdbId, atual) {
        value = if (tmdbId == null || atual == 0) emptyMap()
        else withContext(Dispatchers.IO) { runCatching { Repository.tmdb.temporada(tmdbId, atual) }.getOrDefault(emptyList()) }
            .associateBy { it.numero }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = MARGEM_ESQ, end = MARGEM_DIR, top = 24.dp, bottom = 16.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text("Episódios", color = W4.Text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.width(14.dp))
        Text(
            "${episodios.size} episódio${if (episodios.size == 1) "" else "s"}", color = W4.TextMuted, fontSize = 14.sp,
            modifier = Modifier.weight(1f).padding(bottom = 2.dp),
        )
        proximo?.let { (t, e, data) ->
            Text(
                "Próximo: T$t E$e" + (dataCurta(data)?.let { " · $it" } ?: ""),
                color = W4.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
    if (temporadas.size > 1) {
        LazyRow(
            contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 18.dp),
        ) {
            items(temporadas) { t -> ChipTemporada(if (t == 0) "Extras" else "Temporada $t", t == atual) { onTemporada(t) } }
        }
    }
    val lista = rememberLazyListState()
    // abre a fileira no episódio do botão principal
    LaunchedEffect(atual, alvo?.url) {
        val i = episodios.indexOfFirst { it.url == alvo?.url }
        if (i > 0) lista.scrollToItem(i)
    }
    LazyRow(
        state = lista,
        contentPadding = PaddingValues(start = MARGEM_ESQ, end = MARGEM_DIR),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(episodios, key = { _, e -> e.url }) { i, e ->
            val numero = e.episode ?: (i + 1)
            CartaoEpisodio(
                e, numero, doTmdb[numero], capaReserva,
                visto = e.url in vistos,
                atual = e.url == alvo?.url,
                onClick = { onTocar(e) },
            )
        }
    }
}

@Composable
private fun ChipTemporada(texto: String, ativo: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.height(38.dp).clip(W4.Pill)
            .background(
                when {
                    ativo -> W4.Action
                    sob -> Color.White.copy(alpha = 0.14f)
                    else -> Color.White.copy(alpha = 0.07f)
                },
            )
            .border(1.dp, if (ativo) Color.Transparent else W4.BorderStrong, W4.Pill)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, color = if (ativo) W4.OnAction else W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CartaoEpisodio(
    e: Entry,
    numero: Int,
    tm: TmdbCore.Episodio?,
    capaReserva: String?,
    visto: Boolean,
    atual: Boolean,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    val progresso = UserLibrary.fracao(e.url)
    val imagem = img(tm?.imagem, "w500") ?: e.logo ?: capaReserva
    Column(
        Modifier.width(320.dp).clip(W4.RadiusLg).background(if (sob) W4.SurfaceRaised else W4.Surface)
            .border(
                if (atual) 2.dp else 1.dp,
                when {
                    atual -> W4.Text
                    sob -> Color.White.copy(alpha = 0.3f)
                    else -> Color.White.copy(alpha = 0.07f)
                },
                W4.RadiusLg,
            )
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(W4.SurfaceRaised)) {
            if (imagem != null) {
                AsyncImage(
                    imagem, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (tm?.imagem == null) 0.45f else 1f),
                )
            }
            if (tm?.imagem == null) {
                // sem imagem do episódio: o número grande por cima da capa da série
                Text(
                    numero.toString(), color = W4.Text, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            if (sob) {
                Box(
                    Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape).background(W4.Glass)
                        .border(1.dp, W4.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.Play, W4.Text, size = 20.dp, preenchido = true) }
            }
            // marcar como visto sem abrir o episódio
            val hoverVisto = remember { MutableInteractionSource() }
            Box(
                Modifier.align(Alignment.TopStart).padding(10.dp).size(32.dp).clip(CircleShape)
                    .background(if (visto) W4.Success else Color.Black.copy(alpha = 0.7f))
                    .hoverable(hoverVisto).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = hoverVisto, indication = null) { UserLibrary.marcarAssistido(e.url, !visto) },
                contentAlignment = Alignment.Center,
            ) {
                LucideIcon(Lucide.Check, if (visto) W4.Bg else W4.Text, size = 16.dp, traco = 2.6f, descricao = if (visto) "Desmarcar visto" else "Marcar como visto")
            }
            TmdbCore.duracaoTexto(tm?.duracao)?.let {
                Text(
                    it, color = W4.Text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(W4.Pill).background(W4.Glass)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (progresso != null && !visto) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progresso.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
            }
        }
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$numero. ${tm?.nome?.ifBlank { null } ?: "Episódio $numero"}", color = W4.Text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                dataCurta(tm?.data)?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(it, color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                tm?.sinopse?.ifBlank { null } ?: if (visto) "Visto" else " ",
                color = W4.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// =====================================================================================================================
// Seções do TMDB: elenco, trailers e recomendações
// =====================================================================================================================

private fun LazyListScope.secoesTmdb(d: TmdbCore.Detalhes?, abrir: (TmdbCore.Item) -> Unit, abrirPessoa: (TmdbCore.Pessoa) -> Unit) {
    d ?: return
    if (d.elenco.isNotEmpty()) item("elenco") {
        TituloSecaoDesktop("Elenco", topo = 56.dp)
        CarrosselDesktop(espaco = 18.dp) {
            items(d.elenco, key = { it.id }) { p -> CartaoPessoa(p) { abrirPessoa(p) } }
        }
    }
    if (d.videos.isNotEmpty()) item("videos") {
        TituloSecaoDesktop("Trailers e extras", topo = 56.dp)
        CarrosselDesktop(espaco = 16.dp) {
            items(d.videos.take(12), key = { it.chave }) { v -> CartaoVideo(v) { abrirYoutube(v.chave) } }
        }
    }
    if (d.recomendacoes.isNotEmpty()) item("recomendacoes") {
        TituloSecaoDesktop("Você também pode gostar", topo = 56.dp)
        CarrosselDesktop(espaco = 14.dp) {
            items(d.recomendacoes.filter { it.poster != null }, key = { it.tipo + it.id }) { r -> PosterDesktop(r) { abrir(r) } }
        }
    }
}

@Composable
private fun CartaoPessoa(p: TmdbCore.Pessoa, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(112.dp).hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(104.dp).clip(CircleShape).background(W4.SurfaceRaised)
                .border(2.dp, if (sob) Color.White.copy(alpha = 0.7f) else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (p.foto != null) {
                AsyncImage(img(p.foto, "w185"), p.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(iniciais(p.nome), color = W4.TextMuted, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            p.nome, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        if (p.papel.isNotBlank()) {
            Text(
                p.papel, color = W4.TextMuted, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun CartaoVideo(v: TmdbCore.Video, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.width(300.dp).aspectRatio(16f / 9f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, if (sob) Color.White.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.06f), W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        AsyncImage(v.miniatura, v.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape)
                .background(if (sob) Color.White.copy(alpha = 0.3f) else W4.Glass).border(1.dp, W4.BorderStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.Play, W4.Text, size = 19.dp, preenchido = true) }
        Text(
            v.nome.ifBlank { v.tipo }, color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).widthIn(max = 270.dp).clip(W4.Pill)
                .background(W4.Glass).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Pôster de um título do nosso catálogo (quando o TMDB não respondeu). */
@Composable
private fun PosterCatalogo(capa: String?, titulo: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val sob by hover.collectIsHoveredAsState()
    Box(
        Modifier.width(184.dp).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, if (sob) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f), W4.RadiusMd)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        AsyncImage(capa, titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

// =====================================================================================================================
// Painel "Detalhes" (InfoPanel do site): duas colunas no PC
// =====================================================================================================================

@Composable
private fun PainelDetalhes(d: TmdbCore.Detalhes) {
    val linhas = remember(d) { linhasDetalhes(d) }
    if (linhas.isEmpty()) return
    TituloSecaoDesktop("Detalhes", topo = 56.dp)
    val metade = (linhas.size + 1) / 2
    Row(
        Modifier.padding(start = MARGEM_ESQ, end = MARGEM_DIR).widthIn(max = 1100.dp).fillMaxWidth()
            .clip(W4.RadiusLg).background(W4.Surface).border(1.dp, W4.Border, W4.RadiusLg)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        listOf(linhas.take(metade), linhas.drop(metade)).forEach { coluna ->
            Column(Modifier.weight(1f)) {
                coluna.forEachIndexed { i, (rotulo, valor) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
                    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
                        Text(rotulo, color = W4.TextMuted, fontSize = 13.5.sp, modifier = Modifier.width(150.dp))
                        Text(valor, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Mesma ordem do buildInfoRows do site. */
private fun linhasDetalhes(d: TmdbCore.Detalhes): List<Pair<String, String>> {
    val pt = Locale("pt", "BR")
    val out = ArrayList<Pair<String, String>>()
    fun add(r: String, v: String?) { if (!v.isNullOrBlank()) out += r to v }
    add("Título original", d.tituloOriginal?.takeIf { it != d.titulo })
    add(if (d.serie) "Estreia" else "Lançamento", dataLonga(d.data))
    add(if (d.serie) "Duração do episódio" else "Duração", TmdbCore.duracaoTexto(d.duracao))
    if (d.serie) {
        add(
            "Temporadas",
            listOfNotNull(
                d.temporadas?.let { "$it temporada${if (it > 1) "s" else ""}" },
                d.episodios?.let { "$it episódio${if (it > 1) "s" else ""}" },
            ).joinToString(" · "),
        )
        add("Próximo episódio", d.proximo?.let { (t, e, data) -> "T$t E$e" + (dataLonga(data)?.let { " · $it" } ?: "") })
    }
    add("Status", (if (d.serie) STATUS_SERIE else STATUS_FILME)[d.status])
    add(if (d.serie) "Criação" else "Direção", d.direcao.take(3).joinToString(", "))
    add("Classificação", d.classificacao?.let { if (it == "L") "Livre" else "$it anos" })
    add("Gêneros", d.generos.joinToString(", "))
    add("Idioma original", d.idiomaOriginal?.let { Locale(it).getDisplayLanguage(pt).replaceFirstChar { c -> c.titlecase(pt) } })
    add("Emissora", d.emissoras.take(3).joinToString(", "))
    add("País", d.paises.take(3).joinToString(", ") { Locale("", it).getDisplayCountry(pt) })
    add("Produção", d.produtoras.take(3).joinToString(", "))
    add("Orçamento", dinheiro(d.orcamento))
    add("Bilheteria", dinheiro(d.bilheteria))
    return out
}

// =====================================================================================================================
// Formatação e atalhos
// =====================================================================================================================

private val STATUS_SERIE = mapOf(
    "Returning Series" to "Em exibição", "Ended" to "Finalizada", "Canceled" to "Cancelada",
    "In Production" to "Em produção", "Planned" to "Planejada", "Pilot" to "Piloto",
)
private val STATUS_FILME = mapOf(
    "Released" to "Lançado", "Post Production" to "Em pós-produção", "In Production" to "Em produção",
    "Planned" to "Planejado", "Rumored" to "Anunciado", "Canceled" to "Cancelado",
)

private val MESES = listOf(
    "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)

private fun partesData(d: String?): Triple<Int, Int, Int>? {
    val p = d?.split('-')?.takeIf { it.size == 3 } ?: return null
    val a = p[0].toIntOrNull() ?: return null
    val m = p[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    val dia = p[2].toIntOrNull() ?: return null
    return Triple(a, m, dia)
}

/** "2024-03-09" -> "9 de março de 2024". */
private fun dataLonga(d: String?): String? = partesData(d)?.let { (a, m, dia) -> "$dia de ${MESES[m - 1]} de $a" }

/** "2024-03-09" -> "9 mar" no ano corrente; de outro ano leva o ano junto ("16 jun 2019"). */
private fun dataCurta(d: String?): String? = partesData(d)?.let { (a, m, dia) ->
    "$dia ${MESES[m - 1].take(3)}" + if (a != java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)) " $a" else ""
}

/** Ano, ou "Estreia 9 mar" quando ainda não saiu (como o site). */
private fun anoOuEstreia(d: String?): String? {
    d ?: return null
    val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    return if (d > hoje) dataCurta(d)?.let { "Estreia $it" } else d.take(4).takeIf { it.length == 4 }
}

/** 12345 -> "12 mil", 1234567 -> "1,2 mi" (formatVotes do site). */
private fun votosTexto(n: Int): String? = when {
    n <= 0 -> null
    n >= 1_000_000 -> "%.1f mi".format(Locale("pt", "BR"), n / 1_000_000.0).replace(",0 ", " ")
    n >= 1_000 -> "${n / 1_000} mil"
    else -> n.toString()
}

/** 200000000 -> "US$ 200 mi", 1200000000 -> "US$ 1,2 bi". */
private fun dinheiro(v: Long): String? = when {
    v <= 0 -> null
    v >= 1_000_000_000 -> "US$ " + "%.1f bi".format(Locale("pt", "BR"), v / 1_000_000_000.0).replace(",0 ", " ")
    v >= 1_000_000 -> "US$ ${v / 1_000_000} mi"
    else -> "US$ " + "%,d".format(Locale("pt", "BR"), v)
}

/** Tempo que falta, arredondado como o site: "1 h 12 min", "38 min". */
private fun faltam(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(1)
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

private fun relogio(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

private fun iniciais(nome: String) = nome.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

/** Trailer no navegador (o player do app é só para o catálogo). */
private fun abrirYoutube(chave: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("https://www.youtube.com/watch?v=$chave")) }
}
