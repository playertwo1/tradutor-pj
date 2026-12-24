@file:Suppress("ktlint:standard:filename")

package br.com.notefael.tradutorpj

import java.math.BigDecimal

/*
 * M09 · O que o texto de "Ajustar pedido" pede sobre os números (Kotlin puro). Nada daqui sai do aparelho.
 * Os valores vêm do extrator do ditado. Aqui fica só o que separa um pedido de mudança de um número citado:
 * exemplo, negação, explicação e unidade que não é de campo não viram mudança. Na dúvida sobre qual campo
 * ou para quanto, o app pergunta e não chama a IA.
 */

sealed class LeituraDoAjuste {
    /** Nenhum número pedido: ajuste só de linguagem. */
    object SoTexto : LeituraDoAjuste()

    /** Campos pedidos e seus valores novos, todos diferentes dos atuais. */
    data class Numeros(val novos: Map<String, Double>) : LeituraDoAjuste()

    data class Falta(val pergunta: String) : LeituraDoAjuste()
}

private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

private const val N = """\d+(?:[.,]\d+)*"""
private const val INICIO = """(?<![\p{L}])"""
private const val FIM = """(?![\p{L}])"""

/** Verbos que pedem mudança de um número. */
private const val FORTE =
    """$INICIO(?:mud|alter|troc|troqu|aument|diminu|reduz|baix|suba|subir|sobe|estend|estiqu|encurt|along|ajust|corrij|corrig|atualiz|substitu|dobr|tripli)\p{L}*"""

/** Verbos que só valem como pedido junto de um número identificado. */
private const val VERBO =
    """(?:$FORTE|$INICIO(?:pass[ea]\p{L}*|consider\p{L}*|use$FIM|usar$FIM|usando$FIM|utiliz\p{L}*|coloqu?\p{L}*|ponha|bote|refa[çz]\p{L}*|recalcul\p{L}*|simul\p{L}*|fa[çc]a|fazer|defin\p{L}*|quer\p{L}*|precis\p{L}*|agora\s+(?:[ée]|s[ãa]o)$FIM))"""

private val verbo = rx(VERBO)
private val pedeMudanca = rx("""$FORTE|$INICIO(?:pass[ea]\p{L}*|consider\p{L}*|coloqu?\p{L}*|refa[çz]\p{L}*|recalcul\p{L}*|simul\p{L}*|use$FIM|usar$FIM|utiliz\p{L}*)""")
private val explicacao = rx(
    """$INICIO(?:expli|simplifi|detalh|destac|destaqu|refor[çc]|esclare|coment|resum)\p{L}*|$INICIO(?:mostr|diz|dig|fal|deix|lembr|mencion|ressalt)\p{L}*(?:\s+\p{L}+){0,2}\s+que$FIM"""
)

/** Exemplo, número de fora da operação e negação: saem até o fim da frase ou até o próximo verbo. */
private val ignorado = rx(
    """$INICIO(?:por exemplo|exemplos?|ex\.:|imagin\p{L}*|como se|suponha|compar\p{L}*|(?:novo|outro|um|mais um)\s+cen[áa]rio|n[ãa]o\s+(?:quero|queremos|use|usar)|faturamento|fatura|receita|lucro|renda|(?:sem|n[ãa]o)\s+(?:(?:[ée]|precisa|quero|deve|para|queremos)\s+){0,3}(?:mud|alter|mex|troc|troqu|aument|diminu|reduz)\p{L}*|manten\p{L}*|manter|preserv\p{L}*)$FIM.*?(?=[;!?\n]|\.(?!\d)|(?:,|\se$FIM|\smas$FIM)\s*$VERBO|$)"""
)

/** Número que não é de campo: tamanho do texto, tempo de fala, idade. */
private val outraUnidade = rx(
    """$N\s*(?:palavras|caracteres|linhas|frases|t[óo]picos|pessoas|funcion[áa]rios|dias|minutos|segundos|horas|slides|p[áa]ginas|cen[áa]rios)$FIM|$INICIO(?:tem|t[êe]m)\s+$N\s*anos$FIM|$N\s*anos\s+de\s+(?:idade|mercado|empresa|casa|hist[óo]ria)$FIM"""
)

private const val QUANTIA =
    """(?:r\$\s*)?$N(?:\s*(?:mil|milh[ãa]o|milh[õo]es)$FIM)?(?:\s*reais$FIM)?(?!\d|[.,]\d|\s*(?:%|meses|m[eê]s|anos?|parcelas|vezes)$FIM)"""
