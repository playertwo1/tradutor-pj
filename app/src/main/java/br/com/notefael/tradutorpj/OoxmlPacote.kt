package br.com.notefael.tradutorpj

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val XML_DECLARACAO = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
internal const val OOXML_NS_PACOTE = "http://schemas.openxmlformats.org/package/2006"
internal const val OOXML_NS_RELACOES = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

/** Remove o que o XML 1.0 não aceita e escapa caracteres especiais. */
internal fun escaparXml(s: String): String {
    val sb = StringBuilder()
    s.codePoints().forEach { c ->
        when {
            c == '&'.code -> sb.append("&amp;")
            c == '<'.code -> sb.append("&lt;")
            c == '>'.code -> sb.append("&gt;")
            c == '"'.code -> sb.append("&quot;")
            c == '\t'.code || c == '\n'.code -> sb.appendCodePoint(c)
            c < 0x20 || c in 0xD800..0xDFFF || c == 0xFFFE || c == 0xFFFF -> Unit
            else -> sb.appendCodePoint(c)
        }
    }
    return sb.toString()
}

/** Monta o XML `<Relationships>` com identificadores sequenciais `rId1`, `rId2`, ... */
internal fun ooxmlRelacoes(alvos: List<Pair<String, String>>): String = "$XML_DECLARACAO<Relationships xmlns=\"$OOXML_NS_PACOTE/relationships\">" +
    alvos.mapIndexed { i, (tipo, alvo) ->
        "<Relationship Id=\"rId${i + 1}\" Type=\"$OOXML_NS_RELACOES/$tipo\" Target=\"$alvo\"/>"
    }.joinToString("") +
    "</Relationships>"

/** Sobrecarga de conveniência de [ooxmlRelacoes] para pares passados diretamente. */
internal fun ooxmlRelacoes(vararg alvos: Pair<String, String>): String = ooxmlRelacoes(alvos.asList())

/** Empacota entradas de texto UTF-8 em um arquivo ZIP, preservando a ordem de gravação. */
internal fun empacotarZipUtf8(escrever: (gravar: (nome: String, conteudo: String) -> Unit) -> Unit): ByteArray {
    val saida = ByteArrayOutputStream()
    ZipOutputStream(saida).use { zip ->
        escrever { nome, conteudo ->
            zip.putNextEntry(ZipEntry(nome))
            zip.write(conteudo.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }
    return saida.toByteArray()
}
