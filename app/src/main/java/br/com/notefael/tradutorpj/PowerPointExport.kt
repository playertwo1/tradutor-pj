package br.com.notefael.tradutorpj

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/*
 * M46 · PowerPoint editável (Kotlin puro). PPTX = ZIP + XML (PresentationML), sem biblioteca.
 * Só aprovado (D7); o conteúdo passa por fichaParaCliente, que recorta como a prévia.
 * Tudo é texto, tabela ou forma nativa: nenhuma imagem. Interação vira tabela e barras estáticas.
 */

const val MIME_POWERPOINT = "application/vnd.openxmlformats-officedocument.presentationml.presentation"

fun nomePowerPoint(f: Ficha): String = nomeArquivo(f.produto, f.cliente, f.versao, false).removeSuffix(".html") + ".pptx"

// Medidas em EMU; slide 16:9.
private const val LARGURA = 12_192_000
private const val ALTURA = 6_858_000
private const val MARGEM = 457_200
private const val UTIL = LARGURA - 2 * MARGEM
private const val TOPO_CORPO = 1_600_000
private const val ALTURA_CORPO = 4_500_000

// Orçamento conservador de uma caixa de corpo em 16 pt.
private const val COLUNAS = 90
private const val LINHAS = 14
private const val LINHAS_TABELA = 10
private const val BARRAS_POR_SLIDE = 6

private sealed class BlocoPptx {
    class Texto(val paragrafos: List<String>) : BlocoPptx()
    class Tabela(val larguras: List<Int>, val linhas: List<List<String>>) : BlocoPptx()
    class Grafico(val barras: List<Barra>, val maximo: Double, val legenda: String) : BlocoPptx()
}

private class SlidePptx(val titulo: String, val conteudo: BlocoPptx)

/** Quebra em trechos de no máximo [limite] caracteres, por palavra. Nada é descartado. */
private fun trechos(texto: String, limite: Int): List<String> {
    val saida = mutableListOf<String>()
    var resto = texto.trim()
    while (resto.length > limite) {
        var corte = resto.lastIndexOf(' ', limite)
        if (corte <= 0) {
            corte = limite
            if (resto[corte - 1].isHighSurrogate()) corte--
        }
        saida += resto.substring(0, corte).trimEnd()
        resto = resto.substring(corte).trimStart()
    }
    if (resto.isNotEmpty()) saida += resto
    return saida
}

private fun linhasDe(texto: String, colunas: Int) = maxOf(1, (texto.length + colunas - 1) / colunas)

/** Agrupa itens em páginas sem passar do orçamento; item maior que o orçamento fica sozinho. */
private fun <T> paginas(itens: List<T>, orcamento: Int, peso: (T) -> Int): List<List<T>> {
    val saida = mutableListOf<MutableList<T>>()
    var usado = 0
    for (item in itens) {
        val p = peso(item)
        if (saida.isEmpty() || usado + p > orcamento) {
            saida += mutableListOf<T>()
            usado = 0
        }
        saida.last() += item
        usado += p
    }
    return saida
}

private fun continuacao(titulo: String, indice: Int) = if (indice == 0) titulo else "$titulo (continuação)"

private fun slidesDeTexto(titulo: String, textos: List<String>): List<SlidePptx> {
    val paragrafos = textos.flatMap { it.split('\n') }.flatMap { trechos(it, COLUNAS * (LINHAS / 2)) }
    return paginas(paragrafos, LINHAS) { linhasDe(it, COLUNAS) }
        .mapIndexed { i, p -> SlidePptx(continuacao(titulo, i), BlocoPptx.Texto(p)) }
}

/** A primeira linha é o cabeçalho e se repete em cada continuação. */
private fun slidesDeTabela(titulo: String, larguras: List<Int>, linhas: List<List<String>>): List<SlidePptx> {
    // ~9.500 EMU por mil caracteres em 14 pt: cerca de 100.000 EMU por caractere.
    fun peso(linha: List<String>) = linha.indices.maxOf { linhasDe(linha[it], maxOf(1, larguras[it] / 100_000)) }
    val cabecalho = linhas.first()
    return paginas(linhas.drop(1), LINHAS_TABELA - peso(cabecalho), ::peso)
        .mapIndexed { i, p -> SlidePptx(continuacao(titulo, i), BlocoPptx.Tabela(larguras, listOf(cabecalho) + p)) }
}

