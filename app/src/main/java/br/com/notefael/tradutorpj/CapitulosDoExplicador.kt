package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.RoundingMode
import org.json.JSONObject

/*
 * M37–M39 · Do explicador aprovado para os capítulos. Kotlin puro.
 * Os valores iniciais do modelo são os aprovados e os limites são os mesmos dos controles ao vivo (M20). Só os quatro
 * produtos com conta comprovada entram: nos outros não há fórmula do app para dividir em capítulos.
 */

private val CONTROLES_DO_EXPLICADOR = listOf("valor", "prazo", "taxa", "reserva", "lance")
private const val CASAS_MAXIMAS = 6

/** Quem não tem capítulos: rascunho, produto fora do catálogo, pacote visual próprio e ficha com cenários. */
fun temCapitulos(f: Ficha): Boolean = f.aprovada &&
    f.produto in produtos &&
    f.controlesDoPacote() == null &&
    runCatching { JSONObject(f.dadosDoLeitor()).let { !it.has("cenarios") && modeloDoExplicador(it) != null } }.getOrDefault(false)

private fun decimal(o: JSONObject, chave: String): BigDecimal? = o.optDouble(chave, 0.0).takeIf { it.isFinite() }?.let { BigDecimal.valueOf(it).stripTrailingZeros() }

private fun controle(aprovado: JSONObject, id: String, rotulo: String, unidade: UnidadeCapitulo, passo: String): ControleCapitulo? {
    val inicial = decimal(aprovado, id) ?: return null
    val casas = if (id == "prazo") 0 else inicial.scale().coerceAtLeast(2)
    if (casas > CASAS_MAXIMAS || inicial.scale() > casas) return null
    val limite = limitesDoControle(id, aprovado)
    fun arredondado(x: Double) = BigDecimal.valueOf(x).setScale(casas, RoundingMode.DOWN)
    return ControleCapitulo(id, rotulo, unidade, arredondado(limite.min), arredondado(limite.max).max(inicial), inicial, casas, BigDecimal(passo))
}

private class RoteiroProduto(val resultados: List<Derivado>, val capitulos: List<Capitulo>, val secoes: List<RoteiroSecao>, val custos: List<String>)

