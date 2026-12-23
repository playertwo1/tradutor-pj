package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GeracaoTest {
    private val exemplo = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"Teste","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""

    @Test fun consorcioEPrice() {
        assertEquals(1966.67, resultadoEsperado("Consórcio", 200000.0, 120, 16.0, 2.0)!!, 0.005)
        assertEquals(5013.63, resultadoEsperado("SAC × Price", 200000.0, 60, 1.45, 0.0)!!, 0.005)
        assertEquals(1000.0, resultadoEsperado("Capital de giro", 12000.0, 12, 0.0, 0.0)!!, 0.005)
        assertEquals(980.0, resultadoEsperado("Antecipação", 1000.0, 2, 1.0, 0.0)!!, 0.005)
    }

    @Test fun rejeitaContaDivergente() {
        assertThrows(IllegalArgumentException::class.java) {
            solicitar("Simulação", "Consórcio", "teste", Ia { _, _ -> exemplo.replace("1966.67", "1999.00") }) { "BCB" }
        }
    }

    @Test fun falhaDeIndiceInterrompeGeracao() {
        assertThrows(java.io.IOException::class.java) {
            solicitar("Exemplo", "Consórcio", "teste", Ia { _, _ -> error("IA não deveria executar") }) { throw java.io.IOException() }
        }
    }

    @Test fun cotaEAjusteComSegundoProvedor() {
        val pedido = "Ajuste: linguagem simples"
        val erro = assertThrows(Falha::class.java) {
            solicitar(pedido, "Consórcio", "teste", Ia { _, _ -> throw Falha(429) }) { "BCB" }
        }
        assertEquals(429, erro.codigo)
        val dados = solicitar(
            pedido,
            "Consórcio",
            "teste",
            Ia { texto, _ ->
                assertTrue(texto.contains(pedido))
                assertTrue(texto.contains("SGS 432"))
                exemplo
            }
        ) { "BCB SGS 432" }
        assertEquals("BCB SGS 432", JSONObject(dados).getString("indices"))
        val f = Ficha(grupo = "teste", produto = "Consórcio", cliente = "</script><script>alert(1)</script>", versao = 2, dados = dados)
        assertFalse(html(f).contains("<script>alert"))
        assertTrue(html(f).contains(aviso))
        assertTrue(html(f, true).contains("@media all"))
    }
}
