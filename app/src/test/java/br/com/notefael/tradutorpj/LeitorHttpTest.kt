package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.CookieHandler
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import javax.net.ssl.SSLSocketFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sem internet: conexão e DNS são falsos; o único socket real é local (127.0.0.1). */
class LeitorHttpTest {
    private val hoje = LocalDate.of(2026, 12, 23)
    private val inicio = "https://exemplo.com.br/oferta"
    private val publico = InetAddress.getByName("93.184.216.34")

    private class Resposta(
        val status: Int = 200,
        val corpo: ByteArray = "<p>Prazo: 12 meses</p>".toByteArray(),
        val cabecalhos: Map<String, String> = emptyMap(),
        val tipo: String? = "text/html; charset=utf-8"
    )

    private class Falsa(url: URL, private val r: Resposta) : HttpURLConnection(url) {
        val enviados = HashMap<String, String>()
        var leuCorpo = false
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun setRequestProperty(key: String, value: String) {
            enviados[key] = value
        }
        override fun getResponseCode() = r.status
        override fun getHeaderField(name: String): String? = r.cabecalhos[name]
        override fun getContentType() = r.tipo
        override fun getContentEncoding(): String? = r.cabecalhos["Content-Encoding"]
        override fun getInputStream(): InputStream {
            leuCorpo = true
            return ByteArrayInputStream(r.corpo)
        }
    }

    private val abertas = mutableListOf<Falsa>()

    private fun leitor(
        ips: Map<String, List<String>> = emptyMap(),
        responder: (URL) -> Resposta = { Resposta() }
    ) = LeitorHttp(
        resolver = { host -> ips[host]?.map { InetAddress.getByName(it) } ?: listOf(publico) },
        abrir = { url -> Falsa(url, responder(url)).also { abertas += it } }
    )

    private fun consultar(l: LeitorDePagina, url: String = inicio, vararg termos: String) = consultarLink(url, termos.toList(), hoje, l)

    private fun falhaDe(l: LeitorDePagina): FalhaLink = (consultar(l) as ResultadoLink.Inacessivel).falha

    private fun texto(r: Resposta) = (consultar(leitor { r }) as ResultadoLink.Lido).texto

    private fun redireciona(para: String) = Resposta(302, cabecalhos = mapOf("Location" to para))

    private fun gzip(dados: ByteArray): ByteArray = ByteArrayOutputStream().also { s -> GZIPOutputStream(s).use { it.write(dados) } }.toByteArray()

    // ---- SSRF ----

    @Test fun enderecosNaoPublicosSaoRecusados() {
        listOf(
            "127.0.0.1", "127.200.3.4", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254",
            "0.0.0.0", "0.1.2.3", "100.64.0.1", "100.127.255.254", "224.0.0.1", "240.0.0.1", "255.255.255.255",
            "192.0.0.8", "198.18.0.1",
            "::", "::1", "fe80::1", "fec0::1", "fc00::1", "fd12:3456::1", "ff02::1",
            "::ffff:10.0.0.1", "::ffff:127.0.0.1", "::10.0.0.1", "64:ff9b::a00:1", "64:ff9b::7f00:1", "64:ff9b:1::1",
            "2002:a00:1::1", "2002:c0a8:101::1", "2001:0:1::1", "2001:db8::1", "100::1"
        ).forEach { assertFalse(it, enderecoPublico(InetAddress.getByName(it))) }
        listOf(
            "93.184.216.34", "8.8.8.8", "100.63.255.255", "100.128.0.1", "172.15.0.1", "172.32.0.1", "192.169.0.1",
            "2606:4700::1111", "64:ff9b::808:808", "2002:808:808::1", "::ffff:8.8.8.8"
        ).forEach { assertTrue(it, enderecoPublico(InetAddress.getByName(it))) }
    }

    @Test fun nomeQueResolveParaEnderecoPrivadoNaoConecta() {
        listOf(listOf("192.168.0.10"), listOf("93.184.216.34", "127.0.0.1"), listOf("::1"), listOf("fd00::5")).forEach { ips ->
            assertEquals(ips.toString(), FalhaLink.NAO_PUBLICO, falhaDe(leitor(mapOf("exemplo.com.br" to ips))))
        }
        assertTrue(abertas.isEmpty())
    }

    @Test fun nomeSemEnderecoNaoConecta() {
        assertEquals(FalhaLink.SEM_RESPOSTA, falhaDe(leitor(mapOf("exemplo.com.br" to emptyList()))))
        assertTrue(abertas.isEmpty())
    }

