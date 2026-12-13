package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

/** M17 · dados fictícios. Recálculo independente dos casos de referência. */
class ConferenciaTest {
    @Test fun premissasDeUnidadePrecisaoEToleranciaPorResultado() {
        assertEquals("BRL", UNIDADE_CONFERENCIA)
        assertEquals(2, ESCALA_CENTAVOS_CONFERENCIA)
        assertEquals(RoundingMode.HALF_UP, ARREDONDAMENTO_CONFERENCIA)
        assertEquals(BigDecimal("1.01"), arredondarCentavos(BigDecimal("1.005")))
        assertEquals(BigDecimal("1.00"), arredondarCentavos(BigDecimal("1.004")))
        val monetarios = CampoConferencia.entries.filter { it.monetario }.toSet()
        assertEquals(monetarios, TOLERANCIA_POR_RESULTADO.keys)
        monetarios.forEach { assertEquals(0, BigDecimal("0.005").compareTo(TOLERANCIA_POR_RESULTADO.getValue(it))) }
    }

    @Test fun consorcioReferencia196667() {
        val laudo = conferir(consorcio())
        assertEquals(ClassificacaoConferencia.Verificado, laudo.classificacao)
        assertFalse(laudo.admiteLiberacaoManual)
        assertTrue(laudo.camposAfetados.isEmpty())
        assertCentavos("1966.67", laudo.item(CampoConferencia.PARCELA_CONSORCIO))
        assertCentavos("32000.00", laudo.item(CampoConferencia.ADMINISTRACAO))
        assertCentavos("4000.00", laudo.item(CampoConferencia.FUNDO_RESERVA))
        assertCentavos("40000.00", laudo.item(CampoConferencia.LANCE))
        assertCentavos("236000.00", laudo.item(CampoConferencia.TOTAL_CONSORCIO))
        assertEquals(BigDecimal("236000.40"), BigDecimal("1966.67").multiply(BigDecimal(120)).setScale(2))
        assertEquals(1966.67, resultadoEsperado("Consórcio", 200000.0, 120, 16.0, 2.0)!!, 0.005)
    }

    @Test fun consorcioSemFundoFica193333ELanceNaoEntraNaParcela() {
        val semFundo = conferir(consorcio(reserva = "0", lance = "0"))
        assertCentavos("1933.33", semFundo.item(CampoConferencia.PARCELA_CONSORCIO))
        assertCentavos("0.00", semFundo.item(CampoConferencia.FUNDO_RESERVA))
        assertCentavos("232000.00", semFundo.item(CampoConferencia.TOTAL_CONSORCIO))
        val lanceCheio = conferir(consorcio(lance = "100"))
        assertCentavos("1966.67", lanceCheio.item(CampoConferencia.PARCELA_CONSORCIO))
        assertCentavos("200000.00", lanceCheio.item(CampoConferencia.LANCE))
    }

    @Test fun sac623333EPrice501363() {
        val laudo = conferir(financiamento())
        assertEquals(ClassificacaoConferencia.Verificado, laudo.classificacao)
        assertFalse(laudo.admiteLiberacaoManual)
        assertCentavos("6233.33", laudo.item(CampoConferencia.SAC_PRIMEIRA))
        assertCentavos("3381.67", laudo.item(CampoConferencia.SAC_ULTIMA))
        assertCentavos("88450.00", laudo.item(CampoConferencia.JUROS_SAC))
        assertCentavos("288450.00", laudo.item(CampoConferencia.TOTAL_SAC))
        assertCentavos("5013.63", laudo.item(CampoConferencia.PARCELA_PRICE))
        assertCentavos("300817.92", laudo.item(CampoConferencia.TOTAL_PRICE))
        assertCentavos("100817.92", laudo.item(CampoConferencia.JUROS_PRICE))
        assertEquals(5013.63196640579, laudo.item(CampoConferencia.PARCELA_PRICE).exato.toDouble(), 1e-6)
        assertEquals(BigDecimal("300817.80"), BigDecimal("5013.63").multiply(BigDecimal(60)).setScale(2))
        assertEquals(5013.63, resultadoEsperado("SAC × Price", 200000.0, 60, 1.45, 0.0)!!, 0.005)
        val informado = conferir(
            financiamento(
                informados = mapOf(
                    CampoConferencia.PARCELA_PRICE to BigDecimal("5013.63"),
                    CampoConferencia.SAC_PRIMEIRA to BigDecimal("6233.33"),
                ),
            ),
        )
        assertEquals(ClassificacaoConferencia.Verificado, informado.classificacao)
    }