private fun percentual(n: Double) = BigDecimal.valueOf(n).stripTrailingZeros().toPlainString().replace('.', ',') + "%"

private fun montarSlides(f: Ficha, cenario: Int?, fuso: ZoneId): List<SlidePptx> {
    val pronta = fichaParaCliente(f, cenario)
    val o = JSONObject(pronta.dados)
    val produto = f.produto
    val base = produto in produtos
    val rotuloTaxa = when (produto) {
        "Consórcio" -> "Administração total"
        "SAC × Price", "Capital de giro", "Antecipação" -> "Taxa ao mês"
        else -> "Taxa"
    }

    /** Recalcula um conjunto de premissas; divergência do número declarado interrompe, como no Excel. */
    fun laudo(c: JSONObject, declarado: Boolean): LaudoConferencia? {
        if (!base) return null
        fun numero(chave: String, origem: JSONObject = c) = origem.optString(chave).toBigDecimalOrNull()
        val valor = requireNotNull(numero("valor")) { "Falta o número \"valor\" no explicador." }
        val prazo = requireNotNull(numero("prazo")) { "Falta o número \"prazo\" no explicador." }
        val taxa = requireNotNull(numero("taxa")) { "Falta o número \"taxa\" no explicador." }
        val r = laudoDosNumeros(
            produto,
            valor,
            prazo.intValueExact(),
            taxa,
            numero("reserva") ?: numero("reserva", o) ?: BigDecimal.ZERO,
            numero("lance") ?: numero("lance", o) ?: BigDecimal.ZERO,
            if (declarado) numero("resultado") else null
        )
        require(r.classificacao != ClassificacaoConferencia.Inconsistencia) { "Exportação interrompida. " + textoLaudo(r) }
        return r
    }

    val principal = laudo(o, declarado = true)
    fun LaudoConferencia.valorDe(campo: CampoConferencia) = reais(item(campo).centavos.toDouble())
    val principais = principal?.let { l ->
        when (produto) {
            "Consórcio" -> listOf(
                "Parcela estimada: " + l.valorDe(CampoConferencia.PARCELA_CONSORCIO),
                "Total do consórcio: " + l.valorDe(CampoConferencia.TOTAL_CONSORCIO),
                "Lance: " + l.valorDe(CampoConferencia.LANCE)
            )
            "SAC × Price" -> listOf(
                "Parcela Price: " + l.valorDe(CampoConferencia.PARCELA_PRICE),
                "SAC · primeira parcela: " + l.valorDe(CampoConferencia.SAC_PRIMEIRA),
                "SAC · última parcela: " + l.valorDe(CampoConferencia.SAC_ULTIMA)
            )
            "Capital de giro" -> listOf(
                "Parcela estimada: " + l.valorDe(CampoConferencia.PARCELA_GIRO),
                "Total: " + l.valorDe(CampoConferencia.TOTAL_GIRO),
                "Juros no prazo: " + l.valorDe(CampoConferencia.JUROS_GIRO)
            )
            else -> listOf(
                "Valor líquido: " + l.valorDe(CampoConferencia.LIQUIDO),
                "Desconto: " + l.valorDe(CampoConferencia.DESCONTO)
            )
        }
    } ?: listOfNotNull(o.optString("valor").toBigDecimalOrNull()?.let { "Valor de referência: " + reais(it.toDouble()) })

    val lista = o.optJSONArray("cenarios")
    val cenarios = (0 until (lista?.length() ?: 0)).map { lista!!.getJSONObject(it) }
    val escolhido = if (!base && cenarios.isNotEmpty()) cenarios[o.optInt("selecionado", 0).coerceIn(0, cenarios.lastIndex)].optString("nome") else ""

    fun premissasDe(c: JSONObject) = listOf(
        c.optString("valor").toBigDecimalOrNull()?.let { reais(it.toDouble()) } ?: "—",
        c.optString("prazo").ifBlank { "—" },
        c.optString("taxa").toBigDecimalOrNull()?.let { percentual(it.toDouble()) } ?: "—"
    )

    val premissas = mutableListOf(listOf("Premissa", "Valor"))
    premissasDe(o).let { (v, n, t) ->
        premissas += listOf("Valor", v)
        premissas += listOf("Prazo (meses)", n)
        premissas += listOf(rotuloTaxa, t)
    }
    if (produto == "Consórcio") {
        premissas += listOf("Fundo de reserva", percentual(o.optDouble("reserva", 0.0)))
        premissas += listOf("Lance", percentual(o.optDouble("lance", 0.0)))
    }

    // O leitor deixa escolher cenário; aqui todos ficam lado a lado, com os mesmos números aprovados.
    val coluna = when (produto) {
        "Consórcio" -> "Parcela"
        "SAC × Price" -> "Parcela Price"
        "Capital de giro" -> "Parcela"
        "Antecipação" -> "Valor líquido"
        else -> null
    }
    val campo = campoDoResultado(produto)
    fun linhaDe(nome: String, c: JSONObject, l: LaudoConferencia?) = listOf(nome) + premissasDe(c) + listOfNotNull(coluna?.let { l!!.valorDe(campo!!) })
    val tabela = mutableListOf(listOf("Cenário", "Valor", "Meses", rotuloTaxa) + listOfNotNull(coluna))
    if (base || cenarios.isEmpty()) tabela += linhaDe("Valores aprovados", o, principal)
    cenarios.forEach { tabela += linhaDe(it.optString("nome"), it, laudo(it, declarado = false)) }
    val larguras = if (coluna == null) {
        listOf(4_877_600, 2_800_000, 1_600_000, 2_000_000)
    } else {
        listOf(3_877_600, 2_200_000, 1_100_000, 1_900_000, 2_200_000)
    }

    val barras = barrasDoGrafico(o)
    val maximo = barras.maxOfOrNull { it.valor } ?: 0.0
    val legenda = if (base) {
        "Legenda: comprimento da barra proporcional ao valor em reais."
    } else if (cenarios.isNotEmpty()) {
        "Legenda: valor de cada cenário em reais; barra proporcional ao maior."
    } else {
        "Legenda: valor de referência em reais."
    }
    val grafico = barras.chunked(BARRAS_POR_SLIDE).mapIndexed { i, b ->
        SlidePptx(continuacao("Gráfico", i), BlocoPptx.Grafico(b, maximo, legenda))
    }

    val memoria = buildList {
        when (produto) {
            "Consórcio" -> add("Parcela = crédito × (1 + administração + reserva) ÷ prazo")
            "SAC × Price" -> {
                add("Price = valor × i ÷ (1 − (1+i)⁻ⁿ)")
                add("SAC: primeira = valor ÷ prazo + valor × i; última = valor ÷ prazo × (1 + i)")
            }
            "Capital de giro" -> add("Price = valor × i ÷ (1 − (1+i)⁻ⁿ)")
            "Antecipação" -> add("Valor líquido = valor × (1 − taxa mensal × meses)")
        }
        add(o.optString("formula"))
        add(o.optString("calculo"))
        cenarios.forEach { add((it.optString("nome") + ": " + it.optString("formula") + " " + it.optString("calculo")).trim()) }
    }

    val aprovacao = Instant.ofEpochMilli(f.data).atZone(fuso).toLocalDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
    val fontes = listOf(o.optString("fonte"), o.optString("indices"), "Versão aprovada ${f.versao}, de $aprovacao.")

    val resumo = listOf(o.optString("explicacao")) +
        listOfNotNull(escolhido.takeIf { it.isNotBlank() }?.let { "Cenário: $it" }) + principais

    return slidesDeTexto("$produto · ${f.cliente}", resumo) +
        slidesDeTabela("Premissas", listOf(5_000_000, UTIL - 5_000_000), premissas) +
        slidesDeTabela("Cenários", larguras, tabela) +
        grafico +
        slidesDeTexto("Risco", listOf(o.optString("risco"))) +
        slidesDeTexto("Memória de cálculo", memoria) +
        // A origem compara o aprovado original (f) com o que vai no arquivo (pronta).
        slidesDeTexto(TITULO_ORIGENS, notasDeOrigem(f, pronta)) +
        slidesDeTexto("Fontes", fontes)
}

