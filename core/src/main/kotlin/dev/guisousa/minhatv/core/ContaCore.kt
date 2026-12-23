package dev.guisousa.minhatv.core

/** Regras da conta iguais na TV, no celular e no Windows. */
object ContaCore {
    private val FIM = Regex(
        """refresh[_ ]token|invalid_grant|session[_ ](expired|not[_ ]found)|session .*does not exist|user[_ ](banned|not[_ ]found)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A renovação falhou porque a sessão acabou de verdade (senha trocada, sessão encerrada, conta apagada)?
     * Só o número do erro não basta: um 400/401 também vem de chave recusada ou de um Wi-Fi com página de login no meio,
     * e aí a pessoa era deslogada à toa. Nesses casos a sessão fica guardada e o app tenta de novo depois.
     */
    fun sessaoAcabou(codigo: Int, corpo: String): Boolean =
        (codigo == 400 || codigo == 401 || codigo == 403) && corpo.trimStart().startsWith("{") && FIM.containsMatchIn(corpo)

    /** Aviso de que a conta saiu sem a pessoa pedir. [nome] pode vir vazio. */
    fun tituloSaiu(nome: String): String = if (nome.isBlank()) "Sua conta saiu" else "A conta $nome saiu"

    const val TEXTO_SAIU = "O acesso terminou no servidor. Isso acontece, por exemplo, quando a senha é trocada. " +
        "O que está guardado aqui continua, só parou de sincronizar com os outros aparelhos."
}
