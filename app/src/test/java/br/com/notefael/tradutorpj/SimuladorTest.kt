package br.com.notefael.tradutorpj

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SimuladorTest {
    private val modelo = CasoSolar.modelo()
    private fun n(t: String) = BigDecimal(t)
    private fun prazos() = Comparador.variando(modelo.inicial(), "prazo", listOf(n("36"), n("48"), n("60")))

    private fun aplicada(e: EdicaoComparador) = (e as EdicaoComparador.Aplicada).comparador

    @Test
    fun alterarUmCenarioNaoMudaOsOutros() {
        val antes = prazos()
        assertEquals(listOf("prazo-36", "prazo-48", "prazo-60"), antes.cenarios.map { it.id })
        val depois = aplicada(antes.definirTexto("prazo-48", "prazo", "72"))
        for (id in listOf("prazo-36", "prazo-60")) {
            assertEquals(antes.painel(id), depois.painel(id))
            assertEquals(antes.simulador(id), depois.simulador(id))
        }
        assertNotEquals(antes.painel("prazo-48"), depois.painel("prazo-48"))

        // Simulador, painel, comparador e gráfico do cenário alterado mostram o mesmo novo prazo e custo.
        val custo = depois.painel("prazo-48").first { it.id == "custoTotal" }
        assertEquals("72 meses", depois.simulador("prazo-48").first { it.id == "prazo" }.texto)
        val tabela = depois.tabela().associateBy { it.id }
        assertEquals("72 meses", tabela.getValue("prazo").porCenario.getValue("prazo-48").texto)
        assertEquals(custo, tabela.getValue("custoTotal").porCenario.getValue("prazo-48"))
        val serie = depois.grafico(listOf("custoTotal"), UnidadeCapitulo.REAL)[1]
        assertEquals(custo.valor, serie.pontos.single().valor)
        assertTrue(serie.textoAlternativo.contains(custo.texto))
    }

    @Test
    fun campoNumericoExpoeLimitesUnidadeERestaurar() {
        val c = prazos()
        val campo = c.simulador("prazo-36").first { it.id == "prazo" }
        assertEquals(UnidadeCapitulo.MESES, campo.unidade)
        assertEquals("De 12 meses a 120 meses", campo.limites)
        assertTrue(campo.alterado)
        val negada = c.definirTexto("prazo-36", "investimento", "999") as EdicaoComparador.Negada
        assertTrue(negada.motivo.contains("fora do limite"))
        val restaurado = aplicada(c.restaurar("prazo-36", "prazo"))
        assertEquals("48 meses", restaurado.simulador("prazo-36").first { it.id == "prazo" }.texto)
        assertEquals(c.painel("prazo-60"), restaurado.painel("prazo-60"))
        assertEquals(modelo.inicial().valores, c.restaurarCenario("prazo-60").cenario("prazo-60").estado.valores)
    }

    @Test
    fun seriesTemTracoRotuloETextoAlternativoENormalizamBase() {
        val series = prazos().grafico(listOf("parcela", "economia"), UnidadeCapitulo.REAL_ANO)
        assertEquals(3, series.map { it.traco }.toSet().size)
        assertTrue(series[0].textoAlternativo.startsWith("Prazo 36 meses (linha contínua): Parcela R$ "))
        assertTrue(series[0].textoAlternativo.contains("multiplicado por 12"))
        assertEquals(0, n("10260").compareTo(series[0].pontos[1].valor))
        assertThrows(IllegalArgumentException::class.java) { prazos().grafico(listOf("prazo"), UnidadeCapitulo.REAL) }
    }

    @Test
    fun bancoDeBasesComparaSomenteQuandoCompativel() {
        val ok = compararBases(
            listOf(ValorComparavel("A", n("100"), UnidadeCapitulo.REAL_MES), ValorComparavel("B", n("1100"), UnidadeCapitulo.REAL_ANO)),
            UnidadeCapitulo.REAL_ANO,
        )
        assertTrue(ok.completa)
        assertEquals("B", ok.menor)
        assertEquals(0, n("100").compareTo(ok.diferenca))
        assertEquals(1, ok.conversoes.size)

        val incompleta = compararBases(
            listOf(
                ValorComparavel("A", n("100"), UnidadeCapitulo.REAL_MES),
                ValorComparavel("B", n("50"), UnidadeCapitulo.KWH_MES),
                ValorComparavel("C", null, UnidadeCapitulo.REAL_MES),
            ),
            UnidadeCapitulo.REAL_MES,
        )
        assertFalse(incompleta.completa)
        assertNull(incompleta.menor)
        assertNull(incompleta.diferenca)
        assertEquals(2, incompleta.avisos.size)

        val taxa = normalizarBase(n("1"), UnidadeCapitulo.PERCENTUAL_MES, UnidadeCapitulo.PERCENTUAL_ANO)!!
        assertEquals(12.682503, taxa.valor.toDouble(), 0.000001)
        assertNull(normalizarBase(n("1"), UnidadeCapitulo.PERCENTUAL, UnidadeCapitulo.PERCENTUAL_MES))
    }
}
