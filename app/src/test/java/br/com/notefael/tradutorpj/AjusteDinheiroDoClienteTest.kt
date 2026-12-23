package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dinheiro citado sobre o cliente não é pedido de mudança. Dados fictícios. */
class AjusteDinheiroDoClienteTest {
    private val atuais = mapOf("valor" to 80000.0, "prazo" to 18.0, "taxa" to 2.1, "reserva" to 0.0, "lance" to 0.0)

    private fun ler(t: String) = numerosDoAjuste(t, "Capital de giro", atuais)

    @Test fun dinheiroDoClienteNaoMudaOValor() {
        for (t in listOf(
            "Considere que o cliente tem R$ 20 mil em caixa.",
            "Considere que o cliente possui R$ 20 mil",
            "considere que a empresa dispõe de 20 mil",
            "Considere que o cliente tem hoje uns R$ 20.000 guardados",
            "considere R$ 20 mil em caixa",
            "use como contexto: R$ 20 mil de saldo",
            "considere os R$ 20 mil que estão na conta",
            "Considere o saldo de R$ 20 mil",
            "considere R$ 20 mil disponíveis",
            "o cliente conta com R$ 20 mil, considere isso",
            "Considere que o cliente tem R$ 20 mil."
        )) {
            assertEquals(t, LeituraDoAjuste.SoTexto, ler(t))
        }
    }

    @Test fun pedidoExplicitoContinuaValendo() {
        for (t in listOf(
            "considere o valor de R$ 20 mil",
            "mude o valor para 20 mil",
            "mude o valor para R$ 20 mil porque o cliente tem R$ 5 mil em caixa",
            "o cliente tem R$ 5 mil na conta, mude o valor para 20 mil",
            "faça a conta com R$ 20 mil"
        )) {
            assertEquals(t, LeituraDoAjuste.Numeros(mapOf("valor" to 20000.0)), ler(t))
        }
    }

    @Test fun naDuvidaPergunta() {
        val l = ler("mude o valor para o que o cliente tem: R$ 20 mil")
        assertTrue("$l", l is LeituraDoAjuste.Falta)
    }
}
