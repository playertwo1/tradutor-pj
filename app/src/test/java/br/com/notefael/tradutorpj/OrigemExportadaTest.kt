package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M26: cada número do material exportado leva à origem, sem rede. Dados fictícios. */
class OrigemExportadaTest {
    private val selic = "Banco Central do Brasil · SGS 432 Selic · 14.25 % a.a. · referência 10/12/2026 · obtido 12/12/2026 · confirmado"

    private fun consorcio(indices: String = selic, fonte: String = "Regulamento fictício, 05/12/2026, https://exemplo.invalid/quebrado") = Ficha(
        grupo = "g",
        produto = "Consórcio",
        cliente = "Padaria Aurora",
        versao = 3,
        aprovada = true,
        dados = JSONObject()
            .put("valor", 200000).put("prazo", 120).put("taxa", 16).put("reserva", 2).put("lance", 20)
            .put("resultado", 1966.67)
            .put("explicacao", "Carta fictícia").put("risco", "Pode não ser contemplado")
            .put("formula", "Crédito × (1 + administração + reserva) ÷ prazo").put("calculo", "200000 × 1,18 ÷ 120")
            .put("fonte", fonte).put("indices", indices)
            .toString()
    )

    private fun cenario(nome: String, prazo: Int) = JSONObject().put("nome", nome).put("valor", 50000).put("prazo", prazo)
        .put("taxa", 2).put("formula", "Price").put("calculo", "conta $nome")

    private fun generico() = Ficha(
        grupo = "g",
        produto = "Investimento",
        cliente = "Oficina Exemplo",
        versao = 1,
        aprovada = true,
        dados = JSONObject()
            .put("valor", 50000).put("prazo", 12).put("taxa", 2)
            .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício").put("fonte", "Proposta fictícia de 01/12/2026")
            .put("formula", "Price").put("calculo", "conta")
            .put("cenarios", JSONArray().put(cenario("Base", 12)).put(cenario("Folga <b>", 24)))
            .toString()
    )

    private fun secao(html: String): String {
        assertTrue(html.contains("<section id=\"origens\">"))
        return html.substringAfter("<section id=\"origens\">").substringBefore("</section>")
    }

    private fun linha(html: String, inicio: String) = secao(html).split("<li>").single { it.startsWith(inicio) }.substringBefore("</li>")

    private fun semRecursoExterno(html: String) {
        assertFalse(Regex("""(?i)(\b(src|href|action|poster)\s*=\s*["']?\s*(https?:)?//|url\(\s*["']?\s*(https?:)?//|@import|<link)""").containsMatchIn(html))
        assertTrue(html.contains("default-src 'none'"))
        assertTrue(html.contains("<footer>$aviso</footer>"))
    }

    @Test fun cadaClasseDeOrigemSaiNoHtmlENoPdf() {
        val f = consorcio()
        val html = htmlDoCliente(f)
        assertTrue(linha(html, "Valor:").contains("Informada pelo gerente"))
        val resultado = linha(html, "Resultado:")
        assertTrue(resultado.contains("Calculada pelo app") && resultado.contains("Fórmula: Crédito"))
        val oficial = linha(html, "SGS 432")
        for (parte in listOf("Oficial", "Banco Central", "14,25", "referência 10/12/2026", "consultado em 12/12/2026", "não é o valor de hoje")) {
            assertTrue(parte, oficial.contains(parte))
        }
        semRecursoExterno(html)

        val pdf = blocosDoPdf(f).single { it.rotulo == TITULO_ORIGENS }.valor
        assertTrue(pdf.contains("Informada pelo gerente"))
        assertTrue(pdf.contains("Calculada pelo app"))
        assertTrue(pdf.contains("Oficial. Banco Central"))
        assertTrue(pdf.contains("não é o valor de hoje"))
    }

