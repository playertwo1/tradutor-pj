package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject

/*
 * M49 · Mensagem e histórico de preparação (H11). Kotlin puro.
 * Modelos locais, sem IA. Não há destinatário, envio automático nem confirmação de recebimento.
 */

enum class TomMensagem(val rotulo: String, val abertura: String, val fecho: String) {
    PROFISSIONAL("Profissional", "Olá. Fiz a simulação de {produto} para {cliente}.", "Veja se o prazo e os valores cabem no caixa."),
    CONSULTIVO("Consultivo", "Olá! Fiz a simulação de {produto} para a {cliente} comparar antes de decidir.", "Como esses valores ficam no caixa de vocês?"),
    OBJETIVO("Objetivo", "Simulação de {produto} · {cliente}.", ""),
    INFORMAL("Informal", "Oi! Fiz a simulação de {produto} para a {cliente}.", "Dá uma olhada e me conta o que achou."),
    PERSONALIZADO("Personalizado", "", "")
}

/** M49.1 · Texto exibido antes de copiar. Citando valores, o aviso fixo vai junto. */
fun mensagemDeEnvio(
    material: MaterialPreparado,
    tom: TomMensagem,
    personalizado: String = "",
    citarValores: Boolean = true
): String {
    val abertura = if (tom == TomMensagem.PERSONALIZADO) {
        require(personalizado.isNotBlank()) { "Escreva o texto personalizado." }
        personalizado.trim()
    } else {
        tom.abertura.replace("{produto}", material.produto).replace("{cliente}", material.cliente)
    }
    val valores = if (!citarValores) {
        emptyList()
    } else {
        material.cenarios.map { c ->
            c.nome + ": " + c.previa.joinToString("; ") { "${it.rotulo} ${it.texto}" }
        }
    }
    val linhas = listOf(abertura) + valores + listOfNotNull(
        "Arquivo: ${material.arquivo}",
        tom.fecho.ifBlank { null }
    )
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
    val cenarios: List<String>
)

fun vincular(texto: String, material: MaterialPreparado): TextoVinculado {
    require(texto.isNotBlank()) { "Mensagem vazia." }
    return TextoVinculado(texto, material.arquivo, material.sha256, material.fichaId, material.versao, material.cenarios.map { it.id })
}

/** O que a tela entrega à folha Android: sem destinatário. */
data class PedidoDeEnvio(val texto: String, val arquivo: String, val mime: String)

