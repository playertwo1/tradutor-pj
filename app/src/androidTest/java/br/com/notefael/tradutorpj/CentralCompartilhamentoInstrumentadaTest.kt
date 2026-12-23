package br.com.notefael.tradutorpj

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Testes instrumentados da Central de Compartilhamento:
 * alcançabilidade por rolagem com prévia limitada a 300 dp, troca de formato no erro de MP4
 * e proteção contra reentrada no botão Preparar.
 */
@RunWith(AndroidJUnit4::class)
class CentralCompartilhamentoInstrumentadaTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var ctx: Context

    private fun dados() = JSONObject()
        .put("valor", 200000)
        .put("prazo", 120)
        .put("taxa", 16)
        .put("reserva", 2)
        .put("explicacao", "Explicação fictícia")
        .put("risco", "Sem garantia de contemplação")
        .put("fonte", "Banco Central, série 4390 10/12/2026")
        .put("indices", "Selic referência 10/12/2026")
        .put("formula", "credito")
        .put("calculo", "parcela")

    private fun fichaAprovada() = Ficha(
        id = "f-inst-1",
        grupo = "g-inst",
        produto = "Consórcio",
        cliente = "Padaria Silva Exemplo",
        versao = 1,
        dados = dados().toString(),
        aprovada = true
    )

    @Before
    fun limparHistorico() {
        ctx = ApplicationProvider.getApplicationContext()
        File(ctx.filesDir, "preparacoes.json").delete()
        File(ctx.filesDir, "preparacoes.json.tmp").delete()
    }

    @Test
    fun rolagemVerticalAlcancaSecao4MensagemEHistoricoComPreviaLimitada() {
        val f = fichaAprovada()
        val material = materialDaEscolha(f, cenariosDePreparacao(f), EscolhaCentral(formato = FormatoCentral.CARDS))
        acrescentarPreparacao(ctx, registrarPreparacao("inst-hist-1", 1_700_000_000_000L, material, FormatoCentral.CARDS))

        compose.setContent {
            val localCtx = LocalContext.current
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier
                                .height(ALTURA_PREVIA_COMPARTILHAMENTO)
                                .fillMaxWidth()
                                .testTag("previa_webview_inst")
                        ) {
                            Text("Prévia do explicador")
                        }
                        CentralCompartilhamento(
                            ctx = localCtx,
                            f = f,
                            formatoAtual = "Cards",
                            aoPdf = { _, _ -> },
                            aoHtmlExplicador = { _, _ -> },
                            reler = { f },
                            painelMp4 = { _, _, _ -> }
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag("previa_webview_inst")
            .assertIsDisplayed()
            .assertHeightIsEqualTo(300.dp)

        compose.onNodeWithText("4. Arquivo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Preparar Cards").performScrollTo().assertIsDisplayed()

        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Histórico de preparações").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Histórico de preparações").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Mensagem").performScrollTo().performClick()
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun trocaDeFormatoNoPainelMp4AlternaParaPdfEHtml() {
        val f = fichaAprovada()

        compose.setContent {
            val localCtx = LocalContext.current
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CentralCompartilhamento(
                            ctx = localCtx,
                            f = f,
                            formatoAtual = "MP4",
                            aoPdf = { _, _ -> },
                            aoHtmlExplicador = { _, _ -> },
                            reler = { f },
                            painelMp4 = { _, trocarFormato, _ ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { trocarFormato("PDF") }) { Text("Compartilhar em PDF") }
                                    TextButton(onClick = { trocarFormato("HTML") }) { Text("Compartilhar em HTML") }
                                }
                            }
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Compartilhar em PDF").performScrollTo().performClick()
        compose.onNodeWithText("Compartilhar PDF").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("MP4").performScrollTo().performClick()
        compose.onNodeWithText("Compartilhar em HTML").performScrollTo().performClick()
        compose.onNodeWithText("Preparar HTML").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun prepararProtegidoExecutaUmaVezELiberaAposFalha() {
        val f = fichaAprovada()
        val execucoes = AtomicInteger(0)
        val liberar = CompletableDeferred<Unit>()
        val falhar = AtomicBoolean(false)
        val arquivo = File(ctx.cacheDir, "inst-card.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        compose.setContent {
            val localCtx = LocalContext.current
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CentralCompartilhamento(
                            ctx = localCtx,
                            f = f,
                            formatoAtual = "Cards",
                            aoPdf = { _, _ -> },
                            aoHtmlExplicador = { _, _ -> },
                            reler = { f },
                            painelMp4 = { _, _, _ -> },
                            prepararArquivos = { _, _, _, _, _ ->
                                val n = execucoes.incrementAndGet()
                                if (falhar.get()) throw IllegalStateException("Erro simulado")
                                if (n == 1) liberar.await()
                                listOf(arquivo)
                            },
                            gravarHistorico = ::acrescentarPreparacao
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Preparar Cards").performScrollTo().performClick()
        compose.onNodeWithText("Preparando Cards...").performScrollTo().assertIsNotEnabled()
        repeat(4) { compose.onNodeWithText("Preparando Cards...").performClick() }
        assertEquals(1, execucoes.get())

        liberar.complete(Unit)
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Abrir folha do Android").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        assertEquals(1, execucoes.get())
        assertEquals(1, lerPreparacoesOuFalhar(ctx).size)

        falhar.set(true)
        compose.onNodeWithText("PNG").performScrollTo().performClick()
        compose.onNodeWithText("Preparar PNG").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Bloqueado: Erro simulado").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Preparar PNG").performScrollTo().assertIsEnabled()
    }
}
