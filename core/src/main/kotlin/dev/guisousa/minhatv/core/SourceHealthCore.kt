package dev.guisousa.minhatv.core

import java.net.URI

/** Armazenamento chave-valor (Long) fornecido por cada plataforma (SharedPreferences no Android, arquivo no Desktop). */
interface HealthStorage {
    fun getLong(key: String): Long
    fun putLongs(entries: Map<String, Long>)
    fun removeKeys(keys: Collection<String>)
    fun allEntries(): Map<String, Long>
}

/**
 * Memória compartilhada de saúde das fontes e servidores (TV, Mobile e Desktop).
 * - Corrige colisão de chave vazia quando a URL é malformada (host() devolve null).
 * - Suporta marcação persistente de `tsOnly` (quando .ts tocou após HLS falhar).
 * - Lembra a última fonte que tocou em cada título e canal ([orderFor]), para voltar sempre nela.
 */
class SourceHealthCore(private val clock: () -> Long = { System.currentTimeMillis() }) {
    companion object {
        const val HOST_FAIL_MS = 30 * 60_000L        // servidor que falhou fica no fim por 30 min
        const val URL_FAIL_MS = 6 * 60 * 60_000L     // link que falhou fica no fim por 6 h
        const val OK_MS = 7 * 24 * 60 * 60_000L      // link que tocou vai primeiro por 7 dias
        const val ULTIMA_MS = 180 * 24 * 60 * 60_000L // a última fonte de um título ou canal vale 180 dias
        private const val ULT = "ult:"

        /** A chave do título ou canal: "v2:c:12", "v2:f:34"; episódio vira a série dele ("v2:e:5:1:2" -> "v2:e:5"). */
        fun chaveDe(url: String): String? =
            if (url.startsWith("v2:c:") || url.startsWith("v2:f:") || url.startsWith("v2:e:")) url.split(':').take(3).joinToString(":") else null

        /** FNV-1a de 32 bits. O endereço tem a senha da lista: na conta só vai este resumo. A LG/Samsung usa a mesma conta. */
        fun resumo(s: String): String {
            var h = 0x811c9dc5.toInt()
            for (c in s) h = (h xor c.code) * 0x01000193
            return (h.toLong() and 0xffffffffL).toString(16)
        }
    }

    /** A última fonte de um título ou canal. [valor]: "resumo do link|resumo do servidor|versão
     * dela|versão que a pessoa escolheu", ou o nome do player da web. */
    data class Ultima(val chave: String, val valor: String, val em: Long)

    @Volatile private var storage: HealthStorage? = null
    private val ultimas = HashMap<String, Ultima>()
    private val donos = HashMap<String, Pair<String, String>>() // link -> (chave, valor) de quem pediu por último

    /** Avisado quando a última fonte muda aqui (para mandar à conta). */
    @Volatile var aoLembrar: ((Ultima) -> Unit)? = null

    fun attach(store: HealthStorage) {
        storage = store
        val now = clock()
        val (lembradas, resto) = store.allEntries().entries.partition { it.key.startsWith(ULT) }
        val stale = resto.filter { it.value < now - OK_MS }.map { it.key }.toMutableList()
        synchronized(ultimas) {
            ultimas.clear()
            for ((k, em) in lembradas.sortedBy { it.value }) {
                val u = Ultima(k.removePrefix(ULT).substringBefore('|'), k.substringAfter('|'), em)
                if (em < now - ULTIMA_MS) stale += k else ultimas.put(u.chave, u)?.let { stale += chaveGuardada(it) }
            }
        }
        if (stale.isNotEmpty()) store.removeKeys(stale)
    }

    private fun chaveGuardada(u: Ultima) = "$ULT${u.chave}|${u.valor}"

    // ---------- Última fonte de cada título e canal ----------

    fun ultima(chave: String): Ultima? = synchronized(ultimas) { ultimas[chave] }
    fun ultimas(): List<Ultima> = synchronized(ultimas) { ultimas.values.toList() }

    /** Guarda a última fonte. Devolve false se já havia uma mais nova. */
    fun lembrar(chave: String, valor: String, em: Long = clock(), avisar: Boolean = true): Boolean {
        val s = storage ?: return false
        if (chave.isBlank() || '|' in chave || valor.isBlank()) return false
        val nova = Ultima(chave, valor, em)
        val antes = synchronized(ultimas) {
            val a = ultimas[chave]
            if (a != null && a.em > em) return false
            ultimas[chave] = nova
            a
        }
        s.putLongs(mapOf(chaveGuardada(nova) to em))
        if (antes != null && antes.valor != valor) s.removeKeys(listOf(chaveGuardada(antes)))
        if (avisar) aoLembrar?.invoke(nova)
        return true
    }

    /** A pessoa escolheu Dublado ou Legendado: vale mais que a fonte em que tinha parado. */
    fun lembrarVersao(chave: String, versao: String) { lembrar(chave, "|||$versao") }

    /** Dublado ou Legendado escolhido para o título, aqui ou em outro aparelho da conta. */
    fun versaoEscolhida(chave: String?): String? = chave?.let { ultima(it) }?.valor?.split('|')?.getOrNull(3)?.ifEmpty { null }

    /** O armazenamento foi esvaziado: não sobra nada na memória. */
    fun esquecerTudo() {
        synchronized(ultimas) { ultimas.clear() }
        synchronized(donos) { donos.clear() }
    }

