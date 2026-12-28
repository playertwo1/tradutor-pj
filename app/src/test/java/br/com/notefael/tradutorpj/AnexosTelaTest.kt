package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

/** M30.4 e M32.4: o que o gerente lê na lista de arquivos. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class AnexosTelaTest {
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

    private class Memoria(private val livre: Long) : ArmazenamentoAnexos {
        private val arquivos = HashMap<String, ByteArray>()
        override fun espacoLivre() = livre
        override fun gravar(caminho: String): OutputStream = object : ByteArrayOutputStream() {
            override fun close() {
                arquivos[caminho] = toByteArray()
            }
        }
        override fun abrir(caminho: String): InputStream = ByteArrayInputStream(arquivos.getValue(caminho))
        override fun apagar(caminho: String) {
            arquivos.remove(caminho)
        }
    }

    private class Fonte(
        override val nome: String,
        private val bytes: ByteArray,
        private val revogada: Boolean = false
    ) : FonteAnexo {
        override val mime: String? = null
        override val tamanho = bytes.size.toLong()
        override val origem = OrigemAnexo.ARQUIVOS
        override fun abrir(): InputStream = if (revogada) throw SecurityException("revogada") else ByteArrayInputStream(bytes)
    }

    private fun mostrar(vararg fontes: FonteAnexo, livre: Long = 1L shl 40) {
        val anexos = AnexosAtendimento("atendimento-ficticio", Memoria(livre), extrator = ExtratorDeMateriais())
        anexos.selecionar(fontes.toList()).forEach { anexos.processar(it.id) }
        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(anexos.itens(), emptyMap(), {}, {}, {}, {}, {}, { _, _ -> }, {})
                }
            }
        }
    }

    private fun ve(texto: String, vezes: Int = 1) = assertEquals(texto, vezes, tela.onAllNodes(hasText(texto, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)

    private fun zip(vararg itens: Pair<String, String>): ByteArray {
        val saida = ByteArrayOutputStream()
        ZipOutputStream(saida).use { zip ->
            itens.forEach { (nome, conteudo) ->
                zip.putNextEntry(ZipEntry(nome))
                zip.write(conteudo.toByteArray())
                zip.closeEntry()
            }
        }
        return saida.toByteArray()
    }

    private val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val rels = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private fun celula(ref: String, texto: String) = "<c r=\"$ref\" t=\"inlineStr\"><is><t>$texto</t></is></c>"
    private fun aba(dados: String) = "<worksheet xmlns=\"$ns\"><sheetData>$dados</sheetData></worksheet>"

    private fun planilha(protecao: String = "") = zip(
        "xl/workbook.xml" to "<workbook xmlns=\"$ns\" xmlns:r=\"$rels\">$protecao<sheets>" +
            "<sheet name=\"Resumo\" sheetId=\"1\" r:id=\"r1\"/><sheet name=\"Detalhe\" sheetId=\"2\" r:id=\"r2\"/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"r1\" Type=\"$rels/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "<Relationship Id=\"r2\" Type=\"$rels/worksheet\" Target=\"worksheets/sheet2.xml\"/></Relationships>",
        // Cabeçalho "Valor" repetido, C2 vazia e linha 3 sem a coluna C.
        "xl/worksheets/sheet1.xml" to aba(
            "<row r=\"1\">${celula("A1", "Item")}${celula("B1", "Valor")}${celula("C1", "Valor")}</row>" +
                "<row r=\"2\">${celula("A2", "Café")}<c r=\"B2\"><v>1500.5</v></c><c r=\"C2\"/></row>" +
                "<row r=\"3\">${celula("A3", "Leite")}<c r=\"B3\"><v>0</v></c></row>"
        ),
        "xl/worksheets/sheet2.xml" to aba("<row r=\"1\">${celula("A1", "Total")}</row><row r=\"2\"><c r=\"A2\"><f>Resumo!B2*2</f></c></row>")
    )

    @Test fun planilhaMostraAbasCelulasVaziasFormulaSemValorEAvisos() {
        mostrar(Fonte("contas.xlsx", planilha()))
        ve("Resumo!B2: 1.500,5", 0)
        tela.onNode(hasText("Selecionar linhas", substring = true) and hasClickAction()).performScrollTo().performClick()
        ve("Resumo!B2: 1.500,5")
        ve("Resumo!C2: (vazio)")
        ve("Resumo!C3: (vazio)")
        ve("Resumo!B3: 0")
        ve("Resumo!C2: 0", 0)
        ve("Detalhe!A2: fórmula sem valor: Resumo!B2*2")
        ve("Cabeçalho duplicado \"Valor\" passou a \"Valor_2\".")
        ve("Linha 3 da aba Resumo incompleta.")
    }

    @Test fun planilhaProtegidaDizOMotivoENaoOfereceRepetir() {
        val senha = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 1)
        mostrar(Fonte("senha.xlsx", senha), Fonte("travada.xlsx", planilha("<workbookProtection/>")))
        ve("Arquivo com senha, protegido ou em formato antigo", 2)
        ve("Resumo!", 0)
        tela.onNodeWithText("Tentar de novo").assertDoesNotExist()
    }

    @Test fun incompativelRevogadoEDuplicadoTemMensagemPropria() {
        mostrar(
            Fonte("programa.apk", "x".toByteArray()),
            Fonte("revogado.txt", "a".toByteArray(), revogada = true),
            Fonte("nota.txt", "igual".toByteArray()),
            Fonte("copia.txt", "igual".toByteArray())
        )
        ve("Tipo não aceito, ou a extensão não combina com o conteúdo.")
        ve("O Android não permite mais ler este arquivo. Escolha-o de novo.")
        ve("Este arquivo já está neste atendimento.")
    }

    @Test fun faltaDeEspacoEAvisada() {
        mostrar(Fonte("nota.txt", "texto".toByteArray()), livre = 10)
        ve("Espaço insuficiente no aparelho.")
    }

    private fun anexoOcrExemplo(): Pair<Anexo, RevisaoOcrAnexo> {
        val regiao = RegiaoOcr(0.1f, 0.2f, 0.8f, 0.35f)
        val linha = LinhaExtraida(
            numero = 2,
            texto = "Total: R$ 95.300,00",
            origem = "Foto · Região 2",
            confianca = 0.78,
            regiao = regiao
        )
        val anexo = Anexo(
            id = "anexo-ocr-1",
            atendimentoId = "atendimento-ficticio",
            nome = "nota-ficticia.jpg",
            mime = "image/jpeg",
            tipo = TipoAnexo.IMAGEM,
            origem = OrigemAnexo.ARQUIVOS,
            tamanho = 2048L,
            estado = EstadoAnexo.PreviaPronta(linha.texto),
            caminho = "anexo-ocr-1.jpg",
            hash = "hash-ficticio"
        )
        val revisao = RevisaoOcrAnexo(
            linhas = listOf(linha),
            paginas = 1,
            usouOcr = true
        )
        return anexo to revisao
    }

    @Test fun recorteMostraCarregandoEnquantoSuspendeExibeImagemEReciclaAoFechar() {
        val (anexo, revisao) = anexoOcrExemplo()
        val pendente = CompletableDeferred<Bitmap?>()
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexo),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(anexo.id to revisao),
                        carregarRecorte = { _, _ -> pendente.await() }
                    )
                }
            }
        }

        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.onNodeWithText("Recorte · Foto · Região 2").assertIsDisplayed()
        tela.onNodeWithText("Carregando recorte…").assertIsDisplayed()

        pendente.complete(bitmap)
        tela.waitForIdle()

        tela.onNodeWithText("Carregando recorte…").assertDoesNotExist()
        tela.onNodeWithContentDescription("Recorte original de Foto · Região 2").assertIsDisplayed()
        assertFalse(bitmap.isRecycled)

        tela.onNodeWithText("Fechar").performClick()
        tela.waitForIdle()

        tela.onNodeWithText("Recorte · Foto · Região 2").assertDoesNotExist()
        assertTrue(bitmap.isRecycled)
    }

    @Test fun recorteMostraErroEmPortuguesERecuperaAoTentarDeNovo() {
        val (anexo, revisao) = anexoOcrExemplo()
        val tentativas = AtomicInteger(0)
        val bitmapRecuperado = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexo),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(anexo.id to revisao),
                        carregarRecorte = { _, _ ->
                            if (tentativas.incrementAndGet() == 1) null else bitmapRecuperado
                        }
                    )
                }
            }
        }

        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.waitForIdle()

        tela.onNodeWithText(
            "Não foi possível carregar o recorte deste trecho. Confira o arquivo original ou tente novamente."
        ).assertIsDisplayed()
        tela.onNodeWithText("Tentar de novo").assertIsDisplayed()
        tela.onNodeWithText("Fechar").assertIsDisplayed()

        tela.onNodeWithText("Tentar de novo").performClick()
        tela.waitForIdle()

        assertEquals(2, tentativas.get())
        tela.onNodeWithContentDescription("Recorte original de Foto · Região 2").assertIsDisplayed()
        assertFalse(bitmapRecuperado.isRecycled)

        tela.onNodeWithText("Fechar").performClick()
        tela.waitForIdle()
        assertTrue(bitmapRecuperado.isRecycled)
    }

    @Test fun recorteFechadoAntesDoRetornoReciclaBitmapTardioSemReabrirDialogo() {
        val (anexo, revisao) = anexoOcrExemplo()
        val pendente = CompletableDeferred<Bitmap?>()
        val bitmapTardio = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexo),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(anexo.id to revisao),
                        carregarRecorte = { _, _ ->
                            withContext(NonCancellable) { pendente.await() }
                        }
                    )
                }
            }
        }

        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.onNodeWithText("Carregando recorte…").assertIsDisplayed()

        tela.onNodeWithText("Fechar").performClick()
        tela.waitForIdle()
        tela.onNodeWithText("Recorte · Foto · Região 2").assertDoesNotExist()

        pendente.complete(bitmapTardio)
        tela.waitForIdle()

        assertTrue(bitmapTardio.isRecycled)
        tela.onNodeWithText("Recorte · Foto · Região 2").assertDoesNotExist()
    }

    @Test fun recorteReciclaBitmapAoSairDaComposicao() {
        val (anexo, revisao) = anexoOcrExemplo()
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        var exibir by mutableStateOf(true)

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                if (exibir) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AnexosTela(
                            itens = listOf(anexo),
                            linhasEscolhidas = emptyMap(),
                            aoEscolher = {},
                            aoLer = {},
                            aoCancelar = {},
                            aoRepetir = {},
                            aoRemover = {},
                            aoAlternarLinha = { _, _ -> },
                            aoGuardar = {},
                            revisoesOcr = mapOf(anexo.id to revisao),
                            carregarRecorte = { _, _ -> bitmap }
                        )
                    }
                }
            }
        }

        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.waitForIdle()
        tela.onNodeWithContentDescription("Recorte original de Foto · Região 2").assertIsDisplayed()
        assertFalse(bitmap.isRecycled)

        exibir = false
        tela.waitForIdle()

        assertTrue(bitmap.isRecycled)
    }

    @Test fun recorteComExcecaoMostraErroMantemTextoDaLinhaERecupera() {
        val (anexo, revisao) = anexoOcrExemplo()
        val tentativas = AtomicInteger(0)
        val bitmapRecuperado = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexo),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(anexo.id to revisao),
                        carregarRecorte = { _, _ ->
                            if (tentativas.incrementAndGet() == 1) {
                                throw OutOfMemoryError("memoria insuficiente ficticia")
                            }
                            bitmapRecuperado
                        }
                    )
                }
            }
        }

        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.waitForIdle()

        tela.onNodeWithText(
            "Não foi possível carregar o recorte deste trecho. Confira o arquivo original ou tente novamente."
        ).assertIsDisplayed()
        assertTrue(
            tela.onAllNodes(hasText("Total: R$ 95.300,00", substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes().size >= 2
        )

        tela.onNodeWithText("Tentar de novo").performClick()
        tela.waitForIdle()

        tela.onNodeWithContentDescription("Recorte original de Foto · Região 2").assertIsDisplayed()
        tela.onNodeWithText("Fechar").performClick()
        tela.waitForIdle()
        assertTrue(bitmapRecuperado.isRecycled)
    }

    @Test fun restauracaoPreservaTextoEditadoNaConferenciaOcr() {
        val (anexo, revisao) = anexoOcrExemplo()
        val restauracao = StateRestorationTester(tela)

        restauracao.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexo),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(anexo.id to revisao)
                    )
                }
            }
        }

        val campo = hasSetTextAction() and hasText("Corrigir texto da linha 2")
        tela.onNode(campo).performScrollTo().performTextReplacement("Total corrigido: R$ 96.400,00")
        tela.onNodeWithText("Total corrigido: R$ 96.400,00").assertIsDisplayed()

        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()

        tela.onNodeWithText("Total corrigido: R$ 96.400,00").performScrollTo().assertIsDisplayed()
    }

    @Test fun restauracaoReabreERecarregaDialogoDeRecorteSemVazarBitmap() {
        val (anexo, revisao) = anexoOcrExemplo()
        val restauracao = StateRestorationTester(tela)
        val carregamentos = AtomicInteger(0)
        val bitmapAntes = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val bitmapDepois = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        restauracao.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexo),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(anexo.id to revisao),
                        carregarRecorte = { _, _ ->
                            if (carregamentos.incrementAndGet() == 1) bitmapAntes else bitmapDepois
                        }
                    )
                }
            }
        }

        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.waitForIdle()
        tela.onNodeWithContentDescription("Recorte original de Foto · Região 2").assertIsDisplayed()
        assertEquals(1, carregamentos.get())
        assertFalse(bitmapAntes.isRecycled)

        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()

        assertTrue(bitmapAntes.isRecycled)
        assertEquals(2, carregamentos.get())
        tela.onNodeWithText("Recorte · Foto · Região 2").assertIsDisplayed()
        tela.onNodeWithContentDescription("Recorte original de Foto · Região 2").assertIsDisplayed()
        assertFalse(bitmapDepois.isRecycled)

        tela.onNodeWithText("Fechar").performClick()
        tela.waitForIdle()
        assertTrue(bitmapDepois.isRecycled)
        tela.onNodeWithText("Recorte · Foto · Região 2").assertDoesNotExist()

        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()
        assertEquals(2, carregamentos.get())
        tela.onNodeWithText("Recorte · Foto · Região 2").assertDoesNotExist()
    }

    @Test fun acessibilidadeCabecalhoCheckboxLiveRegionsAlvosEAvisoCamera() {
        val anexoRecebido = Anexo(
            id = "anexo-recebido",
            atendimentoId = "atendimento-ficticio",
            nome = "pendente.pdf",
            mime = "application/pdf",
            tipo = TipoAnexo.PDF,
            origem = OrigemAnexo.ARQUIVOS,
            tamanho = 1024L,
            estado = EstadoAnexo.Recebido
        )
        val anexoPronto = Anexo(
            id = "anexo-pronto",
            atendimentoId = "atendimento-ficticio",
            nome = "cotacao.txt",
            mime = "text/plain",
            tipo = TipoAnexo.TEXTO,
            origem = OrigemAnexo.ARQUIVOS,
            tamanho = 512L,
            estado = EstadoAnexo.PreviaPronta("Taxa: 1,45% a.m.\nPrazo: 36 meses")
        )
        val revisaoParcial = RevisaoOcrAnexo(
            linhas = listOf(
                LinhaExtraida(numero = 1, texto = "Taxa: 1,45% a.m.", origem = "Página 1", confianca = 0.96),
                LinhaExtraida(numero = 2, texto = "Prazo: 36 meses", origem = "Página 1", confianca = 0.96)
            ),
            paginas = 2,
            usouOcr = true,
            paginasNaoLidas = listOf(2)
        )
        val anexoIlegivel = Anexo(
            id = "anexo-ilegivel",
            atendimentoId = "atendimento-ficticio",
            nome = "borrada.jpg",
            mime = "image/jpeg",
            tipo = TipoAnexo.IMAGEM,
            origem = OrigemAnexo.ARQUIVOS,
            tamanho = 2048L,
            estado = EstadoAnexo.PreviaPronta(null)
        )
        val revisaoIlegivel = RevisaoOcrAnexo(
            linhas = emptyList(),
            paginas = 1,
            usouOcr = true,
            ilegivel = true,
            motivoIlegivel = "Imagem sem nitidez suficiente."
        )
        val (anexoRecorte, revisaoRecorte) = anexoOcrExemplo()
        var linhasEscolhidas by mutableStateOf<Map<String, Set<Int>>>(emptyMap())

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(anexoRecebido, anexoPronto, anexoIlegivel, anexoRecorte),
                        linhasEscolhidas = linhasEscolhidas,
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { id, numero ->
                            val atual = linhasEscolhidas[id].orEmpty()
                            linhasEscolhidas = linhasEscolhidas + (id to if (numero in atual) atual - numero else atual + numero)
                        },
                        aoGuardar = {},
                        revisoesOcr = mapOf(
                            anexoPronto.id to revisaoParcial,
                            anexoIlegivel.id to revisaoIlegivel,
                            anexoRecorte.id to revisaoRecorte
                        ),
                        carregarRecorte = { _, _ -> null },
                        verificarCameraDisponivel = { false }
                    )
                }
            }
        }

        // Cabeçalho principal com semântica de heading()
        tela.onNodeWithText("Arquivos do atendimento")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        // Aviso de câmera com LiveRegionMode.Polite e botão Dispensar >= 48dp
        tela.onNodeWithText("Fotografar").performClick()
        val msgCamera = mensagemCamera(BloqueioCamera.SEM_APLICATIVO_CAMERA)
        tela.onNodeWithText(msgCamera)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tela.onNode(hasText("Dispensar") and hasClickAction())
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        tela.onAllNodesWithText(msgCamera).assertCountEquals(0)

        // Três TextButtons com altura mínima de 48dp
        tela.onNode(hasText("Cancelar leitura") and hasClickAction())
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
        tela.onAllNodes(hasText("Remover do atendimento") and hasClickAction())[0]
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
        tela.onAllNodes(hasText("Guardar na base deste atendimento") and hasClickAction())[0]
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)

        // Aviso de páginas não lidas e cartão de bloqueio OCR com LiveRegionMode.Polite
        tela.onNodeWithText("Sem texto lido em: pág. 2. Confira no arquivo original antes de usar.")
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tela.onNode(hasText("Leitura bloqueada para envio", substring = true))
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

        // Linhas selecionáveis com Role.Checkbox, ToggleableState e >= 48dp
        tela.onNode(hasText("Selecionar linhas (2)") and hasClickAction()).performScrollTo().performClick()
        val linha1 = tela.onNode(hasText("Taxa: 1,45% a.m.", substring = true))
        linha1.performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
            .performClick()
        linha1.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))

        // Banner de erro de recorte com LiveRegionMode.Polite e "!" sem semântica
        tela.onNodeWithText("Ver recorte").performScrollTo().performClick()
        tela.waitForIdle()
        tela.onNodeWithText(
            "Não foi possível carregar o recorte deste trecho. Confira o arquivo original ou tente novamente."
        ).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tela.onAllNodesWithText("!", useUnmergedTree = true).assertCountEquals(0)
        tela.onNodeWithText("Fechar").performClick()
    }

    @Test fun botoesTopoEAcoesEmpilhamOuQuebramEmLarguraCompactaEFonteGrande() {
        val (anexoOcr, revisaoOcr) = anexoOcrExemplo()
        val anexoCamera = anexoOcr.copy(id = "anexo-cam-compacto", origem = OrigemAnexo.CAMERA)
        val larguraCompacta = 300.dp

        tela.setContent {
            val densidadeAtual = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(densidadeAtual.density, fontScale = 1.5f)
            ) {
                MaterialTheme(colorScheme = coresDoApp(false)) {
                    Column(
                        Modifier
                            .width(larguraCompacta)
                            .verticalScroll(rememberScrollState())
                    ) {
                        AnexosTela(
                            itens = listOf(anexoCamera),
                            linhasEscolhidas = emptyMap(),
                            aoEscolher = {},
                            aoLer = {},
                            aoCancelar = {},
                            aoRepetir = {},
                            aoRemover = {},
                            aoAlternarLinha = { _, _ -> },
                            aoGuardar = {},
                            revisoesOcr = mapOf(anexoCamera.id to revisaoOcr),
                            carregarRecorte = { _, _ -> null },
                            verificarCameraDisponivel = { true }
                        )
                    }
                }
            }
        }

        val fotografarBounds = tela.onNode(hasText("Fotografar") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val escolherBounds = tela.onNode(hasText("Escolher arquivos") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Botões do topo devem empilhar em largura compacta / fonte 1.5x", escolherBounds.top >= fotografarBounds.bottom)
        assertTrue(fotografarBounds.right <= larguraCompacta)
        assertTrue(escolherBounds.right <= larguraCompacta)

        val verRecorteBounds = tela.onNode(hasText("Ver recorte") and hasClickAction())
            .performScrollTo()
            .getUnclippedBoundsInRoot()
        val confirmarBounds = tela.onNode(hasText("Confirmar valor") and hasClickAction())
            .performScrollTo()
            .getUnclippedBoundsInRoot()
        assertTrue(verRecorteBounds.right <= larguraCompacta)
        assertTrue(confirmarBounds.right <= larguraCompacta)
    }
}
