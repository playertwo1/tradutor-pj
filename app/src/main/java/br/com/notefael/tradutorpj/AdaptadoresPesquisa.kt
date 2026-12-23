package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

/*
 * M24–M28 · Adaptadores reais da jornada de pesquisa e revisão.
 * Nenhum roda sozinho: cada chamada nasce de um toque do gerente (pesquisar, atualizar, enviar ao revisor).
 * Sem fonte nova: só a API SGS que Ia.kt já usa e as séries de [SerieOficial]. Sem sessão ativa, o revisor não chama a rede.
 */

/** Transporte SGS já existente em Ia.kt: GET simples, sem redirecionamento, com limite de tamanho. */
internal val transporteSgsReal: TransporteSgs = TransporteSgs { url -> http(url) }

private val DATA_SGS_ADAPTADOR: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

/** O período que a extração anexa ao fim da consulta, como " 2020-2024". Sem ele, só o último ponto é lido. */
private val PERIODO_NA_CONSULTA = Regex("""(?:^|\s)((?:19|20)\d{2})-((?:19|20)\d{2})$""")

internal fun periodoDaConsulta(consulta: String): Intervalo? {
    val m = PERIODO_NA_CONSULTA.find(consulta.trim()) ?: return null
    val a = m.groupValues[1].toInt()
    val b = m.groupValues[2].toInt()
    return Intervalo(LocalDate.of(minOf(a, b), 1, 1), LocalDate.of(maxOf(a, b), 12, 31))
}

/** Lê os pontos do SGS. Corpo ou ponto ilegível vira falha: nenhum ponto é inventado. */
internal fun pontosDoSgs(corpo: String): List<Pair<LocalDate, BigDecimal>> {
    val lista = analisarSgs(corpo) ?: throw IOException("Resposta do SGS ilegível")
    return lista.map { ponto ->
        val data = runCatching { LocalDate.parse(ponto["data"].orEmpty(), DATA_SGS_ADAPTADOR) }.getOrNull()
        val valor = ponto["valor"]?.let(::lerDecimal)
        if (data == null || valor == null) throw IOException("Ponto do SGS ilegível")
        data to valor
    }
}

/**
 * M24 · Busca de fontes: as séries oficiais suportadas que a consulta cita, lidas no SGS.
 * Sem período na consulta lê só o último ponto; com período, lê o histórico dele (até hoje).
 * Uma série que falha derruba a questão inteira ("busca indisponível"): não há fonte parcial.
 * Série sem ponto no período volta sem cobertura, e a lacuna é dita pelo M24.3. Nada é projeção: o SGS traz dado observado.
 */
class BuscaSeriesSuportadas(
    private val transporte: TransporteSgs,
    private val hoje: () -> LocalDate = { LocalDate.now() }
) : BuscaPublica {
    override fun buscar(consulta: String): List<AchadoBruto> {
        val periodo = periodoDaConsulta(consulta)
            ?.let { Intervalo(it.inicio, minOf(it.fim, hoje())) }
            ?.takeIf { !it.fim.isBefore(it.inicio) }
        return seriesPertinentes("", consulta).map { achadoDaSerie(it, periodo) }
    }

    private fun achadoDaSerie(serie: SerieOficial, periodo: Intervalo?): AchadoBruto {
        val urls = if (periodo == null) listOf(urlUltimo(serie)) else urlsSgs(serie, periodo)
        val pontos = urls.flatMap { pontosDoSgs(transporte.obter(it)) }
        val primeiro = pontos.minOfOrNull { it.first }
        val ultimo = pontos.maxOfOrNull { it.first }
        return AchadoBruto(
            titulo = "${serie.rotulo} (SGS ${serie.codigo}) · ${serie.orgao}",
            url = "https://api.bcb.gov.br/dados/serie/bcdata.sgs.${serie.codigo}/dados",
            publicadaEm = ultimo,
            cobertura = if (primeiro != null && ultimo != null) Intervalo(primeiro, ultimo) else null
        )
    }
}

