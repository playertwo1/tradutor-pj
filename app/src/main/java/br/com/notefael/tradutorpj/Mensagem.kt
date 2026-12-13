package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject

/*
 * M49 · Mensagem e histórico de preparação (H11, D9). Kotlin puro.
 * Modelos locais, sem IA. Não há destinatário, envio automático nem confirmação de recebimento.
 */

enum class TomMensagem(val rotulo: String, val abertura: String, val fecho: String) {
    PROFISSIONAL("Profissional", "Olá. Preparei a simulação de {produto} para {cliente}.", "Fico à disposição para dúvidas."),
    CONSULTIVO("Consultivo", "Olá! Montei a simulação de {produto} para apoiar a decisão da {cliente}.", "Podemos revisar juntos qual cenário faz mais sentido?"),
    OBJETIVO("Objetivo", "Simulação de {produto} · {cliente}.", "Dúvidas, me chame."),
    INFORMAL("Informal", "Oi! Segue a simulação de {produto} que fiz para a {cliente}.", "Qualquer coisa, é só falar."),
    PERSONALIZADO("Personalizado", "", ""),
}

private fun exigirTextoSemRestrito(texto: String) =
    require(!proibidoNaSaida(texto)) { "A mensagem teria dado bloqueado (CPF, CNPJ ou conta)." }

/** M49.1 · Texto exibido antes de copiar. Citando valores, o aviso fixo vai junto. */
fun mensagemDeEnvio(
    material: MaterialPreparado,
    tom: TomMensagem,
    personalizado: String = "",
    citarValores: Boolean = true,
): String {
    val abertura = if (tom == TomMensagem.PERSONALIZADO) {
        require(personalizado.isNotBlank()) { "Escreva o texto personalizado." }
        personalizado.trim().also(::exigirTextoSemRestrito)
    } else {
        tom.abertura.replace("{produto}", material.produto).replace("{cliente}", material.cliente)
    }
    val valores = if (!citarValores) emptyList() else material.cenarios.map { c ->
        c.nome + ": " + c.previa.joinToString("; ") { "${it.rotulo} ${it.texto}" }
    }
    val linhas = listOf(abertura) + valores + listOfNotNull(
        "Arquivo: ${material.arquivo}",
        tom.fecho.ifBlank { null },
    )
    linhas.forEach(::exigirTextoSemRestrito)
    // Um personalizado que já traga números também leva o aviso.
    val temValor = citarValores || abertura.any { it.isDigit() }
    return (linhas + listOfNotNull(aviso.takeIf { temValor })).joinToString("\n")
}

/** M49.2 · Texto preso ao arquivo que o gerou. */
data class TextoVinculado(
    val texto: String,
    val arquivo: String,
    val sha256: String,
    val fichaId: String,
    val versao: Int,
    val cenarios: List<String>,
)

fun vincular(texto: String, material: MaterialPreparado): TextoVinculado {
    require(texto.isNotBlank()) { "Mensagem vazia." }
    // Edição manual do autor: linha a linha, mais o par de linhas vizinhas para número quebrado.
    val linhas = texto.lines()
    linhas.forEach(::exigirTextoSemRestrito)
    linhas.zipWithNext().forEach { (a, b) ->
        if (a.lastOrNull()?.isDigit() == true && b.firstOrNull()?.isDigit() == true) exigirTextoSemRestrito("$a\n$b")
    }
    return TextoVinculado(texto, material.arquivo, material.sha256, material.fichaId, material.versao, material.cenarios.map { it.id })
}

/** O que a tela entrega à folha Android: sem destinatário. */
data class PedidoDeEnvio(val texto: String, val arquivo: String, val mime: String)

