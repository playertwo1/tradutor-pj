package br.com.notefael.tradutorpj

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * M14 · Modos e autonomia contextual (H4, H5, H6). Funções puras.
 *
 * Três coisas distintas: a preferência gravada para novos pedidos (Automático por padrão),
 * o modo desta conversa (sempre Rápido, Conversacional ou Detalhado) e uma troca manual
 * que só entra depois da confirmação. A última instrução explícita do texto prevalece.
 *
 * shortcut: pesquisa externa fica só marcada, retomar na M24.
 */

const val SELECAO_AUTOMATICA = "Automático"
const val ORIGEM_AUTOMATICA = "automatico"
const val ORIGEM_PREFERENCIA = "preferencia"
const val ORIGEM_MANUAL = "manual"
const val ORIGEM_INSTRUCAO = "instrucao"

const val PERGUNTA_PRODUTO = "Qual produto você quer explicar?"
const val PERGUNTA_VALOR = "Qual é o valor?"
const val PERGUNTA_PRAZO = "Qual é o prazo em meses?"
const val PERGUNTA_TAXA = "Qual é a taxa?"
const val PERGUNTA_REUNIAO = "O que a reunião precisa decidir?"
const val PERGUNTA_CENARIO = "Qual cenário alternativo você quer comparar?"

const val RISCO_MODO =
    "Riscos e bloqueios permanecem: simulação educativa, não é proposta oficial. O rascunho segue sem apresentar nem compartilhar até a aprovação."
const val PESQUISA_M24 = "A pesquisa externa ainda não está disponível."

private val CAMPOS = listOf("produto", "valor", "prazo", "taxa")
private val PERGUNTAS = mapOf(
    "produto" to PERGUNTA_PRODUTO,
    "valor" to PERGUNTA_VALOR,
    "prazo" to PERGUNTA_PRAZO,
    "taxa" to PERGUNTA_TAXA
)

/** Automático ou um dos três modos. Valor desconhecido volta ao padrão. */
fun preferenciaGravada(valor: String?): String = if (valor == SELECAO_AUTOMATICA || (valor != null && valor in MODOS_PEDIDO)) valor else SELECAO_AUTOMATICA

data class CamposPedido(
    val produto: String? = null,
    val valor: String? = null,
    val prazo: String? = null,
    val taxa: String? = null
)

data class PlanoModo(
    val modo: String,
    val hipoteses: List<String>,
    val perguntas: List<String>,
    val questionario: List<String>,
    val cenarios: List<Cenario>,
    val rotulosCenarios: List<String>,
    val riscos: String,
    val pesquisa: String,
    val gerarAgora: Boolean
)

data class EfeitoModo(
    val preferencia: String,
    val modo: String,
    val origem: String,
    val pendente: String?,
    val sugestao: String?,
    val instrucao: String?,
    val campos: CamposPedido,
    val plano: PlanoModo,
    val confirmacao: String? = null
)

data class ConversaModo(
    val preferencia: String,
    val texto: String,
    val manual: String?,
    val pendente: String?,
    val instrucaoNaTrava: String?,
    val formulario: CamposPedido,
    val textoNaTrava: String? = null
)

fun abrirConversa(preferencia: String) = ConversaModo(
    preferenciaGravada(preferencia),
    "",
    null,
    null,
    null,
    CamposPedido()
)

fun ouvir(c: ConversaModo, texto: String): ConversaModo {
    val limpo = texto.trim()
    if (limpo.isEmpty()) return c
    val junto = if (c.texto.isBlank()) limpo else c.texto + "\n" + limpo
    return c.copy(texto = junto)
}

/** A escolha fica pendente. O modo da conversa não muda. */
fun proporTroca(c: ConversaModo, modo: String): ConversaModo {
    if (modo !in MODOS_PEDIDO) return c
    if (modo == efeito(c).modo) return c.copy(pendente = null)
    return c.copy(pendente = modo)
}

/** Só a confirmação aplica a troca e passa a respeitá-la até uma instrução explícita nova. */
fun confirmarTroca(c: ConversaModo): ConversaModo {
    val escolhido = c.pendente ?: return c
    return c.copy(manual = escolhido, pendente = null, instrucaoNaTrava = efeito(c).instrucao, textoNaTrava = c.texto)
}

