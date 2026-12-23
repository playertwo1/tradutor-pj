package br.com.notefael.tradutorpj

import android.app.Application
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** M52.4 · Caso B criado de A: nenhuma saída de B leva marcador de A. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ModelosSaidasTest {
    private val hoje = LocalDate.of(2026, 12, 12)
    private val medida = MedidaTexto { t, tamanho, _ -> t.length * tamanho / 2 }
    private val parcelaDeA = reais(resultadoEsperado("Consórcio", 137911.0, 137, 1.37, 0.0)!!).substringAfter('$').trim { it.isWhitespace() || it == '\u00a0' }
    private val marcadores = listOf(
        "Aurora", "137911", "137.911", "8642753", "8.642.753", "413733", "139800", "139.800", "1.37", "1,37", "NOTA-SECRETA-A",
        "METADADO-A", "REGRA-SECRETA-A", "10/01/2025", "2025-01-10", "QUxGQQ"
    )

    private fun registro() = JSONObject()
        .put("valor", 137911).put("prazo", 137).put("taxa", 1.37)
        .put("explicacao", "Padaria Aurora Teste paga R$ 137.911,00")
        .put("risco", "Sem garantia de contemplação")
        .put("fonte", "Proposta NOTA-SECRETA-A da Padaria Aurora Teste")
        .put("indices", "Banco Central do Brasil (Copom) · SGS 432 Selic · 10.5 % a.a. · referência 10/01/2025 · obtido 10/01/2025 · confirmado")
        .put("formula", "Crédito × (1 + administração) ÷ prazo").put("calculo", "137911 × 1,0137 ÷ 137")
        .put("resultado", 1020.44)
        .put("informados", JSONArray().put("valor").put("prazo").put("taxa"))
        .put("anotacao", "NOTA-SECRETA-A").put("metadado", "METADADO-A").put("regrasUsadas", JSONArray().put("REGRA-SECRETA-A"))

    private fun ficha(produto: String, o: JSONObject) = Ficha("a", "grupo-a", produto, "Padaria Aurora Teste", 2, o.toString(), 1_700_000_000_000, 2, 3, true)

    private fun consorcio() = ficha("Consórcio", registro())

    private fun comCenarios(): Ficha {
        fun cenario(nome: String) = JSONObject().put("nome", nome).put("valor", 137911).put("prazo", 137).put("taxa", 1.37)
            .put("formula", "Price").put("calculo", "137911 em 137 vezes")
        return ficha("Investimento", registro().put("cenarios", JSONArray().put(cenario("Padaria Aurora Teste curto")).put(cenario("Padaria Aurora Teste longo"))))
    }

    private fun hibrido(recurso: String = "logo"): Ficha {
        val iniciais = registro().put("faturamentoMensal", 8642753)
        // O pacote híbrido só aceita números e textos nos dados iniciais.
        listOf("metadado", "informados", "regrasUsadas").forEach(iniciais::remove)
        val visual = JSONObject()
            .put("html", """<!-- NOTA-SECRETA-A --><h1>Padaria Aurora Teste</h1><p>Base R$ 137.911,00</p><img alt="logo" src="resource://$recurso">""")
            .put("css", "/* NOTA-SECRETA-A */ h1{color:#123456}")
            .put("js", "// REGRA-SECRETA-A\nvar base=137911; var quem='Padaria Aurora Teste';")
            .put("recursos", JSONObject().put(recurso, "data:image/png;base64,QUxGQQ=="))
            .put("dadosIniciais", iniciais)
            .put(
                "controles",
                JSONArray().put(
                    JSONObject().put("id", "valor").put("tipo", "numero").put("unidade", "BRL")
                        .put("minimo", 1).put("maximo", 413733).put("valorInicial", 137911).put("resultadoIds", JSONArray().put("total"))
                )
            )
            .put("resultados", JSONArray().put(JSONObject().put("id", "total").put("unidade", "BRL").put("valorInicial", 139800).put("formula", "valor*(1+taxa)")))
            .put("fontes", JSONArray().put(JSONObject().put("orgao", "Banco Central").put("referencia", "METADADO-A").put("data", "2025-01-10")))
            .put("limites", JSONObject().put("maximoExecucoes", 10).put("timeoutMs", 1000))
        val dados = JSONObject().put("formato", PacoteHibrido.VERSAO)
            .put("pedido", JSONObject().put("atendimentoId", "METADADO-A").put("revisaoOrigem", "a").put("idioma", "pt-BR").put("modo", "gerar"))
            .put("resposta", JSONObject().put("provedor", "ficticio").put("conteudo", "NOTA-SECRETA-A Padaria Aurora Teste 137911"))
            .put("visual", visual)
        return ficha("Consórcio", dados)
    }

    private fun zip(bytes: ByteArray): String {
        val partes = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val xml = z.readBytes().toString(Charsets.UTF_8)
                // O XML cru pega atributos; sem as marcas, pega texto partido em vários trechos.
                partes.append(e.name).append('\n').append(xml).append('\n').append(xml.replace(Regex("<[^>]+>"), " ")).append('\n')
            }
        }
        return partes.toString()
    }

    private fun texto(cards: List<CardExplicador>) = cards.joinToString(" ") { c -> c.secao + " " + c.cenario + " " + c.linhas.joinToString(" ") { it.texto } }

    /** Todas as saídas atuais do explicador, pelo nome. */
    private fun saidas(f: Ficha): Map<String, String> {
        val cenarios = cenariosDePreparacao(f)
        val material = prepararHtml(f, cenarios, VersaoMaterial.INTERATIVA)
        val roteiro = roteiroDoVideo(f)
        val indices = listOf<Int?>(null) + cenariosDeExportacao(f.produto, f.dados).indices
        // O JSON escapa "/" como "\/" (e duas vezes no pacote): sem isto a data passaria despercebida.
        return linkedMapOf(
            "dados" to f.dados + " " + f.cliente + " " + f.grupo,
            "HTML do cliente" to indices.joinToString { htmlDoCliente(f, it) },
            "HTML do material" to material.html,
            "PDF" to indices.joinToString { blocosDoPdf(f, it).toString() },
            "mensagem" to TomMensagem.entries.filter { it != TomMensagem.PERSONALIZADO }.joinToString("\n") { mensagemDeEnvio(material, it) },
            "cards" to indices.joinToString { texto(montarCards(f, medida, it)) },
            "imagem única" to indices.joinToString { texto(listOf(montarImagemUnica(f, medida, it))) },
            "PowerPoint" to indices.joinToString { zip(gerarPowerPoint(f, it, ZoneOffset.UTC)) },
            "Excel" to zip(gerarExcel(f, ZoneOffset.UTC)),
            "roteiro do vídeo" to roteiro.toString(),
            "legendas do vídeo" to roteiro.cenas.joinToString(" ") { c -> listOf(c.titulo, c.subtitulo, c.destaque, c.linhas.joinToString(" "), c.barras.joinToString { it.legenda + " " + it.valor }).joinToString(" ") },
            "nomes de arquivo" to listOf(material.arquivo, nomePowerPoint(f), nomeExcel(f), nomeVideo(f)).joinToString(),
            "acervo" to acervoParaJson(listOf(f)),
            "exportação portável" to exportarPortavel(AcervoLocal(listOf(f), favoritos = setOf(f.grupo))).texto,
            "registro de preparação" to preparacoesParaJson(listOf(registroDoExplicador("p", 1, f, FormatoCentral.PDF), registrarPreparacao("m", 1, material, FormatoCentral.HTML)))
        ).mapValues { it.value.replace("\\", "") }
    }

    /**
     * Comportamento atual, não um ideal: desde 7c5a27f (decisão do autor, dados fictícios) a adaptação procura só
     * o nome completo do cliente. Pedaço do nome em texto sem número (adaptação) ou em id de recurso do visual
     * (os dois caminhos) segue para a cópia, que nasce rascunho.
     */
    @Test fun pedacoDoNomeAindaSegueParaACopia() {
        val a = ficha("Consórcio", registro().put("risco", "O caixa da Aurora aperta em março"))
        fun risco(c: CaminhoReuso) = JSONObject((reusar(c, a, hoje = hoje) as ResultadoReuso.Criado).ficha.dados).getString("risco")
        assertEquals("O caixa da Aurora aperta em março", risco(CaminhoReuso.ADAPTAR_COPIA))
        assertFalse(risco(CaminhoReuso.REUTILIZAR_ESTRUTURA).contains("Aurora"))
        val b = reusar(CaminhoReuso.REUTILIZAR_ESTRUTURA, hibrido("logoAurora"), hoje = hoje)
        assertTrue((b as ResultadoReuso.Criado).ficha.dados.contains("logoAurora"))
    }

    /** A cópia nasce com números ilustrativos: nenhum pode aparecer como informado pelo gerente. */
    @Test fun numeroIlustrativoDaCopiaNaoApareceComoInformado() {
        fun origens(f: Ficha) = origensDoExplicador(f).filter { it.campo in setOf("valor", "prazo", "taxa") || it.campo.startsWith("cenário") }
        for (a in listOf(consorcio(), comCenarios(), hibrido())) {
            assertTrue(origens(a).any { it.origem == OrigemNumero.INFORMADA })
            val b = (reusar(CaminhoReuso.REUTILIZAR_ESTRUTURA, a, hoje = hoje) as ResultadoReuso.Criado).ficha
            assertTrue(origens(b).size >= 3)
            assertEquals(setOf(OrigemNumero.NAO_CONFIRMADA), origens(b).map { it.origem }.toSet())
        }
        val b = (reusar(CaminhoReuso.REUTILIZAR_ESTRUTURA, consorcio(), valores = mapOf("valor" to 50000.0), hoje = hoje) as ResultadoReuso.Criado).ficha
        assertEquals(listOf("valor"), origens(b).filter { it.origem == OrigemNumero.INFORMADA }.map { it.campo })
    }

    private fun conferir(a: Ficha) {
        val antes = a.copy()
        val saidasDeA = saidas(a)
        // Prova de que a busca enxerga: cada marcador está em A, e toda saída de A leva algum.
        listOf("Aurora", "137911", "137.911", "NOTA-SECRETA-A", "METADADO-A", "REGRA-SECRETA-A", "10/01/2025")
            .forEach { assertTrue("A.dados sem $it", saidasDeA.getValue("dados").contains(it)) }
        saidasDeA.forEach { (nome, s) ->
            // O registro de preparação guarda só premissas; nomes de arquivo, só o nome.
            if (nome != "registro de preparação") assertTrue("A: $nome sem o cliente", s.contains("Aurora", ignoreCase = true))
            if (nome != "nomes de arquivo") assertTrue("A: $nome sem valor", listOf("137911", "137.911").any { it in s })
        }
        for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
            val r = reusar(caminho, a, hoje = hoje, agora = 1_800_000_000_000)
            assertTrue("$caminho: $r", r is ResultadoReuso.Criado)
            val b = (r as ResultadoReuso.Criado).ficha
            assertFalse(b.aprovada)
            assertNotEquals(a.grupo, b.grupo)
            // As saídas só existem depois da aprovação (D7).
            val saidasDeB = saidas(b.copy(aprovada = true))
            assertEquals(saidasDeA.keys, saidasDeB.keys)
            val vazamentos = saidasDeB.flatMap { (nome, s) ->
                (marcadores + parcelaDeA).filter { s.contains(it, ignoreCase = true) }.map { "$nome: $it" }
            }
            assertEquals("$caminho", emptyList<String>(), vazamentos)
        }
        assertEquals(antes, a)
        val depois = saidas(a)
        // O Excel e a exportação levam o relógio; o resto tem de sair igual.
        saidasDeA.keys.filter { it in setOf("dados", "HTML do cliente", "HTML do material", "PDF", "mensagem", "cards", "imagem única", "roteiro do vídeo", "acervo") }
            .forEach { assertEquals(it, saidasDeA[it], depois[it]) }
    }

    @Test fun m524_consorcioEmTodasAsSaidas() {
        assertTrue("parcela de A ausente: $parcelaDeA", blocosDoPdf(consorcio()).toString().contains(parcelaDeA))
        conferir(consorcio())
    }

    @Test fun m524_cenariosEmTodasAsSaidas() = conferir(comCenarios())

    @Test fun m524_visualHibridoEmTodasAsSaidas() = conferir(hibrido())
}