/** Só com toque explícito, sobre o texto que foi exibido e o mesmo arquivo. */
fun pedirEnvio(vinculo: TextoVinculado, material: MaterialPreparado, textoExibido: String, gestoExplicito: Boolean): PedidoDeEnvio {
    require(gestoExplicito) { "Compartilhe somente por um toque do autor." }
    require(textoExibido == vinculo.texto) { "Revise o texto novo antes de compartilhar." }
    require(
        vinculo.sha256 == material.sha256 && vinculo.fichaId == material.fichaId && vinculo.versao == material.versao &&
            vinculo.cenarios == material.cenarios.map { it.id },
    ) { "A mensagem é de outro arquivo." }
    return PedidoDeEnvio(vinculo.texto, vinculo.arquivo, tipoMime(false))
}

/** A folha Android não informa entrega; só o autor pode registrar que entregou. */
enum class EstadoPreparacao { PREPARADO, FOLHA_ABERTA, CANCELADO, ENTREGA_DECLARADA }

data class PremissaCenario(
    val id: String,
    val nome: String,
    val valores: Map<String, Double>,
    val formula: String,
    val calculo: String,
    val aprovado: Boolean,
)

data class RegistroPreparacao(
    val id: String,
    val data: Long,
    val fichaId: String,
    val versao: Int,
    val formato: FormatoCentral,
    val cenarios: List<PremissaCenario>,
    val parametros: List<String>,
    val versaoMaterial: VersaoMaterial,
    val alcance: AlcanceHtml,
    val opcoes: Map<String, String> = emptyMap(),
    val estado: EstadoPreparacao = EstadoPreparacao.PREPARADO,
)

private val CHAVES_PREMISSA = listOf("valor", "prazo", "taxa", "reserva", "lance")

/** M49.3 */
fun registrarPreparacao(
    id: String,
    agora: Long,
    material: MaterialPreparado,
    formato: FormatoCentral,
    opcoes: Map<String, String> = emptyMap(),
): RegistroPreparacao {
    require(formato.disponivel) { "Formato ${formato.rotulo} ainda não disponível." }
    opcoes.values.forEach(::exigirTextoSemRestrito)
    val premissas = material.cenarios.map { c ->
        val d = JSONObject(c.dados)
        PremissaCenario(
            c.id, c.nome, CHAVES_PREMISSA.filter { d.has(it) }.associateWith { d.getDouble(it) },
            d.optString("formula"), d.optString("calculo"), c.aprovado,
        )
    }
    return RegistroPreparacao(
        id, agora, material.fichaId, material.versao, formato, premissas, material.parametros,
        material.versaoMaterial, material.alcance, opcoes,
    )
}

/** Cancelado é definitivo e nunca vira entrega. */
fun mudarEstado(registro: RegistroPreparacao, novo: EstadoPreparacao): RegistroPreparacao {
    val permitido = when (registro.estado) {
        EstadoPreparacao.PREPARADO -> novo == EstadoPreparacao.FOLHA_ABERTA || novo == EstadoPreparacao.CANCELADO
        EstadoPreparacao.FOLHA_ABERTA -> novo == EstadoPreparacao.CANCELADO || novo == EstadoPreparacao.ENTREGA_DECLARADA
        EstadoPreparacao.CANCELADO, EstadoPreparacao.ENTREGA_DECLARADA -> false
    }
    require(permitido) { "Mudança de estado inválida: ${registro.estado} para $novo." }
    return registro.copy(estado = novo)
}

fun preparacoesParaJson(registros: List<RegistroPreparacao>): String = JSONArray().apply {
    registros.forEach { r ->
        put(
            JSONObject().put("id", r.id).put("data", r.data).put("fichaId", r.fichaId).put("versao", r.versao)
                .put("formato", r.formato.name).put("versaoMaterial", r.versaoMaterial.name).put("alcance", r.alcance.name)
                .put("parametros", JSONArray(r.parametros)).put("opcoes", JSONObject(r.opcoes)).put("estado", r.estado.name)
                .put("cenarios", JSONArray().apply {
                    r.cenarios.forEach {
                        put(
                            JSONObject().put("id", it.id).put("nome", it.nome).put("valores", JSONObject(it.valores))
                                .put("formula", it.formula).put("calculo", it.calculo).put("aprovado", it.aprovado),
                        )
                    }
                }),
        )
    }
}.toString()

