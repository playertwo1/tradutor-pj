package br.com.notefael.tradutorpj

import android.app.Application
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AprovacaoTest {
    private val contexto get() = RuntimeEnvironment.getApplication()
    private var bib: Biblioteca? = null

    @After fun fechar() {
        bib?.db?.close()
    }

    private fun <T> noFundo(acao: (Biblioteca) -> T): T {
        val b = bib ?: Biblioteca(contexto).also { bib = it }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            return executor.submit(java.util.concurrent.Callable { acao(b) }).get()
        } finally {
            executor.shutdown()
        }
    }

    private fun dados(valor: Int = 1000) = JSONObject()
        .put("explicacao", "Plano fictício da Padaria Aurora")
        .put("risco", "O crédito pode ser recusado")
        .put("fonte", "Exemplo fictício, sem órgão real")
        .put("indices", "Série ilustrativa")
        .put("formula", "crédito × (1 + administração + reserva) ÷ prazo")
        .put("calculo", "$valor / 10")
        .put("valor", valor).put("prazo", 10).put("taxa", 1)
        .put(
            "visual",
            JSONObject()
                .put("html", "<p id=\"titulo\"></p>")
                .put("css", "p{background:url(resource://marca)}")
                .put("js", "el('titulo').textContent=String(d.valor);")
                .put("recursos", JSONObject().put("marca", "RECURSO-FICTICIO"))
        )
        .toString()

    private fun ficha(id: String = "f-aurora", aprovada: Boolean = false, d: String = dados(), versao: Int = 1) = Ficha(id, "g-aurora", "Consórcio", "Padaria Aurora Ltda", versao, d, 1_700_000_000_000, promptVersao, modeloVersao, aprovada)

    @Test fun congelarGuardaEstadoVersoesRecursosEData() = noFundo { b ->
        val origem = ficha()
        val antes = origem.copy()
        val captura = JSONObject(origem.dadosDoLeitor()).put("valor", 2000).put("calculo", "2000 / 10").toString()
        val congelado = congelar(origem, captura, 1_735_000_000_000)
        assertEquals(antes, origem)
        assertEquals(origem.id, congelado.ficha.id)
        assertEquals(origem.grupo, congelado.ficha.grupo)
        assertTrue(congelado.ficha.aprovada)
        assertEquals(1_735_000_000_000, congelado.ficha.data)
        assertEquals(promptVersao, congelado.ficha.prompt)
        assertEquals(modeloVersao, congelado.ficha.modelo)
        assertEquals(2000, JSONObject(congelado.ficha.dados).getInt("valor"))
        assertTrue(congelado.ficha.dados.contains("RECURSO-FICTICIO"))
        assertTrue(congelado.html.contains("RECURSO-FICTICIO"))
        assertTrue(congelado.html.contains("2000"))
        b.aprovarCongelado(congelado)
        val salva = b.dao.todas().single { it.id == origem.id }
        assertEquals(congelado.ficha, salva)
        assertEquals(congelado.html, b.arquivo(salva).readText())
        assertFalse(File(contexto.filesDir, nomeTemp(origem.id)).exists())
        b.arquivo(salva).writeText("bytes-da-aprovacao")
        assertEquals(ReaberturaAcervo.Congelado("bytes-da-aprovacao"), b.reabrir(salva))
        assertNotEquals("bytes-da-aprovacao", htmlParaLeitor(salva))
    }

    @Test fun falhaAoPromoverDevolveOBancoAoQueEra() = noFundo { b ->
        val rascunho = ficha()
        b.dao.gravar(rascunho)
        val antes = b.dao.todas()
        val captura = JSONObject(rascunho.dadosDoLeitor()).put("valor", 2000).put("calculo", "2000 / 10").toString()
        val congelado = congelar(rascunho, captura, 1_735_000_000_000)
        // Diretório não vazio no lugar do HTML final: não apaga, então a promoção falha.
        val destino = b.arquivo(rascunho).apply { mkdirs() }
        File(destino, "ocupado").writeText("x")
        try {
            val erro = assertThrows(IllegalStateException::class.java) { b.aprovarCongelado(congelado) }
            assertEquals("Falha ao salvar (arquivo-final)", erro.message)
            assertEquals(antes, b.dao.todas())
            assertFalse(File(contexto.filesDir, nomeTemp(rascunho.id)).exists())
        } finally {
            destino.deleteRecursively()
        }
    }

    @Test fun alteracaoSubstantivaCriaRascunhoENaoAlteraOAprovado() = noFundo { b ->
        val congelado = congelar(ficha(), ficha().dadosDoLeitor(), 1_735_000_000_000)
        b.aprovarCongelado(congelado)
        val original = b.dao.todas().single { it.id == congelado.ficha.id }
        val html = b.arquivo(original).readText()
        val captura = JSONObject(original.dadosDoLeitor()).put("valor", 2000).toString()
        val copia = rascunhoDaAlteracao(original, captura, 60L, "copia-1")!!
        b.dao.gravar(copia)
        assertEquals(original, b.dao.todas().single { it.id == original.id })
        assertEquals(html, b.arquivo(original).readText())
        assertEquals("copia-1", copia.id)
        assertEquals(original.grupo, copia.grupo)
        assertEquals(original.versao + 1, copia.versao)
        assertEquals(original.prompt, copia.prompt)
        assertEquals(original.modelo, copia.modelo)
        assertFalse(copia.aprovada)
        assertFalse(b.arquivo(copia).exists())
        assertNull(rascunhoDaAlteracao(original, original.dadosDoLeitor(), 60L, "igual"))
        assertNull(rascunhoDaAlteracao(copia, captura, 60L, "outra"))
    }

    @Test fun toqueDuploGravaUmaVez() {
        val guarda = GuardaReentrada()
        var gravacoes = 0
        var room: Ficha? = null
        repeat(2) {
            if (!guarda.entrar()) return@repeat
            val f = ficha(aprovada = true)
            val r = executarAprovacao(f, "<p>uma</p>", { }, { room = it }, { }, { }, { })
            if (r is ResultadoAprovacao.Gravou) gravacoes++
        }
        assertEquals(1, gravacoes)
        assertEquals(1, listOf(room).count { it?.aprovada == true })
        guarda.liberar()
        assertTrue(guarda.entrar())
        assertFalse(guarda.entrar())
    }

    @Test fun falhaNoRoomNaoDeixaFalsoAprovado() {
        val f = congelar(ficha(), ficha().dadosDoLeitor(), 10L).ficha
        val html = "<p>congelado</p>"
        var temp: String? = null
        var arquivo: String? = null
        var room: Ficha? = null
        val r = executarAprovacao(
            f,
            html,
            escreverTemp = { temp = it },
            gravarRoom = { throw IllegalStateException("room") },
            promover = { arquivo = temp },
            apagarTemp = { temp = null },
            reverterRoom = { room = room?.copy(aprovada = false) }
        )
        assertEquals("room", (r as ResultadoAprovacao.Falhou).etapa)
        assertNull(room)
        assertNull(temp)
        assertNull(arquivo)
        assertFalse(falsoAprovado(false, arquivo, temp, html))
        val recusa = executarAprovacao(f.copy(aprovada = false), html, { error("temp") }, { error("room") }, { error("fim") }, { }, { })
        assertEquals("rascunho", (recusa as ResultadoAprovacao.Falhou).etapa)
    }

    @Test fun quedaEntreRoomEArquivoRecuperaNaAberturaETempDeRascunhoSome() = noFundo { b ->
        val congelado = congelar(ficha(), ficha().dadosDoLeitor(), 20L)
        File(contexto.filesDir, nomeTemp(congelado.ficha.id)).writeText(congelado.html)
        b.dao.gravar(congelado.ficha)
        assertFalse(b.arquivo(congelado.ficha).exists())
        assertEquals(Recuperacao.PROMOVER_TEMP, decidirRecuperacao(true, false, true))
        b.recuperarPendencia(congelado.ficha)
        assertEquals(congelado.html, (b.reabrir(congelado.ficha) as ReaberturaAcervo.Congelado).html)
        assertFalse(File(contexto.filesDir, nomeTemp(congelado.ficha.id)).exists())
        assertFalse(falsoAprovado(true, b.arquivo(congelado.ficha).readText(), null, congelado.html))

        val rascunho = ficha(id = "rascunho-temp")
        b.dao.gravar(rascunho)
        File(contexto.filesDir, nomeTemp(rascunho.id)).writeText("nao-aprovado")
        assertEquals(Recuperacao.APAGAR_TEMP, decidirRecuperacao(false, false, true))
        b.recuperarPendencia(rascunho)
        assertFalse(File(contexto.filesDir, nomeTemp(rascunho.id)).exists())
        assertFalse(b.dao.todas().single { it.id == rascunho.id }.aprovada)
        assertTrue(b.reabrir(rascunho) is ReaberturaAcervo.Rascunho)

        var room = congelado.ficha
        var temp: String? = congelado.html
        var arquivo: String? = null
        val revertida = executarAprovacao(
            congelado.ficha,
            congelado.html,
            escreverTemp = { temp = it },
            gravarRoom = { room = it },
            promover = { throw IllegalStateException("disco") },
            apagarTemp = { temp = null },
            reverterRoom = { room = room.copy(aprovada = false) }
        )
        assertEquals("arquivo-final", (revertida as ResultadoAprovacao.Falhou).etapa)
        assertFalse(room.aprovada)
        assertNull(temp)
        assertNull(arquivo)
        assertFalse(falsoAprovado(room.aprovada, arquivo, temp, congelado.html))
    }

    @Test fun acessosPorInicioHistoricoImportacaoEBibliotecaNaoApresentamRascunho() {
        val pedidos = listOf("Revisar", "Apresentar", "Compartilhar", "Detalhe", "Abrir offline")
        for (origem in OrigemAcesso.entries) {
            for (pedido in pedidos) assertEquals("Revisar", telaDeAcesso(origem, false, pedido))
        }
        assertEquals("Apresentar", telaDeAcesso(OrigemAcesso.INICIO, true, "Apresentar"))
        assertEquals("Compartilhar com o cliente", telaDeAcesso(OrigemAcesso.INICIO, true, "Compartilhar"))
        assertEquals("Revisar", telaDeAcesso(OrigemAcesso.INICIO, true, "Revisar"))
        assertEquals("Detalhe", telaDeAcesso(OrigemAcesso.BIBLIOTECA, true, "Detalhe"))
        assertEquals("Revisar", telaDeAcesso(OrigemAcesso.BIBLIOTECA, true, "Abrir offline"))
        assertEquals("Revisar", telaDeAcesso(OrigemAcesso.HISTORICO, true, "Apresentar"))
        assertEquals("Revisar", telaDeAcesso(OrigemAcesso.IMPORTACAO, true, "Apresentar"))
        for (rota in listOf("Apresentar", "Compartilhar", "Compartilhar com o cliente", "Exportar")) {
            assertFalse(podeExportarOuApresentar(false, rota))
            assertTrue(podeExportarOuApresentar(true, rota))
        }
        val rascunho = ficha()
        assertEquals(0, JSONObject(acervoParaJson(listOf(rascunho))).getJSONArray("itens").length())
        assertThrows(IllegalArgumentException::class.java) { fichaParaCliente(rascunho) }
        assertThrows(IllegalArgumentException::class.java) { htmlDoCliente(rascunho) }
        assertEquals("congelado", documentoDeAbertura(ReaberturaAcervo.Congelado("congelado")))
        assertNull(documentoDeAbertura(ReaberturaAcervo.ArquivoAusente))
    }

    @Test fun exclusaoSemConfirmacaoNaoApaga() = noFundo { b ->
        val f = ficha(aprovada = true)
        b.dao.gravar(f)
        b.arquivo(f).writeText("html fictício")
        File(contexto.filesDir, nomeTemp(f.id)).writeText("parte")
        assertFalse(b.excluirComConfirmacao(f.grupo, false))
        assertEquals(f, b.dao.todas().single { it.id == f.id })
        assertEquals("html fictício", b.arquivo(f).readText())
        assertTrue(File(contexto.filesDir, nomeTemp(f.id)).exists())
        assertTrue(b.excluirComConfirmacao(f.grupo, true))
        assertTrue(b.dao.todas().none { it.grupo == f.grupo })
        assertEquals(1, b.dao.lixeira().count { it.grupo == f.grupo })
        assertTrue(b.arquivo(f).exists())
        assertTrue(b.excluirDefinitivamenteComConfirmacao(f.grupo, true))
        assertTrue(b.dao.lixeira().none { it.grupo == f.grupo })
        assertFalse(b.arquivo(f).exists())
        assertFalse(File(contexto.filesDir, nomeTemp(f.id)).exists())
    }

    @Test fun painelMostraRevisaoAtivaComparacaoMemoriaFontesERiscos() {
        val linhas = listOf(
            LinhaHistorico("a", 1, "01/12/2026", "Versão inicial", false, false),
            LinhaHistorico("b", 2, "02/12/2026", "Mudou valores (valor)", false, true)
        )
        val painel = painelDaRevisao(dados(), linhas, listOf(ValorAlterado("valor", "1000.0", "2000.0")))
        assertTrue(painel.ativa.contains("Revisão 2"))
        assertTrue(painel.ativa.contains("Mudou valores (valor)"))
        assertTrue(painel.comparacao.contains("valor: 1000.0 → 2000.0"))
        assertTrue(painel.memoria.contains("crédito × (1 + administração + reserva) ÷ prazo"))
        assertTrue(painel.memoria.contains("1000 / 10"))
        assertTrue(painel.fontes.contains("Exemplo fictício, sem órgão real"))
        assertTrue(painel.fontes.contains("Série ilustrativa"))
        assertEquals("O crédito pode ser recusado", painel.riscos)
        assertEquals("Sem revisão anterior.", painelDaRevisao(dados(), listOf(linhas.first().copy(atual = true)), emptyList()).comparacao)
    }

    @Test fun inconsistenciaContinuaSemLiberacaoManual() {
        assertFalse(podeAprovar(ClassificacaoConferencia.Inconsistencia, true))
        assertFalse(podeAprovar(ClassificacaoConferencia.RevisaoNecessaria, false))
        assertTrue(podeAprovar(ClassificacaoConferencia.RevisaoNecessaria, true))
        assertTrue(podeAprovar(ClassificacaoConferencia.Verificado, false))
    }
}
