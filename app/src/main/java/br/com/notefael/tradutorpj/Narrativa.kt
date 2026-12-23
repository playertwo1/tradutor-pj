package br.com.notefael.tradutorpj

/*
 * M38 · Infográfico, slides, relatório executivo e resumo sobre o mesmo estado dos capítulos (M37).
 * Kotlin puro. A versão guarda o conteúdo completo; o formato só decide o que cada seção mostra.
 * Resultados, custos, riscos, limitações, referências e aviso não dependem do formato.
 */

enum class FormatoNarrativa(
    val rotulo: String,
    val nomeSecao: String,
    internal val mostraTexto: Boolean,
    internal val mostraIndicadores: Boolean,
    internal val mostraGraficos: Boolean
) {
    INFOGRAFICO("infográfico vertical", "Bloco", false, true, true),
    SLIDES("sequência de slides", "Slide", false, true, true),
    RELATORIO("relatório executivo", "Seção", true, true, true),
    RESUMO("resumo", "Tópico", false, false, false)
}

/** [legenda] e [transicao] aceitam marcadores {{id}}, para o número nunca divergir do estado. */
data class RoteiroSecao(
    val idCapitulo: String,
    val pergunta: String,
    val idDestaque: String,
    val legenda: String,
    val transicao: String
)

/** [idsCusto] são os valores que representam custo; aparecem em todos os formatos. */
data class RoteiroNarrativa(
    val secoes: List<RoteiroSecao>,
    val idsCusto: List<String>,
    val riscos: List<String>,
    val limitacoes: List<String>
)

data class SecaoNarrativa(
    val idCapitulo: String,
    val titulo: String,
    val pergunta: String,
    val destaque: ValorCapitulo,
    val legenda: String,
    val transicao: String,
    val texto: String?,
    val indicadores: List<ValorCapitulo>,
    val graficos: List<String>
)

data class VersaoNarrativa(
    val formato: FormatoNarrativa,
    /** Conteúdo completo, igual em todos os formatos. A tela usa [secoes]. */
    val conteudo: List<SecaoNarrativa>,
    val resultados: List<ValorCapitulo>,
    val custos: List<ValorCapitulo>,
    val riscos: List<String>,
    val limitacoes: List<String>,
    val referencias: List<String>,
    val aviso: String = ExemploCnc.AVISO,
    /** Toda versão nasce rascunho (D7). */
    val aprovada: Boolean = false
) {
    val secoes: List<SecaoNarrativa> = conteudo.map {
        it.copy(
            texto = it.texto.takeIf { formato.mostraTexto },
            indicadores = if (formato.mostraIndicadores) it.indicadores else emptyList(),
            graficos = if (formato.mostraGraficos) it.graficos else emptyList()
        )
    }

    /** "Slide 2 de 3". */
    fun posicao(indice: Int): String = "${formato.nomeSecao} ${indice + 1} de ${secoes.size}"

    fun descricaoAcessivel(indice: Int): String {
        val s = secoes[indice]
        return "${posicao(indice)}: ${s.titulo}. ${s.pergunta} ${s.destaque.rotulo}: ${s.destaque.texto}. ${s.legenda}"
    }

    /** Tudo o que a versão mostra, em texto corrido. */
    fun textoCompleto(): String = buildString {
        secoes.forEachIndexed { i, s ->
            appendLine(descricaoAcessivel(i))
            s.texto?.let { appendLine(it) }
            s.indicadores.forEach { appendLine("${it.rotulo}: ${it.texto}") }
            s.graficos.forEach { appendLine(it) }
            appendLine(s.transicao)
        }
        appendLine("Resultados")
        resultados.forEach { appendLine("${it.rotulo}: ${it.texto}") }
        appendLine("Custos")
        custos.forEach { appendLine("${it.rotulo}: ${it.texto}") }
        appendLine("Riscos")
        riscos.forEach { appendLine(it) }
        appendLine("Limitações")
        limitacoes.forEach { appendLine(it) }
        appendLine("Referências e memória de cálculo")
        referencias.forEach { appendLine(it) }
        appendLine(aviso)
    }
}

private val MARCADOR_NARRATIVA = Regex("\\{\\{\\s*([^{}]*?)\\s*\\}\\}")

