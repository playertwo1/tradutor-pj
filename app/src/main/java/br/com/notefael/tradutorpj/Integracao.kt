package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/* Ligação dos módulos puros M08–M10 à geração e às revisões. Sem Android. */

/** O ajuste por conversa leva texto atual e premissas, por isso aceita mais que um pedido novo. */
const val MAXIMO_CONTEXTO = 25_000

/** Entradas da geração além do pedido. `conferir` acrescenta exigências do chamador à validação (M10). */
class Opcoes(
    val maximoPedido: Int = ComposicaoPedido.MAXIMO_PEDIDO,
    val cancelado: () -> Boolean = { false },
    val conferir: (JSONObject) -> Diagnostico? = { null },
    /** "Meu jeito de escrever" ligado; vazio deixa o pedido como antes. */
    val amostra: String = "",
    /** Regras pessoais que valem neste pedido (M51); vazio deixa o pedido como antes. */
    val regras: String = "",
    val aoCorrigir: (Desfecho.AguardandoRevisao) -> Unit = {}
)

/** Rascunho bloqueado após o limite de correção: nada é salvo nem apresentado. */
class RascunhoBloqueado(val desfecho: Desfecho.Bloqueado) : IllegalArgumentException("Rascunho bloqueado")

internal fun dadosDaResposta(leitura: PacoteHibrido.Leitura): JSONObject = when (leitura) {
    is PacoteHibrido.Leitura.Legado -> leitura.dados
    is PacoteHibrido.Leitura.Novo -> leitura.pacote.getJSONObject("visual").getJSONObject("dadosIniciais")
}

/** Primeira falha da resposta, ou null quando leitura, fórmulas e conta passam. */
internal fun diagnosticar(resposta: String, produto: String, conferir: (JSONObject) -> Diagnostico?): Diagnostico? {
    val leitura = runCatching { PacoteHibrido.ler(resposta) }.getOrNull()
        ?: return Diagnostico(Categoria.LEITURA, "resposta", "Envelope ou registro completo e válido")
    val ehEstudo = leitura is PacoteHibrido.Leitura.Novo && ehPacoteEstudoCaso(leitura.pacote)
    if (leitura is PacoteHibrido.Leitura.Novo) {
        val visual = leitura.pacote.getJSONObject("visual")
        conferirFormulas(visual)?.let { return it }
        if (ehEstudo) {
            conferirEstudoCaso(visual)?.let { return it }
        } else {
            conferirSegurancaVisual(visual)?.let { return it }
        }
    }
    val o = dadosDaResposta(leitura)
    if (runCatching { validar(o) }.isFailure) return Diagnostico(Categoria.LEITURA, "dadosIniciais", "Registro financeiro completo e dentro dos limites")
    val esperado = resultadoEsperado(produto, o.getDouble("valor"), o.getInt("prazo"), o.getDouble("taxa"), o.optDouble("reserva", 0.0))
    if (esperado == null) {
        if (!ehEstudo && !o.has("cenarios")) return Diagnostico(Categoria.LEITURA, "cenarios", "Cenários obrigatórios para este produto")
    } else if (!(esperado >= 0 && kotlin.math.abs(esperado - o.optDouble("resultado")) <= 0.011)) {
        return Diagnostico(Categoria.CALCULO, "resultado", "Valor que confere com a fórmula do produto")
    }
    if (runCatching { conteudoDe(o) }.isFailure) {
        return Diagnostico(Categoria.LEITURA, "explicacao", "Textos completos e dentro do tamanho")
    }
    return conferir(o)
}

/** Garante que o pacote gerado limita ações ao documento e não referencia recursos externos (M41.3). */
internal fun conferirSegurancaVisual(visual: JSONObject): Diagnostico? {
    val seguranca = revisarComponenteCaso(visual).achados.firstOrNull { it.categoria == "seguranca" } ?: return null
    return Diagnostico(Categoria.LEITURA, "visual", seguranca.mensagem)
}

/** Revisão completa de segurança e acessibilidade para estudo de caso e miniaplicativo (M41.3). */
fun conferirEstudoCaso(visual: JSONObject): Diagnostico? {
    val primeiro = revisarComponenteCaso(visual).achados.firstOrNull() ?: return null
    return Diagnostico(Categoria.LEITURA, "visual", primeiro.mensagem)
}

private val FORMATOS_ESTUDO_CASO = setOf("estudo-de-caso", "miniaplicativo")

