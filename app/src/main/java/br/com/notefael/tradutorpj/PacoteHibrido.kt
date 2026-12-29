package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject

/** Leitor de contrato. Ele valida dados, mas nunca executa nem renderiza o JS recebido. */
object PacoteHibrido {
    const val VERSAO = "1.0.0"
    private const val MAX_DOCUMENTO = 1_000_000
    private const val MAX_HTML = 300_000
    private const val MAX_CSS = 100_000
    private const val MAX_JS = 100_000
    private const val MAX_RECURSOS = 32
    private const val MAX_RECURSO = 100_000

    sealed class Leitura {
        data class Novo(val pacote: JSONObject) : Leitura()

        /** A referência é a mesma instância e mantém todos os campos legados sem reserializar. */
        data class Legado(val dados: JSONObject) : Leitura()
    }

    /** Aceita registro legado 0.1.0 e o pacote novo. Campos inesperados no envelope são recusados. */
    fun ler(texto: String): Leitura {
        require(texto.length <= MAX_DOCUMENTO) { "Documento excede o limite" }
        return lerObjeto(JSONObject(texto))
    }

    internal fun lerComRaiz(texto: String): Pair<Leitura, JSONObject> {
        require(texto.length <= MAX_DOCUMENTO) { "Documento excede o limite" }
        val raiz = JSONObject(texto)
        return lerObjeto(raiz) to raiz
    }

    private fun lerObjeto(raiz: JSONObject): Leitura {
        if (!raiz.has("formato")) return Leitura.Legado(raiz.also(::validarLegado))
        val versao = textoObrigatorio(raiz, "formato")
        return when (versao) {
            "0.1.0" -> {
                require(raiz.length() == 2 && raiz.has("dados")) { "Envelope legado inválido" }
                val dados = objeto(raiz, "dados")
                validarLegado(dados)
                Leitura.Legado(dados)
            }
            VERSAO -> {
                exigirChaves(raiz, setOf("formato", "pedido", "resposta", "visual"))
                validarPedido(objeto(raiz, "pedido"))
                validarResposta(objeto(raiz, "resposta"))
                val visual = objeto(raiz, "visual")
                validarVisual(visual)
                Leitura.Novo(raiz)
            }
            else -> throw IllegalArgumentException("Versão de pacote desconhecida: $versao")
        }
    }

    private fun validarPedido(o: JSONObject) {
        exigirChaves(o, setOf("atendimentoId", "revisaoOrigem", "idioma", "modo"))
        textoObrigatorio(o, "atendimentoId", 128)
        textoObrigatorio(o, "revisaoOrigem", 128)
        textoObrigatorio(o, "idioma", 32)
        textoObrigatorio(o, "modo", 64)
    }

    private fun validarResposta(o: JSONObject) {
        exigirChaves(o, setOf("provedor", "conteudo"))
        textoObrigatorio(o, "provedor", 64)
        textoObrigatorio(o, "conteudo", MAX_DOCUMENTO)
    }

