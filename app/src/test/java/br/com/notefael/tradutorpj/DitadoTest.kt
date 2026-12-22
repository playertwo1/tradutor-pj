package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pedidos e documentos fictícios. */
class DitadoTest {
    private fun texto(s: String) = normalizarDitado(s).texto

    private fun confere(
        falado: String,
        produto: String?,
        cliente: String?,
        valor: String?,
        prazoMeses: Int?,
        taxa: String?,
        periodo: Periodo? = null,
        reserva: String? = null
    ) {
        val p = interpretarDitado(falado)
        assertEquals(falado, produto, p.produto)
        assertEquals(falado, cliente, p.cliente)
        assertEquals(falado, valor, p.valor?.toPlainString())
        assertEquals(falado, prazoMeses, p.prazoMeses)
        assertEquals(falado, taxa, p.taxas.singleOrNull()?.percentual?.toPlainString())
        assertEquals(falado, periodo, p.taxas.singleOrNull()?.periodo)
        assertEquals(falado, reserva, p.reserva?.toPlainString())
        assertEquals(falado, emptyList<Ambiguidade>(), p.ambiguidades)
    }

    @Test fun exemplosDoM154() {
        assertEquals("200000", texto("duzentos mil"))
        assertEquals("120 meses", texto("cento e vinte meses"))
        assertEquals("1,45%", texto("um vírgula quarenta e cinco por cento"))
    }

    @Test fun correcoesGuardamOriginal() {
        val falado = "duzentos mil em cento e vinte meses a um vírgula quarenta e cinco por cento ao mês"
        val n = normalizarDitado(falado)
        assertEquals(falado, n.original)
        assertEquals("200000 em 120 meses a 1,45% ao mês", n.texto)
        assertEquals(
            listOf(
                CorrecaoDitado("duzentos mil", "200000"),
                CorrecaoDitado("cento e vinte", "120"),
                CorrecaoDitado("um vírgula quarenta e cinco por cento", "1,45%")
            ),
            n.correcoes
        )
    }

    @Test fun composicoesEMisturas() {
        mapOf(
            "dois milhões e meio" to "2500000",
            "um milhão e meio" to "1500000",
            "meio milhão" to "500000",
            "um vírgula cinco milhão" to "1500000",
            "um milhão e duzentos mil" to "1200000",
            "dois mil quinhentos reais" to "2500 reais",
            "200 mil" to "200000",
            "2,5 milhões" to "2500000",
            "1 milhão e 500 mil" to "1500000",
            "cento e 20 mil" to "cento e 20000",
            "mil e quinhentos" to "1500",
            "meio por cento" to "0,5%",
            "um e meio por cento" to "1,5%",
            "um vírgula zero cinco por cento" to "1,05%",
            "cem por cento" to "100%",
            "12 por cento" to "12%",
            "duzentos mil e cento e vinte meses" to "200000 e 120 meses",
            "doze meses" to "12 meses",
            "um ano" to "1 ano"
        ).forEach { (falado, esperado) -> assertEquals(falado, esperado, texto(falado)) }
    }

    @Test fun palavraSoltaNaoViraNumero() {
        val s = "um consórcio para a Padaria Dois Irmãos"
        assertEquals(s, texto(s))
        assertEquals("Padaria Dois Irmãos", interpretarDitado(s).cliente)
        assertEquals("R$ 200.000 em 12 meses", texto("R$ 200.000 em 12 meses"))
        assertTrue(normalizarDitado("R$ 200.000 em 12 meses").correcoes.isEmpty())
    }

