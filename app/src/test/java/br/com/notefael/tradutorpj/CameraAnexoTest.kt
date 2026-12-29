package br.com.notefael.tradutorpj

import android.app.Application
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CameraAnexoTest {
    @get:Rule(order = 0)
    val registrarActivity = object : ExternalResource() {
        private fun limparCacheFileProvider() {
            val campo = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            campo.isAccessible = true
            (campo.get(null) as? MutableMap<*, *>)?.clear()
        }

        override fun before() {
            limparCacheFileProvider()
            val app = ApplicationProvider.getApplicationContext<Application>()
            val info = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(info)
        }

        override fun after() {
            limparCacheFileProvider()
        }
    }

    @get:Rule(order = 1)
    val tela = createComposeRule()

    @Test fun pathsXmlDeclaraCacheCameraEFileProviderResolveUriPrivada() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var encontrouCamera = false
        val parser = app.resources.getXml(R.xml.paths)
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "cache-path") {
                val nome = parser.getAttributeValue(null, "name")
                val caminho = parser.getAttributeValue(null, "path")
                if (nome == "camera" && caminho == "camera/") {
                    encontrouCamera = true
                }
            }
            parser.next()
        }
        assertTrue("paths.xml deve declarar cache-path camera/", encontrouCamera)

        val arquivo = criarArquivoTemporarioCamera(app.cacheDir, "20261225_101010")
        try {
            val uri = uriTemporariaCamera(app, arquivo)
            assertEquals("content", uri.scheme)
            assertEquals("${app.packageName}.files", uri.authority)
            assertTrue(uri.toString().contains("/camera/"))
        } finally {
            apagarArquivoTemporarioCamera(arquivo)
        }
    }

    @Test fun fonteUriPropagaOrigemArquivosPorPadraoECameraQuandoInformada() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val arquivo = criarArquivoTemporarioCamera(app.cacheDir, "20261225_101500")
        try {
            arquivo.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            val uri = uriTemporariaCamera(app, arquivo)

            val padrao = FonteUri.de(app, uri)
            val camera = FonteUri.de(app, uri, OrigemAnexo.CAMERA)

            assertEquals(OrigemAnexo.ARQUIVOS, padrao.origem)
            assertEquals(OrigemAnexo.CAMERA, camera.origem)
            assertTrue(camera.nome.endsWith(".jpg"))
            assertEquals("image/jpeg", camera.mime)
            assertEquals(4L, camera.tamanho)
            assertEquals(TipoAnexo.IMAGEM, tipoDeAnexo(camera.nome, camera.mime))
        } finally {
            apagarArquivoTemporarioCamera(arquivo)
        }
    }

    @Test fun bloqueioParaFotografarEMensagemCameraCobremSemCameraEFalhaArquivo() {
        assertNull(bloqueioParaFotografar(cameraDisponivel = true, arquivoPreparado = true))
        assertEquals(
            BloqueioCamera.SEM_APLICATIVO_CAMERA,
            bloqueioParaFotografar(cameraDisponivel = false, arquivoPreparado = true)
        )
        assertEquals(
            BloqueioCamera.FALHA_PREPARAR_ARQUIVO,
            bloqueioParaFotografar(cameraDisponivel = true, arquivoPreparado = false)
        )
        assertTrue(mensagemCamera(BloqueioCamera.SEM_APLICATIVO_CAMERA).contains("Escolher arquivos"))
        assertTrue(mensagemCamera(BloqueioCamera.FALHA_PREPARAR_ARQUIVO).contains("Escolher arquivos"))
    }

    @Test fun arquivoTemporarioCameraCriadoNaPastaCameraEApagadoComSeguranca() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val arquivo = criarArquivoTemporarioCamera(app.cacheDir, "20261225_102000")
        assertTrue(arquivo.exists())
        assertEquals(PASTA_CACHE_CAMERA, arquivo.parentFile?.name)
        assertTrue(arquivo.name.endsWith(".jpg"))

        assertTrue(apagarArquivoTemporarioCamera(arquivo))
        assertFalse(arquivo.exists())
        assertTrue(apagarArquivoTemporarioCamera(arquivo))
        assertFalse(apagarArquivoTemporarioCamera(null))
    }

    @Test fun telaSemCameraMostraAvisoInlineEMantemEscolherArquivosAtivo() {
        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = emptyList(),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        verificarCameraDisponivel = { false }
                    )
                }
            }
        }

        tela.onNodeWithText("Fotografar").assertIsDisplayed().performClick()
        tela.onNodeWithText(mensagemCamera(BloqueioCamera.SEM_APLICATIVO_CAMERA)).assertIsDisplayed()
        tela.onNodeWithText("Escolher arquivos").assertIsDisplayed().assertIsEnabled()
    }

    @Test fun refazerFotoApareceEmCartaoCameraComFalhaOuIlegivelENaoEmArquivoComum() {
        val cameraFalha = Anexo(
            id = "cam-falha",
            atendimentoId = "atendimento-ficticio",
            nome = "foto_cotacao_falha.jpg",
            mime = "image/jpeg",
            tipo = TipoAnexo.IMAGEM,
            origem = OrigemAnexo.CAMERA,
            tamanho = 1024L,
            estado = EstadoAnexo.Falha(FalhaAnexo.LEITURA)
        )
        val cameraIlegivel = Anexo(
            id = "cam-ilegivel",
            atendimentoId = "atendimento-ficticio",
            nome = "foto_cotacao_borrada.jpg",
            mime = "image/jpeg",
            tipo = TipoAnexo.IMAGEM,
            origem = OrigemAnexo.CAMERA,
            tamanho = 2048L,
            estado = EstadoAnexo.PreviaPronta(null),
            caminho = "anexos/hash/cam-ilegivel",
            hash = "hash-ilegivel"
        )
        val arquivoIlegivel = Anexo(
            id = "arq-ilegivel",
            atendimentoId = "atendimento-ficticio",
            nome = "digitalizacao.jpg",
            mime = "image/jpeg",
            tipo = TipoAnexo.IMAGEM,
            origem = OrigemAnexo.ARQUIVOS,
            tamanho = 2048L,
            estado = EstadoAnexo.PreviaPronta(null),
            caminho = "anexos/hash/arq-ilegivel",
            hash = "hash-arq"
        )
        val revisaoIlegivel = RevisaoOcrAnexo(
            linhas = emptyList(),
            paginas = 1,
            usouOcr = true,
            ilegivel = true,
            motivoIlegivel = "Nenhum texto legível reconhecido na imagem."
        )

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AnexosTela(
                        itens = listOf(cameraFalha, cameraIlegivel, arquivoIlegivel),
                        linhasEscolhidas = emptyMap(),
                        aoEscolher = {},
                        aoLer = {},
                        aoCancelar = {},
                        aoRepetir = {},
                        aoRemover = {},
                        aoAlternarLinha = { _, _ -> },
                        aoGuardar = {},
                        revisoesOcr = mapOf(
                            cameraIlegivel.id to revisaoIlegivel,
                            arquivoIlegivel.id to revisaoIlegivel
                        ),
                        verificarCameraDisponivel = { true }
                    )
                }
            }
        }

        tela.onNodeWithText("Imagem · Câmera · 1 KB").performScrollTo().assertIsDisplayed()
        tela.onNodeWithText("Tentar de novo").assertDoesNotExist()
        assertEquals(2, tela.onAllNodes(androidx.compose.ui.test.hasText("Refazer foto")).fetchSemanticsNodes().size)
    }

    @Test fun cancelarCameraMantemListaInalteradaEApagaArquivoTemporario() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pastaCamera = File(app.cacheDir, PASTA_CACHE_CAMERA)
        pastaCamera.deleteRecursively()
        var capturas = 0
        var uriLancada: Uri? = null
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    uriLancada = input as? Uri
                    dispatchResult(requestCode, false)
                }
            }
        }

        tela.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MaterialTheme(colorScheme = coresDoApp(false)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AnexosTela(
                            itens = emptyList(),
                            linhasEscolhidas = emptyMap(),
                            aoEscolher = {},
                            aoLer = {},
                            aoCancelar = {},
                            aoRepetir = {},
                            aoRemover = {},
                            aoAlternarLinha = { _, _ -> },
                            aoGuardar = {},
                            aoFotografar = { _, _, _ -> capturas++ },
                            verificarCameraDisponivel = { true }
                        )
                    }
                }
            }
        }

        tela.onNodeWithText("Fotografar").performClick()
        tela.waitForIdle()

        assertNotNull(uriLancada)
        assertEquals(0, capturas)
        assertTrue(pastaCamera.listFiles().orEmpty().isEmpty())
        tela.onNodeWithText("Nenhum arquivo neste atendimento.").assertIsDisplayed()
    }

    @Test fun confirmarFotoCameraPersisteOrigemCameraComOcrELimpaArquivoTemporario() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pastaCamera = File(app.cacheDir, PASTA_CACHE_CAMERA)
        pastaCamera.deleteRecursively()
        val bytesJpegFicticios = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0xFF.toByte(), 0xD9.toByte())
        var capturaRecebida: Triple<Uri, File, String?>? = null

        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    val arquivo = pastaCamera.listFiles()?.singleOrNull()
                    arquivo?.writeBytes(bytesJpegFicticios)
                    dispatchResult(requestCode, true)
                }
            }
        }

        tela.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MaterialTheme(colorScheme = coresDoApp(false)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AnexosTela(
                            itens = emptyList(),
                            linhasEscolhidas = emptyMap(),
                            aoEscolher = {},
                            aoLer = {},
                            aoCancelar = {},
                            aoRepetir = {},
                            aoRemover = {},
                            aoAlternarLinha = { _, _ -> },
                            aoGuardar = {},
                            aoFotografar = { uri, arquivo, substituirId ->
                                capturaRecebida = Triple(uri, arquivo, substituirId)
                            },
                            verificarCameraDisponivel = { true }
                        )
                    }
                }
            }
        }

        tela.onNodeWithText("Fotografar").performClick()
        tela.waitForIdle()

        val (uri, arquivoTemp, substituirId) = requireNotNull(capturaRecebida)
        assertNull(substituirId)
        assertTrue(arquivoTemp.exists())

        val pastaRepo = File(app.cacheDir, "repo_camera_teste_${System.nanoTime()}")
        try {
            val repositorio = RepositorioMateriais(pastaRepo)
            val leitorFalso = LeitorPdfOcr(
                extratorPdf = object : ExtratorPdf {
                    override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = emptyList()
                },
                reconhecedorOcr = object : ReconhecedorOcr {
                    override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(
                        linhas = listOf(
                            LinhaExtraida(
                                numero = 1,
                                texto = "Taxa CDI + 1,85% a.a.",
                                origem = "Foto · Região 1",
                                confianca = 0.96
                            )
                        ),
                        paginas = 1,
                        usouOcr = true,
                        confiancaMinima = 0.96,
                        ilegivel = false
                    )

                    override fun reconhecerPaginaPdf(
                        bytesPdf: ByteArray,
                        paginaIndex: Int,
                        cancelamento: Cancelamento
                    ): ResultadoLeituraMidia = ResultadoLeituraMidia(usouOcr = true, ilegivel = true)
                }
            )
            val estado = MateriaisAtendimentoEstado(
                repositorio = repositorio,
                atendimentoId = "atendimento-camera-1",
                leitorMidia = leitorFalso,
                naThreadPrincipal = { it() }
            )
            estado.aplicar(estado.carregarDoDisco())
            val fonte = FonteUri.de(app, uri, OrigemAnexo.CAMERA)
            val ids = estado.receber(listOf(fonte))
            assertEquals(1, ids.size)
            estado.processar(ids.single())
            estado.atualizar()
            estado.salvarAgora()
            apagarArquivoTemporarioCamera(arquivoTemp)

            assertFalse(arquivoTemp.exists())
            val salvo = estado.itens.single()
            assertEquals(OrigemAnexo.CAMERA, salvo.origem)
            assertEquals("Câmera", rotuloOrigem(salvo.origem))
            assertTrue(salvo.estado is EstadoAnexo.PreviaPronta)

            val reaberto = MateriaisAtendimentoEstado(
                repositorio = repositorio,
                atendimentoId = "atendimento-camera-1",
                leitorMidia = leitorFalso,
                naThreadPrincipal = { it() }
            )
            reaberto.aplicar(reaberto.carregarDoDisco())
            val restaurado = reaberto.itens.single()
            assertEquals(OrigemAnexo.CAMERA, restaurado.origem)
            assertEquals("Câmera", rotuloOrigem(restaurado.origem))
            val previa = restaurado.estado as EstadoAnexo.PreviaPronta
            assertTrue(previa.texto.orEmpty().contains("Taxa CDI + 1,85% a.a."))
        } finally {
            pastaRepo.deleteRecursively()
            apagarArquivoTemporarioCamera(arquivoTemp)
        }
    }

    @Test fun refazerFotoEnviaIdDoAnexoParaSubstituir() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pastaCamera = File(app.cacheDir, PASTA_CACHE_CAMERA)
        pastaCamera.deleteRecursively()
        var idSubstituido: String? = null
        var arquivoRecebido: File? = null

        val cameraFalha = Anexo(
            id = "cam-falha-1",
            atendimentoId = "atendimento-ficticio",
            nome = "foto_cotacao_antiga.jpg",
            mime = "image/jpeg",
            tipo = TipoAnexo.IMAGEM,
            origem = OrigemAnexo.CAMERA,
            tamanho = 512L,
            estado = EstadoAnexo.Falha(FalhaAnexo.LEITURA)
        )
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    pastaCamera.listFiles()?.singleOrNull()?.writeBytes(byteArrayOf(1, 2, 3, 4))
                    dispatchResult(requestCode, true)
                }
            }
        }

        tela.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MaterialTheme(colorScheme = coresDoApp(false)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AnexosTela(
                            itens = listOf(cameraFalha),
                            linhasEscolhidas = emptyMap(),
                            aoEscolher = {},
                            aoLer = {},
                            aoCancelar = {},
                            aoRepetir = {},
                            aoRemover = {},
                            aoAlternarLinha = { _, _ -> },
                            aoGuardar = {},
                            aoFotografar = { _, arquivo, substituirId ->
                                idSubstituido = substituirId
                                arquivoRecebido = arquivo
                            },
                            verificarCameraDisponivel = { true }
                        )
                    }
                }
            }
        }

        tela.onNodeWithText("Refazer foto").performScrollTo().performClick()
        tela.waitForIdle()

        assertEquals("cam-falha-1", idSubstituido)
        apagarArquivoTemporarioCamera(arquivoRecebido)
    }

    @Test fun refazerFotoAposRestauracaoComIdAusenteIngereNovaFotoEApagaTemporario() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pastaRepo = File(app.cacheDir, "repo_camera_retake_ausente_${System.nanoTime()}")
        val arquivoTemp = criarArquivoTemporarioCamera(app.cacheDir, "20261229_100000")
        try {
            val bytesJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0xFF.toByte(), 0xD9.toByte())
            arquivoTemp.writeBytes(bytesJpeg)
            val uri = uriTemporariaCamera(app, arquivoTemp)
            val repositorio = RepositorioMateriais(pastaRepo)
            val leitorFalso = leitorOcrCameraFalso("Taxa CDI + 2,10% a.a.")

            // Simula recriação da tela: um anexo anterior com falha não foi salvo nem restaurado do disco.
            val restaurado = MateriaisAtendimentoEstado(
                repositorio = repositorio,
                atendimentoId = "atendimento-retake-ausente",
                leitorMidia = leitorFalso,
                naThreadPrincipal = { it() }
            )
            restaurado.aplicar(restaurado.carregarDoDisco())
            assertTrue(restaurado.itens.isEmpty())

            var idLido: String? = null
            runBlocking {
                ingerirFotoCamera(
                    estado = restaurado,
                    arquivoTemporario = arquivoTemp,
                    substituirId = "cam-falha-perdido-na-recriacao",
                    carregarFonte = { FonteUri.de(app, uri, OrigemAnexo.CAMERA) },
                    iniciarLeitura = { id, aoTerminar ->
                        idLido = id
                        restaurado.processar(id)
                        restaurado.atualizar()
                        restaurado.salvarAgora()
                        aoTerminar()
                    }
                )
            }

            assertNotNull(idLido)
            assertFalse(arquivoTemp.exists())
            val salvo = restaurado.itens.single()
            assertEquals(idLido, salvo.id)
            assertEquals(OrigemAnexo.CAMERA, salvo.origem)
            val previa = salvo.estado as EstadoAnexo.PreviaPronta
            assertTrue(previa.texto.orEmpty().contains("Taxa CDI + 2,10% a.a."))
        } finally {
            pastaRepo.deleteRecursively()
            apagarArquivoTemporarioCamera(arquivoTemp)
        }
    }

    @Test fun refazerFotoQuandoIdSobreviveuARestauracaoRemoveAntigoEIngereNovo() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pastaRepo = File(app.cacheDir, "repo_camera_retake_presente_${System.nanoTime()}")
        val arquivoAntigo = criarArquivoTemporarioCamera(app.cacheDir, "20261229_100100")
        val arquivoNovo = criarArquivoTemporarioCamera(app.cacheDir, "20261229_100200")
        try {
            arquivoAntigo.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x01, 0xFF.toByte(), 0xD9.toByte()))
            arquivoNovo.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x02, 0xFF.toByte(), 0xD9.toByte()))
            val repositorio = RepositorioMateriais(pastaRepo)
            val leitorFalso = leitorOcrCameraFalso("Taxa CDI + 1,95% a.a.")

            val inicial = MateriaisAtendimentoEstado(
                repositorio = repositorio,
                atendimentoId = "atendimento-retake-presente",
                leitorMidia = leitorFalso,
                naThreadPrincipal = { it() }
            )
            inicial.aplicar(inicial.carregarDoDisco())
            val idAntigo = inicial.receber(listOf(FonteUri.de(app, uriTemporariaCamera(app, arquivoAntigo), OrigemAnexo.CAMERA))).single()
            inicial.processar(idAntigo)
            inicial.atualizar()
            inicial.salvarAgora()

            val restaurado = MateriaisAtendimentoEstado(
                repositorio = repositorio,
                atendimentoId = "atendimento-retake-presente",
                leitorMidia = leitorFalso,
                naThreadPrincipal = { it() }
            )
            restaurado.aplicar(restaurado.carregarDoDisco())
            assertEquals(listOf(idAntigo), restaurado.itens.map { it.id })

            var idNovo: String? = null
            runBlocking {
                ingerirFotoCamera(
                    estado = restaurado,
                    arquivoTemporario = arquivoNovo,
                    substituirId = idAntigo,
                    carregarFonte = { FonteUri.de(app, uriTemporariaCamera(app, arquivoNovo), OrigemAnexo.CAMERA) },
                    iniciarLeitura = { id, aoTerminar ->
                        idNovo = id
                        restaurado.processar(id)
                        restaurado.atualizar()
                        restaurado.salvarAgora()
                        aoTerminar()
                    }
                )
            }

            assertNotNull(idNovo)
            assertFalse(arquivoNovo.exists())
            assertEquals(EstadoAnexo.Removido, restaurado.itens.single { it.id == idAntigo }.estado)
            assertTrue(restaurado.itens.single { it.id == idNovo }.estado is EstadoAnexo.PreviaPronta)
        } finally {
            pastaRepo.deleteRecursively()
            apagarArquivoTemporarioCamera(arquivoAntigo)
            apagarArquivoTemporarioCamera(arquivoNovo)
        }
    }

    @Test fun ingerirFotoCameraApagaTemporarioQuandoCanceladoOuLeituraNaoInicia() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pastaRepo = File(app.cacheDir, "repo_camera_cleanup_${System.nanoTime()}")
        val arquivoCancelado = criarArquivoTemporarioCamera(app.cacheDir, "20261229_100300")
        val arquivoRecusado = criarArquivoTemporarioCamera(app.cacheDir, "20261229_100400")
        try {
            arquivoCancelado.writeBytes(byteArrayOf(1, 2, 3))
            arquivoRecusado.writeBytes(byteArrayOf(4, 5, 6))
            val estado = MateriaisAtendimentoEstado(
                repositorio = RepositorioMateriais(pastaRepo),
                atendimentoId = "atendimento-cleanup",
                leitorMidia = leitorOcrCameraFalso("Texto"),
                naThreadPrincipal = { it() }
            )
            estado.aplicar(estado.carregarDoDisco())

            val cancelado = runCatching {
                runBlocking {
                    ingerirFotoCamera(
                        estado = estado,
                        arquivoTemporario = arquivoCancelado,
                        substituirId = "ausente",
                        carregarFonte = { throw CancellationException("tela fechada") },
                        iniciarLeitura = { _, _ -> error("não deveria iniciar leitura") }
                    )
                }
            }.exceptionOrNull()
            assertTrue(cancelado is CancellationException)
            assertFalse(arquivoCancelado.exists())

            val fonteInvalida = object : FonteAnexo {
                override val nome: String = "invalido.apk"
                override val mime: String = "application/vnd.android.package-archive"
                override val tamanho: Long = 3L
                override val origem: OrigemAnexo = OrigemAnexo.CAMERA
                override fun abrir() = ByteArray(0).inputStream()
            }
            var iniciou = false
            runBlocking {
                ingerirFotoCamera(
                    estado = estado,
                    arquivoTemporario = arquivoRecusado,
                    substituirId = null,
                    carregarFonte = { fonteInvalida },
                    iniciarLeitura = { _, _ -> iniciou = true }
                )
            }
            assertFalse(iniciou)
            assertFalse(arquivoRecusado.exists())
        } finally {
            pastaRepo.deleteRecursively()
            apagarArquivoTemporarioCamera(arquivoCancelado)
            apagarArquivoTemporarioCamera(arquivoRecusado)
        }
    }

    private fun leitorOcrCameraFalso(textoLinha: String): LeitorPdfOcr = LeitorPdfOcr(
        extratorPdf = object : ExtratorPdf {
            override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = emptyList()
        },
        reconhecedorOcr = object : ReconhecedorOcr {
            override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(
                linhas = listOf(
                    LinhaExtraida(
                        numero = 1,
                        texto = textoLinha,
                        origem = "Foto · Região 1",
                        confianca = 0.96
                    )
                ),
                paginas = 1,
                usouOcr = true,
                confiancaMinima = 0.96,
                ilegivel = false
            )

            override fun reconhecerPaginaPdf(
                bytesPdf: ByteArray,
                paginaIndex: Int,
                cancelamento: Cancelamento
            ): ResultadoLeituraMidia = ResultadoLeituraMidia(usouOcr = true, ilegivel = true)
        }
    )
}
