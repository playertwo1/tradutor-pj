package br.com.notefael.tradutorpj

import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/*
 * M18 · Revisar, aprovar e congelar (D7, H2, H3).
 * A tela e a Biblioteca só aplicam o que estas funções decidem.
 * M18.1: o autor decidiu que inconsistência continua sem liberação manual. A regra é `podeAprovar`.
 */

enum class OrigemAcesso { INICIO, HISTORICO, IMPORTACAO, BIBLIOTECA }

private val ROTAS_DE_SAIDA = setOf("Apresentar", "Compartilhar", "Compartilhar com o cliente", "Exportar")

/**
 * Rascunho, de qualquer entrada, cai em Revisar. Aprovado no Início segue o atalho do cartão.
 * Histórico e importação não apresentam: a importação chega como rascunho e o histórico só reabre a revisão.
 */
fun telaDeAcesso(origem: OrigemAcesso, aprovada: Boolean, pedido: String): String {
    if (!aprovada) return "Revisar"
    return when (origem) {
        OrigemAcesso.INICIO -> destinoDoCartao(true, pedido)
        OrigemAcesso.HISTORICO, OrigemAcesso.IMPORTACAO -> "Revisar"
        OrigemAcesso.BIBLIOTECA -> if (pedido == "Detalhe") "Detalhe" else "Revisar"
    }
}

/** D7: apresentar, compartilhar e exportar ao cliente exigem aprovado. */
fun podeExportarOuApresentar(aprovada: Boolean, rota: String): Boolean = aprovada && rota in ROTAS_DE_SAIDA

/** HTML que o leitor abre. Aprovado ausente não é regenerado. */
fun documentoDeAbertura(reabertura: ReaberturaAcervo): String? = when (reabertura) {
    is ReaberturaAcervo.Congelado -> reabertura.html
    is ReaberturaAcervo.Rascunho -> reabertura.html
    ReaberturaAcervo.ArquivoAusente -> null
}

data class Congelamento(val ficha: Ficha, val html: String)

/**
 * Congela o que estava na tela: dados capturados da WebView, prompt e modelo do rascunho
 * (as versões técnicas gravadas na geração), recursos visuais e a data da aprovação.
 * A ficha de origem não muda. O HTML é o desta geração; a reabertura lê o arquivo, não o modelo novo.
 */
fun congelar(origem: Ficha, dadosCapturados: String, agora: Long): Congelamento {
    val dados = comVisualPreservado(origem.dados, dadosCapturados)
    val ficha = origem.copy(dados = dados, data = agora, prompt = origem.prompt, modelo = origem.modelo, aprovada = true)
    val revisaoCaso = validarEstudoCasoParaAprovacao(ficha)
    require(revisaoCaso.aprovado) {
        "Aprovação bloqueada para estudo de caso: ${revisaoCaso.achados.joinToString("; ") { it.mensagem }}"
    }
    return Congelamento(ficha, htmlParaLeitor(ficha))
}

/**
 * Mudança de conteúdo num aprovado vira outro rascunho (novo id, versão seguinte).
 * JSON equivalente, ou um rascunho, não cria cópia. A origem não é alterada.
 */
fun rascunhoDaAlteracao(origem: Ficha, dadosCapturados: String, agora: Long, novoId: String): Ficha? {
    if (!origem.aprovada || webViewJsonEquivalente(origem.dadosDoLeitor(), dadosCapturados)) return null
    return origem.copy(
        id = novoId,
        versao = origem.versao + 1,
        dados = comVisualPreservado(origem.dados, dadosCapturados),
        data = agora,
        aprovada = false
    )
}

/** Um toque entra. O segundo, enquanto o primeiro não liberar, não entra. */
class GuardaReentrada(private val aoMudar: ((Boolean) -> Unit)? = null) {
    private val dentro = AtomicBoolean(false)
    fun entrar(): Boolean {
        val entrou = dentro.compareAndSet(false, true)
        if (entrou) aoMudar?.invoke(true)
        return entrou
    }
    fun liberar() {
        if (dentro.getAndSet(false)) aoMudar?.invoke(false)
    }
    fun ocupada(): Boolean = dentro.get()
}

fun nomeTemp(id: String) = "$id.html.parte"

sealed class ResultadoAprovacao {
    data class Gravou(val ficha: Ficha) : ResultadoAprovacao()
    data class Falhou(val etapa: String) : ResultadoAprovacao()
}

