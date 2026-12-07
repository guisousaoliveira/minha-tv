package dev.guisousa.minhatv.desktop.player

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlayerControllerTest {
    @Test fun detectaVideoCurtoDeManutencao() {
        assertNotNull(fimPrematuroVod(duracaoMs = 10_000L, posicaoMs = 10_000L))
        assertNotNull(fimPrematuroVod(duracaoMs = 30_000L, posicaoMs = 30_000L))
        assertNotNull(fimPrematuroVod(duracaoMs = 0L, posicaoMs = 12_000L))
    }

    @Test fun detectaQuedaNoMeioDoEpisodio() {
        assertNotNull(fimPrematuroVod(duracaoMs = 1_400_000L, posicaoMs = 300_000L))
    }

    @Test fun aceitaFimNormalDeEpisodioOuFilme() {
        assertNull(fimPrematuroVod(duracaoMs = 1_400_000L, posicaoMs = 1_395_000L))
        assertNull(fimPrematuroVod(duracaoMs = 5_400_000L, posicaoMs = 5_390_000L))
    }
}
