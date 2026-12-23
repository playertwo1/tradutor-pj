package br.com.notefael.tradutorpj

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/*
 * M47 · Excel reproduzível (Kotlin puro). XLSX = ZIP + XML, sem biblioteca.
 * Só aprovado (D7); o conteúdo passa por fichaParaCliente.
 * Texto vindo do registro entra como inlineStr, nunca como fórmula. As únicas fórmulas são as daqui.
 */

const val MIME_EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

fun nomeExcel(f: Ficha): String = nomeArquivo(f.produto, f.cliente, f.versao, false).removeSuffix(".html") + ".xlsx"

// Índices de cellXfs em ESTILOS_XLSX.
private const val TITULO = 1
private const val LIVRE = 2
private const val EDITA_DINHEIRO = 3
private const val EDITA_INTEIRO = 4
private const val EDITA_PERCENTUAL = 5
private const val DINHEIRO = 6
private const val DATA = 7
private const val PERCENTUAL = 8
private const val INTEIRO = 9

/** Exatamente um entre texto, número (com ou sem fórmula) ou fórmula textual. */
private class CelulaXlsx(val texto: String? = null, val numero: BigDecimal? = null, val formula: String? = null, val estilo: Int = 0)

private class AbaXlsx(val nome: String, val larguras: List<Int>, val linhas: List<List<CelulaXlsx>>, val validacoes: List<String> = emptyList())

private class PremissaXlsx(
    val chave: String,
    val rotulo: String,
    val unidade: String,
    val limites: String,
    val editavel: Int,
    val fixo: Int,
    val tipo: String,
    val minimo: String,
    val maximo: String
)

private fun txt(s: String, estilo: Int = LIVRE) = CelulaXlsx(texto = s, estilo = estilo)
private fun num(n: BigDecimal, estilo: Int, formula: String? = null) = CelulaXlsx(numero = n, formula = formula, estilo = estilo)
private fun cabecalho(vararg nomes: String) = nomes.map { txt(it, TITULO) }

private fun coluna(indice: Int) = ('A' + indice).toString()
private fun ref(aba: String, col: Int, linha: Int) = "'$aba'!${coluna(col)}$linha"

private fun serialExcel(data: LocalDate) = BigDecimal(ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), data))

private fun premissasDe(produto: String): List<PremissaXlsx> {
    val taxa = when (produto) {
        "Consórcio" -> "Administração total" to "% do contrato"
        "SAC × Price", "Capital de giro", "Antecipação" -> "Taxa" to "% ao mês"
        else -> "Taxa" to "%"
    }
    val lista = mutableListOf(
        PremissaXlsx("valor", "Valor", "R$", "De R$ 1 a R$ 10 bilhões", EDITA_DINHEIRO, DINHEIRO, "decimal", "1", "10000000000"),
        PremissaXlsx("prazo", "Prazo", "meses", "Inteiro de 1 a 1200", EDITA_INTEIRO, INTEIRO, "whole", "1", "1200"),
        PremissaXlsx("taxa", taxa.first, taxa.second, "De 0% a 1000%", EDITA_PERCENTUAL, PERCENTUAL, "decimal", "0", "10")
    )
    if (produto == "Consórcio") {
        lista += PremissaXlsx("reserva", "Fundo de reserva", "% do crédito", "De 0% a 20%", EDITA_PERCENTUAL, PERCENTUAL, "decimal", "0", "0.2")
        lista += PremissaXlsx("lance", "Lance", "% do crédito", "De 0% a 100%", EDITA_PERCENTUAL, PERCENTUAL, "decimal", "0", "1")
    }
    return lista
}

private fun limiteDoProduto(produto: String) = when (produto) {
    "Consórcio" -> "Sem reajuste do crédito, seguro ou correção da parcela. O lance não altera a parcela."
    "SAC × Price" -> "Taxa mensal constante. Sem IOF, seguros, tarifas ou correção monetária."
    "Capital de giro" -> "Parcela Price com taxa mensal constante. Sem IOF, seguros ou tarifas."
    "Antecipação" -> "Desconto simples (valor × taxa × meses). Sem IOF ou tarifas. Desconto maior que o valor não é uma simulação válida."
    else -> "Sem fórmula comprovada pelo app: a planilha guarda os valores e não os recalcula."
}

