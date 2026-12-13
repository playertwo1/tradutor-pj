package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PesquisaTest {
    private val hoje = LocalDate.of(2026, 12, 12)
    private val nomes = listOf("Padaria Aurora Fictícia", "Joana Exemplo")

    private fun extrair(pedido: String) = extrairQuestoes(pedido, nomes, hoje) as Extracao.Questoes
    private fun data(ano: Int, mes: Int = 1, dia: Int = 1) = LocalDate.of(ano, mes, dia)

    @Test
    fun cdiHistoricoMapeiaSgs12ComPeriodoESemIdentidade() {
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
                    "SGS 12", "https://api.bcb.gov.br/dados/serie/bcdata.sgs.12/dados",
                    cobertura = Intervalo(data(2021), data(2024, 12, 31)),
                ),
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
            r.consultasSgs,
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
            titulo, url, publicadaEm = data(ano), assunto = "prazo fictício", posicao = posicao, vigente = true,
        )
        val r = pesquisar(e) {
            listOf(
                fonte("Portal", "https://noticias.exemplo.com/n", 2026, "30 dias"),
                fonte("Antiga", "https://www.bcb.gov.br/antiga", 2019, "30 dias"),
                fonte("Nova", "https://www.bcb.gov.br/nova", 2025, "60 dias"),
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
}
