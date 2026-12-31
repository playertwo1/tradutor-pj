package br.com.notefael.tradutorpj

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ReceberCompartilhamentoTest {
    @get:Rule(order = 0)
    val limparFileProvider = object : ExternalResource() {
        private fun limparCacheFileProvider() {
            val campo = FileProvider::class.java.getDeclaredField("sCache")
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
            limparCacheCompartilhamentoAntigo(app.cacheDir)
            File(app.filesDir, "materiais").deleteRecursively()
        }

        override fun after() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            limparCacheCompartilhamentoAntigo(app.cacheDir)
            File(app.filesDir, "materiais").deleteRecursively()
            limparCacheFileProvider()
        }
    }

    @get:Rule(order = 1)
    val tela = createComposeRule()

    private fun criarArquivoExterno(nome: String, bytes: ByteArray): File {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pasta = File(app.cacheDir, "teste_externo_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        return File(pasta, nome).apply { writeBytes(bytes) }
    }

    @Test fun manifestoRegistraActionSendEActionSendMultipleParaTiposSuportados() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = app.packageManager
        val mimesEsperados = listOf(
            "text/plain",
            "text/csv",
            "text/comma-separated-values",
            "application/csv",
            "application/pdf",
            "image/png",
            "image/jpeg",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
        listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE).forEach { acao ->
            mimesEsperados.forEach { mime ->
                val intent = Intent(acao).apply { type = mime }
                val resolvidos = pm.queryIntentActivities(intent, 0)
                val encontrouMain = resolvidos.any { it.activityInfo.name == MainActivity::class.java.name }
                assertTrue("MainActivity deve aceitar $acao para $mime", encontrouMain)
            }
        }
    }

    @Test fun extrairCompartilhamentoSuportaTextoSubjectStreamUnicoEMultiploEClipData() {
        assertNull(extrairCompartilhamento(Intent(Intent.ACTION_MAIN)))
        assertNull(extrairCompartilhamento(Intent(Intent.ACTION_SEND)))

        val intentTexto = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Dúvida do cliente")
            putExtra(Intent.EXTRA_TEXT, "Qual a diferença entre SAC e Price?")
        }
        val brutoTexto = extrairCompartilhamento(intentTexto, origemApp = "WhatsApp")
        assertNotNull(brutoTexto)
        assertEquals("Dúvida do cliente", brutoTexto!!.assunto)
        assertEquals("Qual a diferença entre SAC e Price?", brutoTexto.texto)
        assertEquals("WhatsApp", brutoTexto.origemApp)
        assertTrue(brutoTexto.uris.isEmpty())

        val uri1 = Uri.parse("content://teste/cotacao.pdf")
        val uri2 = Uri.parse("content://teste/taxas.png")
        val intentMultiplo = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2, uri1))
        }
        val brutoMultiplo = extrairCompartilhamento(intentMultiplo)
        assertNotNull(brutoMultiplo)
        assertEquals(listOf(uri1, uri2), brutoMultiplo!!.uris)

        val intentClip = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            clipData = ClipData.newRawUri("pdf", uri1)
        }
        val brutoClip = extrairCompartilhamento(intentClip)
        assertNotNull(brutoClip)
        assertEquals(listOf(uri1), brutoClip!!.uris)
    }

    @Test fun extrairCompartilhamentoDescartaUrisQueNaoSaoContent() {
        val privado = Uri.parse("file:///data/data/br.com.notefael.tradutorpj/databases/biblioteca.db")
        val valido = Uri.parse("content://teste/cotacao.pdf")
        assertNull(
            extrairCompartilhamento(
                Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, privado)
                }
            )
        )
        val misto = extrairCompartilhamento(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(privado, valido))
            }
        )
        assertEquals(listOf(valido), misto!!.uris)
    }

    @Test fun prepararCompartilhamentoCopiaParaCachePrivadoEEnforcaLimitesAnexo() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val arquivoValido = criarArquivoExterno("Cotação_Consórcio_Beta.txt", "Taxa de administração: 14%\nPrazo: 80 meses".toByteArray())
        val arquivoInvalido = criarArquivoExterno("video.mp4", byteArrayOf(1, 2, 3, 4))
        val arquivoVazio = criarArquivoExterno("vazio.txt", ByteArray(0))
        val arquivoGrande = criarArquivoExterno("grande.txt", ByteArray(200) { 'A'.code.toByte() })

        val bruto = CompartilhamentoBruto(
            texto = "Segue cotação",
            assunto = null,
            uris = listOf(
                Uri.fromFile(arquivoValido),
                Uri.fromFile(arquivoInvalido),
                Uri.fromFile(arquivoVazio),
                Uri.fromFile(arquivoGrande)
            ),
            mimeIntent = null,
            origemApp = "WhatsApp"
        )
        val limitesPequenos = LimitesAnexo(porArquivo = 100L, porAtendimento = 150L, quantidade = 10)
        val lote = prepararCompartilhamento(app, bruto, limites = limitesPequenos, sessaoId = "sessao-limites")

        assertEquals(1, lote.arquivosValidos.size)
        assertEquals(3, lote.arquivosRecusados.size)
        val valido = lote.arquivosValidos.single()
        assertEquals("Cotação_Consórcio_Beta.txt", valido.nome)
        assertEquals(TipoAnexo.TEXTO, valido.tipo)
        assertNotNull(valido.arquivoTemporario)
        assertTrue(valido.arquivoTemporario!!.exists())
        assertTrue(valido.arquivoTemporario!!.absolutePath.contains(PASTA_CACHE_COMPARTILHAMENTO))

        assertEquals(FalhaAnexo.TIPO_INCOMPATIVEL, lote.arquivos[1].falha)
        assertEquals(FalhaAnexo.ARQUIVO_VAZIO, lote.arquivos[2].falha)
        assertEquals(FalhaAnexo.GRANDE_DEMAIS, lote.arquivos[3].falha)

        val pasta = lote.pastaSessao!!
        assertTrue(pasta.exists())
        lote.limpar()
        assertFalse("Pasta temporária deve ser removida ao limpar", pasta.exists())
    }

    @Test fun prepararCompartilhamentoEnforcaQuantidadeETotalPorSessao() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val a1 = criarArquivoExterno("doc1.txt", ByteArray(60) { 'x'.code.toByte() })
        val a2 = criarArquivoExterno("doc2.txt", ByteArray(60) { 'y'.code.toByte() })
        val a3 = criarArquivoExterno("doc3.txt", ByteArray(10) { 'z'.code.toByte() })

        val bruto = CompartilhamentoBruto(
            texto = null,
            assunto = null,
            uris = listOf(Uri.fromFile(a1), Uri.fromFile(a2), Uri.fromFile(a3)),
            mimeIntent = "text/plain"
        )
        val limites = LimitesAnexo(porArquivo = 100L, porAtendimento = 100L, quantidade = 1)
        val lote = prepararCompartilhamento(app, bruto, limites = limites, sessaoId = "sessao-qtd")
        try {
            assertEquals(1, lote.arquivosValidos.size)
            assertEquals(FalhaAnexo.QUANTIDADE_EXCEDIDA, lote.arquivos[1].falha)
            assertEquals(FalhaAnexo.QUANTIDADE_EXCEDIDA, lote.arquivos[2].falha)
        } finally {
            lote.limpar()
        }

        val limitesTotal = LimitesAnexo(porArquivo = 100L, porAtendimento = 100L, quantidade = 5)
        val loteTotal = prepararCompartilhamento(app, bruto, limites = limitesTotal, sessaoId = "sessao-total")
        try {
            assertEquals(2, loteTotal.arquivosValidos.size) // a1 (60) + a3 (10) cabem; a2 (60) excede 100
            assertEquals(FalhaAnexo.TOTAL_EXCEDIDO, loteTotal.arquivos[1].falha)
        } finally {
            loteTotal.limpar()
        }
    }

    @Test fun anexarTextoAoPedidoPreservaRascunhoExistenteEAcrescentaEmNovaLinha() {
        assertEquals("Novo texto", anexarTextoAoPedido("", "  Novo texto  "))
        assertEquals("Pedido atual", anexarTextoAoPedido("Pedido atual", "   "))
        assertEquals(
            "Pedido atual\nMensagem do cliente",
            anexarTextoAoPedido("Pedido atual  ", "  Mensagem do cliente  ")
        )
    }

    @Test fun novoRascunhoCriaNovoAtendimentoSemApagarAnterior() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = repositorioDeMateriais(app)
        val primeiro = repo.rascunhoAtual()
        val segundo = repo.novoRascunho()
        assertNotEquals(primeiro, segundo)
        assertEquals(segundo, repo.rascunhoAtual())
    }

    @Test fun salvarCompartilhamentoNaBaseSalvaTextoEArquivoNoIndiceGlobalELimpaCache() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = repositorioDeMateriais(app)
        val arquivo = criarArquivoExterno("Tabela_Taxas.txt", "Taxa CDI: 10,5% ao ano\nPrazo: 24 meses".toByteArray())
        val bruto = CompartilhamentoBruto(
            texto = "Cliente pediu comparativo com CDI",
            assunto = "Observação WhatsApp",
            uris = listOf(Uri.fromFile(arquivo)),
            mimeIntent = null,
            origemApp = "WhatsApp"
        )
        val lote = prepararCompartilhamento(app, bruto, sessaoId = "sessao-base")
        val pasta = lote.pastaSessao!!
        assertTrue(pasta.exists())

        val resultado = salvarCompartilhamentoNaBase(app, lote, repositorio = repo, extrator = ExtratorTextoSimples())
        assertEquals(2, resultado.salvos)
        assertFalse(resultado.teveErro)
        assertFalse("Cache temporário deve ser apagado após salvar na base", pasta.exists())

        val dados = repo.carregar(repo.rascunhoAtual())
        assertTrue("Salvar na base não deve anexar arquivos ao rascunho ativo", dados.anexos.isEmpty())
        assertEquals(2, dados.base.global.size)
        assertTrue(dados.base.global.any { it.titulo == "Observação WhatsApp" && it.texto.contains("comparativo com CDI") })
        assertTrue(dados.base.global.any { it.titulo == "Tabela_Taxas.txt" && it.texto.contains("Taxa CDI: 10,5% ao ano") })
    }

    @Test fun folhaImportarCompartilhamentoMostraPreviaErrosInlineETresDestinos() {
        var destinoEscolhido: DestinoCompartilhamento? = null
        var dispensou = false
        val lote = LoteCompartilhado(
            id = "lote-ui",
            texto = null,
            assunto = null,
            arquivos = listOf(
                ArquivoCompartilhado(
                    id = "1",
                    nome = "Cotação_Consórcio_Beta.pdf",
                    mime = "application/pdf",
                    tipo = TipoAnexo.PDF,
                    tamanho = 420 * 1024L,
                    arquivoTemporario = File("/tmp/fake.pdf")
                ),
                ArquivoCompartilhado(
                    id = "2",
                    nome = "video_grande.mp4",
                    mime = "video/mp4",
                    tipo = null,
                    tamanho = 2 * 1024 * 1024L,
                    arquivoTemporario = null,
                    falha = FalhaAnexo.TIPO_INCOMPATIVEL
                )
            ),
            origemApp = "WhatsApp"
        )

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                FolhaImportarCompartilhamento(
                    lote = lote,
                    aoEscolherDestino = { destinoEscolhido = it },
                    aoDispensar = { dispensou = true }
                )
            }
        }

        tela.onNodeWithText("Importar compartilhamento").assertIsDisplayed()
        tela.onNodeWithText("2 itens recebidos de WhatsApp").assertIsDisplayed()
        tela.onNodeWithText("Cotação_Consórcio_Beta.pdf").assertIsDisplayed()
        tela.onNodeWithText("PDF · 420 KB").assertIsDisplayed()
        tela.onNodeWithText(rotuloFalha(FalhaAnexo.TIPO_INCOMPATIVEL)).assertIsDisplayed()
        tela.onNodeWithText("Escolha onde incluir").assertIsDisplayed()
        tela.onNodeWithText("Anexar ao rascunho atual").assertIsDisplayed()
        tela.onNodeWithText("Iniciar novo explicador").assertIsDisplayed()
        tela.onNodeWithText("Salvar na base de conhecimento").assertIsDisplayed()

        tela.onNodeWithText("Anexar ao rascunho atual").performClick()
        assertEquals(DestinoCompartilhamento.RASCUNHO_ATUAL, destinoEscolhido)

        tela.onNodeWithText("Iniciar novo explicador").performClick()
        assertEquals(DestinoCompartilhamento.NOVO_EXPLICADOR, destinoEscolhido)

        tela.onNodeWithText("Salvar na base de conhecimento").performClick()
        assertEquals(DestinoCompartilhamento.BASE_CONHECIMENTO, destinoEscolhido)

        tela.onNodeWithText("Cancelar").performClick()
        assertTrue(dispensou)
    }

    @Test fun folhaImportarCompartilhamentoDesabilitaDestinosQuandoTodosArquivosRecusados() {
        val loteInvalido = LoteCompartilhado(
            id = "lote-invalido",
            texto = null,
            assunto = null,
            arquivos = listOf(
                ArquivoCompartilhado(
                    id = "1",
                    nome = "arquivo.zip",
                    mime = "application/zip",
                    tipo = null,
                    tamanho = 1024L,
                    arquivoTemporario = null,
                    falha = FalhaAnexo.TIPO_INCOMPATIVEL
                )
            )
        )

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                FolhaImportarCompartilhamento(
                    lote = loteInvalido,
                    aoEscolherDestino = {},
                    aoDispensar = {}
                )
            }
        }

        tela.onNodeWithText("Anexar ao rascunho atual").assertIsNotEnabled()
        tela.onNodeWithText("Iniciar novo explicador").assertIsNotEnabled()
        tela.onNodeWithText("Salvar na base de conhecimento").assertIsNotEnabled()
    }

    @Test fun materiaisAtendimentoIngereCompartilhamentoComOrigemCompartilhadoELimpaCache() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val arquivo = criarArquivoExterno("Proposta_Cliente.txt", "Valor: R$ 250.000\nPrazo: 60 meses".toByteArray())
        val lote = prepararCompartilhamento(
            app,
            CompartilhamentoBruto(
                texto = null,
                assunto = null,
                uris = listOf(Uri.fromFile(arquivo)),
                mimeIntent = "text/plain"
            ),
            sessaoId = "sessao-materiais"
        )
        val pasta = lote.pastaSessao!!
        var pendente by mutableStateOf<EntregaArquivosCompartilhados?>(
            EntregaArquivosCompartilhados(
                id = lote.id,
                arquivos = lote.arquivosValidos,
                pastaSessao = pasta
            )
        )

        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MateriaisAtendimento(
                        expandirSolicitacao = 1,
                        abaSolicitada = AbaMateriais.ARQUIVOS,
                        compartilhamentoPendente = pendente,
                        aoConsumirCompartilhamento = { pendente = null },
                        emSegundoPlano = Dispatchers.Unconfined
                    )
                }
            }
        }

        tela.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        tela.waitForIdle()

        tela.onNodeWithText("Proposta_Cliente.txt").assertIsDisplayed()
        tela.onNodeWithText("Texto · Compartilhado · 33 B").assertIsDisplayed()
        tela.onNodeWithText("Prévia pronta").assertIsDisplayed()
        assertNull(pendente)
        assertFalse("Pasta temporária do compartilhamento deve ser apagada após cópia", pasta.exists())
    }

    @Test fun mainActivityRecebeActionSendNoColdStartEActionSendMultipleNoOnNewIntent() {
        val intentInicial = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Cliente perguntou sobre consórcio")
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, intentInicial).create()
        val activity = controller.get()

        val pendenteCold = activity.compartilhamentoIntentPendente
        assertNotNull(pendenteCold)
        assertEquals("Cliente perguntou sobre consórcio", pendenteCold!!.bruto.texto)

        val uri1 = Uri.parse("content://teste/a.pdf")
        val uri2 = Uri.parse("content://teste/b.png")
        val intentWarm = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2))
        }
        controller.newIntent(intentWarm)
        val pendenteWarm = activity.compartilhamentoIntentPendente
        assertNotNull(pendenteWarm)
        assertTrue(pendenteWarm!!.token > pendenteCold.token)
        assertEquals(listOf(uri1, uri2), pendenteWarm.bruto.uris)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = Application::class)
