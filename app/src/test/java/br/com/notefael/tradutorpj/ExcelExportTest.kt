package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class ExcelExportTest {
    private val data = LocalDate.of(2026, 12, 12).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun dados(valor: Any = 120000, prazo: Int = 24, taxa: Any = 1.5) = JSONObject().put("valor", valor).put("prazo", prazo)
        .put("taxa", taxa).put("reserva", 2).put("lance", 10).put("explicacao", "Explicação fictícia").put("risco", "Risco fictício")
        .put("fonte", "Banco Central, série 4390, 10/12/2026").put("formula", "Price").put("calculo", "cálculo fictício")

    private fun cenario(nome: String, valor: Int, prazo: Int = 12, taxa: Double = 2.0) = JSONObject().put("nome", nome).put("valor", valor).put("prazo", prazo).put("taxa", taxa).put("formula", "f").put("calculo", "c")

    private fun ficha(o: JSONObject = dados(), produto: String = "SAC × Price", aprovada: Boolean = true) = Ficha(grupo = "g", produto = produto, cliente = "Padaria Exemplo", versao = 2, dados = o.toString(), data = data, aprovada = aprovada)

    private fun gerar(f: Ficha) = gerarExcel(f, ZoneOffset.UTC)

    // ---- leitura do XML gerado ----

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

    private data class Lida(val tipo: String, val texto: String, val formula: String?, val estilo: Int)

    /** Chave "Aba!A1", depois de validar que todo XML é bem formado. */
    private fun celulas(bytes: ByteArray): Map<String, Lida> {
        val p = partes(bytes)
        p.values.forEach { xml(it) }
        val saida = linkedMapOf<String, Lida>()
        xml(p.getValue("xl/workbook.xml")).todos("sheet").forEachIndexed { i, s ->
            xml(p.getValue("xl/worksheets/sheet${i + 1}.xml")).todos("c").forEach { c ->
                val f = c.todos("f").firstOrNull()?.textContent
                val texto = (c.todos("t").firstOrNull() ?: c.todos("v").first()).textContent
                saida[s.getAttribute("name") + "!" + c.getAttribute("r")] = Lida(c.getAttribute("t"), texto, f, c.getAttribute("s").toInt())
            }
        }
        return saida
    }

    // ---- avaliador independente do subconjunto usado: + - * / ^ = IF e referências ----

    private fun avaliar(cels: Map<String, Lida>, chave: String, trocas: Map<String, Double> = emptyMap()): Double {
        trocas[chave]?.let { return it }
        val c = cels.getValue(chave)
        val formula = c.formula ?: return c.texto.toDouble()
        val tokens = Regex("""'[^']+'![A-Z]+\d+|IF|\d+(?:\.\d+)?|[-+*/^=(),]""").findAll(formula).map { it.value }.toList()
        assertEquals("fórmula fora do subconjunto: $formula", formula, tokens.joinToString(""))
        var i = 0
        fun olhar() = tokens.getOrNull(i)
        fun comer() = tokens[i++]

        // Devolve funções para o IF avaliar só o ramo escolhido.
        fun expressao(): () -> Double {
            fun atomo(): () -> Double {
                val t = comer()
                return when {
                    t == "-" -> atomo().let { a -> { -a() } }
                    t == "(" -> expressao().also { comer() }
                    t == "IF" -> {
                        comer()
                        val cond = expressao()
                        comer()
                        val sim = expressao()
                        comer()
                        val nao = expressao()
                        comer()
                        ({ if (cond() != 0.0) sim() else nao() })
                    }
                    t.startsWith("'") -> ({ avaliar(cels, t.replace("'", ""), trocas) })
                    else -> ({ t.toDouble() })
                }
            }
            fun potencia(): () -> Double {
                var a = atomo()
                while (olhar() == "^") {
                    comer()
                    val x = a
                    val b = atomo()
                    a = { x().pow(b()) }
                }
                return a
            }
            fun termo(): () -> Double {
                var a = potencia()
                while (olhar() == "*" || olhar() == "/") {
                    val op = comer()
                    val x = a
                    val b = potencia()
                    a = if (op == "*") {
                        ({ x() * b() })
                    } else {
                        (
                            {
                                val d = b()
                                check(d != 0.0) { "divisão por zero" }
                                x() / d
                            }
                            )
                    }
                }
                return a
            }
            fun soma(): () -> Double {
                var a = termo()
                while (olhar() == "+" || olhar() == "-") {
                    val op = comer()
                    val x = a
                    val b = termo()
                    a = if (op == "+") ({ x() + b() }) else ({ x() - b() })
                }
                return a
            }
            val a = soma()
            if (olhar() != "=") return a
            comer()
            val b = soma()
            return { if (a() == b()) 1.0 else 0.0 }
        }
        return expressao()()
    }

    private fun conferirComKotlin(produto: String, o: JSONObject) {
        val cels = celulas(gerar(ficha(o, produto)))
        val laudo = laudoDosNumeros(
            produto,
            BigDecimal(o.get("valor").toString()),
            o.getInt("prazo"),
            BigDecimal(o.get("taxa").toString()),
            BigDecimal("2"),
            BigDecimal("10")
        )
        laudo.itens.forEachIndexed { j, item ->
            val chave = "Resultados!${'B' + j}2"
            assertNotNull(cels.getValue(chave).formula)
            assertEquals("$produto ${item.campo}", item.exato.toDouble(), avaliar(cels, chave), 0.005)
            assertEquals(item.exato.toDouble(), cels.getValue(chave).texto.toDouble(), 0.005)
        }
    }

    @Test fun formulasBatemComRecalculoInclusiveTaxaZero() {
        for (produto in produtos) for (taxa in listOf(1.5, 0)) conferirComKotlin(produto, dados(taxa = taxa))
    }

    @Test fun alterarPremissaRecalculaSoOCenarioCerto() {
        val o = dados().put("cenarios", JSONArray().put(cenario("Curto", 50000)).put(cenario("Longo", 80000, 48)))
        val cels = celulas(gerar(ficha(o, "Capital de giro")))
        fun parcelas(trocas: Map<String, Double>) = (2..4).map { avaliar(cels, "Resultados!B$it", trocas) }
        val antes = parcelas(emptyMap())
        val aprovado = parcelas(mapOf("Entradas!B2" to 240000.0))
        assertEquals(antes[0] * 2, aprovado[0], 1e-6)
        assertEquals(antes.drop(1), aprovado.drop(1))
        val curto = parcelas(mapOf("Cenários!B3" to 100000.0))
        assertEquals(antes[1] * 2, curto[1], 1e-6)
        assertEquals(listOf(antes[0], antes[2]), listOf(curto[0], curto[2]))
    }

    @Test fun numerosNumericosUnidadesEAbas() {
        val bytes = gerar(ficha(dados(valor = 1234.56)))
        val cels = celulas(bytes)
        assertEquals(
            listOf("Resumo", "Entradas", "Cenários", "Resultados", "Fórmulas", "Fontes", "Origens"),
            xml(partes(bytes).getValue("xl/workbook.xml")).todos("sheet").map { it.getAttribute("name") }
        )
        assertEquals(Lida("n", "1234.56", null, 3), cels["Entradas!B2"])
        assertEquals("n", cels.getValue("Entradas!B3").tipo)
        assertEquals("0.015", cels.getValue("Entradas!B4").texto)
        assertEquals("% ao mês", cels.getValue("Entradas!C4").texto)
        assertEquals("Parcela Price (R$)", cels.getValue("Resultados!B1").texto)
        // Vírgula brasileira é só exibição: nenhum valor gravado usa vírgula.
        assertTrue(cels.values.filter { it.tipo == "n" }.none { ',' in it.texto })
        assertTrue(partes(bytes).getValue("xl/styles.xml").contains("fullCalcOnLoad").not())
        assertTrue(partes(bytes).getValue("xl/workbook.xml").contains("fullCalcOnLoad=\"1\""))
    }

    @Test fun datasSaoSeriaisComFormato() {
        val bytes = gerar(ficha())
        val datas = celulas(bytes).filter { it.key.startsWith("Fontes!B") && it.value.estilo == 7 }.values.map { it.texto }
        assertEquals(listOf("46366", "46368"), datas)
        val lido = lerPlanilha(bytes)
        assertNull(lido.recusa)
        assertTrue(lido.folhas.flatMap { it.valores }.any { it.data && it.exibicao == "12/12/2026" })
    }

    @Test fun avisoNoResumoENaImpressao() {
        val bytes = gerar(ficha())
        assertEquals(aviso, celulas(bytes).getValue("Resumo!B2").texto)
        partes(bytes).filterKeys { it.startsWith("xl/worksheets/") }.values.forEach { folha ->
            val raiz = xml(folha)
            for (tag in listOf("oddHeader", "oddFooter")) assertEquals("&C$aviso", raiz.todos(tag).single().textContent)
        }
        assertTrue(celulas(bytes).getValue("Resumo!B9").texto.contains("amarelas"))
        assertTrue(partes(bytes).getValue("xl/worksheets/sheet2.xml").contains("<dataValidation "))
    }

    @Test fun textoNaoConfiavelNaoViraFormulaNemLink() {
        val ruins = listOf("=HYPERLINK(\"http://exemplo.invalid\")", "+1+1", "-2+3", "@SUM(A1)", "  =1+1", "\t=1")
        val lista = JSONArray()
        ruins.forEach { lista.put(cenario(it, 1000).put("formula", it)) }
        val bytes = gerar(ficha(dados().put("risco", "=cmd|' /C calc'!A0").put("cenarios", lista), "Investimento"))
        val cels = celulas(bytes)
        ruins.forEachIndexed { i, ruim ->
            val c = cels.getValue("Cenários!A${i + 3}")
            assertEquals(Lida("inlineStr", "'$ruim", null, 2), c)
        }
        assertTrue(cels.values.filter { it.tipo == "inlineStr" }.none { it.formula != null || it.texto.trimStart().startsWith("=") })
        // Tema sem fórmula comprovada: só o espelho de Entradas.
        assertTrue(cels.values.mapNotNull { it.formula }.all { it.matches(Regex("'Entradas'!B\\d")) })
        val p = partes(bytes)
        assertTrue(p.keys.none { "externalLink" in it })
        assertTrue(p.values.none { "TargetMode" in it || "<hyperlink" in it })
    }

    @Test fun rascunhoEDivergenciaRecusados() {
        assertThrows(IllegalArgumentException::class.java) { gerar(ficha(aprovada = false)) }
        val erro = assertThrows(IllegalArgumentException::class.java) { gerar(ficha(dados().put("resultado", 1.0))) }
        assertTrue(erro.message!!.startsWith("Exportação interrompida"))
        assertThrows(IllegalArgumentException::class.java) { gerar(ficha(dados(prazo = 0))) }
        val certo = resultadoEsperado("SAC × Price", 120000.0, 24, 1.5, 0.0)!!
        assertTrue(gerar(ficha(dados().put("resultado", Math.round(certo * 100) / 100.0))).isNotEmpty())
    }

    @Test fun nomeDoArquivo() {
        assertEquals("Tradutor-PJ-SAC-Price-Padaria-Exemplo-v2.xlsx", nomeExcel(ficha()))
    }
}
