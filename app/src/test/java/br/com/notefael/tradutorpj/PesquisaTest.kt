package br.com.notefael.tradutorpj

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PesquisaTest {
    private val hoje = LocalDate.of(2026, 12, 12)

    private fun extrair(pedido: String) = extrairQuestoes(pedido, hoje) as Extracao.Questoes
    private fun data(ano: Int, mes: Int = 1, dia: Int = 1) = LocalDate.of(ano, mes, dia)

    @Test
    fun cdiHistoricoMapeiaSgs12ComPeriodo() {
        val e = extrair(
            "Para a Padaria Aurora Fictícia, de Joana Exemplo, qual foi o CDI histórico entre 2020 e 2024 " +
                "no contrato de R$ 250.000,00 do anexo proposta.pdf? Só fontes oficiais, sem projeções."
        )
        assertTrue(e.restricoes.soOficiais)
        assertTrue(e.restricoes.semProjecoes)
        assertEquals(Intervalo(data(2020), data(2024, 12, 31)), e.restricoes.periodo)
        assertEquals("CDI histórico 2020-2024", e.questoes.single().texto)
        assertEquals(listOf(SerieOficial.CDI), e.questoes.single().series)

        val consultas = mutableListOf<String>()
        val r = pesquisar(e) { consulta ->
            consultas += consulta
            listOf(
                AchadoBruto("Blog do CDI", "https://blog.exemplo.com/cdi"),
                AchadoBruto("Expectativas para o CDI", "https://www.bcb.gov.br/focus"),
                AchadoBruto(
                    "SGS 12",
                    "https://api.bcb.gov.br/dados/serie/bcdata.sgs.12/dados",
                    cobertura = Intervalo(data(2021), data(2024, 12, 31))
                )
            )
        }.single()

        assertEquals(listOf("CDI histórico 2020-2024"), consultas)
        assertEquals(listOf("SGS 12"), r.incluidas.map { it.achado.titulo })
        assertTrue(r.decisoes.all { it.motivo.isNotBlank() })
        assertTrue(r.decisoes.single { it.fonte.achado.titulo == "Blog do CDI" }.motivo.contains("oficiais"))
        assertTrue(r.decisoes.single { it.fonte.achado.titulo.startsWith("Expectativas") }.motivo.contains("projeção"))
        assertEquals(listOf(Intervalo(data(2020), data(2020, 12, 31))), r.lacunas)
        assertEquals(
            listOf("https://api.bcb.gov.br/dados/serie/bcdata.sgs.12/dados?formato=json&dataInicial=01/01/2020&dataFinal=31/12/2024"),
            r.consultasSgs
        )
    }

    @Test
    fun cincoAnosFaladosViramIntervalo() {
        val e = extrair("Quanto rendeu o CDI nos últimos cinco anos?")
        assertEquals(Intervalo(data(2021, 12, 12), hoje), e.restricoes.periodo)
    }

    @Test
    fun normaConflitanteVenceAOficialMaisRecenteERegistraOConflito() {
        val e = extrair("Qual a norma vigente sobre consórcio?")
        assertTrue(e.questoes.single().normativa)
        fun fonte(titulo: String, url: String, ano: Int, posicao: String) = AchadoBruto(
            titulo,
            url,
            publicadaEm = data(ano),
            assunto = "prazo fictício",
            posicao = posicao,
            vigente = true
        )
        val r = pesquisar(e) {
            listOf(
                fonte("Portal", "https://noticias.exemplo.com/n", 2026, "30 dias"),
                fonte("Antiga", "https://www.bcb.gov.br/antiga", 2019, "30 dias"),
                fonte("Nova", "https://www.bcb.gov.br/nova", 2025, "60 dias")
            )
        }.single()

        val conflito = r.conflitos.single()
        assertEquals("Nova", conflito.vencedora?.achado?.titulo)
        assertEquals(setOf("Antiga", "Portal"), conflito.divergentes.map { it.achado.titulo }.toSet())
        assertTrue(r.vigenciaConfirmada)
        assertTrue(r.avisos.any { it.startsWith("Fontes divergem") })
    }

    @Test
    fun semConfirmacaoOficialNaoAfirmaVigencia() {
        val e = extrair("Qual a regra vigente do consórcio?")
        val r = pesquisar(e) { listOf(AchadoBruto("Blog", "https://bcb.gov.br.exemplo.com/x", vigente = true)) }.single()
        assertFalse(r.vigenciaConfirmada)
        assertEquals(ClasseFonte.COMPLEMENTAR, r.incluidas.single().classe)
        assertFalse(r.incluidas.single().classe.oficial)
    }

    @Test
    fun empateNaoEscolheVencedoraENaoConfirma() {
        val e = extrair("Qual a lei vigente sobre consórcio?")
        val r = pesquisar(e) {
            listOf("a", "b").map {
                AchadoBruto(it, "https://www.planalto.gov.br/$it", data(2025), assunto = "x", posicao = it, vigente = true)
            }
        }.single()
        assertEquals(null, r.conflitos.single().vencedora)
        assertFalse(r.vigenciaConfirmada)
    }

    @Test
    fun nomeForaDaFichaEValoresNaoSaemENumeroDeNormaFica() {
        val q = extrair("Mercado Sol Inventado quer saber da Resolução BCB 285 para consórcio de R$ 80 mil").questoes.single()
        assertEquals("Resolução BCB 285 consórcio", q.texto)
    }

    @Test
    fun falhaDaBuscaViraAvisoELacuna() {
        val r = pesquisar(extrair("CDI entre 2020 e 2024")) { error("offline") }.single()
        assertTrue(r.incluidas.isEmpty())
        assertEquals(listOf(Intervalo(data(2020), data(2024, 12, 31))), r.lacunas)
        assertTrue(r.avisos.first().contains("indisponível"))
    }

    // ---------- Forma real do SGS (conferida em 23/12/2026), com transporte simulado ----------

    private val semPonto = """{"erro":{"statusCode":404,"detail":"br.gov.bcb.pec.sgs.comum.excecoes.SGSNegocioException: Value(s) not found"}}"""

    private fun buscaSgs(resposta: (String) -> String) = BuscaSeriesSuportadas(TransporteSgs { resposta(it) }) { hoje }

    @Test
    fun janelaSemPontoNoSgsViraLacunaENaoFalha() {
        val r = pesquisar(extrair("CDI em 2025"), buscaSgs { throw Falha(404, semPonto) }).single()
        assertEquals(null, r.incluidas.single().achado.cobertura)
        assertTrue(r.naoConsultadas.isEmpty())
        assertEquals(listOf(Intervalo(data(2025), data(2025, 12, 31))), r.lacunas)
    }

    @Test
    fun outroErroHttpContinuaSendoFalha() {
        val r = pesquisar(extrair("CDI em 2025"), buscaSgs { throw Falha(404, "<html>não encontrado</html>") }).single()
        assertTrue(r.incluidas.isEmpty())
        assertTrue(r.avisos.any { it.startsWith("Busca indisponível") })
    }

    @Test
    fun pontoMensalCobreOMesEFeriadoNaPontaDoCdiNaoELacuna() {
        val ipca = pesquisar(
            extrair("IPCA em 2025"),
            buscaSgs { """[{"data":"01/01/2025","valor":"0.16"},{"data":"01/12/2025","valor":"-0.11"}]""" }
        ).single()
        assertTrue(ipca.lacunas.isEmpty())
        val cdi = pesquisar(
            extrair("CDI em 2025"),
            buscaSgs { """[{"data":"02/01/2025","valor":"0.045513"},{"data":"31/12/2025","valor":"0.055131"}]""" }
        ).single()
        assertTrue(cdi.lacunas.isEmpty())
    }

    @Test
    fun coberturaDeUmaSerieNaoEscondeALacunaDaOutra() {
        val r = pesquisar(
            extrair("Selic e TR em 2025"),
            buscaSgs { url ->
                if ("sgs.226/" in url) {
                    """[{"data":"01/07/2025","dataFim":"01/08/2025","valor":"0.1742"},{"data":"31/12/2025","dataFim":"31/01/2026","valor":"0.1707"}]"""
                } else {
                    """[{"data":"01/01/2025","valor":"12.25"},{"data":"31/12/2025","valor":"15.00"}]"""
                }
            }
        ).single()
        assertEquals(listOf(Intervalo(data(2025), data(2025, 6, 30))), r.lacunas)
        assertTrue(r.avisos.any { it.endsWith("(TR (SGS 226)).") })
    }

    @Test
    fun selicComDataFuturaNaoEntraEOUltimoPontoEOdeHoje() {
        val urls = mutableListOf<String>()
        val r = pesquisar(
            extrair("Selic"),
            buscaSgs { url ->
                urls += url
                if ("ultimos" in url) {
                    """[{"data":"27/01/2027","valor":"13.75"}]"""
                } else {
                    """[{"data":"11/12/2026","valor":"13.75"},{"data":"12/12/2026","valor":"13.75"}]"""
                }
            }
        ).single()
        assertEquals(2, urls.size)
        assertEquals(listOf(hoje), r.incluidas.single().achado.pontos.map { it.first })
    }

    @Test
    fun historicoLongoEResumidoPorMesDeclaradoESoDentroDoPeriodo() {
        val pontos = generateSequence(data(2024, 12)) { it.plusDays(1) }.takeWhile { !it.isAfter(data(2025, 3, 31)) }
            .map { it to java.math.BigDecimal("0.0${it.monthValue}") }.toList()
        val achado = AchadoBruto("SGS 12", "https://api.bcb.gov.br/x", serie = SerieOficial.CDI, pontos = pontos)
        val h = historicoDoPeriodo(achado, Intervalo(data(2025), data(2025, 4, 30)))!!
        assertEquals("CDI (SGS 12) · % a.d. · 01/01/2025 a 31/03/2025", h.titulo)
        assertTrue(h.resumo.contains("último valor de cada mês"))
        assertEquals(
            listOf(
                "CDI · 31/01/2025 · 0.01 % a.d.",
                "CDI · 28/02/2025 · 0.02 % a.d.",
                "CDI · 31/03/2025 · 0.03 % a.d.",
                "Lacuna: CDI sem dado em 04/2025."
            ),
            h.linhas.map { it.texto }
        )
        assertEquals(null, h.linhas.last().fracao)
    }
}
