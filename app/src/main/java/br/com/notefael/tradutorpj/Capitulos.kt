package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import org.json.JSONObject

/*
 * M37 · Estado único dos capítulos. Kotlin puro: sem tela, sem rede, sem relógio.
 *
 * O modelo (controles, derivados, capítulos) é fixo e validado na montagem. O estado é imutável: só valores
 * e capítulo atual. Números, textos, gráficos e memória saem da mesma leitura, então não há como uma vista
 * ficar em outro cenário. Valor fora do limite é recusado com motivo, nunca ajustado.
 */

const val VERSAO_ESTADO_CAPITULOS = 1

private val ID_CAPITULO = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")
private val MARCADOR = Regex("\\{\\{\\s*([^{}]*?)\\s*\\}\\}")
private val PT_BR = Locale.forLanguageTag("pt-BR")

/** UnidadeCapitulo explícita. Só unidades da mesma [grandeza] são comparáveis (M39.3). */
enum class UnidadeCapitulo(val simbolo: String, val grandeza: String, val periodo: BaseTaxa? = null) {
    REAL("R$", "dinheiro"),
    REAL_MES("R$/mês", "dinheiro por período", BaseTaxa.MENSAL),
    REAL_ANO("R$/ano", "dinheiro por período", BaseTaxa.ANUAL),
    PERCENTUAL("%", "percentual"),
    PERCENTUAL_MES("% a.m.", "taxa", BaseTaxa.MENSAL),
    PERCENTUAL_ANO("% a.a.", "taxa", BaseTaxa.ANUAL),
    MESES("meses", "tempo"),
    KWH_MES("kWh/mês", "energia", BaseTaxa.MENSAL),
    KWH_ANO("kWh/ano", "energia", BaseTaxa.ANUAL),
    REAL_KWH("R$/kWh", "tarifa");

    fun formatar(valor: BigDecimal, casas: Int): String {
        val mascara = if (casas == 0) "#,##0" else "#,##0." + "0".repeat(casas)
        val numero = DecimalFormat(mascara, DecimalFormatSymbols(PT_BR))
            .apply { roundingMode = RoundingMode.HALF_UP }
            .format(valor)
        return when (this) {
            REAL -> "R$ $numero"
            REAL_MES -> "R$ $numero/mês"
            REAL_ANO -> "R$ $numero/ano"
            REAL_KWH -> "R$ $numero/kWh"
            PERCENTUAL -> "$numero%"
            MESES -> if (valor.compareTo(BigDecimal.ONE) == 0) "1 mês" else "$numero $simbolo"
            else -> "$numero $simbolo"
        }
    }
}

/** Entrada editável. [passo] serve ao controle deslizante; a edição numérica aceita qualquer valor com até [casas] decimais. */
data class ControleCapitulo(
    val id: String,
    val rotulo: String,
    val unidade: UnidadeCapitulo,
    val minimo: BigDecimal,
    val maximo: BigDecimal,
    val inicial: BigDecimal,
    val casas: Int = 2,
    val passo: BigDecimal = BigDecimal.ONE
) {
    init {
        require(ID_CAPITULO.matches(id)) { "Identificador de controle inválido: $id" }
        require(casas in 0..6) { "Controle $id: casas decimais inválidas" }
        require(passo.signum() > 0) { "Controle $id: passo deve ser positivo" }
        require(minimo <= inicial && inicial <= maximo) { "Controle $id: valor inicial fora dos limites" }
        require(listOf(minimo, maximo, inicial).all { it.stripTrailingZeros().scale() <= casas }) {
            "Controle $id: limite ou valor inicial com mais de $casas casas decimais"
        }
    }

    fun formatar(valor: BigDecimal): String = unidade.formatar(valor, casas)

    /** Motivo da recusa, ou null quando o valor serve. */
    fun recusa(valor: BigDecimal): String? = when {
        valor < minimo || valor > maximo ->
            "$rotulo: ${formatarBruto(valor)} está fora do limite de ${formatar(minimo)} a ${formatar(maximo)}."
        valor.stripTrailingZeros().scale() > casas ->
            "$rotulo: use no máximo $casas casas decimais em ${unidade.simbolo}."
        else -> null
    }

    /** Sem arredondar: a recusa mostra o que foi digitado. */
    private fun formatarBruto(valor: BigDecimal) = unidade.formatar(valor, maxOf(casas, valor.stripTrailingZeros().scale()))

    internal fun normalizar(valor: BigDecimal): BigDecimal = valor.setScale(casas)
}

