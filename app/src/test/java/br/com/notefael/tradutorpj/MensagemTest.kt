package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MensagemTest {
    private val ficha = Ficha(
        id = "f1",
        grupo = "g",
        produto = "Consórcio",
        cliente = "Padaria Exemplo",
        versao = 2,
        aprovada = true,
        dados = JSONObject().put("valor", 100000).put("prazo", 48).put("taxa", 15).put("explicacao", "Explicação fictícia")
            .put("risco", "Risco fictício").put("fonte", "Fonte fictícia").put("indices", "Selic antiga")
            .put("formula", "credito").put("calculo", "parcela").toString()
    )

    private fun material(prazo: Int = 36) = prepararHtml(
        ficha,
        selecionarCenarios(cenariosDePreparacao(ficha, listOf(Explorado("$prazo meses", """{"prazo":$prazo}"""))), setOf("e1")),
        VersaoMaterial.COMPLETA
    )

    @Test fun tonsComAvisoSemDadoRestrito() {
        val m = material()
        val textos = TomMensagem.values().map { mensagemDeEnvio(m, it, personalizado = "Bom dia, veja a simulação.") }
        assertEquals(5, textos.toSet().size)
        textos.forEach {
            assertTrue(it.contains(aviso))
            assertTrue(it.contains("Meses 36"))
            assertTrue(it.contains(m.arquivo))
        }
        assertFalse(mensagemDeEnvio(m, TomMensagem.OBJETIVO, citarValores = false).contains(aviso))
        assertTrue(mensagemDeEnvio(m, TomMensagem.PERSONALIZADO, "Parcela de 500 por mês", false).contains(aviso))
    }

    @Test fun mensagemPersonalizadaVaziaRecusada() {
        val m = material()
        assertThrows(IllegalArgumentException::class.java) { mensagemDeEnvio(m, TomMensagem.PERSONALIZADO, "") }
    }

    @Test fun vinculoEGestoExplicito() {
        val m = material()
        val v = vincular(mensagemDeEnvio(m, TomMensagem.PROFISSIONAL), m)
        assertEquals("f1" to 2, v.fichaId to v.versao)
        assertEquals(listOf("e1"), v.cenarios)
        assertEquals("text/html", pedirEnvio(v, m, v.texto, true).mime)
        assertThrows(IllegalArgumentException::class.java) { pedirEnvio(v, m, v.texto, false) }
        assertThrows(IllegalArgumentException::class.java) { pedirEnvio(v, m, "texto que não foi vinculado", true) }
        assertThrows(IllegalArgumentException::class.java) { pedirEnvio(v, material(60), v.texto, true) }
    }

    @Test fun registroSerializaECancelarNaoEEntrega() {
        val r = registrarPreparacao("r1", 1000L, material(), FormatoCentral.HTML, mapOf("tom" to "OBJETIVO"))
        assertEquals(EstadoPreparacao.PREPARADO, r.estado)
        assertEquals(36.0, r.cenarios.single().valores.getValue("prazo"), 0.0)
        val aberta = mudarEstado(r, EstadoPreparacao.FOLHA_ABERTA)
        val cancelada = mudarEstado(aberta, EstadoPreparacao.CANCELADO)
        assertThrows(IllegalArgumentException::class.java) { mudarEstado(cancelada, EstadoPreparacao.ENTREGA_DECLARADA) }
        assertThrows(IllegalArgumentException::class.java) { mudarEstado(r, EstadoPreparacao.ENTREGA_DECLARADA) }
        assertEquals(listOf(r, cancelada), preparacoesDeJson(preparacoesParaJson(listOf(r, cancelada))))
    }

    @Test fun reproduzComAsPremissasOriginais() {
        val m = material()
        val r = registrarPreparacao("r1", 1000L, m, FormatoCentral.HTML)
        assertEquals(m.html, reproduzirPreparacao(r, ficha).html)
        assertThrows(IllegalArgumentException::class.java) { reproduzirPreparacao(r, ficha.copy(versao = 3)) }
        assertEquals(listOf("36 meses · prazo: 36.0 → 48.0"), compararComAtual(r, ficha))
    }

    @Test fun regerarCriaRascunhoSemTocarNoAprovado() {
        val antes = ficha.dados
        val novo = regerarComIndices(ficha, "Selic nova, referência 12/12/2026", 2000L, "f2")
        assertFalse(novo.aprovada)
        assertEquals(3, novo.versao)
        assertEquals("Selic nova, referência 12/12/2026", JSONObject(novo.dadosDoLeitor()).getString("indices"))
        assertEquals(antes, ficha.dados)
        assertThrows(IllegalArgumentException::class.java) { fichaParaCliente(novo) }
        assertThrows(IllegalArgumentException::class.java) { regerarComIndices(novo, "x", 1L, "f3") }
        assertThrows(IllegalArgumentException::class.java) { regerarComIndices(ficha, "x", 1L, "f1") }
    }

    @Test fun oitoFormatosDaCentral() {
        assertEquals(
            listOf("PDF", "HTML", "PNG", "CARDS", "PPTX", "XLSX", "MP4", "MENSAGEM"),
            FormatoCentral.values().map { it.name }
        )
        for (formato in FormatoCentral.values()) assertEquals(formato, registrarPreparacao("r", 1L, material(), formato).formato)
    }

    @Test fun historicoGravadoAntesContinuaLegivel() {
        val antigo = """[{"id":"r0","data":1000,"fichaId":"f1","versao":2,"formato":"CARDS","versaoMaterial":"RESUMIDA","alcance":"CONGELADO","parametros":[],"opcoes":{},"estado":"FOLHA_ABERTA","cenarios":[{"id":"original","nome":"Original aprovado","valores":{"valor":100000},"formula":"credito","calculo":"parcela","aprovado":true}]}]"""
        val r = preparacoesDeJson(antigo).single()
        assertEquals(VersaoMaterial.RESUMIDA, r.versaoMaterial)
        assertEquals(AlcanceHtml.CONGELADO, r.alcance)
        assertThrows(org.json.JSONException::class.java) { preparacoesDeJson(antigo.replace("\"formato\":\"CARDS\",", "")) }
    }

    @Test fun registroDoExplicadorDizOQueSaiu() {
        val aprovado = registroDoExplicador("r1", 1000L, ficha, FormatoCentral.PDF)
        assertEquals("Original aprovado", aprovado.cenarios.single().nome)
        assertTrue(aprovado.cenarios.single().aprovado)
        assertEquals(48.0, aprovado.cenarios.single().valores.getValue("prazo"), 0.0)
        assertNull(aprovado.versaoMaterial)
        assertEquals(EstadoPreparacao.FOLHA_ABERTA, aprovado.estado)

        val explorado = registroDoExplicador("r2", 1000L, ficha, FormatoCentral.HTML, exploracao = """{"prazo":36}""")
        assertEquals("Exploração ao vivo", explorado.cenarios.single().nome)
        assertFalse(explorado.cenarios.single().aprovado)
        assertEquals(36.0, explorado.cenarios.single().valores.getValue("prazo"), 0.0)
        assertEquals(listOf(aprovado, explorado), preparacoesDeJson(preparacoesParaJson(listOf(aprovado, explorado))))
        assertEquals(listOf("Exploração ao vivo · prazo: 36.0 → 48.0"), compararComAtual(explorado, ficha))
        assertThrows(IllegalArgumentException::class.java) { reproduzirPreparacao(explorado, ficha) }
        assertThrows(IllegalArgumentException::class.java) { registroDoExplicador("r3", 1L, ficha.copy(aprovada = false), FormatoCentral.PDF) }
        assertThrows(IllegalArgumentException::class.java) { registroDoExplicador("r4", 1L, ficha, FormatoCentral.PDF, exploracao = """{"formula":"outra"}""") }
    }

    @Test fun registroDoExplicadorUsaOCenarioDoPacote() {
        val cenario = { n: String, v: Int -> JSONObject().put("nome", n).put("valor", v).put("prazo", 12).put("taxa", 1).put("formula", "f $n").put("calculo", "c $n") }
        val dados = JSONObject(ficha.dados).put("cenarios", org.json.JSONArray().put(cenario("Base", 1000)).put(cenario("Alto", 2000)))
        val pacote = ficha.copy(produto = "Investimento", dados = dados.toString())
        val r = registroDoExplicador("r1", 1000L, pacote, FormatoCentral.MP4, cenario = 1).cenarios.single()
        assertEquals("c2" to "Alto", r.id to r.nome)
        assertEquals(2000.0, r.valores.getValue("valor"), 0.0)
        assertThrows(IllegalArgumentException::class.java) { registroDoExplicador("r2", 1L, pacote, FormatoCentral.MP4, cenario = 5) }
    }
}