/** Recusa rascunho e número que diverge do recálculo. Devolve o arquivo .pptx inteiro. */
fun gerarPowerPoint(f: Ficha, cenario: Int? = null, fuso: ZoneId = ZoneId.systemDefault()): ByteArray = empacotarPptx(montarSlides(f, cenario, fuso).map(::xmlDoSlide))

// ---- XML ----

private const val CABECA = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
private const val P = "http://schemas.openxmlformats.org/presentationml/2006/main"
private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val PACOTE = "http://schemas.openxmlformats.org/package/2006"
private const val TIPO_PPT = "application/vnd.openxmlformats-officedocument.presentationml"
private const val NAMESPACES = "xmlns:a=\"$A\" xmlns:r=\"$R\" xmlns:p=\"$P\""
private const val GRUPO = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"

/** Remove o que o XML 1.0 não aceita. */
private fun xmlSeguro(s: String): String {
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

private fun paragrafo(texto: String, tamanho: Int, negrito: Boolean = false, cor: String = "0F1F38") = "<a:p><a:r><a:rPr lang=\"pt-BR\" sz=\"$tamanho\" b=\"${if (negrito) 1 else 0}\">" +
    "<a:solidFill><a:srgbClr val=\"$cor\"/></a:solidFill></a:rPr><a:t>${xmlSeguro(texto)}</a:t></a:r></a:p>"

private fun posicao(x: Int, y: Int, cx: Int, cy: Int) = "<a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$cx\" cy=\"$cy\"/>"

private fun corpo(paragrafos: String) = "<p:txBody><a:bodyPr wrap=\"square\"><a:normAutofit/></a:bodyPr><a:lstStyle/>$paragrafos</p:txBody>"

private fun caixa(id: Int, nome: String, x: Int, y: Int, cx: Int, cy: Int, paragrafos: String, titulo: Boolean = false) = "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"$nome $id\"/><p:cNvSpPr${if (titulo) "" else " txBox=\"1\""}/>" +
    "<p:nvPr>${if (titulo) "<p:ph type=\"title\"/>" else ""}</p:nvPr></p:nvSpPr>" +
    "<p:spPr><a:xfrm>${posicao(x, y, cx, cy)}</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>" +
    corpo(paragrafos) + "</p:sp>"

