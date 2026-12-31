package dev.guisousa.minhatv.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Players de outros sites, os mesmos do W4LLE TV (`src/lib/servers.js` de lá): cada um é uma página pronta, aberta pelo
 * código do TMDB. O app do celular abre essas páginas numa tela própria, para o filme não dividir o aparelho com as
 * outras abas do navegador nem perder a vez para a janela de um anúncio.
 *
 * São poucas, de propósito: só as que abrem sem pedir "confirme que é humano", que dentro de um app não passa. Por isso
 * o Superflix saiu daqui, mesmo continuando no site.
 */
object FontesWeb {
    enum class Audio(val nome: String) { DUBLADO("Dublado"), LEGENDADO("Legendado"), VARIOS("Vários idiomas") }

    class Fonte internal constructor(
        val id: String,
        val nome: String,
        val audio: Audio,
        private val doFilme: (tmdb: Long) -> String,
        private val doEpisodio: (tmdb: Long, temporada: Int, episodio: Int) -> String,
        /** Nome do parâmetro que manda começar de um ponto. Quem tem também avisa o minuto em que está (ver [tempoDe]). */
        private val parametroInicio: String? = null,
    ) {
        /** O player conversa: avisa em que minuto está e aceita começar de um ponto. Nos outros o app olha o vídeo. */
        val avisaTempo: Boolean get() = parametroInicio != null

        /** Endereço do player. Sem temporada e episódio é filme. [inicioSeg] só vale para quem [avisaTempo]. */
        fun endereco(tmdb: Long, temporada: Int? = null, episodio: Int? = null, inicioSeg: Long = 0): String {
            val base = if (temporada != null && episodio != null) doEpisodio(tmdb, temporada, episodio) else doFilme(tmdb)
            return if (parametroInicio != null && inicioSeg > 0) "$base&$parametroInicio=$inicioSeg" else base
        }
    }

    /** Site que aparece como dono da página. Alguns players só abrem dentro de um site, nunca sozinhos. */
    const val SITE = "https://w4lle-tv.vercel.app/"

    /** Ciano do app, que os players aceitam como cor dos botões. */
    private const val COR = "00E5FF"

