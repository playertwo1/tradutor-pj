package br.com.notefael.tradutorpj

import java.math.BigDecimal
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M37–M39: capítulos a partir de um explicador aprovado. Dados fictícios. */
class CapitulosDoExplicadorTest {
    private fun dados(valor: Any = 200000, prazo: Int = 120, taxa: Any = 16) = JSONObject().put("valor", valor).put("prazo", prazo).put("taxa", taxa)
        .put("reserva", 2).put("lance", 20).put("explicacao", "Explicação fictícia").put("risco", "Risco fictício {{valor}} {{inexistente}}")
        .put("fonte", "Proposta fictícia").put("formula", "f").put("calculo", "c")

    private fun ficha(produto: String = "Consórcio", o: JSONObject = dados(), aprovada: Boolean = true) = Ficha(grupo = "g", produto = produto, cliente = "Padaria </script> Aurora", versao = 1, aprovada = aprovada, dados = o.toString())

    private fun estado(f: Ficha, d: String = f.dadosDoLeitor()) = requireNotNull(estadoDosCapitulos(f, d)) { "sem capítulos para ${f.produto}" }
    private fun texto(e: EstadoCapitulos, id: String) = e.leitura.valores.getValue(id).texto
    private fun payload(html: String) = JSONObject(html.substringAfter("var d=").substringBefore(";\n(function"))

    @Test fun osQuatroProdutosTrazemOMesmoResultadoDoApp() {
        val casos = mapOf(
            "Consórcio" to dados(),
            "Capital de giro" to dados(100000, 24, 2),
            "SAC × Price" to dados(123456.78, 48, 1.35),
            "Antecipação" to dados(50000, 3, 2.5)
        )
        assertEquals(produtos.toSet(), casos.keys)
        for ((produto, o) in casos) {
            val f = ficha(produto, o)
            val e = estado(f)
            val esperado = resultadoEsperado(produto, o.getDouble("valor"), o.getInt("prazo"), o.getDouble("taxa"), 2.0)!!
            val lido = e.leitura.valores.getValue(if (produto == "Antecipação") "liquido" else "parcela").valor!!
            assertEquals(produto, esperado, lido.toDouble(), 0.0051)
            val d = payload(htmlDosCapitulos(f, e, null, false))
            assertEquals(aviso, d.getString("aviso"))
            assertEquals(setOf("infografico", "slides", "relatorio", "resumo"), d.getJSONObject("formatos").keys().asSequence().toSet())
            assertFalse("$produto não tem receita informada", d.has("tempo"))
            assertFalse(produto, d.toString().contains("indefinido"))
            assertFalse("$produto: ponto duplo", Regex("\\.\\.(?!\\.)").containsMatchIn(d.toString()))
        }
    }

    @Test fun exploracaoValeEmTodosOsCapitulosEVoltaIgualParaAApresentacao() {
        val f = ficha()
        val editado = (estado(f).definirTexto("prazo", "100") as Edicao.Aplicada).estado
        val novos = exploracaoDosCapitulos(f, editado)
        // A apresentação aceita o mesmo estado e a ficha aprovada não muda.
        assertTrue(webViewJsonEquivalente(novos, estadoDeExploracao(f.dadosDoLeitor(), novos)!!))
        assertEquals("Cenário: exploração", cenarioAtual(novos, f.dadosDoLeitor()))
        assertEquals("R$ 1.966,67/mês", texto(estado(f), "parcela"))
        val e = estado(f, novos)
        assertEquals("R$ 2.360,00/mês", texto(e, "parcela"))
        val d = payload(htmlDosCapitulos(f, e, null, false))
        for (formato in listOf("infografico", "slides", "relatorio", "resumo")) {
            val v = d.getJSONObject("formatos").getJSONObject(formato)
            assertTrue(formato, v.getJSONArray("custos").toString().contains("2.360,00"))
            assertFalse(formato, v.toString().contains("1.966,67"))
            assertTrue(formato, v.getJSONArray("limitacoes").toString().contains("Hipótese alterada (simulação). No aprovado: 120 meses"))
        }
        val volta = exploracaoDosCapitulos(f, editado.restaurarCenario())
        assertTrue(webViewJsonEquivalente(volta, f.dadosDoLeitor()))
    }

    @Test fun premissaDaIaContinuaNaoConfirmada() {
        val f = ficha(o = JSONObject(marcarInformados(dados().toString(), setOf("valor", "prazo", "taxa", "reserva"))))
        val limites = payload(htmlDosCapitulos(f, estado(f), null, false)).getJSONObject("formatos").getJSONObject("resumo").getJSONArray("limitacoes").toString()
        assertTrue(limites, limites.contains("Lance: 20% · Não confirmada"))
        assertFalse(limites, limites.contains("Prazo: 120 meses"))
    }

