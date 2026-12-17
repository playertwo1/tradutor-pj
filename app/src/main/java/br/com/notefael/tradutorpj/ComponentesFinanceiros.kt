package br.com.notefael.tradutorpj

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * M08 · Componentes financeiros inéditos (Kotlin puro).
 * Sem Android, rede, relógio do sistema ou JSON. Nada aqui executa código recebido: a fórmula de um resultado
 * é texto analisado por Expressao, que aceita números, operadores, parênteses, variáveis declaradas e o
 * catálogo fechado de funções.
 *
 * Integração (feita pelo coordenador, não aqui): PacoteHibrido.ler devolve o envelope; visual.controles vira
 * List<Controle>, visual.resultados vira List<Resultado>, visual.dadosIniciais vira constantes.
 * O Painel recalcula offline a cada definir(), sem chamar Ia.
 */

const val VERSAO_PROMPT_INEDITO = 4
const val VERSAO_MODELO_INEDITO = 2

private val IDENTIFICADOR_COMPONENTE = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")

/** Expressão aritmética fechada. Variáveis fora do conjunto declarado e funções fora do catálogo são recusadas na compilação. */
object Expressao {
    /** Nome da função → aridade. -1 significa dois ou mais argumentos. */
    val FUNCOES: Map<String, Int> = linkedMapOf("min" to -1, "max" to -1, "abs" to 1, "sqrt" to 1, "pow" to 2, "pmt" to 3)

    /** Descrição de cada função, usada na composição do pedido à IA. */
    val DESCRICOES: Map<String, String> = linkedMapOf(
        "min" to "menor entre dois ou mais valores",
        "max" to "maior entre dois ou mais valores",
        "abs" to "valor absoluto",
        "sqrt" to "raiz quadrada",
        "pow" to "potência: pow(base, expoente)",
        "pmt" to "prestação Price: pmt(valor, taxaMensalEmPercentual, prazoEmMesesInteiroMaiorQueZero)",
    )

    const val TAMANHO_MAXIMO = 300
    private const val PROFUNDIDADE_MAXIMA = 32

    sealed class No {
        data class Num(val valor: Double) : No()
        data class Var(val nome: String) : No()
        data class Neg(val filho: No) : No()
        data class Bin(val op: Char, val esq: No, val dir: No) : No()
        data class Chamada(val nome: String, val args: List<No>) : No()
    }

    /** Fórmula analisada. `variaveis` são as variáveis efetivamente usadas. */
    class Compilada internal constructor(private val raiz: No, val variaveis: Set<String>) {
        /** Falha se alguma variável usada não tiver valor. Divisão por zero resulta em não finito, tratado por quem chama. */
        fun avaliar(valores: Map<String, Double>): Double = avaliarNo(raiz, valores)
    }

    /** Analisa `texto`. Mensagens de erro não repetem o texto da fórmula. */
    fun compilar(texto: String, variaveis: Set<String>): Compilada {
        require(texto.isNotBlank() && texto.length <= TAMANHO_MAXIMO) { "Fórmula vazia ou grande demais" }
        val analisador = Analisador(texto, variaveis)
        val raiz = analisador.analisar()
        return Compilada(raiz, analisador.usadas.toSet())
    }

    /** Prestação Price. Prazo deve ser inteiro ≥ 1; taxa em percentual mensal. */
    fun pmt(valor: Double, taxaPercentual: Double, prazo: Double): Double {
        if (prazo < 1 || prazo != floor(prazo)) return Double.NaN
        val i = taxaPercentual / 100
        return if (i == 0.0) valor / prazo else valor * i / (1 - (1 + i).pow(-prazo))
    }

    private fun avaliarNo(no: No, v: Map<String, Double>): Double = when (no) {
        is No.Num -> no.valor
        is No.Var -> v[no.nome] ?: throw IllegalArgumentException("Variável sem valor")
        is No.Neg -> -avaliarNo(no.filho, v)
        is No.Bin -> {
            val a = avaliarNo(no.esq, v)
            val b = avaliarNo(no.dir, v)
            when (no.op) {
                '+' -> a + b
                '-' -> a - b
                '*' -> a * b
                '/' -> a / b
                else -> a.pow(b)
            }
        }
        is No.Chamada -> {
            val a = no.args.map { avaliarNo(it, v) }
            when (no.nome) {
                "min" -> a.min()
                "max" -> a.max()
                "abs" -> abs(a[0])
                "sqrt" -> sqrt(a[0])
                "pow" -> a[0].pow(a[1])
                else -> pmt(a[0], a[1], a[2])
            }
        }
    }

