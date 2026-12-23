package br.com.notefael.tradutorpj

import android.app.Activity
import android.app.Application
import android.content.Context
import android.view.ViewGroup
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.ZoneOffset
import java.util.Collections
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Um teste por correção da revisão de bugs. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BugsRevisaoTest {
    private fun cenario(nome: String) = JSONObject().put("nome", nome).put("valor", 1000).put("prazo", 12).put("taxa", 1)
        .put("formula", "f $nome").put("calculo", "c $nome")

    private fun dados() = JSONObject().put("valor", 120000).put("prazo", 24).put("taxa", 1.5).put("reserva", 2)
        .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício").put("fonte", "Exemplo fictício")
        .put("formula", "f").put("calculo", "c")

    private fun hibrido(iniciais: JSONObject) = JSONObject().put("formato", PacoteHibrido.VERSAO)
        .put("visual", JSONObject().put("dadosIniciais", iniciais)).toString()

    private fun legado(d: JSONObject) = JSONObject().put("formato", "0.1.0").put("dados", d).toString()

    private fun ficha(d: String, produto: String = "Consórcio", aprovada: Boolean = true) = Ficha(grupo = "g", produto = produto, cliente = "Padaria Exemplo", versao = 1, dados = d, aprovada = aprovada)

    @Test fun ajusteNaoExigeProdutoNemPedido() {
        assertFalse(faltaParaGerar(true, "", ""))
        assertTrue(faltaParaGerar(false, "", "pedido"))
        assertTrue(faltaParaGerar(false, "Consórcio", " "))
    }

    @Test fun novaVersaoLeOsCamposDeQualquerEnvelope() {
        for (d in listOf(dados().toString(), hibrido(dados()), legado(dados()))) {
            val c = camposDaFicha(ficha(d))
            assertEquals(listOf("120000", "24", "1.5", "2"), listOf(c.valor, c.prazo, c.taxa, c.reserva))
        }
        assertEquals("", camposDaFicha(ficha("ilegível")).valor)
    }

    @Test fun revisaoDeEnvelopeUsaORegistroDoLeitor() {
        val gravadas = mutableListOf<Revisao>()
        val repo = object : RepositorioRevisoes {
            override fun gravar(revisao: Revisao) {
                gravadas += revisao
            }
            override fun listar(atendimentoId: String) = gravadas.filter { it.atendimentoId == atendimentoId }
            override fun aprovada(atendimentoId: String): String? = null
            override fun marcarAprovada(atendimentoId: String, revisaoId: String) = Unit
        }
        for (d in listOf(hibrido(dados()), legado(dados()))) {
            assertTrue(registrarRevisao(repo, "g${gravadas.size}", "id", d).conteudo.texto.startsWith("Explicação fictícia"))
        }
    }

    @Test fun cenariosDeExportacaoToleramEnvelopeEDadoIlegivel() {
        val comCenarios = dados().put("cenarios", JSONArray().put(cenario("Base")).put(cenario("Alto")))
        assertEquals(listOf("1. Base", "2. Alto"), cenariosDeExportacao("Investimento", hibrido(comCenarios)))
        assertTrue(cenariosDeExportacao("Investimento", "ilegível").isEmpty())
    }

    private fun pedir(porta: Int, requisicao: String?) = Socket(InetAddress.getByName("127.0.0.1"), porta).also { s ->
        if (requisicao == null) s.shutdownOutput() else s.getOutputStream().write("$requisicao\r\n\r\n".toByteArray())
    }

    @Test fun retornoIgnoraOutrasRequisicoesAteOCallback() = runBlocking {
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { servidor ->
            val codigo = async(Dispatchers.IO) { esperarRetorno(servidor, "x", 20_000) }
            val clientes = listOf(
                null,
                "GET /favicon.ico HTTP/1.1",
                "POST /auth/callback HTTP/1.1",
                "lixo",
                "GET /auth/callback?code=abc&state=x HTTP/1.1"
            ).map { pedir(servidor.localPort, it) }
            assertEquals("abc", codigo.await())
            clientes.forEach { it.close() }
        }
    }

    @Test fun cancelarEsperaFechaOSocket() = runBlocking {
        val servidor = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val espera = launch(Dispatchers.IO) { esperarRetorno(servidor, "x") }
        delay(200)
        withTimeout(2_000) { espera.cancelAndJoin() }
        assertTrue(servidor.isClosed)
    }

    @Test fun csvComCelulasAlemDeIntEhRecusado() {
        // 40.001 linhas × 70.000 colunas passa de Int.MAX_VALUE.
        val texto = "a" + ",".repeat(69_999) + "\n" + "a\n".repeat(40_000)
        val leitura = lerCsv(texto.toByteArray(), LimitesDocumento(linhasMaximas = 50_000))
        assertEquals(RecusaDocumento.LIMITE, leitura.recusa)
    }

    @Test fun reservaComparadaComTolerancia() {
        assertTrue(reservaConfere("""{"reserva":0.30000000000000004}""", 0.3))
        assertTrue(reservaConfere("{}", 0.0))
        assertFalse(reservaConfere("""{"reserva":2}""", 3.0))
    }

    @Test fun gravacoesSaemNaOrdemPedida() = runBlocking {
        val ordem = Collections.synchronizedList(mutableListOf<Int>())
        (1..20).map { i ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                Biblioteca.emOrdem {
                    Thread.sleep(if (i % 2 == 0) 1L else 5L)
                    ordem.add(i)
                }
            }
        }.joinAll()
        assertEquals((1..20).toList(), ordem)
    }

    @Test fun encerrarAvisaQuemEsperavaSnapshot() {
        val web = WebViewIsolada(RuntimeEnvironment.getApplication())
        val recebidos = mutableListOf<String?>()
        web.capturar { recebidos += it }
        web.capturar { recebidos += it }
        web.encerrar()
        assertEquals(listOf<String?>(null, null), recebidos)
    }

    @Test fun sairDaJanelaLiberaOObservadorEVoltarReinicia() {
        val tela = Robolectric.buildActivity(Activity::class.java).setup().get()
        val web = WebViewIsolada(tela)
        fun observando() = WebViewIsolada::class.java.getDeclaredField("observando").apply { isAccessible = true }.get(web) as Boolean
        tela.setContentView(web)
        shadowOf(web).webViewClient.onPageFinished(web, "about:blank")
        assertTrue(observando())
        val pai = web.parent as ViewGroup
        pai.removeView(web)
        assertFalse(observando())
        pai.addView(web)
        assertTrue(observando())
        web.encerrar()
    }

    @Test fun arquivoDoClienteEhPreparadoNoDispatcherPedido() = runBlocking {
        var despachos = 0
        val onde = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                despachos++
                Thread(block).start()
            }
        }
        val arq = prepararArquivo(RuntimeEnvironment.getApplication(), ficha(dados().toString()), false, null, Tela(), onde)
        assertTrue(despachos > 0)
        assertTrue(arq.readText().contains(aviso))
    }

    @Test fun powerPointAceitaSelecionadoForaDaLista() {
        val d = dados().put("cenarios", JSONArray().put(cenario("Curto")).put(cenario("Longo")))
        for (i in listOf(-1, 9)) {
            val f = ficha(d.put("selecionado", i).toString(), produto = "Investimento")
            assertTrue(gerarPowerPoint(f, null, ZoneOffset.UTC).isNotEmpty())
        }
    }

    @Test fun previaAceitaIdComHifenESublinhado() {
        val f = ficha(dados().toString())
        val um = cenariosDePreparacao(f).first().copy(id = "meu-cenario_1")
        val material = prepararHtml(f, listOf(um), VersaoMaterial.RESUMIDA)
        assertTrue(diferencasDaPrevia(material.cenarios, material.html).isEmpty())
    }

    @Test fun clienteVemDoDitadoENaoDoRestoDaFrase() {
        assertEquals("Padaria Exemplo", clienteDoPedido("Explique consórcio para Padaria Exemplo com 200 mil"))
        assertEquals("", clienteDoPedido("Explique consórcio para comprar um carro em 60 meses"))
    }

    @Test fun chaveInvalidadaEhRegeneradaEOAntigoSai() {
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = ctx.getSharedPreferences("sessao", Context.MODE_PRIVATE)
        prefs.edit().putString("Gemini", "cifrado-antigo").commit()
        var chave: SecretKey = SecretKeySpec(ByteArray(7), "AES")
        var apagadas = 0
        val cofre = Cofre(ctx, { chave }, {
            apagadas++
            chave = SecretKeySpec(ByteArray(32) { 1 }, "AES")
        })
        cofre.guardar("ChatGPT", "token-ficticio")
        assertEquals("token-ficticio", cofre.ler("ChatGPT"))
        assertEquals(1, apagadas)
        assertFalse(prefs.contains("Gemini"))
    }

    @Test fun bancoEhUnicoNoProcesso() {
        val ctx = RuntimeEnvironment.getApplication()
        val bib = Biblioteca.doProcesso(ctx)
        assertSame(bib, Biblioteca.doProcesso(ctx))
        bib.db.close()
    }
}
