package br.com.notefael.tradutorpj

import org.json.JSONObject

/** Resposta cortada, interrompida ou sem fim válido. Subtipo de IllegalArgumentException, como antes. */
internal class RespostaIncompleta(mensagem: String) : IllegalArgumentException(mensagem)

/** MotivoFalha normalizado de falha de provedor (M07.2). Não carrega o corpo da resposta. */
enum class MotivoFalha { CREDENCIAL, COTA, TERMOS, CONFIGURACAO, RECUSADA, CONEXAO, INCOMPLETA, OUTRO }

/** Ação permitida para cada motivo. Troca de provedor nunca é automática: o usuário escolhe. */
enum class Acao { DESATIVAR_PROVEDOR, CONFIGURAR, LOGIN_NOVAMENTE, OFERECER_TROCA, MOSTRAR_ERRO }

internal fun lerChat(eventos: String): String {
    val texto = StringBuilder()
    var terminou = false
    for (linha in eventos.lineSequence()) {
        if (!linha.startsWith("data:")) continue
        val dados = linha.substringAfter(':').trim()
        if (dados == "[DONE]") break
        val evento = JSONObject(dados)
        if (terminou) throw RespostaIncompleta("Evento após o encerramento")
        when (evento.getString("type")) {
            "response.output_text.delta" -> texto.append(evento.getString("delta"))
            "response.completed" -> terminou = evento.getJSONObject("response").getString("status") == "completed"
            "response.failed", "response.incomplete", "error", "response.refusal.delta" ->
                throw RespostaIncompleta("Resposta interrompida")
        }
        require(texto.length <= 1_000_000) { "Resposta grande demais" }
    }
    if (!terminou || texto.isBlank()) throw RespostaIncompleta("Resposta incompleta")
    return texto.toString()
}

internal fun lerGemini(dados: String): String {
    val resposta = JSONObject(dados)
    require(resposta.optJSONObject("promptFeedback")?.has("blockReason") != true) { "Pedido bloqueado pelo provedor" }
    val candidato = resposta.getJSONArray("candidates").getJSONObject(0)
    if (candidato.getString("finishReason") != "STOP") throw RespostaIncompleta("Resposta incompleta")
    val partes = candidato.getJSONObject("content").getJSONArray("parts")
    return buildString {
        for (i in 0 until partes.length()) {
            val parte = partes.getJSONObject(i)
            if (!parte.optBoolean("thought")) append(parte.getString("text"))
        }
        require(isNotBlank() && length <= 1_000_000)
    }
}

/**
 * Classifica o código HTTP e o corpo do erro. Termos do corpo vêm da documentação de troubleshooting do Gemini API
 * (403 PERMISSION_DENIED: projeto negado, cobrança, free tier, suspensão) e de D8 (violação de termos).
 * A correspondência é heurística: confirmar com corpos reais no teste autenticado (NOT_RUN).
 */
internal fun classificarFalha(codigo: Int, corpo: String = ""): MotivoFalha = when (codigo) {
    401 -> MotivoFalha.CREDENCIAL
    429 -> MotivoFalha.COTA
    403 -> when {
        contemAlgum(corpo, "Terms of Service", "violation", "denied access", "suspend") -> MotivoFalha.TERMOS
        contemAlgum(corpo, "billing", "FREE_TIER_VERIFICATION_REQUIRED", "SERVICE_DISABLED", "has not been used") -> MotivoFalha.CONFIGURACAO
        else -> MotivoFalha.RECUSADA
    }
    else -> MotivoFalha.OUTRO
}

private fun contemAlgum(texto: String, vararg termos: String) = termos.any { texto.contains(it, ignoreCase = true) }

internal fun motivoDe(erro: Throwable): MotivoFalha = when (erro) {
    is Falha -> classificarFalha(erro.codigo, erro.corpo)
    is RespostaIncompleta -> MotivoFalha.INCOMPLETA
    is java.io.IOException -> MotivoFalha.CONEXAO
    else -> MotivoFalha.OUTRO
}

