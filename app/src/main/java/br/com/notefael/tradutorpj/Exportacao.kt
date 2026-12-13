package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.text.NumberFormat
import java.text.Normalizer
import java.util.Base64
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/*
 * M21 · O que sai para o cliente (Kotlin puro). Separado do backup da biblioteca (`Biblioteca.exportar`).
 * Só explicador aprovado (D7); só campos do explicador; nada recusado pela D9.
 */

private val CAMPOS_CLIENTE = setOf(
    "produto", "cliente", "valor", "prazo", "taxa", "reserva", "lance", "explicacao", "risco", "fonte",
    "indices", "formula", "calculo", "resultado", "limiteValor", "cenarios", "selecionado"
)
private val CAMPOS_CENARIO = setOf("nome", "valor", "prazo", "taxa", "formula", "calculo")
private val CAMPOS_DO_CENARIO = listOf("valor", "prazo", "taxa", "formula", "calculo")

/** Chaves de trabalho interno. No pacote visual o JS pode usar campos próprios, então a recusa é por nome. */
private val chaveInterna = Regex("(?i)coment|interno|observa|anota|hist[oó]ric|revis|corre[cç]|confer|rascunho|pedido|atendimento|provedor|diagn|laudo")

private val data = Regex("""\b(?:\d{2}/\d{2}/\d{4}|\d{4}-\d{2}-\d{2})\b""")

/** D9 sobre um texto de saída. Datas (memória e fonte, D15) não se somam a códigos de série como documento. */
fun proibidoNaSaida(texto: String): Boolean = bloqueado(data.replace(texto, " data "))

/** Nomes dos cenários que o usuário pode escolher ao exportar. Os quatro produtos base não têm escolha. */
fun cenariosDeExportacao(produto: String, dados: String): List<String> {
    if (produto in produtos) return emptyList()
    val lista = JSONObject(dados).optJSONArray("cenarios") ?: return emptyList()
    return (0 until lista.length()).map { "${it + 1}. " + lista.getJSONObject(it).optString("nome") }
}

private fun filtrar(o: JSONObject, aceita: (String) -> Boolean): JSONObject {
    val saida = JSONObject()
    o.keys().forEach { if (aceita(it)) saida.put(it, o.get(it)) }
    return saida
}

/** Recorta o registro do leitor para o arquivo do cliente e aplica o cenário escolhido. */
fun dadosParaCliente(dadosDoLeitor: String, visual: Boolean, cenario: Int? = null): JSONObject {
    val origem = JSONObject(dadosDoLeitor)
    val saida = filtrar(origem) { if (visual) it != "visual" && !chaveInterna.containsMatchIn(it) else it in CAMPOS_CLIENTE }
    saida.optJSONArray("cenarios")?.let { lista ->
        val limpa = JSONArray()
        for (i in 0 until lista.length()) limpa.put(filtrar(lista.getJSONObject(i)) { it in CAMPOS_CENARIO })
        saida.put("cenarios", limpa)
        if (cenario != null) {
            require(cenario in 0 until limpa.length()) { "Cenário desconhecido." }
            val escolhido = limpa.getJSONObject(cenario)
            saida.put("selecionado", cenario)
            CAMPOS_DO_CENARIO.forEach { if (escolhido.has(it)) saida.put(it, escolhido.get(it)) }
            saida.remove("resultado")
        }
    }
    return saida
}

/** Identificadores do app (UUID) e limites de controle não são documento. */
private val SEM_CONFERENCIA = setOf("atendimentoId", "revisaoOrigem")
private val LIMITES = setOf("minimo", "maximo")

/** Tudo o que o JSON leva para o arquivo: chaves, textos e números inteiros (um documento pode vir como número). */
private fun textos(valor: Any?): Sequence<String> = when (valor) {
    is String -> sequenceOf(valor)
    is Number -> sequenceOf(BigDecimal(valor.toString()).stripTrailingZeros().let { if (it.scale() <= 0) it.toPlainString() else "" })
    is JSONObject -> valor.keys().asSequence().filter { it !in SEM_CONFERENCIA }.flatMap { k ->
        val v = valor.get(k)
        sequenceOf(k) + if (k in LIMITES && v is Number) emptySequence() else textos(v)
    }
    is JSONArray -> (0 until valor.length()).asSequence().flatMap { textos(valor.get(it)) }
    else -> emptySequence()
}

