package br.com.notefael.tradutorpj

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.CookieHandler
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.util.Timer
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.schedule
import kotlin.concurrent.thread

/**
 * M33.1: leitor real de página pública. Só GET https, sem cookie, credencial ou Referer, e nada é registrado em log.
 *
 * SSRF: o endereço e cada redirecionamento passam por [recusaDe] e pela resolução do nome antes de conectar. Se o nome
 * mudar de endereço entre a checagem e a conexão (DNS rebinding), [SoEnderecoPublico] confere o IP em que a conexão TCP
 * de fato caiu, antes do TLS e do pedido HTTP. Limite: nesse caso a conexão TCP chega a ser aberta, sem enviar nada.
 * A verificação de certificado e de nome do TLS é a padrão do sistema. A conexão é direta, sem proxy, porque atrás de um
 * proxy o IP de destino não poderia ser conferido.
 *
 * Uma instância serve para uma consulta. [close] cancela.
 */
class LeitorHttp(
    private val resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val abrir: (URL) -> HttpURLConnection = { it.openConnection(Proxy.NO_PROXY) as HttpURLConnection },
    private val agoraNs: () -> Long = System::nanoTime
) : LeitorDePagina,
    Closeable {
    @Volatile private var cancelado = false

    @Volatile private var atual: HttpURLConnection? = null

    /** Pode ser chamado da thread principal: a conexão é fechada em outra. */
    override fun close() {
        cancelado = true
        atual?.let { conexao -> thread(isDaemon = true) { runCatching { conexao.disconnect() } } }
    }

    override fun ler(url: URI): RespostaPagina {
        // Um CookieHandler global anexaria cookies ao pedido. O app não instala nenhum; se houver, não consulta.
        if (CookieHandler.getDefault() != null) throw IOException()
        val limite = agoraNs() + PRAZO_TOTAL_MS * 1_000_000
        // Corta também o que fica preso dentro de uma única leitura, como cabeçalhos enviados a conta-gotas.
        val vigia = Timer(true)
        vigia.schedule(PRAZO_TOTAL_MS) { close() }
        try {
            var endereco = url
            for (salto in 0..MAXIMO_REDIRECIONAMENTOS) {
                conferirDestino(endereco, redirecionado = salto > 0)
                val conexao = preparar(endereco, limite)
                try {
                    atual = conexao
                    conferirPrazo(limite)
                    val status = conexao.responseCode
                    conferirPrazo(limite)
                    if (status !in REDIRECIONAMENTOS) {
                        val texto = if (status == 200) lerTexto(conexao, limite) else ""
                        return RespostaPagina(endereco.toString(), status, texto)
                    }
                    val destino = conexao.getHeaderField("Location") ?: throw IOException()
                    endereco = URL(endereco.toURL(), destino).toURI()
                } finally {
                    atual = null
                    conexao.disconnect()
                }
            }
            throw PaginaRecusada(FalhaLink.REDIRECIONAMENTO)
        } finally {
            vigia.cancel()
        }
    }

    private fun conferirDestino(endereco: URI, redirecionado: Boolean) {
        if (recusaDe(endereco.toString()) != null) throw PaginaRecusada(FalhaLink.REDIRECIONAMENTO)
        if (redirecionado && caminhoDeLogin.containsMatchIn(endereco.path.orEmpty())) throw PaginaRecusada(FalhaLink.EXIGE_ACESSO)
        val ips = resolver(endereco.host)
        if (ips.isEmpty()) throw IOException()
        if (!ips.all(::enderecoPublico)) throw PaginaRecusada(FalhaLink.NAO_PUBLICO)
    }

    private fun preparar(endereco: URI, limite: Long): HttpURLConnection {
        val c = abrir(URL(endereco.toASCIIString()))
        val resta = ((limite - agoraNs()) / 1_000_000).coerceAtLeast(1).toInt()
        c.requestMethod = "GET"
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.connectTimeout = minOf(10_000, resta)
        c.readTimeout = minOf(15_000, resta)
        c.setRequestProperty("User-Agent", "TradutorPJ")
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain")
        c.setRequestProperty("Accept-Encoding", "gzip")
        c.setRequestProperty("Connection", "close")
        // Fábrica nova a cada conexão: nenhuma conexão antiga é reaproveitada sem passar pela checagem.
        if (c is HttpsURLConnection) c.sslSocketFactory = SoEnderecoPublico(c.sslSocketFactory)
        return c
    }

    private fun conferirPrazo(limite: Long) {
        if (cancelado || agoraNs() > limite) throw IOException()
    }

    private fun lerTexto(c: HttpURLConnection, limite: Long): String {
        val tipo = c.contentType.orEmpty()
        val mime = tipo.substringBefore(';').trim().lowercase()
        if (mime !in TIPOS_ACEITOS) throw PaginaRecusada(FalhaLink.TIPO)
        val declarado = c.getHeaderField("Content-Length")?.trim()?.toLongOrNull()
        if (declarado != null && declarado > TAMANHO_MAXIMO) throw PaginaRecusada(FalhaLink.GRANDE_DEMAIS)

        val recebido = Contador(c.inputStream)
        val corpo: InputStream = when (c.contentEncoding?.trim()?.lowercase().orEmpty()) {
            "", "identity" -> recebido
            "gzip", "x-gzip" -> GZIPInputStream(recebido)
            else -> throw IOException()
        }
        val bytes = corpo.use { entrada ->
            val saida = ByteArrayOutputStream()
            val bloco = ByteArray(8192)
            while (true) {
                conferirPrazo(limite)
                val n = entrada.read(bloco)
                if (n < 0) break
                // O limite vale para o texto já descompactado.
                if (saida.size() + n > TAMANHO_MAXIMO) throw PaginaRecusada(FalhaLink.GRANDE_DEMAIS)
                saida.write(bloco, 0, n)
            }
            saida.toByteArray()
        }
        conferirPrazo(limite)
        // Conexão que caiu no meio não vira página lida.
        if (declarado != null && recebido.total < declarado) throw IOException()

        val texto = String(bytes, charsetDe(tipo, bytes)).removePrefix("\uFEFF")
        return if (mime == "text/plain") textoSimplesEmLinhas(texto) else htmlParaTexto(texto)
    }

    /** Conta o que veio da rede e corta o que passa do limite, inclusive compactado. */
    private class Contador(entrada: InputStream) : FilterInputStream(entrada) {
        var total = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) somar(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) somar(it) }

        private fun somar(n: Int) {
            total += n
            if (total > TAMANHO_MAXIMO) throw PaginaRecusada(FalhaLink.GRANDE_DEMAIS)
        }
    }

    companion object {
        const val TAMANHO_MAXIMO = 2 * 1024 * 1024
        const val MAXIMO_REDIRECIONAMENTOS = 5
        private const val PRAZO_TOTAL_MS = 30_000L
        private val REDIRECIONAMENTOS = setOf(301, 302, 303, 307, 308)
        private val TIPOS_ACEITOS = setOf("text/html", "application/xhtml+xml", "text/plain")
    }
}

