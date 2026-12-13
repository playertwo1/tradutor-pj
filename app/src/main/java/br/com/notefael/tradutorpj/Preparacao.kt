package br.com.notefael.tradutorpj

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/*
 * M44 · Central de preparação e prévia (H11, D7, D9). Kotlin puro.
 * Parte sempre do aprovado; cenário explorado só muda os controles do leitor (`estadoDeExploracao`).
 */

/** Os oito formatos da central (M49.4). `disponivel` diz o que já tem gerador. */
enum class FormatoCentral(val rotulo: String, val disponivel: Boolean) {
    PDF("PDF", true), // Saida.kt: aceita um cenário do pacote, não os explorados.
    HTML("HTML", true),
    PNG("PNG", false),
    CARDS("Cards", false),
    PPTX("PPTX", false),
    XLSX("XLSX", false),
    MP4("MP4", false),
    MENSAGEM("Mensagem", true),
}

/** Ordem e conteúdo das seções de cada versão do material. */
enum class VersaoMaterial(val rotulo: String, val secoes: List<String>, val controles: Boolean = false) {
    RESUMIDA("Resumida", listOf("risco", "fonte")),
    COMPLETA("Completa", listOf("explicacao", "risco", "memoria", "fonte")),
    EXECUTIVA("Executiva", listOf("risco", "explicacao", "fonte")),
    EDUCATIVA("Educativa", listOf("explicacao", "memoria", "risco", "fonte")),
    INTERATIVA("Interativa", listOf("explicacao", "risco", "memoria", "fonte"), controles = true),
}

enum class AlcanceHtml(val rotulo: String) {
    CONGELADO("HTML congelado"),
    PARAMETROS_SELECIONADOS("Parâmetros selecionados"),
    TODOS_AUTORIZADOS("Todos os parâmetros autorizados"),
}

/** Um valor mostrado: `chave` técnica, rótulo e o texto exibido. */
data class CampoPrevia(val chave: String, val rotulo: String, val texto: String)

data class CenarioPreparacao(
    val id: String,
    val nome: String,
    /** Registro do leitor com os valores deste cenário. */
    val dados: String,
    val origemId: String,
    val origemVersao: Int,
    /** true só para o aprovado sem alteração. */
    val aprovado: Boolean,
    val previa: List<CampoPrevia>,
) {
    val origem: String get() = if (aprovado) "Aprovado v$origemVersao" else "Cenário sobre o aprovado v$origemVersao"
}

/** Exploração capturada do leitor, com o nome dado pelo autor. */
data class Explorado(val nome: String, val capturado: String)

data class MaterialPreparado(
    val fichaId: String,
    val versao: Int,
    val produto: String,
    val cliente: String,
    val versaoMaterial: VersaoMaterial,
    val alcance: AlcanceHtml,
    val parametros: List<String>,
    val cenarios: List<CenarioPreparacao>,
    val html: String,
    val sha256: String,
) {
    val arquivo: String get() = nomeArquivo(produto, cliente, versao, false)
}

private val PARAMETROS = listOf("valor", "prazo", "taxa", "reserva", "lance")
private val ROTULOS_PARAMETRO = mapOf(
    "valor" to "Valor", "prazo" to "Meses", "taxa" to "Taxa (%)", "reserva" to "Reserva (%)", "lance" to "Lance (%)",
)
private val TEXTOS_APROVADOS = listOf("produto", "cliente", "explicacao", "risco", "fonte", "indices")

/** Controles que o aprovado autoriza. Fora dos quatro produtos base não há cálculo para mover (como no leitor). */
fun parametrosAutorizados(produto: String): List<String> = when {
    produto !in produtos -> emptyList()
    produto == "Consórcio" -> PARAMETROS
    else -> listOf("valor", "prazo", "taxa")
}

private fun numero(n: Double): String = if (n == Math.rint(n)) n.toLong().toString() else n.toString().replace('.', ',')

private fun previaDe(dados: JSONObject): List<CampoPrevia> {
    val produto = dados.optString("produto")
    val lista = parametrosAutorizados(produto).ifEmpty { listOf("valor", "prazo", "taxa") }
    val campos = lista.map { k ->
        val n = dados.optDouble(k, 0.0)
        CampoPrevia(k, ROTULOS_PARAMETRO.getValue(k), if (k == "valor") reais(n) else numero(n))
    }
    val resultado = resultadoEsperado(
        produto, dados.optDouble("valor", 0.0), dados.optInt("prazo"), dados.optDouble("taxa", 0.0), dados.optDouble("reserva", 0.0),
    ) ?: dados.optDouble("valor", 0.0)
    return campos + CampoPrevia("resultado", "Resultado", reais(resultado))
}