/**
 * shortcut: campo em branco não apaga o que o texto ainda diz; a correção entra com o valor novo.
 */
fun corrigirCampo(
    c: ConversaModo,
    produto: String? = null,
    valor: String? = null,
    prazo: String? = null,
    taxa: String? = null
) = c.copy(
    formulario = c.formulario.copy(
        produto = produto?.ifBlank { null } ?: c.formulario.produto,
        valor = valor?.ifBlank { null } ?: c.formulario.valor,
        prazo = prazo?.ifBlank { null } ?: c.formulario.prazo,
        taxa = taxa?.ifBlank { null } ?: c.formulario.taxa
    )
)

fun camposDe(texto: String) = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), texto)).campos

/** Liga a tela ao mesmo cálculo, sem guardar a conversa inteira. */
fun efeitoNaTela(
    preferencia: String,
    texto: String,
    produto: String,
    valor: String,
    prazo: String,
    taxa: String,
    manual: String,
    instrucaoNaTrava: String,
    textoNaTrava: String
): EfeitoModo {
    var c = ouvir(abrirConversa(preferencia), texto)
    c = corrigirCampo(c, produto, valor, prazo, taxa)
    if (manual.isNotBlank() && manual in MODOS_PEDIDO) {
        c = c.copy(
            manual = manual,
            instrucaoNaTrava = instrucaoNaTrava.ifBlank { null },
            textoNaTrava = textoNaTrava
        )
    }
    return efeito(c)
}

fun efeito(c: ConversaModo): EfeitoModo {
    var estado = reduzir(c.texto.busca())
    estado = estado.cobrir("produto", c.formulario.produto)
    estado = estado.cobrir("valor", c.formulario.valor)
    estado = estado.cobrir("prazo", c.formulario.prazo)
    estado = estado.cobrir("taxa", c.formulario.taxa)
    val faltam = faltantes(estado)
    val auto = estado.modoInstrucao ?: inferir(c.texto, faltam.isNotEmpty())
    val preferencia = preferenciaGravada(c.preferencia)
    val manualAtivo = c.manual in MODOS_PEDIDO && !instrucaoNova(c)
    val (modo, origem) = when {
        manualAtivo -> c.manual!! to ORIGEM_MANUAL
        estado.modoInstrucao != null -> estado.modoInstrucao to ORIGEM_INSTRUCAO
        preferencia in MODOS_PEDIDO -> preferencia to ORIGEM_PREFERENCIA
        else -> auto to ORIGEM_AUTOMATICA
    }
    val sugestao = if (origem == ORIGEM_MANUAL || origem == ORIGEM_PREFERENCIA) auto.takeIf { it != modo } else null
    return EfeitoModo(
        preferencia,
        modo,
        origem,
        c.pendente,
        sugestao,
        estado.instrucao,
        estado.campos,
        planoDe(modo, c.texto, estado, faltam),
        confirmacaoDe(c.texto.busca(), estado.campos)
    )
}

/**
 * M67.1 · O que o gerente vê, ligado ao que já foi dito. O plano segue com as constantes PERGUNTA_*.
 * Sem contexto legível, vale a pergunta curta.
 */
fun perguntaNaTela(pergunta: String, campos: CamposPedido): String {
    val valor = valorFalado(campos.valor)
    val prazo = campos.prazo?.takeIf { it.matches(Regex("""\d+""")) }?.let { if (it == "1") "1 mês" else "$it meses" }
    val taxa = if (campos.produto == "Consórcio") "taxa de administração" else "taxa"
    return when {
        pergunta == PERGUNTA_PRAZO && valor != null -> "Os $valor são em quantos meses?"
        pergunta == PERGUNTA_VALOR && prazo != null -> "Em $prazo, qual é o valor?"
        pergunta == PERGUNTA_TAXA && valor != null && prazo != null -> "Qual é a $taxa para os $valor em $prazo?"
        pergunta == PERGUNTA_TAXA && valor != null -> "Qual é a $taxa para os $valor?"
        pergunta == PERGUNTA_TAXA && prazo != null -> "Qual é a $taxa para $prazo?"
        else -> pergunta
    }
}

