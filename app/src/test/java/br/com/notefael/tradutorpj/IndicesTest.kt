package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M16 · sem rede e sem dado de cliente. O transporte é falso. */
class IndicesTest {
    private val hoje = LocalDate.of(2026, 12, 12)

    @Test fun catalogoTemAsQuatroSeries() {
        assertEquals(listOf(432, 12, 433, 226), SerieOficial.entries.map { it.codigo })
        assertEquals(4, SerieOficial.entries.map { it.codigo }.toSet().size)
        SerieOficial.entries.forEach {
            assertTrue(it.unidade.isNotBlank() && it.orgao.isNotBlank() && it.significado.isNotBlank() && it.ficha.startsWith("https://"))
        }
        assertEquals("% a.a.", SerieOficial.SELIC.unidade)
        assertEquals("% a.d.", SerieOficial.CDI.unidade)
        assertEquals("% a.m.", SerieOficial.IPCA.unidade)
        assertEquals("% a.m.", SerieOficial.TR.unidade)
        assertEquals(PeriodicidadeSerie.MENSAL, SerieOficial.IPCA.periodicidade)
        assertEquals(PeriodicidadeSerie.DIARIA, SerieOficial.CDI.periodicidade)
    }

    @Test fun urlSoLevaOCodigoDaSerie() {
        val url = urlUltimo(SerieOficial.IPCA)
        assertEquals("https://api.bcb.gov.br/dados/serie/bcdata.sgs.433/dados/ultimos/1?formato=json", url)
        assertFalse(url.contains("cliente") || url.contains("cpf") || url.contains("cnpj") || url.contains("@"))
        assertEquals(
            setOf(432, 12, 433, 226),
            SerieOficial.entries.map { urlUltimo(it).substringAfter("bcdata.sgs.").substringBefore("/").toInt() }.toSet()
        )
    }

    @Test fun consultaSomenteAsSeriesPedidas() {
        val urls = mutableListOf<String>()
        val cliente = cliente { url ->
            urls += url
            ponto("10/12/2026", "0.050788")
        }
        val resultados = cliente.consultar(listOf(SerieOficial.CDI))
        assertEquals(listOf(urlUltimo(SerieOficial.CDI)), urls)
        assertTrue(resultados.single() is ResultadoIndice.Confirmado)
        assertTrue(urls.none { it.contains("432") || it.contains("433") || it.contains("226") })
    }

    @Test fun decimalComPonto() {
        val leitura = confirmado(SerieOficial.CDI, ponto("10/12/2026", "0.050788"))
        assertEquals(BigDecimal("0.050788"), leitura.valor)
        assertEquals(LocalDate.of(2026, 12, 10), leitura.dataReferencia)
        assertEquals(hoje, leitura.dataObtencao)
        assertEquals(SerieOficial.CDI.orgao, leitura.orgao)
        assertEquals(SerieOficial.CDI, leitura.serie)
        assertNull(leitura.dataFim)
    }

    @Test fun decimalComVirgula() {
        val leitura = confirmado(SerieOficial.SELIC, ponto("10/12/2026", "13,75"))
        assertEquals(BigDecimal("13.75"), leitura.valor)
        assertTrue(leitura.valor.compareTo(BigDecimal("13.750")) == 0)
    }

    @Test fun trConservaDataFim() {
        val leitura = confirmado(SerieOficial.TR, """[{"data":"10/12/2026","dataFim":"10/01/2027","valor":"0.1440"}]""")
        assertEquals(BigDecimal("0.1440"), leitura.valor)
        assertEquals(LocalDate.of(2026, 12, 10), leitura.dataReferencia)
        assertEquals(LocalDate.of(2027, 1, 10), leitura.dataFim)
    }

    @Test fun respostaVaziaNaoInventaValor() {
        val r = cliente { "[]" }.consultar(listOf(SerieOficial.IPCA)).single()
        val falha = r as ResultadoIndice.Falha
        assertEquals(FalhaConsulta.RESPOSTA_VAZIA, falha.motivo)
        assertEquals(SerieOficial.IPCA, falha.serie)
    }

    @Test fun respostaVaziaNaoReaproveitaValorAnterior() {
        var corpo = ponto("01/11/2026", "0.36")
        val cliente = cliente { corpo }
        assertTrue(cliente.consultar(listOf(SerieOficial.IPCA)).single() is ResultadoIndice.Confirmado)
        corpo = "[]"
        val falha = cliente.consultar(listOf(SerieOficial.IPCA)).single() as ResultadoIndice.Falha
        assertEquals(FalhaConsulta.RESPOSTA_VAZIA, falha.motivo)
    }

