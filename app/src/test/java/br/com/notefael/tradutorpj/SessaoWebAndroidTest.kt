package br.com.notefael.tradutorpj

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.browser.auth.AuthTabIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SessaoWebAndroidTest {

    @Test
    fun ehRetornoOAuthApp_validaEsquemaHostECaminho() {
        assertTrue(ehRetornoOAuthApp("tradutorpj://oauth/callback?code=1&state=2"))
        assertTrue(ehRetornoOAuthApp("TRADUTORPJ://OAUTH/callback?code=1"))
        assertFalse(ehRetornoOAuthApp(null))
        assertFalse(ehRetornoOAuthApp(""))
        assertFalse(ehRetornoOAuthApp("   "))
        assertFalse(ehRetornoOAuthApp("https://oauth/callback?code=1"))
        assertFalse(ehRetornoOAuthApp("tradutorpj://outro/callback?code=1"))
        assertFalse(ehRetornoOAuthApp("tradutorpj://oauth/outro?code=1"))
    }

    @Test
    fun entregarResultadoAuthTab_mapeiaOkCanceladoEErro() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val resultados = mutableListOf<Pair<String?, String?>>()
        val sessao = SessaoWebAndroid(controller.get()) { url, erro ->
            resultados += url to erro
        }

        sessao.entregarResultadoAuthTab(AuthTabIntent.RESULT_OK, "tradutorpj://oauth/callback?code=ok")
        sessao.entregarResultadoAuthTab(AuthTabIntent.RESULT_CANCELED, null)
        sessao.entregarResultadoAuthTab(42, null)

        assertEquals(
            listOf(
                "tradutorpj://oauth/callback?code=ok" to null,
                null to "Login cancelado.",
                null to "Falha no login (código 42).",
            ),
            resultados,
        )
    }

    @Test
    fun usaAuthTabPara_respeitaEsquemaESuporte() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val sessao = SessaoWebAndroid(controller.get()) { _, _ -> }

        sessao.authTabSuportadoOverride = true
        assertTrue(sessao.usaAuthTabPara(REDIRECT_URI_OAUTH_APP))
        assertFalse(sessao.usaAuthTabPara("http://localhost:1455/auth/callback"))
        assertFalse(sessao.usaAuthTabPara("https://exemplo.invalid/callback"))

        sessao.authTabSuportadoOverride = false
        assertFalse(sessao.usaAuthTabPara(REDIRECT_URI_OAUTH_APP))
    }

    @Test
    fun abrir_disparaCustomTabsIntentComActionViewNoFallback() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val activity = controller.get()
        val sessao = SessaoWebAndroid(activity) { _, _ -> }
        controller.start().resume()
        sessao.authTabSuportadoOverride = false

        val signInUrl = "https://auth.exemplo.invalid/authorize?state=xyz"
        sessao.abrir(signInUrl, "http://localhost:1455/auth/callback")

        val startedIntent = shadowOf(activity).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals(signInUrl, startedIntent.dataString)
    }

    @Test
    fun sessaoWebAtividadeAtual_sobreviveARecriacaoDeActivity() {
        val atual = SessaoWebAtividadeAtual()
        assertThrows(IllegalArgumentException::class.java) {
            atual.abrir("https://auth.exemplo.invalid/authorize", REDIRECT_URI_OAUTH_APP)
        }

        val controller1 = Robolectric.buildActivity(ComponentActivity::class.java).create()
        assertThrows(IllegalArgumentException::class.java) {
            atual.vincular(controller1.get())
        }

        val entregas = mutableListOf<Pair<String?, String?>>()
        atual.registrarConclusao { url, erro -> entregas += url to erro }

        atual.vincular(controller1.get())
        val sessao1 = atual.sessaoAtual()
        assertNotNull(sessao1)
        controller1.start().resume()
        assertSame(sessao1, atual.sessaoAtual())

        val controller2 = Robolectric.buildActivity(ComponentActivity::class.java).create()
        atual.vincular(controller2.get())
        val sessao2 = atual.sessaoAtual()
        assertNotNull(sessao2)
        assertNotSame(sessao1, sessao2)

        controller1.pause().stop().destroy()
        assertSame(sessao2, atual.sessaoAtual())

        controller2.start().resume()
        assertSame(sessao2, atual.sessaoAtual())

        sessao2!!.entregarResultadoAuthTab(AuthTabIntent.RESULT_OK, "tradutorpj://oauth/callback?code=99")
        assertEquals(listOf("tradutorpj://oauth/callback?code=99" to null), entregas)

        controller2.pause().stop().destroy()
        assertNull(atual.sessaoAtual())
    }

    @Test
    fun fluxoPkceIntegradoComSessaoWebAndroidECofrePersisteRefreshTokenAposRecriacao() {
        val sessaoWeb = SessaoWebAtividadeAtual()
        val servicoFalso = ServicoOAuthHttp(
            clientId = "cliente-ficticio",
            tokenEndpoint = "https://auth.exemplo.invalid/oauth/token",
            transporteForm = { _, body ->
                assertTrue(body.contains("grant_type=authorization_code"))
                assertTrue(body.contains("code=codigo-ok"))
                """{"access_token":"tok-1","token_type":"Bearer","expires_in":120,"refresh_token":"ref-1"}"""
            },
        )
        val escopoDireto = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val fluxo = FluxoPkceOAuth(
            fabricaSessaoWeb = sessaoWeb.fabrica,
            servicoOAuth = servicoFalso,
            authorizationEndpoint = "https://auth.exemplo.invalid/oauth/authorize",
            redirectUrl = REDIRECT_URI_OAUTH_APP,
            escopoAplicacao = escopoDireto,
            ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            escopos = listOf("openid", "offline_access"),
        )

        val act1 = Robolectric.buildActivity(ComponentActivity::class.java).create()
        sessaoWeb.vincular(act1.get())
        sessaoWeb.sessaoAtual()!!.authTabSuportadoOverride = false
        act1.start().resume()

        fluxo.iniciarLogin()
        assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.AGUARDANDO_CODIGO, fluxo.estadoAuth.value.etapa)
        val aberta = shadowOf(act1.get()).nextStartedActivity
        assertNotNull(aberta)
        val stateGerado = android.net.Uri.parse(aberta.dataString).getQueryParameter("state")
        assertNotNull(stateGerado)

        // Simula recriação de Activity enquanto o navegador externo estava aberto.
        val act2 = Robolectric.buildActivity(ComponentActivity::class.java).create()
        sessaoWeb.vincular(act2.get())
        act1.pause().stop().destroy()
        act2.start().resume()

        sessaoWeb.sessaoAtual()!!.entregarResultadoAuthTab(
            AuthTabIntent.RESULT_OK,
            "$REDIRECT_URI_OAUTH_APP?code=codigo-ok&state=$stateGerado",
        )

        val concluido = fluxo.estadoAuth.value
        assertEquals(FluxoPkceOAuth.EstadoFluxoPkce.Etapa.CONCLUIDO, concluido.etapa)
        assertNotNull(concluido.token)
        assertEquals("tok-1", concluido.token!!.accessToken)
        assertEquals("ref-1", concluido.token!!.refreshToken)

        val chaveTeste = javax.crypto.spec.SecretKeySpec(ByteArray(32) { (it + 3).toByte() }, "AES")
        val cofre = Cofre(act2.get(), { chaveTeste }, {})
        val tentativa = cofre.sessoes.iniciar(Servico.CHATGPT)
        assertTrue(
            cofre.sessoes.concluir(
                Servico.CHATGPT,
                tentativa,
                concluido.token!!.accessToken,
                System.currentTimeMillis() + 120_000L,
                concluido.token!!.refreshToken,
            ),
        )
        fluxo.limparEstado()
        assertEquals("tok-1", cofre.sessoes.tokenParaUso(Servico.CHATGPT))
        assertEquals("ref-1", cofre.sessoes.refreshTokenParaUso(Servico.CHATGPT))
    }
}