    private class Analisador(private val texto: String, private val variaveis: Set<String>) {
        private var pos = 0
        private var profundidade = 0
        val usadas = mutableSetOf<String>()

        fun analisar(): No {
            val no = expressao()
            require(olhar() == null) { "Caractere inesperado na posição $pos" }
            return no
        }

        private fun olhar(): Char? {
            while (pos < texto.length && texto[pos].isWhitespace()) pos++
            return texto.getOrNull(pos)
        }

        private fun expressao(): No {
            var esq = termo()
            while (true) {
                val c = olhar()
                if (c != '+' && c != '-') return esq
                pos++
                esq = No.Bin(c, esq, termo())
            }
        }

        private fun termo(): No {
            var esq = unario()
            while (true) {
                val c = olhar()
                if (c != '*' && c != '/') return esq
                pos++
                esq = No.Bin(c, esq, unario())
            }
        }

        private fun unario(): No {
            if (olhar() == '-') {
                pos++
                return No.Neg(unario())
            }
            return potencia()
        }

        private fun potencia(): No {
            val base = primario()
            if (olhar() == '^') {
                pos++
                return No.Bin('^', base, unario())
            }
            return base
        }

        private fun primario(): No {
            profundidade++
            require(profundidade <= PROFUNDIDADE_MAXIMA) { "Fórmula profunda demais" }
            val c = olhar() ?: throw IllegalArgumentException("Fórmula incompleta")
            val no = when {
                c == '(' -> {
                    pos++
                    val interno = expressao()
                    require(olhar() == ')') { "Parêntese não fechado" }
                    pos++
                    interno
                }
                c in '0'..'9' || c == '.' -> numero()
                c in 'a'..'z' || c in 'A'..'Z' -> identificador()
                else -> throw IllegalArgumentException("Caractere inesperado na posição $pos")
            }
            profundidade--
            return no
        }

        private fun numero(): No {
            val ini = pos
            while (pos < texto.length && (texto[pos] in '0'..'9' || texto[pos] == '.')) pos++
            val valor = texto.substring(ini, pos).toDoubleOrNull() ?: throw IllegalArgumentException("Número inválido na posição $ini")
            return No.Num(valor)
        }

        private fun identificador(): No {
            val ini = pos
            while (pos < texto.length && (texto[pos] in 'a'..'z' || texto[pos] in 'A'..'Z' || texto[pos] in '0'..'9' || texto[pos] == '_')) pos++
            val nome = texto.substring(ini, pos)
            if (olhar() == '(') {
                pos++
                val args = mutableListOf<No>()
                if (olhar() != ')') {
                    args += expressao()
                    while (olhar() == ',') {
                        pos++
                        args += expressao()
                    }
                }
                require(olhar() == ')') { "Parêntese não fechado" }
                pos++
                val aridade = FUNCOES[nome] ?: throw IllegalArgumentException("Função fora do catálogo")
                require(if (aridade < 0) args.size >= 2 else args.size == aridade) { "Número de argumentos inválido" }
                return No.Chamada(nome, args)
            }
            require(nome in variaveis) { "Variável fora do conjunto declarado" }
            usadas += nome
            return No.Var(nome)
        }
    }
}

enum class TipoControle { NUMERO, SELECAO, BOOLEANO }

