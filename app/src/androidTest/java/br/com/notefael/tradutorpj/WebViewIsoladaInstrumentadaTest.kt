package br.com.notefael.tradutorpj

import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Testes instrumentados reais de [WebViewIsolada] para o checkpoint CP-M04.
 * Usa apenas HTML fictício autocontido, sem rede externa, login ou alteração de dados do usuário.
 */
@RunWith(AndroidJUnit4::class)
class WebViewIsoladaInstrumentadaTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val leitoresAbertos = mutableListOf<WebViewIsolada>()

    @Before
    fun iniciarCena() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun encerrarCena() {
        val encerrarLatch = CountDownLatch(1)
        runCatching {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                leitoresAbertos.forEach { leitor ->
                    (leitor.parent as? ViewGroup)?.removeView(leitor)
                    runCatching { leitor.encerrar() }
                }
                leitoresAbertos.clear()
                encerrarLatch.countDown()
            }
        }
        encerrarLatch.await(3, TimeUnit.SECONDS)
        scenario.close()
    }

    @Test
    fun controleEGraficoLocalRespondemOfflineSemPonteNativa() {
        val primeiroSnapshot = CountDownLatch(1)
        val snapshotAtualizado = CountDownLatch(1)
        val ultimoJson = AtomicReference<String?>()
        val erro = AtomicReference<String?>()

        val leitor = criarLeitorAnexado()
        onMainThread {
            leitor.abrir(
                html = htmlGraficoFicticio(ficha = "FICTICIA-01", valorInicial = 200_000, prazoInicial = 120),
                aoReceberSnapshot = { raw ->
                    val json = decodificarSnapshot(raw) ?: return@abrir
                    ultimoJson.set(json)
                    val obj = JSONObject(json)
                    if (obj.optInt("valor") == 200_000) primeiroSnapshot.countDown()
                    if (obj.optInt("valor") == 300_000) snapshotAtualizado.countDown()
                },
                aoFalhar = { motivo -> erro.set(motivo) }
            )
        }

        assertTrue("Snapshot inicial não recebido", primeiroSnapshot.await(10, TimeUnit.SECONDS))
        assertNull("Não deveria falhar ao abrir HTML local: ${erro.get()}", erro.get())

        val domInicial = avaliarJs(leitor, "document.getElementById('grafico').textContent")
        assertTrue("Gráfico inicial deveria refletir 200000: $domInicial", domInicial.contains("200000"))

        val temPonteNativa = avaliarJs(leitor, "String(typeof window.Android)")
        assertEquals("\"undefined\"", temPonteNativa)

        onMainThread {
            leitor.aplicarEstado("""{"valor":300000,"prazo":150}""")
        }

        assertTrue("Snapshot após controle não recebido", snapshotAtualizado.await(10, TimeUnit.SECONDS))
        val capturado = capturarSync(leitor)
        assertNotNull("Captura deveria retornar estado válido", capturado)
        val objFinal = JSONObject(capturado!!)
        assertEquals(300_000, objFinal.getInt("valor"))
        assertEquals(150, objFinal.getInt("prazo"))
        assertEquals(2_000, objFinal.getInt("parcela"))

        val domAtualizado = avaliarJs(leitor, "document.getElementById('grafico').textContent")
        assertTrue("Gráfico local deveria atualizar offline: $domAtualizado", domAtualizado.contains("300000"))
        assertTrue("Gráfico local deveria refletir nova parcela: $domAtualizado", domAtualizado.contains("2000"))
        assertNull("Não deveria ocorrer falha durante interação local: ${erro.get()}", erro.get())
    }

    @Test
    fun recusaNavegacaoRedeEPermissoesSemTrafegoExterno() {
        val carregou = CountDownLatch(1)
        val erro = AtomicReference<String?>()
        val leitor = criarLeitorAnexado()

        val htmlSonda = """
            <!doctype html>
            <html><body>
            <script>
              var d = {
                ficha: "SONDA-SEGURANCA",
                fetchHttps: "pendente",
                fetchFile: "pendente",
                fetchContent: "pendente",
                windowOpen: "pendente",
                localStorageErro: "pendente"
              };
              try {
                window.localStorage.setItem("teste", "1");
                d.localStorageErro = "permitido";
              } catch (e) {
                d.localStorageErro = e.name || "bloqueado";
              }
              try {
                var w = window.open("https://example.invalid/");
                d.windowOpen = (w === null || w === undefined) ? "bloqueado" : "aberto";
              } catch (e) {
                d.windowOpen = "bloqueado";
              }
              function testarFetch(url, campo) {
                try {
                  fetch(url).then(function(r) { return r.text(); }).then(function(txt) {
                    d[campo] = txt.length === 0 ? "vazio" : "conteudo:" + txt.length;
                  }).catch(function() {
                    d[campo] = "recusado";
                  });
                } catch (e) {
                  d[campo] = "recusado";
                }
              }
              testarFetch("https://example.invalid/recurso.json", "fetchHttps");
              testarFetch("file:///data/local/tmp/proibido.txt", "fetchFile");
              testarFetch("content://br.com.notefael.tradutorpj/privado", "fetchContent");
            </script>
            </body></html>
        """.trimIndent()

        onMainThread {
            leitor.abrir(
                html = htmlSonda,
                aoReceberSnapshot = { raw ->
                    val json = decodificarSnapshot(raw) ?: return@abrir
                    val obj = JSONObject(json)
                    if (obj.optString("fetchHttps") != "pendente" &&
                        obj.optString("fetchFile") != "pendente" &&
                        obj.optString("fetchContent") != "pendente"
                    ) {
                        carregou.countDown()
                    }
                },
                aoFalhar = { motivo -> erro.set(motivo) }
            )
        }

        assertTrue("Sonda local deveria concluir sem travar", carregou.await(10, TimeUnit.SECONDS))
        assertNull("Sonda local não deveria falhar antes de navegação: ${erro.get()}", erro.get())

        val snapshot = JSONObject(capturarSync(leitor)!!)
        assertTrue("localStorage deve ser bloqueado", snapshot.getString("localStorageErro") != "permitido")
        assertEquals("bloqueado", snapshot.getString("windowOpen"))
        assertTrue(snapshot.getString("fetchHttps") in setOf("recusado", "vazio"))
        assertTrue(snapshot.getString("fetchFile") in setOf("recusado", "vazio"))
        assertTrue(snapshot.getString("fetchContent") in setOf("recusado", "vazio"))

        onMainThread {
            val s = leitor.settings
            assertTrue(s.blockNetworkLoads)
            assertFalse(s.allowFileAccess)
            assertFalse(s.allowContentAccess)
            assertFalse(s.domStorageEnabled)
            assertFalse(s.javaScriptCanOpenWindowsAutomatically)
            assertFalse(s.supportMultipleWindows())
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, s.mixedContentMode)
            assertEquals(WebSettings.LOAD_NO_CACHE, s.cacheMode)
            assertTrue(s.safeBrowsingEnabled)

            val client = leitor.webViewClient
            listOf(
                "https://example.invalid/",
                "http://127.0.0.1/",
                "file:///data/local/tmp/a.html",
                "content://br.com.notefael.tradutorpj/item",
                "intent://open/#Intent;scheme=https;end"
            ).forEach { url ->
                val req = requisicaoFicticia(url)
                assertTrue("shouldOverrideUrlLoading deveria recusar $url", client.shouldOverrideUrlLoading(leitor, req))
                val resp = client.shouldInterceptRequest(leitor, req)
                assertNotNull("shouldInterceptRequest deve interceptar $url", resp)
                assertEquals(0, resp!!.data.readBytes().size)
            }

            val chrome = leitor.webChromeClient!!
            val permissaoNegada = AtomicBoolean(false)
            val pedido = object : PermissionRequest() {
                override fun getOrigin(): Uri = Uri.parse("https://example.invalid")
                override fun getResources(): Array<String> = arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                override fun grant(resources: Array<String>) {
                    throw AssertionError("Permissão jamais deveria ser concedida")
                }
                override fun deny() {
                    permissaoNegada.set(true)
                }
            }
            chrome.onPermissionRequest(pedido)
            assertTrue("onPermissionRequest deve chamar deny()", permissaoNegada.get())

            val geoChamado = AtomicBoolean(false)
            chrome.onGeolocationPermissionsShowPrompt(
                "https://example.invalid",
                GeolocationPermissions.Callback { _, allow, retain ->
                    assertFalse(allow)
                    assertFalse(retain)
                    geoChamado.set(true)
                }
            )
            assertTrue("Geolocalização deve responder negando", geoChamado.get())
            assertFalse(chrome.onCreateWindow(leitor, false, true, Message()))

            client.onPageStarted(leitor, "https://example.invalid/externa", null)
        }

        assertEquals("Navegação externa bloqueada.", erro.get())
    }

    @Test
    fun limiteDeTamanhoERecuperacaoSemCrashPreservandoAprovado() {
        val falhaTamanho = CountDownLatch(1)
        val motivoTamanho = AtomicReference<String?>()
        val snapshotInesperado = AtomicBoolean(false)

        val leitorGrande = criarLeitorAnexado()
        val htmlExcedente = "<html><body><!-- " + "x".repeat(WEBVIEW_MAX_DOCUMENT_BYTES + 1024) + " --></body></html>"

        onMainThread {
            leitorGrande.abrir(
                html = htmlExcedente,
                aoReceberSnapshot = { snapshotInesperado.set(true) },
                aoFalhar = { motivo ->
                    motivoTamanho.set(motivo)
                    falhaTamanho.countDown()
                }
            )
        }

        assertTrue("Falha por limite de tamanho deveria ser entregue", falhaTamanho.await(5, TimeUnit.SECONDS))
        assertEquals("O explicador excede o limite local de 512 KiB.", motivoTamanho.get())
        assertFalse("Documento excedente não pode emitir snapshot", snapshotInesperado.get())
        assertNull("Captura após falha deve retornar null", capturarSync(leitorGrande))

        val aprovadoOriginal = """{"valor":200000,"prazo":120,"parcela":1667}"""
        val ultimoRascunhoEstavel = """{"valor":260000,"prazo":130,"parcela":2000}"""
        assertEquals(aprovadoOriginal, webViewDadosAposFalha(true, aprovadoOriginal, ultimoRascunhoEstavel))
        assertEquals(ultimoRascunhoEstavel, webViewDadosAposFalha(false, aprovadoOriginal, ultimoRascunhoEstavel))

        onMainThread {
            (leitorGrande.parent as? ViewGroup)?.removeView(leitorGrande)
            leitorGrande.encerrar()
        }

        val leitorRecuperado = criarLeitorAnexado()
        val recuperadoPronto = CountDownLatch(1)
        val falhaRender = CountDownLatch(1)
        val motivoRender = AtomicReference<String?>()

        onMainThread {
            leitorRecuperado.abrir(
                html = htmlGraficoFicticio(ficha = "RECUPERADA", valorInicial = 200_000, prazoInicial = 120),
                aoReceberSnapshot = { raw ->
                    val json = decodificarSnapshot(raw) ?: return@abrir
                    if (JSONObject(json).optInt("valor") == 260_000) recuperadoPronto.countDown()
                },
                aoFalhar = { motivo ->
                    motivoRender.set(motivo)
                    falhaRender.countDown()
                }
            )
            leitorRecuperado.aplicarEstado("""{"valor":260000,"prazo":130}""")
        }

        assertTrue("Novo leitor deveria recuperar último estado estável", recuperadoPronto.await(10, TimeUnit.SECONDS))

        val tratadoSemCrash = AtomicBoolean(false)
        onMainThread {
            val detail = object : RenderProcessGoneDetail() {
                override fun didCrash(): Boolean = true
                override fun rendererPriorityAtExit(): Int = 0
            }
            tratadoSemCrash.set(leitorRecuperado.webViewClient.onRenderProcessGone(leitorRecuperado, detail))
        }

        assertTrue("onRenderProcessGone deve retornar true para evitar crash", tratadoSemCrash.get())
        assertTrue("Falha do renderizador deve notificar tela", falhaRender.await(5, TimeUnit.SECONDS))
        assertEquals("O leitor foi reiniciado; o último rascunho estável foi preservado.", motivoRender.get())
    }

    @Test
    fun reaberturaEIsolamentoEntreFichasComHtmlFicticio() {
        val prontoA = CountDownLatch(1)
        val leitorA = criarLeitorAnexado()

        onMainThread {
            leitorA.abrir(
                html = htmlGraficoFicticio(ficha = "FICHA-A", valorInicial = 180_000, prazoInicial = 90) +
                    "<script>window.segredoFichaA = 'NAO-VAZAR'; window.name = 'ficha-a'; document.cookie = 'a=1';</script>",
                aoReceberSnapshot = { raw ->
                    val json = decodificarSnapshot(raw) ?: return@abrir
                    if (JSONObject(json).optString("ficha") == "FICHA-A") prontoA.countDown()
                },
                aoFalhar = {}
            )
        }
        assertTrue("Ficha A deveria carregar", prontoA.await(10, TimeUnit.SECONDS))

        onMainThread {
            (leitorA.parent as? ViewGroup)?.removeView(leitorA)
            leitorA.encerrar()
        }

        val prontoB = CountDownLatch(1)
        val leitorB = criarLeitorAnexado()
        onMainThread {
            leitorB.abrir(
                html = htmlGraficoFicticio(ficha = "FICHA-B", valorInicial = 420_000, prazoInicial = 140),
                aoReceberSnapshot = { raw ->
                    val json = decodificarSnapshot(raw) ?: return@abrir
                    if (JSONObject(json).optString("ficha") == "FICHA-B") prontoB.countDown()
                },
                aoFalhar = {}
            )
        }
        assertTrue("Ficha B deveria carregar após encerrar Ficha A", prontoB.await(10, TimeUnit.SECONDS))

        val snapB = JSONObject(capturarSync(leitorB)!!)
        assertEquals("FICHA-B", snapB.getString("ficha"))
        assertEquals(420_000, snapB.getInt("valor"))
        assertEquals("\"undefined\"", avaliarJs(leitorB, "String(typeof window.segredoFichaA)"))
        // Origem opaca (baseURL nulo): o Chromium nega o acesso e devolve null; vazio também vale. Nunca "a=1".
        val cookieB = avaliarJs(leitorB, "document.cookie")
        assertTrue("Cookie da Ficha A vazou: $cookieB", cookieB == "\"\"" || cookieB == "null")

        onMainThread {
            (leitorB.parent as? ViewGroup)?.removeView(leitorB)
            leitorB.encerrar()
        }

        val reaberturaA = CountDownLatch(1)
        val leitorReaberto = criarLeitorAnexado()
        onMainThread {
            leitorReaberto.abrir(
                html = htmlGraficoFicticio(ficha = "FICHA-A", valorInicial = 180_000, prazoInicial = 90),
                aoReceberSnapshot = { raw ->
                    val json = decodificarSnapshot(raw) ?: return@abrir
                    if (JSONObject(json).optInt("valor") == 210_000) reaberturaA.countDown()
                },
                aoFalhar = {}
            )
            leitorReaberto.aplicarEstado("""{"valor":210000,"prazo":100}""")
        }
        assertTrue("Reabertura da Ficha A deveria aplicar estado sem vazar Ficha B", reaberturaA.await(10, TimeUnit.SECONDS))
        val snapReaberto = JSONObject(capturarSync(leitorReaberto)!!)
        assertTrue(webViewJsonEquivalente("""{"ficha":"FICHA-A","valor":210000,"prazo":100,"parcela":2100}""", snapReaberto.toString()))
    }

    private fun criarLeitorAnexado(): WebViewIsolada {
        val ref = AtomicReference<WebViewIsolada>()
        scenario.onActivity { activity ->
            val leitor = WebViewIsolada(activity)
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            root.addView(leitor, ViewGroup.LayoutParams(400, 400))
            leitoresAbertos.add(leitor)
            ref.set(leitor)
        }
        return ref.get()
    }

    private fun onMainThread(bloco: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(bloco)
    }

    private fun capturarSync(leitor: WebViewIsolada): String? {
        val latch = CountDownLatch(1)
        val ref = AtomicReference<String?>()
        onMainThread {
            leitor.capturar { raw ->
                ref.set(decodificarSnapshot(raw))
                latch.countDown()
            }
        }
        assertTrue("Timeout aguardando capturar()", latch.await(5, TimeUnit.SECONDS))
        return ref.get()
    }

    private fun avaliarJs(leitor: WebViewIsolada, script: String): String {
        val latch = CountDownLatch(1)
        val ref = AtomicReference<String>("")
        onMainThread {
            leitor.evaluateJavascript(script) { resultado ->
                ref.set(resultado ?: "")
                latch.countDown()
            }
        }
        assertTrue("Timeout avaliando JS: $script", latch.await(5, TimeUnit.SECONDS))
        return ref.get()
    }

    private fun decodificarSnapshot(raw: String?): String? = runCatching {
        if (raw == null || raw == "null") null else JSONArray("[$raw]").getString(0)
    }.getOrNull()

    private fun requisicaoFicticia(url: String): WebResourceRequest = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame(): Boolean = true
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = false
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
    }

    private fun htmlGraficoFicticio(ficha: String, valorInicial: Int, prazoInicial: Int): String = """
        <!doctype html>
        <html>
        <head>
          <meta charset="utf-8">
          <style>
            @font-face { font-family: 'LocalFicticia'; src: local('sans-serif'); }
            body { font-family: 'LocalFicticia', sans-serif; }
          </style>
        </head>
        <body>
          <div id="campos">
            <label><span>Valor:</span><input type="range" data-k="valor" min="50000" max="500000" value="$valorInicial" oninput="d.valor=+this.value;atualizar(true)"></label>
            <label><span>Meses:</span><input type="range" data-k="prazo" min="12" max="240" value="$prazoInicial" oninput="d.prazo=+this.value;atualizar(true)"></label>
          </div>
          <div id="grafico"></div>
          <script>
            var d = { ficha: "$ficha", valor: $valorInicial, prazo: $prazoInicial, parcela: Math.round($valorInicial / $prazoInicial) };
            function atualizar() {
              d.parcela = Math.round(d.valor / d.prazo);
              document.getElementById('grafico').textContent = d.ficha + ':' + d.valor + '/' + d.prazo + '=' + d.parcela;
            }
            atualizar();
          </script>
        </body>
        </html>
    """.trimIndent()
}
