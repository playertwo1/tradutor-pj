package br.com.notefael.tradutorpj

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dados fictícios. Os pacotes nascem em memória, sem rede e sem macro executada. */
class DocumentosTest {
    @Test
    fun wordLeSecaoETabelaSemExecutarMacro() {
        val leitura = lerWord(docxFicticio())
        assertNull(leitura.recusa)
        val paragrafo = leitura.partes.single { it.papel == PapelParte.PARAGRAFO }
        assertEquals("Proposta", paragrafo.secao)
        assertEquals("Proposta · trecho 1", paragrafo.referencia)
        assertTrue(paragrafo.texto.contains("Padaria Exemplo"))
        val tabela = leitura.partes.single { it.papel == PapelParte.TABELA }
        assertEquals("Proposta · tabela 1", tabela.referencia)
        assertEquals("Café", tabela.tabela[0][1])
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.CONTEUDO_ATIVO })
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.VINCULO_EXTERNO && it.onde.contains("exemplo.invalid") })
        assertTrue(leitura.partes.none { it.texto.contains("MACRO_FICTICIA") || it.texto.contains("exemplo.invalid") })
        val texto = textoParaRevisao(leitura)
        assertTrue(texto.contains("Proposta · trecho 1"))
        assertTrue(texto.contains("bloqueio"))
        assertFalse(texto.contains("MACRO_FICTICIA"))
    }

    @Test
    fun planilhaDuasAbasComCabecalhoDuplicadoMoedaDataFormulaEVazio() {
        val leitura = lerPlanilha(planilhaFicticia())
        assertNull(leitura.recusa)
        assertFalse(leitura.exigeRevisao)
        assertEquals(listOf("Resumo", "Detalhe"), leitura.folhas.map { it.nome })
        assertEquals(listOf("Item", "Valor", "Valor_2"), leitura.folhas[0].cabecalhos)
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.CABECALHO_DUPLICADO && it.detalhe.contains("Valor_2") })
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.LINHA_PARCIAL && it.detalhe.contains("3") })

        val moeda = leitura.valor("Resumo!B2")
        assertEquals(OrigemCelula.ARMAZENADO, moeda.origem)
        assertEquals("R$ 1.500,50", moeda.exibicao)
        assertEquals(0, moeda.numero!!.compareTo(BigDecimal("1500.5")))
        assertTrue(moeda.moeda)

        val vazioExplicito = leitura.valor("Resumo!C2")
        assertEquals(OrigemCelula.VAZIO, vazioExplicito.origem)
        assertNull(vazioExplicito.numero)
        assertNull(vazioExplicito.exibicao)

        val zeroGuardado = leitura.valor("Resumo!B3")
        assertEquals(OrigemCelula.ARMAZENADO, zeroGuardado.origem)
        assertEquals(0, zeroGuardado.numero!!.compareTo(BigDecimal.ZERO))
        assertEquals("0", zeroGuardado.exibicao)

        val vazioAusente = leitura.valor("Resumo!C3")
        assertEquals(OrigemCelula.VAZIO, vazioAusente.origem)
        assertNull(vazioAusente.numero)

        val data = leitura.valor("Detalhe!A2")
        assertEquals("15/03/2026", data.exibicao)
        assertTrue(data.data)
        assertNull(data.numero)
        assertEquals("46096", data.armazenado)

        val semValor = leitura.valor("Detalhe!B2")
        assertEquals(OrigemCelula.FORMULA, semValor.origem)
        assertTrue(semValor.formulaSemValor)
        assertNull(semValor.numero)
        assertEquals("A2*2", semValor.formula)
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.FORMULA_SEM_VALOR && it.onde == "Detalhe!B2" })

        val externo = leitura.valor("Detalhe!C2")
        assertEquals(OrigemCelula.FORMULA, externo.origem)
        assertTrue(externo.vinculoExterno)
        assertFalse(externo.formulaSemValor)
        assertEquals(0, externo.numero!!.compareTo(BigDecimal("9")))
        assertTrue(externo.formula!!.contains("["))

        assertEquals("Oficina Modelo", leitura.valor("Detalhe!D2").exibicao)
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.CONTEUDO_ATIVO })
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.VINCULO_EXTERNO })
        val texto = textoParaRevisao(leitura)
        assertTrue(texto.contains("Resumo!B2"))
        assertFalse(texto.contains("MACRO_FICTICIA"))
        assertFalse(texto.contains("NAO_BUSCAR_EXTERNO"))
        assertNotNull(valoresAposRevisao(leitura, false))
    }

    @Test
    fun csvComDelimitadorCabecalhoDuplicadoLinhaParcialEZeroReal() {
        val csv = """
            Item;Valor;Valor;Data
            Café;R$ 1.234,56
            Pão;10,50;0;01/04/2026
            Total;=B2*2;1,00;02/04/2026
        """.trimIndent()
        val leitura = lerCsv(csv.toByteArray())
        assertNull(leitura.recusa)
        assertEquals(';', leitura.delimitador)
        assertEquals(listOf("Item", "Valor", "Valor_2", "Data"), leitura.cabecalhos)
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.CABECALHO_DUPLICADO && it.detalhe.contains("Valor_2") })
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.LINHA_PARCIAL && it.onde == "linha 2" })

        val moeda = leitura.na(2, "Valor")
        assertEquals("linha 2", moeda.referencia)
        assertEquals(0, moeda.numero!!.compareTo(BigDecimal("1234.56")))
        assertEquals("R$ 1.234,56", moeda.exibicao)
        assertTrue(moeda.moeda)

        val vazio = leitura.na(2, "Valor_2")
        assertEquals(OrigemCelula.VAZIO, vazio.origem)
        assertNull(vazio.numero)

        val zero = leitura.na(3, "Valor_2")
        assertEquals(OrigemCelula.ARMAZENADO, zero.origem)
        assertEquals(0, zero.numero!!.compareTo(BigDecimal.ZERO))
        assertEquals("linha 3", zero.referencia)

        val data = leitura.na(3, "Data")
        assertEquals("01/04/2026", data.exibicao)
        assertTrue(data.data)
        assertNull(data.numero)

        val formula = leitura.na(4, "Valor")
        assertEquals(OrigemCelula.FORMULA, formula.origem)
        assertTrue(formula.formulaSemValor)
        assertNull(formula.numero)
        assertEquals("=B2*2", formula.formula)
        assertTrue(textoParaRevisao(leitura).contains("linha 2"))
    }

    @Test
    fun csvSeparadoPorVirgula() {
        val csv = """
            Item,Nota
            "Padaria Exemplo","forno, novo"
        """.trimIndent()
        val leitura = lerCsv(csv.toByteArray())
        assertEquals(',', leitura.delimitador)
        assertEquals("Padaria Exemplo", leitura.na(2, "Item").exibicao)
        assertEquals("forno, novo", leitura.na(2, "Nota").exibicao)
        assertEquals("linha 2", leitura.na(2, "Nota").referencia)
    }

    @Test
    fun documentoProtegidoOuCriptografadoNaoEntregaConteudo() {
        val xlsx = lerDocumento("proposta.xlsx", zip("EncryptionInfo" to "SENHA_FICTICIA", "EncryptedPackage" to "blob"))
        val docx = lerDocumento("proposta.docx", zip("EncryptionInfo" to "SENHA_FICTICIA", "EncryptedPackage" to "blob"))
        val ole = lerPlanilha(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(), 1, 2, 3, 4))
        val antigo = lerDocumento("legado.xls", byteArrayOf(1, 2, 3))
        assertEquals(RecusaDocumento.PROTEGIDO, (xlsx as LeituraDocumento.Recusado).recusa)
        assertTrue(xlsx.recusa.mensagem.contains("criptografado"))
        assertEquals(RecusaDocumento.PROTEGIDO, (docx as LeituraDocumento.Recusado).recusa)
        assertEquals(RecusaDocumento.PROTEGIDO, ole.recusa)
        assertTrue(ole.folhas.isEmpty())
        assertNull(valoresAposRevisao(ole, true))
        assertFalse(textoParaRevisao(ole).contains("SENHA_FICTICIA"))
        assertEquals(RecusaDocumento.EXTENSAO, (antigo as LeituraDocumento.Recusado).recusa)
    }

    @Test
    fun abaComFalhaNaoLiberaDadosParciaisSemRevisao() {
        val leitura = lerPlanilha(planilhaComAbaQuebrada())
        assertNull(leitura.recusa)
        assertTrue(leitura.exigeRevisao)
        val boa = leitura.folhas.single { it.nome == "Resumo" }
        val ruim = leitura.folhas.single { it.nome == "Quebrada" }
        assertNull(boa.falha)
        assertEquals("Padaria Exemplo", boa.valores.single { it.referencia == "Resumo!A1" }.exibicao)
        assertNotNull(ruim.falha)
        assertTrue(ruim.falha!!.contains("descartados"))
        assertTrue(ruim.valores.isEmpty())
        assertTrue(leitura.alertas.any { it.codigo == CodigoAlerta.ABA_COM_FALHA && it.onde == "Quebrada" })
        assertNull(valoresAposRevisao(leitura, false))
        val liberado = valoresAposRevisao(leitura, true)
        assertNotNull(liberado)
        assertTrue(liberado!!.any { it.referencia == "Resumo!A1" })
        assertTrue(liberado.none { it.aba == "Quebrada" })
        assertFalse(textoParaRevisao(leitura).contains("QUEBRA_PARCIAL"))
    }

    @Test
    fun xmlExternoEZipInseguroSaoRecusados() {
        val xxe = lerWord(
            zip(
                "word/document.xml" to """
            <?xml version="1.0"?>
            <!DOCTYPE foo [<!ENTITY xxe "ENTIDADE_EXTERNA_FICTICIA">]>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body>
            </w:document>
                """.trimIndent()
            )
        )
        assertEquals(RecusaDocumento.XML, xxe.recusa)
        assertTrue(xxe.partes.isEmpty())
        assertFalse(textoParaRevisao(xxe).contains("ENTIDADE_EXTERNA_FICTICIA"))

        val travessia = lerWord(zip("../segredo.xml" to "<a/>"))
        assertEquals(RecusaDocumento.ZIP, travessia.recusa)

        val muitas = lerWord(
            zip("a.xml" to "1", "b.xml" to "2", "c.xml" to "3"),
            LimitesDocumento(entradasZipMaximas = 2)
        )
        assertEquals(RecusaDocumento.ZIP, muitas.recusa)

        val bomba = lerWord(
            zip("word/document.xml" to "x".repeat(80)),
            LimitesDocumento(descompactadoMaximoBytes = 40)
        )
        assertEquals(RecusaDocumento.ZIP, bomba.recusa)
        assertEquals(RecusaDocumento.VAZIO, (lerDocumento("vazio.docx", byteArrayOf()) as LeituraDocumento.Recusado).recusa)
    }

    private fun LeituraPlanilha.valor(ref: String) = folhas.flatMap { it.valores }.single { it.referencia == ref }

    private fun LeituraCsv.na(linha: Int, cabecalho: String) = valores.single { it.linhaCsv == linha && it.cabecalho == cabecalho }

    private fun utf(texto: String) = texto.trimIndent().toByteArray(Charsets.UTF_8)

    private fun zip(vararg itens: Pair<String, String>): ByteArray = zipBytes(itens.map { it.first to utf(it.second) })

    private fun zipBytes(itens: List<Pair<String, ByteArray>>): ByteArray {
        val saida = ByteArrayOutputStream()
        ZipOutputStream(saida).use { zip ->
            for ((nome, dados) in itens) {
                zip.putNextEntry(ZipEntry(nome))
                zip.write(dados)
                zip.closeEntry()
            }
        }
        return saida.toByteArray()
    }

    private fun docxFicticio(): ByteArray = zipBytes(
        listOf(
            "word/document.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Proposta</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:t>Padaria Exemplo pede capital de giro fictício.</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Item</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Café</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Valor</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>R$ 1.500,00</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """
            ),
            "word/_rels/document.xml.rels" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="https://exemplo.invalid/padaria" TargetMode="External"/>
            </Relationships>
        """
            ),
            "word/vbaProject.bin" to "MACRO_FICTICIA".toByteArray()
        )
    )

    private fun estilos(): ByteArray = utf(
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
          <numFmts count="1">
            <numFmt numFmtId="164" formatCode="R$ #,##0.00"/>
          </numFmts>
          <cellXfs count="3">
            <xf numFmtId="0"/>
            <xf numFmtId="14"/>
            <xf numFmtId="164"/>
          </cellXfs>
        </styleSheet>
    """
    )

    private fun planilhaFicticia(): ByteArray = zipBytes(
        listOf(
            "xl/workbook.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Resumo" sheetId="1" r:id="rId1"/>
                <sheet name="Detalhe" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>
        """
            ),
            "xl/_rels/workbook.xml.rels" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
              <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/externalLink" Target="externalLinks/externalLink1.xml"/>
            </Relationships>
        """
            ),
            "xl/styles.xml" to estilos(),
            "xl/sharedStrings.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>Oficina Modelo</t></si>
            </sst>
        """
            ),
            "xl/worksheets/sheet1.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>Item</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>Valor</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>Valor</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="inlineStr"><is><t>Café</t></is></c>
                  <c r="B2" s="2"><v>1500.5</v></c>
                  <c r="C2"/>
                </row>
                <row r="3">
                  <c r="A3" t="inlineStr"><is><t>Pão</t></is></c>
                  <c r="B3"><v>0</v></c>
                </row>
              </sheetData>
            </worksheet>
        """
            ),
            "xl/worksheets/sheet2.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>Data</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>Calculo</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>Externo</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>Origem</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" s="1"><v>46096</v></c>
                  <c r="B2"><f>A2*2</f></c>
                  <c r="C2"><f>[1]Outra!A1</f><v>9</v></c>
                  <c r="D2" t="s"><v>0</v></c>
                </row>
              </sheetData>
            </worksheet>
        """
            ),
            "xl/externalLinks/externalLink1.xml" to "NAO_BUSCAR_EXTERNO".toByteArray(),
            "xl/vbaProject.bin" to "MACRO_FICTICIA".toByteArray()
        )
    )

    private fun planilhaComAbaQuebrada(): ByteArray = zipBytes(
        listOf(
            "xl/workbook.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Resumo" sheetId="1" r:id="rId1"/>
                <sheet name="Quebrada" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>
        """
            ),
            "xl/_rels/workbook.xml.rels" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>
        """
            ),
            "xl/worksheets/sheet1.xml" to utf(
                """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t>Padaria Exemplo</t></is></c></row>
              </sheetData>
            </worksheet>
        """
            ),
            "xl/worksheets/sheet2.xml" to "<<QUEBRA_PARCIAL".toByteArray()
        )
    )
}
