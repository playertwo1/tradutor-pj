package br.com.notefael.tradutorpj

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val CLIENTE = "Padaria Aurora Ltda"
private const val OUTRO_CLIENTE = "Oficina Horizonte ME"
private const val PEDIDO = "Explique um consórcio de 200 mil em 120 meses para uma padaria fictícia"

/**
 * M56 · Regressão e migrações na JVM (Robolectric), na API mínima (28) e na 34. A alvo (36) exige JDK 21 no Robolectric.
 * Fixtures sintéticas: nomes, valores e HTML inventados. Nenhum transporte real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = Application::class)
class RegressaoTest {
    private val contexto get() = RuntimeEnvironment.getApplication()
    private val abertas = mutableListOf<Biblioteca>()

    @After fun fechar() {
        abertas.forEach { runCatching { it.db.close() } }
    }

    private fun abrir() = Biblioteca(contexto).also { abertas += it }

    // O Room recusa acesso na thread principal.
    private fun <T> noFundo(acao: () -> T): T {
        val executor = Executors.newSingleThreadExecutor()
        try {
            return executor.submit(Callable { acao() }).get()
        } finally {
            executor.shutdown()
        }
    }

    /** Fim do processo: fecha o banco e abre outro sobre os mesmos arquivos. */
    private fun reiniciar(b: Biblioteca): Biblioteca {
        b.db.close()
        return abrir()
    }

    // ---- Fixtures sintéticas ----

    private fun dados(
        explicacao: String = "Plano fictício de consórcio",
        valor: Int = 200000
    ) = JSONObject().put("valor", valor).put("prazo", 120).put("taxa", 16).put("reserva", 2).put("lance", 20)
        .put("explicacao", explicacao).put("risco", "Lance sem garantia.").put("fonte", "Exemplo fictício")
        .put("formula", "v*(1+i+r)/n").put("calculo", "Exemplo sintético")
        .put("resultado", Math.round(resultadoEsperado("Consórcio", valor.toDouble(), 120, 16.0, 2.0)!! * 100) / 100.0)

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        versao: Int = 1,
        aprovada: Boolean = false,
        cliente: String = CLIENTE,
        prompt: Int = promptVersao,
        modelo: Int = modeloVersao,
        d: String = dados().toString()
    ) = Ficha(id, grupo, "Consórcio", cliente, versao, d, 1_700_000_000_000 + versao, prompt, modelo, aprovada)

    private val colecoes = EstadoColecoes(
        listOf(Colecao("c-1", "Carteira fictícia", setOf("g-aurora")), Colecao("c-2", "Reservada", setOf("g-horizonte")))
    )

    /** Acervo representativo de quem usou a 0.1.0: duas versões, rascunho, dois clientes e preferências. */
    private val acervoAntigo = listOf(
        ficha("aurora-v1", "g-aurora", 1, aprovada = true, prompt = 1, modelo = 1),
        ficha("aurora-v2", "g-aurora", 2, aprovada = true, prompt = 3, modelo = 3),
        ficha("aurora-v3", "g-aurora", 3, aprovada = false, prompt = 3, modelo = 4),
        ficha("horizonte-v1", "g-horizonte", 1, aprovada = true, cliente = OUTRO_CLIENTE, prompt = 2, modelo = 2)
    )
    private val preferenciasAntigas = listOf(
        Preferencia("tema", "Escuro"),
        Preferencia(CHAVE_MODO, "Automático"),
        Preferencia(CHAVE_FAVORITOS, gravarFavoritos(setOf("g-aurora"))),
        Preferencia(CHAVE_COLECOES, gravarColecoes(colecoes))
    )

    private fun congeladoAntigo(f: Ficha) = "<!doctype html><p>congelado ${f.id} modelo ${f.modelo} — ç ã</p>"

    private fun inserir(db: SQLiteDatabase, f: Ficha) = db.execSQL(
        "INSERT INTO Ficha VALUES (?,?,?,?,?,?,?,?,?,?)",
        arrayOf<Any>(f.id, f.grupo, f.produto, f.cliente, f.versao, f.dados, f.data, f.prompt, f.modelo, if (f.aprovada) 1 else 0)
    )

    /** Banco no esquema da versão 1, mais os HTML congelados dos aprovados. */
    private fun criarBancoV1() {
        val arquivo = contexto.getDatabasePath("biblioteca.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            db.execSQL("CREATE TABLE `Ficha` (`id` TEXT NOT NULL, `grupo` TEXT NOT NULL, `produto` TEXT NOT NULL, `cliente` TEXT NOT NULL, `versao` INTEGER NOT NULL, `dados` TEXT NOT NULL, `data` INTEGER NOT NULL, `prompt` INTEGER NOT NULL, `modelo` INTEGER NOT NULL, `aprovada` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Preferencia` (`chave` TEXT NOT NULL, `valor` TEXT NOT NULL, PRIMARY KEY(`chave`))")
            acervoAntigo.forEach { inserir(db, it) }
            preferenciasAntigas.forEach { db.execSQL("INSERT INTO Preferencia VALUES (?,?)", arrayOf<Any>(it.chave, it.valor)) }
            db.version = 1
        }
        acervoAntigo.filter { it.aprovada }.forEach { File(contexto.filesDir, "${it.id}.html").writeText(congeladoAntigo(it)) }
    }

    private fun conferirAcervoAntigo(b: Biblioteca) {
        assertEquals(acervoAntigo.associateBy { it.id }, b.dao.todas().associateBy { it.id })
        assertEquals(preferenciasAntigas.toSet(), b.dao.preferencias().toSet())
        val local = b.acervoLocal()
        assertEquals(setOf("g-aurora"), local.favoritos)
        assertEquals(colecoes, local.colecoes)
        acervoAntigo.filter { it.aprovada }.forEach {
            assertEquals(ReaberturaAcervo.Congelado(congeladoAntigo(it)), b.reabrir(it, escuro = true))
        }
        assertTrue(b.reabrir(acervoAntigo.single { !it.aprovada }) is ReaberturaAcervo.Rascunho)
    }

    private fun respostaDe(provedor: String, json: String): String = if (provedor == GPT) {
        lerChat(
            "data: " + JSONObject().put("type", "response.output_text.delta").put("delta", json) + "\n" +
                "data: " + JSONObject().put("type", "response.completed").put("response", JSONObject().put("status", "completed"))
        )
    } else {
        lerGemini(
            JSONObject().put(
                "candidates",
                JSONArray().put(
                    JSONObject().put("finishReason", "STOP")
                        .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", json))))
                )
            ).toString()
        )
    }

    private val semSgs = ClienteSgs(TransporteSgs { throw IOException("sem rede") })

    private fun partesZip(bytes: ByteArray): Map<String, String> = buildMap {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                put(e.name, zip.readBytes().toString(Charsets.UTF_8))
            }
        }
    }

    private class EspiaoDeRede : ProxySelector() {
        val pedidos = mutableListOf<URI>()
        override fun select(uri: URI): List<Proxy> {
            pedidos += uri
            return listOf(Proxy.NO_PROXY)
        }
        override fun connectFailed(uri: URI, sa: SocketAddress, e: IOException) = Unit
    }

    // ---- M56.2 · Atualização ----

    @Test fun m562_atualizacaoDaVersao1NaoPerdeNadaEPreservaPromptModeloECongelados() {
        criarBancoV1()
        noFundo {
            val b = abrir()
            conferirAcervoAntigo(b)
            assertEquals(2, b.db.openHelper.readableDatabase.version)
            assertTrue(b.revisoes.listar("g-aurora").isEmpty())
            assertEquals(
                listOf(1 to 1, 3 to 3, 3 to 4),
                b.dao.todas().filter { it.grupo == "g-aurora" }.sortedBy { it.versao }.map { it.prompt to it.modelo }
            )
            // O acervo migrado já aceita revisão e exportação.
            val v2 = b.dao.todas().single { it.id == "aurora-v2" }
            val revisao = registrarRevisao(b.revisoes, v2.grupo, v2.id, v2.dados)
            Historico(b.revisoes, v2.grupo).aprovar(revisao.id)
            assertEquals(revisao, Historico(b.revisoes, v2.grupo).aprovada())
            assertTrue(htmlDoCliente(v2).contains(aviso))
            // Exportar ou revisar não altera o registro nem o congelado.
            conferirAcervoAntigo(b)
        }
    }

    @Test fun m562_atualizacaoDaVersaoAnteriorNoEsquemaAtualMantemTudo() {
        noFundo {
            val b = abrir()
            acervoAntigo.forEach(b.dao::gravar)
            preferenciasAntigas.forEach(b.dao::definir)
            acervoAntigo.filter { it.aprovada }.forEach { b.arquivo(it).writeText(congeladoAntigo(it)) }
            val revisao = registrarRevisao(b.revisoes, "g-aurora", "aurora-v2", acervoAntigo[1].dados)
            Historico(b.revisoes, "g-aurora").aprovar(revisao.id)

            val novo = reiniciar(b)
            conferirAcervoAntigo(novo)
            assertEquals(listOf(revisao), novo.revisoes.listar("g-aurora"))
            assertEquals(revisao.id, novo.revisoes.aprovada("g-aurora"))
        }
    }

    @Test fun m562_listaExportadaPela010EntraComoRascunhoComPromptEModeloOriginais() {
        val lista = JSONArray()
        acervoAntigo.filter { it.aprovada }.forEach { f ->
            lista.put(
                JSONObject().put("id", f.id).put("grupo", f.grupo).put("cliente", f.cliente).put("produto", f.produto)
                    .put("versao", f.versao).put("dados", f.dados).put("data", f.data).put("prompt", f.prompt).put("modelo", f.modelo)
            )
        }
        noFundo {
            val b = abrir()
            val analise = b.analisarAcervo(lista.toString())
            assertTrue(analise.rejeitados.isEmpty())
            val gravadas = b.gravarImportacao(analise)
            val esperadas = acervoAntigo.filter { it.aprovada }.map { it.copy(aprovada = false) }
            assertEquals(esperadas.toSet(), gravadas.toSet())
            assertEquals(esperadas.toSet(), b.dao.todas().toSet())
        }
    }

    // ---- M56.3 · Ponta a ponta ----

    @Test fun m563_doPedidoAExportacaoNosDoisProvedores() {
        for (provedor in listOf(GPT, GEM)) {
            noFundo {
                val b = abrir()
                val grupo = "g-fluxo-$provedor"
                val envios = mutableListOf<String>()
                var explicacao = "Plano fictício de consórcio"
                val ia = Ia { envio, _ ->
                    envios += envio
                    respostaDe(provedor, dados(explicacao).toString())
                }
                val indices = { indicesOficiais("Consórcio", PEDIDO, semSgs) }

                // Geração.
                val gerado = solicitar(PEDIDO, "Consórcio", "teste", ia, indices)
                assertTrue(JSONObject(gerado).getString("indices").isNotBlank())
                val v1 = ficha("$provedor-1", grupo, d = gerado)
                b.dao.gravar(v1)
                val origem = registrarRevisao(b.revisoes, grupo, v1.id, v1.dados)

                // Ajuste só de linguagem.
                explicacao = "Texto simplificado, ainda fictício"
                val pedidoDeAjuste = Ajuste.SoLinguagem("Linguagem mais simples")
                val envio = Historico(b.revisoes, grupo).contextoDoAjuste(origem, pedidoDeAjuste)
                val ajustado = solicitar(
                    envio,
                    "Consórcio",
                    "teste",
                    ia,
                    Opcoes(maximoPedido = MAXIMO_CONTEXTO, conferir = conferirConstantes(origem.conteudo)),
                    indices
                )
                val v2 = ficha("$provedor-2", grupo, versao = 2, d = ajustado)
                b.dao.gravar(v2)
                Historico(b.revisoes, grupo) { v2.id }.ajustar(origem, pedidoDeAjuste, conteudoDe(JSONObject(ajustado)))
                assertEquals(2, b.revisoes.listar(grupo).size)
                assertEquals(2, envios.size)

                // Aprovação, na mesma ordem da tela.
                val congelado = congelar(v2, v2.dadosDoLeitor(), 1_735_000_000_000)
                b.aprovarCongelado(congelado)
                Historico(b.revisoes, grupo).aprovar(registrarRevisao(b.revisoes, grupo, v2.id, congelado.ficha.dados).id)
                assertEquals(v2.id, b.revisoes.aprovada(grupo))

                // Recuperação sem pendência não altera nada; reabrir congelado não usa rede.
                val anterior = ProxySelector.getDefault()
                val espiao = EspiaoDeRede()
                ProxySelector.setDefault(espiao)
                val salva = b.dao.todas().single { it.id == v2.id }
                try {
                    b.recuperarPendencia(salva)
                    assertEquals(ReaberturaAcervo.Congelado(congelado.html), b.reabrir(salva, escuro = true))
                } finally {
                    ProxySelector.setDefault(anterior)
                }
                assertTrue(espiao.pedidos.isEmpty())

                // Exportação.
                val html = htmlDoCliente(salva)
                assertTrue(html.contains(explicacao) && html.contains(CLIENTE) && html.contains(aviso))
                assertTrue(blocosDoPdf(salva).any { it.rotulo == "Como calculei" && it.valor.isNotBlank() })
                assertTrue(partesZip(gerarExcel(salva)).values.any { it.contains(CLIENTE) })
                assertTrue(partesZip(gerarPowerPoint(salva)).values.any { it.contains(CLIENTE) })

                // Rascunho não exporta (D7).
                val rascunho = b.dao.todas().single { it.id == v1.id }
                assertThrows(IllegalArgumentException::class.java) { htmlDoCliente(rascunho) }
                assertThrows(IllegalArgumentException::class.java) { gerarExcel(rascunho) }
                assertThrows(IllegalArgumentException::class.java) { gerarPowerPoint(rascunho) }
            }
        }
    }

    @Test fun m563_explicacaoComAPalavraContaSemNumeroEhAceita() {
        val resposta = dados("Conta simplificada.").toString()
        solicitar("Linguagem mais simples", "Consórcio", "teste", Ia { _, _ -> resposta }) { "Simulação local" }
    }

    @Test fun m563_semRedeNaGeracaoNaoSalvaNadaEOAprovadoContinuaAbrindo() = noFundo {
        val b = abrir()
        val f = ficha("offline", aprovada = true)
        b.salvar(f)
        val antes = (b.reabrir(f) as ReaberturaAcervo.Congelado).html
        assertThrows(IOException::class.java) {
            solicitar(PEDIDO, "Consórcio", "teste", Ia { _, _ -> throw IOException("offline") }) {
                indicesOficiais("Consórcio", PEDIDO, semSgs)
            }
        }
        assertEquals(listOf(f), b.dao.todas())
        assertEquals(ReaberturaAcervo.Congelado(antes), b.reabrir(f))
    }

    @Test fun m563_trocaDeContaEDeProvedorNaoMexeNoAcervo() = noFundo {
        val b = abrir()
        val f = ficha("conta", aprovada = true)
        b.salvar(f)
        val cofre = object : ArmazenamentoSessao {
            val mapa = mutableMapOf<String, String>()
            override fun guardar(nome: String, token: String) {
                mapa[nome] = token
            }
            override fun ler(nome: String) = mapa[nome]
            override fun sair(nome: String) {
                mapa.remove(nome)
            }
        }
        val sessoes = Sessoes(cofre) { 1_000L }
        fun entrar(s: Servico, token: String) = assertTrue(sessoes.concluir(s, sessoes.iniciar(s), token, 2_000L))
        entrar(Servico.CHATGPT, "token-ficticio-a")
        entrar(Servico.GEMINI, "token-ficticio-g")
        entrar(Servico.CHATGPT, "token-ficticio-b")
        assertEquals("token-ficticio-b", sessoes.tokenParaUso(Servico.CHATGPT))
        sessoes.desconectar(Servico.CHATGPT)
        assertNull(sessoes.tokenParaUso(Servico.CHATGPT))
        assertEquals("token-ficticio-g", sessoes.tokenParaUso(Servico.GEMINI))
        assertEquals(listOf(f), b.dao.todas())
        assertTrue(b.reabrir(f) is ReaberturaAcervo.Congelado)
        assertFalse(b.exportar().contains("token-ficticio"))
    }

    @Test fun m563_temaValeParaRascunhoENaoTocaNoCongelado() = noFundo {
        val b = abrir()
        val rascunho = ficha("tema")
        fun doc(escuro: Boolean?) = (b.reabrir(rascunho, escuro) as ReaberturaAcervo.Rascunho).html
        assertTrue(doc(true).contains("@media all{"))
        assertTrue(doc(false).contains("@media not all{"))
        assertTrue(doc(null).contains("@media (prefers-color-scheme:dark){"))
        val aprovado = ficha("tema-ok", aprovada = true)
        b.salvar(aprovado)
        assertEquals(b.reabrir(aprovado, true), b.reabrir(aprovado, false))
    }

    // ---- M56.4 · Reinício ----

    @Test fun m564_reinicioRecuperaAcervoRevisoesPreferenciasEPosicao() = noFundo {
        val b = abrir()
        val f = ficha("reinicio")
        val congelado = congelar(f, f.dadosDoLeitor(), 50L)
        b.aprovarCongelado(congelado)
        preferenciasAntigas.forEach(b.dao::definir)
        val revisao = registrarRevisao(b.revisoes, f.grupo, f.id, f.dados)
        val posicao = Retomada("Apresentar", f.id, revisao.id, "padaria", TELA_INICIO)

        val novo = reiniciar(b)
        val lidas = novo.dao.todas()
        assertEquals(listOf(congelado.ficha), lidas)
        lidas.forEach(novo::recuperarPendencia)
        assertEquals(ReaberturaAcervo.Congelado(congelado.html), novo.reabrir(lidas.single()))
        assertEquals(listOf(revisao), novo.revisoes.listar(f.grupo))
        assertEquals(colecoes, novo.acervoLocal().colecoes)
        assertEquals(setOf("g-aurora"), novo.acervoLocal().favoritos)
        assertEquals(posicao, retomar(posicao, lidas.associate { it.id to it.aprovada }))
    }

    // ---- M56.4 · Processo interrompido ----

    @Test fun m564_quedaAntesDoRoomDeixaRascunhoEApagaTemporarioParcial() = noFundo {
        val b = abrir()
        val f = ficha("queda-antes")
        b.dao.gravar(f)
        val temp = File(contexto.filesDir, nomeTemp(f.id)).apply { writeText("<!doctype html><p>trunc") }
        val novo = reiniciar(b)
        novo.recuperarPendencia(novo.dao.todas().single())
        assertFalse(temp.exists())
        assertFalse(novo.arquivo(f).exists())
        assertFalse(novo.dao.todas().single().aprovada)
        assertTrue(novo.reabrir(f) is ReaberturaAcervo.Rascunho)
    }

    @Test fun m564_quedaEntreRoomERenomearConcluiNaAberturaSeguinte() = noFundo {
        val b = abrir()
        val congelado = congelar(ficha("queda-depois"), ficha("queda-depois").dadosDoLeitor(), 60L)
        File(contexto.filesDir, nomeTemp(congelado.ficha.id)).writeText(congelado.html)
        b.dao.gravar(congelado.ficha)
        val novo = reiniciar(b)
        novo.dao.todas().forEach(novo::recuperarPendencia)
        assertEquals(ReaberturaAcervo.Congelado(congelado.html), novo.reabrir(congelado.ficha))
        assertFalse(File(contexto.filesDir, nomeTemp(congelado.ficha.id)).exists())
    }

    @Test fun m564_aprovadoSemArquivoNaoEhRegeneradoEmSilencio() = noFundo {
        val b = abrir()
        val f = ficha("sem-arquivo", aprovada = true)
        b.dao.gravar(f)
        File(contexto.filesDir, nomeTemp(f.id)).createNewFile()
        b.recuperarPendencia(f)
        assertEquals(ReaberturaAcervo.ArquivoAusente, b.reabrir(f))
        assertFalse(b.arquivo(f).exists())
    }

    // ---- M56.4 · Toque duplicado ----

    @Test fun m564_toquesSimultaneosAprovamUmaVez() {
        val b = abrir()
        val f = ficha("toque")
        val congelado = congelar(f, f.dadosDoLeitor(), 70L)
        val guarda = GuardaReentrada()
        val gravacoes = AtomicInteger()
        val largada = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(8)
        try {
            // A guarda só é liberada em falha, como na tela.
            val toques = (1..8).map {
                executor.submit {
                    largada.await()
                    if (guarda.entrar()) {
                        b.aprovarCongelado(congelado)
                        gravacoes.incrementAndGet()
                    }
                }
            }
            largada.countDown()
            toques.forEach { it.get() }
        } finally {
            executor.shutdown()
        }
        assertEquals(1, gravacoes.get())
        noFundo {
            assertEquals(listOf(congelado.ficha), b.dao.todas())
            assertEquals(congelado.html, b.arquivo(congelado.ficha).readText())
        }
    }

    // ---- M56.4 · Armazenamento insuficiente ----

    @Test fun m564_semEspacoEmCadaEtapaNaoDeixaAprovadoPelaMetade() {
        val f = ficha("cheio", aprovada = true)
        fun cheio(): Nothing = throw IOException("No space left on device")
        for (etapa in listOf("arquivo", "room", "arquivo-final")) {
            var temp = false
            var aprovadaNoRoom = false
            val r = executarAprovacao(
                f,
                "<p>x</p>",
                escreverTemp = {
                    temp = true
                    if (etapa == "arquivo") cheio()
                },
                gravarRoom = {
                    if (etapa == "room") cheio()
                    aprovadaNoRoom = true
                },
                promover = { if (etapa == "arquivo-final") cheio() },
                apagarTemp = { temp = false },
                reverterRoom = { aprovadaNoRoom = false }
            )
            assertEquals(ResultadoAprovacao.Falhou(etapa), r)
            assertFalse(etapa, temp)
            assertFalse(etapa, aprovadaNoRoom)
        }
    }

    @Test fun m564_falhaDeDiscoRealNaAprovacaoMantemORascunho() = noFundo {
        val b = abrir()
        val rascunho = ficha("disco")
        b.dao.gravar(rascunho)
        val congelado = congelar(rascunho, rascunho.dadosDoLeitor(), 80L)

        // Escrita do temporário falha: há um diretório no lugar dele.
        val temp = File(contexto.filesDir, nomeTemp(rascunho.id)).apply {
            mkdirs()
            resolve("ocupado").writeText("x")
        }
        assertThrows(IllegalStateException::class.java) { b.aprovarCongelado(congelado) }
        assertEquals(listOf(rascunho), b.dao.todas())
        temp.deleteRecursively()

        // Renomear falha: o destino não pode ser substituído.
        val destino = b.arquivo(rascunho).apply {
            mkdirs()
            resolve("ocupado").writeText("x")
        }
        assertThrows(IllegalStateException::class.java) { b.aprovarCongelado(congelado) }
        assertFalse(b.dao.todas().single().aprovada)
        assertNull(b.revisoes.aprovada(rascunho.grupo))
        assertFalse(temp.exists())
        destino.deleteRecursively()

        // Liberado o espaço, a mesma aprovação conclui e já marca a revisão aprovada na mesma transação.
        b.aprovarCongelado(congelado)
        assertEquals(ReaberturaAcervo.Congelado(congelado.html), b.reabrir(congelado.ficha))
        assertEquals(congelado.ficha.id, b.revisoes.aprovada(rascunho.grupo))
    }

    @Test fun m564_falhaNoHistoricoDesfazAAprovacao() = noFundo {
        val b = abrir()
        val rascunho = ficha("sem-historico")
        b.dao.gravar(rascunho)
        val congelado = congelar(rascunho, rascunho.dadosDoLeitor(), 90L)
        // A ficha e a revisão entram; só a marca de aprovada falha, dentro da mesma transação.
        b.db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER falha_historico BEFORE INSERT ON Aprovacao BEGIN SELECT RAISE(ABORT, 'falha simulada'); END"
        )

        assertThrows(IllegalStateException::class.java) { b.aprovarCongelado(congelado) }

        assertEquals(listOf(rascunho), b.dao.todas())
        assertNull(b.revisoes.aprovada(rascunho.grupo))
        assertTrue(b.revisoes.listar(rascunho.grupo).isEmpty())
        assertFalse(b.arquivo(rascunho).exists())
        assertFalse(File(contexto.filesDir, nomeTemp(rascunho.id)).exists())
    }

    @Test fun m564_restauracaoSemEspacoNoMeioDesfazTudo() = noFundo {
        val pacote = exportarPortavel(AcervoLocal(acervoAntigo, colecoes, setOf("g-aurora"))).texto
        val b = abrir()
        val local = ficha("local", aprovada = true, cliente = "Mercado Fictício")
        b.salvar(local)
        val real = b.destinoDeRestauracao()
        var gravadas = 0
        val cheio = object : DestinoRestauracao by real {
            override fun gravar(ficha: Ficha) {
                if (++gravadas == 2) throw IOException("No space left on device")
                real.gravar(ficha)
            }
        }
        val r = restaurarPortavel(previaRestauracao(pacote, b.dao.todas()), cheio, confirmado = true)
        assertTrue(r is ResultadoRestauracao.Falhou)
        assertEquals(listOf(local), b.dao.todas())
        assertTrue(b.dao.preferencias().isEmpty())
        assertTrue(b.reabrir(local) is ReaberturaAcervo.Congelado)
    }

    // ---- M56.4 · Importação incompatível ----

    @Test fun m564_arquivoFuturoOuCorrompidoNaoAlteraOAcervo() = noFundo {
        val b = abrir()
        val local = ficha("intacta", aprovada = true)
        b.salvar(local)
        val outro = acervoAntigo.filter { it.aprovada }
        val acervo = acervoParaJson(outro)
        val portavel = exportarPortavel(AcervoLocal(outro)).texto
        val ruins = listOf(
            JSONObject(acervo).put("versao", 2).toString(),
            acervo.dropLast(40),
            acervo.replace("Oficina", "Fabrica"),
            "\u0000\u0001binario",
            "",
            "[]"
        )
        for (texto in ruins) assertTrue(runCatching { b.importar(texto) }.isFailure)
        val portaveisRuins = listOf(
            JSONObject(portavel).put("esquema", 2).toString(),
            portavel.dropLast(40),
            portavel.replace("Oficina", "Fabrica")
        )
        for (texto in portaveisRuins) {
            assertThrows(IllegalArgumentException::class.java) { previaRestauracao(texto, b.dao.todas()) }
        }
        assertEquals(listOf(local), b.dao.todas())
    }

    @Test fun m564_registroDeFormatoDesconhecidoEhRecusado() {
        val futuro = ficha("futuro", aprovada = true, d = JSONObject().put("formato", "tradutor-pj-pacote-v99").put("corpo", "x").toString())
        val analise = analisarAcervo(acervoParaJson(listOf(futuro)), emptyList())
        assertTrue(analise.novos.isEmpty())
        assertEquals(listOf(1), analise.rejeitados.map { it.posicao })
    }

    @Test fun m564_bancoDeVersaoFuturaNaoAbreENaoEhApagado() {
        criarBancoV1()
        val arquivo = contexto.getDatabasePath("biblioteca.db")
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { it.version = 99 }
        noFundo {
            val b = abrir()
            assertThrows(IllegalStateException::class.java) { b.dao.todas() }
            b.db.close()
        }
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            assertEquals(99, db.version)
            db.rawQuery("SELECT COUNT(*) FROM Ficha", null).use {
                it.moveToFirst()
                assertEquals(acervoAntigo.size, it.getInt(0))
            }
        }
    }
}