    @Test fun hostLocalComPontoFinalTambemERecusado() {
        listOf("https://localhost./p", "https://servidor.local./p").forEach {
            assertEquals(it, ResultadoLink.Recusado(RecusaLink.NAO_PUBLICO), consultar(leitor(), it))
        }
        // O Java nem reconhece um nome aqui: também não consulta.
        assertTrue(consultar(leitor(), "https://127.0.0.1./p") is ResultadoLink.Recusado)
        assertTrue(abertas.isEmpty())
    }

    @Test fun conexaoQueCaiEmIpPrivadoParaAntesDoTls() {
        fun soquete(ip: String) = object : Socket() {
            override fun getInetAddress(): InetAddress = InetAddress.getByName(ip)
        }
        var entregues = 0
        val padrao = object : SSLSocketFactory() {
            override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
                entregues++
                assertEquals("exemplo.com.br", host) // o nome segue para o SNI e a conferência do certificado
                return s
            }
            override fun createSocket(host: String, port: Int): Socket = error("sem uso")
            override fun createSocket(h: String, p: Int, l: InetAddress, lp: Int): Socket = error("sem uso")
            override fun createSocket(host: InetAddress, port: Int): Socket = error("sem uso")
            override fun createSocket(a: InetAddress, p: Int, l: InetAddress, lp: Int): Socket = error("sem uso")
            override fun getDefaultCipherSuites() = emptyArray<String>()
            override fun getSupportedCipherSuites() = emptyArray<String>()
        }
        val guarda = SoEnderecoPublico(padrao)
        guarda.createSocket(soquete("93.184.216.34"), "exemplo.com.br", 443, true)
        val privado = soquete("10.0.0.7")
        assertThrows(PaginaRecusada::class.java) { guarda.createSocket(privado, "exemplo.com.br", 443, true) }
        assertTrue(privado.isClosed)
        assertEquals(1, entregues)
        assertThrows(java.io.IOException::class.java) { guarda.createSocket("exemplo.com.br", 443) }
    }

    /** DNS rebinding com a pilha HTTPS de verdade: o nome passa na checagem e a conexão cai no próprio aparelho. */
    @Test fun rebindingNaoEnviaNemOTlsAoEnderecoLocal() {
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { servidor ->
            servidor.soTimeout = 10_000
            val recebido = executor.submit<Int> {
                servidor.accept().use {
                    it.soTimeout = 10_000
                    it.getInputStream().read()
                }
            }
            val l = LeitorHttp(
                resolver = { listOf(publico) },
                abrir = { URL("https://127.0.0.1:${servidor.localPort}/").openConnection(Proxy.NO_PROXY) as HttpURLConnection }
            )
            assertEquals(FalhaLink.NAO_PUBLICO, falhaDe(l))
            assertEquals(-1, recebido.get(10, TimeUnit.SECONDS)) // nenhum byte chegou
        }
        executor.shutdown()
    }

    // ---- Redirecionamentos ----

    @Test fun redirecionamentoRecusadoNaoEConectado() {
        val casos = mapOf(
            "http://exemplo.com.br/x" to FalhaLink.REDIRECIONAMENTO,
            "https://localhost/x" to FalhaLink.REDIRECIONAMENTO,
            "https://192.168.0.1/x" to FalhaLink.REDIRECIONAMENTO,
            "https://ana:segredo@exemplo.com.br/x" to FalhaLink.REDIRECIONAMENTO,
            "https://exemplo.com.br/x?token=abc" to FalhaLink.REDIRECIONAMENTO,
            "/login?volta=1" to FalhaLink.EXIGE_ACESSO,
            "https://interno.exemplo.com.br/x" to FalhaLink.NAO_PUBLICO
        )
        casos.forEach { (destino, falha) ->
            abertas.clear()
            val l = leitor(mapOf("interno.exemplo.com.br" to listOf("10.0.0.1"))) { redireciona(destino) }
            assertEquals(destino, falha, falhaDe(l))
            assertEquals(destino, 1, abertas.size)
        }
    }

    @Test fun redirecionamentoPublicoESeguidoERevalidado() {
        val l = leitor { url -> if (url.path == "/oferta") redireciona("nova") else Resposta() }
        val r = consultar(l) as ResultadoLink.Lido
        assertEquals("https://exemplo.com.br/nova", r.url)
        assertEquals("Prazo: 12 meses", r.texto)
        assertEquals(2, abertas.size)
        assertTrue(abertas.none { "Referer" in it.enviados })
    }

    @Test fun lacoDeRedirecionamentoParaNoQuinto() {
        assertEquals(FalhaLink.REDIRECIONAMENTO, falhaDe(leitor { redireciona(inicio) }))
        assertEquals(1 + LeitorHttp.MAXIMO_REDIRECIONAMENTOS, abertas.size)
    }

    // ---- O que vai no pedido ----

    @Test fun pedidoEGetSemCookieCredencialOuReferer() {
        consultar(leitor())
        val c = abertas.single()
        assertEquals("GET", c.requestMethod)
        assertFalse(c.instanceFollowRedirects)
        assertFalse(c.useCaches)
        assertFalse(c.doOutput)
        assertEquals("TradutorPJ", c.enviados["User-Agent"])
        assertEquals(setOf("User-Agent", "Accept", "Accept-Encoding", "Connection"), c.enviados.keys)
        assertEquals(10_000, c.connectTimeout)
        assertEquals(15_000, c.readTimeout)
    }

    @Test fun comCookieHandlerGlobalNaoConsulta() {
        val anterior = CookieHandler.getDefault()
        CookieHandler.setDefault(CookieManager())
        try {
            assertEquals(FalhaLink.SEM_RESPOSTA, falhaDe(leitor()))
            assertTrue(abertas.isEmpty())
        } finally {
            CookieHandler.setDefault(anterior)
        }
    }

    @Test fun statusDeErroNaoLeOCorpo() {
        assertEquals(FalhaLink.ERRO, falhaDe(leitor { Resposta(404) }))
        assertEquals(FalhaLink.EXIGE_ACESSO, falhaDe(leitor { Resposta(401) }))
        assertEquals(FalhaLink.ERRO, falhaDe(leitor { Resposta(206) }))
        assertTrue(abertas.none { it.leuCorpo })
    }

    // ---- Limites ----

    @Test fun acimaDoTamanhoFalhaSemCortar() {
        val limite = LeitorHttp.TAMANHO_MAXIMO
        val plano = "text/plain"
        assertEquals(limite, texto(Resposta(corpo = ByteArray(limite) { 'a'.code.toByte() }, tipo = plano)).length)
        val grande = ByteArray(limite + 1) { 'a'.code.toByte() }
        assertEquals(FalhaLink.GRANDE_DEMAIS, falhaDe(leitor { Resposta(corpo = grande, tipo = plano) }))
        abertas.clear()
        val declarado = Resposta(cabecalhos = mapOf("Content-Length" to "${limite + 1}"))
        assertEquals(FalhaLink.GRANDE_DEMAIS, falhaDe(leitor { declarado }))
        assertFalse(abertas.single().leuCorpo)
    }

    @Test fun gzipBombaParaNoLimiteDoTextoDescompactado() {
        val bomba = gzip(ByteArray(20 * 1024 * 1024) { 'a'.code.toByte() })
        assertTrue(bomba.size < LeitorHttp.TAMANHO_MAXIMO)
        val r = Resposta(corpo = bomba, cabecalhos = mapOf("Content-Encoding" to "gzip"), tipo = "text/plain")
        assertEquals(FalhaLink.GRANDE_DEMAIS, falhaDe(leitor { r }))
    }

    @Test fun gzipComumEDescompactadoEOutraCompressaoFalha() {
        val ok = Resposta(corpo = gzip("Prazo: 24 meses".toByteArray()), cabecalhos = mapOf("Content-Encoding" to "gzip"), tipo = "text/plain")
        assertEquals("Prazo: 24 meses", texto(ok))
        assertEquals(FalhaLink.SEM_RESPOSTA, falhaDe(leitor { Resposta(cabecalhos = mapOf("Content-Encoding" to "br")) }))
    }

    @Test fun conexaoCortadaNoMeioNaoContaComoLida() {
        assertEquals(FalhaLink.SEM_RESPOSTA, falhaDe(leitor { Resposta(cabecalhos = mapOf("Content-Length" to "9999")) }))
    }

    @Test fun passadoOPrazoTotalNaoHaPagina() {
        var agora = 0L
        val l = LeitorHttp(
            resolver = { listOf(publico) },
            abrir = { url -> Falsa(url, Resposta()).also { agora = TimeUnit.SECONDS.toNanos(31) } },
            agoraNs = { agora }
        )
        assertEquals(FalhaLink.SEM_RESPOSTA, falhaDe(l))
    }

    @Test fun canceladoNaoEntregaPagina() {
        val l = leitor()
        l.close()
        assertEquals(FalhaLink.SEM_RESPOSTA, falhaDe(l))
    }

    @Test fun soTiposDeTextoSaoLidos() {
        listOf("application/pdf", "image/png", "application/json", null).forEach { tipo ->
            assertEquals("$tipo", FalhaLink.TIPO, falhaDe(leitor { Resposta(tipo = tipo) }))
        }
        assertTrue(abertas.none { it.leuCorpo })
        listOf("text/html", "application/xhtml+xml; charset=UTF-8", "TEXT/PLAIN").forEach {
            assertTrue(it, consultar(leitor { _ -> Resposta(tipo = it) }) is ResultadoLink.Lido)
        }
    }

    // ---- Charset ----

    @Test fun charsetVemDoCabecalhoDaMetaOuUtf8() {
        val frase = "Condição de crédito"
        val latin = "<p>$frase</p>".toByteArray(Charsets.ISO_8859_1)
        assertEquals(frase, texto(Resposta(corpo = latin, tipo = "text/html; charset=ISO-8859-1")))
        val comMeta = "<meta charset=\"iso-8859-1\"><p>$frase</p>".toByteArray(Charsets.ISO_8859_1)
        assertEquals(frase, texto(Resposta(corpo = comMeta, tipo = "text/html")))
        val httpEquiv = "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=windows-1252\"><p>$frase</p>"
        assertEquals(frase, texto(Resposta(corpo = httpEquiv.toByteArray(Charsets.ISO_8859_1), tipo = "text/html")))
        assertEquals(frase, texto(Resposta(corpo = "<p>$frase</p>".toByteArray(), tipo = "text/html")))
        assertEquals(frase, texto(Resposta(corpo = "<p>$frase</p>".toByteArray(), tipo = "text/html; charset=inexistente-9")))
    }

    // ---- HTML para texto ----

    @Test fun scriptEstiloComentarioEEscondidosSaem() {
        val html = """<!DOCTYPE html><html><head><title>Tabela</title><style>p{color:red}</style>
            <script>var a = "</p><p>Prazo: 99 meses";</script></head><body>
            <!-- Prazo: 98 meses --><noscript>Ative o JavaScript</noscript><template><p>modelo</p></template>
            <div hidden><p>oculto 1</p><div>oculto 2</div></div><p style="color:red; Display : none">oculto 3</p>
            <span style='display:none'>oculto 4</span><p hidden>oculto 5<p>Prazo: 12 meses</p>
            <ul><li hidden>oculto 6<li>Taxa de 1% a.m.</ul>
            <p data-hidden="x" class="hidden">Visível</p></body></html>"""
        assertEquals("Tabela\nPrazo: 12 meses\nTaxa de 1% a.m.\nVisível", htmlParaTexto(html))
    }

    @Test fun entidadesSaoDecodificadas() {
        assertEquals(
            "ção ÿ à R$ 5 < 10 & \"ok\" — … € ' A – &desconhecida; a < b nº 1ª m²",
            htmlParaTexto("<p>&ccedil;&atilde;o &yuml; &agrave; R&#36;&nbsp;5 &lt; 10 &amp; &quot;ok&quot; &mdash; &hellip; &euro; &#39; &#x41; &#150; &desconhecida; a < b n&ordm; 1&ordf; m&sup2;</p>")
        )
    }

    @Test fun blocosQuebrasListasETabelasViramLinhas() {
        val html = "<h1>Oferta</h1><div>Linha <b>um</b>,\n   seguida</div>a<br>b<ul><li>item 1<li>item 2</ul>" +
            "<table><tr><th>Prazo</th><th>Taxa</th></tr><tr><td>12 meses</td><td>1,1% a.m.</td></tr></table>" +
            "<pre>c\nd</pre><a href='x>y' title=\"<p>\">fim</a>"
        assertEquals(
            listOf("Oferta", "Linha um, seguida", "a", "b", "item 1", "item 2", "Prazo Taxa", "12 meses 1,1% a.m.", "c", "d", "fim"),
            htmlParaTexto(html).split('\n')
        )
    }

    @Test fun marcacaoSemFimNaoTravaNemVazaScript() {
        assertEquals("antes", htmlParaTexto("antes<script>var x = 1;"))
        assertEquals("antes", htmlParaTexto("antes<!-- sem fim"))
        assertEquals("antes", htmlParaTexto("antes<div class=\"x"))
        assertEquals("", htmlParaTexto("<div hidden>tudo escondido"))
        assertEquals("x", htmlParaTexto("</nada></p>x"))
    }

    @Test fun textoSimplesMantemAsLinhas() {
        val r = Resposta(corpo = "\r\n  \r\nUm\r\n\r\nTrês <b>\r\n\r\n".toByteArray(), tipo = "text/plain")
        assertEquals("Um\n\nTrês <b>", texto(r))
    }

    @Test fun linhaDoTrechoBateComOTextoLido() {
        val html = "<p>Apresentação</p><script>x</script><p>Carência de 90 dias.</p>"
        val r = consultar(leitor { Resposta(corpo = html.toByteArray()) }, inicio, "carencia") as ResultadoLink.Lido
        assertEquals(2, r.trecho!!.linha)
        assertEquals("Carência de 90 dias.", r.texto.split('\n')[r.trecho!!.linha - 1])
        val vazia = consultar(leitor { Resposta(corpo = "<script>app()</script>".toByteArray()) })
        assertEquals(FalhaLink.VAZIA, (vazia as ResultadoLink.Inacessivel).falha)
        assertNull((consultar(leitor()) as ResultadoLink.Lido).trecho)
    }
}
