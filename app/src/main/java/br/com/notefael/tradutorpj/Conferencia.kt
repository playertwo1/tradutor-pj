package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * M17 · Conferência matemática independente. Kotlin puro: sem Android e sem rede.
 *
 * Unidade: real (BRL). O cálculo corre em [CONTEXTO_CONFERENCIA] e só vira centavo uma vez,
 * no fim, com [ARREDONDAMENTO_CONFERENCIA]. Cada resultado monetário tem a própria entrada
 * em [TOLERANCIA_POR_RESULTADO] (hoje R$ 0,005 contra o valor exato): o centavo arredondado
 * passa e o centavo seguinte não. Diferença maior que a tolerância é inconsistência e não
 * há liberação manual. Fórmula sem prova independente fica em revisão necessária.
 * Este módulo não aprova rascunho (D7).
 */
const val UNIDADE_CONFERENCIA = "BRL"
const val ESCALA_CENTAVOS_CONFERENCIA = 2
val ARREDONDAMENTO_CONFERENCIA: RoundingMode = RoundingMode.HALF_UP
val CONTEXTO_CONFERENCIA: MathContext = MathContext.DECIMAL128

enum class ClassificacaoConferencia { Verificado, RevisaoNecessaria, Inconsistencia }

enum class CampoConferencia(val rotulo: String, val monetario: Boolean = true) {
    PARCELA_PRICE("parcela Price"),
    SAC_PRIMEIRA("primeira parcela SAC"),
    SAC_ULTIMA("última parcela SAC"),
    TOTAL_PRICE("total Price"),
    JUROS_PRICE("juros Price"),
    TOTAL_SAC("total SAC"),
    JUROS_SAC("juros SAC"),
    PARCELA_CONSORCIO("parcela do consórcio"),
    ADMINISTRACAO("taxa de administração"),
    FUNDO_RESERVA("fundo de reserva"),
    LANCE("lance"),
    TOTAL_CONSORCIO("total do consórcio"),
    PARCELA_GIRO("parcela do capital de giro"),
    TOTAL_GIRO("total do capital de giro"),
    JUROS_GIRO("juros do capital de giro"),
    LIQUIDO("valor líquido"),
    DESCONTO("desconto"),
    FORMULA("fórmula", false),
    VALOR("valor", false),
    PRAZO("prazo", false),
    TAXA("taxa", false),
    RESERVA("reserva", false),
    LANCE_PERCENTUAL("lance percentual", false)
}

/** Tolerância absoluta, em reais, de cada resultado. A comparação é contra o exato, não contra o centavo já arredondado. */
val TOLERANCIA_POR_RESULTADO: Map<CampoConferencia, BigDecimal> = mapOf(
    CampoConferencia.PARCELA_PRICE to BigDecimal("0.005"),
    CampoConferencia.SAC_PRIMEIRA to BigDecimal("0.005"),
    CampoConferencia.SAC_ULTIMA to BigDecimal("0.005"),
    CampoConferencia.TOTAL_PRICE to BigDecimal("0.005"),
    CampoConferencia.JUROS_PRICE to BigDecimal("0.005"),
    CampoConferencia.TOTAL_SAC to BigDecimal("0.005"),
    CampoConferencia.JUROS_SAC to BigDecimal("0.005"),
    CampoConferencia.PARCELA_CONSORCIO to BigDecimal("0.005"),
    CampoConferencia.ADMINISTRACAO to BigDecimal("0.005"),
    CampoConferencia.FUNDO_RESERVA to BigDecimal("0.005"),
    CampoConferencia.LANCE to BigDecimal("0.005"),
    CampoConferencia.TOTAL_CONSORCIO to BigDecimal("0.005"),
    CampoConferencia.PARCELA_GIRO to BigDecimal("0.005"),
    CampoConferencia.TOTAL_GIRO to BigDecimal("0.005"),
    CampoConferencia.JUROS_GIRO to BigDecimal("0.005"),
    CampoConferencia.LIQUIDO to BigDecimal("0.005"),
    CampoConferencia.DESCONTO to BigDecimal("0.005")
)

