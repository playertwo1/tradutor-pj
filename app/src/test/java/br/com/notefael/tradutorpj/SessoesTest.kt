package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

/** Tokens e hora fictícios. Sem login, rede ou Keystore: o armazenamento é um mapa em memória. */
class SessoesTest {
    private class ArmazenamentoFalso : ArmazenamentoSessao {
        val valores = HashMap<String, String>()
        override fun guardar(nome: String, token: String) { valores[nome] = token }
        override fun ler(nome: String): String? = valores[nome]
        override fun sair(nome: String) { valores.remove(nome) }
    }

    private val armazenamento = ArmazenamentoFalso()
    private var relogio = 1_000_000L
    private val validade = 2_000_000L
    private val sessoes = Sessoes(armazenamento) { relogio }

    private fun entrar(servico: Servico, token: String): Long {
        val t = sessoes.iniciar(servico)
        assertTrue(sessoes.concluir(servico, t, token, validade))
        return t
    }

    private fun falhou(bloco: () -> Unit): Throwable? = runCatching(bloco).exceptionOrNull()

    @Test
    fun sessaoAusenteInformaIndisponibilidade() {
        assertEquals(Estado.Ausente, sessoes.estado(Servico.CHATGPT))
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
        assertTrue(armazenamento.valores.isEmpty())
    }

    @Test
    fun provedoresSaoIsolados() {
        entrar(Servico.CHATGPT, "tok-gpt-ficticio")
        assertEquals(Estado.Ausente, sessoes.estado(Servico.GEMINI))
        assertNull(sessoes.tokenParaUso(Servico.GEMINI))
        entrar(Servico.GEMINI, "tok-gem-ficticio")

        sessoes.desconectar(Servico.CHATGPT)

        assertEquals(Estado.Ausente, sessoes.estado(Servico.CHATGPT))
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
        assertEquals(Estado.Ativa(validade), sessoes.estado(Servico.GEMINI))
        assertEquals("tok-gem-ficticio", sessoes.tokenParaUso(Servico.GEMINI))
        assertEquals(setOf("Gemini", "Gemini.expira"), armazenamento.valores.keys)
    }

    @Test
    fun loginEmUmProvedorNaoAlteraOutro() {
        entrar(Servico.GEMINI, "tok-gem-ficticio")
        val t = sessoes.iniciar(Servico.CHATGPT)
        sessoes.recusar(Servico.CHATGPT, t)
        assertEquals(Estado.Recusada, sessoes.estado(Servico.CHATGPT))
        assertEquals(Estado.Ativa(validade), sessoes.estado(Servico.GEMINI))
        assertEquals("tok-gem-ficticio", sessoes.tokenParaUso(Servico.GEMINI))
    }

    @Test
    fun expiracaoValeNoInstanteDaValidade() {
        entrar(Servico.CHATGPT, "tok-gpt-ficticio")
        relogio = validade - 1
        assertEquals(Estado.Ativa(validade), sessoes.estado(Servico.CHATGPT))
        assertEquals("tok-gpt-ficticio", sessoes.tokenParaUso(Servico.CHATGPT))
        relogio = validade
        assertEquals(Estado.Expirada, sessoes.estado(Servico.CHATGPT))
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
    }

    @Test
    fun renovacaoExigeNovoLogin() {
        entrar(Servico.CHATGPT, "tok-antigo")
        relogio = validade + 5
        assertEquals(Estado.Expirada, sessoes.estado(Servico.CHATGPT))
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertTrue(sessoes.concluir(Servico.CHATGPT, t, "tok-novo", relogio + 1000))
        assertEquals("tok-novo", sessoes.tokenParaUso(Servico.CHATGPT))
        assertEquals(Estado.Ativa(relogio + 1000), sessoes.estado(Servico.CHATGPT))
    }

    @Test
    fun tokenSemValidadeGravadaContaComoExpirado() {
        armazenamento.guardar("ChatGPT", "tok-legado")
        assertEquals(Estado.Expirada, sessoes.estado(Servico.CHATGPT))
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
    }

    @Test
    fun validadeJaPassadaEhRejeitada() {
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertTrue(falhou { sessoes.concluir(Servico.CHATGPT, t, "tok-x", relogio) } is IllegalArgumentException)
        assertNull(armazenamento.ler("ChatGPT"))
    }

    @Test
    fun tokenVazioEhRejeitadoSemGravar() {
        val t = sessoes.iniciar(Servico.GEMINI)
        assertTrue(falhou { sessoes.concluir(Servico.GEMINI, t, "  ", validade) } is IllegalArgumentException)
        assertTrue(armazenamento.valores.isEmpty())
    }

    @Test
    fun cancelamentoSemSessaoVoltaAAusente() {
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertEquals(Estado.Entrando(t), sessoes.estado(Servico.CHATGPT))
        assertTrue(sessoes.cancelar(Servico.CHATGPT, t))
        assertEquals(Estado.Ausente, sessoes.estado(Servico.CHATGPT))
        assertTrue(armazenamento.valores.isEmpty())
    }

