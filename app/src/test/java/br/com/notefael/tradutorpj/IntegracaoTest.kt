package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IntegracaoTest {
    private val exemplo = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"Teste","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""
    private val indices = "BCB SGS 432 Selic 12/12/2026: 15.00% · BCB SGS 12 CDI 11/12/2026: 0.055131%"

    private fun gerarCom(respostas: List<String>, opcoes: Opcoes = Opcoes(), envios: MutableList<String> = mutableListOf()): String {
        var i = 0
        return solicitar(
            "Explique o consórcio",
            "Consórcio",
            "teste",
            Ia { texto, _ ->
                envios += texto
                respostas[minOf(i++, respostas.lastIndex)]
            },
            opcoes
        ) { indices }
    }

    private fun visual(formula: String, margem: Int = 30) = JSONObject()
        .put("dadosIniciais", JSONObject().put("margem", margem))
        .put(
            "controles",
            JSONArray().put(
                JSONObject().put("id", "producao").put("tipo", "numero").put("unidade", "un")
                    .put("minimo", 0).put("maximo", 500).put("valorInicial", 0)
            )
        )
        .put("resultados", JSONArray().put(JSONObject().put("id", "retorno").put("unidade", "reais").put("formula", formula)))
        .put("fontes", JSONArray().put(JSONObject().put("orgao", "BCB").put("referencia", "SGS fictícia").put("data", "2026-12-12")))

    @Test fun pedidoUsaComposicaoInedita() {
        val envios = mutableListOf<String>()
        gerarCom(listOf(exemplo), envios = envios)
        assertEquals(1, envios.size)
        val versaoEnviada = Regex("""Prompt inédito v(\d+)""").find(envios.single())?.groupValues?.get(1)
        assertEquals(VERSAO_PROMPT_INEDITO.toString(), versaoEnviada)
        assertTrue(envios[0].contains("- pmt:"))
        assertTrue(envios[0].contains(indices))
    }

    @Test fun formulasDoPacoteSaoCompiladasENaoFinitoBloqueia() {
        assertNull(conferirFormulas(visual("producao * margem")))
        assertEquals("visual.resultados", conferirFormulas(visual("eval(producao)"))!!.caminho)
        assertEquals("visual.resultados", conferirFormulas(visual("outra * 2"))!!.caminho)
        assertEquals("visual.resultados[0].formula", conferirFormulas(visual("margem / producao"))!!.caminho)
    }

    @Test fun respostaInvalidaEhReparadaEFicaAguardandoRevisao() {
        val envios = mutableListOf<String>()
        var corrigido: Desfecho.AguardandoRevisao? = null
        val ruim = exemplo.replace("1966.67", "1.00")
        val dados = gerarCom(listOf(ruim, exemplo), Opcoes(aoCorrigir = { corrigido = it }), envios)
        assertEquals(1966.67, JSONObject(dados).getDouble("resultado"), 0.0)
        assertEquals("resultado", corrigido!!.diagnosticoInicial.caminho)
        assertEquals(2, envios.size)
        assertTrue(envios[1].contains("Diagnóstico: CALCULO em resultado"))
        assertFalse(envios[1].contains("\"resultado\":1.00"))
    }

    @Test fun doisReparosSemSucessoBloqueiamORascunho() {
        val envios = mutableListOf<String>()
        val erro = assertThrows(RascunhoBloqueado::class.java) { gerarCom(listOf("não é json"), envios = envios) }
        assertEquals(3, envios.size)
        assertEquals(MotivoBloqueio.LIMITE_REPAROS, erro.desfecho.motivo)
    }

    @Test fun cancelamentoNaoPedeReparo() {
        val envios = mutableListOf<String>()
        val erro = assertThrows(RascunhoBloqueado::class.java) {
            gerarCom(listOf("{}"), Opcoes(cancelado = { true }), envios)
        }
        assertEquals(1, envios.size)
        assertEquals(MotivoBloqueio.CANCELADO, erro.desfecho.motivo)
    }

    @Test fun ajusteEnviaSoOContextoEExigeConstantes() {
        val repo = RepositorioMemoria()
        val origem = registrarRevisao(repo, "g", "ficha-1", exemplo)
        val historico = Historico(repo, "g") { "ficha-2" }
        val ajuste = Ajuste.SoLinguagem("Linguagem mais simples")
        val envios = mutableListOf<String>()
        val opcoes = Opcoes(maximoPedido = MAXIMO_CONTEXTO, conferir = conferirConstantes(origem.conteudo))
        val outro = exemplo.replace("\"lance\":20", "\"lance\":30")
        val novo = exemplo.replace("\"Exemplo\"", "\"Mais simples\"")
        var i = 0
        val dados = solicitar(
            historico.contextoDoAjuste(origem, ajuste),
            "Consórcio",
            "teste",
            Ia { texto, _ ->
                envios += texto
                if (i++ == 0) outro else novo
            },
            opcoes
        ) { indices }
        assertTrue(envios[0].contains("Não altere:"))
        assertFalse(envios[0].contains("236000/120"))
        assertTrue(envios[1].contains("CALCULO em valor"))
        val revisao = historico.ajustar(origem, ajuste, conteudoDe(JSONObject(dados)))
        assertEquals("ficha-1", revisao.origemId)
        assertEquals(listOf("texto"), historico.comparar(origem, revisao).map { it.campo })
    }

    @Test fun registroNaoAlteraRevisaoExistente() {
        val repo = RepositorioMemoria()
        val primeira = registrarRevisao(repo, "g", "a", exemplo)
        assertEquals(primeira, registrarRevisao(repo, "g", "a", exemplo))
        val outroPrazo = exemplo.replace("\"prazo\":120", "\"prazo\":60")
        val mexida = registrarRevisao(repo, "g", "a", outroPrazo)
        assertEquals("a", mexida.origemId)
        assertNotEquals("a", mexida.id)
        assertEquals(mexida, registrarRevisao(repo, "g", "a", outroPrazo))
        assertEquals(listOf(primeira, mexida), repo.listar("g"))
    }

    @Test fun conteudoSobreviveAoJson() {
        val cenario = """{"nome":"Base","valor":1000.5,"prazo":12,"taxa":1.45}"""
        val dados = exemplo.dropLast(1) + ",\"cenarios\":[$cenario]}"
        val revisao = registrarRevisao(RepositorioMemoria(), "g", "a", dados)
        assertEquals(revisao.conteudo, conteudoDeJson(revisao.paraJson()))
    }
}