/**
 * Valor calculado. [usa] declara as dependências: [calcular] só recebe esses ids. Retornar null significa
 * indefinido (ex.: divisão por zero), que aparece como "indefinido" e nunca como número.
 */
class Derivado(
    val id: String,
    val rotulo: String,
    val unidade: UnidadeCapitulo,
    val usa: Set<String>,
    val formula: String,
    val fonte: String,
    val casas: Int = 2,
    val calcular: (Map<String, BigDecimal>) -> BigDecimal?
) {
    init {
        require(ID_CAPITULO.matches(id)) { "Identificador de resultado inválido: $id" }
        require(casas in 0..6) { "Resultado $id: casas decimais inválidas" }
        require(formula.isNotBlank()) { "Resultado $id sem fórmula" }
        require(fonte.isNotBlank()) { "Resultado $id sem fonte (D15)" }
    }

    companion object {
        private val NOME = Regex("[A-Za-z][A-Za-z0-9_]*(?!\\s*\\(|[A-Za-z0-9_])")

        /**
         * Fórmula textual do catálogo fechado de [Expressao]. As dependências saem do próprio texto.
         * A conta é em ponto flutuante; para dinheiro contratual use [calcular] em BigDecimal.
         */
        fun deFormula(id: String, rotulo: String, unidade: UnidadeCapitulo, formula: String, fonte: String, casas: Int = 2): Derivado {
            val usa = NOME.findAll(formula).map { it.value }.toSet()
            val compilada = Expressao.compilar(formula, usa)
            return Derivado(id, rotulo, unidade, usa, formula, fonte, casas) { v ->
                val r = compilada.avaliar(v.mapValues { it.value.toDouble() })
                if (r.isFinite()) BigDecimal.valueOf(r) else null
            }
        }
    }
}

/** Traço distinto por série, além da cor (M39.3). */
enum class TracoSerie(val descricao: String) {
    CONTINUO("linha contínua"),
    TRACEJADO("linha tracejada"),
    PONTILHADO("linha pontilhada"),
    TRACO_PONTO("linha traço e ponto")
}

data class SerieGrafico(val idValor: String, val rotulo: String)

/** Todas as séries são convertidas para [unidade]; a conversão fica registrada. */
data class GraficoCapitulo(val id: String, val titulo: String, val unidade: UnidadeCapitulo, val series: List<SerieGrafico>)

/** [texto] aceita marcadores {{id}} de controle ou resultado. */
data class Capitulo(
    val id: String,
    val titulo: String,
    val texto: String,
    val controles: List<String> = emptyList(),
    val indicadores: List<String> = emptyList(),
    val graficos: List<GraficoCapitulo> = emptyList()
)

data class ConversaoBase(val valor: BigDecimal, val registro: String?)

/** Converte entre bases mensal e anual da mesma grandeza. Null quando as unidades são incompatíveis. */
fun normalizarBase(valor: BigDecimal, de: UnidadeCapitulo, para: UnidadeCapitulo): ConversaoBase? {
    if (de == para) return ConversaoBase(valor, null)
    val origem = de.periodo ?: return null
    val destino = para.periodo ?: return null
    if (de.grandeza != para.grandeza) return null
    return if (de.grandeza == "taxa") {
        if (valor <= BigDecimal(-100)) return null
        ConversaoBase(
            converterTaxaComposta(valor, origem, destino),
            "${de.simbolo} → ${para.simbolo} por capitalização composta (12 meses)"
        )
    } else {
        val doze = BigDecimal(12)
        if (origem == BaseTaxa.MENSAL) {
            ConversaoBase(valor.multiply(doze), "${de.simbolo} → ${para.simbolo}: multiplicado por 12")
        } else {
            ConversaoBase(valor.divide(doze, MathContext.DECIMAL128), "${de.simbolo} → ${para.simbolo}: dividido por 12")
        }
    }
}

