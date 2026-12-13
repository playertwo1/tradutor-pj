package br.com.notefael.tradutorpj

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Word e planilha (M32, H8, D9). Lógica pura: não envia, não chama a IA e não abre vínculo externo.
 * O texto extraído ainda passa pelo bloqueio no aparelho antes de qualquer saída.
 * DOCX e XLSX são lidos como ZIP + XML. Macro, OLE e objeto ativo são só sinalizados.
 *
 * Parser: DocumentBuilder com DOCTYPE e entidades externas desligados (XXE).
 * XmlPullParser fica no runtime Android e quebraria o teste JVM; as mesmas travas valem aqui.
 * shortcut: sem razão compactado/descompactado quando o ZIP não informa o tamanho; o teto de bytes descompactados segura a bomba.
 * shortcut: tabela aninhada dentro da célula não vira grade própria.
 */
class LimitesDocumento(
    val tamanhoMaximoBytes: Long = TAMANHO_MAXIMO_BYTES,
    val celulasMaximas: Int = CELULAS_MAXIMAS,
    val linhasMaximas: Int = LINHAS_MAXIMAS,
    val entradasZipMaximas: Int = ENTRADAS_ZIP_MAXIMAS,
    val descompactadoMaximoBytes: Long = DESCOMPACTADO_MAXIMO_BYTES
) {
    init {
        require(
            tamanhoMaximoBytes > 0 && celulasMaximas > 0 && linhasMaximas > 0 &&
                entradasZipMaximas > 0 && descompactadoMaximoBytes > 0
        ) { "Limites inválidos" }
    }

    companion object {
        const val EXTENSAO_DOCX = "docx"
        const val EXTENSAO_XLSX = "xlsx"
        const val EXTENSAO_CSV = "csv"
        val EXTENSOES = setOf(EXTENSAO_DOCX, EXTENSAO_XLSX, EXTENSAO_CSV)

        /** Alinhado ao teto por arquivo de [LimitesAnexo]. */
        const val TAMANHO_MAXIMO_BYTES = 10L * 1024 * 1024
        const val CELULAS_MAXIMAS = 20_000
        const val LINHAS_MAXIMAS = 10_000
        const val ENTRADAS_ZIP_MAXIMAS = 512
        const val DESCOMPACTADO_MAXIMO_BYTES = 32L * 1024 * 1024
        val PADRAO = LimitesDocumento()
    }
}

enum class RecusaDocumento(val mensagem: String) {
    EXTENSAO("Extensão não aceita. Use docx, xlsx ou csv."),
    TAMANHO("Arquivo acima do tamanho máximo aceito."),
    VAZIO("Arquivo vazio."),
    PROTEGIDO("Documento protegido ou criptografado. O conteúdo não foi lido."),
    ZIP("Pacote compactado inválido, grande demais ou com caminho inseguro."),
    XML("XML do documento foi recusado."),
    CODIFICACAO("Codificação do CSV não é suportada."),
    LIMITE("O arquivo passa do número máximo de linhas ou células.")
}

object CodigoAlerta {
    const val CABECALHO_DUPLICADO = "CABECALHO_DUPLICADO"
    const val LINHA_PARCIAL = "LINHA_PARCIAL"
    const val FORMULA_SEM_VALOR = "FORMULA_SEM_VALOR"
    const val VINCULO_EXTERNO = "VINCULO_EXTERNO"
    const val CONTEUDO_ATIVO = "CONTEUDO_ATIVO"
    const val ABA_COM_FALHA = "ABA_COM_FALHA"
}

data class AlertaDocumento(val codigo: String, val onde: String, val detalhe: String)

enum class PapelParte { PARAGRAFO, TABELA }

data class ParteWord(
    val secao: String,
    val referencia: String,
    val papel: PapelParte,
    val texto: String,
    val tabela: List<List<String>> = emptyList()
) {
    override fun toString() = "ParteWord($referencia, $papel)"
}

enum class OrigemCelula { ARMAZENADO, FORMULA, VAZIO }

data class ValorCelula(
    val referencia: String,
    val aba: String,
    val celula: String,
    val linhaCsv: Int?,
    val cabecalho: String?,
    val origem: OrigemCelula,
    /** O que o arquivo guardou. Nulo quando a célula veio vazia ou a fórmula não tem valor cacheado. */
    val armazenado: String?,
    /** Data dd/MM/aaaa, moeda ou número com vírgula. Nulo quando vazio ou fórmula sem valor. */
    val exibicao: String?,
    /** Quantidade. Nulo em vazio, texto, data e fórmula sem valor. Zero só quando o arquivo guardou zero. */
    val numero: BigDecimal?,
    val formula: String?,
    val formulaSemValor: Boolean,
    val vinculoExterno: Boolean,
    val moeda: Boolean,
    val data: Boolean
) {
    override fun toString() = "ValorCelula($referencia, $origem)"
}

data class FolhaPlanilha(
    val nome: String,
    val cabecalhos: List<String>,
    val valores: List<ValorCelula>,
    val falha: String? = null
) {
    override fun toString() = "FolhaPlanilha($nome, falha=$falha, valores=${valores.size})"
}

data class LeituraWord(
    val partes: List<ParteWord>,
    val alertas: List<AlertaDocumento>,
    val recusa: RecusaDocumento? = null
) {
    override fun toString() = "LeituraWord(partes=${partes.size}, recusa=$recusa)"
}

data class LeituraPlanilha(
    val folhas: List<FolhaPlanilha>,
    val alertas: List<AlertaDocumento>,
    val recusa: RecusaDocumento? = null
) {
    /** Verdadeiro quando uma aba falhou ou o arquivo foi recusado. Fórmula sem valor só gera alerta. */
    val exigeRevisao: Boolean = recusa != null || folhas.any { it.falha != null }

    override fun toString() = "LeituraPlanilha(folhas=${folhas.size}, exigeRevisao=$exigeRevisao, recusa=$recusa)"
}

data class LeituraCsv(
    val delimitador: Char,
    val cabecalhos: List<String>,
    val valores: List<ValorCelula>,
    val alertas: List<AlertaDocumento>,
    val recusa: RecusaDocumento? = null
) {
    override fun toString() = "LeituraCsv(valores=${valores.size}, recusa=$recusa)"
}

