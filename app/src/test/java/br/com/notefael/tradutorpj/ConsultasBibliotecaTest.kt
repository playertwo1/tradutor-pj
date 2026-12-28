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
        override fun gruposExpiradosNaLixeira(limite: Long): List<String> = real.gruposExpiradosNaLixeira(limite)
        override fun gruposNaLixeira(): List<String> = real.gruposNaLixeira()
        override fun idsNaLixeiraDoGrupo(grupo: String): List<String> = real.idsNaLixeiraDoGrupo(grupo)
        override fun idsExpiradosNaLixeira(limite: Long): List<String> = real.idsExpiradosNaLixeira(limite)
        override fun idsNaLixeira(): List<String> = real.idsNaLixeira()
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
    }

    private fun criarAmbiente(nomeBanco: String = "teste-${System.nanoTime()}.db"): AmbienteTeste {
        val sqls = CopyOnWriteArrayList<String>()
        val db = Room.databaseBuilder(contexto, Banco::class.java, nomeBanco)
            .addMigrations(MIGRACAO_1_2, MIGRACAO_2_3)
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

    @Test
    fun benchmarkBibliotecaPopuladaConfirmaMenorLatenciaEMenosBytesLidos() = noFundo {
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
        assertTrue(nsRascunhoDepois < nsRascunhoAntes)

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
        assertTrue(nsExclusaoDepois < nsExclusaoAntes)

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
        assertTrue(nsPontoDepois < nsPontoAntes)

        b.excluir(grupoAlvo)
        assertEquals(b.dao.todas(), estadoSemGrupo)

        println(
            "BENCHMARK(60 fichas, ${bytesTabela / 1024} KiB): " +
                "startup=${nsInicioAntes / 1_000_000}ms(${bytesInicioAntes / 1024}KiB)->${nsInicioDepois / 1_000_000}ms(${bytesInicioDepois / 1024}KiB), " +
                "draft10x=${nsRascunhoAntes / 1_000_000}ms(${bytesRascunhoAntes / 1024}KiB)->${nsRascunhoDepois / 1_000_000}ms(${bytesRascunhoDepois}B), " +
                "delete=${nsExclusaoAntes / 1_000_000}ms(${bytesExclusaoAntes / 1024}KiB)->${nsExclusaoDepois / 1_000_000}ms(${bytesExclusaoDepois}B), " +
                "pointLookup=${nsPontoAntes / 1_000_000}ms(${bytesPontoAntes / 1024}KiB,todas=$leiturasPontoAntes)->${nsPontoDepois / 1_000_000}ms(${bytesPontoDepois / 1024}KiB,todas=$leiturasPontoDepois,porId=$chamadasPorIdDepois,maxVersao=$chamadasMaxVersaoDepois)"
        )
    }
}
