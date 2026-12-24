package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.text.Normalizer

/**
 * Parte pura do ditado (M15.3 e M15.4): normaliza números falados em pt-BR e extrai os campos do pedido.
 * Nada daqui sai do aparelho.
 */

private val regexInvisiveis = Regex("""\p{Cf}""")
private val regexQuebras = Regex("""[\u2028\u2029]|\r\n?""")
private val regexEspacos = Regex("""(?:[^\S\n]|\p{Zs})+""")
private val regexMilharBr = Regex("""\d{1,3}(\.\d{3})+(,\d+)?""")

private fun jaNormalizado(s: String): Boolean {
    if (s.isEmpty()) return true
    if (s[0] <= ' ' || s[s.lastIndex] <= ' ') return false
    var anteriorEspaco = false
    for (i in s.indices) {
        val c = s[i]
        val ok = (c == '\n') || (c in ' '..'~') || (c in '\u00C0'..'\u00FF')
        if (!ok) return false
        if (c == ' ') {
            if (anteriorEspaco) return false
            anteriorEspaco = true
        } else {
            anteriorEspaco = false
        }
    }
    return true
}

/** Remove invisíveis, converte largura e espaços especiais. Preserva quebras de linha, que delimitam o alcance das palavras-chave. */
fun normalizar(s: String): String = if (jaNormalizado(s)) {
    s
} else {
    Normalizer.normalize(s, Normalizer.Form.NFKC)
        .replace(regexInvisiveis, "")
        .replace(regexQuebras, "\n")
        .replace(regexEspacos, " ")
        .trim()
}

/** Interpreta número digitado em formato brasileiro ("1.200", "200.000,50", "1,45", "1.5") sem lançar exceção. */
internal fun lerNumeroBr(s: String): BigDecimal? = when {
    regexMilharBr.matches(s) -> s.replace(".", "").replace(',', '.')
    else -> s.replace(',', '.')
}.toBigDecimalOrNull()

data class CorrecaoDitado(val original: String, val normalizado: String)

data class Normalizado(val original: String, val texto: String, val correcoes: List<CorrecaoDitado>)

enum class Periodo { MES, ANO }

enum class CampoDitado { PRODUTO, VALOR, PRAZO, TAXA }

data class Ambiguidade(val campo: CampoDitado, val trecho: String, val pergunta: String)

/** [periodo] nulo: não foi dito. No consórcio é a administração total; nos demais, gera ambiguidade. */
data class TaxaDitada(val percentual: BigDecimal, val periodo: Periodo?)

/** [prazo] fica na unidade dita ([unidadePrazo]); nada é convertido sem unidade explícita. */
data class PedidoDitado(
    val original: String,
    val texto: String,
    val correcoes: List<CorrecaoDitado>,
    val produto: String?,
    val cliente: String?,
    val moeda: String?,
    val valor: BigDecimal?,
    val prazo: BigDecimal?,
    val unidadePrazo: Periodo?,
    val taxas: List<TaxaDitada>,
    val reserva: BigDecimal?,
    val ambiguidades: List<Ambiguidade>
) {
    /** Só existe quando a unidade foi dita. */
    val prazoMeses: Int?
        get() = when (unidadePrazo) {
            Periodo.MES -> prazo
            Periodo.ANO -> prazo?.multiply(BigDecimal(12))
            null -> null
        }?.let { runCatching { it.intValueExact() }.getOrNull() }
}

// ---------- Números falados ----------

