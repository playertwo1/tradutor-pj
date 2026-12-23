package br.com.notefael.tradutorpj

import android.content.*
import android.net.Uri
import android.security.keystore.*
import android.util.Base64
import java.net.*
import java.security.*
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import org.json.*

const val GPT = "ChatGPT"
const val GEM = "Gemini"
class Falha(val codigo: Int, val corpo: String = "") : Exception()
fun servico(nome: String) = Servico.entries.single { it.chave == nome }
class Credencial(val token: String, val validade: Long, val refreshToken: String? = null)
private fun chaveDoKeystore(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return ks.getKey("sessao", null) as SecretKey? ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec.Builder("sessao", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build()
        )
        generateKey()
    }
}
private fun apagarChaveDoKeystore() {
    KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("sessao")
}
class Cofre(ctx: Context, private val obterChave: () -> SecretKey = ::chaveDoKeystore, private val apagarChave: () -> Unit = ::apagarChaveDoKeystore) : ArmazenamentoSessao {
    val sessoes = Sessoes(this, System::currentTimeMillis)
    fun ativo(nome: String) = sessoes.tokenParaUso(servico(nome)) != null
    private val p = ctx.getSharedPreferences("sessao", 0)
    private var emMemoria: SecretKey? = null
    private val chave get() = emMemoria ?: obterChave().also { emMemoria = it }
    private fun cifrar() = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, chave) }
    override fun guardar(nome: String, token: String) {
        require(token.isNotBlank())
        val c = try {
            cifrar()
        } catch (e: InvalidKeyException) {
            // Chave invalidada pelo aparelho: nada do que foi cifrado com ela volta a abrir.
            apagarChave()
            emMemoria = null
            p.edit().clear().apply()
            cifrar()
        }
        p.edit().putString(nome, Base64.encodeToString(c.iv + c.doFinal(token.toByteArray()), Base64.NO_WRAP)).apply()
    }
    override fun ler(nome: String): String? = runCatching {
        val b = Base64.decode(p.getString(nome, null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, chave, GCMParameterSpec(128, b, 0, 12))
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()
    override fun sair(nome: String) {
        p.edit().remove(nome).apply()
    }
}
private fun inicioDoErro(entrada: java.io.InputStream?): String = runCatching {
    entrada?.bufferedReader(Charsets.UTF_8)?.use { leitor ->
        val trecho = CharArray(2000)
        val n = leitor.read(trecho)
        if (n > 0)String(trecho, 0, n) else ""
    }.orEmpty()
}.getOrDefault("")
internal fun http(url: String, token: String? = null, body: String? = null, form: Boolean = false): String {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.instanceFollowRedirects = false
        c.connectTimeout = 10000
        c.readTimeout = 50000
        if (token != null)c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", if (form)"application/x-www-form-urlencoded" else "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val codigo = c.responseCode
        if (codigo !in 200..299)throw Falha(codigo, inicioDoErro(c.errorStream))
        return c.inputStream.bufferedReader(Charsets.UTF_8).use { entrada ->
            val trecho = CharArray(8192)
            val texto = StringBuilder()
            while (true) {
                val n = entrada.read(trecho)
                if (n < 0) break
                require(texto.length + n <= 4_000_000) { "Resposta grande demais" }
                texto.append(trecho, 0, n)
            }
            texto.toString()
        }
    } finally {
        c.disconnect()
    }
}

/** Espera o retorno do navegador. Cancelar fecha o socket e libera a porta. */
internal suspend fun esperarRetorno(servidor: ServerSocket, estado: String, esperaMs: Long = 180_000): String = suspendCancellableCoroutine { espera ->
    espera.invokeOnCancellation { runCatching { servidor.close() } }
    Dispatchers.IO.asExecutor().execute { espera.resumeWith(runCatching { aceitarRetorno(servidor, estado, esperaMs) }) }
}

