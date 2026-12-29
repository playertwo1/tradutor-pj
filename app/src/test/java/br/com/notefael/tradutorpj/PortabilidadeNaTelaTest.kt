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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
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
                PortabilidadeTela(contexto, bib, previa, mensagem, fase, {}, {}, { substituir, restaurarLixeira ->
                    val r = noFundo { restaurarNaBiblioteca(bib, previa!!, true, substituir, restaurarLixeira) }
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
                    PortabilidadeTela(app, bib, previa, mensagem, fase, {}, {}, { _, _ -> }, {})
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

    @Test fun avisosDePrivacidadeNosAjustesAlinhadosComBackupPortavelV2() {
        var caderno: CadernoDeRegras? = null
        tela.setContent {
            val escopo = rememberCoroutineScope()
            val regras = remember {
                CadernoDeRegras(
                    escopo,
                    { bib.dao.preferencias().firstOrNull { it.chave == CHAVE_REGRAS }?.valor },
                    bib.dao::definir
                ).also { caderno = it }
            }
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MeuJeitoDeEscrever(app.noBackupFilesDir, atrasoGravacaoMs = 20L)
                    MinhasRegras(regras)
                    PortabilidadeTela(app, bib, previa, mensagem, fase, {}, {}, { _, _ -> }, {})
                }
            }
        }
        runBlocking { caderno!!.carregar() }
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("Usar nos próximos pedidos").fetchSemanticsNodes().isNotEmpty()
        }
        tela.onNodeWithText(
            "Ela fica fora do backup do Android e dos arquivos do cliente, mas entra no backup portável quando você exportar.",
            substring = true
        ).assertExists()
        tela.onNodeWithText(
            "Ficam fora dos arquivos do cliente e do backup do Android, mas entram no backup portável quando você exportar.",
            substring = true
        ).assertExists()
        tela.onAllNodesWithText("fora do backup.", substring = true).assertCountEquals(0)
        tela.onAllNodesWithText("fora do arquivo de backup da biblioteca", substring = true).assertCountEquals(0)
    }

    @Test fun editarRegrasEAmostraNosAjustesAtualizaContagensDeBackupAoVivo() {
        gravarMeuJeito(app.noBackupFilesDir, MeuJeito())
        var caderno: CadernoDeRegras? = null
        tela.setContent {
            val escopo = rememberCoroutineScope()
            val regras = remember {
                CadernoDeRegras(
                    escopo,
                    { bib.dao.preferencias().firstOrNull { it.chave == CHAVE_REGRAS }?.valor },
                    bib.dao::definir
                ).also { caderno = it }
            }
            var revisaoMeuJeito by remember { mutableStateOf(0) }
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MeuJeitoDeEscrever(
                        app.noBackupFilesDir,
                        atrasoGravacaoMs = 20L,
                        aoAlterar = { revisaoMeuJeito++ }
                    )
                    MinhasRegras(regras)
                    PortabilidadeTela(
                        app,
                        bib,
                        previa,
                        mensagem,
                        fase,
                        {},
                        {},
                        { _, _ -> },
                        {},
                        revisaoEscopo = regras.estado to revisaoMeuJeito
                    )
                }
            }
        }
        runBlocking { caderno!!.carregar() }
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("0 regras").fetchSemanticsNodes().isNotEmpty() &&
                tela.onAllNodesWithText("Não definido").fetchSemanticsNodes().isNotEmpty()
        }

        // Adicionar, editar e excluir regra atualiza "Regras pessoais" ao vivo.
        tela.onNodeWithText("Nova regra").performScrollTo().performTextInput("Use frases curtas.")
        tocar("Criar regra")
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("1 regra").fetchSemanticsNodes().isNotEmpty()
        }
        tocar("Editar")
        tela.onNodeWithText("Editar regra").performScrollTo().performTextReplacement("Use frases bem curtas.")
        tocar("Salvar regra")
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("1 regra").fetchSemanticsNodes().isNotEmpty()
        }
        tocar("Excluir")
        tela.onNodeWithText("Excluir regra").performClick()
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("0 regras").fetchSemanticsNodes().isNotEmpty()
        }

        // Salvar, ligar e apagar amostra atualiza "Meu jeito de escrever" ao vivo.
        tela.onNodeWithText("Dois ou três parágrafos seus").performScrollTo().performTextInput("Escrevo direto ao ponto.")
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("Salvo").fetchSemanticsNodes().isNotEmpty()
        }
        tocar("Usar nos próximos pedidos")
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("Ativo").fetchSemanticsNodes().isNotEmpty()
        }
        tocar("Apagar amostra")
        tela.onAllNodesWithText("Apagar amostra")[1].performClick()
        tela.waitUntil(5_000) {
            tela.onAllNodesWithText("Não definido").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun previaESubstituirSobrevivemARecriacaoViaViewModelELimpamAoCancelarOuConfirmar() {
        conflito()
        val previaInicial = previa!!
        var vmCapturado: PortabilidadeViewModel? = null
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            val vm = obterPortabilidadeViewModel()
            vmCapturado = vm
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PortabilidadeTela(
                        app,
                        bib,
                        vm.previaPortavel,
                        mensagem,
                        fase,
                        {},
                        {},
                        { substituir, restaurarLixeira ->
                            val p = vm.previaPortavel ?: return@PortabilidadeTela
                            val r = noFundo { restaurarNaBiblioteca(bib, p, true, substituir, restaurarLixeira) }
                            vm.limparPrevia()
                            mensagem = MensagemPortabilidade(mensagemResultado(r), erro = r is ResultadoRestauracao.Falhou)
                        },
                        {
                            vm.limparPrevia()
                            mensagem = MensagemPortabilidade(mensagemResultado(ResultadoRestauracao.NaoConfirmada))
                        },
                        substituirConflitos = vm.substituirConflitos,
                        onSubstituirConflitosChange = { vm.definirSubstituirConflitos(it) },
                        restaurarDaLixeira = vm.restaurarDaLixeira,
                        onRestaurarDaLixeiraChange = { vm.definirRestaurarDaLixeira(it) }
                    )
                }
            }
        }
        tela.runOnUiThread { vmCapturado!!.definirPrevia(previaInicial) }
        tela.waitForIdle()

        tocar("Substituir os 1 registro(s) locais em conflito")
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").assertIsOn()

        // Simula recriação da tela (rotação): o ViewModel da Activity preserva prévia e escolha.
        restauracao.emulateSavedInstanceStateRestore()
        tela.onNodeWithText("Prévia da importação").performScrollTo().assertExists()
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").performScrollTo().assertIsOn()

        // Cancelar limpa prévia e opção de substituição.
        tocar("Cancelar importação")
        assertNull(vmCapturado!!.previaPortavel)
        assertFalse(vmCapturado!!.substituirConflitos)
        tela.onAllNodesWithText("Prévia da importação").assertCountEquals(0)

        // Carregar novamente, marcar substituir e confirmar aplica a substituição e limpa ambos.
        tela.runOnUiThread { vmCapturado!!.definirPrevia(previaInicial) }
        tela.waitForIdle()
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").performScrollTo().assertIsOff()
        tocar("Substituir os 1 registro(s) locais em conflito")
        tocar("Confirmar importação")
        assertNull(vmCapturado!!.previaPortavel)
        assertFalse(vmCapturado!!.substituirConflitos)
        assertTrue(local().single().dados.contains("Texto do pacote"))
    }

    @Test fun conflitoNaLixeiraExibeDestaqueAmbarERestauraSemSubstituirConflitoAtivo() {
        val tLixo = 1_800_000_000_000L
        val ativaLocal = ficha("ativa", "Texto ativo local")
        val lixo1 = ficha("lixo1", "Texto lixo 1 local").copy(excluidaEm = tLixo)
        val lixo2 = ficha("lixo2", "Texto lixo 2 local").copy(excluidaEm = tLixo)
        noFundo {
            bib.dao.gravar(ativaLocal)
            bib.dao.gravar(lixo1)
            bib.dao.gravar(lixo2)
        }
        val pacote = exportarPortavel(
            AcervoLocal(
                listOf(
                    ficha("ativa", "Texto ativo do backup"),
                    ficha("lixo1", "Texto lixo 1 do backup"),
                    ficha("lixo2", "Texto lixo 2 do backup")
                )
            )
        )
        previa = previaRestauracao(pacote.texto, listOf(ativaLocal, lixo1, lixo2))
        abrir()

        tela.onNodeWithText("Na lixeira · 2").performScrollTo().assertExists()
        tela.onNodeWithText("2 explicadores deste backup estão na lixeira", substring = true).performScrollTo().assertExists()
        tela.onNodeWithText("Restaurar os 2 explicadores da lixeira como rascunho").performScrollTo().assertIsOff()
        tela.onNodeWithText("Substituir os 1 registro(s) locais em conflito").performScrollTo().assertIsOff()

        // Marca apenas restaurar da lixeira; conflito ativo permanece intacto.
        tocar("Restaurar os 2 explicadores da lixeira como rascunho")
        tocar("Confirmar importação")

        val ativas = local()
        assertEquals(setOf("ativa", "lixo1", "lixo2"), ativas.map { it.id }.toSet())
        assertTrue(noFundo { bib.dao.lixeira() }.isEmpty())
        assertTrue(ativas.single { it.id == "ativa" }.dados.contains("Texto ativo local"))
        assertTrue(ativas.single { it.id == "lixo1" }.dados.contains("Texto lixo 1 do backup"))
        assertFalse(ativas.single { it.id == "lixo1" }.aprovada)
        assertNull(ativas.single { it.id == "lixo1" }.excluidaEm)
        tela.onNodeWithText("2 explicador(es) importado(s) como rascunho para revisão.").assertExists()
    }

    @Test fun confirmarSemRestaurarDaLixeiraAvisaQueItensContinuaramNaLixeira() {
        val lixo = ficha("lixo1", "Texto na lixeira").copy(excluidaEm = 1_800_000_000_000L)
        noFundo { bib.dao.gravar(lixo) }
        val pacote = exportarPortavel(AcervoLocal(listOf(ficha("lixo1", "Texto do backup"))))
        previa = previaRestauracao(pacote.texto, listOf(lixo))
        abrir()

        tela.onNodeWithText("Na lixeira · 1").performScrollTo().assertExists()
        tela.onNodeWithText("Restaurar 1 explicador da lixeira como rascunho").performScrollTo().assertIsOff()
        tocar("Confirmar importação")

        assertTrue(local().isEmpty())
        assertEquals(listOf("lixo1"), noFundo { bib.dao.lixeira() }.map { it.id })
        tela.onNodeWithText("1 explicador deste backup continuou na lixeira", substring = true).assertExists()
    }
}
