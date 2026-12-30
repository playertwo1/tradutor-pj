package br.com.notefael.tradutorpj

import android.app.Application
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.json.JSONArray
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
class PortabilidadeExportacaoUnicaTest {
    private var bib: Biblioteca? = null

    @After fun fechar() {
        bib?.db?.close()
    }

    private fun <T> noFundo(acao: (Biblioteca) -> T): T {
        val b = bib ?: Biblioteca(RuntimeEnvironment.getApplication()).also { bib = it }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            return executor.submit(java.util.concurrent.Callable { acao(b) }).get()
        } finally {
            executor.shutdown()
        }
    }

    private fun dados(explicacao: String = "Plano de estudo") = JSONObject()
        .put("explicacao", explicacao)
        .put("risco", "Sem garantia")
        .put("fonte", "Exemplo fictício")
        .put("formula", "v/n")
        .put("calculo", "1000/10")
        .put("valor", 1000)
        .put("prazo", 10)
        .put("taxa", 1)
        .toString()

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        produto: String = "Consórcio",
        cliente: String = "Padaria Aurora Ltda",
        versao: Int = 1,
        aprovada: Boolean = true,
        d: String = dados("Plano $id")
    ) = Ficha(id, grupo, produto, cliente, versao, d, 1_700_000_000_000L, 2, 3, aprovada)

    /** Simula exatamente a implementação anterior (duas passadas + analisarAcervo por registro + re-parse + previaRestauracao). */
    private fun exportarLegadoDuasPassadas(local: AcervoLocal, gruposTemporarios: Set<String> = emptySet()): ByteArray {
        fun montarLegado(): PacotePortavel {
            val permitidas = local.fichas.filter { it.grupo !in gruposTemporarios }
            val validas = permitidas.filter { f ->
                runCatching { analisarAcervo(acervoCompletoParaJson(listOf(f)), emptyList()).rejeitados.isEmpty() }.getOrDefault(false)
            }
            val aprovadas = validas.filter { it.aprovada }
            val rascunhos = validas.filter { !it.aprovada }
            val grupos = validas.map { it.grupo }.toSet()
            val colecoes = EstadoColecoes(
                local.colecoes.colecoes
                    .filter { c -> c.grupos.isEmpty() || c.grupos.any { it in grupos } }
                    .map { it.copy(grupos = it.grupos intersect grupos) }
            )
            val favoritos = local.favoritos intersect grupos

            fun item(tipo: String, id: String, conteudo: String) = JSONObject()
                .put("tipo", tipo).put("id", id).put("sha256", sha256Hex(conteudo)).put("conteudo", conteudo)

            fun serializarLegado(lista: List<Ficha>, tipo: String): List<JSONObject> {
                if (lista.isEmpty()) return emptyList()
                val linhas = JSONObject(acervoCompletoParaJson(lista)).getJSONArray("itens")
                return (0 until linhas.length()).map { linhas.getJSONObject(it) }
                    .map { item(tipo, it.getString("id"), it.toString()) }
            }

            val itens = serializarLegado(aprovadas, "ficha") +
                serializarLegado(rascunhos, "rascunho") +
                item("colecoes", "colecoes", gravarColecoes(colecoes)) +
                item("favoritos", "favoritos", gravarFavoritos(favoritos)) +
                item("conhecimento", "conhecimento", local.conhecimento.paraJson()) +
                item("regras", "regras", local.regras.paraJson()) +
                item("meu-jeito", "meu-jeito", meuJeitoParaJson(local.meuJeito))

            val resumo = sha256Hex(
                "2\n" + itens.joinToString("\n") { "${it.getString("tipo")}\u0000${it.getString("id")}\u0000${it.getString("sha256")}" }
            )
            val texto = JSONObject()
                .put("formato", "tradutor-pj-portavel")
                .put("esquema", 2)
                .put("sha256", resumo)
                .put("inventario", JSONArray().apply { itens.forEach { put(it) } })
                .toString()
            require(texto.toByteArray(Charsets.UTF_8).size <= LIMITE_PACOTE_BYTES)
            return PacotePortavel(
                texto = texto,
                fichas = aprovadas.size,
                colecoes = colecoes.colecoes.size,
                favoritos = favoritos.size,
                recusadas = permitidas.size - validas.size,
                rascunhos = rascunhos.size
            )
        }

        // Fase 1 (preparo antes do seletor): monta + UTF-8 + previaRestauracao.
        val p1 = montarLegado()
        p1.texto.toByteArray(Charsets.UTF_8)
        previaRestauracao(p1.texto, emptyList())

        // Fase 2 (após retorno do seletor): remonta + UTF-8 + previaRestauracao + UTF-8 + escrita + releitura.
        val p2 = montarLegado()
        p2.texto.toByteArray(Charsets.UTF_8)
        previaRestauracao(p2.texto, emptyList())
        val bytes = p2.texto.toByteArray(Charsets.UTF_8)
        val saida = ByteArrayOutputStream()
        saida.write(bytes)
        val lido = lerPacote(ByteArrayInputStream(saida.toByteArray()))
        check(lido == p2.texto)
        return saida.toByteArray()
    }

    @Test fun exportarPortavelPassadaUnicaBateComRegrasDeFichaImportadaEPassaNaPrevia() {
        val candidatas = listOf(
            ficha("ok-aprovada", "g1", aprovada = true),
            ficha("ok-rascunho", "g2", aprovada = false),
            ficha("", "g3", aprovada = true),
            ficha("../invalido", "g4"),
            ficha("id-longo-" + "a".repeat(60), "g5"),
            ficha("grupo-ruim", "g/6"),
            ficha("grupo-vazio", ""),
            ficha("versao-zero", "g7", versao = 0),
            ficha("cliente-longo", "g8", cliente = "C".repeat(121)),
            ficha("produto-vazio", "g9", produto = "   "),
            ficha("produto-longo", "g10", produto = "P".repeat(81)),
            ficha("json-quebrado", "g11", d = "{invalido"),
            ficha("dados-incompletos", "g12", d = "{}")
        )

        for (f in candidatas) {
            val esperadoPorAnalisarAcervo = runCatching {
                analisarAcervo(acervoCompletoParaJson(listOf(f)), emptyList()).rejeitados.isEmpty()
            }.getOrDefault(false)
            assertEquals("paridade de validação para id='${f.id}'", esperadoPorAnalisarAcervo, fichaValidaParaImportacao(f))
        }

        val pacote = exportarPortavel(AcervoLocal(fichas = candidatas))
        assertEquals(2, pacote.fichas)
        assertEquals(1, pacote.rascunhos)
        assertEquals(10, pacote.recusadas)
        assertTrue(pacote.recemPreparado)
        assertNotNull(pacote.bytesUtf8Preparados)
        assertArrayEquals(pacote.texto.toByteArray(Charsets.UTF_8), pacote.bytesUtf8Preparados)

        val previa = previaRestauracao(pacote.texto, emptyList())
        assertTrue(previa.podeRestaurar)
        assertEquals(3, previa.acervo.novos.size)
        assertEquals(1, previa.rascunhos)
    }

    @Test fun gravarPacoteSeguroMantemValidacaoCompletaParaPacoteNaoVerificado() {
        val pacoteValido = exportarPortavel(AcervoLocal(listOf(ficha("a1", "ga"))))
        val adulterado = pacoteValido.copy(texto = pacoteValido.texto.replace("Plano a1", "Plano XX"))
        assertFalse(adulterado.recemPreparado)
        assertNull(adulterado.bytesUtf8Preparados)

        var abriuDestino = false
        val resultado = gravarPacoteSeguro(
            pacote = adulterado,
            espacoLivre = Long.MAX_VALUE,
            abrirSaida = {
                abriuDestino = true
                ByteArrayOutputStream()
            },
            reler = { adulterado.texto }
        )
        assertEquals(ResultadoExportacao.Falhou("O pacote não passou na conferência. Nada foi gravado."), resultado)
        assertFalse(abriuDestino)
    }

    @Test fun entregaPreparadaReaproveitaBytesSemReleraBibliotecaELimpaCacheAoCancelarOuConcluir() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        val pastaCache = Files.createTempDirectory("portabilidade-entrega-cache").toFile()
        val destino = File(pastaCache, "destino-exportado.json")
        try {
            pastaMateriais.deleteRecursively()

            noFundo { b ->
                val f1 = ficha("a1", "ga", aprovada = true)
                val f2 = ficha("r1", "gr", aprovada = false)
                b.salvar(f1)
                b.dao.gravar(f2)

                val preparo = prepararExportacaoBiblioteca(app, b)
                assertTrue(preparo is PreparoExportacao.Pronto)
                val pacote = (preparo as PreparoExportacao.Pronto).pacote

                // 1) Cancelamento limpa buffer em memória e arquivo temporário no cacheDir.
                val entregaMemoria = EntregaExportacaoPortavel.criar(pacote, cacheDir = null)
                assertTrue(entregaMemoria.ativa)
                entregaMemoria.limpar()
                assertFalse(entregaMemoria.ativa)
                assertNull(entregaMemoria.lerBytesOuNulo())

                val preparoSpill = prepararExportacaoBiblioteca(app, b) as PreparoExportacao.Pronto
                val entregaCancelada = EntregaExportacaoPortavel.criar(
                    preparoSpill.pacote,
                    cacheDir = pastaCache,
                    limiarCacheBytes = 1
                )
                val arquivoCancelado = entregaCancelada.arquivoCache
                assertNotNull(arquivoCancelado)
                assertTrue(arquivoCancelado!!.isFile)
                entregaCancelada.limpar()
                assertFalse(entregaCancelada.ativa)
                assertFalse(arquivoCancelado.exists())

                // 2) Exportação concluída reaproveita entrega preparada sem reler Room ou vinculos.json.
                val preparoOk = prepararExportacaoBiblioteca(app, b) as PreparoExportacao.Pronto
                val entregaOk = EntregaExportacaoPortavel.criar(
                    preparoOk.pacote,
                    cacheDir = pastaCache,
                    limiarCacheBytes = 1
                )
                val arquivoTempOk = entregaOk.arquivoCache!!
                assertTrue(arquivoTempOk.isFile)

                // Corrompe vinculos.json após o preparo: se houvesse releitura, a escrita falharia.
                pastaMateriais.mkdirs()
                File(pastaMateriais, "vinculos.json").writeText("{corrompido")

                val resultado = exportarEntregaPreparadaPara(app, b, Uri.fromFile(destino), entregaOk)
                assertEquals(ResultadoExportacao.Exportada(preparoOk.pacote), resultado)
                assertFalse(entregaOk.ativa)
                assertFalse(arquivoTempOk.exists())
                assertEquals(preparoOk.pacote.texto, destino.readText(Charsets.UTF_8))

                // 3) Se o arquivo temporário foi despejado e removido (ex.: limpeza do sistema), cai no fallback.
                File(pastaMateriais, "vinculos.json").delete()
                val destinoFallback = File(pastaCache, "destino-fallback.json")
                val preparoFallback = prepararExportacaoBiblioteca(app, b) as PreparoExportacao.Pronto
                val entregaEvict = EntregaExportacaoPortavel.criar(
                    preparoFallback.pacote,
                    cacheDir = pastaCache,
                    limiarCacheBytes = 1
                )
                assertTrue(entregaEvict.arquivoCache!!.delete())
                val resultadoFallback = exportarEntregaPreparadaPara(app, b, Uri.fromFile(destinoFallback), entregaEvict)
                assertTrue(resultadoFallback is ResultadoExportacao.Exportada)
                assertFalse(entregaEvict.ativa)
                assertEquals(preparoFallback.pacote.texto, destinoFallback.readText(Charsets.UTF_8))
            }
        } finally {
            pastaMateriais.deleteRecursively()
            pastaCache.deleteRecursively()
        }
    }

    @Test fun falhaNaEscritaDaEntregaPreparadaTambemLimpaArquivoTemporario() {
        val pastaCache = Files.createTempDirectory("portabilidade-entrega-falha").toFile()
        try {
            val preparo = prepararExportacaoDoAcervo(
                AcervoLocal(listOf(ficha("a1", "ga"))),
                gruposTemporarios = emptySet(),
                espacoLivre = Long.MAX_VALUE
            ) as PreparoExportacao.Pronto
            val entrega = EntregaExportacaoPortavel.criar(preparo.pacote, cacheDir = pastaCache, limiarCacheBytes = 1)
            val arquivoTemp = entrega.arquivoCache!!
            assertTrue(arquivoTemp.isFile)

            val resultado = try {
                gravarBytesPreparadosSeguro(
                    pacote = entrega.pacoteOuNulo()!!,
                    bytes = entrega.lerBytesOuNulo()!!,
                    abrirSaida = {
                        object : java.io.OutputStream() {
                            override fun write(b: Int) = throw IOException("Disco cheio")
                            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("Disco cheio")
                        }
                    },
                    relerBytes = { null }
                )
            } finally {
                entrega.limpar()
            }
            assertEquals(ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA), resultado)
            assertFalse(entrega.ativa)
            assertFalse(arquivoTemp.exists())
        } finally {
            pastaCache.deleteRecursively()
        }
    }

    private fun criarAcervo500Fichas(): AcervoLocal {
        val textoDetalhe = "Simulação de fluxo de caixa empresarial com revisão periódica çãõéáíóú. ".repeat(40)
        val fichas500 = (1..500).map { i ->
            ficha(
                id = "f-$i",
                grupo = "g-$i",
                cliente = "Empresa Exemplo $i Ltda",
                versao = 1,
                aprovada = i % 5 != 0,
                d = dados("Item $i: $textoDetalhe")
            )
        }
        return AcervoLocal(
            fichas = fichas500,
            colecoes = EstadoColecoes(listOf(Colecao("c1", "Carteira", (1..50).map { "g-$it" }.toSet()))),
            favoritos = (1..25).map { "g-$it" }.toSet()
        )
    }

    private fun executarPassadaUnica(acervo: AcervoLocal): ByteArray {
        val preparo = prepararExportacaoDoAcervo(acervo, emptySet(), Long.MAX_VALUE) as PreparoExportacao.Pronto
        val entrega = EntregaExportacaoPortavel.criar(preparo.pacote)
        val saida = ByteArrayOutputStream()
        try {
            val res = gravarBytesPreparadosSeguro(
                pacote = entrega.pacoteOuNulo()!!,
                bytes = entrega.lerBytesOuNulo()!!,
                abrirSaida = { saida },
                relerBytes = { lerPacoteBytes(ByteArrayInputStream(saida.toByteArray())) }
            )
            assertTrue(res is ResultadoExportacao.Exportada)
            return saida.toByteArray()
        } finally {
            entrega.limpar()
        }
    }

    @Test fun quinhentasFichasPassadaUnicaMantemSaidaIdentica() {
        val acervo500 = criarAcervo500Fichas()
        val bytesLegado = exportarLegadoDuasPassadas(acervo500)
        val bytesNovo = executarPassadaUnica(acervo500)
        assertArrayEquals("Saída UTF-8 deve ser byte a byte idêntica", bytesLegado, bytesNovo)
        assertTrue(bytesNovo.size in 1_000_000..LIMITE_PACOTE_BYTES)
        assertTrue(previaRestauracao(bytesNovo.toString(Charsets.UTF_8), emptyList()).podeRestaurar)
    }

    @Category(BenchmarkLocal::class)
    @Test
    fun benchmarkQuinhentasFichasPassadaUnicaReduzLatenciaEMantemSaidaIdentica() {
        val acervo500 = criarAcervo500Fichas()

        // Aquecimento de JIT antes da medição.
        val bytesLegadoWarmup = exportarLegadoDuasPassadas(acervo500)
        val bytesNovoWarmup = executarPassadaUnica(acervo500)
        assertArrayEquals("Saída UTF-8 deve ser byte a byte idêntica", bytesLegadoWarmup, bytesNovoWarmup)
        assertTrue(bytesNovoWarmup.size in 1_000_000..LIMITE_PACOTE_BYTES)
        assertTrue(previaRestauracao(bytesNovoWarmup.toString(Charsets.UTF_8), emptyList()).podeRestaurar)

        val inicioLegado = System.nanoTime()
        val bytesLegado = exportarLegadoDuasPassadas(acervo500)
        val duracaoLegadoMs = (System.nanoTime() - inicioLegado) / 1_000_000.0

        val inicioNovo = System.nanoTime()
        val bytesNovo = executarPassadaUnica(acervo500)
        val duracaoNovoMs = (System.nanoTime() - inicioNovo) / 1_000_000.0

        assertArrayEquals(bytesLegado, bytesNovo)
        println(
            "BENCHMARK_500_FICHAS: bytes=${bytesNovo.size}, legado=${"%.1f".format(duracaoLegadoMs)}ms, " +
                "passadaUnica=${"%.1f".format(duracaoNovoMs)}ms, ganho=${"%.2f".format(duracaoLegadoMs / duracaoNovoMs.coerceAtLeast(0.1))}x"
        )
        assertTrue(
            "Esperado ganho claro de latência: legado=${duracaoLegadoMs}ms, nova=${duracaoNovoMs}ms",
            duracaoNovoMs * 2.0 < duracaoLegadoMs
        )
    }
}
