package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Testes de persistência, hierarquia visual, headings e alvos de 48dp na tela Detalhe. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class DetalheTelaTest {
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

    private val ehCabecalho = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private val v1 = Ficha(
        id = "f-1",
        grupo = "g-detalhe",
        produto = "Consórcio",
        cliente = "Padaria Fictícia",
        versao = 1,
        dados = "{}",
        data = 1_700_000_000_000L,
        aprovada = true
    )

    private val v2 = Ficha(
        id = "f-2",
        grupo = "g-detalhe",
        produto = "Consórcio",
        cliente = "Padaria Fictícia",
        versao = 2,
        dados = "{}",
        data = 1_700_100_000_000L,
        aprovada = false
    )

    @Test
    fun restauracaoMantemDialogoDeApagarAbertoNoDetalhe() {
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            var confirmar by rememberSaveable { mutableStateOf(false) }
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DetalheConteudo(
                        ficha = v1,
                        versoesDoGrupo = listOf(v1, v2),
                        cliente = v1.cliente,
                        erroCliente = null,
                        trocandoCliente = false,
                        apagandoDetalhe = false,
                        confirmarApagar = confirmar,
                        aoMudarCliente = {},
                        aoTrocarCliente = {},
                        aoAbrirOffline = {},
                        aoAlterarConfirmarApagar = { confirmar = it },
                        aoConfirmarApagar = { confirmar = false }
                    )
                }
            }
        }

        tela.onNodeWithText("Mover para a lixeira")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        tela.waitForIdle()

        tela.onNodeWithText("Mover para a lixeira?").assertIsDisplayed()
        tela.onNodeWithText("2 versões de Consórcio para Padaria Fictícia ficarão na lixeira por 30 dias antes da remoção definitiva.")
            .assertIsDisplayed()
        tela.onAllNodesWithText("Mover para a lixeira")[1].assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Cancelar").assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()

        tela.onNodeWithText("Mover para a lixeira?").assertIsDisplayed()
        tela.onAllNodesWithText("Mover para a lixeira")[1].assertIsDisplayed()
        tela.onNodeWithText("Cancelar").assertIsDisplayed()
    }

    @Test
    fun detalheUsaSingularParaUmaVersaoEMovendoDuranteOperacao() {
        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DetalheConteudo(
                        ficha = v1,
                        versoesDoGrupo = listOf(v1),
                        cliente = v1.cliente,
                        erroCliente = null,
                        trocandoCliente = false,
                        apagandoDetalhe = true,
                        confirmarApagar = true,
                        aoMudarCliente = {},
                        aoTrocarCliente = {},
                        aoAbrirOffline = {},
                        aoAlterarConfirmarApagar = {},
                        aoConfirmarApagar = {}
                    )
                }
            }
        }

        tela.onNodeWithText("Movendo…").performScrollTo().assertIsDisplayed()
        tela.onNodeWithText("1 versão de Consórcio para Padaria Fictícia ficará na lixeira por 30 dias antes da remoção definitiva.")
            .assertIsDisplayed()
    }

    @Test
    fun detalheExpoeHeadingsEAlvosDe48dpNosBotoes() {
        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DetalheConteudo(
                        ficha = v1,
                        versoesDoGrupo = listOf(v1, v2),
                        cliente = v1.cliente,
                        erroCliente = null,
                        trocandoCliente = false,
                        apagandoDetalhe = false,
                        confirmarApagar = false,
                        aoMudarCliente = {},
                        aoTrocarCliente = {},
                        aoAbrirOffline = {},
                        aoAlterarConfirmarApagar = {},
                        aoConfirmarApagar = {}
                    )
                }
            }
        }

        tela.onNodeWithText("Consórcio · Padaria Fictícia").assert(ehCabecalho)
        tela.onNodeWithText("Versões").performScrollTo().assert(ehCabecalho)
        tela.onNodeWithText("Aprovado v1 ·", substring = true)
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Rascunho v2 ·", substring = true)
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Mover para a lixeira")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Abrir offline")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun detalheUsaHierarquiaCorretaCorDeErroERememberSaveableNoMainActivity() {
        val mainKt = File("src/main/java/br/com/notefael/tradutorpj/MainActivity.kt").readText()
        assertTrue(
            "confirmar deve usar rememberSaveable em MainActivity",
            "var confirmar by rememberSaveable { mutableStateOf(false) }" in mainKt
        )
        assertTrue(
            "Trocar cliente deve usar BotaoSecundario",
            "BotaoSecundario(\n        if (trocandoCliente) \"Trocando cliente…\" else \"Trocar cliente\"" in mainKt
        )
        assertTrue(
            "Abrir offline deve permanecer como Botao primário",
            "Botao(\"Abrir offline\"" in mainKt
        )
        assertTrue(
            "Versões deve usar TituloSecao",
            "TituloSecao(\"Versões\")" in mainKt
        )
        val trechoDetalhe = mainKt.substringAfter("internal fun DetalheConteudo(")
        val ocorrenciasErro = Regex("ButtonDefaults\\.textButtonColors\\(contentColor = MaterialTheme\\.colorScheme\\.error\\)")
            .findAll(trechoDetalhe)
            .count()
        assertTrue(
            "Botões Mover para a lixeira devem usar cor de erro",
            ocorrenciasErro == 2
        )
        val trechoMoverLixeira = mainKt
            .substringAfter("val ok = bib.excluirComConfirmacao(grupo, true)")
            .substringBefore("\"Configurações\" ->")
        assertTrue(
            "Mover para a lixeira deve limpar ficha e fichaId antes de sair do detalhe",
            "ficha = null" in trechoMoverLixeira && "fichaId = \"\"" in trechoMoverLixeira
        )
        assertTrue(
            "Desfazer do Snackbar deve serializar via guardaLixeira com liberação em finally e feedback",
            "guardaLixeira.entrar()" in trechoMoverLixeira &&
                "guardaLixeira.liberar()" in trechoMoverLixeira &&
                "Explicador restaurado para a biblioteca." in trechoMoverLixeira
        )
    }
}
