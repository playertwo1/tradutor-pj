package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M20 · Controles ao vivo. JVM, sem WebView e sem rede. */
class ApresentacaoTest {
    private fun consorcio(lance: Double = 20.0, prazo: Int = 120, taxa: Double = 16.0, limite: Double? = null) =
        JSONObject()
            .put("produto", "Consórcio")
            .put("cliente", "Padaria Aurora Ltda")
            .put("valor", 200000)
            .put("prazo", prazo)
            .put("taxa", taxa)
            .put("reserva", 2)
            .put("lance", lance)
            .put("explicacao", "Carta fictícia da Padaria Aurora")
            .put("risco", "Pode não ser contemplado")
            .put("fonte", "Banco Central, série ilustrativa")
            .put("formula", "Crédito × (1 + administração + reserva) ÷ prazo")
            .put("calculo", "200000 × 1,18 ÷ 120")
            .apply { if (limite != null) put("limiteValor", limite) }

    @Test fun extremosDosSlidersFicamNoMinimoENoMaximo() {
        val origem = consorcio()
        assertEquals(1.0, explorarControle("valor", -50.0, origem), 0.0)
        assertEquals(600_000.0, explorarControle("valor", 9_000_000.0, origem), 0.0)
        assertEquals(250_000.0, explorarControle("valor", 9_000_000.0, consorcio(limite = 250_000.0)), 0.0)
        assertEquals(1.0, explorarControle("prazo", 0.0, origem), 0.0)
        assertEquals(360.0, explorarControle("prazo", 9_999.0, origem), 0.0)
        assertEquals(500.0, explorarControle("prazo", 9_999.0, consorcio(prazo = 500)), 0.0)
        assertEquals(0.0, explorarControle("taxa", -1.0, origem), 0.0)
        assertEquals(40.0, explorarControle("taxa", 80.0, origem), 0.0)
        assertEquals(55.0, explorarControle("taxa", 80.0, consorcio(taxa = 55.0)), 0.0)
        assertEquals(10.0, explorarControle("taxa", 80.0, consorcio(taxa = 1.0).put("produto", "SAC × Price")), 0.0)
        assertEquals(0.0, explorarControle("reserva", -4.0, origem), 0.0)
        assertEquals(20.0, explorarControle("reserva", 80.0, origem), 0.0)
        assertEquals(0.0, explorarControle("lance", -5.0, origem), 0.0)
        assertEquals(100.0, explorarControle("lance", 140.0, origem), 0.0)

        val saida = JSONObject(explorar(origem.toString(), mapOf("lance" to 140.0, "valor" to -1.0, "formula" to 1.0)))
        assertEquals(100.0, saida.getDouble("lance"), 0.0)
        assertEquals(1.0, saida.getDouble("valor"), 0.0)
        assertEquals("Crédito × (1 + administração + reserva) ÷ prazo", saida.getString("formula"))
    }