/** Modelo validado na montagem: ids únicos, dependências existentes, sem ciclos, referências resolvidas. */
class ModeloCapitulos(
    val controles: List<ControleCapitulo>,
    val derivados: List<Derivado>,
    val capitulos: List<Capitulo>
) {
    val controlePorId: Map<String, ControleCapitulo> = controles.associateBy { it.id }
    val derivadoPorId: Map<String, Derivado> = derivados.associateBy { it.id }
    internal val ordem: List<Derivado>

    init {
        require(controles.isNotEmpty()) { "Modelo sem controles" }
        require(capitulos.isNotEmpty()) { "Modelo sem capítulos" }
        val ids = controles.map { it.id } + derivados.map { it.id }
        exigirUnicos(ids, "Identificador de valor")
        exigirUnicos(capitulos.map { it.id }, "Identificador de capítulo")
        exigirUnicos(capitulos.flatMap { c -> c.graficos.map { it.id } }, "Identificador de gráfico")
        val conhecidos = ids.toSet()
        for (d in derivados) {
            for (dep in d.usa) {
                require(dep in conhecidos) { "Resultado '${d.id}' depende de '$dep', que não existe" }
            }
        }
        ordem = ordenar()
        for (c in capitulos) {
            require(ID_CAPITULO.matches(c.id)) { "Identificador de capítulo inválido: ${c.id}" }
            for (id in c.controles) require(id in controlePorId) { "Capítulo '${c.id}' usa o controle '$id', que não existe" }
            for (id in c.indicadores) require(id in conhecidos) { "Capítulo '${c.id}' mostra '$id', que não existe" }
            for (m in MARCADOR.findAll(c.texto)) {
                val id = m.groupValues[1]
                require(id in conhecidos) { "Capítulo '${c.id}' cita '{{$id}}' no texto, que não existe" }
            }
            for (g in c.graficos) {
                require(g.series.size in 1..TracoSerie.entries.size) { "Gráfico '${g.id}': use de 1 a ${TracoSerie.entries.size} séries" }
                for (s in g.series) {
                    require(s.idValor in conhecidos) { "Gráfico '${g.id}' usa '${s.idValor}', que não existe" }
                    require(normalizarBase(BigDecimal.ZERO, unidadeDe(s.idValor), g.unidade) != null) {
                        "Gráfico '${g.id}': '${s.idValor}' em ${unidadeDe(s.idValor).simbolo} é incompatível com ${g.unidade.simbolo}"
                    }
                }
            }
        }
    }

    fun unidadeDe(id: String): UnidadeCapitulo = controlePorId[id]?.unidade ?: derivadoPorId.getValue(id).unidade

    fun rotuloDe(id: String): String = controlePorId[id]?.rotulo ?: derivadoPorId.getValue(id).rotulo

    fun inicial(): EstadoCapitulos = EstadoCapitulos(this, controles.associate { it.id to it.normalizar(it.inicial) }, capitulos.first().id)

    private fun exigirUnicos(ids: List<String>, nome: String) {
        val repetido = ids.groupingBy { it }.eachCount().entries.firstOrNull { it.value > 1 }?.key
        require(repetido == null) { "$nome duplicado: $repetido" }
    }

    private fun ordenar(): List<Derivado> {
        val pronto = LinkedHashMap<String, Derivado>()
        val caminho = mutableListOf<String>()
        fun visitar(d: Derivado) {
            if (d.id in pronto) return
            val volta = caminho.indexOf(d.id)
            require(volta < 0) {
                "Dependência circular: " + (caminho.drop(volta) + d.id).joinToString(" → ")
            }
            caminho += d.id
            d.usa.sorted().forEach { dep -> derivadoPorId[dep]?.let(::visitar) }
            caminho.removeAt(caminho.lastIndex)
            pronto[d.id] = d
        }
        derivados.forEach(::visitar)
        return pronto.values.toList()
    }
}

