package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

class RespostasTest {
    private val parcial = """data: {"type":"response.output_text.delta","delta":"{}"}"""
    private val fim = """data: {"type":"response.completed","response":{"status":"completed"}}"""
    private val gemini = """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"thought":true,"text":"ignorar"},{"text":"{"},{"text":"}"}]}}]}"""

    @Test fun chatExigeEncerramentoMesmoComJsonValido() {
        assertEquals("{}", lerChat(parcial + "\n" + fim + "\ndata: [DONE]"))
        for (fimInvalido in listOf("", "data: [DONE]", """data: {"type":"response.failed"}""", fim + "\n" + parcial)) {
            assertThrows(IllegalArgumentException::class.java) { lerChat(parcial + "\n" + fimInvalido) }
        }
    }

    @Test fun geminiJuntaPartesVisiveisERecusaInterrupcao() {
        assertEquals("{}", lerGemini(gemini))
        for (motivo in listOf("MAX_TOKENS", "SAFETY", "OTHER")) {
            assertThrows(IllegalArgumentException::class.java) { lerGemini(gemini.replace("STOP", motivo)) }
        }
    }

    // M06.2/M06.3: resposta parcial, recusada ou terminada sem sucesso nunca vira texto liberado.
    @Test fun chatParcialOuInterrompidoViraRespostaIncompleta() {
        val semFim = parcial
        val doneAntesDoFim = parcial + "\ndata: [DONE]"
        val incompleto = parcial + "\n" + """data: {"type":"response.completed","response":{"status":"incomplete"}}"""
        val recusa = parcial + "\n" + """data: {"type":"response.refusal.delta","delta":"nao"}"""
        val erro = parcial + "\n" + """data: {"type":"error"}"""
        for (caso in listOf(semFim, doneAntesDoFim, incompleto, recusa, erro, "")) {
            assertThrows(RespostaIncompleta::class.java) { lerChat(caso) }
        }
    }

    @Test fun chatSemTextoNaoEhRespostaValida() {
        assertThrows(RespostaIncompleta::class.java) { lerChat(fim) }
    }

    @Test fun geminiInterrompidoViraRespostaIncompletaEBloqueioNao() {
        assertThrows(RespostaIncompleta::class.java) { lerGemini(gemini.replace("STOP", "MAX_TOKENS")) }
        val bloqueado = """{"promptFeedback":{"blockReason":"SAFETY"},"candidates":[]}"""
        val erro = assertThrows(IllegalArgumentException::class.java) { lerGemini(bloqueado) }
        assertFalse(erro is RespostaIncompleta)
    }

    // M07.2: 401, 403 de termos, 403 de configuração e 429 ficam distintos.
    @Test fun classificaFalhasDeAcessoPeloCodigoEPeloCorpo() {
        assertEquals(MotivoFalha.CREDENCIAL, classificarFalha(401))
        assertEquals(MotivoFalha.COTA, classificarFalha(429))
        assertEquals(MotivoFalha.OUTRO, classificarFalha(500))
        assertEquals(MotivoFalha.TERMOS, classificarFalha(403, """{"error":{"status":"PERMISSION_DENIED","message":"Your project has been denied access."}}"""))
        assertEquals(MotivoFalha.TERMOS, classificarFalha(403, "Account suspended: violation of Terms of Service"))
        assertEquals(MotivoFalha.CONFIGURACAO, classificarFalha(403, """{"error":{"message":"Billing issue: enable billing on this project"}}"""))
        assertEquals(MotivoFalha.CONFIGURACAO, classificarFalha(403, "FREE_TIER_VERIFICATION_REQUIRED"))
        assertEquals(MotivoFalha.CONFIGURACAO, classificarFalha(403, "Generative Language API has not been used in project 123 before"))
        assertEquals(MotivoFalha.RECUSADA, classificarFalha(403))
        assertEquals(MotivoFalha.RECUSADA, classificarFalha(403, "forbidden"))
    }

