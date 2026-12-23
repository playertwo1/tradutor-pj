package br.com.notefael.tradutorpj

import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M03.1 e M03.4 · Transporte de teste com contador para consultas, geração, auditoria,
 * repetição, troca de provedor, caso principal (R$ 200 mil / 120 meses) e falhas.
 * Dados 100% fictícios, sem rede e sem login real (R7).
 */
class TransporteTest {
    private val respostaConsorcio200k =
        """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Consórcio fictício","risco":"Contemplação incerta","fonte":"BCB SGS 432","formula":"valor*(1+taxa+reserva)/prazo","calculo":"200000*(1+0.16+0.02)/120","resultado":1966.67}"""

    private val respostaDivergente =
        """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Divergente","risco":"Teste","fonte":"Teste","formula":"v/n","calculo":"errado","resultado":1999.00}"""

    private val hoje = LocalDate.of(2026, 12, 14)

    @Test
    fun consultaSgsEPesquisaPublicaContamChamadasSemVazarIdentidade() {
        val urlsSgs = mutableListOf<String>()
        val cliente = ClienteSgs(
            TransporteSgs { url ->
                urlsSgs += url
                """[{"data":"14/12/2026","valor":"10.50"}]"""
            },
            hoje = { hoje }
        )

        val textoIndices = indicesOficiais("Consórcio", "Cliente Padaria Aurora Fictícia", cliente)
        assertEquals(1, urlsSgs.size)
        assertTrue(urlsSgs.single().contains("bcdata.sgs.226"))
        assertFalse(urlsSgs.single().contains("Aurora"))
        assertTrue(textoIndices.contains("10.50"))

        val consultasPublicas = mutableListOf<String>()
        val extracao = extrairQuestoes(
            "Para a Padaria Aurora Fictícia, qual foi a Selic entre 2022 e 2024? Só fontes oficiais.",
            hoje
        ) as Extracao.Questoes
        val resultados = pesquisar(extracao) { consulta ->
            consultasPublicas += consulta
            listOf(
                AchadoBruto(
                    "Série 432",
                    "https://api.bcb.gov.br/dados/serie/bcdata.sgs.432/dados",
                    cobertura = Intervalo(LocalDate.of(2022, 1, 1), LocalDate.of(2024, 12, 31))
                )
            )
        }
        assertEquals(1, consultasPublicas.size)
        assertFalse(consultasPublicas.single().contains("Aurora"))
        assertEquals(1, resultados.single().incluidas.size)
    }

    @Test
    fun casoPrincipal200MilEm120MesesPassaComContagemExata() {
        var chamadasSgs = 0
        var chamadasIa = 0
        val cliente = ClienteSgs(
            TransporteSgs {
                chamadasSgs++
                """[{"data":"14/12/2026","valor":"10.50"}]"""
            },
            hoje = { hoje }
        )
        val ia = Ia { texto, token ->
            chamadasIa++
            assertEquals("token-ficticio", token)
            assertTrue(texto.contains("R$ 200 mil em 120 meses"))
            assertTrue(texto.contains("10.50"))
            respostaConsorcio200k
        }

        val pedido = "Consórcio R$ 200 mil em 120 meses, administração 16%, reserva 2%, lance 20%"
        val saida = JSONObject(
            solicitar(pedido, "Consórcio", "token-ficticio", ia) {
                indicesOficiais("Consórcio", pedido, cliente)
            }
        )

        assertEquals(1, chamadasSgs)
        assertEquals(1, chamadasIa)
        assertEquals(1966.67, saida.getDouble("resultado"), 0.005)
        assertEquals(1966.67, resultadoEsperado("Consórcio", 200000.0, 120, 16.0, 2.0)!!, 0.005)
        assertTrue(saida.getString("indices").contains("10.50"))
    }

    @Test
    fun auditoriaContaZeroAntesDaAutorizacaoEUmaChamadaAposAutorizar() {
        val chamadasRevisor = AtomicInteger(0)
        val revisor = Revisor { provedor, copia ->
            chamadasRevisor.incrementAndGet()
            assertEquals(GEM, provedor)
            assertFalse(copia.contains("Padaria Aurora"))
            RespostaRevisor("Fórmula e resultado conferem.", emptyList(), Posicao.MANTEM)
        }

        val revisao = Revisao(
            id = "rev-1",
            atendimentoId = "atend-1",
            numero = 1,
            origemId = null,
            conteudo = Conteudo(
                texto = "Explicação para Padaria Aurora",
                premissas = listOf("Administração 16% e reserva 2%"),
                valores = mapOf("valor" to 200000.0, "prazo" to 120.0, "resultado" to 1966.67),
                cenarios = emptyList()
            )
        )

        val proposta = proporRevisao(revisao, GPT, listOf("valor*(1+taxa+reserva)/prazo"), listOf("BCB SGS 432"))
        assertEquals(0, chamadasRevisor.get())

        val autorizacao = proposta.autorizar()
        val desfecho = pedirParecer(autorizacao, revisor)
        assertTrue(desfecho is DesfechoRevisao.Recebido)
        assertEquals(1, chamadasRevisor.get())

        assertThrows(IllegalStateException::class.java) { pedirParecer(autorizacao, revisor) }
        assertEquals(1, chamadasRevisor.get())
    }

