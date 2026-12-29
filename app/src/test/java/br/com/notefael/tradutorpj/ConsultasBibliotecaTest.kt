package br.com.notefael.tradutorpj

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ConsultasBibliotecaTest {
    private val contexto get() = RuntimeEnvironment.getApplication()
    private val bancosAbertos = mutableListOf<Banco>()

    @After
    fun fechar() {
        bancosAbertos.forEach { it.close() }
        bancosAbertos.clear()
    }

    private class CatalogoContado(private val real: Catalogo) : Catalogo {
        val chamadasTodas = AtomicInteger(0)
        val chamadasPorId = AtomicInteger(0)
        val chamadasMaiorVersaoDoGrupo = AtomicInteger(0)
        val chamadasIdsDoGrupo = AtomicInteger(0)
        val chamadasGravar = AtomicInteger(0)
        val chamadasExcluir = AtomicInteger(0)

        fun zerar() {
            chamadasTodas.set(0)
            chamadasPorId.set(0)
            chamadasMaiorVersaoDoGrupo.set(0)
            chamadasIdsDoGrupo.set(0)
            chamadasGravar.set(0)
            chamadasExcluir.set(0)
        }

        override fun todas(): List<Ficha> {
            chamadasTodas.incrementAndGet()
            return real.todas()
        }

        override fun lixeira(): List<Ficha> = real.lixeira()

        override fun porId(id: String): Ficha? {
            chamadasPorId.incrementAndGet()
            return real.porId(id)
        }

        override fun maiorVersaoDoGrupo(grupo: String): Int? {
            chamadasMaiorVersaoDoGrupo.incrementAndGet()
            return real.maiorVersaoDoGrupo(grupo)
        }

        override fun idsDoGrupo(grupo: String): List<String> {
            chamadasIdsDoGrupo.incrementAndGet()
            return real.idsDoGrupo(grupo)
        }

        override fun moverParaLixeira(grupo: String, excluidaEm: Long): Int = real.moverParaLixeira(grupo, excluidaEm)
        override fun restaurarDaLixeira(grupo: String): Int = real.restaurarDaLixeira(grupo)
        override fun itensExpiradosNaLixeira(limite: Long): List<IdEGrupo> = real.itensExpiradosNaLixeira(limite)
        override fun itensNaLixeira(): List<IdEGrupo> = real.itensNaLixeira()
        override fun gruposExistentes(grupos: List<String>): List<String> = real.gruposExistentes(grupos)
        override fun idsNaLixeiraDoGrupo(grupo: String): List<String> = real.idsNaLixeiraDoGrupo(grupo)
        override fun excluirDaLixeira(grupo: String): Int = real.excluirDaLixeira(grupo)
        override fun excluirExpiradosDaLixeira(limite: Long): Int = real.excluirExpiradosDaLixeira(limite)
        override fun excluirTodaLixeira(): Int = real.excluirTodaLixeira()

        override fun gravar(item: Ficha) {
            chamadasGravar.incrementAndGet()
            real.gravar(item)
        }

        override fun definir(p: Preferencia) = real.definir(p)
        override fun preferencias(): List<Preferencia> = real.preferencias()

        override fun excluir(grupo: String) {
            chamadasExcluir.incrementAndGet()
            real.excluir(grupo)
        }
    }

    private data class AmbienteTeste(
        val bib: Biblioteca,
        val dao: CatalogoContado,
        val sqls: CopyOnWriteArrayList<String>
    ) {
        fun limparMetricas() {
            dao.zerar()
            sqls.clear()
        }

        fun leiturasCompletasSql(): Int = sqls.count { sql ->
            val normalizado = sql.trim()
            normalizado.startsWith("SELECT * FROM Ficha", ignoreCase = true) &&
                (!normalizado.contains(" WHERE ", ignoreCase = true) || normalizado.contains("WHERE excluidaEm IS NULL", ignoreCase = true))
        }

        fun consultasDadosSql(): List<String> = sqls.filter { sql ->
            val normalizado = sql.trim().uppercase()
            val ehDmlOuSelect = normalizado.startsWith("SELECT ") ||
                normalizado.startsWith("DELETE ") ||
                normalizado.startsWith("UPDATE ") ||
                normalizado.startsWith("INSERT ")
            ehDmlOuSelect &&
                normalizado != "SELECT CHANGES()" &&
                !normalizado.contains("ROOM_TABLE_MODIFICATION_LOG")
        }
    }

    private fun criarAmbiente(nomeBanco: String = "teste-${System.nanoTime()}.db"): AmbienteTeste {
        val sqls = CopyOnWriteArrayList<String>()
        val db = Room.databaseBuilder(contexto, Banco::class.java, nomeBanco)
            .addMigrations(MIGRACAO_1_2, MIGRACAO_2_3, MIGRACAO_3_4)
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ -> sqls.add(sql) },
                Executor { it.run() }
            )
            .build()
        bancosAbertos += db
        val contado = CatalogoContado(db.catalogo())
        return AmbienteTeste(Biblioteca(contexto, db, contado), contado, sqls)
    }

    private fun <T> noFundo(acao: () -> T): T {
        val executor = Executors.newSingleThreadExecutor()
        try {
            return executor.submit(Callable { acao() }).get()
        } finally {
            executor.shutdown()
        }
    }

    private fun dadosFicha(valor: Int = 1000, preenchimento: Int = 0): String {
        val o = JSONObject()
            .put("explicacao", "Plano fictício de estudo")
            .put("risco", "Sem garantia")
            .put("fonte", "Exemplo fictício")
            .put("formula", "v/n")
            .put("calculo", "$valor/10")
            .put("valor", valor)
            .put("prazo", 10)
            .put("taxa", 1)
        if (preenchimento > 0) {
            o.put(
                "visual",
                JSONObject()
                    .put("html", "<p>" + "a".repeat(preenchimento) + "</p>")
                    .put("css", "p{color:#111}")
                    .put("js", "")
            )
        }
        return o.toString()
    }

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        cliente: String = "Empresa Fictícia $id",
        versao: Int = 1,
        data: Long = 1_700_000_000_000L,
        aprovada: Boolean = false,
        dados: String = dadosFicha()
    ) = Ficha(id, grupo, "Consórcio", cliente, versao, dados, data, promptVersao, modeloVersao, aprovada)

    @Test
    fun estadoIncrementalEspelhaCatalogoTodasEmInsercaoEdicaoAprovacaoRenomeacaoEExclusao() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib
        var lista = emptyList<Ficha>()

        // 1. Inserções fora de ordem temporal e com empate de timestamp
        val f1 = ficha("f1", grupo = "g1", data = 1_000L)
        val f2 = ficha("f2", grupo = "g2", data = 3_000L)
        val f3 = ficha("f3", grupo = "g1", versao = 2, data = 2_000L)
        val f4 = ficha("f4", grupo = "g3", data = 2_000L)
        for (item in listOf(f1, f2, f3, f4)) {
            b.dao.gravar(item)
            lista = atualizarListaComFicha(lista, item)
            assertEquals(b.dao.todas(), lista)
        }

        // 2. Edição de rascunho existente (mesmo id e mesmo timestamp)
        val f3Editada = f3.copy(dados = dadosFicha(valor = 2500))
        b.dao.gravar(f3Editada)
        lista = atualizarListaComFicha(lista, f3Editada)
        assertEquals(b.dao.todas(), lista)

        // 3. Aprovação com atualização de timestamp
        val congelado = congelar(f3Editada, f3Editada.dadosDoLeitor(), agora = 4_000L)
        b.aprovarCongelado(congelado)
        lista = atualizarListaComFicha(lista, congelado.ficha)
        assertEquals(b.dao.todas(), lista)

        // 4. Troca de cliente (nova ficha em grupo novo, mantendo origem)
        val copia = b.trocarCliente(congelado.ficha, "Oficina Boreal")
        lista = atualizarListaComFicha(lista, copia.ficha)
        assertEquals(b.dao.todas(), lista)

        // 5. Exclusão de grupo com múltiplas versões
        b.excluir("g1")
        lista = removerGrupoDaLista(lista, "g1")
        assertEquals(b.dao.todas(), lista)
        assertTrue(lista.none { it.grupo == "g1" })
    }

    @Test
    fun aberturaInicialLeTabelaUmaVezEConcluiPendenciasDeArquivo() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib

        val aprovadaPendente = ficha("ap-1", grupo = "g-ap", data = 2_000L, aprovada = true)
        val rascunhoComTemp = ficha("ra-1", grupo = "g-ra", data = 1_000L, aprovada = false)
        b.dao.gravar(aprovadaPendente)
        b.dao.gravar(rascunhoComTemp)

        val tempAprovada = File(contexto.filesDir, nomeTemp(aprovadaPendente.id)).apply {
            writeText("<html>congelado-pendente</html>")
        }
        val tempRascunho = File(contexto.filesDir, nomeTemp(rascunhoComTemp.id)).apply {
            writeText("<html>lixo-rascunho</html>")
        }

        amb.limparMetricas()
        val carregada = b.carregarInicial()

        assertEquals(1, amb.dao.chamadasTodas.get())
        assertEquals(1, amb.leiturasCompletasSql())
        assertEquals(listOf("ap-1", "ra-1"), carregada.map { it.id })
        assertFalse(tempAprovada.exists())
        assertEquals("<html>congelado-pendente</html>", b.arquivo(aprovadaPendente).readText())
        assertFalse(tempRascunho.exists())
        assertFalse(b.arquivo(rascunhoComTemp).exists())
    }

    @Test
    fun exclusaoDeGrupoUsaConsultaAlvoSemLerTabelaCompletaEApagaArquivosDoGrupo() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib

        val alvoV1 = ficha("alvo-1", grupo = "g-alvo", versao = 1, data = 1_000L, aprovada = true)
        val alvoV2 = ficha("alvo-2", grupo = "g-alvo", versao = 2, data = 2_000L, aprovada = false)
        val outro = ficha("outro-1", grupo = "g-outro", versao = 1, data = 3_000L, aprovada = true)

        listOf(alvoV1, alvoV2, outro).forEach { f ->
            b.dao.gravar(f)
            b.arquivo(f).writeText("<html>${f.id}</html>")
            File(contexto.filesDir, nomeTemp(f.id)).writeText("<html>temp-${f.id}</html>")
        }

        amb.limparMetricas()
        b.excluir("g-alvo")

        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(1, amb.dao.chamadasIdsDoGrupo.get())
        assertTrue(amb.sqls.any { it.contains("SELECT id FROM Ficha WHERE grupo=", ignoreCase = true) })

        assertFalse(b.arquivo(alvoV1).exists())
        assertFalse(File(contexto.filesDir, nomeTemp(alvoV1.id)).exists())
        assertFalse(b.arquivo(alvoV2).exists())
        assertFalse(File(contexto.filesDir, nomeTemp(alvoV2.id)).exists())

        assertTrue(b.arquivo(outro).exists())
        assertTrue(File(contexto.filesDir, nomeTemp(outro.id)).exists())
        assertEquals(listOf(outro), b.dao.todas())
    }

    @Test
    fun salvamentoContinuoDeRascunhoNaoExecutaLeituraCompletaDaTabela() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib

        val existente = ficha("fixa-1", grupo = "g-fixa", data = 1_000L, aprovada = true)
        val rascunho = ficha("draft-1", grupo = "g-draft", data = 2_000L, aprovada = false)
        b.dao.gravar(existente)
        b.dao.gravar(rascunho)

        var lista = b.carregarInicial()
        amb.limparMetricas()

        runBlocking {
            repeat(5) { passo ->
                val editado = rascunho.copy(dados = dadosFicha(valor = 1_500 + passo * 100))
                Biblioteca.emOrdem { b.dao.gravar(editado) }
                lista = atualizarListaComFicha(lista, editado)
            }
        }

        assertEquals(5, amb.dao.chamadasGravar.get())
        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(b.dao.todas(), lista)
    }

    @Test
    fun aprovarCongeladoUsaBuscaPorIdSemLeituraCompletaInclusiveNoRollback() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib

        val outra = ficha("outra-1", grupo = "g-outra", data = 1_000L, aprovada = true)
        val rascunho = ficha("aprov-1", grupo = "g-aprov", data = 2_000L, aprovada = false)
        b.dao.gravar(outra)
        b.dao.gravar(rascunho)

        // 1. Aprovação bem-sucedida sem leitura completa
        val congelado = congelar(rascunho, rascunho.dadosDoLeitor(), agora = 3_000L)
        amb.limparMetricas()
        b.aprovarCongelado(congelado)

        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(1, amb.dao.chamadasPorId.get())
        assertTrue(amb.sqls.any { it.contains("SELECT * FROM Ficha WHERE id = ?", ignoreCase = true) })
        assertEquals(congelado.ficha, b.dao.porId(rascunho.id))

        // 2. Rollback com registro anterior existente no banco
        val antesRollback = b.dao.porId(rascunho.id)!!
        val congeladoFalho = congelar(
            antesRollback,
            JSONObject(antesRollback.dadosDoLeitor()).put("valor", 4_500).toString(),
            agora = 4_000L
        )
        val destinoExistente = b.arquivo(rascunho).apply {
            delete()
            mkdirs()
        }
        File(destinoExistente, "bloqueio").writeText("x")
        try {
            amb.limparMetricas()
            val erro = assertThrows(IllegalStateException::class.java) { b.aprovarCongelado(congeladoFalho) }
            assertEquals("Falha ao salvar (arquivo-final)", erro.message)
            assertEquals(0, amb.dao.chamadasTodas.get())
            assertEquals(0, amb.leiturasCompletasSql())
            assertEquals(1, amb.dao.chamadasPorId.get())
            assertEquals(antesRollback, b.dao.porId(rascunho.id))
        } finally {
            destinoExistente.deleteRecursively()
        }

        // 3. Rollback quando porId não encontra registro anterior (ficha nova)
        val nova = ficha("aprov-nova", grupo = "g-nova", data = 5_000L, aprovada = false)
        val congeladoNovo = congelar(nova, nova.dadosDoLeitor(), agora = 6_000L)
        val destinoNovo = b.arquivo(nova).apply { mkdirs() }
        File(destinoNovo, "bloqueio").writeText("x")
        try {
            amb.limparMetricas()
            val erro = assertThrows(IllegalStateException::class.java) { b.aprovarCongelado(congeladoNovo) }
            assertEquals("Falha ao salvar (arquivo-final)", erro.message)
            assertEquals(0, amb.dao.chamadasTodas.get())
            assertEquals(0, amb.leiturasCompletasSql())
            assertEquals(1, amb.dao.chamadasPorId.get())
            assertEquals(congeladoNovo.ficha.copy(aprovada = false), b.dao.porId(nova.id))
        } finally {
            destinoNovo.deleteRecursively()
        }
    }

    @Test
    fun relerDoAcervoUsaBuscaPorIdSemLeituraCompleta() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib

        val f1 = ficha("reler-1", grupo = "g-1", data = 1_000L, aprovada = true)
        val f2 = ficha("reler-2", grupo = "g-2", data = 2_000L, aprovada = false)
        b.dao.gravar(f1)
        b.dao.gravar(f2)

        amb.limparMetricas()
        val encontrada = runBlocking { relerDoAcervo(f1.id) { b } }
        assertEquals(f1, encontrada)
        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(1, amb.dao.chamadasPorId.get())
        assertTrue(amb.sqls.any { it.contains("SELECT * FROM Ficha WHERE id = ?", ignoreCase = true) })

        amb.limparMetricas()
        val ausente = runBlocking { relerDoAcervo("id-inexistente") { b } }
        assertNull(ausente)
        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(1, amb.dao.chamadasPorId.get())

        // Caminho público com Biblioteca.doProcesso(ctx)
        val processo = Biblioteca.doProcesso(contexto)
        processo.dao.gravar(f1)
        assertEquals(f1, runBlocking { relerDoAcervo(contexto, f1.id) })
        assertNull(runBlocking { relerDoAcervo(contexto, "id-inexistente-processo") })
    }

    @Test
    fun consultasDeRestauracaoDeRevisaoUsamPorIdEMaiorVersaoSemLeituraCompleta() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib

        val v1 = ficha("rev-1", grupo = "g-rev", versao = 1, data = 1_000L, aprovada = true, dados = dadosFicha(valor = 1_200))
        val v3 = ficha("rev-3", grupo = "g-rev", versao = 3, data = 2_000L, aprovada = false, dados = dadosFicha(valor = 3_400))
        val outroGrupo = ficha("outro-9", grupo = "g-outro", versao = 9, data = 3_000L, aprovada = true)
        listOf(v1, v3, outroGrupo).forEach { b.dao.gravar(it) }

        val referenciaTodas = b.dao.todas()
        val esperadoOrigem = referenciaTodas.firstOrNull { it.id == v1.id }
        val esperadoMaxVersao = maxOf(
            v3.versao,
            referenciaTodas.filter { it.grupo == v3.grupo }.maxOfOrNull { it.versao } ?: 0
        )

        amb.limparMetricas()
        val origem = b.dao.porId(v1.id)
        val maxVersao = maxOf(v3.versao, b.dao.maiorVersaoDoGrupo(v3.grupo) ?: 0)

        assertEquals(esperadoOrigem, origem)
        assertEquals(esperadoMaxVersao, maxVersao)
        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(1, amb.dao.chamadasPorId.get())
        assertEquals(1, amb.dao.chamadasMaiorVersaoDoGrupo.get())
        assertTrue(amb.sqls.any { it.contains("SELECT * FROM Ficha WHERE id = ?", ignoreCase = true) })
        assertTrue(amb.sqls.any { it.contains("SELECT MAX(versao) FROM Ficha WHERE grupo = ?", ignoreCase = true) })

        // Caso de borda: id ausente e grupo sem registros na tabela
        val fichaForaDoBanco = ficha("rev-memoria", grupo = "g-sem-linhas", versao = 4, data = 4_000L)
        amb.limparMetricas()
        val origemAusente = b.dao.porId("rev-inexistente")
        val maiorGrupoAusente = b.dao.maiorVersaoDoGrupo(fichaForaDoBanco.grupo)
        val maxVersaoFallback = maxOf(fichaForaDoBanco.versao, maiorGrupoAusente ?: 0)

        assertNull(origemAusente)
        assertNull(maiorGrupoAusente)
        assertEquals(4, maxVersaoFallback)
        assertEquals(0, amb.dao.chamadasTodas.get())
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(1, amb.dao.chamadasPorId.get())
        assertEquals(1, amb.dao.chamadasMaiorVersaoDoGrupo.get())
    }

    private fun executarCenarioBibliotecaPopulada(verificarLatencia: Boolean) = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib
        val totalFichas = 60
        val tamanhoDados = 64 * 1024

        val iniciais = (1..totalFichas).map { i ->
            ficha(
                id = "bench-$i",
                grupo = "grupo-${(i + 1) / 2}",
                versao = if (i % 2 == 0) 2 else 1,
                data = 1_700_000_000_000L + i * 1_000L,
                aprovada = i % 2 == 1,
                dados = dadosFicha(valor = 10_000 + i, preenchimento = tamanhoDados)
            )
        }
        iniciais.forEach { b.dao.gravar(it) }

        val bytesTabela = iniciais.sumOf { it.dados.toByteArray().size.toLong() }

        // 1. Abertura: antes (2x todas) vs depois (carregarInicial = 1x todas)
        amb.limparMetricas()
        val tInicioAntes = System.nanoTime()
        b.dao.todas().onEach { runCatching { b.recuperarPendencia(it) } }
        val listaAntes = b.dao.todas()
        val nsInicioAntes = System.nanoTime() - tInicioAntes
        val leiturasInicioAntes = amb.dao.chamadasTodas.get()
        val bytesInicioAntes = leiturasInicioAntes * bytesTabela

        amb.limparMetricas()
        val tInicioDepois = System.nanoTime()
        var listaDepois = b.carregarInicial()
        val nsInicioDepois = System.nanoTime() - tInicioDepois
        val leiturasInicioDepois = amb.dao.chamadasTodas.get()
        val bytesInicioDepois = leiturasInicioDepois * bytesTabela

        assertEquals(listaAntes, listaDepois)
        assertEquals(2, leiturasInicioAntes)
        assertEquals(1, leiturasInicioDepois)
        assertTrue(bytesInicioDepois < bytesInicioAntes)

        // 2. Salvamento de rascunho (10 edições): antes (gravar + todas) vs depois (gravar + incremental)
        val alvoRascunho = listaDepois.first { !it.aprovada }
        val edicoes = 10

        amb.limparMetricas()
        val tRascunhoAntes = System.nanoTime()
        var estadoAntes = listaDepois
        repeat(edicoes) { k ->
            val editado = alvoRascunho.copy(dados = dadosFicha(valor = 20_000 + k, preenchimento = tamanhoDados))
            b.dao.gravar(editado)
            estadoAntes = b.dao.todas()
        }
        val nsRascunhoAntes = System.nanoTime() - tRascunhoAntes
        val leiturasRascunhoAntes = amb.dao.chamadasTodas.get()
        val bytesRascunhoAntes = leiturasRascunhoAntes * bytesTabela

        amb.limparMetricas()
        val tRascunhoDepois = System.nanoTime()
        var estadoDepois = listaDepois
        repeat(edicoes) { k ->
            val editado = alvoRascunho.copy(dados = dadosFicha(valor = 20_000 + k, preenchimento = tamanhoDados))
            b.dao.gravar(editado)
            estadoDepois = atualizarListaComFicha(estadoDepois, editado)
        }
        val nsRascunhoDepois = System.nanoTime() - tRascunhoDepois
        val leiturasRascunhoDepois = amb.dao.chamadasTodas.get()
        val bytesRascunhoDepois = leiturasRascunhoDepois * bytesTabela

        assertEquals(estadoAntes, estadoDepois)
        assertEquals(edicoes, leiturasRascunhoAntes)
        assertEquals(0, leiturasRascunhoDepois)
        assertEquals(0L, bytesRascunhoDepois)
        if (verificarLatencia) {
            assertTrue(nsRascunhoDepois < nsRascunhoAntes)
        }

        // 3. Exclusão de grupo: antes (todas + filtro) vs depois (idsDoGrupo + removerGrupoDaLista)
        val grupoAlvo = "grupo-1"
        amb.limparMetricas()
        val tExclusaoAntes = System.nanoTime()
        val idsViaTodas = b.dao.todas().filter { it.grupo == grupoAlvo }.map { it.id }
        val nsExclusaoAntes = System.nanoTime() - tExclusaoAntes
        val leiturasExclusaoAntes = amb.dao.chamadasTodas.get()
        val bytesExclusaoAntes = leiturasExclusaoAntes * bytesTabela

        amb.limparMetricas()
        val tExclusaoDepois = System.nanoTime()
        val idsViaAlvo = b.dao.idsDoGrupo(grupoAlvo)
        val estadoSemGrupo = removerGrupoDaLista(estadoDepois, grupoAlvo)
        val nsExclusaoDepois = System.nanoTime() - tExclusaoDepois
        val leiturasExclusaoDepois = amb.dao.chamadasTodas.get()
        val bytesExclusaoDepois = idsViaAlvo.sumOf { it.toByteArray().size.toLong() }

        assertEquals(idsViaTodas.toSet(), idsViaAlvo.toSet())
        assertEquals(1, leiturasExclusaoAntes)
        assertEquals(0, leiturasExclusaoDepois)
        assertTrue(bytesExclusaoDepois < bytesExclusaoAntes / 1000)
        if (verificarLatencia) {
            assertTrue(nsExclusaoDepois < nsExclusaoAntes)
        }

        // 4. Buscas pontuais (porId e maiorVersaoDoGrupo): antes (todas + filtro) vs depois (porId + maiorVersaoDoGrupo)
        val fichaAlvo = estadoDepois.first { it.grupo == grupoAlvo }
        amb.limparMetricas()
        val tPontoAntes = System.nanoTime()
        val porIdAntes = b.dao.todas().find { it.id == fichaAlvo.id }
        val todasRestaurar = b.dao.todas()
        val origemAntes = todasRestaurar.firstOrNull { it.id == fichaAlvo.id }
        val maxVersaoAntes = todasRestaurar.filter { it.grupo == grupoAlvo }.maxOfOrNull { it.versao } ?: 0
        val nsPontoAntes = System.nanoTime() - tPontoAntes
        val leiturasPontoAntes = amb.dao.chamadasTodas.get()
        val bytesPontoAntes = leiturasPontoAntes * bytesTabela

        amb.limparMetricas()
        val tPontoDepois = System.nanoTime()
        val porIdDepois = b.dao.porId(fichaAlvo.id)
        val origemDepois = b.dao.porId(fichaAlvo.id)
        val maxVersaoDepois = b.dao.maiorVersaoDoGrupo(grupoAlvo) ?: 0
        val nsPontoDepois = System.nanoTime() - tPontoDepois
        val leiturasPontoDepois = amb.dao.chamadasTodas.get()
        val chamadasPorIdDepois = amb.dao.chamadasPorId.get()
        val chamadasMaxVersaoDepois = amb.dao.chamadasMaiorVersaoDoGrupo.get()
        val bytesPontoDepois =
            (porIdDepois?.dados?.toByteArray()?.size?.toLong() ?: 0L) +
                (origemDepois?.dados?.toByteArray()?.size?.toLong() ?: 0L) +
                Int.SIZE_BYTES.toLong()

        assertEquals(porIdAntes, porIdDepois)
        assertEquals(origemAntes, origemDepois)
        assertEquals(maxVersaoAntes, maxVersaoDepois)
        assertEquals(2, leiturasPontoAntes)
        assertEquals(0, leiturasPontoDepois)
        assertEquals(0, amb.leiturasCompletasSql())
        assertEquals(2, chamadasPorIdDepois)
        assertEquals(1, chamadasMaxVersaoDepois)
        assertTrue(bytesPontoDepois < bytesPontoAntes / 20)
        if (verificarLatencia) {
            assertTrue(nsPontoDepois < nsPontoAntes)
        }

        b.excluir(grupoAlvo)
        assertEquals(b.dao.todas(), estadoSemGrupo)

        if (verificarLatencia) {
            println(
                "BENCHMARK(60 fichas, ${bytesTabela / 1024} KiB): " +
                    "startup=${nsInicioAntes / 1_000_000}ms(${bytesInicioAntes / 1024}KiB)->${nsInicioDepois / 1_000_000}ms(${bytesInicioDepois / 1024}KiB), " +
                    "draft10x=${nsRascunhoAntes / 1_000_000}ms(${bytesRascunhoAntes / 1024}KiB)->${nsRascunhoDepois / 1_000_000}ms(${bytesRascunhoDepois}B), " +
                    "delete=${nsExclusaoAntes / 1_000_000}ms(${bytesExclusaoAntes / 1024}KiB)->${nsExclusaoDepois / 1_000_000}ms(${bytesExclusaoDepois}B), " +
                    "pointLookup=${nsPontoAntes / 1_000_000}ms(${bytesPontoAntes / 1024}KiB,todas=$leiturasPontoAntes)->${nsPontoDepois / 1_000_000}ms(${bytesPontoDepois / 1024}KiB,todas=$leiturasPontoDepois,porId=$chamadasPorIdDepois,maxVersao=$chamadasMaxVersaoDepois)"
            )
        }
    }

    @Test
    fun bibliotecaPopuladaConfirmaMenosConsultasEMenosBytesLidos() = executarCenarioBibliotecaPopulada(verificarLatencia = false)

    @Category(BenchmarkLocal::class)
    @Test
    fun benchmarkBibliotecaPopuladaConfirmaMenorLatenciaEMenosBytesLidos() = executarCenarioBibliotecaPopulada(verificarLatencia = true)

    @Test
    fun expurgoEEsvaziamentoDaLixeiraExecutamConsultasEmLoteLimitadas() = noFundo {
        val amb = criarAmbiente()
        val b = amb.bib
        val t0 = 1_800_000_000_000L
        val conteudo = Conteudo("Explicação fictícia", emptyList(), mapOf("valor" to 1000.0), emptyList())

        fun gravarRevisaoEAprovacao(grupo: String, sufixo: String) {
            val revId = "rev-$grupo-$sufixo"
            b.db.revisoes().gravar(RevisaoGravada(revId, grupo, 1, null, Revisao(revId, grupo, 1, null, conteudo).paraJson()))
            b.db.revisoes().aprovar(Aprovacao(grupo, revId))
        }

        // 40 grupos só-lixeira vencidos, 10 grupos mistos vencidos, 10 grupos só-lixeira recentes, 5 grupos ativos
        b.db.runInTransaction {
            for (i in 1..40) {
                val g = "g-exp-$i"
                val f = ficha("exp-$i", grupo = g, aprovada = true).copy(excluidaEm = t0)
                b.dao.gravar(f)
                b.arquivo(f).writeText("<html>$g</html>")
                File(contexto.filesDir, nomeTemp(f.id)).writeText("<html>tmp-$g</html>")
                gravarRevisaoEAprovacao(g, "1")
            }
            for (i in 1..10) {
                val g = "g-misto-$i"
                val ativa = ficha("misto-ativa-$i", grupo = g, versao = 1, aprovada = true)
                val expirada = ficha("misto-exp-$i", grupo = g, versao = 2, aprovada = true).copy(excluidaEm = t0)
                b.dao.gravar(ativa)
                b.dao.gravar(expirada)
                b.arquivo(ativa).writeText("<html>ativa-$g</html>")
                b.arquivo(expirada).writeText("<html>exp-$g</html>")
                File(contexto.filesDir, nomeTemp(expirada.id)).writeText("<html>tmp-$g</html>")
                gravarRevisaoEAprovacao(g, "1")
            }
            for (i in 1..10) {
                val g = "g-rec-$i"
                val f = ficha("rec-$i", grupo = g, aprovada = true).copy(excluidaEm = t0 + 15 * MS_POR_DIA)
                b.dao.gravar(f)
                b.arquivo(f).writeText("<html>$g</html>")
                gravarRevisaoEAprovacao(g, "1")
            }
            for (i in 1..5) {
                val g = "g-ativo-$i"
                b.dao.gravar(ficha("ativo-$i", grupo = g, aprovada = true))
                gravarRevisaoEAprovacao(g, "1")
            }
        }

        // 1. Expurgo automático de 50 grupos vencidos (40 órfãos + 10 mistos) deve rodar no máximo 5 consultas SQL
        amb.limparMetricas()
        val expurgados = b.expurgarLixeiraExpirada(agora = t0 + 30 * MS_POR_DIA)
        val sqlsExpurgo = amb.consultasDadosSql()

        assertEquals(50, expurgados)
        assertTrue("Esperado <= 5 consultas SQL, obtido ${sqlsExpurgo.size}: $sqlsExpurgo", sqlsExpurgo.size <= 5)
        assertEquals(0, amb.dao.chamadasIdsDoGrupo.get())

        for (i in 1..40) {
            val g = "g-exp-$i"
            assertTrue(b.revisoes.listar(g).isEmpty())
            assertNull(b.revisoes.aprovada(g))
            assertFalse(File(contexto.filesDir, "exp-$i.html").exists())
            assertFalse(File(contexto.filesDir, nomeTemp("exp-$i")).exists())
        }
        for (i in 1..10) {
            val g = "g-misto-$i"
            assertEquals(1, b.revisoes.listar(g).size)
            assertEquals("rev-$g-1", b.revisoes.aprovada(g))
            assertTrue(File(contexto.filesDir, "misto-ativa-$i.html").exists())
            assertFalse(File(contexto.filesDir, "misto-exp-$i.html").exists())
            assertFalse(File(contexto.filesDir, nomeTemp("misto-exp-$i")).exists())
        }
        assertEquals(10, b.dao.lixeira().size)

        // 2. Esvaziar lixeira com 10 grupos só-lixeira + 5 grupos mistos deve rodar no máximo 5 consultas SQL
        b.db.runInTransaction {
            for (i in 1..5) {
                val g = "g-misto-$i"
                val extra = ficha("misto-lixo-$i", grupo = g, versao = 3, aprovada = true).copy(excluidaEm = t0 + 20 * MS_POR_DIA)
                b.dao.gravar(extra)
                b.arquivo(extra).writeText("<html>extra-$g</html>")
            }
        }

        amb.limparMetricas()
        val esvaziados = b.esvaziarLixeira()
        val sqlsEsvaziar = amb.consultasDadosSql()

        assertEquals(15, esvaziados)
        assertTrue("Esperado <= 5 consultas SQL, obtido ${sqlsEsvaziar.size}: $sqlsEsvaziar", sqlsEsvaziar.size <= 5)
        assertEquals(0, amb.dao.chamadasIdsDoGrupo.get())
        assertTrue(b.dao.lixeira().isEmpty())

        for (i in 1..10) {
            val g = "g-rec-$i"
            assertTrue(b.revisoes.listar(g).isEmpty())
            assertNull(b.revisoes.aprovada(g))
            assertFalse(File(contexto.filesDir, "rec-$i.html").exists())
        }
        for (i in 1..5) {
            val g = "g-misto-$i"
            assertEquals(1, b.revisoes.listar(g).size)
            assertEquals("rev-$g-1", b.revisoes.aprovada(g))
            assertTrue(File(contexto.filesDir, "misto-ativa-$i.html").exists())
            assertFalse(File(contexto.filesDir, "misto-lixo-$i.html").exists())
        }

        // 3. Lixeira vazia executa apenas 1 SELECT e nenhum IN ()
        amb.limparMetricas()
        assertEquals(0, b.expurgarLixeiraExpirada(agora = t0 + 60 * MS_POR_DIA))
        assertEquals(1, amb.consultasDadosSql().size)

        amb.limparMetricas()
        assertEquals(0, b.esvaziarLixeira())
        assertEquals(1, amb.consultasDadosSql().size)
    }

    @Test
    fun benchmarkExpurgoLixeiraConfirmaReducaoDeConsultasEIndices() = noFundo {
        val totalGruposLixeira = 100
        val totalGruposAtivos = 20
        val t0 = 1_800_000_000_000L
        val conteudo = Conteudo("Explicação de benchmark", emptyList(), mapOf("valor" to 2500.0), emptyList())

        fun popular(b: Biblioteca) {
            b.db.runInTransaction {
                for (i in 1..totalGruposAtivos) {
                    val g = "bench-ativo-$i"
                    b.dao.gravar(ficha("ba-$i", grupo = g, aprovada = true))
                    val revId = "rev-$g"
                    b.db.revisoes().gravar(RevisaoGravada(revId, g, 1, null, Revisao(revId, g, 1, null, conteudo).paraJson()))
                    b.db.revisoes().aprovar(Aprovacao(g, revId))
                }
                for (i in 1..totalGruposLixeira) {
                    val g = "bench-lixo-$i"
                    b.dao.gravar(ficha("bl-$i", grupo = g, aprovada = true).copy(excluidaEm = t0))
                    val revId = "rev-$g"
                    b.db.revisoes().gravar(RevisaoGravada(revId, g, 1, null, Revisao(revId, g, 1, null, conteudo).paraJson()))
                    b.db.revisoes().aprovar(Aprovacao(g, revId))
                }
            }
        }

        fun explainPlan(db: Banco, sql: String): String {
            val linhas = mutableListOf<String>()
            db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN $sql").use { cursor ->
                while (cursor.moveToNext()) {
                    linhas += cursor.getString(cursor.columnCount - 1)
                }
            }
            return linhas.joinToString(" | ")
        }

        // Antes: laço N+1 (3 consultas iniciais + 3 consultas por grupo)
        val ambAntes = criarAmbiente("bench-antes-${System.nanoTime()}.db")
        popular(ambAntes.bib)
        ambAntes.limparMetricas()
        val tAntes = System.nanoTime()
        ambAntes.bib.db.runInTransaction {
            val grupos = mutableListOf<String>()
            ambAntes.bib.db.openHelper.writableDatabase
                .query("SELECT DISTINCT grupo FROM Ficha WHERE excluidaEm IS NOT NULL")
                .use { cursor ->
                    while (cursor.moveToNext()) grupos += cursor.getString(0)
                }
            ambAntes.bib.db.openHelper.writableDatabase
                .query("SELECT id FROM Ficha WHERE excluidaEm IS NOT NULL")
                .use { cursor ->
                    while (cursor.moveToNext()) cursor.getString(0)
                }
            ambAntes.bib.dao.excluirTodaLixeira()
            grupos.forEach { grupo ->
                if (ambAntes.bib.dao.idsDoGrupo(grupo).isEmpty()) {
                    ambAntes.bib.db.revisoes().excluir(grupo)
                    ambAntes.bib.db.revisoes().excluirAprovacao(grupo)
                }
            }
        }
        val msAntes = (System.nanoTime() - tAntes) / 1_000_000.0
        val consultasAntes = ambAntes.consultasDadosSql().size

        // Depois: consultas em lote com índices Room
        val ambDepois = criarAmbiente("bench-depois-${System.nanoTime()}.db")
        popular(ambDepois.bib)

        val planoExcluidaEm = explainPlan(
            ambDepois.bib.db,
            "SELECT id, grupo FROM Ficha WHERE excluidaEm IS NOT NULL AND excluidaEm <= $t0"
        )
        val planoGrupo = explainPlan(
            ambDepois.bib.db,
            "SELECT DISTINCT grupo FROM Ficha WHERE grupo IN ('bench-lixo-1', 'bench-lixo-2')"
        )
        val planoRevisao = explainPlan(
            ambDepois.bib.db,
            "DELETE FROM RevisaoGravada WHERE atendimentoId IN ('bench-lixo-1', 'bench-lixo-2')"
        )

        ambDepois.limparMetricas()
        val tDepois = System.nanoTime()
        val removidos = ambDepois.bib.esvaziarLixeira()
        val msDepois = (System.nanoTime() - tDepois) / 1_000_000.0
        val consultasDepois = ambDepois.consultasDadosSql().size

        assertEquals(totalGruposLixeira, removidos)
        assertEquals(3 + 3 * totalGruposLixeira, consultasAntes)
        assertTrue("Esperado <= 5 consultas SQL, obtido $consultasDepois", consultasDepois <= 5)
        assertTrue("Plano esperado com index_Ficha_excluidaEm: $planoExcluidaEm", planoExcluidaEm.contains("index_Ficha_excluidaEm"))
        assertTrue("Plano esperado com index_Ficha_grupo: $planoGrupo", planoGrupo.contains("index_Ficha_grupo"))
        assertTrue("Plano esperado com index_RevisaoGravada_atendimentoId: $planoRevisao", planoRevisao.contains("index_RevisaoGravada_atendimentoId"))
        assertEquals(totalGruposAtivos, ambDepois.bib.dao.todas().size)
        assertTrue(ambDepois.bib.dao.lixeira().isEmpty())
        assertTrue(ambDepois.bib.revisoes.listar("bench-lixo-1").isEmpty())
        assertNull(ambDepois.bib.revisoes.aprovada("bench-lixo-1"))
        assertEquals(1, ambDepois.bib.revisoes.listar("bench-ativo-1").size)

        println(
            "BENCHMARK(lixeira $totalGruposLixeira grupos): " +
                "queries=$consultasAntes->$consultasDepois, " +
                "tempo=${"%.2f".format(msAntes)}ms->${"%.2f".format(msDepois)}ms, " +
                "planos=[$planoExcluidaEm; $planoGrupo; $planoRevisao]"
        )
    }
}