/**
 * Ordem: HTML temporário, Room, renomear para o arquivo final.
 * Falha no Room apaga o temporário e não marca aprovado. Falha ao renomear reverte o Room.
 * Se o processo cair no meio, [decidirRecuperacao] completa ou descarta na abertura.
 */
fun executarAprovacao(
    ficha: Ficha,
    html: String,
    escreverTemp: (String) -> Unit,
    gravarRoom: (Ficha) -> Unit,
    promover: () -> Unit,
    apagarTemp: () -> Unit,
    reverterRoom: () -> Unit
): ResultadoAprovacao {
    if (!ficha.aprovada || html.isBlank()) return ResultadoAprovacao.Falhou("rascunho")
    if (!validarEstudoCasoParaAprovacao(ficha).aprovado) return ResultadoAprovacao.Falhou("estudo-caso")
    try {
        escreverTemp(html)
    } catch (e: Exception) {
        runCatching { apagarTemp() }
        return ResultadoAprovacao.Falhou("arquivo")
    }
    try {
        gravarRoom(ficha)
    } catch (e: Exception) {
        runCatching { apagarTemp() }
        return ResultadoAprovacao.Falhou("room")
    }
    try {
        promover()
    } catch (e: Exception) {
        val reverteu = runCatching { reverterRoom() }.isSuccess
        if (reverteu) runCatching { apagarTemp() }
        return ResultadoAprovacao.Falhou(if (reverteu) "arquivo-final" else "recuperar")
    }
    return ResultadoAprovacao.Gravou(ficha)
}

enum class Recuperacao { PROMOVER_TEMP, APAGAR_TEMP, USAR_FINAL, AUSENTE, RASCUNHO }

/** Aprovado sem arquivo final e com temporário recupera. Rascunho com temporário descarta. Sem os dois, não regenera. */
fun decidirRecuperacao(aprovada: Boolean, temFinal: Boolean, temTemp: Boolean): Recuperacao = when {
    !aprovada && temTemp -> Recuperacao.APAGAR_TEMP
    !aprovada -> Recuperacao.RASCUNHO
    temFinal -> Recuperacao.USAR_FINAL
    temTemp -> Recuperacao.PROMOVER_TEMP
    else -> Recuperacao.AUSENTE
}

/** Há aprovado no Room sem o HTML congelado e sem temporário para recuperar. A gravação não pode terminar assim. */
fun falsoAprovado(aprovadaNoRoom: Boolean, htmlFinal: String?, htmlTemp: String?, htmlEsperado: String): Boolean {
    if (!aprovadaNoRoom) return false
    if (htmlFinal == htmlEsperado) return false
    if (htmlFinal == null && htmlTemp == htmlEsperado) return false
    return true
}

data class PainelRevisao(
    val ativa: String,
    val comparacao: String,
    val memoria: String,
    val fontes: String,
    val riscos: String
)

/** Textos da tela Revisar. A linha ativa e a comparação vêm do histórico; memória, fontes e riscos vêm do registro. */
fun painelDaRevisao(dados: String, linhas: List<LinhaHistorico>, diferencas: List<ValorAlterado>): PainelRevisao {
    val o = registroVisivel(dados)
    val ativaLinha = linhas.lastOrNull { it.atual } ?: linhas.maxByOrNull { it.numero }
    val ativa = if (ativaLinha == null) {
        "Sem revisão registrada."
    } else {
        "Revisão ${ativaLinha.numero} · ${ativaLinha.data} · ${ativaLinha.motivo}" + if (ativaLinha.aprovada) " · Aprovada" else " · Rascunho"
    }
    val comparacao = when {
        linhas.size < 2 -> "Sem revisão anterior."
        diferencas.isEmpty() -> "Nenhum valor mudou em relação à anterior."
        else -> diferencas.joinToString("\n") { "${it.campo}: ${it.antes} → ${it.depois}" }
    }
    fun campo(vararg chaves: String) = chaves.map { o.optString(it) }.filter { it.isNotBlank() }.joinToString(" · ")
    return PainelRevisao(
        ativa = ativa,
        comparacao = comparacao,
        memoria = campo("formula", "calculo").ifBlank { "Sem memória de cálculo." },
        fontes = campo("fonte", "indices").ifBlank { "Sem fonte registrada." },
        riscos = o.optString("risco").ifBlank { "Sem risco registrado." }
    )
}

private fun registroVisivel(dados: String): JSONObject {
    val raiz = runCatching { JSONObject(dados) }.getOrNull() ?: return JSONObject()
    return raiz.optJSONObject("visual")?.optJSONObject("dadosIniciais") ?: raiz
}
