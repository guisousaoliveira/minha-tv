package dev.guisousa.minhatv.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContaCoreTest {
    @Test fun `sessao que acabou desloga`() {
        // formato novo e antigo do Supabase
        assertTrue(ContaCore.sessaoAcabou(400, """{"code":400,"error_code":"refresh_token_not_found","msg":"Invalid Refresh Token: Refresh Token Not Found"}"""))
        assertTrue(ContaCore.sessaoAcabou(400, """{"code":400,"error_code":"refresh_token_already_used","msg":"Invalid Refresh Token: Already Used"}"""))
        assertTrue(ContaCore.sessaoAcabou(400, """{"error":"invalid_grant","error_description":"Invalid Refresh Token"}"""))
        assertTrue(ContaCore.sessaoAcabou(400, """{"error_code":"session_expired","msg":"Session expired"}"""))
        assertTrue(ContaCore.sessaoAcabou(403, """{"error_code":"user_banned","msg":"User is banned"}"""))
    }

    @Test fun `erro que nao e da sessao nao desloga`() {
        assertFalse(ContaCore.sessaoAcabou(401, """{"message":"Invalid API key"}"""))
        assertFalse(ContaCore.sessaoAcabou(400, """<html>Entre no Wi-Fi do hotel: session expired</html>"""))
        assertFalse(ContaCore.sessaoAcabou(402, """{"message":"exceed_quota"}"""))
        assertFalse(ContaCore.sessaoAcabou(429, """{"error_code":"over_request_rate_limit"}"""))
        assertFalse(ContaCore.sessaoAcabou(500, """{"msg":"refresh_token"}"""))
        assertFalse(ContaCore.sessaoAcabou(400, ""))
    }

    @Test fun `aviso funciona sem o nome da conta`() {
        assertEquals("A conta gui saiu", ContaCore.tituloSaiu("gui"))
        assertEquals("Sua conta saiu", ContaCore.tituloSaiu(""))
    }
}
