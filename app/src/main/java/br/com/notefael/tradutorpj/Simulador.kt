package br.com.notefael.tradutorpj

import java.math.BigDecimal

/*
 * M39 · Simulador, painel de indicadores e comparador sobre o mesmo conjunto de entradas. Kotlin puro.
 * Cada cenário é um EstadoCapitulos (M37); as três vistas só leem a leitura dele.
 */

const val MAXIMO_CENARIOS = 4
private const val SUFIXO_EDITADO = " (editado)"

/** O que a tela precisa para slider e campo numérico. */
data class CampoNumerico(
    val id: String,
    val rotulo: String,
    val unidade: UnidadeCapitulo,
    val valor: BigDecimal,
    val texto: String,
    val minimo: BigDecimal,
    val maximo: BigDecimal,
    val passo: BigDecimal,
    val casas: Int,
    val limites: String,
    val alterado: Boolean
)

data class CenarioSimulado(val id: String, val rotulo: String, val estado: EstadoCapitulos, val editado: Boolean = false)

data class LinhaComparacao(val id: String, val rotulo: String, val unidade: UnidadeCapitulo, val porCenario: Map<String, ValorCapitulo>) {
    /** Algum cenário sem valor: a linha não sustenta comparação. */
    val completa: Boolean get() = porCenario.values.all { it.valor != null }
}

data class PontoComparado(val idValor: String, val rotulo: String, val valor: BigDecimal?)

data class SerieComparada(
    val idCenario: String,
    val rotulo: String,
    val traco: TracoSerie,
    val pontos: List<PontoComparado>,
    val textoAlternativo: String
)

sealed class EdicaoComparador {
    data class Aplicada(val comparador: Comparador) : EdicaoComparador()
    data class Negada(val motivo: String) : EdicaoComparador()
}

data class Comparador(val cenarios: List<CenarioSimulado>) {
    init {
        require(cenarios.size in 1..MAXIMO_CENARIOS) { "Use de 1 a $MAXIMO_CENARIOS cenários" }
        require(cenarios.map { it.id }.toSet().size == cenarios.size) { "Cenário duplicado" }
        require(cenarios.all { it.estado.modelo === cenarios.first().estado.modelo }) { "Cenários de modelos diferentes não são comparáveis" }
    }

    val modelo: ModeloCapitulos get() = cenarios.first().estado.modelo

    fun cenario(id: String): CenarioSimulado = cenarios.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Cenário desconhecido: $id")

    /** Vista simulador. */
    fun simulador(idCenario: String): List<CampoNumerico> {
        val estado = cenario(idCenario).estado
        return modelo.controles.map {
            val v = estado.valores.getValue(it.id)
            CampoNumerico(
                it.id, it.rotulo, it.unidade, v, it.formatar(v), it.minimo, it.maximo, it.passo, it.casas,
                "De ${it.formatar(it.minimo)} a ${it.formatar(it.maximo)}", estado.alterado(it.id)
            )
        }
    }

    /** Vista painel: os resultados do cenário. */
    fun painel(idCenario: String): List<ValorCapitulo> {
        val leitura = cenario(idCenario).estado.leitura
        return modelo.derivados.map { leitura.valores.getValue(it.id) }
    }

    /** Vista comparador: controles e resultados, um valor por cenário. */
    fun tabela(): List<LinhaComparacao> = (modelo.controles.map { it.id } + modelo.derivados.map { it.id }).map { id ->
        LinhaComparacao(id, modelo.rotuloDe(id), modelo.unidadeDe(id), cenarios.associate { it.id to it.estado.leitura.valores.getValue(id) })
    }

    /** Uma série por cenário, com traço e rótulo próprios. Os valores pedidos precisam ser da mesma grandeza. */
    fun grafico(ids: List<String>, base: UnidadeCapitulo): List<SerieComparada> {
        for (id in ids) {
            require(normalizarBase(BigDecimal.ZERO, modelo.unidadeDe(id), base) != null) {
                "'$id' em ${modelo.unidadeDe(id).simbolo} é incompatível com ${base.simbolo}"
            }
        }
        return cenarios.mapIndexed { i, c ->
            val notas = linkedSetOf<String>()
            val pontos = ids.map { id ->
                val lido = c.estado.leitura.valores.getValue(id)
                val convertido = lido.valor?.let { normalizarBase(it, lido.unidade, base) }
                convertido?.registro?.let { notas += it }
                PontoComparado(id, lido.rotulo, convertido?.valor)
            }
            val traco = TracoSerie.entries[i]
            val corpo = pontos.joinToString("; ") { p -> "${p.rotulo} ${p.valor?.let { base.formatar(it, 2) } ?: "indefinido"}" }
            val nota = if (notas.isEmpty()) "" else " Base: ${notas.joinToString("; ")}."
            SerieComparada(c.id, c.rotulo, traco, pontos, "${c.rotulo} (${traco.descricao}): $corpo.$nota")
        }
    }

