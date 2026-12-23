package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import org.json.JSONObject

/**
 * M25 · Histórico dos indicadores.
 * A observação é a própria [LeituraOficial]: origem (`orgao`), série, data de referência, data de consulta
 * (`dataObtencao`) e unidade (`serie.unidade`). As já gravadas nos explicadores voltam por [observacoesDoTexto].
 */

private val DATA_BR: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")
private fun br(data: LocalDate) = data.format(DATA_BR)

private val TRECHO_INDICE = Regex(
    "SGS (\\d+) [^·]+ · (-?\\d+(?:\\.\\d+)?) [^·]+ · referência (\\d{2}/\\d{2}/\\d{4})" +
        "(?: até (\\d{2}/\\d{2}/\\d{4}))? · obtido (\\d{2}/\\d{2}/\\d{4})"
)

/** Lê o campo `indices` de um explicador (formato de [textoDosIndices]). Aviso sem número não vira observação. */
fun observacoesDoTexto(indices: String): List<LeituraOficial> = TRECHO_INDICE.findAll(indices).mapNotNull { m ->
    val (codigo, valor, referencia, fim, obtido) = m.destructured
    val serie = SerieOficial.entries.firstOrNull { it.codigo.toString() == codigo } ?: return@mapNotNull null
    runCatching {
        LeituraOficial(
            BigDecimal(valor),
            serie.orgao,
            serie,
            LocalDate.parse(referencia, DATA_BR),
            LocalDate.parse(obtido, DATA_BR),
            fim.ifEmpty { null }?.let { LocalDate.parse(it, DATA_BR) }
        )
    }.getOrNull()
}.toList()

/** Número para ler na tela: vírgula decimal. O texto gravado (`textoDosIndices`) continua com ponto. */
internal fun decimalLegivel(n: BigDecimal): String = n.toPlainString().replace('.', ',')

enum class SituacaoCotacao { ATUAL, CACHE, DEFASADA }

data class Cotacao(val leitura: LeituraOficial, val situacao: SituacaoCotacao) {
    /** Só [SituacaoCotacao.ATUAL] pode ser apresentada como valor de hoje. As datas são as originais. */
    fun rotulo(): String {
        val datas = "referência ${br(leitura.dataReferencia)} · consultado em ${br(leitura.dataObtencao)}"
        val prefixo = when (situacao) {
            SituacaoCotacao.ATUAL -> "Consultado hoje"
            SituacaoCotacao.CACHE -> "Guardado no aparelho, não é a cotação de agora"
            SituacaoCotacao.DEFASADA -> "Defasado, não é a cotação atual"
        }
        return "$prefixo: ${leitura.serie.rotulo} ${decimalLegivel(leitura.valor)} ${leitura.serie.unidade} · $datas"
    }
}

sealed class Atualizacao {
    /** [conjunto] é o último ponto de cada série pedida; [revisitadas] são as datas antigas consultadas de novo. */
    data class Completa(val conjunto: List<LeituraOficial>, val revisitadas: List<LeituraOficial>) : Atualizacao()

    /** Alguma consulta falhou: nada foi substituído. [mantido] é o último conjunto íntegro. */
    data class Incompleta(val falhas: List<SerieOficial>, val mantido: List<LeituraOficial>) : Atualizacao()
}

