package dev.guisousa.minhatv.desktop.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveProxyTest {
    /** Servidor falso: o link do canal redireciona para um endereço com senha que só vale uma vez. */
    @Test fun atualizacaoVoltaPeloLinkOriginal() {
        val n = AtomicInteger(0)
        val usados = mutableSetOf<String>()
        val origem = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/live/u/s/1.m3u8") { ex ->
                ex.responseHeaders.add("Location", "/tok${n.incrementAndGet()}/index.m3u8")
                ex.sendResponseHeaders(302, -1); ex.close()
            }
            createContext("/tok") { ex ->
                val p = ex.requestURI.path
                val ok = synchronized(usados) { usados.add(p) }
                if (!ok) { ex.sendResponseHeaders(404, -1); ex.close(); return@createContext }
                val tok = p.split('/')[1]
                val b = "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n/hls/$tok/10.ts\n#EXTINF:1,\nseg11.ts\n".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            start()
        }
        val base = "http://127.0.0.1:${origem.address.port}"
        val local = LiveProxy.endereco("$base/live/u/s/1.m3u8", SAFARI_UA, null)
        try {
            val txt1 = URI(local).toURL().readText()
            // pedaços viram endereços locais (o proxy baixa e repete se o link expirar)
            assertTrue(txt1.contains("/seg/") && txt1.contains("/0.ts") && txt1.contains("/1.ts"), txt1)
            assertTrue(!txt1.contains("$base/hls/"), txt1)
            // o ciclo em segundo plano continua renovando o token (tok1 de novo dá 404 e volta no link original)
            val limite = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < limite && n.get() < 2) Thread.sleep(100)
            assertTrue(n.get() >= 2, "a lista não foi renovada pelo link original")
        } finally {
            LiveProxy.fechar(local)
            origem.stop(0)
        }
    }

    /** Origem lenta (600ms): depois da primeira carga, o VLC recebe a lista do cache quase instantaneamente. */
    @Test fun respostaInstantaneaComOrigemLenta() {
        val seq = AtomicInteger(100)
        val origem = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/live/lento.m3u8") { ex ->
                Thread.sleep(600)
                val s = seq.incrementAndGet()
                val b = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:$s\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nseg_$s.ts\n".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            start()
        }
        val base = "http://127.0.0.1:${origem.address.port}"
        val local = LiveProxy.endereco("$base/live/lento.m3u8", SAFARI_UA, null)
        try {
            val primeira = URI(local).toURL().readText()
            assertTrue(primeira.contains("/101.ts"), primeira)
            // segunda chamada precisa sair do cache sem bloquear nos 600ms da origem
            val t0 = System.currentTimeMillis()
            val segunda = URI(local).toURL().readText()
            val dt = System.currentTimeMillis() - t0
            assertTrue(segunda.contains("#EXTM3U"), segunda)
            assertTrue(dt < 200, "esperava resposta do cache em <200ms, levou ${dt}ms")
        } finally {
            LiveProxy.fechar(local)
            origem.stop(0)
        }
    }

    /** O link do pedaço só vale uma vez e a 1ª tentativa cai: o proxy pega o link novo da lista e entrega o pedaço. */
    @Test fun pedacoComLinkExpiradoEhBaixadoDeNovo() {
        val tok = AtomicInteger(0)
        val pedidosPedaco = AtomicInteger(0)
        val usados = mutableSetOf<String>()
        val origem = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/live/c.m3u8") { ex ->
                val t = tok.incrementAndGet()
                val b = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:50\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n/p/$t/50.ts\n".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            createContext("/p/") { ex ->
                val p = ex.requestURI.path
                val primeiro = pedidosPedaco.incrementAndGet() == 1
                val ok = synchronized(usados) { usados.add(p) }
                if (primeiro) {
                    // corta a conexão no meio, como o servidor real faz
                    ex.sendResponseHeaders(200, 1000); ex.responseBody.write(ByteArray(10)); ex.close(); return@createContext
                }
                if (!ok) { ex.sendResponseHeaders(404, -1); ex.close(); return@createContext }
                val b = ByteArray(188) { 0x47 }
                ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            start()
        }
        val base = "http://127.0.0.1:${origem.address.port}"
        val local = LiveProxy.endereco("$base/live/c.m3u8", SAFARI_UA, null)
        try {
            val lista = URI(local).toURL().readText()
            val pedaco = lista.lines().first { it.contains("/seg/") }
            val bytes = URI(pedaco).toURL().readBytes()
            assertEquals(188, bytes.size)
            assertTrue(pedidosPedaco.get() >= 2)
        } finally {
            LiveProxy.fechar(local)
            origem.stop(0)
        }
    }

    @Test fun subListaPassaPeloProxy() {
        val txt = LiveProxy.reescrever(
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nvideo/alta.m3u8\n#EXT-X-KEY:METHOD=AES-128,URI=\"chave.key\"\n",
            "http://srv.com/a/b/master.m3u8", "/c/7", porta = 5000,
        )
        assertTrue(txt.contains("http://127.0.0.1:5000/c/7/sub.m3u8?u=http%3A%2F%2Fsrv.com%2Fa%2Fb%2Fvideo%2Falta.m3u8"), txt)
        assertTrue(txt.contains("URI=\"http://srv.com/a/b/chave.key\""), txt)
        assertEquals(4, txt.trim().lines().size)
    }
}
