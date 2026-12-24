package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Testes de persistência de edições dos capítulos e exportação de capítulos na Central (Solução #1). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ExportacaoCapitulosTest {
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

    private val ctx get() = RuntimeEnvironment.getApplication()

    private val aprovada = Ficha(
        id = "f-cap-1",
        grupo = "g-cap-1",
        produto = "Consórcio",
        cliente = "Padaria Aurora",
        versao = 2,
        aprovada = true,
        dados = JSONObject()
            .put("valor", 200000)
            .put("prazo", 120)
            .put("taxa", 16)
            .put("reserva", 2)
            .put("lance", 20)
            .put("explicacao", "Explicação fictícia")
            .put("risco", "Lance não garante contemplação.")
            .put("fonte", "Tabela fictícia")
            .put("formula", "valor*(1+taxa+reserva)/prazo")
            .put("calculo", "200000*1.18/120")
            .toString()
    )

    @Test fun edicoesDePrazoPersistemAoFecharEReabrirECapitulosTemBotaoCompartilhar() {
        val posicao = mutableStateOf<String?>(PosicaoLeitor("custo", "resumo", "prazo-120", 0).paraJson())
        val edicoesSalvas = mutableStateOf("{}")
        var aberto by mutableStateOf(true)
        var compartilhou = 0

        tela.setContent {
            MaterialTheme {
                if (aberto) {
                    Column {
                        CapitulosTela(
                            f = aprovada,
                            dados = aprovada.dadosDoLeitor(),
                            escuro = false,
                            posicaoLida = posicao,
                            aoMudar = {},
                            aoFechar = { aberto = false },
                            edicoesSalvasEstado = edicoesSalvas,
                            aoCompartilhar = { compartilhou++ }
                        )
                    }
                }
            }
        }

        // Edita o prazo de 108 meses, fecha e reabre sem perder a edição nem o formato.
        tela.onNodeWithText("Mais").performClick()
        tela.onNodeWithText("Mudar 108 meses").performScrollTo().performClick()
        tela.onNodeWithText("Crédito (R$)").performTextReplacement("150000")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.waitForIdle()

        tela.onNodeWithText("Fechar").performClick()
        tela.waitForIdle()
        aberto = true
        tela.waitForIdle()

        tela.onNodeWithText("Compartilhar").performClick()
        assertEquals(1, compartilhou)
        assertTrue(lerEdicoes(edicoesSalvas.value).isNotEmpty())
        assertEquals("resumo", JSONObject(posicao.value!!).getString("formato"))

        tela.onNodeWithText("Mais").performClick()
        tela.onNodeWithText("Mudar 108 meses (editado)").assertExists()
    }

    @Test fun htmlEPdfDosCapitulosIncluemFormatoEditadoCspEAviso() = runBlocking {
        val estado = estadoDosCapitulos(aprovada, aprovada.dadosDoLeitor())!!
        val prazoAlvo = cenariosDaComparacao(estado).cenarios.first().id
        val edicoes: EdicoesDeCenario = mapOf(prazoAlvo to mapOf("valor" to "150000"))

        val htmlArq = gravarHtmlCapitulos(
            ctx = ctx,
            f = aprovada,
            dados = aprovada.dadosDoLeitor(),
            posicao = null,
            formato = FormatoNarrativa.RESUMO,
            edicoes = edicoes,
            escuro = false,
            onde = Dispatchers.Unconfined
        )
        val html = htmlArq.readText()
        assertTrue(html.contains("Content-Security-Policy"))
        assertTrue(html.contains("default-src 'none'"))
        assertTrue(html.contains(aviso))
        assertTrue(html.contains("resumo"))
        assertTrue(html.contains("150.000"))

        val blocos = blocosPdfDosCapitulos(aprovada, aprovada.dadosDoLeitor(), FormatoNarrativa.RESUMO, edicoes, explorando = true)
        assertTrue(blocos.any { it.rotulo.contains("resumo", ignoreCase = true) })
        assertTrue(blocos.any { it.valor.contains(rotuloExploracao(aprovada.versao)) })
        assertTrue(blocos.any { it.rotulo == "Comparação de prazos" && it.valor.contains("(editado)") })
        val medidas = blocos.map { Medida(24, listOf(20, 20)) }
        val paginas = paginar(medidas, 660)
        assertTrue(paginas.isNotEmpty())
    }

    @Test fun centralExportaCapitulosRegistraHistoricoEBloqueiaSeVoltouARascunho() {
        val estado = estadoDosCapitulos(aprovada, aprovada.dadosDoLeitor())!!
        val prazoAlvo = cenariosDaComparacao(estado).cenarios.first().id
        val edicoes: EdicoesDeCenario = mapOf(prazoAlvo to mapOf("valor" to "150000"))
        val posicao = PosicaoLeitor("custo", "resumo", prazoAlvo, 0).paraJson()
        val registros = java.util.concurrent.CopyOnWriteArrayList<RegistroPreparacao>()
        val arquivosAbertos = java.util.concurrent.CopyOnWriteArrayList<Pair<File, String>>()
        var relida: Ficha? = aprovada

        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CentralCompartilhamento(
                        ctx = ctx,
                        f = aprovada,
                        formatoAtual = "PDF",
                        aoPdf = { _, _ -> },
                        aoHtmlExplicador = { _, _ -> },
                        painelMp4 = { _, _, _ -> },
                        gravarHistorico = { _, reg -> registros += reg },
                        reler = { relida },
                        explorando = true,
                        dadosCapitulos = aprovada.dadosDoLeitor(),
                        posicaoCapitulos = posicao,
                        edicoesCapitulos = edicoes,
                        iniciarEmCapitulos = true,
                        abrirFolhaArquivo = { _, arq, mime -> arquivosAbertos += arq to mime }
                    )
                }
            }
        }

        tela.onNodeWithText("Cenário: exploração · salvo dos capítulos").assertExists()
        tela.onNodeWithText("Formato ativo: resumo", substring = true).assertExists()
        tela.onNodeWithText("(editado)", substring = true).assertExists()

        tela.onNodeWithText("Compartilhar HTML dos capítulos").performScrollTo().performClick()
        val fim = System.currentTimeMillis() + 5_000L
        while ((arquivosAbertos.isEmpty() || registros.isEmpty()) && System.currentTimeMillis() < fim) {
            tela.waitForIdle()
            Thread.sleep(25)
        }
        assertEquals("arquivos=${arquivosAbertos.size}, registros=${registros.size}", 1, arquivosAbertos.size)
        assertEquals("arquivos=${arquivosAbertos.size}, registros=${registros.size}", 1, registros.size)
        assertEquals("text/html", arquivosAbertos.single().second)
        assertEquals(EstadoPreparacao.FOLHA_ABERTA, registros.single().estado)
        assertEquals("capitulos", registros.single().opcoes["origem"])
        assertEquals("RESUMO", registros.single().opcoes["formatoCapitulos"])

        // Se o registro no acervo voltou a rascunho, o envio é bloqueado.
        relida = aprovada.copy(aprovada = false)
        tela.onNodeWithText("Compartilhar PDF dos capítulos").performScrollTo().performClick()
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("rascunho", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, arquivosAbertos.size)
    }
}
