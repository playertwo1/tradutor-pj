package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pedidos fictícios. Sem microfone e sem rede. */
class DitadoTelaTest {
    @Test fun bloqueioAntesDeGravar() {
        assertEquals(BloqueioDitado.SEM_RECONHECIMENTO, bloqueioParaGravar(false, false, false))
        assertEquals(BloqueioDitado.SEM_IDIOMA, bloqueioParaGravar(true, false, true))
        assertEquals(BloqueioDitado.SEM_PERMISSAO, bloqueioParaGravar(true, true, false))
        assertNull(bloqueioParaGravar(true, true, null))
        assertNull(bloqueioParaGravar(true, true, true))
        val mensagens = BloqueioDitado.entries.map { mensagemDitado(it) }
        assertEquals(3, mensagens.distinct().size)
        assertTrue(mensagens.all { it.contains("digitar") && it.contains("permanece") })
    }

    @Test fun soPtBrInstaladoConta() {
        assertTrue(ptBrInstalado(listOf("en-US", "pt-BR")))
        assertTrue(ptBrInstalado(listOf("PT-br")))
        assertTrue(ptBrInstalado(listOf("pt-BR-x-private")))
        assertFalse(ptBrInstalado(listOf("pt", "pt-PT", "en-BR", "por")))
        assertFalse(ptBrInstalado(emptyList()))
    }

    @Test fun mesclaAcrescentaEFinalSubstituiSemDuplicar() {
        assertEquals("já tinha", mesclarTranscricao("já tinha", "", ""))
        assertEquals("já tinha", mesclarTranscricao("já tinha", "  ", " "))
        assertEquals("duzentos mil", mesclarTranscricao("", " duzentos mil ", ""))
        assertEquals("Explique duzentos", mesclarTranscricao("Explique ", "duzentos", ""))
        assertEquals("Explique duzentos mil", mesclarTranscricao("Explique ", "duzentos mil", ""))
        assertEquals("Explique duzentos mil reais", mesclarTranscricao("Explique ", "duzentos mil", "duzentos mil reais"))
        assertEquals("Explique duzentos mil", mesclarTranscricao("Explique duzentos mil", "duzentos mil", ""))
        assertEquals("A final", mesclarTranscricao("A", "parcial", "final"))
    }

    @Test fun parciaisSeguidosNaoSeEmpilhamESegundaFalaAcrescenta() {
        var s = iniciarCaptura("Pedido: ")
        s = aplicarParcial(s, "duzentos")
        s = aplicarParcial(s, "duzentos mil")
        s = aplicarParcial(s, " ")
        assertEquals("Pedido: duzentos mil", s.texto)
        s = aplicarFinal(s, "duzentos mil reais")
        assertEquals("Pedido: duzentos mil reais", s.texto)
        assertFalse(s.ouvindo)
        s = aplicarFinal(s, "não entra")
        assertEquals("Pedido: duzentos mil reais", s.texto)
        s = iniciarCaptura(s.texto)
        s = aplicarParcial(s, "em 120 meses")
        assertEquals("Pedido: duzentos mil reais em 120 meses", s.texto)
    }

    @Test fun editarTravaAHipoteseENaoDuplica() {
        var s = iniciarCaptura("Explique ")
        s = aplicarParcial(s, "duzentos mil")
        s = editarCaptura(s, "Explique 200 mil")
        s = aplicarParcial(s, "duzentos mil em cento e vinte")
        assertEquals("Explique 200 mil", s.texto)
        s = aplicarFinal(s, "duzentos mil reais")
        assertEquals("Explique 200 mil", s.texto)
        assertFalse(s.ouvindo)
    }

    @Test fun pararConfirmaECancelarVoltaAoPedido() {
        var s = iniciarCaptura("já digitado")
        s = aplicarParcial(s, "lixo")
        assertEquals("já digitado", encerrarCaptura(s, FimCaptura.CANCELAR).texto)
        s = editarCaptura(s, "já digitado, corrigido")
        assertEquals("já digitado, corrigido", encerrarCaptura(s, FimCaptura.CANCELAR).texto)
        s = iniciarCaptura("base")
        s = aplicarParcial(s, "um")
        val parado = encerrarCaptura(s, FimCaptura.PARAR)
        assertEquals("base um", parado.texto)
        assertEquals("base um", aplicarFinal(parado, "um tardio").texto)
    }

