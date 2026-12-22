package dev.guisousa.minhatv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

// Aba Eventos: jogos de futebol (placar público da ESPN) + onde assistir (guia e transmissões do catálogo).
// Aqui fica tudo que não é tela, para TV, celular e Windows mostrarem exatamente a mesma coisa.
// Sem java.time: os apps Android rodam a partir do 6.0 sem "desugaring".

/** Quem transmite oficialmente ("Premiere", "Globo"), com logo. */
@Serializable
class Emissora(val n: String = "", val i: String? = null)

/** Jogo da lista de transmissões do catálogo: [d] = "2026-11-24", [h] = "16:00", [c] casa, [f] fora, [l] liga. */
@Serializable
class Transmissao(
    val d: String = "", val h: String? = null, val c: String = "", val f: String = "", val l: String? = null,
    val t: List<Emissora> = emptyList(),
)

data class Time(val nome: String, val completo: String, val logo: String?)

enum class EstadoJogo { AO_VIVO, ANTES, DEPOIS }

data class Jogo(
    val id: String,
    val liga: String,
    val ligaLogo: String?,
    val ordemLiga: Int,
    val ini: Long,
    val estado: EstadoJogo,
    /** O que aparece no lugar da hora: "45'", "Intervalo", "Fim", "Adiado". Vazio antes do jogo. */
    val situacao: String,
    val casa: Time,
    val fora: Time,
    val golsCasa: String?,
    val golsFora: String?,
) {
    /** "2 - 1", ou "x" enquanto não começou (ou foi adiado). */
    val placar: String get() = if (golsCasa != null && golsFora != null) "$golsCasa - $golsFora" else "x"
}

enum class AbaEventos(val titulo: String, val vazio: String) {
    HOJE("Hoje", "Nenhum jogo importante hoje."),
    PROXIMOS("Próximos", "Nenhum jogo importante nos próximos dias."),
    ENCERRADOS("Encerrados", "Nenhum jogo encerrado nas últimas 48 h."),
}

class SecaoJogos(val titulo: String, val jogos: List<Jogo>)

/** Um canal (sem a qualidade no nome) e as opções dele, FHD primeiro. */
class CanalDoJogo(val nome: String, val logo: String?, val opcoes: List<Canal>)

class OndeAssistir(
    val oficiais: List<Emissora>,
    val canais: List<CanalDoJogo>,
    /** true = o guia não lista o jogo; os canais são só os da emissora oficial. */
    val relacionados: Boolean,
    /** Explicação quando não há canal para abrir. */
    val aviso: String?,
)

fun qualidadeCanal(c: Canal): String = RX_QUALIDADE.find(c.n)?.groupValues?.get(1) ?: ""

private val RX_QUALIDADE = Regex(" (4K|FHD|HD|SD)$")
private val ORDEM_QUALIDADE = mapOf("FHD" to 0, "HD" to 1, "SD" to 2, "4K" to 3)
private const val MINUTO = 60_000L
private const val HORA = 60 * MINUTO
private const val DIA = 24 * HORA

object Eventos {
    private class Liga(val id: String, val nome: String)

    private val LIGAS = listOf(
        Liga("bra.1", "Brasileirão"), Liga("conmebol.libertadores", "Libertadores"),
        Liga("conmebol.sudamericana", "Sul-Americana"), Liga("bra.copa_do_brazil", "Copa do Brasil"),
        Liga("uefa.champions", "Champions League"), Liga("eng.1", "Premier League"), Liga("esp.1", "La Liga"),
        Liga("ita.1", "Serie A (Itália)"), Liga("ger.1", "Bundesliga"), Liga("fra.1", "Ligue 1"),
        Liga("uefa.europa", "Europa League"), Liga("bra.2", "Brasileirão Série B"),
    )
    private const val URL = "https://site.api.espn.com/apis/site/v2/sports/soccer/"

    // ---------- busca ----------

    private val http: OkHttpClient by lazy {
        CatalogoBase.defaultHttp().newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    }

    private val _jogos = MutableStateFlow<Map<String, Jogo>>(emptyMap())
    /** Todos os jogos já baixados; a tela filtra com [secoes]. */
    val jogos: StateFlow<Map<String, Jogo>> = _jogos

