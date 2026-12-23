package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoricoIndicesTest {
    private val hoje = LocalDate.of(2026, 12, 12)
    private fun ponto(data: String, valor: String) = """[{"data":"$data","valor":"$valor"}]"""

    private fun leitura(serie: SerieOficial, valor: String, referencia: LocalDate, consulta: LocalDate = referencia) = LeituraOficial(BigDecimal(valor), serie.orgao, serie, referencia, consulta)

    private val ipcaOutubro = leitura(SerieOficial.IPCA, "0.30", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 12))

    /** Último ponto e consulta por data são URLs diferentes. */
    private fun sgs(ultimo: String, porData: String = "[]") = TransporteSgs { url -> if ("ultimos" in url) ultimo else porData }

    private val semRede = TransporteSgs { throw IOException("sem rede") }

    private fun aprovada(vararg indices: LeituraOficial) = Ficha(
        id = "ficha-ficticia",
        grupo = "g",
        produto = "Capital de giro",
        cliente = "Padaria Fictícia",
        versao = 3,
        dados = JSONObject().put("valor", 10000).put("prazo", 12).put("taxa", 2).put("resultado", 945.6)
            .put("calculo", "original")
            .put("indices", textoDosIndices(indices.map { ResultadoIndice.Confirmado(it) })).toString(),
        data = 1000L,
        aprovada = true
    )

    @Test fun textoDoExplicadorVoltaComoObservacao() {
        val tr = leitura(SerieOficial.TR, "0.1440", LocalDate.of(2026, 12, 10), hoje).copy(dataFim = LocalDate.of(2027, 1, 10))
        val texto = textoDosIndices(listOf(ResultadoIndice.Confirmado(ipcaOutubro), ResultadoIndice.UltimoConfirmado(tr)))
        assertEquals(listOf(ipcaOutubro, tr), observacoesDoTexto(texto))
        assertTrue(observacoesDoTexto("Aviso: índices oficiais indisponíveis.").isEmpty())
    }

    @Test fun cacheSemRedeNaoViraCotacaoAtual() {
        val guardada = leitura(SerieOficial.CDI, "0.050788", LocalDate.of(2026, 12, 10))
        val historico = HistoricoIndices(semRede, { hoje }, listOf(guardada))
        assertTrue(historico.atualizar(listOf(SerieOficial.CDI)) is Atualizacao.Incompleta)
        val cotacao = historico.cotacao(SerieOficial.CDI)!!
        assertEquals(SituacaoCotacao.CACHE, cotacao.situacao)
        assertEquals(guardada, cotacao.leitura)

        val vencida = HistoricoIndices(semRede, { hoje.plusDays(30) }, listOf(guardada)).cotacao(SerieOficial.CDI)!!
        assertEquals(SituacaoCotacao.DEFASADA, vencida.situacao)
        assertTrue("10/12/2026" in vencida.rotulo() && "não é a cotação atual" in vencida.rotulo())
        assertNull(historico.cotacao(SerieOficial.TR))
    }

    @Test fun diaSemPublicacaoUsaAUltimaDataPublicada() {
        val domingo = LocalDate.of(2026, 12, 13)
        val historico = HistoricoIndices(sgs(ponto("11/12/2026", "0.050788")), { domingo })
        val completa = historico.atualizar(listOf(SerieOficial.CDI)) as Atualizacao.Completa
        assertEquals(LocalDate.of(2026, 12, 11), completa.conjunto.single().dataReferencia)
        assertEquals(domingo, completa.conjunto.single().dataObtencao)
        assertEquals(1, historico.observacoes().size)
    }

    @Test fun revisaoDaSerieNaMesmaDataECorrecaoNaoAtualizacao() {
        val ficha = aprovada(ipcaOutubro)
        val r = reabrirExplicador(
            DecisaoReabertura.COMPARAR,
            ficha,
            HistoricoIndices(sgs(ponto("01/10/2026", "0.33")), { hoje })
        )
        val v = r.variacoes.single()
        assertTrue(v.corrigida)
        assertFalse(v.atualizada)
        assertTrue("Correção retrospectiva" in v.texto() && "0,30" in v.texto() && "0,33" in v.texto())
        assertNull(r.rascunho)
    }

    @Test fun mesAnteriorRevisadoComMesNovoMostraAsDuasCoisas() {
        val transporte = sgs(ponto("01/11/2026", "0.36"), ponto("01/10/2026", "0.33"))
        val v = reabrirExplicador(DecisaoReabertura.COMPARAR, aprovada(ipcaOutubro), HistoricoIndices(transporte, { hoje }))
            .variacoes.single()
        assertTrue(v.corrigida && v.atualizada)
        assertTrue("Correção retrospectiva" in v.texto() && "Atualização" in v.texto())
    }

    @Test fun falhaNoMeioNaoSubstituiOUltimoConjuntoIntegro() {
        val cdi = leitura(SerieOficial.CDI, "0.050000", LocalDate.of(2026, 12, 9))
        val meio = TransporteSgs { url ->
            if ("sgs.12/" in url) ponto("11/12/2026", "0.060000") else throw IOException("caiu")
        }
        val historico = HistoricoIndices(meio, { hoje }, listOf(cdi, ipcaOutubro))
        val r = historico.atualizar(listOf(SerieOficial.CDI, SerieOficial.IPCA)) as Atualizacao.Incompleta
        assertEquals(listOf(SerieOficial.IPCA), r.falhas)
        assertEquals(listOf(cdi, ipcaOutubro), r.mantido)
        assertEquals(cdi, historico.cotacao(SerieOficial.CDI)!!.leitura)
        assertEquals(listOf(cdi, ipcaOutubro), historico.observacoes())
    }

    @Test fun falhaNaConsultaDaDataAntigaTambemDeixaIncompleta() {
        val transporte = sgs(ponto("01/11/2026", "0.36"), "[]")
        val r = reabrirExplicador(DecisaoReabertura.ATUALIZAR, aprovada(ipcaOutubro), HistoricoIndices(transporte, { hoje }))
        assertEquals(listOf(SerieOficial.IPCA), r.falhas)
        assertNull(r.rascunho)
    }

    @Test fun recalculoGeraRascunhoEDeixaOAprovadoIntocado() {
        val ficha = aprovada(ipcaOutubro)
        val copia = ficha.copy()
        val transporte = sgs(ponto("01/11/2026", "0.36"), ponto("01/10/2026", "0.30"))
        val r = reabrirExplicador(
            DecisaoReabertura.ATUALIZAR,
            ficha,
            HistoricoIndices(transporte, { hoje }),
            taxaNova = BigDecimal("3"),
            novoId = "rascunho-novo",
            agora = 2000L
        )
        assertEquals(copia, ficha)
        assertEquals(1000L, ficha.data)
        val novo = r.rascunho!!
        assertNotEquals(ficha.id, novo.id)
        assertFalse(novo.aprovada)
        assertEquals(4, novo.versao)
        assertEquals(2000L, novo.data)
        val dados = JSONObject(novo.dados)
        assertEquals(3.0, dados.getDouble("taxa"), 0.0)
        assertEquals("0.36", observacoesDoTexto(dados.getString("indices")).single().valor.toPlainString())
        val parcela = r.efeitos.single { it.campo == CampoConferencia.PARCELA_GIRO }
        assertEquals(BigDecimal("945.60"), parcela.antes)
        assertEquals(BigDecimal("1004.62"), parcela.depois)
        assertEquals(1004.62, dados.getDouble("resultado"), 0.0)
        assertTrue(r.efeitos.single { it.campo == CampoConferencia.TOTAL_GIRO }.diferenca.signum() > 0)
    }

    @Test fun taxaInformadaAoAtualizarDeixaDeSerPremissa() {
        val ficha = aprovada(ipcaOutubro).let { it.copy(dados = marcarInformados(it.dados, setOf("valor"))) }
        fun origemDaTaxa(f: Ficha) = origensDoExplicador(f).single { it.campo == "taxa" }.origem
        fun atualizar(taxa: BigDecimal?) = reabrirExplicador(
            DecisaoReabertura.ATUALIZAR,
            ficha,
            HistoricoIndices(sgs(ponto("01/11/2026", "0.36"), ponto("01/10/2026", "0.30")), { hoje }),
            taxaNova = taxa
        ).rascunho!!
        assertEquals(OrigemNumero.NAO_CONFIRMADA, origemDaTaxa(ficha))
        assertEquals(OrigemNumero.INFORMADA, origemDaTaxa(atualizar(BigDecimal("3"))))
        assertEquals(OrigemNumero.NAO_CONFIRMADA, origemDaTaxa(atualizar(null)))
    }

    @Test fun semTaxaNovaOCustoNaoMudaESemNovidadeNaoHaRascunho() {
        val transporte = sgs(ponto("01/10/2026", "0.30"))
        val r = reabrirExplicador(DecisaoReabertura.ATUALIZAR, aprovada(ipcaOutubro), HistoricoIndices(transporte, { hoje }))
        assertNull(r.rascunho)
        assertTrue(r.efeitos.isNotEmpty() && r.efeitos.all { it.diferenca.signum() == 0 })
    }

    @Test fun manterNaoConsultaARede() {
        val ficha = aprovada(ipcaOutubro)
        val r = reabrirExplicador(DecisaoReabertura.MANTER, ficha, HistoricoIndices({ error("não consultar") }, { hoje }))
        assertEquals(ficha, r.original)
        assertNull(r.rascunho)
        assertTrue(r.variacoes.isEmpty())
    }

    @Test
    fun trNaFormaRealDoSgsGuardaDataFimNoUltimoPontoENaDataAntiga() {
        val antiga = leitura(SerieOficial.TR, "0.1690", LocalDate.of(2025, 1, 2))
        val h = HistoricoIndices(
            sgs(
                """[{"data":"11/12/2026","dataFim":"11/01/2027","valor":"0.1688"}]""",
                """[{"data":"02/01/2025","dataFim":"02/02/2025","valor":"0.1690"}]"""
            ),
            { hoje }
        )
        val r = h.atualizar(listOf(SerieOficial.TR), listOf(antiga)) as Atualizacao.Completa
        assertEquals(LocalDate.of(2027, 1, 11), r.conjunto.single().dataFim)
        assertEquals(LocalDate.of(2025, 2, 2), r.revisitadas.single().dataFim)
    }
}
