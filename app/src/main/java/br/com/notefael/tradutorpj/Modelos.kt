package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONObject

/*
 * M52 · Modelos e reuso limpo (H9, H1, D7). Lógica pura, sem rede. As funções de `Biblioteca` acessam o Room.
 * A cópia limpa é montada por lista do que fica, não do que sai. Onde o visual não pode ser limpo com
 * segurança, a cópia é recusada em vez de sair com resto do atendimento de origem.
 */

enum class CaminhoReuso { REUTILIZAR_ESTRUTURA, ADAPTAR_COPIA, DO_ZERO }

/** O que se pretende montar. `hibrido` nulo aceita os dois formatos. */
data class PedidoDeReuso(val produto: String, val campos: Set<String> = emptySet(), val hibrido: Boolean? = null)

/** `porques` não repete nome de cliente nem valores da origem. */
data class EstruturaSugerida(val origem: Ficha, val campos: Set<String>, val hibrido: Boolean, val porques: List<String>)

data class RevalidacaoReuso(val referencias: List<String>, val limites: List<String>, val dependencias: List<String>) {
    val pendente get() = referencias.isNotEmpty() || limites.isNotEmpty() || dependencias.isNotEmpty()
}

sealed class ResultadoReuso {
    /** Nada da origem é levado: seguir para uma geração comum. */
    object DoZero : ResultadoReuso()
    data class Criado(val ficha: Ficha, val revalidacao: RevalidacaoReuso, val avisos: List<String>) : ResultadoReuso()
    /** `motivo` não repete o conteúdo recusado. */
    data class Recusado(val motivo: String) : ResultadoReuso()
}

private const val CLIENTE_NEUTRO = "Dados ilustrativos"
private const val EXPLICACAO_NEUTRA = "Explicação a escrever para o novo atendimento."
private const val RISCO_NEUTRO = "Risco a revisar para o novo atendimento."
private const val FONTE_NEUTRA = "Fonte a revalidar antes da nova geração."
private const val CALCULO_NEUTRO = "Recalcular com os valores do novo atendimento."
private const val FORMULA_NEUTRA = "Fórmula a conferir no novo atendimento."
private const val PIXEL = "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"
private const val DIAS_FONTE = 30L
private const val RECUSA_VISUAL =
    "O visual guarda nome ou valor do atendimento de origem em um trecho que não dá para limpar. Crie do zero."

private val CAMPOS_DE_TEXTO = setOf(
    "cliente", "produto", "explicacao", "risco", "fonte", "indices", "formula", "calculo", "resultado", "limiteValor", "selecionado"
)
private val chaveDeNota = Regex("(?i)coment|interno|observa|anota|hist[oó]ric|rascunho|laudo|diagn|^notas?$")
private val palavrasSemIdentidade = setOf(
    "dados", "ilustrativos", "ltda", "eireli", "comercio", "comercial", "servicos", "industria", "empresa", "cliente",
    "consorcio", "capital", "giro", "price", "antecipacao", "lance", "credito", "prazo", "parcela"
)

private fun semMarcas(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "").lowercase()
private fun soAlfanumerico(s: String) = semMarcas(s).replace(Regex("""[^\p{L}\p{N}]"""), "")

private fun palavrasDoNome(nome: String, novo: String): List<String> =
    semMarcas(nome).split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.length >= 4 && it !in palavrasSemIdentidade && it !in semMarcas(novo) }

