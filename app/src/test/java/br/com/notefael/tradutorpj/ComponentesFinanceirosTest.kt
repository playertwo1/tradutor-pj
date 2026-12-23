package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

/** M08 · dados fictícios. O provedor simulado conta chamadas: recalcular offline não pode chamar a IA. */
class ComponentesFinanceirosTest {
    private class ProvedorSimulado {
        var chamadas = 0
        val ia = Ia { _, _ ->
            chamadas++
            "{}"
        }
    }

    private fun avaliar(f: String, v: Map<String, Double> = emptyMap()) = Expressao.compilar(f, v.keys).avaliar(v)

    @Test fun precedenciaEAssociatividade() {
        assertEquals(14.0, avaliar("2+3*4"), 0.0)
        assertEquals(-4.0, avaliar("-2^2"), 0.0)
        assertEquals(512.0, avaliar("2^3^2"), 0.0)
        assertEquals(20.0, avaliar("(2+3)*4"), 0.0)
    }

    @Test fun pmtConfereComReferenciaIndependente() {
        // Referência obtida fora do app (Node): 200000 × i ÷ (1 − (1+i)^−60), i = 1,45%.
        assertEquals(5013.63196640579, avaliar("pmt(200000,1.45,60)"), 1e-6)
        assertEquals(2500.0, avaliar("pmt(120000,0,48)"), 0.0)
        assertTrue(avaliar("pmt(1000,1,0)").isNaN())
    }

    @Test fun recusaFuncaoVariavelEControleDeFluxo() {
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("eval(1)", emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("x+1", emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("1; 2", emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("alert(1)", emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("min(1)", emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("(1+2", emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("(".repeat(60) + "1" + ")".repeat(60), emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { Expressao.compilar("1.2.3", emptySet()) }
    }

    private fun painel(): Painel = Painel(
        controles = listOf(
            Controle("producao", TipoControle.NUMERO, "peças/mês", 0.0, 500.0, 100.0),
            Controle("margem", TipoControle.NUMERO, "R$/peça", 0.0, 200.0, 50.0),
            Controle("custo", TipoControle.NUMERO, "R$/mês", 0.0, 20000.0, 2000.0)
        ),
        constantes = mapOf("investimento" to 60000.0),
        resultados = listOf(
            // Declarado fora de ordem: depende de `lucro`, que vem depois.
            Resultado("retorno", "meses", "investimento / liquido", "Exemplo fictício"),
            Resultado("liquido", "R$/mês", "lucro - custo", "Exemplo fictício"),
            Resultado("lucro", "R$/mês", "producao * margem", "Exemplo fictício")
        )
    )

    @Test fun doisControlesAlteramDoisResultadosCoerentesSemChamarIa() {
        val provedor = ProvedorSimulado()
        val p = painel()
        var l = p.leitura()
        assertEquals(5000.0, l.valores.getValue("lucro")!!, 1e-9)
        assertEquals(3000.0, l.valores.getValue("liquido")!!, 1e-9)
        assertEquals(20.0, l.valores.getValue("retorno")!!, 1e-9)
        p.definir("producao", 200.0)
        l = p.leitura()
        assertEquals(10000.0, l.valores.getValue("lucro")!!, 1e-9)
        assertEquals(8000.0, l.valores.getValue("liquido")!!, 1e-9)
        assertEquals(7.5, l.valores.getValue("retorno")!!, 1e-9)
        p.definir("custo", 4000.0)
        l = p.leitura()
        assertEquals(6000.0, l.valores.getValue("liquido")!!, 1e-9)
        assertEquals(10.0, l.valores.getValue("retorno")!!, 1e-9)
        assertEquals(0, provedor.chamadas)
    }

    @Test fun resultadoNaoFinitoFicaIndefinidoEnaoVirarNumero() {
        val p = painel()
        p.definir("producao", 0.0) // lucro 0, líquido −2000 → retorno negativo finito; custo 0 e produção 0 → divisão por zero
        p.definir("custo", 0.0)
        val l = p.leitura()
        assertNull(l.valores["retorno"])
        assertTrue("retorno" in l.indefinidos)
        assertTrue(l.memoria.getValue("retorno").contains("indefinido"))
    }

    @Test fun valorForaDoIntervaloEControleDesconhecidoSaoRecusados() {
        val p = painel()
        assertThrows(IllegalArgumentException::class.java) { p.definir("producao", 501.0) }
        assertThrows(IllegalArgumentException::class.java) { p.definir("producao", Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { p.definir("inexistente", 1.0) }
        assertEquals(100.0, p.valor("producao"), 0.0)
    }

    @Test fun dependenciaCircularEIdsReservadosSaoRecusados() {
        val c = listOf(Controle("a", TipoControle.NUMERO, "", 0.0, 1.0, 0.0))
        assertThrows(IllegalArgumentException::class.java) {
            Painel(c, emptyMap(), listOf(Resultado("x", "", "y+1", "f"), Resultado("y", "", "x+1", "f")))
        }
        assertThrows(IllegalArgumentException::class.java) { Painel(c, emptyMap(), listOf(Resultado("x", "", "x+1", "f"))) }
        assertThrows(IllegalArgumentException::class.java) { Painel(c, emptyMap(), listOf(Resultado("a", "", "1", "f"))) }
    }

    @Test fun controlesDiscretosExigemInteiros() {
        assertThrows(IllegalArgumentException::class.java) { Controle("b", TipoControle.BOOLEANO, "", 0.0, 2.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { Controle("s", TipoControle.SELECAO, "", 0.0, 3.0, 0.5) }
        assertThrows(IllegalArgumentException::class.java) { Controle("n", TipoControle.NUMERO, "", 5.0, 1.0, 3.0) }
        val p = Painel(listOf(Controle("s", TipoControle.SELECAO, "", 0.0, 2.0, 0.0)), emptyMap(), listOf(Resultado("r", "", "s*10", "f")))
        p.definir("s", 2.0)
        assertEquals(20.0, p.leitura().valores.getValue("r")!!, 0.0)
        assertThrows(IllegalArgumentException::class.java) { p.definir("s", 1.5) }
    }

    @Test fun pedidoInseditoTrazVersoesCatalogoEFontes() {
        val texto = ComposicaoPedido.compor("Comparar compra de um torno fictício", listOf(FonteDado("BCB", "SGS 432", "2026-12-12")))
        assertTrue(texto.contains("v$VERSAO_PROMPT_INEDITO"))
        for (f in Expressao.FUNCOES.keys) assertTrue(texto.contains("- $f:"))
        assertTrue(texto.contains("BCB · SGS 432 · 2026-12-12"))
        assertTrue(texto.contains("controles inéditos"))
    }

    @Test fun pedidoVazioRecusado() {
        val fonte = listOf(FonteDado("BCB", "SGS 432", "2026-12-12"))
        assertThrows(IllegalArgumentException::class.java) { ComposicaoPedido.compor("  ", fonte) }
    }
}
