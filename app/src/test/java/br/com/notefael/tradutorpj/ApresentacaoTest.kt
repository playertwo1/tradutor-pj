package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M20 · Controles ao vivo. JVM, sem WebView e sem rede. */
class ApresentacaoTest {
    private fun consorcio(lance: Double = 20.0, prazo: Int = 120, taxa: Double = 16.0, limite: Double? = null) = JSONObject()
        .put("produto", "Consórcio")
        .put("cliente", "Padaria Aurora Ltda")
        .put("valor", 200000)
        .put("prazo", prazo)
        .put("taxa", taxa)
        .put("reserva", 2)
        .put("lance", lance)
        .put("explicacao", "Carta fictícia da Padaria Aurora")
        .put("risco", "Pode não ser contemplado")
        .put("fonte", "Banco Central, série ilustrativa")
        .put("formula", "Crédito × (1 + administração + reserva) ÷ prazo")
        .put("calculo", "200000 × 1,18 ÷ 120")
        .apply { if (limite != null) put("limiteValor", limite) }

    @Test fun extremosDosSlidersFicamNoMinimoENoMaximo() {
        val origem = consorcio()
        assertEquals(1.0, explorarControle("valor", -50.0, origem), 0.0)
        assertEquals(600_000.0, explorarControle("valor", 9_000_000.0, origem), 0.0)
        assertEquals(250_000.0, explorarControle("valor", 9_000_000.0, consorcio(limite = 250_000.0)), 0.0)
        assertEquals(1.0, explorarControle("prazo", 0.0, origem), 0.0)
        assertEquals(360.0, explorarControle("prazo", 9_999.0, origem), 0.0)
        assertEquals(500.0, explorarControle("prazo", 9_999.0, consorcio(prazo = 500)), 0.0)
        assertEquals(0.0, explorarControle("taxa", -1.0, origem), 0.0)
        assertEquals(40.0, explorarControle("taxa", 80.0, origem), 0.0)
        assertEquals(55.0, explorarControle("taxa", 80.0, consorcio(taxa = 55.0)), 0.0)
        assertEquals(10.0, explorarControle("taxa", 80.0, consorcio(taxa = 1.0).put("produto", "SAC × Price")), 0.0)
        assertEquals(0.0, explorarControle("reserva", -4.0, origem), 0.0)
        assertEquals(20.0, explorarControle("reserva", 80.0, origem), 0.0)
        assertEquals(0.0, explorarControle("lance", -5.0, origem), 0.0)
        assertEquals(100.0, explorarControle("lance", 140.0, origem), 0.0)

        val saida = JSONObject(explorar(origem.toString(), mapOf("lance" to 140.0, "valor" to -1.0, "formula" to 1.0)))
        assertEquals(100.0, saida.getDouble("lance"), 0.0)
        assertEquals(1.0, saida.getDouble("valor"), 0.0)
        assertEquals("Crédito × (1 + administração + reserva) ÷ prazo", saida.getString("formula"))
    }