    @Test fun umCentavoNaReferenciaPublicadaViraInconsistencia() {
        val laudo = conferir(
            financiamento(
                informados = mapOf(
                    CampoConferencia.PARCELA_PRICE to BigDecimal("5013.64"),
                    CampoConferencia.SAC_PRIMEIRA to BigDecimal("6233.34"),
                ),
            ),
        )
        assertEquals(ClassificacaoConferencia.Inconsistencia, laudo.classificacao)
        assertFalse(laudo.admiteLiberacaoManual)
        assertTrue(laudo.camposAfetados.containsAll(listOf(CampoConferencia.PARCELA_PRICE, CampoConferencia.SAC_PRIMEIRA)))
        assertTrue(laudo.justificativa.isNotBlank())
        val consorcio = conferir(consorcio(informados = mapOf(CampoConferencia.PARCELA_CONSORCIO to BigDecimal("1966.68"))))
        assertEquals(ClassificacaoConferencia.Inconsistencia, consorcio.classificacao)
        assertFalse(consorcio.admiteLiberacaoManual)
        assertTrue(consorcio.camposAfetados.contains(CampoConferencia.PARCELA_CONSORCIO))
    }

    @Test fun umCentavoAlemDaToleranciaViraInconsistencia() {
        val base = conferir(financiamento())
        val item = base.item(CampoConferencia.PARCELA_PRICE)
        val noLimite = item.exato.add(item.tolerancia)
        val alem = noLimite.add(BigDecimal("0.01"))
        assertEquals(
            ClassificacaoConferencia.Verificado,
            conferir(financiamento(informados = mapOf(CampoConferencia.PARCELA_PRICE to noLimite))).classificacao,
        )
        val fora = conferir(financiamento(informados = mapOf(CampoConferencia.PARCELA_PRICE to alem)))
        assertEquals(ClassificacaoConferencia.Inconsistencia, fora.classificacao)
        assertFalse(fora.admiteLiberacaoManual)
        assertEquals(listOf(CampoConferencia.PARCELA_PRICE), fora.camposAfetados)
        assertTrue(fora.justificativa.contains("parcela Price"))
        val deNovo = conferir(financiamento(informados = mapOf(CampoConferencia.PARCELA_PRICE to alem)))
        assertEquals(ClassificacaoConferencia.Inconsistencia, deNovo.classificacao)
        assertFalse(deNovo.admiteLiberacaoManual)
    }

    @Test fun formulaSemProvaFicaEmRevisaoEDivergenciaNaoLibera() {
        val inedita = conferir(
            EntradaConferencia("Tema inédito", BigDecimal("1000"), 12, BigDecimal("1")),
        )
        assertEquals(ClassificacaoConferencia.RevisaoNecessaria, inedita.classificacao)
        assertTrue(inedita.admiteLiberacaoManual)
        assertEquals(listOf(CampoConferencia.FORMULA), inedita.camposAfetados)
        assertTrue(inedita.itens.isEmpty())
        assertTrue(inedita.justificativa.contains("prova"))

        val catalogoSemProva = conferir(consorcio(temProva = false))
        assertEquals(ClassificacaoConferencia.RevisaoNecessaria, catalogoSemProva.classificacao)
        assertTrue(catalogoSemProva.admiteLiberacaoManual)
        assertEquals(listOf(CampoConferencia.FORMULA), catalogoSemProva.camposAfetados)
        assertCentavos("1966.67", catalogoSemProva.item(CampoConferencia.PARCELA_CONSORCIO))

        val divergente = conferir(
            consorcio(temProva = false, informados = mapOf(CampoConferencia.PARCELA_CONSORCIO to BigDecimal("1966.68"))),
        )
        assertEquals(ClassificacaoConferencia.Inconsistencia, divergente.classificacao)
        assertFalse(divergente.admiteLiberacaoManual)

        val ineditaComZero = conferir(EntradaConferencia("Tema inédito", BigDecimal.ZERO, 12, BigDecimal.ZERO))
        assertEquals(ClassificacaoConferencia.Inconsistencia, ineditaComZero.classificacao)
        assertFalse(ineditaComZero.admiteLiberacaoManual)
        assertTrue(ineditaComZero.camposAfetados.contains(CampoConferencia.VALOR))
    }

