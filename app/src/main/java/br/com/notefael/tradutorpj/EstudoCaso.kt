package br.com.notefael.tradutorpj

import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/*
 * M41 · Estudo de caso e miniaplicativo (Kotlin puro).
 * Combina contexto, decisão a explorar, hipóteses, miniaplicativo com controles inéditos,
 * consequências, resumo e memória de cálculo sincronizados sobre o mesmo Painel offline.
 * Inclui interpretação de pedido em linguagem natural (M41.1), revisão de acessibilidade e
 * segurança limitada ao documento (M41.3) e mapa dos dez formatos da V0.6 (M41.4).
 */

const val VERSAO_ESTUDO_CASO = 1

private val ID_CASO = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")
private val REGEX_URL_EXTERNA = Regex("""(?i)(?:https?://|(?<!:)//|@import\b|javascript:)""")

// Namespace SVG (xmlns) é só identificador: não há busca. Tolerado apenas como atributo exato,
// para o selo offline em data:image/svg+xml não ser tomado por URL externa.
private val NAMESPACE_SVG = Regex("""http(?:%3A|:)//www\.w3\.org/2000/svg(?=%27|%22|['"\s>])""", RegexOption.IGNORE_CASE)

internal fun temUrlExterna(texto: String): Boolean =
    REGEX_URL_EXTERNA.containsMatchIn(texto.replace(NAMESPACE_SVG, ""))
private val REGEX_ACAO_FORA_DOCUMENTO = Regex(
    """\b(?:location|fetch|XMLHttpRequest|sendBeacon|WebSocket|EventSource|RTCPeerConnection|cookie|eval|localStorage|sessionStorage|indexedDB)\b""" +
        """|\.\s*(?:href|action|formAction|submit)\b|\.\s*open\s*\(|(?<![\w$.])open\s*\(|\bimport\s*\(|\bFunction\s*\(""" +
        """|\b(?:window|self|top|parent|globalThis|document|frames)\s*\[|http-equiv|<\s*form\b|target\s*=\s*["']?\s*_blank"""
)
private val REGEX_REDECLARACAO_LEITOR = Regex("""\b(?:const|let|var|function|class)\s+(?:d|el)\b""")
private val REGEX_FONTE_PX = Regex("""font(?:-size)?\s*:\s*[\d.]+\s*px""", RegexOption.IGNORE_CASE)

/** Os dez formatos previstos em H10, distribuídos pelas fatias da V0.6 (M41.4). */
enum class FormatoApresentacao(
    val rotulo: String,
    val fatia: String,
    val arquivoCodigo: String,
    val arquivoProva: String,
) {
    INFOGRAFICO_VERTICAL("Infográfico vertical", "M38", "Narrativa.kt", "NarrativaTest.kt"),
    SLIDES_INTERATIVOS("Slides interativos", "M38", "Narrativa.kt", "NarrativaTest.kt"),
    SIMULADOR("Simulador", "M39", "Simulador.kt", "SimuladorTest.kt"),
    EXPLICACAO_ANIMADA("Explicação animada", "M40", "LinhaDoTempo.kt", "LinhaDoTempoTest.kt"),
    PAINEL_INDICADORES("Painel de indicadores", "M39", "Simulador.kt", "SimuladorTest.kt"),
    COMPARADOR("Comparador", "M39", "Simulador.kt", "SimuladorTest.kt"),
    LINHA_DO_TEMPO("Linha do tempo", "M40", "LinhaDoTempo.kt", "LinhaDoTempoTest.kt"),
    ESTUDO_DE_CASO("Estudo de caso", "M41", "EstudoCaso.kt", "EstudoCasoTest.kt"),
    MINIAPLICATIVO("Miniaplicativo", "M41", "EstudoCaso.kt", "EstudoCasoTest.kt"),
    RELATORIO_EXECUTIVO("Relatório executivo", "M38", "Narrativa.kt", "NarrativaTest.kt"),
}

data class HipoteseCaso(
    val id: String,
    val descricao: String,
    val controleId: String,
    val referencia: String,
) {
    init {
        require(ID_CASO.matches(id)) { "ID de hipótese inválido: $id" }
        require(descricao.isNotBlank()) { "Descrição da hipótese obrigatória" }
        require(ID_CASO.matches(controleId)) { "Controle de hipótese inválido: $controleId" }
        require(referencia.isNotBlank()) { "Referência da hipótese obrigatória" }
    }
}

data class ControleCaso(
    val controle: Controle,
    val rotulo: String,
    val dica: String,
    val passo: Double = 1.0,
    val opcoesSelecao: List<String> = emptyList(),
) {
    init {
        require(rotulo.isNotBlank()) { "Rótulo do controle obrigatório" }
        require(passo.isFinite() && passo > 0.0) { "Passo do controle deve ser positivo" }
        if (controle.tipo == TipoControle.SELECAO && opcoesSelecao.isNotEmpty()) {
            val esperado = (controle.maximo - controle.minimo).toInt() + 1
            require(opcoesSelecao.size == esperado) { "Opções de seleção devem corresponder ao intervalo" }
        }
    }
}

data class ResultadoCaso(
    val resultado: Resultado,
    val rotulo: String,
    val formatoNumero: String = "moeda",
) {
    init {
        require(rotulo.isNotBlank()) { "Rótulo do resultado obrigatório" }
        require(formatoNumero in setOf("moeda", "meses", "percentual", "numero")) { "Formato numérico desconhecido: $formatoNumero" }
    }
}

/**
 * Regra de consequência baseada em expressão fechada (`Expressao`).
 * Condição > 0 significa desfecho favorável; <= 0 significa desfecho desfavorável; não finito vira indefinido.
 */
data class RegraConsequencia(
    val id: String,
    val titulo: String,
    val resultadoId: String,
    val formulaCondicao: String,
    val desfechoSeVerdadeiro: String,
    val desfechoSeFalso: String,
    val impactoPositivo: String,
    val impactoNegativo: String,
) {
    init {
        require(ID_CASO.matches(id)) { "ID de consequência inválido: $id" }
        require(titulo.isNotBlank()) { "Título da consequência obrigatório" }
        require(ID_CASO.matches(resultadoId)) { "Resultado de referência inválido: $resultadoId" }
        require(formulaCondicao.isNotBlank() && formulaCondicao.length <= Expressao.TAMANHO_MAXIMO) { "Fórmula de condição inválida" }
        require(listOf(desfechoSeVerdadeiro, desfechoSeFalso, impactoPositivo, impactoNegativo).all { it.isNotBlank() }) {
            "Textos da consequência são obrigatórios"
        }
    }
}

