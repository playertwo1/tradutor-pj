package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

/** M26: PowerPoint, Excel, cards e vídeo levam a mesma origem dos números do HTML e do PDF. Dados fictícios. */
class OrigemOutrosFormatosTest {
    private val medida = MedidaTexto { texto, tamanho, _ -> texto.length * tamanho / 2 }
    private val selic = "Banco Central do Brasil · SGS 432 Selic · 14.25 % a.a. · referência 10/12/2026 · obtido 12/12/2026 · confirmado"

    private fun ficha(o: JSONObject, produto: String) = Ficha(grupo = "g", produto = produto, cliente = "Padaria Aurora", versao = 3, aprovada = true, dados = o.toString())

    private fun dados() = JSONObject().put("valor", 200000).put("prazo", 120).put("taxa", 16)
        .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício").put("fonte", "Proposta fictícia de 05/12/2026")
        .put("formula", "conta fictícia").put("calculo", "cálculo fictício")

    /** Valor e prazo vieram do pedido; a taxa e o resto foram preenchidos pela IA. */
    private fun consorcio(): Ficha {
        val o = dados().put("reserva", 2).put("lance", 20).put("resultado", 1966.67).put("indices", selic)
        return ficha(JSONObject(marcarInformados(o.toString(), setOf("valor", "prazo"))), "Consórcio")
    }

    private fun cenario(nome: String, prazo: Int) = JSONObject().put("nome", nome).put("valor", 50000).put("prazo", prazo)
        .put("taxa", 2).put("formula", "Price").put("calculo", "conta $nome")

    private fun comCenarios() = ficha(
        dados().put("valor", 50000).put("prazo", 12).put("taxa", 2)
            .put("cenarios", JSONArray().put(cenario("Base", 12)).put(cenario("Folga", 24))),
        "Investimento"
    )

    // ---- leitura pela exportação inteira; a comparação ignora onde a linha quebrou ----

    private fun junto(partes: List<String>) = partes.joinToString("").filterNot { it == ' ' || it == '\n' }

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

    private fun powerPoint(f: Ficha, cenario: Int? = null): String {
        val p = partes(gerarPowerPoint(f, cenario))
        val slides = p.keys.filter { Regex("""ppt/slides/slide\d+\.xml""").matches(it) }.sortedBy { it.filter(Char::isDigit).toInt() }
            .map { xml(p.getValue(it)).todos("a:t").map { t -> t.textContent } }
        val titulos = slides.map { it.first() }
        assertTrue("$titulos", titulos.indexOfFirst { it.startsWith(TITULO_ORIGENS) } in 0 until titulos.indexOf("Fontes"))
        return junto(slides.filter { it.first().startsWith(TITULO_ORIGENS) }.flatten())
    }

    /** Uma linha por linha da aba, com as colunas separadas por "|". */
    private fun excel(f: Ficha): List<String> {
        val p = partes(gerarExcel(f))
        val i = xml(p.getValue("xl/workbook.xml")).todos("sheet").indexOfFirst { it.getAttribute("name") == "Origens" }
        assertTrue("sem a aba Origens", i >= 0)
        val aba = xml(p.getValue("xl/worksheets/sheet${i + 1}.xml"))
        // Só texto: nenhuma fórmula e nenhuma célula de edição.
        assertTrue(aba.todos("f").isEmpty())
        assertTrue(aba.todos("c").none { it.getAttribute("s").toInt() in 3..5 })
        return aba.todos("row").map { r -> r.todos("t").joinToString("|") { it.textContent } }
    }

    private fun cards(f: Ficha, cenario: Int? = null): List<String> {
        val serie = montarCards(f, medida, cenario).filter { it.secao.startsWith("Origem dos números") }
        val unica = montarImagemUnica(f, medida, cenario)
        val daSerie = junto(serie.flatMap { c -> c.corpo.map { it.texto } })
        val inteira = junto(unica.corpo.map { it.texto }).substringAfter(junto(listOf("Origem dos números")))
        return listOf(daSerie, inteira)
    }

    private fun video(f: Ficha, cenario: Int? = null): String {
        val cenas = roteiroDoVideo(f, cenario, setOf(CapituloVideo.MEMORIA)).cenas.filter { it.titulo == TITULO_ORIGENS }
        assertTrue(cenas.isNotEmpty())
        cenas.forEach { c ->
            assertEquals(CapituloVideo.MEMORIA.id, c.id)
            assertTrue("${c.linhas}", c.linhas.size in 1..12 && c.linhas.all { it.length <= 38 })
            // O tempo de leitura pedido cabe no máximo da cena.
            val palavras = (listOf(c.titulo) + c.linhas).joinToString(" ").split(Regex("\\s+")).count { it.isNotEmpty() }
            assertTrue("$palavras", 2_200L + palavras * 260L <= DURACAO_MAXIMA_CENA_MS)
        }
        return junto(cenas.flatMap { it.linhas })
    }

    private fun contem(texto: String, vararg linhas: String) = linhas.forEach { assertTrue("$it em $texto", texto.contains(junto(listOf(it)))) }

    private fun semCampoInterno(vararg textos: String) = textos.forEach { t ->
        for (p in listOf("informados", "laudo", "comentario", "{\"")) assertFalse(p, t.contains(p))
    }

