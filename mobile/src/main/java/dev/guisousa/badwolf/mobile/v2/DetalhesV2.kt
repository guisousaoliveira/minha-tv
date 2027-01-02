package dev.guisousa.badwolf.mobile.v2

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.LocalStore
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.data.Show
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.badwolf.mobile.player.WebPlayerActivity
import dev.guisousa.badwolf.mobile.ui.Nav
import dev.guisousa.badwolf.mobile.ui.load
import dev.guisousa.badwolf.mobile.ui.seriesQueue
import dev.guisousa.minhatv.core.FontesWeb
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Tela de Detalhes do app Beta no visual do W4LLE (DetailsView do site no celular): pôster sem texto no topo com a
 * logo do título por cima, botão branco de Assistir com a linha de progresso, ações redondas com nome embaixo e as
 * seções Episódios, Elenco, Trailers, Recomendações e Detalhes. A parte do TMDB é enfeite: o que toca, a Minha lista,
 * o "visto" e a versão continuam com a mesma lógica da tela oficial (ui/Details.kt).
 */

/** Resultado da busca no TMDB; null = ainda carregando (para a logo não piscar o título antes). */
private class Carga(val d: TmdbCore.Detalhes?)

@Composable
private fun rememberDetalhes(tipo: String, tmdb: Long?): Carga? =
    produceState<Carga?>(null, tipo, tmdb) {
        value = Carga(
            if (tmdb == null) null
            else withContext(Dispatchers.IO) { runCatching { Repository.tmdb.detalhes(tipo, tmdb) }.getOrNull() },
        )
    }.value

// =====================================================================================================================
// Filme
// =====================================================================================================================

@Composable
fun DetalhesFilmeV2(e: Entry, nav: Nav) {
    val context = LocalContext.current
    val favs by Repository.favorites.collectAsState()
    val watched by Repository.watched.collectAsState()
    val recents by LocalStore.recentsVersion.collectAsState()
    val versoes = remember(e.url) { Repository.movieVersions(e) }
    val resume = remember(e.url, recents) { Repository.getResume(e.url) }
    val duracao = remember(e.url, recents) { Repository.getDuration(e.url) }
    val ficha = load("ficha", e.url) { Repository.movieInfo(e) }
    val destaque = remember(e.url) { Repository.destaque(e.url) }
    val tmdbId = remember(e.url) { Repository.tmdbDe(e) }
    val carga = rememberDetalhes("movie", tmdbId)
    val d = carga?.d
    // sem TMDB (sem chave ou título fora do tmdb.json): "mais como este" vem da mesma categoria do catálogo
    val parecidos = load("parecidos", e.url, d == null && carga != null) { if (d == null && carga != null) Repository.similarMovies(e) else null }
    val abrir = rememberAbrirTitulo(nav)
    val visto = e.url.hashCode().toString() in watched
    val naLista = e.url in favs
    val estado = rememberLazyListState()
    // o nome do catálogo já vem em português (o TMDB às vezes só tem o original, ex.: "Clayface" para Cara-de-Barro)
    val titulo = e.name

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(Modifier.fillMaxSize(), state = estado, contentPadding = PaddingValues(bottom = 40.dp)) {
            item("hero") {
                Hero(
                    imagem = imagemHero(carga, ficha?.p ?: e.logo),
                    pronto = carga != null,
                    logo = d?.logo,
                    titulo = titulo,
                    classificacao = d?.classificacao,
                    meta = listOfNotNull(
                        anoOuEstreia(d?.data) ?: (ficha?.a ?: e.year)?.toString(),
                        TmdbCore.duracaoTexto(d?.duracao),
                        (d?.generos ?: destaque?.generos ?: ficha?.g).orEmpty().take(2).joinToString(", ").ifBlank { null },
                        "4K".takeIf { destaque?.k4 == true },
                        // singleOrNull: com mais de uma versão (dublado + legendado) o single() derrubava o app
                        versoes.singleOrNull()?.let { Repository.versionName(it) },
                    ),
                    nota = d?.nota ?: 0.0,
                    votos = d?.votos ?: 0,
                ) {
                    AreaAssistir(
                        texto = if (resume > 0) "Continuar de ${relogio(resume)}" else "Assistir",
                        posicao = resume,
                        duracao = duracao,
                    ) { PlaybackQueue.start(context, listOf(e), 0) }
                    FontesDaWeb(tmdbId, e, titulo, ficha?.a ?: e.year)
                    // Dublado/Legendado fica só dentro do player, como nos streamings (e a tela ganha espaço)
                    Acoes(
                        listOfNotNull(
                            Acao(Lucide.RotateCcw, "Do início") { Repository.clearResume(e.url); PlaybackQueue.start(context, listOf(e), 0) }
                                .takeIf { resume > 0 },
                            d?.trailer?.let { t -> Acao(Lucide.Film, "Trailer") { abrirYoutube(context, t.chave) } },
                            Acao(if (naLista) Lucide.Check else Lucide.Plus, "Minha lista", ativo = naLista) {
                                val agora = Repository.toggleFavorite(e.url)
                                avisar(context, if (agora) "Adicionado à Minha lista" else "Removido da Minha lista")
                            },
                            Acao(Lucide.CircleCheck, if (visto) "Visto" else "Marcar visto", ativo = visto) {
                                if (visto) Repository.unmarkWatched(e.url) else Repository.markWatched(e.url)
                                avisar(context, if (visto) "Desmarcado como visto" else "Marcado como visto")
                            },
                            Acao(Lucide.Share2, "Compartilhar") { compartilhar(context, titulo, "movie", tmdbId) },
                        ),
                    )
                    Sinopse(escolherSinopse(d, ficha?.s))
                }
            }
            secoesTmdb(d, abrir) { p -> nav.openPerson(p.id, p.nome, p.foto) }
            if (d == null && !parecidos.isNullOrEmpty()) item("parecidos") {
                TituloSecao("Mais como este")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(parecidos, key = { it.url }) { m -> PosterSimples(m.logo, m.name) { nav.openMovie(m) } }
                }
            }
            if (d != null) item("info") { PainelDetalhes(d) }
        }
        BarraTopo(estado, titulo) { nav.back() }
    }
}