/** Registro em memória. Semear com [observacoesDoTexto] dos explicadores salvos dá o cache sem rede. */
class HistoricoIndices(
    private val transporte: TransporteSgs,
    private val hoje: () -> LocalDate = { LocalDate.now() },
    iniciais: List<LeituraOficial> = emptyList()
) {
    private val registro = LinkedHashSet<LeituraOficial>(iniciais)
    private val integro = LinkedHashMap<SerieOficial, LeituraOficial>()
    private val semResposta = HashSet<SerieOficial>()

    init {
        // Para cada série, a referência mais nova; no empate, a consulta mais nova.
        iniciais.sortedWith(compareBy<LeituraOficial> { it.dataReferencia }.thenBy { it.dataObtencao })
            .forEach { integro[it.serie] = it }
    }

    @Synchronized fun observacoes(): List<LeituraOficial> = registro.toList()

    @Synchronized fun cotacao(serie: SerieOficial): Cotacao? = integro[serie]?.let {
        val agora = hoje()
        val situacao = when {
            serieDefasada(serie, it.dataReferencia, agora) -> SituacaoCotacao.DEFASADA
            serie in semResposta || it.dataObtencao != agora -> SituacaoCotacao.CACHE
            else -> SituacaoCotacao.ATUAL
        }
        Cotacao(it, situacao)
    }

    /**
     * Tudo ou nada. Quando a série já andou, consulta também a data de referência de [anteriores]
     * para achar correção retrospectiva. Sem publicação nova, volta a última data publicada, sem interpolar.
     */
    @Synchronized fun atualizar(series: List<SerieOficial>, anteriores: List<LeituraOficial> = emptyList()): Atualizacao {
        val cliente = ClienteSgs(transporte, hoje)
        val novas = mutableListOf<LeituraOficial>()
        val revisitadas = mutableListOf<LeituraOficial>()
        val falhas = mutableListOf<SerieOficial>()
        for (resultado in cliente.consultar(series.distinct())) {
            val nova = when (resultado) {
                is ResultadoIndice.Confirmado -> resultado.leitura
                is ResultadoIndice.Defasado -> resultado.leitura
                is ResultadoIndice.UltimoConfirmado, is ResultadoIndice.Falha -> null
            }
            if (nova == null) {
                falhas += resultado.serie
                continue
            }
            novas += nova
            for (antiga in anteriores.filter { it.serie == nova.serie && it.dataReferencia != nova.dataReferencia }) {
                val revista = consultarData(antiga.serie, antiga.dataReferencia)
                if (revista == null) falhas += antiga.serie else revisitadas += revista
            }
        }
        if (falhas.isNotEmpty()) {
            semResposta += series
            return Atualizacao.Incompleta(falhas.distinct(), series.mapNotNull { integro[it] })
        }
        registro += revisitadas
        registro += novas
        novas.forEach { integro[it.serie] = it }
        semResposta -= series.toSet()
        return Atualizacao.Completa(novas, revisitadas)
    }

    private fun consultarData(serie: SerieOficial, data: LocalDate): LeituraOficial? = runCatching {
        val url = "https://api.bcb.gov.br/dados/serie/bcdata.sgs.${serie.codigo}/dados" +
            "?formato=json&dataInicial=${br(data)}&dataFinal=${br(data)}"
        val ponto = analisarSgs(transporte.obter(url))!!.single { it["data"] == br(data) }
        LeituraOficial(
            lerDecimal(ponto.getValue("valor"))!!,
            serie.orgao,
            serie,
            data,
            hoje(),
            ponto["dataFim"]?.let { LocalDate.parse(it, DATA_BR) }
        )
    }.getOrNull()
}

/** Os dois valores de um indicador. [correcao] é o valor que a fonte devolve hoje para a data original. */
data class VariacaoIndicador(val antes: LeituraOficial, val depois: LeituraOficial, val correcao: LeituraOficial?) {
    val serie: SerieOficial get() = antes.serie

    /** Série revisada para a mesma data. */
    val corrigida: Boolean get() = correcao != null && correcao.valor.compareTo(antes.valor) != 0

    /** Valor novo publicado para uma data posterior. */
    val atualizada: Boolean
        get() = depois.dataReferencia.isAfter(antes.dataReferencia) && depois.valor.compareTo((correcao ?: antes).valor) != 0

    fun texto(): String {
        fun v(l: LeituraOficial) = "${decimalLegivel(l.valor)} ${serie.unidade} (${br(l.dataReferencia)})"
        val partes = mutableListOf<String>()
        if (corrigida) partes += "Correção retrospectiva: a fonte revisou ${br(antes.dataReferencia)} de ${v(antes)} para ${v(correcao!!)}."
        if (atualizada) partes += "Atualização: valor novo publicado, de ${v(correcao ?: antes)} para ${v(depois)}."
        if (depois.dataReferencia.isBefore(antes.dataReferencia)) {
            partes += "A fonte agora termina em ${br(depois.dataReferencia)}, antes da data usada: ${v(antes)} e ${v(depois)}."
        }
        if (partes.isEmpty()) partes += "Sem mudança: ${v(antes)}; última publicação ${v(depois)}."
        return "${serie.rotulo}. " + partes.joinToString(" ")
    }
}

/** Um resultado em reais, antes e depois. */
data class EfeitoResultado(val campo: CampoConferencia, val antes: BigDecimal, val depois: BigDecimal) {
    val diferenca: BigDecimal get() = depois - antes
}

enum class DecisaoReabertura(val rotulo: String) {
    MANTER("Manter original"),
    ATUALIZAR("Atualizar"),
    COMPARAR("Comparar")
}

data class Reabertura(
    val original: Ficha,
    val variacoes: List<VariacaoIndicador> = emptyList(),
    val efeitos: List<EfeitoResultado> = emptyList(),
    /** Só em [DecisaoReabertura.ATUALIZAR] com algo novo. Sempre outro id e sem aprovação (D7). */
    val rascunho: Ficha? = null,
    val falhas: List<SerieOficial> = emptyList(),
    val aviso: String = ""
)

