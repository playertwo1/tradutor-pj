package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** M35 · Tela da base e da memória, ligada ao estado e à gravação do app. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ConhecimentoTelaTest {
    @get:Rule(order = 0)
    val registrarActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            val info = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(info)
        }
    }

    @get:Rule(order = 1)
    val tela = createComposeRule()

    @get:Rule(order = 2)
    val tmp = TemporaryFolder()

    private fun novoEstado() = MateriaisAtendimentoEstado(RepositorioMateriais(File(tmp.root, "materiais")), "atendimento-a")
        .also { it.aplicar(it.carregarDoDisco()) }

    /** Mesma ligação de [MateriaisAtendimento]. */
    private fun abrir(
        e: MateriaisAtendimentoEstado,
        dispatcherPesquisa: CoroutineDispatcher = Dispatchers.Unconfined,
        atrasoPesquisaMs: Long = 0L
    ) = tela.setContent {
        MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ConhecimentoTela(
                    base = e.base,
                    sessao = e.sessao,
                    trechosEscolhidos = e.trechos,
                    aoAlterarBase = { e.alterarBase(it) },
                    aoAlternarTrecho = { e.alternarTrecho(it) },
                    aoAlterarSessao = { e.alterarSessao(it) },
                    aoRemoverFonte = { e.removerFonte(it) },
                    dispatcherPesquisa = dispatcherPesquisa,
                    atrasoPesquisaMs = atrasoPesquisaMs
                )
            }
        }
    }

    private fun gravado(e: MateriaisAtendimentoEstado): DadosAtendimento {
        e.salvarAgora()
        return novoEstado().let { it.repositorio.carregar(it.atendimentoId) }
    }

    private fun tocar(texto: String) = tela.onNode(hasText(texto) and hasClickAction()).performScrollTo().performClick()

    private fun escrever(campo: String, texto: String) = tela.onNode(hasSetTextAction() and hasText(campo)).performScrollTo().performTextReplacement(texto)

    private fun ver(texto: String) = tela.onNodeWithText(texto).performScrollTo().assertIsDisplayed()

    private fun sumiu(texto: String) = tela.onAllNodesWithText(texto).assertCountEquals(0)

    private fun cadastrar(texto: String, validade: String = "") {
        if (tela.onAllNodesWithText("Novo material manual").fetchSemanticsNodes().isNotEmpty()) {
            tocar("Novo material manual")
        }
        escrever("Título", "Guia fictício")
        escrever("Coleção", "Consórcio")
        escrever("Origem (órgão, documento, data)", "Manual fictício")
        escrever("Texto do material", texto)
        escrever("Validade dd/mm/aaaa (opcional)", validade)
        tocar("Cadastrar material")
    }

    private fun abrirNovaMemoria() {
        if (tela.onAllNodesWithText("Adicionar memória").fetchSemanticsNodes().isNotEmpty()) {
            tocar("Adicionar memória")
        }
    }

    private val frase = "O lance embutido reduz o crédito."
    private val nada = "Nada encontrado neste atendimento nem na base geral."

    @Test fun formulariosComecamRecolhidosEPesquisaFicaPrimeiro() {
        val e = novoEstado()
        abrir(e)
        ver("Pesquisar")
        sumiu("Título")
        sumiu("Nova memória deste atendimento")
        tocar("Novo material manual")
        ver("Título")
        tocar("Adicionar memória")
        ver("Nova memória deste atendimento")
    }

    @Test fun cadastraPesquisaERemoveOAcesso() {
        val e = novoEstado()
        abrir(e)
        cadastrar(frase)
        ver("Material cadastrado: Guia fictício.")
        tela.onNodeWithText("Material cadastrado: Guia fictício.")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        escrever("Assunto", "lance")
        ver(frase)
        tocar("Escolher para o pedido")
        assertEquals(1, e.trechos.values.flatten().size)

        tela.onNode(hasText("Remover acesso a esta fonte") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        tela.onNodeWithText("Remover acesso a esta fonte?").assertIsDisplayed()
        tela.onNodeWithText("Guia fictício será removido desta conversa junto com os trechos escolhidos.").assertIsDisplayed()
        assertEquals(1, e.base.materiais(e.sessao).size)
        assertEquals(1, e.trechos.values.flatten().size)

        tela.onNodeWithText("Remover fonte").assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Cancelar").assertHeightIsAtLeast(48.dp).performClick()
        sumiu("Remover acesso a esta fonte?")
        assertEquals(1, e.base.materiais(e.sessao).size)
        assertEquals(1, e.trechos.values.flatten().size)

        tocar("Remover acesso a esta fonte")
        tela.onNodeWithText("Remover fonte").performClick()
        sumiu("Remover acesso a esta fonte?")
        sumiu(frase)
        ver(nada)
        assertTrue(e.trechos.isEmpty())
        assertTrue(gravado(e).base.materiais(e.sessao).isEmpty())
    }

    @Test fun conversaTemporariaNaoGrava() {
        val e = novoEstado()
        abrir(e)
        tocar("Conversa temporária")
        cadastrar(frase)
        abrirNovaMemoria()
        escrever("Nova memória deste atendimento", "Prefere lance fixo.")
        tocar("Guardar memória")
        ver(RecusaMemoria.TEMPORARIA.mensagem)
        tela.onNodeWithText(RecusaMemoria.TEMPORARIA.mensagem)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        escrever("Assunto", "lance")
        tocar("Escolher para o pedido")
        e.incluirNoPedido()
        assertEquals(1, e.incluidos.size)
        val durante = gravado(e)
        assertTrue(durante.base.materiais(e.sessao).isEmpty())
        assertTrue(durante.base.memorias(e.sessao).isEmpty())
        assertTrue(durante.trechos.isEmpty() && durante.incluidos.isEmpty())

        tocar("Encerrar conversa temporária e descartar o que ela cadastrou")
        tela.onNodeWithText("Encerrar conversa temporária?").assertIsDisplayed()
        assertTrue(e.sessao.temporaria)
        assertEquals(1, e.trechos.values.flatten().size)
        assertEquals(1, e.incluidos.size)

        tela.onNodeWithText("Encerrar e descartar").assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Cancelar").assertHeightIsAtLeast(48.dp).performClick()
        sumiu("Encerrar conversa temporária?")
        assertTrue(e.sessao.temporaria)
        assertEquals(1, e.trechos.values.flatten().size)
        assertEquals(1, e.incluidos.size)

        tocar("Encerrar conversa temporária e descartar o que ela cadastrou")
        tela.onNodeWithText("Encerrar e descartar").performClick()
        sumiu("Encerrar conversa temporária?")
        sumiu(frase)
        assertFalse(e.sessao.temporaria)
        assertTrue(e.trechos.isEmpty() && e.incluidos.isEmpty())
        val depois = gravado(e)
        assertTrue(depois.trechos.isEmpty() && depois.incluidos.isEmpty())
    }

    @Test fun materialVencidoContinuaDesatualizadoDepoisDeReutilizado() {
        val e = novoEstado()
        abrir(e)
        cadastrar(frase, "01/01/2020")
        val rotulo = "Desatualizado · Guia fictício · Manual fictício · válido até 01/01/2020 · trecho 1"
        escrever("Assunto", "lance")
        ver(rotulo)
        tocar("Escolher para o pedido")
        e.incluirNoPedido()
        escrever("Assunto", "crédito")
        ver(rotulo)

        val relido = gravado(e)
        assertFalse(relido.base.consultar(e.sessao, "lance").trechos.isEmpty())
        assertTrue(relido.base.consultar(e.sessao, "lance").trechos.all { it.estado == EstadoFonte.DESATUALIZADO })
    }

    @Test fun editaDesativaEReativaMemoria() {
        val e = novoEstado()
        abrir(e)
        cadastrar(frase)
        abrirNovaMemoria()
        escrever("Nova memória deste atendimento", "Prefere lance fixo.")
        tocar("Guardar memória")
        ver("Memória guardada.")
        tela.onNodeWithText("Memória guardada.")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        escrever("Assunto", "lance")
        ver("• Prefere lance fixo.")

        tocar("Editar")
        val salvarBounds = tela.onNode(hasText("Salvar memória") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val cancelarEdicaoBounds = tela.onNode(hasText("Cancelar edição") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        assertEquals(salvarBounds.top, cancelarEdicaoBounds.top)

        escrever("Texto da memória", " ")
        tocar("Salvar memória")
        ver(RecusaMemoria.TEXTO_RECUSADO.mensagem)
        tela.onNodeWithText(RecusaMemoria.TEXTO_RECUSADO.mensagem)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertEquals("Prefere lance fixo.", e.base.memorias(e.sessao).single().texto)
        escrever("Texto da memória", "Prefere lance livre.")
        tocar("Salvar memória")
        ver("Memória alterada.")
        tela.onNodeWithText("Memória alterada.")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        ver("• Prefere lance livre.")

        tocar("Desativar")
        sumiu("• Prefere lance livre.")
        ver("Prefere lance livre.")
        ver("Desativada: não é usada.")
        val relida = gravado(e).base.memorias(e.sessao).single()
        assertEquals("Prefere lance livre." to false, relida.texto to relida.ativa)

        tocar("Reativar")
        ver("• Prefere lance livre.")
        sumiu("Desativada: não é usada.")
    }

    @Test fun esquecerMemoriaExigeConfirmacaoEAcoesFicamEmLinhaCom48dp() {
        val e = novoEstado()
        abrir(e)
        abrirNovaMemoria()
        escrever("Nova memória deste atendimento", "Prefere lance fixo.")
        tocar("Guardar memória")

        val editarBounds = tela.onNode(hasText("Editar") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val desativarBounds = tela.onNode(hasText("Desativar") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val esquecerBounds = tela.onNode(hasText("Esquecer") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        assertEquals(editarBounds.top, desativarBounds.top)
        assertEquals(editarBounds.top, esquecerBounds.top)

        tocar("Esquecer")
        tela.onNodeWithText("Esquecer esta memória?").assertIsDisplayed()
        tela.onNodeWithText("“Prefere lance fixo.” será apagada e deixará de ser usada neste atendimento.").assertIsDisplayed()
        assertEquals(1, e.base.memorias(e.sessao).size)

        tela.onNodeWithText("Esquecer memória").assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Cancelar").assertHeightIsAtLeast(48.dp).performClick()
        sumiu("Esquecer esta memória?")
        assertEquals(1, e.base.memorias(e.sessao).size)
        assertEquals(1, gravado(e).base.memorias(e.sessao).size)

        tocar("Esquecer")
        tela.onNodeWithText("Esquecer memória").performClick()
        sumiu("Esquecer esta memória?")
        sumiu("Prefere lance fixo.")
        assertTrue(e.base.memorias(e.sessao).isEmpty())
        assertTrue(gravado(e).base.memorias(e.sessao).isEmpty())
    }

    @Test fun avisoDeValidadeInvalidaERecusaAnunciamComoErro() {
        val e = novoEstado()
        abrir(e)
        cadastrar(frase, validade = "99/99/2026")
        val erroValidade = "Validade em formato inválido. Use dd/mm/aaaa."
        ver(erroValidade)
        tela.onNodeWithText(erroValidade)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

        escrever("Validade dd/mm/aaaa (opcional)", "")
        escrever("Título", " ")
        tocar("Cadastrar material")
        ver(RecusaCadastro.CAMPO_VAZIO.mensagem)
        tela.onNodeWithText(RecusaCadastro.CAMPO_VAZIO.mensagem)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test fun restauracaoPreservaTodosOsCamposEDialogoAberto() {
        val e = novoEstado()
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ConhecimentoTela(
                        base = e.base,
                        sessao = e.sessao,
                        trechosEscolhidos = e.trechos,
                        aoAlterarBase = { e.alterarBase(it) },
                        aoAlternarTrecho = { e.alternarTrecho(it) },
                        aoAlterarSessao = { e.alterarSessao(it) },
                        aoRemoverFonte = { e.removerFonte(it) },
                        dispatcherPesquisa = Dispatchers.Unconfined,
                        atrasoPesquisaMs = 0L
                    )
                }
            }
        }

        // Cria um material e uma memória para poder testar edição inline e diálogo aberto na restauração.
        cadastrar(frase)
        abrirNovaMemoria()
        escrever("Nova memória deste atendimento", "Memória inicial")
        tocar("Guardar memória")

        // Preenche todos os 13 estados: formulário de material (7), busca (1), nova memória (1),
        // aviso de cadastro (1), edição inline (2), aviso de memória (1) + diálogo aberto.
        escrever("Assunto", "lance")
        escrever("Título", "Rascunho preservado")
        escrever("Coleção", "Capital de giro")
        escrever("Origem (órgão, documento, data)", "Circular fictícia")
        escrever("Texto do material", "Texto em digitação")
        escrever("Validade dd/mm/aaaa (opcional)", "99/99/2027")
        tocar("Índice global (vale para todos os atendimentos)")
        tocar("Somente referência")
        tocar("Cadastrar material") // gera aviso de erro preservando os campos digitados
        escrever("Nova memória deste atendimento", "Rascunho de nova memória")
        tocar("Editar")
        escrever("Texto da memória", " ")
        tocar("Salvar memória")
        escrever("Texto da memória", "Edição em andamento")
        tocar("Remover acesso a esta fonte")
        tela.onNodeWithText("Remover acesso a esta fonte?").assertIsDisplayed()

        restauracao.emulateSavedInstanceStateRestore()

        tela.onNodeWithText("Remover acesso a esta fonte?").assertIsDisplayed()
        tela.onNodeWithText("Cancelar").performClick()

        ver("Rascunho preservado")
        ver("Capital de giro")
        ver("Circular fictícia")
        ver("Texto em digitação")
        ver("99/99/2027")
        tela.onNodeWithText("Índice global (vale para todos os atendimentos)").performScrollTo().assertIsSelected()
        tela.onNodeWithText("Somente referência").performScrollTo().assertIsSelected()
        ver("Validade em formato inválido. Use dd/mm/aaaa.")
        tela.onNodeWithText("Validade em formato inválido. Use dd/mm/aaaa.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        ver("lance")
        ver("Rascunho de nova memória")
        ver("Edição em andamento")
        ver("Salvar memória")
        ver(RecusaMemoria.TEXTO_RECUSADO.mensagem)
        tela.onNodeWithText(RecusaMemoria.TEXTO_RECUSADO.mensagem)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test fun dialogoFechaLimpoSeAlvoSumirDaBase() {
        val e = novoEstado()
        abrir(e)
        cadastrar(frase)
        val fonteId = e.base.materiais(e.sessao).single().id
        tocar("Remover acesso a esta fonte")
        tela.onNodeWithText("Remover acesso a esta fonte?").assertIsDisplayed()

        tela.runOnIdle { e.removerFonte(fonteId) }
        tela.waitForIdle()
        sumiu("Remover acesso a esta fonte?")
    }

    @Test fun escolhaSalvaComOutroCorteNaoMarcaNemDuplicaOTrecho() {
        val e = novoEstado()
        abrir(e)
        cadastrar(frase)
        val atual = e.base.consultar(e.sessao, "lance").trechos.single()
        e.alternarTrecho(atual.copy(texto = "O lance"))
        escrever("Assunto", "lance")
        tocar("Escolher para o pedido")
        assertEquals(listOf(frase), e.trechos.values.flatten().map { it.texto })
        tocar("Escolher para o pedido")
        assertTrue(e.trechos.isEmpty())
    }

    @Test fun digitacaoRapidaAguardaDebounceELimparAssuntoOcultaImediatamente() {
        val e = novoEstado()
        abrir(e, dispatcherPesquisa = Dispatchers.Unconfined, atrasoPesquisaMs = 200L)
        cadastrar(frase)

        tela.mainClock.autoAdvance = false
        escrever("Assunto", "lan")
        tela.mainClock.advanceTimeBy(50L)
        sumiu(frase)
        sumiu(nada)

        escrever("Assunto", "lance")
        tela.mainClock.advanceTimeBy(100L)
        sumiu(frase)

        tela.mainClock.advanceTimeBy(150L)
        tela.waitForIdle()
        ver(frase)

        escrever("Assunto", "")
        tela.mainClock.advanceTimeByFrame()
        sumiu(frase)
        sumiu(nada)
    }

    @Test fun materiaisAtendimentoRecarregaBaseDoDiscoAposRestauracao() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val pastaMateriais = File(app.filesDir, "materiais")
        try {
            pastaMateriais.deleteRecursively()
            var recarregar by mutableStateOf(0)
            tela.setContent {
                MaterialTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        MateriaisAtendimento(recarregar = recarregar)
                    }
                }
            }
            tela.waitForIdle()
            tocar("Materiais opcionais")
            tela.waitUntil(5_000L) {
                tela.onAllNodes(hasText("Base") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
            }
            tocar("Base")
            tela.waitUntil(5_000L) {
                tela.onAllNodesWithText("Nenhum material cadastrado.").fetchSemanticsNodes().isNotEmpty() &&
                    tela.onAllNodesWithText("Nenhuma memória guardada.").fetchSemanticsNodes().isNotEmpty()
            }
            tela.onNodeWithText("Nenhum material cadastrado.").performScrollTo().assertIsDisplayed()
            tela.onNodeWithText("Nenhuma memória guardada.").performScrollTo().assertIsDisplayed()

            val atendimentoAtivo = repositorioDeMateriais(app).rascunhoAtual()
            val sessaoAtiva = SessaoConhecimento(atendimentoAtivo)
            var restaurada = (
                BaseConhecimento().cadastrar(
                    sessaoAtiva,
                    MaterialNovo("Manual restaurado", "Taxas", "Backup", "Conteúdo vindo do backup"),
                    id = "m-rest"
                ) as ResultadoCadastro.Aceito
                ).base
            restaurada = (
                restaurada.memorizar(
                    sessaoAtiva,
                    "Memória restaurada do backup",
                    fontes = listOf("m-rest"),
                    id = "mem-rest"
                ) as ResultadoMemoria.Gravada
                ).base
            File(pastaMateriais, "base.json").writeText(restaurada.paraJson())

            recarregar = 1
            tela.waitUntil(5_000L) {
                tela.onAllNodesWithText("Manual restaurado", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                    tela.onAllNodesWithText("Memória restaurada do backup", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            tela.onNodeWithText("Manual restaurado", substring = true).performScrollTo().assertIsDisplayed()
            tela.onNodeWithText("Memória restaurada do backup", substring = true).performScrollTo().assertIsDisplayed()
        } finally {
            pastaMateriais.deleteRecursively()
        }
    }

    @Test fun todosOsTitulosDeSecaoTemSemanticaDeCabecalho() {
        val e = novoEstado()
        abrir(e)
        tocar("Novo material manual")

        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        listOf(
            "Base de conhecimento",
            "Pesquisar",
            "Materiais que esta conversa enxerga",
            "Memória"
        ).forEach { titulo ->
            tela.onNodeWithText(titulo).performScrollTo().assert(heading)
        }
        tela.onNode(hasText("Cadastrar material") and !hasClickAction())
            .performScrollTo()
            .assert(heading)
    }

    @Test fun acoesDeMemoriaQuebramLinhaSemCortarEmLarguraEstreita() {
        val e = novoEstado()
        val larguraEstreita = 180.dp
        tela.setContent {
            MaterialTheme {
                Column(
                    Modifier
                        .width(larguraEstreita)
                        .verticalScroll(rememberScrollState())
                ) {
                    ConhecimentoTela(
                        base = e.base,
                        sessao = e.sessao,
                        trechosEscolhidos = e.trechos,
                        aoAlterarBase = { e.alterarBase(it) },
                        aoAlternarTrecho = { e.alternarTrecho(it) },
                        aoAlterarSessao = { e.alterarSessao(it) },
                        aoRemoverFonte = { e.removerFonte(it) },
                        dispatcherPesquisa = Dispatchers.Unconfined,
                        atrasoPesquisaMs = 0L
                    )
                }
            }
        }

        abrirNovaMemoria()
        escrever("Nova memória deste atendimento", "Prefere lance fixo.")
        tocar("Guardar memória")

        val editarBounds = tela.onNode(hasText("Editar") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val desativarBounds = tela.onNode(hasText("Desativar") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val esquecerBounds = tela.onNode(hasText("Esquecer") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()

        assertTrue(editarBounds.right <= larguraEstreita)
        assertTrue(desativarBounds.right <= larguraEstreita)
        assertTrue(esquecerBounds.right <= larguraEstreita)
        assertTrue("Ações de memória devem quebrar linha em largura estreita", esquecerBounds.top >= editarBounds.bottom)

        tocar("Editar")
        val salvarBounds = tela.onNode(hasText("Salvar memória") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        val cancelarBounds = tela.onNode(hasText("Cancelar edição") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        assertTrue(salvarBounds.right <= larguraEstreita)
        assertTrue(cancelarBounds.right <= larguraEstreita)
    }
}
