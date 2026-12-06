package dev.guisousa.badwolf.mobile.v2

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.guisousa.badwolf.mobile.data.ContentType
import dev.guisousa.badwolf.mobile.data.Entry
import dev.guisousa.badwolf.mobile.data.Repository
import dev.guisousa.badwolf.mobile.data.Show
import dev.guisousa.badwolf.mobile.player.PlaybackQueue
import dev.guisousa.badwolf.mobile.ui.Nav
import dev.guisousa.minhatv.core.TmdbCore
import dev.guisousa.minhatv.core.TmdbCore.Companion.img
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Tela de Busca do app Beta no visual do W4LLE (SearchScreen de Views.jsx + FilterSheet.jsx no celular):
 * campo de busca em pílula no topo, buscas recentes removíveis uma a uma, modo explorar (Em Alta e gêneros),
 * gaveta de filtros (tipo, ordenação, nota mínima e ano), fileiras de Canais ao vivo e Pessoas e grade em 2 colunas.
 */

private class GeneroExplorar(val nome: String, val filme: Int, val serie: Int)

// mesmos 6 gêneros combinados do SearchScreen do site
private val GENEROS_EXPLORAR = listOf(
    GeneroExplorar("Ação/Aventura", 28, 10759),
    GeneroExplorar("Comédia", 35, 35),
    GeneroExplorar("Ficção/Fantasia", 878, 10765),
    GeneroExplorar("Terror/Suspense", 27, 9648),
    GeneroExplorar("Drama", 18, 18),
    GeneroExplorar("Animação", 16, 16),
)

private enum class TipoFiltro(val rotulo: String) {
    TUDO("Tudo"), FILMES("Filmes"), SERIES("Séries"), CANAIS("Canais"),
}

private enum class OrdemFiltro(val rotulo: String) {
    RELEVANCIA("Relevância"), NOTA("Melhor nota"), RECENTE("Mais recente"), TITULO("A-Z"),
}

private val NOTAS_FILTRO = listOf(0 to "Todas", 6 to "6+", 7 to "7+", 8 to "8+", 9 to "9+")

/** Item da grade: título vindo do TMDB ou direto do catálogo (quando não está na resposta do TMDB). */
private sealed class Resultado {
    abstract val chave: String
    abstract val titulo: String
    abstract val ano: String?
    abstract val data: String?
    abstract val nota: Double
    abstract val serie: Boolean
    abstract val temImagem: Boolean

    class Tmdb(val item: TmdbCore.Item) : Resultado() {
        override val chave = "t:${item.tipo}:${item.id}"
        override val titulo = item.titulo
        override val ano = item.ano
        override val data = item.data
        override val nota = item.nota
        override val serie = item.serie
        override val temImagem = item.poster != null
    }

    class Catalogo(
        override val chave: String,
        override val titulo: String,
        val imagem: String?,
        override val ano: String?,
        override val serie: Boolean,
        val alvo: Any,
    ) : Resultado() {
        override val data = ano?.let { "$it-01-01" }
        override val nota = 0.0
        override val temImagem = true
    }
}

