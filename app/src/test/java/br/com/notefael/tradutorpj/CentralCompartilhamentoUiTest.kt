package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Testes de UI Compose em retrato 412x915 dp para a Central de Compartilhamento:
 * rolagem vertical com prévia limitada a 300 dp, troca de formato no erro de MP4 e guarda de reentrada em Preparar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CentralCompartilhamentoUiTest {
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
    val compose = createComposeRule()

    private lateinit var ctx: android.content.Context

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
        id = "f-ui-1",
        grupo = "g-ui",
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
    fun retrato412x915MantemPrevia300DpEAlcancaSecao4PreviaMensagemEHistorico() {
        val f = fichaAprovada()
        val material = materialDaEscolha(f, cenariosDePreparacao(f), EscolhaCentral(formato = FormatoCentral.CARDS))
        acrescentarPreparacao(ctx, registrarPreparacao("hist-1", 1_700_000_000_000L, material, FormatoCentral.CARDS))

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
                                .testTag("previa_webview")
                        ) {
                            Text("Prévia do explicador")
                        }
                        Text("Cenário: aprovado")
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

        compose.onNodeWithTag("previa_webview")
            .assertIsDisplayed()
            .assertHeightIsEqualTo(300.dp)

        compose.onNodeWithText("4. Arquivo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Preparar Cards").performScrollTo().assertIsDisplayed()

        // Aguarda a geração assíncrona de PreviaDeImagens (ou confirma que a prévia apareceu).
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithContentDescription("Prévia do primeiro card").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithContentDescription("Prévia do primeiro card").performScrollTo().assertIsDisplayed()

        // Histórico de preparações deve ficar alcançável via rolagem.
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Histórico de preparações").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Histórico de preparações").performScrollTo().assertIsDisplayed()

        // Alterna para Mensagem e verifica o OutlinedTextField alcançável.
        compose.onNodeWithText("Mensagem").performScrollTo().performClick()
        compose.onNodeWithText("4. Mensagem").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Abrir folha com a mensagem").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aoTrocarFormatoNoPainelMp4AlternaParaPdfEHtmlELimpaErro() {
        val f = fichaAprovada()

        compose.setContent {
            val localCtx = LocalContext.current
            var erroCompartilhar by remember { mutableStateOf("Erro anterior de envio") }
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (erroCompartilhar.isNotEmpty()) {
                            Text(erroCompartilhar)
                        }
                        CentralCompartilhamento(
                            ctx = localCtx,
                            f = f,
                            formatoAtual = "MP4",
                            aoPdf = { _, _ -> },
                            aoHtmlExplicador = { _, _ -> },
                            reler = { f },
                            painelMp4 = { _, trocarFormato, _ ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        erroCompartilhar = ""
                                        trocarFormato("PDF")
                                    }) { Text("Compartilhar em PDF") }
                                    TextButton(onClick = {
                                        erroCompartilhar = ""
                                        trocarFormato("HTML")
                                    }) { Text("Compartilhar em HTML") }
                                }
                            }
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Erro anterior de envio").assertIsDisplayed()
        compose.onNodeWithText("Compartilhar em PDF").performScrollTo().performClick()
        compose.onNodeWithText("Compartilhar PDF").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Compartilhar HTML do explicador").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Erro anterior de envio").assertDoesNotExist()

        compose.onNodeWithText("MP4").performScrollTo().performClick()
        compose.onNodeWithText("Compartilhar em HTML").performScrollTo().performClick()
        compose.onNodeWithText("Preparar HTML").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun prepararIgnoraCincoToquesRapidosGravaUmRegistroELiberaAposFalha() {
        val f = fichaAprovada()
        val execucoes = AtomicInteger(0)
        val liberarGeracao = CompletableDeferred<Unit>()
        val falharNaProxima = AtomicBoolean(false)
        val arquivoSimulado = File(ctx.cacheDir, "card-teste.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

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
                                val tentativa = execucoes.incrementAndGet()
                                if (falharNaProxima.get()) {
                                    throw IllegalStateException("Falha simulada no gerador")
                                }
                                if (tentativa == 1) {
                                    liberarGeracao.await()
                                }
                                listOf(arquivoSimulado)
                            },
                            gravarHistorico = ::acrescentarPreparacao
                        )
                    }
                }
            }
        }

        val botaoPreparar = compose.onNodeWithText("Preparar Cards")
        botaoPreparar.performScrollTo().assertIsEnabled().performClick()

        // Enquanto o primeiro trabalho roda, o botão entra em estado ocupado e desabilitado.
        // O histórico carrega fora da tela principal e empurra o botão: rola de novo até a tela assentar.
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching { compose.onNodeWithText("Preparando Cards...").performScrollTo().assertIsDisplayed() }.isSuccess
        }
        compose.onNodeWithText("Preparando Cards...").assertIsNotEnabled()

        // Quatro toques extras rápidos enquanto ocupado não disparam novas execuções.
        repeat(4) {
            compose.onNodeWithText("Preparando Cards...").performClick()
        }
        assertEquals(1, execucoes.get())

        // Conclui a geração e valida 1 única execução e 1 registro em preparacoes.json.
        liberarGeracao.complete(Unit)
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Abrir folha do Android").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Abrir folha do Android").performScrollTo().assertIsDisplayed()
        assertEquals(1, execucoes.get())
        assertEquals(1, lerPreparacoesOuFalhar(ctx).size)

        // Falha em nova preparação deve resetar preparando e liberar GuardaReentrada no finally.
        falharNaProxima.set(true)
        compose.onNodeWithText("PNG").performScrollTo().performClick()
        compose.onNodeWithText("Preparar PNG").performScrollTo().assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Bloqueado: Falha simulada no gerador").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Preparar PNG").performScrollTo().assertIsEnabled()

        // Após a falha, tentar novamente funciona normalmente.
        falharNaProxima.set(false)
        compose.onNodeWithText("Preparar PNG").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                compose.onNodeWithText("Abrir folha do Android").fetchSemanticsNode()
                true
            }.getOrDefault(false)
        }
        assertEquals(3, execucoes.get())
        assertEquals(2, lerPreparacoesOuFalhar(ctx).size)
    }

    private fun abrirCentral(f: Ficha, formatoAtual: String, reler: suspend (String) -> Ficha?, aoPdf: (Int?, (String?) -> Unit) -> Unit = { _, _ -> }) {
        compose.setContent {
            val localCtx = LocalContext.current
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        CentralCompartilhamento(
                            ctx = localCtx,
                            f = f,
                            formatoAtual = formatoAtual,
                            aoPdf = aoPdf,
                            aoHtmlExplicador = { _, _ -> },
                            painelMp4 = { _, _, _ -> },
                            reler = reler
                        )
                    }
                }
            }
        }
    }

    private fun esperarTexto(texto: String) = compose.waitUntil(timeoutMillis = 5_000L) {
        runCatching { compose.onNodeWithText(texto).fetchSemanticsNode() }.isSuccess
    }

    private fun area() = ctx.getSystemService(android.content.ClipboardManager::class.java)

    private fun folhaAberta() = Shadows.shadowOf(ctx as android.app.Application).nextStartedActivity

    @Test
    fun copiarTextoCopiaOExibidoRelidoForaDaTelaPrincipalESemEnviar() {
        val f = fichaAprovada()
        val naPrincipal = AtomicBoolean(true)
        abrirCentral(f, "Mensagem", {
            naPrincipal.set(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
            f
        })
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().performTextReplacement("Texto revisado pelo autor")
        // Editado sem vínculo novo continua valendo: copia o que está na tela.
        compose.onNodeWithText("Copiar texto").performScrollTo().performClick()
        esperarTexto("Texto copiado. Nada foi enviado.")
        assertEquals("Texto revisado pelo autor", area().primaryClip!!.getItemAt(0).text.toString())
        compose.waitUntil(timeoutMillis = 5_000L) {
            compose.waitForIdle()
            lerPreparacoesOuFalhar(ctx).size == 1
        }
        assertEquals(EstadoPreparacao.PREPARADO, lerPreparacoesOuFalhar(ctx).single().estado)
        assertEquals(false, naPrincipal.get())
        assertNull(folhaAberta())
    }

    @Test
    fun copiarEAbrirSaoRecusadosQuandoAFichaMudouNoAcervo() {
        val f = fichaAprovada()
        abrirCentral(f, "Mensagem", { f.copy(aprovada = false) })
        for (botao in listOf("Copiar texto", "Abrir folha com a mensagem")) {
            compose.onNodeWithText(botao).performScrollTo().performClick()
            esperarTexto("Bloqueado: O explicador voltou a rascunho. Aprove antes de enviar.")
        }
        assertNull(area().primaryClip)
        assertNull(folhaAberta())
        assertEquals(0, lerPreparacoesOuFalhar(ctx).size)
    }

    @Test
    fun mensagemVaziaNaoECopiada() {
        val f = fichaAprovada()
        abrirCentral(f, "Mensagem", { f })
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().performTextReplacement("")
        compose.onNodeWithText("Copiar texto").performScrollTo().performClick()
        esperarTexto("Bloqueado: Mensagem vazia.")
        assertNull(area().primaryClip)
        assertEquals(0, lerPreparacoesOuFalhar(ctx).size)
    }

    @Test
    fun prepararEAbrirFolhaDeArquivoRelemAFicha() {
        val f = fichaAprovada()
        var gravada: Ficha? = null
        abrirCentral(f, "HTML", { gravada })
        compose.onNodeWithText("Preparar HTML").performScrollTo().performClick()
        esperarTexto("Bloqueado: O explicador não está mais na biblioteca.")
        assertEquals(0, lerPreparacoesOuFalhar(ctx).size)

        gravada = f
        compose.onNodeWithText("Preparar HTML").performScrollTo().performClick()
        esperarTexto("Abrir folha do Android")
        gravada = f.copy(versao = 2)
        compose.onNodeWithText("Abrir folha do Android").performScrollTo().performClick()
        esperarTexto("Bloqueado: O aprovado mudou. Abra de novo e prepare outra vez.")
        assertNull(folhaAberta())
        assertEquals(EstadoPreparacao.PREPARADO, lerPreparacoesOuFalhar(ctx).single().estado)
    }

    @Test
    fun pdfSoEntraNoHistoricoQuandoAFolhaAbre() {
        val f = fichaAprovada()
        var abrir: ((String?) -> Unit)? = null
        abrirCentral(f, "PDF", { f }) { _, aoAbrir -> abrir = aoAbrir }
        compose.onNodeWithText("Compartilhar PDF").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000L) {
            compose.waitForIdle()
            abrir != null
        }
        // Toque sem folha (geração falhou ou ainda roda) não registra.
        compose.waitForIdle()
        assertEquals(0, lerPreparacoesOuFalhar(ctx).size)
        compose.runOnUiThread { abrir!!.invoke(null) }
        compose.waitUntil(timeoutMillis = 5_000L) {
            compose.waitForIdle()
            lerPreparacoesOuFalhar(ctx).size == 1
        }
        val r = lerPreparacoesOuFalhar(ctx).single()
        assertEquals(FormatoCentral.PDF to EstadoPreparacao.FOLHA_ABERTA, r.formato to r.estado)
    }
}