private val unidadesFaladas = mapOf(
    "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "três" to 3, "tres" to 3, "quatro" to 4,
    "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9
)
private val dezADezenove = mapOf(
    "dez" to 10, "onze" to 11, "doze" to 12, "treze" to 13, "quatorze" to 14, "catorze" to 14,
    "quinze" to 15, "dezesseis" to 16, "dezessete" to 17, "dezoito" to 18, "dezenove" to 19
)
private val dezenas = mapOf(
    "vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50, "cinqüenta" to 50,
    "sessenta" to 60, "setenta" to 70, "oitenta" to 80, "noventa" to 90
)
private val centenas = mapOf(
    "cem" to 100, "cento" to 100, "duzentos" to 200, "duzentas" to 200, "trezentos" to 300, "trezentas" to 300,
    "quatrocentos" to 400, "quatrocentas" to 400, "quinhentos" to 500, "quinhentas" to 500,
    "seiscentos" to 600, "seiscentas" to 600, "setecentos" to 700, "setecentas" to 700,
    "oitocentos" to 800, "oitocentas" to 800, "novecentos" to 900, "novecentas" to 900
)
private val escalas = mapOf(
    "mil" to BigDecimal("1000"), "milhão" to BigDecimal("1000000"), "milhões" to BigDecimal("1000000"),
    "milhao" to BigDecimal("1000000"), "milhoes" to BigDecimal("1000000"),
    "bilhão" to BigDecimal("1000000000"), "bilhões" to BigDecimal("1000000000"),
    "bilhao" to BigDecimal("1000000000"), "bilhoes" to BigDecimal("1000000000")
)
private val unidadesDeMedida = setOf("mês", "mes", "meses", "ano", "anos", "parcelas", "vezes", "reais")
private val antesDeNumero = Regex("""(?i)(?:\b(?:taxa|prazo|reserva|valor|cr[eé]dito|carta)(?:\s+(?:de|é|em))?\s*:?|r\$)\s*$""")

private class Token(val texto: String, val inicio: Int, val fim: Int) {
    val min = texto.lowercase()
    val digito = texto[0].isDigit()
}

private class Lido(val valor: BigDecimal, val prox: Int)

private class Leitor(val t: List<Token>) {
    private fun min(i: Int) = t.getOrNull(i)?.min

    fun porCento(i: Int): Int = when {
        min(i) == "%" || min(i) == "porcento" -> i + 1
        min(i) == "por" && min(i + 1) == "cento" -> i + 2
        else -> i
    }

    private fun meio(i: Int) = min(i) == "meio" || min(i) == "meia"

    private fun grupo(i: Int): Lido? {
        val tk = t.getOrNull(i) ?: return null
        if (tk.digito) return digitos(tk.min)?.let { Lido(it, i + 1) }
        val w = tk.min
        if (w == "cento" && (min(i - 1) == "por" || min(i + 1) != "e")) return null
        var soma = 0
        var j = i + 1
        fun junta(mapa: Map<String, Int>): Boolean {
            if (min(j) != "e") return false
            val v = mapa[min(j + 1)] ?: return false
            soma += v
            j += 2
            return true
        }
        when {
            w in centenas -> {
                soma = centenas.getValue(w)
                if (w != "cem" && !junta(dezADezenove)) {
                    junta(dezenas)
                    junta(unidadesFaladas)
                }
            }
            w in dezenas -> {
                soma = dezenas.getValue(w)
                junta(unidadesFaladas)
            }
            else -> soma = dezADezenove[w] ?: unidadesFaladas[w] ?: if (w == "zero") 0 else return null
        }
        return Lido(soma.toBigDecimal(), j)
    }

    /** "1.200", "200.000,50", "1,45" e "1.5". */
    private fun digitos(s: String): BigDecimal? = lerNumeroBr(s)

    private fun decimal(i: Int): Lido? {
        val inteiro = grupo(i) ?: return null
        var j = inteiro.prox
        if (min(j) != "vírgula" && min(j) != "virgula") return inteiro
        j++
        val casas = StringBuilder()
        // Zeros e algarismos soltos ("zero cinco", "quatro cinco") ou um grupo ("quarenta e cinco").
        while (true) {
            val g = grupo(j) ?: break
            val solto = min(j) == "zero" || g.prox == j + 1
            casas.append(if (t[j].digito) t[j].texto else g.valor.toPlainString())
            j = g.prox
            if (!solto || g.valor >= BigDecimal.TEN) break
            val seguinte = min(j)
            if (seguinte != "zero" && seguinte !in unidadesFaladas) break
        }
        if (casas.isEmpty() || inteiro.valor.scale() > 0) return inteiro
        val v = "${inteiro.valor.toPlainString()}.$casas".toBigDecimalOrNull() ?: return inteiro
        return Lido(v, j)
    }

