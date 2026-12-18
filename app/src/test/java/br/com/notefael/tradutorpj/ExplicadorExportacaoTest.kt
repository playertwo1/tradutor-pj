package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplicadorExportacaoTest {

    private fun dadosBase(
        valor: Double = 100000.0,
        prazo: Int = 80,
        taxa: Any = 18,
        reserva: Double = 2.0,
        lance: Double = 10.0,
    ) = JSONObject()
        .put("valor", valor)
        .put("prazo", prazo)
        .put("taxa", taxa)
        .put("reserva", reserva)
        .put("lance", lance)
        .put("explicacao", "Explicação fictícia do produto.")
        .put("risco", "Risco fictício da operação.")
        .put("fonte", "Banco Central, série 4390, 10/12/2026")
        .put("formula", "fórmula fictícia")
        .put("calculo", "cálculo fictício")
        .put("indices", "SGS 4390 · CDI")

    private fun ficha(
        o: JSONObject = dadosBase(),
        produto: String = "Consórcio",
        aprovada: Boolean = true,
    ) = Ficha(
        grupo = "g1",
        produto = produto,
        cliente = "Padaria Exemplo",
        versao = 2,
        dados = o.toString(),
        aprovada = aprovada,
    )

    @Test
    fun extraiTodosOsProdutosBaseComRotulosECalculosEsperados() {
        val casos = listOf(
            Triple("Consórcio", "Parcela estimada", "Administração total"),
            Triple("SAC × Price", "Parcela Price", "Taxa mensal"),
            Triple("Capital de giro", "Parcela estimada", "Taxa mensal"),
            Triple("Antecipação", "Valor líquido", "Taxa mensal"),
        )
        for ((produto, rotuloPrincipalEsperado, rotuloTaxaEsperado) in casos) {
            val dados = dadosBase(valor = 10000.0, prazo = 10, taxa = 2, reserva = 1.0, lance = 0.0)
            val expl = extrairExplicador(
                f = ficha(dados, produto = produto),
                cenario = null,
                cenarioPadrao = "valores aprovados",
                incluirTaxaVazia = true,
                erroValorPrazo = "Faltam valor e prazo no explicador.",
            )
            val esperado = resultadoEsperado(produto, 10000.0, 10, 2.0, 1.0)!!
            assertTrue(produto, expl.base)
            assertEquals(produto, rotuloPrincipalEsperado, expl.rotuloPrincipal)
            assertEquals(produto, rotuloTaxaEsperado, expl.rotuloTaxa)
            assertEquals(produto, esperado, expl.valorPrincipal, 1e-6)
            assertEquals(produto, "valores aprovados", expl.nomeCenario)
            assertTrue(produto, expl.premissas.contains("$rotuloTaxaEsperado: 2%"))
            assertTrue(produto, expl.barras.isNotEmpty())
        }
    }

    @Test
    fun extraiPremissasComReservaLanceETaxaVaziaConformeCaller() {
        val semTaxa = dadosBase(taxa = "", reserva = 2.0, lance = 10.0)

        val paraCards = extrairExplicador(
            f = ficha(semTaxa, produto = "Consórcio"),
            cenario = null,
            cenarioPadrao = "valores aprovados",
            incluirTaxaVazia = true,
            erroValorPrazo = "Faltam valor e prazo no explicador.",
        )
        assertEquals("valores aprovados", paraCards.nomeCenario)
        assertEquals(
            listOf(
                "Valor: " + reais(100000.0),
                "Prazo: 80 meses",
                "Administração total: %",
                "Fundo de reserva: 2%",
                "Lance: 10% (${reais(10000.0)})",
            ),
            paraCards.premissas,
        )

        val paraVideo = extrairExplicador(
            f = ficha(semTaxa, produto = "Consórcio"),
            cenario = null,
            cenarioPadrao = "Valores aprovados",
            incluirTaxaVazia = false,
            erroValorPrazo = "Faltam valor e prazo válidos no explicador.",
        )
        assertEquals("Valores aprovados", paraVideo.nomeCenario)
        assertEquals(
            listOf(
                "Valor: " + reais(100000.0),
                "Prazo: 80 meses",
                "Fundo de reserva: 2%",
                "Lance: 10% (${reais(10000.0)})",
            ),
            paraVideo.premissas,
        )
    }

    @Test
    fun extraiProdutoPersonalizadoComMultiplosCenarios() {
        val cenarioCurto = JSONObject()
            .put("nome", "Curto")
            .put("valor", 50000)
            .put("prazo", 12)
            .put("taxa", 1.5)
            .put("formula", "f curto")
            .put("calculo", "c curto")
        val cenarioLongo = JSONObject()
            .put("nome", "Longo")
            .put("valor", 80000)
            .put("prazo", 48)
            .put("taxa", 1.8)
            .put("formula", "f longo")
            .put("calculo", "c longo")
        val dados = JSONObject()
            .put("valor", 50000)
            .put("prazo", 12)
            .put("taxa", 1.5)
            .put("resultado", 61200.0)
            .put("explicacao", "Comparativo fictício de investimento.")
            .put("risco", "Oscilação de mercado.")
            .put("fonte", "Dados fictícios")
            .put("cenarios", JSONArray().put(cenarioCurto).put(cenarioLongo))

        val explSelecionado = extrairExplicador(
            f = ficha(dados, produto = "Investimento"),
            cenario = 1,
            cenarioPadrao = "Valores aprovados",
            incluirTaxaVazia = false,
            erroValorPrazo = "Faltam valor e prazo válidos no explicador.",
        )

        assertFalse(explSelecionado.base)
        assertEquals("Longo", explSelecionado.nomeCenario)
        assertEquals("Valor de referência", explSelecionado.rotuloPrincipal)
        assertEquals("Taxa", explSelecionado.rotuloTaxa)
        assertEquals(80000.0, explSelecionado.valor, 1e-6)
        assertEquals(48, explSelecionado.prazo)
        assertEquals(80000.0, explSelecionado.valorPrincipal, 1e-6)
        assertEquals("f longo", explSelecionado.formula)
        assertEquals("c longo", explSelecionado.calculo)
        assertEquals(
            listOf(
                "Valor: " + reais(80000.0),
                "Prazo: 48 meses",
                "Taxa: 1.8%",
            ),
            explSelecionado.premissas,
        )
        assertEquals(listOf("Curto", "Longo"), explSelecionado.barras.map { it.legenda })

        val explPadrao = extrairExplicador(
            f = ficha(dados, produto = "Investimento"),
            cenario = null,
            cenarioPadrao = "Valores aprovados",
            incluirTaxaVazia = false,
            erroValorPrazo = "Faltam valor e prazo válidos no explicador.",
        )
        assertEquals("Curto", explPadrao.nomeCenario)
        assertEquals(61200.0, explPadrao.valorPrincipal, 1e-6)
    }

    @Test
    fun produtoPersonalizadoSemResultadoUsaValorECenarioEmBrancoUsaPadrao() {
        val cenarioSemNome = JSONObject()
            .put("nome", "   ")
            .put("valor", 40000)
            .put("prazo", 24)
            .put("taxa", 1.2)
            .put("formula", "f")
            .put("calculo", "c")
        val outro = JSONObject()
            .put("nome", "Outro")
            .put("valor", 60000)
            .put("prazo", 36)
            .put("taxa", 1.4)
            .put("formula", "f2")
            .put("calculo", "c2")
        val dados = JSONObject()
            .put("valor", 40000)
            .put("prazo", 24)
            .put("taxa", 1.2)
            .put("explicacao", "Explicação fictícia.")
            .put("risco", "Risco fictício.")
            .put("fonte", "Fonte fictícia")
            .put("cenarios", JSONArray().put(cenarioSemNome).put(outro))

        val expl = extrairExplicador(
            f = ficha(dados, produto = "Renda fixa"),
            cenario = 0,
            cenarioPadrao = "valores aprovados",
            incluirTaxaVazia = true,
            erroValorPrazo = "Faltam valor e prazo no explicador.",
        )

        assertEquals("valores aprovados", expl.nomeCenario)
        assertEquals(40000.0, expl.valorPrincipal, 1e-6)
    }

    @Test
    fun validaFichaAprovadaCamposObrigatoriosEMensagemDeValorEPrazo() {
        assertThrows(IllegalArgumentException::class.java) {
            extrairExplicador(
                f = ficha(aprovada = false),
                cenario = null,
                cenarioPadrao = "valores aprovados",
                incluirTaxaVazia = true,
                erroValorPrazo = "Faltam valor e prazo no explicador.",
            )
        }

        val campos = listOf(
            "explicacao" to "Falta a explicação no explicador.",
            "risco" to "Falta o risco no explicador.",
            "fonte" to "Falta a fonte no explicador.",
        )
        for ((campo, mensagemEsperada) in campos) {
            val ex = assertThrows(campo, IllegalArgumentException::class.java) {
                extrairExplicador(
                    f = ficha(dadosBase().put(campo, "  ")),
                    cenario = null,
                    cenarioPadrao = "valores aprovados",
                    incluirTaxaVazia = true,
                    erroValorPrazo = "Faltam valor e prazo no explicador.",
                )
            }
            assertEquals(mensagemEsperada, ex.message)
        }

        val erroCards = assertThrows(IllegalArgumentException::class.java) {
            extrairExplicador(
                f = ficha(dadosBase(valor = 0.0)),
                cenario = null,
                cenarioPadrao = "valores aprovados",
                incluirTaxaVazia = true,
                erroValorPrazo = "Faltam valor e prazo no explicador.",
            )
        }
        assertEquals("Faltam valor e prazo no explicador.", erroCards.message)

        val erroVideo = assertThrows(IllegalArgumentException::class.java) {
            extrairExplicador(
                f = ficha(dadosBase(prazo = 0)),
                cenario = null,
                cenarioPadrao = "Valores aprovados",
                incluirTaxaVazia = false,
                erroValorPrazo = "Faltam valor e prazo válidos no explicador.",
            )
        }
        assertEquals("Faltam valor e prazo válidos no explicador.", erroVideo.message)
    }
}
