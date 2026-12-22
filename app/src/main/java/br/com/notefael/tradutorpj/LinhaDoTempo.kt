package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.RoundingMode

/*
 * M40 · Linha do tempo de uma operação e seus controles. Kotlin puro: sem relógio; a tela chama tique().
 * Um mês por etapa. Fato realizado é só o que foi informado; todo o resto é estimativa.
 */

const val HORIZONTE_MAXIMO_MESES = 600

enum class NaturezaFato(val rotulo: String) { REALIZADO("realizado"), ESTIMADO("estimativa") }

/** O que de fato entrou e saiu num mês já encerrado. */
data class MesRealizado(val recebido: BigDecimal, val pago: BigDecimal)

data class OperacaoTemporal(
    val prazoMeses: Int,
    val parcela: BigDecimal,
    val receitaMensal: BigDecimal,
    /** Primeiro mês com receita estimada. Null: a receita nunca entra. */
    val mesEntradaReceita: Int?,
    val horizonteMeses: Int = prazoMeses,
    val desembolsoInicial: BigDecimal = BigDecimal.ZERO,
    val desembolsoRealizado: Boolean = false,
    /** Meses 1..n já acontecidos, em ordem, sem lacuna. */
    val realizados: List<MesRealizado> = emptyList()
) {
    init {
        require(prazoMeses in 1..HORIZONTE_MAXIMO_MESES) { "Prazo de 1 a $HORIZONTE_MAXIMO_MESES meses" }
        require(horizonteMeses in prazoMeses..HORIZONTE_MAXIMO_MESES) { "Horizonte vai do prazo até $HORIZONTE_MAXIMO_MESES meses" }
        require(mesEntradaReceita == null || mesEntradaReceita >= 1) { "Mês de entrada da receita começa em 1" }
        require(realizados.size <= horizonteMeses) { "Há mais meses realizados que o horizonte" }
        val valores = listOf(parcela, receitaMensal, desembolsoInicial) + realizados.flatMap { listOf(it.recebido, it.pago) }
        require(valores.all { it.signum() >= 0 }) { "Valores da operação não podem ser negativos" }
    }
}

data class EtapaTempo(
    /** 0 é a contratação. */
    val mes: Int,
    val natureza: NaturezaFato,
    val entrada: BigDecimal,
    val saida: BigDecimal,
    val saldoAnterior: BigDecimal,
    val saldo: BigDecimal,
    val explicacao: String
)

data class LinhaDoTempo(
    val etapas: List<EtapaTempo>,
    /** Primeiro mês a partir do qual o saldo acumulado fica positivo até o fim. Null: não fica. */
    val mesRetorno: Int?,
    val conclusao: String,
    val riscos: List<String>
) {
    /** Versão sem animação: os mesmos números, natureza e riscos. */
    fun textoEstatico(): String = (etapas.map { it.explicacao } + conclusao + riscos).joinToString("\n")
}

private fun centavos(v: BigDecimal) = v.setScale(2, RoundingMode.HALF_UP)

private fun reais(v: BigDecimal) = UnidadeCapitulo.REAL.formatar(v, 2)

