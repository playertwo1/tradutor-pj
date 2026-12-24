package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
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
        escrever("Assunto", "lance")
        ver(frase)
        tocar("Escolher para o pedido")
        assertEquals(1, e.trechos.values.flatten().size)

        tocar("Remover acesso a esta fonte")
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
        escrever("Assunto", "lance")
        tocar("Escolher para o pedido")
        e.incluirNoPedido()
        assertEquals(1, e.incluidos.size)
        val durante = gravado(e)
        assertTrue(durante.base.materiais(e.sessao).isEmpty())
        assertTrue(durante.base.memorias(e.sessao).isEmpty())
        assertTrue(durante.trechos.isEmpty() && durante.incluidos.isEmpty())

        tocar("Encerrar conversa temporária e descartar o que ela cadastrou")
        sumiu(frase)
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
        escrever("Assunto", "lance")
        ver("• Prefere lance fixo.")

        tocar("Editar")
        escrever("Texto da memória", " ")
        tocar("Salvar memória")
        ver(RecusaMemoria.TEXTO_RECUSADO.mensagem)
        assertEquals("Prefere lance fixo.", e.base.memorias(e.sessao).single().texto)
        escrever("Texto da memória", "Prefere lance livre.")
        tocar("Salvar memória")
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
}