data class EntradaConferencia(
    val produto: String,
    val valor: BigDecimal,
    val prazo: Int,
    val taxaPercentual: BigDecimal,
    val reservaPercentual: BigDecimal = BigDecimal.ZERO,
    val lancePercentual: BigDecimal = BigDecimal.ZERO,
    /** Valores declarados pelo explicador. Campo ausente só recalcula. */
    val informados: Map<CampoConferencia, BigDecimal> = emptyMap(),
    /** Falso quando a fórmula do explicador não é a do catálogo comprovado. */
    val temProvaIndependente: Boolean = true
)

data class ItemConferencia(
    val campo: CampoConferencia,
    val exato: BigDecimal,
    val centavos: BigDecimal,
    val informado: BigDecimal?,
    val tolerancia: BigDecimal,
    val classificacao: ClassificacaoConferencia,
    val justificativa: String
)

class LaudoConferencia private constructor(
    val classificacao: ClassificacaoConferencia,
    val justificativa: String,
    val camposAfetados: List<CampoConferencia>,
    val itens: List<ItemConferencia>
) {
    /** Só revisão necessária admite conferência explícita. Inconsistência não libera. */
    val admiteLiberacaoManual: Boolean = classificacao == ClassificacaoConferencia.RevisaoNecessaria

    fun item(campo: CampoConferencia): ItemConferencia = itens.first { it.campo == campo }

    override fun toString() = "Laudo($classificacao, manual=$admiteLiberacaoManual, campos=$camposAfetados, $justificativa)"

    companion object {
        internal fun criar(
            classificacao: ClassificacaoConferencia,
            justificativa: String,
            camposAfetados: List<CampoConferencia>,
            itens: List<ItemConferencia>
        ) = LaudoConferencia(classificacao, justificativa, camposAfetados, itens)
    }
}

fun arredondarCentavos(valor: BigDecimal): BigDecimal = valor.setScale(ESCALA_CENTAVOS_CONFERENCIA, ARREDONDAMENTO_CONFERENCIA)

fun conferir(entrada: EntradaConferencia): LaudoConferencia {
    val problemas = problemasDeEntrada(entrada)
    if (problemas.isNotEmpty()) {
        return LaudoConferencia.criar(
            ClassificacaoConferencia.Inconsistencia,
            problemas.joinToString(" ") { it.texto },
            problemas.map { it.campo },
            emptyList()
        )
    }
    val calculados = calcular(entrada)
        ?: return revisao("Fórmula sem prova independente. Exige conferência explícita antes da aprovação.")
    val itens = calculados.map { (campo, exato) -> itemDe(campo, exato, entrada.informados[campo]) }
    val divergencias = itens.filter { it.classificacao == ClassificacaoConferencia.Inconsistencia }
    if (divergencias.isNotEmpty()) {
        return LaudoConferencia.criar(
            ClassificacaoConferencia.Inconsistencia,
            divergencias.joinToString(" ") { it.justificativa },
            divergencias.map { it.campo },
            itens
        )
    }
    if (!entrada.temProvaIndependente) {
        return LaudoConferencia.criar(
            ClassificacaoConferencia.RevisaoNecessaria,
            "Fórmula sem prova independente. Exige conferência explícita antes da aprovação. " +
                "Os itens mostram o recálculo do catálogo, não a prova da fórmula informada.",
            listOf(CampoConferencia.FORMULA),
            itens
        )
    }
    return LaudoConferencia.criar(
        ClassificacaoConferencia.Verificado,
        "Recálculo independente dentro da tolerância de cada resultado.",
        emptyList(),
        itens
    )
}

fun campoDoResultado(produto: String): CampoConferencia? = when (produto) {
    "Consórcio" -> CampoConferencia.PARCELA_CONSORCIO
    "SAC × Price" -> CampoConferencia.PARCELA_PRICE
    "Capital de giro" -> CampoConferencia.PARCELA_GIRO
    "Antecipação" -> CampoConferencia.LIQUIDO
    else -> null
}

