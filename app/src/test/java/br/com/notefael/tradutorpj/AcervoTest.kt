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
}
