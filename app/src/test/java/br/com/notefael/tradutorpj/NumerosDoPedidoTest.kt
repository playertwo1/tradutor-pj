package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os números confirmados pelo gerente não podem ser trocados pela IA. Dados fictícios. */
class NumerosDoPedidoTest {
    private fun ler(valor: String = "", prazo: String = "", taxa: String = "", produto: String = "Capital de giro") = numerosDoPedido(produto, valor, prazo, taxa)

    @Test fun leFormasUsuaisDosCampos() {
        for (v in listOf("200 mil", "200000", "R$ 200.000,00", "200.000 reais")) assertEquals(v, 200000.0, ler(valor = v).getValue("valor"), 0.0)
        assertEquals(1500.5, ler(valor = "1.500,50").getValue("valor"), 0.0)
        assertEquals(1_500_000.0, ler(valor = "1,5 milhão").getValue("valor"), 0.0)
        for (p in listOf("24", "24 meses", "2 anos")) assertEquals(p, 24.0, ler(prazo = p).getValue("prazo"), 0.0)
        for (t in listOf("1,8", "1.8%", "1,8% ao mês", "1,8% a.m.")) assertEquals(t, 1.8, ler(taxa = t).getValue("taxa"), 0.0)
    }

    @Test fun oQueNaoELidoComCertezaFicaDeFora() {
        assertTrue(ler().isEmpty())
        assertTrue(ler("entre 100 e 200 mil", "24 ou 36", "18% ao ano").isEmpty())
        assertTrue(ler(taxa = "1% ao mês", produto = "Consórcio").isEmpty())
        assertTrue(ler("200 mil", "24", "2", produto = "Investimento").isEmpty())
    }

    @Test fun numeroTrocadoPelaIaViraDiagnosticoSemLevarOValor() {
        val conferir = conferirNumerosDoPedido(ler("200 mil", "24", "1,8%"))
        val certo = JSONObject().put("valor", 200000).put("prazo", 24).put("taxa", 1.8)
        assertNull(conferir(certo))
        for ((campo, errado) in listOf("valor" to 20000, "prazo" to 120, "taxa" to 18)) {
            val d = conferir(JSONObject(certo.toString()).put(campo, errado))
            assertNotNull(campo, d)
            assertEquals(campo, d!!.caminho)
            assertTrue(d.expectativa.none(Char::isDigit))
        }
        assertNull(conferirNumerosDoPedido(emptyMap())(certo))
    }

    @Test fun premissaDaIaNaoSaiComoInformadaPeloGerente() {
        val dados = JSONObject().put("valor", 200000).put("prazo", 24).put("taxa", 16).put("lance", 20)
            .put("resultado", 1.0).put("formula", "conta fictícia").toString()
        fun origem(d: String) = origensDoExplicador(Ficha(grupo = "g", produto = "Consórcio", cliente = "Cliente fictício", versao = 1, dados = d)).associateBy { it.campo }
        val marcado = origem(marcarInformados(dados, setOf("valor", "prazo")))
        assertEquals(OrigemNumero.INFORMADA, marcado.getValue("prazo").origem)
        assertEquals(OrigemNumero.NAO_CONFIRMADA, marcado.getValue("lance").origem)
        assertEquals(OrigemNumero.INFORMADA, origem(dados).getValue("lance").origem)
    }
}