    /** Limpou o histórico: esquece os filmes e séries (os canais ficam). */
    fun esquecerTitulos() {
        val sai = synchronized(ultimas) { ultimas.values.filter { !it.chave.startsWith("v2:c:") }.onEach { ultimas.remove(it.chave) } }
        if (sai.isNotEmpty()) storage?.removeKeys(sai.map { chaveGuardada(it) })
    }

    /**
     * A última fonte que tocou neste título ou canal vai para a frente. O link muda com o tempo (e é outro a cada
     * episódio): sem o mesmo link vale o mesmo servidor, na versão que ia tocar. Se ela falhou há pouco, fica onde a
     * saúde das fontes mandou.
     */
    fun <T> orderFor(chave: String?, list: List<T>, url: (T) -> String, versao: (T) -> String?): List<T> {
        if (chave == null || storage == null || list.isEmpty()) return list
        val partes = list.map { Triple(resumo(url(it)), host(url(it))?.let(::resumo).orEmpty(), versao(it).orEmpty()) }
        synchronized(donos) {
            if (donos.size > 3_000) donos.clear()
            list.forEachIndexed { i, f -> partes[i].let { (l, h, v) -> donos[url(f)] = chave to "$l|$h|$v" } }
        }
        val (link, servidor, _, escolhida) = ultima(chave)?.valor?.split('|')?.takeIf { it.size == 4 } ?: return list
        val ordem = if (escolhida.isEmpty()) list.indices.toList() else list.indices.sortedBy { if (partes[it].third == escolhida) 0 else 1 }
        val ver = partes[ordem.first()].third
        val now = clock()
        fun boa(i: Int) = score(url(list[i]), now) < 3
        val i = ordem.firstOrNull { partes[it].first == link && boa(it) }
            ?: ordem.firstOrNull { servidor.isNotEmpty() && partes[it].second == servidor && partes[it].third == ver && boa(it) }
        return (listOfNotNull(i) + ordem.filter { it != i }).map { list[it] }
    }

    internal fun host(url: String): String? =
        runCatching { URI(url).host }.getOrNull()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun get(k: String): Long = storage?.getLong(k) ?: 0L

    fun markWorking(url: String) {
        val s = storage ?: return
        val now = clock()
        val h = host(url)
        val puts = LinkedHashMap<String, Long>(2)
        puts["ok:$url"] = now
        if (h != null) puts["hok:$h"] = now
        s.putLongs(puts)
        val dels = ArrayList<String>(2)
        dels.add("fail:$url")
        if (h != null) dels.add("hfail:$h")
        s.removeKeys(dels)
        synchronized(donos) { donos[url] }?.let { (chave, valor) -> lembrar(chave, "$valor|${versaoEscolhida(chave).orEmpty()}") }
    }

    fun markFailed(url: String) {
        val s = storage ?: return
        val now = clock()
        val h = host(url)
        val puts = LinkedHashMap<String, Long>(2)
        puts["fail:$url"] = now
        if (h != null) puts["hfail:$h"] = now
        s.putLongs(puts)
    }

    /** O .ts tocou depois do HLS falhar: da próxima vez vai direto no .ts. */
    fun markTsOnly(url: String) {
        storage?.putLongs(mapOf("ts:$url" to clock()))
    }

    fun tsOnly(url: String): Boolean = get("ts:$url") > 0L

    /** 0 = já tocou, 1 = servidor tocou há pouco, 2 = sem histórico, 3 = servidor falhou há pouco, 4 = link falhou há pouco. */
    fun score(url: String, now: Long = clock()): Int {
        val ok = get("ok:$url")
        val fail = get("fail:$url")
        if (fail > ok && now - fail < URL_FAIL_MS) return 4
        if (ok > 0 && now - ok < OK_MS) return 0
        val h = host(url) ?: return 2
        val hok = get("hok:$h")
        val hfail = get("hfail:$h")
        if (hfail > hok && now - hfail < HOST_FAIL_MS) return 3
        if (hok > 0 && now - hok < HOST_FAIL_MS) return 1
        return 2
    }

    /** Mesma lista, com as que tocaram antes e as que falharam no fim (ordem do servidor no empate). */
    fun <T> order(list: List<T>, url: (T) -> String): List<T> {
        if (list.size < 2 || storage == null) return list
        val now = clock()
        return list.withIndex().sortedWith(compareBy({ score(url(it.value), now) }, { it.index })).map { it.value }
    }
}

/**
 * Espera antes de reabrir um canal ao vivo que caiu:
 * - as 3 primeiras vezes, na hora: muitos servidores cortam o .ts a cada poucos segundos e reabrir na hora deixa
 *   isso quase invisível (esperar 1-5 s a cada corte fazia o "Reconectando" piscar o tempo todo);
 * - depois, 1 s, 2 s, 3 s... (máx. 5 s), para não ficar em laço com um servidor fora do ar;
 * - HTTP 401/403: 2,5 s (o painel IPTV de 1 tela liberando a conexão anterior).
 */
object LiveBackoff {
    fun delayMs(attempt: Int, httpCode: Int = 0): Long = when {
        httpCode == 401 || httpCode == 403 -> 2_500L
        attempt <= 3 -> 0L
        else -> ((attempt - 3) * 1_000L).coerceAtMost(5_000L)
    }
}