    private val trava = Mutex()
    /** "liga|data" -> quando baixou (só conta o que deu certo: o que falhou é pedido de novo na próxima volta). */
    private val baixado = HashMap<String, Long>()

    /** Dias da ESPN viram à meia-noite de Nova York: jogo das 21h30 no Brasil é do mesmo dia lá e aqui. */
    private fun dia(ms: Long, formato: String = "yyyyMMdd") = SimpleDateFormat(formato, Locale.ROOT)
        .apply { timeZone = TimeZone.getTimeZone("America/New_York") }.format(ms)

    /**
     * Jogos de hoje. A volta completa é de 10 em 10 min; entre uma e outra só as ligas com jogo rolando (ou
     * começando em 15 min) são pedidas de novo, então dá para chamar isto a cada minuto sem gastar internet.
     * Devolve false se nada respondeu.
     */
    suspend fun atualizarHoje(agora: Long = System.currentTimeMillis()): Boolean = trava.withLock {
        val hoje = dia(agora)
        val quentes = _jogos.value.values.filter {
            it.estado == EstadoJogo.AO_VIVO || (it.estado == EstadoJogo.ANTES && it.ini in (agora - 3 * HORA)..(agora + 15 * MINUTO))
        }.map { it.ordemLiga to dia(it.ini) }.toSet()
        val pedidos = LIGAS.indices.filter { velho(it, hoje, 10 * MINUTO, agora) }.map { it to hoje }.toSet() + quentes
        baixar(pedidos, agora)
    }

    /** Próximos 6 dias e encerrados: um pedido por liga para o mês inteiro (dois na virada do mês), de meia em meia hora. */
    suspend fun atualizarSemana(agora: Long = System.currentTimeMillis()): Boolean = trava.withLock {
        val meses = setOf(dia(agora - 2 * DIA, "yyyyMM"), dia(agora + 6 * DIA, "yyyyMM"))
        val pedidos = LIGAS.indices.flatMap { l -> meses.filter { velho(l, it, 30 * MINUTO, agora) }.map { l to it } }.toSet()
        baixar(pedidos, agora)
    }

    private fun velho(liga: Int, data: String, validade: Long, agora: Long) =
        agora - (baixado["$liga|$data"] ?: 0L) >= validade