    /** Maior número que começa em [i], com escalas, "vírgula" e "e meio". */
    fun numero(i: Int): Lido? {
        var total = BigDecimal.ZERO
        var teto: BigDecimal? = null
        var j = i
        while (true) {
            var comE = false
            if (teto != null && min(j) == "e") {
                j++
                comE = true
            }
            val inicioGrupo = j
            var g = when {
                teto == null && min(j) in escalas -> Lido(BigDecimal.ONE, j)
                teto == null && meio(j) && (min(j + 1) in escalas || porCento(j + 1) > j + 1) ->
                    Lido(BigDecimal("0.5"), j + 1)
                else -> decimal(j)
            }
            if (g != null &&
                min(g.prox) == "e" &&
                meio(g.prox + 1) &&
                (min(g.prox + 2) in escalas || porCento(g.prox + 2) > g.prox + 2)
            ) {
                g = Lido(g.valor + BigDecimal("0.5"), g.prox + 2)
            }
            val escala = g?.let { escalas[min(it.prox)] }
            if (teto != null) {
                // Depois de "mil", só continua com o que é claramente o mesmo número.
                val segue = g != null &&
                    g.valor < teto &&
                    (
                        if (escala != null) {
                            escala < teto
                        } else {
                            (comE || min(inicioGrupo) in centenas) &&
                                (min(g.prox) == "reais" || min(g.prox) !in unidadesDeMedida) &&
                                porCento(g.prox) == g.prox
                        }
                        )
                if (!segue) return Lido(total, if (comE) inicioGrupo - 1 else inicioGrupo)
            }
            if (g == null) return null
            if (escala == null || (teto != null && escala >= teto)) return Lido(total + g.valor, g.prox)
            total += g.valor * escala
            teto = escala
            j = g.prox + 1
            if (min(j) == "e" && meio(j + 1)) return Lido(total + escala.divide(BigDecimal(2)), j + 2)
        }
    }
}

private fun tokens(s: String) = Regex("""\p{L}+|\d+(?:[.,]\d+)*|\S""").findAll(s)
    .map { Token(it.value, it.range.first, it.range.last + 1) }.toList()

private fun escrever(v: BigDecimal): String = (if (v.signum() == 0) "0" else v.stripTrailingZeros().toPlainString()).replace('.', ',')

private fun converter(s: String): Normalizado {
    val t = tokens(s)
    val leitor = Leitor(t)
    val correcoes = mutableListOf<CorrecaoDitado>()
    val saida = StringBuilder()
    var copiado = 0
    var i = 0
    while (i < t.size) {
        val lido = leitor.numero(i)
        if (lido == null) {
            i++
            continue
        }
        val pct = leitor.porCento(lido.prox)
        val fim = maxOf(pct, lido.prox)
        val so = lido.prox == i + 1
        // Palavra solta ("um consórcio", "Dois Irmãos") só vira número com unidade ou rótulo ao lado.
        val converte = when {
            t[i].digito && so -> pct > lido.prox
            !so || pct > lido.prox -> true
            else -> t.getOrNull(lido.prox)?.min in unidadesDeMedida ||
                (t[i].min != "um" && t[i].min != "uma" && antesDeNumero.containsMatchIn(s.substring(0, t[i].inicio)))
        }
        if (converte) {
            val original = s.substring(t[i].inicio, t[fim - 1].fim)
            val numero = if (t[i].digito && so) t[i].texto else escrever(lido.valor)
            val novo = numero + if (pct > lido.prox) "%" else ""
            if (novo != original) {
                saida.append(s, copiado, t[i].inicio).append(novo)
                copiado = t[fim - 1].fim
                correcoes += CorrecaoDitado(original, novo)
            }
        }
        i = fim
    }
    saida.append(s, copiado, s.length)
    return Normalizado(s, saida.toString(), correcoes)
}

/** Preserva o texto original e lista cada troca (original → normalizado). */
fun normalizarDitado(texto: String): Normalizado = converter(texto).copy(original = texto)

// ---------- Extração ----------

// Ponto com 1 ou 2 casas é decimal ("2.1"); com 3 é milhar ("80.000").
internal const val NUM = """(?:\d+\.\d{1,2}(?!\.?\d)|\d+(?:\.\d{3})*(?:,\d+)?)"""

private val pontoDecimal = Regex("""\d+\.\d{1,2}""")