/** Recalcula a ficha. [resultado] é o valor declarado da parcela ou do líquido, quando existe. */
fun laudoDosNumeros(
    produto: String,
    valor: BigDecimal,
    prazo: Int,
    taxaPercentual: BigDecimal,
    reservaPercentual: BigDecimal = BigDecimal.ZERO,
    lancePercentual: BigDecimal = BigDecimal.ZERO,
    resultado: BigDecimal? = null,
    temProvaIndependente: Boolean = true
): LaudoConferencia {
    val campo = campoDoResultado(produto)
    val informados = if (resultado != null && campo != null) mapOf(campo to resultado) else emptyMap()
    return conferir(
        EntradaConferencia(
            produto,
            valor,
            prazo,
            taxaPercentual,
            reservaPercentual,
            lancePercentual,
            informados,
            temProvaIndependente
        )
    )
}

/** Inconsistência não aprova, mesmo com conferência explícita. Revisão necessária exige essa conferência. */
fun podeAprovar(classificacao: ClassificacaoConferencia, conferenciaExplicita: Boolean = false): Boolean = when (classificacao) {
    ClassificacaoConferencia.Inconsistencia -> false
    ClassificacaoConferencia.RevisaoNecessaria -> conferenciaExplicita
    ClassificacaoConferencia.Verificado -> true
}

fun rotuloConferencia(classificacao: ClassificacaoConferencia): String = when (classificacao) {
    ClassificacaoConferencia.Verificado -> "Verificado"
    ClassificacaoConferencia.RevisaoNecessaria -> "Revisão necessária"
    ClassificacaoConferencia.Inconsistencia -> "Inconsistência"
}

fun textoLaudo(laudo: LaudoConferencia): String = buildString {
    append(rotuloConferencia(laudo.classificacao))
    append(". ")
    append(laudo.justificativa)
    if (laudo.camposAfetados.isNotEmpty()) {
        append(" Campos: ")
        append(laudo.camposAfetados.joinToString(", ") { it.rotulo })
    }
}

private data class Problema(val campo: CampoConferencia, val texto: String)

private val VALOR_MINIMO = BigDecimal.ONE
private val VALOR_MAXIMO = BigDecimal("10000000000")
private val TAXA_MAXIMA = BigDecimal("1000")
private val RESERVA_MAXIMA = BigDecimal("20")
private val LANCE_MAXIMO = BigDecimal("100")
private const val PRAZO_MAXIMO = 1200

private fun problemasDeEntrada(entrada: EntradaConferencia): List<Problema> {
    val problemas = mutableListOf<Problema>()
    when {
        entrada.valor.compareTo(BigDecimal.ZERO) == 0 ->
            problemas += Problema(CampoConferencia.VALOR, "Valor zero.")
        entrada.valor.compareTo(VALOR_MINIMO) < 0 || entrada.valor.compareTo(VALOR_MAXIMO) > 0 ->
            problemas += Problema(CampoConferencia.VALOR, "Valor fora do intervalo de 1 a 10000000000.")
    }
    if (entrada.prazo !in 1..PRAZO_MAXIMO) problemas += Problema(CampoConferencia.PRAZO, "Prazo inválido.")
    if (entrada.taxaPercentual.compareTo(BigDecimal.ZERO) < 0 || entrada.taxaPercentual.compareTo(TAXA_MAXIMA) > 0) {
        problemas += Problema(CampoConferencia.TAXA, "Taxa fora do intervalo de 0 a 1000%.")
    }
    if (entrada.reservaPercentual.compareTo(BigDecimal.ZERO) < 0 || entrada.reservaPercentual.compareTo(RESERVA_MAXIMA) > 0) {
        problemas += Problema(CampoConferencia.RESERVA, "Reserva fora do intervalo de 0 a 20%.")
    }
    if (entrada.lancePercentual.compareTo(BigDecimal.ZERO) < 0 || entrada.lancePercentual.compareTo(LANCE_MAXIMO) > 0) {
        problemas += Problema(CampoConferencia.LANCE_PERCENTUAL, "Lance fora do intervalo de 0 a 100%.")
    }
    val entradaUtil = problemas.none {
        it.campo == CampoConferencia.VALOR || it.campo == CampoConferencia.PRAZO || it.campo == CampoConferencia.TAXA
    }
    if (entrada.produto == "Antecipação" && entradaUtil && descontoMaiorQueValor(entrada)) {
        problemas += Problema(CampoConferencia.DESCONTO, "Desconto maior que o valor.")
    }
    return problemas
}

