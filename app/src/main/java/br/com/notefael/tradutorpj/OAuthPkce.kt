package br.com.notefael.tradutorpj

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class PkceUtil(private val random: SecureRandom = SecureRandom()) {

    enum class MetodoDesafio(val valor: String) {
        PLAIN("plain"),
        S256("S256")
    }

    fun gerarVerificador(tamanhoBytes: Int = 32): String {
        require(tamanhoBytes > 0) { "tamanhoBytes deve ser positivo." }
        val bytes = ByteArray(tamanhoBytes)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun criarDesafio(verificador: String, metodo: MetodoDesafio = MetodoDesafio.S256): String =
        when (metodo) {
            MetodoDesafio.PLAIN -> verificador
            MetodoDesafio.S256 -> {
                val digest = MessageDigest.getInstance("SHA-256")
                    .digest(verificador.toByteArray(Charsets.UTF_8))
                Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
            }
        }

    fun gerarEstado(tamanhoBytes: Int = 32): String {
        require(tamanhoBytes > 0) { "tamanhoBytes deve ser positivo." }
        val bytes = ByteArray(tamanhoBytes)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

data class RespostaTokenOAuth(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long? = null,
    val refreshToken: String? = null,
    val scope: String? = null
) {
    companion object {
        fun deJson(json: String): RespostaTokenOAuth {
            val obj = JSONObject(json)
            val accessToken = obj.textoNaoVazio("access_token")
                ?: throw IllegalArgumentException("access_token ausente ou vazio.")
            val tokenType = obj.textoNaoVazio("token_type") ?: "Bearer"
            val expiresIn = if (obj.has("expires_in") && !obj.isNull("expires_in")) {
                val segundos = obj.getLong("expires_in")
                require(segundos in 1..31536000) { "expires_in fora do intervalo permitido." }
                segundos
            } else {
                null
            }
            val refreshToken = obj.textoNaoVazio("refresh_token")
            val scope = obj.textoNaoVazio("scope")
            return RespostaTokenOAuth(
                accessToken = accessToken,
                tokenType = tokenType,
                expiresIn = expiresIn,
                refreshToken = refreshToken,
                scope = scope
            )
        }
    }
}

data class ErroOAuth(
    val codigo: String,
    val descricao: String? = null
) {
    companion object {
        fun deJsonOuPadrao(corpo: String): ErroOAuth {
            return try {
                val obj = JSONObject(corpo)
                val codigo = obj.textoNaoVazio("error") ?: "unknown"
                val descricao = obj.textoNaoVazio("error_description")
                ErroOAuth(codigo = codigo, descricao = descricao)
            } catch (_: Exception) {
                ErroOAuth(codigo = "unknown")
            }
        }
    }
}

class ExcecaoOAuth(
    val erro: ErroOAuth,
    val statusHttp: Int = 0,
    cause: Throwable? = null
) : RuntimeException(erro.descricao ?: erro.codigo, cause)

interface ServicoOAuth {
    val clientId: String
    suspend fun trocarCodigo(codigo: String, verificador: String, redirectUri: String): RespostaTokenOAuth
    suspend fun renovarToken(refreshToken: String): RespostaTokenOAuth
}

class ServicoOAuthHttp(
    override val clientId: String,
    private val tokenEndpoint: String,
    private val transporteForm: (url: String, formBody: String) -> String = { url, form ->
        http(url, body = form, form = true)
    }
) : ServicoOAuth {

    override suspend fun trocarCodigo(
        codigo: String,
        verificador: String,
        redirectUri: String
    ): RespostaTokenOAuth {
        val formBody = codificarForm(
            "grant_type" to "authorization_code",
            "client_id" to clientId,
            "code" to codigo,
            "code_verifier" to verificador,
            "redirect_uri" to redirectUri
        )
        return executarRequisicaoToken(formBody)
    }

    override suspend fun renovarToken(refreshToken: String): RespostaTokenOAuth {
        val formBody = codificarForm(
            "grant_type" to "refresh_token",
            "client_id" to clientId,
            "refresh_token" to refreshToken
        )
        return executarRequisicaoToken(formBody)
    }

    private fun executarRequisicaoToken(formBody: String): RespostaTokenOAuth {
        val resposta = try {
            transporteForm(tokenEndpoint, formBody)
        } catch (e: Falha) {
            throw ExcecaoOAuth(ErroOAuth.deJsonOuPadrao(e.corpo), e.codigo, e)
        }
        return RespostaTokenOAuth.deJson(resposta)
    }

    private fun codificarForm(vararg pares: Pair<String, String>): String =
        pares.joinToString("&") { (chave, valor) ->
            "${URLEncoder.encode(chave, "UTF-8")}=${URLEncoder.encode(valor, "UTF-8")}"
        }
}

typealias ConclusaoSessaoWebOAuth = (callbackUrl: String?, mensagemErro: String?) -> Unit

interface SessaoWebOAuth {
    fun iniciarLogin(signInUrl: String, redirectUrl: String)
}

fun interface FabricaSessaoWebOAuth {
    fun criar(aoConcluir: ConclusaoSessaoWebOAuth): SessaoWebOAuth
}

class FluxoPkceOAuth(
    fabricaSessaoWeb: FabricaSessaoWebOAuth,
    private val servicoOAuth: ServicoOAuth,
    private val authorizationEndpoint: String,
    val redirectUrl: String,
    private val escopoAplicacao: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val escopos: List<String> = emptyList(),
    private val parametrosExtras: Map<String, String> = emptyMap(),
    private val random: SecureRandom = SecureRandom()
) {
    data class EstadoFluxoPkce(
        val etapa: Etapa = Etapa.NAO_INICIADO,
        val token: RespostaTokenOAuth? = null,
        val mensagemErro: String? = null,
        val acessoRecusado: Boolean = false
    ) {
        enum class Etapa {
            NAO_INICIADO,
            AGUARDANDO_CODIGO,
            TROCANDO_CODIGO,
            CONCLUIDO
        }
    }

    private val pkce = PkceUtil(random)
    private val _estadoAuth = MutableStateFlow(EstadoFluxoPkce())
    val estadoAuth: StateFlow<EstadoFluxoPkce> = _estadoAuth.asStateFlow()

    private var verificador: String? = null
    private var estadoCsrf: String? = null

    private val sessaoWeb: SessaoWebOAuth = fabricaSessaoWeb.criar(::continuarComRetornoOuErro)

    internal fun montarUrlLogin(): String {
        val novoVerificador = pkce.gerarVerificador()
        val novoEstado = pkce.gerarEstado()
        verificador = novoVerificador
        estadoCsrf = novoEstado

        val desafio = pkce.criarDesafio(novoVerificador, PkceUtil.MetodoDesafio.S256)
        val uriBase = URI(authorizationEndpoint)
        val partesQuery = mutableListOf<String>()
        val queryExistente = uriBase.rawQuery
        if (!queryExistente.isNullOrBlank()) {
            partesQuery.add(queryExistente)
        }

        val parametros = linkedMapOf(
            "client_id" to servicoOAuth.clientId,
            "redirect_uri" to redirectUrl,
            "response_type" to "code"
        )
        if (escopos.isNotEmpty()) {
            parametros["scope"] = escopos.joinToString(" ")
        }
        parametros["code_challenge"] = desafio
        parametros["code_challenge_method"] = PkceUtil.MetodoDesafio.S256.valor
        parametros["state"] = novoEstado
        for ((chave, valor) in parametrosExtras) {
            parametros[chave] = valor
        }

        for ((chave, valor) in parametros) {
            partesQuery.add("${URLEncoder.encode(chave, "UTF-8")}=${URLEncoder.encode(valor, "UTF-8")}")
        }

        val urlSemQuery = buildString {
            if (uriBase.scheme != null) {
                append(uriBase.scheme).append(":")
            }
            if (uriBase.rawAuthority != null) {
                append("//").append(uriBase.rawAuthority)
            }
            append(uriBase.rawPath ?: "")
            if (partesQuery.isNotEmpty()) {
                append("?").append(partesQuery.joinToString("&"))
            }
            if (uriBase.rawFragment != null) {
                append("#").append(uriBase.rawFragment)
            }
        }
        return urlSemQuery
    }

    fun iniciarLogin() {
        _estadoAuth.value = EstadoFluxoPkce(etapa = EstadoFluxoPkce.Etapa.AGUARDANDO_CODIGO)
        val url = montarUrlLogin()
        sessaoWeb.iniciarLogin(url, redirectUrl)
    }

    fun continuarComRetornoOuErro(callbackUrl: String?, mensagemErro: String?) {
        if (mensagemErro != null) {
            limparSegredos()
            _estadoAuth.value = EstadoFluxoPkce(
                etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                mensagemErro = mensagemErro
            )
            return
        }

        val uri = callbackUrl?.takeIf { it.isNotBlank() }?.let {
            try {
                URI(it)
            } catch (_: Exception) {
                null
            }
        }
        val query = uri?.let(::extrairParametrosQuery)
        val estadoRecebido = query?.get("state")
        val estadoEsperado = estadoCsrf

        if (uri == null || estadoEsperado == null || estadoRecebido != estadoEsperado) {
            limparSegredos()
            _estadoAuth.value = EstadoFluxoPkce(
                etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                mensagemErro = "Estado OAuth inválido ou expirado."
            )
            return
        }

        val erro = query["error"]
        if (erro == "access_denied") {
            limparSegredos()
            _estadoAuth.value = EstadoFluxoPkce(
                etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                mensagemErro = "Acesso recusado.",
                acessoRecusado = true
            )
            return
        }

        if (!erro.isNullOrBlank()) {
            limparSegredos()
            val descricao = query["error_description"]?.takeIf { it.isNotBlank() }
            _estadoAuth.value = EstadoFluxoPkce(
                etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                mensagemErro = descricao ?: erro
            )
            return
        }

        val codigo = query["code"]?.takeIf { it.isNotBlank() }
        if (codigo == null) {
            limparSegredos()
            _estadoAuth.value = EstadoFluxoPkce(
                etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                mensagemErro = "Código de autorização ausente."
            )
            return
        }

        val verificadorAtual = verificador
        if (verificadorAtual == null) {
            limparSegredos()
            _estadoAuth.value = EstadoFluxoPkce(
                etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                mensagemErro = "Sessão de login expirada. Tente novamente."
            )
            return
        }

        limparSegredos()
        _estadoAuth.value = EstadoFluxoPkce(etapa = EstadoFluxoPkce.Etapa.TROCANDO_CODIGO)

        escopoAplicacao.launch {
            try {
                val resposta = withContext(ioDispatcher) {
                    servicoOAuth.trocarCodigo(codigo, verificadorAtual, redirectUrl)
                }
                _estadoAuth.value = EstadoFluxoPkce(
                    etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                    token = resposta
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _estadoAuth.value = EstadoFluxoPkce(
                    etapa = EstadoFluxoPkce.Etapa.CONCLUIDO,
                    mensagemErro = e.message ?: "Falha na troca do código OAuth."
                )
            }
        }
    }

    fun limparEstado() {
        limparSegredos()
        _estadoAuth.value = EstadoFluxoPkce()
    }

    private fun limparSegredos() {
        verificador = null
        estadoCsrf = null
    }

    private fun extrairParametrosQuery(uri: URI): Map<String, String> {
        val rawQuery = uri.rawQuery ?: return emptyMap()
        if (rawQuery.isBlank()) return emptyMap()
        val mapa = LinkedHashMap<String, String>()
        for (par in rawQuery.split("&")) {
            if (par.isEmpty()) continue
            val idx = par.indexOf('=')
            if (idx < 0) {
                mapa[URLDecoder.decode(par, "UTF-8")] = ""
            } else {
                val chave = URLDecoder.decode(par.substring(0, idx), "UTF-8")
                val valor = URLDecoder.decode(par.substring(idx + 1), "UTF-8")
                mapa[chave] = valor
            }
        }
        return mapa
    }
}

private fun JSONObject.textoNaoVazio(chave: String): String? {
    if (!has(chave) || isNull(chave)) return null
    val valor = optString(chave, "")
    return valor.takeIf { it.isNotBlank() }
}