private const val RECHEIO =
    """(?:\s+(?:hoje|s[óo]|apenas|cerca de|em torno de|aproximadamente|uns|umas|um|uma|o|os|de|valor|saldo|caixa|dispon[íi]vel|guardados?))*"""

/**
 * Dinheiro citado sobre o cliente (o que ele tem, em caixa, na conta) não é o valor da operação.
 * Sai antes da leitura: se o pedido também manda mudar o valor sem outro número, o app pergunta.
 */
private val dinheiroDoCliente = rx(
    """$INICIO(?:tem|t[êe]m|tinha|possu\p{L}*|disp[õo]e(?:\s+de)?|juntou|guardou|est[áa]o?\s+com|(?:cliente|empresa|ele|ela)\s+conta\s+com)$FIM$RECHEIO\s*:?\s*$QUANTIA""" +
        """|$INICIO(?:saldo|caixa)$FIM(?:\s+(?:atual|dispon[íi]vel))?(?:\s+(?:de|é de|é|em))?\s*:?\s*$QUANTIA""" +
        """|(?<!(?:valor|cr[eé]dito|carta) de )(?<![\d.,])$QUANTIA\s*(?:(?:que\s+(?:est[áãa]o?|tem|t[êe]m)\s+)?(?:de\s+saldo|em\s+(?:caixa|conta|saldo|m[ãa]os|dinheiro|poupan[çc]a)|n[ao]\s+(?:conta|poupan[çc]a|caixa|banco)|guardad[oa]s?|dispon[íi]ve(?:l|is)|aplicad[oa]s?|investid[oa]s?))$FIM"""
)

private const val VALOR_ANTIGO =
    """(?:r\$\s*)?$N(?:\s*%|\s*(?:meses|m[eê]s|anos?|parcelas|vezes|reais)$FIM)?(?:\s*ao\s+(?:m[êe]s|ano))?"""
private val deAntigoPara = rx("""$INICIO(?:de)\s+$VALOR_ANTIGO\s+(?=para\s+(?:r\$\s*)?\d)""")
private val emVezDe = rx("""$INICIO(?:em vez|ao inv[eé]s|no lugar)\s+d[eo]s?\s+$VALOR_ANTIGO""")

private const val ARTIGO = """(?:(?:o|a|os|as|um|uma|esse|este|essa|esta|nosso|nossa|meu|minha|seu|sua)\s+)?"""
private const val NOME_CAMPO =
    """(valor|valores|cr[eé]dito|carta|montante|empr[eé]stimo|financiamento|prazo|parcelamento|parcelas|n[úu]mero de parcelas|quantidade de parcelas|taxa|juros|fundo de reserva|reserva|lance)$FIM"""

private val alvoDoVerbo = rx("""$FORTE\s+$ARTIGO$NOME_CAMPO""")
private val comparativo = rx(
    """$INICIO$NOME_CAMPO(?:\s+(?:mensal|anual|de juros|de administra[çc][ãa]o))?\s+(?:mais\s+)?(?:maior|menor|baix[oa]|alt[oa]|long[oa]|curt[oa])$FIM|$INICIO(?:mais|menos)\s+(prazo)$FIM"""
)

/** "em 12 meses a mais", "aumente o valor em R$ 20 mil": relativo, o app não faz a soma sozinho. */
private val relativo = rx(
    """$INICIO(?:aument|diminu|reduz|baix|suba|subir|sobe|estend|estiqu|encurt|along)\p{L}*\s+$ARTIGO$NOME_CAMPO(?:(?!para$FIM)[^;!?\n])*?$INICIO(?:em|mais)\s+(?:r\$\s*)?\d|$INICIO(?:mais|menos)\s+(?:r\$\s*\d|$N\s*(?:meses|parcelas|reais)|\d{4,})|$N\s*(?:%|meses|parcelas|reais)?\s+a\s+(?:mais|menos)$FIM|$INICIO(?:dobr\p{L}*|tripli\p{L}*|metade)\s+(?:d[oae]\s+)?$ARTIGO$NOME_CAMPO"""
)

/** A parcela é resultado da conta: não se escolhe. */
private val parcelaComoAlvo = rx(
    """$INICIO(?:parcela|presta[çc][ãa]o|mensalidade)$FIM(?:\s+mensal)?\s*(?:(?:de|para|em|é|=|:)\s*(?:r\$\s*)?\d|(?:mais\s+)?(?:menor|maior|baixa|alta)$FIM)|$FORTE\s+$ARTIGO(?:parcela|presta[çc][ãa]o|mensalidade)$FIM"""
)