private fun descontoMaiorQueValor(entrada: EntradaConferencia): Boolean {
    val desconto = entrada.valor.multiply(fracao(entrada.taxaPercentual), CONTEXTO_CONFERENCIA)
        .multiply(BigDecimal(entrada.prazo), CONTEXTO_CONFERENCIA)
    return desconto.compareTo(entrada.valor) > 0
}

private fun itemDe(campo: CampoConferencia, exato: BigDecimal, informado: BigDecimal?): ItemConferencia {
    val tolerancia = TOLERANCIA_POR_RESULTADO.getValue(campo)
    val centavos = arredondarCentavos(exato)
    if (informado == null || cabe(exato, informado, tolerancia)) {
        return ItemConferencia(
            campo,
            exato,
            centavos,
            informado,
            tolerancia,
            ClassificacaoConferencia.Verificado,
            "Dentro da tolerância."
        )
    }
    val diferenca = informado.subtract(exato).abs()
    return ItemConferencia(
        campo,
        exato,
        centavos,
        informado,
        tolerancia,
        ClassificacaoConferencia.Inconsistencia,
        "${campo.rotulo}: informado ${informado.toPlainString()} difere do recálculo ${exato.toPlainString()} " +
            "em ${diferenca.toPlainString()}, acima da tolerância ${tolerancia.toPlainString()}."
    )
}

/** Igual à tolerância ainda confere. Acima dela, não. */
private fun cabe(exato: BigDecimal, informado: BigDecimal, tolerancia: BigDecimal): Boolean = informado.subtract(exato).abs().compareTo(tolerancia) <= 0

private fun revisao(texto: String) = LaudoConferencia.criar(
    ClassificacaoConferencia.RevisaoNecessaria,
    texto,
    listOf(CampoConferencia.FORMULA),
    emptyList()
)

private fun calcular(entrada: EntradaConferencia): List<Pair<CampoConferencia, BigDecimal>>? = when (entrada.produto) {
    "Consórcio" -> consorcio(entrada)
    "SAC × Price" -> sacPrice(entrada)
    "Capital de giro" -> giro(entrada)
    "Antecipação" -> antecipacao(entrada)
    else -> null
}

private fun fracao(percentual: BigDecimal): BigDecimal = percentual.divide(BigDecimal("100"), CONTEXTO_CONFERENCIA)

/** Price. Taxa nula divide o valor pelo prazo e não divide por zero. */
private fun prestacaoPrice(valor: BigDecimal, taxaPercentual: BigDecimal, prazo: Int): BigDecimal {
    val i = fracao(taxaPercentual)
    if (i.signum() == 0) return valor.divide(BigDecimal(prazo), CONTEXTO_CONFERENCIA)
    val base = BigDecimal.ONE.add(i, CONTEXTO_CONFERENCIA)
    val potencia = base.pow(prazo, CONTEXTO_CONFERENCIA)
    val denominador = BigDecimal.ONE.subtract(BigDecimal.ONE.divide(potencia, CONTEXTO_CONFERENCIA), CONTEXTO_CONFERENCIA)
    return valor.multiply(i, CONTEXTO_CONFERENCIA).divide(denominador, CONTEXTO_CONFERENCIA)
}

private fun totaisPrice(valor: BigDecimal, taxaPercentual: BigDecimal, prazo: Int): Triple<BigDecimal, BigDecimal, BigDecimal> {
    val parcela = prestacaoPrice(valor, taxaPercentual, prazo)
    // Juros zero: o total é o valor, não a soma das parcelas já arredondadas.
    if (fracao(taxaPercentual).signum() == 0) return Triple(parcela, valor, BigDecimal.ZERO)
    val total = parcela.multiply(BigDecimal(prazo), CONTEXTO_CONFERENCIA)
    return Triple(parcela, total, total.subtract(valor, CONTEXTO_CONFERENCIA))
}