private fun contemPalavra(texto: String, palavras: List<String>): Boolean {
    val t = semMarcas(texto)
    return palavras.any { Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""").containsMatchIn(t) }
}

// ---- M52.1 · Sugestões ----

private fun camposDaEstrutura(f: Ficha): Set<String> {
    val nomes = palavrasDoNome(f.cliente, "")
    return JSONObject(f.dadosDoLeitor()).keys().asSequence().filter { k ->
        k !in CAMPOS_DE_TEXTO && !chaveDeNota.containsMatchIn(k) && nomes.none { it in semMarcas(k) }
    }.toSortedSet()
}

/**
 * Só aprovados, a última versão de cada atendimento, do mesmo produto.
 * Com a memória desligada, apenas o próprio atendimento (`grupoAtual`); sem ele, nada.
 */
fun sugerirEstruturas(fichas: List<Ficha>, pedido: PedidoDeReuso, memoriaLigada: Boolean, grupoAtual: String? = null): List<EstruturaSugerida> =
    fichas.filter { it.aprovada && it.produto == pedido.produto && (memoriaLigada || it.grupo == grupoAtual) }
        .groupBy { it.grupo }.values.map { grupo -> grupo.maxWith(compareBy<Ficha> { it.versao }.thenBy { it.data }) }
        .mapNotNull { f ->
            runCatching {
                val campos = camposDaEstrutura(f)
                val hibrido = visualEmbutido(f.dados) != null
                val comuns = campos.intersect(pedido.campos)
                val porques = mutableListOf("Mesmo produto: ${f.produto}")
                if (comuns.isNotEmpty()) porques += "Campos em comum: ${comuns.joinToString()}"
                else if (campos.isNotEmpty()) porques += "Campos da estrutura: ${campos.joinToString()}"
                val formato = if (hibrido) "híbrido, com interação própria" else "padrão do app"
                porques += if (pedido.hibrido == hibrido) "Mesmo formato pedido: $formato" else "Formato: $formato"
                EstruturaSugerida(f, campos, hibrido, porques)
            }.getOrNull()
        }
        .sortedWith(
            compareByDescending<EstruturaSugerida> { it.campos.intersect(pedido.campos).size }
                .thenByDescending { it.hibrido == pedido.hibrido }
                .thenByDescending { it.origem.data }
        )

fun Biblioteca.sugerirEstruturas(pedido: PedidoDeReuso, memoriaLigada: Boolean, grupoAtual: String? = null) =
    sugerirEstruturas(dao.todas(), pedido, memoriaLigada, grupoAtual)

// ---- M52.3 · Revalidação ----

private val DIA_BR = DateTimeFormatter.ofPattern("dd/MM/uuuu")

private fun lerDia(s: String): LocalDate? =
    runCatching { LocalDate.parse(s) }.getOrNull() ?: runCatching { LocalDate.parse(s, DIA_BR) }.getOrNull()

/** Confere a origem antes de gerar de novo. Não altera a origem nem consulta a rede. */
fun revalidarReuso(
    origem: Ficha,
    hoje: LocalDate = LocalDate.now(),
    promptAtual: Int = promptVersao,
    modeloAtual: Int = modeloVersao
): RevalidacaoReuso {
    val referencias = mutableListOf<String>()
    val limites = mutableListOf<String>()
    val dependencias = mutableListOf<String>()
    if (origem.prompt != promptAtual) dependencias += "Prompt: origem v${origem.prompt}, atual v$promptAtual"
    if (origem.modelo != modeloAtual) dependencias += "Modelo: origem v${origem.modelo}, atual v$modeloAtual"
    runCatching {
        val d = JSONObject(origem.dadosDoLeitor())
        val indices = d.optString("indices")
        val observacoes = observacoesDoTexto(indices)
        observacoes.filter { serieDefasada(it.serie, it.dataReferencia, hoje) }.forEach {
            referencias += "Atualizar ${it.serie.rotulo} (SGS ${it.serie.codigo}): referência ${it.dataReferencia.format(DIA_BR)}"
        }
        val fontes = visualEmbutido(origem.dados)?.optJSONArray("fontes")
        for (i in 0 until (fontes?.length() ?: 0)) {
            val dia = lerDia(fontes!!.getJSONObject(i).optString("data"))
            if (dia == null) referencias += "Atualizar fonte ${i + 1} do visual: sem data legível"
            else if (ChronoUnit.DAYS.between(dia, hoje) > DIAS_FONTE) referencias += "Atualizar fonte ${i + 1} do visual: ${dia.format(DIA_BR)}"
        }
        if (observacoes.isEmpty() && (fontes == null || fontes.length() == 0)) referencias += "Referências sem data: atualizar antes de gerar"

        fun faixa(k: String, rotulo: String, intervalo: ClosedFloatingPointRange<Double>) {
            if (d.has(k) && d.optDouble(k) !in intervalo) limites += "$rotulo fora do limite atual"
        }
        faixa("valor", "Valor", 1.0..1e10)
        faixa("prazo", "Prazo", 1.0..1200.0)
        faixa("taxa", "Taxa", 0.0..1000.0)
        faixa("reserva", "Reserva", 0.0..20.0)
        faixa("lance", "Lance", 0.0..100.0)
        d.optJSONArray("cenarios")?.let { if (it.length() !in 2..10) limites += "Quantidade de cenários fora do limite atual" }
        PacoteHibrido.ler(origem.dados)
    }.onFailure { limites += "Dados da origem não passam na validação atual" }
    return RevalidacaoReuso(referencias, limites, dependencias)
}

// ---- M52.2 · Cópia limpa ----

/** Comentários saem sem tocar em textos e expressões regulares. */
private fun semComentariosJs(js: String): String {
    val saida = StringBuilder()
    var i = 0
    while (i < js.length) {
        val c = js[i]
        val proximo = js.getOrNull(i + 1)
        val abreRegex = c == '/' && saida.trimEnd().let { antes ->
            antes.isEmpty() || antes.last() in "(,=:[!&|?{};+-*%<>~^" || antes.endsWith("return")
        }
        if (c == '/' && proximo == '/') {
            i = js.indexOf('\n', i).let { if (it < 0) js.length else it }
        } else if (c == '/' && proximo == '*') {
            i = js.indexOf("*/", i + 2).let { if (it < 0) js.length else it + 2 }
            saida.append(' ')
        } else if (c == '"' || c == '\'' || c == '`' || abreRegex) {
            var j = i + 1
            var classe = false
            while (j < js.length) {
                val x = js[j]
                if (x == '\\') { j += 2; continue }
                if (c == '/') {
                    if (x == '[') classe = true else if (x == ']') classe = false
                    if ((x == '/' && !classe) || x == '\n') break
                } else if (x == c || (x == '\n' && c != '`')) break
                j++
            }
            val fim = minOf(j + 1, js.length)
            saida.append(js, i, fim)
            i = fim
        } else {
            saida.append(c)
            i++
        }
    }
    return saida.toString()
}

private val comentarioDeHtml = Regex("""(?s)<!--.*?-->""")
private val comentarioDeCss = Regex("""(?s)/\*.*?\*/""")
private val blocoScript = Regex("""(?is)(<script[^>]*>)(.*?)(</script>)""")
private val blocoStyle = Regex("""(?is)(<style[^>]*>)(.*?)(</style>)""")

private fun semComentariosHtml(html: String): String {
    var t = comentarioDeHtml.replace(html, "")
    t = blocoScript.replace(t) { it.groupValues[1] + semComentariosJs(it.groupValues[2]) + it.groupValues[3] }
    return blocoStyle.replace(t) { it.groupValues[1] + comentarioDeCss.replace(it.groupValues[2], "") + it.groupValues[3] }
}

/** Números que identificam o atendimento: a partir de mil, ou decimais com três algarismos ou mais. */
private val numerosGenericos = setOf(1000.0, 1200.0, 10000.0, 30000.0, 100000.0, 1000000.0, 1e10, 1e12)
private val numeroNoTexto = Regex("""\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+(?:[.,]\d+)?""")
private val dataNoTexto = Regex("""\b(?:\d{2}/\d{2}/\d{4}|\d{4}-\d{2}-\d{2})\b""")
private val semNumeroParticular = setOf(
    "pedido", "css", "js", "html", "recursos", "limites", "indices", "fonte", "fontes", "data"
)

private fun numeros(valor: Any?): Sequence<Double> = when (valor) {
    is Number -> sequenceOf(valor.toDouble())
    is String -> numeroNoTexto.findAll(dataNoTexto.replace(valor, " ")).mapNotNull { m ->
        val s = m.value
        val pontuado = ',' in s || Regex("""\d{1,3}(?:\.\d{3})+""").matches(s)
        (if (pontuado) s.replace(".", "").replace(',', '.') else s).toDoubleOrNull()
    }
    is JSONObject -> valor.keys().asSequence().filter { it !in semNumeroParticular }.flatMap { numeros(valor.get(it)) }
    is JSONArray -> (0 until valor.length()).asSequence().flatMap { numeros(valor.get(it)) }
    else -> emptySequence()
}

private fun plano(n: Double) = BigDecimal.valueOf(n).stripTrailingZeros().toPlainString().removePrefix("-")

private fun distintivo(n: Double) =
    n.isFinite() && n !in numerosGenericos && (Math.abs(n) >= 1000 || (n % 1.0 != 0.0 && plano(n).count { it.isDigit() } >= 3))

/** Aceita 137911, 137.911, 137911,00 e 1,37. */
private fun formas(n: Double): String {
    val texto = plano(n)
    val inteiro = texto.substringBefore('.').reversed().chunked(3).map { it.reversed() }.reversed().joinToString("""\.?""")
    val fracao = texto.substringAfter('.', "")
    return if (fracao.isEmpty()) "(?:$inteiro(?:[.,]0{1,2})?)" else "(?:$inteiro[.,]${fracao}0*)"
}

private fun isolado(n: Double) = Regex("""(?<![\p{L}\p{N}_#.,])${formas(n)}(?![\p{L}\p{N}_]|[.,]\d)""")

/** Para a conferência final: número longo conta mesmo colado em identificador. */
private fun restou(n: Double, texto: String) =
    if (plano(n).count { it.isDigit() } >= 5) Regex("""(?<!\d)${formas(n)}(?!\d)""").containsMatchIn(texto)
    else isolado(n).containsMatchIn(texto)

private fun json(n: Double): Any = if (n % 1.0 == 0.0 && Math.abs(n) < 1e15) n.toLong() else n

private class Limpeza(
    val produto: String,
    val cliente: String,
    val adaptar: Boolean,
    val novos: Map<String, Double>,
    val nomes: List<String>,
    val trocas: List<Pair<Double, String>>
) {
    fun valor(k: String) = novos[k] ?: when (k) {
        "valor" -> 10000.0
        "prazo" -> 12.0
        "taxa" -> if (produto == "Consórcio") 15.0 else 1.0
        else -> 0.0
    }

    fun semNumeros(s: String) = trocas.fold(s) { t, (n, novo) -> isolado(n).replace(t) { novo } }

    /** Texto livre da origem só fica na adaptação, e sem número nem parte do nome. */
    private fun texto(o: JSONObject, k: String, neutro: String): String {
        val t = o.optString(k)
        return if (adaptar && t.isNotBlank() && t.none { it.isDigit() } && !contemPalavra(t, nomes)) t else neutro
    }

    private fun cenarios(lista: JSONArray) = JSONArray().also { saida ->
        for (i in 0 until lista.length()) {
            val c = lista.getJSONObject(i)
            saida.put(
                JSONObject().put("nome", texto(c, "nome", "Cenário ${i + 1}")).put("formula", texto(c, "formula", FORMULA_NEUTRA))
                    .put("calculo", CALCULO_NEUTRO).put("valor", json(valor("valor"))).put("prazo", json(valor("prazo")))
                    .put("taxa", json(valor("taxa")))
            )
        }
    }

    /** Mantém as chaves que o visual lê; o conteúdo é do novo atendimento ou neutro. */
    fun registro(origem: JSONObject, chaves: Set<String>): JSONObject {
        val saida = JSONObject()
        for (k in origem.keys().asSequence().filter { it in chaves && !chaveDeNota.containsMatchIn(it) }) {
            val v = origem.get(k)
            when {
                k == "cliente" -> saida.put(k, cliente)
                k == "produto" -> saida.put(k, produto)
                k == "explicacao" -> saida.put(k, texto(origem, k, EXPLICACAO_NEUTRA))
                k == "risco" -> saida.put(k, texto(origem, k, RISCO_NEUTRO))
                k == "formula" -> saida.put(k, texto(origem, k, FORMULA_NEUTRA))
                k == "fonte" -> saida.put(k, FONTE_NEUTRA)
                k == "calculo" -> saida.put(k, CALCULO_NEUTRO)
                k == "indices" || k == "resultado" || k == "limiteValor" -> Unit
                k == "selecionado" -> saida.put(k, 0)
                k == "cenarios" && v is JSONArray -> saida.put(k, cenarios(v))
                v is Number -> saida.put(k, json(valor(k)))
                v is Boolean -> saida.put(k, v)
                v is String -> saida.put(k, texto(origem, k, ""))
            }
        }
        return saida
    }

    private fun controle(c: JSONObject): JSONObject {
        val id = c.getString("id")
        val saida = JSONObject(c.toString())
        when (c.optString("tipo")) {
            "booleano" -> saida.put("minimo", 0).put("maximo", 1).put("valorInicial", 0)
            "selecao" -> saida.put("valorInicial", c.get("minimo"))
            else -> {
                val v = valor(id)
                val (min, max) = when (id) {
                    "valor" -> 1.0 to maxOf(1000000.0, v * 3)
                    "prazo" -> 1.0 to maxOf(360.0, v)
                    "taxa" -> 0.0 to maxOf(40.0, v)
                    "reserva" -> 0.0 to 20.0
                    "lance" -> 0.0 to 100.0
                    else -> 0.0 to maxOf(1000000.0, v)
                }
                saida.put("minimo", json(min)).put("maximo", json(max)).put("valorInicial", json(v.coerceIn(min, max)))
            }
        }
        return saida
    }

    fun visual(v: JSONObject): JSONObject {
        val recursos = v.optJSONObject("recursos") ?: JSONObject()
        val limpos = JSONObject()
        // Imagem embutida pode ser logo ou documento do cliente, que a busca por texto não enxerga.
        recursos.keys().forEach {
            val conteudo = recursos.optString(it)
            limpos.put(it, if (conteudo.startsWith("data:")) PIXEL else semNumeros(semComentariosHtml(conteudo)))
        }
        val saida = JSONObject()
            .put("html", semNumeros(semComentariosHtml(v.optString("html"))))
            .put("css", comentarioDeCss.replace(v.optString("css"), ""))
            .put("js", semNumeros(semComentariosJs(v.optString("js"))))
            .put("recursos", limpos)
        v.optJSONObject("dadosIniciais")?.let { o ->
            val iniciais = registro(o, o.keys().asSequence().toSet())
            if (iniciais.length() == 0) iniciais.put("cliente", cliente)
            saida.put("dadosIniciais", iniciais)
        }
        v.optJSONArray("controles")?.let { l ->
            saida.put("controles", JSONArray().also { a -> for (i in 0 until l.length()) a.put(controle(l.getJSONObject(i))) })
        }
        v.optJSONArray("resultados")?.let { l ->
            saida.put("resultados", JSONArray().also { a ->
                for (i in 0 until l.length()) {
                    val r = JSONObject(l.getJSONObject(i).toString())
                    a.put(r.put("valorInicial", 0).put("formula", semNumeros(r.optString("formula"))))
                }
            })
        }
        if (v.has("fontes")) saida.put(
            "fontes",
            JSONArray().put(JSONObject().put("orgao", "A revalidar").put("referencia", FONTE_NEUTRA).put("data", "a revalidar"))
        )
        v.optJSONObject("limites")?.let { saida.put("limites", JSONObject(it.toString())) }
        return saida
    }
}

/** IDs de recurso podem carregar o nome do cliente: viram `img1`, `img2`... junto com as referências. */
private fun renomearRecursos(dados: String): String {
    val raiz = JSONObject(dados)
    val visual = raiz.optJSONObject("visual") ?: return dados
    val recursos = visual.optJSONObject("recursos") ?: return dados
    val ids = recursos.keys().asSequence().toList().sortedByDescending { it.length }
    var html = visual.optString("html")
    var css = visual.optString("css")
    val novos = JSONObject()
    ids.forEachIndexed { i, id ->
        html = html.replace("resource://$id", "\u0001$i\u0001")
        css = css.replace("resource://$id", "\u0001$i\u0001")
        novos.put("img${i + 1}", recursos.get(id))
    }
    ids.indices.forEach { i ->
        html = html.replace("\u0001$i\u0001", "resource://img${i + 1}")
        css = css.replace("\u0001$i\u0001", "resource://img${i + 1}")
    }
    visual.put("html", html).put("css", css).put("recursos", novos)
    return raiz.toString()
}

/** Separa `auroraTotal` e desfaz `\n` do JSON, para a palavra do nome não se esconder em identificador. */
private fun separarPalavras(s: String) =
    s.replace(Regex("""\\[nrt]"""), " ").replace(Regex("""(?<=\p{Ll})(?=\p{Lu})"""), " ")

/**
 * M52.2. `origem` precisa estar aprovada; ela não é alterada. `valores` são os do novo atendimento
 * (chaves dos campos, como "valor", "prazo", "taxa"); o que faltar recebe um número ilustrativo.
 */
fun reusar(
    caminho: CaminhoReuso,
    origem: Ficha,
    novoCliente: String = CLIENTE_NEUTRO,
    valores: Map<String, Double> = emptyMap(),
    hoje: LocalDate = LocalDate.now(),
    agora: Long = System.currentTimeMillis()
): ResultadoReuso {
    if (caminho == CaminhoReuso.DO_ZERO) return ResultadoReuso.DoZero
    if (!origem.aprovada) return ResultadoReuso.Recusado("Só um explicador aprovado serve de base.")
    return try {
        val preparada = origem.copy(dados = renomearRecursos(origem.dados))
        // Sem nome anterior a trocar quando a origem já é neutra.
        val paraCopiar = if (preparada.cliente == CLIENTE_NEUTRO) preparada.copy(cliente = "") else preparada
        val base = copiaParaCliente(paraCopiar, novoCliente, agora).ficha
        val cliente = base.cliente
        val nomeAnterior = origem.cliente.takeIf { it != CLIENTE_NEUTRO }.orEmpty()
        val nomes = palavrasDoNome(nomeAnterior, cliente)

        val leitor = JSONObject(origem.dadosDoLeitor())
        val doNovo = Limpeza(origem.produto, cliente, false, valores, nomes, emptyList())
        val mantidos = setOf("valor", "prazo", "taxa", "reserva", "lance").map { doNovo.valor(it) } + valores.values
        val particulares = numeros(JSONObject(origem.dados)).filter { distintivo(it) && it !in mantidos }.distinct()
            .sortedByDescending { plano(it).length }.toList()
        val trocas = particulares.map { n ->
            val campo = listOf("valor", "prazo", "taxa").firstOrNull { leitor.has(it) && leitor.optDouble(it) == n }
            n to if (campo == null) "0" else plano(doNovo.valor(campo))
        }
        val limpeza = Limpeza(origem.produto, cliente, caminho == CaminhoReuso.ADAPTAR_COPIA, valores, nomes, trocas)

        val raiz = JSONObject(base.dados)
        val visual = raiz.optJSONObject("visual")?.let(limpeza::visual)
        val envelope = raiz.optString("formato") == PacoteHibrido.VERSAO
        val dados = if (envelope) {
            JSONObject().put("formato", PacoteHibrido.VERSAO)
                .put("pedido", JSONObject().put("atendimentoId", base.grupo).put("revisaoOrigem", base.id).put("idioma", "pt-BR").put("modo", "reuso"))
                .put("resposta", JSONObject().put("provedor", "reuso").put("conteudo", "Estrutura reaproveitada, sem conteúdo de origem."))
                .put("visual", visual!!)
        } else {
            // Registro antigo, solto ou dentro do envelope 0.1.0.
            val registro = if (raiz.optString("formato") == "0.1.0") raiz.getJSONObject("dados") else raiz
            val saida = limpeza.registro(
                registro,
                CAMPOS_DE_TEXTO + setOf("valor", "prazo", "taxa", "reserva", "lance", "cenarios")
            )
            saida.put("cliente", cliente).put("produto", origem.produto)
            visual?.let { saida.put("visual", it) }
            validar(saida)
            saida
        }
        if (envelope) PacoteHibrido.ler(dados.toString())

        // Conferência final, sem os identificadores novos e sem o pixel.
        val conferir = JSONObject(dados.toString()).apply {
            remove("pedido")
            optJSONObject("visual")?.optJSONObject("recursos")?.let { r ->
                r.keys().asSequence().toList().forEach { if (r.optString(it) == PIXEL) r.remove(it) }
            }
        }.toString().replace("\\/", "/")
        val nomeColado = soAlfanumerico(nomeAnterior.replace(Regex("""(?i)[\s,]+(ltda\.?|me|epp|eireli|s\.?\s?a\.?|s/a)$"""), ""))
        val restoDeNome = nomeColado.length >= 5 && nomeColado !in soAlfanumerico(cliente) && nomeColado in soAlfanumerico(conferir)
        if (restoDeNome || contemPalavra(separarPalavras(conferir), nomes) || particulares.any { restou(it, conferir) })
            return ResultadoReuso.Recusado(RECUSA_VISUAL)

        val ficha = base.copy(dados = dados.toString())
        val avisos = mutableListOf("Rascunho independente: revise textos, números e fonte antes de aprovar.")
        if (visual != null) avisos += "Confira os textos fixos do visual. Imagens da origem foram removidas."
        ResultadoReuso.Criado(ficha, revalidarReuso(origem, hoje), avisos)
    } catch (e: Exception) {
        val motivo = e.message.orEmpty()
        ResultadoReuso.Recusado(
            if (motivo.startsWith("Pedido bloqueado") || motivo.startsWith("Dado bloqueado") ||
                motivo == "Nome de cliente inválido" || motivo == "O cliente é o mesmo"
            ) motivo else "Não foi possível montar uma cópia limpa desta estrutura. Crie do zero."
        )
    }
}

/** Grava o rascunho criado. A origem e o arquivo dela ficam como estão. */
fun Biblioteca.reusarNoAcervo(
    caminho: CaminhoReuso,
    origem: Ficha,
    novoCliente: String = CLIENTE_NEUTRO,
    valores: Map<String, Double> = emptyMap()
): ResultadoReuso = reusar(caminho, origem, novoCliente, valores).also {
    if (it is ResultadoReuso.Criado) dao.gravar(it.ficha)
}
