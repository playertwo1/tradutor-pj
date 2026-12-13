package br.com.notefael.tradutorpj

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.PermissionRequest
import android.webkit.SafeBrowsingResponse
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/** Limites explícitos para que um documento local não mantenha a tela presa indefinidamente. */
const val WEBVIEW_MAX_DOCUMENT_BYTES = 512 * 1024
const val WEBVIEW_LOAD_TIMEOUT_MS = 10_000L
const val WEBVIEW_SCRIPT_TIMEOUT_MS = 2_000L
const val WEBVIEW_SNAPSHOT_INTERVAL_MS = 1_000L

fun webViewDocumentoCabe(html: String): Boolean =
    html.toByteArray(StandardCharsets.UTF_8).size <= WEBVIEW_MAX_DOCUMENT_BYTES

/** O leitor é offline e autocontido: nenhum pedido de navegação ou recurso é necessário. */
fun webViewPermiteUrl(url: String): Boolean = false

/** Após falha do leitor, só um rascunho recebe o último snapshot validado. Um aprovado mantém exatamente os dados que já tinha. */
fun webViewDadosAposFalha(aprovada: Boolean, dadosDaFicha: String, ultimoEstavel: String): String =
    if (aprovada) dadosDaFicha else ultimoEstavel

/** JSON.stringify no JavaScript omite decimais terminados em zero; compare valores, não texto. */
fun webViewJsonEquivalente(primeiro: String, segundo: String): Boolean = runCatching {
    valoresJsonEquivalentes(JSONObject(primeiro), JSONObject(segundo))
}.getOrDefault(false)

private fun valoresJsonEquivalentes(primeiro: Any?, segundo: Any?): Boolean = when {
    primeiro is Number && segundo is Number -> primeiro.toDouble() == segundo.toDouble()
    primeiro is JSONObject && segundo is JSONObject -> {
        val chaves = primeiro.keys().asSequence().toSet()
        chaves == segundo.keys().asSequence().toSet() && chaves.all {
            valoresJsonEquivalentes(primeiro.get(it), segundo.get(it))
        }
    }
    primeiro is JSONArray && segundo is JSONArray ->
        primeiro.length() == segundo.length() && (0 until primeiro.length()).all {
            valoresJsonEquivalentes(primeiro.get(it), segundo.get(it))
        }
    else -> primeiro == segundo
}

class WebViewIsolada(context: Context) : WebView(context) {
    private val handler = Handler(Looper.getMainLooper())
    private var falhaEntregue = false
    private var carregada = false
    private var observando = false
    private var snapshotPendente = false
    private var estadoPedido: String? = null
    var aplicacaoEmCurso = false
        private set
    private val callbacksSnapshot = mutableListOf<(String?) -> Unit>()
    private var observador: ((String) -> Unit)? = null
    private var emFalha: ((String) -> Unit)? = null

    private val limiteCarga = Runnable { falhar("O explicador demorou para abrir.") }
    private val limiteScript = Runnable { falhar("O explicador excedeu o tempo de execução.") }
    private val observarEstado = object : Runnable {
        override fun run() {
            if (falhaEntregue || !carregada) return
            if (aplicacaoEmCurso) {
                handler.postDelayed(this, WEBVIEW_SNAPSHOT_INTERVAL_MS)
                return
            }
            capturar { raw ->
                raw?.let { observador?.invoke(it) }
                // Fora da janela o laço para; ao voltar, iniciarObservador abre um só.
                if (!falhaEntregue && observando) {
                    handler.removeCallbacks(this)
                    handler.postDelayed(this, WEBVIEW_SNAPSHOT_INTERVAL_MS)
                }
            }
        }
    }