private class EstadoBusca(
    val carregando: Boolean = true,
    val falhou: Boolean = false,
    val titulos: List<Resultado> = emptyList(),
    val pessoas: List<TmdbCore.Pessoa> = emptyList(),
    val canais: List<Entry> = emptyList(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuscaV2(nav: Nav) {
    val context = LocalContext.current
    val lib by Repository.library.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val abrir = rememberAbrirTitulo(nav)
    val tmdb = Repository.tmdb

    var query by rememberSaveable { mutableStateOf("") }
    var focado by remember { mutableStateOf(false) }
    var recentesVersao by remember { mutableIntStateOf(0) }
    val recentes = remember(recentesVersao) { Repository.recentSearches() }
    var generoIdx by rememberSaveable { mutableIntStateOf(-1) } // -1 = Em Alta
    var tipoFiltro by rememberSaveable { mutableStateOf(TipoFiltro.TUDO) }
    var ordemFiltro by rememberSaveable { mutableStateOf(OrdemFiltro.RELEVANCIA) }
    var notaMinima by rememberSaveable { mutableIntStateOf(0) }
    var anoFiltro by rememberSaveable { mutableStateOf<String?>(null) }
    var gavetaFiltros by remember { mutableStateOf(false) }
    var pessoaAberta by remember { mutableStateOf<TmdbCore.Pessoa?>(null) }
    var recarga by remember { mutableIntStateOf(0) }
    val lista = rememberLazyListState()

    val termo = query.trim()
    val buscando = termo.length >= 2
    val generoAtual = GENEROS_EXPLORAR.getOrNull(generoIdx)

    // ao limpar a busca, volta ao topo para "Buscas recentes" não ficar escondido acima do item de chips
    LaunchedEffect(query.isBlank(), recentes.size) {
        if (query.isBlank()) lista.scrollToItem(0)
    }

    val salvar = { t: String ->
        val limpo = t.trim()
        if (limpo.length >= 2) {
            Repository.addRecentSearch(limpo)
            recentesVersao++
        }
    }

    // fecha a gaveta ou a filmografia no botão voltar antes de sair da busca
    BackHandler(enabled = gavetaFiltros || pessoaAberta != null) {
        if (gavetaFiltros) gavetaFiltros = false else pessoaAberta = null
    }

    val estado by produceState(EstadoBusca(carregando = true), termo, generoIdx, lib.version, recarga) {
        value = EstadoBusca(carregando = true)
        if (buscando) {
            delay(350)
            try {
                val (cat, tm) = coroutineScope {
                    val catDef = async { Repository.search(termo) }
                    val tmDef = async(Dispatchers.IO) {
                        if (tmdb.temChave) runCatching { tmdb.buscar(termo) }.getOrNull() else null
                    }
                    catDef.await() to tmDef.await()
                }
                val canais = cat.first.filter { it.type == ContentType.LIVE }.take(30)
                val doTmdb = tm?.itens.orEmpty().filter { it.poster != null }.map { Resultado.Tmdb(it) }
                val vistosTmdb = doTmdb.mapTo(HashSet()) { "${it.serie}:${it.item.id}" }
                // acrescenta filmes e séries do catálogo que não vieram no TMDB para ninguém ficar sem achar o título
                val filmesCat = cat.first.filter { it.type != ContentType.LIVE }.mapNotNull { e ->
                    val tid = Repository.tmdbDe(e)
                    if (tid != null && "false:$tid" in vistosTmdb) null
                    else Resultado.Catalogo("cf:${e.url}", e.name, e.logo, e.year?.toString(), serie = false, alvo = e)
                }
                val seriesCat = cat.second.mapNotNull { s ->
                    val tid = Repository.tmdbDe(s)
                    if (tid != null && "true:$tid" in vistosTmdb) null
                    else Resultado.Catalogo("cs:${s.key}", s.name, s.logo, null, serie = true, alvo = s)
                }
                val todos = doTmdb + filmesCat + seriesCat
                value = EstadoBusca(
                    carregando = false,
                    falhou = tm == null && todos.isEmpty() && canais.isEmpty() && tmdb.temChave,
                    titulos = todos,
                    pessoas = tm?.pessoas.orEmpty(),
                    canais = canais,
                )
            } catch (_: Exception) {
                value = EstadoBusca(carregando = false, falhou = true)
            }
        } else if (!tmdb.temChave) {
            value = EstadoBusca(carregando = false)
        } else if (generoAtual != null) {
            val lista = withContext(Dispatchers.IO) {
                runCatching {
                    coroutineScope {
                        val f = async { tmdb.lista("/discover/movie?with_genres=${generoAtual.filme}&sort_by=popularity.desc", tipoPadrao = "movie") }
                        val s = async { tmdb.lista("/discover/tv?with_genres=${generoAtual.serie}&without_genres=10763,10767&sort_by=popularity.desc", tipoPadrao = "tv") }
                        (f.await() + s.await()).filter { it.poster != null }.sortedByDescending { it.popularidade }
                    }
                }.getOrNull()
            }
            value = if (lista == null) EstadoBusca(carregando = false, falhou = true)
            else EstadoBusca(carregando = false, titulos = lista.map { Resultado.Tmdb(it) })
        } else {
            val lista = withContext(Dispatchers.IO) {
                runCatching { tmdb.lista("/trending/all/week") }.getOrNull()
            }
            value = if (lista == null) EstadoBusca(carregando = false, falhou = true)
            else EstadoBusca(carregando = false, titulos = lista.filter { it.poster != null }.map { Resultado.Tmdb(it) })
        }
    }

    // se o filtro estava em "Canais" mas a nova busca não tem canais, volta para "Tudo"
    val tipoEfetivo = if (tipoFiltro == TipoFiltro.CANAIS && (!buscando || estado.canais.isEmpty())) TipoFiltro.TUDO else tipoFiltro
    val anosDisponiveis = remember(estado.titulos) {
        estado.titulos.mapNotNull { it.ano }.distinct().sortedDescending()
    }
    val titulosFiltrados = remember(estado.titulos, tipoEfetivo, anoFiltro, notaMinima, ordemFiltro) {
        if (tipoEfetivo == TipoFiltro.CANAIS) emptyList()
        else aplicarFiltros(estado.titulos, tipoEfetivo, anoFiltro, notaMinima, ordemFiltro)
    }
    val mostrarCanais = buscando && estado.canais.isNotEmpty() && (tipoEfetivo == TipoFiltro.TUDO || tipoEfetivo == TipoFiltro.CANAIS)
    val qtdFiltros = listOf(
        tipoEfetivo != TipoFiltro.TUDO,
        anoFiltro != null,
        notaMinima > 0,
        ordemFiltro != OrdemFiltro.RELEVANCIA,
    ).count { it }
    val totalMostrado = titulosFiltrados.size + if (mostrarCanais) estado.canais.size else 0

    val limparFiltros = {
        tipoFiltro = TipoFiltro.TUDO
        ordemFiltro = OrdemFiltro.RELEVANCIA
        notaMinima = 0
        anoFiltro = null
    }

    val abrirResultado: (Resultado) -> Unit = { r ->
        if (buscando) salvar(termo)
        keyboard?.hide()
        when (r) {
            is Resultado.Tmdb -> abrir(r.item)
            is Resultado.Catalogo -> nav.open(r.alvo)
        }
    }

    Box(Modifier.fillMaxSize().background(W4.Bg)) {
        Column(Modifier.fillMaxSize()) {
            // topo fixo: botão voltar em vidro + campo de busca em pílula (como o .field rounded-full do site)
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(W4.Glass)
                        .border(1.dp, W4.BorderStrong, CircleShape)
                        .clickable { keyboard?.hide(); nav.back() },
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.ArrowLeft, W4.Text, size = 20.dp, descricao = "Voltar") }

                Row(
                    Modifier.weight(1f).height(48.dp).clip(W4.Pill)
                        .background(Color.White.copy(alpha = if (focado) 0.10f else 0.06f))
                        .border(1.dp, if (focado) W4.BorderStrong else W4.Border, W4.Pill)
                        .padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LucideIcon(Lucide.Search, W4.TextSecondary, size = 20.dp)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "Buscar filmes, séries, canais...",
                                color = W4.TextMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = W4.Text, fontSize = 15.sp, fontFamily = W4.Inter),
                            cursorBrush = SolidColor(W4.Action),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { salvar(query); keyboard?.hide() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focado = it.isFocused },
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                .clickable { query = ""; runCatching { focus.requestFocus() } },
                            contentAlignment = Alignment.Center,
                        ) { LucideIcon(Lucide.X, W4.TextSecondary, size = 16.dp, descricao = "Limpar busca") }
                    }
                }
            }

            LazyColumn(
                state = lista,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                // Buscas recentes: só quando o campo está vazio e há histórico
                if (query.isBlank() && recentes.isNotEmpty()) {
                    item("recentes") {
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 18.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "BUSCAS RECENTES", color = W4.TextMuted, fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp, modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "Limpar", color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(W4.Pill).clickable {
                                        Repository.clearRecentSearches()
                                        recentesVersao++
                                    }.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                recentes.forEach { s ->
                                    ChipRecente(
                                        texto = s,
                                        onClick = { query = s; salvar(s); keyboard?.hide() },
                                        onRemover = { Repository.removeRecentSearch(s); recentesVersao++ },
                                    )
                                }
                            }
                        }
                    }
                }

                // Fileira de chips: Filtros sempre primeiro; no modo explorar, Em Alta + gêneros combinados
                item("chips") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
                    ) {
                        item("filtros") {
                            ChipFiltro(qtdFiltros) { keyboard?.hide(); gavetaFiltros = true }
                        }
                        if (!buscando) {
                            item("alta") {
                                ChipBusca("Em Alta", generoIdx == -1) { generoIdx = -1 }
                            }
                            itemsIndexed(GENEROS_EXPLORAR, key = { _, g -> g.nome }) { i, g ->
                                ChipBusca(g.nome, generoIdx == i) { generoIdx = i }
                            }
                        }
                    }
                }

                // Canais ao vivo encontrados no catálogo
                if (!estado.carregando && mostrarCanais) {
                    item("canais") {
                        Column(Modifier.padding(bottom = 24.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Canais ao vivo", color = W4.Text, fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("${estado.canais.size}", color = W4.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                itemsIndexed(estado.canais, key = { i, e -> "c:${e.url}:$i" }) { i, e ->
                                    CartaoCanalBusca(e) {
                                        salvar(termo)
                                        keyboard?.hide()
                                        PlaybackQueue.start(context, estado.canais, i)
                                    }
                                }
                            }
                        }
                    }
                }

                // Pessoas (atores/diretores) retornadas pelo TMDB na busca
                if (buscando && !estado.carregando && !estado.falhou && estado.pessoas.isNotEmpty() && tipoEfetivo != TipoFiltro.CANAIS) {
                    item("pessoas") {
                        Column(Modifier.padding(bottom = 24.dp)) {
                            Text(
                                "Pessoas", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.4).sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(estado.pessoas, key = { it.id }) { p ->
                                    CartaoPessoaBusca(p) {
                                        salvar(termo)
                                        keyboard?.hide()
                                        pessoaAberta = p
                                    }
                                }
                            }
                        }
                    }
                }

                // Título da grade principal (esconde só se o filtro estiver exclusivamente em Canais)
                if (tipoEfetivo != TipoFiltro.CANAIS) {
                    item("titulo") {
                        val titulo = when {
                            buscando -> "Resultados para \"$termo\""
                            generoAtual != null -> "Explorando: ${generoAtual.nome}"
                            else -> "Em Alta Nesta Semana"
                        }
                        Text(
                            titulo, color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        )
                    }

                    when {
                        estado.carregando -> {
                            // 6 linhas x 2 colunas = 12 esqueletos, igual ao SearchScreen do site no celular
                            items(6, key = { "sk$it" }) {
                                LinhaDoisColunas {
                                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface))
                                }
                            }
                        }
                        estado.falhou -> item("erro") {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("Não foi possível buscar agora.", color = W4.TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(16.dp))
                                BotaoVidro("Tentar de novo", null) { recarga++ }
                            }
                        }
                        !buscando && !tmdb.temChave -> item("sem_chave") {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("O que você quer assistir?", color = W4.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Text("Digite pelo menos 2 letras do filme, série ou canal.", color = W4.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                            }
                        }
                        titulosFiltrados.isNotEmpty() -> {
                            val linhas = titulosFiltrados.chunked(2)
                            items(linhas.size, key = { i -> "g:${linhas[i].first().chave}:$i" }) { i ->
                                LinhaDoisColunas { col ->
                                    linhas[i].getOrNull(col)?.let { r -> CartaoResultado(r) { abrirResultado(r) } }
                                }
                            }
                        }
                        !mostrarCanais -> item("vazio") {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 56.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    if (estado.titulos.isNotEmpty()) "Nenhum resultado com os filtros selecionados."
                                    else "Nenhum resultado encontrado para a sua busca.",
                                    color = W4.TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center,
                                )
                                if (estado.titulos.isNotEmpty() && qtdFiltros > 0) {
                                    Spacer(Modifier.height(16.dp))
                                    BotaoVidro("Limpar filtros", null) { limparFiltros() }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Gaveta de filtros (FilterSheet.jsx do site)
        GavetaFiltros(
            aberta = gavetaFiltros,
            temCanais = buscando && estado.canais.isNotEmpty(),
            anos = anosDisponiveis,
            tipo = tipoEfetivo,
            ordem = ordemFiltro,
            notaMinima = notaMinima,
            ano = anoFiltro,
            total = totalMostrado,
            onTipo = { tipoFiltro = it },
            onOrdem = { ordemFiltro = it },
            onNota = { notaMinima = it },
            onAno = { anoFiltro = it },
            onLimpar = limparFiltros,
            onFechar = { gavetaFiltros = false },
        )

        // Filmografia da pessoa tocada na fileira "Pessoas"
        GavetaPessoa(
            pessoa = pessoaAberta,
            onFechar = { pessoaAberta = null },
            onAbrir = { item ->
                pessoaAberta = null
                abrir(item)
            },
        )
    }

    LaunchedEffect(Unit) {
        if (query.isEmpty()) runCatching { focus.requestFocus() }
    }
}

