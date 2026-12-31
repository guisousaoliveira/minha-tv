package dev.guisousa.minhatv.core

/**
 * Players de outros sites, os mesmos do W4LLE TV (`src/lib/servers.js` de lá): cada um é uma página pronta, aberta pelo
 * código do TMDB. O app do celular abre essas páginas numa tela própria, para o filme não dividir o aparelho com as
 * outras abas do navegador nem perder a vez para a janela de um anúncio.
 *
 * Começa com poucas, de propósito: só as que já existiam no app antigo (o site empacotado). As outras entram depois que
 * essas forem aprovadas.
 */
object FontesWeb {
    enum class Audio(val nome: String) { DUBLADO("Dublado"), LEGENDADO("Legendado") }

    class Fonte internal constructor(
        val id: String,
        val nome: String,
        val audio: Audio,
        private val doFilme: (tmdb: Long) -> String,
        private val doEpisodio: (tmdb: Long, temporada: Int, episodio: Int) -> String,
    ) {
        /** Endereço do player. Sem temporada e episódio é filme. */
        fun endereco(tmdb: Long, temporada: Int? = null, episodio: Int? = null): String =
            if (temporada != null && episodio != null) doEpisodio(tmdb, temporada, episodio) else doFilme(tmdb)
    }

    /** Site que aparece como dono da página. Alguns players só abrem dentro de um site, nunca sozinhos. */
    const val SITE = "https://w4lle-tv.vercel.app/"

    /** Ciano do app, que os players aceitam como cor dos botões. */
    private const val COR = "00E5FF"

    val todas: List<Fonte> = listOf(
        Fonte(
            "superflix", "Superflix", Audio.DUBLADO,
            { "https://superflixapi.rest/filme/$it#color:$COR#noLink#transparent" },
            { id, t, e -> "https://superflixapi.rest/serie/$id/$t/$e#color:$COR#noLink#transparent" },
        ),
        Fonte(
            "pomfy", "Pomfy", Audio.DUBLADO,
            { "https://api.pomfy.stream/filme/$it#cor:$COR" },
            { id, t, e -> "https://api.pomfy.stream/serie/$id/$t/$e#cor:$COR" },
        ),
        Fonte(
            "videasy", "Videasy", Audio.LEGENDADO,
            { "https://player.videasy.ws/embed/movie/$it?color=$COR&overlay=true" },
            { id, t, e -> "https://player.videasy.ws/embed/tv/$id/$t/$e?color=$COR&overlay=true" },
        ),
        Fonte(
            "vidfast", "VidFast", Audio.LEGENDADO,
            { "https://vidfast.pro/movie/$it?server=samba&hideServerControls=true&autoPlay=true&theme=$COR" },
            { id, t, e -> "https://vidfast.pro/tv/$id/$t/$e?server=samba&autoPlay=true&theme=$COR" },
        ),
        Fonte(
            "vidcore", "VidCore", Audio.LEGENDADO,
            { "https://vidcore.net/movie/$it?theme=$COR" },
            { id, t, e -> "https://vidcore.net/tv/$id/$t/$e?theme=$COR" },
        ),
    )

    fun porId(id: String?): Fonte = todas.firstOrNull { it.id == id } ?: todas.first()

    /** A página do app em volta do player: só o quadro, ocupando a tela toda, com as mesmas permissões que o site dá. */
    fun pagina(endereco: String): String {
        val src = endereco.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
        return """
            <!doctype html><html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1, user-scalable=no">
            <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{position:fixed;inset:0;width:100%;height:100%;border:0}</style>
            </head><body><iframe src="$src" allowfullscreen allow="autoplay; fullscreen *; picture-in-picture; encrypted-media"></iframe></body></html>
        """.trimIndent()
    }
}