    @Test fun serieDefasadaConservaADataAntiga() {
        val leitura = (cliente { ponto("01/11/2026", "0.050788") }.consultar(listOf(SerieOficial.CDI)).single() as ResultadoIndice.Defasado).leitura
        assertEquals(BigDecimal("0.050788"), leitura.valor)
        assertEquals(LocalDate.of(2026, 11, 1), leitura.dataReferencia)
        assertEquals(hoje, leitura.dataObtencao)
        assertTrue(serieDefasada(SerieOficial.CDI, leitura.dataReferencia, hoje))
    }

    /** Explicador antigo pode ter guardado a data futura da meta; consulta nova não a usa mais. */
    @Test fun dataFuturaJaGravadaNaoEDefasada() {
        assertFalse(serieDefasada(SerieOficial.SELIC, LocalDate.of(2027, 1, 27), hoje))
    }

    @Test fun ipcaDeNovembroAindaVigenteEmDezembro() {
        val r = cliente { ponto("01/11/2026", "0.36") }.consultar(listOf(SerieOficial.IPCA)).single()
        assertTrue(r is ResultadoIndice.Confirmado)
        assertEquals(BigDecimal("0.36"), (r as ResultadoIndice.Confirmado).leitura.valor)
    }

    @Test fun ipcaAtrasadoFicaDefasado() {
        val r = cliente { ponto("01/09/2026", "0.14") }.consultar(listOf(SerieOficial.IPCA)).single()
        val leitura = (r as ResultadoIndice.Defasado).leitura
        assertEquals(LocalDate.of(2026, 9, 1), leitura.dataReferencia)
        assertEquals(BigDecimal("0.14"), leitura.valor)
    }

    @Test fun quedaDeConexaoNaoApagaOAvisoDeDefasado() {
        var falhar = false
        val cliente = cliente { if (falhar) throw IOException("sem rede") else ponto("01/11/2026", "0.050788") }
        assertTrue(cliente.consultar(listOf(SerieOficial.CDI)).single() is ResultadoIndice.Defasado)
        falhar = true
        val texto = textoDosIndices(cliente.consultar(listOf(SerieOficial.CDI)))
        assertTrue(texto, texto.endsWith("último confirmado; consulta nova indisponível; defasado"))
    }

    @Test fun leituraVigenteEnvelheceSemConexaoEPassaAAvisar() {
        var falhar = false
        var dia = hoje
        val cliente = ClienteSgs(TransporteSgs { if (falhar) throw IOException("sem rede") else ponto("10/12/2026", "0.050788") }, hoje = { dia })
        cliente.consultar(listOf(SerieOficial.CDI))
        falhar = true
        dia = LocalDate.of(2026, 12, 17)
        assertFalse(textoDosIndices(cliente.consultar(listOf(SerieOficial.CDI))).contains("defasado"))
        dia = LocalDate.of(2026, 12, 18)
        assertTrue(textoDosIndices(cliente.consultar(listOf(SerieOficial.CDI))).endsWith("; defasado"))
    }

    @Test fun indisponivelDevolveUltimoConfirmadoComAsDatasOriginais() {
        var falhar = false
        var dia = hoje
        val cliente = ClienteSgs(
            TransporteSgs {
                if (falhar) throw IOException("sem rede")
                ponto("10/12/2026", "13.75")
            },
            hoje = { dia }
        )
        val primeira = (cliente.consultar(listOf(SerieOficial.SELIC)).single() as ResultadoIndice.Confirmado).leitura
        falhar = true
        dia = LocalDate.of(2026, 12, 20)
        val ultima = (cliente.consultar(listOf(SerieOficial.SELIC)).single() as ResultadoIndice.UltimoConfirmado).leitura
        assertEquals(BigDecimal("13.75"), ultima.valor)
        assertEquals(primeira.dataReferencia, ultima.dataReferencia)
        assertEquals(primeira.dataObtencao, ultima.dataObtencao)
        assertEquals(LocalDate.of(2026, 12, 12), ultima.dataObtencao)
        assertEquals(0, ultima.valor.compareTo(primeira.valor))
    }

    @Test fun indisponivelSemHistoricoFalhaENaoLanca() {
        val r = cliente { throw IOException("bcb fora") }.consultar(listOf(SerieOficial.TR)).single()
        assertEquals(FalhaConsulta.INDISPONIVEL, (r as ResultadoIndice.Falha).motivo)
    }