// =====================================================================================================================
// Título que não está no nosso catálogo (veio do TMDB: busca, recomendações, elenco...)
// =====================================================================================================================

/** Endereço do site W4LLE TV, que toca qualquer título do TMDB (com players de terceiros, que têm anúncios). */
private const val SITE_W4LLE = "https://w4lle-tv.vercel.app"

/**
 * Antes, um filme fora do catálogo começava a tocar direto (se o Fenix tivesse) ou mostrava "Título não disponível",
 * e a pessoa nem via a sinopse. Agora todo título abre os Detalhes: o filme procura no Fenix em segundo plano e, se
 * achar, o Assistir toca daqui mesmo. O que não achou também toca aqui, por uma das [FontesWeb], e as séries ganham
 * temporadas e episódios (a lista vem do TMDB). O navegador (site W4LLE TV, com o aviso dos anúncios) fica no fim da
 * lista de fontes, para quando nenhuma tocar.
 */
@Composable
fun DetalhesTmdbV2(t: TmdbCore.Item, nav: Nav) {
    val context = LocalContext.current
    val tipo = if (t.serie) "tv" else "movie"
    val carga = rememberDetalhes(tipo, t.id)
    val d = carga?.d
    // ainda não estreou (como o site): no lugar do Assistir fica "Em breve", e nem adianta procurar no Fenix
    val hoje = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val estreia = (d?.data ?: t.data)?.takeIf { it.length >= 10 }
    val lancado = estreia == null || estreia.take(10) <= hoje
    // null = ainda procurando no Fenix; lista vazia = não achou (série e título não lançado nem procuram)
    val procurar = !t.serie && (t.data?.takeIf { it.length >= 10 }?.let { it.take(10) <= hoje } ?: true)
    val fenix by produceState<List<Entry>?>(if (procurar) null else emptyList(), t.id) {
        if (procurar) value = withContext(Dispatchers.IO) {
            runCatching { Repository.fenixFilme(t.id, t.titulo, img(t.poster, "w342")) }.getOrDefault(emptyList())
        }
    }
    val abrir = rememberAbrirTitulo(nav)
    val estado = rememberLazyListState()
    val titulo = d?.titulo?.ifBlank { null } ?: t.titulo

    // Fontes da web: o título como o app o guarda, para ter "Continuar de" e entrar no "Continuar assistindo"
    val recents by LocalStore.recentsVersion.collectAsState()
    val vistos by Repository.watched.collectAsState()
    val assistirWeb = rememberAssistirWeb()
    val capa = img(d?.poster ?: t.poster, "w500")
    val filme = remember(t.id, titulo, capa) { if (t.serie) null else Repository.webEntry(FontesWeb.Titulo(t.id), titulo, capa) }
    val resume = remember(filme?.url, recents) { filme?.let { Repository.getResume(it.url) } ?: 0L }
    val serie = if (t.serie && lancado && carga != null) rememberSerieWeb(t.id, titulo, capa, d, hoje, recents, vistos) else null

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(Modifier.fillMaxSize(), state = estado, contentPadding = PaddingValues(bottom = 40.dp)) {
            item("hero") {
                Hero(
                    imagem = imagemHero(carga, t.poster),
                    pronto = carga != null,
                    logo = d?.logo,
                    titulo = titulo,
                    classificacao = d?.classificacao,
                    meta = listOfNotNull(
                        anoOuEstreia(d?.data ?: t.data),
                        if (t.serie) d?.temporadas?.let { if (it == 1) "1 temporada" else "$it temporadas" } else TmdbCore.duracaoTexto(d?.duracao),
                        d?.generos.orEmpty().take(2).joinToString(", ").ifBlank { null },
                    ),
                    nota = d?.nota ?: t.nota,
                    votos = d?.votos ?: 0,
                ) {
                    val achou = fenix
                    if (lancado && achou?.isEmpty() == true) AvisoForaDoApp()
                    when {
                        !lancado -> EmBreve()
                        achou == null -> AreaAssistir("Procurando fontes…", 0, 0, carregando = true) {}
                        achou.isNotEmpty() -> AreaAssistir("Assistir", 0, 0) { PlaybackQueue.start(context, achou.take(1), 0) }
                        filme != null -> AreaAssistir(
                            if (resume > 0) "Continuar pela web de ${relogio(resume)}" else "Assistir pela web", resume, Repository.getDuration(filme.url),
                            web = true,
                        ) { assistirWeb(filme) }
                        else -> {
                            val alvo = serie?.alvo
                            if (alvo == null) AreaAssistir("Buscando episódios…", 0, 0, carregando = true) {}
                            else {
                                val pos = Repository.getResume(alvo.url)
                                AreaAssistir(
                                    (if (pos > 0) "Continuar" else "Assistir") + " T${alvo.season} E${alvo.episode} pela web",
                                    pos, Repository.getDuration(alvo.url), web = true,
                                ) { assistirWeb(alvo) }
                            }
                        }
                    }
                    // tocando pelo Fenix (ou ainda procurando) também dá para escolher a web: é uma fonte só, e às vezes não abre
                    if (lancado && filme != null && (achou == null || achou.isNotEmpty())) FontesDaWeb(t.id, filme, titulo)
                    Acoes(
                        listOfNotNull(
                            filme?.takeIf { resume > 0 && achou?.isEmpty() == true }?.let { f ->
                                Acao(Lucide.RotateCcw, "Do início") { Repository.clearResume(f.url); assistirWeb(f) }
                            },
                            d?.trailer?.let { tr -> Acao(Lucide.Film, "Trailer") { abrirYoutube(context, tr.chave) } },
                            Acao(Lucide.Share2, "Compartilhar") { compartilhar(context, titulo, tipo, t.id) },
                        ),
                    )
                    Sinopse(escolherSinopse(d, t.sinopse.ifBlank { null }))
                }
            }
            if (serie != null) item("episodios") {
                SecaoEpisodios(
                    temporadas = serie.temporadas,
                    atual = serie.atual,
                    onTemporada = serie.onTemporada,
                    episodios = serie.episodios.orEmpty(),
                    tmdbId = t.id,
                    capaReserva = capa,
                    proximo = d?.proximo,
                    alvo = serie.alvo,
                    vistos = vistos,
                    vazio = if (serie.episodios == null) "Carregando episódios…" else "Não achei os episódios desta temporada",
                    onTocar = { assistirWeb(it) },
                )
            }
            secoesTmdb(d, abrir) { p -> nav.openPerson(p.id, p.nome, p.foto) }
            if (d != null) item("info") { PainelDetalhes(d) }
        }
        BarraTopo(estado, titulo) { nav.back() }
    }
}