    @Test fun totalLevaAParcelaEAsEntradas() {
        val html = htmlDoCliente(consorcio())
        val total = linha(html, "Total pago:")
        assertTrue(total, total.contains(reais(236000.0)))
        assertTrue(total.contains("parcela × prazo") && total.contains("Entradas: valor, taxa, prazo e reserva."))
        assertTrue(linha(html, "Resultado:").contains(reais(1966.67)))
        assertTrue(linha(html, "Valor:").contains(reais(200000.0)))
        assertTrue(linha(html, "Prazo:").contains("120 meses"))
        assertTrue(linha(html, "Taxa:").contains("16%"))
        assertTrue(linha(html, "Lance em reais:").contains(reais(40000.0)))
    }

    @Test fun indiceSemValorENaoConfirmadoENuncaOficial() {
        for (indices in listOf("Aviso: Selic SGS 432 indisponível (indisponível). Sem valor.", "Selic perto de 14% segundo o cliente")) {
            val f = consorcio(indices = indices)
            val trecho = secao(htmlDoCliente(f))
            assertTrue(trecho.contains("Não confirmada"))
            assertFalse(trecho.contains("· Oficial"))
            assertFalse(blocosDoPdf(f).single { it.rotulo == TITULO_ORIGENS }.valor.contains("· Oficial"))
        }
    }

    @Test fun resultadoSemFormulaNaoSaiComoCalculado() {
        val f = consorcio()
        val semFormula = f.copy(dados = JSONObject(f.dados).put("formula", "").toString())
        assertTrue(linha(htmlDoCliente(semFormula), "Resultado:").contains("Não confirmada"))
    }

    @Test fun referenciaDatadaPermaneceComLinkQuebradoOuSemLink() {
        for (fonte in listOf("Regulamento fictício, 05/12/2026, https://exemplo.invalid/quebrado", "Regulamento fictício, 05/12/2026", "Ver href=https://exemplo.invalid/x de 05/12/2026")) {
            val html = htmlDoCliente(consorcio(fonte = fonte))
            val referencia = linha(html, "Referência citada")
            assertTrue(referencia.contains("05/12/2026"))
            assertFalse(referencia.contains("Oficial"))
            assertFalse(secao(html).contains("<a "))
        }
    }

    @Test fun numerosDosCenariosTemOrigemETextoEscapado() {
        val f = generico()
        val origens = origensDoExplicador(f.copy(aprovada = false))
        assertEquals(OrigemNumero.INFORMADA, origens.single { it.campo == "cenário 1. Base · prazo" }.origem)
        assertEquals(OrigemNumero.NAO_CONFIRMADA, origens.single { it.campo == "cenário 2. Folga <b> · prazo" }.origem)
        val html = htmlDoCliente(f)
        val alternativo = linha(html, "Cenário 2. Folga &lt;b&gt; · prazo:")
        assertTrue(alternativo.contains("24 meses") && alternativo.contains("Não confirmada") && alternativo.contains("conta Folga"))
        assertFalse(secao(html).contains("<b>"))
        semRecursoExterno(html)
    }

    @Test fun cenarioEscolhidoSaiComoHipoteseAlterada() {
        val f = generico()
        val original = f.dados
        val html = htmlDoCliente(f, cenario = 1)
        val prazo = linha(html, "Prazo:")
        assertTrue(prazo, prazo.contains("24 meses · Hipótese alterada (simulação). No aprovado: 12 meses."))
        assertFalse(prazo.contains("Informada"))
        assertTrue(linha(html, "Valor:").contains("Informada pelo gerente"))
        // O cenário continua classificado em relação ao aprovado, não à simulação.
        assertTrue(linha(html, "Cenário 2. Folga &lt;b&gt; · prazo:").contains("Não confirmada"))
        assertTrue(blocosDoPdf(f, 1).single { it.rotulo == TITULO_ORIGENS }.valor.contains("Prazo: 24 meses · Hipótese alterada"))
        assertEquals(original, f.dados)
    }