/** Ação para o motivo. Recusa desconhecida (403 sem texto) desativa o provedor por precaução (D8). */
internal fun acaoPara(motivo: MotivoFalha): Acao = when (motivo) {
    MotivoFalha.TERMOS, MotivoFalha.RECUSADA -> Acao.DESATIVAR_PROVEDOR
    MotivoFalha.CONFIGURACAO -> Acao.CONFIGURAR
    MotivoFalha.CREDENCIAL -> Acao.LOGIN_NOVAMENTE
    MotivoFalha.COTA -> Acao.OFERECER_TROCA
    MotivoFalha.CONEXAO, MotivoFalha.INCOMPLETA, MotivoFalha.OUTRO -> Acao.MOSTRAR_ERRO
}

/**
 * Repetição automática só quando nenhum byte da resposta chegou (falha de conexão antes do status).
 * Cota, termos, credencial e resposta parcial exigem decisão do usuário, para não repetir pedido já processado.
 */
internal fun podeRepetir(motivo: MotivoFalha, recebeuResposta: Boolean): Boolean = motivo == MotivoFalha.CONEXAO && !recebeuResposta

/** E-mail de uma das contas excluídas por D8. */
internal class ContaExcluida : IllegalArgumentException("Conta não permitida")

/** O usuário ou o provedor negou o acesso na tela de login. Cancelar ou fechar não gera esta exceção. */
internal class LoginRecusado : Exception()

/** Lê o retorno OAuth: `access_denied` é recusa; retorno sem código continua sendo falha comum. */
internal fun codigoDoRetorno(erro: String?, codigo: String?): String {
    if (erro == "access_denied") throw LoginRecusado()
    return requireNotNull(codigo)
}

/** O que a tela de erro mostra. Cota e recusa não oferecem repetir o mesmo envio. */
internal enum class ErroGeracao(val tentarNovamente: Boolean) {
    COTA(false),
    LOGIN(true),
    PROVEDOR_DESATIVADO(false),
    CONFIGURACAO(true),
    CONTA_EXCLUIDA(false),
    SEM_CONEXAO(true),
    MONTAGEM(true);

    fun titulo(provedor: String) = when (this) {
        COTA -> "Cota esgotada"
        LOGIN -> "Conecte sua conta"
        PROVEDOR_DESATIVADO -> "$provedor indisponível"
        CONFIGURACAO -> "Falta configurar o acesso"
        CONTA_EXCLUIDA -> "Conta não permitida"
        SEM_CONEXAO -> "Sem conexão com a internet"
        MONTAGEM -> "Não consegui montar com segurança"
    }

    fun texto(provedor: String) = when (this) {
        COTA -> "A cota do $provedor acabou por agora. Escolha outro provedor ou abra um explicador salvo."
        LOGIN -> "Seu pedido foi preservado. Entre de novo para gerar."
        PROVEDOR_DESATIVADO -> "O $provedor recusou o acesso e foi desativado neste aparelho. Seu pedido foi preservado."
        CONFIGURACAO -> "O acesso ao $provedor precisa de configuração no projeto (API ativada ou cobrança). Ajuste e tente de novo."
        CONTA_EXCLUIDA -> "Esta conta não pode ser usada no Tradutor PJ. Entre com outra conta."
        SEM_CONEXAO -> "Não foi possível consultar os dados oficiais ou o provedor. Tente novamente quando houver conexão."
        MONTAGEM -> "A resposta está incompleta ou a conta não fechou com a memória de cálculo. Confira os valores e tente novamente."
    }
}

internal fun erroDeGeracao(erro: Throwable): ErroGeracao {
    if (erro is ContaExcluida) return ErroGeracao.CONTA_EXCLUIDA
    val motivo = motivoDe(erro)
    return when (acaoPara(motivo)) {
        Acao.OFERECER_TROCA -> ErroGeracao.COTA
        Acao.LOGIN_NOVAMENTE -> ErroGeracao.LOGIN
        Acao.DESATIVAR_PROVEDOR -> ErroGeracao.PROVEDOR_DESATIVADO
        Acao.CONFIGURAR -> ErroGeracao.CONFIGURACAO
        Acao.MOSTRAR_ERRO ->
            if (motivo == MotivoFalha.CONEXAO) ErroGeracao.SEM_CONEXAO else ErroGeracao.MONTAGEM
    }
}