class ReceberCompartilhamentoApiCompatTest {
    private fun registrarPacote(app: Application, pacote: String, rotulo: String) {
        val packageInfo = PackageInfo().apply {
            packageName = pacote
            applicationInfo = ApplicationInfo().apply {
                packageName = pacote
                nonLocalizedLabel = rotulo
            }
        }
        Shadows.shadowOf(app.packageManager).installPackage(packageInfo)
    }

    @Test fun origemAppDoCompartilhamentoResolveReferrerValidoEIgnoraCasosInvalidos() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        registrarPacote(app, "com.exemplo.mensageiro", "  Mensageiro Fictício  ")
        registrarPacote(app, "com.exemplo.semnome", "   ")

        assertEquals(
            "Mensageiro Fictício",
            origemAppDoCompartilhamento(app, Uri.parse("android-app://com.exemplo.mensageiro"))
        )
        assertNull(origemAppDoCompartilhamento(app, Uri.parse("android-app://com.exemplo.semnome")))
        assertNull(origemAppDoCompartilhamento(app, Uri.parse("android-app://com.exemplo.desconhecido")))
        assertNull(origemAppDoCompartilhamento(app, Uri.parse("android-app://${app.packageName}")))
        assertNull(origemAppDoCompartilhamento(app, Uri.parse("https://com.exemplo.mensageiro")))
        assertNull(origemAppDoCompartilhamento(app, Uri.parse("content://com.exemplo.mensageiro/item")))
        assertNull(origemAppDoCompartilhamento(app, Uri.parse("android-app://")))
        assertNull(origemAppDoCompartilhamento(app, null))
    }

    @Test fun extrairCompartilhamentoExtraiStreamsUnicoMultiploEFallbackClipData() {
        val uri1 = Uri.parse("content://teste/cotacao.pdf")
        val uri2 = Uri.parse("content://teste/taxas.png")
        val privado = Uri.parse("file:///data/data/br.com.notefael.tradutorpj/databases/biblioteca.db")

        val unico = extrairCompartilhamento(
            Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri1)
            }
        )
        assertNotNull(unico)
        assertEquals(listOf(uri1), unico!!.uris)

        val multiplo = extrairCompartilhamento(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, privado, uri2, uri1))
            }
        )
        assertNotNull(multiplo)
        assertEquals(listOf(uri1, uri2), multiplo!!.uris)

        val tipoInvalidoComClip = extrairCompartilhamento(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, "valor-invalido")
                clipData = ClipData.newRawUri("pdf", uri1)
            }
        )
        assertNotNull(tipoInvalidoComClip)
        assertEquals(listOf(uri1), tipoInvalidoComClip!!.uris)

        val semStreamESemClip = extrairCompartilhamento(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "application/pdf"
            }
        )
        assertNull(semStreamESemClip)
    }
}
