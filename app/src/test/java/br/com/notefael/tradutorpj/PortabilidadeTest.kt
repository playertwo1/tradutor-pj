package br.com.notefael.tradutorpj

import android.app.Application
import android.net.Uri
import java.io.File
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
class PortabilidadeTest {
    private var bib: Biblioteca? = null

    @After fun fechar() {
        bib?.db?.close()
    }

    // O Room recusa acesso na thread principal.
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
        .put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
        .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString()

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        versao: Int = 1,
        aprovada: Boolean = true,
        cliente: String = "Padaria Aurora Ltda",
        d: String = dados("Plano $id")
    ) = Ficha(id, grupo, "Consórcio", cliente, versao, d, 1_700_000_000_000, 2, 3, aprovada)

    private val origem = AcervoLocal(
        fichas = listOf(
            ficha("a1", "ga", 1),
            ficha("a2", "ga", 2),
            ficha("b", "gb"),
            ficha("outra", "gr", cliente = "Oficina Modelo"),
            ficha("rascunho", aprovada = false),
            ficha("temp", "gt", cliente = "Loja Temporária")
        ),
        colecoes = EstadoColecoes(
            listOf(
                Colecao("c1", "Comércio", setOf("ga", "gr")),
                Colecao("c2", "Mesa", setOf("gr"))
            )
        ),
        favoritos = setOf("ga", "gr", "gt")
    )

    private fun pacote() = exportarPortavel(origem, gruposTemporarios = setOf("gt"))

    /** Perfil descartável em memória. [falhaNaGravacao] simula o disco cheio na n-ésima escrita. */
    private class Perfil(var estado: AcervoLocal = AcervoLocal(), val falhaNaGravacao: Int = 0) : DestinoRestauracao {
        var escritas = 0
        val apagados = mutableListOf<String>()
        override fun ler() = estado
        override fun <T> transacao(acao: () -> T): T {
            val antes = estado
            try {
                return acao()
            } catch (e: Exception) {
                estado = antes
                throw e
            }
        }
        private fun escrever() {
            if (++escritas == falhaNaGravacao) throw java.io.IOException("No space left on device")
        }
        override fun gravar(ficha: Ficha) {
            escrever()
            estado = estado.copy(fichas = estado.fichas.filter { it.id != ficha.id } + ficha)
        }
        override fun definir(preferencia: Preferencia) {
            escrever()
            estado = when (preferencia.chave) {
                CHAVE_COLECOES -> estado.copy(colecoes = lerColecoes(preferencia.valor))
                CHAVE_REGRAS -> estado.copy(regras = EstadoRegras.deJson(preferencia.valor))
                else -> estado.copy(favoritos = lerFavoritos(preferencia.valor))
            }
        }
        override fun prepararConhecimento(base: BaseConhecimento) {
            escrever()
            estado = estado.copy(conhecimento = base)
        }
        override fun prepararMeuJeito(jeito: MeuJeito) {
            escrever()
            estado = estado.copy(meuJeito = jeito)
        }
        override fun excluirAprovacao(grupo: String) = Unit
        override fun apagarCongelado(ficha: Ficha) {
            apagados += ficha.id
        }
    }

    @Test fun medeCategoriasETratarTemporarioUnicoComoNaoRecriavel() {
        val listagem = ListagemArquivos {
            listOf(
                ArquivoListado("files/a1.html", 10), ArquivoListado("files/a2.html", 20),
                ArquivoListado("files/b.html.parte", 30), ArquivoListado("files/a2.html.parte", 1),
                ArquivoListado("files/anexos/x/y", 40), ArquivoListado("files/foto.png", 50),
                ArquivoListado("databases/biblioteca.db", 60), ArquivoListado("databases/biblioteca.db-wal", 2),
                ArquivoListado("databases/biblioteca.db-shm", 3), ArquivoListado("cache/envios/u/e.html", 70)
            )
        }
        val medicao = medirEspaco(listagem, origem.fichas)
        val bytes = medicao.usos.associate { it.categoria to it.bytes }
        assertEquals(10L, bytes[CategoriaEspaco.VERSOES])
        assertEquals(50L, bytes[CategoriaEspaco.HTML_CONGELADO]) // a2 e o único HTML de b
        assertEquals(40L, bytes[CategoriaEspaco.DOCUMENTOS])
        assertEquals(50L, bytes[CategoriaEspaco.MIDIA])
        assertEquals(62L, bytes[CategoriaEspaco.REGISTROS])
        assertEquals(3L, bytes[CategoriaEspaco.INDICE])
        assertEquals(71L, bytes[CategoriaEspaco.TEMPORARIOS])
        assertEquals(286L, medicao.total)
        assertEquals(74L, medicao.recriavel)
    }

    @Test fun medicaoReconheceTudoOQueOAppGrava() {
        val listagem = ListagemArquivos {
            listOf(
                ArquivoListado("files/materiais/base.json", 1), ArquivoListado("files/materiais/atendimentos/x.json", 2),
                ArquivoListado("files/materiais/base.json.ilegivel-1-a", 4), ArquivoListado("no_backup/meu-jeito.json", 8),
                ArquivoListado("files/materiais/anexos/x/y.pdf", 16), ArquivoListado("files/materiais/base.json.tmp", 32),
                ArquivoListado("files/preparacoes.json", 64), ArquivoListado("shared_prefs/sessao.xml", 128),
                ArquivoListado("app_webview/Default/x", 256), ArquivoListado("code_cache/y", 512), ArquivoListado("files/estranho", 1024),
                ArquivoListado("files/profileInstalled", 2048)
            )
        }
        val bytes = medirEspaco(listagem, emptyList()).usos.associate { it.categoria to it.bytes }
        assertEquals(15L, bytes[CategoriaEspaco.MATERIAIS])
        assertEquals(16L, bytes[CategoriaEspaco.DOCUMENTOS])
        assertEquals(192L, bytes[CategoriaEspaco.REGISTROS])
        assertEquals(2848L, bytes[CategoriaEspaco.TEMPORARIOS])
        assertEquals(1024L, bytes[CategoriaEspaco.OUTROS])
    }

    @Test fun exportaAprovadosERascunhosComInventarioEIntegridade() {
        val p = pacote()
        assertEquals(4, p.fichas)
        assertEquals(1, p.rascunhos)
        assertEquals(0, p.recusadas)
        for (fora in listOf("Loja Temporária", "\"gt\"")) {
            assertFalse(fora, p.texto.contains(fora))
        }
        assertTrue(p.texto.contains("rascunho"))
        val raiz = JSONObject(p.texto)
        assertEquals(2, raiz.getInt("esquema"))
        val inventario = raiz.getJSONArray("inventario")
        assertEquals(10, inventario.length())
        for (i in 0 until inventario.length()) assertEquals(64, inventario.getJSONObject(i).getString("sha256").length)
        assertThrows(IllegalArgumentException::class.java) { exportarPortavel(AcervoLocal()) }
    }

    @Test fun recusaPacoteAdulteradoIncompletoOuSemItem() {
        val texto = pacote().texto
        assertThrows(IllegalArgumentException::class.java) { previaRestauracao(texto.replace("Plano a1", "Plano xx"), emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { previaRestauracao(texto.dropLast(40), emptyList()) }
        val semItem = JSONObject(texto).also { it.getJSONArray("inventario").remove(0) }.toString()
        assertThrows(IllegalArgumentException::class.java) { previaRestauracao(semItem, emptyList()) }
    }

    @Test fun restauraEmPerfilVazioComVinculosFavoritosEVersoes() {
        val perfil = Perfil()
        val previa = previaRestauracao(pacote().texto, emptyList())
        assertEquals(ResultadoRestauracao.NaoConfirmada, restaurarPortavel(previa, perfil, confirmado = false))
        assertEquals(AcervoLocal(), perfil.estado)

        assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Restaurada)
        val s = perfil.estado
        assertEquals(setOf("a1" to 1, "a2" to 2, "b" to 1, "outra" to 1, "rascunho" to 1), s.fichas.map { it.id to it.versao }.toSet())
        assertTrue(s.fichas.none { it.aprovada })
        assertEquals(listOf(Colecao("c1", "Comércio", setOf("ga", "gr")), Colecao("c2", "Mesa", setOf("gr"))), s.colecoes.colecoes)
        assertEquals(setOf("ga", "gr"), s.favoritos)
    }

    @Test fun conflitoSoSubstituiComConfirmacaoEMantemColecaoLocal() {
        val local = ficha("b", "gb", d = dados("Texto local"))
        val inicial = AcervoLocal(listOf(local), EstadoColecoes(listOf(Colecao("x", "comércio", setOf("gb")))))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        assertEquals(listOf("b"), previa.acervo.conflitos.map { it.local.id })

        val mantem = Perfil(inicial)
        restaurarPortavel(previa, mantem, confirmado = true)
        assertEquals(local, mantem.estado.fichas.single { it.id == "b" })
        assertTrue(mantem.apagados.isEmpty())
        assertEquals(listOf(Colecao("x", "comércio", setOf("gb", "ga", "gr")), Colecao("c2", "Mesa", setOf("gr"))), mantem.estado.colecoes.colecoes)

        val troca = Perfil(inicial)
        restaurarPortavel(previa, troca, confirmado = true, substituirConflitos = true)
        assertFalse(troca.estado.fichas.single { it.id == "b" }.aprovada)
        assertEquals(listOf("b"), troca.apagados)
    }

    @Test fun espacoEsgotadoEmQualquerGravacaoMantemOAcervoAnterior() {
        val inicial = AcervoLocal(listOf(ficha("b", "gb", d = dados("Texto local"))), favoritos = setOf("gb"))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        // a1, a2, substituta de b, outra, coleções e favoritos.
        for (n in 1..6) {
            val perfil = Perfil(inicial, falhaNaGravacao = n)
            val r = restaurarPortavel(previa, perfil, confirmado = true, substituirConflitos = true)
            assertTrue("gravação $n", r is ResultadoRestauracao.Falhou)
            assertEquals(inicial, perfil.estado)
            assertTrue(perfil.apagados.isEmpty())
        }
    }

    @Test fun recusaQuandoOAcervoMudouDepoisDaPrevia() {
        val previa = previaRestauracao(pacote().texto, emptyList())
        val inicial = AcervoLocal(listOf(ficha("b", "gb", d = dados("Criado depois"))))
        val perfil = Perfil(inicial)
        assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Falhou)
        assertEquals(inicial, perfil.estado)
    }

    @Test fun roomDesfazTudoQuandoAGravacaoFalhaNoMeioEDepoisRestaura() {
        val local = ficha("b", "gb", d = dados("Texto local"))
        noFundo { b ->
            b.salvar(local)
            val previa = previaRestauracao(pacote().texto, b.dao.todas())
            val sql = b.db.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER cheio BEFORE INSERT ON Preferencia BEGIN SELECT RAISE(ABORT, 'disk full'); END")
            val falha = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true, substituirConflitos = true)
            assertTrue(falha is ResultadoRestauracao.Falhou)
            assertEquals(listOf(local), b.dao.todas())
            assertTrue(b.arquivo(local).isFile)

            sql.execSQL("DROP TRIGGER cheio")
            val ok = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true)
            assertTrue(ok is ResultadoRestauracao.Restaurada)
            val s = b.acervoLocal()
            assertEquals(setOf("a1", "a2", "b", "outra", "rascunho"), s.fichas.map { it.id }.toSet())
            assertEquals(setOf("ga", "gr"), s.favoritos)
            assertEquals(listOf(setOf("ga", "gr"), setOf("gr")), s.colecoes.colecoes.map { it.grupos })
        }
    }

    @Test fun exportarBibliotecaParaUsaTemporariosPersistidosERecusaVinculosIlegiveis() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        val destinoOk = File(app.cacheDir, "backup-integrado.json")
        val destinoBloqueado = File(app.cacheDir, "backup-bloqueado.json")
        try {
            pastaMateriais.deleteRecursively()
            destinoOk.delete()
            destinoBloqueado.delete()

            noFundo { b ->
                assertTrue(prepararExportacaoBiblioteca(app, b) is PreparoExportacao.Bloqueado)

                origem.fichas.forEach { f ->
                    if (f.aprovada) b.salvar(f) else b.dao.gravar(f)
                }
                val colecoesComTemp = EstadoColecoes(
                    origem.colecoes.colecoes.map { if (it.id == "c1") it.copy(grupos = it.grupos + "gt") else it } +
                        Colecao("c3", "Temporaria Exclusiva", setOf("gt"))
                )
                b.dao.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(colecoesComTemp)))
                b.dao.definir(Preferencia(CHAVE_FAVORITOS, gravarFavoritos(origem.favoritos)))

                val repo = repositorioDeMateriais(app)
                repo.vincularAtendimentoAoGrupo("atendimento-ga", "ga", origemTemporaria = false)
                repo.vincularAtendimentoAoGrupo("atendimento-gt", "gt", origemTemporaria = true)

                val preparo = prepararExportacaoBiblioteca(app, b)
                assertTrue(preparo is PreparoExportacao.Pronto)
                assertEquals(4, (preparo as PreparoExportacao.Pronto).pacote.fichas)
                assertEquals(1, preparo.pacote.rascunhos)

                val exportado = exportarBibliotecaPara(app, b, Uri.fromFile(destinoOk))
                assertTrue(exportado is ResultadoExportacao.Exportada)
                assertTrue(destinoOk.isFile)
                val jsonExportado = destinoOk.readText(Charsets.UTF_8)
                for (proibido in listOf("Loja Temporária", "Temporaria Exclusiva", "\"gt\"")) {
                    assertFalse(proibido, jsonExportado.contains(proibido))
                }
                assertTrue(jsonExportado.contains("rascunho"))

                val previa = previaRestauracao(destinoOk.inputStream().use { lerPacote(it) }, emptyList())
                assertEquals(5, previa.acervo.novos.size)
                assertEquals(1, previa.rascunhos)
                assertEquals(2, previa.colecoes.size)
                assertEquals(2, previa.favoritos)

                File(pastaMateriais, "vinculos.json").writeText("{corrompido")
                assertEquals(
                    PreparoExportacao.Bloqueado("$MENSAGEM_TEMPORARIO_DESCONHECIDO. Nada foi gravado."),
                    prepararExportacaoBiblioteca(app, b)
                )
                assertEquals(
                    ResultadoExportacao.Falhou("$MENSAGEM_TEMPORARIO_DESCONHECIDO. Nada foi gravado."),
                    exportarBibliotecaPara(app, b, Uri.fromFile(destinoBloqueado))
                )
                assertFalse(destinoBloqueado.exists())
            }
        } finally {
            pastaMateriais.deleteRecursively()
            destinoOk.delete()
            destinoBloqueado.delete()
        }
    }

    @Test fun esquemaV2ExportaERestauraTodosOsCincoConjuntosEmInstalacaoLimpa() {
        val app = RuntimeEnvironment.getApplication()
        val arquivoBase = File(app.filesDir, "materiais/base.json")
        val arquivoJeito = File(app.noBackupFilesDir, ARQUIVO_MEU_JEITO)
        try {
            arquivoBase.parentFile?.deleteRecursively()
            arquivoJeito.delete()

            val sessaoGlobal = SessaoConhecimento("at-global")
            var base = (BaseConhecimento().cadastrar(sessaoGlobal, MaterialNovo("Manual PJ", "Produtos", "Interno", "Conteúdo útil"), id = "m1") as ResultadoCadastro.Aceito).base
            base = (base.memorizar(sessaoGlobal, "Preferir tabela resumida", fontes = listOf("m1"), id = "mem1") as ResultadoMemoria.Gravada).base
            val regras = EstadoRegras().memorizar("Usar frases curtas.", Destino.global, id = "reg1")
            val jeito = MeuJeito("Falo de forma direta e objetiva.", ligado = true)

            val completo = AcervoLocal(
                fichas = listOf(ficha("ap1", "g1", aprovada = true), ficha("ra1", "g2", aprovada = false)),
                colecoes = EstadoColecoes(listOf(Colecao("c1", "Carteira", setOf("g1", "g2")))),
                favoritos = setOf("g1", "g2"),
                conhecimento = base,
                regras = regras,
                meuJeito = jeito
            )

            val preparo = prepararExportacaoDoAcervo(completo, emptySet(), Long.MAX_VALUE)
            assertTrue(preparo is PreparoExportacao.Pronto)
            val pacote = (preparo as PreparoExportacao.Pronto).pacote
            assertEquals(1, pacote.fichas)
            assertEquals(1, pacote.rascunhos)
            assertEquals(1, pacote.materiais)
            assertEquals(1, pacote.memorias)
            assertEquals(1, pacote.regras)
            assertTrue(pacote.meuJeito)

            noFundo { b ->
                val previa = previaRestauracao(pacote.texto, b.acervoLocal())
                assertTrue(previa.podeRestaurar)
                assertTrue(previa.incluiEspacoCompleto)
                assertEquals(2, previa.acervo.novos.size)
                assertEquals(1, previa.rascunhos)
                assertEquals(1, previa.materiais)
                assertEquals(1, previa.memorias)
                assertEquals(1, previa.regras)
                assertTrue(previa.temMeuJeito)

                val r = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true)
                assertTrue(r is ResultadoRestauracao.Restaurada)
                val res = r as ResultadoRestauracao.Restaurada
                assertEquals(2, res.gravadas.size)
                assertEquals(1, res.materiais)
                assertEquals(1, res.memorias)
                assertEquals(1, res.regras)
                assertTrue(res.meuJeito)
                assertTrue(mensagemResultado(res).contains("1 material(is)"))
                assertTrue(mensagemResultado(res).contains("1 memória(s)"))
                assertTrue(mensagemResultado(res).contains("1 regra(s)"))
                assertTrue(mensagemResultado(res).contains("meu jeito de escrever"))

                val restaurado = b.acervoLocal()
                assertEquals(setOf("ap1", "ra1"), restaurado.fichas.map { it.id }.toSet())
                assertTrue(restaurado.fichas.none { it.aprovada })
                assertEquals(setOf("g1", "g2"), restaurado.favoritos)
                assertEquals(base, restaurado.conhecimento)
                assertEquals(regras, restaurado.regras)
                assertEquals(jeito, restaurado.meuJeito)
                assertTrue(arquivoBase.isFile)
                assertTrue(arquivoJeito.isFile)
            }
        } finally {
            arquivoBase.parentFile?.deleteRecursively()
            arquivoJeito.delete()
        }
    }

    @Test fun exportaComZeroAprovadosQuandoExisteRascunhoConhecimentoRegraOuJeito() {
        val sessao = SessaoConhecimento("at1")
        val baseComMaterial = (BaseConhecimento().cadastrar(sessao, MaterialNovo("Nota", "Geral", "Manual", "Texto"), id = "m1") as ResultadoCadastro.Aceito).base
        val baseComMemoria = (BaseConhecimento().memorizar(sessao, "Lembrar prazo", id = "mem1") as ResultadoMemoria.Gravada).base
        val casos = listOf(
            AcervoLocal(fichas = listOf(ficha("r1", aprovada = false))),
            AcervoLocal(conhecimento = baseComMaterial),
            AcervoLocal(conhecimento = baseComMemoria),
            AcervoLocal(regras = EstadoRegras().memorizar("Sem jargão.", Destino.global, id = "reg1")),
            AcervoLocal(meuJeito = MeuJeito("Escrevo simples.", ligado = false))
        )
        for (caso in casos) {
            val preparo = prepararExportacaoDoAcervo(caso, emptySet(), Long.MAX_VALUE)
            assertTrue("deveria exportar: $caso", preparo is PreparoExportacao.Pronto)
            val previa = previaRestauracao((preparo as PreparoExportacao.Pronto).pacote.texto, emptyList())
            assertTrue(previa.podeRestaurar)
        }
    }

    @Test fun falhaNaGravacaoDeArquivoOuRoomDesfazTudoSemTocarBaseNemMeuJeito() {
        val app = RuntimeEnvironment.getApplication()
        val arquivoBase = File(app.filesDir, "materiais/base.json")
        val arquivoJeito = File(app.noBackupFilesDir, ARQUIVO_MEU_JEITO)
        try {
            arquivoBase.parentFile?.mkdirs()
            val baseInicial = (BaseConhecimento().cadastrar(SessaoConhecimento("at0"), MaterialNovo("Local", "Geral", "Manual", "Base local"), id = "m-local") as ResultadoCadastro.Aceito).base
            val jeitoInicial = MeuJeito("Estilo local original.", ligado = true)
            arquivoBase.writeText(baseInicial.paraJson())
            gravarMeuJeito(app.noBackupFilesDir, jeitoInicial)

            val baseImportada = (BaseConhecimento().cadastrar(SessaoConhecimento("at1"), MaterialNovo("Novo", "Geral", "Manual", "Base nova"), id = "m-novo") as ResultadoCadastro.Aceito).base
            val pacote = exportarPortavel(
                AcervoLocal(
                    fichas = listOf(ficha("n1", "gn")),
                    conhecimento = baseImportada,
                    regras = EstadoRegras().memorizar("Regra nova.", Destino.global, id = "r-nova"),
                    meuJeito = MeuJeito("Estilo novo.", ligado = true)
                )
            )

            noFundo { b ->
                val previa = previaRestauracao(pacote.texto, b.acervoLocal())
                val real = b.destinoDeRestauracao()
                val falhaNoArquivo = object : DestinoRestauracao by real {
                    override fun confirmarArquivos() {
                        real.confirmarArquivos()
                        throw java.io.IOException("Falha simulada após promover")
                    }
                }
                val r = restaurarPortavel(previa, falhaNoArquivo, confirmado = true, substituirConflitos = true)
                assertTrue(r is ResultadoRestauracao.Falhou)
                assertTrue(b.dao.todas().isEmpty())
                assertEquals(baseInicial, BaseConhecimento.deJson(arquivoBase.readText()))
                assertEquals(jeitoInicial, lerMeuJeito(app.noBackupFilesDir))
            }
        } finally {
            arquivoBase.parentFile?.deleteRecursively()
            arquivoJeito.delete()
        }
    }

    @Test fun importaPacoteEsquemaV1PreservandoConhecimentoRegrasEMeuJeitoLocais() {
        val fichaJson = JSONObject(acervoParaJson(listOf(ficha("v1-f", "g-v1")))).getJSONArray("itens").getJSONObject(0).toString()
        val colecoesJson = gravarColecoes(EstadoColecoes(listOf(Colecao("cv1", "Antiga", setOf("g-v1")))))
        val favoritosJson = gravarFavoritos(setOf("g-v1"))
        fun item(tipo: String, id: String, conteudo: String) = JSONObject()
            .put("tipo", tipo).put("id", id).put("sha256", sha256Hex(conteudo)).put("conteudo", conteudo)
        val itens = listOf(
            item("ficha", "v1-f", fichaJson),
            item("colecoes", "colecoes", colecoesJson),
            item("favoritos", "favoritos", favoritosJson)
        )
        val resumo = sha256Hex("1\n" + itens.joinToString("\n") { "${it.getString("tipo")}\u0000${it.getString("id")}\u0000${it.getString("sha256")}" })
        val pacoteV1 = JSONObject()
            .put("formato", "tradutor-pj-portavel").put("esquema", 1).put("sha256", resumo)
            .put("inventario", org.json.JSONArray(itens))
            .toString()

        val baseLocal = (BaseConhecimento().cadastrar(SessaoConhecimento("at0"), MaterialNovo("Local", "Geral", "Manual", "Texto local"), id = "ml") as ResultadoCadastro.Aceito).base
        val regrasLocais = EstadoRegras().memorizar("Regra local.", Destino.global, id = "rl")
        val jeitoLocal = MeuJeito("Meu estilo local.", ligado = true)
        val estadoInicial = AcervoLocal(conhecimento = baseLocal, regras = regrasLocais, meuJeito = jeitoLocal)

        val previa = previaRestauracao(pacoteV1, estadoInicial)
        assertTrue(previa.podeRestaurar)
        assertFalse(previa.incluiEspacoCompleto)
        assertEquals(1, previa.acervo.novos.size)

        val perfil = Perfil(estadoInicial)
        val r = restaurarPortavel(previa, perfil, confirmado = true)
        assertTrue(r is ResultadoRestauracao.Restaurada)
        assertEquals(setOf("v1-f"), perfil.estado.fichas.map { it.id }.toSet())
        assertEquals(baseLocal, perfil.estado.conhecimento)
        assertEquals(regrasLocais, perfil.estado.regras)
        assertEquals(jeitoLocal, perfil.estado.meuJeito)
    }

    @Test fun conflitosEmConhecimentoRegrasEMeuJeitoSoSubstituemComConfirmacao() {
        val sessao = SessaoConhecimento("at1")
        val baseLocal = (BaseConhecimento().cadastrar(sessao, MaterialNovo("Guia", "PJ", "Manual", "Versão local"), id = "m1") as ResultadoCadastro.Aceito).base
        val baseImportada = (BaseConhecimento().cadastrar(sessao, MaterialNovo("Guia", "PJ", "Manual", "Versão importada"), id = "m1") as ResultadoCadastro.Aceito).base
        val regrasLocais = EstadoRegras().memorizar("Tom local.", Destino.global, id = "r1")
        val regrasImportadas = EstadoRegras().memorizar("Tom importado.", Destino.global, id = "r1")
        val jeitoLocal = MeuJeito("Jeito local.", ligado = true)
        val jeitoImportado = MeuJeito("Jeito importado.", ligado = false)

        val inicial = AcervoLocal(conhecimento = baseLocal, regras = regrasLocais, meuJeito = jeitoLocal)
        val pacote = exportarPortavel(AcervoLocal(conhecimento = baseImportada, regras = regrasImportadas, meuJeito = jeitoImportado))
        val previa = previaRestauracao(pacote.texto, inicial)
        assertEquals(1, previa.conflitosConhecimento)
        assertEquals(1, previa.conflitosRegras)
        assertTrue(previa.conflitoMeuJeito)
        assertEquals(3, previa.totalConflitos)

        val mantem = Perfil(inicial)
        assertTrue(restaurarPortavel(previa, mantem, confirmado = true, substituirConflitos = false) is ResultadoRestauracao.Restaurada)
        assertEquals(baseLocal, mantem.estado.conhecimento)
        assertEquals(regrasLocais, mantem.estado.regras)
        assertEquals(jeitoLocal, mantem.estado.meuJeito)

        val substitui = Perfil(inicial)
        assertTrue(restaurarPortavel(previa, substitui, confirmado = true, substituirConflitos = true) is ResultadoRestauracao.Restaurada)
        assertEquals(baseImportada, substitui.estado.conhecimento)
        assertEquals(regrasImportadas, substitui.estado.regras)
        assertEquals(jeitoImportado, substitui.estado.meuJeito)
    }

    @Test fun remapeiaMateriaisAnexosLinksEMemoriasParaAtendimentoAtivoEmInstalacaoLimpa() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        try {
            pastaMateriais.deleteRecursively()

            val sessaoOrigem = SessaoConhecimento("at-dispositivo-a")
            val sessaoOutroCliente = SessaoConhecimento("at-outro-cliente")
            val sessaoTemporaria = SessaoConhecimento("at-dispositivo-a", temporaria = true)
            var baseOrigem = BaseConhecimento()
            baseOrigem = (
                baseOrigem.cadastrar(
                    sessaoOrigem,
                    MaterialNovo("Manual PJ", "Produtos", "Interno", "Taxa especial para capital de giro"),
                    noIndiceGlobal = false,
                    id = "m-manual"
                ) as ResultadoCadastro.Aceito
                ).base
            val anexo = Anexo(
                id = "anx-1",
                atendimentoId = sessaoOrigem.atendimentoId,
                nome = "proposta.txt",
                mime = "text/plain",
                tipo = TipoAnexo.TEXTO,
                origem = OrigemAnexo.ARQUIVOS,
                tamanho = 48L,
                estado = EstadoAnexo.PreviaPronta("Proposta com prazo de 36 meses para capital de giro")
            )
            baseOrigem = (baseOrigem.cadastrarAnexo(sessaoOrigem, anexo, "Anexos") as ResultadoCadastro.Aceito).base
            val linkLido = ResultadoLink.Lido(
                url = "https://exemplo.com/guia-pj",
                origem = "exemplo.com",
                classe = ClasseFonte.PUBLICACAO_RECONHECIDA,
                consultadoEm = java.time.LocalDate.of(2026, 12, 20),
                trecho = null,
                texto = "Condições gerais de crédito empresarial"
            )
            baseOrigem = (guardarLink(baseOrigem, sessaoOrigem, linkLido) as GuardaAnexo.Guardado).base
            baseOrigem = (
                baseOrigem.memorizar(
                    sessaoOrigem,
                    "Cliente prefere capital de giro com parcela fixa",
                    fontes = listOf("m-manual"),
                    id = "mem-1"
                ) as ResultadoMemoria.Gravada
                ).base
            baseOrigem = (
                baseOrigem.cadastrar(
                    sessaoOutroCliente,
                    MaterialNovo("Contrato cliente B", "Produtos", "Interno", "Condições exclusivas do cliente B"),
                    noIndiceGlobal = false,
                    id = "m-outro"
                ) as ResultadoCadastro.Aceito
                ).base
            baseOrigem = (
                baseOrigem.memorizar(
                    sessaoOutroCliente,
                    "Cliente B negocia antecipação de recebíveis",
                    fontes = listOf("m-outro"),
                    id = "mem-outro"
                ) as ResultadoMemoria.Gravada
                ).base
            baseOrigem = (
                baseOrigem.cadastrar(
                    sessaoTemporaria,
                    MaterialNovo("Rascunho efêmero", "Temp", "Conversa", "Não deve sair no backup"),
                    noIndiceGlobal = false,
                    id = "m-temp"
                ) as ResultadoCadastro.Aceito
                ).base

            val pacote = exportarPortavel(
                AcervoLocal(
                    conhecimento = baseOrigem,
                    atendimentoAtivo = sessaoOrigem.atendimentoId
                )
            )
            assertEquals(4, pacote.materiais)
            assertEquals(2, pacote.memorias)
            assertFalse(pacote.texto.contains("m-temp"))

            noFundo { b ->
                val previa = previaRestauracao(pacote.texto, b.acervoLocal())
                assertTrue(previa.podeRestaurar)
                assertEquals(4, previa.materiais)
                assertEquals(2, previa.memorias)
                assertEquals(0, previa.conflitosConhecimento)

                val resultado = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true)
                assertTrue(resultado is ResultadoRestauracao.Restaurada)
                val restaurada = resultado as ResultadoRestauracao.Restaurada
                assertEquals(4, restaurada.materiais)
                assertEquals(2, restaurada.memorias)

                val localDestino = b.acervoLocal()
                val atendimentoDestino = requireNotNull(localDestino.atendimentoAtivo)
                assertNotEquals(sessaoOrigem.atendimentoId, atendimentoDestino)

                val sessaoDestino = SessaoConhecimento(atendimentoDestino)
                val materiaisVisiveis = localDestino.conhecimento.materiais(sessaoDestino)
                val memoriasVisiveis = localDestino.conhecimento.memorias(sessaoDestino)

                assertEquals(3, materiaisVisiveis.size)
                assertTrue(materiaisVisiveis.all { it.atendimentoId == atendimentoDestino })
                assertTrue(materiaisVisiveis.any { it.id == "m-manual" })
                assertTrue(materiaisVisiveis.any { it.id == "anexo:anx-1" })
                assertTrue(materiaisVisiveis.any { it.origem.startsWith("https://exemplo.com/guia-pj") })
                assertTrue(materiaisVisiveis.none { it.id == "m-outro" })
                assertTrue(materiaisVisiveis.none { it.id == "m-temp" })

                assertEquals(1, memoriasVisiveis.size)
                assertEquals("mem-1", memoriasVisiveis.single().id)
                assertEquals(atendimentoDestino, memoriasVisiveis.single().atendimentoId)
                assertEquals(listOf("m-manual"), memoriasVisiveis.single().fontes)

                val materiaisOutro = localDestino.conhecimento.materiais(sessaoOutroCliente)
                val memoriasOutro = localDestino.conhecimento.memorias(sessaoOutroCliente)
                assertEquals(listOf("m-outro"), materiaisOutro.map { it.id })
                assertEquals(sessaoOutroCliente.atendimentoId, materiaisOutro.single().atendimentoId)
                assertEquals(listOf("mem-outro"), memoriasOutro.map { it.id })
                assertEquals(sessaoOutroCliente.atendimentoId, memoriasOutro.single().atendimentoId)

                val consulta = localDestino.conhecimento.consultar(sessaoDestino, "capital de giro")
                assertTrue(consulta.trechos.any { it.materialId == "m-manual" })
                assertEquals(listOf("mem-1"), consulta.memoriasUsadas.map { it.id })
            }
        } finally {
            pastaMateriais.deleteRecursively()
        }
    }

    @Test fun importaBackupV2LegadoSemMetadadosDeSessaoPreservandoChavesOriginais() {
        val sessaoLegada = SessaoConhecimento("at-legado-1")
        val sessaoExistente = SessaoConhecimento("at-existente")
        var baseLegada = (
            BaseConhecimento().cadastrar(
                sessaoLegada,
                MaterialNovo("Tabela antiga", "Taxas", "Manual", "Conteúdo legado"),
                id = "m-legado"
            ) as ResultadoCadastro.Aceito
            ).base
        baseLegada = (
            baseLegada.cadastrar(
                sessaoExistente,
                MaterialNovo("Compartilhado", "Taxas", "Manual", "Versão do backup"),
                id = "m-conflito"
            ) as ResultadoCadastro.Aceito
            ).base
        baseLegada = (
            baseLegada.memorizar(
                sessaoLegada,
                "Lembrar de mostrar taxa efetiva",
                fontes = listOf("m-legado"),
                id = "mem-legada"
            ) as ResultadoMemoria.Gravada
            ).base

        // Sem atendimentoAtivo: produz pacote v2 legado sem o item atendimento-ativo.
        val pacoteLegado = exportarPortavel(AcervoLocal(conhecimento = baseLegada))
        assertFalse(pacoteLegado.texto.contains("atendimento-ativo"))

        val sessaoDestino = SessaoConhecimento("at-destino-atual")
        var baseLocal = (
            BaseConhecimento().cadastrar(
                sessaoDestino,
                MaterialNovo("Local existente", "Geral", "Manual", "Mantido no aparelho"),
                id = "m-local"
            ) as ResultadoCadastro.Aceito
            ).base
        baseLocal = (
            baseLocal.cadastrar(
                sessaoExistente,
                MaterialNovo("Compartilhado", "Taxas", "Manual", "Versão local"),
                id = "m-conflito"
            ) as ResultadoCadastro.Aceito
            ).base

        val estadoInicial = AcervoLocal(
            conhecimento = baseLocal,
            atendimentoAtivo = sessaoDestino.atendimentoId
        )
        val previa = previaRestauracao(pacoteLegado.texto, estadoInicial)
        assertEquals(2, previa.materiais)
        assertEquals(1, previa.memorias)
        assertEquals(1, previa.conflitosConhecimento)

        val perfilMantem = Perfil(estadoInicial)
        val resMantem = restaurarPortavel(previa, perfilMantem, confirmado = true, substituirConflitos = false) as ResultadoRestauracao.Restaurada
        assertEquals(1, resMantem.materiais)
        assertEquals(1, resMantem.memorias)
        // Atendimento ativo local não recebe itens de atendimentos legados.
        assertEquals(listOf("m-local"), perfilMantem.estado.conhecimento.materiais(sessaoDestino).map { it.id })
        assertTrue(perfilMantem.estado.conhecimento.memorias(sessaoDestino).isEmpty())
        // Atendimento legado novo é preservado na própria chave original.
        val materiaisLegados = perfilMantem.estado.conhecimento.materiais(sessaoLegada)
        assertEquals(listOf("m-legado"), materiaisLegados.map { it.id })
        assertEquals(sessaoLegada.atendimentoId, materiaisLegados.single().atendimentoId)
        val memoriasLegadas = perfilMantem.estado.conhecimento.memorias(sessaoLegada)
        assertEquals(listOf("mem-legada"), memoriasLegadas.map { it.id })
        assertEquals(sessaoLegada.atendimentoId, memoriasLegadas.single().atendimentoId)
        // Atendimento já existente mantém sua chave e respeita a escolha de conflito.
        val materialExistenteMantido = perfilMantem.estado.conhecimento.materiais(sessaoExistente).single { it.id == "m-conflito" }
        assertEquals("Versão local", materialExistenteMantido.texto)
        assertEquals(sessaoExistente.atendimentoId, materialExistenteMantido.atendimentoId)

        val perfilTroca = Perfil(estadoInicial)
        val resTroca = restaurarPortavel(previa, perfilTroca, confirmado = true, substituirConflitos = true) as ResultadoRestauracao.Restaurada
        assertEquals(2, resTroca.materiais)
        assertEquals(1, resTroca.memorias)
        assertEquals(listOf("m-local"), perfilTroca.estado.conhecimento.materiais(sessaoDestino).map { it.id })
        val materialAtualizado = perfilTroca.estado.conhecimento.materiais(sessaoExistente).single { it.id == "m-conflito" }
        assertEquals("Versão do backup", materialAtualizado.texto)
        assertEquals(sessaoExistente.atendimentoId, materialAtualizado.atendimentoId)
    }

    @Test fun reimportarMesmoBackupV2NaoDuplicaEConflitosBatemComPrevia() {
        val sessaoOrigem = SessaoConhecimento("at-origem")
        val sessaoHistorica = SessaoConhecimento("at-historico")
        var baseOrigem = (
            BaseConhecimento().cadastrar(
                sessaoOrigem,
                MaterialNovo("Guia atual", "PJ", "Manual", "Texto original"),
                id = "m-atual"
            ) as ResultadoCadastro.Aceito
            ).base
        baseOrigem = (
            baseOrigem.cadastrar(
                sessaoHistorica,
                MaterialNovo("Guia anterior", "PJ", "Manual", "Texto histórico"),
                id = "m-hist"
            ) as ResultadoCadastro.Aceito
            ).base
        baseOrigem = (
            baseOrigem.memorizar(
                sessaoOrigem,
                "Usar resumo em tópicos",
                fontes = listOf("m-atual"),
                id = "mem-atual"
            ) as ResultadoMemoria.Gravada
            ).base

        val acervoOrigem = AcervoLocal(
            conhecimento = baseOrigem,
            atendimentoAtivo = sessaoOrigem.atendimentoId
        )
        val pacote = exportarPortavel(acervoOrigem)

        // 1) Reimportar no próprio aparelho de origem: zero duplicatas, zero conflitos, histórico preservado em sua chave.
        val previaOrigem = previaRestauracao(pacote.texto, acervoOrigem)
        assertEquals(0, previaOrigem.conflitosConhecimento)
        val perfilOrigem = Perfil(acervoOrigem)
        val resOrigem = restaurarPortavel(previaOrigem, perfilOrigem, confirmado = true) as ResultadoRestauracao.Restaurada
        assertEquals(0, resOrigem.materiais)
        assertEquals(0, resOrigem.memorias)
        assertEquals(baseOrigem, perfilOrigem.estado.conhecimento)

        // 2) Restaurar em aparelho B e reimportar o mesmo pacote: só o atendimento ativo é remapeado,
        // histórico permanece isolado na própria chave e reimportação não gera duplicatas nem conflitos.
        val sessaoDestino = SessaoConhecimento("at-destino")
        val perfilDestino = Perfil(AcervoLocal(atendimentoAtivo = sessaoDestino.atendimentoId))
        val previa1 = previaRestauracao(pacote.texto, perfilDestino.estado)
        assertEquals(0, previa1.conflitosConhecimento)
        val res1 = restaurarPortavel(previa1, perfilDestino, confirmado = true) as ResultadoRestauracao.Restaurada
        assertEquals(2, res1.materiais)
        assertEquals(1, res1.memorias)
        assertEquals(listOf("m-atual"), perfilDestino.estado.conhecimento.materiais(sessaoDestino).map { it.id })
        assertEquals(listOf("mem-atual"), perfilDestino.estado.conhecimento.memorias(sessaoDestino).map { it.id })
        assertEquals(listOf("m-hist"), perfilDestino.estado.conhecimento.materiais(sessaoHistorica).map { it.id })
        assertEquals(sessaoHistorica.atendimentoId, perfilDestino.estado.conhecimento.materiais(sessaoHistorica).single().atendimentoId)

        val previa2 = previaRestauracao(pacote.texto, perfilDestino.estado)
        assertEquals(0, previa2.conflitosConhecimento)
        val res2 = restaurarPortavel(previa2, perfilDestino, confirmado = true) as ResultadoRestauracao.Restaurada
        assertEquals(0, res2.materiais)
        assertEquals(0, res2.memorias)
        assertEquals(listOf("m-atual"), perfilDestino.estado.conhecimento.materiais(sessaoDestino).map { it.id })
        assertEquals(listOf("mem-atual"), perfilDestino.estado.conhecimento.memorias(sessaoDestino).map { it.id })
        assertEquals(listOf("m-hist"), perfilDestino.estado.conhecimento.materiais(sessaoHistorica).map { it.id })

        // 3) Editar localmente no aparelho B e reimportar: prévia acusa 1 conflito.
        val baseEditada = perfilDestino.estado.conhecimento.copy(
            porAtendimento = perfilDestino.estado.conhecimento.porAtendimento.mapValues { (_, lista) ->
                lista.map { if (it.id == "m-atual") it.copy(texto = "Texto alterado no B") else it }
            }
        )
        perfilDestino.estado = perfilDestino.estado.copy(conhecimento = baseEditada)
        val previa3 = previaRestauracao(pacote.texto, perfilDestino.estado)
        assertEquals(1, previa3.conflitosConhecimento)
        val res3 = restaurarPortavel(previa3, perfilDestino, confirmado = true, substituirConflitos = true) as ResultadoRestauracao.Restaurada
        assertEquals(1, res3.materiais)
        assertEquals("Texto original", perfilDestino.estado.conhecimento.materiais(sessaoDestino).single { it.id == "m-atual" }.texto)
    }

    @Test fun naoRemapeiaAtendimentoJaVinculadoOuPresenteNaBaseLocalNoMesmoAparelho() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        try {
            pastaMateriais.deleteRecursively()
            val repo = repositorioDeMateriais(app)

            // 1) Backup feito com o atendimento X (cliente A) em edição.
            val atendimentoX = repo.rascunhoAtual()
            val sessaoX = SessaoConhecimento(atendimentoX)
            var base = (
                BaseConhecimento().cadastrar(
                    sessaoX,
                    MaterialNovo("Proposta cliente A", "Produtos", "Manual", "Condições exclusivas do cliente A"),
                    noIndiceGlobal = false,
                    id = "m-cliente-a"
                ) as ResultadoCadastro.Aceito
                ).base
            base = (
                base.memorizar(
                    sessaoX,
                    "Cliente A prefere parcela fixa",
                    fontes = listOf("m-cliente-a"),
                    id = "mem-cliente-a"
                ) as ResultadoMemoria.Gravada
                ).base
            repo.gravar(
                DadosAtendimento(
                    atendimentoId = atendimentoX,
                    base = base,
                    anexos = emptyList(),
                    linhas = emptyMap(),
                    trechos = emptyMap(),
                    incluidos = emptyList(),
                    origemTemporaria = false
                )
            )

            noFundo { b ->
                val pacote = exportarPortavel(b.acervoLocal())

                // 2) Ficha de A é gerada: vincula X ao grupo e abre rascunho Y (cliente B).
                val vinculado = repo.vincularRascunhoAoGrupo("grupo-cliente-a")
                assertEquals(atendimentoX, vinculado)
                val atendimentoY = repo.rascunhoAtual()
                assertNotEquals(atendimentoX, atendimentoY)
                val sessaoY = SessaoConhecimento(atendimentoY)
                val baseComB = (
                    repo.carregar(atendimentoY).base.cadastrar(
                        sessaoY,
                        MaterialNovo("Proposta cliente B", "Produtos", "Manual", "Condições exclusivas do cliente B"),
                        noIndiceGlobal = false,
                        id = "m-cliente-b"
                    ) as ResultadoCadastro.Aceito
                    ).base
                repo.gravar(
                    DadosAtendimento(
                        atendimentoId = atendimentoY,
                        base = baseComB,
                        anexos = emptyList(),
                        linhas = emptyMap(),
                        trechos = emptyMap(),
                        incluidos = emptyList(),
                        origemTemporaria = false
                    )
                )

                // 3) Restaurar backup com Y ativo: Y não pode receber nada de X.
                val previa = previaRestauracao(pacote.texto, b.acervoLocal())
                assertTrue(previa.podeRestaurar)
                assertEquals(0, previa.conflitosConhecimento)
                val res = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true) as ResultadoRestauracao.Restaurada
                assertEquals(0, res.materiais)
                assertEquals(0, res.memorias)

                val depois = b.acervoLocal()
                assertEquals(listOf("m-cliente-b"), depois.conhecimento.materiais(sessaoY).map { it.id })
                assertTrue(depois.conhecimento.memorias(sessaoY).isEmpty())
                assertEquals(listOf("m-cliente-a"), depois.conhecimento.materiais(sessaoX).map { it.id })
                assertEquals(listOf("mem-cliente-a"), depois.conhecimento.memorias(sessaoX).map { it.id })

                // 4) Mesmo que X não esteja mais na base local, estar em vinculos.json impede remapeamento para Y.
                val baseSemX = depois.conhecimento.copy(
                    porAtendimento = depois.conhecimento.porAtendimento - atendimentoX,
                    memoriasPorAtendimento = depois.conhecimento.memoriasPorAtendimento - atendimentoX
                )
                repo.gravar(
                    DadosAtendimento(
                        atendimentoId = atendimentoY,
                        base = baseSemX,
                        anexos = emptyList(),
                        linhas = emptyMap(),
                        trechos = emptyMap(),
                        incluidos = emptyList(),
                        origemTemporaria = false
                    )
                )
                val previaSemBaseX = previaRestauracao(pacote.texto, b.acervoLocal())
                assertEquals(0, previaSemBaseX.conflitosConhecimento)
                val resSemBaseX = restaurarPortavel(previaSemBaseX, b.destinoDeRestauracao(), confirmado = true) as ResultadoRestauracao.Restaurada
                assertEquals(1, resSemBaseX.materiais)
                assertEquals(1, resSemBaseX.memorias)

                val final = b.acervoLocal()
                assertEquals(listOf("m-cliente-b"), final.conhecimento.materiais(sessaoY).map { it.id })
                assertTrue(final.conhecimento.memorias(sessaoY).isEmpty())
                assertEquals(listOf("m-cliente-a"), final.conhecimento.materiais(sessaoX).map { it.id })
                assertEquals(listOf("mem-cliente-a"), final.conhecimento.memorias(sessaoX).map { it.id })
            }
        } finally {
            pastaMateriais.deleteRecursively()
        }
    }

    @Test fun naoMisturaClientesAoReimportarEmOutroAparelhoDepoisQueAtendimentoRemapeadoVirouFicha() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        try {
            pastaMateriais.deleteRecursively()
            val repo = repositorioDeMateriais(app)

            // 1) Backup exportado no aparelho de origem com atendimento X (cliente A) ativo.
            val sessaoOrigemX = SessaoConhecimento("at-aparelho-a")
            var baseOrigem = (
                BaseConhecimento().cadastrar(
                    sessaoOrigemX,
                    MaterialNovo("Proposta cliente A", "Produtos", "Manual", "Condições exclusivas do cliente A"),
                    noIndiceGlobal = false,
                    id = "m-cliente-a"
                ) as ResultadoCadastro.Aceito
                ).base
            baseOrigem = (
                baseOrigem.memorizar(
                    sessaoOrigemX,
                    "Cliente A prefere parcela fixa",
                    fontes = listOf("m-cliente-a"),
                    id = "mem-cliente-a"
                ) as ResultadoMemoria.Gravada
                ).base
            val pacote = exportarPortavel(
                AcervoLocal(
                    conhecimento = baseOrigem,
                    atendimentoAtivo = sessaoOrigemX.atendimentoId
                )
            )

            noFundo { b ->
                // 2) Primeira restauração no aparelho B (instalação limpa): X é remapeado para Y1.
                val previa1 = previaRestauracao(pacote.texto, b.acervoLocal())
                val res1 = restaurarPortavel(previa1, b.destinoDeRestauracao(), confirmado = true) as ResultadoRestauracao.Restaurada
                assertEquals(1, res1.materiais)
                assertEquals(1, res1.memorias)
                val atendimentoY1 = requireNotNull(b.acervoLocal().atendimentoAtivo)
                assertNotEquals(sessaoOrigemX.atendimentoId, atendimentoY1)
                val sessaoY1 = SessaoConhecimento(atendimentoY1)
                assertEquals(listOf("m-cliente-a"), b.acervoLocal().conhecimento.materiais(sessaoY1).map { it.id })
                assertEquals(listOf("mem-cliente-a"), b.acervoLocal().conhecimento.memorias(sessaoY1).map { it.id })

                // 3) No aparelho B, Y1 vira ficha e abre o rascunho Y2 (cliente B).
                assertEquals(atendimentoY1, repo.vincularRascunhoAoGrupo("grupo-cliente-a"))
                val atendimentoY2 = repo.rascunhoAtual()
                assertNotEquals(atendimentoY1, atendimentoY2)
                val sessaoY2 = SessaoConhecimento(atendimentoY2)
                var baseComB = (
                    repo.carregar(atendimentoY2).base.cadastrar(
                        sessaoY2,
                        MaterialNovo("Proposta cliente B", "Produtos", "Manual", "Condições exclusivas do cliente B"),
                        noIndiceGlobal = false,
                        id = "m-cliente-b"
                    ) as ResultadoCadastro.Aceito
                    ).base
                baseComB = (
                    baseComB.memorizar(
                        sessaoY2,
                        "Cliente B prefere prazo curto",
                        fontes = listOf("m-cliente-b"),
                        id = "mem-cliente-b"
                    ) as ResultadoMemoria.Gravada
                    ).base
                repo.gravar(
                    DadosAtendimento(
                        atendimentoId = atendimentoY2,
                        base = baseComB,
                        anexos = emptyList(),
                        linhas = emptyMap(),
                        trechos = emptyMap(),
                        incluidos = emptyList(),
                        origemTemporaria = false
                    )
                )

                // 4) Reimportar o mesmo backup com Y2 ativo: Y2 não recebe nada de X e não cria duplicata.
                val previa2 = previaRestauracao(pacote.texto, b.acervoLocal())
                assertEquals(0, previa2.conflitosConhecimento)
                val res2 = restaurarPortavel(previa2, b.destinoDeRestauracao(), confirmado = true) as ResultadoRestauracao.Restaurada
                assertEquals(0, res2.materiais)
                assertEquals(0, res2.memorias)

                val final = b.acervoLocal()
                assertEquals(listOf("m-cliente-b"), final.conhecimento.materiais(sessaoY2).map { it.id })
                assertEquals(listOf("mem-cliente-b"), final.conhecimento.memorias(sessaoY2).map { it.id })
                assertEquals(listOf("m-cliente-a"), final.conhecimento.materiais(sessaoY1).map { it.id })
                assertEquals(listOf("mem-cliente-a"), final.conhecimento.memorias(sessaoY1).map { it.id })
                assertFalse(sessaoOrigemX.atendimentoId in final.conhecimento.porAtendimento)
                assertFalse(sessaoOrigemX.atendimentoId in final.conhecimento.memoriasPorAtendimento)
            }
        } finally {
            pastaMateriais.deleteRecursively()
        }
    }

    @Test fun naoRemapeiaParaAtendimentoAtivoQuandoDestinoJaTemConteudoDeOutroCliente() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        try {
            pastaMateriais.deleteRecursively()
            val repo = repositorioDeMateriais(app)

            // Backup de outro aparelho com atendimento X (cliente A) ativo.
            val sessaoOrigemX = SessaoConhecimento("at-cliente-a-origem")
            var baseOrigem = (
                BaseConhecimento().cadastrar(
                    sessaoOrigemX,
                    MaterialNovo("Proposta cliente A", "Produtos", "Manual", "Condições exclusivas do cliente A"),
                    noIndiceGlobal = false,
                    id = "m-cliente-a"
                ) as ResultadoCadastro.Aceito
                ).base
            baseOrigem = (
                baseOrigem.memorizar(
                    sessaoOrigemX,
                    "Cliente A prefere parcela fixa",
                    fontes = listOf("m-cliente-a"),
                    id = "mem-cliente-a"
                ) as ResultadoMemoria.Gravada
                ).base
            val pacoteA = exportarPortavel(
                AcervoLocal(
                    conhecimento = baseOrigem,
                    atendimentoAtivo = sessaoOrigemX.atendimentoId
                )
            )

            noFundo { b ->
                // Aparelho novo sem X, mas com Y já em uso para o cliente B (material e memória).
                val atendimentoY = repo.rascunhoAtual()
                assertNotEquals(sessaoOrigemX.atendimentoId, atendimentoY)
                val sessaoY = SessaoConhecimento(atendimentoY)
                var baseLocalB = (
                    BaseConhecimento().cadastrar(
                        sessaoY,
                        MaterialNovo("Proposta cliente B", "Produtos", "Manual", "Condições exclusivas do cliente B"),
                        noIndiceGlobal = false,
                        id = "m-cliente-b"
                    ) as ResultadoCadastro.Aceito
                    ).base
                baseLocalB = (
                    baseLocalB.memorizar(
                        sessaoY,
                        "Cliente B prefere prazo curto",
                        fontes = listOf("m-cliente-b"),
                        id = "mem-cliente-b"
                    ) as ResultadoMemoria.Gravada
                    ).base
                repo.gravar(
                    DadosAtendimento(
                        atendimentoId = atendimentoY,
                        base = baseLocalB,
                        anexos = emptyList(),
                        linhas = emptyMap(),
                        trechos = emptyMap(),
                        incluidos = emptyList(),
                        origemTemporaria = false
                    )
                )

                val previa = previaRestauracao(pacoteA.texto, b.acervoLocal(incluirLixeira = true))
                assertEquals(0, previa.conflitosConhecimento)
                val res = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true) as ResultadoRestauracao.Restaurada
                assertEquals(1, res.materiais)
                assertEquals(1, res.memorias)

                val final = b.acervoLocal()
                assertEquals(listOf("m-cliente-b"), final.conhecimento.materiais(sessaoY).map { it.id })
                assertEquals(listOf("mem-cliente-b"), final.conhecimento.memorias(sessaoY).map { it.id })
                assertEquals(listOf("m-cliente-a"), final.conhecimento.materiais(sessaoOrigemX).map { it.id })
                assertEquals(listOf("mem-cliente-a"), final.conhecimento.memorias(sessaoOrigemX).map { it.id })
            }
        } finally {
            pastaMateriais.deleteRecursively()
        }
    }

    @Test fun naoRemapeiaParaAtendimentoAtivoQuandoDestinoJaTemTrechosLocais() {
        val app = RuntimeEnvironment.getApplication()
        val pastaMateriais = File(app.filesDir, "materiais")
        try {
            pastaMateriais.deleteRecursively()
            val repo = repositorioDeMateriais(app)

            val sessaoOrigemX = SessaoConhecimento("at-cliente-a-trecho")
            val baseOrigem = (
                BaseConhecimento().cadastrar(
                    sessaoOrigemX,
                    MaterialNovo("Proposta cliente A", "Produtos", "Manual", "Condições exclusivas do cliente A"),
                    noIndiceGlobal = false,
                    id = "m-cliente-a"
                ) as ResultadoCadastro.Aceito
                ).base
            val pacoteA = exportarPortavel(
                AcervoLocal(
                    conhecimento = baseOrigem,
                    atendimentoAtivo = sessaoOrigemX.atendimentoId
                )
            )

            noFundo { b ->
                // Y sem materiais nem memórias na base, mas já com trecho incluído para o cliente B.
                val atendimentoY = repo.rascunhoAtual()
                val sessaoY = SessaoConhecimento(atendimentoY)
                repo.gravar(
                    DadosAtendimento(
                        atendimentoId = atendimentoY,
                        base = BaseConhecimento(),
                        anexos = emptyList(),
                        linhas = emptyMap(),
                        trechos = emptyMap(),
                        incluidos = listOf(TrechoIncluido("tr-b-1", "Anexo B", "Cláusula exclusiva do cliente B")),
                        origemTemporaria = false
                    )
                )

                val previa = previaRestauracao(pacoteA.texto, b.acervoLocal(incluirLixeira = true))
                assertEquals(0, previa.conflitosConhecimento)
                val res = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true) as ResultadoRestauracao.Restaurada
                assertEquals(1, res.materiais)

                val final = b.acervoLocal()
                assertTrue(final.conhecimento.materiais(sessaoY).isEmpty())
                assertEquals(listOf("m-cliente-a"), final.conhecimento.materiais(sessaoOrigemX).map { it.id })
            }
        } finally {
            pastaMateriais.deleteRecursively()
        }
    }

    @Test fun restauracaoDeBackupDetectaConflitoComFichaNaLixeiraSemSobrescreverSilenciosamente() {
        val app = RuntimeEnvironment.getApplication()
        val arquivoBackup = File(app.cacheDir, "backup-conflito-lixeira.json")
        try {
            arquivoBackup.delete()
            noFundo { b ->
                val fIgual = ficha("f-lixo-igual", "g-lixo-igual", d = dados("Original igual"))
                val fMod = ficha("f-lixo-mod", "g-lixo-mod", d = dados("Original no backup"))
                val fAtiva = ficha("f-ativa", "g-ativa", d = dados("Ativa no backup"))
                b.salvar(fIgual)
                b.salvar(fMod)
                b.salvar(fAtiva)

                val exp = exportarBibliotecaPara(app, b, Uri.fromFile(arquivoBackup), gruposTemporarios = emptySet())
                assertTrue(exp is ResultadoExportacao.Exportada)

                // Altera fAtiva e fMod localmente; move fIgual e fMod para a lixeira mantendo fAtiva ativa.
                val fAtivaLocal = fAtiva.copy(dados = dados("Editada na biblioteca ativa"))
                val fModLocal = fMod.copy(dados = dados("Editada antes da lixeira"))
                b.salvar(fAtivaLocal)
                b.salvar(fModLocal)
                val tLixo = 1_800_000_000_000L
                assertTrue(b.excluirComConfirmacao("g-lixo-igual", true, agora = tLixo))
                assertTrue(b.excluirComConfirmacao("g-lixo-mod", true, agora = tLixo))
                assertEquals(listOf("f-ativa"), b.dao.todas().map { it.id })
                assertEquals(2, b.dao.lixeira().size)

                // A prévia enxerga e particiona conflitos ativos e na lixeira.
                val previa = lerPreviaDoArquivo(app, b, Uri.fromFile(arquivoBackup))
                assertTrue(previa.podeRestaurar)
                assertTrue(previa.acervo.novos.isEmpty())
                assertEquals(0, previa.acervo.duplicadas)
                assertEquals(setOf("f-ativa"), previa.acervo.conflitosAtivos.map { it.local.id }.toSet())
                assertEquals(setOf("f-lixo-igual", "f-lixo-mod"), previa.acervo.conflitosNaLixeira.map { it.local.id }.toSet())
                assertEquals(1, previa.conflitosAtivos)
                assertEquals(2, previa.conflitosNaLixeira)
                assertEquals(3, previa.totalConflitos)

                // Sem marcar nenhuma opção, nada é alterado e mantidosNaLixeira informa os 2 itens na lixeira.
                val semSubstituir = restaurarNaBiblioteca(b, previa, confirmado = true, substituirConflitos = false, restaurarDaLixeira = false)
                assertTrue(semSubstituir is ResultadoRestauracao.Restaurada)
                val resSem = semSubstituir as ResultadoRestauracao.Restaurada
                assertTrue(resSem.gravadas.isEmpty())
                assertEquals(2, resSem.mantidosNaLixeira)
                assertEquals(listOf("f-ativa"), b.dao.todas().map { it.id })
                assertEquals(fAtivaLocal.dados, b.dao.porId("f-ativa")?.dados)
                assertEquals(setOf("f-lixo-igual", "f-lixo-mod"), b.dao.lixeira().map { it.id }.toSet())
                assertEquals(fModLocal.dados, b.dao.porId("f-lixo-mod")?.dados)
                assertTrue(b.arquivo(fIgual).exists())
                assertTrue(b.arquivo(fModLocal).exists())

                // Marcar apenas restaurarDaLixeira restaura da lixeira como rascunho ativo e preserva o conflito ativo intacto.
                val soLixeira = restaurarNaBiblioteca(b, previa, confirmado = true, substituirConflitos = false, restaurarDaLixeira = true)
                assertTrue(soLixeira is ResultadoRestauracao.Restaurada)
                val resLixeira = soLixeira as ResultadoRestauracao.Restaurada
                assertEquals(setOf("f-lixo-igual", "f-lixo-mod"), resLixeira.gravadas.map { it.id }.toSet())
                assertEquals(0, resLixeira.mantidosNaLixeira)
                assertTrue(b.dao.lixeira().isEmpty())
                assertEquals(setOf("f-ativa", "f-lixo-igual", "f-lixo-mod"), b.dao.todas().map { it.id }.toSet())
                assertEquals(fAtivaLocal.dados, b.dao.porId("f-ativa")?.dados)
                assertTrue(b.dao.porId("f-ativa")!!.aprovada)
                assertTrue(b.dao.todas().filter { it.id != "f-ativa" }.all { !it.aprovada && it.excluidaEm == null })
                assertEquals(fMod.dados, b.dao.porId("f-lixo-mod")?.dados)
                assertFalse(b.arquivo(fIgual).exists())
                assertFalse(b.arquivo(fModLocal).exists())
            }
        } finally {
            arquivoBackup.delete()
        }
    }
}
