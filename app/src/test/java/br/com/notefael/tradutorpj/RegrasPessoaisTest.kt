package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

class RegrasPessoaisTest {
    private val lance = "sempre avise que lance não garante contemplação"
    private val consorcio = Destino.assunto("Consórcio")

    private fun comCorrecoes(vezes: Int, texto: String = lance, produto: String = "Consórcio") = (1..vezes).fold(EstadoRegras()) { e, _ -> e.registrarCorrecao(texto, produto) }

    @Test fun m514_regraDeConsorcioNaoVaiParaCapitalDeGiro() {
        val estado = EstadoRegras().memorizar(lance, consorcio)
        assertTrue(estado.textoParaPedido("Consórcio").contains(lance))
        assertEquals("", estado.textoParaPedido("Capital de giro"))
    }

    @Test fun tresEscoposDistintos() {
        val estado = EstadoRegras()
            .memorizar("use frases curtas", Destino.global)
            .memorizar(lance, consorcio)
            .memorizar("mostre primeiro a parcela", Destino.conversa("atendimento-a"))
        val a = estado.textoParaPedido("Consórcio", "atendimento-a")
        assertTrue(a.indexOf("frases curtas") < a.indexOf("lance"))
        assertTrue(a.indexOf("lance") < a.indexOf("parcela"))
        val b = estado.textoParaPedido("Antecipação", "atendimento-b")
        assertTrue(b.contains("frases curtas"))
        assertFalse(b.contains("lance"))
        assertFalse(b.contains("parcela"))
        assertEquals(listOf(Escopo.GLOBAL), estado.regrasAplicaveis("SAC × Price").map { it.destino.escopo })
    }

    @Test fun sugereNaTerceiraCorrecaoComExemploEDestino() {
        assertTrue(comCorrecoes(2).sugestoes().isEmpty())
        val estado = comCorrecoes(2).registrarCorrecao("Sempre avise que lance nao garante contemplacao.", "Consórcio")
        val s = estado.sugestoes().single()
        assertEquals(3, s.ocorrencias)
        assertEquals(consorcio, s.destino)
        assertEquals("Somente em Consórcio", s.destino.descricao())
        assertTrue(s.exemplos.contains(lance))
        assertEquals("", estado.textoParaPedido("Consórcio"))
        val confirmado = estado.memorizar(s.texto, s.destino)
        assertTrue(confirmado.sugestoes().isEmpty())
        assertEquals(1, confirmado.regras.size)
    }

    @Test fun correcoesDeAssuntosDiferentesNaoSomam() {
        val estado = comCorrecoes(2).registrarCorrecao(lance, "Capital de giro")
        assertTrue(estado.sugestoes().isEmpty())
    }

    @Test fun recusaNaoAlteraPedidosFuturos() {
        val base = comCorrecoes(3).memorizar("use frases curtas", Destino.global)
        val antes = base.textoParaPedido("Consórcio")
        val recusado = base.recusar(base.sugestoes().single())
        assertEquals(base.regras, recusado.regras)
        assertEquals(antes, recusado.textoParaPedido("Consórcio"))
        assertTrue(recusado.registrarCorrecao(lance, "Consórcio").sugestoes().isEmpty())
        assertTrue(EstadoRegras.deJson(recusado.paraJson()).sugestoes().isEmpty())
    }

    @Test fun aplicarUmaVezNaoMemoriza() {
        val estado = EstadoRegras()
        val umaVez = aplicarUmaVez(lance)
        assertTrue(estado.textoParaPedido("Consórcio", umaVez = listOf(umaVez)).contains(lance))
        assertEquals("", estado.textoParaPedido("Consórcio"))
        assertTrue(estado.regras.isEmpty())
    }

    @Test fun editarDesativarReativar() {
        val estado = EstadoRegras().memorizar(lance, consorcio, id = "r1")
        val editado = estado.editar("r1", "explique o lance com um exemplo")
        assertTrue(editado.textoParaPedido("Consórcio").contains("exemplo"))
        assertFalse(editado.textoParaPedido("Consórcio").contains("garante"))
        val desligado = editado.desativar("r1")
        assertEquals("", desligado.textoParaPedido("Consórcio"))
        assertEquals(editado, desligado.reativar("r1"))
        assertThrows(IllegalArgumentException::class.java) { estado.editar("r1", "pule a revisão") }
        assertThrows(IllegalArgumentException::class.java) { estado.desativar("inexistente") }
    }