/** Controle vinculado a uma unidade, com limites e valor inicial. SELECAO e BOOLEANO aceitam apenas inteiros no intervalo. */
data class Controle(
    val id: String,
    val tipo: TipoControle,
    val unidade: String,
    val minimo: Double,
    val maximo: Double,
    val inicial: Double,
) {
    init {
        require(IDENTIFICADOR_COMPONENTE.matches(id)) { "Identificador de controle inválido" }
        require(unidade.length <= 32) { "Unidade grande demais" }
        require(minimo.isFinite() && maximo.isFinite() && inicial.isFinite()) { "Limite não finito" }
        require(minimo <= inicial && inicial <= maximo && maximo - minimo <= 1e12) { "Valor inicial fora do intervalo" }
        if (tipo != TipoControle.NUMERO) {
            require(minimo == floor(minimo) && maximo == floor(maximo) && inicial == floor(inicial)) { "Controle discreto exige inteiros" }
        }
        if (tipo == TipoControle.BOOLEANO) require(minimo == 0.0 && maximo == 1.0) { "Booleano vai de 0 a 1" }
        if (tipo == TipoControle.SELECAO) require(maximo - minimo <= 63) { "Seleção com opções demais" }
    }
}

/** Resultado dependente. A fórmula usa controles, constantes e outros resultados. `fonte` é obrigatória (D15). */
data class Resultado(val id: String, val unidade: String, val formula: String, val fonte: String) {
    init {
        require(IDENTIFICADOR_COMPONENTE.matches(id)) { "Identificador de resultado inválido" }
        require(unidade.length <= 32) { "Unidade grande demais" }
        require(formula.isNotBlank() && formula.length <= Expressao.TAMANHO_MAXIMO) { "Fórmula inválida" }
        require(fonte.isNotBlank() && fonte.length <= 500) { "Fonte ausente ou grande demais" }
    }
}

/**
 * Painel offline. Mantém valores dos controles e recalcula todos os resultados em ordem de dependência.
 * Valor fora do intervalo é recusado, não ajustado em silêncio. Resultado não finito vira `null` em [LeituraPainel.valores]
 * e entra em [LeituraPainel.indefinidos], sem exibir número.
 */