private val dataUri = Regex("""data:[^,"'\s()<>]*,[A-Za-z0-9+/=%._~-]*""")
private val base64 = Regex("""[A-Za-z0-9+/]{16,}={0,2}""")
private val marcacao = Regex("<[^>]*>")

private fun textoDeBase64(s: String): String? = runCatching {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Base64.getDecoder().decode(s))).toString()
}.getOrNull()?.takeIf { t -> t.none { it.isISOControl() && it !in "\n\r\t" } }

/**
 * Troca recurso embutido pelo texto que ele carrega. Binário sai da conferência: letras soltas do base64
 * formariam palavras como "ag" por acaso.
 */
private fun decodificado(texto: String): String {
    if (base64.matches(texto)) textoDeBase64(texto)?.let { return "$texto\n$it" }
    return dataUri.replace(texto) { m ->
        val corpo = m.value.substringAfter(',')
        val aberto = if (m.value.substringBefore(',').endsWith(";base64")) textoDeBase64(corpo).orEmpty()
            else runCatching { URLDecoder.decode(corpo, "UTF-8") }.getOrDefault(corpo)
        " $aberto "
    }
}

/** Partes do pacote como vão para o arquivo (recursos já no lugar) e também o texto visível, sem marcação. */
private fun textosDoVisual(html: String, css: String, js: String, recursos: JSONObject): Sequence<String> {
    fun embutido(s: String) = recursos.keys().asSequence().toList().sortedByDescending { it.length }
        .fold(s) { t, id -> t.replace("resource://$id", recursos.optString(id)) }
    val corpo = embutido(html)
    return (sequenceOf(corpo, corpo.replace(marcacao, "\n"), embutido(css), js) +
        recursos.keys().asSequence().map { recursos.optString(it) }).map(::decodificado)
}

/** D9 sobre a ficha inteira, como vai para o arquivo da biblioteca. Dados ilegíveis contam como bloqueados. */
fun temDadoBloqueado(f: Ficha): Boolean = runCatching {
    val dados = JSONObject(f.dados)
    val visual = dados.optJSONObject("visual")
    val doVisual = if (visual == null) emptySequence() else textosDoVisual(
        visual.optString("html"), visual.optString("css"), visual.optString("js"), visual.optJSONObject("recursos") ?: JSONObject()
    )
    (sequenceOf(f.cliente, f.produto) + textos(dados).map(::decodificado) + doVisual).any(::proibidoNaSaida)
}.getOrDefault(true)

/**
 * A CSP não impede o JS de navegar levando dados. Lista de recusa do que navega ou envia; não é um sandbox:
 * código ofuscado pode escapar dela.
 */
private val saidaDeDados = Regex(
    """\b(?:location|fetch|XMLHttpRequest|sendBeacon|WebSocket|EventSource|RTCPeerConnection|cookie|eval)\b""" +
        """|\.\s*(?:href|action|formAction|submit)\b|\.\s*open\s*\(|(?<![\w$.])open\s*\(|\bimport\s*\(|\bFunction\s*\(""" +
        """|\b(?:window|self|top|parent|globalThis|document|frames)\s*\[|http-equiv"""
)
private val escapeUnicode = Regex("""\\u\{?([0-9a-fA-F]{4})\}?""")
private val blocoScript = Regex("""(?is)<script.*?(?:</script>|$)""")

private fun exigirSemSaidaDeDados(visual: JSONObject) {
    val html = visual.optString("html")
    val executavel = sequenceOf(visual.optString("js")) + blocoScript.findAll(html).map { it.value } +
        marcacao.findAll(html).map { it.value }
    require(executavel.none { s -> saidaDeDados.containsMatchIn(escapeUnicode.replace(s) { it.groupValues[1].toInt(16).toChar().toString() }) }) {
        "O explicador tenta abrir ou enviar dados para fora. Ajuste o explicador."
    }
}

