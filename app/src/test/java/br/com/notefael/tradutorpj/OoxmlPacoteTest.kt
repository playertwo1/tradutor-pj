package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class OoxmlPacoteTest {

    @Test
    fun `escaparXml escapa caracteres especiais e preserva acentos e quebras permitidas`() {
        assertEquals(
            "R&amp;D &lt;tag attr=&quot;1&quot;&gt;'ok'\t\nção",
            escaparXml("R&D <tag attr=\"1\">'ok'\t\nção")
        )
        assertEquals("", escaparXml(""))
    }

    @Test
    fun `escaparXml remove controles invalidos substitutos isolados e nao caracteres mantendo emoji`() {
        val entrada = "A\rB\u0000\u0001\u000B\u000C\u001FC\uD800D\uDFFFE\uFFFE\uFFFFF😀🚀"
        assertEquals("ABCDEF😀🚀", escaparXml(entrada))
    }

    @Test
    fun `ooxmlRelacoes monta XML com rId sequencial e namespaces OOXML`() {
        val xmlUnico = ooxmlRelacoes("officeDocument" to "xl/workbook.xml")
        assertEquals(
            "$XML_DECLARACAO<Relationships xmlns=\"$OOXML_NS_PACOTE/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"$OOXML_NS_RELACOES/officeDocument\" Target=\"xl/workbook.xml\"/>" +
                "</Relationships>",
            xmlUnico
        )

        val alvos = listOf(
            "worksheet" to "worksheets/sheet1.xml",
            "worksheet" to "worksheets/sheet2.xml",
            "styles" to "styles.xml"
        )
        val xmlLista = ooxmlRelacoes(alvos)
        assertEquals(ooxmlRelacoes(*alvos.toTypedArray()), xmlLista)

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlLista.byteInputStream()).documentElement
        assertEquals("Relationships", doc.tagName)
        assertEquals("$OOXML_NS_PACOTE/relationships", doc.getAttribute("xmlns"))
        val itens = doc.getElementsByTagName("Relationship")
        assertEquals(3, itens.length)
        assertEquals("rId1", itens.item(0).attributes.getNamedItem("Id").nodeValue)
        assertEquals("$OOXML_NS_RELACOES/worksheet", itens.item(0).attributes.getNamedItem("Type").nodeValue)
        assertEquals("worksheets/sheet1.xml", itens.item(0).attributes.getNamedItem("Target").nodeValue)
        assertEquals("rId2", itens.item(1).attributes.getNamedItem("Id").nodeValue)
        assertEquals("rId3", itens.item(2).attributes.getNamedItem("Id").nodeValue)
        assertEquals("styles.xml", itens.item(2).attributes.getNamedItem("Target").nodeValue)
    }

    @Test
    fun `ooxmlRelacoes vazio gera elemento Relationships bem formado`() {
        assertEquals(
            "$XML_DECLARACAO<Relationships xmlns=\"$OOXML_NS_PACOTE/relationships\"></Relationships>",
            ooxmlRelacoes(emptyList())
        )
    }

    @Test
    fun `empacotarZipUtf8 preserva ordem das entradas e codificacao UTF-8`() {
        val bytes = empacotarZipUtf8 { gravar ->
            gravar("[Content_Types].xml", "$XML_DECLARACAO<Types/>")
            gravar("_rels/.rels", ooxmlRelacoes("officeDocument" to "xl/workbook.xml"))
            gravar("xl/nota.txt", "Consórcio R$ 100.000,00 🚀")
        }

        val lidas = mutableListOf<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entrada = zip.nextEntry ?: break
                lidas += entrada.name to zip.readBytes().toString(Charsets.UTF_8)
            }
        }

        assertEquals(
            listOf(
                "[Content_Types].xml" to "$XML_DECLARACAO<Types/>",
                "_rels/.rels" to ooxmlRelacoes("officeDocument" to "xl/workbook.xml"),
                "xl/nota.txt" to "Consórcio R$ 100.000,00 🚀"
            ),
            lidas
        )
    }

    @Test
    fun `empacotarZipUtf8 sem entradas gera arquivo ZIP valido e vazio`() {
        val bytes = empacotarZipUtf8 { }
        val nomes = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entrada = zip.nextEntry ?: break
                nomes += entrada.name
            }
        }
        assertEquals(emptyList<String>(), nomes)
    }
}
