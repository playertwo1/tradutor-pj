package br.com.notefael.tradutorpj

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AcervoTest {
    private val contexto get() = RuntimeEnvironment.getApplication()
    private var bib: Biblioteca? = null

    @After fun fechar() {
        bib?.db?.close()
    }

    // O Room recusa acesso na thread principal.
    private fun <T> noFundo(acao: (Biblioteca) -> T): T {
        val b = bib ?: Biblioteca(contexto).also { bib = it }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            return executor.submit(java.util.concurrent.Callable { acao(b) }).get()
        } finally {
            executor.shutdown()
        }
    }

    private fun dados(explicacao: String = "Plano de estudo") = JSONObject()
        .put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
        .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString()

    private fun ficha(
        id: String,
        cliente: String = "Padaria Aurora Ltda",
        aprovada: Boolean = true,
        versao: Int = 1,
        grupo: String = "g-$id",
        produto: String = "Consórcio",
        d: String = dados()
    ) = Ficha(id, grupo, produto, cliente, versao, d, 1_700_000_000_000, 2, 3, aprovada)

    @Test fun baseDaVersao1MantemRegistrosArquivoPreferenciasPromptEModelo() {
        val arquivo = contexto.getDatabasePath("biblioteca.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            db.execSQL("CREATE TABLE `Ficha` (`id` TEXT NOT NULL, `grupo` TEXT NOT NULL, `produto` TEXT NOT NULL, `cliente` TEXT NOT NULL, `versao` INTEGER NOT NULL, `dados` TEXT NOT NULL, `data` INTEGER NOT NULL, `prompt` INTEGER NOT NULL, `modelo` INTEGER NOT NULL, `aprovada` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Preferencia` (`chave` TEXT NOT NULL, `valor` TEXT NOT NULL, PRIMARY KEY(`chave`))")
            db.execSQL("INSERT INTO Ficha VALUES ('f1','g1','Consórcio','Empresa Fictícia',1,'{}',10,1,1,1)")
            db.execSQL("INSERT INTO Preferencia VALUES ('tema','Escuro')")
            db.execSQL("INSERT INTO Preferencia VALUES ('formato','HTML')")
            db.version = 1
        }
        val congelado = "<!doctype html><p>modelo 1</p>"
        java.io.File(contexto.filesDir, "f1.html").writeText(congelado)
        noFundo { b ->
            val f = b.dao.todas().single()
            assertEquals(1, f.prompt)
            assertEquals(1, f.modelo)
            assertEquals("{}", f.dados)
            assertEquals(setOf("tema" to "Escuro", "formato" to "HTML"), b.dao.preferencias().map { it.chave to it.valor }.toSet())
            assertEquals(ReaberturaAcervo.Congelado(congelado), b.reabrir(f))
            assertEquals(congelado, b.arquivo(f).readText())
        }
    }

    @Test fun buscaIgnoraAcentoFiltraEDistingueVazioSemResultadoEArquivoAusente() {
        val fichas = listOf(
            ficha("a", versao = 1, grupo = "g"),
            ficha("b", aprovada = false, versao = 2, grupo = "g"),
            ficha("c", "João Fictício", produto = "Antecipação")
        )
        fun busca(f: FiltroAcervo) = buscarAcervo(fichas, f) { it.id == "c" }
        assertEquals(ResultadoBusca.AcervoVazio, buscarAcervo(emptyList(), FiltroAcervo()) { true })
        assertEquals(ResultadoBusca.SemResultado, busca(FiltroAcervo("inexistente")))
        val joao = (busca(FiltroAcervo("joao antecipacao")) as ResultadoBusca.Itens).itens.single()
        assertEquals("c", joao.atual.id)
        assertTrue(joao.ausentes.isEmpty())
        val grupo = (busca(FiltroAcervo(produto = "Consórcio")) as ResultadoBusca.Itens).itens.single()
        assertEquals(listOf("b", "a"), grupo.versoes.map { it.id })
        assertEquals(setOf("a"), grupo.ausentes)
        val aprovados = (busca(FiltroAcervo("aurora 2023", estado = EstadoAcervo.APROVADO)) as ResultadoBusca.Itens).itens.single()
        assertEquals("a", aprovados.atual.id)
    }

    @Test fun reaberturaNaoRegeneraEArquivoAusenteEAvisado() = noFundo { b ->
        val f = ficha("a")
        b.salvar(f)
        b.arquivo(f).writeText("congelado antigo")
        assertEquals(ReaberturaAcervo.Congelado("congelado antigo"), b.reabrir(f))
        b.arquivo(f).delete()
        assertEquals(ReaberturaAcervo.ArquivoAusente, b.reabrir(f))
        assertFalse(b.arquivo(f).exists())
    }

    @Test fun trocaDeClienteNaoDeixaNomeAnteriorEPreservaOrigem() = noFundo { b ->
        val d = JSONObject(dados("A PADARIA AURORA paga por mês. Padaria  Aurora Ltda decide.")).put("cliente", "Padaria Aurora Ltda")
            .put(
                "cenarios",
                JSONArray().put(JSONObject().put("nome", "padaria aurora ltda curto").put("formula", "v").put("calculo", "c").put("valor", 1000).put("prazo", 2).put("taxa", 1))
                    .put(JSONObject().put("nome", "Longo da Aurora").put("formula", "v").put("calculo", "c").put("valor", 1000).put("prazo", 9).put("taxa", 1))
            ).toString()
        val origem = ficha("a", d = d)
        b.salvar(origem)
        val html = b.arquivo(origem).readText()

        val copia = b.trocarCliente(origem, "Oficina Boreal")
        val f = copia.ficha
        assertNotEquals(origem.id, f.id)
        assertNotEquals(origem.grupo, f.grupo)
        assertFalse(f.aprovada)
        assertEquals(1, f.versao)
        assertEquals(2, f.prompt)
        assertEquals(3, f.modelo)
        assertFalse(f.toString().contains("padaria", ignoreCase = true))
        assertEquals("Oficina Boreal", JSONObject(f.dados).getString("cliente"))
        assertEquals(listOf("Aurora"), copia.restos)
        assertEquals(html, b.arquivo(origem).readText())
        assertEquals(origem, b.dao.todas().single { it.id == origem.id })

        assertEquals(2, b.dao.todas().size)
    }

    @Test fun acervoVoltaComoRascunhoESemDuplicar() = noFundo { b ->
        val a = ficha("a")
        b.salvar(a)
        b.dao.gravar(ficha("r", "Rascunho Fictício", aprovada = false))
        val texto = b.exportar()
        assertEquals(1, JSONObject(texto).getJSONArray("itens").length())
        assertEquals(1, b.analisarAcervo(texto).duplicadas)
        assertTrue(b.analisarAcervo(texto).novos.isEmpty())

        b.excluirComConfirmacao(a.grupo, true)
        b.excluirDefinitivamenteComConfirmacao(a.grupo, true)
        val gravadas = b.gravarImportacao(b.analisarAcervo(texto))
        assertEquals(listOf(a.copy(aprovada = false)), gravadas)
        assertFalse(b.arquivo(a).exists())
    }

    @Test fun conflitoEExclusaoSoMudamComConfirmacao() = noFundo { b ->
        val local = ficha("a")
        b.salvar(local)
        val outro = acervoParaJson(listOf(local.copy(dados = dados("Outro texto"))))
        val analise = b.analisarAcervo(outro)
        assertEquals(1, analise.conflitos.size)

        assertTrue(b.gravarImportacao(analise).isEmpty())
        assertEquals(local, b.dao.todas().single())
        assertTrue(b.arquivo(local).exists())
        assertFalse(b.excluirComConfirmacao(local.grupo, false))
        assertEquals(local, b.dao.todas().single())

        // Caminho antigo da tela: vira cópia separada, sem sobrescrever.
        assertNotEquals(local.id, b.importar(outro).single().id)

        b.gravarImportacao(analise, confirmarSubstituicao = true)
        val trocada = b.dao.todas().single()
        assertEquals("a", trocada.id)
        assertFalse(trocada.aprovada)
        assertFalse(b.arquivo(local).exists())
        assertTrue(b.excluirComConfirmacao(local.grupo, true))
        assertTrue(b.dao.todas().isEmpty())
    }

    @Test fun importacaoRecusaAdulteracaoECaminho() {
        val texto = acervoParaJson(listOf(ficha("a")))
        assertThrows(IllegalArgumentException::class.java) { analisarAcervo(texto.replace("Aurora", "Outra"), emptyList()) }
        assertThrows(Exception::class.java) { analisarAcervo(texto.dropLast(20), emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { analisarAcervo("[]", emptyList()) }

        val ruins = acervoParaJson(
            listOf(
                ficha("../fora"),
                ficha("b", "CNPJ 12.345.678/0001-95"),
                ficha("c", d = dados("CPF 123.456.789-09")),
                ficha("d", d = "{}"),
                ficha("e"),
                ficha("f")
            )
        )
        val r = analisarAcervo(ruins, emptyList())
        assertEquals(listOf(1, 4), r.rejeitados.map { it.posicao })
        assertEquals(listOf("b", "c", "e"), r.novos.map { it.id })
        assertEquals(1, r.duplicadas)
    }

    @Test fun listaAntigaContinuaImportavelEGrupoDeOutroClienteFicaIsolado() {
        val antigo = JSONArray().put(
            JSONObject().put("grupo", "g-a").put("cliente", "Outro Cliente").put("produto", "Consórcio")
                .put("versao", 1).put("dados", dados()).put("data", 5)
        ).toString()
        val r = analisarAcervo(antigo, listOf(ficha("a")))
        val f = r.novos.single()
        assertNotEquals("g-a", f.grupo)
        assertEquals(1, f.prompt)
        assertFalse(f.aprovada)
    }

    @Test fun buscaVaziaFiltraPorProdutoEEstadoEBuscaPorDataMantemFormato() {
        val fichas = (1..500).map { i ->
            ficha(
                id = "f-$i",
                cliente = "Cliente Fictício $i",
                aprovada = i % 2 == 0,
                produto = if (i % 3 == 0) "Antecipação" else "Consórcio"
            )
        }
        val vazia = buscarAcervo(fichas, FiltroAcervo(texto = "   ", produto = "Antecipação", estado = EstadoAcervo.APROVADO)) { true }
        val itens = (vazia as ResultadoBusca.Itens).itens
        assertEquals(fichas.count { it.produto == "Antecipação" && it.aprovada }, itens.size)

        val esperadoData = java.time.Instant.ofEpochMilli(1_700_000_000_000)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu", java.util.Locale.ROOT))
        val porData = buscarAcervo(
            listOf(ficha("f-1", cliente = "Padaria Alfa"), ficha("f-2", cliente = "Oficina Beta")),
            FiltroAcervo(texto = "$esperadoData beta")
        ) { true }
        assertEquals(listOf("f-2"), (porData as ResultadoBusca.Itens).itens.map { it.atual.id })
    }

    @Test fun migracaoVersao2Para3PreservaFichasPreferenciasRevisoesEAprovacoes() {
        val arquivo = contexto.getDatabasePath("biblioteca.db").apply { parentFile!!.mkdirs() }
        val revisaoJson = Revisao("r1", "g1", 1, null, Conteudo("Texto", emptyList(), mapOf("valor" to 1000.0), emptyList())).paraJson()
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            db.execSQL("CREATE TABLE `Ficha` (`id` TEXT NOT NULL, `grupo` TEXT NOT NULL, `produto` TEXT NOT NULL, `cliente` TEXT NOT NULL, `versao` INTEGER NOT NULL, `dados` TEXT NOT NULL, `data` INTEGER NOT NULL, `prompt` INTEGER NOT NULL, `modelo` INTEGER NOT NULL, `aprovada` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Preferencia` (`chave` TEXT NOT NULL, `valor` TEXT NOT NULL, PRIMARY KEY(`chave`))")
            db.execSQL("CREATE TABLE `RevisaoGravada` (`id` TEXT NOT NULL, `atendimentoId` TEXT NOT NULL, `numero` INTEGER NOT NULL, `origemId` TEXT, `conteudo` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Aprovacao` (`atendimentoId` TEXT NOT NULL, `revisaoId` TEXT NOT NULL, PRIMARY KEY(`atendimentoId`))")
            db.execSQL("INSERT INTO Ficha VALUES ('f1','g1','Consórcio','Padaria Aurora Ltda',1,'{}',10,10,9,1)")
            db.execSQL("INSERT INTO Preferencia VALUES ('tema','Claro')")
            db.execSQL("INSERT INTO RevisaoGravada VALUES ('r1','g1',1,NULL,?)", arrayOf(revisaoJson))
            db.execSQL("INSERT INTO Aprovacao VALUES ('g1','r1')")
            db.version = 2
        }
        noFundo { b ->
            val f = b.dao.todas().single()
            assertEquals("f1", f.id)
            assertNull(f.excluidaEm)
            assertTrue(b.dao.lixeira().isEmpty())
            assertEquals(Preferencia("tema", "Claro"), b.dao.preferencias().single())
            assertEquals(1, b.revisoes.listar("g1").size)
            assertEquals("r1", b.revisoes.aprovada("g1"))
        }
    }

    @Test fun migracaoVersao3Para4PreservaDadosECriaIndices() {
        val arquivo = contexto.getDatabasePath("biblioteca.db").apply { parentFile!!.mkdirs() }
        val revisaoJson = Revisao("r1", "g1", 1, null, Conteudo("Texto", emptyList(), mapOf("valor" to 1000.0), emptyList())).paraJson()
        val excluidaEm = 1_800_000_000_000L
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            db.execSQL("CREATE TABLE `Ficha` (`id` TEXT NOT NULL, `grupo` TEXT NOT NULL, `produto` TEXT NOT NULL, `cliente` TEXT NOT NULL, `versao` INTEGER NOT NULL, `dados` TEXT NOT NULL, `data` INTEGER NOT NULL, `prompt` INTEGER NOT NULL, `modelo` INTEGER NOT NULL, `aprovada` INTEGER NOT NULL, `excluidaEm` INTEGER, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Preferencia` (`chave` TEXT NOT NULL, `valor` TEXT NOT NULL, PRIMARY KEY(`chave`))")
            db.execSQL("CREATE TABLE `RevisaoGravada` (`id` TEXT NOT NULL, `atendimentoId` TEXT NOT NULL, `numero` INTEGER NOT NULL, `origemId` TEXT, `conteudo` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Aprovacao` (`atendimentoId` TEXT NOT NULL, `revisaoId` TEXT NOT NULL, PRIMARY KEY(`atendimentoId`))")
            db.execSQL("INSERT INTO Ficha VALUES ('f1','g1','Consórcio','Padaria Aurora Ltda',1,'{}',10,10,9,1,NULL)")
            db.execSQL("INSERT INTO Ficha VALUES ('f2','g2','Consórcio','Oficina Boreal',1,'{}',20,10,9,1,$excluidaEm)")
            db.execSQL("INSERT INTO Preferencia VALUES ('tema','Claro')")
            db.execSQL("INSERT INTO RevisaoGravada VALUES ('r1','g1',1,NULL,?)", arrayOf(revisaoJson))
            db.execSQL("INSERT INTO Aprovacao VALUES ('g1','r1')")
            db.version = 3
        }
        noFundo { b ->
            val ativa = b.dao.todas().single()
            assertEquals("f1", ativa.id)
            assertNull(ativa.excluidaEm)
            val lixeira = b.dao.lixeira().single()
            assertEquals("f2", lixeira.id)
            assertEquals(excluidaEm, lixeira.excluidaEm)
            assertEquals(Preferencia("tema", "Claro"), b.dao.preferencias().single())
            assertEquals(1, b.revisoes.listar("g1").size)
            assertEquals("r1", b.revisoes.aprovada("g1"))

            val indices = mutableSetOf<String>()
            b.db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                while (cursor.moveToNext()) {
                    indices += cursor.getString(0)
                }
            }
            assertTrue(indices.contains("index_Ficha_grupo"))
            assertTrue(indices.contains("index_Ficha_excluidaEm"))
            assertTrue(indices.contains("index_RevisaoGravada_atendimentoId"))
        }
    }

    @Test fun expurgoEEsvaziamentoComMaisDeMilGruposFatiaLotesEPreservaGruposMistos() = noFundo { b ->
        val t0 = 1_800_000_000_000L
        val conteudo = Conteudo("Revisão em lote", emptyList(), mapOf("valor" to 1000.0), emptyList())

        fun popularLixeiraGrande(prefixo: String, totalOrfaos: Int, totalMistos: Int, excluidaEm: Long) {
            b.db.runInTransaction {
                for (i in 1..totalOrfaos) {
                    val g = "$prefixo-orfao-$i"
                    b.dao.gravar(ficha("$prefixo-o-$i", grupo = g).copy(excluidaEm = excluidaEm))
                    val revId = "rev-$g"
                    b.db.revisoes().gravar(RevisaoGravada(revId, g, 1, null, Revisao(revId, g, 1, null, conteudo).paraJson()))
                    b.db.revisoes().aprovar(Aprovacao(g, revId))
                }
                for (i in 1..totalMistos) {
                    val g = "$prefixo-misto-$i"
                    b.dao.gravar(ficha("$prefixo-ma-$i", grupo = g, versao = 1))
                    b.dao.gravar(ficha("$prefixo-ml-$i", grupo = g, versao = 2).copy(excluidaEm = excluidaEm))
                    val revId = "rev-$g"
                    b.db.revisoes().gravar(RevisaoGravada(revId, g, 1, null, Revisao(revId, g, 1, null, conteudo).paraJson()))
                    b.db.revisoes().aprovar(Aprovacao(g, revId))
                }
            }
        }

        // 1. Expurgo automático com 1.050 grupos vencidos (> limite de 999 variáveis do SQLite)
        popularLixeiraGrande("exp", totalOrfaos = 1030, totalMistos = 20, excluidaEm = t0)
        assertEquals(1050, b.expurgarLixeiraExpirada(agora = t0 + 30 * MS_POR_DIA))
        assertTrue(b.dao.lixeira().isEmpty())
        assertEquals(20, b.dao.todas().size)
        for (i in listOf(1, 500, 501, 1000, 1030)) {
            val g = "exp-orfao-$i"
            assertTrue(b.revisoes.listar(g).isEmpty())
            assertNull(b.revisoes.aprovada(g))
        }
        for (i in listOf(1, 10, 20)) {
            val g = "exp-misto-$i"
            assertEquals(1, b.revisoes.listar(g).size)
            assertEquals("rev-$g", b.revisoes.aprovada(g))
        }

        // 2. Esvaziar lixeira com 1.050 grupos (> limite de 999 variáveis do SQLite)
        popularLixeiraGrande("esv", totalOrfaos = 1030, totalMistos = 20, excluidaEm = t0 + 10 * MS_POR_DIA)
        assertEquals(1050, b.esvaziarLixeira())
        assertTrue(b.dao.lixeira().isEmpty())
        assertEquals(40, b.dao.todas().size)
        for (i in listOf(1, 500, 501, 1000, 1030)) {
            val g = "esv-orfao-$i"
            assertTrue(b.revisoes.listar(g).isEmpty())
            assertNull(b.revisoes.aprovada(g))
        }
        for (i in listOf(1, 10, 20)) {
            val g = "esv-misto-$i"
            assertEquals(1, b.revisoes.listar(g).size)
            assertEquals("rev-$g", b.revisoes.aprovada(g))
        }
    }

    @Test fun lixeiraMoveTodasAsVersoesRestauraEApagaDefinitivamente() = noFundo { b ->
        val v1 = ficha("v1", cliente = "Padaria Aurora Ltda", aprovada = true, versao = 1, grupo = "g-aurora")
        val v2 = ficha("v2", cliente = "Padaria Aurora Ltda", aprovada = false, versao = 2, grupo = "g-aurora")
        val ativa = ficha("a1", cliente = "Oficina Boreal", aprovada = true, versao = 1, grupo = "g-boreal")
        b.salvar(v1)
        b.dao.gravar(v2)
        b.salvar(ativa)
        val htmlOriginal = b.arquivo(v1).readText()
        val historico = Historico(b.revisoes, "g-aurora") { "rev-1" }
        val rev = historico.iniciar(Conteudo("Explicação inicial", emptyList(), mapOf("valor" to 1000.0), emptyList()))
        historico.aprovar(rev.id)

        val instante = 1_800_000_000_000L
        assertTrue(b.excluirComConfirmacao("g-aurora", true, agora = instante))

        // Sai da biblioteca ativa, busca e sugestões, mas preserva revisões, aprovação e HTML.
        assertEquals(listOf("a1"), b.dao.todas().map { it.id })
        assertEquals(ResultadoBusca.SemResultado, b.buscar(FiltroAcervo("Aurora")))
        assertEquals(listOf("v2", "v1"), b.dao.lixeira().map { it.id })
        assertTrue(b.dao.lixeira().all { it.excluidaEm == instante })
        assertEquals(htmlOriginal, b.arquivo(v1).readText())
        assertEquals("rev-1", b.revisoes.aprovada("g-aurora"))
        assertEquals(1, b.revisoes.listar("g-aurora").size)

        // Restaurar devolve todas as versões, histórico, aprovação e HTML.
        assertTrue(b.restaurarDaLixeira("g-aurora"))
        assertTrue(b.dao.lixeira().isEmpty())
        assertEquals(setOf("v1", "v2", "a1"), b.dao.todas().map { it.id }.toSet())
        assertTrue(b.dao.todas().all { it.excluidaEm == null })
        assertEquals(htmlOriginal, b.arquivo(v1).readText())
        assertEquals("rev-1", b.revisoes.aprovada("g-aurora"))

        // Mover novamente e apagar definitivamente exige confirmação e remove tudo.
        assertTrue(b.excluirComConfirmacao("g-aurora", true, agora = instante))
        assertFalse(b.excluirDefinitivamenteComConfirmacao("g-aurora", false))
        assertEquals(2, b.dao.lixeira().size)
        assertTrue(b.arquivo(v1).exists())

        assertTrue(b.excluirDefinitivamenteComConfirmacao("g-aurora", true))
        assertTrue(b.dao.lixeira().isEmpty())
        assertFalse(b.arquivo(v1).exists())
        assertTrue(b.revisoes.listar("g-aurora").isEmpty())
        assertNull(b.revisoes.aprovada("g-aurora"))
    }

    @Test fun esvaziarLixeiraEExpurgoDe30DiasRemovemArquivosERegistros() = noFundo { b ->
        val antiga = ficha("antiga", cliente = "Cliente Antigo", aprovada = true, grupo = "g-antiga")
        val recente = ficha("recente", cliente = "Cliente Recente", aprovada = true, grupo = "g-recente")
        b.salvar(antiga)
        b.salvar(recente)

        val t0 = 1_800_000_000_000L
        assertTrue(b.excluirComConfirmacao("g-antiga", true, agora = t0))
        assertTrue(b.excluirComConfirmacao("g-recente", true, agora = t0 + 10 * MS_POR_DIA))

        // Após 30 dias da antiga (20 dias da recente), carregarInicial expurga apenas a antiga.
        val ativas = b.carregarInicial(agora = t0 + 30 * MS_POR_DIA)
        assertTrue(ativas.isEmpty())
        assertFalse(b.arquivo(antiga).exists())
        assertTrue(b.arquivo(recente).exists())
        assertEquals(listOf("recente"), b.dao.lixeira().map { it.id })

        // Esvaziar lixeira exige confirmação e remove o restante.
        assertEquals(0, b.esvaziarLixeiraComConfirmacao(false))
        assertEquals(1, b.dao.lixeira().size)
        assertEquals(1, b.esvaziarLixeiraComConfirmacao(true))
        assertTrue(b.dao.lixeira().isEmpty())
        assertFalse(b.arquivo(recente).exists())
    }

    @Test fun lixeiraFicaForaDoBackupPortavelEEClassificadaNoEspaco() = noFundo { b ->
        val ativa = ficha("ativa", cliente = "Oficina Boreal", aprovada = true, grupo = "g-ativa")
        val apagada = ficha("apagada", cliente = "Padaria Aurora", aprovada = true, grupo = "g-apagada")
        b.salvar(ativa)
        b.salvar(apagada)
        b.dao.definir(Preferencia(CHAVE_FAVORITOS, gravarFavoritos(setOf("g-ativa", "g-apagada"))))
        assertTrue(b.excluirComConfirmacao("g-apagada", true, agora = 1_800_000_000_000L))

        val pacote = exportarPortavel(b.acervoLocal())
        assertEquals(1, pacote.fichas)
        assertEquals(1, pacote.favoritos)
        assertTrue(pacote.texto.contains("Oficina Boreal"))
        assertFalse(pacote.texto.contains("Padaria Aurora"))

        val medicao = medirAreaDoApp(contexto, b)
        val porCategoria = medicao.usos.associate { it.categoria to it.bytes }
        assertTrue((porCategoria[CategoriaEspaco.LIXEIRA] ?: 0L) > 0L)
        assertTrue((porCategoria[CategoriaEspaco.HTML_CONGELADO] ?: 0L) > 0L)
        assertEquals(0L, porCategoria[CategoriaEspaco.OUTROS] ?: 0L)
    }

    @Test fun calculoDeDiasRestantesNaLixeira() {
        val t0 = 1_800_000_000_000L
        assertEquals(30, diasRestantesNaLixeira(t0, agora = t0))
        assertEquals(29, diasRestantesNaLixeira(t0, agora = t0 + MS_POR_DIA))
        assertEquals(1, diasRestantesNaLixeira(t0, agora = t0 + 29 * MS_POR_DIA))
        assertEquals(0, diasRestantesNaLixeira(t0, agora = t0 + 30 * MS_POR_DIA))
        assertEquals("Expira em 29 dias", rotuloExpiracaoLixeira(29))
        assertEquals("Expira em 1 dia", rotuloExpiracaoLixeira(1))
        assertEquals("Expira hoje", rotuloExpiracaoLixeira(0))
    }

    @Test fun expurgoEExclusaoDefinitivaDaLixeiraPreservamVersoesAtivasDoMesmoGrupo() = noFundo { b ->
        val t0 = 1_800_000_000_000L
        val ativa = ficha("misto-v1", cliente = "Padaria Aurora", aprovada = true, versao = 1, grupo = "g-misto")
        val expirada = ficha("misto-v2", cliente = "Padaria Aurora", aprovada = true, versao = 2, grupo = "g-misto")
            .copy(excluidaEm = t0)
        val recenteNaLixeira = ficha("misto-v3", cliente = "Padaria Aurora", aprovada = true, versao = 3, grupo = "g-misto")
            .copy(excluidaEm = t0 + 15 * MS_POR_DIA)
        b.salvar(ativa)
        b.salvar(expirada)
        b.salvar(recenteNaLixeira)

        val histMisto = Historico(b.revisoes, "g-misto") { "rev-misto" }
        val revMisto = histMisto.iniciar(Conteudo("Revisão preservada", emptyList(), mapOf("valor" to 1000.0), emptyList()))
        histMisto.aprovar(revMisto.id)

        // 1. Expurgo automático de 30 dias apaga apenas a versão vencida na lixeira.
        val ativasPosExpurgo = b.carregarInicial(agora = t0 + 30 * MS_POR_DIA)
        assertEquals(listOf("misto-v1"), ativasPosExpurgo.map { it.id })
        assertEquals(listOf("misto-v3"), b.dao.lixeira().map { it.id })
        assertTrue(b.arquivo(ativa).exists())
        assertFalse(b.arquivo(expirada).exists())
        assertTrue(b.arquivo(recenteNaLixeira).exists())
        assertEquals("rev-misto", b.revisoes.aprovada("g-misto"))
        assertEquals(1, b.revisoes.listar("g-misto").size)

        // 2. Exclusão definitiva da lixeira apaga apenas a versão na lixeira, mantendo a ativa e revisões.
        assertTrue(b.excluirDefinitivamenteComConfirmacao("g-misto", true))
        assertTrue(b.dao.lixeira().isEmpty())
        assertEquals(listOf("misto-v1"), b.dao.todas().map { it.id })
        assertTrue(b.arquivo(ativa).exists())
        assertFalse(b.arquivo(recenteNaLixeira).exists())
        assertEquals("rev-misto", b.revisoes.aprovada("g-misto"))
        assertEquals(1, b.revisoes.listar("g-misto").size)

        // Chamar novamente sem itens na lixeira do grupo não apaga a versão ativa.
        assertFalse(b.excluirDefinitivamenteComConfirmacao("g-misto", true))
        assertEquals(listOf("misto-v1"), b.dao.todas().map { it.id })
        assertTrue(b.arquivo(ativa).exists())

        // 3. Esvaziar lixeira apaga versões na lixeira de grupo misto e grupo só-lixeira, preservando a ativa.
        val outraNaLixeira = ficha("misto-v4", cliente = "Padaria Aurora", aprovada = true, versao = 4, grupo = "g-misto")
            .copy(excluidaEm = t0 + 20 * MS_POR_DIA)
        val soLixo = ficha("lixo-v1", cliente = "Oficina Boreal", aprovada = true, versao = 1, grupo = "g-so-lixo")
            .copy(excluidaEm = t0 + 20 * MS_POR_DIA)
        b.salvar(outraNaLixeira)
        b.salvar(soLixo)
        val histLixo = Historico(b.revisoes, "g-so-lixo") { "rev-lixo" }
        histLixo.aprovar(histLixo.iniciar(Conteudo("Revisão apagada", emptyList(), mapOf("valor" to 500.0), emptyList())).id)

        assertEquals(2, b.esvaziarLixeiraComConfirmacao(true))
        assertTrue(b.dao.lixeira().isEmpty())
        assertEquals(listOf("misto-v1"), b.dao.todas().map { it.id })
        assertTrue(b.arquivo(ativa).exists())
        assertFalse(b.arquivo(outraNaLixeira).exists())
        assertFalse(b.arquivo(soLixo).exists())
        assertEquals("rev-misto", b.revisoes.aprovada("g-misto"))
        assertTrue(b.revisoes.listar("g-so-lixo").isEmpty())
        assertNull(b.revisoes.aprovada("g-so-lixo"))
    }

    @Test fun analisarAcervoDetectaConflitoComFichaNaLixeira() = noFundo { b ->
        val original = ficha("f-conflito", cliente = "Padaria Aurora", aprovada = true, grupo = "g-conflito")
        b.salvar(original)
        val exportado = acervoParaJson(listOf(original))
        assertTrue(b.excluirComConfirmacao("g-conflito", true, agora = 1_800_000_000_000L))

        val analise = b.analisarAcervo(exportado)
        assertTrue(analise.novos.isEmpty())
        assertEquals(0, analise.duplicadas)
        assertEquals(listOf("f-conflito"), analise.conflitos.map { it.local.id })
        assertTrue(analise.conflitosAtivos.isEmpty())
        assertEquals(listOf("f-conflito"), analise.conflitosNaLixeira.map { it.local.id })

        // Sem confirmar substituição nem restaurar da lixeira, a ficha na lixeira permanece intacta.
        assertTrue(b.gravarImportacao(analise, confirmarSubstituicao = false, restaurarDaLixeira = false).isEmpty())
        assertTrue(b.dao.todas().isEmpty())
        assertEquals(listOf("f-conflito"), b.dao.lixeira().map { it.id })
        assertTrue(b.arquivo(original).exists())

        // Marcar apenas confirmarSubstituicao não tira a ficha da lixeira.
        assertTrue(b.gravarImportacao(analise, confirmarSubstituicao = true, restaurarDaLixeira = false).isEmpty())
        assertTrue(b.dao.todas().isEmpty())
        assertEquals(listOf("f-conflito"), b.dao.lixeira().map { it.id })

        // Marcar restaurarDaLixeira restaura como rascunho ativo.
        val restauradas = b.gravarImportacao(analise, confirmarSubstituicao = false, restaurarDaLixeira = true)
        assertEquals(listOf("f-conflito"), restauradas.map { it.id })
        assertTrue(b.dao.lixeira().isEmpty())
        assertEquals(listOf("f-conflito"), b.dao.todas().map { it.id })
        assertTrue(b.dao.todas().all { !it.aprovada && it.excluidaEm == null })
        assertFalse(b.arquivo(original).exists())
    }
}
