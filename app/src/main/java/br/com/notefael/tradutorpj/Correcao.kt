package br.com.notefael.tradutorpj

/*
 * M10 · Correção automática limitada (Kotlin puro).
 *
 * Limites (M10.2), valores iniciais a validar em aparelho:
 *  - no máximo 2 pedidos de reparo por resposta inválida (Politica.maximoReparos, teto 3);
 *  - 60 s no total, medidos pelo relógio injetado (Politica.prazoMs, entre 1 s e 300 s);
 *  - cancelamento consultado antes e depois de cada pedido; resposta que chega depois é descartada.
 *
 * Só o gerador autorizado é chamado (Reparador). Esta API não tem parâmetro de revisor: não existe segunda IA.
 * O pedido de reparo leva apenas o diagnóstico (categoria, caminho do campo, expectativa), nunca o conteúdo da
 * resposta nem valores. O original é preservado em todos os desfechos.
 * Cada reparo passa por `validar` de novo. Quem integra deve incluir leitura do pacote, isolamento e testes nele.
 *
 * Integração (feita pelo coordenador, não aqui): `validar` chama PacoteHibrido.ler, a inspeção do WebViewIsolada e os
 * testes de cálculo, e devolve o primeiro Diagnostico. `Reparador` envolve a Ia do provedor já autorizado (M05–M07).
 * Com acesso vedado (R7), não construir o Reparador: nenhuma cota é gasta.
 */

enum class Categoria { LEITURA, RENDERIZACAO, INTERACAO, CALCULO }

private val CAMINHO_DIAGNOSTICO = Regex("[A-Za-z][A-Za-z0-9_.\\[\\]]{0,119}")

/** Falha localizada. O caminho só aceita nomes de campo e índices, então não carrega valores. */
data class Diagnostico(val categoria: Categoria, val caminho: String, val expectativa: String) {
    init {
        require(CAMINHO_DIAGNOSTICO.matches(caminho)) { "Caminho do campo inválido" }
        require(expectativa.isNotBlank() && expectativa.length <= 200) { "Expectativa inválida" }
    }

    fun texto(): String = "${categoria.name} em $caminho: $expectativa"
}

data class Politica(val maximoReparos: Int = 2, val prazoMs: Long = 60_000L) {
    init {
        require(maximoReparos in 1..3) { "Reparos devem ficar entre 1 e 3" }
        require(prazoMs in 1_000L..300_000L) { "Prazo deve ficar entre 1 s e 300 s" }
    }
}

enum class MotivoBloqueio { LIMITE_REPAROS, PRAZO, CANCELADO }

fun interface Reparador {
    fun reparar(pedido: String): String
}

sealed class Desfecho {
    abstract val original: String

    /** O original já era válido. Nenhum reparo foi pedido. */
    data class Valido(override val original: String) : Desfecho()

    /**
     * Reparo válido, ainda sem aprovação humana: não apresentar nem compartilhar antes de [aprovar].
     * O diagnóstico inicial e o original permanecem. [alteracoes] lista linhas removidas (-) e acrescentadas (+).
     */
    data class AguardandoRevisao(
        override val original: String,
        val diagnosticoInicial: Diagnostico,
        val reparo: String,
        val tentativas: Int,
        val alteracoes: List<String>,
    ) : Desfecho() {
        /** Chamar só depois da decisão humana. */
        fun aprovar(): String = reparo
        fun descartar(): String = original
    }

    /** Rascunho bloqueado: sem apresentar, sem compartilhar, sem segunda IA. O ajuste manual parte do original. */
    data class Bloqueado(
        override val original: String,
        val diagnosticoInicial: Diagnostico,
        val tentativas: Int,
        val motivo: MotivoBloqueio,
    ) : Desfecho() {
        val podeApresentar: Boolean get() = false
        val podeCompartilhar: Boolean get() = false
        val ajusteManualDisponivel: Boolean get() = true
    }
}

object Correcao {
    /**
     * @param validar devolve o primeiro diagnóstico ou null quando a resposta passa em leitura, isolamento e testes.
     * @param agora relógio em milissegundos, injetado.
     * @param cancelado consultado antes e depois de cada pedido.
     */
    fun executar(
        original: String,
        validar: (String) -> Diagnostico?,
        reparador: Reparador,
        agora: () -> Long,
        politica: Politica = Politica(),
        cancelado: () -> Boolean = { false },
    ): Desfecho {
        val inicial = diagnosticar(original, validar) ?: return Desfecho.Valido(original)
        val inicio = agora()
        var tentativas = 0
        while (tentativas < politica.maximoReparos) {
            if (cancelado()) return Desfecho.Bloqueado(original, inicial, tentativas, MotivoBloqueio.CANCELADO)
            if (agora() - inicio > politica.prazoMs) return Desfecho.Bloqueado(original, inicial, tentativas, MotivoBloqueio.PRAZO)
            val pedido = pedidoDeReparo(inicial)
            tentativas++
            val saida = try {
                reparador.reparar(pedido)
            } catch (e: Exception) {
                null
            }
            if (cancelado()) return Desfecho.Bloqueado(original, inicial, tentativas, MotivoBloqueio.CANCELADO)
            if (agora() - inicio > politica.prazoMs) return Desfecho.Bloqueado(original, inicial, tentativas, MotivoBloqueio.PRAZO)
            if (saida == null) continue
            if (diagnosticar(saida, validar) == null) {
                return Desfecho.AguardandoRevisao(original, inicial, saida, tentativas, diferencas(original, saida))
            }
        }
        return Desfecho.Bloqueado(original, inicial, tentativas, MotivoBloqueio.LIMITE_REPAROS)
    }

    /** Texto enviado ao gerador. Só diagnóstico. */
    fun pedidoDeReparo(diagnostico: Diagnostico): String = buildString {
        appendLine("Corrija a resposta anterior no envelope ${PacoteHibrido.VERSAO} (ou no registro JSON completo solicitado).")
        appendLine("Diagnóstico: ${diagnostico.texto()}")
        appendLine("Corrija especificamente o ponto diagnosticado, mantendo os valores válidos, as fontes declaradas e a explicação clara em português brasileiro, sem inventar dados ou regras.")
        append("Responda apenas o pacote JSON completo e válido, sem texto fora do formato.")
    }

    /** Linhas só do original (-) e só do reparo (+), até 200. */
    fun diferencas(antes: String, depois: String): List<String> {
        val a = antes.lines()
        val b = depois.lines()
        val conjuntoA = a.toSet()
        val conjuntoB = b.toSet()
        return (a.filter { it !in conjuntoB }.map { "- $it" } + b.filter { it !in conjuntoA }.map { "+ $it" }).take(200)
    }

    private fun diagnosticar(texto: String, validar: (String) -> Diagnostico?): Diagnostico? = try {
        validar(texto)
    } catch (e: Exception) {
        Diagnostico(Categoria.LEITURA, "resposta", "A resposta não pôde ser lida")
    }
}