    @Test fun foraDosLimitesDaApresentacaoERecusadoComMotivo() {
        val f = ficha()
        for ((id, valor) in listOf("prazo" to "361", "valor" to "600000,01", "reserva" to "21", "lance" to "101", "taxa" to "40,5", "prazo" to "0")) {
            val r = estado(f).definirTexto(id, valor)
            assertTrue("$id $valor", r is Edicao.Negada && r.motivo.contains("fora do limite"))
        }
        assertNull(estadoDosCapitulos(f, dados(prazo = 900).toString()))
    }

    @Test fun comparaOPrazoAtualComOsVizinhosEGuardaAPosicao() {
        val f = ficha()
        assertEquals(listOf(108, 120, 132), prazosVizinhos(estado(f)))
        assertEquals(listOf(1, 2), prazosVizinhos(estado(ficha("Antecipação", dados(50000, 1, 2)))))
        assertEquals(listOf(348, 360), prazosVizinhos(estado(ficha(o = dados(prazo = 360)))))
        val lida = posicaoDosCapitulos(JSONObject.quote(JSONObject().put("capitulo", "custo").put("formato", "slides").put("cenario", "prazo-132").put("passo", 0).put("outro", 1).toString()))
        val d = payload(htmlDosCapitulos(f, estado(f), lida, true))
        assertEquals(listOf("custo", "slides", "prazo-132"), listOf("capitulo", "formato", "cenario").map(d::getString))
        assertEquals("prazo-120", payload(htmlDosCapitulos(f, estado(f), null, true)).getString("cenario"))
        val semCenario = JSONObject(lida!!).put("cenario", "").toString()
        assertEquals("prazo-120", payload(htmlDosCapitulos(f, estado(f), semCenario, true)).getString("cenario"))
        for (ruim in listOf(null, "null", "\"x\"", JSONObject.quote("{}"))) assertNull(posicaoDosCapitulos(ruim))
    }

    @Test fun editarUmPrazoComparadoMudaSoAqueleCenario() {
        val f = ficha()
        val e = estado(f)
        val antes = payload(htmlDosCapitulos(f, e, null, false))
        val depois = payload(htmlDosCapitulos(f, e, null, false, mapOf("prazo-108" to mapOf("valor" to "150000"), "prazo-999" to mapOf("valor" to "1"))))
        val c0 = antes.getJSONArray("cenarios")
        val c1 = depois.getJSONArray("cenarios")
        assertEquals("108 meses (editado)", c1.getJSONObject(0).getString("rotulo"))
        assertNotEquals(c0.getJSONObject(0).getJSONArray("valores").toString(), c1.getJSONObject(0).getJSONArray("valores").toString())
        for (i in 1..2) assertEquals(c0.getJSONObject(i).toString(), c1.getJSONObject(i).toString())
        for (chave in listOf("capitulos", "formatos")) assertEquals(chave, antes.get(chave).toString(), depois.get(chave).toString())
        assertEquals("Prazo 108 meses (editado)", cenariosDaComparacao(e, mapOf("prazo-108" to mapOf("valor" to "150000"))).grafico(listOf("parcela"), UnidadeCapitulo.REAL_MES)[0].rotulo)
    }

    @Test fun textoLivreNaoViraMarcadorNemSaiDoScript() {
        val f = ficha()
        val html = htmlDosCapitulos(f, estado(f), null, false)
        assertEquals(1, Regex("</script>").findAll(html).count())
        assertTrue(payload(html).toString().contains("{inexistente}}"))
        assertTrue(html.contains("@media not all{") && htmlDosCapitulos(f, estado(f), null, true).contains("@media all{"))
        assertTrue(webViewDocumentoCabe(html))
    }

    @Test fun barrasTrazemOsValoresDoGrafico() {
        val f = ficha()
        val barras = payload(htmlDosCapitulos(f, estado(f), null, false)).getJSONArray("capitulos").getJSONObject(1).getJSONArray("graficos").getJSONObject(0).getJSONArray("barras")
        assertEquals(listOf(200000.0, 32000.0, 4000.0), (0 until barras.length()).map { barras.getJSONObject(it).getDouble("valor") })
        assertEquals("R$ 32.000,00", barras.getJSONObject(1).getString("texto"))
        assertEquals("1 mês", texto(estado(ficha("Antecipação", dados(50000, 1, 2))), "prazo"))
    }

    @Test fun quemNaoTemCapitulos() {
        assertTrue(temCapitulos(ficha()))
        assertFalse("rascunho", temCapitulos(ficha(aprovada = false)))
        assertFalse("fora do catálogo", temCapitulos(ficha("Seguro fictício")))
        val cenarios = org.json.JSONArray().put(JSONObject().put("nome", "A")).put(JSONObject().put("nome", "B"))
        assertFalse("com cenários", temCapitulos(ficha(o = dados().put("cenarios", cenarios))))
        assertEquals(BigDecimal("123456.78"), estado(ficha("Capital de giro", dados(123456.78, 24, 2))).valores.getValue("valor"))
    }
}