    @Test fun dezPedidosDitados() {
        confere(
            "consórcio para a Padaria Aurora, duzentos mil reais em cento e vinte meses, taxa de administração de dezoito por cento, reserva de dois por cento",
            "Consórcio",
            "Padaria Aurora",
            "200000",
            120,
            "18",
            reserva = "2"
        )
        confere(
            "capital de giro para a Oficina Horizonte de oitenta mil reais em vinte e quatro meses a um vírgula quarenta e cinco por cento ao mês",
            "Capital de giro",
            "Oficina Horizonte",
            "80000",
            24,
            "1.45",
            Periodo.MES
        )
        confere(
            "antecipação de cinquenta mil reais para Mercado Ipê, três meses, taxa de dois por cento ao mês",
            "Antecipação",
            "Mercado Ipê",
            "50000",
            3,
            "2",
            Periodo.MES
        )
        confere(
            "comparar SAC e Price, cliente Construtora Vale Azul, valor de dois milhões e meio, prazo de dez anos, juros de doze por cento ao ano",
            "SAC × Price",
            "Construtora Vale Azul",
            "2500000",
            120,
            "12",
            Periodo.ANO
        )
        confere(
            "consórcio empresa Transportes Lumen, crédito de 350 mil, 180 meses, taxa de vinte e um por cento",
            "Consórcio",
            "Transportes Lumen",
            "350000",
            180,
            "21"
        )
        confere(
            "capital de giro de um milhão e duzentos mil reais para a Indústria Norte em três anos com taxa mensal de dois vírgula um por cento",
            "Capital de giro",
            "Indústria Norte",
            "1200000",
            36,
            "2.1",
            Periodo.MES
        )
        confere(
            "antecipar quinze mil e quinhentos reais em dois meses a três por cento a.m.",
            "Antecipação",
            null,
            "15500",
            2,
            "3",
            Periodo.MES
        )
        confere(
            "financiamento price de R$ 90 mil para Clínica Sol em quatro anos e meio a 1,2% ao mês",
            "SAC × Price",
            "Clínica Sol",
            "90000",
            54,
            "1.2",
            Periodo.MES
        )
        confere(
            "consórcio para Fazenda Boa Vista, meio milhão, duzentos meses, administração de 16,5 por cento, fundo de reserva 3",
            "Consórcio",
            "Fazenda Boa Vista",
            "500000",
            200,
            "16.5",
            reserva = "3"
        )
        confere(
            "capital de giro, quarenta e cinco mil reais, dezoito meses, juros de um e meio por cento ao mês, cliente Studio Mar",
            "Capital de giro",
            "Studio Mar",
            "45000",
            18,
            "1.5",
            Periodo.MES
        )
    }

    @Test fun moedaSoQuandoDita() {
        assertEquals("BRL", interpretarDitado("cem mil reais").moeda)
        assertEquals("USD", interpretarDitado("cem mil dólares").moeda)
        assertNull(interpretarDitado("cem mil").moeda)
    }

    @Test fun taxaSemPeriodoEhAmbigua() {
        for (s in listOf("capital de giro taxa de 12", "capital de giro a doze por cento")) {
            val p = interpretarDitado(s)
            assertEquals(s, null, p.taxas.single().periodo)
            assertEquals(s, listOf(CampoDitado.TAXA), p.ambiguidades.map { it.campo })
        }
    }

    @Test fun prazoSemUnidadeNaoConverte() {
        for (s in listOf("prazo 10", "prazo de dez", "em 120 parcelas")) {
            val p = interpretarDitado(s)
            assertNull(s, p.unidadePrazo)
            assertNull(s, p.prazoMeses)
            assertEquals(s, listOf(CampoDitado.PRAZO), p.ambiguidades.map { it.campo })
        }
        val anos = interpretarDitado("prazo de dez anos")
        assertEquals("10", anos.prazo?.toPlainString())
        assertEquals(Periodo.ANO, anos.unidadePrazo)
    }

    @Test fun doisValoresOuDoisProdutosPedemEscolha() {
        val p = interpretarDitado("consórcio ou capital de giro de cem mil reais ou duzentos mil reais")
        assertNull(p.produto)
        assertNull(p.valor)
        assertEquals(listOf(CampoDitado.PRODUTO, CampoDitado.VALOR), p.ambiguidades.map { it.campo })
    }
}