/** Monta a versão a partir do estado. Recusa roteiro incompleto em vez de gerar seção vazia. */
fun gerarNarrativa(estado: EstadoCapitulos, roteiro: RoteiroNarrativa, formato: FormatoNarrativa): VersaoNarrativa {
    val leitura = estado.leitura
    fun valor(id: String) = requireNotNull(leitura.valores[id]) { "O roteiro cita '$id', que não existe" }
    fun preencher(texto: String) = MARCADOR_NARRATIVA.replace(texto) { valor(it.groupValues[1]).texto }

    val capitulos = leitura.capitulos.map { it.id }
    require(roteiro.secoes.map { it.idCapitulo } == capitulos) { "O roteiro precisa ter uma seção por capítulo, na ordem: $capitulos" }
    require(roteiro.idsCusto.isNotEmpty()) { "Roteiro sem custo" }
    require(roteiro.riscos.isNotEmpty() && roteiro.riscos.all { it.isNotBlank() }) { "Roteiro sem riscos" }
    require(roteiro.limitacoes.isNotEmpty() && roteiro.limitacoes.all { it.isNotBlank() }) { "Roteiro sem limitações" }

    val secoes = roteiro.secoes.zip(leitura.capitulos) { r, c ->
        require(listOf(r.pergunta, r.legenda, r.transicao).all { it.isNotBlank() }) {
            "Seção '${c.id}': pergunta, legenda e transição são obrigatórias"
        }
        SecaoNarrativa(
            c.id, c.titulo, preencher(r.pergunta), valor(r.idDestaque), preencher(r.legenda), preencher(r.transicao),
            c.texto, c.indicadores, c.graficos.map { it.textoAlternativo }
        )
    }
    return VersaoNarrativa(
        formato = formato,
        conteudo = secoes,
        resultados = leitura.valores.values.toList(),
        custos = roteiro.idsCusto.map(::valor),
        riscos = roteiro.riscos.map(::preencher),
        limitacoes = roteiro.limitacoes.map(::preencher),
        referencias = leitura.memoria.values.toList()
    )
}

/** Entende o pedido da conversa. Null quando não há formato ou há mais de um: a tela pergunta. */
fun formatoPedido(pedido: String): FormatoNarrativa? {
    // "transforme o relatório em slides": o destino vem depois do último "em"/"para".
    val texto = pedido.lowercase()
    val destino = Regex("\\b(em|para|como|num|numa)\\b").findAll(texto).lastOrNull()?.let { texto.substring(it.range.last + 1) } ?: texto
    val achados = listOf(
        FormatoNarrativa.INFOGRAFICO to Regex("\\binfogr[aá]fico"),
        FormatoNarrativa.SLIDES to Regex("\\b(slides?|lâminas?|laminas?)\\b"),
        FormatoNarrativa.RELATORIO to Regex("\\brelat[oó]rio"),
        FormatoNarrativa.RESUMO to Regex("\\bresum(o|a|ir|ido)\\b")
    ).filter { it.second.containsMatchIn(destino) }.map { it.first }
    return achados.singleOrNull()
}

data class ConversaoNarrativa(val original: VersaoNarrativa, val derivada: VersaoNarrativa, val condensado: List<String>)

sealed class PedidoNarrativa {
    data class Convertida(val conversao: ConversaoNarrativa) : PedidoNarrativa()
    data class Negada(val motivo: String) : PedidoNarrativa()
}

/** A derivada é um rascunho novo; o original não muda, mesmo aprovado. */
fun converterNarrativa(original: VersaoNarrativa, formato: FormatoNarrativa): ConversaoNarrativa {
    val derivada = original.copy(formato = formato, aprovada = false)
    val condensado = original.secoes.zip(derivada.secoes).flatMap { (antes, depois) ->
        buildList {
            if (antes.texto != null && depois.texto == null) {
                add("${antes.titulo}: o texto corrido virou pergunta, destaque e legenda.")
            }
            // O destaque continua na seção em qualquer formato.
            val fora = antes.indicadores.filter { it !in depois.indicadores && it.id != depois.destaque.id }
            if (fora.isNotEmpty()) {
                val verbo = if (fora.size == 1) "saiu da seção e continua" else "saíram da seção e continuam"
                add("${antes.titulo}: ${fora.joinToString(", ") { it.rotulo }} $verbo na comparação de prazos.")
            }
            if (antes.graficos.size > depois.graficos.size) {
                add("${antes.titulo}: o gráfico saiu; os valores continuam na comparação de prazos.")
            }
        }
    }
    return ConversaoNarrativa(original, derivada, condensado)
}