private fun enderecoNoSite(tmdb: Long, serie: Boolean) =
    if (serie) "$SITE_W4LLE/streaming/detalhes/tv/$tmdb" else "$SITE_W4LLE/streaming/assistir/movie/$tmdb"

/** Uma série fora do catálogo: [episodios] da temporada aberta (null = carregando) e o [alvo] do botão principal. */
private class SerieWeb(
    val temporadas: List<Int>,
    val atual: Int,
    val onTemporada: (Int) -> Unit,
    val episodios: List<Entry>?,
    val alvo: Entry?,
)

@Composable
private fun rememberSerieWeb(
    tmdb: Long, titulo: String, capa: String?, d: TmdbCore.Detalhes?, hoje: String, recents: Any?, vistos: Set<String>,
): SerieWeb {
    val proximo = d?.proximo
    val temporadas = remember(d) {
        val n = (d?.temporadas ?: 1).coerceAtLeast(1)
        // o TMDB já conta a temporada anunciada: sem nenhum episódio no ar, ela não aparece
        (1..if (n > 1 && proximo?.first == n && proximo.second == 1) n - 1 else n).toList()
    }
    fun entrada(temporada: Int, episodio: Int) = Repository.webEntry(FontesWeb.Titulo(tmdb, temporada, episodio), titulo, capa)

    /** Só o que já foi ao ar. Sem data, vale a posição em relação ao próximo episódio. */
    suspend fun noAr(temporada: Int): List<Entry> = withContext(Dispatchers.IO) {
        runCatching { Repository.tmdb.temporada(tmdb, temporada) }.getOrDefault(emptyList()).filter { e ->
            val data = e.data?.takeIf { it.length >= 10 }
            if (data != null) data.take(10) <= hoje
            else proximo == null || temporada < proximo.first || (temporada == proximo.first && e.numero < proximo.second)
        }.map { entrada(temporada, it.numero) }
    }

    val ultimo = remember(tmdb, recents) { Repository.ultimoWeb(tmdb) }
    val doUltimo = load("web-ultimo", tmdb, ultimo?.season, titulo) { noAr(ultimo?.season ?: 1) }
    // o que está pela metade; se o último já foi visto, o seguinte; se nunca abriu nenhum, o primeiro
    val alvo = remember(ultimo, vistos, recents, doUltimo) {
        when {
            ultimo == null -> doUltimo?.let { it.firstOrNull() ?: entrada(1, 1) }
            Repository.getResume(ultimo.url) > 0 || !Repository.isWatched(ultimo.url) -> ultimo
            doUltimo == null -> null
            else -> doUltimo.firstOrNull { (it.episode ?: 0) > (ultimo.episode ?: 0) }
                ?: (ultimo.season ?: 0).plus(1).takeIf { it in temporadas }?.let { entrada(it, 1) }
                ?: ultimo
        }
    }
    var escolhida by rememberSaveable(tmdb) { mutableIntStateOf(-1) }
    val atual = if (escolhida in temporadas) escolhida else alvo?.season?.takeIf { it in temporadas } ?: temporadas.first()
    val episodios = load("web-temporada", tmdb, atual, titulo) { noAr(atual) }
    return SerieWeb(temporadas, atual, { escolhida = it }, episodios, alvo)
}

/** Abre um título pelas fontes da web, dentro do app. Sem [aviso] abre direto: é o "Continuar assistindo". */
@Composable
internal fun rememberAssistirWeb(aviso: Boolean = true): (Entry) -> Unit {
    val abrir = rememberAbrirWeb(aviso)
    return { e -> FontesWeb.tituloDe(e.url)?.let { abrir(it, e, null) } }
}

/** O que a pessoa pediu para abrir, enquanto o [ModalWeb] está na tela. */
private class PedidoWeb(val titulo: FontesWeb.Titulo, val entrada: Entry, val fonte: FontesWeb.Fonte)

/** [noApp] = o título também toca por uma fonte do app: o aviso não diz que ele só existe na web. */
@Composable
internal fun rememberAbrirWeb(aviso: Boolean = true, noApp: Boolean = false): (FontesWeb.Titulo, Entry, FontesWeb.Fonte?) -> Unit {
    val context = LocalContext.current
    var pedido by remember { mutableStateOf<PedidoWeb?>(null) }
    var trocando by remember { mutableStateOf(false) }
    var navegador by remember { mutableStateOf<FontesWeb.Titulo?>(null) }
    navegador?.let { t ->
        AvisoNavegador(onFechar = { navegador = null }) { navegador = null; abrirNoNavegador(context, enderecoNoSite(t.tmdb, t.serie)) }
    }
    pedido?.let { p ->
        if (trocando) FolhaDeFontes(
            atual = p.fonte.id,
            testadas = WebPlayerActivity.testadas(p.titulo),
            serie = p.titulo.serie,
            onFechar = { trocando = false },
            onNavegador = { trocando = false; pedido = null; navegador = p.titulo },
        ) { f -> trocando = false; pedido = PedidoWeb(p.titulo, p.entrada, f) }
        else ModalWeb(
            foraDoApp = !noApp && FontesWeb.ehWeb(p.entrada.url), serie = p.titulo.serie, fonte = p.fonte,
            onTrocar = { trocando = true }, onFechar = { pedido = null },
        ) { naoMostrar ->
            pedido = null
            LocalStore.gravarTexto(AVISO_WEB, "1")
            if (naoMostrar) LocalStore.gravarTexto(SEM_AVISO_WEB, "1")
            WebPlayerActivity.abrir(context, p.titulo, p.entrada, p.fonte)
        }
    }
    return { titulo, entrada, fonte ->
        // título do app em que a pessoa escolheu uma fonte da web: ela já viu de onde vem, basta avisar na primeira vez
        val avisa = aviso && LocalStore.lerTexto(SEM_AVISO_WEB) == null &&
            (!noApp && FontesWeb.ehWeb(entrada.url) || LocalStore.lerTexto(AVISO_WEB) == null)
        if (avisa) pedido = PedidoWeb(titulo, entrada, fonte ?: FontesWeb.porId(WebPlayerActivity.ultimaFonte(titulo)))
        else WebPlayerActivity.abrir(context, titulo, entrada, fonte)
    }
}