sealed class LeituraDocumento {
    data class Word(val leitura: LeituraWord) : LeituraDocumento()
    data class Planilha(val leitura: LeituraPlanilha) : LeituraDocumento()
    data class Csv(val leitura: LeituraCsv) : LeituraDocumento()
    data class Recusado(val recusa: RecusaDocumento) : LeituraDocumento()
}

fun extensaoAceita(nome: String): Boolean =
    nome.substringAfterLast('.', "").lowercase() in LimitesDocumento.EXTENSOES

/** Escolhe docx, xlsx ou csv pelo nome. Não envia o conteúdo. */
fun lerDocumento(
    nome: String,
    bytes: ByteArray,
    limites: LimitesDocumento = LimitesDocumento.PADRAO
): LeituraDocumento {
    if (bytes.isEmpty()) return LeituraDocumento.Recusado(RecusaDocumento.VAZIO)
    if (bytes.size.toLong() > limites.tamanhoMaximoBytes) return LeituraDocumento.Recusado(RecusaDocumento.TAMANHO)
    return when (nome.substringAfterLast('.', "").lowercase()) {
        LimitesDocumento.EXTENSAO_DOCX -> {
            val leitura = lerWord(bytes, limites)
            if (leitura.recusa != null) LeituraDocumento.Recusado(leitura.recusa) else LeituraDocumento.Word(leitura)
        }
        LimitesDocumento.EXTENSAO_XLSX -> {
            val leitura = lerPlanilha(bytes, limites)
            if (leitura.recusa != null) LeituraDocumento.Recusado(leitura.recusa) else LeituraDocumento.Planilha(leitura)
        }
        LimitesDocumento.EXTENSAO_CSV -> {
            val leitura = lerCsv(bytes, limites)
            if (leitura.recusa != null) LeituraDocumento.Recusado(leitura.recusa) else LeituraDocumento.Csv(leitura)
        }
        else -> LeituraDocumento.Recusado(RecusaDocumento.EXTENSAO)
    }
}

fun lerWord(bytes: ByteArray, limites: LimitesDocumento = LimitesDocumento.PADRAO): LeituraWord {
    if (bytes.isEmpty()) return LeituraWord(emptyList(), emptyList(), RecusaDocumento.VAZIO)
    return try {
        val pacote = abrirPacote(bytes, limites)
        val documento = pacote.arquivos["word/document.xml"]
            ?: return LeituraWord(emptyList(), emptyList(), RecusaDocumento.XML)
        val ajustes = pacote.arquivos["word/settings.xml"]
        if (ajustes != null && tem(xml(ajustes).documentElement, "documentProtection")) {
            return LeituraWord(emptyList(), emptyList(), RecusaDocumento.PROTEGIDO)
        }
        val alertas = alertasDoPacote(pacote)
        val partes = extrairWord(xml(documento))
        LeituraWord(partes, alertas, null)
    } catch (e: RecusaException) {
        LeituraWord(emptyList(), emptyList(), e.recusa)
    } catch (e: Exception) {
        LeituraWord(emptyList(), emptyList(), RecusaDocumento.XML)
    }
}

fun lerPlanilha(bytes: ByteArray, limites: LimitesDocumento = LimitesDocumento.PADRAO): LeituraPlanilha {
    if (bytes.isEmpty()) return planilhaRecusada(RecusaDocumento.VAZIO)
    return try {
        val pacote = abrirPacote(bytes, limites)
        val livro = pacote.arquivos["xl/workbook.xml"] ?: return planilhaRecusada(RecusaDocumento.XML)
        val docLivro = xml(livro)
        if (tem(docLivro.documentElement, "workbookProtection")) return planilhaRecusada(RecusaDocumento.PROTEGIDO)
        val rels = pacote.arquivos["xl/_rels/workbook.xml.rels"] ?: return planilhaRecusada(RecusaDocumento.XML)
        val estilos = pacote.arquivos["xl/styles.xml"]?.let { formatos(xml(it)) }.orEmpty()
        val textos = pacote.arquivos["xl/sharedstrings.xml"]?.let { textosCompartilhados(xml(it)) }.orEmpty()
        val metas = listarFolhas(docLivro, xml(rels))
        if (metas.isEmpty()) return planilhaRecusada(RecusaDocumento.XML)
        val alertas = alertasDoPacote(pacote).toMutableList()
        val folhas = mutableListOf<FolhaPlanilha>()
        val contagem = Contagem()
        var estourou = false
        for (meta in metas) {
            if (estourou) {
                val msg = "A aba ${meta.nome} não foi lida: limite de células ou linhas do documento."
                folhas += FolhaPlanilha(meta.nome, emptyList(), emptyList(), msg)
                alertas += AlertaDocumento(CodigoAlerta.ABA_COM_FALHA, meta.nome, msg)
                continue
            }
            val folha = lerFolha(meta, pacote.arquivos, estilos, textos, limites, contagem, alertas)
            if (folha.falha != null) {
                alertas += AlertaDocumento(CodigoAlerta.ABA_COM_FALHA, meta.nome, folha.falha)
                if ("limite" in folha.falha) estourou = true
            }
            folhas += folha
        }
        LeituraPlanilha(folhas, alertas, null)
    } catch (e: RecusaException) {
        planilhaRecusada(e.recusa)
    } catch (e: Exception) {
        planilhaRecusada(RecusaDocumento.XML)
    }
}

