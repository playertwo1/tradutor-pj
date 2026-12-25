package br.com.notefael.tradutorpj

import android.app.Application
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ModelosReusoTest {
    private val hoje = LocalDate.of(2026, 12, 12)
    private val marcadores = listOf(
        "Padaria Aurora Teste", "137911", "137.911", "8642753", "8.642.753", "413733", "139800", "1.37", "1,37",
        "NOTA-SECRETA-A", "METADADO-A", "QUxGQQ"
    )

    private fun registro() = JSONObject()
        .put("valor", 137911).put("prazo", 137).put("taxa", 1.37)
        .put("explicacao", "Padaria Aurora Teste paga R$ 137.911,00")
        .put("risco", "Sem garantia de contemplação")
        .put("fonte", "NOTA-SECRETA-A")
        .put("indices", "Banco Central do Brasil (Copom) · SGS 432 Selic · 10.5 % a.a. · referência 10/01/2025 · obtido 10/01/2025 · confirmado")
        .put("formula", "v/n").put("calculo", "137911/137")
        .put("anotacao", "NOTA-SECRETA-A").put("metadado", "METADADO-A")
        .put("cliente", "Padaria Aurora Teste")

    private fun legado() = Ficha("a", "grupo-a", "Consórcio", "Padaria Aurora Teste", 2, registro().toString(), 1_700_000_000_000, 2, 3, true)

    private fun envelope(js: String = JS): Ficha {
        val iniciais = registro().apply {
            remove("indices")
            remove("metadado")
            put("faturamentoMensal", 8642753)
        }
        val visual = JSONObject()
            .put("html", """<!-- NOTA-SECRETA-A --><h1>Padaria Aurora Teste</h1><p>Base R$ 137.911,00</p><img alt="logo" src="resource://logoPadariaAurora">""")
            .put("css", "/* NOTA-SECRETA-A */ h1{color:#123456}")
            .put("js", js)
            .put("recursos", JSONObject().put("logoPadariaAurora", "data:image/png;base64,QUxGQQ=="))
            .put("dadosIniciais", iniciais)
            .put(
                "controles",
                JSONArray().put(
                    JSONObject().put("id", "valor").put("tipo", "numero").put("unidade", "BRL")
                        .put("minimo", 1).put("maximo", 413733).put("valorInicial", 137911).put("resultadoIds", JSONArray().put("total"))
                )
            )
            .put(
                "resultados",
                JSONArray().put(
                    JSONObject().put("id", "total").put("unidade", "BRL")
                        .put("valorInicial", 139800.38).put("formula", "valor*(1+taxa)")
                )
            )
            .put("fontes", JSONArray().put(JSONObject().put("orgao", "Banco Central").put("referencia", "METADADO-A").put("data", "2025-01-10")))
            .put("limites", JSONObject().put("maximoExecucoes", 10).put("timeoutMs", 1000))
        val dados = JSONObject().put("formato", PacoteHibrido.VERSAO)
            .put("pedido", JSONObject().put("atendimentoId", "METADADO-A").put("revisaoOrigem", "a").put("idioma", "pt-BR").put("modo", "gerar"))
            .put("resposta", JSONObject().put("provedor", "ficticio").put("conteudo", "NOTA-SECRETA-A Padaria Aurora Teste 137911"))
            .put("visual", visual)
        return legado().copy(dados = dados.toString())
    }

    private fun criado(origem: Ficha, caminho: CaminhoReuso): Ficha {
        val r = reusar(caminho, origem, hoje = hoje, agora = 1_800_000_000_000)
        assertTrue(r.toString(), r is ResultadoReuso.Criado)
        return (r as ResultadoReuso.Criado).ficha
    }

    private fun semMarcadores(nome: String, texto: String) = marcadores.forEach { assertFalse("$nome contém $it", texto.contains(it, ignoreCase = true)) }

    private fun conferirSaidas(b: Ficha) {
        semMarcadores("dados", b.dados)
        semMarcadores("ficha", b.cliente + b.grupo + b.produto)
        semMarcadores("HTML", htmlParaLeitor(b))
        semMarcadores("prévia clara", htmlParaLeitor(b, false))
        semMarcadores("prévia escura", htmlParaLeitor(b, true))
        semMarcadores("dados para cliente", dadosParaCliente(b.dadosDoLeitor(), visualEmbutido(b.dados) != null).toString())
        val aprovada = b.copy(aprovada = true)
        semMarcadores("HTML do cliente", htmlDoCliente(aprovada))
        semMarcadores("PDF", blocosDoPdf(aprovada).toString())
        semMarcadores("acervo", acervoParaJson(listOf(aprovada)))
        semMarcadores("nome do arquivo", nomeArquivo(b.produto, b.cliente, b.versao, false))
    }

    @Test fun m524_casoBDeRegistroPadraoNaoCarregaMarcadoresDeA() {
        for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
            val a = legado()
            val antes = a.copy()
            val b = criado(a, caminho)
            assertNotEquals(a.id, b.id)
            assertNotEquals(a.grupo, b.grupo)
            assertFalse(b.aprovada)
            assertEquals(1, b.versao)
            assertEquals(antes, a)
            conferirSaidas(b)
        }
    }

    @Test fun m524_casoBHibridoConservaInteracaoSemMarcadores() {
        for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
            val a = envelope()
            val antes = a.dados
            val b = criado(a, caminho)
            val js = visualEmbutido(b.dados)!!.getString("js")
            assertTrue(js, js.contains("el('resultado').textContent=base+d.valor"))
            assertTrue(js, js.contains("'http://exemplo'"))
            assertTrue(PacoteHibrido.ler(b.dados) is PacoteHibrido.Leitura.Novo)
            assertEquals(antes, a.dados)
            conferirSaidas(b)
        }
    }

    @Test fun anoNoTextoFicaMasValorNaMesmaFaixaSai() {
        val dados = JSONObject(envelope().dados)
        val visual = dados.getJSONObject("visual")
        visual.put("html", visual.getString("html") + "<p>Simulação de 2025, base 10/01/2025</p><p>Entrada 2050, taxa fixa 2.075,00 e caixa 1987</p>")
        visual.getJSONObject("dadosIniciais")
            .put("explicacao", "Plano de 2025 com entrada de R$ 2050 e custo de 2.075,00")
            .put("faturamentoMensal", 1987)
        for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
            val html = JSONObject(criado(legado().copy(dados = dados.toString()), caminho).dados).getJSONObject("visual").getString("html")
            assertTrue(html, html.contains("Simulação de 2025, base 10/01/2025"))
            for (valor in listOf("2050", "2.075", "1987")) assertFalse("$valor ficou em $html", html.contains(valor))
        }
    }

    @Test fun formulaDoVisualPreservaConstanteMasLimpaValorDoAtendimento() {
        val dados = JSONObject(envelope().dados)
        val resultados = dados.getJSONObject("visual").getJSONArray("resultados")
        resultados.getJSONObject(0).put("formula", "valor*1.18+137911")
        for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
            val copia = criado(legado().copy(dados = dados.toString()), caminho)
            val formula = JSONObject(copia.dados).getJSONObject("visual").getJSONArray("resultados").getJSONObject(0).getString("formula")
            assertEquals("valor*1.18+10000", formula)
            conferirSaidas(copia)
        }
    }

    @Test fun valorQueSoExisteNaFormulaNaoVaiParaACopia() {
        val dados = JSONObject(envelope().dados)
        val visual = dados.getJSONObject("visual")
        visual.put("html", visual.getString("html") + "<p>Saldo após 2.350,75</p>")
        visual.getJSONArray("resultados").getJSONObject(0).put("formula", "valor*1.18+parcela - 2350.75")
        for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
            val copia = criado(legado().copy(dados = dados.toString()), caminho)
            val formula = JSONObject(copia.dados).getJSONObject("visual").getJSONArray("resultados").getJSONObject(0).getString("formula")
            assertEquals("valor*1.18+parcela - 0", formula)
            for (valor in listOf("2350", "2.350")) assertFalse("$valor ficou em ${copia.dados}", copia.dados.contains(valor))
            conferirSaidas(copia)
        }
    }

    @Test fun adaptarMantemTextoSemParticularidadeEReutilizarNao() {
        fun risco(c: CaminhoReuso) = JSONObject(criado(legado(), c).dados).getString("risco")
        assertEquals("Sem garantia de contemplação", risco(CaminhoReuso.ADAPTAR_COPIA))
        assertNotEquals("Sem garantia de contemplação", risco(CaminhoReuso.REUTILIZAR_ESTRUTURA))
    }

    @Test fun falhaPrevista_numeroEmIdentificadorRecusaACopia() {
        for (js in listOf("var total137911=1;", "var total_137911=1;")) {
            val r = reusar(CaminhoReuso.ADAPTAR_COPIA, envelope(js), hoje = hoje)
            assertTrue(js, r is ResultadoReuso.Recusado)
            semMarcadores("motivo", (r as ResultadoReuso.Recusado).motivo)
        }
    }

    @Test fun doZeroNaoCopiaERascunhoNaoServeDeBase() {
        assertEquals(ResultadoReuso.DoZero, reusar(CaminhoReuso.DO_ZERO, legado()))
        assertTrue(reusar(CaminhoReuso.ADAPTAR_COPIA, legado().copy(aprovada = false)) is ResultadoReuso.Recusado)
    }

    @Test fun sugereSoAprovadosDoProdutoEExplica() {
        val a = legado()
        val fichas = listOf(a, a.copy(id = "r", grupo = "g-r", aprovada = false), a.copy(id = "s", grupo = "g-s", produto = "Antecipação"))
        val s = sugerirEstruturas(fichas, PedidoDeReuso("Consórcio", setOf("valor", "prazo"), false), memoriaLigada = true).single()
        assertEquals("a", s.origem.id)
        assertTrue(s.porques.any { it == "Mesmo produto: Consórcio" })
        assertTrue(s.porques.any { it == "Campos em comum: prazo, valor" })
        assertTrue(s.porques.any { it.startsWith("Mesmo formato pedido") })
        semMarcadores("porquês", s.porques.joinToString())
    }

    @Test fun memoriaDesligadaNaoSugereOutroAtendimento() {
        val fichas = listOf(legado(), envelope().copy(id = "c", grupo = "grupo-c"))
        val pedido = PedidoDeReuso("Consórcio")
        assertTrue(sugerirEstruturas(fichas, pedido, memoriaLigada = false).isEmpty())
        assertTrue(sugerirEstruturas(fichas, pedido, memoriaLigada = false, grupoAtual = "novo").isEmpty())
        assertEquals(listOf("grupo-c"), sugerirEstruturas(fichas, pedido, false, "grupo-c").map { it.origem.grupo })
    }

    @Test fun revalidaDataLimitesEDependencias() {
        val velha = revalidarReuso(legado(), hoje)
        assertTrue(velha.referencias.any { it.contains("SGS 432") && it.contains("10/01/2025") })
        assertEquals(2, velha.dependencias.size)
        assertTrue(velha.limites.isEmpty())
        assertTrue(revalidarReuso(envelope(), hoje).referencias.any { it.contains("fonte 1") })
        val fora = legado().copy(dados = registro().put("prazo", 5000).toString(), prompt = promptVersao, modelo = modeloVersao)
        val r = revalidarReuso(fora, hoje)
        assertTrue(r.limites.any { it.startsWith("Prazo") })
        assertTrue(r.dependencias.isEmpty())
    }

    private companion object {
        const val JS = "// NOTA-SECRETA-A\nvar base=137911; var quem='Padaria Aurora Teste'; var u='http://exemplo'; " +
            "el('resultado').textContent=base+d.valor/* METADADO-A */;"
    }
}
