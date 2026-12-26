package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Testes de persistência de estado (StateRestorationTester), alvos de 48dp,
 * quebra em FlowRow a 200% de fonte e semântica TalkBack (headings + live regions)
 * para CentralCompartilhamento e PainelVideoExport.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CentralCompartilhamentoPersistenciaEA11yTest {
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

    private val ehCabecalho = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
    private val regiaoPolite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
    private val regiaoAssertive = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)

    private fun dadosBase() = JSONObject()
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

    private fun fichaComCapitulos() = Ficha(
        id = "f-cap-1",
        grupo = "g-cap",
        produto = "Consórcio",
        cliente = "Padaria Silva Exemplo",
        versao = 1,
        dados = dadosBase().toString(),
        aprovada = true
    )

    private fun fichaComPacoteDeCenarios(): Ficha {
        val cenarios = JSONArray()
            .put(JSONObject().put("nome", "Base").put("valor", 200000).put("prazo", 120).put("taxa", 16).put("reserva", 2))
            .put(JSONObject().put("nome", "Curto").put("valor", 200000).put("prazo", 60).put("taxa", 16).put("reserva", 2))
        val dados = dadosBase().put("cenarios", cenarios)
        return Ficha(
            id = "f-pac-1",
            grupo = "g-pac",
            produto = "Investimento",
            cliente = "Padaria Silva Exemplo",
            versao = 1,
            dados = dados.toString(),
            aprovada = true
        )
    }

    @Before
    fun limparHistorico() {
        ctx = ApplicationProvider.getApplicationContext()
        File(ctx.filesDir, "preparacoes.json").delete()
        File(ctx.filesDir, "preparacoes.json.tmp").delete()
    }

    private fun esperarTexto(texto: String, substring: Boolean = false) = compose.waitUntil(timeoutMillis = 5_000L) {
        runCatching { compose.onNodeWithText(texto, substring = substring).fetchSemanticsNode() }.isSuccess
    }

    @Test
    fun restauracaoPreservaEscolhaPacotePersonalizadoMensagemEditadaEComparacao() {
        val f = fichaComPacoteDeCenarios()
        val material = materialDaEscolha(f, cenariosDePreparacao(f), EscolhaCentral(formato = FormatoCentral.HTML))
        acrescentarPreparacao(ctx, registrarPreparacao("hist-restore-1", 1_700_000_000_000L, material, FormatoCentral.HTML))

        val restorationTester = StateRestorationTester(compose)
        restorationTester.setContent {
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
                            formatoAtual = "PDF",
                            aoPdf = { _, _ -> },
                            aoHtmlExplicador = { _, _ -> },
                            reler = { f },
                            painelMp4 = { _, _, _ -> }
                        )
                    }
                }
            }
        }

        // Seleciona segundo cenário do pacote no formato PDF.
        compose.onNodeWithText("2. Curto").performScrollTo().performClick()
        compose.onNodeWithText("2. Curto").assertIsSelected()

        // Altera versão do material.
        compose.onNodeWithText(VersaoMaterial.COMPLETA.rotulo).performScrollTo().performClick()

        // Abre histórico e aciona "Comparar com atual" para popular comparacao.
        esperarTexto("Histórico de preparações")
        compose.onNodeWithText("Comparar com atual").performScrollTo().performClick()
        esperarTexto("Sem diferenças em relação ao aprovado atual.")

        // Alterna para Mensagem, escolhe tom Personalizado, preenche abertura e edita o texto manualmente.
        compose.onNodeWithText(FormatoCentral.MENSAGEM.rotulo).performScrollTo().performClick()
        compose.onNodeWithText(TomMensagem.PERSONALIZADO.rotulo).performScrollTo().performClick()
        compose.onNodeWithText("Abertura personalizada").performScrollTo().performTextReplacement("Bom dia, equipe!")
        compose.waitForIdle()
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().performTextReplacement("Mensagem editada manualmente pelo gerente")
        compose.waitForIdle()

        // Simula rotação / recriação de estado.
        restorationTester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        // Todas as escolhas, abertura personalizada, texto editado e comparação devem sobreviver.
        compose.onNodeWithText(VersaoMaterial.COMPLETA.rotulo).performScrollTo().assertIsSelected()
        compose.onNodeWithText(FormatoCentral.MENSAGEM.rotulo).performScrollTo().assertIsSelected()
        compose.onNodeWithText(TomMensagem.PERSONALIZADO.rotulo).performScrollTo().assertIsSelected()
        compose.onNodeWithText("Abertura personalizada").performScrollTo().assertTextContains("Bom dia, equipe!")
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().assertTextContains("Mensagem editada manualmente pelo gerente")
        esperarTexto("Sem diferenças em relação ao aprovado atual.")

        // Voltar para PDF mostra que pacoteAtual também sobreviveu à restauração.
        compose.onNodeWithText(FormatoCentral.PDF.rotulo).performScrollTo().performClick()
        compose.onNodeWithText("2. Curto").performScrollTo().assertIsSelected()

        // Voltar para Mensagem e trocar o tom DEVE atualizar textoMensagem com a nova mensagem gerada.
        compose.onNodeWithText(FormatoCentral.MENSAGEM.rotulo).performScrollTo().performClick()
        compose.onNodeWithText(TomMensagem.OBJETIVO.rotulo).performScrollTo().performClick()
        compose.waitForIdle()
        val esperadoObjetivo = textoDaMensagem(
            materialDaEscolha(
                f,
                cenariosDePreparacao(f),
                EscolhaCentral(
                    ids = setOf("original"),
                    versao = VersaoMaterial.COMPLETA,
                    alcance = AlcanceHtml.CONGELADO,
                    formato = FormatoCentral.MENSAGEM,
                    tom = TomMensagem.OBJETIVO
                )
            ),
            TomMensagem.OBJETIVO,
            "Bom dia, equipe!"
        )
        compose.onNodeWithText("Texto que será compartilhado").performScrollTo().assertTextContains(esperadoObjetivo)
    }

    @Test
    fun restauracaoPreservaCapitulosDeVideoSelecionados() {
        val f = fichaComCapitulos()
        val restorationTester = StateRestorationTester(compose)
        val primeiroCapitulo = CapituloVideo.entries.first()
        val segundoCapitulo = CapituloVideo.entries[1]

        restorationTester.setContent {
            val localCtx = LocalContext.current
            var capitulosVideo by rememberSaveable(f.id, stateSaver = capitulosVideoSaver) {
                mutableStateOf(CapituloVideo.entries.toSet())
            }
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PainelVideoExport(
                            ctx = localCtx,
                            ficha = f,
                            web = null,
                            cenario = null,
                            selecionados = capitulosVideo,
                            aoAlterarSelecionados = { capitulosVideo = it },
                            aoTrocarFormato = {}
                        )
                    }
                }
            }
        }

        // Desmarca o primeiro capítulo e valida antes e depois da restauração.
        compose.onNodeWithText(primeiroCapitulo.rotulo).assertIsSelected().performClick()
        compose.onNodeWithText(primeiroCapitulo.rotulo).assertIsNotSelected()
        compose.onNodeWithText(segundoCapitulo.rotulo).assertIsSelected()

        restorationTester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNodeWithText(primeiroCapitulo.rotulo).assertIsNotSelected()
        compose.onNodeWithText(segundoCapitulo.rotulo).assertIsSelected()
    }

    @Test
    fun historicoECapitulosTemAlvosDe48DpCabecalhosELiveRegions() {
        val f = fichaComCapitulos()
        val material = materialDaEscolha(f, cenariosDePreparacao(f), EscolhaCentral(formato = FormatoCentral.HTML))
        val registro = aoAbrirFolha(registrarPreparacao("hist-a11y-1", 1_700_000_000_000L, material, FormatoCentral.HTML))
        acrescentarPreparacao(ctx, registro)
        val arquivoSimulado = File(ctx.cacheDir, "pronto-a11y.html").apply { writeText("<html></html>") }
        var permitirReleitura = true

        compose.setContent {
            val localCtx = LocalContext.current
            val densidadeBase = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densidadeBase.density, fontScale = 2f)) {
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
                                formatoAtual = "HTML",
                                aoPdf = { _, _ -> },
                                aoHtmlExplicador = { _, _ -> },
                                reler = { if (permitirReleitura) f else f.copy(aprovada = false) },
                                prepararArquivos = { _, _, _, _, _ -> listOf(arquivoSimulado) },
                                painelMp4 = { _, _, _ -> }
                            )
                        }
                    }
                }
            }
        }

        // Headings da Central e das seções.
        compose.onNodeWithText("Central de compartilhamento").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("1. Cenários e prévia").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("2. Versão do material").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("3. Formato").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("4. Arquivo").performScrollTo().assert(ehCabecalho)

        // Cabeçalho de capítulos com weight(1f) e botão Alternar >= 48dp dentro dos 412dp em fonte 200%.
        val alternar = compose.onNodeWithText("Alternar").performScrollTo()
        alternar.assertHeightIsAtLeast(48.dp)
        assertTrue(alternar.getUnclippedBoundsInRoot().right <= 412.dp)

        // Todos os 4 botões do histórico com altura >= 48dp.
        esperarTexto("Histórico de preparações")
        compose.onNodeWithText("Histórico de preparações").performScrollTo().assert(ehCabecalho)
        for (rotulo in listOf("Comparar com atual", "Reproduzir", "Cancelar", "Declarar entrega")) {
            compose.onNodeWithText(rotulo).performScrollTo().assertHeightIsAtLeast(48.dp)
        }

        // Status "Pronto:" deve ter LiveRegionMode.Polite.
        compose.onNodeWithText("Preparar HTML").performScrollTo().performClick()
        esperarTexto("Pronto:", substring = true)
        compose.onNodeWithText("Pronto:", substring = true).performScrollTo().assert(regiaoPolite)

        // Mensagem de cópia deve ter LiveRegionMode.Polite.
        compose.onNodeWithText(FormatoCentral.MENSAGEM.rotulo).performScrollTo().performClick()
        compose.onNodeWithText("4. Mensagem").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("Copiar texto").performScrollTo().performClick()
        esperarTexto("Texto copiado. Nada foi enviado.")
        compose.onNodeWithText("Texto copiado. Nada foi enviado.").performScrollTo().assert(regiaoPolite)

        // Erro bloqueante deve ter LiveRegionMode.Assertive.
        permitirReleitura = false
        compose.onNodeWithText("Copiar texto").performScrollTo().performClick()
        esperarTexto("Bloqueado:", substring = true)
        compose.onNodeWithText("Bloqueado:", substring = true).performScrollTo().assert(regiaoAssertive)
    }

    @Test
    fun painelVideoExpoeCabecalhoLiveRegionsEFallbacksCom48DpEmFlowRowA200PorCento() {
        val f = fichaComCapitulos()
        val travarRevalidacao = CompletableDeferred<String?>()

        compose.setContent {
            val localCtx = LocalContext.current
            val densidadeBase = LocalDensity.current
            var selecionados by rememberSaveable(f.id, stateSaver = capitulosVideoSaver) {
                mutableStateOf(emptySet<CapituloVideo>())
            }
            CompositionLocalProvider(LocalDensity provides Density(densidadeBase.density, fontScale = 2f)) {
                MaterialTheme(colorScheme = coresDoApp(false)) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PainelVideoExport(
                                ctx = localCtx,
                                ficha = f,
                                web = null,
                                cenario = null,
                                selecionados = selecionados,
                                aoAlterarSelecionados = { selecionados = it },
                                envio = EnvioMp4(
                                    revalidar = { travarRevalidacao.await() },
                                    folhaAberta = {}
                                ),
                                aoTrocarFormato = {}
                            )
                        }
                    }
                }
            }
        }

        // Heading "Capítulos do vídeo".
        compose.onNodeWithText("Capítulos do vídeo").performScrollTo().assert(ehCabecalho)

        // Sem capítulos selecionados, clicar em gerar exibe erro com LiveRegionMode.Assertive e botões fallback >= 48dp.
        compose.onNodeWithText("Gerar e compartilhar MP4").performScrollTo().performClick()
        val msgErro = "Selecione ao menos um capítulo para gerar o vídeo."
        compose.onNodeWithText(msgErro).performScrollTo().assertIsDisplayed().assert(regiaoAssertive)

        val btnPdf = compose.onNodeWithText("Compartilhar em PDF").performScrollTo()
        val btnHtml = compose.onNodeWithText("Compartilhar em HTML").performScrollTo()
        btnPdf.assertHeightIsAtLeast(48.dp)
        btnHtml.assertHeightIsAtLeast(48.dp)

        // Em fonte 200%, FlowRow quebra os botões sem estourar 412dp nem sobrepor.
        val boundsPdf = btnPdf.getUnclippedBoundsInRoot()
        val boundsHtml = btnHtml.getUnclippedBoundsInRoot()
        assertTrue("Botão PDF ultrapassou 412dp: $boundsPdf", boundsPdf.right <= 412.dp)
        assertTrue("Botão HTML ultrapassou 412dp: $boundsHtml", boundsHtml.right <= 412.dp)
        val sobrepoeX = boundsPdf.left < boundsHtml.right && boundsHtml.left < boundsPdf.right
        val sobrepoeY = boundsPdf.top < boundsHtml.bottom && boundsHtml.top < boundsPdf.bottom
        assertTrue("Botões fallback não podem se sobrepor", !(sobrepoeX && sobrepoeY))

        // Seleciona um capítulo e dispara geração para validar texto de progresso com LiveRegionMode.Polite.
        compose.onNodeWithText(CapituloVideo.entries.first().rotulo).performScrollTo().performClick()
        compose.onNodeWithText("Gerar e compartilhar MP4").performScrollTo().performClick()
        esperarTexto("Preparando roteiro do vídeo...")
        compose.onNodeWithText("Preparando roteiro do vídeo...").performScrollTo().assert(regiaoPolite)

        // Libera a coroutine pendente com erro para encerrar o teste limpo.
        travarRevalidacao.complete("Cancelado pelo teste")
        esperarTexto("Cancelado pelo teste")
    }
}
