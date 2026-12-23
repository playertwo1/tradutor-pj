package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** M27 · dados fictícios, revisor falso, sem rede. */
class SegundaOpiniaoTest {
    private val conteudo = Conteudo(
        "Explicação para Padaria Aurora Fictícia, pedido original do cliente",
        listOf("Aurora quer parcela fixa", "Sem lance"),
        mapOf("valor" to 100000.0, "prazo" to 60.0, "parcela" to 1966.6666666666667),
        listOf(Cenario("Plano da Aurora", mapOf("valor" to 80000.0)))
    )
    private val revisao = Revisao("r1", "a1", 1, null, conteudo)
    private val chamadas = AtomicInteger()
    private val revisor = Revisor { _, _ ->
        chamadas.incrementAndGet()
        RespostaRevisor("concordo")
    }

    private fun proposta(origem: String = GPT, r: Revisao = revisao) = proporRevisao(r, origem, listOf("(valor + taxas) ÷ prazo"), listOf("BCB SGS 432 em 01/12/2026"))

    @Test fun semAutorizacaoNaoHaChamadaEComAutorizacaoHaUmaEmCadaDirecao() {
        for ((origem, outro) in listOf(GPT to GEM, GEM to GPT)) {
            chamadas.set(0)
            val p = proposta(origem)
            assertEquals(outro, p.provedor)
            assertTrue(p.aviso.contains("cota"))
            assertEquals(0, chamadas.get())
            val enviados = mutableListOf<Pair<String, String>>()
            val a = p.autorizar()
            val d = pedirParecer(a, { provedor, texto ->
                enviados += provedor to texto
                revisor.revisar(provedor, texto)
            })
            assertEquals(1, chamadas.get())
            assertEquals(listOf(outro to p.dados), enviados)
            assertTrue((d as DesfechoRevisao.Recebido).parecer.valePara(revisao))
            assertThrows(IllegalStateException::class.java) { pedirParecer(a, revisor) }
            assertEquals(1, chamadas.get())
        }
    }

    @Test fun copiaLevaSoFormulasPremissasFontesENumeros() {
        val dados = proposta().dados
        for (parte in listOf("Fórmula: (valor + taxas) ÷ prazo", "Sem lance", "SGS 432", "Número valor: 100000", "1966.67", "Cenário 1:")) {
            assertTrue(parte, dados.contains(parte))
        }
        for (proibido in listOf("Padaria", "pedido original", "Plano")) assertFalse(proibido, dados.contains(proibido, true))
    }

    @Test fun falhasNaoProduzemParecerNemAlteramARevisao() {
        val antes = revisao.copy()
        fun motivo(r: Revisor, c: ControleRevisao = ControleRevisao(), ms: Long = 5000) = (pedirParecer(proposta().autorizar(), r, c, ms) as DesfechoRevisao.Falhou).motivo
        assertEquals(FalhaRevisao.SEM_SESSAO, motivo({ _, _ -> throw Falha(401) }))
        assertEquals(FalhaRevisao.INDISPONIVEL, motivo({ _, _ -> throw Falha(503) }))
        assertEquals(FalhaRevisao.INDISPONIVEL, motivo({ _, _ -> throw IOException() }))
        val trava = CountDownLatch(1)
        assertEquals(
            FalhaRevisao.DEMOROU,
            motivo({ _, _ ->
                trava.await()
                RespostaRevisor("tarde")
            }, ms = 50)
        )
        val controle = ControleRevisao()
        assertEquals(
            FalhaRevisao.CANCELADO,
            motivo({ _, _ ->
                controle.cancelar()
                RespostaRevisor("x")
            }, controle)
        )
        assertEquals(FalhaRevisao.CANCELADO, motivo(revisor, controle))
        assertEquals(0, chamadas.get())
        assertEquals(antes, revisao)
    }

    @Test fun parecerAtrasadoNaoValeParaRevisaoPosteriorEConcordanciaNaoMudaAConferencia() {
        fun laudo() = laudoDosNumeros("Consórcio", BigDecimal("100000"), 60, BigDecimal("18"), resultado = BigDecimal("1"))
        val antes = laudo().classificacao
        val parecer = (pedirParecer(proposta().autorizar(), revisor) as DesfechoRevisao.Recebido).parecer
        val posterior = revisao.copy(id = "r2", numero = 2, origemId = "r1")
        assertTrue(parecer.valePara(revisao))
        assertFalse(parecer.valePara(posterior))
        assertFalse(parecer.valePara(revisao.copy(atendimentoId = "a2")))
        assertThrows(IllegalArgumentException::class.java) { Auditoria(parecer, posterior, "Consórcio", "{}") }
        assertEquals(ClassificacaoConferencia.Inconsistencia, antes)
        assertEquals(antes, laudo().classificacao)
    }
}
