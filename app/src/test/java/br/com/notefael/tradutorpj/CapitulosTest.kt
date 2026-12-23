package br.com.notefael.tradutorpj

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CapitulosTest {
    private val modelo = CasoSolar.modelo()

    private fun n(t: String) = BigDecimal(t)

    private fun EstadoCapitulos.com(id: String, texto: String): EstadoCapitulos = when (val e = definirTexto(id, texto)) {
        is Edicao.Aplicada -> e.estado
        is Edicao.Negada -> throw AssertionError(e.motivo)
    }

    private fun EstadoCapitulos.texto(id: String) = leitura.valores.getValue(id).texto

    @Test
    fun mudarControlePropagaParaNumeroTextoGraficoEMemoria() {
        val e = modelo.inicial().com("investimento", "24.000,00").com("prazo", "24").com("taxa", "0")
        assertEquals("R$ 1.000,00/mês", e.texto("parcela"))
        assertEquals("R$ 855,00/mês", e.texto("economia"))
        assertEquals("R$ -145,00/mês", e.texto("saldo"))
        val capitulos = e.leitura.capitulos
        assertTrue(capitulos[0].texto.contains("R$ 24.000,00 em 24 meses"))
        assertTrue(capitulos[0].texto.contains("parcela de R$ 1.000,00/mês"))
        assertTrue(capitulos[2].texto.contains("parcela de R$ 1.000,00/mês"))
        val series = capitulos[1].graficos.single().series
        assertEquals(0, n("1000").compareTo(series[0].valor))
        assertNotEquals(series[0].traco, series[1].traco)
        assertTrue(series[0].textoAlternativo.contains("Parcela (linha contínua): R$ 1.000,00/mês"))
        assertTrue(e.leitura.memoria.getValue("parcela").contains("Prazo = 24 meses"))
        assertTrue(e.leitura.memoria.getValue("parcela").contains("R$ 1.000,00/mês"))
    }

    @Test
    fun parcelaComJurosConfereComPrice() {
        val e = modelo.inicial()
        val esperado = Expressao.pmt(30000.0, 1.5, 48.0)
        assertEquals(esperado, e.leitura.valores.getValue("parcela").valor!!.toDouble(), 0.005)
    }

    @Test
    fun ordemDasAlteracoesNaoMudaOResultadoEReabrirConservaTudo() {
        val a = modelo.inicial().com("prazo", "60").com("consumo", "1200").com("investimento", "45000").irPara("despesas")
        val b = modelo.inicial().com("investimento", "45.000").irPara("despesas").com("consumo", "1.200").com("prazo", "60")
        assertEquals(a, b)
        assertEquals(a.leitura, b.leitura)
        val reaberto = EstadoCapitulos.reabrir(modelo, a.paraJson())
        assertEquals(a, reaberto)
        assertEquals("despesas", reaberto.capituloAtual)
        assertEquals(a.leitura, reaberto.leitura)
    }

    @Test
    fun alternarCapitulosPreservaValores() {
        val e = modelo.inicial().com("prazo", "36")
        val volta = e.avancar().avancar().avancar().voltar().voltar().voltar()
        assertEquals("parcela", volta.capituloAtual)
        assertEquals(e.valores, volta.valores)
        assertEquals("retorno", e.avancar().avancar().avancar().capituloAtual)
    }

    @Test
    fun restaurarVoltaAosValoresIniciais() {
        val e = modelo.inicial().com("prazo", "36").com("consumo", "500").irPara("retorno")
        val limpo = e.restaurarCenario()
        assertEquals(modelo.inicial().valores, limpo.valores)
        assertEquals("retorno", limpo.capituloAtual)
        val um = (e.restaurar("prazo") as Edicao.Aplicada).estado
        assertEquals("48 meses", um.texto("prazo"))
        assertEquals("500 kWh/mês", um.texto("consumo"))
    }

    @Test
    fun valorForaDoLimiteOuInvalidoERecusadoComMotivo() {
        val e = modelo.inicial()
        val fora = e.definirTexto("prazo", "121") as Edicao.Negada
        assertTrue(fora.motivo.contains("121 meses está fora do limite de 12 meses a 120 meses"))
        assertTrue((e.definirTexto("investimento", "900000000") as Edicao.Negada).motivo.contains("R$ 900.000.000,00 está fora"))
        assertTrue((e.definirTexto("prazo", "36,5") as Edicao.Negada).motivo.contains("casas decimais"))
        assertTrue(e.definirTexto("taxa", "abc") is Edicao.Negada)
        assertTrue(e.definirTexto("inexistente", "1") is Edicao.Negada)
        assertThrows(IllegalArgumentException::class.java) {
            EstadoCapitulos.reabrir(modelo, e.paraJson().replace("\"48\"", "\"999\""))
        }
    }

    @Test
    fun dependenciaCircularEAusenteImpedemAMontagemEApontamAOrigem() {
        val controle = ControleCapitulo("v", "Valor", UnidadeCapitulo.REAL, n("0"), n("10"), n("1"))
        val capitulo = Capitulo("c", "C", "{{v}}")
        fun formula(id: String, f: String) = Derivado.deFormula(id, id, UnidadeCapitulo.REAL, f, "fictício")
        val ciclo = assertThrows(IllegalArgumentException::class.java) {
            ModeloCapitulos(listOf(controle), listOf(formula("a", "b + v"), formula("b", "max(a, 1)")), listOf(capitulo))
        }
        assertEquals("Dependência circular: a → b → a", ciclo.message)
        val ausente = assertThrows(IllegalArgumentException::class.java) {
            ModeloCapitulos(listOf(controle), listOf(formula("a", "v * fator")), listOf(capitulo))
        }
        assertEquals("Resultado 'a' depende de 'fator', que não existe", ausente.message)
        val marcador = assertThrows(IllegalArgumentException::class.java) {
            ModeloCapitulos(listOf(controle), emptyList(), listOf(Capitulo("c", "C", "{{nada}}")))
        }
        assertTrue(marcador.message!!.contains("nada"))
    }

    @Test
    fun resultadoIndefinidoPropagaSemExibirNumero() {
        val controle = ControleCapitulo("v", "Valor", UnidadeCapitulo.REAL, n("0"), n("10"), n("0"))
        val m = ModeloCapitulos(
            listOf(controle),
            listOf(
                Derivado.deFormula("a", "A", UnidadeCapitulo.REAL, "1 / v", "fictício"),
                Derivado.deFormula("b", "B", UnidadeCapitulo.REAL, "a + 1", "fictício")
            ),
            listOf(Capitulo("c", "C", "Total {{b}}"))
        )
        val leitura = m.inicial().leitura
        assertNull(leitura.valores.getValue("b").valor)
        assertEquals("Total indefinido", leitura.capitulos.single().texto)
    }
}