    @Test fun falhaDeUmaSerieNaoImpedeAOutra() {
        val cliente = cliente { url ->
            if (url.contains("bcdata.sgs.12")) throw IOException("cdi fora")
            ponto("10/12/2026", "13.75")
        }
        val resultados = cliente.consultar(listOf(SerieOficial.SELIC, SerieOficial.CDI))
        assertTrue(resultados[0] is ResultadoIndice.Confirmado)
        assertEquals(FalhaConsulta.INDISPONIVEL, (resultados[1] as ResultadoIndice.Falha).motivo)
    }

    @Test fun corpoIlegivelNaoViraNumero() {
        listOf("", "erro", "{\"valor\":\"1\"}", """[{"data":"32/12/2026","valor":"1.0"}]""", """[{"data":"10/12/2026","valor":"1.234,56"}]""").forEach { corpo ->
            val r = cliente { corpo }.consultar(listOf(SerieOficial.TR)).single()
            assertEquals(corpo, FalhaConsulta.ILEGIVEL, (r as ResultadoIndice.Falha).motivo)
        }
    }

    @Test fun premissasNaoSeMisturam() {
        val premissas: List<Premissa> = listOf(
            Premissa.DadoOficial(confirmado(SerieOficial.IPCA, ponto("01/11/2026", "0.36"))),
            Premissa.EntradaGerente("prazo de 120 meses dito na conversa"),
            Premissa.Hipotese("administração de 15% se o regulamento não vier")
        )
        val rotulos = premissas.map { premissa ->
            when (premissa) {
                is Premissa.DadoOficial -> "oficial:${premissa.leitura.serie.codigo}"
                is Premissa.EntradaGerente -> "gerente"
                is Premissa.Hipotese -> "hipotese"
            }
        }
        assertEquals(listOf("oficial:433", "gerente", "hipotese"), rotulos)
    }

    @Test fun dozePorCentoAoAnoNaoViraUmPorCentoAoMes() {
        val mes = anualParaMensal(BigDecimal("12"))
        assertEquals(CASAS_TAXA_CONVERTIDA, mes.scale())
        assertEquals(BigDecimal("0.948879"), mes)
        assertEquals(BigDecimal("11.999996"), mensalParaAnual(mes))
        assertTrue(mes.compareTo(BigDecimal.ONE) != 0)
    }

    @Test fun taxaZeroPermaneceZero() {
        assertEquals(BigDecimal("0.000000"), anualParaMensal(BigDecimal.ZERO))
        assertEquals(BigDecimal("0.000000"), mensalParaAnual(BigDecimal.ZERO))
    }

    @Test fun premissaConsultaSoASeriePertinente() {
        assertEquals(listOf(SerieOficial.TR), seriesPertinentes("Consórcio", "contrato de 120 meses para a Oficina Leste"))
        assertEquals(listOf(SerieOficial.SELIC, SerieOficial.TR), seriesPertinentes("Consórcio", "compare com a Selic"))
        assertEquals(listOf(SerieOficial.SELIC, SerieOficial.IPCA), seriesPertinentes("SAC × Price", "financiamento de 60 meses"))
        assertEquals(listOf(SerieOficial.CDI), seriesPertinentes("Antecipação", "12 meses, sem citar outra série"))
        assertEquals(listOf(SerieOficial.CDI), seriesPertinentes("Capital de giro", "giro fictício"))
        assertEquals(emptyList<SerieOficial>(), seriesPertinentes("Tema livre", "compra de um torno fictício"))
        assertEquals(emptyList<SerieOficial>(), seriesPertinentes("Tema livre", "prazo de 12 meses e código 120"))
        assertEquals(listOf(SerieOficial.SELIC, SerieOficial.CDI, SerieOficial.IPCA), seriesPertinentes("SAC × Price", "inclua o SGS 12"))
    }

