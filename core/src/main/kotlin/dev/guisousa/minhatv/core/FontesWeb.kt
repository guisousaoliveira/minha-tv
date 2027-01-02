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
 * São todas as do site. As que pedem "confirme que é humano" ou se recusaram a abrir no teste
 * ([Fonte.instavel]) vão para o fim: podem funcionar, mas não são as primeiras a tentar.
 */
object FontesWeb {
    enum class Audio(val nome: String) { DUBLADO("Dublado"), LEGENDADO("Legendado"), VARIOS("Vários idiomas") }

    class Fonte internal constructor(
        val id: String,
        val nome: String,
        val audio: Audio,
        private val filme: String,
        private val serie: String,
        /** Nome do parâmetro que manda começar de um ponto. Quem tem também avisa o minuto em que está (ver [tempoDe]). */
        private val parametroInicio: String?,
        /** No teste pediu "confirme que é humano" ou se recusou a abrir dentro de outra página. */
        val instavel: Boolean,
    ) {
        /** O player conversa: avisa em que minuto está e aceita começar de um ponto. Nos outros o app olha o vídeo. */
        val avisaTempo: Boolean get() = parametroInicio != null

        /** Endereço do player. Sem temporada e episódio é filme. [inicioSeg] só vale para quem [avisaTempo]. */
        fun endereco(tmdb: Long, temporada: Int? = null, episodio: Int? = null, inicioSeg: Long = 0): String {
            val base = if (temporada != null && episodio != null) {
                serie.replace("{id}", "$tmdb").replace("{t}", "$temporada").replace("{e}", "$episodio")
            } else filme.replace("{id}", "$tmdb")
            if (parametroInicio == null || inicioSeg <= 0) return base
            return base + (if ('?' in base) "&" else "?") + "$parametroInicio=$inicioSeg"
        }
    }

    /** Site que aparece como dono da página. Alguns players só abrem dentro de um site, nunca sozinhos. */
    const val SITE = "https://w4lle-tv.vercel.app/"

    /** Ciano do app, que os players aceitam como cor dos botões. */
    private const val COR = "00E5FF"

    /**
     * Os endereços vêm do site; a ordem é a do app: primeiro as que têm português, por último as que costumam travar.
     */
    val todas: List<Fonte> = listOf(
        // audio=ptbr: começa dublado quando o título tem a faixa
        fonte("1embed", "1Embed", Audio.VARIOS, "https://1embed.lol/movie/{id}?audio=ptbr", "https://1embed.lol/tv/{id}/{t}/{e}?audio=ptbr"),
        fonte("embedmovies", "EmbedMovies", Audio.VARIOS, "https://myembed.shop/filme/{id}", "https://myembed.shop/serie/{id}/{t}/{e}"),
        fonte("pomfy", "Pomfy", Audio.DUBLADO, "https://api.pomfy.stream/filme/{id}#cor:$COR", "https://api.pomfy.stream/serie/{id}/{t}/{e}#cor:$COR"),
        fonte("filmu", "FilmU", Audio.VARIOS, "https://embed.filmu.in/movie/{id}", "https://embed.filmu.in/tv/{id}/{t}/{e}"),
        fonte("vidnest", "Vidnest", Audio.VARIOS, "https://vidnest.fun/movie/{id}", "https://vidnest.fun/tv/{id}/{t}/{e}", "startAt"),
        fonte("vidly", "Vidly", Audio.VARIOS, "https://vidly.pro/movie/{id}?color=$COR&autoplay=1", "https://vidly.pro/tv/{id}/{t}/{e}?color=$COR&autoplay=1", "t"),
        fonte("vidy", "Vidy", Audio.VARIOS, "https://vidy.st/movie/{id}?color=$COR&autoplay=true", "https://vidy.st/tv/{id}/{t}/{e}?color=$COR&autoplay=true", "progress"),
        fonte("vidrift", "Vidrift", Audio.VARIOS, "https://embed.vidrift.net/embed/movie/{id}", "https://embed.vidrift.net/embed/tv/{id}/{t}/{e}"),
        fonte("vidlux", "VidLux", Audio.VARIOS, "https://vidlux.site/embed/movie/{id}?color=$COR&autoplay=true", "https://vidlux.site/embed/tv/{id}/{t}/{e}?color=$COR&autoplay=true"),
        fonte("yapgrid", "YapGrid", Audio.VARIOS, "https://yapgrid.com/embed/movie/{id}?autoplay=1&lang=pt", "https://yapgrid.com/embed/tv/{id}/{t}/{e}?autoplay=1&lang=pt"),
        fonte("vidbolt", "VidBolt", Audio.VARIOS, "https://vidbolt.xyz/movie/{id}?theme=$COR&autoPlay=true", "https://vidbolt.xyz/tv/{id}/{t}/{e}?theme=$COR&autoPlay=true", "startAt"),
        fonte("bingr", "Bingr", Audio.VARIOS, "https://bingr.one/watch/movie/{id}", "https://bingr.one/watch/tv/{id}/{t}/{e}"),
        fonte("vidfast", "VidFast", Audio.LEGENDADO, "https://vidfast.pro/movie/{id}?server=samba&hideServerControls=true&autoPlay=true&theme=$COR", "https://vidfast.pro/tv/{id}/{t}/{e}?server=samba&autoPlay=true&theme=$COR", "startAt"),
        fonte("videasy", "Videasy", Audio.LEGENDADO, "https://player.videasy.ws/embed/movie/{id}?color=$COR&overlay=true", "https://player.videasy.ws/embed/tv/{id}/{t}/{e}?color=$COR&overlay=true", "progress"),
        fonte("vidcore", "VidCore", Audio.LEGENDADO, "https://vidcore.net/movie/{id}?theme=$COR", "https://vidcore.net/tv/{id}/{t}/{e}?theme=$COR", "startAt"),
        fonte("vidsrc", "VidSRC", Audio.LEGENDADO, "https://vsembed.ru/embed/movie?tmdb={id}", "https://vsembed.ru/embed/tv?tmdb={id}&season={t}&episode={e}"),
        fonte("superflix", "Superflix", Audio.DUBLADO, "https://superflixapi.rest/filme/{id}#color:$COR#noLink#transparent", "https://superflixapi.rest/serie/{id}/{t}/{e}#color:$COR#noLink#transparent", instavel = true),
        fonte("streambetter", "StreamBetter", Audio.VARIOS, "https://streambetter.homes/filme/{id}", "https://streambetter.homes/serie/{id}/{t}/{e}", "start", instavel = true),
        fonte("redemuvi", "RedeMuvi", Audio.VARIOS, "https://embed.redemuvi.lat/movie/{id}?color=$COR&noLink=1", "https://embed.redemuvi.lat/series/{id}/{t}/{e}?color=$COR&noLink=1", instavel = true),
        fonte("redeflix", "RedeFlix", Audio.VARIOS, "https://redeflixapi.autos/filme/{id}", "https://redeflixapi.autos/serie/{id}/{t}/{e}", instavel = true),
        fonte("fsembed", "FsEmbed", Audio.VARIOS, "https://fshd.link/filme/{id}", "https://fshd.link/serie/{id}/{t}/{e}/", instavel = true),
        fonte("megaembed", "MegaEmbed", Audio.VARIOS, "https://megaembedapi.site/embed/movie?tmdb={id}", "https://megaembedapi.site/embed/series?tmdb={id}&sea={t}&epi={e}", instavel = true),
    )