private const val SEM_TAXA_NOVA =
    "O indicador não altera sozinho o cálculo: sem uma nova taxa informada, o custo permanece o mesmo."

/**
 * Nunca altera [original]. O índice não vira taxa do contrato por conta própria: o efeito no custo
 * vem de [taxaNova], informada pelo gerente.
 */
fun reabrirExplicador(
    decisao: DecisaoReabertura,
    original: Ficha,
    historico: HistoricoIndices,
    taxaNova: BigDecimal? = null,
    versao: Int = original.versao + 1,
    novoId: String = UUID.randomUUID().toString(),
    agora: Long = System.currentTimeMillis()
): Reabertura {
    if (decisao == DecisaoReabertura.MANTER) return Reabertura(original, aviso = "Original mantido, com os valores e datas de antes.")
    val dados = JSONObject(original.dados)
    val registro = dados.optJSONObject("visual")?.optJSONObject("dadosIniciais")?.takeIf { dados.has("formato") } ?: dados
    val anteriores = observacoesDoTexto(registro.optString("indices"))
    if (anteriores.isEmpty()) return Reabertura(original, aviso = "Este explicador não tem indicador oficial registrado.")

    val atualizacao = historico.atualizar(anteriores.map { it.serie }, anteriores)
    if (atualizacao is Atualizacao.Incompleta) {
        return Reabertura(
            original,
            falhas = atualizacao.falhas,
            aviso = "Atualização incompleta (${atualizacao.falhas.joinToString { it.rotulo }}). Nada foi substituído."
        )
    }
    atualizacao as Atualizacao.Completa
    val variacoes = anteriores.map { antes ->
        val depois = atualizacao.conjunto.first { it.serie == antes.serie }
        val correcao = if (depois.dataReferencia == antes.dataReferencia) {
            depois
        } else {
            atualizacao.revisitadas.firstOrNull { it.serie == antes.serie && it.dataReferencia == antes.dataReferencia }
        }
        VariacaoIndicador(antes, depois, correcao)
    }

    fun laudo(taxa: BigDecimal) = laudoDosNumeros(
        original.produto,
        BigDecimal(registro.get("valor").toString()),
        registro.getInt("prazo"),
        taxa,
        BigDecimal(registro.optString("reserva", "0")),
        BigDecimal(registro.optString("lance", "0"))
    )
    var efeitos = emptyList<EfeitoResultado>()
    var avisoCusto = SEM_TAXA_NOVA
    var taxaAplicada: BigDecimal? = null
    if (campoDoResultado(original.produto) == null) {
        avisoCusto = "Produto sem fórmula conferida: o efeito no custo não foi calculado."
    } else {
        val taxa = BigDecimal(registro.get("taxa").toString())
        val antes = laudo(taxa)
        val depois = laudo(taxaNova ?: taxa)
        if (depois.itens.isEmpty() || antes.itens.isEmpty()) {
            avisoCusto = "Efeito no custo não calculado: ${depois.justificativa}"
        } else {
            efeitos = antes.itens.map { EfeitoResultado(it.campo, it.centavos, depois.item(it.campo).centavos) }
            if (taxaNova != null && taxaNova.compareTo(taxa) != 0) {
                taxaAplicada = taxaNova
                avisoCusto = "Taxa de ${decimalLegivel(taxa)}% para ${decimalLegivel(taxaNova)}%."
            }
        }
    }

    val mudou = taxaAplicada != null || variacoes.any { it.corrigida || it.atualizada }
    var rascunho: Ficha? = null
    if (decisao == DecisaoReabertura.ATUALIZAR && mudou) {
        // `registro` é parte de `dados`, uma cópia lida do texto: a ficha original não muda.
        registro.put(
            "indices",
            textoDosIndices(
                atualizacao.conjunto.map {
                    if (serieDefasada(it.serie, it.dataReferencia, it.dataObtencao)) {
                        ResultadoIndice.Defasado(it)
                    } else {
                        ResultadoIndice.Confirmado(it)
                    }
                }
            )
        )
        taxaAplicada?.let { taxa ->
            val campo = campoDoResultado(original.produto)
            registro.put("taxa", taxa.toDouble())
            juntarInformado(registro, "taxa")
            registro.put("resultado", efeitos.first { it.campo == campo }.depois.toDouble())
            registro.put("calculo", "Recalculado com a taxa de ${decimalLegivel(taxa)}%. Revise o texto antes de aprovar.")
        }
        rascunho = original.copy(id = novoId, versao = versao, dados = dados.toString(), data = agora, aprovada = false)
    }
    return Reabertura(original, variacoes, efeitos, rascunho, aviso = avisoCusto)
}