private fun ehPacoteEstudoCaso(pacote: JSONObject): Boolean {
    val modo = pacote.optJSONObject("pedido")?.optString("modo").orEmpty()
    if (modo in FORMATOS_ESTUDO_CASO) return true
    val visual = pacote.optJSONObject("visual") ?: return false
    val formato = visual.optJSONObject("dadosIniciais")?.optString("formatoApresentacao").orEmpty()
    if (formato in FORMATOS_ESTUDO_CASO) return true
    return visual.optString("html").contains("caso-container")
}

private fun ehFichaEstudoCaso(ficha: Ficha, visual: JSONObject): Boolean {
    val leitura = runCatching { PacoteHibrido.ler(ficha.dados) }.getOrNull()
    if (leitura is PacoteHibrido.Leitura.Novo && ehPacoteEstudoCaso(leitura.pacote)) return true
    val registro = runCatching { registroPlano(ficha.dados) }.getOrNull()
    if (registro?.optString("formatoApresentacao").orEmpty() in FORMATOS_ESTUDO_CASO) return true
    val prod = ficha.produto.lowercase(Locale.ROOT)
    if (prod == "estudo de caso" || prod == "miniaplicativo") return true
    return visual.optString("html").contains("caso-container")
}

private inline fun <reified T> extrairJsonDeJs(js: String, nomeVar: String): T? {
    val marcador = "var $nomeVar="
    val idx = js.indexOf(marcador)
    if (idx < 0) return null
    val trecho = js.substring(idx + marcador.length)
    return runCatching { JSONTokener(trecho).nextValue() as? T }.getOrNull()
}

private fun construirPainelDeJs(js: String): Painel? {
    val controlesArr = extrairJsonDeJs<JSONArray>(js, "controlesDef") ?: return null
    val resultadosArr = extrairJsonDeJs<JSONArray>(js, "resultadosDef") ?: return null
    val constantesObj = extrairJsonDeJs<JSONObject>(js, "constantes")
    return runCatching {
        val controles = (0 until controlesArr.length()).map { i ->
            val c = controlesArr.getJSONObject(i)
            Controle(
                c.getString("id"),
                TipoControle.valueOf(c.getString("tipo").uppercase(Locale.ROOT)),
                c.getString("unidade"),
                c.getDouble("minimo"),
                c.getDouble("maximo"),
                c.getDouble("inicial")
            )
        }
        val constantes = mutableMapOf<String, Double>()
        if (constantesObj != null) {
            val chaves = constantesObj.keys()
            while (chaves.hasNext()) {
                val k = chaves.next()
                constantes[k] = constantesObj.getDouble(k)
            }
        }
        val resultados = (0 until resultadosArr.length()).map { i ->
            val r = resultadosArr.getJSONObject(i)
            Resultado(
                r.getString("id"),
                r.getString("unidade"),
                r.getString("formula"),
                r.optString("fonte").ifBlank { "Estudo de caso" }
            )
        }
        Painel(controles, constantes, resultados)
    }.getOrNull()
}

private fun validarEstadoControlesEstudoCaso(dados: String, visual: JSONObject): List<AchadoRevisaoCaso> {
    val registro = runCatching { registroPlano(dados) }.getOrNull()
        ?: return listOf(AchadoRevisaoCaso("calculo", "critica", "Dados capturados inválidos para o estudo de caso"))
    val achados = mutableListOf<AchadoRevisaoCaso>()
    val js = visual.optString("js")
    val temDefinicaoCompleta = visual.has("controles") && visual.has("resultados") && visual.has("fontes")
    val temDefinicaoJs = js.contains("var controlesDef=") && js.contains("var resultadosDef=")
    val painel = when {
        temDefinicaoCompleta -> runCatching { painelDoPacote(visual) }.getOrNull()
        temDefinicaoJs -> construirPainelDeJs(js)
        else -> null
    }
    if ((temDefinicaoCompleta || temDefinicaoJs) && painel == null) {
        achados += AchadoRevisaoCaso("calculo", "critica", "Fórmula do estudo de caso inválida ou com ciclo")
    } else if (painel != null) {
        val controlesArr = if (temDefinicaoCompleta) visual.getJSONArray("controles") else extrairJsonDeJs<JSONArray>(js, "controlesDef")!!
        var erroControle = false
        for (i in 0 until controlesArr.length()) {
            val id = controlesArr.getJSONObject(i).getString("id")
            if (!registro.has(id)) continue
            val valor = registro.optDouble(id, Double.NaN)
            if (runCatching { painel.definir(id, valor) }.isFailure) {
                achados += AchadoRevisaoCaso("calculo", "critica", "Valor inválido ou fora do intervalo para o controle '$id'")
                erroControle = true
            }
        }
        if (!erroControle) {
            val indefinidos = painel.leitura().indefinidos
            if (indefinidos.isNotEmpty()) {
                achados += AchadoRevisaoCaso("calculo", "critica", "Resultado indefinido com os controles atuais: ${indefinidos.joinToString()}")
            }
        }
    }
    val temCalculoIndefinido = registro.optString("calculo").contains("= indefinido", ignoreCase = true) ||
        (registro.has("resultado") && registro.isNull("resultado"))
    if (temCalculoIndefinido && achados.none { it.categoria == "calculo" }) {
        achados += AchadoRevisaoCaso("calculo", "critica", "Memória de cálculo contém resultado indefinido")
    }
    return achados
}