private fun roteiroDe(produto: String, fonte: String): RoteiroProduto? {
    val consorcio = produto == "Consórcio"
    val usa = if (consorcio) setOf("valor", "prazo", "taxa", "reserva", "lance") else setOf("valor", "prazo", "taxa")
    fun conta(id: String, rotulo: String, unidade: UnidadeCapitulo, campo: CampoConferencia, formula: String) = Derivado(id, rotulo, unidade, usa, formula, fonte) { v ->
        val zero = BigDecimal.ZERO
        conferir(
            EntradaConferencia(
                produto,
                v.getValue("valor"),
                v.getValue("prazo").intValueExact(),
                v.getValue("taxa"),
                v["reserva"] ?: zero,
                v["lance"] ?: zero
            )
        ).itens.firstOrNull { it.campo == campo }?.exato
    }
    fun grafico(id: String, titulo: String, unidade: UnidadeCapitulo, vararg series: Pair<String, String>) = listOf(GraficoCapitulo(id, titulo, unidade, series.map { SerieGrafico(it.first, it.second) }))
    val real = UnidadeCapitulo.REAL
    val mes = UnidadeCapitulo.REAL_MES
    return when (produto) {
        "Consórcio" -> RoteiroProduto(
            listOf(
                conta("parcela", "Parcela estimada", mes, CampoConferencia.PARCELA_CONSORCIO, "crédito × (1 + administração + reserva) ÷ prazo"),
                conta("administracao", "Taxa de administração", real, CampoConferencia.ADMINISTRACAO, "crédito × administração"),
                conta("fundo", "Fundo de reserva", real, CampoConferencia.FUNDO_RESERVA, "crédito × reserva"),
                conta("total", "Total pago", real, CampoConferencia.TOTAL_CONSORCIO, "crédito × (1 + administração + reserva)"),
                conta("lanceReais", "Lance em reais", real, CampoConferencia.LANCE, "crédito × lance")
            ),
            listOf(
                Capitulo("mensal", "Parcela", "Carta de {{valor}} em {{prazo}}: parcela estimada de {{parcela}}.", listOf("valor", "prazo"), listOf("parcela", "valor", "prazo")),
                Capitulo(
                    "custo",
                    "Total",
                    "Além da carta, entram {{administracao}} de administração e {{fundo}} de fundo de reserva.",
                    listOf("taxa", "reserva"),
                    listOf("administracao", "fundo", "total"),
                    grafico("composicao", "Composição do total", real, "valor" to "Crédito", "administracao" to "Administração", "fundo" to "Fundo de reserva")
                ),
                Capitulo("lance", "Lance", "Lance considerado de {{lance}}, ou {{lanceReais}}. Lance não garante contemplação.", listOf("lance"), listOf("lanceReais", "total"))
            ),
            listOf(
                RoteiroSecao("mensal", "Quanto isso pesa por mês?", "parcela", "Parcela estimada de {{parcela}} durante {{prazo}}.", "Com o peso do mês conhecido, veja o que compõe o total."),
                RoteiroSecao("custo", "O valor da carta é o total pago?", "total", "Carta de {{valor}} mais {{administracao}} de administração e {{fundo}} de reserva.", "Agora veja o que muda com um lance."),
                RoteiroSecao("lance", "O que o lance muda?", "lanceReais", "Lance de {{lance}} sobre a carta. Não garante contemplação.", "Antes de decidir, confira os riscos e as limitações.")
            ),
            listOf("parcela", "administracao", "fundo", "total")
        )
        "Capital de giro" -> RoteiroProduto(
            listOf(
                conta("parcela", "Parcela", mes, CampoConferencia.PARCELA_GIRO, "parcela Price sobre valor, taxa ao mês e prazo"),
                conta("juros", "Juros totais", real, CampoConferencia.JUROS_GIRO, "total − valor"),
                conta("total", "Total pago", real, CampoConferencia.TOTAL_GIRO, "parcela × prazo")
            ),
            listOf(
                Capitulo("mensal", "Parcela", "Crédito de {{valor}} em {{prazo}} a {{taxa}}: parcela de {{parcela}}.", listOf("valor", "prazo", "taxa"), listOf("parcela", "prazo", "taxa")),
                Capitulo("custo", "Custo total", "Ao fim de {{prazo}}, são {{total}}, dos quais {{juros}} são juros.", listOf("prazo", "taxa"), listOf("juros", "total"), grafico("composicao", "Valor e juros", real, "valor" to "Valor recebido", "juros" to "Juros"))
            ),
            listOf(
                RoteiroSecao("mensal", "Quanto isso pesa por mês?", "parcela", "Parcela de {{parcela}} durante {{prazo}}.", "Com o peso do mês conhecido, veja o custo inteiro."),
                RoteiroSecao("custo", "Quanto custa no total?", "total", "{{valor}} recebidos e {{juros}} de juros.", "Antes de decidir, confira os riscos e as limitações.")
            ),
            listOf("parcela", "juros", "total")
        )
        "SAC × Price" -> RoteiroProduto(
            listOf(
                conta("parcela", "Parcela Price", mes, CampoConferencia.PARCELA_PRICE, "parcela fixa sobre valor, taxa ao mês e prazo"),
                conta("sacPrimeira", "Primeira parcela SAC", mes, CampoConferencia.SAC_PRIMEIRA, "valor ÷ prazo + valor × taxa"),
                conta("sacUltima", "Última parcela SAC", mes, CampoConferencia.SAC_ULTIMA, "valor ÷ prazo × (1 + taxa)"),
                conta("jurosPrice", "Juros na Price", real, CampoConferencia.JUROS_PRICE, "total Price − valor"),
                conta("jurosSac", "Juros na SAC", real, CampoConferencia.JUROS_SAC, "total SAC − valor"),
                conta("totalPrice", "Total na Price", real, CampoConferencia.TOTAL_PRICE, "parcela Price × prazo"),
                conta("totalSac", "Total na SAC", real, CampoConferencia.TOTAL_SAC, "soma das parcelas da SAC")
            ),
            listOf(
                Capitulo("price", "Price", "{{valor}} em {{prazo}} a {{taxa}}: todas as parcelas são de {{parcela}}.", listOf("valor", "prazo", "taxa"), listOf("parcela", "jurosPrice")),
                Capitulo(
                    "sac",
                    "SAC",
                    "Começa em {{sacPrimeira}} e termina em {{sacUltima}}.",
                    listOf("prazo", "taxa"),
                    listOf("sacPrimeira", "sacUltima", "jurosSac"),
                    grafico("parcelas", "Parcelas nos dois sistemas", mes, "parcela" to "Price", "sacPrimeira" to "SAC, primeira", "sacUltima" to "SAC, última")
                ),
                Capitulo("total", "Total", "Na Price, {{totalPrice}}; na SAC, {{totalSac}}.", emptyList(), listOf("totalPrice", "totalSac"), grafico("totais", "Total pago", real, "totalPrice" to "Price", "totalSac" to "SAC"))
            ),
            listOf(
                RoteiroSecao("price", "Quanto pesa a parcela fixa?", "parcela", "Mesma parcela de {{parcela}} durante {{prazo}}.", "Agora veja a parcela que diminui."),
                RoteiroSecao("sac", "Quanto pesa o começo da SAC?", "sacPrimeira", "De {{sacPrimeira}} até {{sacUltima}}.", "Com as parcelas conhecidas, compare o total."),
                RoteiroSecao("total", "Quanto se paga em cada um?", "totalPrice", "Price {{totalPrice}} e SAC {{totalSac}}.", "Antes de decidir, confira os riscos e as limitações.")
            ),
            listOf("parcela", "sacPrimeira", "jurosPrice", "jurosSac", "totalPrice", "totalSac")
        )
        "Antecipação" -> RoteiroProduto(
            listOf(
                conta("liquido", "Valor líquido", real, CampoConferencia.LIQUIDO, "valor × (1 − taxa ao mês × meses)"),
                conta("desconto", "Desconto", real, CampoConferencia.DESCONTO, "valor × taxa ao mês × meses")
            ),
            listOf(
                Capitulo("liquido", "Valor líquido", "De {{valor}} a receber em {{prazo}}, entram {{liquido}}.", listOf("valor", "prazo"), listOf("liquido", "valor")),
                Capitulo("desconto", "Desconto", "A {{taxa}}, o desconto é de {{desconto}}.", listOf("taxa", "prazo"), listOf("desconto", "taxa"), grafico("composicao", "Líquido e desconto", real, "liquido" to "Líquido", "desconto" to "Desconto"))
            ),
            listOf(
                RoteiroSecao("liquido", "Quanto entra no caixa?", "liquido", "{{liquido}} agora, em vez de {{valor}} em {{prazo}}.", "Veja quanto custa receber antes."),
                RoteiroSecao("desconto", "Quanto custa antecipar?", "desconto", "São {{desconto}} de desconto sobre {{valor}}.", "Antes de decidir, confira os riscos e as limitações.")
            ),
            listOf("desconto")
        )
        else -> null
    }
}

