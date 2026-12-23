package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Validação inline, seleção não destrutiva de produto, hierarquia de erro e rótulo de versão. */
class ValidacaoEHierarquiaTest {
    @Test fun chipDeProdutoPreencheQuandoVazioOuModeloInicial() {
        assertEquals(
            "Explique Consórcio para ",
            pedidoAposEscolherProduto("", "Consórcio", ouvindo = false)
        )
        assertEquals(
            "Explique Capital de giro para ",
            pedidoAposEscolherProduto("   ", "Capital de giro", ouvindo = false)
        )
        assertEquals(
            "Explique SAC × Price para ",
            pedidoAposEscolherProduto("Explique Consórcio para ", "SAC × Price", ouvindo = false)
        )
        assertEquals(
            "Explique Antecipação para ",
            pedidoAposEscolherProduto("Explique Consórcio para", "Antecipação", ouvindo = false)
        )
    }

    @Test fun chipDeProdutoPreservaTextoDoUsuarioEDitadoAtivo() {
        assertNull(
            pedidoAposEscolherProduto("Explique Consórcio para Padaria Central", "Capital de giro", ouvindo = false)
        )
        assertNull(
            pedidoAposEscolherProduto("Cliente quer comparar parcelas", "Consórcio", ouvindo = false)
        )
        assertNull(
            pedidoAposEscolherProduto("", "Consórcio", ouvindo = true)
        )
        assertNull(
            pedidoAposEscolherProduto("Explique Consórcio para ", "Capital de giro", ouvindo = true)
        )
    }

    @Test fun validacaoDeConferenciaAceitaFormularioValido() {
        val v = validarConferencia(
            produto = "Consórcio",
            pedido = "Explique Consórcio de R$ 250.000 em 60 meses para Padaria Central.",
            reserva = "2,5",
            tamanhoTotal = 240
        )
        assertTrue(v.valido)
        assertNull(v.erroPedido)
        assertNull(v.erroProduto)
        assertNull(v.erroReserva)
        assertEquals(2.5, v.fundoReserva!!, 1e-6)
    }

    @Test fun validacaoDeConferenciaDetectaTodosOsErrosDeUmaVez() {
        val v = validarConferencia(
            produto = "",
            pedido = "   ",
            reserva = "25",
            tamanhoTotal = 100
        )
        assertFalse(v.valido)
        assertNotNull(v.erroPedido)
        assertNotNull(v.erroProduto)
        assertNull(v.erroReserva) // só valida reserva quando produto é Consórcio
    }

    @Test fun validacaoDeConferenciaValidaReservaDeConsorcioELimiteDeCaracteres() {
        val reservaAlta = validarConferencia("Consórcio", "Pedido válido", "25", 150)
        assertFalse(reservaAlta.valido)
        assertEquals("Informe um valor entre 0% e 20%.", reservaAlta.erroReserva)

        val reservaNegativa = validarConferencia("Consórcio", "Pedido válido", "-1", 150)
        assertFalse(reservaNegativa.valido)
        assertNotNull(reservaNegativa.erroReserva)

        val reservaTexto = validarConferencia("Consórcio", "Pedido válido", "abc", 150)
        assertFalse(reservaTexto.valido)
        assertNotNull(reservaTexto.erroReserva)

        val reservaLimites = validarConferencia("Consórcio", "Pedido válido", "0", 150)
        assertTrue(reservaLimites.valido)
        assertTrue(validarConferencia("Consórcio", "Pedido válido", "20", 150).valido)

        val outroProduto = validarConferencia("Capital de giro", "Pedido válido", "99", 150)
        assertTrue(outroProduto.valido)

        val longo = validarConferencia("Consórcio", "x".repeat(50), "2", ComposicaoPedido.MAXIMO_PEDIDO + 1)
        assertFalse(longo.valido)
        assertNotNull(longo.erroPedido)
        assertTrue(longo.erroPedido!!.contains("2001 / 2000"))

        val noLimite = validarConferencia("Consórcio", "x".repeat(50), "2", ComposicaoPedido.MAXIMO_PEDIDO)
        assertTrue(noLimite.valido)

        val ajuste = validarConferencia("", "", "99", ComposicaoPedido.MAXIMO_PEDIDO + 500, ajustando = true)
        assertTrue(ajuste.valido)
    }

    @Test fun acaoPrincipalDeErroMantemApenasUmPrimario() {
        assertEquals(AcaoErro.TENTAR_NOVAMENTE, acaoPrincipalErro(ErroGeracao.MONTAGEM, provDesligado = false, outroDesligado = false))
        assertEquals(AcaoErro.TENTAR_NOVAMENTE, acaoPrincipalErro(ErroGeracao.SEM_CONEXAO, provDesligado = false, outroDesligado = false))
        assertEquals(AcaoErro.ENTRAR, acaoPrincipalErro(ErroGeracao.LOGIN, provDesligado = false, outroDesligado = false))
        assertEquals(AcaoErro.ENTRAR, acaoPrincipalErro(ErroGeracao.CONTA_EXCLUIDA, provDesligado = false, outroDesligado = false))
        assertEquals(AcaoErro.OUTRO_PROVEDOR, acaoPrincipalErro(ErroGeracao.COTA, provDesligado = false, outroDesligado = false))
        assertEquals(AcaoErro.OUTRO_PROVEDOR, acaoPrincipalErro(ErroGeracao.PROVEDOR_DESATIVADO, provDesligado = true, outroDesligado = false))
        assertEquals(AcaoErro.USAR_SALVO, acaoPrincipalErro(ErroGeracao.PROVEDOR_DESATIVADO, provDesligado = true, outroDesligado = true))
    }

    @Test fun rotuloDeVersaoFormataComESemVersionName() {
        assertEquals("Tradutor PJ 0.2.0 · $aviso", rotuloVersaoApp("0.2.0"))
        assertEquals("Tradutor PJ 0.2.0-qa · $aviso", rotuloVersaoApp("0.2.0-qa"))
        assertEquals("Tradutor PJ · $aviso", rotuloVersaoApp(null))
        assertEquals("Tradutor PJ · $aviso", rotuloVersaoApp("   "))
    }

    @Test fun validarAjustePedidoBloqueiaVazioEAceitaInstrucao() {
        assertNotNull(validarAjustePedido(""))
        assertNotNull(validarAjustePedido("   \n\t "))
        assertEquals(null, validarAjustePedido("Linguagem mais simples"))
    }

    @Test fun validarTrocaClienteRejeitaVazioIgualLongoEProibido() {
        assertNotNull(validarTrocaCliente("Padaria Sol", ""))
        assertNotNull(validarTrocaCliente("Padaria Sol", "   "))
        assertNotNull(validarTrocaCliente("Padaria Sol", "padaria sol"))
        assertNotNull(validarTrocaCliente("Água Viva", "agua viva"))
        assertNotNull(validarTrocaCliente("Padaria Sol", "a".repeat(121)))
        assertNotNull(validarTrocaCliente("Padaria Sol", "Cliente <Novo>"))
        assertNotNull(validarTrocaCliente("Padaria Sol", "Cliente \"Novo\""))
        assertEquals(null, validarTrocaCliente("Padaria Sol", "Metalúrgica Aurora"))
    }
}
