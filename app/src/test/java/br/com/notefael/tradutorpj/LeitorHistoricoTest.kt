package br.com.notefael.tradutorpj

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Leitor do pacote e painel de revisões. Dados fictícios; a função pura não abre WebView nem grava revisão. */
class LeitorHistoricoTest {
    private val legado = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"Teste","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""

    private fun pacote(): JSONObject {
        val dados = JSONObject("""{"valor":120000,"prazo":48,"taxa":1.2,"reserva":0,"lance":0,"margem":30,"explicacao":"Equipamento fictício","risco":"Receita pode variar","fonte":"BCB SGS 432 em 2026-12-12","formula":"Price","calculo":"prestação constante","resultado":3277.78,"cenarios":[{"nome":"base","valor":120000,"prazo":48,"taxa":1.2,"formula":"Price","calculo":"base"},{"nome":"alternativo","valor":100000,"prazo":48,"taxa":1.2,"formula":"Price","calculo":"alternativo"}]}""")
        val controle = JSONObject().put("id", "producaoMensal").put("tipo", "numero").put("unidade", "unidades/mês")
            .put("minimo", 0).put("maximo", 500).put("valorInicial", 80).put("resultadoIds", JSONArray().put("retornoMensal"))
        val visual = JSONObject().put("html", "<main>Planejamento de torno CNC <img src='resource://icone'></main>")
            .put("css", ".retorno{color:#333}").put("js", "const resultado = 12;</script><script>alert(1)")
            .put("recursos", JSONObject().put("icone", "data:image/svg+xml;base64,PHN2Zz4="))
            .put("dadosIniciais", dados).put("controles", JSONArray().put(controle))
            .put("resultados", JSONArray().put(JSONObject().put("id", "retornoMensal").put("unidade", "reais/mês").put("valorInicial", 2400).put("formula", "producaoMensal * margem")))
            .put("fontes", JSONArray().put(JSONObject().put("orgao", "BCB").put("referencia", "SGS fictícia 432").put("data", "2026-12-12")))
            .put("limites", JSONObject().put("maximoExecucoes", 100).put("timeoutMs", 3000))
        return JSONObject().put("formato", PacoteHibrido.VERSAO)
            .put("pedido", JSONObject().put("atendimentoId", "atendimento-ficticio").put("revisaoOrigem", "rev-3").put("idioma", "pt-BR").put("modo", "comparar"))
            .put("resposta", JSONObject().put("provedor", "simulado").put("conteudo", "resposta sintética"))
            .put("visual", visual)
    }

    private fun ficha(dados: String) = Ficha(grupo = "g", produto = "Consórcio", cliente = "Alfa Ltda", versao = 1, dados = dados)

    @Test fun explicadorAntigoContinuaNoLeitorLegado() {
        val dados = solicitar("Exemplo", "Consórcio", "t", Ia { _, _ -> legado }) { "BCB" }
        val f = ficha(dados)
        assertFalse(JSONObject(dados).has("visual"))
        assertEquals(html(f, true), htmlParaLeitor(f, true))
        assertEquals(html(f, null), htmlParaLeitor(f, null))
        assertTrue(htmlParaLeitor(f, false).contains("Como calculei"))
    }

    @Test fun pacoteHibridoRenderizaHtmlCssJsSemEntregarOJsAoLeitorAntigo() {
        val envelope = pacote()
        val resposta = solicitar("Comparar torno fictício", "Equipamento CNC", "token", Ia { _, _ -> envelope.toString() }) { "Índice fictício" }
        val f = ficha(resposta)
        assertTrue(JSONObject(resposta).has("visual"))
        assertFalse(html(f).contains("const resultado = 12"))
        assertFalse(f.dadosDoLeitor().contains("const resultado = 12"))
        val doc = htmlParaLeitor(f, null)
        assertTrue(doc.contains("<main>Planejamento de torno CNC"))
        assertTrue(doc.contains("const resultado = 12"))
        assertTrue(doc.contains(".retorno{color:#333}"))
        assertTrue(doc.contains("data:image/svg+xml;base64,PHN2Zz4="))
        assertFalse(doc.contains("resource://icone"))
        assertFalse(doc.contains("</script><script>alert(1)"))
        assertTrue(doc.contains(aviso))
        assertTrue(doc.contains("base-uri 'none'"))
        assertTrue(webViewDocumentoCabe(doc))
        val snapshot = f.dadosDoLeitor()
        val preservado = comVisualPreservado(resposta, snapshot)
        assertEquals("const resultado = 12;</script><script>alert(1)", JSONObject(preservado).getJSONObject("visual").getString("js"))
        assertTrue(htmlParaLeitor(ficha(preservado), null).contains("Planejamento de torno CNC"))
        assertFalse(html(ficha(preservado)).contains("const resultado = 12"))
    }

    @Test fun historicoListaDataMotivoComparaValoresEReabreSemSobrescrever() {
        val repo = RepositorioMemoria()
        val primeira = registrarRevisao(repo, "g", "rev-1", legado)
        val taxaNova = legado.replace(""""taxa":16""", """"taxa":17""")
        val segunda = registrarRevisao(repo, "g", "rev-2", taxaNova)
        val historico = Historico(repo, "g")
        val quando = Instant.parse("2026-12-12T15:00:00Z").toEpochMilli()
        val linhas = linhasDoHistorico(historico.revisoes(), mapOf(primeira.id to quando), primeira.id)
        assertEquals("12/12/2026", linhas.first().data)
        assertEquals("Versão inicial", linhas.first().motivo)
        assertTrue(linhas.first().aprovada)
        assertEquals("Sem data", linhas.last().data)
        assertTrue(linhas.last().motivo.contains("taxa"))
        assertTrue(linhas.last().atual)
        assertFalse(linhas.first().atual)
        val mudancas = valoresAlterados(historico.comparar(primeira, segunda))
        assertEquals(listOf("taxa"), mudancas.map { it.campo })
        assertNotEquals(mudancas.single().antes, mudancas.single().depois)
        assertTrue(valoresAlterados(listOf(Mudanca("texto", "a", "b"))).isEmpty())
        historico.aprovar(primeira.id)
        val atual = historico.ultimaValida()
        val vista = vistaReaberta(historico, primeira.id)
        assertEquals(atual, historico.ultimaValida())
        assertEquals(primeira.numero, vista.numero)
        assertEquals(atual.numero, vista.atualNumero)
        assertTrue(vista.aprovada)
        assertNotEquals(vista.numero, vista.atualNumero)
        assertEquals(2, historico.revisoes().size)
    }
}