/** Só com toque explícito, sobre o texto que foi exibido e o mesmo arquivo. */
fun pedirEnvio(vinculo: TextoVinculado, material: MaterialPreparado, textoExibido: String, gestoExplicito: Boolean): PedidoDeEnvio {
    require(gestoExplicito) { "Compartilhe somente por um toque do autor." }
    require(textoExibido == vinculo.texto) { "Revise o texto novo antes de compartilhar." }
    require(
        vinculo.sha256 == material.sha256 &&
            vinculo.fichaId == material.fichaId &&
            vinculo.versao == material.versao &&
            vinculo.cenarios == material.cenarios.map { it.id }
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
    val aprovado: Boolean
)

data class RegistroPreparacao(
    val id: String,
    val data: Long,
    val fichaId: String,
    val versao: Int,
    val formato: FormatoCentral,
    val cenarios: List<PremissaCenario>,
    val parametros: List<String>,
    /** null em `versaoMaterial` e `alcance`: saiu o próprio explicador (PDF, HTML ou MP4), não o material. */
    val versaoMaterial: VersaoMaterial?,
    val alcance: AlcanceHtml?,
    val opcoes: Map<String, String> = emptyMap(),
    val estado: EstadoPreparacao = EstadoPreparacao.PREPARADO
)

private val CHAVES_PREMISSA = listOf("valor", "prazo", "taxa", "reserva", "lance")

/** M49.3 */
fun registrarPreparacao(
    id: String,
    agora: Long,
    material: MaterialPreparado,
    formato: FormatoCentral,
    opcoes: Map<String, String> = emptyMap()
): RegistroPreparacao {
    val premissas = material.cenarios.map { c ->
        val d = JSONObject(c.dados)
        PremissaCenario(
            c.id,
            c.nome,
            CHAVES_PREMISSA.filter { d.has(it) }.associateWith { d.getDouble(it) },
            d.optString("formula"),
            d.optString("calculo"),
            c.aprovado
        )
    }
    return RegistroPreparacao(
        id, agora, material.fichaId, material.versao, formato, premissas, material.parametros,
        material.versaoMaterial, material.alcance, opcoes
    )
}

/**
 * M49.3 · PDF, HTML e MP4 do explicador, depois que a folha abriu. As premissas saem do mesmo recorte que
 * gerou o arquivo ([cenario] do pacote e [exploracao] ao vivo), inclusive os controles próprios do pacote.
 */
fun registroDoExplicador(
    id: String,
    agora: Long,
    f: Ficha,
    formato: FormatoCentral,
    cenario: Int? = null,
    exploracao: String? = null
): RegistroPreparacao {
    val d = JSONObject(fichaParaCliente(f, cenario, exploracao).dados)
    val controles = f.controlesDoPacote()
    val chaves = CHAVES_PREMISSA + (0 until (controles?.length() ?: 0)).map { controles!!.getJSONObject(it).getString("id") }
    val indice = if (exploracao == null) cenario else d.optInt("selecionado", 0).takeIf { f.produto !in produtos && (d.optJSONArray("cenarios")?.length() ?: 0) > it }
    val doPacote = indice?.let { i -> d.getJSONArray("cenarios").getJSONObject(i).optString("nome").ifBlank { "Cenário ${i + 1}" } }
    val premissa = PremissaCenario(
        if (exploracao != null) "exploracao" else cenario?.let { "c${it + 1}" } ?: "original",
        if (exploracao != null) listOfNotNull("Exploração ao vivo", doPacote).joinToString(" · ") else doPacote ?: "Original aprovado",
        chaves.filterNot { d.optDouble(it).isNaN() }.associateWith { d.getDouble(it) },
        d.optString("formula"),
        d.optString("calculo"),
        exploracao == null
    )
    return RegistroPreparacao(
        id, agora, f.id, f.versao, formato, listOf(premissa), emptyList(), null, null,
        estado = EstadoPreparacao.FOLHA_ABERTA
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
                .put("formato", r.formato.name).put("versaoMaterial", r.versaoMaterial?.name).put("alcance", r.alcance?.name)
                .put("parametros", JSONArray(r.parametros)).put("opcoes", JSONObject(r.opcoes)).put("estado", r.estado.name)
                .put(
                    "cenarios",
                    JSONArray().apply {
                        r.cenarios.forEach {
                            put(
                                JSONObject().put("id", it.id).put("nome", it.nome).put("valores", JSONObject(it.valores))
                                    .put("formula", it.formula).put("calculo", it.calculo).put("aprovado", it.aprovado)
                            )
                        }
                    }
                )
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
                    c.getString("id"),
                    c.getString("nome"),
                    v.keys().asSequence().associateWith { v.getDouble(it) },
                    c.getString("formula"),
                    c.getString("calculo"),
                    c.getBoolean("aprovado")
                )
            },
            parametros.mapear { parametros.getString(it) },
            o.optString("versaoMaterial").takeIf { it.isNotEmpty() }?.let(VersaoMaterial::valueOf),
            o.optString("alcance").takeIf { it.isNotEmpty() }?.let(AlcanceHtml::valueOf),
            opcoes.keys().asSequence().associateWith { opcoes.getString(it) },
            EstadoPreparacao.valueOf(o.getString("estado"))
        )
    }
}

/** Refaz o material com as premissas gravadas, sobre o mesmo aprovado. */
fun reproduzirPreparacao(registro: RegistroPreparacao, aprovada: Ficha): MaterialPreparado {
    require(aprovada.id == registro.fichaId && aprovada.versao == registro.versao) { "O registro é de outro aprovado." }
    val versaoMaterial = requireNotNull(registro.versaoMaterial) { "O explicador não se reproduz como material." }
    val alcance = requireNotNull(registro.alcance)
    val escolhidos = registro.cenarios.map {
        cenarioDePremissas(aprovada, it.id, it.nome, it.valores, it.formula, it.calculo, it.aprovado)
    }
    return prepararHtml(aprovada, escolhidos, versaoMaterial, alcance, registro.parametros.toSet())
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
    val dados = JSONObject(aprovada.dados).put("indices", indices)
    // O pacote híbrido é lido de visual.dadosIniciais.
    dados.optJSONObject("visual")?.optJSONObject("dadosIniciais")?.put("indices", indices)
    return aprovada.copy(id = novoId, versao = aprovada.versao + 1, dados = dados.toString(), data = agora, aprovada = false)
}