private fun fonteDaConta(o: JSONObject) = "conta feita pelo app; referência citada no explicador: ${o.optString("fonte").trim()}"

private fun modeloDoExplicador(aprovado: JSONObject): ModeloCapitulos? {
    val produto = aprovado.optString("produto")
    val roteiro = roteiroDe(produto, fonteDaConta(aprovado)) ?: return null
    val consorcio = produto == "Consórcio"
    val controles = listOfNotNull(
        controle(aprovado, "valor", if (consorcio) "Crédito" else "Valor", UnidadeCapitulo.REAL, "100"),
        controle(aprovado, "prazo", "Prazo", UnidadeCapitulo.MESES, "1"),
        controle(aprovado, "taxa", if (consorcio) "Administração total" else "Taxa ao mês", if (consorcio) UnidadeCapitulo.PERCENTUAL else UnidadeCapitulo.PERCENTUAL_MES, "0.01"),
        if (consorcio) controle(aprovado, "reserva", "Reserva", UnidadeCapitulo.PERCENTUAL, "0.1") else null,
        if (consorcio) controle(aprovado, "lance", "Lance", UnidadeCapitulo.PERCENTUAL, "1") else null
    )
    if (controles.size != if (consorcio) 5 else 3) return null
    return ModeloCapitulos(controles, roteiro.resultados, roteiro.capitulos)
}

/** Estado dos capítulos com os valores que estão na tela. Null quando não há capítulos ou algum valor não serve. */
fun estadoDosCapitulos(f: Ficha, dados: String): EstadoCapitulos? {
    if (!temCapitulos(f)) return null
    return runCatching {
        val atuais = JSONObject(dados)
        val modelo = modeloDoExplicador(JSONObject(f.dadosDoLeitor())) ?: return null
        modelo.controles.fold(modelo.inicial()) { estado, c ->
            when (val e = estado.definir(c.id, decimal(atuais, c.id) ?: return null)) {
                is Edicao.Aplicada -> e.estado
                is Edicao.Negada -> return null
            }
        }
    }.getOrNull()
}

/** Exploração equivalente ao estado editado. Fórmula e aprovado não mudam ([explorar]). */
fun exploracaoDosCapitulos(f: Ficha, estado: EstadoCapitulos): String = explorar(
    f.dadosDoLeitor(),
    estado.valores.filterKeys { it in CONTROLES_DO_EXPLICADOR }.mapValues { it.value.toDouble() }
)