    @Test fun voltarSaiDaTelaCheiaERestauraAsBarras() {
        assertEquals(BarrasSistema.IMERSIVA, barrasDaTela("Apresentar", true))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Apresentar", false))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Revisar", true))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Compartilhar com o cliente", true))
        assertTrue(manterTelaAcesa("Apresentar", true))
        assertFalse(manterTelaAcesa("Apresentar", false))
        assertFalse(manterTelaAcesa("Revisar", true))
        assertFalse(manterTelaAcesa("Compartilhar com o cliente", true))
        assertEquals(BarrasSistema.VISIVEL, barrasAposVoltar())
        val chrome = chromeDaApresentacao("Apresentar", true)
        assertTrue(chrome.fechar)
        assertTrue(chrome.compartilhar)
        assertFalse(chrome.notas)
        assertFalse(chrome.laudo)
        assertFalse(chrome.historico)
        assertFalse(chrome.edicao)
    }

    @Test fun apresentacaoSemRedeUsaODocumentoLocal() {
        assertTrue(podeApresentarSemRede(temDocumentoLocal = true))
        assertFalse(podeApresentarSemRede(temDocumentoLocal = false))
        assertTrue(leitorBloqueiaRede())
        val script = scriptAplicarEstado("""{"lance":100,"cliente":"Padaria d'Aurora"}""")
        assertTrue(script.contains("atualizar"))
        assertFalse(script.contains("http://"))
        assertFalse(script.contains("https://"))
    }

    @Test fun restaurarVoltaAoOriginalEIdentificaOCenario() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("lance" to 40.0))
        assertEquals("Cenário: exploração", cenarioAtual(explorado, aprovado))
        assertEquals(40.0, JSONObject(explorado).getDouble("lance"), 0.0)
        val restaurado = restaurarValores(aprovado)
        assertEquals(aprovado, restaurado)
        assertEquals(20.0, JSONObject(restaurado).getDouble("lance"), 0.0)
        assertEquals("Cenário: valores aprovados", cenarioAtual(restaurado, aprovado))
        assertEquals(aprovado, versaoGravada(aprovado))
    }

    @Test fun rascunhoNaoEntraEmApresentacao() {
        assertFalse(entraEmApresentacao(false))
        assertTrue(entraEmApresentacao(true))
        assertFalse(podeExportarOuApresentar(false, "Apresentar"))
        assertEquals(BarrasSistema.VISIVEL, barrasDaTela("Apresentar", false))
        val preso = chromeDaApresentacao("Apresentar", false)
        assertFalse(preso.compartilhar)
        assertFalse(preso.notas || preso.laudo || preso.historico || preso.edicao)
        val chrome = chromeDaApresentacao("Revisar", false)
        assertFalse(chrome.compartilhar)
        assertTrue(chrome.notas)
        assertTrue(chrome.laudo)
        assertTrue(chrome.historico)
        assertTrue(chrome.edicao)
    }

    @Test fun exploracaoNaoAlteraFormulaNemVersaoGravada() {
        val aprovado = consorcio().toString()
        val captura = JSONObject(aprovado).put("formula", "lance embutido na parcela").put("lance", 80).toString()
        assertNull(estadoDeExploracao(aprovado, captura))
        val capturaCalculo = JSONObject(aprovado).put("calculo", "calculo adulterado").put("lance", 80).toString()
        assertNull(estadoDeExploracao(aprovado, capturaCalculo))
        assertEquals(aprovado, versaoGravada(aprovado))
        assertEquals("Crédito × (1 + administração + reserva) ÷ prazo", JSONObject(aprovado).getString("formula"))

        val dentro = estadoDeExploracao(aprovado, JSONObject(aprovado).put("lance", 140).toString())!!
        assertEquals(100.0, JSONObject(dentro).getDouble("lance"), 0.0)
        assertEquals(JSONObject(aprovado).getString("formula"), JSONObject(dentro).getString("formula"))
        assertEquals(aprovado, versaoGravada(aprovado))
    }

    @Test fun cenarioEscolhidoContinuaNaListaAprovada() {
        val base = JSONObject().put("nome", "Base").put("valor", 1000).put("prazo", 12).put("taxa", 1)
            .put("formula", "f base").put("calculo", "c base")
        val alto = JSONObject().put("nome", "Alto").put("valor", 2000).put("prazo", 12).put("taxa", 1)
            .put("formula", "f alto").put("calculo", "c alto")
        val aprovado = JSONObject().put("produto", "Investimento").put("valor", 1000).put("prazo", 12).put("taxa", 1)
            .put("formula", "f base").put("calculo", "c base").put("selecionado", 0)
            .put("cenarios", JSONArray().put(base).put(alto)).toString()
        val captura = JSONObject(aprovado).put("selecionado", 5).put("formula", "f alto").put("calculo", "c alto").toString()
        val estado = estadoDeExploracao(aprovado, captura)!!
        assertEquals(1, JSONObject(estado).getInt("selecionado"))
        assertEquals("f alto", JSONObject(estado).getString("formula"))
        assertEquals("Cenário: Alto", cenarioAtual(estado, aprovado))
        assertEquals(aprovado, versaoGravada(aprovado))
        assertNull(estadoDeExploracao(aprovado, JSONObject(aprovado).put("formula", "f nova").put("calculo", "c nova").toString()))
    }

    @Test fun graficoTotaisEMemoriaSaemDoMesmoEvento() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("lance" to 40.0))
        val quadro = quadroAoVivo(explorado, aprovado)
        assertTrue(quadro.grafico.contains("200000"))
        assertTrue(quadro.totais.contains("lance 80000"))
        assertTrue(quadro.memoria.contains("lance 80000"))
        assertTrue(quadro.memoria.contains(quadro.grafico))
        assertTrue(quadro.memoria.contains(quadro.totais))
        assertEquals("Cenário: exploração", quadro.cenario)
        assertEquals("Crédito × (1 + administração + reserva) ÷ prazo", JSONObject(explorado).getString("formula"))

        val f = Ficha(grupo = "g", produto = "Consórcio", cliente = "Padaria Aurora Ltda", versao = 1, dados = aprovado)
        val fn = html(f).substringAfter("function atualizar(usuario)").substringBefore("if(!c&&!s")
        assertTrue(fn.contains("el('grafico')"))
        assertTrue(fn.contains("el('resultado')"))
        assertTrue(fn.contains("el('extra')"))
        assertTrue(fn.contains("el('memoria')"))
        assertTrue(fn.contains("el('cenario')"))
        assertTrue(fn.split("money(lanceValor)").size >= 3)
        assertTrue(modeloVersao >= 5)
    }

    @Test fun estadoSobreviveAGirarApresentarSairEPrevia() {
        val estado = explorar(consorcio().toString(), mapOf("lance" to 55.0))
        for (passo in PassoApresentacao.entries) {
            assertEquals(estado, conservarControles(estado, passo))
            assertEquals(55.0, JSONObject(conservarControles(estado, passo)).getDouble("lance"), 0.0)
        }
    }

    @Test fun previaAprovadaIgnoraSnapshotsRepetidosEPreservaExploracao() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("lance" to 55.0))
        var sessaoControles = explorado
        var modoExportacao = ModoExportacao.APROVADO

        repeat(6) {
            val transicao = avaliarSnapshotAoVivo(
                tela = "Compartilhar com o cliente",
                aprovada = true,
                modoExportacao = modoExportacao,
                capturado = aprovado,
                aprovado = aprovado
            )
            assertFalse(transicao.atualizarSessao)
            assertNull(transicao.sessaoControles)
            assertEquals(ModoExportacao.APROVADO, transicao.modoExportacao)
            if (transicao.atualizarSessao && transicao.sessaoControles != null) {
                sessaoControles = transicao.sessaoControles
                modoExportacao = transicao.modoExportacao
            }
        }

        assertEquals(explorado, sessaoControles)
        assertFalse(webViewJsonEquivalente(sessaoControles, aprovado))
        assertEquals(55.0, JSONObject(sessaoControles).getDouble("lance"), 0.0)
    }

    @Test fun alternarEntreAprovadoEExploracaoMantemValoresExatos() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("valor" to 240_000.0, "lance" to 42.0))
        var sessaoControles = explorado
        var modoExportacao = ModoExportacao.EXPLORACAO

        // Troca para Valores aprovados e recebe snapshots da WebView com valores aprovados
        modoExportacao = ModoExportacao.APROVADO
        repeat(3) {
            val t = avaliarSnapshotAoVivo("Compartilhar com o cliente", true, modoExportacao, aprovado, aprovado)
            assertFalse(t.atualizarSessao)
            assertEquals(ModoExportacao.APROVADO, t.modoExportacao)
        }
        assertEquals(explorado, sessaoControles)

        // Volta para Exploração atual e recebe snapshot da WebView com os valores explorados reaplicados
        modoExportacao = ModoExportacao.EXPLORACAO
        val retorno = avaliarSnapshotAoVivo("Compartilhar com o cliente", true, modoExportacao, sessaoControles, aprovado)
        assertTrue(retorno.atualizarSessao)
        assertEquals(ModoExportacao.EXPLORACAO, retorno.modoExportacao)
        assertTrue(webViewJsonEquivalente(explorado, retorno.sessaoControles!!))
        assertEquals(240_000.0, JSONObject(retorno.sessaoControles).getDouble("valor"), 0.0)
        assertEquals(42.0, JSONObject(retorno.sessaoControles).getDouble("lance"), 0.0)
    }

    @Test fun editarSliderNaPreviaAprovadaAtualizaSessaoEVoltaParaExploracao() {
        val aprovado = consorcio().toString()
        val editado = JSONObject(aprovado).put("lance", 140.0).toString()

        val transicao = avaliarSnapshotAoVivo(
            tela = "Compartilhar com o cliente",
            aprovada = true,
            modoExportacao = ModoExportacao.APROVADO,
            capturado = editado,
            aprovado = aprovado
        )

        assertTrue(transicao.atualizarSessao)
        assertEquals(ModoExportacao.EXPLORACAO, transicao.modoExportacao)
        assertEquals(100.0, JSONObject(transicao.sessaoControles!!).getDouble("lance"), 0.0)
        assertEquals(aprovado, versaoGravada(aprovado))

        // Fórmula adulterada na prévia aprovada continua sendo recusada
        val adulterado = JSONObject(aprovado).put("formula", "formula nao aprovada").put("lance", 35.0).toString()
        val recusado = avaliarSnapshotAoVivo("Compartilhar com o cliente", true, ModoExportacao.APROVADO, adulterado, aprovado)
        assertFalse(recusado.atualizarSessao)
        assertNull(recusado.sessaoControles)
        assertEquals(ModoExportacao.APROVADO, recusado.modoExportacao)
    }

    @Test fun restauracaoExplicitaERotasForaDoAoVivoRespeitamLimites() {
        val aprovado = consorcio().toString()
        val explorado = explorar(aprovado, mapOf("lance" to 50.0))

        // Restaurar explicitamente volta aos valores aprovados e encerra a exploração
        val restaurado = restaurarValores(aprovado)
        assertTrue(webViewJsonEquivalente(restaurado, aprovado))
        assertEquals("Cenário: valores aprovados", cenarioAtual(restaurado, aprovado))

        // Rascunho ou rota fora de apresentação/compartilhamento não atualiza sessão ao vivo
        val emRevisar = avaliarSnapshotAoVivo("Revisar", true, ModoExportacao.EXPLORACAO, explorado, aprovado)
        assertFalse(emRevisar.atualizarSessao)
        assertNull(emRevisar.sessaoControles)

        val rascunho = avaliarSnapshotAoVivo("Compartilhar com o cliente", false, ModoExportacao.APROVADO, explorado, aprovado)
        assertFalse(rascunho.atualizarSessao)
        assertNull(rascunho.sessaoControles)

        // Na tela Apresentar, snapshots continuam atualizando a exploração normalmente
        val emApresentar = avaliarSnapshotAoVivo("Apresentar", true, ModoExportacao.APROVADO, explorado, aprovado)
        assertTrue(emApresentar.atualizarSessao)
        assertEquals(ModoExportacao.EXPLORACAO, emApresentar.modoExportacao)
        assertTrue(webViewJsonEquivalente(explorado, emApresentar.sessaoControles!!))
    }

    @Test fun htmlMantemBaseImutavelPainelLadoALadoEntradasNumericasELimite512KiB() {
        val fichas = listOf(
            Ficha(grupo = "g1", produto = "Consórcio", cliente = "Padaria Aurora Ltda", versao = 1, dados = consorcio().toString(), aprovada = true),
            Ficha(
                grupo = "g2",
                produto = "SAC × Price",
                cliente = "Oficina Sol Ltda",
                versao = 1,
                dados = JSONObject().put("valor", 150000).put("prazo", 48).put("taxa", 1.65)
                    .put("explicacao", "Comparativo").put("risco", "Juros compostos").put("fonte", "BCB")
                    .put("formula", "Price e SAC").put("calculo", "150000 em 48x").toString(),
                aprovada = true
            ),
            Ficha(
                grupo = "g3",
                produto = "Capital de giro",
                cliente = "Mercado Sul Ltda",
                versao = 1,
                dados = JSONObject().put("valor", 80000).put("prazo", 24).put("taxa", 2.1)
                    .put("explicacao", "Fluxo de caixa").put("risco", "Parcela fixa").put("fonte", "BCB")
                    .put("formula", "Price").put("calculo", "80000 em 24x").toString(),
                aprovada = true
            ),
            Ficha(
                grupo = "g4",
                produto = "Antecipação",
                cliente = "Têxtil Norte Ltda",
                versao = 1,
                dados = JSONObject().put("valor", 50000).put("prazo", 3).put("taxa", 1.8)
                    .put("explicacao", "Recebíveis").put("risco", "Desconto linear").put("fonte", "BCB")
                    .put("formula", "v*(1-i*n)").put("calculo", "50000 em 3 meses").toString(),
                aprovada = true
            )
        )
        for (f in fichas) {
            for (escuro in listOf(false, true)) {
                val doc = html(f, escuro)
                assertTrue("${f.produto} deve caber em 512 KiB", webViewDocumentoCabe(doc))
                assertTrue("${f.produto} deve manter CSP estrita", doc.contains("default-src 'none'"))
                assertTrue("${f.produto} deve congelar base", doc.contains("const base=Object.freeze("))
                assertTrue("${f.produto} deve conter painel de comparação", doc.contains("id=\"comparacao\""))
                assertTrue("${f.produto} deve conter botão de comparação", doc.contains("id=\"btnComparar\""))
                assertTrue("${f.produto} deve parear entrada numérica", doc.contains("num.type='number'"))
                assertTrue("${f.produto} deve expor aria-label na entrada numérica", doc.contains("num.setAttribute('aria-label'"))
                assertTrue("${f.produto} deve renderizar colunas Aprovado e Simulação", doc.contains("'Aprovado'") && doc.contains("'Simulação'"))
            }
            val d = JSONObject(f.dados)
            val baseRes = resultadoEsperado(f.produto, d.getDouble("valor"), d.getInt("prazo"), d.getDouble("taxa"), d.optDouble("reserva", 0.0))!!
            val simRes = resultadoEsperado(f.produto, d.getDouble("valor") * 1.1, d.getInt("prazo") + 6, d.getDouble("taxa"), d.optDouble("reserva", 0.0))!!
            assertTrue(baseRes > 0.0 && simRes > 0.0 && baseRes != simRes)
        }
    }

    @Test fun cenariosPersonalizadosPermitemComparacaoPareadaSemPerderFormula() {
        val c1 = JSONObject().put("nome", "36 meses").put("valor", 100000).put("prazo", 36).put("taxa", 1.5)
            .put("formula", "f36").put("calculo", "parcela menor prazo")
        val c2 = JSONObject().put("nome", "60 meses").put("valor", 100000).put("prazo", 60).put("taxa", 1.7)
            .put("formula", "f60").put("calculo", "parcela estendida")
        val aprovado = JSONObject().put("produto", "Máquina CNC").put("cliente", "Metalúrgica Fictícia")
            .put("valor", 100000).put("prazo", 36).put("taxa", 1.5)
            .put("explicacao", "Comparativo CNC").put("risco", "Taxa variável").put("fonte", "Fictício")
            .put("formula", "f36").put("calculo", "parcela menor prazo").put("selecionado", 0)
            .put("cenarios", JSONArray().put(c1).put(c2)).toString()

        val f = Ficha(grupo = "g-cnc", produto = "Máquina CNC", cliente = "Metalúrgica Fictícia", versao = 1, dados = aprovado, aprovada = true)
        val doc = html(f)
        assertTrue(webViewDocumentoCabe(doc))
        assertTrue(doc.contains("data-sel','ref'"))
        assertTrue(doc.contains("data-sel','comp'"))
        assertTrue(doc.contains("Comparar com cenário"))

        // Captura com segundo cenário selecionado (fora do limite é clamped para 1)
        val capturado = JSONObject(aprovado).put("comparado", 9).put("comparar", true).toString()
        val estado = estadoDeExploracao(aprovado, capturado)!!
        assertEquals(1, JSONObject(estado).getInt("comparado"))
        assertTrue(JSONObject(estado).getBoolean("comparar"))
        assertEquals("Cenário: 36 meses × 60 meses", cenarioAtual(estado, aprovado))
        assertEquals("f36", JSONObject(estado).getString("formula"))

        // Fórmula adulterada continua bloqueada mesmo com comparado/comparar ativos
        val adulterado = JSONObject(capturado).put("formula", "f adulterada").toString()
        assertNull(estadoDeExploracao(aprovado, adulterado))

        // Round-trip em avaliarSnapshotAoVivo preserva estado de comparação entre Apresentar e Compartilhar
        val tApresentar = avaliarSnapshotAoVivo("Apresentar", true, ModoExportacao.APROVADO, capturado, aprovado)
        assertTrue(tApresentar.atualizarSessao)
        assertEquals(ModoExportacao.EXPLORACAO, tApresentar.modoExportacao)
        assertEquals(1, JSONObject(tApresentar.sessaoControles!!).getInt("comparado"))
        assertTrue(JSONObject(tApresentar.sessaoControles).getBoolean("comparar"))

        // Restaurar limpa comparado/comparar e volta ao cenário aprovado
        val restaurado = restaurarValores(aprovado)
        assertFalse(JSONObject(restaurado).has("comparado"))
        assertFalse(JSONObject(restaurado).has("comparar"))
        assertEquals("Cenário: 36 meses", cenarioAtual(restaurado, aprovado))
    }

    @Test fun scriptAplicarEstadoSincronizaInputsNumericosEComparacao() {
        val script = scriptAplicarEstado("""{"valor":220000,"prazo":144,"comparar":true,"selecionado":0,"comparado":1}""")
        assertTrue(script.contains("input[type=\"range\"]"))
        assertTrue(script.contains("input[type=\"number\"]"))
        assertTrue(script.contains("select[data-sel=\"ref\"]"))
        assertTrue(script.contains("select[data-sel=\"comp\"]"))
        assertTrue(script.contains("d.comparar=true"))
        assertTrue(script.contains("delete d.comparar"))
        assertTrue(script.contains("d.comparado=+n.comparado"))
        assertTrue(script.contains("delete d.comparado"))
        assertTrue(script.contains("atualizar(false)"))
        assertFalse(script.contains("http://"))
        assertFalse(script.contains("https://"))
    }

    /** Editar ou aprovar o rascunho mantém o id; a apresentação não pode reabrir com o valor anterior. */
    @Test fun sessaoRecomecaQuandoOsDadosDaFichaMudam() {
        val rascunho = Ficha("r1", "g1", "Consórcio", "Padaria Aurora Ltda", 1, consorcio().toString())
        val editado = rascunho.copy(dados = consorcio().put("valor", 250000).toString())
        val aprovado = editado.copy(aprovada = true)
        assertFalse(baseDaSessao(rascunho) == baseDaSessao(editado))
        assertEquals(baseDaSessao(editado), baseDaSessao(aprovado))
        assertFalse(baseDaSessao(aprovado) == baseDaSessao(aprovado.copy(id = "r2")))
    }
}
