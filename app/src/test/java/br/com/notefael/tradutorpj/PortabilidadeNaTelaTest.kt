package br.com.notefael.tradutorpj

import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** M54 na tela, sobre o Room e os arquivos do app. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PortabilidadeNaTelaTest {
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

    private val app get() = RuntimeEnvironment.getApplication()
    private val fundo = Executors.newSingleThreadExecutor()
    private val bib by lazy { Biblioteca(app) }

    private var previa by mutableStateOf<PreviaRestauracao?>(null)
    private var mensagem by mutableStateOf<MensagemPortabilidade?>(null)
    private var fase by mutableStateOf(FasePortabilidade.OCIOSA)

    @After fun fechar() {
        noFundo { bib.db.close() }
        fundo.shutdown()
    }

    private fun <T> noFundo(acao: () -> T): T = fundo.submit(Callable { acao() }).get()

    private fun ficha(id: String, explicacao: String) = Ficha(
        id, "g-$id", "Consórcio", "Cliente Exemplo", 1,
        JSONObject().put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
            .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString(),
        1_700_000_000_000, 2, 3, true
    )

    /** Mesma ligação dos Ajustes, sem o seletor de arquivos do Android. */
    private fun abrir(
        contexto: Context = app,
        medirEspaco: (Context, Biblioteca) -> MedicaoEspaco = ::medirAreaDoApp
    ) = tela.setContent {
        MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PortabilidadeTela(contexto, bib, previa, mensagem, fase, {}, {}, { substituir ->
                    val r = noFundo { restaurarNaBiblioteca(bib, previa!!, true, substituir) }
                    mensagem = MensagemPortabilidade(mensagemResultado(r), erro = r is ResultadoRestauracao.Falhou)
                    previa = null
                }, {
                    previa = null
                    mensagem = MensagemPortabilidade(mensagemResultado(ResultadoRestauracao.NaoConfirmada))
                }, medirEspaco = medirEspaco)
            }
        }
    }

    private fun tocar(texto: String) = tela.onNodeWithText(texto).performScrollTo().performClick()

    private fun local() = noFundo { bib.dao.todas() }

    private fun conflito(): Ficha {
        val daqui = ficha("a", "Texto daqui")
        noFundo { bib.dao.gravar(daqui) }
        previa = previaRestauracao(exportarPortavel(AcervoLocal(listOf(ficha("a", "Texto do pacote")))).texto, listOf(daqui))
        assertEquals(1, previa!!.acervo.conflitos.size)
        return daqui
    }

    @Test fun conflitoFicaComoEstaSeONaoForEscolhidoSubstituir() {
        val daqui = conflito()
        abrir()
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").performScrollTo().assertIsOff()
        tocar("Confirmar importação")
        assertEquals(listOf(daqui), local())
        tela.onNodeWithText("Nenhum explicador novo. Os que já estavam aqui ficaram como estavam.").assertExists()
    }

    @Test fun substituirSoValeQuandoMarcadoEEntraComoRascunho() {
        conflito()
        abrir()
        tocar("Substituir os 1 registro(s) locais em conflito")
        tocar("Confirmar importação")
        val f = local().single()
        assertTrue(f.dados.contains("Texto do pacote"))
        assertFalse(f.aprovada)
        tela.onNodeWithText("1 explicador(es) importado(s) como rascunho para revisão.").assertExists()
    }

    @Test fun cancelarNaoMudaNada() {
        val daqui = conflito()
        abrir()
        tocar("Substituir os 1 registro(s) locais em conflito")
        tocar("Cancelar importação")
        assertEquals(listOf(daqui), local())
        tela.onNodeWithText("Importação cancelada. Nada foi alterado.").assertExists()
        tela.onNodeWithText("Confirmar importação").assertDoesNotExist()
    }

    @Test fun ocupadaBloqueiaOsBotoesEAvisaOQueFicaDeFora() {
        fase = FasePortabilidade.RESTAURANDO
        abrir()
        tela.onNodeWithText("Exportar backup completo").assertIsNotEnabled()
        tela.onNodeWithText("Importar backup").assertIsNotEnabled()
        tela.onNodeWithText("Ficam de fora apenas login, anexos binários e conversas temporárias.", substring = true).assertExists()
    }

    @Test fun cartaoDeBackupMostraContagensAoVivoDosCincoConjuntos() {
        noFundo {
            bib.salvar(ficha("ap1", "Aprovado"))
            bib.dao.gravar(ficha("ra1", "Rascunho").copy(aprovada = false))
            bib.dao.definir(EstadoRegras().memorizar("Use frases curtas.", Destino.global, id = "r1").paraPreferencia())
        }
        val base = (BaseConhecimento().cadastrar(SessaoConhecimento("at1"), MaterialNovo("Guia", "PJ", "Manual", "Texto guia"), id = "m1") as ResultadoCadastro.Aceito).base
        File(app.filesDir, "materiais").mkdirs()
        File(app.filesDir, "materiais/base.json").writeText(base.paraJson())
        gravarMeuJeito(app.noBackupFilesDir, MeuJeito("Escrevo direto ao ponto.", ligado = true))

        abrir()
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("1 rascunho").fetchSemanticsNodes().isNotEmpty()
        }
        tela.onNodeWithText("Backup completo do espaço de trabalho").assertExists()
        tela.onNodeWithText("Explicadores aprovados, coleções e favoritos").assertExists()
        tela.onNodeWithText("1 item").assertExists()
        tela.onNodeWithText("Rascunhos em andamento").assertExists()
        tela.onNodeWithText("1 rascunho").assertExists()
        tela.onNodeWithText("Base de conhecimento e memórias").assertExists()
        tela.onNodeWithText("1 material").assertExists()
        tela.onNodeWithText("Regras pessoais").assertExists()
        tela.onNodeWithText("1 regra").assertExists()
        tela.onNodeWithText("Meu jeito de escrever").assertExists()
        tela.onNodeWithText("Ativo").assertExists()
    }

    private fun esperarMedicao() = tela.waitUntil(10_000) {
        tela.onAllNodesWithText("Total ocupado", substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** A medição que terminava entre a rolagem e o toque empurrava a lista, e o toque caía fora. */
    @Test fun medicaoQueChegaNaHoraDoToqueNaoTiraOBotaoDoLugar() {
        conflito()
        val solta = CountDownLatch(1)
        abrir(object : ContextWrapper(app) {
            override fun getDataDir(): File {
                solta.await()
                return super.getDataDir()
            }
        })
        val caixa = tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").performScrollTo()
        solta.countDown()
        esperarMedicao()
        caixa.performClick().assertIsOn()
    }

    @Test fun medicaoContaOsArquivosReaisDoApp() {
        File(app.filesDir, "materiais").mkdirs()
        File(app.filesDir, "materiais/base.json").writeBytes(ByteArray(2048))
        File(app.noBackupFilesDir, ARQUIVO_MEU_JEITO).apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(1024))
        abrir()
        esperarMedicao()
        tela.onNodeWithText("Materiais e memórias · 2 arquivo(s) · 3,0 KB · não recriável").assertExists()
    }

    @Test fun falhaNaMedicaoMostraErroERepeteAoTocar() {
        var tentativas = 0
        abrir(medirEspaco = { c, b ->
            tentativas++
            if (tentativas == 1) error("disco ocupado")
            medirAreaDoApp(c, b)
        })
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("Não foi possível medir o espaço agora.").fetchSemanticsNodes().isNotEmpty()
        }
        tela.onNodeWithText("Não foi possível medir o espaço agora.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tocar("Tentar medir novamente")
        esperarMedicao()
        assertEquals(2, tentativas)
    }

    @Test fun substituirSobreviveARestauracaoEErroUsaLiveRegion() {
        conflito()
        mensagem = MensagemPortabilidade("Falha ao importar.", erro = true)
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PortabilidadeTela(app, bib, previa, mensagem, fase, {}, {}, {}, {})
                }
            }
        }
        tela.onNodeWithText("Falha ao importar.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tocar("Substituir os 1 registro(s) locais em conflito")
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").assertIsOn()
        restauracao.emulateSavedInstanceStateRestore()
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").performScrollTo().assertIsOn()
    }
}