private fun <T> JSONArray.mapear(f: (Int) -> T): List<T> = (0 until length()).map(f)

fun preparacoesDeJson(json: String): List<RegistroPreparacao> {
    val lista = JSONArray(json)
    return lista.mapear { i ->
        val o = lista.getJSONObject(i)
        val cenarios = o.getJSONArray("cenarios")
        val parametros = o.getJSONArray("parametros")
        val opcoes = o.getJSONObject("opcoes")
        RegistroPreparacao(
            o.getString("id"), o.getLong("data"), o.getString("fichaId"), o.getInt("versao"),
            FormatoCentral.valueOf(o.getString("formato")),
            cenarios.mapear { j ->
                val c = cenarios.getJSONObject(j)
                val v = c.getJSONObject("valores")
                PremissaCenario(
                    c.getString("id"), c.getString("nome"), v.keys().asSequence().associateWith { v.getDouble(it) },
                    c.getString("formula"), c.getString("calculo"), c.getBoolean("aprovado"),
                )
            },
            parametros.mapear { parametros.getString(it) },
            VersaoMaterial.valueOf(o.getString("versaoMaterial")), AlcanceHtml.valueOf(o.getString("alcance")),
            opcoes.keys().asSequence().associateWith { opcoes.getString(it) },
            EstadoPreparacao.valueOf(o.getString("estado")),
        )
    }
}

/** Refaz o material com as premissas gravadas, sobre o mesmo aprovado. */
fun reproduzirPreparacao(registro: RegistroPreparacao, aprovada: Ficha): MaterialPreparado {
    require(aprovada.id == registro.fichaId && aprovada.versao == registro.versao) { "O registro é de outro aprovado." }
    val escolhidos = registro.cenarios.map {
        cenarioDePremissas(aprovada, it.id, it.nome, it.valores, it.formula, it.calculo, it.aprovado)
    }
    return prepararHtml(aprovada, escolhidos, registro.versaoMaterial, registro.alcance, registro.parametros.toSet())
}

/** Premissas gravadas contra o aprovado atual de mesmo id de cenário. */
fun compararComAtual(registro: RegistroPreparacao, atual: Ficha): List<String> {
    val cenarios = cenariosDePreparacao(atual).associateBy { it.id }
    val saida = mutableListOf<String>()
    if (atual.versao != registro.versao) saida += "Versão: v${registro.versao} → v${atual.versao}"
    for (p in registro.cenarios) {
        // Explorado não existe no atual: compara com o original.
        val hoje = JSONObject((cenarios[p.id] ?: cenarios.getValue("original")).dados)
        p.valores.forEach { (k, v) ->
            val novo = hoje.optDouble(k, 0.0)
            if (novo != v) saida += "${p.nome} · $k: $v → $novo"
        }
    }
    return saida
}

/** M49.4 · Índices novos geram outro rascunho; o aprovado fica como está. */
fun regerarComIndices(aprovada: Ficha, indices: String, agora: Long, novoId: String): Ficha {
    aprovada.verificar()
    require(novoId != aprovada.id) { "O rascunho precisa de identificador próprio." }
    require(indices.isNotBlank()) { "Sem índices novos." }
    exigirTextoSemRestrito(indices)
    val dados = JSONObject(aprovada.dados).put("indices", indices)
    // O pacote híbrido é lido de visual.dadosIniciais.
    dados.optJSONObject("visual")?.optJSONObject("dadosIniciais")?.put("indices", indices)
    return aprovada.copy(id = novoId, versao = aprovada.versao + 1, dados = dados.toString(), data = agora, aprovada = false)
}