private fun numeroDe(s: String) = (if (pontoDecimal.matches(s)) s else s.replace(".", "").replace(',', '.')).toBigDecimal()

private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

private val produtosDitados = listOf(
    "Consórcio" to rx("""cons[oó]rcio"""),
    "SAC × Price" to rx("""\b(?:sac|price)\b"""),
    "Capital de giro" to rx("""capital de giro"""),
    "Antecipação" to rx("""antecip(?:a[çc][ãa]o|ar)"""),
    // M41: só o token CNC explícito. "Estudo de caso" sozinho não vira CNC.
    "Equipamento CNC" to rx("""\bcnc\b""")
)

private val periodoMes = rx("""^\s*(?:ao m[êe]s\b|por m[êe]s\b|a\.\s?m\.?|mensa(?:l|is)\b)""")
private val periodoAno = rx("""^\s*(?:ao ano\b|por ano\b|a\.\s?a\.?|anua(?:l|is)\b)""")

private const val PARADA =
    """com|sem|de\s+r\$|de\s+\d|no|na|em|valor|cr[eé]dito|prazo|taxa|reserva|cons[oó]rcio|capital|antecip\w*|sac|price|quer|para"""
private const val NOME = """((?:(?!(?:$PARADA)(?![\p{L}]))[\p{L}&][\p{L}\d&'-]*\s*)+)"""
private val clienteRotulado = rx("""\b(?:cliente|empresa)\s+(?:(?:é|se chama|chamad[oa])\s+)?(?:(?:a|o)\s+)?$NOME""")
private val clientePara = rx("""\bpara\s+(?:(?:a|o)\s+)?$NOME""")

private fun cliente(t: String): String? {
    val nome = clienteRotulado.find(t)?.groupValues?.get(1)
        ?: clientePara.findAll(t).map { it.groupValues[1] }.firstOrNull { it.first().isUpperCase() }
    return nome?.trim()?.ifEmpty { null }
}

internal class ReservaELance(val trechos: List<IntRange>, val reserva: String?)

private val percentualAntesDoNome =
    rx("""(?<![\d.,])($NUM)\s*(?:%|por\s?cento)\s*(?:(?:de|do|como|para(?:\s+o)?)\s+)(?:fundo\s+de\s+)?(reserva|lance)(?![\p{L}])""")
private val reservaDepoisDoNome = rx(
    """(?<![\p{L}])reserva(?:\s+(?:de|é|e|em|seja|para)(?![\p{L}])){0,2}\s*:?\s*($NUM)(?!\d|[.,]\d|\s*mil)\s*(?:%|por\s?cento)?"""
)
private val lanceDepoisDoNome =
    rx("""(?<![\p{L}])lance(?:\s+(?:livre|embutido))?(?:\s+(?:de|é|e)(?![\p{L}]))?\s*:?\s*$NUM\s*(?:%|por\s?cento)""")

/** Percentual de reserva ou de lance, antes ou depois do nome. Nenhum deles é taxa. */
internal fun reservaELance(t: String): ReservaELance {
    val trechos = mutableListOf<IntRange>()
    var reserva: String? = null
    fun guardar(m: MatchResult, valor: String?) {
        if (trechos.any { m.range.first <= it.last && it.first <= m.range.last }) return
        trechos += m.range
        if (reserva == null) reserva = valor
    }
    percentualAntesDoNome.findAll(t).forEach { m ->
        guardar(m, m.groupValues[1].takeIf { m.groupValues[2].equals("reserva", ignoreCase = true) })
    }
    reservaDepoisDoNome.findAll(t).forEach { guardar(it, it.groupValues[1]) }
    lanceDepoisDoNome.findAll(t).forEach { guardar(it, null) }
    return ReservaELance(trechos, reserva)
}

// ---------- M67.3 · Prazo dito como gente fala. Só prazo: taxa e período nunca são deduzidos. ----------

private val palavrasDePrazo = (unidadesFaladas.keys + dezADezenove.keys + dezenas.keys + centenas.keys).joinToString("|")
private val numeroDePrazo = """(?:\d+|(?:$palavrasDePrazo)(?:\s+e\s+(?:$palavrasDePrazo))*)(?![\p{L}])"""
private val mesesEmPalavras = rx("""(?<![\p{L}\d])(?:$palavrasDePrazo)(?:\s+e\s+(?:$palavrasDePrazo))*\s+m[eê]s(?:es)?(?![\p{L}])""")

