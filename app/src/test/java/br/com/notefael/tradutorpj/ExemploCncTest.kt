package br.com.notefael.tradutorpj

import br.com.notefael.tradutorpj.ExemploCnc.CenarioCnc
import br.com.notefael.tradutorpj.ExemploCnc.EntradaCnc
import org.junit.Assert.*
import org.junit.Test

/**
 * M11 · dados fictícios. Valores esperados obtidos fora do app (script Node com fórmula fechada e simulação mensal),
 * não pelo código testado. Provas de HTML aqui são estruturais; a execução do JS é conferida à parte em docs/reviews/M11.md.
 */
class ExemploCncTest {
    private fun base(prod: Double = 300.0, custo: Double = 4000.0, taxa: Double = 1.45, entrada: Double = 20.0, prazo: Int = 60) = ExemploCnc.calcular(CenarioCnc("t", EntradaCnc(entrada, taxa, if (entrada == 100.0) 0 else prazo, prod, 60.0, custo)))

    @Test fun cenarioAVista() {
        val r = ExemploCnc.calcularTodos()[0]
        assertEquals(350_000.0, r.aporteProprio, 0.0)
        assertEquals(0.0, r.parcela, 0.0)
        assertEquals(14_000.0, r.fluxoComParcela, 1e-9)
        assertEquals(25, r.prazoRetornoMeses)
    }

    @Test fun cenarioFinanciadoSeparaInvestimentoTotalDeAporte() {
        val r = ExemploCnc.calcularTodos()[1]
        assertEquals(70_000.0, r.aporteProprio, 0.0)
        assertEquals(280_000.0, r.financiado, 0.0)
        assertEquals(7019.084753, r.parcela, 1e-6)
        assertEquals(6980.915247, r.fluxoComParcela, 1e-6)
        assertEquals(11, r.prazoRetornoMeses)
        assertEquals(141_145.085178, r.jurosTotais, 1e-5)
        assertEquals(491_145.085178, r.totalPago, 1e-5)
    }

    @Test fun fluxoNaoPositivoNaoExibeRetornoFinito() {
        val r = ExemploCnc.calcularTodos()[2]
        assertTrue(r.fluxoComParcela <= 0.0)
        assertNull(r.prazoRetornoMeses)
        assertEquals(-251_145.085178, r.fluxoAcumulado.last(), 1e-5)
        assertEquals("Não recupera o aporte em 120 meses", ExemploCnc.textoRetorno(r))
        assertTrue(r.fluxoAcumulado.all { it.isFinite() })
    }

    @Test fun produtividadeECustoSeparadosEJuntos() {
        assertEquals(11, base().prazoRetornoMeses)
        assertEquals(18, base(prod = 250.0).prazoRetornoMeses)
        assertEquals(12, base(custo = 5000.0).prazoRetornoMeses)
        assertEquals(24, base(prod = 250.0, custo = 5000.0).prazoRetornoMeses)
    }

    @Test fun produtividadeNaoEhContadaDuasVezes() {
        // Só o lucro depende da produtividade; o custo operacional não muda com ela.
        val a = base(prod = 300.0)
        val b = base(prod = 250.0)
        assertEquals(a.lucroMensal - b.lucroMensal, 50 * 60.0, 1e-9)
        assertEquals(a.fluxoAposPrazo - b.fluxoAposPrazo, 50 * 60.0, 1e-9)
    }

    @Test fun jurosZeroUsaRamoSemDivisaoPorZero() {
        val r = base(taxa = 0.0)
        assertEquals(4666.666667, r.parcela, 1e-6)
        assertEquals(8, r.prazoRetornoMeses)
        assertEquals(0.0, r.jurosTotais, 1e-6)
    }

    @Test fun semAporteNaoHaRetornoSobreAporte() {
        val r = base(entrada = 0.0)
        assertNull(r.prazoRetornoMeses)
        assertTrue(ExemploCnc.textoRetorno(r).contains("não se aplica"))
    }

    @Test fun simulacaoMensalConfereComFormulaFechadaParaFluxoConstante() {
        val r = ExemploCnc.calcularTodos()[0]
        val fechada = Math.ceil(r.aporteProprio / r.fluxoComParcela).toInt()
        assertEquals(fechada, r.prazoRetornoMeses)
        val b = base()
        assertEquals(Math.ceil(b.aporteProprio / b.fluxoComParcela).toInt(), b.prazoRetornoMeses)
    }

    @Test fun entradaInvalidaEhRecusada() {
        assertThrows(IllegalArgumentException::class.java) { EntradaCnc(100.0, 0.0, 12, 1.0, 1.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { EntradaCnc(20.0, 1.0, 0, 1.0, 1.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { EntradaCnc(20.0, 25.0, 12, 1.0, 1.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { EntradaCnc(20.0, 1.0, 12, Double.NaN, 1.0, 1.0) }
    }

    @Test fun htmlEhAutocontidoEExplicaOsTresCenarios() {
        val h = ExemploCnc.html()
        assertTrue(h.contains("Content-Security-Policy"))
        assertTrue(h.contains("default-src 'none'"))
        assertFalse(Regex("(?i)https?://|\\ssrc=|<link|@import|url\\(|//cdn").containsMatchIn(h))
        assertFalse(Regex("fetch\\(|XMLHttpRequest|WebSocket|eval\\(|new Function|import\\(").containsMatchIn(h))
        assertEquals(2, Regex("<script").findAll(h).count())
        for (c in ExemploCnc.CENARIOS) assertTrue(h.contains(c.nome))
        assertTrue(h.contains(ExemploCnc.AVISO))
        assertTrue(h.contains(ExemploCnc.FONTE))
        assertTrue(h.contains("Não recupera o aporte"))
        assertTrue(h.contains("Como calculei"))
        assertEquals(18, Regex("<input ").findAll(h).count())
        assertFalse(h.contains("Infinity"))
    }
}
