package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SaidaTest {
    private fun cenario(nome: String, valor: Int) = JSONObject().put("nome", nome).put("valor", valor).put("prazo", 12)
        .put("taxa", 1).put("formula", "f $nome").put("calculo", "c $nome").put("comentario", "segredo do cenário")

    private fun dados() = JSONObject().put("valor", 1000).put("prazo", 12).put("taxa", 1).put("explicacao", "Explicação fictícia")
        .put("risco", "Risco fictício").put("fonte", "Banco Central, série 4390 10/12/2026").put("formula", "f").put("calculo", "c")
        .put("indices", "SGS 432 Selic · 14.25 % ao ano · referência 10/12/2026 · obtido 12/12/2026")
        .put("comentarioInterno", "segredo interno").put("historico", "segredo antigo")
        .put("cenarios", JSONArray().put(cenario("Base", 1000)).put(cenario("Alto", 2000)))

    private fun ficha(o: JSONObject = dados(), aprovada: Boolean = true, produto: String = "Investimento", cliente: String = "Padaria Exemplo") = Ficha(grupo = "g", produto = produto, cliente = cliente, versao = 2, dados = o.toString(), aprovada = aprovada)

    @Test fun rascunhoRecusado() {
        val f = ficha(aprovada = false)
        assertThrows(IllegalArgumentException::class.java) { htmlDoCliente(f) }
        assertThrows(IllegalArgumentException::class.java) { blocosDoPdf(f) }
    }

    @Test fun internoFicaDeFora() {
        val h = htmlDoCliente(ficha())
        assertFalse(h.contains("segredo"))
        assertTrue(h.contains(aviso))
        assertTrue(h.contains("4390"))
    }

    @Test fun cenarioEscolhido() {
        val f = ficha()
        assertEquals(listOf("1. Base", "2. Alto"), cenariosDeExportacao(f.produto, f.dados))
        val o = JSONObject(fichaParaCliente(f, 1).dados)
        assertEquals(2000, o.getInt("valor"))
        assertEquals("c Alto", o.getString("calculo"))
        val blocos = blocosDoPdf(f, 1)
        assertEquals("Alto", blocos.first { it.rotulo == "Cenário" }.valor)
        assertTrue(blocos.map { it.rotulo }.containsAll(listOf("Gráfico", "Risco", "Como calculei", "Fonte")))
        assertThrows(IllegalArgumentException::class.java) { fichaParaCliente(f, 2) }
        assertTrue(cenariosDeExportacao("Consórcio", f.dados).isEmpty())
    }

    private fun visual(html: String) = dados().put("extraDoPacote", 7).put(
        "visual",
        JSONObject().put("html", html).put("css", "/* segredo */p{}").put("js", "var a=1;").put("recursos", JSONObject())
    )

    @Test fun pacoteVisualSemComentarioNemRede() {
        val h = htmlDoCliente(ficha(visual("<!-- segredo --><p>ok</p>")))
        assertFalse(h.contains("segredo"))
        assertTrue(h.contains("extraDoPacote"))
        assertThrows(IllegalArgumentException::class.java) { htmlDoCliente(ficha(visual("<img src=\"https://exemplo.invalid/a.png\">"))) }
    }

    @Test fun nomes() {
        assertEquals("Tradutor-PJ-Consorcio-Acai-Cia-v2.pdf", nomeArquivo("Consórcio", "Açaí / Cia:*?", 2, true))
        assertEquals("application/pdf", tipoMime(true))
        assertEquals("text/html", tipoMime(false))
    }

    @Test fun paresNaoSeSeparam() {
        val p = paginar(listOf(Medida(10, List(6) { 10 }), Medida(10, List(4) { 10 })), 100)
        assertEquals(listOf(listOf(Trecho(0, 0, 6, 0)), listOf(Trecho(1, 0, 4, 0))), p)
    }

    @Test fun blocoLongoRepeteRotuloSemPerderLinhas() {
        val p = paginar(listOf(Medida(10, List(25) { 10 })), 100)
        assertEquals(listOf(0 to 9, 9 to 18, 18 to 25), p.map { it.single().de to it.single().ate })
    }

    @Test fun graficoPorProduto() {
        val o = JSONObject().put("produto", "Consórcio").put("valor", 1000).put("prazo", 10).put("taxa", 16).put("reserva", 2)
        assertEquals(listOf(1000.0, 160.0, 20.0), barrasDoGrafico(o).map { it.valor })
    }

    private fun consorcioAprovado(): Ficha {
        val o = JSONObject()
            .put("valor", 200000)
            .put("prazo", 120)
            .put("taxa", 16)
            .put("reserva", 2)
            .put("lance", 20)
            .put("explicacao", "Carta fictícia da Padaria Aurora")
            .put("risco", "Pode não ser contemplado")
            .put("fonte", "Banco Central, série 4390 10/12/2026")
            .put("indices", "SGS 432 Selic · 14.25 % ao ano")
            .put("formula", "Crédito × (1 + administração + reserva) ÷ prazo")
            .put("calculo", "200000 × 1,18 ÷ 120")
            .put("resultado", 1966.67)
        return Ficha(grupo = "g", produto = "Consórcio", cliente = "Padaria Aurora Ltda", versao = 3, dados = o.toString(), aprovada = true)
    }

    @Test fun exportacaoDeExploracaoLimitadaEmHtmlEPdfMantemAprovadoImutavel() {
        val f = consorcioAprovado()
        val originalDados = f.dados
        val originalLeitor = f.dadosDoLeitor()
        val explorado = explorar(originalLeitor, mapOf("valor" to 220_000.0, "lance" to 35.0))

        val validado = validarExportacao(f, explorado, ModoExportacao.EXPLORACAO)
        assertNotNull(validado)

        val cliente = fichaParaCliente(f, exploracao = validado)
        val dadosCliente = JSONObject(cliente.dados)
        assertEquals(220_000.0, dadosCliente.getDouble("valor"), 0.0)
        assertEquals(35.0, dadosCliente.getDouble("lance"), 0.0)
        assertEquals(2163.33, dadosCliente.getDouble("resultado"), 0.01)

        val htmlExp = htmlDoCliente(f, exploracao = validado)
        assertTrue(htmlExp.contains("Cenário: exploração (base aprovada v3)"))
        assertTrue(htmlExp.contains("220000"))
        assertTrue(htmlExp.contains(aviso))

        val blocos = blocosDoPdf(f, exploracao = validado)
        assertEquals("Cenário: exploração (base aprovada v3)", blocos.first { it.rotulo == "Cenário" }.valor)
        val condicoes = blocos.first { it.rotulo == "Condições" }.valor
        assertTrue(condicoes.contains("220.000") || condicoes.contains("220,000"))
        assertTrue(condicoes.contains("35"))
        assertEquals(listOf(220_000.0, 35_200.0, 4_400.0), blocos.first { it.rotulo == "Gráfico" }.barras.map { it.valor })

        // Ficha aprovada original não foi alterada
        assertEquals(originalDados, f.dados)
        assertEquals(originalLeitor, f.dadosDoLeitor())
        assertEquals(originalLeitor, versaoGravada(f.dadosDoLeitor()))
    }

    @Test fun modoAprovadoExportaBaseExataSemRotuloDeExploracao() {
        val f = consorcioAprovado()
        assertNull(validarExportacao(f, f.dadosDoLeitor(), ModoExportacao.APROVADO))
        val htmlBase = htmlDoCliente(f)
        assertFalse(htmlBase.contains("Cenário: exploração (base aprovada"))
        assertTrue(htmlBase.contains("200000"))
        assertTrue(htmlBase.contains(aviso))

        val blocos = blocosDoPdf(f)
        assertFalse(blocos.any { it.rotulo == "Cenário" })
        assertEquals(listOf(200_000.0, 32_000.0, 4_000.0), blocos.first { it.rotulo == "Gráfico" }.barras.map { it.valor })
    }

    @Test fun exploracaoComFormulaOuCalculoAlteradoRecusaExportacao() {
        val f = consorcioAprovado()
        val formulaAlterada = JSONObject(f.dadosDoLeitor()).put("formula", "formula nao aprovada").put("lance", 35).toString()
        val calculoAlterado = JSONObject(f.dadosDoLeitor()).put("calculo", "calculo adulterado").put("lance", 35).toString()

        assertThrows(IllegalArgumentException::class.java) { validarExportacao(f, formulaAlterada, ModoExportacao.EXPLORACAO) }
        assertThrows(IllegalArgumentException::class.java) { validarExportacao(f, calculoAlterado, ModoExportacao.EXPLORACAO) }
        assertThrows(IllegalArgumentException::class.java) { validarExportacao(f, formulaAlterada, ModoExportacao.APROVADO) }
        assertThrows(IllegalArgumentException::class.java) { htmlDoCliente(f, exploracao = formulaAlterada) }
        assertThrows(IllegalArgumentException::class.java) { blocosDoPdf(f, exploracao = calculoAlterado) }

        val rascunho = f.copy(aprovada = false)
        val explorado = explorar(f.dadosDoLeitor(), mapOf("lance" to 35.0))
        assertThrows(IllegalArgumentException::class.java) { validarExportacao(rascunho, explorado, ModoExportacao.EXPLORACAO) }
        assertThrows(IllegalArgumentException::class.java) { htmlDoCliente(rascunho, exploracao = explorado) }
    }

    @Test fun modoAprovadoRecusaQuandoTelaAindaTemExploracao() {
        val f = consorcioAprovado()
        val explorado = explorar(f.dadosDoLeitor(), mapOf("lance" to 50.0))
        assertThrows(IllegalArgumentException::class.java) { validarExportacao(f, explorado, ModoExportacao.APROVADO) }
    }

    @Test fun decodificarSnapshotTelaValidoDuplamenteCodificado() {
        val dadosJson = JSONObject().put("valor", 200000).put("prazo", 120).put("taxa", 16).toString()
        val interno = JSONArray()
            .put(dadosJson)
            .put("Parcela estimada")
            .put("R$ 1.966,67")
            .put("Com fundo de reserva")
            .put("200000 × 1,18 ÷ 120")
            .put("Valor: R$ 200.000,00\nMeses: 120")
            .toString()
        val raw = JSONObject.quote(interno)

        val snapshot = decodificarSnapshotTela(raw)
        assertEquals(dadosJson, snapshot.dadosJson)
        assertEquals(
            Tela(
                rotulo = "Parcela estimada",
                resultado = "R$ 1.966,67",
                extra = "Com fundo de reserva",
                memoria = "200000 × 1,18 ÷ 120",
                campos = "Valor: R$ 200.000,00\nMeses: 120"
            ),
            snapshot.tela
        )
    }

    @Test fun decodificarSnapshotTelaPreservaAspasEscapadasEQuebrasDeLinhaNosCampos() {
        val dadosJson = JSONObject().put("cliente", "Padaria \"Aurora\" Ltda").put("valor", 50000).toString()
        val camposMultilinha = "Cliente: \"Aurora\"\nObservação: linha 1\\barra\nLinha 3"
        val interno = JSONArray()
            .put(dadosJson)
            .put("Rótulo \"principal\"")
            .put("R$ 50.000,00")
            .put("Detalhe\nem duas linhas")
            .put("Memória \"exata\"\npasso 2")
            .put(camposMultilinha)
            .toString()
        val raw = JSONObject.quote(interno)

        val snapshot = decodificarSnapshotTela(raw)
        assertEquals(dadosJson, snapshot.dadosJson)
        assertEquals("Rótulo \"principal\"", snapshot.tela.rotulo)
        assertEquals("Detalhe\nem duas linhas", snapshot.tela.extra)
        assertEquals("Memória \"exata\"\npasso 2", snapshot.tela.memoria)
        assertEquals(camposMultilinha, snapshot.tela.campos)
    }

    @Test fun decodificarSnapshotTelaRecusaNullSemLancarIllegalArgumentException() {
        listOf(null, "", "   ", "null", JSONObject.quote("null")).forEach { entrada ->
            val erro = assertThrows(JSONException::class.java) { decodificarSnapshotTela(entrada) }
            assertFalse(erro is IllegalArgumentException)
        }
    }

    @Test fun decodificarSnapshotTelaRecusaArrayTruncadoOuJsonMalformado() {
        val truncado = JSONObject.quote(JSONArray().put("{}").put("rotulo").put("resultado").toString())
        val malformadoInterno = JSONObject.quote("[{\"valor\":1},\"incompleto")
        val entradasInvalidas = listOf(truncado, malformadoInterno, "\"sem-fechamento", "{invalido}", "\"a\",\"b\"")

        entradasInvalidas.forEach { entrada ->
            val erro = assertThrows(JSONException::class.java) { decodificarSnapshotTela(entrada) }
            assertFalse(erro is IllegalArgumentException)
        }
    }
}