private val comentarioHtml = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
private val comentarioCss = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)
private val remoto = Regex("""(?i)(?:\b(?:src|href|action|poster)\s*=\s*["']?\s*(?:https?:)?//|url\(\s*["']?\s*(?:https?:)?//|@import)""")
private val scripts = Regex("""(?is)<script.*?</script>""")

private fun exigirSemIdentificador(partes: Sequence<String>) =
    require(partes.none(::proibidoNaSaida)) { "O arquivo teria dado bloqueado (CPF, CNPJ ou conta). Ajuste o explicador." }

/** Registro da ficha aprovada com os dados já recortados. Recusa rascunho e dado bloqueado. */
fun fichaParaCliente(f: Ficha, cenario: Int? = null): Ficha {
    require(f.aprovada) { "Aprove o explicador antes de enviar." }
    val visual = visualEmbutido(f.dados)
    val dados = dadosParaCliente(f.dadosDoLeitor(), visual != null, cenario)
    exigirSemIdentificador(sequenceOf(f.cliente) + textos(dados))
    if (visual != null) {
        val html = comentarioHtml.replace(visual.optString("html"), "")
        val css = comentarioCss.replace(visual.optString("css"), "")
        val js = visual.optString("js")
        val recursos = visual.optJSONObject("recursos") ?: JSONObject()
        exigirSemIdentificador(textosDoVisual(html, css, js, recursos))
        dados.put("visual", JSONObject().put("html", html).put("css", css).put("js", js).put("recursos", recursos))
    }
    return f.copy(dados = dados.toString())
}

/** HTML autocontido do cliente (D15). */
fun htmlDoCliente(f: Ficha, cenario: Int? = null): String {
    val pronta = fichaParaCliente(f, cenario)
    visualEmbutido(pronta.dados)?.let(::exigirSemSaidaDeDados)
    val saida = htmlParaLeitor(pronta)
    require(!remoto.containsMatchIn(scripts.replace(saida, ""))) { "O explicador depende de recurso da internet." }
    return saida
}