/** "200 mil", "200000" e "200.000" viram "R$ 200 mil". Formato que não dá para ler com segurança fica de fora. */
private fun valorFalado(texto: String?): String? {
    if (texto == null || !texto.matches(Regex("""(\d{1,3}(\.\d{3})+|\d+)(,\d{1,2})?( mil)?"""))) return null
    val v = reaisDe(texto) ?: return null
    if (v < 2) return null
    if (v % 1000 == 0.0 && v < 1_000_000) return "R$ ${(v / 1000).toInt()} mil"
    val formato = DecimalFormat(if (v % 1 == 0.0) "#,##0" else "#,##0.00", DecimalFormatSymbols(Locale("pt", "BR")))
    return "R$ " + formato.format(v)
}

/** M67.2 · Só o que a última correção trocou, sem repetir o resto nem oferecer ajuda. */
private fun confirmacaoDe(texto: String, agora: CamposPedido): String? {
    val corte = texto.lastIndexOf('\n').takeIf { it >= 0 } ?: Regex("""corrij|na verdade|troque|mude""").find(texto)?.range?.first ?: return null
    val antes = reduzir(texto.substring(0, corte)).campos
    val mudou = CAMPOS.mapNotNull { campo ->
        val velho = antes.ler(campo) ?: return@mapNotNull null
        val novo = agora.ler(campo) ?: return@mapNotNull null
        fun chave(s: String) = when (campo) {
            "produto" -> s
            "valor" -> reaisDe(s) ?: s
            else -> Regex(NUM).find(s)?.value ?: s
        }
        if (chave(velho) == chave(novo)) return@mapNotNull null
        val mostrado = when (campo) {
            "valor" -> valorFalado(novo) ?: novo
            "prazo" -> "$novo meses"
            else -> novo
        }
        "$campo para $mostrado"
    }
    return if (mudou.isEmpty()) null else "Mudou: ${mudou.joinToString("; ")}."
}

/** Instrução de modo escrita depois da confirmação derruba a trava. Correção de número não derruba. */
private fun instrucaoNova(c: ConversaModo): Boolean {
    val base = c.textoNaTrava ?: return false
    if (c.texto == base) return false
    if (c.texto.startsWith(base)) return reduzir(c.texto.substring(base.length).busca()).instrucao != null
    return reduzir(c.texto.busca()).instrucao != c.instrucaoNaTrava
}

/** Hipóteses visíveis também saem no pedido. Não inclui documento nem dado bancário. */
fun textoEnviado(pedido: String, plano: PlanoModo): String {
    val abertas = (plano.perguntas + plano.questionario).distinct()
    val hipoteses = plano.hipoteses + abertas.map { "Pergunta em aberto. Hipótese editável, sem número inventado: $it" }
    val linhas = mutableListOf(pedido.trimEnd(), "Modo: ${plano.modo}")
    val orientacaoModo = when (plano.modo) {
        "Rápido" -> "Orientação do modo: resposta concisa e direta para uso imediato com o cliente, destacando números-chave, riscos e próximo passo prático."
        "Conversacional" -> "Orientação do modo: diálogo com o cliente, apontando lacunas sem inventar dados e sugerindo perguntas objetivas."
        else -> "Orientação do modo: análise estruturada comparando cenários com premissas explícitas, impacto no caixa/custo total e pontos de decisão."
    }
    linhas += orientacaoModo
    if (hipoteses.isNotEmpty()) {
        linhas += "Hipóteses assumidas:"
        hipoteses.forEach { linhas += "- $it" }
    }
    if (plano.cenarios.isNotEmpty() || plano.rotulosCenarios.isNotEmpty()) linhas += "Cenários:"
    plano.cenarios.forEach { cenario ->
        val valores = cenario.valores.entries.joinToString(", ") { "${it.key} ${it.value}" }
        linhas += "- ${cenario.nome}: $valores"
    }
    plano.rotulosCenarios.forEach { linhas += "- $it" }
    if (plano.pesquisa.isNotBlank()) linhas += "Pesquisa externa não entra neste pedido."
    if (plano.riscos.isNotBlank()) linhas += plano.riscos
    return linhas.joinToString("\n")
}

