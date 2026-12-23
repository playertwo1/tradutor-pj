@file:Suppress("ktlint:standard:filename")

package br.com.notefael.tradutorpj

import org.json.JSONObject

/*
 * Extração compartilhada de dados do explicador aprovado para exportações de cards e vídeo.
 * Centraliza validação de campos obrigatórios, rótulos por produto, cálculo principal, premissas e barras.
 */

internal data class ExplicadorExtraido(
    val dados: JSONObject,
    val base: Boolean,
    val explicacao: String,
    val risco: String,
    val fonte: String,
    val valor: Double,
    val prazo: Int,
    val nomeCenario: String,
    val valorPrincipal: Double,
    val rotuloPrincipal: String,
    val rotuloTaxa: String,
    val premissas: List<String>,
    val barras: List<Barra>,
    val formula: String,
    val calculo: String,
    val indices: String
)

private fun rotuloPrincipalDoProduto(produto: String): String = when (produto) {
    "Consórcio" -> "Parcela estimada"
    "SAC × Price" -> "Parcela Price"
    "Capital de giro" -> "Parcela estimada"
    "Antecipação" -> "Valor líquido"
    else -> "Valor de referência"
}

private fun rotuloTaxaDoProduto(produto: String, base: Boolean): String = when {
    produto == "Consórcio" -> "Administração total"
    base -> "Taxa mensal"
    else -> "Taxa"
}

internal fun extrairExplicador(
    f: Ficha,
    cenario: Int?,
    cenarioPadrao: String,
    incluirTaxaVazia: Boolean,
    erroValorPrazo: String
): ExplicadorExtraido {
    val o = JSONObject(fichaParaCliente(f, cenario).dados)
    fun t(k: String) = o.optString(k).trim()
    fun obrigatorio(k: String, nome: String) = t(k).also { require(it.isNotEmpty()) { "Falta $nome no explicador." } }

    val explicacao = obrigatorio("explicacao", "a explicação")
    val risco = obrigatorio("risco", "o risco")
    val fonte = obrigatorio("fonte", "a fonte")
    val valor = o.optDouble("valor", 0.0)
    val prazo = o.optInt("prazo", 0)
    require(valor > 0.0 && prazo > 0) { erroValorPrazo }

    val base = f.produto in produtos
    val taxa = t("taxa")
    val nomeCenario = o.optJSONArray("cenarios")?.takeIf { !base }
        ?.optJSONObject(o.optInt("selecionado", 0))?.optString("nome")?.trim()?.takeIf { it.isNotEmpty() }
        ?: cenarioPadrao

    // Mesma conta do leitor: nos quatro produtos o destaque é calculado; nos demais vem do registro.
    val calculado = if (base) {
        resultadoEsperado(f.produto, valor, prazo, o.optDouble("taxa", 0.0), o.optDouble("reserva", 0.0))
    } else {
        null
    }
    val valorPrincipal = calculado ?: o.optDouble(if (o.has("resultado")) "resultado" else "valor", valor)
    val rotuloPrincipal = rotuloPrincipalDoProduto(f.produto)
    val rotuloTaxa = rotuloTaxaDoProduto(f.produto, base)

    val premissas = buildList {
        add("Valor: " + reais(valor))
        add("Prazo: $prazo meses")
        if (incluirTaxaVazia || taxa.isNotEmpty()) add("$rotuloTaxa: $taxa%")
        if (o.optDouble("reserva", 0.0) > 0.0) add("Fundo de reserva: ${t("reserva")}%")
        if (o.optDouble("lance", 0.0) > 0.0) {
            add("Lance: ${t("lance")}% (${reais(valor * o.optDouble("lance") / 100.0)})")
        }
    }

    return ExplicadorExtraido(
        dados = o,
        base = base,
        explicacao = explicacao,
        risco = risco,
        fonte = fonte,
        valor = valor,
        prazo = prazo,
        nomeCenario = nomeCenario,
        valorPrincipal = valorPrincipal,
        rotuloPrincipal = rotuloPrincipal,
        rotuloTaxa = rotuloTaxa,
        premissas = premissas,
        barras = barrasDoGrafico(o),
        formula = t("formula"),
        calculo = t("calculo"),
        indices = t("indices")
    )
}
