package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PacoteHibridoTest {
    private fun pacote(): JSONObject {
        val dados = JSONObject("""{"valor":120000,"prazo":48,"taxa":1.2,"reserva":0,"lance":0,"margem":30,"explicacao":"Equipamento fictício","risco":"Receita pode variar","fonte":"BCB SGS 432 em 2026-12-12","formula":"Price","calculo":"prestação constante","resultado":3277.78,"cenarios":[{"nome":"base","valor":120000,"prazo":48,"taxa":1.2,"formula":"Price","calculo":"base"},{"nome":"alternativo","valor":100000,"prazo":48,"taxa":1.2,"formula":"Price","calculo":"alternativo"}]}""")
        val controle = JSONObject().put("id", "producaoMensal").put("tipo", "numero").put("unidade", "unidades/mês")
            .put("minimo", 0).put("maximo", 500).put("valorInicial", 80).put("resultadoIds", org.json.JSONArray().put("retornoMensal"))
        val visual = JSONObject().put("html", "<main>Planejamento de torno CNC <img src='resource://icone'></main>")
            .put("css", ".retorno{color:#333}").put("js", "const resultado = 12")
            .put("recursos", JSONObject().put("icone", "data:image/svg+xml;base64,PHN2Zz4="))
            .put("dadosIniciais", dados).put("controles", org.json.JSONArray().put(controle))
            .put("resultados", org.json.JSONArray().put(JSONObject().put("id", "retornoMensal").put("unidade", "reais/mês").put("valorInicial", 2400).put("formula", "producaoMensal * margem")))
            .put("fontes", org.json.JSONArray().put(JSONObject().put("orgao", "BCB").put("referencia", "SGS fictícia 432").put("data", "2026-12-12")))
            .put("limites", JSONObject().put("maximoExecucoes", 100).put("timeoutMs", 3000))
        return JSONObject().put("formato", PacoteHibrido.VERSAO)
            .put("pedido", JSONObject().put("atendimentoId", "atendimento-ficticio").put("revisaoOrigem", "rev-3").put("idioma", "pt-BR").put("modo", "comparar"))
            .put("resposta", JSONObject().put("provedor", "simulado").put("conteudo", "resposta sintética"))
            .put("visual", visual)
    }

    @Test fun aceitaTemaIneditoSemCatalogoDeProduto() {
        val novo = pacote()
        novo.getJSONObject("visual").put("dadosIniciais", JSONObject().put("producaoMensal", 80).put("margem", 30))
        val lida = PacoteHibrido.ler(novo.toString())
        assertTrue(lida is PacoteHibrido.Leitura.Novo)
        assertTrue((lida as PacoteHibrido.Leitura.Novo).pacote.getJSONObject("visual").getString("html").contains("torno CNC"))
    }

    @Test fun solicitarValidaPacoteSemEntregarSeuJsAoHtmlLegado() {
        val envelope = pacote()
        val dados = envelope.getJSONObject("visual").getJSONObject("dadosIniciais")
        dados.put("resultado", resultadoEsperado("Equipamento CNC", 120000.0, 48, 1.2, 0.0))
        val resposta = solicitar("Comparar torno fictício", "Equipamento CNC", "token-sintético", Ia { _, _ -> envelope.toString() }) { "Índice fictício" }
        val resultante = JSONObject(resposta)
        assertFalse(resultante.has("pacoteHibrido"))
        val ficha = Ficha(grupo = "teste", produto = "Equipamento CNC", cliente = "empresa fictícia", versao = 2, dados = resposta)
        assertFalse(html(ficha).contains("const resultado = 12"))
    }

    @Test fun legadoVaiAoLeitorCompativelSemMutacao() {
        val original = JSONObject("""{"valor":1000,"prazo":12,"taxa":1,"reserva":0,"lance":0,"explicacao":"Legado","risco":"Fictício","fonte":"Teste","formula":"Price","calculo":"12 meses","resultado":88.85}""")
        val serializadoAntes = original.toString()
        val leitura = PacoteHibrido.ler(serializadoAntes)
        assertTrue(leitura is PacoteHibrido.Leitura.Legado)
        assertEquals(serializadoAntes, (leitura as PacoteHibrido.Leitura.Legado).dados.toString())
    }

    @Test fun entradaTruncadaFalhaRecuperavelmente() {
        assertThrows(Exception::class.java) { PacoteHibrido.ler("{\"formato\":\"${PacoteHibrido.VERSAO}\",\"visual\":") }
    }

    @Test fun idDuplicadoFalha() {
        val p = pacote()
        val visual = p.getJSONObject("visual")
        val controles = visual.getJSONArray("controles")
        controles.put(JSONObject(controles.getJSONObject(0).toString()))
        assertThrows(IllegalArgumentException::class.java) { PacoteHibrido.ler(p.toString()) }
    }

    @Test fun recursoLocalAusenteFalha() {
        val p = pacote()
        val visual = p.getJSONObject("visual")
        visual.put("recursos", JSONObject())
        assertThrows(IllegalArgumentException::class.java) { PacoteHibrido.ler(p.toString()) }
    }

    @Test fun controleNaoPodeReutilizarIdDeResultado() {
        val p = pacote()
        p.getJSONObject("visual").getJSONArray("controles").getJSONObject(0).put("id", "retornoMensal")
        assertThrows(IllegalArgumentException::class.java) { PacoteHibrido.ler(p.toString()) }
    }

    @Test fun jsQueRedeclaraVariaveisDoLeitorFalha() {
        for (js in listOf("const d = {}", "let d=1", "var el", "function el(x){}")) {
            val p = pacote()
            p.getJSONObject("visual").put("js", js)
            assertThrows(js, IllegalArgumentException::class.java) { PacoteHibrido.ler(p.toString()) }
        }
        val ok = pacote()
        ok.getJSONObject("visual").put("js", "const dado = 1; d.valor = 2; el('x')")
        assertTrue(PacoteHibrido.ler(ok.toString()) is PacoteHibrido.Leitura.Novo)
    }

    @Test fun versaoDesconhecidaFalha() {
        assertThrows(IllegalArgumentException::class.java) { PacoteHibrido.ler("""{"formato":"9.0.0"}""") }
    }
}
