package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** M33.1: seção "Link público" e gravação como material. Leitor falso, dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class LinkPublicoTest {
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

    @get:Rule(order = 2)
    val pasta = TemporaryFolder()

    private val hoje = LocalDate.of(2026, 12, 23)
    private val sessao = SessaoConhecimento("atendimento-ficticio")

    private fun lido(texto: String = "Prazo: 12 meses\nTaxa de juros: 1% a.m.") = ResultadoLink.Lido(
        "https://exemplo.com.br/taxas",
        "exemplo.com.br",
        ClasseFonte.COMPLEMENTAR,
        hoje,
        null,
        texto
    )

    private fun montar(consulta: ConsultaDeLink, guardados: MutableList<ResultadoLink.Lido>) {
        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BlocoLinkPublico(consulta) {
                        guardados += it
                        "Guardada."
                    }
                }
            }
        }
    }

    private fun preencher(rotulo: String, valor: String) = tela.onNode(hasSetTextAction() and hasText(rotulo)).performTextInput(valor)

    private fun esperar(texto: String) = tela.waitUntil(10_000) {
        tela.onAllNodes(hasText(texto, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun semToqueNaoConsultaEToqueDuploFazUmaConsulta() {
        val consultas = AtomicInteger()
        val liberar = CountDownLatch(1)
        val consulta = ConsultaDeLink({
            LeitorDePagina { url ->
                consultas.incrementAndGet()
                liberar.await(10, TimeUnit.SECONDS)
                RespostaPagina(url.toString(), 200, "Prazo: 12 meses\nEnvie para fulano@exemplo.com.br")
            }
        })
        val guardados = mutableListOf<ResultadoLink.Lido>()
        montar(consulta, guardados)
        preencher("Endereço (https://…)", "https://exemplo.com.br/taxas")
        preencher("O que procurar (opcional)", "lance")
        tela.waitForIdle()
        assertEquals(0, consultas.get())

        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        tela.onNodeWithText("Ler página").assertIsNotEnabled().performClick()
        tela.onNodeWithText("Lendo a página…").assertExists()
        liberar.countDown()
        esperar("Origem: exemplo.com.br")

        assertEquals(1, consultas.get())
        tela.onNodeWithText("Não achei os termos na página.").assertExists()
        tela.onNodeWithText("Linha 2: Manda enviar conteúdo. Ignorado; nada foi executado.").assertExists()
        assertTrue(guardados.isEmpty())
        tela.onNodeWithText("Guardar como material").performScrollTo().performClick()
        assertEquals(1, guardados.size)
    }

    @Test fun buscaVaziaMostraPreviaImediataEFiltraLocalmenteSemNovaRequisicao() {
        val consultas = AtomicInteger()
        val textoPagina = "O consórcio reúne participantes em grupo fechado.\nTaxa de administração de 15% ao longo do prazo.\nLance embutido reduz o crédito disponível."
        val consulta = ConsultaDeLink(
            novoLeitor = {
                LeitorDePagina { url ->
                    consultas.incrementAndGet()
                    RespostaPagina(url.toString(), 200, textoPagina)
                }
            },
            dispatcherFiltro = Dispatchers.Unconfined,
            atrasoFiltroMs = 0L
        )
        montar(consulta, mutableListOf())
        preencher("Endereço (https://…)", "https://exemplo.com.br/consorcio")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        esperar("Prévia da página: O consórcio reúne participantes em grupo fechado.")

        assertEquals(1, consultas.get())
        tela.onNode(hasText("leia de novo", substring = true)).assertDoesNotExist()

        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("lance embutido")
        tela.waitForIdle()
        assertEquals(1, consultas.get())
        tela.onNode(hasText("Linha 3: “Lance embutido reduz o crédito disponível.”")).assertExists()

        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("taxa")
        tela.waitForIdle()
        assertEquals(1, consultas.get())
        tela.onNode(hasText("Linha 2: “Taxa de administração de 15% ao longo do prazo.”")).assertExists()

        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("")
        tela.waitForIdle()
        assertEquals(1, consultas.get())
        tela.onNode(hasText("Prévia da página: O consórcio reúne participantes em grupo fechado.", substring = true)).assertExists()
    }

    @Test fun cancelarDuranteLeituraParaARequisicaoEReabilitaLerPagina() {
        val liberado = CountDownLatch(1)
        val fechou = AtomicInteger()
        val consulta = ConsultaDeLink({
            object : LeitorDePagina, java.io.Closeable {
                override fun ler(url: java.net.URI): RespostaPagina {
                    liberado.await(10, TimeUnit.SECONDS)
                    throw java.io.IOException("cancelado")
                }

                override fun close() {
                    fechou.incrementAndGet()
                    liberado.countDown()
                }
            }
        })
        montar(consulta, mutableListOf())
        preencher("Endereço (https://…)", "https://exemplo.com.br/lento")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        tela.onNodeWithText("Lendo a página…").assertExists()
        tela.onNodeWithText("Ler página").assertIsNotEnabled()
        tela.onNodeWithText("Cancelar").performScrollTo().performClick()
        tela.waitForIdle()

        assertFalse(consulta.carregando)
        assertTrue(fechou.get() >= 1)
        tela.onNodeWithText("Lendo a página…").assertDoesNotExist()
        tela.onNodeWithText("Ler página").assertIsEnabled()
        tela.onNode(hasText("A página não foi lida.", substring = true)).assertDoesNotExist()
    }

    @Test fun falhaOuRecusaNaoViraMaterial() {
        val consulta = ConsultaDeLink({ LeitorDePagina { RespostaPagina(it.toString(), 404, "Prazo: 1 mês") } })
        val guardados = mutableListOf<ResultadoLink.Lido>()
        montar(consulta, guardados)
        preencher("Endereço (https://…)", "https://exemplo.com.br/sumiu")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        esperar("A página não foi lida.")
        tela.onNodeWithText("A página devolveu erro. A página não foi lida.").assertExists()
        tela.onNodeWithText("Guardar como material").assertDoesNotExist()
        assertTrue(guardados.isEmpty())
    }

    @Test fun paginaComPoucoTextoAvisaQuePodeNaoTerSidoLidaInteira() {
        val aviso = "Veio pouco texto. A página pode montar o conteúdo só no navegador, e isso o app não lê."
        var texto = "Banco fictício"
        montar(ConsultaDeLink({ LeitorDePagina { RespostaPagina(it.toString(), 200, texto) } }), mutableListOf())
        preencher("Endereço (https://…)", "https://exemplo.com.br/taxas")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        esperar("Origem: exemplo.com.br")
        tela.onNodeWithText(aviso).assertExists()

        texto = "Prazo: 12 meses. ".repeat(40)
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        tela.waitUntil(10_000) { tela.onAllNodes(hasText(aviso)).fetchSemanticsNodes().isEmpty() }
        esperar("Origem: exemplo.com.br")
        tela.onNodeWithText(aviso).assertDoesNotExist()
    }

    @Test fun recusaMostraOMotivo() {
        montar(ConsultaDeLink({ LeitorDePagina { error("não deveria consultar") } }), mutableListOf())
        preencher("Endereço (https://…)", "http://exemplo.com.br")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        esperar("Só links https são aceitos. A página não foi lida.")
        tela.onNodeWithText("Guardar como material").assertDoesNotExist()
    }

    @Test fun duasChamadasSeguidasAbremUmLeitorECancelarSoltaOBotao() = runBlocking {
        var leitores = 0
        val consulta = ConsultaDeLink({
            leitores++
            LeitorDePagina { RespostaPagina(it.toString(), 200, "x") }
        }, Dispatchers.Unconfined)
        consulta.ler(this, "   ", "", hoje)
        assertEquals(0, leitores)
        consulta.ler(this, "https://exemplo.com.br", "", hoje)
        consulta.ler(this, "https://exemplo.com.br", "", hoje)
        assertEquals(1, leitores)
        assertTrue(consulta.carregando)
        consulta.cancelar()
        assertFalse(consulta.carregando)
        assertNull(consulta.leitura)
    }

    @Test fun cancelarENovaConsultaAntesDaPrimeiraTerminarNaoLimpaEstadoAtivo() = runBlocking {
        val primeiraIniciou = CountDownLatch(1)
        val liberarPrimeira = CountDownLatch(1)
        val primeiraRetornou = CountDownLatch(1)
        val segundaIniciou = CountDownLatch(1)
        val liberarSegunda = CountDownLatch(1)
        val leitores = AtomicInteger()

        val consulta = ConsultaDeLink({
            val numero = leitores.incrementAndGet()
            LeitorDePagina { url ->
                if (numero == 1) {
                    primeiraIniciou.countDown()
                    liberarPrimeira.await(10, TimeUnit.SECONDS)
                    primeiraRetornou.countDown()
                    RespostaPagina(url.toString(), 200, "Prazo: 12 meses")
                } else {
                    segundaIniciou.countDown()
                    liberarSegunda.await(10, TimeUnit.SECONDS)
                    RespostaPagina(url.toString(), 200, "Prazo: 24 meses")
                }
            }
        }, Dispatchers.IO)

        consulta.ler(this, "https://exemplo.com.br/primeira", "", hoje)
        withTimeout(5_000) { while (primeiraIniciou.count > 0) delay(5) }
        assertTrue(consulta.carregando)

        consulta.cancelar()
        assertFalse(consulta.carregando)

        consulta.ler(this, "https://exemplo.com.br/segunda", "", hoje)
        withTimeout(5_000) { while (segundaIniciou.count > 0) delay(5) }
        assertTrue(consulta.carregando)

        // Libera a primeira requisição já cancelada e deixa seu bloco finally rodar na fila principal.
        liberarPrimeira.countDown()
        withTimeout(5_000) { while (primeiraRetornou.count > 0) delay(5) }
        delay(50)

        assertTrue(consulta.carregando)
        assertNull(consulta.leitura)
        // Toque duplicado continua bloqueado enquanto a segunda requisição está em andamento.
        consulta.ler(this, "https://exemplo.com.br/terceira", "", hoje)
        assertEquals(2, leitores.get())

        liberarSegunda.countDown()
        withTimeout(5_000) {
            while (consulta.carregando) delay(10)
        }

        val lido = consulta.leitura?.resultado as ResultadoLink.Lido
        assertEquals("https://exemplo.com.br/segunda", lido.url)
        assertEquals("Prazo: 24 meses", lido.texto)
    }

    @Test fun palavrasCurtasNaoCasamComTudo() {
        assertEquals(listOf("prazo", "carência"), termosProcurados("o prazo de carência"))
        assertEquals(listOf("tr"), termosProcurados("tr"))
        assertTrue(termosProcurados("  ,; ").isEmpty())
    }

    @Test fun paginaGuardadaTemEnderecoFinalEDataEContinuaLegivelNoFormatoAtual() {
        val r = guardarLink(BaseConhecimento(), sessao, lido()) as GuardaAnexo.Guardado
        val m = r.base.materiais(sessao).single()
        assertEquals("https://exemplo.com.br/taxas · consultado em 23/12/2026", m.origem)
        assertEquals("exemplo.com.br/taxas", m.titulo)
        assertEquals(lido().texto, m.texto)
        assertEquals(m, BaseConhecimento.deJson(r.base.paraJson()).materiais(sessao).single())
        assertTrue(guardarLink(r.base, sessao, lido()) is GuardaAnexo.Recusado)
    }

    @Test fun textoAcimaDoLimiteNaoEGuardadoNemCortado() {
        val limite = LimitesAnexo().textoMaximo
        assertTrue(guardarLink(BaseConhecimento(), sessao, lido("a".repeat(limite))) is GuardaAnexo.Guardado)
        val r = guardarLink(BaseConhecimento(), sessao, lido("a".repeat(limite + 1))) as GuardaAnexo.Recusado
        assertEquals("O texto da página passa de 200.000 caracteres e não foi guardado. Nada foi cortado.", r.mensagem)
    }

    @Test fun estadoGravaAPaginaSemIncluirNadaNoPedido() {
        val repositorio = RepositorioMateriais(pasta.root)
        val estado = MateriaisAtendimentoEstado(repositorio, sessao.atendimentoId)
        estado.aplicar(estado.carregarDoDisco())
        assertEquals("Página guardada na base deste atendimento.", estado.guardarLink(lido()))
        assertTrue(estado.incluidos.isEmpty())
        assertTrue(estado.trechos.isEmpty())
        val trecho = estado.base.consultar(estado.sessao, "juros", hoje).trechos.single()
        assertTrue(trecho.citacao().contains("https://exemplo.com.br/taxas · consultado em 23/12/2026"))
        estado.salvarAgora()
        assertEquals(estado.base.materiais(estado.sessao), repositorio.carregar(sessao.atendimentoId).base.materiais(sessao))
    }

    @Test fun cancelarEIniciarNovaLeituraAntesDaPrimeiraTerminarMantemCarregandoEResultadoNovo() = runBlocking {
        val liberarPrimeira = CountDownLatch(1)
        val liberarSegunda = CountDownLatch(1)
        val chamadas = AtomicInteger(0)
        val consulta = ConsultaDeLink(
            novoLeitor = {
                val n = chamadas.incrementAndGet()
                LeitorDePagina { url ->
                    if (n == 1) {
                        liberarPrimeira.await(5, TimeUnit.SECONDS)
                        RespostaPagina(url.toString(), 200, "Resposta antiga")
                    } else {
                        liberarSegunda.await(5, TimeUnit.SECONDS)
                        RespostaPagina(url.toString(), 200, "Resposta nova valida com taxa 1,5%.")
                    }
                }
            },
            emSegundoPlano = kotlinx.coroutines.Dispatchers.IO
        )

        consulta.ler(this, "https://exemplo.com.br/primeira", "", hoje)
        assertTrue(consulta.carregando)
        consulta.cancelar()
        assertFalse(consulta.carregando)

        consulta.ler(this, "https://exemplo.com.br/segunda", "", hoje)
        assertTrue(consulta.carregando)

        // Libera a primeira coroutine para desenrolar seu finally enquanto a segunda ainda está ativa
        liberarPrimeira.countDown()
        kotlinx.coroutines.delay(50)
        assertTrue(consulta.carregando)
        assertNull(consulta.leitura)

        liberarSegunda.countDown()
        val limite = System.currentTimeMillis() + 5_000
        while (consulta.carregando && System.currentTimeMillis() < limite) {
            kotlinx.coroutines.delay(10)
        }
        assertFalse(consulta.carregando)
        val lido = consulta.leitura?.resultado as? ResultadoLink.Lido
        assertTrue(lido != null && lido.texto.contains("Resposta nova"))
    }

    @Test fun digitacaoRapidaNoFiltroAguardaDebounceELimparRestauraPreviaImediatamente() {
        val textoPagina = "O consórcio reúne participantes em grupo fechado.\nTaxa de administração de 15% ao longo do prazo.\nLance embutido reduz o crédito disponível."
        val consulta = ConsultaDeLink(
            novoLeitor = {
                LeitorDePagina { url -> RespostaPagina(url.toString(), 200, textoPagina) }
            },
            dispatcherFiltro = Dispatchers.Unconfined,
            atrasoFiltroMs = 200L
        )
        montar(consulta, mutableListOf())
        preencher("Endereço (https://…)", "https://exemplo.com.br/consorcio")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        esperar("Prévia da página: O consórcio reúne participantes em grupo fechado.")

        tela.mainClock.autoAdvance = false
        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("taxa")
        tela.mainClock.advanceTimeBy(50L)
        tela.onNode(hasText("Linha 2: “Taxa de administração de 15% ao longo do prazo.”")).assertDoesNotExist()

        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("lance embutido")
        tela.mainClock.advanceTimeBy(100L)
        tela.onNode(hasText("Linha 2: “Taxa de administração de 15% ao longo do prazo.”")).assertDoesNotExist()
        tela.onNode(hasText("Linha 3: “Lance embutido reduz o crédito disponível.”")).assertDoesNotExist()

        tela.mainClock.advanceTimeBy(150L)
        tela.waitForIdle()
        tela.onNode(hasText("Linha 2: “Taxa de administração de 15% ao longo do prazo.”")).assertDoesNotExist()
        tela.onNode(hasText("Linha 3: “Lance embutido reduz o crédito disponível.”")).assertExists()

        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("")
        tela.mainClock.advanceTimeByFrame()
        tela.onNode(hasText("Linha 3: “Lance embutido reduz o crédito disponível.”")).assertDoesNotExist()
        tela.onNode(hasText("Prévia da página: O consórcio reúne participantes em grupo fechado.", substring = true)).assertExists()
    }

    @Test fun termoDigitadoDuranteCarregamentoEAplicadoQuandoLeituraTermina() {
        val liberar = CountDownLatch(1)
        val textoPagina = "Apresentação inicial.\nTaxa de administração de 15% ao longo do prazo.\nLance embutido reduz o crédito."
        val consulta = ConsultaDeLink(
            novoLeitor = {
                LeitorDePagina { url ->
                    liberar.await(10, TimeUnit.SECONDS)
                    RespostaPagina(url.toString(), 200, textoPagina)
                }
            },
            dispatcherFiltro = Dispatchers.Unconfined,
            atrasoFiltroMs = 0L
        )
        montar(consulta, mutableListOf())
        preencher("Endereço (https://…)", "https://exemplo.com.br/consorcio")
        tela.onNodeWithText("Ler página").performScrollTo().performClick()
        tela.onNodeWithText("Lendo a página…").assertExists()

        tela.onNode(hasSetTextAction() and hasText("O que procurar (opcional)"))
            .performScrollTo()
            .performTextReplacement("lance embutido")
        liberar.countDown()

        esperar("Linha 3: “Lance embutido reduz o crédito.”")
        tela.onNode(hasText("Linha 3: “Lance embutido reduz o crédito.”")).assertExists()
    }
}