    private suspend fun baixar(pedidos: Set<Pair<Int, String>>, agora: Long): Boolean {
        if (pedidos.isEmpty()) return true
        val limite = Semaphore(4)
        val respostas = coroutineScope {
            pedidos.map { (liga, data) ->
                async(Dispatchers.IO) {
                    limite.withPermit {
                        try {
                            val r = Request.Builder().url("$URL${LIGAS[liga].id}/scoreboard?dates=$data").build()
                            val corpo = http.newCall(r).execute().use {
                                if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                                it.body?.string() ?: throw IOException("vazio")
                            }
                            Triple(liga, data, lerPlacar(corpo, liga))
                        } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val novos = HashMap(_jogos.value)
        // o mês primeiro e o dia por último: se vierem juntos, vale o placar do dia, que é o mais fresco
        respostas.sortedBy { it.second.length }.forEach { (liga, data, lista) ->
            baixado["$liga|$data"] = agora
            lista.forEach { novos[it.id] = it }
        }
        // app aberto por dias: jogo antigo não fica acumulando
        novos.values.removeAll { it.ini < agora - 4 * DIA }
        _jogos.value = novos
        return respostas.isNotEmpty()
    }

    @Serializable private class RPlacar(val leagues: List<RLiga> = emptyList(), val events: List<REvento> = emptyList())
    @Serializable private class RLiga(val logos: List<RLogo> = emptyList())
    @Serializable private class RLogo(val href: String? = null)
    @Serializable private class REvento(val id: String = "", val date: String = "", val status: RStatus? = null, val competitions: List<RComp> = emptyList())
    @Serializable private class RComp(val competitors: List<RLado> = emptyList(), val status: RStatus? = null)
    @Serializable private class RLado(val homeAway: String = "", val score: String? = null, val team: RTime? = null)
    @Serializable private class RTime(val displayName: String = "", val shortDisplayName: String? = null, val location: String? = null, val logo: String? = null)
    @Serializable private class RStatus(val displayClock: String? = null, val type: RTipo? = null)
    @Serializable private class RTipo(val name: String = "", val state: String = "", val completed: Boolean = false)

    internal fun lerPlacar(corpo: String, liga: Int): List<Jogo> {
        val r = CatalogoBase.json.decodeFromString(RPlacar.serializer(), corpo)
        val logo = logoLeve(r.leagues.firstOrNull()?.logos?.firstOrNull()?.href)
        return r.events.mapNotNull { e ->
            val comp = e.competitions.firstOrNull() ?: return@mapNotNull null
            val casa = comp.competitors.firstOrNull { it.homeAway == "home" } ?: return@mapNotNull null
            val fora = comp.competitors.firstOrNull { it.homeAway == "away" } ?: return@mapNotNull null
            val ini = instante(e.date) ?: return@mapNotNull null
            val st = e.status ?: comp.status
            val tipo = st?.type
            val estado = when (tipo?.state) { "in" -> EstadoJogo.AO_VIVO; "post" -> EstadoJogo.DEPOIS; else -> EstadoJogo.ANTES }
            val temPlacar = estado == EstadoJogo.AO_VIVO || (estado == EstadoJogo.DEPOIS && tipo?.completed == true)
            Jogo(
                id = e.id, liga = LIGAS[liga].nome, ligaLogo = logo, ordemLiga = liga, ini = ini, estado = estado,
                situacao = situacao(estado, tipo?.name.orEmpty(), tipo?.completed == true, st?.displayClock),
                casa = time(casa), fora = time(fora),
                golsCasa = casa.score.takeIf { temPlacar }, golsFora = fora.score.takeIf { temPlacar },
            )
        }
    }

    private fun time(l: RLado): Time {
        val t = l.team ?: RTime()
        val nome = t.shortDisplayName?.ifBlank { null } ?: t.displayName
        return Time(nome, listOfNotNull(t.displayName, t.location).distinct().joinToString(" "), logoLeve(t.logo))
    }

    private val RX_LOGO = Regex("^https?://[^/]*espncdn\\.com(/i/(?:team|league)logos/soccer/)500(/\\d+\\.png)$")

    /**
     * Troca o escudo de 500 px pela versão de fundo escuro (o azul-marinho do Tottenham some no preto) e já reduzida
     * pela própria ESPN: ~6 KB em vez de dezenas, o que pesa numa lista cheia de escudos na TV.
     */
    internal fun logoLeve(url: String?): String? = url?.replace(RX_LOGO) {
        "https://a.espncdn.com/combiner/i?img=${it.groupValues[1]}500-dark${it.groupValues[2]}&w=160&h=160"
    }

    private fun situacao(estado: EstadoJogo, nome: String, completo: Boolean, relogio: String?) = when (estado) {
        EstadoJogo.ANTES -> ""
        EstadoJogo.AO_VIVO -> when {
            "HALFTIME" in nome -> "Intervalo"
            "SHOOTOUT" in nome || "PENALT" in nome -> "Pênaltis"
            else -> relogio?.takeIf { it.isNotBlank() && it != "0'" } ?: "Ao vivo"
        }
        EstadoJogo.DEPOIS -> when {
            "POSTPONED" in nome -> "Adiado"
            "CANCEL" in nome -> "Cancelado"
            !completo -> "Suspenso"
            else -> "Fim"
        }
    }

    /** A ESPN manda "2026-12-21T20:00Z" (sem segundos); aceita também com segundos. */
    private fun instante(s: String): Long? = listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'").firstNotNullOfOrNull { f ->
        runCatching { SimpleDateFormat(f, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }.parse(s)?.time }.getOrNull()
    }

    // ---------- listas ----------

    private fun inicioDoDia(ms: Long, mais: Int = 0): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, mais)
    }.timeInMillis

    fun secoes(aba: AbaEventos, jogos: Collection<Jogo>, agora: Long = System.currentTimeMillis()): List<SecaoJogos> {
        val amanha = inicioDoDia(agora, 1)
        return when (aba) {
            AbaEventos.HOJE -> listOf(
                SecaoJogos("Ao vivo agora", jogos.filter { it.estado == EstadoJogo.AO_VIVO }.sortedWith(ORDEM)),
                SecaoJogos("Mais tarde", jogos.filter { it.estado == EstadoJogo.ANTES && it.ini < amanha && it.ini > agora - 3 * HORA }.sortedWith(ORDEM)),
            ).filter { it.jogos.isNotEmpty() }
            AbaEventos.PROXIMOS -> porDia(
                jogos.filter { it.estado == EstadoJogo.ANTES && it.ini >= amanha && it.ini < agora + 7 * DIA }.sortedWith(ORDEM), agora,
            )
            AbaEventos.ENCERRADOS -> porDia(
                jogos.filter { it.estado == EstadoJogo.DEPOIS && it.ini <= agora && agora - it.ini < 2 * DIA }
                    .sortedWith(compareByDescending<Jogo> { it.ini }.thenBy { it.ordemLiga }), agora,
            )
        }
    }

    private val ORDEM = compareBy<Jogo> { it.ini }.thenBy { it.ordemLiga }.thenBy { it.id }

    private fun porDia(jogos: List<Jogo>, agora: Long) =
        jogos.groupBy { nomeDoDia(it.ini, agora) }.map { (dia, lista) -> SecaoJogos(dia, lista) }

    private val DIAS = listOf("Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado")

    /** "Hoje", "Amanhã", "Ontem" ou "Quarta, 26/11". */
    fun nomeDoDia(ms: Long, agora: Long = System.currentTimeMillis()): String = when (inicioDoDia(ms)) {
        inicioDoDia(agora) -> "Hoje"
        inicioDoDia(agora, 1) -> "Amanhã"
        inicioDoDia(agora, -1) -> "Ontem"
        else -> Calendar.getInstance().apply { timeInMillis = ms }.let {
            String.format(Locale.ROOT, "%s, %02d/%02d", DIAS[it.get(Calendar.DAY_OF_WEEK) - 1], it.get(Calendar.DAY_OF_MONTH), it.get(Calendar.MONTH) + 1)
        }
    }

    fun hora(ms: Long): String = SimpleDateFormat("HH:mm", Locale.ROOT).format(ms)

    /** O que vai na coluna da hora: o relógio do jogo, "Fim" ou o horário. */
    fun quando(j: Jogo): String = if (j.estado == EstadoJogo.ANTES) hora(j.ini) else j.situacao

    /** Linha do painel: "AO VIVO · 45'", "Encerrado", "Hoje · 16:00". */
    fun legenda(j: Jogo, agora: Long = System.currentTimeMillis()): String = when (j.estado) {
        EstadoJogo.AO_VIVO -> if (j.situacao == "Ao vivo") "AO VIVO" else "AO VIVO · ${j.situacao}"
        EstadoJogo.DEPOIS -> (if (j.situacao == "Fim") "Encerrado" else j.situacao) + " · " + nomeDoDia(j.ini, agora)
        EstadoJogo.ANTES -> nomeDoDia(j.ini, agora) + " · " + hora(j.ini)
    }

    // ---------- onde assistir ----------

    private val RX_CAT = Regex("sportv|premiere|espn|combate|ufc|esporte|campeonato|ppv|nba|nfl|liga", RegexOption.IGNORE_CASE)
    private val RX_ABERTO = Regex("^(globo sp|globo rj|band sp|record sp|sbt sp|redetv!?|tv cultura)$", RegexOption.IGNORE_CASE)
    private val RX_REPRISE = Regex("^\\s*(vt|reprise)\\b", RegexOption.IGNORE_CASE)
    private val RX_VERSUS = Regex("\\s(?:x|vs\\.?|v)\\s", RegexOption.IGNORE_CASE)

    /** Canais que passam jogo: os das categorias de esporte e os abertos. */
    fun canaisDeEsporte(categorias: List<Cat>, canais: List<Canal>): List<Canal> {
        val cats = categorias.filter { it.ids == null && RX_CAT.containsMatchIn(it.nome) }.map { it.id }.toSet()
        return canais.filter { it.c in cats || RX_ABERTO.matches(it.b ?: it.n) }
    }

    private val ACENTOS = Regex("\\p{M}+")
    private fun palavras(s: String): List<String> =
        ACENTOS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** Palavras que muitos times têm: sozinhas não dizem qual time é. */
    private val FRACAS = setOf(
        "fc", "sc", "ec", "cf", "ac", "cr", "afc", "rb", "sv", "vfb", "vfl", "tsg", "fsv", "club", "clube", "de", "da", "do", "del", "la", "le", "los", "las",
        "real", "sport", "sporting", "futebol", "city", "united", "utd", "red", "bull", "sao", "santa", "saint", "new", "west", "and", "the", "town",
    )
    /** Nome em inglês/língua local na ESPN -> como o guia brasileiro escreve. */
    private val EM_PORTUGUES = mapOf(
        "sevilla" to "sevilha", "marseille" to "marselha", "cologne" to "colonia", "koln" to "colonia", "bologna" to "bolonha",
        "copenhagen" to "copenhague", "mallorca" to "maiorca", "strasbourg" to "estrasburgo", "genoa" to "genova", "wolves" to "wolverhampton",
    )

    /** Palavras que identificam cada lado, sem as que os dois têm ("Manchester" num City x United). */
    internal fun chaves(casa: Time, fora: Time): Pair<Set<String>, Set<String>> {
        fun todas(t: Time) = palavras(t.nome + " " + t.completo).filter { it.length >= 2 }.flatMap { listOfNotNull(it, EM_PORTUGUES[it]) }.toSet()
        val c = todas(casa); val f = todas(fora)
        fun fortes(meu: Set<String>, outro: Set<String>): Set<String> {
            val so = meu - outro
            return so.filter { it.length >= 3 && it !in FRACAS }.toSet().ifEmpty { so }
        }
        return fortes(c, f) to fortes(f, c)
    }

    private fun tem(texto: List<String>, chaves: Set<String>) = texto.any { p ->
        // começo igual vale a partir de 5 letras: "Inter" e "Internazionale"
        chaves.any { k -> p == k || (minOf(p.length, k.length) >= 5 && (p.startsWith(k) || k.startsWith(p))) }
    }

    private fun ehOJogo(ladoA: String, ladoB: String, k: Pair<Set<String>, Set<String>>): Boolean {
        val a = palavras(ladoA); val b = palavras(ladoB)
        return (tem(a, k.first) && tem(b, k.second)) || (tem(a, k.second) && tem(b, k.first))
    }

    /** O título do programa é este jogo? "Brasileirão: Santos x Grêmio" (em qualquer ordem). */
    internal fun tituloDoJogo(titulo: String, k: Pair<Set<String>, Set<String>>): Boolean {
        if (RX_REPRISE.containsMatchIn(titulo)) return false
        // cada time tem que estar de um lado do "x": "Real Madrid x Sevilla" não é "Real x Atlético de Madrid"
        val lados = RX_VERSUS.split(titulo, 2)
        if (lados.size == 2) return ehOJogo(lados[0], lados[1], k)
        val t = palavras(titulo)
        return tem(t, k.first) && tem(t, k.second)
    }

    private fun agrupar(canais: List<Canal>): List<CanalDoJogo> = canais.distinctBy { it.id }.groupBy { it.b ?: it.n }.map { (base, l) ->
        CanalDoJogo(base, l.firstNotNullOfOrNull { it.l }, l.sortedBy { ORDEM_QUALIDADE[qualidadeCanal(it)] ?: 0 })
    }

    fun oficiais(jogo: Jogo, transmissoes: List<Transmissao>): List<Emissora> {
        if (transmissoes.isEmpty()) return emptyList()
        val k = chaves(jogo.casa, jogo.fora)
        return transmissoes.firstOrNull { t ->
            val meioDia = runCatching { SimpleDateFormat("yyyy-MM-dd HH", Locale.ROOT).parse(t.d + " 12")?.time }.getOrNull()
            meioDia != null && kotlin.math.abs(meioDia - jogo.ini) <= 36 * HORA && ehOJogo(t.c, t.f, k)
        }?.t.orEmpty().filter { it.n.isNotBlank() }
    }

    private class Regra(emissora: String, canal: String) {
        val emissora = Regex(emissora); val canal = Regex(canal)
    }
    /** Emissora oficial -> canais da lista. Os textos chegam sem acento e em minúsculas. */
    private val REGRAS = listOf(
        Regra("prime\\s*video|amazon", "\\b(prime\\s*video|amazon\\s*prime)\\b"),
        Regra("premiere", "\\bpremiere\\b"), Regra("sportv", "\\bsportv\\b"), Regra("\\bespn\\b", "\\bespn\\b"),
        Regra("\\btnt\\b", "\\btnt(\\s*sports)?\\b"), Regra("\\bcaze", "\\bcaze"), Regra("paramount", "\\bparamount"),
        Regra("disney", "\\bdisney\\b"), Regra("hbo\\s*max|\\bmax\\b", "\\b(hbo\\s*max|max\\s*\\d+)\\b"),
        Regra("\\bglobo\\b", "\\bglobo\\s*(sp|rj)\\b"), Regra("\\brecord\\b", "\\brecord\\s*(sp|tv)\\b"),
        Regra("\\bsbt\\b", "\\bsbt\\b"), Regra("\\bband\\b", "\\bband\\b"),
    )

    private fun canaisDasEmissoras(oficiais: List<Emissora>, canais: List<Canal>): List<CanalDoJogo> {
        val regras = oficiais.mapNotNull { e -> val n = palavras(e.n).joinToString(" "); REGRAS.firstOrNull { it.emissora.containsMatchIn(n) } }.distinct()
        if (regras.isEmpty()) return emptyList()
        val nomes = canais.map { it to palavras(it.b ?: it.n).joinToString(" ") }
        return regras.flatMap { r -> agrupar(nomes.filter { r.canal.containsMatchIn(it.second) }.map { it.first }) }
            .distinctBy { it.nome }.take(6).map { CanalDoJogo(it.nome, it.logo, it.opcoes.take(2)) }
    }

    /**
     * Onde passa o jogo: primeiro os canais em que o guia traz o jogo naquele horário; se nenhum traz, os canais
     * da emissora oficial. [programas] devolve o guia de um canal.
     */
    fun onde(
        jogo: Jogo, esporte: List<Canal>, todos: List<Canal>, transmissoes: List<Transmissao>,
        programas: (Canal) -> List<GuiaPrograma>, agora: Long = System.currentTimeMillis(),
    ): OndeAssistir {
        val k = chaves(jogo.casa, jogo.fora)
        val oficiais = oficiais(jogo, transmissoes)
        // jogo que já acabou não tem o que abrir: o canal já está passando outra coisa
        val acabou = jogo.estado == EstadoJogo.DEPOIS
        val noGuia = if (acabou) emptyList() else agrupar(esporte.filter { c ->
            programas(c).any { it.start <= jogo.ini + 40 * MINUTO && it.end >= jogo.ini - 10 * MINUTO && tituloDoJogo(it.title, k) }
        })
        if (noGuia.isNotEmpty()) return OndeAssistir(oficiais, noGuia, false, null)
        val relacionados = if (acabou) emptyList() else canaisDasEmissoras(oficiais, todos)
        val aviso = when {
            relacionados.isNotEmpty() -> null
            acabou -> if (jogo.situacao == "Fim") "Jogo encerrado." else "Jogo ${jogo.situacao.lowercase()}."
            oficiais.isNotEmpty() -> "Nenhum canal da sua lista corresponde a essa transmissão."
            jogo.ini - agora > 20 * HORA -> "Os canais aparecem aqui perto do jogo, quando o guia trouxer a programação do dia."
            else -> "Não achei este jogo no guia dos canais. Procure em Ao vivo."
        }
        return OndeAssistir(oficiais, relacionados, true, aviso)
    }
}