// "Uns dois anos" só é prazo como resposta ou depois de "em", "por", "prazo". "Há uns dois anos" é história.
private val anosAproximados = rx(
    """(?:^|[.,;:!?\n]|(?<![\p{L}])(?:em|por|s[aã]o|seriam?|acho que|talvez|melhor|na verdade|prazo(?:\s+(?:de|é|e|em|seria)){0,2}))\s*""" +
        """((?:uns|umas|cerca de|em torno de|mais ou menos|aproximadamente)\s+$numeroDePrazo\s+anos?(?![\p{L}])(?:\s+e\s+meio)?)""" +
        """(?!\s+(?:atr[aá]s|pra c[aá]|para c[aá]|de(?!\s+prazo)(?![\p{L}])))"""
)

/** [aproximado]: anos ditos com "uns", "cerca de"... O app converte e mostra o que entendeu. */
internal data class PrazoFalado(val inicio: Int, val trecho: String, val meses: Int, val aproximado: Boolean)

internal fun prazosFalados(texto: String): List<PrazoFalado> {
    fun ler(g: MatchGroup, aproximado: Boolean) = interpretarDitado(g.value).prazoMeses
        ?.takeIf { aproximado || it > 1 }
        ?.let { PrazoFalado(g.range.first, g.value, it, aproximado) }
    return mesesEmPalavras.findAll(texto).mapNotNull { ler(it.groups[0]!!, false) }.toList() +
        anosAproximados.findAll(texto).mapNotNull { ler(it.groups[1]!!, true) }.toList()
}