/** Ignora preconexão, favicon e o que mais não for o GET do retorno, dentro do mesmo prazo total. */
private fun aceitarRetorno(servidor: ServerSocket, estado: String, esperaMs: Long): String {
    val limite = System.nanoTime() + esperaMs * 1_000_000
    while (true) {
        val resta = (limite - System.nanoTime()) / 1_000_000
        if (resta <= 0)throw SocketTimeoutException()
        servidor.soTimeout = resta.toInt()
        servidor.accept().use { socket ->
            socket.soTimeout = 5000
            val partes = runCatching { socket.getInputStream().bufferedReader().readLine() }.getOrNull()?.split(" ").orEmpty()
            val uri = if (partes.size >= 2 && partes[0] == "GET")Uri.parse(partes[1]) else null
            if (uri?.path == "/auth/callback") {
                require(uri.getQueryParameter("state") == estado)
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\nVolte ao Tradutor PJ.".toByteArray())
                return codigoDoRetorno(uri.getQueryParameter("error"), uri.getQueryParameter("code"))
            }
            runCatching { socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()) }
        }
    }
}
internal const val CLIENTE_OAUTH_CODEX = "app_EMoamEEZ73f0CkXaXp7hrann"
internal const val ENDPOINT_AUTORIZACAO_OPENAI = "https://auth.openai.com/oauth/authorize"
internal const val ENDPOINT_TOKEN_OPENAI = "https://auth.openai.com/oauth/token"
internal val ESCOPOS_OAUTH_CODEX = listOf("openid", "profile", "email", "offline_access")
suspend fun loginCodex(abrir: (Uri) -> Unit): Credencial {
    val pkce = PkceUtil()
    val prova = pkce.gerarVerificador()
    val estado = pkce.gerarEstado()
    val desafio = pkce.criarDesafio(prova, PkceUtil.MetodoDesafio.S256)
    val volta = "http://localhost:1455/auth/callback"
    val servicoOAuth = ServicoOAuthHttp(CLIENTE_OAUTH_CODEX, ENDPOINT_TOKEN_OPENAI)
    ServerSocket(1455, 1, InetAddress.getByName("127.0.0.1")).use { servidor ->
        abrir(
            Uri.parse(ENDPOINT_AUTORIZACAO_OPENAI).buildUpon()
                .appendQueryParameter("client_id", CLIENTE_OAUTH_CODEX).appendQueryParameter("redirect_uri", volta)
                .appendQueryParameter("response_type", "code").appendQueryParameter("scope", ESCOPOS_OAUTH_CODEX.joinToString(" "))
                .appendQueryParameter("code_challenge", desafio).appendQueryParameter("code_challenge_method", PkceUtil.MetodoDesafio.S256.valor)
                .appendQueryParameter("state", estado).appendQueryParameter("codex_cli_simplified_flow", "true").build()
        )
        val codigo = esperarRetorno(servidor, estado)
        val resposta = try {
            servicoOAuth.trocarCodigo(codigo, prova, volta)
        } catch (e: ExcecaoOAuth) {
            throw (e.cause as? Falha) ?: e
        }
        val segundos = requireNotNull(resposta.expiresIn) { "expires_in ausente" }
        return Credencial(resposta.accessToken, System.currentTimeMillis() + segundos * 1000L, resposta.refreshToken)
    }
}
internal fun renovarCodex(
    refreshToken: String,
    agoraMs: Long = System.currentTimeMillis(),
    transporteForm: (url: String, body: String) -> String = { u, b -> http(u, body = b, form = true) }
): Credencial {
    val servicoOAuth = ServicoOAuthHttp(CLIENTE_OAUTH_CODEX, ENDPOINT_TOKEN_OPENAI, transporteForm)
    val resposta = try {
        kotlinx.coroutines.runBlocking { servicoOAuth.renovarToken(refreshToken) }
    } catch (e: ExcecaoOAuth) {
        throw (e.cause as? Falha) ?: e
    }
    val segundos = requireNotNull(resposta.expiresIn) { "expires_in ausente" }
    return Credencial(resposta.accessToken, agoraMs + segundos * 1000L, resposta.refreshToken ?: refreshToken)
}
internal fun obterOuRenovarToken(
    provedor: String,
    cofre: Cofre,
    renovar: (String) -> Credencial = { renovarCodex(it) }
): String {
    val srv = servico(provedor)
    cofre.sessoes.tokenParaUso(srv)?.let { return it }
    if (provedor == GPT) {
        val refresh = cofre.sessoes.refreshTokenParaUso(srv)
        if (refresh != null) {
            val credencial = try {
                renovar(refresh)
            } catch (e: Falha) {
                if (e.codigo == 400 || e.codigo == 401) {
                    cofre.sessoes.revogar(srv)
                    throw Falha(401)
                }
                throw e
            } catch (e: ExcecaoOAuth) {
                if (e.statusHttp == 400 || e.statusHttp == 401 || e.erro.codigo == "invalid_grant") {
                    cofre.sessoes.revogar(srv)
                    throw Falha(401)
                }
                throw e
            }
            cofre.sessoes.aplicarRenovacao(srv, credencial.token, credencial.validade, credencial.refreshToken)
            return cofre.sessoes.tokenParaUso(srv) ?: throw Falha(401)
        }
    }
    throw Falha(401)
}
fun verificarGoogle(token: String) {
    val email = JSONObject(http("https://www.googleapis.com/oauth2/v2/userinfo", token)).getString("email")
    if (email.substringBefore('@').lowercase() in setOf("agy-fael", "agy-shiny", "agy-tayne"))throw ContaExcluida()
}
fun interface Ia {
    fun gerar(texto: String, token: String): String
}
object Chat : Ia {
    override fun gerar(texto: String, token: String): String {
        val body = JSONObject().put("model", "gpt-5.4").put("stream", true).put("store", false)
            .put("instructions", "Você é o assistente do Tradutor PJ, focado em facilitar explicações financeiras para conversas de gerentes com clientes PJ. Baseie-se estritamente nos dados e fontes fornecidos; nunca invente números, taxas, alíquotas tributárias, regras fiscais, políticas ou marcas de banco. Responda apenas JSON válido em português brasileiro, sem texto fora do JSON.")
            .put("input", JSONArray().put(JSONObject().put("role", "user").put("content", texto)))
        return lerChat(http("https://chatgpt.com/backend-api/codex/responses", token, body.toString()))
    }
}
object Gemini : Ia {
    override fun gerar(texto: String, token: String): String {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", texto)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        return lerGemini(http("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent", token, body.toString()))
    }
}
fun gerar(pedido: String, provedor: String, cofre: Cofre, produto: String, opcoes: Opcoes = Opcoes()): String {
    val token = obterOuRenovarToken(provedor, cofre)
    if (provedor == GEM)verificarGoogle(token)
    return solicitar(pedido, produto, token, if (provedor == GPT)Chat else Gemini, opcoes) { indicesOficiais(produto, pedido) }
}
private val clienteOficial by lazy { ClienteSgs(TransporteSgs { url -> http(url) }) }