private fun formulaDe(campo: CampoConferencia, p: List<String>, resultado: (CampoConferencia) -> String): String {
    val v = p[0]
    val n = p[1]
    val i = p[2]
    val price = "IF($i=0,$v/$n,$v*$i/(1-(1+$i)^-$n))"
    return when (campo) {
        CampoConferencia.PARCELA_PRICE, CampoConferencia.PARCELA_GIRO -> price
        CampoConferencia.SAC_PRIMEIRA -> "$v/$n+$v*$i"
        CampoConferencia.SAC_ULTIMA -> "$v/$n*(1+$i)"
        CampoConferencia.TOTAL_PRICE -> "IF($i=0,$v,${resultado(CampoConferencia.PARCELA_PRICE)}*$n)"
        CampoConferencia.TOTAL_GIRO -> "IF($i=0,$v,${resultado(CampoConferencia.PARCELA_GIRO)}*$n)"
        CampoConferencia.JUROS_PRICE -> "${resultado(CampoConferencia.TOTAL_PRICE)}-$v"
        CampoConferencia.JUROS_GIRO -> "${resultado(CampoConferencia.TOTAL_GIRO)}-$v"
        CampoConferencia.TOTAL_SAC -> "$v+$v*$i*($n+1)/2"
        CampoConferencia.JUROS_SAC -> "$v*$i*($n+1)/2"
        CampoConferencia.PARCELA_CONSORCIO -> "${resultado(CampoConferencia.TOTAL_CONSORCIO)}/$n"
        CampoConferencia.ADMINISTRACAO -> "$v*$i"
        CampoConferencia.FUNDO_RESERVA -> "$v*${p[3]}"
        CampoConferencia.LANCE -> "$v*${p[4]}"
        CampoConferencia.TOTAL_CONSORCIO -> "$v*(1+$i+${p[3]})"
        CampoConferencia.LIQUIDO -> "$v-${resultado(CampoConferencia.DESCONTO)}"
        CampoConferencia.DESCONTO -> "$v*$i*$n"
        else -> error("Sem fórmula autorizada")
    }
}

private val dataNoTexto = Regex("""\b(\d{2}/\d{2}/\d{4}|\d{4}-\d{2}-\d{2})\b""")

private fun datasCitadas(texto: String): List<LocalDate> = dataNoTexto.findAll(texto).mapNotNull { m ->
    runCatching {
        val s = m.value
        if ('/' in s) {
            LocalDate.of(s.substring(6).toInt(), s.substring(3, 5).toInt(), s.substring(0, 2).toInt())
        } else {
            LocalDate.parse(s)
        }
    }.getOrNull()
}.distinct().toList()

private fun decimalDe(o: JSONObject, chave: String, padrao: BigDecimal?): BigDecimal {
    if (!o.has(chave)) return requireNotNull(padrao) { "Falta o número \"$chave\" no explicador." }
    return requireNotNull(o.get(chave).toString().toBigDecimalOrNull()) { "O campo \"$chave\" não é um número." }
}

private class CenarioXlsx(val nome: String, val numeros: Map<String, BigDecimal>, val formula: String, val calculo: String)

