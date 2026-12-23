package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit

/**
 * Quatro séries do SGS usadas como premissa oficial (M16.1).
 * A URL de cada ficha está em [ficha]. CDI (12) e TR (226) não têm conjunto no
 * portal de dados abertos; a ficha é a tela de metadados do próprio SGS.
 */
enum class SerieOficial(
    val codigo: Int,
    val rotulo: String,
    val nomeOficial: String,
    val unidade: String,
    val periodicidade: PeriodicidadeSerie,
    val orgao: String,
    val significado: String,
    val ficha: String
) {
    SELIC(
        432,
        "Selic",
        "Taxa de juros - Meta Selic definida pelo Copom",
        "% a.a.",
        PeriodicidadeSerie.DIARIA,
        "Banco Central do Brasil (Copom)",
        "Meta da Selic, em percentual ao ano. A série repete o percentual a cada dia e a data pode estar à frente: vale até a véspera da reunião seguinte.",
        "https://dadosabertos.bcb.gov.br/dataset/432-taxa-de-juros---meta-selic-definida-pelo-copom"
    ),
    CDI(
        12,
        "CDI",
        "Taxa de juros - CDI",
        "% a.d.",
        PeriodicidadeSerie.DIARIA,
        "Banco Central do Brasil (SGS; apuração Cetip/B3)",
        "Taxa diária dos depósitos interfinanceiros de um dia, em percentual ao dia.",
        "https://www3.bcb.gov.br/sgspub/consultarmetadados/consultarMetadadosSeries.do?method=consultarMetadadosSeriesInternet&hdOidSerieSelecionada=12"
    ),
    IPCA(
        433,
        "IPCA",
        "Índice nacional de preços ao consumidor-amplo (IPCA)",
        "% a.m.",
        PeriodicidadeSerie.MENSAL,
        "IBGE, redistribuído pelo Banco Central do Brasil (SGS)",
        "Variação mensal do IPCA, em percentual. Não é o número-índice. O SGS grava o dia 1 do mês de referência.",
        "https://www4.bcb.gov.br/pec/series/port/metadados/mg41Bp.htm"
    ),
    TR(
        226,
        "TR",
        "Taxa referencial (TR)",
        "% a.m.",
        PeriodicidadeSerie.DIARIA,
        "Banco Central do Brasil",
        "Taxa referencial do mês que começa na data de referência, em percentual. Sai um valor por dia útil, com data de fim cerca de um mês depois.",
        "https://www3.bcb.gov.br/sgspub/consultarmetadados/consultarMetadadosSeries.do?method=consultarMetadadosSeriesInternet&hdOidSerieSelecionada=226"
    )
}

/** Atraso além do qual a última observação deixa de ser a vigente. Data de hoje ou futura não defasa. */
enum class PeriodicidadeSerie(val atrasoMaximoDias: Long) {
    DIARIA(7),
    MENSAL(50)
}

fun serieDefasada(serie: SerieOficial, referencia: LocalDate, hoje: LocalDate): Boolean {
    if (!referencia.isBefore(hoje)) return false
    return ChronoUnit.DAYS.between(referencia, hoje) > serie.periodicidade.atrasoMaximoDias
}

/**
 * URL do último ponto. Só entra o código numérico da série: nenhum texto de atendimento.
 */
fun urlUltimo(serie: SerieOficial): String = "https://api.bcb.gov.br/dados/serie/bcdata.sgs.${serie.codigo}/dados/ultimos/1?formato=json"

/**
 * Últimos dias até [hoje], para quando [urlUltimo] não serve: o SGS às vezes responde 304 sem corpo a quem não tem cópia,
 * e a meta Selic vem com data até a próxima reunião do Copom (visto em 23/12/2026).
 */
fun urlRecente(serie: SerieOficial, hoje: LocalDate): String {
    val dias = if (serie.periodicidade == PeriodicidadeSerie.MENSAL) 100L else 15L
    return "https://api.bcb.gov.br/dados/serie/bcdata.sgs.${serie.codigo}/dados?formato=json" +
        "&dataInicial=${hoje.minusDays(dias).format(DATA_SGS)}&dataFinal=${hoje.format(DATA_SGS)}"
}

internal fun semCorpoDoSgs(e: Exception) = e is Falha && e.codigo == 304

/** Transporte da consulta. Implementação real fica de fora; o teste injeta a resposta ou a falha. */
fun interface TransporteSgs {
    fun obter(url: String): String
}