    @Test fun valorZeroPrazoInvalidoETaxaNula() {
        val zero = conferir(financiamento(valor = "0"))
        assertEquals(ClassificacaoConferencia.Inconsistencia, zero.classificacao)
        assertEquals(listOf(CampoConferencia.VALOR), zero.camposAfetados)
        assertTrue(zero.justificativa.contains("zero"))
        assertTrue(zero.itens.isEmpty())
        assertFalse(zero.admiteLiberacaoManual)

        listOf(0, -1, 1201).forEach { prazo ->
            val laudo = conferir(financiamento(prazo = prazo))
            assertEquals(ClassificacaoConferencia.Inconsistencia, laudo.classificacao)
            assertTrue(laudo.camposAfetados.contains(CampoConferencia.PRAZO))
            assertFalse(laudo.admiteLiberacaoManual)
        }

        val combinado = conferir(financiamento(valor = "0", prazo = 0, taxa = "0"))
        assertEquals(ClassificacaoConferencia.Inconsistencia, combinado.classificacao)
        assertTrue(combinado.camposAfetados.containsAll(listOf(CampoConferencia.VALOR, CampoConferencia.PRAZO)))
        assertFalse(combinado.camposAfetados.contains(CampoConferencia.TAXA))

        val giro = conferir(EntradaConferencia("Capital de giro", BigDecimal("12000"), 12, BigDecimal.ZERO))
        assertEquals(ClassificacaoConferencia.Verificado, giro.classificacao)
        assertCentavos("1000.00", giro.item(CampoConferencia.PARCELA_GIRO))
        assertCentavos("12000.00", giro.item(CampoConferencia.TOTAL_GIRO))
        assertCentavos("0.00", giro.item(CampoConferencia.JUROS_GIRO))

        val semJuros = conferir(financiamento(taxa = "0"))
        assertCentavos("3333.33", semJuros.item(CampoConferencia.PARCELA_PRICE))
        assertCentavos("3333.33", semJuros.item(CampoConferencia.SAC_PRIMEIRA))
        assertCentavos("3333.33", semJuros.item(CampoConferencia.SAC_ULTIMA))
        assertCentavos("200000.00", semJuros.item(CampoConferencia.TOTAL_PRICE))
        assertCentavos("200000.00", semJuros.item(CampoConferencia.TOTAL_SAC))
        assertCentavos("0.00", semJuros.item(CampoConferencia.JUROS_PRICE))
        assertCentavos("0.00", semJuros.item(CampoConferencia.JUROS_SAC))
        assertEquals(BigDecimal("199999.80"), BigDecimal("3333.33").multiply(BigDecimal(60)).setScale(2))
    }

