package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M28 · consórcio fictício: (100000 × 1,18) ÷ 60 = 1966,67. */
class DivergenciasTest {
    private val revisao = Revisao("r1", "a1", 1, null, Conteudo("texto", emptyList(), mapOf("valor" to 100000.0), emptyList()))
    private fun dados(resultado: Double) = JSONObject(
        """{"valor":100000,"prazo":60,"taxa":18,"reserva":0,"lance":0,"resultado":$resultado,
        "explicacao":"Consórcio fictício","risco":"Sem data de contemplação.","fonte":"Simulação fictícia",
        "formula":"total ÷ prazo","calculo":"118000 ÷ 60"}""",
    ).toString()

    private fun achado(id: String, g: Gravidade, m: Mudanca?) = AchadoAuditoria(id, g, "Achado $id", "Porque sim", "Memória de cálculo", m)
    private val cinco = listOf(
        achado("c", Gravidade.CRITICO, Mudanca("resultado", "1000", "1966.67")),
        achado("a", Gravidade.ALTO, Mudanca("taxa", "18", "20")),
        achado("m", Gravidade.MEDIO, null),
        achado("b", Gravidade.BAIXO, Mudanca("explicacao", "Consórcio fictício", "Consórcio fictício, em linguagem simples")),
        achado("i", Gravidade.INFORMATIVO, Mudanca("fonte", "Simulação fictícia", "Simulação fictícia de teste")),
    )

    private fun auditoria(resultado: Double = 1000.0, achados: List<AchadoAuditoria> = cinco) =
        Auditoria(Parecer("a1", "r1", GEM, "resumo", achados), revisao, "Consórcio", dados(resultado))

    @Test fun cincoGravidadesTemCincoTratamentos() {
        assertEquals(5, Gravidade.entries.map { it.tratamento }.toSet().size)
        val a = auditoria()
        assertThrows(IllegalStateException::class.java) { a.dispensar("c") }
        assertThrows(IllegalStateException::class.java) { a.dispensar("a") }
        assertThrows(IllegalStateException::class.java) { a.confirmarPremissa("c") }
        assertEquals(listOf("c", "a"), a.bloqueios().map { it.id })
        a.confirmarPremissa("a")
        a.incluirRisco("m")
        assertTrue(JSONObject(a.dados).getString("risco").endsWith("Achado m"))
        assertEquals(listOf("c"), a.bloqueios().map { it.id })
    }

    @Test fun loteNaoResolveCriticoECopiaPreservaAInicial() {
        val a = auditoria()
        val inicial = a.dadosIniciais
        assertEquals(listOf("b", "i"), a.aceitarEmLote())
        assertEquals(Situacao.PENDENTE, a.situacao("c"))
        assertFalse(a.podeSeguirParaAprovacao(true))
        assertEquals(listOf("explicacao", "fonte"), a.diferencas().map { it.campo })
        a.aceitar("c")
        a.confirmarPremissa("a")
        a.dispensar("m")
        assertTrue(a.validacao().passou)
        assertTrue(a.podeSeguirParaAprovacao())
        assertEquals(inicial, a.dadosIniciais)
        assertEquals(1000.0, JSONObject(inicial).getDouble("resultado"), 0.0)
        assertTrue(a.diferencas().any { it.campo == "resultado" })
    }

    @Test fun validacoesRepetemAposCadaMudanca() {
        // Nova taxa sem recalcular o resultado: a conferência acusa e o crítico volta a bloquear.
        val a = auditoria()
        a.aceitar("c")
        assertTrue(a.validacao().passou)
        a.aceitar("a")
        assertEquals(ClassificacaoConferencia.Inconsistencia, a.validacao().laudo!!.classificacao)
        assertEquals(listOf("c"), a.bloqueios().map { it.id })
        assertFalse(a.podeSeguirParaAprovacao(true))
    }

    @Test fun diferencaProibidaNaoEntraNaCopia() {
        val a = auditoria(achados = listOf(
            achado("x", Gravidade.BAIXO, Mudanca("risco", "", "novo risco")),
            achado("y", Gravidade.BAIXO, Mudanca("cliente", "", "Outro")),
        ))
        assertThrows(IllegalArgumentException::class.java) { a.aceitarEmLote() }
        assertEquals(a.dadosIniciais, a.dados)
    }

    private fun propostaDebate(rodadas: Int = 3) = proporDebate(
        proporRevisao(revisao, GPT, emptyList(), emptyList(), listOf("Padaria Aurora")),
        achado("c", Gravidade.CRITICO, null).copy(achado = "Parcela da Padaria Aurora errada"),
        listOf("Padaria Aurora"), rodadas,
    )

    @Test fun debateInconclusivoRespeitaLimiteEMantemDivergencia() {
        val a = auditoria()
        var chamadas = 0
        val p = propostaDebate()
        assertFalse(p.dados.contains("Aurora"))
        assertTrue(p.aviso.contains("3 chamadas"))
        assertEquals(0, chamadas)
        val d = debater(p.autorizar(), { _, _ -> chamadas++; RespostaRevisor("talvez") })
        assertEquals(3, chamadas)
        assertEquals(Posicao.INCONCLUSIVO, d.posicao)
        assertTrue(a.divergencias().any { it.id == "c" })
        assertEquals(a.dadosIniciais, a.dados)
        assertThrows(IllegalArgumentException::class.java) { propostaDebate(4) }
    }

    @Test fun debatePodeSerInterrompidoERetiradaNaoResolveSozinha() {
        val controle = ControleRevisao()
        var chamadas = 0
        val d = debater(propostaDebate().autorizar(), { _, _ -> chamadas++; controle.cancelar(); RespostaRevisor("x") }, controle)
        assertEquals(1, chamadas)
        assertEquals(FalhaRevisao.CANCELADO, d.falha)
        val a = auditoria()
        val r = debater(propostaDebate().autorizar(), { _, _ -> RespostaRevisor("retiro", posicao = Posicao.RETIRA) })
        assertEquals(1, r.rodadas.size)
        assertEquals(Situacao.PENDENTE, a.situacao("c"))
    }
}
