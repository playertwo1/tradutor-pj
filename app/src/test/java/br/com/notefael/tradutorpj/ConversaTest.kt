package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M67 · Conversa sem IA. Dados fictícios da Padaria Norte. */
class ConversaTest {
    private val inicio = abrirConversa("Conversacional")

    private fun pergunta(c: ConversaModo) = efeito(c).let { e -> e.plano.perguntas.firstOrNull()?.let { perguntaNaTela(it, e.campos) } }

    @Test fun dialogoForaDeOrdemTerminaSemPerguntaRepetida() {
        var c = ouvir(inicio, "Capital de giro para a Padaria Norte, a taxa é 1,8% ao mês")
        val perguntas = mutableListOf(pergunta(c))
        // Perguntou o valor, veio o prazo.
        c = ouvir(c, "uns dois anos")
        perguntas += pergunta(c)
        c = ouvir(c, "são R$ 200 mil")
        assertNull(pergunta(c))
        assertEquals(listOf("Qual é o valor?", "Em 24 meses, qual é o valor?"), perguntas)
        assertEquals(CamposPedido("Capital de giro", "200 mil", "24", "1,8%"), efeito(c).campos)
        val tela = leituraDaConferencia("", c.texto)
        assertEquals("200 mil", tela.valor)
        assertEquals("24", tela.prazo)
        assertEquals("1,8%", tela.taxa)
        assertTrue(tela.ambiguidades.none { it.campo == CampoDitado.TAXA })
    }

    @Test fun perguntaLigadaAoQueJaFoiDito() {
        assertEquals("Os R$ 200 mil são em quantos meses?", pergunta(ouvir(inicio, "Capital de giro de R$ 200 mil")))
        assertEquals(
            "Qual é a taxa de administração para os R$ 200 mil em 120 meses?",
            pergunta(ouvir(inicio, "Consórcio de R$ 200 mil em 120 meses"))
        )
        assertEquals("Qual é a taxa para 36 meses?", perguntaNaTela(PERGUNTA_TAXA, CamposPedido(prazo = "36")))
        assertEquals("Os R$ 1.500,50 são em quantos meses?", perguntaNaTela(PERGUNTA_PRAZO, CamposPedido(valor = "1.500,50")))
        // Sem contexto, ou com formato que não dá para ler, vale a pergunta curta.
        assertEquals(PERGUNTA_PRAZO, perguntaNaTela(PERGUNTA_PRAZO, CamposPedido()))
        assertEquals(PERGUNTA_PRAZO, perguntaNaTela(PERGUNTA_PRAZO, CamposPedido(valor = "1500.50")))
        assertEquals(PERGUNTA_PRODUTO, perguntaNaTela(PERGUNTA_PRODUTO, CamposPedido(valor = "200 mil")))
    }

    @Test fun unsDoisAnosViraVinteEQuatroMesesVisivelECorrigivel() {
        val pedido = "Capital de giro de R$ 200 mil, prazo de uns dois anos"
        assertEquals("24", camposDe(pedido).prazo)
        val tela = leituraDaConferencia("", pedido)
        assertEquals("24", tela.prazo)
        val aviso = tela.ambiguidades.single { it.campo == CampoDitado.PRAZO }
        assertEquals("Entendi 24 meses. Se não for isso, corrija o prazo.", aviso.pergunta)
        assertEquals("uns 2 anos", aviso.trecho)
        assertEquals("30", efeitoNaTela("Conversacional", pedido, "", "", "30", "", "", "", "").campos.prazo)
        assertEquals("24", completarComDitado("", "", "", "", "", "em cerca de dois anos").prazo)
        assertEquals("30", camposDe("por uns dois anos e meio").prazo)
        assertEquals("24", camposDe("vinte e quatro meses").prazo)
        assertEquals("120", camposDe("duzentos mil e cento e vinte meses").prazo)
    }

