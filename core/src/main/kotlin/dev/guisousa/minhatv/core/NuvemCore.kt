package dev.guisousa.minhatv.core

/** Regras da sincronização da conta iguais na TV, no celular e no Windows. */
object NuvemCore {
    enum class Acao { SUBIR, TIRAR, DEIXAR }

    /**
     * O que fazer com um título do "Continuar assistindo" deste aparelho.
     * [emAqui] quando andou aqui; [naNuvem] quando mudou na conta (null = não está lá); [antesNaNuvem] quando mudou na
     * conta na última vez que este aparelho olhou (null = nunca esteve); [primeira] = 1ª vez desta conta aqui;
     * [ultima] = última sincronização que deu certo.
     */
    fun continuar(emAqui: Long, naNuvem: Long?, antesNaNuvem: Long?, primeira: Boolean, ultima: Long, listaInteira: Boolean): Acao = when {
        // conta que acabou de entrar: não estar lá não quer dizer que foi tirado, então nunca apaga o que está no aparelho
        primeira -> if (naNuvem == null || emAqui > naNuvem + FOLGA) Acao.SUBIR else Acao.DEIXAR
        naNuvem != null -> if (emAqui > naNuvem + FOLGA) Acao.SUBIR else Acao.DEIXAR
        // já esteve lá e sumiu: foi tirado no site ou em outro aparelho, a não ser que tenha andado aqui depois
        antesNaNuvem != null -> if (emAqui > antesNaNuvem + FOLGA) Acao.SUBIR else if (listaInteira) Acao.TIRAR else Acao.DEIXAR
        else -> if (emAqui > ultima) Acao.SUBIR else Acao.DEIXAR
    }

    /** O que uma linha do "Continuar assistindo" da conta vira neste aparelho. */
    enum class Linha { VISTO, ONDE, COMECADO, NADA }

    /**
     * [posMs]/[durMs]/[pct] e [em] vêm da conta; [vistoLaEm] quando o título foi marcado como visto lá (null = não foi);
     * [emAqui] quando andou aqui (null = não começou aqui); [vistoAqui] = já visto neste aparelho.
     * Muitas fontes do site não dizem em que minuto o vídeo está: a linha fica com 0 min. Ela vale como começado
     * ([COMECADO]), senão o título aparecia no site e em nenhum outro lugar.
     */
    fun linha(posMs: Long, durMs: Long, pct: Double, em: Long, vistoLaEm: Long?, emAqui: Long?, vistoAqui: Boolean): Linha = when {
        emAqui != null && em <= emAqui + FOLGA -> Linha.NADA
        pct >= 95 || (vistoLaEm != null && vistoLaEm >= em - FOLGA) -> Linha.VISTO
        emAqui == null && pct >= 88 && vistoAqui -> Linha.NADA // terminou aqui; a conta ficou com os créditos
        posMs > MINIMO && durMs > 60_000 -> Linha.ONDE
        emAqui == null -> Linha.COMECADO // mesmo já visto antes: foi aberto de novo, e o site mostra
        else -> Linha.NADA
    }

    /** Posição guardada para [Linha.COMECADO]: conta como começado, mas é curta demais para o player oferecer "Continuar de". */
    const val SEM_MINUTO = 1L
    /** Antes disto o título abre do início. */
    const val MINIMO = 5_000L
    /** Quantos títulos o site mostra no "Continue Assistindo": os sem minuto mais antigos que isso não entram. */
    const val NO_SITE = 15

    private const val FOLGA = 2_000L
}