private fun sacPrice(entrada: EntradaConferencia): List<Pair<CampoConferencia, BigDecimal>> {
    val i = fracao(entrada.taxaPercentual)
    val prazo = BigDecimal(entrada.prazo)
    val amortizacao = entrada.valor.divide(prazo, CONTEXTO_CONFERENCIA)
    val primeira = amortizacao.add(entrada.valor.multiply(i, CONTEXTO_CONFERENCIA), CONTEXTO_CONFERENCIA)
    val ultima = amortizacao.multiply(BigDecimal.ONE.add(i, CONTEXTO_CONFERENCIA), CONTEXTO_CONFERENCIA)
    val jurosSac = if (i.signum() == 0) {
        BigDecimal.ZERO
    } else {
        entrada.valor.multiply(i, CONTEXTO_CONFERENCIA)
            .multiply(BigDecimal(entrada.prazo + 1), CONTEXTO_CONFERENCIA)
            .divide(BigDecimal(2), CONTEXTO_CONFERENCIA)
    }
    val (parcela, totalPrice, jurosPrice) = totaisPrice(entrada.valor, entrada.taxaPercentual, entrada.prazo)
    return listOf(
        CampoConferencia.PARCELA_PRICE to parcela,
        CampoConferencia.SAC_PRIMEIRA to primeira,
        CampoConferencia.SAC_ULTIMA to ultima,
        CampoConferencia.TOTAL_PRICE to totalPrice,
        CampoConferencia.JUROS_PRICE to jurosPrice,
        CampoConferencia.TOTAL_SAC to entrada.valor.add(jurosSac, CONTEXTO_CONFERENCIA),
        CampoConferencia.JUROS_SAC to jurosSac
    )
}

/** Taxa do consórcio é a administração total do contrato, não a taxa mensal. O lance não entra na parcela. */
private fun consorcio(entrada: EntradaConferencia): List<Pair<CampoConferencia, BigDecimal>> {
    val administracao = entrada.valor.multiply(fracao(entrada.taxaPercentual), CONTEXTO_CONFERENCIA)
    val fundo = entrada.valor.multiply(fracao(entrada.reservaPercentual), CONTEXTO_CONFERENCIA)
    val total = entrada.valor.add(administracao, CONTEXTO_CONFERENCIA).add(fundo, CONTEXTO_CONFERENCIA)
    return listOf(
        CampoConferencia.PARCELA_CONSORCIO to total.divide(BigDecimal(entrada.prazo), CONTEXTO_CONFERENCIA),
        CampoConferencia.ADMINISTRACAO to administracao,
        CampoConferencia.FUNDO_RESERVA to fundo,
        CampoConferencia.LANCE to entrada.valor.multiply(fracao(entrada.lancePercentual), CONTEXTO_CONFERENCIA),
        CampoConferencia.TOTAL_CONSORCIO to total
    )
}

private fun giro(entrada: EntradaConferencia): List<Pair<CampoConferencia, BigDecimal>> {
    val (parcela, total, juros) = totaisPrice(entrada.valor, entrada.taxaPercentual, entrada.prazo)
    return listOf(
        CampoConferencia.PARCELA_GIRO to parcela,
        CampoConferencia.TOTAL_GIRO to total,
        CampoConferencia.JUROS_GIRO to juros
    )
}

/** Desconto simples: valor × taxa mensal × meses. Não é juros composto. */
private fun antecipacao(entrada: EntradaConferencia): List<Pair<CampoConferencia, BigDecimal>> {
    val desconto = entrada.valor.multiply(fracao(entrada.taxaPercentual), CONTEXTO_CONFERENCIA)
        .multiply(BigDecimal(entrada.prazo), CONTEXTO_CONFERENCIA)
    return listOf(
        CampoConferencia.LIQUIDO to entrada.valor.subtract(desconto, CONTEXTO_CONFERENCIA),
        CampoConferencia.DESCONTO to desconto
    )
}