data class LeituraOficial(
    val valor: BigDecimal,
    val orgao: String,
    val serie: SerieOficial,
    val dataReferencia: LocalDate,
    val dataObtencao: LocalDate,
    /** Janela da TR. Ausente em Selic, CDI e IPCA. */
    val dataFim: LocalDate? = null
)

sealed class ResultadoIndice {
    abstract val serie: SerieOficial

    data class Confirmado(val leitura: LeituraOficial) : ResultadoIndice() {
        override val serie: SerieOficial get() = leitura.serie
    }

    /** O órgão respondeu, mas a data de referência passou do atraso da periodicidade. O valor não é reescrito. */
    data class Defasado(val leitura: LeituraOficial) : ResultadoIndice() {
        override val serie: SerieOficial get() = leitura.serie
    }

    /** A consulta nova falhou. [leitura] é a última que o órgão de fato devolveu, com as datas daquela obtenção; [defasado] é a idade dela no dia desta consulta. */
    data class UltimoConfirmado(val leitura: LeituraOficial, val defasado: Boolean = false) : ResultadoIndice() {
        override val serie: SerieOficial get() = leitura.serie
    }

    data class Falha(override val serie: SerieOficial, val motivo: FalhaConsulta) : ResultadoIndice()
}

enum class FalhaConsulta { RESPOSTA_VAZIA, INDISPONIVEL, ILEGIVEL }

/**
 * Entrada do gerente, hipótese e dado oficial não se misturam (M16.3).
 * Só [DadoOficial] carrega leitura do SGS.
 */
sealed class Premissa {
    data class EntradaGerente(val descricao: String) : Premissa()
    data class Hipotese(val descricao: String) : Premissa()
    data class DadoOficial(val leitura: LeituraOficial) : Premissa()
}

/**
 * Consulta só as séries pedidas. Não recebe texto do atendimento.
 * Indisponibilidade devolve o último valor já lido, com a data original, ou [FalhaConsulta.INDISPONIVEL].
 * Resposta vazia ou ilegível não reaproveita valor: falha explícita, sem número inventado.
 */
class ClienteSgs(
    private val transporte: TransporteSgs,
    private val hoje: () -> LocalDate = { LocalDate.now() }
) {
    private val confirmados = LinkedHashMap<Int, LeituraOficial>()

    fun consultar(pedidas: List<SerieOficial>): List<ResultadoIndice> = synchronized(this) {
        pedidas.map { consultarUma(it) }
    }

    private fun obterUltimo(serie: SerieOficial): String {
        val corpo = try {
            transporte.obter(urlUltimo(serie))
        } catch (e: Exception) {
            if (!semCorpoDoSgs(e)) throw e
            return transporte.obter(urlRecente(serie, hoje()))
        }
        val futuro = analisarSgs(corpo)?.lastOrNull()?.get("data")?.let(::lerData)?.isAfter(hoje()) == true
        return if (futuro) transporte.obter(urlRecente(serie, hoje())) else corpo
    }

    private fun consultarUma(serie: SerieOficial): ResultadoIndice {
        val corpo = try {
            obterUltimo(serie)
        } catch (_: Exception) {
            return confirmados[serie.codigo]?.let { ResultadoIndice.UltimoConfirmado(it, serieDefasada(serie, it.dataReferencia, hoje())) }
                ?: ResultadoIndice.Falha(serie, FalhaConsulta.INDISPONIVEL)
        }
        val pontos = analisarSgs(corpo) ?: return ResultadoIndice.Falha(serie, FalhaConsulta.ILEGIVEL)
        if (pontos.isEmpty()) return ResultadoIndice.Falha(serie, FalhaConsulta.RESPOSTA_VAZIA)
        val ultimo = pontos.lastOrNull { p -> lerData(p["data"])?.isAfter(hoje()) != true }
            ?: return ResultadoIndice.Falha(serie, FalhaConsulta.RESPOSTA_VAZIA)
        val referencia = lerData(ultimo["data"])
        val valor = ultimo["valor"]?.let(::lerDecimal)
        val fim = if ("dataFim" in ultimo) lerData(ultimo["dataFim"]) else null
        if (referencia == null || valor == null || ("dataFim" in ultimo && fim == null)) {
            return ResultadoIndice.Falha(serie, FalhaConsulta.ILEGIVEL)
        }
        val leitura = LeituraOficial(valor, serie.orgao, serie, referencia, hoje(), fim)
        confirmados[serie.codigo] = leitura
        return if (serieDefasada(serie, referencia, leitura.dataObtencao)) {
            ResultadoIndice.Defasado(leitura)
        } else {
            ResultadoIndice.Confirmado(leitura)
        }
    }
}