    @Test fun capitalDeGiroAntecipacaoEDescontoMaiorQueOValor() {
        val giro = conferir(EntradaConferencia("Capital de giro", BigDecimal("200000"), 60, BigDecimal("1.45")))
        assertCentavos("5013.63", giro.item(CampoConferencia.PARCELA_GIRO))
        assertCentavos("300817.92", giro.item(CampoConferencia.TOTAL_GIRO))
        assertEquals(ClassificacaoConferencia.Verificado, giro.classificacao)

        val antecipacao = conferir(EntradaConferencia("Antecipação", BigDecimal("1000"), 2, BigDecimal("1")))
        assertCentavos("980.00", antecipacao.item(CampoConferencia.LIQUIDO))
        assertCentavos("20.00", antecipacao.item(CampoConferencia.DESCONTO))
        assertEquals(980.0, resultadoEsperado("Antecipação", 1000.0, 2, 1.0, 0.0)!!, 0.005)

        val taxaNula = conferir(EntradaConferencia("Antecipação", BigDecimal("1000"), 2, BigDecimal.ZERO))
        assertCentavos("1000.00", taxaNula.item(CampoConferencia.LIQUIDO))
        assertCentavos("0.00", taxaNula.item(CampoConferencia.DESCONTO))

        val igual = conferir(EntradaConferencia("Antecipação", BigDecimal("1000"), 2, BigDecimal("50")))
        assertEquals(ClassificacaoConferencia.Verificado, igual.classificacao)
        assertCentavos("0.00", igual.item(CampoConferencia.LIQUIDO))
        assertCentavos("1000.00", igual.item(CampoConferencia.DESCONTO))

        val maior = conferir(EntradaConferencia("Antecipação", BigDecimal("1000"), 2, BigDecimal("60")))
        assertEquals(ClassificacaoConferencia.Inconsistencia, maior.classificacao)
        assertEquals(listOf(CampoConferencia.DESCONTO), maior.camposAfetados)
        assertTrue(maior.justificativa.contains("Desconto maior"))
        assertTrue(maior.itens.isEmpty())
        assertFalse(maior.admiteLiberacaoManual)

        val combinado = conferir(
            EntradaConferencia(
                "Antecipação",
                BigDecimal("1000"),
                3,
                BigDecimal("40"),
                reservaPercentual = BigDecimal("21"),
            ),
        )
        assertEquals(ClassificacaoConferencia.Inconsistencia, combinado.classificacao)
        assertTrue(combinado.camposAfetados.containsAll(listOf(CampoConferencia.RESERVA, CampoConferencia.DESCONTO)))
        assertFalse(combinado.admiteLiberacaoManual)
    }

    @Test fun minimoMaximoEUmMes() {
        val minimo = conferir(EntradaConferencia("Capital de giro", BigDecimal.ONE, 1, BigDecimal.ZERO))
        assertEquals(ClassificacaoConferencia.Verificado, minimo.classificacao)
        assertCentavos("1.00", minimo.item(CampoConferencia.PARCELA_GIRO))

        val maximo = conferir(EntradaConferencia("Capital de giro", BigDecimal("10000000000"), 1200, BigDecimal.ZERO))
        assertEquals(ClassificacaoConferencia.Verificado, maximo.classificacao)
        assertCentavos("8333333.33", maximo.item(CampoConferencia.PARCELA_GIRO))
        assertCentavos("10000000000.00", maximo.item(CampoConferencia.TOTAL_GIRO))

        val taxaCheia = conferir(EntradaConferencia("Capital de giro", BigDecimal("1000"), 1, BigDecimal("1000")))
        assertCentavos("11000.00", taxaCheia.item(CampoConferencia.PARCELA_GIRO))
        assertCentavos("10000.00", taxaCheia.item(CampoConferencia.JUROS_GIRO))

        val reservaCheia = conferir(consorcio(reserva = "20", lance = "100"))
        assertCentavos("2266.67", reservaCheia.item(CampoConferencia.PARCELA_CONSORCIO))
        assertCentavos("40000.00", reservaCheia.item(CampoConferencia.FUNDO_RESERVA))
        assertEquals(ClassificacaoConferencia.Verificado, reservaCheia.classificacao)

        val umMes = conferir(financiamento(valor = "1000", prazo = 1, taxa = "1.45"))
        assertCentavos("1014.50", umMes.item(CampoConferencia.PARCELA_PRICE))
        assertCentavos("1014.50", umMes.item(CampoConferencia.SAC_PRIMEIRA))
        assertCentavos("1014.50", umMes.item(CampoConferencia.SAC_ULTIMA))
        assertCentavos("14.50", umMes.item(CampoConferencia.JUROS_PRICE))

        listOf(
            CampoConferencia.VALOR to financiamento(valor = "0.99"),
            CampoConferencia.VALOR to financiamento(valor = "10000000000.01"),
            CampoConferencia.TAXA to financiamento(taxa = "-0.01"),
            CampoConferencia.TAXA to financiamento(taxa = "1000.01"),
            CampoConferencia.RESERVA to consorcio(reserva = "20.01"),
            CampoConferencia.LANCE_PERCENTUAL to consorcio(lance = "100.01"),
        ).forEach { (campo, entrada) ->
            val laudo = conferir(entrada)
            assertEquals(ClassificacaoConferencia.Inconsistencia, laudo.classificacao)
            assertTrue(laudo.camposAfetados.contains(campo))
            assertFalse(laudo.admiteLiberacaoManual)
        }
    }

