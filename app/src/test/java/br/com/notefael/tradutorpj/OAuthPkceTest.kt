package br.com.notefael.tradutorpj

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class OAuthPkceTest {

    private class RandomFixo(private val valorByte: Byte) : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            bytes.fill(valorByte)
        }
    }

    @Test
    fun `pkce deve gerar vetor oficial RFC 7636 S256 e plain`() {
        val pkce = PkceUtil(RandomFixo(0x2A))
        val verificadorRfc = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val desafioEsperado = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

        assertEquals(desafioEsperado, pkce.criarDesafio(verificadorRfc, PkceUtil.MetodoDesafio.S256))
        assertEquals(verificadorRfc, pkce.criarDesafio(verificadorRfc, PkceUtil.MetodoDesafio.PLAIN))

        val gerado = pkce.gerarVerificador()
        val estado = pkce.gerarEstado()
        assertFalse(gerado.contains("="))
        assertFalse(estado.contains("="))
        assertEquals(43, gerado.length)
        assertEquals(43, estado.length)
    }

    @Test
    fun `servicoOAuthHttp deve trocar codigo por accessToken e refreshToken`() = runBlocking {
        var urlEnviada: String? = null
        var formEnviado: String? = null
        val servico = ServicoOAuthHttp(
            clientId = "app-teste",
            tokenEndpoint = "https://auth.exemplo.invalid/oauth/token",
            transporteForm = { url, form ->
                urlEnviada = url
                formEnviado = form
                """{"access_token":"acc_123","token_type":"Bearer","expires_in":3600,"refresh_token":"ref_456","scope":"openid profile"}"""
            }
        )

        val resposta = servico.trocarCodigo("cod_abc", "ver_xyz", "http://localhost:1455/auth/callback")
        assertEquals("acc_123", resposta.accessToken)
        assertEquals("ref_456", resposta.refreshToken)
        assertEquals(3600L, resposta.expiresIn)
        assertEquals("https://auth.exemplo.invalid/oauth/token", urlEnviada)
        assertTrue(formEnviado!!.contains("grant_type=authorization_code"))
        assertTrue(formEnviado!!.contains("code=cod_abc"))
        assertTrue(formEnviado!!.contains("code_verifier=ver_xyz"))
        assertTrue(formEnviado!!.contains("client_id=app-teste"))
    }

    @Test
    fun `servicoOAuthHttp deve renovar token com grant_type refresh_token`() = runBlocking {
        var formRecebido: String? = null
        val servico = ServicoOAuthHttp(
            clientId = "app-teste",
            tokenEndpoint = "https://auth.exemplo.invalid/oauth/token",
            transporteForm = { _, form ->
                formRecebido = form
                """{"access_token":"novo_acc","refresh_token":"novo_ref","expires_in":7200}"""
            }
        )

        val resposta = servico.renovarToken("ref_antigo")
        assertEquals("novo_acc", resposta.accessToken)
        assertEquals("novo_ref", resposta.refreshToken)
        assertEquals("Bearer", resposta.tokenType)
        assertEquals(7200L, resposta.expiresIn)
        assertTrue(formRecebido!!.contains("grant_type=refresh_token"))
        assertTrue(formRecebido!!.contains("refresh_token=ref_antigo"))
        assertTrue(formRecebido!!.contains("client_id=app-teste"))
    }

    @Test
    fun `erro RFC 6749 invalid_grant deve virar ExcecaoOAuth`() {
        val servico = ServicoOAuthHttp(
            clientId = "app-teste",
            tokenEndpoint = "https://auth.exemplo.invalid/oauth/token",
            transporteForm = { _, _ ->
                throw Falha(400, """{"error":"invalid_grant","error_description":"Código expirado"}""")
            }
        )

        val excecao = assertThrows(ExcecaoOAuth::class.java) {
            runBlocking {
                servico.trocarCodigo("cod", "ver", "http://localhost:1455/auth/callback")
            }
        }
        assertEquals("invalid_grant", excecao.erro.codigo)
        assertEquals("Código expirado", excecao.erro.descricao)
        assertEquals(400, excecao.statusHttp)
        assertEquals("unknown", ErroOAuth.deJsonOuPadrao("nao-json").codigo)
    }
}