data class RecursoLocalCaso(
    val id: String,
    val mime: String,
    val conteudoDataUri: String,
    val descricaoAcessivel: String,
) {
    init {
        require(id.matches(Regex("[A-Za-z][A-Za-z0-9._-]{0,63}"))) { "ID de recurso local inválido: $id" }
        require(mime.isNotBlank()) { "MIME do recurso obrigatório" }
        require(conteudoDataUri.startsWith("data:", ignoreCase = true)) { "Recurso local deve usar data URI offline" }
        require(!temUrlExterna(conteudoDataUri)) { "Recurso local não pode referenciar URL externa" }
        require(descricaoAcessivel.isNotBlank()) { "Descrição acessível (alt) do recurso é obrigatória" }
    }
}

data class ConsequenciaAvaliada(
    val id: String,
    val titulo: String,
    val favoravel: Boolean?,
    val desfecho: String,
    val impacto: String,
    val valorReferencia: Double?,
)

data class ResumoCaso(
    val titulo: String,
    val contexto: String,
    val decisao: String,
    val desfechoPrincipal: String,
    val indicadores: List<String>,
    val consequencias: List<ConsequenciaAvaliada>,
    val memoria: List<String>,
    val riscos: List<String>,
    val fontes: List<FonteDado>,
    val aviso: String,
)

data class AchadoRevisaoCaso(
    val categoria: String,
    val gravidade: String,
    val mensagem: String,
)

data class RelatorioRevisaoCaso(
    val aprovado: Boolean,
    val achados: List<AchadoRevisaoCaso>,
)

data class ModeloEstudoCaso(
    val id: String,
    val titulo: String,
    val contexto: String,
    val decisao: String,
    val cliente: String,
    val produto: String,
    val hipoteses: List<HipoteseCaso>,
    val controles: List<ControleCaso>,
    val constantes: Map<String, Double>,
    val resultados: List<ResultadoCaso>,
    val consequencias: List<RegraConsequencia>,
    val riscos: List<String>,
    val fontes: List<FonteDado>,
    val recursos: List<RecursoLocalCaso> = emptyList(),
    val aviso: String = ExemploCnc.AVISO,
    val versaoPrompt: Int = VERSAO_PROMPT_INEDITO,
    val versaoModelo: Int = VERSAO_MODELO_INEDITO,
) {
    init {
        require(ID_CASO.matches(id)) { "ID do estudo de caso inválido: $id" }
        require(listOf(titulo, contexto, decisao, cliente, produto, aviso).all { it.isNotBlank() }) {
            "Campos principais do estudo de caso são obrigatórios"
        }
        require(hipoteses.isNotEmpty()) { "Informe ao menos uma hipótese" }
        require(controles.isNotEmpty()) { "Informe ao menos um controle no miniaplicativo" }
        require(resultados.isNotEmpty()) { "Informe ao menos um resultado" }
        require(consequencias.isNotEmpty()) { "Informe ao menos uma consequência" }
        require(riscos.isNotEmpty() && riscos.all { it.isNotBlank() }) { "Informe ao menos um risco" }
        require(fontes.isNotEmpty()) { "Informe ao menos uma fonte" }
        require(recursos.map { it.id }.toSet().size == recursos.size) { "Recurso local duplicado" }

        val idsControle = controles.map { it.controle.id }.toSet()
        for (h in hipoteses) require(h.controleId in idsControle) { "Hipótese '${h.id}' referencia controle inexistente '${h.controleId}'" }

        val painel = Painel(controles.map { it.controle }, constantes, resultados.map { it.resultado })
        val variaveisDisponiveis = idsControle + constantes.keys + resultados.map { it.resultado.id }
        val idsConsequencia = mutableSetOf<String>()
        val idsResultado = resultados.map { it.resultado.id }.toSet()
        for (c in consequencias) {
            require(idsConsequencia.add(c.id)) { "Consequência duplicada: ${c.id}" }
            require(c.resultadoId in idsResultado) { "Consequência '${c.id}' referencia resultado inexistente '${c.resultadoId}'" }
            Expressao.compilar(c.formulaCondicao, variaveisDisponiveis)
        }
        require(painel.leitura().indefinidos.isEmpty()) { "Valores iniciais produzem resultado indefinido" }
    }
}