private val rotuloPara = rx(
    """$INICIO(prazo|valor|taxa|juros|administra[çc][ãa]o|reserva|lance|cr[eé]dito|carta|parcelamento|montante|empr[eé]stimo|financiamento)((?:\s+(?:mensal|de juros|de administra[çc][ãa]o))?)(?:\s+para$FIM|\s*=)\s*"""
)

/** "Mude para 36": pede um número sem dizer de qual campo. */
private val semCampo = rx("""$FORTE\s+(?:para|em)\s+(?:r\$\s*)?\d""")
private val lanceDito = rx("""${INICIO}lance(?:\s+(?:livre|embutido))?(?:\s+(?:de|é|em))?\s*:?\s*($N)""")

private val semMaisNada = rx(
    """$N|r\$|%|$INICIO(?:meses|m[eê]s|anos?|parcelas|vezes|reais|mil|para|de|em|ao|a|o|com|agora|e|por|favor|meio|ent[ãa]o)$FIM|[\s,.:=-]"""
)

private val NOMES = mapOf("valor" to "valor", "prazo" to "prazo", "taxa" to "taxa", "reserva" to "fundo de reserva", "lance" to "lance")

private val PEDIR = mapOf(
    "valor" to "Informe o novo valor. Ex.: valor de R$ 100 mil.",
    "prazo" to "Informe o novo prazo em meses. Ex.: prazo de 24 meses.",
    "taxa" to "Informe a nova taxa. Ex.: taxa de 1,8% ao mês.",
    "reserva" to "Informe o novo fundo de reserva. Ex.: reserva de 3%.",
    "lance" to "Informe o novo lance. Ex.: lance de 30%."
)

private fun chaveDe(nome: String): String = nome.lowercase().let {
    when {
        "parcela" in it || it.startsWith("prazo") -> "prazo"
        it == "taxa" || it == "juros" -> "taxa"
        "reserva" in it -> "reserva"
        it == "lance" -> "lance"
        else -> "valor"
    }
}

private fun preparar(texto: String): String {
    var t = normalizarDitado(normalizar(texto)).texto.lowercase()
    t = t.replace(rx("""${INICIO}pra$FIM"""), "para")
        .replace(rx("""${INICIO}a\.\s?m\.?"""), "ao mês")
        .replace(rx("""${INICIO}a\.\s?a\.?"""), "ao ano")
        .replace(rx("""${INICIO}valor\s+d[aoe]\s+(?=(?:taxa|lance|reserva|parcela|presta|prazo|carta|cr[eé]dito))"""), "")
    for (fora in listOf(ignorado, outraUnidade, dinheiroDoCliente, deAntigoPara, emVezDe)) t = t.replace(fora, " ")
    return t
}

/**
 * [produto] e [atuais] são os da revisão de origem. Valor igual ao atual não é mudança.
 */
