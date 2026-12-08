@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.guisousa.minhatv.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.minhatv.core.Ficha
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import dev.guisousa.minhatv.data.Entry
import dev.guisousa.minhatv.data.Repository
import dev.guisousa.minhatv.data.Show
import dev.guisousa.minhatv.player.PlaybackQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Detalhes de filme e série do NOSSO catálogo no visual W4LLE (igual ao celular e ao Windows): fundo grande,
 * logo, ficha, sinopse, Assistir/Continuar, Trailer e Minha lista; nas séries, temporadas e episódios com as
 * imagens do TMDB; embaixo, elenco e recomendações. Sem o botão Dublado/Legendado: a versão se troca dentro do
 * player, como nos streamings. Sem TMDB (sem chave ou sem internet) a tela usa só a ficha do catálogo.
 */

/** Resultado do TMDB; null = ainda carregando (não troca a imagem na frente da pessoa). [id] = código achado no TMDB. */
private class CargaTv(val d: TmdbCore.Detalhes?, val id: Long?)

/** Nome comparável: sem acento, minúsculo, sem "(2023)"/"[L]" e só letras e números. */
private fun nomeComparavel(s: String): String =
    java.text.Normalizer.normalize(s.replace(Regex("""[(\[].*?[)\]]"""), ""), java.text.Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "").lowercase().replace(Regex("[^a-z0-9]+"), "")

/**
 * Alguns títulos da lista não vêm ligados ao TMDB (ex.: One Piece). Aí procura pelo nome, mas só aceita
 * resultado do mesmo tipo com o nome igual (e o mesmo ano, quando sabemos): melhor ficar sem foto do que
 * mostrar a ficha de outro título.
 */
private fun procurarNoTmdb(tipo: String, nome: String, ano: Int?): Long? {
    val alvo = nomeComparavel(nome).ifBlank { return null }
    val achados = Repository.tmdb.buscar(nome.replace(Regex("""[(\[].*?[)\]]"""), "").trim())?.itens.orEmpty()
    return achados.firstOrNull { t ->
        t.tipo == tipo && nomeComparavel(t.titulo) == alvo &&
            (ano == null || t.ano?.toIntOrNull()?.let { kotlin.math.abs(it - ano) <= 1 } != false)
    }?.id
}

@Composable
private fun rememberCargaTv(tipo: String, tmdb: Long?, nome: String, ano: Int?): CargaTv? =
    produceState<CargaTv?>(null, tipo, tmdb, nome) {
        value = if (!Repository.tmdb.temChave) CargaTv(null, null) else withContext(Dispatchers.IO) {
            val id = tmdb ?: runCatching { procurarNoTmdb(tipo, nome, ano) }.getOrNull()
            CargaTv(id?.let { runCatching { Repository.tmdb.detalhes(tipo, it) }.getOrNull() }, id)
        }
    }.value

/** Foco inicial no botão principal só na primeira vez (ao voltar do player, o FocusMemory devolve onde estava). */
@Composable
private fun FocoInicial(requester: FocusRequester, pronto: Boolean) {
    var feito by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pronto) {
        if (!feito && pronto) {
            repeat(10) { runCatching { requester.requestFocus() }; delay(80) }
            feito = true
        }
    }
}