    @Test fun silencioInterrupcaoEPausaPreservam() {
        var s = iniciarCaptura("pedido firme")
        assertEquals("pedido firme", encerrarCaptura(s, FimCaptura.SILENCIO).texto)
        s = aplicarParcial(s, "parcial ouvido")
        listOf(FimCaptura.SILENCIO, FimCaptura.INTERRUPCAO, FimCaptura.PAUSA).forEach { fim ->
            val fimSessao = encerrarCaptura(s, fim)
            assertEquals("pedido firme parcial ouvido", fimSessao.texto)
            assertFalse(fimSessao.ouvindo)
        }
        assertEquals(FimCaptura.SILENCIO, fimPorErro(6))
        assertEquals(FimCaptura.SILENCIO, fimPorErro(7))
        assertNull(fimPorErro(5))
        assertEquals(FimCaptura.INTERRUPCAO, fimPorErro(3))
        assertEquals(FimCaptura.INTERRUPCAO, fimPorErro(9))
        assertTrue(avisoDeFim(FimCaptura.SILENCIO)!!.contains("digitar"))
        assertTrue(avisoDeFim(FimCaptura.INTERRUPCAO)!!.contains("permanece"))
        assertNull(avisoDeFim(FimCaptura.PAUSA))
    }

    @Test fun telasQueOuvem() {
        assertTrue(telaOuveDitado("Início"))
        assertTrue(telaOuveDitado("Novo explicador"))
        assertFalse(telaOuveDitado("Confira antes de gerar"))
        assertFalse(telaOuveDitado("Biblioteca"))
    }

    @Test fun conferenciaPreencheSoOVazioEMostraCorrecao() {
        val pedido = "consórcio de duzentos mil reais em cento e vinte meses " +
            "a um vírgula quarenta e cinco por cento ao mês e reserva de três por cento"
        val p = completarComDitado("", "", "", "", "", pedido)
        assertEquals("Consórcio", p.produto)
        assertEquals("200000", p.valor)
        assertEquals("120", p.prazo)
        assertEquals("1,45%", p.taxa)
        assertEquals("3", p.reserva)
        assertEquals(
            listOf(
                CorrecaoDitado("duzentos mil", "200000"),
                CorrecaoDitado("cento e vinte", "120"),
                CorrecaoDitado("um vírgula quarenta e cinco por cento", "1,45%"),
                CorrecaoDitado("três por cento", "3%"),
            ),
            p.correcoes,
        )
        assertTrue(p.ambiguidades.isEmpty())
        val cheio = completarComDitado("Capital de giro", "9", "8", "7%", "6", pedido)
        assertEquals("Capital de giro", cheio.produto)
        assertEquals("9", cheio.valor)
        assertEquals("8", cheio.prazo)
        assertEquals("7%", cheio.taxa)
        assertEquals("6", cheio.reserva)
        assertEquals(p.correcoes, cheio.correcoes)
    }

    @Test fun anoEPrazoSemUnidadeNaoConvertem() {
        val anos = completarComDitado("", "", "", "", "", "prazo de dez anos")
        assertEquals("", anos.prazo)
        assertEquals(CampoDitado.PRAZO, anos.ambiguidades.single().campo)
        assertTrue(anos.ambiguidades.single().pergunta.contains("Nada foi convertido"))
        assertEquals("10 anos", anos.ambiguidades.single().trecho)
        val solto = completarComDitado("", "", "", "", "", "prazo de dez")
        assertEquals("", solto.prazo)
        assertEquals(CampoDitado.PRAZO, solto.ambiguidades.single().campo)
        assertEquals("O prazo é em meses ou anos?", solto.ambiguidades.single().pergunta)
    }

    @Test fun taxaSemPeriodoFicaVisivelENaoEscolheSozinha() {
        val uma = completarComDitado("", "", "", "", "", "taxa de um vírgula quarenta e cinco por cento")
        assertEquals("1,45%", uma.taxa)
        assertEquals(CampoDitado.TAXA, uma.ambiguidades.single().campo)
        val duas = completarComDitado("", "", "", "", "", "taxa de dois por cento e três por cento ao mês")
        assertEquals("", duas.taxa)
        assertTrue(duas.ambiguidades.any { it.campo == CampoDitado.TAXA })
    }
}
