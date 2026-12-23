package br.com.notefael.tradutorpj

import org.json.JSONObject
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

private fun JSONObject.textoNaoVazio(chave: String): String? {
    if (!has(chave) || isNull(chave)) return null
    val valor = optString(chave, "")
    return valor.takeIf { it.isNotBlank() }
}