fun lerCsv(bytes: ByteArray, limites: LimitesDocumento = LimitesDocumento.PADRAO): LeituraCsv {
    if (bytes.isEmpty()) return csvRecusado(RecusaDocumento.VAZIO)
    if (bytes.size.toLong() > limites.tamanhoMaximoBytes) return csvRecusado(RecusaDocumento.TAMANHO)
    if (ole(bytes)) return csvRecusado(RecusaDocumento.PROTEGIDO)
    if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
        return csvRecusado(RecusaDocumento.ZIP)
    }
    val texto = try {
        decodificar(bytes)
    } catch (e: Exception) {
        return csvRecusado(RecusaDocumento.CODIFICACAO)
    }
    val delim = detectarDelimitador(texto)
    val registros = registrosCsv(texto, delim)
    if (registros.size > limites.linhasMaximas) return csvRecusado(RecusaDocumento.LIMITE)
    if (registros.isEmpty()) return LeituraCsv(delim, emptyList(), emptyList(), emptyList(), null)
    val largura = registros.maxOf { it.campos.size }
    if (registros.sumOf { it.campos.size.coerceAtLeast(largura) } > limites.celulasMaximas) {
        return csvRecusado(RecusaDocumento.LIMITE)
    }
    val (cabecalhos, alertasCab) = desduplicar(
        (0 until largura).map { registros.first().campos.getOrElse(it) { "" } },
        "csv"
    )
    val alertas = alertasCab.toMutableList()
    val valores = mutableListOf<ValorCelula>()
    val colunasDoCabecalho = registros.first().campos.size
    for ((indice, registro) in registros.withIndex()) {
        if (indice > 0 && registro.campos.size < colunasDoCabecalho) {
            alertas += AlertaDocumento(
                CodigoAlerta.LINHA_PARCIAL,
                "linha ${registro.linha}",
                "Linha ${registro.linha} incompleta. Células ausentes ficam vazias e não viram zero."
            )
        }
        for (col in 0 until largura) {
            val bruto = registro.campos.getOrNull(col)?.trim().orEmpty()
            val cabecalho = cabecalhos[col]
            val letra = letraColuna(col + 1)
            val base = valorCsv(bruto, cabecalho, letra, registro.linha)
            if (base.formulaSemValor) {
                alertas += AlertaDocumento(
                    CodigoAlerta.FORMULA_SEM_VALOR,
                    base.referencia,
                    "Fórmula sem valor reproduzido. Não foi calculada."
                )
            }
            valores += base
        }
    }
    return LeituraCsv(delim, cabecalhos, valores, alertas, null)
}

/**
 * Nulo enquanto alguma aba tiver falha e [revisado] for falso: nada segue sem a pessoa ver o buraco.
 * Com revisão, devolve só as abas íntegras. Arquivo recusado não devolve valor.
 * Não envia. O bloqueio D9 continua obrigatório antes de qualquer saída.
 */
fun valoresAposRevisao(leitura: LeituraPlanilha, revisado: Boolean): List<ValorCelula>? {
    if (leitura.recusa != null) return null
    if (leitura.exigeRevisao && !revisado) return null
    return leitura.folhas.filter { it.falha == null }.flatMap { it.valores }
}

/** Texto da tela de revisão, com a referência de cada trecho. Não envia. */
fun textoParaRevisao(leitura: LeituraWord): String = buildString {
    appendLine("Revisão local. O texto ainda passa pelo bloqueio antes de qualquer envio.")
    val recusa = leitura.recusa
    if (recusa != null) {
        append(recusa.mensagem)
        return@buildString
    }
    for (parte in leitura.partes) {
        append(parte.referencia)
        append(": ")
        appendLine(parte.texto)
    }
    acrescentarAlertas(leitura.alertas)
}

/** Texto da tela de revisão, com aba e célula. Não envia. */
fun textoParaRevisao(leitura: LeituraPlanilha): String = buildString {
    appendLine("Revisão local. O texto ainda passa pelo bloqueio antes de qualquer envio.")
    val recusa = leitura.recusa
    if (recusa != null) {
        append(recusa.mensagem)
        return@buildString
    }
    if (leitura.exigeRevisao) {
        appendLine("Revisão obrigatória: uma aba falhou e os dados parciais não seguem sem confirmação.")
    }
    for (folha in leitura.folhas) {
        if (folha.falha != null) {
            appendLine("${folha.nome}: ${folha.falha}")
            continue
        }
        for (valor in folha.valores) {
            append(valor.referencia)
            append(": ")
            appendLine(textoDaCelula(valor))
        }
    }
    acrescentarAlertas(leitura.alertas)
}

/** Texto da tela de revisão, com a linha do CSV. Não envia. */
fun textoParaRevisao(leitura: LeituraCsv): String = buildString {
    appendLine("Revisão local. O texto ainda passa pelo bloqueio antes de qualquer envio.")
    val recusa = leitura.recusa
    if (recusa != null) {
        append(recusa.mensagem)
        return@buildString
    }
    for (valor in leitura.valores) {
        append(valor.referencia)
        if (valor.cabecalho != null) {
            append(" · ")
            append(valor.cabecalho)
        }
        append(": ")
        appendLine(textoDaCelula(valor))
    }
    acrescentarAlertas(leitura.alertas)
}

private fun StringBuilder.acrescentarAlertas(alertas: List<AlertaDocumento>) {
    for (alerta in alertas) {
        append("Aviso ")
        append(alerta.codigo)
        append(" (")
        append(alerta.onde)
        append("): ")
        appendLine(alerta.detalhe)
    }
}

private fun textoDaCelula(valor: ValorCelula): String = when {
    valor.origem == OrigemCelula.VAZIO -> "(vazio)"
    valor.formulaSemValor -> "fórmula sem valor: ${valor.formula.orEmpty()}"
    valor.exibicao != null -> valor.exibicao
    else -> ""
}

private class RecusaException(val recusa: RecusaDocumento) : Exception()
private class PlanilhaInvalida : Exception()
private class LimiteAtingido : Exception()
private class Contagem(var linhas: Int = 0, var celulas: Int = 0)

private data class PacoteAberto(val arquivos: Map<String, ByteArray>, val ativos: List<String>)
private data class MetaFolha(val nome: String, val caminho: String?, val grade: Boolean)
private data class RegistroCsv(val linha: Int, val campos: List<String>)
private data class FormatoCelula(val data: Boolean, val moeda: Boolean)

private data class Bruta(
    val linha: Int,
    val coluna: Int,
    val ref: String,
    val origem: OrigemCelula,
    val armazenado: String?,
    val exibicao: String?,
    val numero: BigDecimal?,
    val formula: String?,
    val formulaSemValor: Boolean,
    val vinculoExterno: Boolean,
    val moeda: Boolean,
    val data: Boolean
)

