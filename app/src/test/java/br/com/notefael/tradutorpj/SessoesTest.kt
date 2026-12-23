package br.com.notefael.tradutorpj

import android.app.Application
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Tokens e hora fictícios; renovação usa transporte simulado e Cofre com chave AES descartável. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SessoesTest {
    private class ArmazenamentoFalso : ArmazenamentoSessao {
        val valores = HashMap<String, String>()
        override fun guardar(nome: String, token: String) {
            valores[nome] = token
        }
        override fun ler(nome: String): String? = valores[nome]
        override fun sair(nome: String) {
            valores.remove(nome)
        }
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

    @Test
    fun refreshTokenDisponivelMesmoComSessaoExpirada() {
        entrarComRefresh(Servico.CHATGPT, "tok-expirado", "refresh-ficticio")
        relogio = validade
        assertEquals(Estado.Expirada, sessoes.estado(Servico.CHATGPT))
        assertEquals("refresh-ficticio", sessoes.refreshTokenParaUso(Servico.CHATGPT))
    }

    @Test
    fun trocaDeContaSemRefreshRemoveRefreshAnterior() {
        entrarComRefresh(Servico.CHATGPT, "tok-a", "refresh-a")
        entrar(Servico.CHATGPT, "tok-b")
        assertNull(sessoes.refreshTokenParaUso(Servico.CHATGPT))
        assertNull(armazenamento.ler("ChatGPT.renova"))
    }

    @Test
    fun aplicarRenovacaoRotacionaOuPreservaRefreshToken() {
        entrarComRefresh(Servico.CHATGPT, "tok-a", "refresh-a")
        assertTrue(sessoes.aplicarRenovacao(Servico.CHATGPT, "tok-b", validade + 100, "refresh-b"))
        assertEquals("tok-b", sessoes.tokenParaUso(Servico.CHATGPT))
        assertEquals("refresh-b", sessoes.refreshTokenParaUso(Servico.CHATGPT))
        assertTrue(sessoes.aplicarRenovacao(Servico.CHATGPT, "tok-c", validade + 200))
        assertEquals("refresh-b", sessoes.refreshTokenParaUso(Servico.CHATGPT))
    }

    @Test
    fun desconectarRevogarERecusarLimpamRefreshToken() {
        entrarComRefresh(Servico.CHATGPT, "tok-a", "refresh-a")
        sessoes.desconectar(Servico.CHATGPT)
        assertNull(armazenamento.ler("ChatGPT.renova"))

        entrarComRefresh(Servico.CHATGPT, "tok-b", "refresh-b")
        sessoes.revogar(Servico.CHATGPT)
        assertNull(armazenamento.ler("ChatGPT.renova"))

        entrarComRefresh(Servico.CHATGPT, "tok-c", "refresh-c")
        val tentativa = sessoes.iniciar(Servico.CHATGPT)
        assertTrue(sessoes.recusar(Servico.CHATGPT, tentativa))
        assertNull(armazenamento.ler("ChatGPT.renova"))
    }

    @Test
    fun renovarCodexCodificaRefreshEPreservaRotacaoAusente() {
        var urlRecebida = ""
        var corpoRecebido = ""
        val credencial = renovarCodex("refresh + / ficticio", 500L) { url, corpo ->
            urlRecebida = url
            corpoRecebido = corpo
            """{"access_token":"access-novo","expires_in":60}"""
        }
        assertEquals("https://auth.openai.com/oauth/token", urlRecebida)
        assertTrue(corpoRecebido.startsWith("grant_type=refresh_token&client_id=app_EMoamEEZ73f0CkXaXp7hrann&"))
        assertTrue(corpoRecebido.contains("refresh_token=${java.net.URLEncoder.encode("refresh + / ficticio", "UTF-8")}"))
        assertEquals("access-novo", credencial.token)
        assertEquals(60_500L, credencial.validade)
        assertEquals("refresh + / ficticio", credencial.refreshToken)
    }

    @Test
    fun obterOuRenovarTokenAtualizaSessaoExpirada() {
        val cofre = cofreDeTeste()
        val futuro = System.currentTimeMillis() + 60_000
        cofre.guardar("ChatGPT", "access-expirado")
        cofre.guardar("ChatGPT.expira", "1")
        cofre.guardar("ChatGPT.renova", "refresh-ficticio")
        var usado = ""
        val token = obterOuRenovarToken(GPT, cofre) { refresh ->
            usado = refresh
            Credencial("access-renovado", futuro, "refresh-rotacionado")
        }
        assertEquals("refresh-ficticio", usado)
        assertEquals("access-renovado", token)
        assertEquals("refresh-rotacionado", cofre.ler("ChatGPT.renova"))
    }

    @Test
    fun falhaDeRefresh400RevogaSessao() {
        val cofre = cofreDeTeste()
        cofre.guardar("ChatGPT", "access-expirado")
        cofre.guardar("ChatGPT.expira", "1")
        cofre.guardar("ChatGPT.renova", "refresh-recusado")
        val erro = falhou { obterOuRenovarToken(GPT, cofre) { throw Falha(400) } }
        assertTrue(erro is Falha)
        assertEquals(401, (erro as Falha).codigo)
        assertEquals(Estado.Recusada, cofre.sessoes.estado(Servico.CHATGPT))
        assertNull(cofre.ler("ChatGPT.renova"))
    }

    @Test
    fun revisorDoCofreRenovaTokenExpiradoAntesDeChamarIa() {
        val cofre = cofreDeTeste()
        val futuro = System.currentTimeMillis() + 60_000
        cofre.guardar("ChatGPT", "access-expirado")
        cofre.guardar("ChatGPT.expira", "1")
        cofre.guardar("ChatGPT.renova", "refresh-revisor")
        var tokenUsado = ""
        val revisor = revisorDoCofre(
            cofre = cofre,
            renovar = { refresh ->
                assertEquals("refresh-revisor", refresh)
                Credencial("access-revisor-novo", futuro, "refresh-revisor-2")
            },
            chamarIa = { _, _, token ->
                tokenUsado = token
                """{"resumo":"Conferido.","posicao":"MANTEM","achados":[]}"""
            }
        )
        val resposta = revisor.revisar(GPT, "cópia mínima")
        assertEquals("access-revisor-novo", tokenUsado)
        assertEquals("Conferido.", resposta.resumo)
        assertEquals("refresh-revisor-2", cofre.ler("ChatGPT.renova"))
    }

    @Test
    fun revisorDoCofreRevogaSessaoQuandoRefreshFalhaCom401() {
        val cofre = cofreDeTeste()
        cofre.guardar("ChatGPT", "access-expirado")
        cofre.guardar("ChatGPT.expira", "1")
        cofre.guardar("ChatGPT.renova", "refresh-revogado")
        val revisor = revisorDoCofre(
            cofre = cofre,
            renovar = { throw Falha(401) },
            chamarIa = { _, _, _ -> error("Não deveria chamar IA") }
        )
        val erro = falhou { revisor.revisar(GPT, "cópia mínima") }
        assertTrue(erro is Falha)
        assertEquals(401, (erro as Falha).codigo)
        assertEquals(Estado.Recusada, cofre.sessoes.estado(Servico.CHATGPT))
    }

    private fun entrarComRefresh(servico: Servico, token: String, refresh: String) {
        val tentativa = sessoes.iniciar(servico)
        assertTrue(sessoes.concluir(servico, tentativa, token, validade, refresh))
    }

    private fun cofreDeTeste(): Cofre {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("sessao", 0).edit().clear().commit()
        val chave = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        return Cofre(ctx, { chave }, {})
    }
}