/** Texto enviado ao revisor: a cópia mínima da proposta e o formato exato da resposta. Nada do texto do explicador. */
internal fun instrucaoRevisor(copia: String): String = """
    |Revise tecnicamente a cópia mínima abaixo: fórmulas, premissas, cenários, fontes e números.
    |Verifique consistência matemática (incluindo periodicidade de taxas e casos-limite), clareza e completude das premissas dos cenários, e aderência estrita às fontes citadas. Aponte qualquer número, taxa ou regra sem respaldo na cópia, sem inventar fontes, alíquotas nem valores.
    |Escreva resumo, achado e justificativa em português brasileiro claro, objetivo e acionável para o gerente PJ.
    |Responda somente JSON válido, em português brasileiro, com: resumo (texto), posicao ("MANTEM", "RETIRA" ou "INCONCLUSIVO") e achados (lista).
    |Cada achado tem: id (texto único), gravidade ("CRITICO", "ALTO", "MEDIO", "BAIXO" ou "INFORMATIVO"), achado, justificativa, referencia e diferenca (objeto com campo, antes e depois, ou null).
    |Cópia:
    |$copia
""".trimMargin()

/** Lê a resposta do revisor. Formato errado, achado repetido ou gravidade desconhecida viram falha: nada é aproveitado. */
internal fun respostaDoRevisor(texto: String): RespostaRevisor {
    val o = JSONObject(texto)
    val resumo = o.getString("resumo").trim()
    require(resumo.isNotEmpty()) { "Resumo vazio" }
    val posicao = Posicao.valueOf(o.optString("posicao", Posicao.INCONCLUSIVO.name))
    val lista = o.optJSONArray("achados") ?: JSONArray()
    val achados = (0 until lista.length()).map { achadoDoRevisor(lista.getJSONObject(it)) }
    require(achados.map { it.id }.toSet().size == achados.size) { "Achado com identificador repetido" }
    return RespostaRevisor(resumo, achados, posicao)
}

private fun achadoDoRevisor(o: JSONObject): AchadoAuditoria {
    val diferenca = o.optJSONObject("diferenca")
    return AchadoAuditoria(
        id = o.getString("id"),
        gravidade = Gravidade.valueOf(o.getString("gravidade")),
        achado = o.getString("achado"),
        justificativa = o.getString("justificativa"),
        referencia = o.getString("referencia"),
        diferenca = diferenca?.let { Mudanca(it.getString("campo"), it.getString("antes"), it.getString("depois")) }
    )
}

/**
 * M27 · Liga o revisor ao contrato [Ia] existente (Chat ou Gemini). A chamada só acontece quando o gerente pediu
 * (a proposta vem de `autorizar()`, de uso único) e há token de sessão ativa: sem token, falha 401 antes de qualquer rede.
 * Conta excluída vira 403. [tokenDo], [chamarIa] e [verificarConta] são as costuras que os testes trocam.
 */
internal fun revisorPelaIa(
    tokenDo: (String) -> String?,
    chamarIa: (provedor: String, texto: String, token: String) -> String = { provedor, texto, token ->
        if (provedor == GPT) Chat.gerar(texto, token) else Gemini.gerar(texto, token)
    },
    verificarConta: (provedor: String, token: String) -> Unit = { provedor, token ->
        if (provedor == GEM) verificarGoogle(token)
    }
): Revisor = Revisor { provedor, copia ->
    val token = tokenDo(provedor)?.takeIf { it.isNotBlank() } ?: throw Falha(401)
    try {
        verificarConta(provedor, token)
    } catch (_: ContaExcluida) {
        throw Falha(403)
    }
    respostaDoRevisor(chamarIa(provedor, instrucaoRevisor(copia), token))
}

/** Revisor ligado ao cofre desta instalação. Renova token expirado no momento do envio. */
fun revisorDoCofre(cofre: Cofre): Revisor = revisorDoCofre(cofre, renovar = ::renovarCodex)

internal fun revisorDoCofre(
    cofre: Cofre,
    renovar: (String) -> Credencial,
    chamarIa: (provedor: String, texto: String, token: String) -> String = { provedor, texto, token ->
        if (provedor == GPT) Chat.gerar(texto, token) else Gemini.gerar(texto, token)
    },
    verificarConta: (provedor: String, token: String) -> Unit = { provedor, token ->
        if (provedor == GEM) verificarGoogle(token)
    }
): Revisor = revisorPelaIa(
    tokenDo = { provedor -> obterOuRenovarToken(provedor, cofre, renovar) },
    chamarIa = chamarIa,
    verificarConta = verificarConta
)
