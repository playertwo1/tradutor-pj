package br.com.notefael.tradutorpj

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testes de estado da tela Revisar: abas, indicador de atenção/bloqueio, barra fixa e guarda de reentrada. */
class RevisarEstadoTest {
    private fun laudo(classificacao: ClassificacaoConferencia): LaudoConferencia = when (classificacao) {
        ClassificacaoConferencia.Verificado -> laudoDosNumeros(
            produto = "Consórcio",
            valor = BigDecimal("200000"),
            prazo = 120,
            taxaPercentual = BigDecimal("16"),
            reservaPercentual = BigDecimal("2"),
            resultado = BigDecimal("1966.67"),
            temProvaIndependente = true,
        )
        ClassificacaoConferencia.RevisaoNecessaria -> laudoDosNumeros(
            produto = "Consórcio",
            valor = BigDecimal("200000"),
            prazo = 120,
            taxaPercentual = BigDecimal("16"),
            reservaPercentual = BigDecimal("2"),
            resultado = BigDecimal("1966.67"),
            temProvaIndependente = false,
        )
        ClassificacaoConferencia.Inconsistencia -> laudoDosNumeros(
            produto = "Consórcio",
            valor = BigDecimal("200000"),
            prazo = 120,
            taxaPercentual = BigDecimal("16"),
            reservaPercentual = BigDecimal("2"),
            resultado = BigDecimal("1.00"),
            temProvaIndependente = true,
        )
    }.also { assertEquals(classificacao, it.classificacao) }

    @Test fun indicadorDaAbaRevisaoRefleteLaudoECorrecaoAutomatica() {
        assertEquals(IndicadorRevisao.NENHUM, indicadorAbaRevisao(null, temCorrecaoAutomatica = false))
        assertEquals(IndicadorRevisao.NENHUM, indicadorAbaRevisao(laudo(ClassificacaoConferencia.Verificado), temCorrecaoAutomatica = false))
        assertEquals(IndicadorRevisao.ATENCAO, indicadorAbaRevisao(null, temCorrecaoAutomatica = true))
        assertEquals(IndicadorRevisao.ATENCAO, indicadorAbaRevisao(laudo(ClassificacaoConferencia.Verificado), temCorrecaoAutomatica = true))
        assertEquals(IndicadorRevisao.ATENCAO, indicadorAbaRevisao(laudo(ClassificacaoConferencia.RevisaoNecessaria), temCorrecaoAutomatica = false))
        assertEquals(IndicadorRevisao.BLOQUEIO, indicadorAbaRevisao(laudo(ClassificacaoConferencia.Inconsistencia), temCorrecaoAutomatica = false))
        assertEquals(IndicadorRevisao.BLOQUEIO, indicadorAbaRevisao(laudo(ClassificacaoConferencia.Inconsistencia), temCorrecaoAutomatica = true))
    }

