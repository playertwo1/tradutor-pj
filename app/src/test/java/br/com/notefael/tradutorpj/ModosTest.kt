package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dados fictícios da Padaria Norte. Sem rede, Room ou login. */
class ModosTest {
    private val pedido = "Explique consórcio de R$ 200 mil em 120 meses para a Padaria Norte"
    private val urgente = "Atendimento urgente de consórcio de R$ 200 mil em 120 meses para a Padaria Norte"
    private val viabilidade = "Viabilidade detalhada do consórcio de R$ 200 mil em 120 meses para a Padaria Norte"

    private fun forcar(c: ConversaModo, modo: String) = confirmarTroca(proporTroca(c, modo))

    @Test
    fun automaticoSeparaUrgenciaDeViabilidade() {
        val agora = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), urgente))
        val reuniao = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), viabilidade))
        assertEquals("Rápido", agora.modo)
        assertEquals(ORIGEM_INSTRUCAO, agora.origem)
        assertEquals(SELECAO_AUTOMATICA, agora.preferencia)
        assertEquals("Detalhado", reuniao.modo)
        assertEquals(ORIGEM_AUTOMATICA, reuniao.origem)
        assertEquals(PESQUISA_M24, reuniao.plano.pesquisa)
        assertTrue(agora.plano.pesquisa.isEmpty())
    }

    @Test
    fun preferenciaNaoEModoDaConversa() {
        val preso = efeito(ouvir(abrirConversa("Detalhado"), pedido))
        assertEquals("Detalhado", preso.preferencia)
        assertEquals("Detalhado", preso.modo)
        assertEquals(ORIGEM_PREFERENCIA, preso.origem)
        assertEquals("Conversacional", preso.sugestao)
        val vence = efeito(ouvir(abrirConversa("Conversacional"), urgente))
        assertEquals("Conversacional", vence.preferencia)
        assertEquals("Rápido", vence.modo)
        assertEquals(ORIGEM_INSTRUCAO, vence.origem)
    }

    @Test
    fun mesmaSolicitacaoNosTresModos() {
        val base = ouvir(abrirConversa(SELECAO_AUTOMATICA), pedido)
        val rapido = efeito(forcar(base, "Rápido"))
        val conversa = efeito(base)
        val detalhado = efeito(forcar(base, "Detalhado"))

        assertEquals("Conversacional", conversa.modo)
        assertEquals(listOf(PERGUNTA_TAXA), conversa.plano.perguntas)
        assertFalse(conversa.plano.perguntas.contains(PERGUNTA_VALOR))
        assertFalse(conversa.plano.perguntas.contains(PERGUNTA_PRAZO))
        assertFalse(conversa.plano.perguntas.contains(PERGUNTA_PRODUTO))

        assertEquals("Rápido", rapido.modo)
        assertTrue(rapido.plano.perguntas.isEmpty())
        assertTrue(rapido.plano.hipoteses.any { it.contains("Taxa não informada") })
        assertTrue(rapido.plano.riscos.contains("bloqueio"))
        assertTrue(rapido.plano.pesquisa.isEmpty())

        assertEquals("Detalhado", detalhado.modo)
        assertTrue(detalhado.plano.questionario.contains(PERGUNTA_TAXA))
        assertFalse(detalhado.plano.questionario.contains(PERGUNTA_VALOR))
        assertFalse(detalhado.plano.questionario.contains(PERGUNTA_PRAZO))
        assertFalse(detalhado.plano.questionario.contains(PERGUNTA_PRODUTO))
        assertEquals(200_000.0, detalhado.plano.cenarios.single().valores.getValue("valor"), 0.0)
        assertEquals(120.0, detalhado.plano.cenarios.single().valores.getValue("prazo"), 0.0)
        assertFalse(detalhado.plano.cenarios.single().valores.containsKey("taxa"))
        assertEquals(PESQUISA_M24, detalhado.plano.pesquisa)
        assertTrue(detalhado.plano.rotulosCenarios.any { it.contains("sem número inventado") })

        val enviado = textoEnviado(pedido, rapido.plano)
        assertTrue(enviado.contains("Modo: Rápido"))
        assertTrue(enviado.contains("Hipóteses assumidas:"))
        assertTrue(enviado.contains("Taxa não informada"))
        assertFalse(rapido.plano.hipoteses.any { it.contains("Padaria") })
    }

    @Test
    fun trocaManualSoValeDepoisDaConfirmacao() {
        var c = ouvir(abrirConversa(SELECAO_AUTOMATICA), urgente)
        assertEquals("Rápido", efeito(c).modo)
        c = proporTroca(c, "Detalhado")
        assertEquals("Rápido", efeito(c).modo)
        assertEquals("Detalhado", efeito(c).pendente)
        c = confirmarTroca(c)
        assertEquals("Detalhado", efeito(c).modo)
        assertEquals(ORIGEM_MANUAL, efeito(c).origem)
        c = ouvir(c, "Corrija o valor para R$ 250 mil")
        val e = efeito(c)
        assertEquals("Detalhado", e.modo)
        assertEquals("250 mil", e.campos.valor)
        assertEquals("120", e.campos.prazo)
        assertEquals("Consórcio", e.campos.produto)
        assertFalse(e.plano.questionario.contains(PERGUNTA_VALOR))
        assertTrue(e.plano.questionario.contains(PERGUNTA_TAXA))
        c = ouvir(c, "O cliente precisa agora")
        assertEquals("Rápido", efeito(c).modo)
        assertEquals(ORIGEM_INSTRUCAO, efeito(c).origem)
    }

    @Test
    fun dadoCorrigidoNaoEPedidoDeNovo() {
        val base = ouvir(abrirConversa(SELECAO_AUTOMATICA), pedido)
        val texto = efeito(ouvir(base, "Corrija o valor para R$ 250 mil"))
        assertEquals("250 mil", texto.campos.valor)
        assertFalse(texto.plano.perguntas.contains(PERGUNTA_VALOR))
        val form = efeito(corrigirCampo(base, valor = "250 mil"))
        assertEquals("250 mil", form.campos.valor)
        assertEquals(listOf(PERGUNTA_TAXA), form.plano.perguntas)
    }

    @Test
    fun ultimaInstrucaoExplicitaPrevalece() {
        val gera = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), "A reunião é amanhã, mas gere agora"))
        assertEquals("Rápido", gera.modo)
        assertTrue(gera.plano.gerarAgora)
        assertTrue(gera.plano.perguntas.isEmpty())
        val depois = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), "Gere agora. A reunião é amanhã"))
        assertEquals("Detalhado", depois.modo)
        assertFalse(depois.plano.gerarAgora)
        assertEquals(PESQUISA_M24, depois.plano.pesquisa)
        val minutos = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), "O cliente sai em 5 minutos. Explique consórcio de R$ 200 mil em 120 meses para a Padaria Norte"))
        assertEquals("Rápido", minutos.modo)
        assertEquals("200 mil", minutos.campos.valor)
        assertEquals("120", minutos.campos.prazo)
    }

    @Test
    fun naoSeiEEditavelNaoRepetemAPergunta() {
        val base = "Explique consórcio de R$ 200 mil em 120 meses para a Padaria Norte. "
        val naoSei = efeito(forcar(ouvir(abrirConversa(SELECAO_AUTOMATICA), base + "Não sei a taxa."), "Conversacional"))
        assertFalse(naoSei.plano.perguntas.contains(PERGUNTA_TAXA))
        assertFalse(naoSei.plano.perguntas.contains(PERGUNTA_VALOR))
        assertTrue(naoSei.plano.hipoteses.any { it.contains("não sabe") })
        val editavel = efeito(forcar(ouvir(abrirConversa(SELECAO_AUTOMATICA), base + "Deixe a taxa editável."), "Conversacional"))
        assertFalse(editavel.plano.perguntas.contains(PERGUNTA_TAXA))
        assertTrue(editavel.plano.hipoteses.any { it.contains("Controle editável") })
    }

    // ---------- M41: o Produto da conferência cobre o texto; escolha explícita não é trocada ----------

    private val estudoCnc = "Estudo de caso fictício: Oficina Horizonte CNC"

    @Test
    fun produtoDaConferenciaEvitaPerguntarDeNovo() {
        // Só o texto não conhece CNC (catálogo fixo): pergunta o produto.
        val soTexto = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), estudoCnc))
        assertEquals("Conversacional", soTexto.modo)
        assertTrue(soTexto.plano.perguntas.contains(PERGUNTA_PRODUTO))
        // Com o Produto já preenchido pela conferência, não pergunta de novo e o pedido segue fiel.
        val naTela = efeitoNaTela(SELECAO_AUTOMATICA, estudoCnc, "Equipamento CNC", "", "", "", "", "", "")
        assertEquals("Equipamento CNC", naTela.campos.produto)
        assertFalse(naTela.plano.perguntas.contains(PERGUNTA_PRODUTO))
        val rapido = efeitoNaTela("Rápido", estudoCnc, "Equipamento CNC", "", "", "", "", "", "")
        assertTrue(rapido.plano.hipoteses.none { it.startsWith("Produto não informado") })
        assertTrue(textoEnviado(estudoCnc, rapido.plano).startsWith(estudoCnc))
        // D9 foi revogada em 13/12: o aviso de risco não promete bloqueio de documento ou dado bancário.
        assertTrue(rapido.plano.riscos.contains("bloqueio"))
        assertFalse(rapido.plano.riscos.contains("bancário"))
        assertFalse(rapido.plano.riscos.contains("documento"))
    }

    @Test
    fun estudoDeConsorcioNaoViraCncEEscolhaExplicitaPrevalece() {
        val consorcio = "Estudo de caso fictício de consórcio em 120 meses"
        val doTexto = efeito(ouvir(abrirConversa(SELECAO_AUTOMATICA), consorcio))
        assertEquals("Consórcio", doTexto.campos.produto)
        assertFalse(doTexto.plano.perguntas.contains(PERGUNTA_PRODUTO))
        // Formulário com Consórcio e pedido que diz CNC: o campo vence, nada é convertido.
        val escolhido = efeitoNaTela(SELECAO_AUTOMATICA, estudoCnc, "Consórcio", "", "", "", "", "", "")
        assertEquals("Consórcio", escolhido.campos.produto)
    }
}