/** Não lança: indisponibilidade vira último valor com data ou aviso sem número. */
internal fun indicesOficiais(produto: String, pedido: String, cliente: ClienteSgs = clienteOficial): String = try {
    textoDosIndices(cliente.consultar(seriesPertinentes(produto, pedido)))
} catch (_: Exception) {
    "Aviso: índices oficiais indisponíveis. Nenhum valor foi inventado."
}

/** M64 · Único texto de escrita do pedido (H13). Cada palavra vai em todo envio: mantenha curto e suba as versões ao mudar. */
const val REGRAS_DE_ESCRITA = "Escrita dos textos que o cliente lê, da regra mais forte para a mais fraca: " +
    "comece pela resposta; " +
    "não escreva \"não é só X, é Y\"; " +
    "não feche parágrafo com lição ou frase de efeito; " +
    "não anuncie o que vem (\"vale ressaltar\", \"é importante destacar\", \"vamos entender\"); " +
    "não force grupos de três no texto (os 3 cenários pedidos continuam); " +
    "corte gerúndio de enfeite (\"garantindo\", \"proporcionando\"); " +
    "evite palavra inflada (\"crucial\", \"robusto\", \"solução completa\"); " +
    "não ligue frases com travessão; " +
    "prefira \"é\" e \"tem\" a \"representa\" e \"conta com\"; " +
    "diga quem faz; " +
    "não repita o que o cliente já sabe. " +
    "Estas regras mudam o jeito de dizer, nunca o conteúdo: mantenha números, datas, fontes, comparações, " +
    "grau de incerteza, riscos, citações e o aviso do rodapé, e não acrescente fato, mesmo conhecido."

