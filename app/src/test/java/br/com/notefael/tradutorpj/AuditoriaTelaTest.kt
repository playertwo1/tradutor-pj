package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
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

/** Testes de retenção em ViewModel, rotação e controles de PesquisaTela e AuditoriaTela. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class AuditoriaTelaTest {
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
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val hoje = LocalDate.of(2026, 12, 14)

    private val dados = JSONObject()
        .put("explicacao", "Explicação fictícia")
        .put("risco", "Risco fictício")
        .put("fonte", "BCB")
        .put("formula", "valor ÷ prazo")
        .put("calculo", "original")
        .put("valor", 10000)
        .put("prazo", 12)
        .put("taxa", 2)
        .put("reserva", 0)
        .put("lance", 0)
        .put("resultado", 945.6)
        .toString()

    private val ficha = Ficha(
        id = "f-aud",
        grupo = "g-aud",
        produto = "Capital de giro",
        cliente = "Padaria Aurora Fictícia",
        versao = 1,
        dados = dados,
        data = 1000L,
        aprovada = true
    )

    private fun respostaCritica() = RespostaRevisor(
        resumo = "Encontrou taxa divergente.",
        achados = listOf(
            AchadoAuditoria(
                id = "a1",
                gravidade = Gravidade.CRITICO,
                achado = "Taxa precisa de ajuste",
                justificativa = "Exemplo fictício",
                referencia = "Contrato fictício",
                diferenca = Mudanca("taxa", "2", "2.5")
            )
        )
    )

    private fun coordenadorComRevisor(revisor: Revisor): CoordenadorPesquisa {
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f-aud", "g-aud", 1, null, conteudoDe(registroPlano(dados)))) }
        val sgs = TransporteSgs { "[]" }
        return CoordenadorPesquisa(
            busca = BuscaSeriesSuportadas(sgs) { hoje },
            sgs = sgs,
            revisor = revisor,
            repositorio = repo,
            hoje = { hoje },
            revisorConectado = true,
            io = Dispatchers.IO
        )
    }

    @Test fun auditoriaBloqueiaGravarEMostraErroComLiveRegion() {
        val coordenador = coordenadorComRevisor(Revisor { _, _ -> respostaCritica() })
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AuditoriaTela(ficha, coordenador) {}
                }
            }
        }
        compose.onNodeWithText("Ver o que seria enviado").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Enviar ao revisor").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Enviar ao revisor").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Gravar cópia como rascunho novo (não aprovado)").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Gravar cópia como rascunho novo (não aprovado)").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Gravar fica bloqueado:", substring = true)
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test fun pedidoEmAndamentoSobreviveARotacaoECancelaAoFechar() {
        val iniciou = CountDownLatch(1)
        val liberar = CountDownLatch(1)
        val cancelado = AtomicBoolean(false)
        val coordenador = coordenadorComRevisor(
            Revisor { _, _ ->
                iniciou.countDown()
                try {
                    liberar.await(5, TimeUnit.SECONDS)
                } catch (e: InterruptedException) {
                    cancelado.set(true)
                    throw e
                }
                respostaCritica()
            }
        )
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f-aud", "g-aud", 1, null, conteudoDe(registroPlano(dados)))) }
        val cofre = Cofre(ApplicationProvider.getApplicationContext())
        fun montar() {
            compose.setContent {
                MaterialTheme {
                    AcessoPesquisaAuditoria(ficha, repo, cofre, coordenadorPersonalizado = coordenador) {}
                }
            }
        }
        montar()
        compose.onNodeWithText("Segunda opinião e auditoria").performClick()
        compose.onNodeWithText("Ver o que seria enviado").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Enviar ao revisor").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Enviar ao revisor").performScrollTo().performClick()
        assertTrue(iniciou.await(5, TimeUnit.SECONDS))

        // Recria a Activity (simula rotação): diálogo continua aberto e pedido não é cancelado.
        compose.activityRule.scenario.recreate()
        montar()
        compose.waitForIdle()
        assertFalse(cancelado.get())
        compose.onNodeWithText("Aguardando o revisor…").performScrollTo().assertIsNotEnabled()

        // Tocar em Fechar cancela explicitamente o pedido em andamento.
        compose.onNodeWithText("Fechar").performClick()
        compose.waitUntil(5_000) { cancelado.get() }
        assertTrue(cancelado.get())
    }

    @Test fun pesquisaMantemPerguntaEResultadoAposRecriacaoDaActivity() {
        val sgs = TransporteSgs {
            """[{"data":"02/01/2025","valor":"12.25"}]"""
        }
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f-aud", "g-aud", 1, null, conteudoDe(registroPlano(dados)))) }
        val cofre = Cofre(ApplicationProvider.getApplicationContext())
        val coordenador = CoordenadorPesquisa(
            busca = BuscaSeriesSuportadas(sgs) { hoje },
            sgs = sgs,
            revisor = SemAcesso.revisor,
            repositorio = repo,
            hoje = { hoje },
            revisorConectado = false,
            io = Dispatchers.Unconfined
        )
        fun montar() {
            compose.setContent {
                MaterialTheme {
                    AcessoPesquisaAuditoria(ficha, repo, cofre, coordenadorPersonalizado = coordenador) {}
                }
            }
        }
        montar()
        compose.onNodeWithText("Pesquisar fontes").performClick()
        compose.onNodeWithText("Pergunta para pesquisar").performTextInput("Selic em 2025")
        compose.onAllNodesWithText("Pesquisar fontes")[1].performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Selic (SGS 432)", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        compose.activityRule.scenario.recreate()
        montar()
        compose.waitForIdle()
        compose.onNodeWithText("Selic em 2025").assertExists()
        compose.onAllNodesWithText("Selic (SGS 432)", substring = true)[0].assertExists()
    }

    private fun respostaSugestaoBaixa() = RespostaRevisor(
        resumo = "Sugeriu ajustar o texto da explicação.",
        achados = listOf(
            AchadoAuditoria(
                id = "b1",
                gravidade = Gravidade.BAIXO,
                achado = "Explicação pode ficar mais clara",
                justificativa = "Exemplo fictício",
                referencia = "Revisão fictícia",
                diferenca = Mudanca("explicacao", "Explicação fictícia", "Explicação revisada fictícia")
            )
        )
    )

    @Test fun gravacaoEmAndamentoSobreviveARotacaoEEntregaUmaVezNaNovaActivity() {
        val coordenador = coordenadorComRevisor(Revisor { _, _ -> respostaSugestaoBaixa() })
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f-aud", "g-aud", 1, null, conteudoDe(registroPlano(dados)))) }
        val cofre = Cofre(ApplicationProvider.getApplicationContext())
        val iniciouPersistencia = AtomicBoolean(false)
        val liberarPersistencia = CompletableDeferred<Unit>()
        val persistidos = CopyOnWriteArrayList<Ficha>()
        val entreguesPrimeira = CopyOnWriteArrayList<Ficha>()
        val entreguesSegunda = CopyOnWriteArrayList<Ficha>()
        val instancia = AtomicInteger(0)

        fun montar() {
            val atual = instancia.incrementAndGet()
            compose.setContent {
                MaterialTheme {
                    AcessoPesquisaAuditoria(
                        ficha,
                        repo,
                        cofre,
                        coordenadorPersonalizado = coordenador,
                        persistirRascunho = { rascunho ->
                            iniciouPersistencia.set(true)
                            liberarPersistencia.await()
                            persistidos.add(rascunho)
                        }
                    ) { rascunho ->
                        if (atual == 1) entreguesPrimeira.add(rascunho) else entreguesSegunda.add(rascunho)
                    }
                }
            }
        }

        montar()
        compose.onNodeWithText("Segunda opinião e auditoria").performClick()
        compose.onNodeWithText("Ver o que seria enviado").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Enviar ao revisor").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Enviar ao revisor").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Aceitar sugestão").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Aceitar sugestão").performScrollTo().performClick()
        compose.onNodeWithText("Gravar cópia como rascunho novo (não aprovado)").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            iniciouPersistencia.get()
        }

        // Recria a Activity no meio da gravação e libera a persistência depois.
        compose.activityRule.scenario.recreate()
        montar()
        compose.waitForIdle()
        liberarPersistencia.complete(Unit)

        compose.waitUntil(5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithText("Rascunho novo gravado", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                entreguesSegunda.size == 1
        }
        assertEquals(1, persistidos.size)
        assertTrue(entreguesPrimeira.isEmpty())
        assertEquals(1, entreguesSegunda.size)
        assertEquals(persistidos.first().id, entreguesSegunda.first().id)
    }

    @Test fun gravacaoEmAndamentoConcluiAposFecharDialogoEEntregaNoPai() {
        val coordenador = coordenadorComRevisor(Revisor { _, _ -> respostaSugestaoBaixa() })
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f-aud", "g-aud", 1, null, conteudoDe(registroPlano(dados)))) }
        val cofre = Cofre(ApplicationProvider.getApplicationContext())
        val iniciouPersistencia = AtomicBoolean(false)
        val liberarPersistencia = CompletableDeferred<Unit>()
        val persistidos = CopyOnWriteArrayList<Ficha>()
        val entregues = CopyOnWriteArrayList<Ficha>()

        compose.setContent {
            MaterialTheme {
                AcessoPesquisaAuditoria(
                    ficha,
                    repo,
                    cofre,
                    coordenadorPersonalizado = coordenador,
                    persistirRascunho = { rascunho ->
                        iniciouPersistencia.set(true)
                        liberarPersistencia.await()
                        persistidos.add(rascunho)
                    }
                ) { rascunho ->
                    entregues.add(rascunho)
                }
            }
        }

        compose.onNodeWithText("Segunda opinião e auditoria").performClick()
        compose.onNodeWithText("Ver o que seria enviado").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Enviar ao revisor").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Enviar ao revisor").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Aceitar sugestão").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Aceitar sugestão").performScrollTo().performClick()
        compose.onNodeWithText("Gravar cópia como rascunho novo (não aprovado)").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            iniciouPersistencia.get()
        }

        // Fecha o diálogo no meio da persistência; o pai continua montado e deve receber o rascunho.
        compose.onNodeWithText("Fechar").performClick()
        compose.waitForIdle()
        liberarPersistencia.complete(Unit)

        compose.waitUntil(5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            entregues.size == 1
        }
        assertEquals(1, persistidos.size)
        assertEquals(1, entregues.size)
        assertEquals(persistidos.first().id, entregues.first().id)
    }

    @Test fun falhaAoPersistirMantemGravadaNulaEMostraFalhaAoEntregar() {
        val coordenador = coordenadorComRevisor(Revisor { _, _ -> respostaSugestaoBaixa() })
        val entregues = CopyOnWriteArrayList<Ficha>()

        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AuditoriaTela(
                        ficha,
                        coordenador,
                        persistirRascunho = { throw IllegalStateException("falha simulada no Room") }
                    ) { rascunho ->
                        entregues.add(rascunho)
                    }
                }
            }
        }

        compose.onNodeWithText("Ver o que seria enviado").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Enviar ao revisor").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Enviar ao revisor").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Aceitar sugestão").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Aceitar sugestão").performScrollTo().performClick()
        compose.onNodeWithText("Gravar cópia como rascunho novo (não aprovado)").performScrollTo().performClick()

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(
                "A revisão foi registrada, mas o rascunho não pôde ser salvo.",
                substring = true
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(
            "A revisão foi registrada, mas o rascunho não pôde ser salvo.",
            substring = true
        ).performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertTrue(compose.onAllNodesWithText("Rascunho novo gravado", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(entregues.isEmpty())
    }
}
