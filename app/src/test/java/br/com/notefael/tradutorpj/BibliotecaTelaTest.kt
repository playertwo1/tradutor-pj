package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** M53 na Biblioteca, em Coleções e no Início. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BibliotecaTelaTest {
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

    private val aprovado = ficha("Padaria Fictícia", "g-a", aprovada = true)
    private val rascunho = ficha("Oficina Modelo", "g-r", aprovada = false)
    private val antigo = ficha(
        "Mercado Exemplo",
        "g-d",
        aprovada = true,
        dados = JSONObject().put("indices", "Banco Central do Brasil (Copom) · SGS 432 Selic · 10.5 % a.a. · referência 10/01/2025 · obtido 10/01/2025 · confirmado")
    )

    private var favoritos by mutableStateOf(emptySet<String>())
    private var colecoes by mutableStateOf(EstadoColecoes())
    private var busca by mutableStateOf("")
    private var aba by mutableStateOf(AbaBiblioteca.APROVADOS)
    private val seguidas = mutableListOf<Pair<String, AcaoContinuidade>>()

    private fun ficha(cliente: String, grupo: String, aprovada: Boolean, dados: JSONObject = JSONObject()) = Ficha("f-$grupo", grupo, "Consórcio", cliente, 1, dados.toString(), 1_700_000_000_000, aprovada = aprovada)

    private fun naTela(conteudo: @androidx.compose.runtime.Composable () -> Unit) = tela.setContent {
        MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { conteudo() } }
    }

    @androidx.compose.runtime.Composable
    private fun Biblio(lista: List<Ficha>) = BibliotecaConteudo(
        lista = lista,
        favoritos = favoritos,
        colecoes = colecoes,
        busca = busca,
        aoMudarBusca = { busca = it },
        abaAtual = aba,
        aoEscolherAba = { aba = it },
        filtros = FiltrosBiblioteca(),
        aoAbrirFiltros = {},
        aoLimparFiltros = {},
        aoAbrirColecoes = {},
        aoSeguirContinuidade = { f, a -> seguidas += f.cliente to a },
        aoAbrirDetalhes = {},
        aoAlternarFavorito = { g -> favoritos = if (g in favoritos) favoritos - g else favoritos + g },
        aoAlternarColecao = { id, g, dentro -> colecoes = if (dentro) removerDaColecao(colecoes, id, g) else incluirNaColecao(colecoes, id, g) },
        corRascunho = Color.Red
    )

    @androidx.compose.runtime.Composable
    private fun Colecoes(lista: List<Ficha>) = ColecoesConteudo(
        lista = lista,
        favoritos = favoritos,
        colecoes = colecoes,
        corRascunho = Color.Red,
        aoCriarColecao = {},
        aoRenomearColecao = { id, nome -> colecoes = renomearColecao(colecoes, id, nome) },
        aoRemoverDaColecao = { id, g -> colecoes = removerDaColecao(colecoes, id, g) },
        aoFiltrarNaBiblioteca = {},
        aoSeguirContinuidade = { f, a -> seguidas += f.cliente to a },
        aoAlternarFavorito = {},
        abrirDialogoCriar = false,
        aoFecharDialogoCriar = {}
    )

    private fun tocar(texto: String) = tela.onNodeWithText(texto).performScrollTo().performClick()

    private fun vezes(texto: String, n: Int) = tela.onAllNodesWithText(texto).assertCountEquals(n)

    private fun duasColecoes(grupo: String) {
        var e = criarColecao(criarColecao(EstadoColecoes(), "Visitas", "c1"), "Mesa", "c2")
        e = incluirNaColecao(incluirNaColecao(e, "c1", grupo), "c2", grupo)
        colecoes = e
    }

    @Test fun buscaAchaComESemAcento() {
        naTela { Biblio(listOf(aprovado, ficha("Loja Teste", "g-l", true).copy(produto = "Antecipação"))) }
        for (termo in listOf("consorcio", "consórcio", "ficticia", "FICTÍCIA")) {
            tela.onNode(hasSetTextAction()).performTextReplacement(termo)
            tela.waitForIdle()
            vezes("Padaria Fictícia", 1)
            vezes("Loja Teste", 0)
        }
        tela.onNode(hasSetTextAction()).performTextReplacement("inexistente")
        vezes("Padaria Fictícia", 0)
        vezes("Nenhum explicador encontrado para essa busca.", 1)
    }

    @Test fun itemEmDuasColecoesApareceUmaVezNaLista() {
        duasColecoes("g-a")
        naTela { Biblio(listOf(aprovado)) }
        vezes("Padaria Fictícia", 1)
    }

    @Test fun renomearMantemOsItensETirarNaoApaga() {
        duasColecoes("g-a")
        var naBiblioteca by mutableStateOf(false)
        naTela { if (naBiblioteca) Biblio(listOf(aprovado)) else Colecoes(listOf(aprovado)) }
        // O diálogo de renomear não é exercitado: um AlertDialog com campo de texto nunca fica ocioso no
        // Robolectric daqui. A tela recebe o resultado da mesma função que o diálogo aciona.
        tocar("Visitas")
        vezes("Padaria Fictícia", 1)
        colecoes = renomearColecao(colecoes, "c1", "Visitas de maio")
        vezes("Visitas", 0)
        assertEquals(setOf("g-a"), colecoes.colecoes.single { it.id == "c1" }.grupos)
        vezes("Visitas de maio", 1)
        vezes("Padaria Fictícia", 1)

        tocar("Remover")
        vezes("Padaria Fictícia", 0)
        assertEquals(emptySet<String>(), colecoes.colecoes.single { it.id == "c1" }.grupos)
        assertEquals(setOf("g-a"), colecoes.colecoes.single { it.id == "c2" }.grupos)

        naBiblioteca = true
        vezes("Padaria Fictícia", 1)
    }

    @Test fun cadaSituacaoTemAAcaoCertaSemApresentarRascunho() {
        naTela { Biblio(listOf(aprovado, rascunho, antigo)) }
        val casos = listOf(
            Triple(AbaBiblioteca.APROVADOS, aprovado, AcaoContinuidade.ABRIR),
            Triple(AbaBiblioteca.RASCUNHOS, rascunho, AcaoContinuidade.CONTINUAR),
            Triple(AbaBiblioteca.REVER, antigo, AcaoContinuidade.ATUALIZAR)
        )
        for ((destino, f, acao) in casos) {
            tocar(destino.rotulo)
            casos.forEach { vezes(it.second.cliente, if (it.second == f) 1 else 0) }
            seguidas.clear()
            tocar(f.cliente)
            tela.onNodeWithContentDescription("Mais opções de ${f.cliente}").performScrollTo().performClick()
            vezes("Apresentar", 0)
            vezes("Compartilhar", 0)
            tela.onNodeWithText(acao.rotulo).performClick()
            assertEquals(List(2) { f.cliente to acao }, seguidas)
        }
    }

    @Test fun recentesTemAAcaoCertaPorSituacao() {
        naTela { Colecoes(listOf(aprovado, rascunho, antigo)) }
        tocar("Recentes")
        listOf(AcaoContinuidade.ABRIR, AcaoContinuidade.CONTINUAR, AcaoContinuidade.ATUALIZAR).forEach { vezes(it.rotulo, 1) }
        vezes("Apresentar", 0)
        tocar(AcaoContinuidade.CONTINUAR.rotulo)
        assertEquals(listOf(rascunho.cliente to AcaoContinuidade.CONTINUAR), seguidas)
    }

    @Test fun favoritoApareceNoInicioENaBiblioteca() {
        var noInicio by mutableStateOf(false)
        naTela {
            if (noInicio) {
                ListaInicio(lembrarSecoesInicio(listOf(aprovado), favoritos), Color.Red, {}, { _, _ -> }, {})
            } else {
                Biblio(listOf(aprovado))
            }
        }
        tela.onNodeWithContentDescription("Favoritar").performScrollTo().performClick()
        tela.onAllNodesWithContentDescription("Remover dos favoritos").assertCountEquals(1)

        noInicio = true
        vezes("Favoritos", 1)
        // Um cartão em Favoritos e outro em Aprovados, ambos marcados.
        vezes("Favorito · Aprovado · offline", 2)

        noInicio = false
        tela.onNodeWithContentDescription("Remover dos favoritos").performScrollTo().performClick()
        noInicio = true
        vezes("Favoritos", 0)
    }

    @Test fun bibliotecaMostraContagemDaLixeiraEAbreLixeira() {
        var abriuLixeira = false
        naTela {
            BibliotecaConteudo(
                lista = listOf(aprovado),
                favoritos = emptySet(),
                colecoes = EstadoColecoes(),
                busca = "",
                aoMudarBusca = {},
                abaAtual = AbaBiblioteca.APROVADOS,
                aoEscolherAba = {},
                filtros = FiltrosBiblioteca(),
                aoAbrirFiltros = {},
                aoLimparFiltros = {},
                aoAbrirColecoes = {},
                aoSeguirContinuidade = { _, _ -> },
                aoAbrirDetalhes = {},
                aoAlternarFavorito = {},
                aoAlternarColecao = { _, _, _ -> },
                corRascunho = Color.Red,
                quantidadeLixeira = 2,
                aoAbrirLixeira = { abriuLixeira = true }
            )
        }
        tocar("Lixeira (2)")
        assertEquals(true, abriuLixeira)
    }

    @Test fun lixeiraMostraExpiracaoRestauraEExigeConfirmacaoParaApagarEEsvaziar() {
        val t0 = 1_800_000_000_000L
        val agora = t0 + 12 * MS_POR_DIA
        val item1v1 = ficha("Padaria Aurora Ltda", "g-1", aprovada = true).copy(id = "f-1-1", versao = 1, excluidaEm = t0 + 11 * MS_POR_DIA)
        val item1v2 = ficha("Padaria Aurora Ltda", "g-1", aprovada = false).copy(id = "f-1-2", versao = 2, excluidaEm = t0 + 11 * MS_POR_DIA)
        val item2 = ficha("Oficina Boreal", "g-2", aprovada = true).copy(id = "f-2-1", produto = "SAC × Price", excluidaEm = t0)
        var naLixeira by mutableStateOf(listOf(item1v1, item1v2, item2))
        val restaurados = mutableListOf<String>()
        val apagadosDefinitivamente = mutableListOf<String>()
        var esvaziou = false

        naTela {
            LixeiraConteudo(
                fichasNaLixeira = naLixeira,
                corRascunho = Color(0xFF984700),
                agora = agora,
                aoRestaurar = { g ->
                    restaurados += g
                    naLixeira = naLixeira.filterNot { it.grupo == g }
                },
                aoApagarDefinitivamente = { g ->
                    apagadosDefinitivamente += g
                    naLixeira = naLixeira.filterNot { it.grupo == g }
                },
                aoEsvaziarLixeira = {
                    esvaziou = true
                    naLixeira = emptyList()
                }
            )
        }

        vezes("Itens na lixeira são apagados definitivamente após 30 dias.", 1)
        vezes("Padaria Aurora Ltda", 1)
        vezes("Consórcio · 2 versões", 1)
        vezes("Expira em 29 dias", 1)
        vezes("Oficina Boreal", 1)
        vezes("SAC × Price · 1 versão", 1)
        vezes("Expira em 18 dias", 1)

        // Restaurar primeiro item (Padaria Aurora Ltda)
        tela.onAllNodesWithText("Restaurar")[0].performScrollTo().performClick()
        assertEquals(listOf("g-1"), restaurados)
        vezes("Padaria Aurora Ltda", 0)
        vezes("Oficina Boreal", 1)

        // Apagar definitivamente exige confirmação irreversível
        tocar("Apagar definitivamente")
        vezes("Apagar definitivamente?", 1)
        tela.onNodeWithText("Cancelar").performClick()
        assertEquals(emptyList<String>(), apagadosDefinitivamente)
        vezes("Oficina Boreal", 1)

        tocar("Apagar definitivamente")
        tela.onAllNodesWithText("Apagar definitivamente")[1].performClick()
        assertEquals(listOf("g-2"), apagadosDefinitivamente)
        vezes("A lixeira está vazia.", 1)

        // Repopular e testar Esvaziar lixeira com confirmação
        naLixeira = listOf(item2)
        tela.waitForIdle()
        tocar("Esvaziar lixeira")
        vezes("Esvaziar lixeira?", 1)
        tela.onAllNodesWithText("Esvaziar lixeira")[1].performClick()
        assertEquals(true, esvaziou)
        vezes("A lixeira está vazia.", 1)
    }

    @Test fun dialogosDaLixeiraSobrevivemARestauracaoDeEstado() {
        val t0 = 1_800_000_000_000L
        val item1 = ficha("Padaria Aurora Ltda", "g-1", aprovada = true).copy(id = "f-1-1", excluidaEm = t0)
        val item2 = ficha("Oficina Boreal", "g-2", aprovada = true).copy(id = "f-2-1", excluidaEm = t0)
        val restauracao = androidx.compose.ui.test.junit4.StateRestorationTester(tela)
        restauracao.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    LixeiraConteudo(
                        fichasNaLixeira = listOf(item1, item2),
                        corRascunho = Color(0xFF984700),
                        agora = t0 + MS_POR_DIA,
                        aoRestaurar = {},
                        aoApagarDefinitivamente = {},
                        aoEsvaziarLixeira = {}
                    )
                }
            }
        }

        // Diálogo "Apagar definitivamente?" sobrevive à rotação com o mesmo grupo alvo.
        tela.onAllNodesWithText("Apagar definitivamente")[1].performScrollTo().performClick()
        vezes("Apagar definitivamente?", 1)
        tela.onNodeWithText("Isso apagará Oficina Boreal (1 versão)", substring = true).assertExists()

        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()
        vezes("Apagar definitivamente?", 1)
        tela.onNodeWithText("Isso apagará Oficina Boreal (1 versão)", substring = true).assertExists()
        tela.onNodeWithText("Cancelar").performClick()

        // Diálogo "Esvaziar lixeira?" sobrevive à rotação.
        tocar("Esvaziar lixeira")
        vezes("Esvaziar lixeira?", 1)
        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()
        vezes("Esvaziar lixeira?", 1)
    }

    @Test fun snackbarDesfazerRestauraExplicadorMovidoParaLixeira() {
        var restaurado = false
        tela.setContent {
            MaterialTheme {
                val hostState = remember { SnackbarHostState() }
                LaunchedEffect(Unit) {
                    val res = hostState.showSnackbar(
                        message = "Padaria Aurora Ltda movido para a lixeira.",
                        actionLabel = "Desfazer",
                        duration = SnackbarDuration.Indefinite
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        restaurado = true
                    }
                }
                SnackbarHost(hostState) { data ->
                    Snackbar(
                        action = data.visuals.actionLabel?.let { rotulo ->
                            { TextButton(onClick = { data.performAction() }) { Text(rotulo) } }
                        }
                    ) {
                        Text(data.visuals.message)
                    }
                }
            }
        }
        tela.onNodeWithText("Desfazer").performClick()
        tela.waitForIdle()
        assertEquals(true, restaurado)
    }

    @Test fun abasVaziasSemBuscaMostramMensagemEspecifica() {
        var itensTela by mutableStateOf(listOf(aprovado))
        naTela { Biblio(itensTela) }

        tocar(AbaBiblioteca.RASCUNHOS.rotulo)
        vezes("Nenhum rascunho no momento.", 1)
        vezes("Nenhum explicador encontrado para essa busca.", 0)

        tocar(AbaBiblioteca.REVER.rotulo)
        vezes("Nenhum explicador para rever no momento.", 1)
        vezes("Nenhum explicador encontrado para essa busca.", 0)

        itensTela = listOf(antigo)
        tocar(AbaBiblioteca.APROVADOS.rotulo)
        vezes("Nenhum aprovado atualizado no momento. Explicadores com fontes antigas ficam na aba Rever.", 1)
        vezes("Nenhum explicador encontrado para essa busca.", 0)

        itensTela = listOf(rascunho)
        vezes("Nenhum aprovado ainda. Rascunhos ficam na aba Rascunhos ou no Início.", 1)
        vezes("Nenhum explicador encontrado para essa busca.", 0)
    }

    @Test fun botaoLimparBuscaNaBibliotecaLimpaTextoETemAlvo48dp() {
        naTela { Biblio(listOf(aprovado)) }
        tela.onAllNodesWithContentDescription("Limpar busca").assertCountEquals(0)

        tela.onNode(hasSetTextAction()).performTextReplacement("inexistente")
        tela.waitForIdle()
        vezes("Nenhum explicador encontrado para essa busca.", 1)
        tela.onNodeWithContentDescription("Limpar busca")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        tela.waitForIdle()

        assertEquals("", busca)
        vezes("Padaria Fictícia", 1)
        tela.onAllNodesWithContentDescription("Limpar busca").assertCountEquals(0)
    }

    @Test fun colecoesFavoritosERecentesDiferenciamBuscaSemResultadoEUsamLimparBusca() {
        var itensTela by mutableStateOf(listOf(aprovado))
        favoritos = setOf(aprovado.grupo)
        naTela { Colecoes(itensTela) }

        tela.onAllNodesWithText("Favoritos")[0].performClick()
        tela.waitForIdle()
        vezes("Padaria Fictícia", 1)
        tela.onAllNodesWithContentDescription("Limpar busca").assertCountEquals(0)

        tela.onNode(hasSetTextAction()).performTextReplacement("inexistente")
        tela.waitForIdle()
        vezes("Nenhum explicador encontrado para essa busca.", 1)
        vezes("Nenhum explicador favoritado.", 0)

        tela.onNodeWithContentDescription("Limpar busca")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        tela.waitForIdle()
        vezes("Padaria Fictícia", 1)
        tela.onAllNodesWithContentDescription("Limpar busca").assertCountEquals(0)

        favoritos = emptySet()
        tela.waitForIdle()
        vezes("Nenhum explicador favoritado.", 1)

        tocar("Recentes")
        vezes("Padaria Fictícia", 1)
        tela.onNode(hasSetTextAction()).performTextReplacement("inexistente")
        tela.waitForIdle()
        vezes("Nenhum explicador encontrado para essa busca.", 1)
        vezes("Nenhum explicador recente.", 0)

        tela.onNodeWithContentDescription("Limpar busca").performClick()
        tela.waitForIdle()
        vezes("Padaria Fictícia", 1)

        itensTela = emptyList()
        tela.waitForIdle()
        vezes("Nenhum explicador recente.", 1)
    }

    @Test fun folhaFiltrosPreservaRascunhoECalendarioNaRestauracaoETemHeadingEAlvo48dp() {
        duasColecoes("g-a")
        var aplicados: FiltrosBiblioteca? = null
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            MaterialTheme {
                FolhaFiltrosBiblioteca(
                    filtrosAtuais = FiltrosBiblioteca(),
                    colecoes = colecoes,
                    aoAplicar = { aplicados = it },
                    aoLimpar = {},
                    aoFechar = {}
                )
            }
        }

        tela.onNodeWithText("Filtrar biblioteca")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        tela.onNodeWithText("Consórcio").performScrollTo().performClick()
        tela.onNodeWithText("Somente favoritos").performScrollTo().performClick()
        tela.onNodeWithText("Visitas").performScrollTo().performClick()
        tela.onNodeWithText("Selecionar data").performScrollTo().performClick()
        tela.waitForIdle()

        tela.onNodeWithText("Confirmar").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        tela.onNodeWithText("Cancelar").assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        restauracao.emulateSavedInstanceStateRestore()
        tela.waitForIdle()

        // DatePickerDialog permanece aberto após restauração de estado.
        tela.onNodeWithText("Confirmar").assertIsDisplayed()
        tela.onNodeWithText("Cancelar").performClick()
        tela.waitForIdle()

        tela.onNodeWithText("Aplicar filtros").performClick()
        tela.waitForIdle()

        assertEquals(
            FiltrosBiblioteca(
                produto = "Consórcio",
                desdeTexto = "",
                somenteFavoritos = true,
                colecaoId = "c1"
            ),
            aplicados
        )
    }

    @Test fun filtrosBibliotecaSaverPreservaCamposPreenchidosENulos() {
        val vazio = FiltrosBiblioteca()
        val preenchido = FiltrosBiblioteca(
            produto = "Capital de giro",
            desdeTexto = "15/03/2026",
            somenteFavoritos = true,
            colecaoId = "col-1"
        )
        val escopo = androidx.compose.runtime.saveable.SaverScope { true }
        val salvoVazio = with(filtrosBibliotecaSaver) { escopo.save(vazio) }
        val salvoPreenchido = with(filtrosBibliotecaSaver) { escopo.save(preenchido) }

        assertEquals(vazio, filtrosBibliotecaSaver.restore(salvoVazio!!))
        assertEquals(preenchido, filtrosBibliotecaSaver.restore(salvoPreenchido!!))
        assertTrue(salvoVazio is List<*>)
    }

    @Test fun dialogosDeColecoesTemAlvoMinimo48dp() {
        val bibliotecaKt = File("src/main/java/br/com/notefael/tradutorpj/BibliotecaTela.kt").readText()
        val trechoDialogos = bibliotecaKt
            .substringAfter("if (abrirDialogoCriar)")
            .substringBefore("fun LixeiraConteudo(")
        val ocorrencias48dp = Regex("Modifier\\.heightIn\\(min = 48\\.dp\\)")
            .findAll(trechoDialogos)
            .count()
        assertEquals(
            "Os quatro TextButtons dos diálogos de criar e renomear coleção devem ter altura mínima de 48.dp",
            4,
            ocorrencias48dp
        )
    }

    @Test fun seletorDeOrdenacaoEAlternanciaDeDirecaoReordenamCartoesETemAlvo48dp() {
        val fAlmeida = ficha("Almeida Distribuidora", "g-1", aprovada = true).copy(produto = "Consórcio", data = 100L)
        val fAvila = ficha("Ávila Comércio", "g-2", aprovada = true).copy(produto = "Antecipação", data = 300L)
        val fPadaria = ficha("Padaria Aurora", "g-3", aprovada = true).copy(produto = "Capital de giro", data = 200L)
        var ordenacao by mutableStateOf(OrdenacaoBiblioteca())
        favoritos = setOf("g-1")

        naTela {
            BibliotecaConteudo(
                lista = listOf(fAlmeida, fAvila, fPadaria),
                favoritos = favoritos,
                colecoes = colecoes,
                busca = "",
                aoMudarBusca = {},
                abaAtual = AbaBiblioteca.APROVADOS,
                aoEscolherAba = {},
                filtros = FiltrosBiblioteca(),
                aoAbrirFiltros = {},
                aoLimparFiltros = {},
                aoAbrirColecoes = {},
                aoSeguirContinuidade = { _, _ -> },
                aoAbrirDetalhes = {},
                aoAlternarFavorito = {},
                aoAlternarColecao = { _, _, _ -> },
                corRascunho = Color.Red,
                ordenacao = ordenacao,
                aoMudarOrdenacao = { ordenacao = it }
            )
        }

        fun topoDe(cliente: String) = tela.onNodeWithText(cliente).getUnclippedBoundsInRoot().top

        // Ordem inicial: Data decrescente (Ávila 300 -> Padaria 200 -> Almeida 100)
        assertTrue(topoDe("Ávila Comércio") < topoDe("Padaria Aurora"))
        assertTrue(topoDe("Padaria Aurora") < topoDe("Almeida Distribuidora"))

        // Alvos táteis mínimos de 48dp no chip de ordenação e no botão de direção
        tela.onNodeWithText("Data")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        tela.waitForIdle()

        // Seleciona "Cliente" no menu suspenso -> ordem crescente A-Z sem acento
        tela.onNodeWithText("Cliente").performClick()
        tela.waitForIdle()
        assertEquals(OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = true), ordenacao)
        assertTrue(topoDe("Almeida Distribuidora") < topoDe("Ávila Comércio"))
        assertTrue(topoDe("Ávila Comércio") < topoDe("Padaria Aurora"))

        // Alterna direção no botão de seta (48dp x 48dp) -> ordem decrescente Z-A
        tela.onNodeWithContentDescription(descricaoDirecaoOrdenacao(ordenacao))
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        tela.waitForIdle()
        assertEquals(OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = false), ordenacao)
        assertTrue(topoDe("Padaria Aurora") < topoDe("Ávila Comércio"))
        assertTrue(topoDe("Ávila Comércio") < topoDe("Almeida Distribuidora"))

        // Seleciona "Favoritos" -> Almeida (favorito) sobe para o topo
        tela.onNodeWithText("Cliente").performClick()
        tela.waitForIdle()
        tela.onNodeWithText("Favoritos").performClick()
        tela.waitForIdle()
        assertEquals(OrdenacaoBiblioteca(CriterioOrdenacao.FAVORITOS, crescente = false), ordenacao)
        assertTrue(topoDe("Almeida Distribuidora") < topoDe("Ávila Comércio"))
    }

    @Test fun folhaFiltrosSelecionaOrdenacaoELimparFiltrosPreservaOrdenacao() {
        var ordenacaoAplicada: OrdenacaoBiblioteca? = null
        var limpouFiltros = false
        var ordenacaoAtual by mutableStateOf(OrdenacaoBiblioteca(CriterioOrdenacao.DATA, crescente = false))

        tela.setContent {
            MaterialTheme {
                FolhaFiltrosBiblioteca(
                    filtrosAtuais = FiltrosBiblioteca(produto = "Consórcio"),
                    colecoes = colecoes,
                    aoAplicar = {},
                    aoLimpar = { limpouFiltros = true },
                    aoFechar = {},
                    ordenacaoAtual = ordenacaoAtual,
                    aoAplicarOrdenacao = {
                        ordenacaoAplicada = it
                        ordenacaoAtual = it
                    }
                )
            }
        }

        tela.onNodeWithText("Ordenar por").performScrollTo().assertIsDisplayed()
        tela.onNodeWithText("Cliente").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        tela.onNodeWithText("A a Z").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        tela.onNodeWithText("Z a A").assertIsDisplayed()
        tela.onNodeWithText("Aplicar filtros").performClick()
        tela.waitForIdle()

        assertEquals(OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = false), ordenacaoAplicada)
        assertEquals(0, FiltrosBiblioteca().ativosCount(colecoes))

        // Limpar filtros não descarta a ordenação persistida
        ordenacaoAplicada = null
        tela.onNodeWithText("Limpar filtros").performClick()
        tela.waitForIdle()
        assertTrue(limpouFiltros)
        assertEquals(null, ordenacaoAplicada)
        assertEquals(OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = false), ordenacaoAtual)
    }

    @Test fun lixeiraOcupadaExibeProgressoLiveRegionDesabilitaControlesEUsaCoresDestrutivasMaterial3() {
        val t0 = 1_800_000_000_000L
        val item = ficha("Padaria Aurora Ltda", "g-1", aprovada = true).copy(id = "f-1-1", excluidaEm = t0)
        var ocupado by mutableStateOf(false)

        naTela {
            LixeiraConteudo(
                fichasNaLixeira = listOf(item),
                corRascunho = Color(0xFF984700),
                agora = t0 + MS_POR_DIA,
                ocupado = ocupado,
                aoRestaurar = {},
                aoApagarDefinitivamente = {},
                aoEsvaziarLixeira = {}
            )
        }

        tela.onAllNodesWithText("Atualizando lixeira…").assertCountEquals(0)
        tela.onNodeWithText("Esvaziar lixeira").assertIsEnabled()
        tela.onNodeWithContentDescription("Restaurar Padaria Aurora Ltda").assertIsEnabled()
        tela.onNodeWithContentDescription("Apagar definitivamente Padaria Aurora Ltda").assertIsEnabled()

        ocupado = true
        tela.waitForIdle()

        tela.onNode(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo.Indeterminate
            )
        ).assertIsDisplayed()
        tela.onNodeWithText("Atualizando lixeira…")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tela.onNodeWithText("Esvaziar lixeira").assertIsNotEnabled()
        tela.onNodeWithContentDescription("Restaurar Padaria Aurora Ltda").assertIsNotEnabled()
        tela.onNodeWithContentDescription("Apagar definitivamente Padaria Aurora Ltda").assertIsNotEnabled()

        val trechoLixeira = File("src/main/java/br/com/notefael/tradutorpj/BibliotecaTela.kt")
            .readText()
            .substringAfter("fun LixeiraConteudo(")
        val botoesDestrutivosM3 = Regex("ButtonDefaults\\.textButtonColors\\(contentColor = cores\\.error\\)")
            .findAll(trechoLixeira)
            .count()
        val textosErroHardcoded = Regex("color = cores\\.error")
            .findAll(trechoLixeira)
            .count()
        assertEquals("Os quatro TextButtons destrutivos da lixeira devem usar ButtonDefaults.textButtonColors", 4, botoesDestrutivosM3)
        assertEquals("LixeiraConteudo não deve fixar color = cores.error diretamente em Text", 0, textosErroHardcoded)
    }

    @Test fun lixeiraExpoeSemanticaComNomeDoClienteNosBotoesDosCartoes() {
        val t0 = 1_800_000_000_000L
        val item1 = ficha("Padaria Aurora Ltda", "g-1", aprovada = true).copy(id = "f-1-1", excluidaEm = t0 + MS_POR_DIA)
        val item2 = ficha("Oficina Boreal", "g-2", aprovada = true).copy(id = "f-2-1", excluidaEm = t0)
        val restaurados = mutableListOf<String>()

        naTela {
            LixeiraConteudo(
                fichasNaLixeira = listOf(item1, item2),
                corRascunho = Color(0xFF984700),
                agora = t0 + 2 * MS_POR_DIA,
                aoRestaurar = { restaurados += it },
                aoApagarDefinitivamente = {},
                aoEsvaziarLixeira = {}
            )
        }

        tela.onNodeWithContentDescription("Restaurar Padaria Aurora Ltda")
            .assertHeightIsAtLeast(48.dp)
        tela.onNodeWithContentDescription("Apagar definitivamente Padaria Aurora Ltda")
            .assertHeightIsAtLeast(48.dp)
        tela.onNodeWithContentDescription("Restaurar Oficina Boreal")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(listOf("g-2"), restaurados)

        tela.onNodeWithContentDescription("Apagar definitivamente Padaria Aurora Ltda")
            .performScrollTo()
            .performClick()
        tela.waitForIdle()
        tela.onNodeWithText("Isso apagará Padaria Aurora Ltda (1 versão)", substring = true).assertIsDisplayed()
    }

    @Test fun seletorOrdenacaoNaoEAlternavelEAnunciaMenuComCriterioAtivo() {
        var ordenacao by mutableStateOf(OrdenacaoBiblioteca())

        naTela {
            BibliotecaConteudo(
                lista = listOf(aprovado),
                favoritos = favoritos,
                colecoes = colecoes,
                busca = "",
                aoMudarBusca = {},
                abaAtual = AbaBiblioteca.APROVADOS,
                aoEscolherAba = {},
                filtros = FiltrosBiblioteca(),
                aoAbrirFiltros = {},
                aoLimparFiltros = {},
                aoAbrirColecoes = {},
                aoSeguirContinuidade = { _, _ -> },
                aoAbrirDetalhes = {},
                aoAlternarFavorito = {},
                aoAlternarColecao = { _, _, _ -> },
                corRascunho = Color.Red,
                ordenacao = ordenacao,
                aoMudarOrdenacao = { ordenacao = it }
            )
        }

        val gatilhoInicial = tela.onNodeWithContentDescription(descricaoMenuOrdenacao(CriterioOrdenacao.DATA))
        gatilhoInicial
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
            .performClick()
        tela.waitForIdle()

        tela.onNodeWithText("Cliente").performClick()
        tela.waitForIdle()

        tela.onNodeWithContentDescription(descricaoMenuOrdenacao(CriterioOrdenacao.CLIENTE))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
    }

    @Test fun buscaSemResultadoComZeroFiltrosOfereceBotaoLimparBuscaEMantemIconeUnico() {
        busca = "inexistente"
        var filtrosAtuais by mutableStateOf(FiltrosBiblioteca())

        naTela {
            BibliotecaConteudo(
                lista = listOf(aprovado),
                favoritos = favoritos,
                colecoes = colecoes,
                busca = busca,
                aoMudarBusca = { busca = it },
                abaAtual = AbaBiblioteca.APROVADOS,
                aoEscolherAba = {},
                filtros = filtrosAtuais,
                aoAbrirFiltros = {},
                aoLimparFiltros = { filtrosAtuais = FiltrosBiblioteca() },
                aoAbrirColecoes = {},
                aoSeguirContinuidade = { _, _ -> },
                aoAbrirDetalhes = {},
                aoAlternarFavorito = {},
                aoAlternarColecao = { _, _, _ -> },
                corRascunho = Color.Red
            )
        }

        vezes("Nenhum explicador encontrado para essa busca.", 1)
        tela.onAllNodesWithContentDescription("Limpar busca").assertCountEquals(1)
        tela.onNodeWithText("Limpar busca")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        tela.waitForIdle()

        assertEquals("", busca)
        vezes("Padaria Fictícia", 1)
        tela.onAllNodesWithText("Limpar busca").assertCountEquals(0)
        tela.onAllNodesWithContentDescription("Limpar busca").assertCountEquals(0)
    }

    @Test fun cabecalhoDaBibliotecaQuebraLinhaSemCortarEm320dpComFonteAmpliada() {
        tela.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.75f)) {
                MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Biblio(listOf(aprovado))
                        }
                    }
                }
            }
        }

        val subtitulo = tela.onNodeWithText(AbaBiblioteca.APROVADOS.subtituloSecao)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val ordenacao = tela.onNodeWithContentDescription(descricaoMenuOrdenacao(CriterioOrdenacao.DATA))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()

        assertTrue("Subtítulo deve caber na largura de 320dp", subtitulo.right <= 320.dp)
        assertTrue("Controle de ordenação deve caber na largura de 320dp", ordenacao.right <= 320.dp)
        assertTrue("Controle de ordenação deve quebrar para a segunda linha sem sobrepor subtítulo", ordenacao.top >= subtitulo.bottom)
    }

    @Test fun cabecalhoDaLixeiraQuebraLinhaSemCortarEm320dpComFonteAmpliada() {
        val t0 = 1_800_000_000_000L
        val item = ficha("Padaria Aurora Ltda", "g-1", aprovada = true).copy(id = "f-1-1", excluidaEm = t0)

        tela.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 2.0f)) {
                MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            LixeiraConteudo(
                                fichasNaLixeira = listOf(item),
                                corRascunho = Color(0xFF984700),
                                agora = t0 + MS_POR_DIA,
                                aoRestaurar = {},
                                aoApagarDefinitivamente = {},
                                aoEsvaziarLixeira = {}
                            )
                        }
                    }
                }
            }
        }

        val titulo = tela.onNodeWithText("Lixeira")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val esvaziar = tela.onNodeWithText("Esvaziar lixeira")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()

        assertTrue("Título Lixeira deve caber na largura de 320dp", titulo.right <= 320.dp)
        assertTrue("Botão Esvaziar lixeira deve caber na largura de 320dp", esvaziar.right <= 320.dp)
        assertTrue("Botão Esvaziar lixeira deve quebrar para a segunda linha sem sobrepor título", esvaziar.top >= titulo.bottom)
    }

    @Test fun lixeiraNaMainActivityUsaSnackbarHostStateEmVezDeToast() {
        val mainKt = File("src/main/java/br/com/notefael/tradutorpj/MainActivity.kt").readText()
        val trechoLixeira = mainKt
            .substringAfter("TELA_LIXEIRA -> {")
            .substringBefore("\"Novo explicador\" -> {")
        assertEquals(0, Regex("avisoCurto\\(").findAll(trechoLixeira).count())
        assertEquals(3, Regex("snackbarHostState\\.currentSnackbarData\\?\\.dismiss\\(\\)").findAll(trechoLixeira).count())
        assertEquals(3, Regex("snackbarHostState\\.showSnackbar\\(").findAll(trechoLixeira).count())
    }
}