    @Test fun historiaENumeroSemUnidadeNaoViramPrazo() {
        assertNull(camposDe("A padaria existe há uns dois anos").prazo)
        assertNull(camposDe("São uns dois anos de mercado").prazo)
        assertNull(camposDe("Prazo de dez anos").prazo)
        assertNull(camposDe("a reunião é daqui a um mês").prazo)
        assertNull(camposDe("não sei a taxa\n24 meses").taxa)
    }

    @Test fun taxaSemPeriodoContinuaPerguntando() {
        val tela = leituraDaConferencia("", "Capital de giro de R$ 200 mil em uns dois anos com taxa de 2%")
        assertEquals("A taxa é ao mês ou ao ano?", tela.ambiguidades.single { it.campo == CampoDitado.TAXA }.pergunta)
        assertEquals("2%", tela.taxa)
    }

    @Test fun naoSeiEODeSempreNaoViramValorNemRepetemAPergunta() {
        val base = ouvir(inicio, "Capital de giro de R$ 200 mil")
        for (resposta in listOf("não sei", "o de sempre")) {
            val e = efeito(ouvir(base, resposta))
            assertNull(resposta, e.campos.prazo)
            assertNull(resposta, e.campos.taxa)
            // Responde só ao prazo, que era a pergunta da vez. A taxa ainda é perguntada.
            assertEquals(resposta, listOf(PERGUNTA_TAXA), e.plano.perguntas)
            assertTrue(resposta, e.plano.hipoteses.single().startsWith("Prazo não informado"))
        }
        assertTrue(efeito(ouvir(base, "o de sempre")).plano.hipoteses.single().contains("\"o de sempre\""))
        val taxa = efeito(ouvir(base, "a taxa é a de sempre"))
        assertNull(taxa.campos.taxa)
        assertEquals(listOf(PERGUNTA_PRAZO), taxa.plano.perguntas)
    }

    @Test fun correcaoConfirmaSoOQueMudou() {
        val base = ouvir(inicio, "Consórcio de R$ 200 mil em 120 meses")
        assertNull(efeito(base).confirmacao)
        assertNull(efeito(ouvir(base, "taxa de 16%")).confirmacao)
        assertEquals("Mudou: valor para R$ 250 mil.", efeito(ouvir(base, "Na verdade são R$ 250 mil")).confirmacao)
        assertEquals("Mudou: prazo para 180 meses.", efeito(ouvir(base, "melhor 180 meses")).confirmacao)
        // Campo editado à mão vale mais: a confirmação mostra o que está na tela.
        val texto = ouvir(base, "Na verdade são R$ 250 mil").texto
        assertEquals("Mudou: valor para R$ 300 mil.", efeitoNaTela("Conversacional", texto, "", "300000", "", "", "", "", "").confirmacao)
    }

    @Test fun mensagensComValorLevamOAvisoENaoOferecemAjuda() {
        val ficha = Ficha(
            id = "f1",
            grupo = "g",
            produto = "Consórcio",
            cliente = "Padaria Exemplo",
            versao = 1,
            aprovada = true,
            dados = JSONObject().put("valor", 100000).put("prazo", 48).put("taxa", 15).put("explicacao", "Explicação fictícia")
                .put("risco", "Risco fictício").put("fonte", "Fonte fictícia").put("formula", "credito").put("calculo", "parcela").toString()
        )
        val material = prepararHtml(ficha, selecionarCenarios(cenariosDePreparacao(ficha), setOf("original")), VersaoMaterial.COMPLETA)
        for (tom in TomMensagem.entries) {
            val texto = mensagemDeEnvio(material, tom, "Segue a parcela de 500 por mês.")
            assertTrue(tom.name, texto.endsWith(aviso))
            assertFalse(tom.name, Regex("(?i)disposição|dúvida|é só falar|qualquer coisa").containsMatchIn(tom.abertura + tom.fecho))
        }
    }
}