    fun definirTexto(idCenario: String, idControle: String, texto: String): EdicaoComparador = aplicar(idCenario) { it.definirTexto(idControle, texto) }

    fun definir(idCenario: String, idControle: String, valor: BigDecimal): EdicaoComparador = aplicar(idCenario) { it.definir(idControle, valor) }

    fun restaurar(idCenario: String, idControle: String): EdicaoComparador = aplicar(idCenario) { it.restaurar(idControle) }

    /** Volta o cenário aos valores iniciais do modelo (não ao prazo com que foi criado no comparador). */
    fun restaurarCenario(idCenario: String): Comparador = trocar(idCenario, cenario(idCenario).estado.restaurarCenario())

    private fun aplicar(idCenario: String, acao: (EstadoCapitulos) -> Edicao): EdicaoComparador = when (val e = acao(cenario(idCenario).estado)) {
        is Edicao.Aplicada -> EdicaoComparador.Aplicada(trocar(idCenario, e.estado))
        is Edicao.Negada -> EdicaoComparador.Negada(e.motivo)
    }

    private fun trocar(idCenario: String, estado: EstadoCapitulos) = Comparador(cenarios.map { if (it.id == idCenario) editado(it, estado) else it })

    /** O rótulo leva "(editado)" em todas as vistas; o de [variando] acompanha o valor novo. */
    private fun editado(c: CenarioSimulado, estado: EstadoCapitulos): CenarioSimulado {
        val variado = modelo.controles.firstOrNull { c.id.startsWith("${it.id}-") }
        val base = variado?.let { estado.leitura.valores.getValue(it.id) }?.let { "${it.rotulo} ${it.texto}" } ?: c.rotulo.removeSuffix(SUFIXO_EDITADO)
        return c.copy(rotulo = base + SUFIXO_EDITADO, estado = estado, editado = true)
    }

    companion object {
        /** Cria um cenário por valor de [idControle], mantendo as demais entradas de [base]. */
        fun variando(base: EstadoCapitulos, idControle: String, valores: List<BigDecimal>): Comparador = Comparador(
            valores.map { valor ->
                val estado = when (val e = base.definir(idControle, valor)) {
                    is Edicao.Aplicada -> e.estado
                    is Edicao.Negada -> throw IllegalArgumentException(e.motivo)
                }
                val lido = estado.leitura.valores.getValue(idControle)
                CenarioSimulado("$idControle-${valor.toPlainString().replace('.', '_')}", "${lido.rotulo} ${lido.texto}", estado)
            }
        )
    }
}

/** Valor avulso a comparar; [valor] ou [unidade] nulos significam base ausente. */
data class ValorComparavel(val rotulo: String, val valor: BigDecimal?, val unidade: UnidadeCapitulo?)

data class ComparacaoBases(
    val completa: Boolean,
    /** Valores já na base pedida, apenas dos itens que puderam ser convertidos. */
    val convertidos: Map<String, BigDecimal>,
    val conversoes: List<String>,
    val avisos: List<String>,
    /** Só preenchidos quando a comparação é completa: nunca sugere vantagem com dado faltando. */
    val menor: String?,
    val diferenca: BigDecimal?
)

fun compararBases(itens: List<ValorComparavel>, base: UnidadeCapitulo): ComparacaoBases {
    val convertidos = LinkedHashMap<String, BigDecimal>()
    val conversoes = mutableListOf<String>()
    val avisos = mutableListOf<String>()
    for (item in itens) {
        if (item.valor == null || item.unidade == null) {
            avisos += "Comparação incompleta: ${item.rotulo} sem valor ou base informada."
            continue
        }
        val c = normalizarBase(item.valor, item.unidade, base)
        if (c == null) {
            avisos += "Comparação incompleta: ${item.rotulo} em ${item.unidade.simbolo} é incompatível com ${base.simbolo}."
            continue
        }
        convertidos[item.rotulo] = c.valor
        c.registro?.let { conversoes += "${item.rotulo}: $it" }
    }
    if (itens.size < 2) avisos += "Comparação incompleta: informe ao menos dois itens."
    val completa = avisos.isEmpty() && convertidos.size == itens.size
    val menorValor = convertidos.values.minOrNull()
    val empate = convertidos.values.count { menorValor != null && it.compareTo(menorValor) == 0 } > 1
    return ComparacaoBases(
        completa,
        convertidos,
        conversoes,
        avisos,
        menor = if (completa && !empate) convertidos.entries.first { it.value.compareTo(menorValor) == 0 }.key else null,
        diferenca = if (completa) convertidos.values.max().subtract(convertidos.values.min()) else null
    )
}