/** Nome de arquivo ASCII. Nome de cliente com dado bloqueado fica de fora. */
fun nomeArquivo(produto: String, cliente: String, versao: Int, pdf: Boolean): String {
    fun limpo(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")
        .replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(40).trim('-')
    val nome = if (bloqueado(cliente)) "" else limpo(cliente)
    var base = listOf("Tradutor-PJ", limpo(produto), nome, "v$versao").filter { it.isNotEmpty() }.joinToString("-")
    if (bloqueado(base)) base = "Tradutor-PJ-v$versao"
    return base + if (pdf) ".pdf" else ".html"
}

fun tipoMime(pdf: Boolean) = if (pdf) "application/pdf" else "text/html"

/** Textos calculados pelo leitor na tela. Vazios quando o pacote não os preenche. */
data class Tela(val rotulo: String = "", val resultado: String = "", val extra: String = "", val memoria: String = "", val campos: String = "")

data class Barra(val legenda: String, val valor: Double)
data class Bloco(val rotulo: String, val valor: String = "", val barras: List<Barra> = emptyList())

fun reais(n: Double): String = NumberFormat.getCurrencyInstance(Locale("pt", "BR")).format(n)

fun barrasDoGrafico(o: JSONObject): List<Barra> {
    val v = o.optDouble("valor", 0.0)
    val n = o.optInt("prazo", 0)
    val j = o.optDouble("taxa", 0.0) / 100
    val produto = o.optString("produto")
    val parcela = resultadoEsperado(produto, v, n, j * 100, o.optDouble("reserva", 0.0))
    return when {
        produto == "Consórcio" -> listOf(Barra("Crédito", v), Barra("Administração", v * j), Barra("Fundo de reserva", v * o.optDouble("reserva", 0.0) / 100))
        produto == "SAC × Price" && parcela != null -> listOf(Barra("SAC · primeira parcela", v / n + v * j), Barra("SAC · última parcela", v / n * (1 + j)), Barra("Price · parcela constante", parcela))
        produto == "Capital de giro" && parcela != null -> listOf(Barra("Valor tomado", v), Barra("Juros no prazo", parcela * n - v))
        produto == "Antecipação" && parcela != null -> listOf(Barra("Valor líquido", parcela), Barra("Desconto", v - parcela))
        else -> o.optJSONArray("cenarios")?.let { c ->
            (0 until c.length()).map { Barra(c.getJSONObject(it).optString("nome"), c.getJSONObject(it).optDouble("valor", 0.0)) }
        } ?: listOf(Barra("Valor de referência", v))
    }
}

/** Conteúdo do PDF em pares rótulo/valor, na ordem de leitura. */
fun blocosDoPdf(f: Ficha, cenario: Int? = null, tela: Tela = Tela()): List<Bloco> {
    val o = JSONObject(fichaParaCliente(f, cenario).dados)
    val base = f.produto in produtos
    fun t(k: String) = o.optString(k)
    val lista = o.optJSONArray("cenarios")
    val numeros = listOf("Valor: " + reais(o.optDouble("valor", 0.0)), "Meses: " + t("prazo"), "Taxa (%): " + t("taxa"))
    val campos = if (base) tela.campos.ifBlank { numeros.joinToString("\n") } else numeros.joinToString("\n")
    val calculo = if (base && tela.memoria.isNotBlank()) tela.memoria
        else listOf(t("formula"), t("calculo"), numeros.joinToString(" · ")).filter { it.isNotBlank() }.joinToString("\n")
    return listOfNotNull(
        Bloco(f.produto + " · " + f.cliente, t("explicacao")),
        lista?.takeIf { !base }?.let { Bloco("Cenário", it.getJSONObject(o.optInt("selecionado", 0)).optString("nome")) },
        Bloco(tela.rotulo.takeIf { base && it.isNotBlank() } ?: "Valor de referência",
            tela.resultado.takeIf { base && it.isNotBlank() } ?: reais(o.optDouble(if (base && o.has("resultado")) "resultado" else "valor", 0.0))),
        tela.extra.takeIf { base && it.isNotBlank() }?.let { Bloco("Detalhes", it) },
        Bloco("Condições", campos),
        Bloco("Gráfico", barras = barrasDoGrafico(o)),
        Bloco("Risco", t("risco")),
        Bloco("Como calculei", calculo),
        Bloco("Fonte", (t("fonte") + "\n" + t("indices")).trim()),
    )
}

/** Alturas de um bloco: rótulo e cada linha do valor. */
data class Medida(val rotulo: Int, val linhas: List<Int>)
/** Linhas [de, ate) do bloco numa página; o rótulo é desenhado no início de todo trecho. */
data class Trecho(val bloco: Int, val de: Int, val ate: Int, val topo: Int)

/**
 * Rótulo nunca fica sem valor: bloco que cabe numa página vai inteiro; só o maior que a página é dividido,
 * e cada parte repete o rótulo.
 */
fun paginar(blocos: List<Medida>, altura: Int, espaco: Int = 12): List<List<Trecho>> {
    val paginas = mutableListOf(mutableListOf<Trecho>())
    var y = 0
    fun virar() { paginas += mutableListOf<Trecho>(); y = 0 }
    blocos.forEachIndexed { i, m ->
        if (y > 0 && y + m.rotulo + m.linhas.sum() > altura) virar()
        var de = 0
        do {
            var ate = de
            var usado = m.rotulo
            while (ate < m.linhas.size && (ate == de || y + usado + m.linhas[ate] <= altura)) usado += m.linhas[ate++]
            paginas.last() += Trecho(i, de, ate, y)
            y += usado + espaco
            de = ate
            if (de < m.linhas.size) virar()
        } while (de < m.linhas.size)
    }
    return paginas
}
