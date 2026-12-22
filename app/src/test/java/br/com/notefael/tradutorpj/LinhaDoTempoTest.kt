package br.com.notefael.tradutorpj

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LinhaDoTempoTest {
    private fun n(t: String) = BigDecimal(t)

    private fun operacao(mesReceita: Int?) = OperacaoTemporal(
        prazoMeses = 12,
        parcela = n("1000.10"),
        receitaMensal = n("1500.25"),
        mesEntradaReceita = mesReceita,
        horizonteMeses = 24,
        desembolsoInicial = n("2000")
    )

    /** Tabela por fórmula fechada, sem usar o acumulado da implementação. */
    private fun saldoEsperado(mes: Int, mesReceita: Int?): BigDecimal {
        val parcelas = n("1000.10").multiply(BigDecimal(minOf(mes, 12)))
        val mesesComReceita = if (mesReceita == null) 0 else maxOf(0, mes - mesReceita + 1)
        return n("1500.25").multiply(BigDecimal(mesesComReceita)).subtract(parcelas).subtract(n("2000"))
    }

    @Test
    fun saldoDeCadaEtapaConfereComTabelaIndependenteAoVariarAReceita() {
        for (mesReceita in listOf(1, 4, 13, 24, null)) {
            val linha = linhaDoTempo(operacao(mesReceita))
            assertEquals((0..24).toList(), linha.etapas.map { it.mes })
            for (e in linha.etapas) {
                assertEquals("receita $mesReceita, mês ${e.mes}", 0, saldoEsperado(e.mes, mesReceita).compareTo(e.saldo))
                assertTrue(e.explicacao.contains(UnidadeCapitulo.REAL.formatar(e.saldo, 2)))
            }
            assertEquals((0..24).firstOrNull { m -> (m..24).all { saldoEsperado(it, mesReceita).signum() > 0 } }, linha.mesRetorno)
        }
        // Âncoras calculadas à mão.
        assertEquals(n("4001.80"), linhaDoTempo(operacao(1)).etapas[12].saldo)
        assertEquals(n("-1999.40"), linhaDoTempo(operacao(4)).etapas[9].saldo)
        assertEquals(13, linhaDoTempo(operacao(4)).mesRetorno)
    }

    @Test
    fun retornoQueNuncaOcorreEMostradoSemPromessa() {
        for (linha in listOf(
            linhaDoTempo(operacao(null)),
            linhaDoTempo(operacao(1).copy(receitaMensal = n("1000.10"), horizonteMeses = 12))
        )) {
            assertNull(linha.mesRetorno)
            assertTrue(linha.etapas.all { it.saldo.signum() < 0 })
            assertTrue(linha.conclusao.contains("não fica positivo"))
            assertTrue(linha.textoEstatico().contains(linha.conclusao))
        }
        val comRetorno = linhaDoTempo(operacao(1))
        assertTrue(comRetorno.conclusao.startsWith("Estimativa") && comRetorno.conclusao.contains("Não é promessa"))
    }

    @Test
    fun realizadoEEstimativaFicamSeparados() {
        val op = operacao(2).copy(realizados = listOf(MesRealizado(n("0"), n("1000.10")), MesRealizado(n("200"), n("1000.10"))))
        val linha = linhaDoTempo(op)
        assertTrue(linha.etapas.take(3).all { it.natureza == NaturezaFato.REALIZADO })
        assertTrue(linha.etapas.drop(3).all { it.natureza == NaturezaFato.ESTIMADO && it.explicacao.contains("(Estimativa)") })
        assertEquals(n("-3800.20"), linha.etapas[2].saldo)
        assertTrue(linhaDoTempo(operacao(1)).etapas.all { it.natureza == NaturezaFato.ESTIMADO })
        assertThrows(IllegalArgumentException::class.java) { operacao(0) }
        assertThrows(IllegalArgumentException::class.java) { operacao(1).copy(parcela = n("-1")) }
    }

    @Test
    fun controlesPausamRepetemVoltamEReduzemMovimento() {
        val linha = linhaDoTempo(operacao(4))
        val inicio = ReprodutorLinha(linha)
        assertEquals(inicio, inicio.tique())
        val dois = inicio.tocar().tique().tique()
        assertEquals(2, dois.indice)
        assertFalse(dois.pausar().tocando)
        assertEquals(dois.pausar(), dois.pausar().tique())
        assertEquals(linha.etapas[1], dois.voltar().quadro.etapa)
        assertEquals(inicio.avancar().quadro, dois.voltar().quadro)
        var fim = inicio.tocar()
        repeat(40) { fim = fim.tique() }
        assertEquals(24, fim.indice)
        assertFalse(fim.tocando)
        assertEquals(0, fim.repetir().indice)
        assertTrue(fim.repetir().tocando)

        val parado = dois.comMovimentoReduzido(true)
        assertFalse(parado.tocando || parado.tocar().tocando || parado.repetir().tocando || parado.quadro.animar)
        var passo = parado.repetir()
        val vistos = mutableListOf(passo.quadro.etapa)
        repeat(24) {
            passo = passo.avancar()
            vistos += passo.quadro.etapa
        }
        assertEquals(linha.etapas, vistos)
    }

    @Test
    fun operacaoSaiDoMesmoEstadoDosCapitulos() {
        val estado = CasoSolar.modelo().inicial()
        val op = operacaoDoEstado(estado, mesEntradaReceita = 3, horizonteMeses = 60)
        assertEquals(estado.leitura.valores.getValue("parcela").valor, op.parcela)
        assertEquals(estado.leitura.valores.getValue("economia").valor, op.receitaMensal)
        assertEquals(48, op.prazoMeses)
        assertEquals(61, linhaDoTempo(op).etapas.size)
    }
}
