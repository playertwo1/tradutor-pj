package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** M37–M39 · Edição numérica dos capítulos. No Robolectric a WebView não carrega; a página é conferida no emulador. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CapitulosTelaTest {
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

    private val f = Ficha(
        grupo = "g",
        produto = "Consórcio",
        cliente = "Padaria Aurora",
        versao = 1,
        aprovada = true,
        dados = JSONObject().put("valor", 200000).put("prazo", 120).put("taxa", 16).put("reserva", 2).put("lance", 20)
            .put("explicacao", "e").put("risco", "r").put("fonte", "f").put("formula", "f").put("calculo", "c").toString()
    )
    private val posicao = mutableStateOf<String?>(null)
    private var dados by mutableStateOf(f.dadosDoLeitor())

    private fun abrir() = tela.setContent { MaterialTheme { Column { CapitulosTela(f, dados, false, posicao, { dados = it }, {}) } } }

    private val restauracao by lazy { StateRestorationTester(tela) }

    private fun abrirPainelMais() {
        tela.onNodeWithText("Mais").performClick()
        tela.waitForIdle()
    }

    private fun pedir(pedido: String) {
        tela.onNodeWithText("Peça outro formato").performTextReplacement(pedido)
        tela.onNodeWithText("Abrir neste formato").performScrollTo().performClick()
        tela.waitForIdle()
    }

    private fun formato() = JSONObject(posicao.value!!).getString("formato")

    @Test fun pedidoDeFormatoAbreListaOCondensadoEVolta() {
        posicao.value = PosicaoLeitor("custo", "relatorio", "prazo-132", 0).paraJson()
        abrir()
        abrirPainelMais()
        pedir("deixa mais bonito")
        tela.onNodeWithText("Diga um formato", substring = true).assertExists()
        assertEquals("relatorio", formato())

        pedir("transforme em resumo")
        assertEquals("resumo", formato())
        assertEquals("custo", JSONObject(posicao.value!!).getString("capitulo"))
        assertEquals("prazo-132", JSONObject(posicao.value!!).getString("cenario"))
        assertEquals(f.dadosDoLeitor(), dados)
        tela.onNodeWithText("Formato: resumo").assertExists()
        tela.onAllNodesWithText("o texto corrido virou", substring = true).assertCountEquals(3)

        tela.onNodeWithText("Voltar para relatório executivo").performClick()
        tela.waitForIdle()
        assertEquals("relatorio", formato())
        tela.onNodeWithText("Formato: resumo").assertDoesNotExist()
    }

    @Test fun mudaSoUmPrazoComparadoSobreviveARotacaoEDesfaz() {
        restauracao.setContent { MaterialTheme { Column { CapitulosTela(f, dados, false, posicao, { dados = it }, {}) } } }
        abrirPainelMais()
        tela.onNodeWithText("Mudar 108 meses").performScrollTo().performClick()
        tela.onNodeWithText("Crédito (R$)").performTextReplacement("900000000")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()
        tela.onNodeWithText("Crédito (R$)").performTextReplacement("150000")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.waitForIdle()
        assertEquals(f.dadosDoLeitor(), dados)
        tela.onNodeWithText("Cenário: valores aprovados").assertExists()

        restauracao.emulateSavedInstanceStateRestore()
        abrirPainelMais()
        tela.onNodeWithText("Mudar 120 meses").assertExists()
        tela.onNodeWithText("Mudar 132 meses").assertExists()
        tela.onNodeWithText("Mudar 108 meses (editado)").performScrollTo().performClick()
        tela.onNodeWithText("150000").assertExists()
        tela.onNodeWithText("Desfazer mudanças deste prazo").performScrollTo().performClick()
        abrirPainelMais()
        tela.onNodeWithText("Mudar 108 meses").assertExists()
        tela.onNodeWithText("(editado)", substring = true).assertDoesNotExist()
    }

    @Test fun mudarOsValoresPrincipaisDescartaOsPrazosEditados() {
        posicao.value = PosicaoLeitor("custo", "relatorio", "prazo-120", 0).paraJson()
        abrir()
        abrirPainelMais()
        tela.onNodeWithText("Mudar 132 meses").performScrollTo().performClick()
        tela.onNodeWithText("Lance (%)").performTextReplacement("30")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        assertEquals("prazo-132", JSONObject(posicao.value!!).getString("cenario"))
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("serão desfeitos", substring = true).assertExists()
        tela.onNodeWithText("Crédito (R$)").performTextReplacement("180000")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.waitForIdle()
        // A marcação volta ao prazo atual, sem sair do capítulo.
        assertEquals("", JSONObject(posicao.value!!).getString("cenario"))
        assertEquals("custo", JSONObject(posicao.value!!).getString("capitulo"))
        abrirPainelMais()
        tela.onNodeWithText("Mudar 132 meses").assertExists()
        tela.onNodeWithText("(editado)", substring = true).assertDoesNotExist()

        // Voltar aos aprovados não ressuscita a edição.
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Voltar aos valores aprovados").performScrollTo().performClick()
        tela.waitForIdle()
        abrirPainelMais()
        tela.onNodeWithText("(editado)", substring = true).assertDoesNotExist()
    }

    @Test fun mudarValoresRecusaForaDoLimiteAplicaERestaura() {
        abrir()
        tela.onNodeWithText("Cenário: valores aprovados").assertExists()
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Prazo (meses)").performTextReplacement("900")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()
        assertEquals(120, JSONObject(dados).getInt("prazo"))

        tela.onNodeWithText("Prazo (meses)").performTextReplacement("100")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.waitForIdle()
        assertEquals(100, JSONObject(dados).getInt("prazo"))
        tela.onNodeWithText("Cenário: exploração").assertExists()

        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Voltar aos valores aprovados").performScrollTo().performClick()
        tela.waitForIdle()
        assertEquals(120, JSONObject(dados).getInt("prazo"))
        tela.onNodeWithText("Cenário: valores aprovados").assertExists()
    }

    @Test fun edicoesNaoSalvasEErrosSobrevivemARotacaoESemVazamentoEntreCenarios() {
        restauracao.setContent { MaterialTheme { Column { CapitulosTela(f, dados, false, posicao, { dados = it }, {}) } } }
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Crédito (R$)").performTextReplacement("175000")
        tela.onNodeWithText("Prazo (meses)").performTextReplacement("900")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()

        restauracao.emulateSavedInstanceStateRestore()
        tela.onNodeWithText("Mudar valores").assertExists()
        tela.onNodeWithText("175000").assertExists()
        tela.onNodeWithText("900").assertExists()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()

        // Alterna para Mais -> prazo comparado e valida restauração e isolamento entre prazos.
        abrirPainelMais()
        tela.onNodeWithText("Mudar 108 meses").performScrollTo().performClick()
        tela.onNodeWithText("Crédito (R$)").performTextReplacement("900000000")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()

        restauracao.emulateSavedInstanceStateRestore()
        tela.onNodeWithText("Mudar 108 meses").assertExists()
        tela.onNodeWithText("900000000").assertExists()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()

        // Volta para Mais e abre outro prazo: o valor digitado em 108 meses não pode vazar.
        tela.onNodeWithText("Voltar").performClick()
        tela.waitForIdle()
        tela.onNodeWithText("Mudar só um prazo da comparação").assertExists()
        tela.onNodeWithText("Mudar 132 meses").performScrollTo().performClick()
        tela.onNodeWithText("Mudar 132 meses").assertExists()
        tela.onNodeWithText("900000000").assertDoesNotExist()
        tela.onNodeWithText("fora do limite", substring = true).assertDoesNotExist()
    }

    @Test fun voltarNavegaPassoAPassoNosSubpaineisELiberaVoltarNaPagina() {
        var dispatcher: OnBackPressedDispatcher? = null
        var fechouNoBackDaPagina = false
        tela.setContent {
            MaterialTheme {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                BackHandler { fechouNoBackDaPagina = true }
                Column { CapitulosTela(f, dados, false, posicao, { dados = it }, { fechouNoBackDaPagina = true }) }
            }
        }

        // Em Mais -> edição de prazo, Back volta primeiro para MaisOpcoes e depois para PAGINA.
        abrirPainelMais()
        tela.onNodeWithText("Mudar 108 meses").performScrollTo().performClick()
        tela.onNodeWithText("Mudar 108 meses").assertExists()

        tela.runOnIdle { dispatcher!!.onBackPressed() }
        tela.waitForIdle()
        assertFalse(fechouNoBackDaPagina)
        tela.onNodeWithText("Mudar só um prazo da comparação").assertExists()

        tela.runOnIdle { dispatcher!!.onBackPressed() }
        tela.waitForIdle()
        assertFalse(fechouNoBackDaPagina)
        tela.onNodeWithText("Mais").assertExists()
        tela.onNodeWithText("Mudar só um prazo da comparação").assertDoesNotExist()

        // Em VALORES, Back volta para PAGINA sem fechar o diálogo.
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Voltar").assertExists()
        tela.runOnIdle { dispatcher!!.onBackPressed() }
        tela.waitForIdle()
        assertFalse(fechouNoBackDaPagina)
        tela.onNodeWithText("Mudar valores").assertExists()

        // Em PAGINA, o BackHandler de CapitulosTela está desativado e o Back segue adiante.
        tela.runOnIdle { dispatcher!!.onBackPressed() }
        tela.waitForIdle()
        assertTrue(fechouNoBackDaPagina)
    }

    @Test fun talkBackExpoeCabecalhosDeSecaoELiveRegionEmErro() {
        abrir()
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Mudar valores")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        abrirPainelMais()
        tela.onNodeWithText("Outro formato")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        tela.onNodeWithText("Mudar só um prazo da comparação")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        tela.onNodeWithText("Mudar 108 meses").performScrollTo().performClick()
        tela.onNodeWithText("Mudar 108 meses")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test fun erroDeMontagemUsaLiveRegionPolite() {
        dados = "{}"
        abrir()
        tela.onNodeWithText("Não consegui montar os capítulos", substring = true)
            .assertExists()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test fun apresentacaoAprovadaLigaEDesligaFlagKeepScreenOn() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val window = activity.window
        var telaAtual by mutableStateOf("Revisar")
        var aprovada by mutableStateOf(true)
        var ativo by mutableStateOf(true)

        fun telaAcesa(): Boolean = (window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0

        tela.setContent {
            if (ativo) {
                EfeitoManterTelaAcesa(window, manterTelaAcesa(telaAtual, aprovada))
            }
        }
        tela.waitForIdle()
        assertFalse(telaAcesa())

        telaAtual = "Apresentar"
        aprovada = false
        tela.waitForIdle()
        assertFalse(telaAcesa())

        aprovada = true
        tela.waitForIdle()
        assertTrue(telaAcesa())

        telaAtual = "Compartilhar com o cliente"
        tela.waitForIdle()
        assertFalse(telaAcesa())

        telaAtual = "Apresentar"
        tela.waitForIdle()
        assertTrue(telaAcesa())

        ativo = false
        tela.waitForIdle()
        assertFalse(telaAcesa())
    }

    @Test fun capitulosDialogoMantemTelaAcesaEnquantoAberto() {
        var aberto by mutableStateOf(true)
        tela.setContent {
            MaterialTheme {
                if (aberto) {
                    CapitulosDialogo(
                        f = f,
                        dados = dados,
                        escuro = false,
                        posicao = posicao,
                        aoMudar = { dados = it },
                        aoFechar = { aberto = false }
                    )
                }
            }
        }
        tela.waitForIdle()
        val dialogo = ShadowDialog.getLatestDialog()
        val dialogView = dialogo?.window?.decorView
        assertTrue(dialogo != null && dialogo.isShowing)
        assertTrue(algumaViewMantemTelaAcesa(dialogView!!))

        aberto = false
        tela.waitForIdle()
        assertFalse(dialogo.isShowing)
    }

    private fun algumaViewMantemTelaAcesa(view: android.view.View): Boolean {
        if (view.keepScreenOn) return true
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                if (algumaViewMantemTelaAcesa(view.getChildAt(i))) return true
            }
        }
        return false
    }
}
