package br.com.notefael.tradutorpj

import android.app.UiAutomation
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Rascunho em "Revisar": em paisagem o leitor continua visível, os controles alcançáveis e o valor explorado fica. */
@RunWith(AndroidJUnit4::class)
class RotacaoRevisarInstrumentadaTest {
    private val instrumentacao = InstrumentationRegistry.getInstrumentation()
    private val automacao get() = instrumentacao.uiAutomation
    private val bib by lazy { Biblioteca.doProcesso(instrumentacao.targetContext) }
    private val rascunho = Ficha(
        "rotacao-ficticia",
        "g-rotacao-ficticia",
        "Consórcio",
        "Cliente Rotação Fictício",
        1,
        JSONObject().put("valor", 200000).put("prazo", 246).put("taxa", 16).put("reserva", 2).put("lance", 20)
            .put("explicacao", "Cenário de teste.").put("risco", "Lance sem garantia.").put("fonte", "Exemplo fictício")
            .put("formula", "v*(1+i+r)/n").put("calculo", "Exemplo sintético").put("resultado", 959.35).toString()
    )
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun iniciar() {
        automacao.setRotation(UiAutomation.ROTATION_FREEZE_0)
        bib.dao.gravar(rascunho)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun encerrar() {
        scenario.close()
        bib.excluir(rascunho.grupo)
        automacao.setRotation(UiAutomation.ROTATION_UNFREEZE)
    }

    @Test fun paisagemMantemLeitorVisivelEControlesAlcancaveis() {
        // Com rascunho guardado o app pode abrir direto no Início, sem as boas-vindas.
        esperar("primeira tela") { achar("Continuar offline") != null || achar(rascunho.cliente) != null }
        if (achar(rascunho.cliente) == null) clicar("Continuar offline")
        clicar(rascunho.cliente)
        conferirTela()
        esperar("valor inicial") { js("String(d.valor)") == "\"200000\"" }
        js("var x=document.querySelector('[data-k=valor]');x.value=250000;x.dispatchEvent(new Event('input'))")
        esperar("valor gravado") { bib.dao.todas().any { it.grupo == rascunho.grupo && JSONObject(it.dados).optInt("valor") == 250000 } }

        automacao.setRotation(UiAutomation.ROTATION_FREEZE_90)
        conferirTela()
        esperar("valor preservado em paisagem") { js("String(d.valor)") == "\"250000\"" }

        automacao.setRotation(UiAutomation.ROTATION_FREEZE_0)
        conferirTela()
        esperar("valor preservado na volta") { js("String(d.valor)") == "\"250000\"" }
    }

    /** Leitor visível e cada controle alcançável, rolando se preciso. */
    private fun conferirTela() {
        instrumentacao.waitForIdleSync()
        Thread.sleep(1_500)
        var medida = "sem leitor"
        esperar("leitor visível", { medida }) {
            val tela = Rect().also { automacao.rootInActiveWindow?.getBoundsInScreen(it) }
            val leitor = leitor() ?: return@esperar false
            val area = Rect()
            var visivel = false
            instrumentacao.runOnMainSync { visivel = leitor.getGlobalVisibleRect(area) }
            medida = "leitor ${area.width()}x${area.height()} numa tela ${tela.width()}x${tela.height()}"
            // Retrato fica como está (leitor pequeno); em paisagem, ao lado dos controles, ele tem de ocupar metade da altura.
            visivel && area.height() >= if (tela.width() > tela.height()) tela.height() / 2 else 200
        }
        if (achar("Conferi esta revisão") != null) clicar("Conferi esta revisão")
        alcancar("Aprovar e salvar")
        // Ajuste e histórico ficam na aba Revisão; volta à Prévia para a próxima conferência.
        clicar("Revisão")
        for (texto in listOf("Ajustar pedido", "Histórico de revisões")) alcancar(texto)
        clicar("Prévia")
    }

    private fun nos(): Sequence<AccessibilityNodeInfo> = sequence {
        val fila = ArrayDeque<AccessibilityNodeInfo>()
        automacao.rootInActiveWindow?.let(fila::add)
        while (fila.isNotEmpty()) {
            val no = fila.removeFirst()
            // O documento tem os próprios rolos; só interessa a tela do app.
            if (no.className == "android.webkit.WebView") continue
            yield(no)
            for (i in 0 until no.childCount) no.getChild(i)?.let(fila::add)
        }
    }

    private fun achar(texto: String) = nos().firstOrNull { it.text?.toString() == texto && it.isVisibleToUser }

    private fun alcancar(texto: String): AccessibilityNodeInfo {
        repeat(3) { direcao ->
            repeat(8) {
                achar(texto)?.let { return it }
                val acao = if (direcao == 1) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                nos().filter { it.isScrollable }.forEach { it.performAction(acao) }
                Thread.sleep(400)
            }
        }
        fail("Controle inalcançável: $texto. Na tela: " + nos().mapNotNull { it.text?.toString() }.toList() + " raiz=" + automacao.rootInActiveWindow?.packageName)
        error(texto)
    }

    private fun clicar(texto: String) {
        var no: AccessibilityNodeInfo? = alcancar(texto)
        while (no != null && !no.isClickable) no = no.parent
        assertTrue("Sem clique em $texto", no?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        instrumentacao.waitForIdleSync()
    }

    private fun leitor(): WebViewIsolada? {
        fun procurar(v: View): WebViewIsolada? = v as? WebViewIsolada
            ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { procurar(g.getChildAt(it)) } }
        var achado: WebViewIsolada? = null
        scenario.onActivity { achado = procurar(it.window.decorView) }
        return achado
    }

    private fun js(script: String): String {
        val leitor = leitor() ?: return ""
        val pronto = CountDownLatch(1)
        val ref = AtomicReference("")
        instrumentacao.runOnMainSync {
            leitor.evaluateJavascript(script) {
                ref.set(it ?: "")
                pronto.countDown()
            }
        }
        pronto.await(5, TimeUnit.SECONDS)
        return ref.get()
    }

    private fun esperar(oque: String, detalhe: () -> String = { "" }, condicao: () -> Boolean) {
        val fim = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < fim) {
            if (condicao()) return
            Thread.sleep(300)
        }
        fail("Não aconteceu: $oque ${detalhe()}")
    }
}