/** M44.1 · Original aprovado, cenários do pacote e explorados, cada um com prévia e origem. */
fun cenariosDePreparacao(aprovada: Ficha, explorados: List<Explorado> = emptyList()): List<CenarioPreparacao> {
    val base = fichaParaCliente(aprovada).dados
    val registro = JSONObject(base).apply { remove("visual") }
        .put("produto", aprovada.produto).put("cliente", aprovada.cliente)

    fun cenario(id: String, nome: String, dados: JSONObject, aprovado: Boolean): CenarioPreparacao {
        require(!proibidoNaSaida(nome)) { "Nome de cenário com dado bloqueado." }
        dados.remove("cenarios")
        dados.remove("selecionado")
        dados.remove("resultado")
        return CenarioPreparacao(id, nome, dados.toString(), aprovada.id, aprovada.versao, aprovado, previaDe(dados))
    }

    val saida = mutableListOf(cenario("original", "Original aprovado", JSONObject(registro.toString()), true))

    registro.optJSONArray("cenarios")?.let { lista ->
        for (i in 0 until lista.length()) {
            val item = lista.getJSONObject(i)
            val dados = JSONObject(registro.toString())
            item.keys().forEach { if (it != "nome") dados.put(it, item.get(it)) }
            saida += cenario("c${i + 1}", item.optString("nome").ifBlank { "Cenário ${i + 1}" }, dados, true)
        }
    }

    explorados.forEachIndexed { i, explorado ->
        val capturado = JSONObject(explorado.capturado)
        require(TEXTOS_APROVADOS.none { capturado.has(it) && capturado.optString(it) != registro.optString(it) }) {
            "Novo conteúdo exige revisão."
        }
        val estado = estadoDeExploracao(registro.toString(), capturado.toString())
        requireNotNull(estado) { "Novo conteúdo exige revisão." }
        saida += cenario("e${i + 1}", explorado.nome, JSONObject(estado), false)
    }
    return saida
}

/** Refaz um cenário a partir de premissas gravadas. Fórmula fora do aprovado é recusada. */
fun cenarioDePremissas(
    aprovada: Ficha,
    id: String,
    nome: String,
    valores: Map<String, Double>,
    formula: String,
    calculo: String,
    aprovado: Boolean,
): CenarioPreparacao {
    require(!proibidoNaSaida(nome)) { "Nome de cenário com dado bloqueado." }
    val original = cenariosDePreparacao(aprovada).first()
    val conhecida = JSONObject().put("formula", formula).put("calculo", calculo)
    requireNotNull(estadoDeExploracao(fichaParaCliente(aprovada).dados, conhecida.toString())) { "Novo conteúdo exige revisão." }
    val dados = JSONObject(original.dados).put("formula", formula).put("calculo", calculo)
    valores.forEach { (k, v) -> if (k in PARAMETROS) dados.put(k, v) }
    return original.copy(id = id, nome = nome, dados = dados.toString(), aprovado = aprovado, previa = previaDe(dados))
}

/** M44.2 · Um ou vários, na ordem da lista. O que não foi escolhido não segue adiante. */
fun selecionarCenarios(lista: List<CenarioPreparacao>, ids: Set<String>): List<CenarioPreparacao> {
    require(ids.isNotEmpty()) { "Escolha ao menos um cenário." }
    require(lista.map { it.id }.containsAll(ids)) { "Cenário desconhecido." }
    return lista.filter { it.id in ids }
}