private data class Parcial(
    val campos: CamposPedido = CamposPedido(),
    val naoSei: Set<String> = emptySet(),
    val editaveis: Set<String> = emptySet(),
    val deSempre: Set<String> = emptySet(),
    val modoInstrucao: String? = null,
    val instrucao: String? = null,
    val gerarAgora: Boolean = false
) {
    fun campo(nome: String, valor: String) = copy(
        campos = campos.definir(nome, valor),
        naoSei = naoSei - nome,
        editaveis = editaveis - nome
    )

    fun cobrir(nome: String, valor: String?): Parcial = if (valor.isNullOrBlank()) this else campo(nome, valor)

    fun marcar(tipo: String, alvo: String?): Parcial {
        val nomes = alvo?.let { setOf(it) } ?: CAMPOS.filter { campos.vazio(it) }.toSet()
        val base = if (alvo == null) this else copy(campos = campos.limpar(alvo))
        return if (tipo == "editavel") {
            base.copy(editaveis = base.editaveis + nomes, naoSei = base.naoSei - nomes)
        } else {
            base.copy(
                naoSei = base.naoSei + nomes,
                editaveis = base.editaveis - nomes,
                deSempre = if (tipo == "desempre") base.deSempre + nomes else base.deSempre - nomes
            )
        }
    }

    /** O dado que está sendo perguntado agora. */
    fun perguntado(): String? = faltantes(this).firstOrNull()
}

private data class Marco(val indice: Int, val fim: Int, val instrucao: Boolean, val aplicar: (Parcial) -> Parcial)

private fun reduzir(texto: String): Parcial {
    val marcos = semSobreposicao(marcosDe(texto)).sortedWith(compareBy({ it.indice }, { it.instrucao }))
    return marcos.fold(Parcial()) { estado, marco -> marco.aplicar(estado) }
}

private fun semSobreposicao(lista: List<Marco>): List<Marco> {
    val instrucoes = lista.filter { it.instrucao }
    return lista.filter { marco ->
        !marco.instrucao ||
            instrucoes.none { outra ->
                outra !== marco &&
                    outra.indice <= marco.indice &&
                    outra.fim >= marco.fim &&
                    outra.fim - outra.indice > marco.fim - marco.indice
            }
    }
}