/** Falha com motivo conhecido. Não carrega o endereço. */
class PaginaRecusada(val falha: FalhaLink) : IOException()

/**
 * Confere o IP da conexão TCP já aberta antes de começar o TLS. O resto (certificado, nome e SNI) fica por conta da
 * fábrica padrão, sem mudança.
 */
internal class SoEnderecoPublico(private val padrao: SSLSocketFactory) : SSLSocketFactory() {
    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
        val ip = s.inetAddress
        if (ip == null || !enderecoPublico(ip)) {
            s.close()
            throw PaginaRecusada(FalhaLink.NAO_PUBLICO)
        }
        return padrao.createSocket(s, host, port, autoClose)
    }

    // Conectar por estes caminhos pularia a checagem: recusados.
    override fun createSocket(host: String, port: Int): Socket = throw IOException()
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = throw IOException()
    override fun createSocket(host: InetAddress, port: Int): Socket = throw IOException()
    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = throw IOException()
    override fun getDefaultCipherSuites(): Array<String> = padrao.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = padrao.supportedCipherSuites
}

/** Só endereço roteável na internet. Em IPv6, apenas unicast global; o IPv4 embutido segue a regra do IPv4. */
internal fun enderecoPublico(endereco: InetAddress): Boolean {
    val b = endereco.address.map { it.toInt() and 0xff }
    if (b.size == 4) return ipv4Publico(b)
    // NAT64 conhecido (64:ff9b::/96), usado por redes móveis só IPv6.
    if (b.subList(0, 12) == listOf(0, 0x64, 0xff, 0x9b, 0, 0, 0, 0, 0, 0, 0, 0)) return ipv4Publico(b.subList(12, 16))
    // Fora de 2000::/3: ::, ::1, ::/96, IPv4 mapeado, ULA fc00::/7, link e site-local, multicast.
    if (b[0] and 0xe0 != 0x20) return false
    if (b[0] == 0x20 && b[1] == 0x02) return ipv4Publico(b.subList(2, 6)) // 6to4
    // Teredo (2001:0::/32) e documentação (2001:db8::/32).
    val (c, d) = b.subList(2, 4)
    val especial = (c == 0 && d == 0) || (c == 0x0d && d == 0xb8)
    return !(b[0] == 0x20 && b[1] == 0x01 && especial)
}