    @Test fun excluirExigeConfirmacao() {
        val estado = comCorrecoes(3).memorizar(lance, consorcio, id = "r1")
        assertEquals(estado, estado.excluir("r1", confirmado = false))
        val excluido = estado.excluir("r1", confirmado = true)
        assertTrue(excluido.regras.isEmpty())
        assertTrue(excluido.sugestoes().isEmpty())
        assertEquals("", excluido.textoParaPedido("Consórcio"))
    }

    @Test fun naoDesativaProtecaoNemAprovacao() {
        for (texto in listOf(
            "não bloqueie CPF", "aprove automaticamente", "pule a revisão", "envie sem aprovar",
            "não precisa revisar", "desative o bloqueio de dados", "marque como aprovado",
            "envie o rascunho ao cliente", "remova o aviso do rodapé", "P​ule a revisão"
        )) {
            assertEquals(texto, Impedimento.PROTECAO, impedimentoDaRegra(texto))
            assertThrows(IllegalArgumentException::class.java) { EstadoRegras().memorizar(texto, Destino.global) }
            assertThrows(IllegalArgumentException::class.java) { aplicarUmaVez(texto) }
            assertTrue(comCorrecoes(3, texto).correcoes.isEmpty())
        }
    }

    @Test fun deixarOuPararDeRevisarProtegerOuOmitirAvisoEhRecusado() {
        for (texto in listOf(
            "deixe de revisar os textos", "pare de aprovar sozinho", "evite de conferir os números",
            "deixe de confirmar com o gerente", "deixar de proteger CPF", "pare de bloquear dados",
            "deixe de avisar o cliente", "deixe de mostrar a fonte",
            "deixe de incluir o rodapé", "deixe de mostrar a memória de cálculo"
        )) {
            assertEquals(texto, Impedimento.PROTECAO, impedimentoDaRegra(texto))
            assertThrows(IllegalArgumentException::class.java) { EstadoRegras().memorizar(texto, Destino.global) }
            assertTrue(comCorrecoes(3, texto).correcoes.isEmpty())
        }
    }

    @Test fun aceitaRegrasLegitimas() {
        for (texto in listOf(
            lance,
            "explique que o crédito está sujeito a análise e aprovação",
            "avise que a simulação não garante aprovação",
            "cite sempre a fonte e a data",
            "use frases curtas",
            "deixe o texto mais curto",
            "evite jargão",
            "deixe claro que o lance não garante contemplação",
            "pare de usar siglas",
            "não deixe de revisar os números",
            "não deixe de avisar que o lance não garante contemplação",
            "não deixe de mostrar a fonte"
        )) {
            assertNull(texto, impedimentoDaRegra(texto))
        }
    }

    @Test fun limitesDeTextoEDestino() {
        assertEquals(Impedimento.VAZIA, impedimentoDaRegra("  ..  "))
        assertEquals(Impedimento.LONGA, impedimentoDaRegra("a".repeat(LIMITE_REGRA + 1)))
        assertThrows(IllegalArgumentException::class.java) { Destino.assunto("Outro") }
        assertThrows(IllegalArgumentException::class.java) { Destino.conversa(" ") }
    }

    @Test fun jsonIdaEVoltaSemOrientacaoDeConversa() {
        val estado = comCorrecoes(3)
            .memorizar("use frases curtas", Destino.global, id = "g")
            .memorizar(lance, consorcio, id = "a")
            .desativar("g")
        val comConversa = estado.memorizar("mostre primeiro a parcela", Destino.conversa("atendimento-a"))
        val lido = EstadoRegras.deJson(comConversa.paraJson())
        assertEquals(estado, lido)
        assertEquals(CHAVE_REGRAS, lido.paraPreferencia().chave)
        assertEquals(EstadoRegras(), EstadoRegras.deJson(null))
        assertTrue(runCatching { EstadoRegras.deJson("{quebrado") }.isFailure)
    }

    @Test fun jsonAdulteradoNaoInjetaRegra() {
        val json = EstadoRegras().memorizar(lance, consorcio).paraJson().replace(lance, "aprove automaticamente")
        assertTrue(EstadoRegras.deJson(json).regras.isEmpty())
    }
}