    init {
        settings.apply {
            javaScriptEnabled = true // O HTML legado contém os controles e cálculos interativos.
            blockNetworkLoads = leitorBloqueiaRede()
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = false
            databaseEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
        }
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = false
        setRendererPriorityPolicy(RENDERER_PRIORITY_BOUND, true)
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message) = false
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: android.webkit.GeolocationPermissions.Callback) =
                callback.invoke(origin, false, false)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !webViewPermiteUrl(request.url.toString())

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                !webViewPermiteUrl(url)

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

            @Suppress("DEPRECATION")
            override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? =
                WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (carregada || (url != "about:blank" && !url.startsWith("data:text/html", ignoreCase = true))) falhar("Navegação externa bloqueada.")
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (falhaEntregue) return
                carregada = true
                handler.removeCallbacks(limiteCarga)
                if (estadoPedido != null) dispararEstado() else iniciarObservador()
            }

            override fun onSafeBrowsingHit(
                view: WebView,
                request: WebResourceRequest,
                threatType: Int,
                callback: SafeBrowsingResponse
            ) {
                callback.backToSafety(true)
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                falhar("O leitor foi reiniciado; o último rascunho estável foi preservado.")
                return true
            }
        }
    }

    fun abrir(html: String, aoReceberSnapshot: (String) -> Unit, aoFalhar: (String) -> Unit) {
        observador = aoReceberSnapshot
        emFalha = aoFalhar
        if (!webViewDocumentoCabe(html)) {
            falhar("O explicador excede o limite local de 512 KiB.")
            return
        }
        handler.postDelayed(limiteCarga, WEBVIEW_LOAD_TIMEOUT_MS)
        loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    /** Reaplica valores explorados sem recarregar o documento aprovado. */
    fun aplicarEstado(json: String) {
        estadoPedido = json
        if (carregada && !falhaEntregue) dispararEstado()
    }

    private fun iniciarObservador() {
        if (observando || falhaEntregue || !carregada) return
        observando = true
        handler.post(observarEstado)
    }

    private fun dispararEstado() {
        val json = estadoPedido ?: return
        aplicacaoEmCurso = true
        val fim = Runnable {
            aplicacaoEmCurso = false
            iniciarObservador()
        }
        try {
            evaluateJavascript(scriptAplicarEstado(json)) { handler.post(fim) }
        } catch (e: RuntimeException) {
            handler.post(fim)
        }
    }

    /** Leitura sem ponte JS nativa; cada pedido tem watchdog independente. */
    fun capturar(callback: (String?) -> Unit) {
        if (falhaEntregue) {
            callback(null)
            return
        }
        callbacksSnapshot += callback
        if (snapshotPendente) return
        snapshotPendente = true
        handler.postDelayed(limiteScript, WEBVIEW_SCRIPT_TIMEOUT_MS)
        evaluateJavascript("JSON.stringify(d)") { raw ->
            if (!snapshotPendente) return@evaluateJavascript
            snapshotPendente = false
            handler.removeCallbacks(limiteScript)
            val callbacks = callbacksSnapshot.toList()
            callbacksSnapshot.clear()
            callbacks.forEach { it(raw) }
        }
    }

    fun encerrar() {
        falhaEntregue = true
        carregada = false
        observando = false
        aplicacaoEmCurso = false
        estadoPedido = null
        handler.removeCallbacks(limiteCarga)
        handler.removeCallbacks(limiteScript)
        handler.removeCallbacks(observarEstado)
        val callbacks = callbacksSnapshot.toList()
        callbacksSnapshot.clear()
        snapshotPendente = false
        callbacks.forEach { it(null) }
        stopLoading()
        destroy()
    }

    private fun falhar(motivo: String) {
        if (falhaEntregue) return
        falhaEntregue = true
        carregada = false
        handler.removeCallbacks(limiteCarga)
        handler.removeCallbacks(limiteScript)
        handler.removeCallbacks(observarEstado)
        val callbacks = callbacksSnapshot.toList()
        callbacksSnapshot.clear()
        snapshotPendente = false
        callbacks.forEach { it(null) }
        // Interrompe a carga pendente; a tela solta o leitor (onRelease -> encerrar) ao mostrar a falha.
        runCatching { stopLoading() }
        emFalha?.invoke(motivo)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(limiteCarga)
        handler.removeCallbacks(limiteScript)
        handler.removeCallbacks(observarEstado)
        observando = false
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        iniciarObservador()
    }
}
