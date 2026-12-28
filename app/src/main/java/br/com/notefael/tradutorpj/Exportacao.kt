package br.com.notefael.tradutorpj

import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/*
 * M21 · O que sai para o cliente (Kotlin puro). Separado do backup da biblioteca (`Biblioteca.exportar`).
 * Só explicador aprovado (D7); só campos do explicador.
 */

private val CAMPOS_CLIENTE = setOf(
    "produto", "cliente", "valor", "prazo", "taxa", "reserva", "lance", "explicacao", "risco", "fonte",
    "indices", "formula", "calculo", "resultado", "limiteValor", "cenarios", "selecionado"
)
private val CAMPOS_CENARIO = setOf("nome", "valor", "prazo", "taxa", "formula", "calculo")
private val CAMPOS_DO_CENARIO = listOf("valor", "prazo", "taxa", "formula", "calculo")

/** Chaves de trabalho interno. No pacote visual o JS pode usar campos próprios, então a recusa é por nome. */
private val chaveInterna = Regex("(?i)coment|interno|observa|anota|hist[oó]ric|revis|corre[cç]|confer|rascunho|pedido|atendimento|provedor|diagn|laudo")

/** Nomes dos cenários que o usuário pode escolher ao exportar. Os quatro produtos base não têm escolha. */
fun cenariosDeExportacao(produto: String, dados: String): List<String> {
    if (produto in produtos) return emptyList()
    val lista = runCatching { registroPlano(dados).optJSONArray("cenarios") }.getOrNull() ?: return emptyList()
    return (0 until lista.length()).map { "${it + 1}. " + lista.optJSONObject(it)?.optString("nome").orEmpty() }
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

/** Dados que não abrem como JSON: a ficha não entra nem sai pelo arquivo da biblioteca. */
fun fichaIlegivel(f: Ficha): Boolean = runCatching { JSONObject(f.dados) }.isFailure

/**
 * A CSP não impede o JS de navegar levando dados. Lista de recusa do que navega ou envia; não é um sandbox:
 * código ofuscado pode escapar dela.
 */
private val saidaDeDados = Regex(
    """\b(?:location|fetch|XMLHttpRequest|sendBeacon|WebSocket|EventSource|RTCPeerConnection|cookie|eval)\b""" +
        """|\.\s*(?:href|action|formAction|submit)\b|\.\s*open\s*\(|(?<![\w$.])open\s*\(|\bimport\s*\(|\bFunction\s*\(""" +
        """|\b(?:window|self|top|parent|globalThis|document|frames)\s*\[|http-equiv"""
)
private val marcacao = Regex("<[^>]*>")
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

/** Rótulo padronizado para arquivos exportados a partir de exploração ao vivo. */
fun rotuloExploracao(versao: Int): String = "Cenário: exploração (base aprovada v$versao)"

private fun exploracaoValidada(f: Ficha, exploracao: String?): String? {
    if (exploracao == null) return null
    val base = f.dadosDoLeitor()
    val validado = requireNotNull(estadoDeExploracao(base, exploracao, f.controlesDoPacote())) {
        "A exploração contém fórmula ou valores fora dos limites aprovados. Restaure os valores antes de enviar."
    }
    return if (webViewJsonEquivalente(validado, base)) null else validado
}

private fun rotularHtmlExploracao(saida: String, versao: Int): String {
    val rotulo = rotuloExploracao(versao)
    val alvoJs = "el('cenario').textContent='Cenário: '+nome;"
    if (saida.contains(alvoJs)) {
        return saida
            .replace("<p id=\"cenario\"></p>", "<p id=\"cenario\">$rotulo</p>")
            .replace(alvoJs, "el('cenario').textContent=${JSONObject.quote(rotulo)};")
    }
    return saida.replaceFirst("<footer>", "<p id=\"cenario-exportacao\">$rotulo</p><footer>")
}

/** Registro da ficha aprovada com os dados já recortados. Recusa rascunho. */
fun fichaParaCliente(f: Ficha, cenario: Int? = null, exploracao: String? = null): Ficha {
    require(f.aprovada) { "Aprove o explicador antes de enviar." }
    val validado = exploracaoValidada(f, exploracao)
    val visual = visualEmbutido(f.dados)
    // A exploração já diz o cenário que estava na tela: o escolhido na central não pode trocar os números dela.
    val dados = dadosParaCliente(validado ?: f.dadosDoLeitor(), visual != null, if (validado == null) cenario else null)
    if (validado != null &&
        f.produto !in produtos &&
        f.controlesDoPacote() == null &&
        dados.optInt("selecionado", 0) != JSONObject(f.dadosDoLeitor()).optInt("selecionado", 0)
    ) {
        // O resultado gravado é do cenário aprovado, não do explorado.
        dados.remove("resultado")
    }
    if (validado != null && f.produto in produtos) {
        val parcela = resultadoEsperado(
            f.produto,
            dados.optDouble("valor", 0.0),
            dados.optInt("prazo", 1).coerceAtLeast(1),
            dados.optDouble("taxa", 0.0),
            dados.optDouble("reserva", 0.0)
        )
        if (parcela != null) dados.put("resultado", Math.round(parcela * 100.0) / 100.0)
    }
    if (visual != null) {
        val html = comentarioHtml.replace(visual.optString("html"), "")
        val css = comentarioCss.replace(visual.optString("css"), "")
        val js = visual.optString("js")
        val recursos = visual.optJSONObject("recursos") ?: JSONObject()
        dados.put("visual", JSONObject().put("html", html).put("css", css).put("js", js).put("recursos", recursos))
    }
    return f.copy(dados = dados.toString())
}

const val TITULO_ORIGENS = "De onde vêm os números"

private val NOMES_DE_CAMPO = mapOf(
    "valor" to "Valor",
    "prazo" to "Prazo",
    "taxa" to "Taxa",
    "reserva" to "Fundo de reserva",
    "lance" to "Lance",
    "resultado" to "Resultado"
)
private val CAMPOS_EM_REAIS = setOf("valor", "total pago", "desconto", "total Price", "total", "primeira parcela SAC", "última parcela SAC", "lance em reais")

private fun valorLegivel(campo: String, valor: String, produto: String): String {
    val chave = campo.substringAfterLast(" · ")
    if (campo.startsWith("SGS ")) return valor.replace('.', ',')
    val x = valor.toDoubleOrNull() ?: return valor
    val numero = x.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
    return when {
        chave in CAMPOS_EM_REAIS || (chave == "resultado" && produto in produtos) -> reais(x)
        chave == "prazo" -> "$numero meses"
        chave == "taxa" || chave == "reserva" || chave == "lance" -> "$numero%"
        else -> valor
    }
}

private fun mesmoNumero(a: String, b: String): Boolean {
    val x = a.toBigDecimalOrNull() ?: return a == b
    val y = b.toBigDecimalOrNull() ?: return false
    return x.compareTo(y) == 0
}

/** Uma linha de origem. [curta] é o formato do vídeo; [completa] leva também a explicação. */
internal data class LinhaOrigem(val nome: String, val valor: String, val rotulo: String, val detalhe: String) {
    val curta: String get() = "$nome: $valor · $rotulo"
    val completa: String get() = "$curta. $detalhe"
}

internal const val NOTA_DADO_OFICIAL = "Dado oficial não é cotação de hoje."

/**
 * M26 · Uma linha por número do arquivo do cliente. O que difere do aprovado (cenário escolhido ou exploração)
 * sai como hipótese alterada, nunca com a origem do aprovado. Os cenários em si são os do aprovado.
 */
internal fun linhasDeOrigem(aprovada: Ficha, pronta: Ficha): List<LinhaOrigem> {
    val originais = origensDoExplicador(aprovada).associateBy { it.campo }
    val exportados = origensDoExplicador(pronta).filterNot { it.campo.startsWith("cenário ") } +
        originais.values.filter { it.campo.startsWith("cenário ") }
    return exportados
        // Fora do consórcio, os produtos base não usam nem mostram reserva e lance.
        .filterNot { aprovada.produto != "Consórcio" && (it.campo == "reserva" || it.campo == "lance") && (aprovada.produto in produtos || mesmoNumero(it.valor, "0")) }
        .map { item ->
            val nome = NOMES_DE_CAMPO[item.campo] ?: item.campo.replaceFirstChar { it.uppercase() }
            val valor = valorLegivel(item.campo, item.valor, aprovada.produto)
            val antes = originais[item.campo]
            if (antes != null && !mesmoNumero(antes.valor, item.valor)) {
                val conta = if (item.origem == OrigemNumero.CALCULADA) " Recalculado na simulação. ${item.detalhe}" else ""
                val detalhe = "No aprovado: ${valorLegivel(antes.campo, antes.valor, aprovada.produto)}.$conta"
                LinhaOrigem(nome, valor, "Hipótese alterada (simulação)", detalhe)
            } else {
                // O arquivo do cliente não leva a marca do que veio do pedido: ela está só no aprovado.
                val origem = if (item.origem == OrigemNumero.INFORMADA && antes != null) antes else item
                LinhaOrigem(nome, valor, origem.origem.rotulo, origem.detalhe)
            }
        }
}

internal fun notasDeOrigem(aprovada: Ficha, pronta: Ficha): List<String> = linhasDeOrigem(aprovada, pronta).map { it.completa } + rodapeDasOrigens(pronta)

/** Referência citada e o limite da leitura sem internet. */
internal fun rodapeDasOrigens(pronta: Ficha): List<String> {
    val fonte = JSONObject(pronta.dados).optString("fonte").trim()
    val referencia = if (fonte.isEmpty()) {
        "Nenhuma referência registrada."
    } else {
        "Referência citada no explicador (texto guardado, sem conferência de link): $fonte"
    }
    return listOf(referencia, "Valores deste arquivo, lidos sem internet. $NOTA_DADO_OFICIAL")
}

private fun escaparHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** Seção estática antes do aviso do rodapé. Não depende de script nem de rede. */
private fun comOrigens(saida: String, linhas: List<String>): String {
    val itens = linhas.joinToString("") { "<li>${escaparHtml(it)}</li>" }
    val rodape = "<footer>$aviso</footer>"
    val secao = "<section id=\"origens\"><h2 style=\"font-size:1.1rem\">$TITULO_ORIGENS</h2>" +
        "<p>Se você mudar os controles, o novo número é simulação.</p><ul>$itens</ul></section>"
    return saida.replaceFirst(rodape, secao + rodape)
}

/** HTML autocontido do cliente (D15). */
fun htmlDoCliente(f: Ficha, cenario: Int? = null, exploracao: String? = null): String {
    val validado = exploracaoValidada(f, exploracao)
    val pronta = fichaParaCliente(f, cenario, validado)
    visualEmbutido(pronta.dados)?.let(::exigirSemSaidaDeDados)
    val saida = htmlParaLeitor(pronta)
    require(!remoto.containsMatchIn(scripts.replace(saida, ""))) { "O explicador depende de recurso da internet." }
    val rotulada = if (validado != null) rotularHtmlExploracao(saida, f.versao) else saida
    // Depois da checagem de recurso externo: a seção é só texto escapado, e um link citado é referência, não carga.
    return comOrigens(rotulada, notasDeOrigem(f, pronta))
}

const val MIME_VIDEO_MP4 = "video/mp4"

/** Nome de arquivo ASCII. */
fun nomeArquivo(produto: String, cliente: String, versao: Int, extensao: String): String {
    fun limpo(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")
        .replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(40).trim('-')
    val base = listOf("Tradutor-PJ", limpo(produto), limpo(cliente), "v$versao").filter { it.isNotEmpty() }.joinToString("-")
    return "$base.$extensao"
}

/** Nome de arquivo ASCII. */
fun nomeArquivo(produto: String, cliente: String, versao: Int, pdf: Boolean): String = nomeArquivo(produto, cliente, versao, if (pdf) "pdf" else "html")

fun nomeVideo(f: Ficha): String = nomeArquivo(f.produto, f.cliente, f.versao, "mp4")

fun tipoMime(pdf: Boolean) = if (pdf) "application/pdf" else "text/html"

/** Textos calculados pelo leitor na tela. Vazios quando o pacote não os preenche. */
data class Tela(val rotulo: String = "", val resultado: String = "", val extra: String = "", val memoria: String = "", val campos: String = "")

internal const val SCRIPT_SNAPSHOT_TELA = """(()=>{
  const t=id=>el(id).textContent;
  const campos=Array.from(document.querySelectorAll('#campos span'),x=>x.textContent).join('\n');
  return JSON.stringify([JSON.stringify(d),t('rotulo'),t('resultado'),t('extra'),t('memoria'),campos])
})()"""

/** Dados e textos lidos da WebView no instante da exportação. */
internal data class SnapshotTela(val dadosJson: String, val tela: Tela)

/** Decodifica o retorno duplamente serializado de [SCRIPT_SNAPSHOT_TELA] vindo de `WebView.evaluateJavascript`. */
internal fun decodificarSnapshotTela(raw: String?): SnapshotTela {
    if (raw.isNullOrBlank()) throw JSONException("Snapshot da tela ausente.")
    val embrulho = JSONArray("[$raw]")
    if (embrulho.length() != 1 || embrulho.isNull(0)) throw JSONException("Snapshot da tela nulo.")
    val dados = JSONArray(embrulho.getString(0))
    if (dados.length() < 6) throw JSONException("Snapshot da tela incompleto.")
    return SnapshotTela(
        dadosJson = dados.getString(0),
        tela = Tela(
            rotulo = dados.getString(1),
            resultado = dados.getString(2),
            extra = dados.getString(3),
            memoria = dados.getString(4),
            campos = dados.getString(5)
        )
    )
}

data class Barra(val legenda: String, val valor: Double)
data class Bloco(val rotulo: String, val valor: String = "", val barras: List<Barra> = emptyList())

fun reais(n: Double): String = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")).format(n)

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
fun blocosDoPdf(f: Ficha, cenario: Int? = null, tela: Tela = Tela(), exploracao: String? = null): List<Bloco> {
    val validado = exploracaoValidada(f, exploracao)
    val pronta = fichaParaCliente(f, cenario, validado)
    val o = JSONObject(pronta.dados)
    val base = f.produto in produtos
    fun t(k: String) = o.optString(k)
    val lista = o.optJSONArray("cenarios")
    val numeros = buildList {
        add("Valor: " + reais(o.optDouble("valor", 0.0)))
        add("Meses: " + t("prazo"))
        add("Taxa (%): " + t("taxa"))
        if (f.produto == "Consórcio") {
            if (o.has("reserva")) add("Reserva (%): " + t("reserva"))
            if (o.has("lance")) add("Lance (%): " + t("lance"))
        }
    }
    val campos = if (base) tela.campos.ifBlank { numeros.joinToString("\n") } else numeros.joinToString("\n")
    val calculo = if (base && tela.memoria.isNotBlank()) {
        tela.memoria
    } else {
        listOf(t("formula"), t("calculo"), numeros.joinToString(" · ")).filter { it.isNotBlank() }.joinToString("\n")
    }
    val blocoCenario = if (validado != null) {
        Bloco("Cenário", rotuloExploracao(f.versao))
    } else {
        lista?.takeIf { !base }?.let { Bloco("Cenário", it.getJSONObject(o.optInt("selecionado", 0)).optString("nome")) }
    }
    return listOfNotNull(
        Bloco(f.produto + " · " + f.cliente, t("explicacao")),
        blocoCenario,
        Bloco(
            tela.rotulo.takeIf { base && it.isNotBlank() } ?: "Valor de referência",
            tela.resultado.takeIf { base && it.isNotBlank() } ?: reais(o.optDouble(if (base && o.has("resultado")) "resultado" else "valor", 0.0))
        ),
        tela.extra.takeIf { base && it.isNotBlank() }?.let { Bloco("Detalhes", it) },
        Bloco("Condições", campos),
        Bloco("Gráfico", barras = barrasDoGrafico(o)),
        Bloco("Risco", t("risco")),
        Bloco("Como calculei", calculo),
        Bloco("Fonte", (t("fonte") + "\n" + t("indices")).trim()),
        Bloco(TITULO_ORIGENS, notasDeOrigem(f, pronta).joinToString("\n"))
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
    fun virar() {
        paginas += mutableListOf<Trecho>()
        y = 0
    }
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