/** Casas do resultado de [converterTaxaComposta]. O valor publicado pelo SGS não passa por este arredondamento. */
const val CASAS_TAXA_CONVERTIDA = 6

enum class BaseTaxa(val periodosNoAno: Int) { ANUAL(1), MENSAL(12) }

/**
 * Converte pontos percentuais por juros compostos. Não é regra de três.
 * Anual → mensal: ((1 + i/100) ^ (1/12) − 1) × 100.
 * Mensal → anual: ((1 + i/100) ^ 12 − 1) × 100.
 * O resultado sai em [ARREDONDAMENTO_CONFERENCIA] (HALF_UP, o mesmo da conferência de centavos) com [CASAS_TAXA_CONVERTIDA] casas.
 * Valor em reais continua em [arredondarCentavos]: 2 casas, o mesmo modo. Esta função não mexe em dinheiro.
 * 12,00% a.a. vira 0,948879% a.m. A volta desse número já arredondado é 11,999996% a.a.
 * (a 6ª casa corta 0,000004 ponto). Dividir 12 por 12 daria 1,00 e está errado.
 * Não converte taxa ao dia útil (base 252). O CDI em % a.d. não entra aqui.
 * Exige 1 + i > 0.
 */
fun converterTaxaComposta(pontosPercentuais: BigDecimal, de: BaseTaxa, para: BaseTaxa): BigDecimal {
    val i = pontosPercentuais.movePointLeft(2).toDouble()
    require(i > -1.0) { "Taxa composta exige fator positivo" }
    if (de == para) return pontosPercentuais.setScale(CASAS_TAXA_CONVERTIDA, ARREDONDAMENTO_CONFERENCIA)
    val expoente = de.periodosNoAno.toDouble() / para.periodosNoAno
    val fator = Math.pow(1.0 + i, expoente) - 1.0
    return BigDecimal(fator).movePointRight(2).setScale(CASAS_TAXA_CONVERTIDA, ARREDONDAMENTO_CONFERENCIA)
}

fun anualParaMensal(pontosAoAno: BigDecimal): BigDecimal = converterTaxaComposta(pontosAoAno, BaseTaxa.ANUAL, BaseTaxa.MENSAL)

fun mensalParaAnual(pontosAoMes: BigDecimal): BigDecimal = converterTaxaComposta(pontosAoMes, BaseTaxa.MENSAL, BaseTaxa.ANUAL)

private val DATA_SGS: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT)

private fun lerData(texto: String?): LocalDate? {
    if (texto.isNullOrBlank()) return null
    return try {
        LocalDate.parse(texto, DATA_SGS)
    } catch (_: DateTimeParseException) {
        null
    }
}

/** Aceita "13.75" e "13,75". Ponto e vírgula juntos são ambíguos e não viram número. */
internal fun lerDecimal(bruto: String): BigDecimal? {
    val texto = bruto.trim()
    if (texto.isEmpty() || texto == "-" || texto == "+") return null
    val negativo = texto.startsWith('-')
    val corpo = if (negativo || texto.startsWith('+')) texto.drop(1) else texto
    if ('.' in corpo && ',' in corpo) return null
    val normal = corpo.replace(',', '.')
    if (!normal.matches(Regex("\\d+(\\.\\d+)?"))) return null
    val numero = BigDecimal(normal)
    return if (negativo) numero.negate() else numero
}

/**
 * Lê o JSON mínimo do SGS: array de objetos com textos entre aspas.
 * Devolve lista vazia para `[]`, ou null se o corpo não for esse formato.
 */