/**
 * Valida estudo de caso antes da aprovação (M41.3 e estado capturado dos controles).
 * Registros legados sem `visual` e pacotes genéricos de outros formatos são preservados.
 */
fun validarEstudoCasoParaAprovacao(ficha: Ficha): RelatorioRevisaoCaso {
    val visual = visualEmbutido(ficha.dados) ?: return RelatorioRevisaoCaso(aprovado = true, achados = emptyList())
    if (!ehFichaEstudoCaso(ficha, visual)) {
        return RelatorioRevisaoCaso(aprovado = true, achados = emptyList())
    }
    val revisao = revisarComponenteCaso(visual)
    val achados = revisao.achados.toMutableList()
    achados += validarEstadoControlesEstudoCaso(ficha.dados, visual)
    return RelatorioRevisaoCaso(aprovado = achados.isEmpty(), achados = achados)
}

/** Compila as fórmulas do pacote no catálogo fechado. Resultado não finito bloqueia: não vira número na tela. */
internal fun conferirFormulas(visual: JSONObject): Diagnostico? {
    val painel = runCatching { painelDoPacote(visual) }.getOrNull()
        ?: return Diagnostico(Categoria.CALCULO, "visual.resultados", "Fórmulas do catálogo, com variáveis declaradas e sem ciclo")
    val indefinido = painel.leitura().indefinidos.firstOrNull() ?: return null
    val resultados = visual.getJSONArray("resultados")
    val i = (0 until resultados.length()).first { resultados.getJSONObject(it).getString("id") == indefinido }
    return Diagnostico(Categoria.CALCULO, "visual.resultados[$i].formula", "Resultado finito com os valores iniciais")
}

internal fun painelDoPacote(visual: JSONObject): Painel {
    fun JSONArray.objetos() = (0 until length()).map { getJSONObject(it) }
    val controles = visual.getJSONArray("controles").objetos().map {
        Controle(
            it.getString("id"),
            TipoControle.valueOf(it.getString("tipo").uppercase(java.util.Locale.ROOT)),
            it.getString("unidade"),
            it.getDouble("minimo"),
            it.getDouble("maximo"),
            it.getDouble("valorInicial")
        )
    }
    val fonte = visual.getJSONArray("fontes").getJSONObject(0)
    val referencia = listOf("orgao", "referencia", "data").joinToString(" · ") { fonte.getString(it) }.take(500)
    val resultados = visual.getJSONArray("resultados").objetos().map {
        Resultado(it.getString("id"), it.getString("unidade"), it.getString("formula"), referencia)
    }
    val reservados = (controles.map { it.id } + resultados.map { it.id }).toSet()
    val dados = visual.getJSONObject("dadosIniciais")
    val constantes = dados.keys().asSequence()
        .filter { it !in reservados && dados.get(it) is Number && it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,63}")) }
        .associateWith { dados.getDouble(it) }
    return Painel(controles, constantes, resultados)
}

/** Parte do registro que vira revisão: texto, valores e cenários. A fonte fica no registro, não na conversa. */
internal fun conteudoDe(o: JSONObject): Conteudo {
    val lista = o.optJSONArray("cenarios")
    val cenarios = (0 until (lista?.length() ?: 0)).map { i ->
        val c = lista!!.getJSONObject(i)
        Cenario(c.getString("nome"), listOf("valor", "prazo", "taxa").associateWith { c.getDouble(it) })
    }
    return Conteudo(
        texto = o.getString("explicacao") + "\nRisco: " + o.getString("risco"),
        premissas = cenarios.map { c -> "${c.nome}: " + c.valores.entries.joinToString(", ") { "${it.key} ${it.value}" } },
        valores = listOf("valor", "prazo", "taxa", "reserva", "lance").associateWith { o.optDouble(it, 0.0) },
        cenarios = cenarios
    )
}

/**
 * Exigência do ajuste: só os números pedidos mudam, e exatamente para o que foi pedido. Sem [ajuste] ou num ajuste
 * de linguagem, valores e cenários ficam iguais aos da revisão de origem.
 */