sealed class Edicao {
    data class Aplicada(val estado: EstadoCapitulos) : Edicao()
    data class Negada(val motivo: String) : Edicao()
}

/** [valor] null significa indefinido. */
data class ValorCapitulo(
    val id: String,
    val rotulo: String,
    val unidade: UnidadeCapitulo,
    val valor: BigDecimal?,
    val texto: String
)

data class SerieLida(
    val rotulo: String,
    val traco: TracoSerie,
    val valor: BigDecimal?,
    val textoAlternativo: String,
    val conversao: String?
)

data class GraficoLido(val id: String, val titulo: String, val unidade: UnidadeCapitulo, val series: List<SerieLida>) {
    val textoAlternativo: String = "$titulo. " + series.joinToString(" ") { it.textoAlternativo }
}

data class CapituloLido(
    val id: String,
    val titulo: String,
    val texto: String,
    val indicadores: List<ValorCapitulo>,
    val graficos: List<GraficoLido>
)

/** Retrato de um único cenário. [memoria] traz fórmula, entradas usadas, resultado e fonte (D15). */
data class LeituraCapitulos(
    val valores: Map<String, ValorCapitulo>,
    val capitulos: List<CapituloLido>,
    val memoria: Map<String, String>
)

data class EstadoCapitulos(
    val modelo: ModeloCapitulos,
    val valores: Map<String, BigDecimal>,
    val capituloAtual: String
) {
    val leitura: LeituraCapitulos by lazy { ler() }

    val capitulo: CapituloLido get() = leitura.capitulos.first { it.id == capituloAtual }

    fun alterado(id: String): Boolean = valores.getValue(id).compareTo(modelo.controlePorId.getValue(id).inicial) != 0

    fun definir(id: String, valor: BigDecimal): Edicao {
        val controle = modelo.controlePorId[id] ?: return Edicao.Negada("Controle desconhecido: $id")
        controle.recusa(valor)?.let { return Edicao.Negada(it) }
        return Edicao.Aplicada(copy(valores = valores + (id to controle.normalizar(valor))))
    }

    /** Edição numérica digitada: aceita "1.234,56", "1234,56" ou "1234.56". Ponto em grupos de três é milhar. */
    fun definirTexto(id: String, texto: String): Edicao {
        val controle = modelo.controlePorId[id] ?: return Edicao.Negada("Controle desconhecido: $id")
        val limpo = texto.trim()
        val milhar = Regex("-?[1-9]\\d{0,2}(\\.\\d{3})+(,\\d+)?")
        val normal = if (milhar.matches(limpo)) limpo.replace(".", "") else limpo
        val valor = lerDecimal(normal)
            ?: return Edicao.Negada("${controle.rotulo}: digite um número em ${controle.unidade.simbolo}.")
        return definir(id, valor)
    }

    fun restaurar(id: String): Edicao {
        val controle = modelo.controlePorId[id] ?: return Edicao.Negada("Controle desconhecido: $id")
        return definir(id, controle.inicial)
    }

    /** Volta todos os valores ao início, sem mudar o capítulo. */
    fun restaurarCenario(): EstadoCapitulos = copy(valores = modelo.inicial().valores)

    fun irPara(idCapitulo: String): EstadoCapitulos {
        require(modelo.capitulos.any { it.id == idCapitulo }) { "Capítulo desconhecido: $idCapitulo" }
        return copy(capituloAtual = idCapitulo)
    }

    fun avancar(): EstadoCapitulos = deslocar(1)

    fun voltar(): EstadoCapitulos = deslocar(-1)

    /** Parado nas pontas. */
    private fun deslocar(passos: Int): EstadoCapitulos {
        val i = modelo.capitulos.indexOfFirst { it.id == capituloAtual }
        return copy(capituloAtual = modelo.capitulos[(i + passos).coerceIn(0, modelo.capitulos.lastIndex)].id)
    }

    fun paraJson(): String {
        val v = JSONObject()
        modelo.controles.forEach { v.put(it.id, valores.getValue(it.id).toPlainString()) }
        return JSONObject()
            .put("versao", VERSAO_ESTADO_CAPITULOS)
            .put("capitulo", capituloAtual)
            .put("valores", v)
            .toString()
    }

    private fun ler(): LeituraCapitulos {
        val calculados = HashMap<String, BigDecimal>(valores)
        for (d in modelo.ordem) {
            if (!calculados.keys.containsAll(d.usa)) continue // dependência indefinida propaga
            val bruto = d.calcular(d.usa.associateWith { calculados.getValue(it) }) ?: continue
            calculados[d.id] = bruto.setScale(d.casas, RoundingMode.HALF_UP)
        }
        val lidos = LinkedHashMap<String, ValorCapitulo>()
        for (c in modelo.controles) {
            val v = valores.getValue(c.id)
            lidos[c.id] = ValorCapitulo(c.id, c.rotulo, c.unidade, v, c.formatar(v))
        }
        for (d in modelo.derivados) {
            val v = calculados[d.id]
            lidos[d.id] = ValorCapitulo(d.id, d.rotulo, d.unidade, v, v?.let { d.unidade.formatar(it, d.casas) } ?: "indefinido")
        }
        val capitulos = modelo.capitulos.map { c ->
            CapituloLido(
                c.id,
                c.titulo,
                MARCADOR.replace(c.texto) { lidos.getValue(it.groupValues[1]).texto },
                c.indicadores.map { lidos.getValue(it) },
                c.graficos.map { g -> lerGrafico(g, lidos) }
            )
        }
        val memoria = modelo.derivados.associate { d ->
            val entradas = d.usa.sorted().joinToString("; ") { "${modelo.rotuloDe(it)} = ${lidos.getValue(it).texto}" }
            d.id to "${d.rotulo}: ${d.formula}. Com $entradas. Resultado: ${lidos.getValue(d.id).texto}. Fonte: ${d.fonte}"
        }
        return LeituraCapitulos(lidos, capitulos, memoria)
    }

    private fun lerGrafico(g: GraficoCapitulo, lidos: Map<String, ValorCapitulo>) = GraficoLido(
        g.id,
        g.titulo,
        g.unidade,
        g.series.mapIndexed { i, s ->
            val origem = lidos.getValue(s.idValor)
            val convertido = origem.valor?.let { normalizarBase(it, origem.unidade, g.unidade) }
            val traco = TracoSerie.entries[i]
            val texto = convertido?.let { g.unidade.formatar(it.valor, 2) } ?: "indefinido"
            val nota = convertido?.registro?.let { " Base: $it." } ?: ""
            SerieLida(s.rotulo, traco, convertido?.valor, "${s.rotulo} (${traco.descricao}): $texto.$nota", convertido?.registro)
        }
    )

    companion object {
        /** Reabre o estado salvo. Recusa versão, capítulo, controle ou valor que o modelo não aceite. */
        fun reabrir(modelo: ModeloCapitulos, json: String): EstadoCapitulos {
            val o = JSONObject(json)
            require(o.getInt("versao") == VERSAO_ESTADO_CAPITULOS) { "Versão de estado não suportada" }
            val v = o.getJSONObject("valores")
            require(v.keys().asSequence().toSet() == modelo.controlePorId.keys) { "Os controles salvos não são os deste modelo" }
            var estado = modelo.inicial().irPara(o.getString("capitulo"))
            for (c in modelo.controles) {
                val valor = lerDecimal(v.getString(c.id)) ?: throw IllegalArgumentException("Valor salvo inválido: ${c.id}")
                estado = when (val e = estado.definir(c.id, valor)) {
                    is Edicao.Aplicada -> e.estado
                    is Edicao.Negada -> throw IllegalArgumentException(e.motivo)
                }
            }
            return estado
        }
    }
}