    @Test fun exploracaoSaiComoHipoteseEOAprovadoNaoMuda() {
        val f = consorcio()
        val original = f.dados
        val explorado = validarExportacao(f, explorar(f.dadosDoLeitor(), mapOf("valor" to 220_000.0)), ModoExportacao.EXPLORACAO)
        val html = htmlDoCliente(f, exploracao = explorado)
        for (campo in listOf("Valor:", "Resultado:", "Total pago:", "Lance em reais:")) {
            val l = linha(html, campo)
            assertTrue(l, l.contains("Hipótese alterada (simulação). No aprovado:"))
            assertFalse(l.contains("Informada"))
        }
        assertTrue(linha(html, "Valor:").contains(reais(220000.0)))
        assertTrue(linha(html, "Prazo:").contains("Informada pelo gerente"))
        val pdf = blocosDoPdf(f, exploracao = explorado).single { it.rotulo == TITULO_ORIGENS }.valor
        assertTrue(pdf.contains("Valor: ${reais(220000.0)} · Hipótese alterada"))
        assertEquals(original, f.dados)
        assertFalse(htmlDoCliente(f).contains("Hipótese alterada (simulação)"))
        semRecursoExterno(html)
    }

    /** A central manda sempre o cenário marcado nela; na exploração vale o que estava na tela. */
    @Test fun exploracaoDeOutroCenarioNaoEOCenarioMarcadoNaCentral() {
        val base = generico()
        val f = base.copy(dados = JSONObject(base.dados).put("resultado", 999.0).toString())
        val captura = JSONObject(f.dadosDoLeitor()).put("selecionado", 1).toString()
        val explorado = validarExportacao(f, captura, ModoExportacao.EXPLORACAO)
        val saiu = JSONObject(fichaParaCliente(f, 0, explorado).dados)
        assertEquals(24, saiu.getInt("prazo"))
        assertEquals(1, saiu.getInt("selecionado"))
        assertFalse("o resultado gravado é do outro cenário", saiu.has("resultado"))
        assertTrue(blocosDoPdf(f, 0, exploracao = explorado).single { it.rotulo == "Condições" }.valor.contains("Meses: 24"))
        val registro = registroDoExplicador("r", 1L, f, FormatoCentral.PDF, 0, explorado).cenarios.single()
        assertEquals("Exploração ao vivo · Folga <b>", registro.nome)
        assertEquals(24.0, registro.valores.getValue("prazo"), 0.0)
        // Sem exploração, o cenário marcado continua valendo.
        assertEquals(12, JSONObject(fichaParaCliente(f, 0).dados).getInt("prazo"))
    }

    /** Visto no emulador em 23/12/2026: a marca do pedido se perdia no arquivo do cliente. */
    @Test fun numeroForaDoPedidoSaiNaoConfirmadoNoArquivo() {
        val f = consorcio().let { it.copy(dados = marcarInformados(it.dados, setOf("valor", "prazo", "taxa"))) }
        val html = htmlDoCliente(f)
        assertTrue(linha(html, "Prazo:").contains("Informada pelo gerente. Entrada do pedido"))
        assertTrue(linha(html, "Lance:").contains("Não confirmada. Premissa do explicador"))
        assertFalse(html.contains("informados"))
        val pdf = blocosDoPdf(f).single { it.rotulo == TITULO_ORIGENS }.valor
        assertTrue(pdf.contains("Lance: 20% · Não confirmada. Premissa do explicador"))
    }

    @Test fun produtoBaseMostraAContaDoAppESemCamposDeConsorcio() {
        val f = consorcio().let { base ->
            base.copy(
                produto = "Capital de giro",
                dados = JSONObject(base.dados).put("valor", 100000).put("prazo", 24).put("taxa", 2)
                    .put("resultado", 5287.11).put("formula", "v*(1+i+r)/n").toString()
            )
        }
        val html = htmlDoCliente(f)
        assertTrue(linha(html, "Resultado:").contains("Fórmula: Price = valor"))
        assertFalse(secao(html).contains("Lance:") || secao(html).contains("Fundo de reserva:"))
        // Resultado que a conta do app não confirma fica com a fórmula registrada.
        val outro = f.copy(dados = JSONObject(f.dados).put("resultado", 1.0).toString())
        assertEquals("Fórmula: v*(1+i+r)/n", origensDoExplicador(outro).single { it.campo == "resultado" }.detalhe)
    }
}