private fun retangulo(id: Int, x: Int, y: Int, cx: Int, cy: Int, cor: String) = "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Barra $id\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>" +
    "<p:spPr><a:xfrm>${posicao(x, y, cx, cy)}</a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>" +
    "<a:solidFill><a:srgbClr val=\"$cor\"/></a:solidFill></p:spPr></p:sp>"

private fun tabelaXml(id: Int, t: BlocoPptx.Tabela): String {
    val linhas = t.linhas.mapIndexed { i, linha ->
        "<a:tr h=\"370840\">" + linha.joinToString("") { celula ->
            "<a:tc><a:txBody><a:bodyPr/><a:lstStyle/>${paragrafo(celula, 1400, negrito = i == 0)}</a:txBody>" +
                "<a:tcPr><a:solidFill><a:srgbClr val=\"${if (i == 0) "EAF0FA" else "FFFFFF"}\"/></a:solidFill></a:tcPr></a:tc>"
        } + "</a:tr>"
    }.joinToString("")
    return "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"$id\" name=\"Tabela $id\"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>" +
        "<p:xfrm>${posicao(MARGEM, TOPO_CORPO, t.larguras.sum(), 370_840 * t.linhas.size)}</p:xfrm>" +
        "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\"><a:tbl><a:tblPr firstRow=\"1\"/>" +
        "<a:tblGrid>${t.larguras.joinToString("") { "<a:gridCol w=\"$it\"/>" }}</a:tblGrid>$linhas</a:tbl></a:graphicData></a:graphic></p:graphicFrame>"
}

