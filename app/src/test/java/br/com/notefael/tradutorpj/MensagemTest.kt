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
        assertEquals(listOf("PDF", "HTML", "MENSAGEM"), FormatoCentral.values().filter { it.disponivel }.map { it.name })
        assertThrows(IllegalArgumentException::class.java) { registrarPreparacao("r", 1L, material(), FormatoCentral.MP4) }
    }
}