private const val AVISO_WEB = "aviso_web_visto"
private const val SEM_AVISO_WEB = "aviso_web_dispensado"

/** "Em breve" do site (ComingSoon): pílula de vidro sem toque, no lugar do Assistir de quem ainda não estreou. */
@Composable
fun EmBreve(modifier: Modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(), compacto: Boolean = false) {
    Row(
        modifier.height(if (compacto) 44.dp else 48.dp).clip(W4.Pill)
            .background(Color.White.copy(alpha = 0.1f)).border(1.dp, W4.Border, W4.Pill),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Clock, W4.TextSecondary, size = if (compacto) 16.dp else 18.dp)
        Spacer(Modifier.width(8.dp))
        Text("Em breve", color = W4.TextSecondary, fontSize = if (compacto) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Aviso antes de mandar para o site: ele usa players de terceiros, que mostram anúncios. Dicas para fugir deles. */
@Composable
private fun AvisoNavegador(onFechar: () -> Unit, onAbrir: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onFechar,
        containerColor = W4.Surface,
        title = { Text("Assistir no navegador", color = W4.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "Vamos abrir o site W4LLE TV. Os players de lá são de terceiros e podem mostrar anúncios.",
                    color = W4.TextSecondary, fontSize = 14.sp,
                )
                Spacer(Modifier.height(12.dp))
                Text("Para evitar os anúncios:", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                listOf(
                    "Use o navegador Brave: ele já bloqueia anúncios e janelas que abrem sozinhas.",
                    "Se abrir outra aba ou janela, feche e volte para o site.",
                    "Não instale nada, não aceite notificações e ignore avisos de vírus ou prêmio.",
                    "Pode ser preciso tocar no play mais de uma vez: o primeiro toque às vezes é do anúncio.",
                ).forEach { dica ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text("•  ", color = W4.TextSecondary, fontSize = 13.sp)
                        Text(dica, color = W4.TextSecondary, fontSize = 13.sp)
                    }
                }
                if (!braveInstalado(context)) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Baixar o Brave na Play Store",
                        color = W4.Brand, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$BRAVE")))
                            }.onFailure {
                                abrirNoNavegador(context, "https://play.google.com/store/apps/details?id=$BRAVE", usarBrave = false)
                            }
                        }.padding(vertical = 6.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onAbrir) { Text("Abrir site", color = W4.Text, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onFechar) { Text("Cancelar", color = W4.TextMuted) } },
    )
}

/**
 * "Fontes da web": o mesmo título nos players de outros sites, abertos dentro do app ([WebPlayerActivity]). Aparece em
 * todo título, mesmo nos que têm fonte do app: às vezes a única que existe não abre.
 * [entrada] é onde fica guardado o minuto: a mesma do botão Assistir, para um continuar de onde o outro parou.
 * Sem [tmdb] (o catálogo não sabe o código de todos), procura pelo [nome]; na dúvida, pergunta qual é.
 */
@Composable
private fun FontesDaWeb(tmdb: Long?, entrada: Entry, nome: String, ano: Int? = null) {
    val context = LocalContext.current
    val abrir = rememberAbrirWeb(noApp = true)
    val serie = entrada.type == ContentType.SERIES
    var aberto by remember { mutableStateOf(false) }
    var escolhendo by remember { mutableStateOf(false) }
    var navegador by remember { mutableStateOf(false) }
    var tentativa by remember { mutableIntStateOf(0) }
    // null = ainda procurando; falhou = sem internet
    var falhou by remember(nome) { mutableStateOf(false) }
    val achados by produceState<List<TmdbCore.Item>?>(null, tmdb, nome, tentativa) {
        if (tmdb != null) return@produceState
        falhou = false
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.porNome(nome, serie) }.getOrNull() }
        falhou = value == null
    }
    var guardada by remember(entrada.url) { mutableStateOf(Repository.escolhaWeb(entrada)) }
    val escolha = if (tmdb != null) null else guardada ?: remember(achados, ano) {
        achados?.let { TmdbCore.oMesmo(nome, ano, it) }?.let(::escolhaDe)
    }
    val id = tmdb ?: escolha?.tmdb
    val titulo = id?.let { if (serie) FontesWeb.Titulo(it, entrada.season ?: 1, entrada.episode ?: 1) else FontesWeb.Titulo(it) }

    Spacer(Modifier.height(10.dp))
    BotaoVidro("Fontes da web", Lucide.Globe, Modifier.widthIn(max = 340.dp).fillMaxWidth()) {
        if (titulo != null) aberto = true
        else { if (falhou) tentativa++; escolhendo = true }
    }
    if (escolha != null) Text(
        "Na web: ${escolha.rotulo} · Trocar",
        Modifier.clip(W4.Pill).clickable { escolhendo = true }.padding(horizontal = 12.dp, vertical = 10.dp),
        color = W4.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    if (escolhendo) FolhaDeTitulos(
        nome = TmdbCore.nomeLimpo(nome), serie = serie, achados = achados, falhou = falhou,
        onFechar = { escolhendo = false }, onTentar = { tentativa++ },
    ) { item ->
        guardada = escolhaDe(item).also { Repository.guardarEscolhaWeb(entrada, it) }
        escolhendo = false
        aberto = true
    }
    if (titulo == null) return
    if (navegador) AvisoNavegador(onFechar = { navegador = false }) {
        navegador = false
        abrirNoNavegador(context, enderecoNoSite(titulo.tmdb, titulo.serie))
    }
    if (aberto) FolhaDeFontes(
        atual = WebPlayerActivity.ultimaFonte(titulo),
        testadas = WebPlayerActivity.testadas(titulo),
        serie = titulo.serie,
        onFechar = { aberto = false },
        onNavegador = { aberto = false; navegador = true },
    ) { f ->
        aberto = false
        escolha?.let { Repository.guardarEscolhaWeb(entrada, it) } // o "Continuar" e o player também precisam saber
        abrir(titulo, entrada, f)
    }
}