    val todas: List<Fonte> = listOf(
        Fonte(
            "1embed", "1Embed", Audio.DUBLADO,
            { "https://1embed.lol/movie/$it?audio=ptbr" },
            { id, t, e -> "https://1embed.lol/tv/$id/$t/$e?audio=ptbr" },
        ),
        Fonte(
            "embedmovies", "EmbedMovies", Audio.VARIOS,
            { "https://myembed.shop/filme/$it" },
            { id, t, e -> "https://myembed.shop/serie/$id/$t/$e" },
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
            "progress",
        ),
        Fonte(
            "vidfast", "VidFast", Audio.LEGENDADO,
            { "https://vidfast.pro/movie/$it?server=samba&hideServerControls=true&autoPlay=true&theme=$COR" },
            { id, t, e -> "https://vidfast.pro/tv/$id/$t/$e?server=samba&autoPlay=true&theme=$COR" },
            "startAt",
        ),
        Fonte(
            "vidcore", "VidCore", Audio.LEGENDADO,
            { "https://vidcore.net/movie/$it?theme=$COR" },
            { id, t, e -> "https://vidcore.net/tv/$id/$t/$e?theme=$COR" },
            "startAt",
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
            </head><body><iframe src="$src" allowfullscreen allow="autoplay; fullscreen *; picture-in-picture; encrypted-media"></iframe>
            <script>
            window.addEventListener('message', function (ev) {
              try {
                var m = typeof ev.data === 'string' ? ev.data : JSON.stringify(ev.data);
                if (m && m.length < $MENSAGEM_MAX && /currentTime|timestamp/.test(m)) $PONTE.mensagem(m);
              } catch (e) {}
            });
            </script></body></html>
        """.trimIndent()
    }

    // ---------- Em que minuto o vídeo está ----------

    /** Nome com que a página enxerga o app. */
    const val PONTE = "BadWolf"
    private const val MENSAGEM_MAX = 4000

    /** Vídeo mais curto que isto (segundos) é anúncio ou vinheta: não conta como o filme. */
    private const val MINIMO = 240

    /**
     * Para os players que não avisam o tempo: entra em cada quadro da página, acha o vídeo do filme, pede ao app o ponto
     * de começar (uma vez só) e conta em que segundo está.
     */
    val OLHEIRO: String = """
        (function () {
          if (window.__badwolf || !window.$PONTE) return;
          window.__badwolf = true;
          var ultimo = 0;
          function filme(v) { return v && v.tagName === 'VIDEO' && isFinite(v.duration) && v.duration >= $MINIMO; }
          function comecar(ev) {
            var v = ev.target;
            if (!filme(v)) return;
            var s = $PONTE.inicio();
            if (s > 0 && s < v.duration - 60 && v.currentTime < s - 5) v.currentTime = s;
          }
          document.addEventListener('playing', comecar, true);
          document.addEventListener('timeupdate', function (ev) {
            var v = ev.target, agora = Date.now();
            if (!filme(v) || v.paused || agora - ultimo < 1000) return;
            ultimo = agora;
            $PONTE.video(v.currentTime, v.duration);
          }, true);
        })();
    """.trimIndent()

    /** Onde o vídeo está, em segundos. Temporada e episódio só vêm de alguns players. */
    data class Tempo(val posicao: Double, val duracao: Double, val temporada: Int? = null, val episodio: Int? = null)

    /** Confere os números: a página é de outro site e pode mandar qualquer coisa. */
    fun tempo(posicao: Double, duracao: Double, temporada: Int? = null, episodio: Int? = null): Tempo? {
        if (!posicao.isFinite() || !duracao.isFinite()) return null
        if (duracao < MINIMO || duracao > 12 * 3600 || posicao < 0 || posicao > duracao + 5) return null
        return Tempo(minOf(posicao, duracao), duracao, temporada, episodio)
    }

    /**
     * Lê o aviso do player, nos dois formatos que o site também entende:
     * `{type:"PLAYER_EVENT", data:{currentTime, duration}}` e `{timestamp, duration}`. Outro recado qualquer dá null.
     */
    fun tempoDe(mensagem: String): Tempo? {
        if (mensagem.length > MENSAGEM_MAX) return null
        val raiz = runCatching { Json.parseToJsonElement(mensagem) }.getOrNull() as? JsonObject ?: return null
        fun JsonObject.valor(k: String) = this[k] as? JsonPrimitive
        val (o, campo) = when {
            raiz.valor("type")?.contentOrNull == "PLAYER_EVENT" -> (raiz["data"] as? JsonObject ?: return null) to "currentTime"
            "timestamp" in raiz -> raiz to "timestamp"
            else -> return null
        }
        return tempo(
            o.valor(campo)?.doubleOrNull ?: return null, o.valor("duration")?.doubleOrNull ?: return null,
            o.valor("season")?.intOrNull, o.valor("episode")?.intOrNull,
        )
    }

    // ---------- Título que só existe nas fontes da web ----------

    private const val WF = "v2:wf:"
    private const val WE = "v2:we:"

    /** Título fora do nosso catálogo, pelo código do TMDB. Sem temporada e episódio é filme. */
    data class Titulo(val tmdb: Long, val temporada: Int? = null, val episodio: Int? = null) {
        val serie: Boolean get() = temporada != null
        /** A chave que o app guarda (onde parou, já visto), no lugar da "v2:f:" ou "v2:e:" de quem está no catálogo. */
        val chave: String get() = if (temporada != null && episodio != null) "$WE$tmdb:$temporada:$episodio" else "$WF$tmdb"
    }

    fun ehWeb(chave: String): Boolean = chave.startsWith(WF) || chave.startsWith(WE)

    fun tituloDe(chave: String): Titulo? = when {
        chave.startsWith(WF) -> chave.removePrefix(WF).toLongOrNull()?.let { Titulo(it) }
        chave.startsWith(WE) -> chave.removePrefix(WE).split(':').takeIf { it.size == 3 }?.let { p ->
            Titulo(p[0].toLongOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null)
        }
        else -> null
    }
}