    @Test
    fun cancelamentoPreservaSessaoAnterior() {
        entrar(Servico.CHATGPT, "tok-a")
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertEquals("tok-a", sessoes.tokenParaUso(Servico.CHATGPT))
        assertTrue(sessoes.cancelar(Servico.CHATGPT, t))
        assertEquals(Estado.Ativa(validade), sessoes.estado(Servico.CHATGPT))
        assertEquals("tok-a", sessoes.tokenParaUso(Servico.CHATGPT))
    }

    @Test
    fun retornoAtrasadoOuCanceladoEhIgnorado() {
        val velha = sessoes.iniciar(Servico.CHATGPT)
        val nova = sessoes.iniciar(Servico.CHATGPT)
        assertFalse(sessoes.concluir(Servico.CHATGPT, velha, "tok-velho", validade))
        assertFalse(sessoes.cancelar(Servico.CHATGPT, velha))
        assertFalse(sessoes.recusar(Servico.CHATGPT, velha))
        assertNull(armazenamento.ler("ChatGPT"))
        assertEquals(Estado.Entrando(nova), sessoes.estado(Servico.CHATGPT))

        assertTrue(sessoes.cancelar(Servico.CHATGPT, nova))
        assertFalse(sessoes.concluir(Servico.CHATGPT, nova, "tok-depois-de-cancelar", validade))
        assertNull(armazenamento.ler("ChatGPT"))
    }

    @Test
    fun tentativaDeUmProvedorNaoConcluiOutro() {
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertFalse(sessoes.concluir(Servico.GEMINI, t, "tok-x", validade))
        assertTrue(armazenamento.valores.isEmpty())
    }

    @Test
    fun trocaDeContaSoValeAposConcluir() {
        entrar(Servico.CHATGPT, "tok-a")
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertEquals("tok-a", sessoes.tokenParaUso(Servico.CHATGPT))
        assertTrue(sessoes.concluir(Servico.CHATGPT, t, "tok-b", validade + 10))
        assertEquals("tok-b", sessoes.tokenParaUso(Servico.CHATGPT))
        assertEquals(Estado.Ativa(validade + 10), sessoes.estado(Servico.CHATGPT))
        assertEquals("tok-b", armazenamento.ler("ChatGPT"))
    }

    @Test
    fun trocaDeContaNaoMexeNoOutroProvedor() {
        entrar(Servico.GEMINI, "tok-gem-ficticio")
        entrar(Servico.CHATGPT, "tok-a")
        entrar(Servico.CHATGPT, "tok-b")
        assertEquals("tok-gem-ficticio", sessoes.tokenParaUso(Servico.GEMINI))
    }

    @Test
    fun recusaNoLoginEncerraSessaoDoProvedor() {
        entrar(Servico.CHATGPT, "tok-a")
        val t = sessoes.iniciar(Servico.CHATGPT)
        assertTrue(sessoes.recusar(Servico.CHATGPT, t))
        assertEquals(Estado.Recusada, sessoes.estado(Servico.CHATGPT))
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
        assertTrue(armazenamento.valores.isEmpty())
        assertEquals(Estado.Entrando(sessoes.iniciar(Servico.CHATGPT)), sessoes.estado(Servico.CHATGPT))
    }

    @Test
    fun revogacaoDuranteOUsoRemoveSessaoAteNovoLogin() {
        entrar(Servico.CHATGPT, "tok-a")
        sessoes.revogar(Servico.CHATGPT)
        assertEquals(Estado.Recusada, sessoes.estado(Servico.CHATGPT))
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
        assertNull(armazenamento.ler("ChatGPT"))
        sessoes.desconectar(Servico.CHATGPT)
        assertEquals(Estado.Ausente, sessoes.estado(Servico.CHATGPT))
    }

    @Test
    fun desconexaoCancelaLoginEmAndamento() {
        entrar(Servico.CHATGPT, "tok-a")
        val t = sessoes.iniciar(Servico.CHATGPT)
        sessoes.desconectar(Servico.CHATGPT)
        assertEquals(Estado.Ausente, sessoes.estado(Servico.CHATGPT))
        assertFalse(sessoes.concluir(Servico.CHATGPT, t, "tok-tardio", validade))
        assertTrue(armazenamento.valores.isEmpty())
    }

    @Test
    fun estadosEErrosNaoExpoemToken() {
        val segredo = "tok-segredo-ficticio-123"
        entrar(Servico.CHATGPT, segredo)
        val textos = mutableListOf<String>()
        textos += sessoes.estado(Servico.CHATGPT).toString()
        textos += Estado.Entrando(sessoes.iniciar(Servico.CHATGPT)).toString()
        textos += Estado.Expirada.toString() + Estado.Recusada + Estado.Ausente
        textos += falhou { sessoes.concluir(Servico.CHATGPT, 999, segredo, validade) }.toString()
        val t = sessoes.iniciar(Servico.GEMINI)
        textos += falhou { sessoes.concluir(Servico.GEMINI, t, segredo, relogio) }?.message.orEmpty()
        textos.forEach { assertFalse(it, it.contains(segredo)) }
    }
}