private fun graficoXml(g: BlocoPptx.Grafico): String {
    val passo = 650_000
    val inicio = 3_700_000
    val comprimento = 5_700_000
    var id = 4
    val sb = StringBuilder()
    g.barras.forEachIndexed { i, b ->
        val y = TOPO_CORPO + i * passo
        val cx = if (g.maximo > 0) (comprimento * (b.valor.coerceIn(0.0, g.maximo) / g.maximo)).toInt() else 0
        sb.append(caixa(id++, "Rótulo", MARGEM, y, inicio - MARGEM - 100_000, passo - 50_000, paragrafo(b.legenda, 1200)))
        sb.append(retangulo(id++, inicio, y + 80_000, maxOf(cx, 1), 360_000, "1954A6"))
        sb.append(caixa(id++, "Valor", inicio + cx + 80_000, y + 40_000, 2_100_000, 440_000, paragrafo(reais(b.valor), 1200, negrito = true)))
    }
    sb.append(caixa(id, "Legenda", MARGEM, TOPO_CORPO + BARRAS_POR_SLIDE * passo, UTIL, 400_000, paragrafo(g.legenda, 1200)))
    return sb.toString()
}

private fun xmlDoSlide(s: SlidePptx): String {
    // Título longo ganha letra menor e quebra de linha; o texto vai inteiro.
    val tamanho = when {
        s.titulo.length <= 50 -> 2800
        s.titulo.length <= 100 -> 2200
        s.titulo.length <= 200 -> 1800
        else -> 1200
    }
    val titulo = caixa(2, "Título", MARGEM, 274_638, UTIL, 1_200_000, paragrafo(s.titulo, tamanho, true, "0D3B7A"), titulo = true)
    val rodape = caixa(3, "Aviso", MARGEM, ALTURA - 620_000, UTIL, 480_000, paragrafo(aviso, 1100, cor = "4A5568"))
    val conteudo = when (val c = s.conteudo) {
        is BlocoPptx.Texto -> caixa(4, "Texto", MARGEM, TOPO_CORPO, UTIL, ALTURA_CORPO, c.paragrafos.joinToString("") { paragrafo(it, 1600) })
        is BlocoPptx.Tabela -> tabelaXml(4, c)
        is BlocoPptx.Grafico -> graficoXml(c)
    }
    return "$CABECA<p:sld $NAMESPACES><p:cSld><p:spTree>$GRUPO$titulo$conteudo$rodape</p:spTree></p:cSld>" +
        "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"
}

private fun relacoes(vararg alvos: Pair<String, String>) = "$CABECA<Relationships xmlns=\"$PACOTE/relationships\">" +
    alvos.mapIndexed { i, (tipo, alvo) -> "<Relationship Id=\"rId${i + 1}\" Type=\"$R/$tipo\" Target=\"$alvo\"/>" }.joinToString("") +
    "</Relationships>"

private val PLACEHOLDER_TITULO =
    "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Título 1\"/><p:cNvSpPr/><p:nvPr><p:ph type=\"title\"/></p:nvPr></p:nvSpPr>" +
        "<p:spPr><a:xfrm><a:off x=\"$MARGEM\" y=\"274638\"/><a:ext cx=\"$UTIL\" cy=\"1200000\"/></a:xfrm>" +
        "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>" +
        "<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"pt-BR\"/></a:p></p:txBody></p:sp>"

private val MESTRE =
    "$CABECA<p:sldMaster $NAMESPACES><p:cSld><p:spTree>$GRUPO$PLACEHOLDER_TITULO</p:spTree></p:cSld>" +
        "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" " +
        "accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>" +
        "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>"

private val LEIAUTE =
    "$CABECA<p:sldLayout $NAMESPACES type=\"titleOnly\" preserve=\"1\"><p:cSld name=\"Somente título\">" +
        "<p:spTree>$GRUPO$PLACEHOLDER_TITULO</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"