private fun planilhaRecusada(recusa: RecusaDocumento) = LeituraPlanilha(emptyList(), emptyList(), recusa)
private fun csvRecusado(recusa: RecusaDocumento) = LeituraCsv(';', emptyList(), emptyList(), emptyList(), recusa)

private fun abrirPacote(bytes: ByteArray, limites: LimitesDocumento): PacoteAberto {
    if (bytes.size.toLong() > limites.tamanhoMaximoBytes) throw RecusaException(RecusaDocumento.TAMANHO)
    if (ole(bytes)) throw RecusaException(RecusaDocumento.PROTEGIDO)
    val arquivos = linkedMapOf<String, ByteArray>()
    val ativos = mutableListOf<String>()
    var entradas = 0
    var total = 0L
    try {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                entradas++
                if (entradas > limites.entradasZipMaximas) throw RecusaException(RecusaDocumento.ZIP)
                val nome = entry.name.replace('\\', '/').trimStart('/')
                if (nome.isBlank() || nome.split('/').any { it == ".." }) throw RecusaException(RecusaDocumento.ZIP)
                val buffer = ByteArrayOutputStream()
                val bloco = ByteArray(8 * 1024)
                var lido = 0L
                while (true) {
                    val n = zip.read(bloco)
                    if (n < 0) break
                    lido += n
                    total += n
                    if (lido > limites.descompactadoMaximoBytes || total > limites.descompactadoMaximoBytes) {
                        throw RecusaException(RecusaDocumento.ZIP)
                    }
                    buffer.write(bloco, 0, n)
                }
                if (ehAtivo(nome)) ativos += nome else arquivos[nome.lowercase()] = buffer.toByteArray()
            }
        }
    } catch (e: RecusaException) {
        throw e
    } catch (e: Exception) {
        throw RecusaException(RecusaDocumento.ZIP)
    }
    if (entradas == 0) throw RecusaException(RecusaDocumento.ZIP)
    val nomes = arquivos.keys + ativos
    if (nomes.any { it.substringAfterLast('/').equals("encryptedpackage", true) || it.substringAfterLast('/').equals("encryptioninfo", true) }) {
        throw RecusaException(RecusaDocumento.PROTEGIDO)
    }
    return PacoteAberto(arquivos, ativos)
}

private fun ole(bytes: ByteArray): Boolean =
    bytes.size >= 4 &&
        bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
        bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()

private fun ehAtivo(nome: String): Boolean {
    val n = nome.lowercase()
    return n.endsWith("vbaproject.bin") || n.endsWith("vbadata.xml") ||
        "/embeddings/" in "/$n" || "oleobject" in n || "activex" in n
}

private fun alertasDoPacote(pacote: PacoteAberto): List<AlertaDocumento> {
    val alertas = mutableListOf<AlertaDocumento>()
    for (ativo in pacote.ativos) {
        alertas += AlertaDocumento(CodigoAlerta.CONTEUDO_ATIVO, ativo, "Conteúdo ativo ignorado. Nada foi executado.")
    }
    for (nome in pacote.arquivos.keys) {
        if ("/externallinks/" in "/$nome") {
            alertas += AlertaDocumento(CodigoAlerta.VINCULO_EXTERNO, nome, "Vínculo externo não foi seguido.")
        }
    }
    for (url in vinculosExternos(pacote.arquivos)) {
        alertas += AlertaDocumento(CodigoAlerta.VINCULO_EXTERNO, url, "Vínculo externo não foi seguido.")
    }
    return alertas
}

private fun vinculosExternos(arquivos: Map<String, ByteArray>): List<String> {
    val urls = mutableListOf<String>()
    for ((nome, bytes) in arquivos) {
        if (!nome.endsWith(".rels")) continue
        val doc = xml(bytes)
        for (rel in filhos(doc.documentElement, "Relationship")) {
            val modo = attr(rel, "TargetMode")
            val tipo = attr(rel, "Type")
            val alvo = attr(rel, "Target")
            if (alvo.isBlank()) continue
            if (modo.equals("External", true) || "externallink" in tipo.lowercase()) urls += alvo
        }
    }
    return urls.distinct()
}

private fun xml(bytes: ByteArray): Document {
    val f = DocumentBuilderFactory.newInstance()
    f.isNamespaceAware = true
    f.isExpandEntityReferences = false
    try {
        f.isXIncludeAware = false
    } catch (e: UnsupportedOperationException) {
        // Algumas VMs não expõem XInclude. O DOCTYPE continua proibido abaixo.
    }
    val recursos = listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
        XMLConstants.FEATURE_SECURE_PROCESSING to true
    )
    for ((chave, valor) in recursos) {
        try {
            f.setFeature(chave, valor)
        } catch (e: Exception) {
            val essencial = chave.endsWith("disallow-doctype-decl") ||
                "external-general-entities" in chave || "external-parameter-entities" in chave
            if (essencial) throw RecusaException(RecusaDocumento.XML)
        }
    }
    try {
        // Constantes JAXP ausentes no stub do Android. O JDK honra; o Android cai no catch.
        f.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
        f.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
    } catch (e: Exception) {
        // O runtime Android nem sempre aceita estes atributos. As features acima seguem ligadas.
    }
    val builder = f.newDocumentBuilder()
    builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
    return builder.parse(ByteArrayInputStream(bytes))
}

private fun filhos(pai: Node): List<Element> {
    val lista = pai.childNodes
    val saida = ArrayList<Element>(lista.length)
    for (i in 0 until lista.length) {
        val n = lista.item(i)
        if (n is Element) saida += n
    }
    return saida
}

private fun filhos(pai: Node, local: String): List<Element> = filhos(pai).filter { nome(it) == local }

private fun nome(n: Node): String {
    val local = n.localName
    if (!local.isNullOrEmpty()) return local
    return n.nodeName.substringAfter(':')
}

private fun attr(el: Element, local: String): String {
    val attrs = el.attributes ?: return ""
    for (i in 0 until attrs.length) {
        val a = attrs.item(i)
        if (nome(a) == local) return a.nodeValue ?: ""
    }
    return ""
}

private fun tem(el: Element, local: String): Boolean {
    if (nome(el) == local) return true
    for (filho in filhos(el)) if (tem(filho, local)) return true
    return false
}