class EstudoCaso private constructor(
    val modelo: ModeloEstudoCaso,
    val valores: Map<String, Double>,
    val aprovada: Boolean = false,
    val historicoTransformacoes: List<String> = emptyList(),
) {
    companion object {
        fun criar(modelo: ModeloEstudoCaso): EstudoCaso =
            EstudoCaso(modelo, modelo.controles.associate { it.controle.id to it.controle.inicial }, aprovada = false)
    }

    private fun montarPainel(): Painel =
        Painel(modelo.controles.map { it.controle }, modelo.constantes, modelo.resultados.map { it.resultado }).also { p ->
            for ((k, v) in valores) p.definir(k, v)
        }

    fun definir(idControle: String, valor: Double): EstudoCaso {
        val painel = montarPainel()
        painel.definir(idControle, valor)
        val novos = painel.leitura().controles
        if (novos == valores) return this
        return EstudoCaso(modelo, novos, aprovada = false, historicoTransformacoes = historicoTransformacoes)
    }

    fun restaurar(): EstudoCaso =
        EstudoCaso(modelo, modelo.controles.associate { it.controle.id to it.controle.inicial }, aprovada = false, historicoTransformacoes = historicoTransformacoes)

    fun leitura(): LeituraPainel = montarPainel().leitura()

    fun consequenciasAvaliadas(): List<ConsequenciaAvaliada> {
        val l = leitura()
        val entrada = HashMap<String, Double>(modelo.constantes)
        entrada.putAll(l.controles)
        for ((k, v) in l.valores) if (v != null) entrada[k] = v
        val variaveis = modelo.controles.map { it.controle.id }.toSet() + modelo.constantes.keys + modelo.resultados.map { it.resultado.id }
        return modelo.consequencias.map { regra ->
            val valorRef = l.valores[regra.resultadoId]
            val aval = runCatching {
                Expressao.compilar(regra.formulaCondicao, variaveis).avaliar(entrada)
            }.getOrDefault(Double.NaN)
            when {
                !aval.isFinite() || valorRef == null -> ConsequenciaAvaliada(
                    id = regra.id,
                    titulo = regra.titulo,
                    favoravel = null,
                    desfecho = "${regra.titulo}: cálculo indefinido com os parâmetros atuais.",
                    impacto = "Ajuste os controles para obter um valor finito.",
                    valorReferencia = null,
                )
                aval > 0.0 -> ConsequenciaAvaliada(
                    id = regra.id,
                    titulo = regra.titulo,
                    favoravel = true,
                    desfecho = regra.desfechoSeVerdadeiro,
                    impacto = regra.impactoPositivo,
                    valorReferencia = valorRef,
                )
                else -> ConsequenciaAvaliada(
                    id = regra.id,
                    titulo = regra.titulo,
                    favoravel = false,
                    desfecho = regra.desfechoSeFalso,
                    impacto = regra.impactoNegativo,
                    valorReferencia = valorRef,
                )
            }
        }
    }

    fun resumo(): ResumoCaso {
        val l = leitura()
        val avaliadas = consequenciasAvaliadas()
        val indicadores = modelo.resultados.map { rc ->
            val v = l.valores[rc.resultado.id]
            "${rc.rotulo}: ${formatarValorCaso(v, rc.formatoNumero, rc.resultado.unidade)}"
        }
        val memoria = modelo.resultados.map { rc ->
            "${rc.rotulo} — ${l.memoria.getValue(rc.resultado.id)}"
        }
        val desfechoPrincipal = avaliadas.firstOrNull()?.desfecho ?: "Sem desfecho avaliado."
        return ResumoCaso(
            titulo = modelo.titulo,
            contexto = modelo.contexto,
            decisao = modelo.decisao,
            desfechoPrincipal = desfechoPrincipal,
            indicadores = indicadores,
            consequencias = avaliadas,
            memoria = memoria,
            riscos = modelo.riscos,
            fontes = modelo.fontes,
            aviso = modelo.aviso,
        )
    }

    /** Aplica uma interação inédita pedida em linguagem natural (M41.1), mantendo versão em rascunho (D7) e validando M41.3. */
    fun aplicarInteracaoNatural(pedido: String): EstudoCaso {
        val limpo = pedido.trim()
        require(limpo.isNotBlank()) { "Descreva a interação desejada em linguagem natural" }
        require(!REGEX_URL_EXTERNA.containsMatchIn(limpo) && !REGEX_ACAO_FORA_DOCUMENTO.containsMatchIn(limpo)) {
            "Pedido contém ação fora do documento ou referência externa"
        }

        val novoModelo = interpretarTransformacaoNatural(modelo, limpo)
        val atualizado = EstudoCaso(
            modelo = novoModelo,
            valores = novoModelo.controles.associate { c ->
                c.controle.id to (valores[c.controle.id]?.coerceIn(c.controle.minimo, c.controle.maximo) ?: c.controle.inicial)
            },
            aprovada = false,
            historicoTransformacoes = historicoTransformacoes + limpo,
        )
        val relatorio = revisarComponenteCaso(atualizado.paraPacoteHibrido().getJSONObject("visual"))
        require(relatorio.aprovado) {
            "Transformação recusada pela revisão de segurança/acessibilidade: ${relatorio.achados.joinToString("; ") { it.mensagem }}"
        }
        return atualizado
    }

    /** Aprova o estudo de caso somente se todas as verificações de acessibilidade, segurança e cálculo passarem (D7, M41.3). */
    fun aprovar(): EstudoCaso {
        val l = leitura()
        require(l.indefinidos.isEmpty()) { "Não é possível aprovar com resultado indefinido: ${l.indefinidos.joinToString()}" }
        val visual = paraPacoteHibrido().getJSONObject("visual")
        val relatorio = revisarComponenteCaso(visual)
        require(relatorio.aprovado) {
            "Aprovação bloqueada: ${relatorio.achados.joinToString("; ") { it.mensagem }}"
        }
        return EstudoCaso(modelo, valores, aprovada = true, historicoTransformacoes = historicoTransformacoes)
    }

    /** Gera o envelope PacoteHibrido 1.0.0 completo, autocontido e offline. */
    fun paraPacoteHibrido(
        atendimentoId: String = modelo.id,
        revisaoOrigem: String = "rev-${historicoTransformacoes.size + 1}",
        modo: String = "estudo-de-caso",
    ): JSONObject {
        val l = leitura()
        val res = resumo()
        val primeiroResultadoId = modelo.resultados.first().resultado.id
        val principal = l.valores[primeiroResultadoId] ?: 0.0

        val dadosIniciais = JSONObject()
            .put("valor", valores["investimento"] ?: valores.values.firstOrNull()?.coerceAtLeast(1.0) ?: 1.0)
            .put("prazo", (valores["prazo_meses"] ?: valores["prazo"] ?: 12.0).toInt().coerceIn(1, 1200))
            .put("taxa", (valores["taxa"] ?: 0.0).coerceIn(0.0, 1000.0))
            .put("reserva", 0.0)
            .put("lance", 0.0)
            .put("explicacao", "${modelo.contexto} Decisão: ${modelo.decisao}")
            .put("risco", modelo.riscos.joinToString(" · "))
            .put("fonte", modelo.fontes.joinToString("; ") { "${it.orgao} (${it.referencia}, ${it.data})" })
            .put("formula", modelo.resultados.joinToString(" | ") { "${it.rotulo}: ${it.resultado.formula}" })
            .put("calculo", res.memoria.joinToString(" | "))
            .put("resultado", principal)
            .put("formatoApresentacao", if (modo == "miniaplicativo") "miniaplicativo" else "estudo-de-caso")

        for ((k, v) in modelo.constantes) dadosIniciais.put(k, v)
        for ((k, v) in l.controles) dadosIniciais.put(k, v)

        val html = gerarHtmlCaso(res)
        val css = gerarCssCaso()
        val js = gerarJsCaso()

        val recursosJson = JSONObject()
        for (r in modelo.recursos) recursosJson.put(r.id, r.conteudoDataUri)

        val controlesJson = JSONArray()
        for (cc in modelo.controles) {
            val c = cc.controle
            val refs = modelo.resultados.filter { it.resultado.formula.contains(c.id) || it.resultado.id == primeiroResultadoId }
                .map { it.resultado.id }.ifEmpty { listOf(primeiroResultadoId) }
            controlesJson.put(
                JSONObject()
                    .put("id", c.id)
                    .put("tipo", c.tipo.name.lowercase(Locale.ROOT))
                    .put("unidade", c.unidade)
                    .put("minimo", c.minimo)
                    .put("maximo", c.maximo)
                    .put("valorInicial", l.controles.getValue(c.id))
                    .put("resultadoIds", JSONArray(refs))
            )
        }

        val resultadosJson = JSONArray()
        for (rc in modelo.resultados) {
            val r = rc.resultado
            resultadosJson.put(
                JSONObject()
                    .put("id", r.id)
                    .put("unidade", r.unidade)
                    .put("valorInicial", l.valores[r.id] ?: 0.0)
                    .put("formula", r.formula)
            )
        }

        val fontesJson = JSONArray()
        for (f in modelo.fontes) {
            fontesJson.put(JSONObject().put("orgao", f.orgao).put("referencia", f.referencia).put("data", f.data))
        }

        val visual = JSONObject()
            .put("html", html)
            .put("css", css)
            .put("js", js)
            .put("recursos", recursosJson)
            .put("dadosIniciais", dadosIniciais)
            .put("controles", controlesJson)
            .put("resultados", resultadosJson)
            .put("fontes", fontesJson)
            .put("limites", JSONObject().put("maximoExecucoes", 200).put("timeoutMs", 2000))

        return JSONObject()
            .put("formato", PacoteHibrido.VERSAO)
            .put(
                "pedido",
                JSONObject()
                    .put("atendimentoId", atendimentoId)
                    .put("revisaoOrigem", revisaoOrigem)
                    .put("idioma", "pt-BR")
                    .put("modo", modo)
            )
            .put(
                "resposta",
                JSONObject()
                    .put("provedor", "estudo-caso-local")
                    .put("conteudo", res.desfechoPrincipal)
            )
            .put("visual", visual)
    }

    /** Converte para `Ficha` pronta para ser salva no Room, congelada na aprovação ou aberta offline em `htmlParaLeitor`. */
    fun paraFicha(
        grupo: String,
        versao: Int = 1,
        id: String = UUID.randomUUID().toString(),
        data: Long = System.currentTimeMillis(),
    ): Ficha = Ficha(
        id = id,
        grupo = grupo,
        produto = modelo.produto,
        cliente = modelo.cliente,
        versao = versao,
        dados = paraPacoteHibrido(atendimentoId = grupo, revisaoOrigem = "v$versao").toString(),
        data = data,
        prompt = modelo.versaoPrompt,
        modelo = modelo.versaoModelo,
        aprovada = aprovada,
    )

    private fun gerarHtmlCaso(res: ResumoCaso): String = buildString {
        append("<main class=\"caso-container\">")
        append("<header class=\"caso-topo\">")
        for (r in modelo.recursos) {
            append("<img class=\"caso-selo\" src=\"resource://${r.id}\" alt=\"${escHtml(r.descricaoAcessivel)}\">")
        }
        append("<h1>${escHtml(modelo.titulo)}</h1>")
        append("<p id=\"caso-contexto\">${escHtml(modelo.contexto)}</p>")
        append("<p id=\"caso-decisao\"><strong>Decisão a explorar:</strong> ${escHtml(modelo.decisao)}</p>")
        append("</header>")

        append("<section aria-labelledby=\"tit-hipoteses\"><h2 id=\"tit-hipoteses\">Hipóteses</h2><ul id=\"caso-hipoteses\">")
        for (h in modelo.hipoteses) {
            append("<li>${escHtml(h.descricao)} <span>(${escHtml(h.referencia)})</span></li>")
        }
        append("</ul></section>")

        append("<section aria-labelledby=\"tit-miniapp\"><h2 id=\"tit-miniapp\">Miniaplicativo interativo</h2>")
        append("<div id=\"miniapp-controles\">")
        for (cc in modelo.controles) {
            val c = cc.controle
            val v = valores.getValue(c.id)
            append("<div class=\"caso-campo\">")
            append("<label for=\"ctrl_${c.id}\">${escHtml(cc.rotulo)} (${escHtml(c.unidade)})</label>")
            when (c.tipo) {
                TipoControle.BOOLEANO -> {
                    val checked = if (v >= 0.5) " checked" else ""
                    append("<input id=\"ctrl_${c.id}\" type=\"checkbox\" data-id=\"${c.id}\" aria-label=\"${escHtml(cc.rotulo)}\"$checked>")
                }
                TipoControle.SELECAO -> {
                    append("<select id=\"ctrl_${c.id}\" data-id=\"${c.id}\" aria-label=\"${escHtml(cc.rotulo)}\">")
                    val minInt = c.minimo.toInt()
                    val maxInt = c.maximo.toInt()
                    for (idx in minInt..maxInt) {
                        val labelOpcao = cc.opcoesSelecao.getOrNull(idx - minInt) ?: "$idx ${c.unidade}"
                        val sel = if (v.toInt() == idx) " selected" else ""
                        append("<option value=\"$idx\"$sel>${escHtml(labelOpcao)}</option>")
                    }
                    append("</select>")
                }
                TipoControle.NUMERO -> {
                    append("<input id=\"ctrl_${c.id}\" type=\"number\" min=\"${c.minimo}\" max=\"${c.maximo}\" step=\"${cc.passo}\" value=\"$v\" data-id=\"${c.id}\" aria-label=\"${escHtml(cc.rotulo)}\">")
                }
            }
            append("<small>${escHtml(cc.dica)}</small>")
            append("</div>")
        }
        append("<button type=\"button\" id=\"caso-restaurar\" aria-label=\"Restaurar valores iniciais\">Restaurar valores</button>")
        append("</div></section>")

        append("<section id=\"caso-consequencias\" aria-labelledby=\"tit-consequencias\" aria-live=\"polite\"><h2 id=\"tit-consequencias\">Consequências</h2><div id=\"lista-consequencias\">")
        for (con in res.consequencias) {
            append("<article class=\"consequencia\"><h3>${escHtml(con.titulo)}</h3><p>${escHtml(con.desfecho)}</p><p>${escHtml(con.impacto)}</p></article>")
        }
        append("</div></section>")

        append("<section id=\"caso-resumo\" aria-labelledby=\"tit-resumo\" aria-live=\"polite\"><h2 id=\"tit-resumo\">Resumo sincronizado</h2>")
        append("<p id=\"resumo-desfecho\">${escHtml(res.desfechoPrincipal)}</p>")
        append("<ul id=\"resumo-indicadores\">")
        for (ind in res.indicadores) append("<li>${escHtml(ind)}</li>")
        append("</ul></section>")
        append("</main>")
    }

    private fun gerarCssCaso(): String =
        ".caso-container{max-width:44rem;margin:0 auto;display:grid;gap:1rem}" +
            ".caso-selo{width:2.5rem;height:2.5rem}" +
            ".caso-campo{display:grid;gap:0.35rem;margin-bottom:0.75rem}" +
            ".caso-campo input,.caso-campo select,#caso-restaurar{width:100%;min-height:48px;font-size:1rem;padding:0.5rem;box-sizing:border-box}" +
            ".consequencia{border-left:4px solid #1954a6;padding:0.5rem 0.75rem;margin-bottom:0.5rem}"

    private fun gerarJsCaso(): String {
        val regrasJson = JSONArray()
        for (r in modelo.consequencias) {
            regrasJson.put(
                JSONObject()
                    .put("id", r.id)
                    .put("titulo", r.titulo)
                    .put("resultadoId", r.resultadoId)
                    .put("formula", r.formulaCondicao)
                    .put("verdadeiro", r.desfechoSeVerdadeiro)
                    .put("falso", r.desfechoSeFalso)
                    .put("impactoPos", r.impactoPositivo)
                    .put("impactoNeg", r.impactoNegativo)
            )
        }
        val resultadosJson = JSONArray()
        for (rc in modelo.resultados) {
            resultadosJson.put(
                JSONObject()
                    .put("id", rc.resultado.id)
                    .put("rotulo", rc.rotulo)
                    .put("unidade", rc.resultado.unidade)
                    .put("formula", rc.resultado.formula)
                    .put("fonte", rc.resultado.fonte)
                    .put("formato", rc.formatoNumero)
            )
        }
        val iniciaisJson = JSONObject()
        val controlesDefJson = JSONArray()
        for (cc in modelo.controles) {
            val c = cc.controle
            iniciaisJson.put(c.id, c.inicial)
            controlesDefJson.put(
                JSONObject()
                    .put("id", c.id)
                    .put("tipo", c.tipo.name.lowercase(Locale.ROOT))
                    .put("unidade", c.unidade)
                    .put("minimo", c.minimo)
                    .put("maximo", c.maximo)
                    .put("inicial", c.inicial)
            )
        }
        val constantesJson = JSONObject()
        for ((k, v) in modelo.constantes) constantesJson.put(k, v)

        // Sem fetch/location/eval/Function: avaliador aritmético puro embutido para o catálogo fechado.
        return """
(function(){
var iniciais=$iniciaisJson;
var constantes=$constantesJson;
var controlesDef=$controlesDefJson;
var resultadosDef=$resultadosJson;
var regrasDef=$regrasJson;
function pmt(v,tp,p){if(p<1||p!==Math.floor(p))return NaN;var i=tp/100;return i===0?v/p:v*i/(1-Math.pow(1+i,-p));}
function avaliarExpr(expr,env){
var s=String(expr),pos=0;
function olhar(){while(pos<s.length&&/\s/.test(s[pos]))pos++;return s[pos]||null;}
function parseExpr(){var a=parseTermo();while(olhar()==='+'||olhar()==='-'){var op=s[pos++];var b=parseTermo();a=op==='+'?a+b:a-b;}return a;}
function parseTermo(){var a=parseUnario();while(olhar()==='*'||olhar()==='/'){var op=s[pos++];var b=parseUnario();a=op==='*'?a*b:a/b;}return a;}
function parseUnario(){if(olhar()==='-'){pos++;return -parseUnario();}return parsePot();}
function parsePot(){var a=parsePrim();if(olhar()==='^'){pos++;return Math.pow(a,parseUnario());}return a;}
function parsePrim(){
var c=olhar();if(!c)return NaN;
if(c==='('){pos++;var x=parseExpr();if(olhar()===')')pos++;return x;}
if((c>='0'&&c<='9')||c==='.'){var ini=pos;while(pos<s.length&&((s[pos]>='0'&&s[pos]<='9')||s[pos]==='.'))pos++;return parseFloat(s.slice(ini,pos));}
var ini=pos;while(pos<s.length&&/[A-Za-z0-9_]/.test(s[pos]))pos++;var nome=s.slice(ini,pos);
if(olhar()==='('){pos++;var args=[];if(olhar()!==')'){args.push(parseExpr());while(olhar()===','){pos++;args.push(parseExpr());}}if(olhar()===')')pos++;
if(nome==='min')return Math.min.apply(null,args);if(nome==='max')return Math.max.apply(null,args);
if(nome==='abs')return Math.abs(args[0]);if(nome==='sqrt')return Math.sqrt(args[0]);
if(nome==='pow')return Math.pow(args[0],args[1]);if(nome==='pmt')return pmt(args[0],args[1],args[2]);return NaN;}
return Object.prototype.hasOwnProperty.call(env,nome)?Number(env[nome]):NaN;
}
return parseExpr();
}
function fmt(v,tipo,un){
if(!isFinite(v))return 'indefinido';
if(tipo==='moeda')return v.toLocaleString('pt-BR',{style:'currency',currency:'BRL'});
if(tipo==='percentual')return v.toFixed(2)+'%';
if(tipo==='meses')return v.toFixed(1)+' meses';
return v.toFixed(2)+' '+un;
}
function sincronizar(){
var env={};for(var k in constantes)env[k]=constantes[k];for(var k2 in iniciais)env[k2]=Number(d[k2]!=null?d[k2]:iniciais[k2]);
var mem=[],inds=[];
for(var pass=0;pass<resultadosDef.length;pass++){
for(var i=0;i<resultadosDef.length;i++){var r=resultadosDef[i];env[r.id]=avaliarExpr(r.formula,env);}
}
for(var i=0;i<resultadosDef.length;i++){
var r=resultadosDef[i],val=env[r.id],txt=fmt(val,r.formato,r.unidade);
inds.push(r.rotulo+': '+txt);
mem.push(r.rotulo+' — '+r.formula+' = '+(isFinite(val)?val.toFixed(2):'indefinido')+' '+r.unidade+'. Fonte: '+r.fonte);
}
if(resultadosDef.length>0){
var p0=resultadosDef[0],v0=env[p0.id];
el('rotulo').textContent=p0.rotulo;
el('resultado').textContent=fmt(v0,p0.formato,p0.unidade);
d.resultado=isFinite(v0)?Math.round(v0*100)/100:null;
}
var listaCon=el('lista-consequencias');if(listaCon&&listaCon.appendChild){listaCon.textContent='';}
var primeiroDesfecho='';
for(var j=0;j<regrasDef.length;j++){
var rg=regrasDef[j],av=avaliarExpr(rg.formula,env),ok=isFinite(av)&&isFinite(env[rg.resultadoId]);
var desf=!ok?(rg.titulo+': cálculo indefinido.'):(av>0?rg.verdadeiro:rg.falso);
var imp=!ok?'Ajuste os parâmetros.':(av>0?rg.impactoPos:rg.impactoNeg);
if(j===0)primeiroDesfecho=desf;
if(listaCon&&listaCon.appendChild){
var art=document.createElement('article');art.className='consequencia';
var h3=document.createElement('h3');h3.textContent=rg.titulo;
var p1=document.createElement('p');p1.textContent=desf;
var p2=document.createElement('p');p2.textContent=imp;
art.appendChild(h3);art.appendChild(p1);art.appendChild(p2);listaCon.appendChild(art);
}
}
el('resumo-desfecho').textContent=primeiroDesfecho;
var ulInd=el('resumo-indicadores');if(ulInd&&ulInd.appendChild){ulInd.textContent='';for(var m=0;m<inds.length;m++){var li=document.createElement('li');li.textContent=inds[m];ulInd.appendChild(li);}}
el('extra').textContent=primeiroDesfecho;
el('memoria').textContent=mem.join(' | ');
d.calculo=mem.join(' | ');
}
var botoes=document.querySelectorAll('[data-id]');
for(var i=0;i<botoes.length;i++){
(function(campo){
campo.addEventListener(campo.type==='checkbox'||campo.tagName==='SELECT'?'change':'input',function(){
var id=campo.getAttribute('data-id');
d[id]=campo.type==='checkbox'?(campo.checked?1:0):Number(campo.value);
function aplicarControlesDeD(){
for(var k in iniciais){
var v=(d[k]!=null&&isFinite(Number(d[k])))?Number(d[k]):iniciais[k];
d[k]=v;
var c=document.getElementById('ctrl_'+k);
if(c){if(c.type==='checkbox')c.checked=v>=0.5;else c.value=String(v);}
}
}
aplicarControlesDeD();
sincronizar();
});
})(botoes[i]);
}
var btnRest=document.getElementById('caso-restaurar');
if(btnRest){btnRest.addEventListener('click',function(){
for(var k in iniciais){d[k]=iniciais[k];var c=document.getElementById('ctrl_'+k);if(c){if(c.type==='checkbox')c.checked=iniciais[k]>=0.5;else c.value=String(iniciais[k]);}}
function aplicarControlesDeD(){
for(var k in iniciais){
var v=(d[k]!=null&&isFinite(Number(d[k])))?Number(d[k]):iniciais[k];
d[k]=v;
var c=document.getElementById('ctrl_'+k);
if(c){if(c.type==='checkbox')c.checked=v>=0.5;else c.value=String(v);}
}
}
aplicarControlesDeD();
sincronizar();
});}
function aplicarControlesDeD(){
for(var k in iniciais){
var v=(d[k]!=null&&isFinite(Number(d[k])))?Number(d[k]):iniciais[k];
d[k]=v;
var c=document.getElementById('ctrl_'+k);
if(c){if(c.type==='checkbox')c.checked=v>=0.5;else c.value=String(v);}
}
}
aplicarControlesDeD();
sincronizar();
})();
""".trim()
    }
}