// =====================================================================================================================
// Filtros e ordenação (espelha applyFilterSort de FilterSortBar.jsx)
// =====================================================================================================================

private fun aplicarFiltros(
    lista: List<Resultado>,
    tipo: TipoFiltro,
    ano: String?,
    notaMinima: Int,
    ordem: OrdemFiltro,
): List<Resultado> {
    var out = lista
    if (tipo == TipoFiltro.FILMES) out = out.filter { !it.serie }
    else if (tipo == TipoFiltro.SERIES) out = out.filter { it.serie }
    if (ano != null) out = out.filter { it.ano == ano }
    if (notaMinima > 0) out = out.filter { it.nota >= notaMinima }
    return when (ordem) {
        OrdemFiltro.RELEVANCIA -> out
        OrdemFiltro.NOTA -> out.sortedByDescending { it.nota }
        OrdemFiltro.RECENTE -> out.sortedByDescending { it.data.orEmpty() }
        OrdemFiltro.TITULO -> out.sortedBy { it.titulo.lowercase() }
    }
}

// =====================================================================================================================
// Componentes da tela (chips, cartões e grade em 2 colunas)
// =====================================================================================================================

@Composable
private fun LinhaDoisColunas(celula: @Composable (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(2) { col -> Box(Modifier.weight(1f)) { celula(col) } }
    }
}

