package br.com.notefael.tradutorpj

import org.json.JSONArray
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

    private fun ficha(o: JSONObject = dados(), aprovada: Boolean = true, produto: String = "Investimento", cliente: String = "Padaria Exemplo") =
        Ficha(grupo = "g", produto = produto, cliente = cliente, versao = 2, dados = o.toString(), aprovada = aprovada)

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

    private fun visual(html: String) = dados().put("extraDoPacote", 7).put("visual",
        JSONObject().put("html", html).put("css", "/* segredo */p{}").put("js", "var a=1;").put("recursos", JSONObject()))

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
}