    @Test fun textoNaoInventaValorEIndisponibilidadeNaoLanca() {
        var falhar = false
        var dia = hoje
        val cliente = ClienteSgs(
            TransporteSgs { url ->
                assertFalse(url.contains("Oficina") || url.contains("Leste") || url.contains("@"))
                if (falhar) throw IOException("sem rede")
                ponto("10/12/2026", "0.050788")
            },
            hoje = { dia }
        )
        val pedido = "Antecipar recebíveis fictícios da Oficina Leste"
        val primeiro = indicesOficiais("Antecipação", pedido, cliente)
        assertTrue(primeiro.contains("0.050788"))
        assertTrue(primeiro.contains("SGS 12"))
        assertTrue(primeiro.contains("10/12/2026"))
        assertTrue(primeiro.contains("12/12/2026"))
        assertTrue(primeiro.contains("confirmado"))
        assertFalse(primeiro.contains("432") || primeiro.contains("433") || primeiro.contains("226"))
        assertFalse(primeiro.contains("Oficina"))
        falhar = true
        dia = LocalDate.of(2026, 12, 20)
        val segundo = indicesOficiais("Antecipação", pedido, cliente)
        assertTrue(segundo.contains("0.050788"))
        assertTrue(segundo.contains("último confirmado"))
        assertTrue(segundo.contains("12/12/2026"))
        assertFalse(segundo.contains("20/12/2026"))
        val semHistorico = indicesOficiais("Consórcio", "contrato de 120 meses", ClienteSgs(TransporteSgs { throw IOException("fora") }, hoje = { hoje }))
        assertTrue(semHistorico.contains("SGS 226"))
        assertTrue(semHistorico.contains("Sem valor."))
        assertFalse(Regex("\\d+[.,]\\d+").containsMatchIn(semHistorico))
        val vazio = indicesOficiais("Tema livre", "torno fictício", ClienteSgs(TransporteSgs { error("não consultar") }, hoje = { hoje }))
        assertTrue(vazio.contains("nenhuma série"))
        val ilegivel = textoDosIndices(listOf(ResultadoIndice.Falha(SerieOficial.IPCA, FalhaConsulta.ILEGIVEL)))
        assertTrue(ilegivel.contains("Sem valor."))
        assertFalse(ilegivel.contains("0.36"))
    }

    @Test fun variacaoNegativaNaoMultiplicaPorDoze() {
        val anual = mensalParaAnual(BigDecimal("-0.32"))
        assertTrue(anual < BigDecimal.ZERO)
        assertTrue(anual > BigDecimal("-3.84"))
        assertEquals(CASAS_TAXA_CONVERTIDA, anual.scale())
    }

    private fun cliente(corpo: (String) -> String) = ClienteSgs(TransporteSgs { corpo(it) }, hoje = { hoje })

    private fun confirmado(serie: SerieOficial, corpo: String): LeituraOficial {
        val r = cliente { corpo }.consultar(listOf(serie)).single()
        return (r as ResultadoIndice.Confirmado).leitura
    }

    private fun ponto(data: String, valor: String) = """[{"data":"$data","valor":"$valor"}]"""

    /** Formas vistas no SGS real em 23/12/2026: 304 sem corpo e meta Selic com data futura. */
    @Test fun respostaSemCorpoOuComDataFuturaUsaOUltimoPontoAteHoje() {
        val hoje = LocalDate.of(2026, 12, 23)
        val janela = """[{"data":"22/12/2026","valor":"13.75"},{"data":"23/12/2026","valor":"13.75"}]"""
        for (curta in listOf<() -> String>({ throw Falha(304) }, { """[{"data":"27/01/2027","valor":"13.75"}]""" })) {
            val urls = mutableListOf<String>()
            val cliente = ClienteSgs({ url ->
                urls += url
                if ("ultimos" in url) curta() else janela
            }, { hoje })
            val lida = cliente.consultar(listOf(SerieOficial.SELIC)).single() as ResultadoIndice.Confirmado
            assertEquals(hoje, lida.leitura.dataReferencia)
            assertEquals(listOf(urlUltimo(SerieOficial.SELIC), urlRecente(SerieOficial.SELIC, hoje)), urls)
            assertTrue(urls.last().endsWith("&dataInicial=08/12/2026&dataFinal=23/12/2026"))
        }
    }

    @Test fun semRedeNaoTentaDeNovoEDataFuturaNuncaViraReferencia() {
        val hoje = LocalDate.of(2026, 12, 23)
        var chamadas = 0
        val semRede = ClienteSgs({
            chamadas++
            throw java.io.IOException()
        }, { hoje })
        assertTrue(semRede.consultar(listOf(SerieOficial.TR)).single() is ResultadoIndice.Falha)
        assertEquals(1, chamadas)
        val soFuturo = ClienteSgs({ """[{"data":"27/01/2027","valor":"13.75"}]""" }, { hoje })
        assertTrue(soFuturo.consultar(listOf(SerieOficial.SELIC)).single() is ResultadoIndice.Falha)
    }
}