@Composable
private fun CartaoResultado(r: Resultado, onClick: () -> Unit) {
    when (r) {
        is Resultado.Tmdb -> Poster(r.item, largura = null, onClick = onClick)
        is Resultado.Catalogo -> Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.06f), W4.RadiusMd).clickable(onClick = onClick),
        ) {
            if (!r.imagem.isNullOrBlank()) {
                AsyncImage(r.imagem, r.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                // sem pôster: cartão limpo com ícone e nome, como o fallback do MediaCard no site
                Column(
                    Modifier.fillMaxSize().background(W4.SurfaceRaised).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    LucideIcon(Lucide.Film, W4.TextMuted, size = 24.dp, traco = 1.6f)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        r.titulo, color = W4.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChipBusca(texto: String, ativo: Boolean, onClick: () -> Unit) {
    val cor = if (ativo) W4.OnAction else W4.TextSecondary
    Box(
        Modifier.clip(W4.Pill)
            .background(if (ativo) W4.Action else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ChipFiltro(qtd: Int, onClick: () -> Unit) {
    val ativo = qtd > 0
    val cor = if (ativo) W4.OnAction else W4.TextSecondary
    Row(
        Modifier.clip(W4.Pill)
            .background(if (ativo) W4.Action else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (ativo) W4.Action else W4.Border, W4.Pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LucideIcon(Lucide.SlidersHorizontal, cor, size = 14.dp)
        Text("Filtros", color = cor, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (ativo) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(W4.OnAction), contentAlignment = Alignment.Center) {
                Text(qtd.toString(), color = W4.Action, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChipRecente(texto: String, onClick: () -> Unit, onRemover: () -> Unit) {
    Row(
        Modifier.clip(W4.Pill).background(Color.White.copy(alpha = 0.06f)).border(1.dp, W4.Border, W4.Pill)
            .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clickable(onClick = onClick).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(Lucide.History, W4.TextMuted, size = 13.dp)
            Spacer(Modifier.width(6.dp))
            Text(texto, color = W4.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier.size(24.dp).clip(CircleShape).clickable(onClick = onRemover),
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.X, W4.TextMuted, size = 12.dp, descricao = "Remover $texto") }
    }
}

@Composable
private fun CartaoCanalBusca(e: Entry, onClick: () -> Unit) {
    Column(
        Modifier.width(148.dp).clip(W4.RadiusMd).background(W4.Surface)
            .border(1.dp, W4.Border, W4.RadiusMd).clickable(onClick = onClick).padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(56.dp).clip(W4.RadiusSm).background(W4.SurfaceRaised),
            contentAlignment = Alignment.Center,
        ) {
            if (!e.logo.isNullOrBlank()) {
                AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
            } else {
                LucideIcon(Lucide.Radio, W4.TextMuted, size = 22.dp)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(7.dp).clip(CircleShape).background(W4.Live))
        }
        Spacer(Modifier.height(8.dp))
        Text(e.name, color = W4.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (e.group.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(e.group, color = W4.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CartaoPessoaBusca(p: TmdbCore.Pessoa, onClick: () -> Unit) {
    Column(Modifier.width(84.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(W4.SurfaceRaised)
                .border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (p.foto != null) {
                AsyncImage(img(p.foto, "w185"), p.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                LucideIcon(Lucide.User, W4.TextMuted, size = 26.dp, traco = 1.6f)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            p.nome, color = W4.Text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        if (p.papel.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                p.papel, color = W4.TextMuted, fontSize = 11.5.sp, lineHeight = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

// =====================================================================================================================
// Gaveta de filtros (FilterSheet.jsx)
// =====================================================================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GavetaFiltros(
    aberta: Boolean,
    temCanais: Boolean,
    anos: List<String>,
    tipo: TipoFiltro,
    ordem: OrdemFiltro,
    notaMinima: Int,
    ano: String?,
    total: Int,
    onTipo: (TipoFiltro) -> Unit,
    onOrdem: (OrdemFiltro) -> Unit,
    onNota: (Int) -> Unit,
    onAno: (String?) -> Unit,
    onLimpar: () -> Unit,
    onFechar: () -> Unit,
) {
    val formaTopo = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(aberta, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFechar),
            )
        }
        AnimatedVisibility(
            aberta,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 580.dp).clip(formaTopo).background(W4.Surface)
                    .border(1.dp, W4.Border, formaTopo)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(40.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.25f)))
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Filtros", color = W4.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, W4.Border, CircleShape).clickable(onClick = onFechar),
                        contentAlignment = Alignment.Center,
                    ) { LucideIcon(Lucide.X, W4.Text, size = 18.dp, descricao = "Fechar filtros") }
                }

                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    GrupoChips("TIPO") {
                        val tipos = if (temCanais) TipoFiltro.entries else TipoFiltro.entries.filter { it != TipoFiltro.CANAIS }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            tipos.forEach { t -> ChipBusca(t.rotulo, t == tipo) { onTipo(t) } }
                        }
                    }
                    GrupoChips("ORDENAR POR") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OrdemFiltro.entries.forEach { o -> ChipBusca(o.rotulo, o == ordem) { onOrdem(o) } }
                        }
                    }
                    GrupoChips("NOTA MÍNIMA") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NOTAS_FILTRO.forEach { (v, r) -> ChipBusca(r, v == notaMinima) { onNota(v) } }
                        }
                    }
                    if (anos.isNotEmpty()) {
                        GrupoChips("ANO") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item("todos") { ChipBusca("Todos", ano == null) { onAno(null) } }
                                items(anos, key = { it }) { a -> ChipBusca(a, ano == a) { onAno(a) } }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotaoVidro("Limpar", null, Modifier.height(48.dp)) { onLimpar() }
                    BotaoPrimario(
                        if (total == 0) "Nenhum resultado" else "Mostrar $total resultado${if (total > 1) "s" else ""}",
                        null,
                        Modifier.weight(1f),
                    ) { onFechar() }
                }
            }
        }
    }
}

@Composable
private fun GrupoChips(titulo: String, conteudo: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 22.dp)) {
        Text(
            titulo, color = W4.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.3.sp, modifier = Modifier.padding(bottom = 10.dp),
        )
        conteudo()
    }
}

// =====================================================================================================================
// Gaveta de filmografia ao tocar numa pessoa na busca
// =====================================================================================================================

@Composable
private fun GavetaPessoa(
    pessoa: TmdbCore.Pessoa?,
    onFechar: () -> Unit,
    onAbrir: (TmdbCore.Item) -> Unit,
) {
    val formaTopo = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val obras by produceState<List<TmdbCore.Item>?>(null, pessoa?.id) {
        val p = pessoa ?: run { value = null; return@produceState }
        value = null
        value = withContext(Dispatchers.IO) { runCatching { Repository.tmdb.trabalhosDaPessoa(p.id) }.getOrDefault(emptyList()) }
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(pessoa != null, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFechar),
            )
        }
        AnimatedVisibility(
            pessoa != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            pessoa?.let { p ->
                Column(
                    Modifier.fillMaxWidth().fillMaxHeight(0.78f).clip(formaTopo).background(W4.Surface)
                        .border(1.dp, W4.Border, formaTopo)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(40.dp).height(4.dp).clip(W4.Pill).background(Color.White.copy(alpha = 0.25f)))
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(W4.SurfaceRaised),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (p.foto != null) AsyncImage(img(p.foto, "w185"), p.nome, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else LucideIcon(Lucide.User, W4.TextMuted, size = 22.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.nome, color = W4.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Filmografia", color = W4.TextMuted, fontSize = 12.sp)
                        }
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, W4.Border, CircleShape).clickable(onClick = onFechar),
                            contentAlignment = Alignment.Center,
                        ) { LucideIcon(Lucide.X, W4.Text, size = 18.dp, descricao = "Fechar") }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(W4.Border))
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp)) {
                        val l = obras
                        when {
                            l == null -> items(3) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    repeat(3) { Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(W4.RadiusMd).background(W4.SurfaceRaised)) }
                                }
                            }
                            l.isEmpty() -> item {
                                Text(
                                    "Nenhum título encontrado.", color = W4.TextMuted, fontSize = 14.sp, textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                )
                            }
                            else -> {
                                val linhas = l.chunked(3)
                                items(linhas.size, key = { i -> "p:${linhas[i].first().id}:$i" }) { i ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        repeat(3) { col ->
                                            Box(Modifier.weight(1f)) {
                                                linhas[i].getOrNull(col)?.let { item -> Poster(item, largura = null) { onAbrir(item) } }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