    @Test
    fun repeticaoPorReparoAutomaticoEByNovaTentativaContamChamadasCorretamente() {
        var chamadasIndices = 0
        var chamadasIa = 0
        var reparoNotificado: Desfecho.AguardandoRevisao? = null

        val iaComReparo = Ia { _, _ ->
            chamadasIa++
            if (chamadasIa == 1) respostaDivergente else respostaConsorcio200k
        }
        val opcoes = Opcoes(aoCorrigir = { reparoNotificado = it })

        val pedido = "Consórcio R$ 200 mil em 120 meses, administração 16%, reserva 2%"
        val saida = JSONObject(
            solicitar(pedido, "Consórcio", "token-ficticio", iaComReparo, opcoes) {
                chamadasIndices++
                "BCB SGS 432"
            }
        )

        assertEquals(1, chamadasIndices)
        assertEquals(2, chamadasIa)
        assertEquals(1, reparoNotificado?.tentativas)
        assertEquals(1966.67, saida.getDouble("resultado"), 0.005)

        // Nova tentativa explícita (ajuste ou repetição do pedido) aciona consulta e IA novamente.
        solicitar("Ajuste: linguagem mais simples\n$pedido", "Consórcio", "token-ficticio", iaComReparo) {
            chamadasIndices++
            "BCB SGS 432"
        }
        assertEquals(2, chamadasIndices)
        assertEquals(3, chamadasIa)
    }

    @Test
    fun trocaDeProvedorReaproveitaPedidoEContaCadaProvedorSeparadamente() {
        var chamadasGpt = 0
        var chamadasGem = 0
        val enviados = mutableListOf<Pair<String, String>>()

        val chatFalso = Ia { texto, _ ->
            chamadasGpt++
            enviados += GPT to texto
            throw Falha(429, "Cota esgotada")
        }
        val geminiFalso = Ia { texto, _ ->
            chamadasGem++
            enviados += GEM to texto
            respostaConsorcio200k
        }

        val pedido = "Consórcio R$ 200 mil em 120 meses, administração 16%, reserva 2%, lance 20%"
        val erro = assertThrows(Falha::class.java) {
            solicitar(pedido, "Consórcio", "token-gpt", chatFalso) { "BCB SGS 432" }
        }
        assertEquals(429, erro.codigo)
        assertEquals(1, chamadasGpt)
        assertEquals(0, chamadasGem)

        val saida = JSONObject(
            solicitar(pedido, "Consórcio", "token-gem", geminiFalso) { "BCB SGS 432" }
        )
        assertEquals(1, chamadasGpt)
        assertEquals(1, chamadasGem)
        assertEquals(1966.67, saida.getDouble("resultado"), 0.005)
        assertTrue(enviados[0].second.contains(pedido))
        assertTrue(enviados[1].second.contains(pedido))
        assertEquals(GEM, provedorRevisor(GPT))
        assertEquals(GPT, provedorRevisor(GEM))
    }

    @Test
    fun falhasPrevistasEmIndiceGeracaoPesquisaERevisaoNaoInventamDados() {
        // 1. Falha de índice em solicitar aborta antes de chamar Ia.
        var chamadasIa = 0
        assertThrows(IOException::class.java) {
            solicitar(
                "Consórcio R$ 200 mil",
                "Consórcio",
                "token",
                Ia { _, _ ->
                    chamadasIa++
                    respostaConsorcio200k
                }
            ) { throw IOException("Sem rede") }
        }
        assertEquals(0, chamadasIa)

        // 2. Falha em ClienteSgs via indicesOficiais vira aviso sem número inventado.
        var chamadasSgs = 0
        val clienteFalho = ClienteSgs(
            TransporteSgs {
                chamadasSgs++
                throw IOException("Timeout")
            }
        )
        val aviso = indicesOficiais("Consórcio", "R$ 200 mil", clienteFalho)
        assertEquals(1, chamadasSgs)
        assertTrue(aviso.contains("indisponível"))

        // 3. Reparo esgotado bloqueia rascunho após 1 inicial + 2 reparos = 3 chamadas.
        var chamadasBloqueio = 0
        val iaSempreDivergente = Ia { _, _ ->
            chamadasBloqueio++
            respostaDivergente
        }
        assertThrows(RascunhoBloqueado::class.java) {
            solicitar("Consórcio R$ 200 mil", "Consórcio", "token", iaSempreDivergente) { "BCB SGS 432" }
        }
        assertEquals(3, chamadasBloqueio)

        // 4. Busca pública indisponível registra aviso sem lançar exceção.
        var chamadasBusca = 0
        val extracao = extrairQuestoes("Qual a Selic histórica?", hoje) as Extracao.Questoes
        val pesquisa = pesquisar(extracao) {
            chamadasBusca++
            throw RuntimeException("Offline")
        }
        assertEquals(1, chamadasBusca)
        assertTrue(pesquisa.single().avisos.any { it.contains("Busca indisponível") })

        // 5. Revisor sem sessão retorna SEM_SESSAO após 1 chamada.
        var chamadasRevisor = 0
        val revisao = Revisao("r1", "a1", 1, null, Conteudo("Resumo", emptyList(), mapOf("valor" to 200000.0), emptyList()))
        val autorizacao = proporRevisao(revisao, GPT, listOf("v/n"), listOf("BCB")).autorizar()
        val falhaRevisao = pedirParecer(
            autorizacao,
            Revisor { _, _ ->
                chamadasRevisor++
                throw Falha(401)
            }
        )
        assertEquals(1, chamadasRevisor)
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.SEM_SESSAO), falhaRevisao)
    }
}