    private fun fonte(id: String, nome: String, audio: Audio, filme: String, serie: String, inicio: String? = null, instavel: Boolean = false) =
        Fonte(id, nome, audio, filme, serie, inicio, instavel)

    /** Fonte de um endereço só, sem título: os canais ao vivo ([CanaisWeb]). */
    internal fun fixa(id: String, nome: String, endereco: String, instavel: Boolean) =
        Fonte(id, nome, Audio.VARIOS, endereco, endereco, null, instavel)

    /** Favoritas primeiro, na ordem em que foram marcadas. Dublado e Legendado trazem junto as de vários idiomas. */
    fun lista(favoritas: List<String> = emptyList(), audio: Audio? = null): List<Fonte> {
        val favs = favoritas.mapNotNull { id -> todas.firstOrNull { it.id == id } }
        return (favs + (todas - favs.toSet())).filter { audio == null || it.audio == audio || it.audio == Audio.VARIOS }
    }

    /** A próxima a tentar: a primeira ainda não testada; se já foram todas, a seguinte. */
    fun proxima(lista: List<Fonte>, atual: String?, testadas: Set<String>): Fonte =
        lista.firstOrNull { it.id != atual && it.id !in testadas }
            ?: lista[(lista.indexOfFirst { it.id == atual } + 1) % lista.size]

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
     * de começar (uma vez só) e conta em que segundo está. Vídeo sem duração de filme é canal ao vivo (ou anúncio):
     * só avisa que está passando.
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
            if (!v || v.tagName !== 'VIDEO' || v.paused || agora - ultimo < 1000) return;
            if (filme(v)) { ultimo = agora; $PONTE.video(v.currentTime, v.duration); }
            else if (v.videoWidth > 0) { ultimo = agora; $PONTE.canal(); }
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
     * Lê o aviso do player, nos formatos que o site também entende: `{type:"PLAYER_EVENT", data:{currentTime, duration}}`,
     * `{timestamp, duration}` e o do StreamBetter. Outro recado qualquer dá null.
     */
    fun tempoDe(mensagem: String): Tempo? {
        if (mensagem.length > MENSAGEM_MAX) return null
        val raiz = runCatching { Json.parseToJsonElement(mensagem) }.getOrNull() as? JsonObject ?: return null
        fun JsonObject.valor(k: String) = this[k] as? JsonPrimitive
        val (o, campo) = when {
            raiz.valor("type")?.contentOrNull == "PLAYER_EVENT" -> (raiz["data"] as? JsonObject ?: return null) to "currentTime"
            raiz.valor("type")?.contentOrNull == "streambetter:progress" -> raiz to "currentTime"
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