    @Test fun voltarSaiDaTelaCheiaERestauraAsBarras() {
        assertEquals(BarrasSistema.IMERSIVA, barrasDaTela("Apresentar", true))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Apresentar", false))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Revisar", true))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Compartilhar com o cliente", true))
        assertEquals(BarrasSistema.VISIVEL, barrasAposVoltar())
        val chrome = chromeDaApresentacao("Apresentar", true)
        assertTrue(chrome.fechar)
        assertTrue(chrome.compartilhar)
        assertFalse(chrome.notas)
        assertFalse(chrome.laudo)
        assertFalse(chrome.historico)
        assertFalse(chrome.edicao)
    }

    @Test fun apresentacaoSemRedeUsaODocumentoLocal() {
        assertTrue(podeApresentarSemRede(temDocumentoLocal = true))
        assertFalse(podeApresentarSemRede(temDocumentoLocal = false))
        assertTrue(leitorBloqueiaRede())
        val script = scriptAplicarEstado("""{"lance":100,"cliente":"Padaria d'Aurora"}""")
        assertTrue(script.contains("atualizar"))
        assertFalse(script.contains("http://"))
        assertFalse(script.contains("https://"))
    }

    @Test fun restaurarVoltaAoOriginalEIdentificaOCenario() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("lance" to 40.0))
        assertEquals("Cenário: exploração", cenarioAtual(explorado, aprovado))
        assertEquals(40.0, JSONObject(explorado).getDouble("lance"), 0.0)
        val restaurado = restaurarValores(aprovado)
        assertEquals(aprovado, restaurado)
        assertEquals(20.0, JSONObject(restaurado).getDouble("lance"), 0.0)
        assertEquals("Cenário: valores aprovados", cenarioAtual(restaurado, aprovado))
        assertEquals(aprovado, versaoGravada(aprovado))
    }

    @Test fun rascunhoNaoEntraEmApresentacao() {
        assertFalse(entraEmApresentacao(false))
        assertTrue(entraEmApresentacao(true))
        assertFalse(podeExportarOuApresentar(false, "Apresentar"))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Apresentar", false))
        val preso = chromeDaApresentacao("Apresentar", false)
        assertFalse(preso.compartilhar)
        assertFalse(preso.notas || preso.laudo || preso.historico || preso.edicao)
        val chrome = chromeDaApresentacao("Revisar", false)
        assertFalse(chrome.compartilhar)
        assertTrue(chrome.notas)
        assertTrue(chrome.laudo)
        assertTrue(chrome.historico)
        assertTrue(chrome.edicao)
    }

    @Test fun exploracaoNaoAlteraFormulaNemVersaoGravada() {
        val aprovado = consorcio().toString()
        val captura = JSONObject(aprovado).put("formula", "lance embutido na parcela").put("lance", 80).toString()
        assertNull(estadoDeExploracao(aprovado, captura))
        assertEquals(aprovado, versaoGravada(aprovado))
        assertEquals("Crédito × (1 + administração + reserva) ÷ prazo", JSONObject(aprovado).getString("formula"))

        val dentro = estadoDeExploracao(aprovado, JSONObject(aprovado).put("lance", 140).toString())!!
        assertEquals(100.0, JSONObject(dentro).getDouble("lance"), 0.0)
        assertEquals(JSONObject(aprovado).getString("formula"), JSONObject(dentro).getString("formula"))
        assertEquals(aprovado, versaoGravada(aprovado))
    }

    @Test fun cenarioEscolhidoContinuaNaListaAprovada() {
        val base = JSONObject().put("nome", "Base").put("valor", 1000).put("prazo", 12).put("taxa", 1)
            .put("formula", "f base").put("calculo", "c base")
        val alto = JSONObject().put("nome", "Alto").put("valor", 2000).put("prazo", 12).put("taxa", 1)
            .put("formula", "f alto").put("calculo", "c alto")
        val aprovado = JSONObject().put("produto", "Investimento").put("valor", 1000).put("prazo", 12).put("taxa", 1)
            .put("formula", "f base").put("calculo", "c base").put("selecionado", 0)
            .put("cenarios", JSONArray().put(base).put(alto)).toString()
        val captura = JSONObject(aprovado).put("selecionado", 5).put("formula", "f alto").put("calculo", "c alto").toString()
        val estado = estadoDeExploracao(aprovado, captura)!!
        assertEquals(1, JSONObject(estado).getInt("selecionado"))
        assertEquals("f alto", JSONObject(estado).getString("formula"))
        assertEquals("Cenário: Alto", cenarioAtual(estado, aprovado))
        assertEquals(aprovado, versaoGravada(aprovado))
        assertNull(estadoDeExploracao(aprovado, JSONObject(aprovado).put("formula", "f nova").put("calculo", "c nova").toString()))
    }

    @Test fun graficoTotaisEMemoriaSaemDoMesmoEvento() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("lance" to 40.0))
        val quadro = quadroAoVivo(explorado, aprovado)
        assertTrue(quadro.grafico.contains("200000"))
        assertTrue(quadro.totais.contains("lance 80000"))
        assertTrue(quadro.memoria.contains("lance 80000"))
        assertTrue(quadro.memoria.contains(quadro.grafico))
        assertTrue(quadro.memoria.contains(quadro.totais))
        assertEquals("Cenário: exploração", quadro.cenario)
        assertEquals("Crédito × (1 + administração + reserva) ÷ prazo", JSONObject(explorado).getString("formula"))

        val f = Ficha(grupo = "g", produto = "Consórcio", cliente = "Padaria Aurora Ltda", versao = 1, dados = aprovado)
        val fn = html(f).substringAfter("function atualizar(usuario)").substringBefore("if(!c&&!s")
        assertTrue(fn.contains("el('grafico')"))
        assertTrue(fn.contains("el('resultado')"))
        assertTrue(fn.contains("el('extra')"))
        assertTrue(fn.contains("el('memoria')"))
        assertTrue(fn.contains("el('cenario')"))
        assertTrue(fn.split("money(lanceValor)").size >= 3)
        assertTrue(modeloVersao >= 5)
    }

    @Test fun estadoSobreviveAGirarApresentarSairEPrevia() {
        val estado = explorar(consorcio().toString(), mapOf("lance" to 55.0))
        for (passo in PassoApresentacao.entries) {
            assertEquals(estado, conservarControles(estado, passo))
            assertEquals(55.0, JSONObject(conservarControles(estado, passo)).getDouble("lance"), 0.0)
        }
    }

    @Test fun notificacaoDeSaidaNaoExpoeAtendimentoAnterior() {
        val cliente = "Padaria Aurora Ltda"
        val aviso = notificacaoAoSair(cliente)
        assertEquals("", aviso)
        assertFalse(notificacaoExpoeAtendimento(aviso, cliente))
        assertTrue(notificacaoExpoeAtendimento("Atendimento Padaria Aurora Ltda", cliente))
    }
}