private fun marcosDe(texto: String): List<Marco> {
    val lista = mutableListOf<Marco>()
    fun instrucao(rx: Regex, aplicar: (Parcial) -> Parcial) {
        rx.findAll(texto).forEach { m -> lista += Marco(m.range.first, m.range.last + 1, true, aplicar) }
    }
    instrucao(Regex("""gere\s+agora""")) {
        it.copy(modoInstrucao = "Rápido", instrucao = "gere agora", gerarAgora = true)
    }
    instrucao(Regex("""reuniao(?:\s+\p{L}+){0,4}\s+amanha""")) {
        it.copy(modoInstrucao = "Detalhado", instrucao = "reuniao", gerarAgora = false)
    }
    instrucao(Regex("""em\s+5\s+minutos|em\s+cinco\s+minutos|urgente|(?<![\p{L}])agora(?![\p{L}])""")) {
        it.copy(modoInstrucao = "Rápido", instrucao = "urgencia", gerarAgora = false)
    }
    Regex("""deixe(?:\s+\p{L}+){0,4}\s+editavel""").findAll(texto).forEach { m ->
        val alvo = campoCitado(m.value)
        lista += Marco(m.range.first, m.range.last + 1, true) { it.marcar("editavel", alvo) }
    }
    Regex("""nao[^\S\n]+sei(?:[^\S\n]+\p{L}+){0,3}""").findAll(texto).forEach { m ->
        val alvo = campoCitado(m.value)
        // M67.3: "não sei" sozinho na linha responde só à pergunta da vez; no meio do pedido, vale para o que falta.
        val linha = texto.substring(texto.lastIndexOf('\n', m.range.first) + 1).substringBefore('\n')
        val resposta = linha.matches(Regex("""\P{L}*nao\s+sei(\s+ainda)?\P{L}*"""))
        lista += Marco(m.range.first, m.range.last + 1, true) { it.marcar("naosei", alvo ?: if (resposta) it.perguntado() else null) }
    }
    // M67.3: "o de sempre" não vira valor. O app não sabe qual é, mostra isso e não repete a pergunta.
    Regex("""(?<![\p{L}])(?:(produto|valor|prazo|taxa|juros)(?:[^\S\n]+e)?(?:[^\S\n]+[oa])?|[oa])[^\S\n]+de[^\S\n]+sempre(?![\p{L}])""")
        .findAll(texto).forEach { m ->
            val alvo = campoCitado(m.value)
            lista += Marco(m.range.first, m.range.last + 1, true) { it.marcar("desempre", alvo ?: it.perguntado()) }
        }
    // "1.5" é decimal e sai como "1,5"; "80.000" é milhar e fica como foi escrito.
    fun pt(n: String) = if (Regex("""\d+\.\d{1,2}""").matches(n)) n.replace('.', ',') else n
    Regex("""r\$\s*($NUM)(\s*mil)?|(?<![\d.,])($NUM)\s+mil\b""")
        .findAll(texto).forEach { m ->
            val numero = pt(if (m.groupValues[1].isNotBlank()) m.groupValues[1] else m.groupValues[3])
            val mostrado = if (m.value.contains("mil")) "$numero mil" else numero
            lista += Marco(m.range.first, m.range.last + 1, false) { it.campo("valor", mostrado) }
        }
    Regex("""(?<![\d.,])(\d+)\s+mes(?:es)?\b""").findAll(texto).forEach { m ->
        lista += Marco(m.range.first, m.range.last + 1, false) { it.campo("prazo", m.groupValues[1]) }
    }
    prazosFalados(texto).forEach { p ->
        lista += Marco(p.inicio, p.inicio + p.trecho.length, false) { it.campo("prazo", p.meses.toString()) }
    }
    val foraDaTaxa = reservaELance(texto).trechos
    listOf(Regex("""(?<![\d.,])($NUM)\s*%"""), Regex("""taxa(?:[^\S\n]+\p{L}+){0,3}[^\S\n]+($NUM)""")).forEach { rx ->
        rx.findAll(texto).forEach { m ->
            val numero = m.groups[1]!!
            if (foraDaTaxa.none { numero.range.first in it }) {
                lista += Marco(m.range.first, m.range.last + 1, false) { it.campo("taxa", pt(numero.value) + "%") }
            }
        }
    }
    for (nome in produtos) {
        val chave = nome.busca().substringBefore(" ")
        Regex("(?<![\\p{L}])${Regex.escape(chave)}(?![\\p{L}])").findAll(texto).forEach { m ->
            lista += Marco(m.range.first, m.range.last + 1, false) { it.campo("produto", nome) }
        }
    }
    return lista
}

private fun campoCitado(trecho: String): String? = trecho.split(Regex("\\s+")).firstNotNullOfOrNull { palavra ->
    when (palavra) {
        "produto" -> "produto"
        "valor" -> "valor"
        "prazo" -> "prazo"
        "taxa", "juros" -> "taxa"
        else -> null
    }
}

private fun inferir(texto: String, faltaDado: Boolean): String {
    val t = texto.busca()
    if (Regex("""viabilidade|detalhad|questionario|cenario|reuniao""").containsMatchIn(t)) return "Detalhado"
    return if (faltaDado) "Conversacional" else "Rápido"
}

private fun faltantes(estado: Parcial) = CAMPOS.filter { estado.campos.vazio(it) && it !in estado.naoSei && it !in estado.editaveis }

