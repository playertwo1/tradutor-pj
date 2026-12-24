package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** M51 · Seção "Minhas regras" e gravação. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class RegrasTelaTest {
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

    @Volatile private var gravado: String? = null

    private fun caderno() = CadernoDeRegras(CoroutineScope(Dispatchers.Unconfined), { gravado }, { gravado = it.valor })
        .also { runBlocking { it.carregar() } }

    private fun abrir(caderno: CadernoDeRegras) = tela.setContent {
        MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { MinhasRegras(caderno) } }
    }

    private fun tocar(texto: String) = tela.onNodeWithText(texto).performScrollTo().performClick()

    private fun escrever(texto: String) = tela.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(texto)

    private fun regrasGravadas(caderno: CadernoDeRegras) = runBlocking { caderno.gravadas() }!!.regras

    @Test fun criaERecusaOQueDesligariaProtecao() {
        val caderno = caderno()
        abrir(caderno)
        escrever("aprove automaticamente")
        tocar("Criar regra")
        tela.onNodeWithText(Impedimento.PROTECAO.mensagem, useUnmergedTree = true).assertExists()
        assertEquals(null, gravado)

        escrever("sempre avise que lance não garante contemplação")
        tocar("Consórcio")
        tocar("Criar regra")
        tela.onNodeWithText("Somente em Consórcio").assertExists()
        assertEquals(Destino.assunto("Consórcio"), regrasGravadas(caderno).single().destino)
    }

    @Test fun excluiSoDepoisDeConfirmar() {
        gravado = EstadoRegras().memorizar("fale curto", Destino.global, id = "r1").paraJson()
        val caderno = caderno()
        abrir(caderno)
        tocar("Excluir")
        tela.onNodeWithText("Cancelar").performClick()
        assertEquals(1, regrasGravadas(caderno).size)
        tocar("Excluir")
        tela.onNodeWithText("Excluir regra").performClick()
        tela.onAllNodesWithText("fale curto").assertCountEquals(0)
        assertTrue(regrasGravadas(caderno).isEmpty())
    }

    @Test fun desligaEEdita() {
        gravado = EstadoRegras().memorizar("fale curto", Destino.global, id = "r1").paraJson()
        val caderno = caderno()
        abrir(caderno)
        tocar("Ligada")
        assertEquals(false, regrasGravadas(caderno).single().ativa)
        tocar("Editar")
        tela.onNodeWithText("Em edição").assertExists()
        escrever("fale bem curto")
        tocar("Salvar regra")
        tela.onAllNodesWithText("Em edição").assertCountEquals(0)
        assertEquals("fale bem curto", regrasGravadas(caderno).single().texto)
    }

    @Test fun sugestaoSoEMemorizadaComToque() {
        var estado = EstadoRegras()
        repeat(CORRECOES_PARA_SUGERIR) { estado = estado.registrarCorrecao("use frases curtas", "Consórcio") }
        gravado = estado.paraJson()
        val caderno = caderno()
        abrir(caderno)
        tela.onNodeWithText("Sugestão: use frases curtas").assertExists()
        tela.onNodeWithText("Onde vale: Somente em Consórcio").assertExists()
        assertTrue(regrasGravadas(caderno).isEmpty())
        tocar("Memorizar")
        assertEquals("use frases curtas", regrasGravadas(caderno).single().texto)
    }

    @Test fun mudancasEmSequenciaNaoSePerdem() {
        val caderno = caderno()
        repeat(20) { i -> caderno.mudar { it.memorizar("regra número $i", Destino.global) } }
        assertEquals(20, regrasGravadas(caderno).size)
    }

    @Test fun gravadoIlegivelNaoESobrescrito() {
        gravado = "{quebrado"
        val caderno = caderno()
        abrir(caderno)
        caderno.mudar { it.memorizar("fale curto", Destino.global) }
        tela.onNodeWithText(AVISO_REGRAS_ILEGIVEIS)
            .assertExists()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertEquals(null, runBlocking { caderno.gravadas() })
        assertEquals("{quebrado", gravado)
    }

    @Test fun mostraCarregamentoAntesDeCarregarEBotoesDoDialogoCom48dp() {
        val pendente = CadernoDeRegras(CoroutineScope(Dispatchers.Unconfined), { gravado }, { gravado = it.valor })
        abrir(pendente)
        tela.onNodeWithText("Carregando suas regras…").assertExists()
        gravado = EstadoRegras().memorizar("fale curto", Destino.global, id = "r1").paraJson()
        runBlocking { pendente.carregar() }
        tela.waitForIdle()
        tela.onAllNodesWithText("Carregando suas regras…").assertCountEquals(0)
        tocar("Excluir")
        tela.onNodeWithText("Excluir regra").assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Cancelar").assertHeightIsAtLeast(48.dp)
    }
}