fun solicitar(pedido: String, produto: String, token: String, ia: Ia, obterIndices: () -> String): String = solicitar(pedido, produto, token, ia, Opcoes(), obterIndices)
fun solicitar(pedido: String, produto: String, token: String, ia: Ia, opcoes: Opcoes, obterIndices: () -> String): String {
    val indices = obterIndices()
    val regra = if (produto in produtos) {
        "Regras de cálculo do produto: inclua resultado numérico em reais, arredondado a centavos. Para SAC × Price informe a parcela Price em resultado. Para consórcio inclua fundo de reserva e taxa de administração na parcela: valor*(1+(taxa+reserva)/100)/prazo. Para antecipação use desconto simples mensal: valor*(1-(taxa/100)*prazo). Para capital de giro use tabela Price. Confira a conta antes de responder."
    } else {
        "Criação de cenários PJ: inclua cenarios, um array determinístico com exatamente 3 objetos comparáveis e realistas para decisão empresarial, começando pelo cenário solicitado/base e seguido por duas alternativas úteis (por exemplo, maior folga no fluxo de caixa e menor custo total ou cenário conservador). Cada cenário deve conter nome claro, valor (reais), prazo (meses inteiro), taxa (percentual), formula explícita e calculo passo a passo com as premissas adotadas, coerentes com o contexto e os índices fornecidos."
    }
    val prompt = """
  |Modelo $modeloVersao, pedido $promptVersao. Prepare conteúdo de explicador financeiro para atendimento a clientes PJ em português brasileiro.
  |$regra
  |Didática da explicação financeira (campo explicacao): escreva traduzindo jargões financeiros e PJ (como taxa de administração, fundo de reserva, lance, amortização SAC/Price ou desconto simples) para linguagem cotidiana sem perder precisão técnica. Sem ordem nem molde fixos, o texto precisa responder: o que é a operação, como ela funciona no dia a dia da empresa e quanto pesa no caixa e no custo total, com exemplo numérico dos dados da simulação.
  |Riscos e limites (campo risco): apresente de forma objetiva e transparente os principais riscos, limitações e pontos de atenção (como variação de índices, ausência de garantia de contemplação, comprometimento de caixa e custos não incluídos na simulação, como tributos, seguros ou tarifas não informados), sem prometer ganho nem recomendar contratação.
  |$REGRAS_DE_ESCRITA
  |Guardrails: o gerente lê o texto junto com o cliente. Nunca invente fatos, números, taxas, alíquotas tributárias, regras fiscais, políticas ou marcas de banco; se algum dado não foi informado ou se um índice estiver indisponível, declare a premissa ou lacuna explicitamente, sugira perguntas objetivas para confirmar com o cliente e indique próximos passos práticos de conferência. Num ajuste, use exatamente os números das linhas campo = valor do pedido, novos ou constantes, repita os cenários constantes e nunca mude um número que não foi pedido.
  |Formato obrigatório (responda apenas JSON válido): use números JSON sem símbolos, valor em reais, prazo inteiro e percentuais em pontos percentuais (utilize zero para lance e reserva ausentes). Responda no formato legado com valor (reais), prazo (meses), taxa (percentual mensal ou administração total no consórcio), reserva, lance, explicacao, risco, fonte, formula, calculo e resultado; ou no envelope versionado ${PacoteHibrido.VERSAO} com pedido (atendimentoId, revisaoOrigem, idioma, modo), resposta (provedor, conteudo) e visual (html, css, js, recursos, dadosIniciais, controles, resultados, fontes, limites). No envelope, dadosIniciais deve conter o registro financeiro completo e resultado conferível.
    """.trimMargin()
    val fontes = listOf(FonteDado("Banco Central e índices oficiais", indices, java.time.LocalDate.now().toString()))
    val composto = ComposicaoPedido.compor(pedido, fontes, opcoes.maximoPedido)
    val completo = prompt + blocoDasRegras(opcoes.regras) + blocoDaAmostra(opcoes.amostra) + "\n" + composto
    val daAmostra = if (opcoes.amostra.isBlank()) null else conferirAmostra(opcoes.amostra, prompt + "\n" + composto, produto)
    val desfecho = Correcao.executar(
        ia.gerar(completo, token),
        { diagnosticar(it, produto) { o -> opcoes.conferir(o) ?: daAmostra?.invoke(o) } },
        // O reparo repete o pedido já autorizado e acrescenta só o diagnóstico, nunca a resposta recebida (M10).
        Reparador { ia.gerar(completo + "\n" + it, token) },
        System::currentTimeMillis,
        cancelado = opcoes.cancelado
    )
    val resposta = when (desfecho) {
        is Desfecho.Valido -> desfecho.original
        is Desfecho.AguardandoRevisao -> desfecho.reparo.also { opcoes.aoCorrigir(desfecho) }
        is Desfecho.Bloqueado -> throw RascunhoBloqueado(desfecho)
    }
    val leitura = PacoteHibrido.ler(resposta)
    val o = dadosDaResposta(leitura)
    o.put("indices", indices)
    if (leitura is PacoteHibrido.Leitura.Novo) {
        val v = leitura.pacote.getJSONObject("visual")
        o.put("visual", JSONObject().put("html", v.getString("html")).put("css", v.getString("css")).put("js", v.getString("js")).put("recursos", JSONObject(v.getJSONObject("recursos").toString())).put("controles", org.json.JSONArray(v.getJSONArray("controles").toString())))
    }
    return o.toString()
}