private fun escHtml(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun formatarValorCaso(valor: Double?, formato: String, unidade: String): String {
    if (valor == null || !valor.isFinite()) return "indefinido"
    val ptBr = Locale.forLanguageTag("pt-BR")
    return when (formato) {
        "moeda" -> java.text.NumberFormat.getCurrencyInstance(ptBr).format(valor)
        "percentual" -> String.format(ptBr, "%.2f%%", valor)
        "meses" -> String.format(ptBr, "%.1f meses", valor)
        else -> String.format(ptBr, "%.2f %s", valor, unidade)
    }
}

/** Interpreta um pedido em linguagem natural para acrescentar controle inédito ou ajustar o estudo de caso (M41.1). */
private fun interpretarTransformacaoNatural(modelo: ModeloEstudoCaso, pedido: String): ModeloEstudoCaso {
    val normalizado = pedido.lowercase(Locale.ROOT)
    val existenteIds = (modelo.controles.map { it.controle.id } + modelo.constantes.keys + modelo.resultados.map { it.resultado.id }).toSet()

    // Caso 1: opção booleana / toggle (ex.: "incluir opção booleana garantia_estendida")
    // "opção booleana X" vem antes de "opção X" para o identificador não ser a palavra "booleana".
    val matchBool = Regex(
        """(?:op[cç][aã]o\s+(?:booleana|booleano)|booleano|booleana|toggle|op[cç][aã]o)\s+(?:de\s+)?([A-Za-z][A-Za-z0-9_]{1,40})""",
        RegexOption.IGNORE_CASE,
    ).find(pedido)
    if (matchBool != null) {
        val idNovo = matchBool.groupValues[1]
        require(idNovo !in existenteIds) { "O identificador '$idNovo' já existe no estudo de caso" }
        val novoControle = ControleCaso(
            controle = Controle(idNovo, TipoControle.BOOLEANO, "opção", 0.0, 1.0, 0.0),
            rotulo = idNovo.replace('_', ' ').replaceFirstChar { it.uppercase() },
            dica = "Ativar ou desativar conforme pedido: $pedido",
            passo = 1.0,
        )
        return modelo.copy(
            controles = modelo.controles + novoControle,
            hipoteses = modelo.hipoteses + HipoteseCaso("hip_$idNovo", "Avaliar efeito de $idNovo ($pedido)", idNovo, "Interação em linguagem natural"),
        )
    }

    // Caso 2: controle numérico com limites (ex.: "permitir alterar reserva de 0 a 20 % inicial 5")
    val matchNum = Regex(
        """([A-Za-z][A-Za-z0-9_]{1,40})\s+de\s+(-?\d+(?:[.,]\d+)?)\s+a\s+(-?\d+(?:[.,]\d+)?)(?:\s+([^\d\s]+))?(?:\s+inicial\s+(-?\d+(?:[.,]\d+)?))?""",
        RegexOption.IGNORE_CASE,
    ).find(pedido)
    if (matchNum != null) {
        val idNovo = matchNum.groupValues[1]
        require(idNovo !in existenteIds) { "O identificador '$idNovo' já existe no estudo de caso" }
        val min = matchNum.groupValues[2].replace(',', '.').toDouble()
        val max = matchNum.groupValues[3].replace(',', '.').toDouble()
        val unidade = matchNum.groupValues[4].ifBlank { "un" }.take(32)
        val inicial = matchNum.groupValues[5].takeIf { it.isNotBlank() }?.replace(',', '.')?.toDouble() ?: min
        val novoControle = ControleCaso(
            controle = Controle(idNovo, TipoControle.NUMERO, unidade, min, max, inicial),
            rotulo = idNovo.replace('_', ' ').replaceFirstChar { it.uppercase() },
            dica = "Controle inédito criado por pedido: $pedido",
            passo = if (max - min <= 20) 0.5 else 1.0,
        )
        return modelo.copy(
            controles = modelo.controles + novoControle,
            hipoteses = modelo.hipoteses + HipoteseCaso("hip_$idNovo", "Explorar variação de $idNovo ($min a $max $unidade)", idNovo, "Interação em linguagem natural"),
        )
    }

    // Caso 3: seleção discreta (ex.: "seleção de cenario_taxa entre 1, 2, 3")
    val matchSel = Regex("""sele[cç][aã]o\s+(?:de\s+)?([A-Za-z][A-Za-z0-9_]{1,40})\s+entre\s+([0-9,\s]+)""", RegexOption.IGNORE_CASE).find(pedido)
    if (matchSel != null) {
        val idNovo = matchSel.groupValues[1]
        require(idNovo !in existenteIds) { "O identificador '$idNovo' já existe no estudo de caso" }
        val opcoes = matchSel.groupValues[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        require(opcoes.size in 2..12) { "Seleção exige de 2 a 12 opções" }
        val novoControle = ControleCaso(
            controle = Controle(idNovo, TipoControle.SELECAO, "opção", 0.0, (opcoes.size - 1).toDouble(), 0.0),
            rotulo = idNovo.replace('_', ' ').replaceFirstChar { it.uppercase() },
            dica = "Escolha entre: ${opcoes.joinToString(", ")}",
            passo = 1.0,
            opcoesSelecao = opcoes,
        )
        return modelo.copy(
            controles = modelo.controles + novoControle,
            hipoteses = modelo.hipoteses + HipoteseCaso("hip_$idNovo", "Comparar opções de $idNovo (${opcoes.joinToString("/")})", idNovo, "Interação em linguagem natural"),
        )
    }

    // Caso 4: destaque de risco ou adaptação textual da decisão mantendo controles válidos
    if ("risco" in normalizado || "resumo" in normalizado || "decis" in normalizado) {
        return modelo.copy(
            decisao = "${modelo.decisao} · Ênfase solicitada: $pedido",
            riscos = (modelo.riscos + "Ponto destacado na conversa: $pedido").distinct(),
        )
    }

    throw IllegalArgumentException(
        "Não foi possível interpretar a interação '$pedido'. Informe nome, limites (ex.: 'margem de 10 a 50 % inicial 25'), opção booleana ou seleção."
    )
}

/**
 * Revisa segurança (limitar ações ao documento) e acessibilidade do componente visual (M41.3).
 * Executado em cada geração ou transformação do estudo de caso.
 */
fun revisarComponenteCaso(visual: JSONObject): RelatorioRevisaoCaso {
    val achados = mutableListOf<AchadoRevisaoCaso>()
    val html = visual.optString("html")
    val css = visual.optString("css")
    val js = visual.optString("js")
    val recursos = visual.optJSONObject("recursos") ?: JSONObject()

    // 1. Segurança: limitar ações ao documento
    if (temUrlExterna(html) || temUrlExterna(css)) {
        achados += AchadoRevisaoCaso("seguranca", "critica", "HTML ou CSS referencia recurso externo")
    }
    if (REGEX_ACAO_FORA_DOCUMENTO.containsMatchIn(html) || REGEX_ACAO_FORA_DOCUMENTO.containsMatchIn(js)) {
        achados += AchadoRevisaoCaso("seguranca", "critica", "Componente tenta navegar, enviar dados ou executar código fora do documento")
    }
    if (REGEX_REDECLARACAO_LEITOR.containsMatchIn(js)) {
        achados += AchadoRevisaoCaso("seguranca", "critica", "JS redeclara identificador reservado do leitor (d ou el)")
    }
    val refsLocais = Regex("resource://([A-Za-z][A-Za-z0-9._-]{0,63})")
    for (texto in listOf(html, css)) {
        for (m in refsLocais.findAll(texto)) {
            val id = m.groupValues[1]
            val valRec = recursos.optString(id)
            if (valRec.isBlank() || !valRec.startsWith("data:", ignoreCase = true) || temUrlExterna(valRec)) {
                achados += AchadoRevisaoCaso("seguranca", "critica", "Recurso local '$id' ausente ou inválido")
            }
        }
    }

    // 2. Acessibilidade
    val imgs = Regex("""(?i)<img\b[^>]*>""").findAll(html)
    for (img in imgs) {
        val tag = img.value
        val temAlt = Regex("""(?i)\balt\s*=\s*["'][^"']+["']""").containsMatchIn(tag) ||
            Regex("""(?i)\baria-label\s*=\s*["'][^"']+["']""").containsMatchIn(tag)
        if (!temAlt) achados += AchadoRevisaoCaso("acessibilidade", "alta", "Imagem sem texto alternativo (alt ou aria-label)")
    }
    val campos = Regex("""(?i)<(?:input|select)\b[^>]*>""").findAll(html)
    for (campo in campos) {
        val tag = campo.value
        val temRotulo = Regex("""(?i)\baria-label\s*=\s*["'][^"']+["']""").containsMatchIn(tag)
        if (!temRotulo) achados += AchadoRevisaoCaso("acessibilidade", "alta", "Controle interativo sem aria-label")
    }
    if (!html.contains("aria-live", ignoreCase = true)) {
        achados += AchadoRevisaoCaso("acessibilidade", "media", "Região de consequências/resumo sem aria-live para leitores de tela")
    }
    if (REGEX_FONTE_PX.containsMatchIn(css)) {
        achados += AchadoRevisaoCaso("acessibilidade", "media", "CSS usa tamanho de fonte fixo em px em vez de unidade relativa")
    }

    return RelatorioRevisaoCaso(aprovado = achados.isEmpty(), achados = achados)
}

/** Caso sintético fictício para provas offline da M41 (Oficina Horizonte Ltda — compra de equipamento vs. terceirização). */
object CasoSinteticoEstudo {
    private const val SELO_SVG_DATA_URI =
        "data:image/svg+xml;utf8,%3Csvg%20xmlns%3D%27http%3A//www.w3.org/2000/svg%27%20viewBox%3D%270%200%2024%2024%27%3E%3Ccircle%20cx%3D%2712%27%20cy%3D%2712%27%20r%3D%2710%27%20fill%3D%27%231954a6%27/%3E%3C/svg%3E"

    fun criar(): EstudoCaso {
        val fonte = FonteDado("BCB / IBGE (dados fictícios de referência)", "SGS 432 Selic hipotética 12,00% a.a.", "2026-12-14")
        val modelo = ModeloEstudoCaso(
            id = "caso_oficina_horizonte",
            titulo = "Oficina Horizonte Ltda — Compra de router CNC ou terceirização",
            contexto = "A Oficina Horizonte Ltda (empresa fictícia) terceiriza cortes especiais e avalia adquirir um equipamento próprio.",
            decisao = "Avaliar se a produção mensal e a margem por peça pagam o investimento dentro do prazo planejado.",
            cliente = "Oficina Horizonte Ltda",
            produto = "Equipamento CNC",
            hipoteses = listOf(
                HipoteseCaso("hip_prod", "Volume mensal estável de peças produzidas internamente", "producao", "Histórico fictício da oficina"),
                HipoteseCaso("hip_margem", "Ganho líquido por peça em relação ao preço terceirizado", "margem", "Cotação fictícia de fornecedores"),
                HipoteseCaso("hip_prazo", "Horizonte máximo aceito para recuperação do capital", "prazo_meses", "Política interna fictícia"),
            ),
            controles = listOf(
                ControleCaso(Controle("investimento", TipoControle.NUMERO, "R$", 50000.0, 500000.0, 180000.0), "Investimento no equipamento", "Valor fictício de aquisição", passo = 5000.0),
                ControleCaso(Controle("producao", TipoControle.NUMERO, "peças/mês", 0.0, 600.0, 120.0), "Produção mensal", "Quantidade estimada de peças", passo = 10.0),
                ControleCaso(Controle("margem", TipoControle.NUMERO, "R$/peça", 10.0, 500.0, 150.0), "Economia por peça", "Diferença entre terceirizar e produzir", passo = 5.0),
                ControleCaso(Controle("custo_fixo", TipoControle.NUMERO, "R$/mês", 0.0, 25000.0, 6000.0), "Custo fixo adicional", "Energia, manutenção e operador", passo = 500.0),
                ControleCaso(Controle("prazo_meses", TipoControle.NUMERO, "meses", 6.0, 60.0, 24.0), "Prazo limite de retorno", "Meses desejados para payback", passo = 1.0),
            ),
            constantes = emptyMap(),
            resultados = listOf(
                ResultadoCaso(Resultado("ganho_liquido", "R$/mês", "producao * margem - custo_fixo", "BCB / IBGE (dados fictícios de referência) · 2026-12-14"), "Ganho líquido mensal", "moeda"),
                ResultadoCaso(Resultado("payback", "meses", "investimento / ganho_liquido", "BCB / IBGE (dados fictícios de referência) · 2026-12-14"), "Prazo de retorno (payback)", "meses"),
                ResultadoCaso(Resultado("sobra_prazo", "R$", "ganho_liquido * prazo_meses - investimento", "BCB / IBGE (dados fictícios de referência) · 2026-12-14"), "Resultado acumulado no prazo", "moeda"),
            ),
            consequencias = listOf(
                RegraConsequencia(
                    id = "cons_retorno",
                    titulo = "Viabilidade no prazo escolhido",
                    resultadoId = "sobra_prazo",
                    formulaCondicao = "sobra_prazo",
                    desfechoSeVerdadeiro = "O equipamento se paga dentro do prazo limite e gera excedente positivo.",
                    desfechoSeFalso = "O investimento não se paga no prazo limite; terceirizar ou reduzir o desembolso é mais seguro.",
                    impactoPositivo = "Fluxo mensal positivo cobre a compra antes do limite.",
                    impactoNegativo = "Capital fica imobilizado além do horizonte desejado.",
                ),
                RegraConsequencia(
                    id = "cons_operacao",
                    titulo = "Sustentação operacional mensal",
                    resultadoId = "ganho_liquido",
                    formulaCondicao = "ganho_liquido",
                    desfechoSeVerdadeiro = "A produção cobre o custo fixo adicional todos os meses.",
                    desfechoSeFalso = "A receita incremental não cobre o custo fixo adicional; há prejuízo mensal.",
                    impactoPositivo = "Margem operacional positiva.",
                    impactoNegativo = "Operação aumenta a saída mensal de caixa.",
                ),
            ),
            riscos = listOf(
                "Queda na demanda reduz a produção mensal e alonga o retorno.",
                "Manutenção corretiva pode elevar o custo fixo acima do estimado.",
            ),
            fontes = listOf(fonte),
            recursos = listOf(
                RecursoLocalCaso(
                    id = "selo_caso",
                    mime = "image/svg+xml",
                    conteudoDataUri = SELO_SVG_DATA_URI,
                    descricaoAcessivel = "Selo ilustrativo do estudo de caso",
                )
            ),
        )
        return EstudoCaso.criar(modelo)
    }
}