    @Test fun motivoVemDaExcecaoSemExporCorpo() {
        assertEquals(MotivoFalha.COTA, motivoDe(Falha(429)))
        assertEquals(MotivoFalha.TERMOS, motivoDe(Falha(403, "violation of Terms of Service")))
        assertEquals(MotivoFalha.INCOMPLETA, motivoDe(RespostaIncompleta("x")))
        assertEquals(MotivoFalha.CONEXAO, motivoDe(java.io.IOException("sem rede")))
        assertEquals(MotivoFalha.OUTRO, motivoDe(IllegalArgumentException("Resposta grande demais")))
        assertEquals("", Falha(401).corpo)
        assertEquals(401, Falha(401).codigo)
    }

    // M07.3: 429 só oferece a troca; recusa por termos desativa o provedor; credencial pede novo login.
    @Test fun acaoPorMotivoNuncaTrocaProvedorSozinha() {
        assertEquals(Acao.OFERECER_TROCA, acaoPara(MotivoFalha.COTA))
        assertEquals(Acao.DESATIVAR_PROVEDOR, acaoPara(MotivoFalha.TERMOS))
        assertEquals(Acao.DESATIVAR_PROVEDOR, acaoPara(MotivoFalha.RECUSADA))
        assertEquals(Acao.CONFIGURAR, acaoPara(MotivoFalha.CONFIGURACAO))
        assertEquals(Acao.LOGIN_NOVAMENTE, acaoPara(MotivoFalha.CREDENCIAL))
        for (m in listOf(MotivoFalha.CONEXAO, MotivoFalha.INCOMPLETA, MotivoFalha.OUTRO)) {
            assertEquals(Acao.MOSTRAR_ERRO, acaoPara(m))
        }
        // Toda ação é decidida pelo usuário: o enum não tem envio automático a outro provedor.
        assertFalse(Acao.entries.any { it.name.contains("ENVIAR") || it.name.contains("AUTO") })
    }

    // M06.3: repetição automática só antes de qualquer resposta, para não duplicar pedido já processado.
    @Test fun repeticaoAutomaticaSoSemRespostaRecebida() {
        assertTrue(podeRepetir(MotivoFalha.CONEXAO, recebeuResposta = false))
        assertFalse(podeRepetir(MotivoFalha.CONEXAO, recebeuResposta = true))
        for (m in MotivoFalha.entries.filter { it != MotivoFalha.CONEXAO }) {
            assertFalse("$m", podeRepetir(m, recebeuResposta = false))
        }
    }

    @Test fun retornoDoLoginDistingueRecusaDeFalta() {
        assertEquals("abc", codigoDoRetorno(null, "abc"))
        assertThrows(LoginRecusado::class.java) { codigoDoRetorno("access_denied", null) }
        assertThrows(IllegalArgumentException::class.java) { codigoDoRetorno("server_error", null) }
    }

    @Test fun telaDeErroSegueMotivoEAcao() {
        assertEquals(ErroGeracao.COTA, erroDeGeracao(Falha(429)))
        assertEquals(ErroGeracao.LOGIN, erroDeGeracao(Falha(401)))
        assertEquals(ErroGeracao.PROVEDOR_DESATIVADO, erroDeGeracao(Falha(403, "violation of Terms of Service")))
        assertEquals(ErroGeracao.PROVEDOR_DESATIVADO, erroDeGeracao(Falha(403)))
        assertEquals(ErroGeracao.CONFIGURACAO, erroDeGeracao(Falha(403, "SERVICE_DISABLED")))
        assertEquals(ErroGeracao.CONTA_EXCLUIDA, erroDeGeracao(ContaExcluida()))
        assertEquals(ErroGeracao.SEM_CONEXAO, erroDeGeracao(java.io.IOException()))
        assertEquals(ErroGeracao.MONTAGEM, erroDeGeracao(RespostaIncompleta("x")))
        assertEquals("ChatGPT indisponível", ErroGeracao.PROVEDOR_DESATIVADO.titulo(GPT))
    }

    @Test fun cotaERecusaNaoOferecemRepetir() {
        val semRepetir = ErroGeracao.entries.filterNot { it.tentarNovamente }
        assertEquals(listOf(ErroGeracao.COTA, ErroGeracao.PROVEDOR_DESATIVADO, ErroGeracao.CONTA_EXCLUIDA), semRepetir)
    }
}