private fun planoDe(modo: String, texto: String, estado: Parcial, faltam: List<String>): PlanoModo {
    val rapido = modo == "Rápido"
    val hipoteses = hipotesesDe(estado, somenteMarcados = !rapido && !estado.gerarAgora)
    val perguntas = if (rapido || estado.gerarAgora) emptyList() else faltam.map { PERGUNTAS.getValue(it) }
    val detalhado = modo == "Detalhado" && !estado.gerarAgora
    val t = texto.busca()
    val extras = if (!detalhado) {
        emptyList()
    } else {
        listOfNotNull(
            PERGUNTA_REUNIAO.takeUnless { t.contains("viabilidade") || t.contains("objetivo") },
            PERGUNTA_CENARIO.takeUnless { t.contains("cenario") }
        )
    }
    val questionario = if (detalhado) perguntas + extras else emptyList()
    val cenarios = if (detalhado) cenariosDe(estado.campos) else emptyList()
    val rotulos = if (!detalhado) {
        emptyList()
    } else {
        listOf("Cenário alternativo editável, sem número inventado.") +
            if (cenarios.isEmpty()) listOf("Cenário base a preencher no questionário. Nenhum número foi inventado.") else emptyList()
    }
    return PlanoModo(
        modo = modo,
        hipoteses = hipoteses,
        perguntas = if (detalhado) emptyList() else perguntas,
        questionario = questionario,
        cenarios = cenarios,
        rotulosCenarios = rotulos,
        riscos = RISCO_MODO,
        pesquisa = if (detalhado) PESQUISA_M24 else "",
        gerarAgora = rapido || estado.gerarAgora
    )
}

private fun hipotesesDe(estado: Parcial, somenteMarcados: Boolean): List<String> = CAMPOS.mapNotNull { campo ->
    if (!estado.campos.vazio(campo)) return@mapNotNull null
    val marcado = campo in estado.naoSei || campo in estado.editaveis
    if (somenteMarcados && !marcado) return@mapNotNull null
    val motivo = when {
        campo in estado.editaveis -> "Controle editável."
        campo in estado.deSempre -> "O gerente disse \"o de sempre\", e o app não sabe qual é."
        campo in estado.naoSei -> "O gerente disse que não sabe."
        else -> "Premissa assumida para não travar o rascunho."
    }
    hipoteseDe(campo, motivo)
}

private fun hipoteseDe(campo: String, motivo: String) = when (campo) {
    "produto" -> "Produto não informado. Hipótese: seguir o tema do pedido, sem cravar um produto. $motivo"
    "valor" -> "Valor não informado. Hipótese editável, sem número inventado. $motivo"
    "prazo" -> "Prazo não informado. Hipótese editável, sem número inventado. $motivo"
    else -> "Taxa não informada. Hipótese editável, sem número inventado. $motivo"
}

private fun cenariosDe(campos: CamposPedido): List<Cenario> {
    val valores = linkedMapOf<String, Double>()
    reaisDe(campos.valor)?.let { valores["valor"] = it }
    campos.prazo?.toDoubleOrNull()?.let { valores["prazo"] = it }
    taxaDe(campos.taxa)?.let { valores["taxa"] = it }
    return if (valores.isEmpty()) emptyList() else listOf(Cenario("Informado", valores))
}

private fun reaisDe(texto: String?): Double? {
    if (texto.isNullOrBlank()) return null
    val mil = texto.contains("mil")
    val numero = texto.replace("mil", "").replace(".", "").replace(',', '.').trim().toDoubleOrNull() ?: return null
    return if (mil) numero * 1000 else numero
}

private fun taxaDe(texto: String?) = texto?.replace("%", "")?.replace(',', '.')?.toDoubleOrNull()

private fun CamposPedido.ler(campo: String) = when (campo) {
    "produto" -> produto
    "valor" -> valor
    "prazo" -> prazo
    else -> taxa
}?.ifBlank { null }

private fun CamposPedido.vazio(campo: String) = ler(campo) == null

private fun CamposPedido.definir(campo: String, valorCampo: String) = when (campo) {
    "produto" -> copy(produto = valorCampo)
    "valor" -> copy(valor = valorCampo)
    "prazo" -> copy(prazo = valorCampo)
    else -> copy(taxa = valorCampo)
}

private fun CamposPedido.limpar(campo: String) = when (campo) {
    "produto" -> copy(produto = null)
    "valor" -> copy(valor = null)
    "prazo" -> copy(prazo = null)
    else -> copy(taxa = null)
}
