package dev.guisousa.minhatv.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class FenixAddonTest {
    @Test
    fun leResposta() {
        val o = Json.parseToJsonElement(
            """{"streams":[
              {"name":"FenixFlix 4K","title":"🐦‍🔥 Interestelar\n🇧🇷 Dublado\n🦡 Badger","url":"http://x/r/a"},
              {"name":"FenixFlix 1080p","title":"🐦‍🔥 Interestelar\n🇺🇸 Legendado\n🌪️ Hypex","url":"http://x/r/b"},
              {"name":"FenixFlix 1080p","title":"repetida","url":"http://x/r/b"},
              {"name":"sem link","title":"x"}
            ]}""",
        ).jsonObject
        val f = FenixAddon.ler(o)
        assertEquals(2, f.size)
        assertEquals(FenixAddon.Fonte("http://x/r/a", "4K", false, "Badger"), f[0])
        assertEquals(FenixAddon.Fonte("http://x/r/b", "FHD", true, "Hypex"), f[1])
    }

    @Test
    fun qualidade() {
        assertEquals("HD", FenixAddon.qualidade("FenixFlix 720p"))
        assertEquals("SD", FenixAddon.qualidade("FenixFlix SD"))
        assertEquals("CAM", FenixAddon.qualidade("FenixFlix CAM"))
        assertEquals(null, FenixAddon.qualidade("FenixFlix"))
    }
}
