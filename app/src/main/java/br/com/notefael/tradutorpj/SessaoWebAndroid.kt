package br.com.notefael.tradutorpj

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

const val REDIRECT_URI_OAUTH_APP = "tradutorpj://oauth/callback"

fun ehRetornoOAuthApp(url: String?, redirectBase: String = REDIRECT_URI_OAUTH_APP): Boolean {
    if (url.isNullOrBlank()) return false
    val recebido = Uri.parse(url)
    val esperado = Uri.parse(redirectBase)
    val esquemaIgual = recebido.scheme?.equals(esperado.scheme, ignoreCase = true) == true
    val hostIgual = recebido.host?.equals(esperado.host, ignoreCase = true) == true
    val pathIgual = recebido.path == esperado.path
    return esquemaIgual && hostIgual && pathIgual
}

class SessaoWebAndroid(
    private val activity: ComponentActivity,
    private val aoConcluir: (callbackUrl: String?, mensagemErro: String?) -> Unit,
) {
    private val authTabLauncher: ActivityResultLauncher<Intent> =
        AuthTabIntent.registerActivityResultLauncher(activity) { result ->
            entregarResultadoAuthTab(result.resultCode, result.resultUri?.toString())
        }

    internal var authTabSuportadoOverride: Boolean? = null

    internal fun entregarResultadoAuthTab(resultCode: Int, callbackUrl: String?) {
        when (resultCode) {
            AuthTabIntent.RESULT_OK -> aoConcluir(callbackUrl, null)
            AuthTabIntent.RESULT_CANCELED -> aoConcluir(null, "Login cancelado.")
            else -> aoConcluir(null, "Falha no login (código $resultCode).")
        }
    }

    private fun esquemaCustomizado(redirectUrl: String): Boolean {
        val esquema = Uri.parse(redirectUrl).scheme
        return !esquema.isNullOrBlank() &&
            !esquema.equals("http", ignoreCase = true) &&
            !esquema.equals("https", ignoreCase = true)
    }

    private fun suportaAuthTab(): Boolean =
        authTabSuportadoOverride
            ?: CustomTabsClient.getPackageName(activity, emptyList())
                ?.let { CustomTabsClient.isAuthTabSupported(activity, it) }
            ?: false

    internal fun usaAuthTabPara(redirectUrl: String): Boolean =
        esquemaCustomizado(redirectUrl) && suportaAuthTab()

    fun abrir(signInUrl: String, redirectUrl: String) {
        try {
            if (usaAuthTabPara(redirectUrl)) {
                val esquema = redirectUrl.substringBefore("://")
                AuthTabIntent.Builder()
                    .build()
                    .launch(authTabLauncher, Uri.parse(signInUrl), esquema)
            } else {
                CustomTabsIntent.Builder()
                    .build()
                    .launchUrl(activity, Uri.parse(signInUrl))
            }
        } catch (_: ActivityNotFoundException) {
            aoConcluir(null, "Nenhum navegador disponível no aparelho.")
        }
    }
}

class SessaoWebAtividadeAtual : SessaoWebOAuth {
    private var aoConcluir: ConclusaoSessaoWebOAuth? = null
    private var delegado: SessaoWebAndroid? = null

    val fabrica: FabricaSessaoWebOAuth = FabricaSessaoWebOAuth { handler ->
        registrarConclusao(handler)
        this
    }

    fun registrarConclusao(handler: ConclusaoSessaoWebOAuth) {
        aoConcluir = handler
    }

    internal fun sessaoAtual(): SessaoWebAndroid? = delegado

    fun vincular(activity: ComponentActivity) {
        val handler = requireNotNull(aoConcluir) {
            "Registre o callback de conclusão antes de vincular a Activity."
        }
        val sessao = SessaoWebAndroid(activity, handler)
        delegado = sessao
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                delegado = sessao
            }

            override fun onDestroy(owner: LifecycleOwner) {
                if (delegado === sessao) {
                    delegado = null
                }
            }
        })
    }

    fun abrir(signInUrl: String, redirectUrl: String) {
        requireNotNull(delegado) { "Nenhuma Activity vinculada para abrir o login." }
            .abrir(signInUrl, redirectUrl)
    }

    override fun iniciarLogin(signInUrl: String, redirectUrl: String) {
        abrir(signInUrl, redirectUrl)
    }
}

fun abrirUrlOAuthNoNavegador(activity: ComponentActivity, uri: Uri) {
    CustomTabsIntent.Builder().build().launchUrl(activity, uri)
}

object OAuthDoProcesso {
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val sessaoWeb = SessaoWebAtividadeAtual()
    val fluxoPkce = FluxoPkceOAuth(
        fabricaSessaoWeb = sessaoWeb.fabrica,
        servicoOAuth = ServicoOAuthHttp(
            clientId = CLIENTE_OAUTH_CODEX,
            tokenEndpoint = ENDPOINT_TOKEN_OPENAI,
        ),
        authorizationEndpoint = ENDPOINT_AUTORIZACAO_OPENAI,
        redirectUrl = REDIRECT_URI_OAUTH_APP,
        escopoAplicacao = escopo,
        escopos = ESCOPOS_OAUTH_CODEX,
        parametrosExtras = mapOf("codex_cli_simplified_flow" to "true"),
    )

    fun vincular(activity: ComponentActivity) {
        sessaoWeb.vincular(activity)
    }

    fun encaminharIntent(intent: Intent?): Boolean {
        val url = intent?.data?.toString() ?: return false
        if (!ehRetornoOAuthApp(url, fluxoPkce.redirectUrl)) return false
        fluxoPkce.continuarComRetornoOuErro(url, null)
        return true
    }
}