    @Test fun revisaoMostraClassificacaoEInconsistenciaNaoAprova() {
        val consorcio = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"resultado":1966.67}"""
        val certo = laudoParaRevisao("Consórcio", consorcio)!!
        assertEquals(ClassificacaoConferencia.Verificado, certo.classificacao)
        assertTrue(podeAprovar(certo.classificacao))
        assertTrue(textoLaudo(certo).startsWith("Verificado."))

        val torto = laudoParaRevisao("Consórcio", consorcio.replace("1966.67", "1966.68"))!!
        assertEquals(ClassificacaoConferencia.Inconsistencia, torto.classificacao)
        assertFalse(torto.admiteLiberacaoManual)
        assertFalse(podeAprovar(torto.classificacao, conferenciaExplicita = true))
        assertTrue(textoLaudo(torto).contains("Inconsistência."))
        assertTrue(textoLaudo(torto).contains("Campos: parcela do consórcio"))

        val price = laudoParaRevisao("SAC × Price", """{"valor":200000,"prazo":60,"taxa":1.45,"resultado":5013.63}""")!!
        assertEquals(ClassificacaoConferencia.Verificado, price.classificacao)
        val giro = laudoParaRevisao("Capital de giro", """{"valor":200000,"prazo":60,"taxa":1.45,"resultado":5013.63}""")!!
        assertEquals(ClassificacaoConferencia.Verificado, giro.classificacao)
        val antecipado = laudoParaRevisao("Antecipação", """{"valor":1000,"prazo":2,"taxa":60,"resultado":0}""")!!
        assertEquals(ClassificacaoConferencia.Inconsistencia, antecipado.classificacao)
        assertTrue(textoLaudo(antecipado).contains("desconto"))

        val semProva = laudoDosNumeros("Consórcio", BigDecimal("200000"), 120, BigDecimal("16"), BigDecimal("2"), BigDecimal("20"), temProvaIndependente = false)
        assertEquals(ClassificacaoConferencia.RevisaoNecessaria, semProva.classificacao)
        assertTrue(semProva.admiteLiberacaoManual)
        assertFalse(podeAprovar(semProva.classificacao))
        assertTrue(podeAprovar(semProva.classificacao, conferenciaExplicita = true))
        assertTrue(textoLaudo(semProva).startsWith("Revisão necessária."))

        assertEquals(ClassificacaoConferencia.Inconsistencia, laudoParaRevisao("Consórcio", "{")!!.classificacao)
        assertNull(laudoParaRevisao("Tema inédito", consorcio))
        val semResultado = laudoParaRevisao("Consórcio", """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20}""")!!
        assertEquals(ClassificacaoConferencia.Verificado, semResultado.classificacao)
    }

    private fun assertCentavos(esperado: String, item: ItemConferencia) {
        assertEquals(BigDecimal(esperado).setScale(2), item.centavos)
        assertEquals(0, TOLERANCIA_POR_RESULTADO.getValue(item.campo).compareTo(item.tolerancia))
        assertEquals(ClassificacaoConferencia.Verificado, item.classificacao)
        assertTrue(item.justificativa.isNotBlank())
    }

    private fun consorcio(
        reserva: String = "2",
        lance: String = "20",
        informados: Map<CampoConferencia, BigDecimal> = emptyMap(),
        temProva: Boolean = true,
    ) = EntradaConferencia(
        produto = "Consórcio",
        valor = BigDecimal("200000"),
        prazo = 120,
        taxaPercentual = BigDecimal("16"),
        reservaPercentual = BigDecimal(reserva),
        lancePercentual = BigDecimal(lance),
        informados = informados,
        temProvaIndependente = temProva,
    )

    private fun financiamento(
        valor: String = "200000",
        prazo: Int = 60,
        taxa: String = "1.45",
        informados: Map<CampoConferencia, BigDecimal> = emptyMap(),
    ) = EntradaConferencia(
        produto = "SAC × Price",
        valor = BigDecimal(valor),
        prazo = prazo,
        taxaPercentual = BigDecimal(taxa),
        informados = informados,
    )
}