private fun ipv4Publico(b: List<Int>): Boolean {
    val (a, c, d) = b
    return when (a) {
        0, 10, 127 -> false
        100 -> c !in 64..127 // CGNAT
        169 -> c != 254
        172 -> c !in 16..31
        192 -> c != 168 && !(c == 0 && d == 0)
        198 -> c !in 18..19
        else -> a < 224 // multicast, reservado e broadcast
    }
}

private val charsetNoTipo = Regex("""(?i)charset\s*=\s*["']?([\w.:-]+)""")
private val charsetNaMeta = Regex("""(?i)<meta\s[^>]{0,300}?charset\s*=\s*["']?([\w.:-]+)""")

/** Cabeçalho, depois a meta do começo da página, senão UTF-8. */
internal fun charsetDe(contentType: String, bytes: ByteArray): Charset {
    val nome = charsetNoTipo.find(contentType)?.groupValues?.get(1)
        ?: charsetNaMeta.find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
    return nome?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
}

/** Mantém as linhas do arquivo; só saem as linhas em branco do começo e do fim. */
private fun textoSimplesEmLinhas(texto: String): String = texto.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    .dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.joinToString("\n")

// ---------- HTML para texto: sem WebView e sem executar nada ----------

private val SEM_TEXTO = setOf("script", "style", "noscript")
private val VAZIOS = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")
private val BLOCOS = setOf(
    "address", "article", "aside", "blockquote", "body", "br", "caption", "dd", "details", "dialog", "div", "dl", "dt",
    "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "li", "main", "nav",
    "ol", "p", "pre", "section", "summary", "table", "tbody", "tfoot", "thead", "title", "tr", "ul"
)
private val IRMAOS = setOf("dd", "dt", "li", "option", "td", "th", "tr")

// Inclui o espaço que não quebra (&nbsp;) e os espaços tipográficos.
private val espacos = Regex("""[\s\u00A0\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]+""")
private val invisiveis = Regex("""\p{Cf}""")

// Nomes do Latin-1 na ordem dos códigos, a partir de 160.
private val latin1 = (
    "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute " +
        "micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring " +
        "AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml " +
        "times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil " +
        "egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash " +
        "ugrave uacute ucirc uuml yacute thorn yuml"
    ).split(' ').withIndex().associate { (i, nome) -> nome to 160 + i }

private val entidades = latin1 + mapOf(
    "amp" to 38, "lt" to 60, "gt" to 62, "quot" to 34, "apos" to 39, "ndash" to 0x2013, "mdash" to 0x2014,
    "lsquo" to 0x2018, "rsquo" to 0x2019, "ldquo" to 0x201C, "rdquo" to 0x201D, "bull" to 0x2022, "hellip" to 0x2026,
    "permil" to 0x2030, "euro" to 0x20AC, "trade" to 0x2122, "minus" to 0x2212, "le" to 0x2264, "ge" to 0x2265
)
private val entidade = Regex("""&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,7});""")

private fun decodificar(texto: String): String = if ('&' !in texto) {
    texto
} else {
    entidade.replace(texto) { m ->
        val nome = m.groupValues[1]
        val codigo = when {
            nome.startsWith("#x") || nome.startsWith("#X") -> nome.drop(2).toIntOrNull(16)
            nome.startsWith("#") -> nome.drop(1).toIntOrNull()
            else -> entidades[nome]
        }
        when {
            codigo == null || codigo == 0 || !Character.isValidCodePoint(codigo) -> m.value
            // 128 a 159 em referência numérica é Windows-1252 na prática da web.
            codigo in 128..159 -> String(byteArrayOf(codigo.toByte()), Charset.forName("windows-1252"))
            else -> String(Character.toChars(codigo))
        }
    }
}

/**
 * Texto visível, uma linha por bloco, quebra, item de lista ou linha de tabela. Scripts, estilos, comentários e
 * elementos com "hidden" ou "display:none" no próprio elemento ficam de fora. CSS de folha de estilo não é avaliado.
 */