private fun escolhaDe(i: TmdbCore.Item) = Repository.EscolhaWeb(i.id, i.titulo + (i.ano?.let { " ($it)" } ?: ""))

private const val BRAVE = "com.brave.browser"

private fun braveInstalado(context: Context): Boolean =
    runCatching { context.packageManager.getPackageInfo(BRAVE, 0); true }.getOrDefault(false)

/** Abre no Brave se estiver instalado (já bloqueia anúncios); senão, no navegador padrão. */
private fun abrirNoNavegador(context: Context, url: String, usarBrave: Boolean = true) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (usarBrave && braveInstalado(context)) {
        runCatching { context.startActivity(Intent(intent).setPackage(BRAVE)); return }
    }
    runCatching { context.startActivity(intent) }.onFailure { avisar(context, "Não consegui abrir o navegador") }
}

// =====================================================================================================================
// Série
// =====================================================================================================================

@Composable
fun DetalhesSerieV2(show: Show, nav: Nav) {
    val context = LocalContext.current
    var tentativa by remember(show.key) { mutableIntStateOf(0) }
    val result = load(show.key, tentativa) { Repository.episodes(show) }
    val destaque = remember(show.key) { Repository.destaque(Repository.showRef(show)) }
    val favs by Repository.favorites.collectAsState()
    val watched by Repository.watched.collectAsState()
    val recents by LocalStore.recentsVersion.collectAsState()
    val tmdbId = remember(show.key) { Repository.tmdbDe(show) }
    val carga = rememberDetalhes("tv", tmdbId)
    val d = carga?.d
    val abrir = rememberAbrirTitulo(nav)
    val estado = rememberLazyListState()
    val titulo = show.name

    val todos = result?.list.orEmpty()
    val temporadas = remember(todos) { todos.groupBy { it.season ?: 0 }.toSortedMap().toList() }
    val fila = remember(todos) { seriesQueue(todos) }
    // mesmo critério da tela oficial: o que está pela metade, senão o seguinte ao último visto, senão o primeiro
    val alvo = remember(fila, watched, recents) {
        if (fila.isEmpty()) null
        else fila.firstOrNull { Repository.progress(it.url) != null }
            ?: fila.lastOrNull { Repository.isWatched(it.url) }?.let { ultimo -> fila.getOrNull(fila.indexOf(ultimo) + 1) }
            ?: fila.first()
    }
    var temporada by rememberSaveable(show.key) { mutableIntStateOf(-1) }
    val atual = if (temporada >= 0) temporada else alvo?.season ?: temporadas.firstOrNull()?.first ?: 1
    val episodios = temporadas.firstOrNull { it.first == atual }?.second.orEmpty()
    val qtdTemporadas = temporadas.count { it.first != 0 }
    val naLista = Repository.isShowFavorite(show, favs)
    fun tocar(ep: Entry) = PlaybackQueue.start(context, fila, fila.indexOfFirst { it.url == ep.url }.coerceAtLeast(0))
    val info = result?.info
    val sufixo = if (alvo?.season != null && alvo.episode != null) " T${alvo.season} E${alvo.episode}" else ""

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        LazyColumn(Modifier.fillMaxSize(), state = estado, contentPadding = PaddingValues(bottom = 40.dp)) {
            item("hero") {
                val nTemp = d?.temporadas ?: qtdTemporadas.takeIf { it > 0 }
                Hero(
                    imagem = imagemHero(carga, info?.p ?: show.logo),
                    pronto = carga != null,
                    logo = d?.logo,
                    titulo = titulo,
                    classificacao = d?.classificacao,
                    meta = listOfNotNull(
                        anoOuEstreia(d?.data) ?: info?.a?.toString() ?: destaque?.ano?.toString(),
                        nTemp?.let { "$it temporada${if (it > 1) "s" else ""}" },
                        (d?.generos ?: destaque?.generos ?: info?.g).orEmpty().take(2).joinToString(", ").ifBlank { null },
                        STATUS_SERIE[d?.status],
                    ),
                    nota = d?.nota ?: 0.0,
                    votos = d?.votos ?: 0,
                ) {
                    when {
                        result == null -> AreaAssistir("Buscando episódios…", 0, 0, carregando = true) {}
                        alvo == null -> AreaAssistir("Tentar de novo", 0, 0, icone = Lucide.RefreshCw) { tentativa++ }
                        else -> {
                            val pos = Repository.getResume(alvo.url)
                            AreaAssistir(
                                (if (Repository.progress(alvo.url) != null) "Continuar" else "Assistir") + sufixo,
                                pos, Repository.getDuration(alvo.url),
                            ) { tocar(alvo) }
                            if (alvo.season != null && alvo.episode != null) FontesDaWeb(tmdbId, alvo, titulo, info?.a ?: destaque?.ano)
                        }
                    }
                    // sem episódio nenhum no app: a página da série com a lista do TMDB, que toca pela web
                    if (result != null && alvo == null && tmdbId != null) {
                        Spacer(Modifier.height(10.dp))
                        BotaoVidro("Fontes da web", Lucide.Globe, Modifier.widthIn(max = 340.dp).fillMaxWidth()) {
                            nav.openTmdb(TmdbCore.Item(tmdbId, "tv", titulo, d?.poster, null, d?.nota ?: 0.0, d?.data, emptyList(), ""))
                        }
                    }
                    if (result != null && alvo == null) {
                        Text(
                            result.error?.let { "Não consegui buscar os episódios: $it" } ?: "Nenhum episódio encontrado",
                            color = W4.TextMuted, fontSize = 12.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    // Dublado/Legendado fica só dentro do player, como nos streamings (e a tela ganha espaço)
                    Acoes(
                        listOfNotNull(
                            d?.trailer?.let { t -> Acao(Lucide.Film, "Trailer") { abrirYoutube(context, t.chave) } },
                            Acao(if (naLista) Lucide.Check else Lucide.Plus, "Minha lista", ativo = naLista) {
                                val agora = Repository.toggleShowFavorite(show, alvo?.url)
                                avisar(context, if (agora) "Adicionado à Minha lista" else "Removido da Minha lista")
                            },
                            Acao(Lucide.Share2, "Compartilhar") { compartilhar(context, titulo, "tv", tmdbId) },
                        ),
                    )
                    Sinopse(escolherSinopse(d, info?.s))
                }
            }
            if (episodios.isNotEmpty()) item("episodios") {
                SecaoEpisodios(
                    temporadas = temporadas.map { it.first },
                    atual = atual,
                    onTemporada = { temporada = it },
                    episodios = episodios,
                    tmdbId = tmdbId,
                    capaReserva = show.logo,
                    proximo = d?.proximo,
                    alvo = alvo,
                    vistos = watched,
                    onTocar = { tocar(it) },
                )
            }
            secoesTmdb(d, abrir) { p -> nav.openPerson(p.id, p.nome, p.foto) }
            if (d != null) item("info") { PainelDetalhes(d) }
        }
        BarraTopo(estado, titulo) { nav.back() }
    }
}

// =====================================================================================================================
// Topo (pôster, logo, meta, notas)
// =====================================================================================================================

private fun imagemHero(carga: Carga?, reserva: String?): String? = when {
    carga == null -> null // espera o TMDB para não trocar a imagem na frente da pessoa
    carga.d?.poster != null -> img(carga.d.poster, "w780")
    reserva.isNullOrBlank() -> null
    reserva.startsWith("http") -> reserva
    else -> img(reserva, "w780")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hero(
    imagem: String?,
    pronto: Boolean,
    logo: String?,
    titulo: String,
    classificacao: String?,
    meta: List<String>,
    nota: Double,
    votos: Int,
    conteudo: @Composable ColumnScope.() -> Unit,
) {
    val tela = LocalConfiguration.current.screenHeightDp.dp
    val ken by rememberInfiniteTransition(label = "ken").animateFloat(
        1f, 1.08f, infiniteRepeatable(tween(20_000, easing = LinearEasing), RepeatMode.Reverse), label = "ken",
    )
    Box(Modifier.fillMaxWidth()) {
        // pôster sem texto em 72% da altura, sumindo aos poucos embaixo (como o .hero-fade-mobile do site)
        if (imagem != null) {
            AsyncImage(
                imagem, null,
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxWidth().height(tela * 0.72f)
                    .graphicsLayer { scaleX = ken; scaleY = ken; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    },
            )
        }
        Box(
            Modifier.fillMaxWidth().height(tela * 0.72f).background(
                Brush.verticalGradient(0f to W4.Bg.copy(alpha = 0.55f), 0.2f to Color.Transparent, 0.5f to Color.Transparent, 1f to W4.Bg.copy(alpha = 0.9f)),
            ),
        )
        // o texto começa a 46% da tela, por cima do fim do pôster (pt-[46vh] do site)
        Column(
            Modifier.fillMaxWidth().padding(top = tela * 0.46f).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                when {
                    !pronto -> Unit
                    logo != null -> AsyncImage(
                        img(logo, "w500"), titulo, contentScale = ContentScale.Fit,
                        modifier = Modifier.height(72.dp).fillMaxWidth(0.8f),
                    )
                    else -> Text(
                        titulo, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, lineHeight = 35.sp,
                        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 18f)),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // esta versão do Compose não tem itemVerticalAlignment: cada item centraliza na linha com align
                val meio = Modifier.align(Alignment.CenterVertically)
                classificacao?.let { Box(meio) { SeloClassificacao(it) } }
                meta.forEachIndexed { i, m ->
                    if (i > 0) Box(meio) { Ponto() }
                    Text(m, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = meio)
                }
            }
            if (nota > 0) {
                Spacer(Modifier.height(12.dp))
                PilulaNota(nota, votos)
            }
            Spacer(Modifier.height(20.dp))
            conteudo()
        }
    }
}

/** Classificação indicativa com as cores oficiais do ClassInd (exceção do site: é sinalização, não cor nossa). */
@Composable
internal fun SeloClassificacao(c: String) {
    val (fundo, texto) = when (c) {
        "L" -> Color(0xFF0C9447) to Color.White
        "10" -> Color(0xFF0F7DC2) to Color.White
        "12" -> Color(0xFFF8C411) to Color(0xFF111111)
        "14" -> Color(0xFFE67824) to Color.White
        "16" -> Color(0xFFDB2827) to Color.White
        else -> Color.Black to Color.White
    }
    Box(
        Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).clip(W4.RadiusXs).background(fundo)
            .then(if (c == "18") Modifier.border(1.dp, Color.White.copy(alpha = 0.4f), W4.RadiusXs) else Modifier)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) { Text(c, color = texto, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
}

/** Pílula neutra da nota do TMDB (sem amarelo: cor só com função). */
@Composable
internal fun PilulaNota(nota: Double, votos: Int) {
    Row(
        Modifier.height(28.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.1f)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LucideIcon(Lucide.Star, W4.Text, size = 12.dp, preenchido = true)
        Spacer(Modifier.width(6.dp))
        Text("%.1f".format(Locale.US, nota), color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        votosTexto(votos)?.let {
            Spacer(Modifier.width(6.dp))
            Text(it, color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Botão branco de assistir (até 340 de largura) e, se já começou, a linha de progresso em cyan com o tempo que falta. */
@Composable
private fun AreaAssistir(
    texto: String,
    posicao: Long,
    duracao: Long,
    icone: List<String>? = Lucide.Play,
    carregando: Boolean = false,
    web: Boolean = false, // toca pelo player de outro site: outro botão, para não parecer que é do app
    onClick: () -> Unit,
) {
    Column(Modifier.widthIn(max = 340.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (web) BotaoWeb(texto, Modifier.fillMaxWidth(), onClick)
        else BotaoPrimario(texto, if (carregando) null else icone, Modifier.fillMaxWidth().alpha(if (carregando) 0.6f else 1f), onClick = onClick)
        if (posicao > 0 && duracao > 0) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(3.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth((posicao.toFloat() / duracao).coerceIn(0f, 1f)).fillMaxHeight().background(W4.Brand))
                }
                Spacer(Modifier.width(10.dp))
                val falta = ((duracao - posicao) / 60_000).toInt()
                Text(
                    if (falta < 1) "Falta menos de 1min" else "Faltam ${TmdbCore.duracaoTexto(falta)}",
                    color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private class Acao(val icone: List<String>, val rotulo: String, val ativo: Boolean = false, val onClick: () -> Unit)

/** Ações redondas com o nome embaixo (Trailer, Minha lista, Visto, Compartilhar), como o site no celular. */
@Composable
private fun Acoes(lista: List<Acao>) {
    // Largura dividida por igual entre os botões: com 5 (Do início + Trailer + ...) a largura fixa de cada um não
    // cabia no celular e eles ficavam amassados. Com poucos, cada um fica no máximo 88dp e o grupo vem centralizado.
    Row(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalArrangement = Arrangement.Center) {
        lista.forEach { a ->
            Column(Modifier.weight(1f, fill = false).widthIn(max = 88.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(if (a.ativo) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = a.onClick),
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(a.icone, W4.Text, size = 18.dp, descricao = a.rotulo) }
                Spacer(Modifier.height(6.dp))
                Text(
                    a.rotulo, color = if (a.ativo) W4.Text else W4.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Português primeiro: a do TMDB em pt, senão a do catálogo, e só então a do TMDB em inglês. */
private fun escolherSinopse(d: TmdbCore.Detalhes?, catalogo: String?): String? {
    val tmdb = d?.sinopse?.ifBlank { null }
    val cat = catalogo?.ifBlank { null }
    return if (d?.sinopseIngles == true) cat ?: tmdb else tmdb ?: cat
}

/** Sinopse com 4 linhas e "Ler mais" quando passa disso. */
@Composable
private fun Sinopse(texto: String?) {
    if (texto.isNullOrBlank()) return
    var aberta by remember(texto) { mutableStateOf(false) }
    var corta by remember(texto) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 22.dp).clickable(enabled = corta || aberta) { aberta = !aberta }) {
        Text(
            texto, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 21.sp,
            maxLines = if (aberta) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!aberta) corta = it.hasVisualOverflow },
        )
        if (corta || aberta) {
            Text(
                if (aberta) "Mostrar menos" else "Ler mais", color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Barra de cima: só o botão de voltar em vidro; ao rolar, ganha fundo escuro e o nome do título. */
@Composable
private fun BarraTopo(estado: LazyListState, titulo: String, onVoltar: () -> Unit) {
    val limite = with(LocalDensity.current) { (LocalConfiguration.current.screenHeightDp * 0.4f).dp.roundToPx() }
    val solida by remember { derivedStateOf { estado.firstVisibleItemIndex > 0 || estado.firstVisibleItemScrollOffset > limite } }
    val a by animateFloatAsState(if (solida) 1f else 0f, tween(240, easing = W4Ease), label = "topo")
    Box(Modifier.fillMaxWidth().background(W4.Bg.copy(alpha = a)).statusBarsPadding().height(56.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(40.dp).clip(CircleShape).background(W4.Glass)
                .border(1.dp, W4.BorderStrong, CircleShape).clickable(onClick = onVoltar),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.ArrowLeft, W4.Text, size = 20.dp, descricao = "Voltar") }
        Text(
            titulo, color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 64.dp, end = 20.dp).alpha(a),
        )
    }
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
    vazio: String = "",
    onTocar: (Entry) -> Unit,
) {
    val doTmdb = load("temporada", tmdbId, atual) {
        if (tmdbId == null || atual == 0) emptyList() else withContext(Dispatchers.IO) { Repository.tmdb.temporada(tmdbId, atual) }
    }.orEmpty().associateBy { it.numero }
    TituloSecao("Episódios")
    if (temporadas.size > 1) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(temporadas) { t ->
                val ativo = t == atual
                Box(
                    Modifier.height(36.dp).clip(W4.Pill)
                        .background(if (ativo) W4.Action else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, if (ativo) Color.Transparent else W4.BorderStrong, W4.Pill)
                        .clickable { onTemporada(t) }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (t == 0) "Extras" else "Temporada $t", color = if (ativo) W4.OnAction else W4.Text,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (episodios.isEmpty()) "" else "${episodios.size} episódio${if (episodios.size == 1) "" else "s"}", color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        proximo?.let { (t, e, data) ->
            Text(
                "Próximo: T$t E$e" + (dataCurta(data)?.let { " · $it" } ?: ""),
                color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    // do tamanho dos cartões: a página não pula quando eles chegam
    if (episodios.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) { Text(vazio, color = W4.TextMuted, fontSize = 13.sp) }
        return
    }
    val lista = rememberLazyListState()
    // abre a fileira no episódio do botão principal
    LaunchedEffect(atual, alvo?.url) {
        val i = episodios.indexOfFirst { it.url == alvo?.url }
        if (i > 0) lista.scrollToItem(i)
    }
    LazyRow(state = lista, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(episodios, key = { _, e -> e.url }) { i, e ->
            val numero = e.episode ?: (i + 1)
            CartaoEpisodio(
                e, numero, doTmdb[numero], capaReserva,
                visto = e.url.hashCode().toString() in vistos,
                atual = e.url == alvo?.url,
                onClick = { onTocar(e) },
            )
        }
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
    val progresso = Repository.progress(e.url)
    val imagem = img(tm?.imagem, "w300") ?: e.logo ?: capaReserva
    Column(
        Modifier.width(272.dp).clip(W4.RadiusLg).background(W4.Surface)
            .border(if (atual) 2.dp else 1.dp, if (atual) W4.Text else Color.White.copy(alpha = 0.07f), W4.RadiusLg)
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(W4.SurfaceRaised)) {
            if (imagem != null) {
                AsyncImage(
                    imagem, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (tm?.imagem == null) 0.45f else 1f),
                )
            }
            if (tm?.imagem == null) {
                // sem imagem do episódio: o número grande por cima da capa da série, como na tela oficial
                Text(
                    numero.toString(), color = W4.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            // marcar como visto sem abrir o episódio
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(30.dp).clip(CircleShape)
                    .background(if (visto) W4.Success else Color.Black.copy(alpha = 0.7f))
                    .clickable { if (visto) Repository.unmarkWatched(e.url) else Repository.markWatched(e.url) },
                contentAlignment = Alignment.Center,
            ) {
                LucideIcon(Lucide.Check, if (visto) W4.Bg else W4.Text, size = 15.dp, traco = 2.6f, descricao = if (visto) "Desmarcar visto" else "Marcar como visto")
            }
            TmdbCore.duracaoTexto(tm?.duracao)?.let {
                Text(
                    it, color = W4.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(W4.Pill).background(W4.Glass)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (progresso != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progresso.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
            }
        }
        Column(Modifier.padding(14.dp)) {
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
// Seções do TMDB: elenco, trailers, recomendações
// =====================================================================================================================

private fun androidx.compose.foundation.lazy.LazyListScope.secoesTmdb(
    d: TmdbCore.Detalhes?,
    abrir: (TmdbCore.Item) -> Unit,
    abrirPessoa: (TmdbCore.Pessoa) -> Unit,
) {
    d ?: return
    if (d.elenco.isNotEmpty()) item("elenco") {
        TituloSecao("Elenco")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(d.elenco, key = { it.id }) { p -> CartaoPessoa(p) { abrirPessoa(p) } }
        }
    }
    if (d.videos.isNotEmpty()) item("videos") {
        val context = LocalContext.current
        TituloSecao("Trailers e extras")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(d.videos.take(12), key = { it.chave }) { v -> CartaoVideo(v) { abrirYoutube(context, v.chave) } }
        }
    }
    if (d.recomendacoes.isNotEmpty()) item("recomendacoes") {
        TituloSecao("Você também pode gostar")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(d.recomendacoes, key = { it.tipo + it.id }) { r -> PosterSimples(img(r.poster, "w342"), r.titulo) { abrir(r) } }
        }
    }
}

@Composable
private fun CartaoPessoa(p: TmdbCore.Pessoa, onClick: () -> Unit) {
    Column(Modifier.width(88.dp).clip(W4.RadiusMd).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(W4.SurfaceRaised), contentAlignment = Alignment.Center) {
            if (p.foto != null) {
                AsyncImage(img(p.foto, "w185"), p.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(iniciais(p.nome), color = W4.TextMuted, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            p.nome, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        if (p.papel.isNotBlank()) {
            Text(
                p.papel, color = W4.TextMuted, fontSize = 11.5.sp, lineHeight = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun CartaoVideo(v: TmdbCore.Video, onClick: () -> Unit) {
    Box(
        Modifier.width(240.dp).aspectRatio(16f / 9f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd).clickable(onClick = onClick),
    ) {
        AsyncImage(v.miniatura, v.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape).background(W4.Glass).border(1.dp, W4.BorderStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.Play, W4.Text, size = 18.dp, preenchido = true) }
        Text(
            v.nome.ifBlank { v.tipo }, color = W4.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).widthIn(max = 220.dp).clip(W4.Pill)
                .background(W4.Glass).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PosterSimples(imagem: String?, titulo: String, largura: Dp = 130.dp, onClick: () -> Unit) {
    Box(
        Modifier.width(largura).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd).clickable(onClick = onClick),
    ) {
        AsyncImage(imagem, titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

// =====================================================================================================================
// Painel "Detalhes" (InfoPanel do site)
// =====================================================================================================================

@Composable
private fun PainelDetalhes(d: TmdbCore.Detalhes) {
    val linhas = remember(d) { linhasDetalhes(d) }
    if (linhas.isEmpty()) return
    TituloSecao("Detalhes")
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(W4.RadiusLg).background(W4.Surface)
            .border(1.dp, W4.Border, W4.RadiusLg).padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        linhas.forEachIndexed { i, (rotulo, valor) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text(rotulo, color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.width(124.dp))
                Text(valor, color = W4.TextSecondary, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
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

private fun iniciais(nome: String) = nome.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

private fun relogio(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%02d:%02d".format(t / 60, t % 60)
}

private fun avisar(context: Context, texto: String) = Toast.makeText(context, texto, Toast.LENGTH_SHORT).show()

private fun abrirYoutube(context: Context, chave: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$chave"))) }
        .onFailure { avisar(context, "Não consegui abrir o vídeo") }
}

/** Compartilha o nome e a página do título no TMDB (o app não tem endereço próprio para o título). */
private fun compartilhar(context: Context, titulo: String, tipo: String, tmdb: Long?) {
    val texto = titulo + (tmdb?.let { "\nhttps://www.themoviedb.org/$tipo/$it" } ?: "")
    val envio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto)
    runCatching { context.startActivity(Intent.createChooser(envio, "Compartilhar")) }
}
