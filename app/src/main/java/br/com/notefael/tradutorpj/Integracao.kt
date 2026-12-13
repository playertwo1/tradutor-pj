package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/* Ligação dos módulos puros M08–M10 à geração e às revisões. Sem Android. */

/** O ajuste por conversa leva texto atual e premissas, por isso aceita mais que um pedido novo. */
const val MAXIMO_CONTEXTO = 25_000

/** Entradas da geração além do pedido. `conferir` acrescenta exigências do chamador à validação (M10). */
class Opcoes(
    val maximoPedido: Int = ComposicaoPedido.MAXIMO_PEDIDO,
    val cancelado: () -> Boolean = { false },
    val conferir: (JSONObject) -> Diagnostico? = { null },
    val aoCorrigir: (Desfecho.AguardandoRevisao) -> Unit = {},
)

/** Rascunho bloqueado após o limite de correção: nada é salvo nem apresentado. */
class RascunhoBloqueado(val desfecho: Desfecho.Bloqueado) : IllegalArgumentException("Rascunho bloqueado")

internal fun dadosDaResposta(leitura: PacoteHibrido.Leitura): JSONObject = when (leitura) {
    is PacoteHibrido.Leitura.Legado -> leitura.dados
    is PacoteHibrido.Leitura.Novo -> leitura.pacote.getJSONObject("visual").getJSONObject("dadosIniciais")
}

/** Primeira falha da resposta, ou null quando leitura, fórmulas, conta e D9 passam. */
internal fun diagnosticar(resposta: String, produto: String, conferir: (JSONObject) -> Diagnostico?): Diagnostico? {
    val leitura = runCatching { PacoteHibrido.ler(resposta) }.getOrNull()
        ?: return Diagnostico(Categoria.LEITURA, "resposta", "Envelope ou registro completo e válido")
    if (leitura is PacoteHibrido.Leitura.Novo) conferirFormulas(leitura.pacote.getJSONObject("visual"))?.let { return it }
    val o = dadosDaResposta(leitura)
    if (runCatching { validar(o) }.isFailure) return Diagnostico(Categoria.LEITURA, "dadosIniciais", "Registro financeiro completo e dentro dos limites")
    val esperado = resultadoEsperado(produto, o.getDouble("valor"), o.getInt("prazo"), o.getDouble("taxa"), o.optDouble("reserva", 0.0))
    if (esperado == null) {
        if (!o.has("cenarios")) return Diagnostico(Categoria.LEITURA, "cenarios", "Cenários obrigatórios para este produto")
    } else if (!(esperado >= 0 && kotlin.math.abs(esperado - o.optDouble("resultado")) <= 0.011)) {
        return Diagnostico(Categoria.CALCULO, "resultado", "Valor que confere com a fórmula do produto")
    }
    if (runCatching { Historico.verificarPrivacidade(conteudoDe(o)) }.isFailure) {
        return Diagnostico(Categoria.LEITURA, "explicacao", "Textos dentro do tamanho e sem sequência que pareça documento ou conta")
    }
    return conferir(o)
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
        Controle(it.getString("id"), TipoControle.valueOf(it.getString("tipo").uppercase(java.util.Locale.ROOT)), it.getString("unidade"),
            it.getDouble("minimo"), it.getDouble("maximo"), it.getDouble("valorInicial"))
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
        cenarios = cenarios,
    )
}

/** Exigência do ajuste de linguagem: valores e cenários iguais aos da revisão de origem. */
internal fun conferirConstantes(origem: Conteudo): (JSONObject) -> Diagnostico? = { o ->
    val novo = conteudoDe(o)
    when {
        novo.valores != origem.valores -> Diagnostico(Categoria.CALCULO, "valor", "Valores, prazos e taxas iguais aos da revisão de origem")
        novo.cenarios != origem.cenarios -> Diagnostico(Categoria.CALCULO, "cenarios", "Cenários iguais aos da revisão de origem")
        else -> null
    }
}

/**
 * Devolve a revisão que guarda `dados` sob o registro `id`, criando-a se faltar (explicador antigo, geração nova
 * ou controle mexido). Nenhuma revisão existente é alterada.
 */
internal fun registrarRevisao(repo: RepositorioRevisoes, grupo: String, id: String, dados: String): Revisao {
    val conteudo = conteudoDe(JSONObject(dados))
    val historico = Historico(repo, grupo) { id }
    val anteriores = historico.revisoes()
    anteriores.lastOrNull { (it.id == id || it.origemId == id) && it.conteudo == conteudo }?.let { return it }
    if (anteriores.isEmpty()) return historico.iniciar(conteudo)
    Historico.verificarPrivacidade(conteudo)
    val repetido = anteriores.any { it.id == id }
    return Revisao(
        if (repetido) UUID.randomUUID().toString() else id,
        grupo,
        anteriores.last().numero + 1,
        if (repetido) id else anteriores.last().id,
        conteudo,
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
        (0 until cenarios.length()).map { val c = cenarios.getJSONObject(it); Cenario(c.getString("nome"), mapa(c.getJSONObject("valores"))) },
    )
}
