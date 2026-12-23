package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PreparacaoTest {
    private fun dados() = JSONObject().put("valor", 100000).put("prazo", 48).put("taxa", 15).put("reserva", 2)
        .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício")
        .put("fonte", "Banco Central, série 4390 10/12/2026").put("indices", "Selic referência 10/12/2026")
        .put("formula", "credito").put("calculo", "parcela").put("comentarioInterno", "segredo interno")

    private fun ficha(o: JSONObject = dados(), aprovada: Boolean = true, produto: String = "Consórcio") = Ficha(id = "f1", grupo = "g", produto = produto, cliente = "Padaria Exemplo", versao = 2, dados = o.toString(), aprovada = aprovada)

    private fun explorados() = listOf(36, 48, 60).map { Explorado("$it meses", JSONObject().put("prazo", it).toString()) }

    private fun selecao(f: Ficha) = selecionarCenarios(cenariosDePreparacao(f, explorados()), setOf("e1", "e3"))

    @Test fun listaOriginalEExploradosComOrigem() {
        val lista = cenariosDePreparacao(ficha(), explorados())
        assertEquals(listOf("original", "e1", "e2", "e3"), lista.map { it.id })
        assertEquals("Aprovado v2", lista[0].origem)
        assertEquals("Cenário sobre o aprovado v2", lista[1].origem)
        assertEquals("36", lista[1].previa.first { it.chave == "prazo" }.texto)
        assertEquals(reais(100000 * 1.17 / 36), lista[1].previa.first { it.chave == "resultado" }.texto)
        assertFalse(lista[0].dados.contains("segredo"))
    }

    @Test fun cenariosDoPacoteTrazemOsValoresDeles() {
        val c = { n: String, v: Int -> JSONObject().put("nome", n).put("valor", v).put("prazo", 12).put("taxa", 1).put("formula", "f $n").put("calculo", "c $n") }
        val lista = cenariosDePreparacao(ficha(dados().put("cenarios", JSONArray().put(c("Base", 1000)).put(c("Alto", 2000))), produto = "Investimento"))
        assertEquals(listOf("original", "c1", "c2"), lista.map { it.id })
        assertEquals("f Alto", JSONObject(lista[2].dados).getString("formula"))
        assertTrue(parametrosAutorizados("Investimento").isEmpty())
    }

    @Test fun previaForaDoCatalogoNaoInventaTaxaNemResultado() {
        val cnc = dados().put("valor", 180000).put("prazo", 24).put("taxa", 0).put("resultado", 12000)
        val previa = cenariosDePreparacao(ficha(cnc, produto = "Equipamento CNC")).single().previa
        assertEquals(listOf("valor", "prazo"), previa.map { it.chave })
        // Taxa informada fora do catálogo continua aparecendo.
        val comTaxa = cenariosDePreparacao(ficha(cnc.put("taxa", 2), produto = "Equipamento CNC")).single().previa
        assertEquals("2", comTaxa.first { it.chave == "taxa" }.texto)
    }

    @Test fun zeroDigitadoNoCatalogoContinuaAparecendo() {
        val previa = cenariosDePreparacao(ficha(dados().put("taxa", 0), produto = "Capital de giro")).single().previa
        assertEquals("0", previa.first { it.chave == "taxa" }.texto)
        assertEquals(reais(100000.0 / 48), previa.first { it.chave == "resultado" }.texto)
    }

    @Test fun rascunhoEConteudoNovoRecusados() {
        assertThrows(IllegalArgumentException::class.java) { cenariosDePreparacao(ficha(aprovada = false)) }
        for (novo in listOf(JSONObject().put("risco", "Outro risco"), JSONObject().put("formula", "outra"))) {
            val erro = assertThrows(IllegalArgumentException::class.java) {
                cenariosDePreparacao(ficha(), listOf(Explorado("x", novo.toString())))
            }
            assertTrue(erro.message!!.contains("revisão"))
        }
        assertThrows(IllegalArgumentException::class.java) { selecionarCenarios(cenariosDePreparacao(ficha()), emptySet()) }
    }

    @Test fun selecionar36e60ExcluiO48() {
        val f = ficha()
        val m = prepararHtml(f, selecao(f), VersaoMaterial.INTERATIVA, AlcanceHtml.TODOS_AUTORIZADOS)
        assertTrue(m.html.contains("36 meses") && m.html.contains("60 meses"))
        assertFalse(m.html.contains("48 meses"))
        assertFalse(m.html.contains("cenario-e2"))
        assertFalse(m.html.contains("cenario-original"))
        assertFalse(m.html.contains("segredo"))
        assertTrue(m.html.contains(aviso))
        assertTrue(m.html.contains("Restaurar"))
        // Restaurar volta aos valores gravados de cada cenário escolhido.
        val bloco = JSONObject(Regex("""id="material">(.*?)</script>""").find(m.html)!!.groupValues[1])
        val cenarios = bloco.getJSONArray("cenarios")
        assertEquals(listOf(36, 60), (0 until cenarios.length()).map { cenarios.getJSONObject(it).getJSONObject("valores").getInt("prazo") })
        assertTrue(diferencasDaPrevia(m.cenarios, m.html).isEmpty())
        assertTrue(impedimentosDoMaterial(m, f, m.html).isEmpty())
    }

    @Test fun alcanceEVersaoLimitamOQueSai() {
        val f = ficha()
        val congelado = prepararHtml(f, selecao(f), VersaoMaterial.RESUMIDA)
        assertFalse(congelado.html.contains("type=\"range\""))
        assertFalse(congelado.html.contains("Restaurar"))
        assertFalse(congelado.html.contains("Como calculei"))
        val parcial = prepararHtml(f, selecao(f), VersaoMaterial.INTERATIVA, AlcanceHtml.PARAMETROS_SELECIONADOS, setOf("prazo"))
        assertTrue(parcial.html.contains("data-k=\"prazo\" min=\"1.0\" max=\"360.0\""))
        assertFalse(parcial.html.contains("data-k=\"valor\""))
        assertThrows(IllegalArgumentException::class.java) {
            prepararHtml(f, selecao(f), VersaoMaterial.RESUMIDA, AlcanceHtml.TODOS_AUTORIZADOS)
        }
        assertThrows(IllegalArgumentException::class.java) {
            prepararHtml(f, selecao(f), VersaoMaterial.INTERATIVA, AlcanceHtml.PARAMETROS_SELECIONADOS, setOf("formula"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            prepararHtml(f.copy(versao = 3), selecao(f), VersaoMaterial.COMPLETA)
        }
    }

    @Test fun divergenciaEAlteracaoBloqueiam() {
        val f = ficha()
        val m = prepararHtml(f, selecao(f), VersaoMaterial.COMPLETA)
        val mexido = m.html.replace("<dd data-campo=\"prazo\">36</dd>", "<dd data-campo=\"prazo\">48</dd>")
        assertEquals(listOf("36 meses: Meses difere"), diferencasDaPrevia(m.cenarios, mexido))
        assertTrue(impedimentosDoMaterial(m, f, mexido).any { it.contains("alterado") })
        assertTrue(diferencasDaPrevia(m.cenarios.take(1), m.html).any { it.contains("fora da seleção") })
        assertTrue(impedimentosDoMaterial(m, f.copy(aprovada = false), m.html).isNotEmpty())
        assertTrue(impedimentosDoMaterial(m, f.copy(versao = 3), m.html).isNotEmpty())
    }
}
