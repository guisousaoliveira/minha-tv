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

    private const val FOLGA = 2_000L
}