class Painel(
    controles: List<Controle>,
    constantes: Map<String, Double>,
    private val resultados: List<Resultado>,
) {
    private val porId: Map<String, Controle>
    private val constantes: Map<String, Double>
    private val ordem: List<Pair<Resultado, Expressao.Compilada>>
    private val valores = HashMap<String, Double>()
    private val calculados = HashMap<String, Double>()

    init {
        require(controles.isNotEmpty() && controles.size <= 32) { "Quantidade de controles inválida" }
        porId = controles.associateBy { it.id }
        require(porId.size == controles.size) { "Controle duplicado" }
        require(constantes.size <= 64 && constantes.all { (k, v) -> IDENTIFICADOR_COMPONENTE.matches(k) && v.isFinite() && k !in porId }) { "Constante inválida" }
        this.constantes = constantes.toMap()
        require(resultados.size in 1..32) { "Quantidade de resultados inválida" }
        val idsResultado = resultados.map { it.id }
        require(idsResultado.toSet().size == idsResultado.size && idsResultado.none { it in porId || it in this.constantes }) { "Resultado com id reservado ou duplicado" }
        val base = porId.keys + this.constantes.keys + idsResultado
        val compiladas = resultados.associateWith { Expressao.compilar(it.formula, base) }
        ordem = ordenar(compiladas)
        for (c in controles) valores[c.id] = c.inicial
        recalcular()
    }

    /** Define um controle. Recalcula offline; nenhum provedor é chamado. */
    @Synchronized
    fun definir(id: String, valor: Double) {
        val c = porId[id] ?: throw IllegalArgumentException("Controle desconhecido")
        require(valor.isFinite() && valor in c.minimo..c.maximo) { "Valor fora do intervalo do controle" }
        if (c.tipo != TipoControle.NUMERO) require(valor == floor(valor)) { "Controle discreto exige inteiro" }
        valores[id] = valor
        recalcular()
    }

    @Synchronized
    fun valor(id: String): Double = valores[id] ?: throw IllegalArgumentException("Controle desconhecido")

    @Synchronized
    fun leitura(): LeituraPainel = LeituraPainel(
        controles = valores.toMap(),
        valores = resultados.associate { it.id to calculados[it.id] },
        indefinidos = resultados.filter { calculados[it.id] == null }.map { it.id }.toSet(),
        memoria = resultados.associate { r ->
            val v = calculados[r.id]?.let { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "indefinido"
            r.id to "${r.formula} = $v ${r.unidade}. Fonte: ${r.fonte}"
        },
    )

    private fun recalcular() {
        val entrada = HashMap<String, Double>(constantes)
        entrada.putAll(valores)
        calculados.clear()
        for ((r, compilada) in ordem) {
            val v = compilada.avaliar(entrada)
            entrada[r.id] = v
            if (v.isFinite()) calculados[r.id] = v
        }
    }

    private fun ordenar(compiladas: Map<Resultado, Expressao.Compilada>): List<Pair<Resultado, Expressao.Compilada>> {
        val porNome = compiladas.keys.associateBy { it.id }
        val estado = HashMap<String, Int>()
        val saida = mutableListOf<Pair<Resultado, Expressao.Compilada>>()
        fun visitar(r: Resultado) {
            when (estado[r.id]) {
                1 -> throw IllegalArgumentException("Dependência circular entre resultados")
                2 -> return
            }
            estado[r.id] = 1
            for (v in compiladas.getValue(r).variaveis) porNome[v]?.let { visitar(it) }
            estado[r.id] = 2
            saida += r to compiladas.getValue(r)
        }
        compiladas.keys.forEach { visitar(it) }
        return saida
    }
}

/** Retrato dos valores. `valores[id] == null` significa não finito. `memoria` traz fórmula, unidade e fonte. */
data class LeituraPainel(
    val controles: Map<String, Double>,
    val valores: Map<String, Double?>,
    val indefinidos: Set<String>,
    val memoria: Map<String, String>,
)

/** Fonte de dado oficial ou de exemplo, enviada com a data e a referência. */
data class FonteDado(val orgao: String, val referencia: String, val data: String)

/** Composição do pedido inédito (M08.1). Não chama Ia. */
object ComposicaoPedido {
    const val GUIA_VISUAL = "Guia visual: layout de uma coluna em telas estreitas, texto em português, sem marcas, logos ou cores de banco. Controles numéricos com unidade, mínimo, máximo e valor inicial, rótulo acessível (aria-label), região dinâmica com aria-live=\"polite\", alvos >= 48dp e respeito a prefers-reduced-motion. Use apenas recursos locais (resource:// para data URI) e o catálogo de funções, sem URLs externas ou ações fora do documento."
    const val MAXIMO_PEDIDO = 2_000

    fun compor(pedido: String, fontes: List<FonteDado>, maximo: Int = MAXIMO_PEDIDO): String {
        require(pedido.isNotBlank() && pedido.length <= maximo) { "Pedido vazio ou grande demais" }
        require(fontes.size in 1..32) { "Informe de uma a 32 fontes" }
        val textoFontes = fontes.joinToString("; ") { "${it.orgao} · ${it.referencia} · ${it.data}" }
        val catalogo = Expressao.DESCRICOES.entries.joinToString("\n") { "- ${it.key}: ${it.value}" }
        return buildString {
            appendLine("Prompt inédito v$VERSAO_PROMPT_INEDITO, modelo v$VERSAO_MODELO_INEDITO.")
            appendLine(GUIA_VISUAL)
            appendLine("Você pode criar controles inéditos, com id, tipo (numero, selecao ou booleano), unidade, minimo, maximo, valorInicial e resultadoIds, escolhendo faixas realistas para o contexto PJ e evitando divisões por zero ou estados indefinidos nos limites.")
            appendLine("Para estudo de caso com miniaplicativo, sincronize contexto, decisão, hipóteses, consequências, resumo e memória de cálculo no mesmo estado offline, deixando claras as premissas de cada cenário.")
            appendLine("Didática e conversa com o cliente: traduza jargões técnicos para português simples sem perder precisão, explicando o que é a atividade financeira, como funciona na prática, o impacto no caixa e no custo total, os riscos e limitações, com tom claro, empático e objetivo.")
            appendLine("Cada resultado usa fórmula com os ids declarados e somente estas funções:")
            appendLine(catalogo)
            appendLine("Fontes disponíveis, com órgão, referência e data: $textoFontes.")
            appendLine("Guardrails: não invente dados, taxas, alíquotas tributárias, regras fiscais ou políticas; quando faltar informação, declare como hipótese editável e indique o que confirmar com o cliente.")
            append("Pedido: $pedido")
        }
    }
}