fun pedirConversao(original: VersaoNarrativa, pedido: String): PedidoNarrativa {
    val formato = formatoPedido(pedido)
        ?: return PedidoNarrativa.Negada("Diga um formato: infográfico, slides, relatório ou resumo.")
    return PedidoNarrativa.Convertida(converterNarrativa(original, formato))
}

enum class GestoLateral { PARA_ESQUERDA, PARA_DIREITA }

/** Posição de leitura. O resumo e a escala da fonte não apagam a seção atual. */
data class NavegacaoNarrativa(
    val secoes: List<String>,
    val indice: Int = 0,
    val noResumo: Boolean = false,
    val escalaFonte: Float = 1f
) {
    init {
        require(secoes.isNotEmpty() && indice in secoes.indices) { "Navegação fora das seções" }
        require(escalaFonte > 0f && escalaFonte.isFinite()) { "Escala de fonte inválida" }
    }

    val idAtual: String get() = secoes[indice]

    val fonteAmpliada: Boolean get() = escalaFonte > 1f

    val indicador: String
        get() {
            val onde = if (noResumo) "Resumo (parou na seção ${indice + 1} de ${secoes.size})" else "Seção ${indice + 1} de ${secoes.size}"
            return if (fonteAmpliada) "$onde · fonte ampliada em ${Math.round(escalaFonte * 100)}%" else onde
        }

    /** Do resumo, volta para a seção em que estava. Parado nas pontas. */
    fun proximo(): NavegacaoNarrativa = deslocar(1)

    fun anterior(): NavegacaoNarrativa = deslocar(-1)

    /** Arrastar para a esquerda avança; para a direita volta. */
    fun gesto(gesto: GestoLateral): NavegacaoNarrativa = if (gesto == GestoLateral.PARA_ESQUERDA) proximo() else anterior()

    fun saltar(idCapitulo: String): NavegacaoNarrativa {
        val destino = secoes.indexOf(idCapitulo)
        require(destino >= 0) { "Capítulo desconhecido: $idCapitulo" }
        return copy(indice = destino, noResumo = false)
    }

    fun voltarAoResumo(): NavegacaoNarrativa = copy(noResumo = true)

    fun retomar(): NavegacaoNarrativa = copy(noResumo = false)

    fun comEscala(escala: Float): NavegacaoNarrativa = copy(escalaFonte = escala)

    private fun deslocar(passos: Int) = if (noResumo) retomar() else copy(indice = (indice + passos).coerceIn(0, secoes.lastIndex))

    companion object {
        fun de(estado: EstadoCapitulos, escalaFonte: Float = 1f): NavegacaoNarrativa {
            val ids = estado.modelo.capitulos.map { it.id }
            return NavegacaoNarrativa(ids, ids.indexOf(estado.capituloAtual), escalaFonte = escalaFonte)
        }
    }
}

/** Roteiro do caso solar fictício de [CasoSolar]. */
fun roteiroSolar(): RoteiroNarrativa = RoteiroNarrativa(
    secoes = listOf(
        RoteiroSecao(
            "parcela",
            "Quanto isso pesa por mês?",
            "parcela",
            "Parcela estimada de {{parcela}} durante {{prazo}}.",
            "Com o peso mensal conhecido, veja a despesa que pode deixar de ser paga."
        ),
        RoteiroSecao(
            "despesas",
            "A despesa evitada cobre a parcela?",
            "saldo",
            "Despesa evitada de {{economia}} menos a parcela de {{parcela}}.",
            "Com o saldo do mês, veja em quanto tempo o custo total poderia retornar."
        ),
        RoteiroSecao(
            "retorno",
            "Quanto custa no total e quando pode retornar?",
            "custoTotal",
            "Custo total de {{custoTotal}}; retorno simples estimado em {{retorno}}.",
            "Antes de decidir, confira os riscos e as limitações."
        )
    ),
    idsCusto = listOf("parcela", "juros", "custoTotal"),
    riscos = listOf(
        "A parcela de {{parcela}} é devida mesmo que a geração atrase ou fique abaixo do consumo.",
        "O retorno depende de tarifa e consumo, que podem mudar, e pode não acontecer."
    ),
    limitacoes = listOf("Valores estimados, sem impostos, seguro, manutenção ou degradação do equipamento.")
)