    private fun validarVisual(o: JSONObject) {
        exigirChaves(o, setOf("html", "css", "js", "recursos", "dadosIniciais", "controles", "resultados", "fontes", "limites"))
        exigirTamanho(textoObrigatorio(o, "html", MAX_HTML), MAX_HTML, "HTML")
        exigirTamanho(textoObrigatorio(o, "css", MAX_CSS), MAX_CSS, "CSS")
        val js = textoObrigatorio(o, "js", MAX_JS)
        exigirTamanho(js, MAX_JS, "JS")
        // O leitor declara `d` (dados observados pelo snapshot) e `el`; redeclarar quebra o script inteiro.
        require(!Regex("""\b(?:const|let|var|function|class)\s+(?:d|el)\b""").containsMatchIn(js)) { "JS redeclara d ou el, reservados pelo leitor" }

        val recursos = objeto(o, "recursos")
        require(recursos.length() <= MAX_RECURSOS) { "Muitos recursos locais" }
        val idsRecursos = mutableSetOf<String>()
        val chaves = recursos.keys()
        while (chaves.hasNext()) {
            val id = chaves.next()
            require(id.matches(Regex("[A-Za-z][A-Za-z0-9._-]{0,63}")) && idsRecursos.add(id)) { "ID de recurso inválido ou duplicado" }
            val conteudo = recursos.get(id)
            require(conteudo is String && conteudo.length <= MAX_RECURSO) { "Recurso local inválido ou grande demais" }
        }

        val dados = objeto(o, "dadosIniciais")
        require(dados.length() in 1..100) { "Dados iniciais ausentes ou excessivos" }
        // A estrutura financeira legada só é exigida na adaptação para o leitor antigo.
        val campos = dados.keys()
        while (campos.hasNext()) {
            val campo = campos.next()
            require(campo.isNotBlank() && campo.length <= 128)
            val valor = dados.get(campo)
            require(
                when (valor) {
                    is Number -> valor.toDouble().isFinite()
                    is String -> valor.length <= 10000
                    is Boolean -> true
                    is JSONArray -> campo == "cenarios" && valor.length() in 1..64
                    else -> false
                }
            ) { "Dado inicial inválido" }
        }
        val controles = array(o, "controles")
        val ids = mutableSetOf<String>()
        require(controles.length() in 1..64) { "Quantidade de controles inválida" }
        for (i in 0 until controles.length()) {
            val c = controles.getJSONObject(i)
            exigirChaves(c, setOf("id", "tipo", "unidade", "minimo", "maximo", "valorInicial", "resultadoIds"))
            val id = textoObrigatorio(c, "id", 64)
            require(id.matches(Regex("[A-Za-z][A-Za-z0-9_-]*")) && ids.add(id)) { "ID de controle duplicado ou inválido" }
            require(textoObrigatorio(c, "tipo", 32) in setOf("numero", "selecao", "booleano"))
            textoObrigatorio(c, "unidade", 32)
            val min = numero(c, "minimo")
            val max = numero(c, "maximo")
            val inicial = numero(c, "valorInicial")
            require(min <= inicial && inicial <= max && max - min <= 1e12) { "Intervalo do controle inválido" }
            val refs = array(c, "resultadoIds")
            require(refs.length() in 1..32)
            for (j in 0 until refs.length()) require(refs.get(j) is String && refs.getString(j).matches(Regex("[A-Za-z][A-Za-z0-9_-]*")))
        }

        val resultados = array(o, "resultados")
        require(resultados.length() in 1..64)
        val idsResultado = mutableSetOf<String>()
        for (i in 0 until resultados.length()) {
            val r = resultados.getJSONObject(i)
            exigirChaves(r, setOf("id", "unidade", "valorInicial", "formula"))
            val id = textoObrigatorio(r, "id", 64)
            require(id.matches(Regex("[A-Za-z][A-Za-z0-9_-]*")) && id !in ids && idsResultado.add(id)) { "ID de resultado duplicado ou inválido" }
            textoObrigatorio(r, "unidade", 32)
            numero(r, "valorInicial")
            textoObrigatorio(r, "formula", 500)
        }
        for (i in 0 until controles.length()) {
            val refs = controles.getJSONObject(i).getJSONArray("resultadoIds")
            for (j in 0 until refs.length()) require(refs.getString(j) in idsResultado) { "Referência de resultado inexistente" }
        }
        val fontes = array(o, "fontes")
        require(fontes.length() in 1..32)
        for (i in 0 until fontes.length()) {
            val f = fontes.getJSONObject(i)
            exigirChaves(f, setOf("orgao", "referencia", "data"))
            textoObrigatorio(f, "orgao", 160)
            textoObrigatorio(f, "referencia", 500)
            textoObrigatorio(f, "data", 32)
        }
        val limites = objeto(o, "limites")
        exigirChaves(limites, setOf("maximoExecucoes", "timeoutMs"))
        require(inteiro(limites, "maximoExecucoes") in 1..1000)
        require(inteiro(limites, "timeoutMs") in 1..30_000)
        // Evita referências a recursos externos no HTML/CSS e não interpreta o código recebido.
        val refsExternas = Regex("(?i)(?:https?://|(?<!:)//)|url\\s*\\(\\s*['\\\"]?(?:https?:|data:)")
        val html = textoObrigatorio(o, "html", MAX_HTML)
        val css = textoObrigatorio(o, "css", MAX_CSS)
        require(!refsExternas.containsMatchIn(html)) { "HTML referencia recurso externo" }
        require(!refsExternas.containsMatchIn(css)) { "CSS referencia recurso externo" }
        val refsLocais = Regex("resource://([A-Za-z][A-Za-z0-9._-]{0,63})")
        for (texto in listOf(html, css)) {
            for (ref in refsLocais.findAll(texto)) {
                require(ref.groupValues[1] in idsRecursos) { "Recurso local referenciado não existe" }
            }
        }
    }

    private fun validarLegado(o: JSONObject) {
        require(o.getDouble("valor") in 1.0..1e10 && o.getInt("prazo") in 1..1200)
        require(o.getDouble("taxa") in 0.0..1000.0)
        require(o.optDouble("reserva", 0.0) in 0.0..20.0 && o.optDouble("lance", 0.0) in 0.0..100.0)
        for (k in listOf("explicacao", "risco", "fonte", "formula", "calculo")) require(o.getString(k).isNotBlank())
    }

    private fun exigirChaves(o: JSONObject, esperadas: Set<String>) {
        val atuais = mutableSetOf<String>()
        val it = o.keys()
        while (it.hasNext()) atuais.add(it.next())
        require(atuais == esperadas) { "Campos ausentes ou desconhecidos" }
    }
    private fun objeto(o: JSONObject, k: String) = o.get(k).let {
        require(it is JSONObject)
        it
    }
    private fun array(o: JSONObject, k: String) = o.get(k).let {
        require(it is JSONArray)
        it
    }
    private fun textoObrigatorio(o: JSONObject, k: String, max: Int = 512): String = o.get(k).let {
        require(it is String && it.isNotBlank() && it.length <= max) { "Campo textual inválido: $k" }
        it
    }
    private fun numero(o: JSONObject, k: String): Double = o.get(k).let {
        require(it is Number && it.toDouble().isFinite()) { "Campo numérico inválido: $k" }
        it.toDouble()
    }
    private fun inteiro(o: JSONObject, k: String): Int = o.get(k).let {
        require(it is Number && it.toDouble().isFinite() && it.toDouble() % 1.0 == 0.0) { "Campo inteiro inválido: $k" }
        it.toInt()
    }
    private fun exigirTamanho(s: String, max: Int, nome: String) = require(s.length <= max) { "$nome excede o limite" }
}
