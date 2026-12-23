package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CardsExportTest {
    /** Largura determinística: meio tamanho de fonte por caractere. */
    private val medida = MedidaTexto { texto, tamanho, _ -> texto.length * tamanho / 2 }

    private fun dados() = JSONObject().put("valor", 100000).put("prazo", 80).put("taxa", 18).put("reserva", 2).put("lance", 10)
        .put("explicacao", "Explicação fictícia do consórcio.").put("risco", "Risco fictício: contemplação sem data certa.")
        .put("fonte", "Banco Central, série 4390, 10/12/2026").put("formula", "Crédito × (1 + taxa) ÷ prazo").put("calculo", "Cálculo fictício")
        .put("indices", "SGS 432 Selic · 14.25 % ao ano · referência 10/12/2026 · obtido 12/12/2026")
        .put("comentarioInterno", "segredo interno")

    private fun ficha(o: JSONObject = dados(), aprovada: Boolean = true, produto: String = "Consórcio", cliente: String = "Padaria Exemplo") = Ficha(grupo = "g", produto = produto, cliente = cliente, versao = 3, dados = o.toString(), aprovada = aprovada)

    private fun tudo(cards: List<CardExplicador>) = cards.flatMap { it.linhas }.joinToString("") { it.texto }.filterNot { it == ' ' }
    private fun semEspaco(s: String) = s.filterNot { it == ' ' }
    private fun texto(c: CardExplicador) = c.linhas.joinToString(" ") { it.texto }

    @Test fun serieOrdenadaComContextoEAvisoEmTodoCard() {
        val cards = montarCards(ficha(), medida)
        assertEquals(
            listOf("Resumo", "Valor principal", "Premissas", "Composição e custos", "Riscos", "Memória e fonte", "Origem dos números", "Origem dos números (continuação)", "Aviso"),
            cards.map { it.secao }
        )
        cards.forEachIndexed { i, c ->
            val t = texto(c)
            assertTrue(t, t.startsWith("${i + 1} de ${cards.size} · ${c.secao}"))
            assertTrue(t, t.contains("Consórcio · Padaria Exemplo"))
            assertTrue(t, t.contains("Cenário: valores aprovados"))
            assertEquals(semEspaco(aviso), semEspaco(c.rodape.joinToString("") { it.texto }))
        }
        val s = tudo(cards)
        // 100000 × 1,20 ÷ 80
        for (parte in listOf(reais(1500.0), reais(18000.0), "Administração", "contemplação", "4390", "SGS432Selic", "versão3")) {
            assertTrue(parte, s.contains(semEspaco(parte)))
        }
        assertFalse(s.contains("segredo"))
        // Rótulo e valor da memória ficam na mesma linha.
        val memoria = cards.single { it.secao == "Memória e fonte" }.corpo.map { it.texto }
        assertTrue("$memoria", "Parcela estimada: " + reais(1500.0) in memoria)
        assertEquals(3, cards.single { it.secao == "Composição e custos" }.barras.size)
        assertEquals("Tradutor-PJ-Consorcio-Padaria-Exemplo-v3-card-01-de-09.png", nomeDoCard(ficha(), cards[0]))
    }

    @Test fun imagemUnicaTemTudo() {
        val c = montarImagemUnica(ficha(), medida)
        val s = tudo(listOf(c))
        for (parte in listOf("Riscos", "Memória e fonte", "4390", reais(1500.0), aviso)) assertTrue(parte, s.contains(semEspaco(parte)))
        assertEquals(3, c.barras.size)
        assertTrue(c.altura >= CARD_ALTURA)
        assertEquals("Tradutor-PJ-Consorcio-Padaria-Exemplo-v3.png", nomeDoCard(ficha(), c))
    }

    @Test fun rascunhoRecusado() {
        assertThrows(IllegalArgumentException::class.java) { montarCards(ficha(aprovada = false), medida) }
        assertThrows(IllegalArgumentException::class.java) { montarImagemUnica(ficha(aprovada = false), medida) }
    }

    @Test fun semFonteOuSemRiscoNaoSai() {
        for (chave in listOf("fonte", "risco", "explicacao")) {
            assertThrows(chave, IllegalArgumentException::class.java) { montarCards(ficha(dados().put(chave, " ")), medida) }
        }
    }

    @Test fun tituloExtensoEValorAltoSemCorte() {
        val cliente = List(60) { "Comércio$it" }.joinToString(" ")
        val cards = montarCards(ficha(dados().put("valor", 9_999_999_999.0).put("prazo", 1), cliente = cliente), medida)
        assertTrue(cards.all { texto(it).contains("Título completo no card 1") })
        assertTrue(tudo(listOf(cards[0])).contains(semEspaco(cliente)))
        val valor = cards.single { it.secao == "Valor principal" }.corpo.filter { it.tamanho > 42 }
        assertEquals(semEspaco(reais(9_999_999_999.0 * 1.2)), semEspaco(valor.joinToString("") { it.texto }))
    }

    @Test fun graficoDensoViraMaisCards() {
        val cenarios = JSONArray()
        repeat(10) {
            cenarios.put(
                JSONObject().put("nome", "Cenário fictício $it com descrição comprida ".repeat(4)).put("valor", 1000 + it)
                    .put("prazo", 12).put("taxa", 1).put("formula", "f").put("calculo", "c")
            )
        }
        val o = dados().put("cenarios", cenarios).put("risco", "Risco fictício repetido. ".repeat(200))
        val cards = montarCards(ficha(o, produto = "Investimento"), medida, cenario = 9)
        val grafico = cards.filter { it.secao.startsWith("Composição e custos") }
        assertTrue(grafico.size > 1)
        assertEquals(10, grafico.sumOf { it.barras.size })
        assertTrue(cards.count { it.secao.startsWith("Riscos") } > 1)
        assertTrue(cards.all { c -> c.linhas.all { it.tamanho >= FONTE_MINIMA } })
        // Nome longo do cenário: aviso no cabeçalho e texto inteiro no primeiro card.
        assertTrue(cards.all { texto(it).contains("Cenário: nome completo no card 1") })
        assertTrue(tudo(listOf(cards[0])).contains(semEspaco(cenarios.getJSONObject(9).getString("nome"))))
        assertEquals((1..cards.size).toList(), cards.map { it.numero })
    }

    @Test fun conteudoGrandeDemaisParaUmaImagem() {
        val o = dados().put("risco", "Risco fictício repetido. ".repeat(1500))
        assertThrows(IllegalArgumentException::class.java) { montarImagemUnica(ficha(o), medida) }
        assertTrue(montarCards(ficha(o), medida).size > 7)
    }

    @Test fun rodapeCortadoOuSequenciaIncompletaImpedem() {
        val cards = montarCards(ficha(), medida)
        verificarCards(cards, medida)
        val cortado = cards.map { it.copy(rodape = it.rodape.dropLast(1)) }
        assertThrows(IllegalArgumentException::class.java) { verificarCards(cortado, medida) }
        assertThrows(IllegalArgumentException::class.java) { verificarCards(cards.drop(1), medida) }
        assertThrows(IllegalArgumentException::class.java) { verificarCards(cards.map { it.copy(largura = 200) }, medida) }
    }

    @Test fun palavraMaiorQueALinhaEPartidaSemPerda() {
        val linhas = quebrarEmLinhas("a ${"x".repeat(100)} b", 100, 40, false, medida)
        assertTrue(linhas.all { medida.largura(it, 40, false) <= 100 })
        assertEquals("a" + "x".repeat(100) + "b", linhas.joinToString("").replace(" ", ""))
    }

    @Test fun pngTruncadoRecusado() {
        val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 2, 0, 0, 0, 3) +
            ByteArray(9) + byteArrayOf(0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126)
        assertTrue(pngCompleto(png, 2, 3))
        assertFalse(pngCompleto(png, 2, 4))
        assertFalse(pngCompleto(png.copyOf(png.size - 1), 2, 3))
    }
}