private fun textoNos(el: Element): String {
    val sb = StringBuilder()
    fun walk(n: Node) {
        if (n !is Element) return
        when (nome(n)) {
            "del", "delText", "instrText", "rPh", "phoneticPr" -> return
            "t" -> sb.append(n.textContent ?: "")
            "tab" -> sb.append('\t')
            "br", "cr" -> sb.append('\n')
            else -> for (f in filhos(n)) walk(f)
        }
    }
    walk(el)
    return sb.toString()
}

private fun textoBloco(el: Element): String {
    val paragrafos = filhos(el, "p")
    if (paragrafos.isEmpty()) return textoNos(el).trim()
    return paragrafos.joinToString("\n") { textoNos(it).trim() }.trim()
}

private val ESTILO_TITULO = Regex("(?i)^(heading|titulo|título|ttulo|title)\\d*$")

private fun tituloDe(p: Element): String? {
    val pPr = filhos(p, "pPr").firstOrNull() ?: return null
    val estilo = filhos(pPr, "pStyle").firstOrNull()?.let { attr(it, "val") }.orEmpty().replace(" ", "")
    val outline = filhos(pPr, "outlineLvl").isNotEmpty()
    if (!outline && !ESTILO_TITULO.matches(estilo)) return null
    val texto = textoNos(p).trim()
    return texto.ifEmpty { null }
}

private fun extrairWord(doc: Document): List<ParteWord> {
    val body = filhos(doc.documentElement, "body").firstOrNull() ?: return emptyList()
    val partes = mutableListOf<ParteWord>()
    var secao = "Sem título"
    var trechos = 0
    var tabelas = 0
    fun visitar(pai: Element) {
        for (filho in filhos(pai)) {
            when (nome(filho)) {
                "p" -> {
                    val titulo = tituloDe(filho)
                    if (titulo != null) {
                        secao = titulo
                        trechos = 0
                        tabelas = 0
                    } else {
                        val texto = textoNos(filho).trim()
                        if (texto.isEmpty()) continue
                        trechos++
                        partes += ParteWord(secao, "$secao · trecho $trechos", PapelParte.PARAGRAFO, texto)
                    }
                }
                "tbl" -> {
                    tabelas++
                    val grade = filhos(filho, "tr").map { tr -> filhos(tr, "tc").map { textoBloco(it) } }
                    val texto = grade.joinToString("\n") { it.joinToString("\t") }
                    partes += ParteWord(secao, "$secao · tabela $tabelas", PapelParte.TABELA, texto, grade)
                }
                "sdt" -> filhos(filho, "sdtContent").firstOrNull()?.let { visitar(it) }
            }
        }
    }
    visitar(body)
    return partes
}

private fun listarFolhas(livro: Document, rels: Document): List<MetaFolha> {
    val alvos = mutableMapOf<String, Pair<String, String>>()
    for (rel in filhos(rels.documentElement, "Relationship")) {
        val id = attr(rel, "Id")
        val tipo = attr(rel, "Type")
        val alvo = attr(rel, "Target")
        if (id.isNotEmpty()) alvos[id] = tipo to juntar("xl/", alvo)
    }
    val sheets = filhos(livro.documentElement, "sheets").firstOrNull() ?: return emptyList()
    return filhos(sheets, "sheet").map { sheet ->
        val nomeAba = attr(sheet, "name").ifBlank { "Aba" }
        val rel = alvos[attr(sheet, "id")]
        when {
            rel == null -> MetaFolha(nomeAba, null, true)
            rel.first.endsWith("/worksheet") -> MetaFolha(nomeAba, rel.second, true)
            else -> MetaFolha(nomeAba, null, false)
        }
    }
}

private fun juntar(base: String, alvo: String): String {
    val bruto = if (alvo.startsWith("/")) alvo.trimStart('/') else base + alvo
    val pilha = ArrayDeque<String>()
    for (parte in bruto.split('/')) {
        when (parte) {
            "", "." -> {}
            ".." -> if (pilha.isEmpty()) throw RecusaException(RecusaDocumento.ZIP) else pilha.removeLast()
            else -> pilha.addLast(parte)
        }
    }
    return pilha.joinToString("/").lowercase()
}

private fun formatos(doc: Document): List<FormatoCelula> {
    val root = doc.documentElement
    val custom = mutableMapOf<Int, String>()
    val numFmts = filhos(root, "numFmts").firstOrNull()
    if (numFmts != null) {
        for (fmt in filhos(numFmts, "numFmt")) {
            val id = attr(fmt, "numFmtId").toIntOrNull() ?: continue
            custom[id] = attr(fmt, "formatCode")
        }
    }
    val xfs = filhos(root, "cellXfs").firstOrNull()?.let { filhos(it, "xf") }.orEmpty()
    return xfs.map { xf ->
        val id = attr(xf, "numFmtId").toIntOrNull() ?: 0
        val codigo = custom[id].orEmpty()
        FormatoCelula(data = id in 14..22 || codigoDeData(codigo), moeda = codigoDeMoeda(codigo))
    }
}

private fun codigoDeData(codigo: String): Boolean {
    if (codigo.isBlank()) return false
    val limpo = codigo.replace(Regex("\\[[^]]*\\]"), "").replace(Regex("\"[^\"]*\""), "").lowercase()
    return 'y' in limpo || 'd' in limpo
}

private fun codigoDeMoeda(codigo: String): Boolean = "r$" in codigo.lowercase().replace("\"", "")

private fun textosCompartilhados(doc: Document): List<String> =
    filhos(doc.documentElement, "si").map { textoNos(it) }