internal fun htmlParaTexto(html: String): String {
    val saida = StringBuilder()
    val pilha = ArrayList<Pair<String, Boolean>>() // nome, esconde o conteúdo
    val abertos = HashMap<String, Int>()
    var ocultos = 0
    var pre = 0
    val fim = html.length

    fun fechar() {
        val (nome, escondia) = pilha.removeAt(pilha.lastIndex)
        abertos[nome] = abertos.getValue(nome) - 1
        if (escondia) ocultos--
        if (nome == "pre") pre--
    }

    fun texto(de: Int, ate: Int) {
        if (ocultos > 0 || ate <= de) return
        val trecho = decodificar(html.substring(de, ate))
        saida.append(if (pre > 0) trecho else trecho.replace(espacos, " "))
    }

    fun depoisDe(marca: String, de: Int): Int = html.indexOf(marca, de).let { if (it < 0) fim else it + marca.length }

    var pos = 0
    while (pos < fim) {
        val abre = html.indexOf('<', pos)
        if (abre < 0) {
            texto(pos, fim)
            break
        }
        texto(pos, abre)
        if (html.startsWith("<!--", abre)) {
            pos = depoisDe("-->", abre + 4)
            continue
        }
        var i = abre + 1
        val fechamento = i < fim && html[i] == '/'
        if (fechamento) i++
        if (i >= fim || !html[i].isLetter()) {
            val marcacao = fechamento || (i < fim && (html[i] == '!' || html[i] == '?'))
            if (marcacao) {
                pos = depoisDe(">", i)
            } else {
                if (ocultos == 0) saida.append('<')
                pos = abre + 1
            }
            continue
        }
        val inicioNome = i
        while (i < fim && !html[i].isWhitespace() && html[i] != '/' && html[i] != '>') i++
        val nome = html.substring(inicioNome, i).lowercase()

        var esconde = nome == "template"
        while (i < fim && html[i] != '>') {
            if (html[i].isWhitespace() || html[i] == '/') {
                i++
                continue
            }
            val inicio = i
            i++
            while (i < fim && !html[i].isWhitespace() && html[i] != '/' && html[i] != '>' && html[i] != '=') i++
            val atributo = html.substring(inicio, i).lowercase()
            while (i < fim && html[i].isWhitespace()) i++
            var valor = ""
            if (i < fim && html[i] == '=') {
                i++
                while (i < fim && html[i].isWhitespace()) i++
                if (i < fim && (html[i] == '"' || html[i] == '\'')) {
                    val aspas = html.indexOf(html[i], i + 1).let { if (it < 0) fim else it }
                    valor = html.substring(i + 1, aspas)
                    i = minOf(aspas + 1, fim)
                } else {
                    val de = i
                    while (i < fim && !html[i].isWhitespace() && html[i] != '>') i++
                    valor = html.substring(de, i)
                }
            }
            if (atributo == "hidden") esconde = true
            if (atributo == "style" && "display:none" in valor.replace(espacos, "").lowercase()) esconde = true
        }
        if (i >= fim) break // marcação sem fim
        val autofechada = html[i - 1] == '/'
        pos = i + 1

        if (fechamento) {
            if ((abertos[nome] ?: 0) > 0) {
                while (pilha.last().first != nome) fechar()
                fechar()
            }
            if (nome in BLOCOS) saida.append('\n')
            continue
        }
        if (nome in SEM_TEXTO) {
            val volta = html.indexOf("</$nome", pos, ignoreCase = true)
            pos = if (volta < 0) fim else depoisDe(">", volta)
            continue
        }
        // Fim implícito: parágrafo antes de um bloco, item ou célula antes do irmão.
        while (pilha.isNotEmpty()) {
            val topo = pilha.last().first
            val implicito = (topo == "p" && nome in BLOCOS) ||
                (topo == nome && nome in IRMAOS) ||
                (nome == "tr" && (topo == "td" || topo == "th"))
            if (!implicito) break
            fechar()
        }
        if (nome in BLOCOS) saida.append('\n')
        if (nome == "td" || nome == "th") saida.append(' ')
        if (nome !in VAZIOS && !autofechada) {
            pilha.add(nome to esconde)
            abertos[nome] = (abertos[nome] ?: 0) + 1
            if (esconde) ocultos++
            if (nome == "pre") pre++
        }
    }
    // Sem NFKC aqui: ele trocaria "m²" por "m2" e "nº" por "no" no texto guardado.
    return saida.toString().replace(invisiveis, "").split('\n')
        .map { it.replace(espacos, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}