internal fun conferirConstantes(origem: Conteudo, ajuste: Ajuste? = null): (JSONObject) -> Diagnostico? = { o ->
    val novo = conteudoDe(o)
    val numeros = ajuste as? Ajuste.MudarNumeros
    val pedidos = numeros?.novos.orEmpty()
    val esperados = origem.valores + pedidos
    val errado = (esperados.keys + novo.valores.keys).firstOrNull { novo.valores[it] != esperados[it] }
    when {
        errado != null && errado in pedidos ->
            Diagnostico(Categoria.CALCULO, errado, "Igual à linha '$errado = ' do pedido de ajuste")
        errado != null -> Diagnostico(Categoria.CALCULO, "valor", "Valores, prazos e taxas iguais aos da revisão de origem")
        numeros != null && !numeros.cenariosConferem(origem, novo.cenarios) ->
            Diagnostico(Categoria.CALCULO, "cenarios", "Mesma quantidade, com os valores novos e sem mudar número não pedido")
        numeros == null && novo.cenarios != origem.cenarios ->
            Diagnostico(Categoria.CALCULO, "cenarios", "Cenários iguais aos da revisão de origem")
        else -> null
    }
}

/**
 * Devolve a revisão que guarda `dados` sob o registro `id`, criando-a se faltar (explicador antigo, geração nova
 * ou controle mexido). Nenhuma revisão existente é alterada.
 */
internal fun registrarRevisao(repo: RepositorioRevisoes, grupo: String, id: String, dados: String): Revisao {
    val conteudo = conteudoDe(registroPlano(dados))
    val historico = Historico(repo, grupo) { id }
    val anteriores = historico.revisoes()
    anteriores.lastOrNull { (it.id == id || it.origemId == id) && it.conteudo == conteudo }?.let { return it }
    if (anteriores.isEmpty()) return historico.iniciar(conteudo)
    val repetido = anteriores.any { it.id == id }
    return Revisao(
        if (repetido) UUID.randomUUID().toString() else id,
        grupo,
        anteriores.last().numero + 1,
        if (repetido) id else anteriores.last().id,
        conteudo
    ).also(repo::gravar)
}

internal fun Revisao.paraJson(): String = JSONObject()
    .put("texto", conteudo.texto)
    .put("premissas", JSONArray(conteudo.premissas))
    .put("valores", JSONObject(conteudo.valores))
    .put("cenarios", JSONArray(conteudo.cenarios.map { JSONObject().put("nome", it.nome).put("valores", JSONObject(it.valores)) }))
    .toString()

private val PRODUTOS_CONFERIDOS = setOf("Consórcio", "SAC × Price", "Capital de giro", "Antecipação")

/** Laudo da tela de revisão. JSON ilegível vira inconsistência e não inventa número aprovável. */
const val AVISO_SEM_CONFERENCIA = "Conta não conferida pelo app. Confira os cálculos antes de aprovar."

/** Fora dos produtos conferidos não há laudo: a tela precisa dizer isso, em vez de ficar em silêncio. */
fun avisoSemConferencia(produto: String): String? = if (produto in PRODUTOS_CONFERIDOS) null else AVISO_SEM_CONFERENCIA

fun laudoParaRevisao(produto: String, dados: String): LaudoConferencia? {
    if (produto !in PRODUTOS_CONFERIDOS) return null
    val o = runCatching { JSONObject(dados) }.getOrNull()
        ?: return laudoDosNumeros(produto, BigDecimal.ZERO, 0, BigDecimal.ZERO)
    fun dec(chave: String) = BigDecimal.valueOf(o.optDouble(chave, 0.0))
    val resultado = if (o.has("resultado") && !o.isNull("resultado")) dec("resultado") else null
    return laudoDosNumeros(produto, dec("valor"), o.optInt("prazo", 0), dec("taxa"), dec("reserva"), dec("lance"), resultado)
}

internal fun conteudoDeJson(texto: String): Conteudo {
    val o = JSONObject(texto)
    fun mapa(m: JSONObject) = m.keys().asSequence().associateWith { m.getDouble(it) }
    val premissas = o.getJSONArray("premissas")
    val cenarios = o.getJSONArray("cenarios")
    return Conteudo(
        o.getString("texto"),
        (0 until premissas.length()).map { premissas.getString(it) },
        mapa(o.getJSONObject("valores")),
        (0 until cenarios.length()).map {
            val c = cenarios.getJSONObject(it)
            Cenario(c.getString("nome"), mapa(c.getJSONObject("valores")))
        }
    )
}