private val TEMA: String get() {
    val cores = listOf(
        "dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "0F1F38", "lt2" to "EAF0FA", "accent1" to "1954A6", "accent2" to "D97706",
        "accent3" to "0EA5E9", "accent4" to "0D3B7A", "accent5" to "4A5568", "accent6" to "60A5FA", "hlink" to "1954A6", "folHlink" to "4A5568"
    ).joinToString("") { (nome, cor) -> "<a:$nome><a:srgbClr val=\"$cor\"/></a:$nome>" }
    val fonte = "<a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/>"
    val cheio = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
    val linha = "<a:ln w=\"9525\">$cheio</a:ln>"
    val efeito = "<a:effectStyle><a:effectLst/></a:effectStyle>"
    return "$CABECA<a:theme xmlns:a=\"$A\" name=\"Tradutor PJ\"><a:themeElements><a:clrScheme name=\"Tradutor PJ\">$cores</a:clrScheme>" +
        "<a:fontScheme name=\"Tradutor PJ\"><a:majorFont>$fonte</a:majorFont><a:minorFont>$fonte</a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"Tradutor PJ\"><a:fillStyleLst>${cheio.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${linha.repeat(3)}</a:lnStyleLst>" +
        "<a:effectStyleLst>${efeito.repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${cheio.repeat(3)}</a:bgFillStyleLst></a:fmtScheme>" +
        "</a:themeElements></a:theme>"
}

private fun empacotarPptx(slides: List<String>): ByteArray {
    fun parte(nome: String, tipo: String) = "<Override PartName=\"/ppt/$nome.xml\" ContentType=\"$tipo+xml\"/>"
    val tipos = "$CABECA<Types xmlns=\"$PACOTE/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        parte("presentation", "$TIPO_PPT.presentation.main") +
        parte("slideMasters/slideMaster1", "$TIPO_PPT.slideMaster") +
        parte("slideLayouts/slideLayout1", "$TIPO_PPT.slideLayout") +
        parte("theme/theme1", "application/vnd.openxmlformats-officedocument.theme") +
        slides.indices.joinToString("") { parte("slides/slide${it + 1}", "$TIPO_PPT.slide") } +
        "</Types>"
    // rId1 = mestre, rId2 = tema, rId3 em diante = slides.
    val apresentacao = "$CABECA<p:presentation $NAMESPACES>" +
        "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>" +
        slides.indices.joinToString("") { "<p:sldId id=\"${256 + it}\" r:id=\"rId${3 + it}\"/>" } +
        "</p:sldIdLst><p:sldSz cx=\"$LARGURA\" cy=\"$ALTURA\"/><p:notesSz cx=\"$ALTURA\" cy=\"9144000\"/></p:presentation>"
    val alvos = listOf("slideMaster" to "slideMasters/slideMaster1.xml", "theme" to "theme/theme1.xml") +
        slides.indices.map { "slide" to "slides/slide${it + 1}.xml" }

    val saida = ByteArrayOutputStream()
    ZipOutputStream(saida).use { zip ->
        fun gravar(nome: String, conteudo: String) {
            zip.putNextEntry(ZipEntry(nome))
            zip.write(conteudo.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        gravar("[Content_Types].xml", tipos)
        gravar("_rels/.rels", relacoes("officeDocument" to "ppt/presentation.xml"))
        gravar("ppt/presentation.xml", apresentacao)
        gravar("ppt/_rels/presentation.xml.rels", relacoes(*alvos.toTypedArray()))
        gravar("ppt/slideMasters/slideMaster1.xml", MESTRE)
        gravar(
            "ppt/slideMasters/_rels/slideMaster1.xml.rels",
            relacoes("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml")
        )
        gravar("ppt/slideLayouts/slideLayout1.xml", LEIAUTE)
        gravar("ppt/slideLayouts/_rels/slideLayout1.xml.rels", relacoes("slideMaster" to "../slideMasters/slideMaster1.xml"))
        gravar("ppt/theme/theme1.xml", TEMA)
        slides.forEachIndexed { i, s ->
            gravar("ppt/slides/slide${i + 1}.xml", s)
            gravar("ppt/slides/_rels/slide${i + 1}.xml.rels", relacoes("slideLayout" to "../slideLayouts/slideLayout1.xml"))
        }
    }
    return saida.toByteArray()
}