private fun html(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** Fórmulas iguais às de `resultadoEsperado`. */
private const val SCRIPT_MATERIAL = """
(function(){
var m=JSON.parse(document.getElementById('material').textContent);
var reais=function(n){return n.toLocaleString('pt-BR',{style:'currency',currency:'BRL'})};
function resultado(d){var v=+d.valor,n=+d.prazo,i=+d.taxa/100,r=+d.reserva||0,p=i?v*i/(1-Math.pow(1+i,-n)):v/n;
return m.produto==='Consórcio'?v*(1+i+r/100)/n:m.produto==='Antecipação'?v*(1-i*n):p}
m.cenarios.forEach(function(c){
var s=document.getElementById('cenario-'+c.id),d={},entradas=[];
function mostrar(){
s.querySelectorAll('[data-campo]').forEach(function(e){var k=e.getAttribute('data-campo');
e.textContent=k==='resultado'?reais(resultado(d)):k==='valor'?reais(+d[k]):String(d[k]).replace('.',',')})}
Object.keys(c.valores).forEach(function(k){d[k]=c.valores[k]});
s.querySelectorAll('input[data-k]').forEach(function(x){var k=x.getAttribute('data-k');entradas.push(x);
x.value=d[k];x.oninput=function(){d[k]=+x.value;mostrar()}});
var b=s.querySelector('button');
if(b)b.onclick=function(){Object.keys(c.valores).forEach(function(k){d[k]=c.valores[k]});
entradas.forEach(function(x){x.value=d[x.getAttribute('data-k')]});
s.querySelectorAll('[data-campo]').forEach(function(e){e.textContent=c.previa[e.getAttribute('data-campo')]})};
});
})();
"""

private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

private fun secao(nome: String, d: JSONObject): String = when (nome) {
    "explicacao" -> "<p>${html(d.optString("explicacao"))}</p>"
    "risco" -> "<p><b>Risco:</b> ${html(d.optString("risco"))}</p>"
    "memoria" -> "<p><b>Como calculei:</b> ${html(listOf(d.optString("formula"), d.optString("calculo")).filter { it.isNotBlank() }.joinToString(" · "))}</p>"
    else -> "<p><b>Fonte:</b> ${html(listOf(d.optString("fonte"), d.optString("indices")).filter { it.isNotBlank() }.joinToString(" · "))}</p>"
}

/**
 * M44.2/44.3 · HTML autocontido (D15) só com os cenários escolhidos.
 * Controles existem apenas na versão interativa, com os limites do aprovado.
 * ponytail: documento próprio, não reproduz o desenho do pacote visual.
 */
fun prepararHtml(
    aprovada: Ficha,
    escolhidos: List<CenarioPreparacao>,
    versao: VersaoMaterial,
    alcance: AlcanceHtml = AlcanceHtml.CONGELADO,
    parametros: Set<String> = emptySet(),
): MaterialPreparado {
    aprovada.verificar()
    require(escolhidos.isNotEmpty()) { "Escolha ao menos um cenário." }
    require(escolhidos.all { it.origemId == aprovada.id && it.origemVersao == aprovada.versao }) { "Cenário de outro aprovado." }
    val autorizados = parametrosAutorizados(aprovada.produto)
    val liberados = when (alcance) {
        AlcanceHtml.CONGELADO -> emptyList()
        AlcanceHtml.PARAMETROS_SELECIONADOS -> {
            require(parametros.isNotEmpty() && autorizados.containsAll(parametros)) { "Parâmetro não autorizado." }
            autorizados.filter { it in parametros }
        }
        AlcanceHtml.TODOS_AUTORIZADOS -> autorizados.also { require(it.isNotEmpty()) { "Este produto não tem parâmetro autorizado." } }
    }
    require(liberados.isEmpty() || versao.controles) { "Controles só na versão interativa." }

    val limitesDoAprovado = JSONObject(fichaParaCliente(aprovada).dados).put("produto", aprovada.produto)
    val material = JSONArray()
    val corpo = StringBuilder()
    for (c in escolhidos) {
        val d = JSONObject(c.dados)
        val valores = JSONObject()
        parametrosAutorizados(aprovada.produto).forEach { valores.put(it, d.optDouble(it, 0.0)) }
        val previa = JSONObject()
        c.previa.forEach { previa.put(it.chave, it.texto) }
        material.put(JSONObject().put("id", c.id).put("nome", c.nome).put("valores", valores).put("previa", previa))

        corpo.append("<section id=\"cenario-${c.id}\"><h2>${html(c.nome)}</h2><p>${html(c.origem)}</p><dl>")
        c.previa.forEach { corpo.append("<dt>${it.rotulo}</dt><dd data-campo=\"${it.chave}\">${html(it.texto)}</dd>") }
        corpo.append("</dl>")
        for (k in liberados) {
            val limite = limitesDoControle(k, limitesDoAprovado)
            val passo = if (k == "prazo") "1" else "0.01"
            corpo.append(
                "<label>${ROTULOS_PARAMETRO.getValue(k)}<input type=\"range\" data-k=\"$k\" min=\"${limite.min}\"" +
                    " max=\"${maxOf(limite.max, d.optDouble(k, 0.0))}\" step=\"$passo\" value=\"${d.optDouble(k, 0.0)}\"></label>",
            )
        }
        if (liberados.isNotEmpty()) corpo.append("<button type=\"button\">Restaurar</button>")
        versao.secoes.forEach { corpo.append(secao(it, d)) }
        corpo.append("</section>")
    }

    val bloco = JSONObject().put("produto", aprovada.produto).put("versao", versao.name).put("cenarios", material)
        .toString().replace("<", "\\u003c")
    val script = if (liberados.isEmpty()) "" else "<script>$SCRIPT_MATERIAL</script>"
    val documento = "<!doctype html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\">" +
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'\">" +
        "<style>body{font:1rem/1.5 system-ui;margin:20px;overflow-wrap:anywhere}input,button{display:block;width:100%;min-height:48px}dd{margin:0 0 8px;font-weight:bold}@media (prefers-reduced-motion:reduce){*{transition:none!important;animation:none!important}}</style></head><body>" +
        "<h1>${html(aprovada.produto)} · ${html(aprovada.cliente)}</h1>$corpo<footer>$aviso</footer>" +
        "<script type=\"application/json\" id=\"material\">$bloco</script>$script</body></html>"

    return MaterialPreparado(
        aprovada.id, aprovada.versao, aprovada.produto, aprovada.cliente, versao, alcance, liberados,
        escolhidos, documento, sha(documento),
    )
}

private val BLOCO_MATERIAL = Regex("""(?s)<script type="application/json" id="material">(.*?)</script>""")
private val SECAO = Regex("""(?s)<section id="cenario-([A-Za-z0-9]+)">(.*?)</section>""")
private val VALOR_EXIBIDO = Regex("""<dd data-campo="([a-z]+)">(.*?)</dd>""")

/** M44.4 · O que difere entre a prévia e o documento final. Vazio quando bate. */
fun diferencasDaPrevia(escolhidos: List<CenarioPreparacao>, documento: String): List<String> {
    val saida = mutableListOf<String>()
    val secoes = SECAO.findAll(documento).associate { it.groupValues[1] to it.groupValues[2] }
    val dados = BLOCO_MATERIAL.find(documento)?.let { m ->
        runCatching { JSONObject(m.groupValues[1]).getJSONArray("cenarios") }.getOrNull()
    } ?: return listOf("Documento sem o bloco de dados.")
    val noBloco = (0 until dados.length()).map { dados.getJSONObject(it) }.associateBy { it.getString("id") }
    val esperados = escolhidos.map { it.id }.toSet()
    (noBloco.keys + secoes.keys).filter { it !in esperados }.forEach { saida += "Cenário fora da seleção: $it" }
    for (c in escolhidos) {
        val bloco = noBloco[c.id]
        val secao = secoes[c.id]
        if (bloco == null || secao == null) {
            saida += "Cenário ausente: ${c.nome}"
            continue
        }
        val exibidos = VALOR_EXIBIDO.findAll(secao).associate { it.groupValues[1] to it.groupValues[2] }
        val previa = bloco.getJSONObject("previa")
        val valores = bloco.getJSONObject("valores")
        val dadosDoCenario = JSONObject(c.dados)
        for (campo in c.previa) {
            if (exibidos[campo.chave] != html(campo.texto) || previa.optString(campo.chave) != campo.texto) {
                saida += "${c.nome}: ${campo.rotulo} difere"
            }
        }
        valores.keys().forEach {
            if (valores.getDouble(it) != dadosDoCenario.optDouble(it, 0.0)) saida += "${c.nome}: valor interno de $it difere"
        }
    }
    return saida
}

private fun citaNome(texto: String, nome: String): Boolean {
    fun limpo(s: String) = " " + java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("""\p{M}"""), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "
    return limpo(nome).length > 4 && limpo(texto).contains(limpo(nome))
}

/**
 * M44.4 · Última checagem antes da folha Android. Lista vazia libera.
 * [atual] é a ficha lida de novo do acervo; [outrosClientes] são nomes que não podem aparecer.
 */
fun impedimentosDoMaterial(
    material: MaterialPreparado,
    atual: Ficha,
    documento: String,
    outrosClientes: Collection<String> = emptyList(),
): List<String> {
    val saida = mutableListOf<String>()
    if (!atual.aprovada) saida += "Aprove o explicador antes de enviar."
    if (atual.id != material.fichaId || atual.versao != material.versao) saida += "O aprovado mudou. Prepare de novo."
    if (sha(documento) != material.sha256) saida += "O arquivo foi alterado depois da prévia."
    saida += diferencasDaPrevia(material.cenarios, documento)

    // D9 campo a campo: juntar o documento inteiro somaria números de linhas vizinhas.
    val textos = mutableListOf(material.cliente)
    material.cenarios.forEach { c ->
        textos += c.nome
        val d = JSONObject(c.dados)
        textos += (TEXTOS_APROVADOS + listOf("formula", "calculo")).map { d.optString(it) }
    }
    if (textos.any(::proibidoNaSaida)) saida += "O arquivo teria dado bloqueado (CPF, CNPJ ou conta)."
    if (outrosClientes.filter { !it.equals(material.cliente, ignoreCase = true) }.any { nome -> textos.any { citaNome(it, nome) } }) {
        saida += "O material cita outro cliente."
    }
    return saida
}