/** Prazo atual e um vizinho de cada lado: um ano, meio ano ou um mês, conforme o tamanho do prazo. */
internal fun prazosVizinhos(estado: EstadoCapitulos): List<Int> {
    val c = estado.modelo.controlePorId.getValue("prazo")
    val atual = estado.valores.getValue("prazo").intValueExact()
    val passo = if (atual > 24) {
        12
    } else if (atual > 6) {
        6
    } else {
        1
    }
    return listOf(atual - passo, atual, atual + passo).filter { it >= maxOf(1, c.minimo.toInt()) && it <= c.maximo.toInt() }
}

/** Chave dupla em texto livre viraria marcador do roteiro. */
private fun semMarcador(s: String) = s.replace(Regex("\\{+"), "{")

/** Valores mudados em um só prazo comparado: id do cenário → controle → texto digitado. */
typealias EdicoesDeCenario = Map<String, Map<String, String>>

/** Prazo atual e vizinhos, com [edicoes] aplicadas só no próprio cenário. Edição que não serve é ignorada. */
fun cenariosDaComparacao(estado: EstadoCapitulos, edicoes: EdicoesDeCenario = emptyMap()): Comparador {
    val base = cenariosDePrazo(estado, prazosVizinhos(estado))
    return base.cenarios.fold(base) { comparador, cenario ->
        edicoes[cenario.id].orEmpty().entries.fold(comparador) { c, (controle, texto) ->
            (c.definirTexto(cenario.id, controle, texto) as? EdicaoComparador.Aplicada)?.comparador ?: c
        }
    }
}

private fun roteiroDosCapitulos(f: Ficha, estado: EstadoCapitulos): RoteiroNarrativa {
    val o = JSONObject(f.dadosDoLeitor())
    val base = requireNotNull(roteiroDe(f.produto, fonteDaConta(o))) { "Produto sem capítulos" }
    // Premissa não confirmada e valor explorado continuam marcados aqui (M26).
    val marcadas = linhasDeOrigem(f, f.copy(dados = exploracaoDosCapitulos(f, estado)))
        .filter { it.rotulo == OrigemNumero.NAO_CONFIRMADA.rotulo || (it.rotulo.startsWith("Hipótese") && "Recalculado" !in it.detalhe) }
        .map { semMarcador(it.completa) }
    return RoteiroNarrativa(
        base.secoes,
        base.custos,
        listOf(semMarcador(o.getString("risco"))),
        listOf("Simulação sem impostos, seguros e tarifas que não aparecem na memória de cálculo.") + marcadas
    )
}

/** A mesma narrativa que a página mostra em [formato]. */
fun narrativaDosCapitulos(f: Ficha, estado: EstadoCapitulos, formato: FormatoNarrativa): VersaoNarrativa = gerarNarrativa(estado, roteiroDosCapitulos(f, estado), formato)

/** Página dos capítulos com os valores que estão na tela. [posicao] vem de [posicaoDosCapitulos]. */
fun htmlDosCapitulos(f: Ficha, estado: EstadoCapitulos, posicao: String?, escuro: Boolean, edicoes: EdicoesDeCenario = emptyMap()): String {
    val prazos = prazosVizinhos(estado)
    val atual = estado.valores.getValue("prazo").intValueExact()
    return htmlLeitorCapitulos(
        estado,
        roteiroDosCapitulos(f, estado),
        "${f.produto} · ${f.cliente}",
        PosicaoLeitor.reabrir(posicao, estado.modelo, prazos, atual),
        cenarios = cenariosDaComparacao(estado, edicoes),
        escuro = escuro
    )
}

/** Formato narrativo ativo na posição salva dos capítulos (padrão: Infográfico). */
internal fun formatoAtivoDosCapitulos(estado: EstadoCapitulos, posicao: String?): FormatoNarrativa {
    val nome = PosicaoLeitor.reabrir(posicao, estado.modelo).formato.uppercase()
    return FormatoNarrativa.entries.firstOrNull { it.name == nome } ?: FormatoNarrativa.INFOGRAFICO
}

/** Posição de leitura dentro do que a página devolve. Null quando não é um documento de capítulos. */
fun posicaoDosCapitulos(capturado: String?): String? = runCatching {
    val o = JSONObject(org.json.JSONArray("[$capturado]").getString(0))
    PosicaoLeitor(o.getString("capitulo"), o.getString("formato"), o.getString("cenario"), o.getInt("passo")).paraJson()
}.getOrNull()
