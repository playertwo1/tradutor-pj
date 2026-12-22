package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

/** Testes dedicados aos prompts de geração de cenários, conversa/ajuste com clientes e explicação didática financeira. */
class PromptsTest {
    private val exemploConsorcio =
        """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"BCB","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""

    private val exemploCenarios =
        """{"valor":150000,"prazo":36,"taxa":1.5,"reserva":0,"lance":0,"explicacao":"Exemplo","risco":"Risco","fonte":"BCB","formula":"pmt","calculo":"passo a passo","cenarios":[{"nome":"Base","valor":150000,"prazo":36,"taxa":1.5,"formula":"pmt","calculo":"c1"},{"nome":"Prazo maior","valor":150000,"prazo":48,"taxa":1.5,"formula":"pmt","calculo":"c2"},{"nome":"Conservador","valor":150000,"prazo":36,"taxa":1.9,"formula":"pmt","calculo":"c3"}]}"""

    @Test fun versoesDePromptForamAtualizadasEEnviadas() {
        assertEquals(7, promptVersao)
        assertEquals(4, VERSAO_PROMPT_INEDITO)
        var enviado = ""
        solicitar(
            "Explique consórcio de R$ 200 mil",
            "Consórcio",
            "token",
            Ia { texto, _ ->
                enviado = texto
                exemploConsorcio
            }
        ) { "BCB SGS 432" }
        assertTrue(enviado.contains("Modelo $modeloVersao, pedido $promptVersao"))
        assertTrue(enviado.contains("Prompt inédito v$VERSAO_PROMPT_INEDITO, modelo v$VERSAO_MODELO_INEDITO."))
    }

    @Test fun promptDeProdutoIneditoOrientaCriacaoDeCenariosRealistasEDeterministicos() {
        var enviado = ""
        solicitar(
            "Avaliar compra de forno industrial",
            "Forno industrial",
            "token",
            Ia { texto, _ ->
                enviado = texto
                exemploCenarios
            }
        ) { "BCB SGS 432" }
        assertTrue(enviado.contains("Criação de cenários PJ"))
        assertTrue(enviado.contains("exatamente 3 objetos comparáveis e realistas"))
        assertTrue(enviado.contains("cenário solicitado/base"))
        assertTrue(enviado.contains("premissas adotadas"))
        assertTrue(enviado.contains("formula explícita e calculo passo a passo"))
        assertTrue(enviado.contains(PacoteHibrido.VERSAO))
    }

    @Test fun promptOrientaExplicacaoDidaticaETomComGuardrailsParaCliente() {
        var enviado = ""
        solicitar(
            "Explique consórcio de R$ 200 mil",
            "Consórcio",
            "token",
            Ia { texto, _ ->
                enviado = texto
                exemploConsorcio
            }
        ) { "BCB SGS 432" }
        assertTrue(enviado.contains("Didática da explicação financeira"))
        assertTrue(enviado.contains("traduzindo jargões financeiros e PJ"))
        assertTrue(enviado.contains("(1) o que é a atividade ou operação financeira"))
        assertTrue(enviado.contains("(2) como ela funciona na prática"))
        assertTrue(enviado.contains("(3) qual é o impacto financeiro e operacional"))
        assertTrue(enviado.contains("Tom para conversa com cliente e guardrails"))
        assertTrue(enviado.contains("Nunca invente fatos, números, taxas, alíquotas tributárias, regras fiscais, políticas ou marcas de banco"))
        assertTrue(enviado.contains("sugira perguntas objetivas"))
        assertTrue(enviado.contains("próximos passos práticos"))
    }

    @Test fun composicaoIneditaReforcaDidaticaCenariosEGuardrails() {
        val texto = ComposicaoPedido.compor(
            "Comparar locação e compra de empilhadeira fictícia",
            listOf(FonteDado("BCB", "SGS 432", "2026-12-12"))
        )
        assertTrue(texto.contains("Prompt inédito v$VERSAO_PROMPT_INEDITO"))
        assertTrue(texto.contains("faixas realistas para o contexto PJ"))
        assertTrue(texto.contains("evitando divisões por zero"))
        assertTrue(texto.contains("Didática e conversa com o cliente"))
        assertTrue(texto.contains("Guardrails: não invente dados, taxas, alíquotas tributárias, regras fiscais ou políticas"))
        assertTrue(texto.contains("Pedido: Comparar locação e compra de empilhadeira fictícia"))
    }

    @Test fun contextoDoAjusteOrientaLinguagemENovoCenarioSemVazarId() {
        val repo = RepositorioMemoria()
        val historico = Historico(repo, "at-1") { "rev-secreta-1" }
        val r1 = historico.iniciar(
            Conteudo(
                texto = "Parcela estimada em R$ 1.966,67.",
                premissas = listOf("Taxa 16%", "Prazo 120 meses"),
                valores = mapOf("valor" to 200000.0, "prazo" to 120.0, "taxa" to 16.0),
                cenarios = listOf(Cenario("Base", mapOf("valor" to 200000.0, "prazo" to 120.0, "taxa" to 16.0)))
            )
        )

        val ajusteLinguagem = historico.contextoDoAjuste(r1, Ajuste.SoLinguagem("Deixe mais simples para o cliente"))
        assertTrue(ajusteLinguagem.contains("melhore apenas a clareza, a empatia e a didática"))
        assertTrue(ajusteLinguagem.contains("sem inventar dados, tributos ou regras"))
        assertTrue(ajusteLinguagem.contains("Não altere:"))
        assertFalse(ajusteLinguagem.contains("rev-secreta-1"))

        val novoCenario = Cenario("Prazo maior", mapOf("prazo" to 180.0, "taxa" to 16.0))
        val ajusteCenario = historico.contextoDoAjuste(r1, Ajuste.NovoCenario("Adicione prazo maior", novoCenario))
        assertTrue(ajusteCenario.contains("acrescente somente o novo cenário solicitado"))
        assertTrue(ajusteCenario.contains("Cenário a acrescentar: Prazo maior (prazo = 180.0, taxa = 16.0)"))
        assertFalse(ajusteCenario.contains("rev-secreta-1"))
    }

    @Test fun textoEnviadoDosModosIncluiOrientacaoSemEstourarLimite() {
        val pedido = "Explique consórcio de R$ 200 mil em 120 meses para a Padaria Norte"
        val base = ouvir(abrirConversa(SELECAO_AUTOMATICA), pedido)

        val rapido = textoEnviado(pedido, efeito(confirmarTroca(proporTroca(base, "Rápido"))).plano)
        val conversacional = textoEnviado(pedido, efeito(base).plano)
        val detalhado = textoEnviado(pedido, efeito(confirmarTroca(proporTroca(base, "Detalhado"))).plano)

        assertTrue(rapido.contains("Orientação do modo: resposta concisa e direta"))
        assertTrue(conversacional.contains("Orientação do modo: tom empático e claro"))
        assertTrue(detalhado.contains("Orientação do modo: análise estruturada comparando cenários"))
        assertTrue(detalhado.length < ComposicaoPedido.MAXIMO_PEDIDO)
    }

    @Test fun pedidoDeReparoEInstrucaoRevisorPreservamContratosEGuardrails() {
        val reparo = Correcao.pedidoDeReparo(Diagnostico(Categoria.CALCULO, "resultado", "Valor que confere com a fórmula"))
        assertTrue(reparo.contains("Diagnóstico: CALCULO em resultado: Valor que confere com a fórmula"))
        assertTrue(reparo.contains("sem inventar dados ou regras"))
        assertTrue(reparo.contains("JSON completo e válido"))

        val revisao = instrucaoRevisor("Fórmula: v*(1+i)/n\nNúmero valor: 100000")
        assertTrue(revisao.contains("consistência matemática"))
        assertTrue(revisao.contains("premissas dos cenários"))
        assertTrue(revisao.contains("sem inventar fontes, alíquotas nem valores"))
        assertTrue(revisao.contains("""posicao ("MANTEM", "RETIRA" ou "INCONCLUSIVO")"""))
    }
}