    @Test fun barraFixaMostraApenasOGrupoPrincipalDoEstadoAtual() {
        // Rascunho verificado ou sem laudo -> Aprovar e salvar
        assertEquals(
            GrupoAcaoRevisar.AprovarRascunho,
            grupoAcaoRevisar(aprovada = false, laudo = null, conferenciaExplicita = false, podeCompartilhar = false),
        )
        assertEquals(
            GrupoAcaoRevisar.AprovarRascunho,
            grupoAcaoRevisar(aprovada = false, laudo = laudo(ClassificacaoConferencia.Verificado), conferenciaExplicita = false, podeCompartilhar = false),
        )

        // Rascunho com Revisão necessária exige Conferi esta revisão antes de Aprovar e salvar
        assertEquals(
            GrupoAcaoRevisar.ConferirAntesDeAprovar,
            grupoAcaoRevisar(aprovada = false, laudo = laudo(ClassificacaoConferencia.RevisaoNecessaria), conferenciaExplicita = false, podeCompartilhar = false),
        )
        assertEquals(
            GrupoAcaoRevisar.AprovarRascunho,
            grupoAcaoRevisar(aprovada = false, laudo = laudo(ClassificacaoConferencia.RevisaoNecessaria), conferenciaExplicita = true, podeCompartilhar = false),
        )

        // H2: Inconsistência bloqueia aprovação mesmo se conferenciaExplicita for true
        assertEquals(
            GrupoAcaoRevisar.BloqueadoPorInconsistencia,
            grupoAcaoRevisar(aprovada = false, laudo = laudo(ClassificacaoConferencia.Inconsistencia), conferenciaExplicita = false, podeCompartilhar = false),
        )
        assertEquals(
            GrupoAcaoRevisar.BloqueadoPorInconsistencia,
            grupoAcaoRevisar(aprovada = false, laudo = laudo(ClassificacaoConferencia.Inconsistencia), conferenciaExplicita = true, podeCompartilhar = false),
        )

        // Aprovado exibe Apresentar e Compartilhar conforme permissão (D7)
        assertEquals(
            GrupoAcaoRevisar.Aprovado(podeCompartilhar = true),
            grupoAcaoRevisar(aprovada = true, laudo = laudo(ClassificacaoConferencia.Inconsistencia), conferenciaExplicita = false, podeCompartilhar = true),
        )
        assertEquals(
            GrupoAcaoRevisar.Aprovado(podeCompartilhar = false),
            grupoAcaoRevisar(aprovada = true, laudo = null, conferenciaExplicita = false, podeCompartilhar = false),
        )
    }

    @Test fun guardaReentradaSincronizaEstadoOcupadoEReabilitaAposFalha() {
        val historico = mutableListOf<Boolean>()
        val guarda = GuardaReentrada { historico += it }

        assertFalse(guarda.ocupada())
        assertTrue(historico.isEmpty())
        assertEquals("Aprovar e salvar", rotuloAprovar(aprovando = false))

        assertTrue(guarda.entrar())
        assertTrue(guarda.ocupada())
        assertEquals(listOf(true), historico)
        assertEquals("Aprovando e salvando…", rotuloAprovar(aprovando = true))

        // Segundo toque concorrente é ignorado sem duplicar notificação
        assertFalse(guarda.entrar())
        assertTrue(guarda.ocupada())
        assertEquals(listOf(true), historico)

        // Falha na captura ou gravação libera e reabilita o botão
        guarda.liberar()
        assertFalse(guarda.ocupada())
        assertEquals(listOf(true, false), historico)

        // Liberar duas vezes não dispara notificação duplicada
        guarda.liberar()
        assertEquals(listOf(true, false), historico)

        // Nova tentativa entra normalmente
        assertTrue(guarda.entrar())
        assertTrue(guarda.ocupada())
        assertEquals(listOf(true, false, true), historico)
    }

    @Test fun selosEAbasERegrasDeChromeDaApresentacaoPreservados() {
        assertEquals(listOf(AbaRevisar.PREVIA, AbaRevisar.REVISAO), AbaRevisar.entries)
        assertEquals("Rascunho · Revisar", rotuloSeloRevisar(aprovada = false, versao = 1))
        assertEquals("✓ Aprovado v3", rotuloSeloRevisar(aprovada = true, versao = 3))

        val apresentar = chromeDaApresentacao("Apresentar", aprovada = true)
        assertTrue(apresentar.fechar)
        assertTrue(apresentar.compartilhar)
        assertFalse(apresentar.notas)
        assertFalse(apresentar.laudo)
        assertFalse(apresentar.historico)
        assertFalse(apresentar.edicao)

        val revisarRascunho = chromeDaApresentacao("Revisar", aprovada = false)
        assertFalse(revisarRascunho.compartilhar)
        assertTrue(revisarRascunho.notas && revisarRascunho.laudo && revisarRascunho.historico && revisarRascunho.edicao)
    }
}