fun numerosDoAjuste(texto: String, produto: String, atuais: Map<String, Double>): LeituraDoAjuste {
    val consorcio = produto == "Consórcio"
    val achados = LinkedHashMap<String, LinkedHashSet<Double>>()
    val alvos = LinkedHashSet<String>()
    var falta: String? = null
    fun perguntar(p: String) {
        if (falta == null) falta = p
    }
    fun achar(campo: String, v: BigDecimal) {
        achados.getOrPut(campo) { LinkedHashSet() }.add(v.toDouble())
    }

    for (frase in preparar(texto).split(Regex("""[;!?\n]|\.(?!\d)"""))) {
        if (frase.isBlank()) continue
        if (explicacao.containsMatchIn(frase) && !pedeMudanca.containsMatchIn(frase)) continue
        if (relativo.containsMatchIn(frase)) {
            perguntar("Informe o número final, não a diferença. Ex.: prazo de 36 meses.")
            continue
        }
        if (parcelaComoAlvo.containsMatchIn(frase)) {
            perguntar("A parcela é calculada pelo app. Informe o novo valor, prazo ou taxa.")
            continue
        }
        val temVerbo = verbo.containsMatchIn(frase)
        val antes = achados.values.sumOf { it.size }
        alvoDoVerbo.findAll(frase).forEach { alvos += chaveDe(it.groupValues[1]) }
        if (temVerbo) comparativo.findAll(frase).forEach { m -> alvos += chaveDe(m.groupValues[1].ifEmpty { m.groupValues[2] }) }

        val s = rotuloPara.replace(frase) { it.groupValues[1] + it.groupValues[2] + " de " }
        val d = interpretarDitado(s)
        val soNumero = semMaisNada.replace(s, "").isEmpty()
        fun tem(p: String) = rx(p).containsMatchIn(s)
        fun ambiguo(c: CampoDitado) = d.ambiguidades.any { it.campo == c }

        if (temVerbo || soNumero || tem("""$INICIO(?:prazo|parcelamento|parcelas|presta[çc][õo]es|vezes|financiamento)$FIM""")) {
            val prazo = d.prazo
            if (prazo == null) {
                if (ambiguo(CampoDitado.PRAZO)) perguntar("Há mais de um prazo no pedido. Informe só o novo, em meses.")
            } else {
                val meses = d.prazoMeses
                if (d.unidadePrazo != Periodo.MES || meses == null) {
                    perguntar("Informe o prazo em meses. Ex.: prazo de 24 meses.")
                } else {
                    achar("prazo", meses.toBigDecimal())
                }
            }
        }

        val rotuloValor = tem("""$INICIO(?:valor|valores|cr[eé]dito|carta|montante|empr[eé]stimo|financiamento)$FIM""")
        val ancoraValor = rotuloValor ||
            soNumero ||
            temVerbo &&
            (tem("""r\$|${INICIO}reais$FIM""") || tem("""(?:$INICIO(?:para|por|e)|$VERBO)\s+\d{4,}"""))
        if (ancoraValor) {
            val valor = d.valor
            if (ambiguo(CampoDitado.VALOR)) {
                perguntar("Há mais de um valor no pedido. Informe só o novo.")
            } else if (valor != null) {
                if (d.moeda != null && d.moeda != "BRL") {
                    perguntar("O app só calcula em reais. Informe o valor em R$.")
                } else {
                    achar("valor", valor)
                }
            }
        }

        val rotuloTaxa = tem("""$INICIO(?:taxa|juros|administra[çc][ãa]o)$FIM""")
        val temPeriodo = d.taxas.any { it.periodo != null }
        if (d.taxas.isNotEmpty() && (rotuloTaxa || temPeriodo && (temVerbo || soNumero))) {
            val taxa = d.taxas.map { it.percentual to it.periodo }.distinctBy { it.first.toDouble() to it.second }.singleOrNull()
            when {
                taxa == null -> perguntar("Há mais de uma taxa no pedido. Informe só a nova.")
                consorcio && taxa.second != null ->
                    perguntar("No consórcio a taxa é a administração total do período. Ex.: taxa de administração de 18%.")
                !consorcio && taxa.second == null -> perguntar("A taxa é ao mês ou ao ano? Ex.: taxa de 1,8% ao mês.")
                !consorcio && taxa.second == Periodo.ANO -> perguntar("Informe a taxa ao mês. O app não converte taxa anual.")
                else -> achar("taxa", taxa.first)
            }
        }

        d.reserva?.let { achar("reserva", it) }
        lanceDito.find(s)?.let {
            val valor = numeroBrasileiroOuNulo(it.groupValues[1])
            if (valor != null) achar("lance", valor) else perguntar(PEDIR.getValue("lance"))
        }
        if (achados.values.sumOf { it.size } == antes && semCampo.containsMatchIn(frase)) {
            perguntar("Qual número muda? Informe valor, prazo em meses ou taxa.")
        }
    }

    (alvos - achados.keys).firstOrNull()?.let { perguntar(PEDIR.getValue(it)) }
    falta?.let { return LeituraDoAjuste.Falta(it) }

    val novos = LinkedHashMap<String, Double>()
    for ((campo, valores) in achados) {
        val v = valores.singleOrNull()
            ?: return LeituraDoAjuste.Falta("Há mais de um número para ${NOMES.getValue(campo)}. Informe só o novo.")
        if (atuais[campo]?.let { kotlin.math.abs(it - v) < 1e-9 } == true) continue
        if (!consorcio && (campo == "reserva" || campo == "lance")) {
            return LeituraDoAjuste.Falta("Fundo de reserva e lance só existem no consórcio.")
        }
        val faixa = when (campo) {
            "valor" -> 1.0..1e10
            "prazo" -> 1.0..1200.0
            "taxa" -> 0.0..1000.0
            "reserva" -> 0.0..20.0
            else -> 0.0..100.0
        }
        if (v !in faixa) return LeituraDoAjuste.Falta("Número fora do limite para ${NOMES.getValue(campo)}.")
        novos[campo] = v
    }
    return if (novos.isEmpty()) LeituraDoAjuste.SoTexto else LeituraDoAjuste.Numeros(novos)
}
