package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Defeitos achados no smoke test da 0.2. Dados fictícios. */
class CorrecoesSmokeTest {
    private fun cnc(): Ficha {
        // Mesmo caminho do app: a ficha guarda o que `solicitar` devolve, não o envelope.
        val envelope = CasoSinteticoEstudo.criar().paraPacoteHibrido().toString()
        val dados = solicitar("Estudo de equipamento CNC", "Equipamento CNC", "teste", Ia { _, _ -> envelope }, Opcoes()) { "Simulação local" }
        return Ficha(grupo = "g", produto = "Equipamento CNC", cliente = "Oficina Horizonte Ltda", versao = 1, dados = dados, aprovada = true)
    }

    private fun explorado(f: Ficha, producao: Double) = JSONObject(f.dadosDoLeitor())
        .put("producao", producao).put("calculo", "memória recalculada pelo pacote").put("resultado", producao * 150 - 6000).toString()

    @Test fun painelDaRevisaoRecarregaAoAprovar() {
        val f = cnc()
        assertNotEquals(chavesDoPainel("Revisar", f.copy(aprovada = false)), chavesDoPainel("Revisar", f))
    }

    @Test fun semFiltroACartaOfereceIncluirNaColecao() {
        val estado = criarColecao(EstadoColecoes(), "Visitas", id = "c1")
        assertEquals(listOf("c1"), colecoesDaCarta(estado, "Todas", "g").map { it.id })
        assertEquals(listOf("c1"), colecoesDaCarta(estado, "Visitas", "g").map { it.id })
    }

    @Test fun exploracaoDoPacoteDentroDosLimitesEExportada() {
        val f = cnc()
        val saida = validarExportacao(f, explorado(f, 250.0), ModoExportacao.EXPLORACAO)!!
        assertEquals(250.0, JSONObject(saida).getDouble("producao"), 0.0)
        assertTrue(htmlDoCliente(f, exploracao = saida).contains("memória recalculada pelo pacote"))
    }

    @Test fun exploracaoDoPacoteForaDosLimitesContinuaRecusada() {
        val f = cnc()
        for (fora in listOf(601.0, -1.0)) {
            val erro = runCatching { validarExportacao(f, explorado(f, fora), ModoExportacao.EXPLORACAO) }.exceptionOrNull()
            assertTrue(erro is IllegalArgumentException)
        }
        val outraFormula = JSONObject(explorado(f, 250.0)).put("formula", "x").toString()
        assertTrue(runCatching { validarExportacao(f, outraFormula, ModoExportacao.EXPLORACAO) }.isFailure)
    }

    @Test fun taxaComPontoDecimal() {
        val p = interpretarDitado("consórcio de 80.000 em 60 meses taxa 2.1 por cento ao mes")
        assertEquals("2.1", p.taxas.single().percentual.toPlainString())
        assertEquals("80000", p.valor?.toPlainString())
        assertEquals("1500.50", interpretarDitado("crédito de R$ 1.500,50 em 12 meses").valor?.toPlainString())
    }
}