internal fun analisarSgs(corpo: String): List<Map<String, String>>? {
    val texto = corpo.trim().removePrefix("\uFEFF")
    if (texto.length < 2 || texto.first() != '[' || texto.last() != ']') return null
    var i = 1

    fun skip() {
        while (i < texto.length && texto[i].isWhitespace()) i++
    }

    fun lerTexto(): String? {
        if (i >= texto.length || texto[i] != '"') return null
        i++
        val saida = StringBuilder()
        while (i < texto.length) {
            val c = texto[i]
            if (c == '\\') return null
            if (c == '"') {
                i++
                return saida.toString()
            }
            saida.append(c)
            i++
        }
        return null
    }

    skip()
    if (i < texto.length && texto[i] == ']') return emptyList()
    val pontos = mutableListOf<Map<String, String>>()
    while (i < texto.length) {
        skip()
        if (i < texto.length && texto[i] == ']') break
        if (i >= texto.length || texto[i] != '{') return null
        i++
        val mapa = LinkedHashMap<String, String>()
        while (true) {
            skip()
            if (i < texto.length && texto[i] == '}') {
                i++
                break
            }
            val chave = lerTexto() ?: return null
            skip()
            if (i >= texto.length || texto[i] != ':') return null
            i++
            skip()
            val valor = lerTexto() ?: return null
            mapa[chave] = valor
            skip()
            when {
                i < texto.length && texto[i] == ',' -> i++
                i < texto.length && texto[i] == '}' -> {
                    i++
                    break
                }
                else -> return null
            }
        }
        pontos += mapa
        skip()
        when {
            i < texto.length && texto[i] == ',' -> i++
            i < texto.length && texto[i] == ']' -> break
            else -> return null
        }
    }
    return pontos
}

/**
 * Séries da premissa, não as quatro em toda geração.
 * Consórcio cita a TR. SAC × Price cita Selic e IPCA. Giro e antecipação citam o CDI.
 * Nome ou "SGS" + código no texto entram também. Sem premissa pertinente, a lista fica vazia.
 */
fun seriesDoProduto(produto: String): List<SerieOficial> = when (produto) {
    "Consórcio" -> listOf(SerieOficial.TR)
    "SAC × Price" -> listOf(SerieOficial.SELIC, SerieOficial.IPCA)
    "Capital de giro", "Antecipação" -> listOf(SerieOficial.CDI)
    else -> emptyList()
}

fun seriesPertinentes(produto: String, pedido: String): List<SerieOficial> {
    val texto = "$produto\n$pedido"
    val citadas = SerieOficial.entries.filter { serieCitada(texto, it) }
    val escolhidas = (seriesDoProduto(produto) + citadas).toSet()
    return SerieOficial.entries.filter { it in escolhidas }
}

private fun serieCitada(texto: String, serie: SerieOficial): Boolean {
    val nome = Regex("(?i)(?<!\\p{L})${Regex.escape(serie.rotulo)}(?!\\p{L})")
    val codigo = Regex("(?i)sgs\\s*${serie.codigo}(?!\\d)")
    return nome.containsMatchIn(texto) || codigo.containsMatchIn(texto)
}

private val DATA_TEXTO: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

/** Texto enviado à geração. Falha não traz número. Indisponibilidade com histórico traz o valor e as datas originais. */
fun textoDosIndices(resultados: List<ResultadoIndice>): String {
    if (resultados.isEmpty()) return "Aviso: nenhuma série oficial pertinente a esta premissa. Nenhum índice foi consultado."
    return resultados.joinToString(" · ") { textoIndice(it) }
}

fun textoIndice(resultado: ResultadoIndice): String = when (resultado) {
    is ResultadoIndice.Confirmado -> leituraTexto(resultado.leitura, "confirmado")
    is ResultadoIndice.Defasado -> leituraTexto(resultado.leitura, "defasado")
    is ResultadoIndice.UltimoConfirmado -> leituraTexto(
        resultado.leitura,
        "último confirmado; consulta nova indisponível" + if (resultado.defasado) "; defasado" else ""
    )
    is ResultadoIndice.Falha ->
        "Aviso: ${resultado.serie.rotulo} SGS ${resultado.serie.codigo} indisponível (${avisoFalha(resultado.motivo)}). Sem valor."
}

private fun avisoFalha(motivo: FalhaConsulta): String = when (motivo) {
    FalhaConsulta.RESPOSTA_VAZIA -> "resposta vazia"
    FalhaConsulta.INDISPONIVEL -> "indisponível"
    FalhaConsulta.ILEGIVEL -> "resposta ilegível"
}

private fun leituraTexto(leitura: LeituraOficial, situacao: String): String {
    val fim = leitura.dataFim?.let { " até ${it.format(DATA_TEXTO)}" }.orEmpty()
    return listOf(
        leitura.orgao,
        "SGS ${leitura.serie.codigo} ${leitura.serie.rotulo}",
        "${leitura.valor.toPlainString()} ${leitura.serie.unidade}",
        "referência ${leitura.dataReferencia.format(DATA_TEXTO)}$fim",
        "obtido ${leitura.dataObtencao.format(DATA_TEXTO)}",
        situacao
    ).joinToString(" · ")
}
