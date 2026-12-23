package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.time.DayOfWeek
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
 * Série que falha não apaga as lidas: sai [BuscaParcial], que a cita como não consultada. Se todas falharem, a busca falha.
 * Série sem ponto no período volta sem cobertura, e a lacuna é dita pelo M24.3. Nada é projeção: o SGS traz dado observado,
 * e ponto com data depois de hoje (a meta Selic vem até a próxima reunião) não entra.
 */
class BuscaSeriesSuportadas(
    private val transporte: TransporteSgs,
    private val hoje: () -> LocalDate = { LocalDate.now() }
) : BuscaPublica {
    override fun buscar(consulta: String): List<AchadoBruto> {
        val periodo = periodoDaConsulta(consulta)
            ?.let { Intervalo(it.inicio, minOf(it.fim, hoje())) }
            ?.takeIf { !it.fim.isBefore(it.inicio) }
        val lidas = mutableListOf<AchadoBruto>()
        val falhas = mutableListOf<SerieOficial>()
        for (serie in seriesPertinentes("", consulta)) {
            try {
                lidas += achadoDaSerie(serie, periodo)
            } catch (_: Exception) {
                falhas += serie
            }
        }
        if (falhas.isEmpty()) return lidas
        if (lidas.isEmpty()) throw IOException("Nenhuma série do SGS foi lida")
        throw BuscaParcial(lidas, falhas)
    }

    /** O SGS responde 404 "Value(s) not found" quando a janela não tem ponto: é ausência de dado, não falha. */
    private fun ler(url: String): List<Pair<LocalDate, BigDecimal>> = try {
        pontosDoSgs(transporte.obter(url))
    } catch (e: Falha) {
        if (e.codigo == 404 && "Value(s) not found" in e.corpo) emptyList() else throw e
    }

    private fun lerUltimo(serie: SerieOficial, dia: LocalDate): List<Pair<LocalDate, BigDecimal>> {
        val curto = try {
            ler(urlUltimo(serie))
        } catch (e: Exception) {
            if (!semCorpoDoSgs(e)) throw e
            null
        }
        if (curto != null && curto.none { it.first.isAfter(dia) }) return curto
        return ler(urlRecente(serie, dia)).takeLast(1)
    }

    private fun achadoDaSerie(serie: SerieOficial, periodo: Intervalo?): AchadoBruto {
        val dia = hoje()
        val lidos = if (periodo == null) lerUltimo(serie, dia) else urlsSgs(serie, periodo).flatMap(::ler)
        val pontos = lidos.filter { !it.first.isAfter(dia) }.sortedBy { it.first }
        val primeiro = pontos.firstOrNull()?.first
        val ultimo = pontos.lastOrNull()?.first
        return AchadoBruto(
            titulo = "${serie.rotulo} (SGS ${serie.codigo}) · ${serie.orgao}",
            url = "https://api.bcb.gov.br/dados/serie/bcdata.sgs.${serie.codigo}/dados",
            publicadaEm = ultimo,
            cobertura = if (primeiro != null && ultimo != null) cobertura(serie, primeiro, ultimo, periodo, dia) else null,
            serie = serie,
            pontos = pontos
        )
    }

    private fun cobertura(serie: SerieOficial, primeiro: LocalDate, ultimo: LocalDate, periodo: Intervalo?, dia: LocalDate): Intervalo {
        // O ponto mensal vem datado no dia 1 e vale pelo mês inteiro.
        if (serie.periodicidade == PeriodicidadeSerie.MENSAL) {
            return Intervalo(primeiro, minOf(ultimo.withDayOfMonth(ultimo.lengthOfMonth()), dia))
        }
        // O CDI só sai em dia útil: fim de semana e 1º de janeiro nas pontas do período não são lacuna.
        if (serie != SerieOficial.CDI || periodo == null) return Intervalo(primeiro, ultimo)
        fun semPublicacao(de: LocalDate, ate: LocalDate) = generateSequence(de) { it.plusDays(1) }.takeWhile { !it.isAfter(ate) }
            .all { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY || it.dayOfYear == 1 }
        return Intervalo(
            if (semPublicacao(periodo.inicio, primeiro.minusDays(1))) minOf(periodo.inicio, primeiro) else primeiro,
            if (semPublicacao(ultimo.plusDays(1), periodo.fim)) maxOf(periodo.fim, ultimo) else ultimo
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