fun linhaDoTempo(op: OperacaoTemporal): LinhaDoTempo {
    var saldo = centavos(BigDecimal.ZERO)
    var anteriorTinhaReceita = false
    val etapas = (0..op.horizonteMeses).map { mes ->
        val fato = op.realizados.getOrNull(mes - 1)
        val natureza = if (fato != null || (mes == 0 && (op.desembolsoRealizado || op.realizados.isNotEmpty()))) {
            NaturezaFato.REALIZADO
        } else {
            NaturezaFato.ESTIMADO
        }
        val temReceita = op.mesEntradaReceita != null && mes >= op.mesEntradaReceita
        val entrada = centavos(
            when {
                mes == 0 -> BigDecimal.ZERO
                fato != null -> fato.recebido
                temReceita -> op.receitaMensal
                else -> BigDecimal.ZERO
            }
        )
        val saida = centavos(
            when {
                mes == 0 -> op.desembolsoInicial
                fato != null -> fato.pago
                mes <= op.prazoMeses -> op.parcela
                else -> BigDecimal.ZERO
            }
        )
        val antes = saldo
        saldo = antes + entrada - saida

        val motivo = when {
            mes == 0 -> "Contratação."
            entrada.signum() > 0 && !anteriorTinhaReceita -> "Começa a entrar receita."
            entrada.signum() == 0 && anteriorTinhaReceita -> "A receita para de entrar."
            entrada.signum() == 0 -> "Ainda sem receita."
            mes > op.prazoMeses && saida.signum() == 0 -> "Parcelas encerradas."
            else -> "Receita e parcela no mês."
        }
        anteriorTinhaReceita = entrada.signum() > 0
        val rotulo = if (natureza == NaturezaFato.REALIZADO) "Realizado" else "Estimativa"
        EtapaTempo(
            mes,
            natureza,
            entrada,
            saida,
            antes,
            saldo,
            "Mês $mes ($rotulo): $motivo Entra ${reais(entrada)}, sai ${reais(saida)}; " +
                "saldo acumulado passa de ${reais(antes)} para ${reais(saldo)}."
        )
    }

    val ultimoNaoPositivo = etapas.indexOfLast { it.saldo.signum() <= 0 }
    val retorno = if (ultimoNaoPositivo == etapas.lastIndex) null else etapas[ultimoNaoPositivo + 1].mes
    val conclusao = when {
        retorno == null ->
            "Neste cenário o saldo acumulado não fica positivo até o mês ${op.horizonteMeses}: " +
                "termina em ${reais(saldo)}. Não há retorno no período."
        etapas.last().natureza == NaturezaFato.REALIZADO ->
            "Realizado: saldo acumulado positivo a partir do mês $retorno."
        else ->
            "Estimativa: o saldo acumulado pode ficar positivo a partir do mês $retorno, se as premissas se confirmarem. " +
                "Não é promessa."
    }
    val riscos = listOf(
        "A receita pode atrasar, vir menor ou não acontecer; a parcela continua devida.",
        "Meses marcados como estimativa não são fatos."
    )
    return LinhaDoTempo(etapas, retorno, conclusao, riscos)
}

/** Operação a partir do estado dos capítulos (M37): parcela, receita e prazo saem da mesma leitura. */
fun operacaoDoEstado(
    estado: EstadoCapitulos,
    mesEntradaReceita: Int?,
    horizonteMeses: Int? = null,
    idParcela: String = "parcela",
    idReceita: String = "economia",
    idPrazo: String = "prazo"
): OperacaoTemporal {
    fun valor(id: String) = requireNotNull(estado.leitura.valores[id]?.valor) { "Sem valor para '$id'" }
    val prazo = valor(idPrazo).intValueExact()
    return OperacaoTemporal(prazo, valor(idParcela), valor(idReceita), mesEntradaReceita, horizonteMeses ?: prazo)
}

data class QuadroTempo(
    val etapa: EtapaTempo,
    /** Etapas até a atual; voltar um passo restaura exatamente os valores anteriores. */
    val visiveis: List<EtapaTempo>,
    val posicao: String,
    val animar: Boolean
)

/** Controles da linha do tempo. Com [reduzirMovimento] nada toca sozinho: o conteúdo anda por passos. */
data class ReprodutorLinha(
    val linha: LinhaDoTempo,
    val indice: Int = 0,
    val tocando: Boolean = false,
    val reduzirMovimento: Boolean = false
) {
    init {
        require(indice in linha.etapas.indices) { "Etapa fora da linha do tempo" }
        require(!(tocando && reduzirMovimento)) { "Movimento reduzido não toca" }
    }

    val quadro: QuadroTempo
        get() = QuadroTempo(
            linha.etapas[indice],
            linha.etapas.take(indice + 1),
            "Passo ${indice + 1} de ${linha.etapas.size}",
            animar = !reduzirMovimento
        )

    fun tocar(): ReprodutorLinha = copy(tocando = !reduzirMovimento && indice < linha.etapas.lastIndex)

    fun pausar(): ReprodutorLinha = copy(tocando = false)

    /** Recomeça do início. */
    fun repetir(): ReprodutorLinha = copy(indice = 0, tocando = false).tocar()

    fun avancar(): ReprodutorLinha = irPara(indice + 1)

    fun voltar(): ReprodutorLinha = irPara(indice - 1)

    /** Salto manual pausa. Parado nas pontas. */
    fun irPara(etapa: Int): ReprodutorLinha = copy(indice = etapa.coerceIn(0, linha.etapas.lastIndex), tocando = false)

    /** Um passo da animação. Sem efeito quando pausado; pausa na última etapa. */
    fun tique(): ReprodutorLinha {
        if (!tocando) return this
        val proximo = indice + 1
        return copy(indice = proximo, tocando = proximo < linha.etapas.lastIndex)
    }

    fun comMovimentoReduzido(reduzir: Boolean): ReprodutorLinha = copy(reduzirMovimento = reduzir, tocando = tocando && !reduzir)
}