fun interpretarDitado(falado: String): PedidoDitado {
    val n = normalizarDitado(falado)
    val t = n.texto
    val ambiguidades = mutableListOf<Ambiguidade>()
    val usados = mutableListOf<IntRange>()
    fun livre(r: IntRange) = usados.none { r.first <= it.last && it.first <= r.last }

    val achadosProduto = produtosDitados.filter { it.second.containsMatchIn(t) }.map { it.first }
    val produto = achadosProduto.singleOrNull()
    if (achadosProduto.size > 1) {
        ambiguidades += Ambiguidade(
            CampoDitado.PRODUTO,
            achadosProduto.joinToString(),
            "Qual é o produto?"
        )
    }
    // M41: estudo de caso sem produto explícito não recebe produto por suposição.
    if (achadosProduto.isEmpty() && rx("""estudo de caso""").containsMatchIn(t)) {
        ambiguidades += Ambiguidade(
            CampoDitado.PRODUTO,
            "estudo de caso",
            "Qual é o produto deste estudo de caso?"
        )
    }

    val foraDaTaxa = reservaELance(t)
    val reserva = foraDaTaxa.reserva?.let(::numeroDe)
    usados += foraDaTaxa.trechos

    // Taxas: todo percentual, ou número logo após "taxa"/"juros".
    val taxas = mutableListOf<TaxaDitada>()
    val candidatas = (
        rx("""($NUM)\s*%""").findAll(t) +
            rx("""\b(?:taxa|juros)(?:\s+(?:mensal|anual))?(?:\s+de\s+administra[çc][ãa]o)?(?:\s+(?:de|é|em))?\s*:?\s*($NUM)(?![\d.,%])""")
                .findAll(t)
        ).sortedBy { it.groups[1]!!.range.first }
    for (m in candidatas) {
        val g = m.groups[1]!!
        if (!livre(g.range)) continue
        var fim = g.range.last + 1
        if (t.getOrNull(fim) == '%') fim++
        val depois = t.substring(fim)
        val antes = t.substring(0, g.range.first).takeLast(30)
        val periodo = when {
            periodoMes.containsMatchIn(depois) -> Periodo.MES
            periodoAno.containsMatchIn(depois) -> Periodo.ANO
            rx("""\b(?:taxa|juros) (?:mensal|mensais)\b[^\d%]*$""").containsMatchIn(antes) -> Periodo.MES
            rx("""\b(?:taxa|juros) (?:anual|anuais)\b[^\d%]*$""").containsMatchIn(antes) -> Periodo.ANO
            else -> null
        }
        taxas += TaxaDitada(numeroDe(g.value), periodo)
        usados += g.range.first until fim
        val administracao = produto == "Consórcio" || rx("""administra""").containsMatchIn(antes)
        if (periodo == null && !administracao) {
            ambiguidades += Ambiguidade(
                CampoDitado.TAXA,
                t.substring(g.range.first, fim),
                "A taxa é ao mês ou ao ano?"
            )
        }
    }

    var prazo: BigDecimal? = null
    var unidade: Periodo? = null
    val comUnidade = rx("""($NUM)\s*(anos?|m[eê]s(?:es)?)(?![\p{L}])(?:\s+e\s+(meio|($NUM)\s*m[eê]s(?:es)?))?""")
        .findAll(t).filter { livre(it.range) }.toList()
    val prazos = comUnidade.map { m ->
        val numero = numeroDe(m.groupValues[1])
        val anos = m.groupValues[2].startsWith("a", ignoreCase = true)
        usados += m.range
        when {
            anos && m.groupValues[3].isNotEmpty() -> {
                val resto = if (m.groupValues[4].isEmpty()) BigDecimal(6) else numeroDe(m.groupValues[4])
                numero * BigDecimal(12) + resto to Periodo.MES
            }
            else -> numero to if (anos) Periodo.ANO else Periodo.MES
        }
    }
    if (prazos.isNotEmpty()) {
        if (prazos.distinct().size == 1) {
            prazo = prazos[0].first
            unidade = prazos[0].second
        } else {
            ambiguidades += Ambiguidade(
                CampoDitado.PRAZO,
                comUnidade.joinToString(" / ") { it.value },
                "Qual é o prazo?"
            )
        }
    } else {
        val semUnidade = rx("""\bprazo(?:\s+(?:de|é|em))?\s*:?\s*($NUM)""").find(t)
            ?: rx("""($NUM)\s*(?:parcelas|presta[çc][õo]es|vezes)(\s+mensais)?""").find(t)
        if (semUnidade != null) {
            prazo = numeroDe(semUnidade.groupValues[1])
            usados += semUnidade.range
            if (semUnidade.groupValues.getOrNull(2).isNullOrEmpty()) {
                ambiguidades += Ambiguidade(
                    CampoDitado.PRAZO,
                    semUnidade.value,
                    "O prazo é em meses ou anos?"
                )
            } else {
                unidade = Periodo.MES
            }
        }
    }

    val moeda = when {
        rx("""US\$|d[óo]lar""").containsMatchIn(t) -> "USD"
        rx("""€|\beuros?\b""").containsMatchIn(t) -> "EUR"
        rx("""R\$|\breais\b|\breal\b""").containsMatchIn(t) -> "BRL"
        else -> null
    }
    // Com moeda ou rótulo vale mais que número solto.
    val marcados = rx("""(?:(?:R\$|US\$|€)\s*|\b(?:valor|cr[eé]dito|carta)(?:\s+(?:de|é|em))?\s*:?\s*(?:R\$\s*)?)($NUM)|($NUM)\s*(?:de\s+)?(?:reais|d[óo]lares|euros)""")
        .findAll(t).mapNotNull { it.groups[1] ?: it.groups[2] }.filter { livre(it.range) }.toList()
    val valores = marcados.ifEmpty {
        Regex("""(?<![\d.,])$NUM(?![\d%])""").findAll(t)
            .filter { livre(it.range) && numeroDe(it.value) >= BigDecimal(100) }
            .map { MatchGroup(it.value, it.range) }.toList()
    }.map { numeroDe(it.value) }.distinct()
    if (valores.size > 1) {
        ambiguidades += Ambiguidade(
            CampoDitado.VALOR,
            valores.joinToString(" / ") { escrever(it) },
            "Qual é o valor?"
        )
    }

    return PedidoDitado(
        original = falado, texto = t, correcoes = n.correcoes, produto = produto, cliente = cliente(t),
        moeda = moeda, valor = valores.singleOrNull(), prazo = prazo, unidadePrazo = unidade, taxas = taxas,
        reserva = reserva, ambiguidades = ambiguidades
    )
}
