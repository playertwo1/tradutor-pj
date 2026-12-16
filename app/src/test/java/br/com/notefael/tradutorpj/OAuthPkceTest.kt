package br.com.notefael.tradutorpj

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder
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
    fun `montarUrlLogin deve incluir scopes parametros extras e preservar query existente`() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val servico = object : ServicoOAuth {
                override val clientId: String = "cliente-teste"
                override suspend fun trocarCodigo(codigo: String, verificador: String, redirectUri: String) =
                    RespostaTokenOAuth(accessToken = "tok")
                override suspend fun renovarToken(refreshToken: String) =
                    RespostaTokenOAuth(accessToken = "tok2")
            }

            val fluxo = FluxoPkceOAuth(
                fabricaSessaoWeb = FabricaSessaoWebOAuth { _ ->
                    object : SessaoWebOAuth {
                        override fun iniciarLogin(signInUrl: String, redirectUrl: String) {}
                    }
                },
                servicoOAuth = servico,
                authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize?tenant=br",
                redirectUrl = "http://localhost:1455/auth/callback",
                escopoAplicacao = escopo,
                ioDispatcher = Dispatchers.Unconfined,
                escopos = listOf("openid", "profile", "offline_access"),
                parametrosExtras = mapOf("prompt" to "consent", "codex_cli_simplified_flow" to "true"),
                random = RandomFixo(0x11)
            )

            val url = fluxo.montarUrlLogin()
            val uri = URI(url)
            val params = parseQuery(uri)

            assertEquals("https", uri.scheme)
            assertEquals("auth.exemplo.invalid", uri.host)
            assertEquals("/oauth/authorize", uri.path)
            assertEquals("br", params["tenant"])
            assertEquals("cliente-teste", params["client_id"])
            assertEquals("http://localhost:1455/auth/callback", params["redirect_uri"])
            assertEquals("code", params["response_type"])
            assertEquals("openid profile offline_access", params["scope"])
            assertEquals("S256", params["code_challenge_method"])
            assertEquals("consent", params["prompt"])
            assertEquals("true", params["codex_cli_simplified_flow"])
            assertNotNull(params["code_challenge"])
            assertNotNull(params["state"])
        } finally {
            escopo.cancel()
        }
    }

    @Test
    fun `fluxo completo deve trocar codigo por accessToken e refreshToken`() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            var formEnviado: String? = null
            var urlEnviada: String? = null
            val servico = ServicoOAuthHttp(
                clientId = "app-teste",
                tokenEndpoint = "https://auth.exemplo.invalid/oauth/token",
                transporteForm = { url, form ->
                    urlEnviada = url
                    formEnviado = form
                    """
                    {
                      "access_token": "acc_123",
                      "token_type": "Bearer",
                      "expires_in": 3600,
                      "refresh_token": "ref_456",
                      "scope": "openid profile"
                    }
                    """.trimIndent()
                }
            )

            var urlLoginGerada: String? = null
            var concluirSessao: ConclusaoSessaoWebOAuth? = null
            val fluxo = FluxoPkceOAuth(
                fabricaSessaoWeb = FabricaSessaoWebOAuth { aoConcluir ->
                    concluirSessao = aoConcluir
                    object : SessaoWebOAuth {
                        override fun iniciarLogin(signInUrl: String, redirectUrl: String) {
                            urlLoginGerada = signInUrl
                        }
                    }
                },
                servicoOAuth = servico,
                authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize",
                redirectUrl = "http://localhost:1455/auth/callback",
                escopoAplicacao = escopo,
                ioDispatcher = Dispatchers.Unconfined
            )

            fluxo.iniciarLogin()
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.AGUARDANDO_CODIGO, fluxo.estadoAuth.value.etapa)

            val state = parseQuery(URI(requireNotNull(urlLoginGerada)))["state"]!!
            concluirSessao!!.invoke("http://localhost:1455/auth/callback?code=cod_abc&state=$state", null)

            val estadoFinal = fluxo.estadoAuth.value
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, estadoFinal.etapa)
            assertNull(estadoFinal.mensagemErro)
            assertFalse(estadoFinal.acessoRecusado)
            assertEquals("acc_123", estadoFinal.token?.accessToken)
            assertEquals("ref_456", estadoFinal.token?.refreshToken)
            assertEquals(3600L, estadoFinal.token?.expiresIn)
            assertEquals("https://auth.exemplo.invalid/oauth/token", urlEnviada)
            assertTrue(formEnviado!!.contains("grant_type=authorization_code"))
            assertTrue(formEnviado!!.contains("code=cod_abc"))
            assertTrue(formEnviado!!.contains("client_id=app-teste"))

            // Replay do mesmo callback deve ser bloqueado
            fluxo.continuarComRetornoOuErro("http://localhost:1455/auth/callback?code=cod_abc&state=$state", null)
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, fluxo.estadoAuth.value.etapa)
            assertNull(fluxo.estadoAuth.value.token)
            assertEquals("Estado OAuth inválido ou expirado.", fluxo.estadoAuth.value.mensagemErro)
        } finally {
            escopo.cancel()
        }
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
    fun `deve rejeitar state divergente ou ausente`() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val servico = object : ServicoOAuth {
                override val clientId: String = "app-teste"
                override suspend fun trocarCodigo(codigo: String, verificador: String, redirectUri: String) =
                    RespostaTokenOAuth(accessToken = "nao-deve-chamar")
                override suspend fun renovarToken(refreshToken: String) =
                    RespostaTokenOAuth(accessToken = "nao-deve-chamar")
            }

            val fluxo = FluxoPkceOAuth(
                fabricaSessaoWeb = FabricaSessaoWebOAuth { _ ->
                    object : SessaoWebOAuth {
                        override fun iniciarLogin(signInUrl: String, redirectUrl: String) {}
                    }
                },
                servicoOAuth = servico,
                authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize",
                redirectUrl = "http://localhost:1455/auth/callback",
                escopoAplicacao = escopo,
                ioDispatcher = Dispatchers.Unconfined
            )

            fluxo.iniciarLogin()
            fluxo.continuarComRetornoOuErro("http://localhost:1455/auth/callback?code=cod_1&state=errado", null)
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, fluxo.estadoAuth.value.etapa)
            assertNull(fluxo.estadoAuth.value.token)
            assertEquals("Estado OAuth inválido ou expirado.", fluxo.estadoAuth.value.mensagemErro)

            fluxo.iniciarLogin()
            fluxo.continuarComRetornoOuErro("http://localhost:1455/auth/callback?code=cod_1", null)
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, fluxo.estadoAuth.value.etapa)
            assertNull(fluxo.estadoAuth.value.token)
            assertEquals("Estado OAuth inválido ou expirado.", fluxo.estadoAuth.value.mensagemErro)
        } finally {
            escopo.cancel()
        }
    }

    @Test
    fun `error access_denied deve marcar acessoRecusado true`() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val servico = object : ServicoOAuth {
                override val clientId: String = "app-teste"
                override suspend fun trocarCodigo(codigo: String, verificador: String, redirectUri: String) =
                    RespostaTokenOAuth(accessToken = "nao-deve-chamar")
                override suspend fun renovarToken(refreshToken: String) =
                    RespostaTokenOAuth(accessToken = "nao-deve-chamar")
            }

            var urlLogin: String? = null
            val fluxo = FluxoPkceOAuth(
                fabricaSessaoWeb = FabricaSessaoWebOAuth { _ ->
                    object : SessaoWebOAuth {
                        override fun iniciarLogin(signInUrl: String, redirectUrl: String) {
                            urlLogin = signInUrl
                        }
                    }
                },
                servicoOAuth = servico,
                authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize",
                redirectUrl = "http://localhost:1455/auth/callback",
                escopoAplicacao = escopo,
                ioDispatcher = Dispatchers.Unconfined
            )

            fluxo.iniciarLogin()
            val state = parseQuery(URI(requireNotNull(urlLogin)))["state"]!!
            fluxo.continuarComRetornoOuErro(
                "http://localhost:1455/auth/callback?error=access_denied&state=$state",
                null
            )

            val estado = fluxo.estadoAuth.value
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, estado.etapa)
            assertTrue(estado.acessoRecusado)
            assertEquals("Acesso recusado.", estado.mensagemErro)
            assertNull(estado.token)
        } finally {
            escopo.cancel()
        }
    }

    @Test
    fun `erro RFC 6749 invalid_grant deve virar ExcecaoOAuth e concluir fluxo com erro`() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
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

            var urlLogin: String? = null
            val fluxo = FluxoPkceOAuth(
                fabricaSessaoWeb = FabricaSessaoWebOAuth { _ ->
                    object : SessaoWebOAuth {
                        override fun iniciarLogin(signInUrl: String, redirectUrl: String) {
                            urlLogin = signInUrl
                        }
                    }
                },
                servicoOAuth = servico,
                authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize",
                redirectUrl = "http://localhost:1455/auth/callback",
                escopoAplicacao = escopo,
                ioDispatcher = Dispatchers.Unconfined
            )

            fluxo.iniciarLogin()
            val state = parseQuery(URI(requireNotNull(urlLogin)))["state"]!!
            fluxo.continuarComRetornoOuErro("http://localhost:1455/auth/callback?code=cod&state=$state", null)

            val estado = fluxo.estadoAuth.value
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, estado.etapa)
            assertEquals("Código expirado", estado.mensagemErro)
            assertNull(estado.token)
            assertFalse(estado.acessoRecusado)
        } finally {
            escopo.cancel()
        }
    }

    @Test
    fun `cancelamento e tentativa sem verificador ou apos limparEstado devem falhar com seguranca`() {
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val servico = object : ServicoOAuth {
                override val clientId: String = "app-teste"
                override suspend fun trocarCodigo(codigo: String, verificador: String, redirectUri: String) =
                    RespostaTokenOAuth(accessToken = "nao-deve-chamar")
                override suspend fun renovarToken(refreshToken: String) =
                    RespostaTokenOAuth(accessToken = "nao-deve-chamar")
            }

            var urlLogin: String? = null
            val fluxo = FluxoPkceOAuth(
                fabricaSessaoWeb = FabricaSessaoWebOAuth { _ ->
                    object : SessaoWebOAuth {
                        override fun iniciarLogin(signInUrl: String, redirectUrl: String) {
                            urlLogin = signInUrl
                        }
                    }
                },
                servicoOAuth = servico,
                authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize",
                redirectUrl = "http://localhost:1455/auth/callback",
                escopoAplicacao = escopo,
                ioDispatcher = Dispatchers.Unconfined
            )

            // Tentativa sem iniciarLogin (ex.: morte de processo)
            fluxo.continuarComRetornoOuErro("http://localhost:1455/auth/callback?code=cod&state=qualquer", null)
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, fluxo.estadoAuth.value.etapa)
            assertNull(fluxo.estadoAuth.value.token)
            assertNotNull(fluxo.estadoAuth.value.mensagemErro)

            // Cancelamento pela sessão web
            fluxo.iniciarLogin()
            val state = parseQuery(URI(requireNotNull(urlLogin)))["state"]!!
            fluxo.continuarComRetornoOuErro(null, "Login cancelado pelo usuário.")
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, fluxo.estadoAuth.value.etapa)
            assertEquals("Login cancelado pelo usuário.", fluxo.estadoAuth.value.mensagemErro)
            assertFalse(fluxo.estadoAuth.value.acessoRecusado)

            // limparEstado limpa memória e bloqueia replay
            fluxo.iniciarLogin()
            val stateAntesLimpar = parseQuery(URI(requireNotNull(urlLogin)))["state"]!!
            fluxo.limparEstado()
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.NAO_INICIADO, fluxo.estadoAuth.value.etapa)
            assertNull(fluxo.estadoAuth.value.token)
            assertNull(fluxo.estadoAuth.value.mensagemErro)

            fluxo.continuarComRetornoOuErro(
                "http://localhost:1455/auth/callback?code=cod&state=$stateAntesLimpar",
                null
            )
            assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, fluxo.estadoAuth.value.etapa)
            assertNull(fluxo.estadoAuth.value.token)
            assertEquals("Estado OAuth inválido ou expirado.", fluxo.estadoAuth.value.mensagemErro)

            // State antigo também não funciona após cancelamento
            fluxo.continuarComRetornoOuErro("http://localhost:1455/auth/callback?code=cod&state=$state", null)
            assertEquals("Estado OAuth inválido ou expirado.", fluxo.estadoAuth.value.mensagemErro)
        } finally {
            escopo.cancel()
        }
    }

    private fun parseQuery(uri: URI): Map<String, String> {
        val raw = uri.rawQuery ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return raw.split("&")
            .filter { it.isNotEmpty() }
            .associate { par ->
                val idx = par.indexOf('=')
                if (idx < 0) {
                    URLDecoder.decode(par, "UTF-8") to ""
                } else {
                    URLDecoder.decode(par.substring(0, idx), "UTF-8") to
                        URLDecoder.decode(par.substring(idx + 1), "UTF-8")
                }
            }
    }
}
