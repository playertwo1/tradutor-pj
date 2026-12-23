package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** M64 · Regras de escrita no pedido. Dados fictícios, sem rede. */
class EscritaTest {
    private val consorcio =
        """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"BCB","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""
    private val pedido = "Explique consórcio de R$ 200 mil em 120 meses para a Padaria Norte"

    /** A primeira resposta é inválida para o pedido sair também no reparo. */
    private fun envios(texto: String, produto: String = "Consórcio"): List<String> {
        val envios = mutableListOf<String>()
        val ia = Ia { t, _ ->
            envios += t
            "não é json"
        }
        assertThrows(RascunhoBloqueado::class.java) { solicitar(texto, produto, "token", ia) { "BCB SGS 432" } }
        return envios
    }

    private fun vezes(texto: String, trecho: String) = texto.split(trecho).size - 1

    @Test fun regrasEntramUmaVezNosTresModosENoReparo() {
        val base = ouvir(abrirConversa(SELECAO_AUTOMATICA), pedido)
        for (modo in MODOS_PEDIDO) {
            val plano = efeitoNaTela(modo, base.texto, "", "", "", "", "", "", "").plano
            assertEquals(modo, plano.modo)
            val corpo = textoEnviado(pedido, plano)
            assertTrue(modo, corpo.length <= ComposicaoPedido.MAXIMO_PEDIDO)
            val enviados = envios(corpo)
            assertEquals(modo, 3, enviados.size)
            enviados.forEach {
                assertEquals(modo, 1, vezes(it, REGRAS_DE_ESCRITA))
                assertFalse(modo, Regex("amig[aá]vel|emp[aá]tic|voz clara").containsMatchIn(it))
            }
        }
        assertEquals(1, vezes(envios("Avaliar compra de forno fictício", "Forno industrial").first(), REGRAS_DE_ESCRITA))
    }

    @Test fun regrasNaoTiramEspacoDoPedido() {
        assertTrue(REGRAS_DE_ESCRITA.length <= 900)
        val cheio = "x".repeat(ComposicaoPedido.MAXIMO_PEDIDO)
        assertTrue(envios(cheio).first().endsWith("Pedido: $cheio"))
        assertThrows(IllegalArgumentException::class.java) {
            solicitar(cheio + "x", "Consórcio", "token", Ia { _, _ -> consorcio }) { "BCB SGS 432" }
        }
    }

    @Test fun regrasProtegemOConteudo() {
        for (parte in listOf("números", "datas", "fontes", "comparações", "grau de incerteza", "riscos", "citações", "aviso do rodapé", "não acrescente fato")) {
            assertTrue(parte, REGRAS_DE_ESCRITA.contains(parte))
        }
    }
}