    @Test fun consorcioSeparaOInformadoDaPremissaDaIa() {
        val f = consorcio()
        val valor = "Valor: ${reais(200000.0)} · Informada pelo gerente"
        val taxa = "Taxa: 16% · Não confirmada"
        val lance = "Lance em reais: ${reais(40000.0)} · Calculada pelo app"
        val ppt = powerPoint(f)
        contem(ppt, "$valor. Entrada do pedido", "$taxa. Premissa do explicador", lance, "Fundo de reserva: 2% · Não confirmada", "· Oficial. Banco Central", "Referência citada")

        val linhas = excel(f)
        assertEquals("Número|Valor|Origem|Detalhe", linhas.first())
        assertTrue("$linhas", linhas.any { it.startsWith("Valor|${reais(200000.0)}|Informada pelo gerente|Entrada do pedido") })
        assertTrue("$linhas", linhas.any { it.startsWith("Taxa|16%|Não confirmada|Premissa do explicador") })
        assertTrue(linhas.any { it.contains("|Oficial|Banco Central") })
        assertTrue("$linhas", linhas.any { it.startsWith("Lance em reais|") && it.endsWith("Entradas: valor e lance.") })
        assertTrue(linhas.any { it.contains("Referência citada") })

        val (serie, unica) = cards(f)
        for (t in listOf(serie, unica)) contem(t, "$valor. Entrada do pedido", "$taxa. Premissa do explicador", lance, "Referência citada")

        val v = video(f)
        contem(v, valor, taxa, lance, "Dado oficial não é cotação de hoje.")
        // Formato curto: sem a conta nem a explicação.
        assertFalse(v.contains("Fórmula:") || v.contains("Premissadoexplicador"))
        semCampoInterno(ppt, linhas.joinToString(), serie, unica, v)
    }

    @Test fun cenarioEscolhidoSaiComoHipoteseAlterada() {
        val f = comCenarios()
        val alterado = "Prazo: 24 meses · Hipótese alterada (simulação)"
        val v = video(f, 1)
        val (serie, unica) = cards(f, 1)
        for (t in listOf(powerPoint(f, 1), serie, unica, v)) {
            contem(t, alterado, "Valor: ${reais(50000.0)} · Informada pelo gerente")
            assertFalse(t.contains(junto(listOf("Prazo: 24 meses · Informada"))))
        }
        assertFalse(video(f).contains("Hipótesealterada"))
        // A planilha exporta o aprovado inteiro, com os cenários.
        val linhas = excel(f)
        assertTrue(linhas.any { it.startsWith("Prazo|12 meses|Informada pelo gerente") })
        assertTrue(linhas.any { it.startsWith("Cenário 2. Folga · prazo|24 meses|Não confirmada") })
        assertTrue(linhas.none { "Hipótese" in it })
    }

    @Test fun produtoSemReservaNemLance() {
        val f = ficha(dados().put("valor", 100000).put("prazo", 24).put("taxa", 2).put("reserva", 0).put("lance", 0), "Capital de giro")
        val (serie, unica) = cards(f)
        for (t in listOf(powerPoint(f), excel(f).joinToString(), serie, unica, video(f))) {
            assertTrue(t, t.contains("Calculadapeloapp") || t.contains("Calculada pelo app"))
            val limpo = junto(listOf(t))
            assertFalse(t, limpo.contains("Lance:") || limpo.contains("Lance|") || limpo.contains("Fundodereserva"))
        }
    }

    @Test fun produtoForaDoCatalogoNaoGanhaConta() {
        val f = ficha(dados().put("formula", "").put("calculo", ""), "Seguro fictício")
        val (serie, unica) = cards(f)
        for (t in listOf(powerPoint(f), excel(f).joinToString(), serie, unica, video(f))) {
            val limpo = junto(listOf(t))
            assertTrue(t, limpo.contains("Informadapelogerente"))
            assertFalse(t, limpo.contains("Calculadapeloapp") || limpo.contains("Fórmula:") || limpo.contains("Totalpago"))
        }
    }

    @Test fun textoLongoContinuaEmOutraCenaSemPerderAFonte() {
        val f = consorcio()
        val longa = f.copy(dados = JSONObject(f.dados).put("calculo", "passo fictício com conta detalhada ".repeat(20)).put("fonte", "Fonte no fim da cena").toString())
        val cenas = roteiroDoVideo(longa, null, setOf(CapituloVideo.MEMORIA)).cenas
        assertTrue(cenas.filter { it.barras.isEmpty() }.all { it.linhas.size <= LINHAS_POR_CENA })
        assertTrue(cenas.any { it.titulo == "Como calculei e fontes (continuação)" })
        assertTrue(junto(cenas.filter { it.titulo.startsWith("Como calculei") }.flatMap { it.linhas }).contains(junto(listOf("Fonte: Fonte no fim da cena"))))
        assertEquals(cenas.indices.map { it + 1 }, cenas.map { it.numero })
        assertTrue(cenas.all { it.totalCenas == cenas.size })
    }

    @Test fun imagemUnicaAindaCabeComCincoCenarios() {
        val lista = JSONArray()
        repeat(5) { i -> lista.put(cenario("Cenário fictício $i", 12 + i).put("calculo", "Parcela de R$ 4.728,00 em ${12 + i} meses, com juros de 2% ao mês sobre R$ 50.000,00")) }
        val f = comCenarios()
        val unica = montarImagemUnica(f.copy(dados = JSONObject(f.dados).put("cenarios", lista).toString()), medida)
        assertTrue("${unica.altura}", unica.altura <= IMAGEM_ALTURA_MAXIMA)
        println("altura da imagem única com 5 cenários: ${unica.altura}")
    }
}
