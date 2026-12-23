package br.com.notefael.tradutorpj

import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/*
 * Os números que o gerente confirmou em "Confira antes de gerar" precisam voltar iguais da IA.
 * Vale para os quatro produtos base, em que valor, prazo e taxa têm sentido fixo. Campo vazio, com mais de um número
 * ou em unidade que o app não converte (taxa anual, por exemplo) não é conferido nem marcado como informado.
 */

private val VALOR_ESCRITO = Regex("""(?:r\$\s*)?(\d{1,3}(?:\.\d{3})+|\d+)(,\d{1,2})?\s*(mil|milh[aã]o|milh[oõ]es)?(?:\s*(?:de\s+)?reais)?""")
private val PRAZO_ESCRITO = Regex("""(\d{1,4})\s*(meses|m[eê]s|anos?)?""")
private val TAXA_ESCRITA = Regex("""(\d{1,4}(?:[.,]\d+)?)\s*%?\s*(ao m[eê]s|a\.?\s?m\.?)?""")

internal fun numerosDoPedido(produto: String, valor: String, prazo: String, taxa: String): Map<String, Double> {
    if (produto !in produtos) return emptyMap()
    fun limpo(s: String) = s.trim().lowercase()
    val lidos = LinkedHashMap<String, Double>()
    VALOR_ESCRITO.matchEntire(limpo(valor))?.let { m ->
        val numero = (m.groupValues[1].replace(".", "") + m.groupValues[2].replace(',', '.')).toDouble()
        val escala = m.groupValues[3]
        lidos["valor"] = numero * if (escala.isEmpty()) {
            1.0
        } else if (escala == "mil") {
            1e3
        } else {
            1e6
        }
    }
    PRAZO_ESCRITO.matchEntire(limpo(prazo))?.let { m ->
        lidos["prazo"] = m.groupValues[1].toDouble() * if (m.groupValues[2].startsWith("ano")) 12 else 1
    }
    TAXA_ESCRITA.matchEntire(limpo(taxa))?.let { m ->
        // No consórcio a taxa é a administração total: "ao mês" ali não é o mesmo número.
        if (produto != "Consórcio" || m.groupValues[2].isEmpty()) lidos["taxa"] = m.groupValues[1].replace(',', '.').toDouble()
    }
    return lidos
}

private val CAMPO_NA_TELA = mapOf("valor" to "Valor", "prazo" to "Meses", "taxa" to "Taxa")

/** Exigência da primeira geração. O diagnóstico cita o campo, sem levar o número. */
internal fun conferirNumerosDoPedido(pedidos: Map<String, Double>): (JSONObject) -> Diagnostico? = { o ->
    pedidos.entries.firstOrNull { (campo, esperado) -> abs(o.optDouble(campo) - esperado).let { it.isNaN() || it > 1e-6 } }
        ?.let { Diagnostico(Categoria.CALCULO, it.key, "Igual à linha '${CAMPO_NA_TELA.getValue(it.key)}: ' do pedido") }
}

private const val CHAVE_INFORMADOS = "informados"

/** Guarda no registro quais números vieram do pedido. O resto é premissa da IA. Pacote visual fica como veio. */
internal fun marcarInformados(dados: String, campos: Set<String>): String {
    val o = JSONObject(dados)
    return if (o.has("valor")) o.put(CHAVE_INFORMADOS, JSONArray(campos.sorted())).toString() else dados
}

/** O gerente informou [campo] depois da geração. Explicador antigo, sem a marca, fica como está. */
internal fun juntarInformado(registro: JSONObject, campo: String) {
    informadosDoRegistro(registro)?.let { registro.put(CHAVE_INFORMADOS, JSONArray((it + campo).sorted())) }
}

/** Registro de [dados] para ler a origem. O pacote visual não guarda a marca; na cópia de reuso, nenhum número veio do gerente. */
internal fun registroComMarca(dados: String): JSONObject = registroPlano(dados).also {
    val reuso = JSONObject(dados).optJSONObject("pedido")?.optString("modo") == MODO_REUSO
    if (reuso && !it.has(CHAVE_INFORMADOS)) it.put(CHAVE_INFORMADOS, JSONArray())
}

/** Nulo em explicador antigo, que não guardava essa marca. */
internal fun informadosDoRegistro(registro: JSONObject): Set<String>? = registro.optJSONArray(CHAVE_INFORMADOS)?.let { a ->
    (0 until a.length()).mapTo(mutableSetOf()) { a.optString(it) }
}
