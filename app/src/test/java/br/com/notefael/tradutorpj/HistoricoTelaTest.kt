package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Testes da folha modal de histórico de revisões, comparação fixa, reabertura inline e restauração. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class HistoricoTelaTest {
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

    private fun linhasDeTeste(quantidade: Int): List<LinhaHistorico> = (1..quantidade).map { numero ->
        LinhaHistorico(
            id = "rev-$numero",
            numero = numero,
            data = "${20 + numero}/12/2026",
            motivo = if (numero == 1) "Versão inicial" else "Mudou valores (taxa, valor)",
            aprovada = numero == 2,
            atual = numero == quantidade
        )
    }

    @Test
    fun rotuloAlternanciaTituloEGuardaRestauracao() {
        assertEquals("Restaurar como novo rascunho", rotuloRestaurarRevisao(restaurando = false))
        assertEquals("Restaurando…", rotuloRestaurarRevisao(restaurando = true))

        val passo1 = alternarEscolhaHistorico(emptyList(), "rev-1")
        assertEquals(listOf("rev-1"), passo1)
        val passo2 = alternarEscolhaHistorico(passo1, "rev-3")
        assertEquals(listOf("rev-1", "rev-3"), passo2)
        val passo3 = alternarEscolhaHistorico(passo2, "rev-5")
        assertEquals(listOf("rev-3", "rev-5"), passo3)
        val passo4 = alternarEscolhaHistorico(passo3, "rev-3")
        assertEquals(listOf("rev-5"), passo4)

        val linhas = linhasDeTeste(4)
        assertEquals("Valores que mudaram", tituloComparacaoHistorico(linhas, listOf("rev-1")))
        assertEquals("Valores que mudaram (Rev. 1 para Rev. 3)", tituloComparacaoHistorico(linhas, listOf("rev-3", "rev-1")))
        assertEquals("Valores que mudaram", tituloComparacaoHistorico(null, listOf("rev-1", "rev-3")))

        val transicoes = mutableListOf<Boolean>()
        val guarda = GuardaReentrada { transicoes += it }
        assertTrue(guarda.entrar())
        assertFalse(guarda.entrar())
        guarda.liberar()
        assertEquals(listOf(true, false), transicoes)
    }

    @Test
    fun valoresQueMudaramFicamFixosNoTopoComSeisRevisoes() {
        val linhas = linhasDeTeste(6)
        val diferencas = listOf(
            ValorAlterado("taxa", "105% CDI", "110% CDI"),
            ValorAlterado("valor", "150.000", "200.000")
        )

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(escuro = false)) {
                Surface(Modifier.fillMaxSize()) {
                    HistoricoPainel(
                        linhas = linhas,
                        escolhas = listOf("rev-1", "rev-6"),
                        diferencas = diferencas,
                        vista = null,
                        corRascunho = corDeRascunho(escuro = false),
                        aoFechar = {},
                        aoEscolher = {},
                        aoReabrir = {},
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    )
                }
            }
        }

        val tituloDiff = tela.onNodeWithText("Valores que mudaram (Rev. 1 para Rev. 6)")
        val primeiraLinhaDiff = tela.onNodeWithText("105% CDI para 110% CDI")
        val primeiroCartao = tela.onNodeWithText("Revisão 6")

        tituloDiff.assertIsDisplayed()
        primeiraLinhaDiff.assertIsDisplayed()
        primeiroCartao.assertIsDisplayed()

        assertTrue(
            tituloDiff.getUnclippedBoundsInRoot().bottom <= primeiroCartao.getUnclippedBoundsInRoot().top
        )
    }

    @Test
    fun reabrirExpandeInlineERestaurarDesabilitaDuranteGravacao() {
        val linhas = linhasDeTeste(6)
        var restaurando by mutableStateOf(false)
        val restauradas = mutableListOf<String>()
        val vista = RevisaoVista(
            numero = 5,
            texto = "CDB Liquidez Diária com rentabilidade de 105% do CDI.",
            valores = listOf("taxa: 105% CDI", "valor: 150000"),
            atualNumero = 6,
            aprovada = false,
            id = "rev-5",
            atual = false
        )

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(escuro = false)) {
                Surface(Modifier.fillMaxSize()) {
                    HistoricoPainel(
                        linhas = linhas,
                        escolhas = listOf("rev-5", "rev-6"),
                        diferencas = listOf(ValorAlterado("taxa", "105% CDI", "110% CDI")),
                        vista = vista,
                        corRascunho = corDeRascunho(escuro = false),
                        aoFechar = {},
                        aoEscolher = {},
                        aoReabrir = {},
                        aoRestaurar = { restauradas += it },
                        restaurando = restaurando,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    )
                }
            }
        }

        tela.onNodeWithText("Revisão 5 reaberta").assertIsDisplayed()
        tela.onNodeWithText("CDB Liquidez Diária com rentabilidade de 105% do CDI.").assertIsDisplayed()
        val botaoRestaurar = tela.onNodeWithText("Restaurar como novo rascunho")
        botaoRestaurar.assertIsDisplayed()
        botaoRestaurar.assertIsEnabled()
        botaoRestaurar.assertHeightIsAtLeast(48.dp)
        botaoRestaurar.performClick()
        assertEquals(listOf("rev-5"), restauradas)

        // Verifica alvos mínimos de 48dp nos demais botões interativos.
        tela.onNodeWithText("Fechar histórico").assertHeightIsAtLeast(48.dp)
        tela.onAllNodesWithText("Na comparação").onFirst().assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Reaberta").assertHeightIsAtLeast(48.dp)
        tela.onAllNodesWithText("Reabrir").onFirst().assertHeightIsAtLeast(48.dp)

        restaurando = true
        tela.waitForIdle()
        val botaoRestaurando = tela.onNodeWithText("Restaurando…")
        botaoRestaurando.assertIsDisplayed()
        botaoRestaurando.assertIsNotEnabled()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun folhaModalMantemAbaRevisaoEBarraAcaoAposFechar() {
        val linhas = linhasDeTeste(3)
        var historicoAberto by mutableStateOf(true)
        var abaRevisar by mutableStateOf(AbaRevisar.REVISAO)

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(escuro = false)) {
                Scaffold(
                    topBar = {
                        PrimaryTabRow(selectedTabIndex = if (abaRevisar == AbaRevisar.PREVIA) 0 else 1) {
                            Tab(selected = abaRevisar == AbaRevisar.PREVIA, onClick = { abaRevisar = AbaRevisar.PREVIA }, text = { Text("Prévia") })
                            Tab(selected = abaRevisar == AbaRevisar.REVISAO, onClick = { abaRevisar = AbaRevisar.REVISAO }, text = { Text("Revisão") })
                        }
                    },
                    bottomBar = {
                        Box(Modifier.fillMaxWidth().padding(12.dp)) {
                            Botao("Aprovar e salvar") {}
                        }
                    }
                ) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        Text("Painel de revisão")
                    }
                }

                if (historicoAberto) {
                    FolhaHistoricoRevisoes(
                        linhas = linhas,
                        escolhas = listOf("rev-1", "rev-3"),
                        diferencas = listOf(ValorAlterado("valor", "150.000", "200.000")),
                        vista = null,
                        corRascunho = corDeRascunho(escuro = false),
                        aoFechar = { historicoAberto = false },
                        aoEscolher = {},
                        aoReabrir = {}
                    )
                }
            }
        }

        tela.onNodeWithText("Histórico de revisões").assertIsDisplayed()
        tela.onNodeWithText("Valores que mudaram (Rev. 1 para Rev. 3)").assertIsDisplayed()
        assertEquals(AbaRevisar.REVISAO, abaRevisar)

        tela.onNodeWithText("Fechar histórico").performClick()
        tela.waitForIdle()

        assertFalse(historicoAberto)
        assertEquals(AbaRevisar.REVISAO, abaRevisar)
        tela.onNodeWithText("Aprovar e salvar").assertIsDisplayed()
    }
}