private fun relogioTv(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

/** Sinopse: a do TMDB em português; se o TMDB só tiver em inglês, a do catálogo. */
private fun sinopseTv(d: TmdbCore.Detalhes?, catalogo: String?): String? {
    val tm = d?.sinopse?.ifBlank { null }
    val cat = catalogo?.ifBlank { null }
    return if (d?.sinopseIngles == true) cat ?: tm else tm ?: cat
}

/** Trailer no app do YouTube da TV (o nosso player é só para o catálogo). */
private fun abrirTrailerTv(context: android.content.Context, chave: String) {
    val tentativas = listOf("vnd.youtube:$chave", "https://www.youtube.com/watch?v=$chave")
    for (u in tentativas) {
        val ok = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (ok) return
    }
    Toast.makeText(context, "Instale o YouTube na TV para ver o trailer", Toast.LENGTH_SHORT).show()
}

/** Logo do TMDB (sem texto em volta); sem logo, o nome em letras grandes. */
@Composable
private fun LogoTv(logo: String?, titulo: String, alturaMax: Dp = 110.dp, larguraMax: Dp = 420.dp) {
    var falhou by remember(logo) { mutableStateOf(false) }
    if (logo != null && !falhou) {
        AsyncImage(
            img(logo, "w500"), titulo, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
            onError = { falhou = true },
            modifier = Modifier.heightIn(max = alturaMax).widthIn(max = larguraMax),
        )
    } else {
        Text(
            titulo, color = W4.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = W4.Inter, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
        )
    }
}

/** Linha de informações quando o TMDB não respondeu: ano, temporadas/categoria e gêneros da ficha. */
@Composable
private fun MetaCatalogoTv(partes: List<String>) {
    val p = partes.filter { it.isNotBlank() }
    if (p.isEmpty()) return
    Text(p.joinToString("  ·  "), color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Barrinha de quanto já foi visto, embaixo dos botões. */
@Composable
private fun ProgressoTv(fracao: Float, restante: String?) {
    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(220.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(fracao.coerceIn(0f, 1f)).height(4.dp).background(W4.Brand))
        }
        if (restante != null) {
            Spacer(Modifier.width(10.dp))
            Text(restante, color = W4.TextMuted, fontSize = 12.sp)
        }
    }
}

/** Topo comum: rótulo, logo, ficha, sinopse e os botões. */
@Composable
private fun TopoTv(
    rotulo: String,
    logo: String?,
    titulo: String,
    d: TmdbCore.Detalhes?,
    metaReserva: List<String>,
    sinopse: String?,
    botoes: @Composable () -> Unit,
    rodape: @Composable () -> Unit = {},
) {
    Column(Modifier.topoDetalhesTv().padding(start = MARGEM_TV, end = MARGEM_TV, top = 130.dp).width(580.dp)) {
        Text(rotulo.uppercase(), color = W4.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(10.dp))
        LogoTv(logo, titulo)
        Spacer(Modifier.height(14.dp))
        if (d != null) FichaTv(d, null) else MetaCatalogoTv(metaReserva)
        if (!sinopse.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(sinopse, color = W4.TextSecondary, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { botoes() }
        rodape()
    }
}

// ======================= Filme =======================

@Composable
fun DetalhesFilmeTv(e: Entry, nav: Nav) {
    val context = LocalContext.current
    val favs by Repository.favorites.collectAsState()
    val vistos by Repository.watched.collectAsState()
    val ficha by produceState<Ficha?>(null, e.url) { value = runCatching { Repository.movieInfo(e) }.getOrNull() }
    val destaque = remember(e.url) { Repository.destaque(e.url) }
    val tmdbId = remember(e.url) { Repository.tmdbDe(e) }
    val carga = rememberCargaTv("movie", tmdbId, e.name, e.year)
    val d = carga?.d
    // sem TMDB: "Mais como este" vem do nosso catálogo (mesma categoria)
    val parecidos by produceState<List<Entry>>(emptyList(), e.url, carga) {
        value = if (carga != null && d == null) runCatching { Repository.similarMovies(e) }.getOrDefault(emptyList()) else emptyList()
    }
    val resume = Repository.getResume(e.url)
    val dur = Repository.duration(e.url)
    val naLista = e.url in favs
    val visto = e.url.hashCode().toString() in vistos
    val principal = remember { FocusRequester() }
    FocoInicial(principal, carga != null)

    TelaDetalhesTv(fundo = d?.fundo ?: destaque?.fundo ?: ficha?.b) {
        item("topo") {
            TopoTv(
                rotulo = listOfNotNull("Filme", e.group.takeIf { it.isNotBlank() }).joinToString("  ·  "),
                logo = d?.logo, titulo = e.name, d = d,
                metaReserva = listOfNotNull(
                    (e.year ?: ficha?.a ?: destaque?.ano)?.toString(),
                    (destaque?.generos ?: ficha?.g).orEmpty().take(3).joinToString(", "),
                    "4K".takeIf { destaque?.k4 == true },
                    if (visto) "Visto" else null,
                ),
                sinopse = sinopseTv(d, ficha?.s),
                botoes = {
                    BotaoPrimarioTv(
                        if (resume > 0) "Continuar de ${relogioTv(resume)}" else "Assistir", Lucide.Play,
                        Modifier.focusRequester(principal), focusKey = "main:${e.url}",
                    ) { PlaybackQueue.start(context, listOf(e), 0) }
                    d?.trailer?.let { t -> BotaoVidroTv("Trailer", Lucide.Film, focusKey = "trailer:${e.url}") { abrirTrailerTv(context, t.chave) } }
                    BotaoIconeTv(
                        if (naLista) Lucide.Check else Lucide.Plus, if (naLista) "Tirar da Minha lista" else "Pôr na Minha lista",
                        focusKey = "lista:${e.url}",
                    ) { toggleFav(context, e) }
                },
                rodape = {
                    if (resume > 0 && dur > 0) ProgressoTv(resume.toFloat() / dur, "faltam ${((dur - resume) / 60_000).coerceAtLeast(1)} min")
                },
            )
        }
        secoesTmdbTv(d, nav)
        if (d == null && parecidos.isNotEmpty()) item("parecidos") {
            TituloSecaoTv("Mais como este")
            FileiraTv {
                items(parecidos.size, key = { parecidos[it].url }) { i ->
                    val m = parecidos[i]
                    PosterCard(m.name, m.logo, key = "sim:${m.url}", progress = Repository.progress(m.url), onClick = { nav.openMovie(m) }, onLongClick = { toggleFav(context, m) })
                }
            }
        }
    }
}

// ======================= Série =======================

@Composable
fun DetalhesSerieTv(show: Show, nav: Nav) {
    val context = LocalContext.current
    val favs by Repository.favorites.collectAsState()
    val vistos by Repository.watched.collectAsState()
    var tentativa by remember(show.key) { mutableIntStateOf(0) }
    val eps by produceState<Repository.Episodes?>(null, show.key, tentativa) { value = Repository.episodes(show) }
    val ref = remember(show.key) { Repository.showRef(show) }
    val destaque = remember(ref) { Repository.destaque(ref) }
    val tmdbId = remember(show.key) { Repository.tmdbDe(show) }
    val carga = rememberCargaTv("tv", tmdbId, show.name, show.year)
    val d = carga?.d
    val info = eps?.info

    val todos = eps?.list.orEmpty()
    val temporadas = remember(todos) { todos.map { it.season ?: 0 }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it } }
    // fila do player: todas as temporadas em ordem (o próximo episódio passa para a temporada seguinte)
    val fila = remember(todos) { todos.filter { (it.season ?: 0) != 0 } + todos.filter { (it.season ?: 0) == 0 } }
    // botão principal: o episódio pela metade, senão o seguinte ao último visto, senão o primeiro
    val alvo = remember(fila, vistos) {
        fila.firstOrNull { Repository.progress(it.url) != null }
            ?: fila.indexOfLast { Repository.isWatched(it.url) }.takeIf { it >= 0 }?.let { fila.getOrNull(it + 1) }
            ?: fila.firstOrNull()
    }
    var escolhida by rememberSaveable(show.key) { mutableStateOf<Int?>(null) }
    val temporada = escolhida ?: alvo?.season ?: temporadas.firstOrNull() ?: 0
    val episodios = todos.filter { (it.season ?: 0) == temporada }
    fun tocar(ep: Entry) = PlaybackQueue.start(context, fila, fila.indexOfFirst { it.url == ep.url }.coerceAtLeast(0))
    val naLista = ref in favs
    val principal = remember { FocusRequester() }
    FocoInicial(principal, eps != null)

    TelaDetalhesTv(fundo = d?.fundo ?: destaque?.fundo ?: info?.b) {
        item("topo") {
            val nTemp = temporadas.count { it != 0 }.takeIf { it > 0 } ?: destaque?.temporadas?.takeIf { it > 0 }
            TopoTv(
                rotulo = listOfNotNull("Série", d?.emissoras?.firstOrNull()).joinToString("  ·  "),
                logo = d?.logo, titulo = show.name, d = d,
                metaReserva = listOfNotNull(
                    (show.year ?: info?.a ?: destaque?.ano)?.toString(),
                    nTemp?.let { "$it temporada${if (it > 1) "s" else ""}" },
                    (destaque?.generos ?: info?.g).orEmpty().take(3).joinToString(", "),
                ),
                sinopse = sinopseTv(d, info?.s),
                botoes = {
                    val carregando = eps == null
                    when {
                        carregando -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Spinner(18.dp); Spacer(Modifier.width(10.dp))
                            Text("Buscando os episódios…", color = W4.TextSecondary, fontSize = 14.sp)
                        }
                        alvo == null -> BotaoPrimarioTv("Tentar de novo", Lucide.RefreshCw, Modifier.focusRequester(principal)) { tentativa++ }
                        else -> {
                            val sufixo = if (alvo.season != null && alvo.episode != null) " T${alvo.season} E${alvo.episode}" else ""
                            BotaoPrimarioTv(
                                (if (Repository.progress(alvo.url) != null) "Continuar" else "Assistir") + sufixo, Lucide.Play,
                                Modifier.focusRequester(principal), focusKey = "main:${show.key}",
                            ) { tocar(alvo) }
                        }
                    }
                    d?.trailer?.let { t -> BotaoVidroTv("Trailer", Lucide.Film, focusKey = "trailer:${show.key}") { abrirTrailerTv(context, t.chave) } }
                    // Minha lista guarda a série inteira (não o episódio do botão)
                    BotaoIconeTv(
                        if (naLista) Lucide.Check else Lucide.Plus, if (naLista) "Tirar da Minha lista" else "Pôr na Minha lista",
                        focusKey = "lista:${show.key}",
                    ) { toggleFavRef(context, ref) }
                },
                rodape = {
                    val e = eps
                    if (e != null && alvo == null) {
                        Text(
                            e.error?.let { "Não consegui buscar os episódios: $it" } ?: "Nenhum episódio encontrado",
                            color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    alvo?.let { a -> Repository.progress(a.url)?.let { ProgressoTv(it, null) } }
                },
            )
        }
        if (episodios.isNotEmpty()) {
            item("eps:titulo") {
                Row(Modifier.padding(start = MARGEM_TV, end = MARGEM_TV, top = 26.dp), verticalAlignment = Alignment.Bottom) {
                    Text("Episódios", color = W4.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
                    Spacer(Modifier.width(12.dp))
                    Text("${episodios.size} episódio${if (episodios.size == 1) "" else "s"}", color = W4.TextMuted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 2.dp))
                    d?.proximo?.let { (t, n, _) ->
                        Spacer(Modifier.weight(1f))
                        Text("Próximo: T$t E$n", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (temporadas.size > 1) item("eps:temporadas") {
                FileiraTv(8.dp) {
                    items(temporadas.size, key = { "t${temporadas[it]}" }) { i ->
                        val t = temporadas[i]
                        ChipTemporadaTv(if (t == 0) "Extras" else "Temporada $t", t == temporada, "temp:${show.key}:$t") { escolhida = t }
                    }
                }
            }
            item("eps:$temporada") {
                val idTmdb = carga?.id
                val doTmdb by produceState<Map<Int, TmdbCore.Episodio>>(emptyMap(), idTmdb, temporada) {
                    value = if (idTmdb == null || temporada == 0 || !Repository.tmdb.temChave) emptyMap()
                    else withContext(Dispatchers.IO) { runCatching { Repository.tmdb.temporada(idTmdb, temporada) }.getOrDefault(emptyList()) }
                        .associateBy { it.numero }
                }
                FileiraTv(16.dp) {
                    items(episodios.size, key = { episodios[it].url }) { i ->
                        val ep = episodios[i]
                        val n = ep.episode ?: (i + 1)
                        CartaoEpisodioTv(ep, n, doTmdb[n], show.logo, ep.url.hashCode().toString() in vistos, ep.url == alvo?.url) { tocar(ep) }
                    }
                }
            }
        }
        secoesTmdbTv(d, nav)
    }
}

/** Pílula da temporada: a escolhida fica branca; com foco, borda e zoom. */
@Composable
private fun ChipTemporadaTv(texto: String, ativo: Boolean, chave: String, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick, shape = W4.Pill, focusKey = chave, focusScale = 1.06f,
        background = if (ativo) W4.Action else Color.White.copy(alpha = 0.08f),
        modifier = Modifier.height(38.dp),
    ) { f ->
        Text(
            texto, color = if (ativo || f) W4.OnAction else W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp),
        )
    }
}

/** Episódio: imagem do TMDB 16:9, número e nome, duração, "visto", progresso e duas linhas de sinopse. */
@Composable
private fun CartaoEpisodioTv(e: Entry, numero: Int, tm: TmdbCore.Episodio?, capaReserva: String?, visto: Boolean, atual: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val progresso = Repository.progress(e.url)
    val imagem = img(tm?.imagem, "w500") ?: e.logo ?: capaReserva
    // Na TV, a rolagem só traz a foto (que é o que recebe o foco) para a tela, e o título embaixo
    // ficava cortado na borda. Aqui pede para trazer o cartão inteiro (foto + título).
    val trazer = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val escopo = androidx.compose.runtime.rememberCoroutineScope()
    Column(
        Modifier.width(272.dp)
            .bringIntoViewRequester(trazer)
            .onFocusChanged { if (it.hasFocus) escopo.launch { trazer.bringIntoView() } },
    ) {
        FocusBox(
            onClick = onClick, onLongClick = { toggleFav(context, e) }, frame = true, focusScale = 1.05f, shape = W4.RadiusMd,
            background = W4.SurfaceRaised, focusKey = "e:${e.url}",
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        ) { f ->
            if (imagem != null) {
                AsyncImage(imagem, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(if (tm?.imagem == null) 0.45f else 1f))
            }
            if (tm?.imagem == null) {
                Text(numero.toString(), color = W4.Text, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.Center))
            }
            if (f) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
                Box(
                    Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape).background(Color.White),
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.Play, Color.Black, size = 18.dp, preenchido = true) }
            }
            if (visto) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp).clip(CircleShape).background(W4.Success),
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.Check, W4.Bg, size = 14.dp, traco = 2.6f, descricao = "Visto") }
            }
            if (atual && !visto) {
                Text(
                    "PRÓXIMO", color = W4.OnAction, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(W4.Pill).background(W4.Action).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            TmdbCore.duracaoTexto(tm?.duracao)?.let {
                Text(
                    it, color = W4.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(W4.Pill).background(W4.Glass).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (progresso != null && !visto) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progresso.coerceIn(0f, 1f)).height(3.dp).background(W4.Brand))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "$numero. ${tm?.nome?.ifBlank { null } ?: "Episódio $numero"}", color = W4.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            tm?.sinopse?.ifBlank { null } ?: " ", color = W4.TextMuted, fontSize = 12.sp, lineHeight = 17.sp,
            maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}
