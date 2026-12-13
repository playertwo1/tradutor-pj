package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

/** Dados fictícios. Os contadores medem tentativas externas: Ia.gerar e a consulta de índices de solicitar. */
class PrivacidadeTest {
    private val resposta = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"Teste","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""

    private class Transporte(private val resposta: String) {
        var chamadas = 0
        val ia = Ia { _, _ -> chamadas++; resposta }
        val indices: () -> String = { chamadas++; "BCB SGS 432" }
    }

    private fun tentar(pedido: String, t: Transporte): Throwable? =
        runCatching { solicitar(pedido, "Consórcio", "teste", t.ia, t.indices) }.exceptionOrNull()

    private val permitidos = listOf(
        "R$ 200 mil em 120 meses",
        "Consórcio R$ 200.000,00 em 120 meses, administração 16%, reserva 2%, lance 20%",
        "Consórcio R$ 200.000,00 em 120 meses, 16% para Padaria Silva",
        "R$ 200.000.000,00 em 120 meses",
        "R$ 10.000.000.000,00 em 120 meses",
        "valor 200000 prazo 120 taxa 16 reserva 2 lance 20",
        "SAC × Price R$ 200.000,00 em 60 meses a 1,45% ao mês",
        "R$ 1.966,67 por mês",
        "2 anos e 3 meses",
        "zero ponto cinco por cento ao mês",
        "entre um e dois anos"
    )

    @Test fun documentoContaESenhaPassamSemBloqueioEChegamAoTransporte() {
        val pedido = "Consórcio R$ 200 mil em 120 meses. CPF 000.000.000-00, conta 12345-6, senha abc"
        var enviado = ""
        solicitar(pedido, "Consórcio", "teste", Ia { texto, _ -> enviado = texto; resposta }) { "BCB SGS 432" }
        assertTrue(enviado.contains("CPF 000.000.000-00, conta 12345-6, senha abc"))
        assertFalse(bloqueado(pedido))
        assertTrue(motivos(pedido).isEmpty())
        assertTrue(motivosDitado(pedido).isEmpty())
        assertEquals(pedido, remover(pedido))
    }

    @Test fun exemploDe200MilEm120MesesPassaEChegaAoTransportePorUmaVez() {
        for (texto in permitidos) {
            val t = Transporte(resposta)
            assertNull("não deveria bloquear: $texto", tentar(texto, t))
            assertEquals(2, t.chamadas)
            assertFalse(bloqueado(texto))
            assertEquals(texto, remover(texto))
        }
    }

    @Test fun normalizarRemoveInvisiveisELarguraSemTocarNoTextoVisivel() {
        assertEquals("000.000.000-00", normalizar("０００．０００．０００－００"))
        assertEquals("a b c", normalizar("a ​b c"))
        assertEquals("Consórcio R$ 200 mil", normalizar("  Consórcio R$ 200 mil  "))
    }

    @Test fun buscaPublicaExcluiAIdentidadeMesmoQuandoONomeFicaNoExplicador() {
        val cliente = "Padaria Silva"
        val ficha = Ficha(grupo = "g", produto = "Consórcio", cliente = cliente, versao = 1, dados = resposta, aprovada = true)
        assertTrue(html(ficha).contains(cliente.substringBefore(' ')))
        val termo = "Consórcio Padaria Silva R$ 200.000,00 em 120 meses, taxa 16%"
        assertEquals("Consórcio R$ 200.000,00 em 120 meses, taxa 16%", consultaPublica(termo, listOf(ficha.cliente)))
        assertEquals("Consórcio 120 meses", consultaPublica("Consórcio SILVA, padária 120 meses", listOf("Pádaria Sílva")))
        assertEquals("juros consórcio", consultaPublica("juros consórcio", listOf("Ana", "")))
    }

    @Test fun apisAntigasPermanecemComAssinaturaEComportamento() {
        assertEquals(42, protegido("Consórcio R$ 200.000,00 em 120 meses, 16% para Padaria Silva") { 42 })
        assertEquals(1966.67, resultadoEsperado("Consórcio", 200000.0, 120, 16.0, 2.0)!!, 0.005)
    }
}