/** Recusa rascunho e número que diverge do recálculo. Devolve o arquivo .xlsx inteiro. */
fun gerarExcel(f: Ficha, fuso: ZoneId = ZoneId.systemDefault()): ByteArray {
    val pronta = fichaParaCliente(f)
    val o = JSONObject(pronta.dados)
    val produto = f.produto
    val base = produto in produtos
    val premissas = premissasDe(produto)

    fun numeros(origem: JSONObject, padrao: Map<String, BigDecimal>) = premissas.associate { p ->
        val opcional = padrao[p.chave] ?: if (p.chave == "reserva" || p.chave == "lance") BigDecimal.ZERO else null
        val n = decimalDe(origem, p.chave, opcional)
        if (p.chave == "prazo") require(n.stripTrailingZeros().scale() <= 0) { "Prazo deve ser um número inteiro de meses." }
        p.chave to n
    }

    val aprovados = numeros(o, emptyMap())
    val cenarios = mutableListOf(CenarioXlsx("Valores aprovados", aprovados, o.optString("formula"), o.optString("calculo")))
    o.optJSONArray("cenarios")?.let { lista ->
        for (i in 0 until lista.length()) {
            val c = lista.getJSONObject(i)
            cenarios += CenarioXlsx(c.optString("nome"), numeros(c, aprovados), c.optString("formula"), c.optString("calculo"))
        }
    }

    val laudos = if (!base) {
        emptyList()
    } else {
        cenarios.mapIndexed { indice, c ->
            val laudo = laudoDosNumeros(
                produto,
                c.numeros.getValue("valor"),
                c.numeros.getValue("prazo").toInt(),
                c.numeros.getValue("taxa"),
                c.numeros["reserva"] ?: BigDecimal.ZERO,
                c.numeros["lance"] ?: BigDecimal.ZERO,
                if (indice == 0 && o.has("resultado")) decimalDe(o, "resultado", null) else null
            )
            require(laudo.classificacao != ClassificacaoConferencia.Inconsistencia) {
                "Exportação interrompida. " + textoLaudo(laudo)
            }
            laudo
        }
    }

    fun naPlanilha(p: PremissaXlsx, n: BigDecimal) = if (p.tipo == "decimal" && p.chave != "valor") n.divide(BigDecimal(100), MathContext.DECIMAL128) else n

    fun validacao(p: PremissaXlsx, celulas: String) = "<dataValidation type=\"${p.tipo}\" allowBlank=\"0\" showErrorMessage=\"1\" errorTitle=\"Fora do limite\" " +
        "error=\"${escaparXml(p.limites)}\" sqref=\"$celulas\"><formula1>${p.minimo}</formula1>" +
        "<formula2>${p.maximo}</formula2></dataValidation>"

    // Entradas: linha 2 em diante, uma premissa por linha, coluna B.
    val entradas = AbaXlsx(
        "Entradas",
        listOf(28, 20, 18, 34),
        listOf(cabecalho("Entrada", if (base) "Valor (célula amarela é editável)" else "Valor", "Unidade", "Limites")) +
            premissas.map { p ->
                listOf(
                    txt(p.rotulo),
                    num(naPlanilha(p, aprovados.getValue(p.chave)), if (base) p.editavel else p.fixo),
                    txt(p.unidade),
                    txt(p.limites)
                )
            },
        if (base) premissas.mapIndexed { i, p -> validacao(p, "B${i + 2}") } else emptyList()
    )

    // Cenários: linha 2 espelha Entradas; as demais têm entradas próprias.
    val abaCenarios = AbaXlsx(
        "Cenários",
        listOf(32) + premissas.map { 24 },
        listOf(cabecalho("Cenário", *premissas.map { "${it.rotulo} (${it.unidade})" }.toTypedArray())) +
            cenarios.mapIndexed { indice, c ->
                listOf(txt(c.nome)) + premissas.mapIndexed { j, p ->
                    val n = naPlanilha(p, c.numeros.getValue(p.chave))
                    when {
                        indice == 0 -> num(n, p.fixo, ref("Entradas", 1, j + 2))
                        else -> num(n, if (base) p.editavel else p.fixo)
                    }
                }
            },
        if (base && cenarios.size > 1) premissas.mapIndexed { j, p -> validacao(p, "${coluna(j + 1)}3:${coluna(j + 1)}${cenarios.size + 1}") } else emptyList()
    )

    val campos = laudos.firstOrNull()?.itens?.map { it.campo } ?: emptyList()
    fun titulo(c: CampoConferencia) = c.rotulo.replaceFirstChar { it.uppercase() } + " (R$)"
    val resultados = AbaXlsx(
        "Resultados",
        listOf(32) + campos.map { 26 }.ifEmpty { listOf(60) },
        if (!base) {
            listOf(cabecalho("Cenário", "Situação")) + cenarios.map { listOf(txt(it.nome), txt(limiteDoProduto(produto))) }
        } else {
            listOf(cabecalho("Cenário", *campos.map(::titulo).toTypedArray())) +
                cenarios.mapIndexed { indice, c ->
                    val linha = indice + 2
                    val celulas = premissas.indices.map { ref("Cenários", it + 1, linha) }
                    listOf(txt(c.nome)) + laudos[indice].itens.map { item ->
                        num(
                            item.exato.round(MathContext(15)),
                            DINHEIRO,
                            formulaDe(item.campo, celulas) { alvo ->
                                ref("Resultados", campos.indexOf(alvo) + 1, linha)
                            }
                        )
                    }
                }
        }
    )

    val formulas = AbaXlsx(
        "Fórmulas",
        listOf(32, 90),
        listOf(cabecalho("Resultado ou cenário", "Fórmula (texto explicativo)")) +
            campos.mapIndexed { j, campo ->
                val nomes = premissas.map { it.rotulo.lowercase() }
                listOf(txt(titulo(campo)), txt("Calculado: " + formulaDe(campo, nomes) { it.rotulo }.replace("IF(", "SE(")))
            } +
            cenarios.map { listOf(txt("Declarado · ${it.nome}"), txt("${it.formula} ${it.calculo}".trim())) }
    )

    val fonte = o.optString("fonte")
    val indices = o.optString("indices")
    val aprovacao = Instant.ofEpochMilli(f.data).atZone(fuso).toLocalDate()
    val fontes = AbaXlsx(
        "Fontes",
        listOf(32, 100),
        listOf(cabecalho("Item", "Conteúdo"), listOf(txt("Fonte declarada"), txt(fonte))) +
            listOfNotNull(indices.takeIf { it.isNotBlank() }?.let { listOf(txt("Índices oficiais"), txt(it)) }) +
            datasCitadas("$fonte $indices").map { listOf(txt("Data citada na fonte"), num(serialExcel(it), DATA)) } +
            listOf(listOf(txt("Data desta versão aprovada"), num(serialExcel(aprovacao), DATA)))
    )

    val resumo = AbaXlsx(
        "Resumo",
        listOf(24, 100),
        listOf(
            cabecalho("Tradutor PJ", "Resumo da simulação"),
            listOf(txt("Aviso"), txt(aviso, TITULO)),
            listOf(txt("Produto"), txt(produto)),
            listOf(txt("Cliente"), txt(f.cliente)),
            listOf(txt("Versão"), num(BigDecimal(f.versao), INTEIRO)),
            listOf(txt("Data da versão"), num(serialExcel(aprovacao), DATA)),
            listOf(txt("Explicação"), txt(o.optString("explicacao"))),
            listOf(txt("Risco"), txt(o.optString("risco"))),
            listOf(
                txt("Onde editar"),
                txt(
                    if (base) {
                        "Células amarelas: aba Entradas (valores aprovados) e aba Cenários (demais linhas). " +
                            "Cada linha de Resultados usa só a própria linha de Cenários."
                    } else {
                        "Esta planilha não tem células de simulação."
                    }
                )
            ),
            listOf(txt("Limites"), txt(limiteDoProduto(produto))),
            listOf(txt("Valores editados"), txt("Mudar uma célula cria uma exploração sua, não um explicador aprovado."))
        )
    )

    // Só texto: a origem é a do aprovado e não muda quando alguém edita uma célula.
    val origens = AbaXlsx(
        "Origens",
        listOf(34, 22, 30, 90),
        listOf(cabecalho("Número", "Valor", "Origem", "Detalhe")) +
            linhasDeOrigem(f, pronta).map { listOf(txt(it.nome), txt(it.valor), txt(it.rotulo), txt(it.detalhe)) } +
            rodapeDasOrigens(pronta).map { listOf(txt("Observação"), txt(""), txt(""), txt(it)) }
    )

    return empacotar(listOf(resumo, entradas, abaCenarios, resultados, formulas, fontes, origens))
}