private fun lerFolha(
    meta: MetaFolha,
    arquivos: Map<String, ByteArray>,
    estilos: List<FormatoCelula>,
    textos: List<String>,
    limites: LimitesDocumento,
    contagem: Contagem,
    alertas: MutableList<AlertaDocumento>
): FolhaPlanilha {
    if (!meta.grade) {
        return FolhaPlanilha(meta.nome, emptyList(), emptyList(), "A aba ${meta.nome} não é uma grade de células. Nada dela foi calculado.")
    }
    val bytes = meta.caminho?.let { arquivos[it] }
        ?: return FolhaPlanilha(meta.nome, emptyList(), emptyList(), "A aba ${meta.nome} não foi encontrada no pacote. Os valores dela foram descartados.")
    val doc = try {
        xml(bytes)
    } catch (e: RecusaException) {
        throw e
    } catch (e: Exception) {
        return falhaDeAba(meta.nome)
    }
    if (tem(doc.documentElement, "sheetProtection")) throw RecusaException(RecusaDocumento.PROTEGIDO)
    return try {
        montarFolha(meta.nome, doc, estilos, textos, limites, contagem, alertas)
    } catch (e: RecusaException) {
        throw e
    } catch (e: LimiteAtingido) {
        FolhaPlanilha(
            meta.nome,
            emptyList(),
            emptyList(),
            "A aba ${meta.nome} passa do limite de células ou linhas. Os valores dela foram descartados."
        )
    } catch (e: Exception) {
        falhaDeAba(meta.nome)
    }
}

private fun falhaDeAba(nomeAba: String) = FolhaPlanilha(
    nomeAba,
    emptyList(),
    emptyList(),
    "Não foi possível ler a aba $nomeAba. Os valores dela foram descartados."
)

private fun montarFolha(
    nomeAba: String,
    doc: Document,
    estilos: List<FormatoCelula>,
    textos: List<String>,
    limites: LimitesDocumento,
    contagem: Contagem,
    alertas: MutableList<AlertaDocumento>
): FolhaPlanilha {
    val sheetData = filhos(doc.documentElement, "sheetData").firstOrNull()
        ?: return FolhaPlanilha(nomeAba, emptyList(), emptyList(), null)
    val linhas = mutableListOf<Pair<Int, List<Bruta>>>()
    for (row in filhos(sheetData, "row")) {
        contagem.linhas++
        if (contagem.linhas > limites.linhasMaximas) throw LimiteAtingido()
        val linhaPadrao = attr(row, "r").toIntOrNull() ?: (linhas.size + 1)
        var seq = 1
        val celulas = mutableListOf<Bruta>()
        for (c in filhos(row, "c")) {
            contagem.celulas++
            if (contagem.celulas > limites.celulasMaximas) throw LimiteAtingido()
            val bruta = interpretar(c, estilos, textos, linhaPadrao, seq)
            seq = bruta.coluna + 1
            celulas += bruta
        }
        linhas += linhaPadrao to celulas
    }
    if (linhas.isEmpty()) return FolhaPlanilha(nomeAba, emptyList(), emptyList(), null)
    val largura = linhas.maxOf { par -> par.second.maxOfOrNull { it.coluna } ?: 0 }
    if (largura == 0) return FolhaPlanilha(nomeAba, emptyList(), emptyList(), null)
    val cabecalhoBruto = linhas.first().second.associateBy { it.coluna }
    val (cabecalhos, alertasCab) = desduplicar(
        (1..largura).map { cabecalhoBruto[it]?.exibicao.orEmpty() },
        nomeAba
    )
    val novos = alertasCab.toMutableList()
    val colunasDoCabecalho = linhas.first().second.map { it.coluna }.toSet()
    val refAba = refAba(nomeAba)
    val valores = mutableListOf<ValorCelula>()
    for ((indice, par) in linhas.withIndex()) {
        val porColuna = par.second.associateBy { it.coluna }
        if (indice > 0 && colunasDoCabecalho.any { it !in porColuna }) {
            novos += AlertaDocumento(
                CodigoAlerta.LINHA_PARCIAL,
                "$refAba!${par.first}",
                "Linha ${par.first} da aba $nomeAba incompleta. Células ausentes ficam vazias e não viram zero."
            )
        }
        for (col in 1..largura) {
            val achada = porColuna[col]
            val celula = achada ?: vazia(par.first, col)
            val valor = paraValor(nomeAba, refAba, celula, cabecalhos[col - 1])
            if (valor.formulaSemValor) {
                novos += AlertaDocumento(
                    CodigoAlerta.FORMULA_SEM_VALOR,
                    valor.referencia,
                    "Fórmula sem valor reproduzido. Não foi calculada."
                )
            }
            if (valor.vinculoExterno) {
                novos += AlertaDocumento(
                    CodigoAlerta.VINCULO_EXTERNO,
                    valor.referencia,
                    "Vínculo externo na fórmula. Não foi seguido."
                )
            }
            valores += valor
        }
    }
    alertas += novos
    return FolhaPlanilha(nomeAba, cabecalhos, valores, null)
}

private fun interpretar(
    c: Element,
    estilos: List<FormatoCelula>,
    textos: List<String>,
    linhaPadrao: Int,
    colunaPadrao: Int
): Bruta {
    val refBruta = attr(c, "r").uppercase()
    val coluna = if (refBruta.isNotEmpty()) colunaDe(refBruta) ?: colunaPadrao else colunaPadrao
    val linha = if (refBruta.isNotEmpty()) linhaDe(refBruta) ?: linhaPadrao else linhaPadrao
    val ref = if (refBruta.isNotEmpty()) refBruta else "${letraColuna(coluna)}$linha"
    val tipo = attr(c, "t")
    val formula = filhos(c, "f").firstOrNull()?.textContent?.trim()?.ifEmpty { null }
    val externo = formula?.let { vinculoNaFormula(it) } == true
    val formato = attr(c, "s").toIntOrNull()?.let { estilos.getOrNull(it) }
    val v = filhos(c, "v").firstOrNull()?.textContent?.trim().orEmpty()
    val inline = filhos(c, "is").firstOrNull()?.let { textoNos(it).trim() }
    if (formula == null && v.isEmpty() && inline.isNullOrEmpty()) return vazia(linha, coluna, ref)
    if (tipo == "inlineStr" || (inline != null && v.isEmpty())) {
        if (inline.isNullOrEmpty()) return vazia(linha, coluna, ref)
        return texto(linha, coluna, ref, inline, formula, externo)
    }
    if (tipo == "s") {
        val idx = v.toIntOrNull() ?: throw PlanilhaInvalida()
        val compartilhado = textos.getOrNull(idx) ?: throw PlanilhaInvalida()
        if (compartilhado.isBlank()) return vazia(linha, coluna, ref)
        return texto(linha, coluna, ref, compartilhado.trim(), formula, externo)
    }
    if (tipo == "b") {
        val exib = if (v == "1") "verdadeiro" else "falso"
        return texto(linha, coluna, ref, exib, formula, externo, armazenado = v.ifEmpty { null })
    }
    if (tipo == "e") return texto(linha, coluna, ref, v.ifEmpty { "erro" }, formula, externo, armazenado = v.ifEmpty { null })
    if (tipo == "str") return texto(linha, coluna, ref, v, formula, externo, armazenado = v.ifEmpty { null })
    if (tipo == "d") {
        val exib = dataIso(v) ?: v
        return Bruta(linha, coluna, ref, origemDe(formula), v.ifEmpty { null }, exib.ifEmpty { null }, null, formula, formula != null && v.isEmpty(), externo, false, exib != v)
    }
    if (v.isEmpty()) {
        return Bruta(linha, coluna, ref, OrigemCelula.FORMULA, null, null, null, formula, true, externo, false, false)
    }
    return numerica(linha, coluna, ref, v, formato, formula, externo)
}

