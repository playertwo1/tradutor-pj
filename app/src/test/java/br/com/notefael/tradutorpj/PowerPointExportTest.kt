package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class PowerPointExportTest {
    private val data = LocalDate.of(2026, 12, 12).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun dados() = JSONObject().put("valor", 120000).put("prazo", 24).put("taxa", 1.5).put("reserva", 2).put("lance", 10)
        .put("explicacao", "Explicação fictícia do Consórcio").put("risco", "Risco fictício de contemplação")
        .put("fonte", "Banco Central, série 4390, 10/12/2026").put("formula", "Fórmula fictícia").put("calculo", "cálculo fictício")

    private fun cenario(nome: String, valor: Int) =
        JSONObject().put("nome", nome).put("valor", valor).put("prazo", 12).put("taxa", 2.0).put("formula", "f").put("calculo", "c")

    private fun ficha(o: JSONObject = dados(), produto: String = "Consórcio", cliente: String = "Padaria Exemplo", aprovada: Boolean = true) =
        Ficha(grupo = "g", produto = produto, cliente = cliente, versao = 2, dados = o.toString(), data = data, aprovada = aprovada)

    private fun gerar(f: Ficha, cenario: Int? = null) = gerarPowerPoint(f, cenario, ZoneOffset.UTC)

    private fun partes(bytes: ByteArray): Map<String, String> {
        val saida = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                saida[e.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return saida
    }

    private fun xml(s: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(s.byteInputStream()).documentElement
    private fun Element.todos(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.textos() = todos("a:t").map { it.textContent }

    /** Slides na ordem da apresentação, seguindo presentation.xml e suas relações. */
    private fun slides(bytes: ByteArray): List<Element> {
        val p = partes(bytes)
        p.values.forEach { xml(it) }
        val alvos = xml(p.getValue("ppt/_rels/presentation.xml.rels")).todos("Relationship").associate { it.getAttribute("Id") to it.getAttribute("Target") }
        return xml(p.getValue("ppt/presentation.xml")).todos("p:sldId").map { xml(p.getValue("ppt/" + alvos.getValue(it.getAttribute("r:id")))) }
    }

    private fun titulo(slide: Element) = slide.todos("p:sp")
        .single { s -> s.todos("p:ph").any { it.getAttribute("type") == "title" } }.textos().joinToString("")

    private fun tudo(bytes: ByteArray) = slides(bytes).flatMap { it.textos() }

    @Test fun pacoteCompletoComTitulosEditaveisEAvisoEmCadaSlide() {
        val bytes = gerar(ficha())
        val p = partes(bytes)
        val slides = slides(bytes)
        assertEquals(
            listOf("Consórcio · Padaria Exemplo", "Premissas", "Cenários", "Gráfico", "Risco", "Memória de cálculo", "Fontes"),
            slides.map(::titulo),
        )
        slides.forEach { assertEquals(1, it.textos().count { t -> t == aviso }) }
        // Toda parte declarada existe e todo alvo de relação está no pacote.
        xml(p.getValue("[Content_Types].xml")).todos("Override").forEach { assertTrue(it.getAttribute("PartName").drop(1) in p) }
        p.filterKeys { it.endsWith(".rels") }.forEach { (nome, conteudo) ->
            val pasta = nome.substringBefore("_rels/")
            xml(conteudo).todos("Relationship").forEach {
                val alvo = File("/$pasta${it.getAttribute("Target")}").toURI().normalize().path.substringAfter('/').removePrefix("/")
                assertTrue("$nome → $alvo", p.keys.any { parte -> alvo.endsWith(parte) })
            }
        }
        // Nada de imagem, link externo ou notas.
        assertTrue(p.keys.none { "media" in it || "notes" in it })
        assertTrue(p.values.none { "<p:pic" in it || "TargetMode" in it })
    }

    @Test fun conteudoBateComAPreviaEMantemAcentos() {
        val f = ficha()
        val textos = tudo(gerar(f))
        val previa = dadosParaCliente(f.dadosDoLeitor(), false)
        for (chave in listOf("explicacao", "risco", "fonte", "formula", "calculo")) assertTrue(chave, previa.getString(chave) in textos)
        assertTrue("Explicação fictícia do Consórcio" in textos)
        assertTrue("Risco fictício de contemplação" in textos)
        assertTrue("Parcela estimada: " + reais(120000 * (1 + 0.015 + 0.02) / 24) in textos)
        assertTrue(reais(120000.0) in textos)
        assertTrue("1,5%" in textos)
        for (b in barrasDoGrafico(previa)) assertTrue(b.legenda, b.legenda in textos && reais(b.valor) in textos)
        assertTrue("Versão aprovada 2, de 12/12/2026." in textos)
    }

    @Test fun notasInternasEPedidoFicamDeFora() {
        val o = dados().put("pedido", "PEDIDO-SECRETO").put("laudo", "LAUDO-SECRETO").put("historico", "HISTORICO-SECRETO")
            .put("observacaoInterna", "NOTA-SECRETA")
        assertTrue(partes(gerar(ficha(o))).values.none { "SECRET" in it })
    }

    @Test fun cenariosViramTabelaEstatica() {
        val o = dados().put("cenarios", JSONArray().put(cenario("Curto", 50000)).put(cenario("Longo", 80000))).put("selecionado", 0)
        val bytes = gerar(ficha(o, "Investimento"), cenario = 1)
        val tabela = slides(bytes).single { titulo(it) == "Cenários" }.todos("a:tbl").single()
        assertEquals(listOf("Cenário", "Valor", "Meses", "Taxa"), tabela.todos("a:tr")[0].textos())
        assertEquals(listOf("Curto", "Longo"), tabela.todos("a:tr").drop(1).map { it.textos().first() })
        assertTrue("Cenário: Longo" in tudo(bytes))
        // Produto base: cada linha é recalculada.
        val base = slides(gerar(ficha(o, "Capital de giro"))).single { titulo(it) == "Cenários" }
        assertEquals(3, base.todos("a:tr")[1].textos().size - 2)
        assertEquals(4, base.todos("a:tr").size)
    }

    @Test fun tituloLongoETextoLongoNaoSaoCortados() {
        val cliente = "Cooperativa Fictícia de Produção e Comercialização " .repeat(5).trim()
        val palavras = (1..900).joinToString(" ") { "ção$it" }
        val bytes = gerar(ficha(dados().put("risco", palavras), cliente = cliente))
        val slides = slides(bytes)
        assertEquals("Consórcio · $cliente", titulo(slides[0]))
        val tituloLongo = slides[0].todos("p:sp")[0]
        assertTrue(tituloLongo.todos("a:rPr").single().getAttribute("sz").toInt() <= 1200)
        assertEquals("square", tituloLongo.todos("a:bodyPr").single().getAttribute("wrap"))
        val riscos = slides.filter { titulo(it).startsWith("Risco") }
        assertTrue(riscos.size > 1)
        assertEquals("Risco (continuação)", titulo(riscos[1]))
        val juntado = riscos.flatMap { s -> s.todos("p:sp").single { it.todos("p:cNvPr")[0].getAttribute("name").startsWith("Texto") }.textos() }
        assertEquals(palavras, juntado.joinToString(" "))
    }

    @Test fun textoDaIaEEscapado() {
        val ruim = "<a:t>&\"'</a:t> R&D \u0001 😀"
        val textos = tudo(gerar(ficha(dados().put("risco", ruim))))
        assertTrue(ruim.replace("\u0001", "") in textos)
    }

    @Test fun editarCopiaNaoAlteraOOriginal() {
        val bytes = gerar(ficha())
        val original = bytes.copyOf()
        val slide = xml(partes(bytes).getValue("ppt/slides/slide4.xml"))
        slide.todos("a:t")[0].textContent = "Título editado"
        slide.todos("a:off").last().setAttribute("x", "999")
        val saida = ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(slide), StreamResult(saida))
        val editado = xml(saida.toString("UTF-8"))
        assertEquals("Título editado", titulo(editado))
        assertEquals("999", editado.todos("a:off").last().getAttribute("x"))
        assertArrayEquals(original, bytes)
    }

    @Test fun rascunhoEDivergenciaRecusados() {
        assertThrows(IllegalArgumentException::class.java) { gerar(ficha(aprovada = false)) }
        val erro = assertThrows(IllegalArgumentException::class.java) { gerar(ficha(dados().put("resultado", 1.0))) }
        assertTrue(erro.message!!.startsWith("Exportação interrompida"))
    }

    @Test fun todosOsProdutosBaseGeramENomeDoArquivo() {
        for (produto in produtos) assertTrue(slides(gerar(ficha(produto = produto))).size >= 7)
        assertEquals("Tradutor-PJ-Consorcio-Padaria-Exemplo-v2.pptx", nomePowerPoint(ficha()))
    }
}
