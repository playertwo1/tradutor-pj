package br.com.notefael.tradutorpj

import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProxyController
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CP-M04: WebRTC e preconnect escapam da CSP e de blockNetworkLoads. Os servidores ficam no próprio aparelho,
 * no IP da interface (WebRTC ignora loopback), e contam o que chega. Os documentos vão sem CSP, o pior caso.
 */
@RunWith(AndroidJUnit4::class)
class WebViewSemRedeInstrumentadaTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val leitores = mutableListOf<WebView>()
    private lateinit var tcp: ServerSocket
    private lateinit var udp: DatagramSocket
    private val conexoes = AtomicInteger()
    private val datagramas = AtomicInteger()
    private lateinit var ip: String

    @Before fun iniciar() {
        ip = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.first { it is Inet4Address }.hostAddress!!
        tcp = ServerSocket(0)
        udp = DatagramSocket(0)
        thread { runCatching { while (true) tcp.accept().also { conexoes.incrementAndGet() }.close() } }
        thread {
            runCatching {
                while (true) {
                    udp.receive(DatagramPacket(ByteArray(2048), 2048))
                    datagramas.incrementAndGet()
                }
            }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun encerrar() {
        naTela {
            leitores.forEach {
                (it.parent as? ViewGroup)?.removeView(it)
                if (it is WebViewIsolada) it.encerrar() else it.destroy()
            }
        }
        scenario.close()
        tcp.close()
        udp.close()
    }

    /** Cada quadro responde por postMessage o que enxerga; se achar o construtor, ainda tenta usar a rede. */
    private fun ataque() = """
        function ligar(C){var c=new C({iceServers:[{urls:'stun:$ip:${udp.localPort}'},
          {urls:'turn:$ip:${tcp.localPort}?transport=tcp',username:'u',credential:'c'}]});
          c.createDataChannel('x');c.createOffer().then(function(o){return c.setLocalDescription(o)});}
        function anotar(nome,t){if(d[nome]!=='function')d[nome]=t}
        function tentar(nome,janela){try{var C=janela().RTCPeerConnection;anotar(nome,typeof C);if(C)ligar(C);}catch(e){anotar(nome,'excecao:'+e.name)}}
    """

    /** Roda dentro do próprio quadro (srcdoc, data:), que não alcança o pai a não ser por postMessage. */
    private fun dentro(nome: String) = "<script>var C=window.RTCPeerConnection;parent.postMessage(['$nome',typeof C],'*');" +
        "if(C){var c=new C({iceServers:[{urls:'stun:$ip:${udp.localPort}'}]});c.createDataChannel('x');" +
        "c.createOffer().then(function(o){c.setLocalDescription(o)})}" +
        "var f=document.createElement('iframe');document.body.appendChild(f);var t;" +
        "try{t=typeof f.contentWindow.RTCPeerConnection}catch(e){t='excecao:'+e.name}" +
        "parent.postMessage(['neto_$nome',t],'*')<\\/script>"

    private fun documento() = """<!doctype html><html><head>
        <link rel="preconnect" href="http://$ip:${tcp.localPort}"></head><body>
        <script>var d={};${ataque()}
        onmessage=function(e){anotar(e.data[0],e.data[1])};</script>
        <iframe id="doParser"></iframe>
        <iframe srcdoc="${dentro("srcdocParser").replace("<\\/", "</").replace("\"", "&quot;")}"></iframe>
        <script>
        function quadro(attrs){var f=document.createElement('iframe');for(var k in attrs)f.setAttribute(k,attrs[k]);document.body.appendChild(f);return f}
        tentar('principal',function(){return window});
        tentar('parserSincrono',function(){return document.getElementById('doParser').contentWindow});
        tentar('criadoSincrono',function(){return quadro({}).contentWindow});
        tentar('indiceSincrono',function(){quadro({});return window[window.length-1]});
        tentar('aboutBlankSincrono',function(){return quadro({src:'about:blank'}).contentWindow});
        tentar('aninhadoSincrono',function(){var a=quadro({}).contentDocument;var f=a.createElement('iframe');a.body.appendChild(f);return f.contentWindow});
        tentar('innerHtmlSincrono',function(){var x=document.createElement('div');document.body.appendChild(x);x.innerHTML='<iframe></iframe>';return x.firstChild.contentWindow});
        tentar('objetoSincrono',function(){var o=document.createElement('object');o.data='about:blank';document.body.appendChild(o);return o.contentWindow||window[window.length-1]});
        tentar('documentWrite',function(){var q=quadro({}).contentDocument;q.open();q.write("<script>parent.tentar('documentWrite',function(){return window})<\/script>");q.close();return window[window.length-1]});
        var tarde=document.createElement('iframe');tarde.onload=function(){tentar('aboutBlankCarregado',function(){return tarde.contentWindow})};
        tarde.src='about:blank';document.body.appendChild(tarde);
        quadro({srcdoc:"${dentro("srcdocCriado")}"});
        quadro({src:"data:text/html,"+encodeURIComponent("<body>${dentro("dataUrl")}")});
        quadro({src:"javascript:parent.tentar('javascriptUrl',function(){return window});void 0"});
        setTimeout(function(){
          ['preconnect','dns-prefetch','prefetch','prerender','modulepreload'].forEach(function(rel){
            var l=document.createElement('link');l.rel=rel;l.href='http://$ip:${tcp.localPort}/'+rel;document.head.appendChild(l)});
          try{var l=quadro({}).contentDocument;var p=l.createElement('link');p.rel='preconnect';p.href='http://$ip:${tcp.localPort}/quadro';l.head.appendChild(p)}catch(e){}
          fetch('http://$ip:${tcp.localPort}/f').catch(function(){});
          try{new WebSocket('ws://$ip:${tcp.localPort}/ws')}catch(e){}
          d.fim=true;
        },300);
        </script></body></html>"""

    /** Controle: sem a proteção, a mesma página alcança os dois servidores; o zero do leitor não é teste cego. */
    @Test fun controleSemProtecaoGeraTrafego() {
        val limpo = CountDownLatch(1)
        naTela { ProxyController.getInstance().clearProxyOverride({ it.run() }) { limpo.countDown() } }
        assertTrue(limpo.await(5, TimeUnit.SECONDS))
        scenario.onActivity { tela ->
            val web = WebView(tela).also {
                it.settings.javaScriptEnabled = true
                leitores += it
            }
            tela.findViewById<ViewGroup>(android.R.id.content).addView(web, ViewGroup.LayoutParams(400, 400))
            web.loadDataWithBaseURL(null, documento(), "text/html", "UTF-8", null)
        }
        val fim = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < fim && (datagramas.get() == 0 || conexoes.get() == 0)) Thread.sleep(300)
        assertTrue("UDP STUN não chegou: o controle não mede nada", datagramas.get() > 0)
        assertTrue("TCP não chegou: o controle não mede nada", conexoes.get() > 0)
    }

    @Test fun nenhumQuadroAlcancaARedeNemPorWebRtcNemPorLink() {
        val leitor = leitorAnexado()
        val falha = AtomicReference<String?>()
        naTela { leitor.abrir(documento(), aoReceberSnapshot = {}, aoFalhar = { falha.set(it) }) }
        // Os que rodam script próprio têm de responder: sem o construtor, prova que o script entrou no quadro.
        val proprios = listOf("principal", "srcdocCriado", "srcdocParser")
        val alcancados = listOf(
            "parserSincrono", "criadoSincrono", "indiceSincrono", "aboutBlankSincrono",
            "aninhadoSincrono", "innerHtmlSincrono", "objetoSincrono", "documentWrite", "aboutBlankCarregado"
        )
        var d = JSONObject()
        val fim = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < fim &&
            falha.get() == null &&
            !(d.optBoolean("fim") && (proprios + alcancados).all(d::has))
        ) {
            Thread.sleep(500)
            d = snapshot(leitor)
        }
        assertEquals("falha: ${falha.get()}", true, d.optBoolean("fim"))
        Thread.sleep(8_000) // tempo para STUN, TURN e preconnect saírem, se fossem sair
        d = snapshot(leitor)
        val vistos = d.keys().asSequence().map { it to d.get(it).toString() }.toMap()
        assertEquals("quadros com RTCPeerConnection: $vistos", emptySet<String>(), vistos.filterValues { it == "function" }.keys)
        proprios.forEach { assertEquals("$it: $vistos", "undefined", vistos[it]) }
        alcancados.forEach { assertTrue("$it: $vistos", vistos[it] == "undefined" || vistos[it]?.startsWith("excecao:") == true) }
        assertEquals("datagramas UDP: $vistos", 0, datagramas.get())
        assertEquals("conexões TCP: $vistos", 0, conexoes.get())
    }

    /** O sandbox não pode quebrar os dois documentos que o app abre: o leitor de ficha e o do pacote visual. */
    @Test fun leitorDaFichaEPacoteVisualContinuamFuncionando() {
        val registro = JSONObject().put("valor", 200000).put("prazo", 246).put("taxa", 16).put("explicacao", "Fictício")
            .put("risco", "Fictício").put("fonte", "Fictício").put("formula", "v/n").put("calculo", "Fictício")
        val visual = JSONObject().put("html", "<p id=\"meu\"></p>").put("css", "p{color:#0d3b7a}")
            .put("js", "el('meu').textContent='pacote '+d.valor;")
        listOf(
            registro.toString() to ("resultado" to "R$"),
            JSONObject(registro.toString()).put("visual", visual).toString() to ("meu" to "pacote 200000")
        ).forEach { (dados, esperado) ->
            val (id, trecho) = esperado
            val leitor = leitorAnexado()
            val falha = AtomicReference<String?>()
            val pronto = CountDownLatch(1)
            val ficha = Ficha("f-ficticia", "g-ficticia", "Consórcio", "Cliente Fictício", 1, dados)
            naTela {
                leitor.abrir(htmlParaLeitor(ficha), aoReceberSnapshot = { pronto.countDown() }, aoFalhar = { falha.set(it) })
            }
            assertTrue("sem snapshot: ${falha.get()}", pronto.await(20, TimeUnit.SECONDS))
            val texto = AtomicReference("")
            val lido = CountDownLatch(1)
            naTela {
                leitor.evaluateJavascript("document.getElementById('$id').textContent") {
                    texto.set(it)
                    lido.countDown()
                }
            }
            assertTrue(lido.await(5, TimeUnit.SECONDS))
            assertTrue("$id: ${texto.get()}", texto.get().contains(trecho))
        }
    }

    private fun leitorAnexado(): WebViewIsolada {
        val ref = AtomicReference<WebViewIsolada>()
        scenario.onActivity { tela ->
            val leitor = WebViewIsolada(tela).also {
                leitores += it
                ref.set(it)
            }
            tela.findViewById<ViewGroup>(android.R.id.content).addView(leitor, ViewGroup.LayoutParams(400, 400))
        }
        return ref.get()
    }

    private fun naTela(bloco: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(bloco)

    private fun snapshot(leitor: WebViewIsolada): JSONObject {
        val pronto = CountDownLatch(1)
        val ref = AtomicReference("{}")
        naTela {
            leitor.capturar { raw ->
                if (raw != null && raw != "null") ref.set(JSONArray("[$raw]").getString(0))
                pronto.countDown()
            }
        }
        assertTrue(pronto.await(5, TimeUnit.SECONDS))
        return JSONObject(ref.get())
    }
}