private fun origemDe(formula: String?) = if (formula == null) OrigemCelula.ARMAZENADO else OrigemCelula.FORMULA

private fun vazia(linha: Int, coluna: Int, ref: String = "${letraColuna(coluna)}$linha") =
    Bruta(linha, coluna, ref, OrigemCelula.VAZIO, null, null, null, null, false, false, false, false)

private fun texto(
    linha: Int,
    coluna: Int,
    ref: String,
    exibicao: String,
    formula: String?,
    externo: Boolean,
    armazenado: String? = exibicao
): Bruta {
    val vazio = exibicao.isBlank() && formula == null
    if (vazio) return vazia(linha, coluna, ref)
    return Bruta(
        linha, coluna, ref, origemDe(formula), armazenado, exibicao.ifBlank { null }, null, formula,
        formula != null && exibicao.isBlank(), externo, false, false
    )
}

private fun numerica(
    linha: Int,
    coluna: Int,
    ref: String,
    armazenado: String,
    formato: FormatoCelula?,
    formula: String?,
    externo: Boolean
): Bruta {
    val numero = decimal(armazenado)
    if (formato?.data == true && numero != null) {
        val exib = dataExcel(numero)
        if (exib != null) {
            return Bruta(linha, coluna, ref, origemDe(formula), armazenado, exib, null, formula, false, externo, false, true)
        }
    }
    if (numero == null) {
        return texto(linha, coluna, ref, armazenado, formula, externo)
    }
    val moeda = formato?.moeda == true
    val exib = if (moeda) exibirMoeda(numero) else exibirNumero(numero)
    return Bruta(linha, coluna, ref, origemDe(formula), armazenado, exib, numero, formula, false, externo, moeda, false)
}

private fun paraValor(aba: String, refAba: String, bruta: Bruta, cabecalho: String) = ValorCelula(
    referencia = "$refAba!${bruta.ref}",
    aba = aba,
    celula = bruta.ref,
    linhaCsv = null,
    cabecalho = cabecalho,
    origem = bruta.origem,
    armazenado = bruta.armazenado,
    exibicao = bruta.exibicao,
    numero = bruta.numero,
    formula = bruta.formula,
    formulaSemValor = bruta.formulaSemValor,
    vinculoExterno = bruta.vinculoExterno,
    moeda = bruta.moeda,
    data = bruta.data
)

private fun refAba(nome: String): String {
    val simples = nome.none { it == ' ' || it == '\'' || it == '!' || it == ',' || it == ';' }
    return if (simples) nome else "'${nome.replace("'", "''")}'"
}

private fun vinculoNaFormula(formula: String): Boolean {
    val f = formula.lowercase()
    return '[' in formula || "http://" in f || "https://" in f
}

private val DATA_BR: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

private fun dataExcel(serial: BigDecimal): String? {
    val dias = serial.toBigInteger()
    if (dias.signum() <= 0 || dias.bitLength() > 24) return null
    val inteiro = dias.toInt()
    val ajustado = if (inteiro >= 60) inteiro - 1 else inteiro
    val data = LocalDate.of(1899, 12, 31).plusDays(ajustado.toLong())
    val base = data.format(DATA_BR)
    val frac = serial.subtract(BigDecimal(dias)).abs()
    if (frac < BigDecimal("0.0000001")) return base
    val segundos = frac.multiply(BigDecimal(86400)).setScale(0, RoundingMode.HALF_UP).toInt()
    return "%s %02d:%02d".format(base, segundos / 3600, (segundos % 3600) / 60)
}

private fun dataIso(valor: String): String? = try {
    if (valor.length < 10) null else LocalDate.parse(valor.substring(0, 10)).format(DATA_BR)
} catch (e: Exception) {
    null
}

private fun decimal(texto: String): BigDecimal? {
    val t = texto.trim()
    if (t.isEmpty()) return null
    t.toBigDecimalOrNull()?.let { return it }
    val d = t.toDoubleOrNull() ?: return null
    if (d.isNaN() || d.isInfinite()) return null
    return BigDecimal(d.toString())
}

private fun exibirNumero(n: BigDecimal): String {
    val simbolos = DecimalFormatSymbols(Locale("pt", "BR")).apply {
        decimalSeparator = ','
        groupingSeparator = '.'
    }
    val escala = n.scale().coerceIn(0, 10)
    val df = DecimalFormat("#,##0", simbolos)
    df.minimumFractionDigits = escala
    df.maximumFractionDigits = escala
    df.isGroupingUsed = true
    return df.format(n)
}

private fun exibirMoeda(n: BigDecimal): String = "R$ ${exibirNumero(n.setScale(2, RoundingMode.HALF_UP))}"

private fun letraColuna(n: Int): String {
    var x = n
    val sb = StringBuilder()
    while (x > 0) {
        x--
        sb.append(('A'.code + x % 26).toChar())
        x /= 26
    }
    return sb.reverse().toString()
}