/** Caso solar fictício (M37.4). Parcela e juros vêm do recálculo independente de [conferir]. */
object CasoSolar {
    private const val FONTE = "Exemplo fictício, sem instituição (dados de demonstração)"

    fun modelo(): ModeloCapitulos {
        fun price(id: String, rotulo: String, unidade: UnidadeCapitulo, campo: CampoConferencia) = Derivado(
            id,
            rotulo,
            unidade,
            setOf("investimento", "prazo", "taxa"),
            "${campo.rotulo} sobre investimento, taxa ao mês e prazo",
            FONTE
        ) { v ->
            conferir(
                EntradaConferencia("Capital de giro", v.getValue("investimento"), v.getValue("prazo").intValueExact(), v.getValue("taxa"))
            ).itens.firstOrNull { it.campo == campo }?.exato
        }
        fun n(texto: String) = BigDecimal(texto)
        return ModeloCapitulos(
            controles = listOf(
                ControleCapitulo("investimento", "Investimento", UnidadeCapitulo.REAL, n("1000"), n("500000"), n("30000"), passo = n("500")),
                ControleCapitulo("consumo", "Consumo", UnidadeCapitulo.KWH_MES, n("100"), n("20000"), n("900"), casas = 0, passo = n("50")),
                ControleCapitulo("tarifa", "Tarifa de energia", UnidadeCapitulo.REAL_KWH, n("0.10"), n("5"), n("0.95"), passo = n("0.05")),
                ControleCapitulo("taxa", "Taxa de juros", UnidadeCapitulo.PERCENTUAL_MES, n("0"), n("10"), n("1.50"), passo = n("0.05")),
                ControleCapitulo("prazo", "Prazo", UnidadeCapitulo.MESES, n("12"), n("120"), n("48"), casas = 0, passo = n("12"))
            ),
            derivados = listOf(
                price("parcela", "Parcela", UnidadeCapitulo.REAL_MES, CampoConferencia.PARCELA_GIRO),
                price("custoTotal", "Custo total financiado", UnidadeCapitulo.REAL, CampoConferencia.TOTAL_GIRO),
                price("juros", "Juros totais", UnidadeCapitulo.REAL, CampoConferencia.JUROS_GIRO),
                Derivado("economia", "Despesa de energia evitada", UnidadeCapitulo.REAL_MES, setOf("consumo", "tarifa"), "consumo × tarifa", FONTE) {
                    it.getValue("consumo").multiply(it.getValue("tarifa"))
                },
                Derivado("saldo", "Saldo mensal", UnidadeCapitulo.REAL_MES, setOf("economia", "parcela"), "despesa evitada − parcela", FONTE) {
                    it.getValue("economia").subtract(it.getValue("parcela"))
                },
                Derivado("retorno", "Retorno simples", UnidadeCapitulo.MESES, setOf("custoTotal", "economia"), "custo total ÷ despesa evitada", FONTE, casas = 1) {
                    if (it.getValue("economia").signum() == 0) {
                        null
                    } else {
                        it.getValue("custoTotal").divide(it.getValue("economia"), MathContext.DECIMAL128)
                    }
                }
            ),
            capitulos = listOf(
                Capitulo(
                    "parcela",
                    "Quanto pesa por mês",
                    "Investimento de {{investimento}} em {{prazo}} a {{taxa}}: parcela de {{parcela}}.",
                    controles = listOf("investimento", "prazo", "taxa"),
                    indicadores = listOf("parcela", "juros", "custoTotal")
                ),
                Capitulo(
                    "despesas",
                    "O que deixa de ser pago",
                    "Com consumo de {{consumo}} a {{tarifa}}, a despesa evitada é de {{economia}} e o saldo, {{saldo}}.",
                    controles = listOf("consumo", "tarifa"),
                    indicadores = listOf("economia", "parcela", "saldo"),
                    graficos = listOf(
                        GraficoCapitulo(
                            "mensal",
                            "Parcela e despesa evitada por mês",
                            UnidadeCapitulo.REAL_MES,
                            listOf(SerieGrafico("parcela", "Parcela"), SerieGrafico("economia", "Despesa evitada"))
                        )
                    )
                ),
                Capitulo(
                    "retorno",
                    "Retorno e resumo",
                    "Custo total de {{custoTotal}}, retorno simples em {{retorno}}; prazo de {{prazo}}, parcela de {{parcela}}.",
                    indicadores = listOf("retorno", "custoTotal", "saldo")
                )
            )
        )
    }
}