/** Remove o que o XML 1.0 não aceita. */
private fun escaparXml(s: String): String {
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

/** Texto que um programa leria como fórmula (inclusive depois de salvar em CSV) ganha apóstrofo. */
private fun textoSeguro(s: String): String {
    val inicio = s.trimStart()
    val perigoso = inicio.isNotEmpty() && inicio[0] in "=+-@＝＋－＠" || s.startsWith("\t") || s.startsWith("\r")
    return (if (perigoso) "'$s" else s).take(32_000)
}

private fun xmlDaCelula(c: CelulaXlsx, endereco: String): String {
    val abre = "<c r=\"$endereco\" s=\"${c.estilo}\""
    return when {
        c.texto != null -> "$abre t=\"inlineStr\"><is><t xml:space=\"preserve\">${escaparXml(textoSeguro(c.texto))}</t></is></c>"
        else -> "$abre t=\"n\">" + (c.formula?.let { "<f>${escaparXml(it)}</f>" } ?: "") + "<v>${c.numero!!.toPlainString()}</v></c>"
    }
}

private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
private const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val NS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val TIPO = "application/vnd.openxmlformats-officedocument.spreadsheetml"

private fun xmlDaAba(aba: AbaXlsx): String {
    val colunas = aba.larguras.mapIndexed { i, w -> "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>" }.joinToString("")
    val linhas = aba.linhas.mapIndexed { i, linha ->
        "<row r=\"${i + 1}\">" + linha.mapIndexed { j, c -> xmlDaCelula(c, "${coluna(j)}${i + 1}") }.joinToString("") + "</row>"
    }.joinToString("")
    val validacoes = if (aba.validacoes.isEmpty()) {
        ""
    } else {
        "<dataValidations count=\"${aba.validacoes.size}\">${aba.validacoes.joinToString("")}</dataValidations>"
    }
    val impressao = escaparXml(aviso.replace("&", "&&"))
    return "$XML<worksheet xmlns=\"$NS\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr><cols>$colunas</cols>" +
        "<sheetData>$linhas</sheetData>$validacoes" +
        "<pageMargins left=\"0.4\" right=\"0.4\" top=\"0.9\" bottom=\"0.9\" header=\"0.3\" footer=\"0.3\"/>" +
        "<pageSetup paperSize=\"9\" orientation=\"landscape\" fitToWidth=\"1\" fitToHeight=\"0\"/>" +
        "<headerFooter><oddHeader>&amp;C$impressao</oddHeader><oddFooter>&amp;C$impressao</oddFooter></headerFooter></worksheet>"
}

private val ESTILOS_XLSX: String get() {
    fun xf(formato: Int, fonte: Int = 0, fundo: Int = 0) = "<xf numFmtId=\"$formato\" fontId=\"$fonte\" fillId=\"$fundo\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" " +
        "applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf>"
    // Ordem igual à dos índices: padrão, título, texto, três de edição, dinheiro, data, percentual, inteiro.
    val xfs = listOf(xf(0), xf(0, fonte = 1), xf(0), xf(4, fundo = 2), xf(1, fundo = 2), xf(164, fundo = 2), xf(4), xf(14), xf(164), xf(1))
    return "$XML<styleSheet xmlns=\"$NS\"><numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"0.00##%\"/></numFmts>" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>" +
        "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFF2B3\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"${xfs.size}\">${xfs.joinToString("")}</cellXfs>" +
        "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
}

private fun empacotar(abas: List<AbaXlsx>): ByteArray {
    val tipos = "$XML<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"$TIPO.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"$TIPO.styles+xml\"/>" +
        abas.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"$TIPO.worksheet+xml\"/>" } +
        "</Types>"
    val pacote = "http://schemas.openxmlformats.org/package/2006/relationships"
    val raiz = "$XML<Relationships xmlns=\"$pacote\"><Relationship Id=\"rId1\" Type=\"$NS_REL/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
    val rels = "$XML<Relationships xmlns=\"$pacote\">" +
        abas.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$NS_REL/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } +
        "<Relationship Id=\"rId${abas.size + 1}\" Type=\"$NS_REL/styles\" Target=\"styles.xml\"/></Relationships>"
    val livro = "$XML<workbook xmlns=\"$NS\" xmlns:r=\"$NS_REL\"><sheets>" +
        abas.mapIndexed { i, a -> "<sheet name=\"${a.nome}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") +
        "</sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>"

    val saida = ByteArrayOutputStream()
    ZipOutputStream(saida).use { zip ->
        fun parte(nome: String, conteudo: String) {
            zip.putNextEntry(ZipEntry(nome))
            zip.write(conteudo.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        parte("[Content_Types].xml", tipos)
        parte("_rels/.rels", raiz)
        parte("xl/workbook.xml", livro)
        parte("xl/_rels/workbook.xml.rels", rels)
        parte("xl/styles.xml", ESTILOS_XLSX)
        abas.forEachIndexed { i, a -> parte("xl/worksheets/sheet${i + 1}.xml", xmlDaAba(a)) }
    }
    return saida.toByteArray()
}