private fun colunaDe(ref: String): Int? {
    val letras = ref.takeWhile { it.isLetter() }
    if (letras.isEmpty()) return null
    var n = 0
    for (c in letras) n = n * 26 + (c.uppercaseChar() - 'A' + 1)
    return n
}

private fun linhaDe(ref: String): Int? = ref.dropWhile { it.isLetter() }.toIntOrNull()

private fun desduplicar(nomes: List<String>, onde: String): Pair<List<String>, List<AlertaDocumento>> {
    val usados = HashSet<String>()
    val alertas = mutableListOf<AlertaDocumento>()
    val saida = nomes.map { bruto ->
        val base = bruto.trim().ifEmpty { "Coluna" }
        var candidato = base
        if (candidato in usados) {
            var n = 2
            while ("${base}_$n" in usados) n++
            candidato = "${base}_$n"
            alertas += AlertaDocumento(
                CodigoAlerta.CABECALHO_DUPLICADO,
                onde,
                "Cabeçalho duplicado \"$base\" passou a \"$candidato\"."
            )
        }
        usados += candidato
        candidato
    }
    return saida to alertas
}

private fun decodificar(bytes: ByteArray): String {
    if (bytes.any { it == 0.toByte() }) throw RecusaException(RecusaDocumento.CODIFICACAO)
    val semBom = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        bytes.copyOfRange(3, bytes.size)
    } else bytes
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(semBom)).toString()
    } catch (e: CharacterCodingException) {
        String(semBom, charset("windows-1252"))
    }
}

private fun detectarDelimitador(texto: String): Char {
    val primeira = texto.lineSequence().firstOrNull { it.isNotBlank() } ?: return ';'
    val pv = contarForaDeAspas(primeira, ';')
    val virg = contarForaDeAspas(primeira, ',')
    return if (pv > 0 && pv >= virg) ';' else ','
}

private fun contarForaDeAspas(linha: String, alvo: Char): Int {
    var aspas = false
    var n = 0
    var i = 0
    while (i < linha.length) {
        val c = linha[i]
        if (c == '"') {
            if (aspas && i + 1 < linha.length && linha[i + 1] == '"') i++ else aspas = !aspas
        } else if (!aspas && c == alvo) n++
        i++
    }
    return n
}

private fun registrosCsv(texto: String, delim: Char): List<RegistroCsv> {
    val saida = mutableListOf<RegistroCsv>()
    val campo = StringBuilder()
    val campos = mutableListOf<String>()
    var aspas = false
    var linha = 1
    var inicio = 1
    fun fecharCampo() {
        campos += campo.toString()
        campo.setLength(0)
    }
    fun fecharRegistro() {
        fecharCampo()
        if (campos.any { it.isNotEmpty() }) saida += RegistroCsv(inicio, campos.toList())
        campos.clear()
        inicio = linha
    }
    var i = 0
    while (i < texto.length) {
        val c = texto[i]
        if (aspas) {
            if (c == '"') {
                if (i + 1 < texto.length && texto[i + 1] == '"') {
                    campo.append('"')
                    i += 2
                    continue
                }
                aspas = false
                i++
                continue
            }
            if (c == '\n') linha++
            if (c != '\r') campo.append(c)
            i++
            continue
        }
        when (c) {
            '"' -> aspas = true
            delim -> fecharCampo()
            '\n' -> {
                linha++
                fecharRegistro()
            }
            '\r' -> {}
            else -> campo.append(c)
        }
        i++
    }
    if (campo.isNotEmpty() || campos.isNotEmpty()) fecharRegistro()
    return saida
}

private fun valorCsv(bruto: String, cabecalho: String, letra: String, linha: Int): ValorCelula {
    val referencia = "linha $linha"
    if (bruto.isEmpty()) {
        return ValorCelula(referencia, "csv", letra, linha, cabecalho, OrigemCelula.VAZIO, null, null, null, null, false, false, false, false)
    }
    if (bruto.startsWith("=")) {
        return ValorCelula(
            referencia, "csv", letra, linha, cabecalho, OrigemCelula.FORMULA, null, null, null, bruto, true,
            vinculoNaFormula(bruto), false, false
        )
    }
    val data = dataBr(bruto)
    if (data != null) {
        return ValorCelula(referencia, "csv", letra, linha, cabecalho, OrigemCelula.ARMAZENADO, bruto, data, null, null, false, false, false, true)
    }
    val moeda = "R$" in bruto
    val numero = numeroBrasileiro(bruto)
    if (numero != null) {
        val exib = if (moeda) exibirMoeda(numero) else exibirNumero(numero)
        return ValorCelula(referencia, "csv", letra, linha, cabecalho, OrigemCelula.ARMAZENADO, bruto, exib, numero, null, false, false, moeda, false)
    }
    return ValorCelula(referencia, "csv", letra, linha, cabecalho, OrigemCelula.ARMAZENADO, bruto, bruto, null, null, false, false, false, false)
}

private val DATA_CAMPO = Regex("""(\d{2})/(\d{2})/(\d{4})(?:\s+(\d{2}):(\d{2}))?""")

private fun dataBr(texto: String): String? {
    val m = DATA_CAMPO.matchEntire(texto.trim()) ?: return null
    return try {
        val data = LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())
        val base = data.format(DATA_BR)
        if (m.groupValues[4].isEmpty()) base else "$base ${m.groupValues[4]}:${m.groupValues[5]}"
    } catch (e: Exception) {
        null
    }
}

private fun numeroBrasileiro(bruto: String): BigDecimal? {
    var t = bruto.replace("R$", "").replace("\u00a0", " ").trim()
    if (t.isEmpty()) return null
    val negativo = t.startsWith("-") || (t.startsWith("(") && t.endsWith(")"))
    t = t.removePrefix("-").removePrefix("(").removeSuffix(")").trim()
    val milhar = Regex("""\d{1,3}(\.\d{3})+""")
    val normalizado = when {
        ',' in t -> t.replace(".", "").replace(',', '.')
        milhar.matches(t) -> t.replace(".", "")
        t.matches(Regex("""\d+(\.\d+)?""")) -> t
        else -> return null
    }
    val n = normalizado.toBigDecimalOrNull() ?: return null
    return if (negativo) n.negate() else n
}
