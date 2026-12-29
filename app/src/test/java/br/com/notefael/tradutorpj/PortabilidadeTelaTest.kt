package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M54 · Tela de portabilidade: medição, prévia, confirmação, conflito, integridade e espaço. Só dados fictícios. */
class PortabilidadeTelaTest {
    private fun dados(explicacao: String) = JSONObject()
        .put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
        .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString()

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        versao: Int = 1,
        aprovada: Boolean = true,
        cliente: String = "Cliente Exemplo Um",
        d: String = dados("Plano $id")
    ) = Ficha(id, grupo, "Consórcio", cliente, versao, d, 1_700_000_000_000, 2, 3, aprovada)

    private val origem = AcervoLocal(
        fichas = listOf(
            ficha("a1", "ga", 1),
            ficha("a2", "ga", 2),
            ficha("b", "gb"),
            ficha("outra", "gr", cliente = "Cliente Exemplo Dois"),
            ficha("rascunho", aprovada = false)
        ),
        colecoes = EstadoColecoes(listOf(Colecao("c1", "Comércio", setOf("ga", "gr")), Colecao("c2", "Mesa", setOf("gr")))),
        favoritos = setOf("ga", "gr")
    )

    private fun pacote() = exportarPortavel(origem)

    /** Perfil descartável em memória. [falhaNaGravacao] simula o disco cheio na n-ésima escrita. */
    private class PerfilFalso(var estado: AcervoLocal = AcervoLocal(), val falhaNaGravacao: Int = 0) : DestinoRestauracao {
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
            if (++escritas == falhaNaGravacao) throw IOException("No space left on device")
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

    @Test fun medicaoMostraTodasAsCategoriasEMarcaOsRecriaveis() {
        val listagem = ListagemArquivos {
            listOf(
                ArquivoListado("files/a1.html", 1536),
                ArquivoListado("files/foto.png", 50),
                ArquivoListado("databases/biblioteca.db-shm", 3),
                ArquivoListado("cache/envios/e.html", 70)
            )
        }
        val medicao = medirEspaco(listagem, origem.fichas)
        val linhas = linhasDeEspaco(medicao)
        assertEquals(CategoriaEspaco.values().map { it.rotulo }, linhas.map { it.rotulo })
        assertEquals(setOf("Índices", "Temporários"), linhas.filter { it.recriavel }.map { it.rotulo }.toSet())
        assertTrue(linhas.all { it.explicacao.isNotBlank() })
        assertEquals(73L, medicao.recriavel)
        assertEquals(1536L + 50 + 3 + 70, medicao.total)
        assertEquals("512 B", formatarBytes(512))
        assertEquals("1,5 KB", formatarBytes(1536))
    }

    @Test fun idaEVoltaConferemTotaisEEntramComoRascunhoSoDepoisDaConfirmacao() {
        val p = pacote()
        assertEquals(4, p.fichas)
        assertEquals(1, p.rascunhos)
        val previa = previaRestauracao(p.texto, emptyList())
        val resumo = resumoDaPrevia(previa)
        assertTrue(resumo.podeConfirmar)
        assertEquals(0, resumo.conflitos)
        assertTrue(resumo.linhas.first().contains("Novos: 5"))
        assertTrue(resumo.linhas.any { it.contains("Rascunhos: 1") })
        assertEquals(2, previa.colecoes.size)
        assertEquals(2, previa.favoritos)

        val perfil = PerfilFalso()
        val r = restaurarPortavel(previa, perfil, confirmado = true)
        assertTrue(r is ResultadoRestauracao.Restaurada)
        assertEquals("5 explicador(es) importado(s) como rascunho para revisão.", mensagemResultado(r))
        assertEquals(setOf("a1" to 1, "a2" to 2, "b" to 1, "outra" to 1, "rascunho" to 1), perfil.estado.fichas.map { it.id to it.versao }.toSet())
        assertTrue(perfil.estado.fichas.none { it.aprovada })
        assertEquals(setOf("ga", "gr"), perfil.estado.favoritos)
        assertEquals(listOf(setOf("ga", "gr"), setOf("gr")), perfil.estado.colecoes.colecoes.map { it.grupos })
    }

    @Test fun exportacaoIncluiRascunhoNaoTemporarioENaoLevaCredencial() {
        val texto = pacote().texto.lowercase()
        assertTrue(texto.contains("rascunho"))
        for (proibido in listOf("token", "senha", "password", "oauth", "credencial")) assertFalse(proibido, texto.contains(proibido))
    }

    @Test fun pacoteAdulteradoOuCortadoEhRecusadoComMensagemClaraSemGravar() {
        val texto = pacote().texto
        val adulterado = runCatching { previaRestauracao(texto.replace("Plano a1", "Plano xx"), emptyList()) }.exceptionOrNull()
        assertNotNull(adulterado)
        assertTrue(mensagemFalhaLeitura(adulterado!!), mensagemFalhaLeitura(adulterado).contains("corrompido"))
        assertTrue(mensagemFalhaLeitura(adulterado).endsWith("Nada foi alterado."))

        val cortado = runCatching { previaRestauracao(texto.dropLast(40), emptyList()) }.exceptionOrNull()
        assertNotNull(cortado)
        assertTrue(mensagemFalhaLeitura(cortado!!).contains("Nada foi alterado."))
        // Sem prévia não há o que confirmar: o perfil nem chega a ser tocado.
        assertEquals(AcervoLocal(), PerfilFalso().estado)
    }

    @Test fun conflitoMantemOLocalAteHaverEscolhaExplicita() {
        val local = ficha("b", "gb", d = dados("Texto local"))
        val inicial = AcervoLocal(listOf(local))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        val resumo = resumoDaPrevia(previa)
        assertEquals(1, resumo.conflitos)
        assertTrue(resumo.linhas.any { it.contains("ficam como estão") })

        val mantem = PerfilFalso(inicial)
        restaurarPortavel(previa, mantem, confirmado = true, substituirConflitos = false)
        assertEquals(local, mantem.estado.fichas.single { it.id == "b" })
        assertTrue(mantem.apagados.isEmpty())

        val troca = PerfilFalso(inicial)
        restaurarPortavel(previa, troca, confirmado = true, substituirConflitos = true)
        assertFalse(troca.estado.fichas.single { it.id == "b" }.aprovada)
        assertEquals(listOf("b"), troca.apagados)
    }

    @Test fun importacaoCanceladaOuSemConfirmacaoNaoAlteraNada() {
        val inicial = AcervoLocal(listOf(ficha("b", "gb", d = dados("Texto local"))), favoritos = setOf("gb"))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        val perfil = PerfilFalso(inicial)
        val r = restaurarPortavel(previa, perfil, confirmado = false, substituirConflitos = true)
        assertEquals(ResultadoRestauracao.NaoConfirmada, r)
        assertEquals("Importação cancelada. Nada foi alterado.", mensagemResultado(r))
        assertEquals(inicial, perfil.estado)
        assertEquals(0, perfil.escritas)
        assertTrue(perfil.apagados.isEmpty())
    }

    @Test fun previaComRegistroRecusadoNaoPermiteConfirmar() {
        val previa = PreviaRestauracao("{}", AnaliseAcervo(emptyList(), 0, emptyList(), listOf(Rejeitado(1, "Registro inválido"))), emptyList(), 0)
        val resumo = resumoDaPrevia(previa)
        assertFalse(resumo.podeConfirmar)
        assertTrue(resumo.linhas.any { it.contains("nada será importado") })
        val perfil = PerfilFalso()
        assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Falhou)
        assertEquals(AcervoLocal(), perfil.estado)
    }

    @Test fun faltaDeEspacoNaGravacaoDoAcervoMantemOAnterior() {
        val inicial = AcervoLocal(listOf(ficha("b", "gb", d = dados("Texto local"))), favoritos = setOf("gb"))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        for (n in 1..6) {
            val perfil = PerfilFalso(inicial, falhaNaGravacao = n)
            val r = restaurarPortavel(previa, perfil, confirmado = true, substituirConflitos = true)
            assertTrue("gravação $n", r is ResultadoRestauracao.Falhou)
            assertTrue(mensagemResultado(r).contains("mantido"))
            assertEquals(inicial, perfil.estado)
            assertTrue(perfil.apagados.isEmpty())
        }
    }

    @Test fun exportacaoSemEspacoNaoAbreOArquivoDeDestino() {
        var abriu = false
        val r = gravarPacoteSeguro(pacote(), espacoLivre = 10, abrirSaida = {
            abriu = true
            ByteArrayOutputStream()
        }, reler = { null })
        assertTrue(r is ResultadoExportacao.Falhou)
        assertFalse(abriu)
    }

    @Test fun exportacaoComFalhaDeEscritaInformaArquivoIncompleto() {
        val cheio = object : OutputStream() {
            override fun write(b: Int): Unit = throw IOException("No space left on device")
        }
        val r = gravarPacoteSeguro(pacote(), Long.MAX_VALUE, abrirSaida = { cheio }, reler = { null })
        assertEquals(ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA), r)
        assertTrue(mensagemExportacao(r).contains("incompleto"))
    }

    @Test fun exportacaoIntegraGravaOsBytesDoPacoteEConferePelaReleitura() {
        val p = pacote()
        val saida = ByteArrayOutputStream()
        val r = gravarPacoteSeguro(p, Long.MAX_VALUE, abrirSaida = { saida }, reler = { saida.toString("UTF-8") })
        assertEquals(ResultadoExportacao.Exportada(p), r)
        assertEquals(p.texto, saida.toString("UTF-8"))
        assertTrue(mensagemExportacao(r).contains("4 explicador(es)"))

        val adulterada = gravarPacoteSeguro(p, Long.MAX_VALUE, abrirSaida = { ByteArrayOutputStream() }, reler = { p.texto.dropLast(5) })
        assertTrue(adulterada is ResultadoExportacao.Falhou)
    }

    @Test fun jsonAntigoContinuaImportavelPelaMesmaPreviaEConfirmacao() {
        val antigo = acervoParaJson(origem.fichas)
        val previa = previaRestauracao(antigo, emptyList())
        assertTrue(resumoDaPrevia(previa).podeConfirmar)
        assertEquals(4, previa.acervo.novos.size)
        assertEquals(0, previa.colecoes.size)
        val perfil = PerfilFalso()
        assertEquals(ResultadoRestauracao.NaoConfirmada, restaurarPortavel(previa, perfil, confirmado = false))
        assertEquals(AcervoLocal(), perfil.estado)
        assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Restaurada)
        assertEquals(4, perfil.estado.fichas.size)
        assertTrue(perfil.estado.fichas.none { it.aprovada })

        // Lista da 0.1.0, sem id nem soma.
        val lista = org.json.JSONArray().put(
            JSONObject().put("grupo", "g-x").put("cliente", "Cliente Exemplo Tres")
                .put("produto", "Consórcio").put("versao", 1).put("dados", dados("Plano x")).put("data", 1_700_000_000_000)
        ).toString()
        assertEquals(1, previaRestauracao(lista, emptyList()).acervo.novos.size)

        // A soma do acervo antigo continua valendo.
        val adulterado = runCatching { previaRestauracao(antigo.replace("Plano a1", "Plano xx"), emptyList()) }.exceptionOrNull()
        assertNotNull(adulterado)
        assertTrue(mensagemFalhaLeitura(adulterado!!).contains("corrompido"))
    }

    @Test fun leituraDoArquivoTemLimiteDeTamanho() {
        assertThrows(IllegalArgumentException::class.java) { lerPacote(ByteArrayInputStream(ByteArray(10)), limite = 5) }
        assertEquals("ok", lerPacote(ByteArrayInputStream("ok".toByteArray())))
    }

    // ---- Conteúdo efêmero (conversa temporária) ----

    private val textoTemporario = "Cliente Temporario Ficticio"

    /** Acervo misto: o de [origem] mais um grupo `gt` aprovado, favoritado e numa coleção própria e noutra compartilhada. */
    private fun acervoMisto() = origem.copy(
        fichas = origem.fichas + ficha("t1", "gt", cliente = textoTemporario, d = dados("Plano temporario")),
        colecoes = EstadoColecoes(
            origem.colecoes.colecoes.map { if (it.id == "c1") it.copy(grupos = it.grupos + "gt") else it } +
                Colecao("c3", "So Temporario", setOf("gt"))
        ),
        favoritos = origem.favoritos + "gt"
    )

    @Test fun acervoMistoExportaOIndependenteESoCortaOMaterialDaConversaTemporaria() {
        val local = acervoMisto()
        val copiaDoLocal = local.copy()
        val p = exportarPortavel(local, gruposTemporarios = setOf("gt"))

        // Aprovadas independentes continuam: a1, a2, b e outra. Só a ficha ligada à conversa temporária sai.
        assertEquals(4, p.fichas)
        assertEquals(2, p.favoritos)
        assertEquals(2, p.colecoes)
        for (proibido in listOf(textoTemporario, "Plano temporario", "So Temporario")) {
            assertFalse(proibido, p.texto.contains(proibido))
        }
        assertEquals(copiaDoLocal, local)

        val perfil = PerfilFalso()
        assertTrue(restaurarPortavel(previaRestauracao(p.texto, emptyList()), perfil, confirmado = true) is ResultadoRestauracao.Restaurada)
        assertEquals(setOf("a1", "a2", "b", "outra", "rascunho"), perfil.estado.fichas.map { it.id }.toSet())
        assertEquals(setOf("ga", "gr"), perfil.estado.favoritos)
        assertEquals(listOf("Comércio", "Mesa"), perfil.estado.colecoes.colecoes.map { it.nome })
        assertEquals(listOf(setOf("ga", "gr"), setOf("gr")), perfil.estado.colecoes.colecoes.map { it.grupos })
    }

    @Test fun marcadorDeFavoritoOuColecaoNaoSobreviveSemAFichaTemporaria() {
        // Mesmo sem o rótulo "temporário" no pacote, favorito e coleção do grupo retirado não podem aparecer.
        val p = exportarPortavel(acervoMisto(), setOf("gt"))
        val previa = previaRestauracao(p.texto, emptyList())
        assertEquals(2, previa.favoritos)
        assertTrue(previa.colecoes.none { "gt" in it.grupos || it.nome == "So Temporario" })
    }

    @Test fun semSaberOsGruposTemporariosAExportacaoEhRecusadaESemGravar() {
        val r = montarPacoteDoAcervo(acervoMisto(), gruposTemporarios = null)
        assertTrue(r.isFailure)
        val falha = r.exceptionOrNull()!!
        assertEquals(MENSAGEM_TEMPORARIO_DESCONHECIDO, falha.message)
        assertEquals(
            "$MENSAGEM_TEMPORARIO_DESCONHECIDO. Nada foi gravado.",
            mensagemFalhaExportacao(falha)
        )
        // Conjunto vazio informado é uma afirmação do chamador e segue o caminho normal.
        assertEquals(5, montarPacoteDoAcervo(acervoMisto(), emptySet()).getOrThrow().fichas)
        assertEquals(4, montarPacoteDoAcervo(acervoMisto(), setOf("gt")).getOrThrow().fichas)
    }

    @Test fun seTodoOAcervoAprovadoForTemporarioNaoSaiPacoteVazio() {
        val soTemporario = AcervoLocal(listOf(ficha("t1", "gt")), favoritos = setOf("gt"))
        val r = montarPacoteDoAcervo(soTemporario, setOf("gt"))
        assertTrue(r.isFailure)
        assertTrue(mensagemFalhaExportacao(r.exceptionOrNull()!!).endsWith("Nada foi gravado."))
    }

    @Test fun colecaoVaziaDesdeSempreContinuaESoACheiaDeTemporariosSai() {
        val local = AcervoLocal(
            listOf(ficha("a1", "ga"), ficha("t1", "gt")),
            colecoes = EstadoColecoes(listOf(Colecao("vazia", "Vazia", emptySet()), Colecao("so-t", "Só T", setOf("gt"))))
        )
        val perfil = PerfilFalso()
        val p = exportarPortavel(local, setOf("gt"))
        restaurarPortavel(previaRestauracao(p.texto, emptyList()), perfil, confirmado = true)
        assertEquals(listOf("Vazia"), perfil.estado.colecoes.colecoes.map { it.nome })
    }

    @Test fun exportacaoDoAcervoMistoComFalhaDeGravacaoEIntegridadeInformaSemAlterarOAcervo() {
        val local = acervoMisto()
        val p = montarPacoteDoAcervo(local, setOf("gt")).getOrThrow()
        val cheio = object : OutputStream() {
            override fun write(b: Int): Unit = throw IOException("No space left on device")
        }
        assertEquals(
            ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA),
            gravarPacoteSeguro(p, Long.MAX_VALUE, abrirSaida = { cheio }, reler = { null })
        )
        val saida = ByteArrayOutputStream()
        val divergente = gravarPacoteSeguro(p, Long.MAX_VALUE, abrirSaida = { saida }, reler = { saida.toString("UTF-8").dropLast(3) })
        assertTrue(divergente is ResultadoExportacao.Falhou)
        assertFalse(saida.toString("UTF-8").contains(textoTemporario))
        assertEquals(acervoMisto(), local)
    }

    @Test fun importarPacoteComConflitoEmAcervoMistoNaoApagaNemSobrescreveSemEscolha() {
        // Local já tem "b" diferente e uma ficha temporária própria: a importação não toca nelas sem a escolha explícita.
        val local = AcervoLocal(
            listOf(ficha("b", "gb", d = dados("Texto local")), ficha("t1", "gt", cliente = textoTemporario)),
            favoritos = setOf("gt")
        )
        val previa = previaRestauracao(pacote().texto, local.fichas)
        assertEquals(1, resumoDaPrevia(previa).conflitos)
        val perfil = PerfilFalso(local)
        assertEquals(ResultadoRestauracao.NaoConfirmada, restaurarPortavel(previa, perfil, confirmado = false, substituirConflitos = true))
        assertEquals(local, perfil.estado)
        restaurarPortavel(previa, perfil, confirmado = true, substituirConflitos = false)
        assertEquals(dados("Texto local"), perfil.estado.fichas.single { it.id == "b" }.dados)
        assertTrue(perfil.estado.fichas.any { it.id == "t1" })
        assertTrue(perfil.apagados.isEmpty())
    }

    @Test fun vinculosPersistidosExcluemConversaTemporariaFavoritosEColecoesAposReiniciar() {
        val raiz = Files.createTempDirectory("portabilidade-materiais").toFile()
        try {
            val repo = RepositorioMateriais(raiz)
            val idNormal = repo.rascunhoAtual()
            val normal = MateriaisAtendimentoEstado(repo, idNormal)
            normal.aplicar(normal.carregarDoDisco())
            normal.salvarAgora()
            assertEquals(idNormal, repo.vincularRascunhoAoGrupo("ga"))

            val idTemp = repo.rascunhoAtual()
            val temporario = MateriaisAtendimentoEstado(repo, idTemp)
            temporario.aplicar(temporario.carregarDoDisco())
            temporario.alterarSessao(SessaoConhecimento(idTemp, temporaria = true))
            temporario.alterarSessao(SessaoConhecimento(idTemp, temporaria = false))
            temporario.salvarAgora()
            assertEquals(idTemp, repo.vincularRascunhoAoGrupo("gt"))

            // Nova instância simula reinício do processo lendo apenas o que ficou em disco.
            val reaberto = RepositorioMateriais(raiz)
            val grupos = gruposTemporariosPersistidos(reaberto)
            assertEquals(setOf("gt"), grupos)

            val preparo = prepararExportacaoDoAcervo(acervoMisto(), grupos, Long.MAX_VALUE)
            assertTrue(preparo is PreparoExportacao.Pronto)
            val p = (preparo as PreparoExportacao.Pronto).pacote
            assertEquals(4, p.fichas)

            val saida = ByteArrayOutputStream()
            val exportado = gravarPacoteSeguro(
                p,
                espacoLivre = Long.MAX_VALUE,
                abrirSaida = { saida },
                reler = { lerPacote(ByteArrayInputStream(saida.toByteArray())) }
            )
            assertEquals(ResultadoExportacao.Exportada(p), exportado)
            val textoGravado = saida.toByteArray().toString(Charsets.UTF_8)
            for (proibido in listOf(textoTemporario, "Plano temporario", "So Temporario", "\"gt\"")) {
                assertFalse(proibido, textoGravado.contains(proibido))
            }

            val perfil = PerfilFalso()
            val previa = previaRestauracao(lerPacote(ByteArrayInputStream(saida.toByteArray())), emptyList())
            assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Restaurada)
            assertEquals(setOf("a1", "a2", "b", "outra", "rascunho"), perfil.estado.fichas.map { it.id }.toSet())
            assertEquals(setOf("ga", "gr"), perfil.estado.favoritos)
            assertEquals(listOf("Comércio", "Mesa"), perfil.estado.colecoes.colecoes.map { it.nome })
        } finally {
            raiz.deleteRecursively()
        }
    }

    @Test fun erroDeLeituraDosVinculosBloqueiaAntesDoSeletorESemAssumirConjuntoVazio() {
        val raiz = Files.createTempDirectory("portabilidade-vinculos-invalidos").toFile()
        try {
            // Sem arquivo de vínculos (acervo antigo/limpo): conjunto vazio legítimo.
            assertEquals(emptySet<String>(), gruposTemporariosPersistidos(RepositorioMateriais(raiz)))

            val arquivo = File(raiz, "vinculos.json")
            for (invalido in listOf("[", """{"vinculos":{},"temporarios":false}""", """{"versao":2,"vinculos":{}}""")) {
                arquivo.writeText(invalido)
                val grupos = gruposTemporariosPersistidos(RepositorioMateriais(raiz))
                assertNull(invalido, grupos)
                val preparo = prepararExportacaoDoAcervo(acervoMisto(), grupos, Long.MAX_VALUE)
                assertEquals(
                    PreparoExportacao.Bloqueado("$MENSAGEM_TEMPORARIO_DESCONHECIDO. Nada foi gravado."),
                    preparo
                )
            }
        } finally {
            raiz.deleteRecursively()
        }
    }

    @Test fun bloqueiosDeAcervoVazioOuSemEspacoRecusamAntesDoSeletor() {
        val vazio = prepararExportacaoDoAcervo(
            AcervoLocal(),
            gruposTemporarios = emptySet(),
            espacoLivre = Long.MAX_VALUE
        )
        assertEquals(
            PreparoExportacao.Bloqueado("Não há dados no espaço de trabalho para exportar. Nada foi gravado."),
            vazio
        )

        val soRascunho = prepararExportacaoDoAcervo(
            AcervoLocal(listOf(ficha("r1", aprovada = false))),
            gruposTemporarios = emptySet(),
            espacoLivre = Long.MAX_VALUE
        )
        assertTrue(soRascunho is PreparoExportacao.Pronto)

        val semEspaco = prepararExportacaoDoAcervo(
            origem,
            gruposTemporarios = emptySet(),
            espacoLivre = 128L
        )
        assertEquals(
            PreparoExportacao.Bloqueado("Espaço livre insuficiente para exportar. Nada foi gravado."),
            semEspaco
        )
    }

    @Test fun limiteDeCincoMegabytesEmUtf8ComAcentosAceitaNoTetoERecusaAcimaAntesDeAbrirDestino() {
        val blocoAcentuado = "Simulação financeira com revisão çãõéáíóú ".repeat(10_000)
        val fixas = (1..9).map { i -> ficha("f$i", "g$i", d = dados(blocoAcentuado)) }
        val prefixoAjuste = "Revisão final com çãõéáíóú "
        val medidaBase = exportarPortavel(AcervoLocal(fixas + ficha("f10", "g10", d = dados(prefixoAjuste))))
            .texto.toByteArray(Charsets.UTF_8).size
        val faltaParaTeto = LIMITE_PACOTE_BYTES - medidaBase
        assertTrue("medidaBase=$medidaBase, falta=$faltaParaTeto", faltaParaTeto in 1..700_000)

        val acervoNoTeto = AcervoLocal(fixas + ficha("f10", "g10", d = dados(prefixoAjuste + "a".repeat(faltaParaTeto))))
        val preparoOk = prepararExportacaoDoAcervo(acervoNoTeto, emptySet(), Long.MAX_VALUE)
        assertTrue(preparoOk is PreparoExportacao.Pronto)
        val noTeto = (preparoOk as PreparoExportacao.Pronto).pacote
        assertEquals(LIMITE_PACOTE_BYTES, noTeto.texto.toByteArray(Charsets.UTF_8).size)
        assertTrue(noTeto.texto.length < LIMITE_PACOTE_BYTES)

        val saida = ByteArrayOutputStream()
        val gravado = gravarPacoteSeguro(
            noTeto,
            espacoLivre = Long.MAX_VALUE,
            abrirSaida = { saida },
            reler = { lerPacote(ByteArrayInputStream(saida.toByteArray())) }
        )
        assertEquals(ResultadoExportacao.Exportada(noTeto), gravado)
        assertEquals(LIMITE_PACOTE_BYTES, saida.size())
        assertTrue(previaRestauracao(lerPacote(ByteArrayInputStream(saida.toByteArray())), emptyList()).podeRestaurar)

        // 1 byte UTF-8 acima do teto (ainda abaixo de 5.000.000 caracteres UTF-16 por causa dos acentos).
        val acervoAcima = AcervoLocal(fixas + ficha("f10", "g10", d = dados(prefixoAjuste + "a".repeat(faltaParaTeto + 1))))
        assertTrue(montarPacoteDoAcervo(acervoAcima, emptySet()).isFailure)
        assertEquals(
            PreparoExportacao.Bloqueado("Acervo grande demais para um pacote. Nada foi gravado."),
            prepararExportacaoDoAcervo(acervoAcima, emptySet(), Long.MAX_VALUE)
        )

        var abriuDestino = false
        val pacoteAcimaDireto = PacotePortavel(noTeto.texto + " ", fichas = 10, colecoes = 0, favoritos = 0, recusadas = 0)
        assertEquals(LIMITE_PACOTE_BYTES + 1, pacoteAcimaDireto.texto.toByteArray(Charsets.UTF_8).size)
        val recusaGravacao = gravarPacoteSeguro(
            pacoteAcimaDireto,
            espacoLivre = Long.MAX_VALUE,
            abrirSaida = {
                abriuDestino = true
                ByteArrayOutputStream()
            },
            reler = { null }
        )
        assertEquals(ResultadoExportacao.Falhou("Acervo grande demais para um pacote. Nada foi gravado."), recusaGravacao)
        assertFalse(abriuDestino)
    }

    // ---- Fases ocupadas, guarda de reentrada e cancelamento ----

    @Test fun fasesDePortabilidadeTemStatusEmPortuguesESoOciosaFicaLivre() {
        assertFalse(FasePortabilidade.OCIOSA.ocupada)
        assertNull(FasePortabilidade.OCIOSA.textoStatus)

        val ocupadas = listOf(
            FasePortabilidade.PREPARANDO_EXPORTACAO,
            FasePortabilidade.EXPORTANDO,
            FasePortabilidade.LENDO_PREVIA,
            FasePortabilidade.RESTAURANDO
        )
        for (fase in ocupadas) {
            assertTrue(fase.name, fase.ocupada)
            assertFalse(fase.name, fase.textoStatus.isNullOrBlank())
        }
        assertEquals("Restaurando biblioteca…", FasePortabilidade.RESTAURANDO.textoStatus)
    }

    @Test fun controlePortabilidadeTransitaFasesEmVooUnicoELiberaNoFinallyMesmoComErro() = runBlocking {
        val historico = mutableListOf<FasePortabilidade>()
        val guarda = GuardaReentrada()
        val controle = ControlePortabilidade(guarda = guarda, aoMudarFase = { historico += it })

        assertEquals(FasePortabilidade.OCIOSA, controle.fase)
        assertFalse(controle.ocupada)

        controle.executar(FasePortabilidade.PREPARANDO_EXPORTACAO) {
            assertEquals(FasePortabilidade.PREPARANDO_EXPORTACAO, controle.fase)
            assertTrue(controle.ocupada)
            assertTrue(guarda.ocupada())
        }
        controle.executar(FasePortabilidade.EXPORTANDO) {
            assertEquals(FasePortabilidade.EXPORTANDO, controle.fase)
        }
        controle.executar(FasePortabilidade.LENDO_PREVIA) {
            assertEquals(FasePortabilidade.LENDO_PREVIA, controle.fase)
        }

        val falha = runCatching {
            controle.executar(FasePortabilidade.RESTAURANDO) {
                assertEquals(FasePortabilidade.RESTAURANDO, controle.fase)
                throw IOException("Falha simulada")
            }
        }.exceptionOrNull()
        assertTrue(falha is IOException)
        assertEquals(FasePortabilidade.OCIOSA, controle.fase)
        assertFalse(controle.ocupada)
        assertFalse(guarda.ocupada())

        assertEquals(
            listOf(
                FasePortabilidade.PREPARANDO_EXPORTACAO,
                FasePortabilidade.OCIOSA,
                FasePortabilidade.EXPORTANDO,
                FasePortabilidade.OCIOSA,
                FasePortabilidade.LENDO_PREVIA,
                FasePortabilidade.OCIOSA,
                FasePortabilidade.RESTAURANDO,
                FasePortabilidade.OCIOSA
            ),
            historico
        )

        // Depois da falha, uma nova operação volta a entrar normalmente.
        assertEquals("ok", controle.executar(FasePortabilidade.EXPORTANDO) { "ok" })
    }

    @Test fun confirmacaoRapidaDuplicadaExecutaRestauracaoApenasUmaVez() = runBlocking {
        val previa = previaRestauracao(pacote().texto, emptyList())
        val perfil = PerfilFalso()
        val controle = ControlePortabilidade()
        val liberarGravacao = CompletableDeferred<Unit>()
        var restauracoesExecutadas = 0
        val mensagens = mutableListOf<String>()

        suspend fun simularConfirmar() {
            controle.executar(FasePortabilidade.RESTAURANDO) {
                restauracoesExecutadas++
                liberarGravacao.await()
                val resultado = restaurarPortavel(previa, perfil, confirmado = true)
                mensagens += mensagemResultado(resultado)
            }
        }

        val primeira = launch(start = CoroutineStart.UNDISPATCHED) { simularConfirmar() }
        assertEquals(FasePortabilidade.RESTAURANDO, controle.fase)
        assertTrue(controle.ocupada)

        // Segundo toque rápido em confirmar e tentativas concorrentes de exportar/importar são rejeitados.
        val segunda = launch(start = CoroutineStart.UNDISPATCHED) { simularConfirmar() }
        assertNull(controle.executar(FasePortabilidade.PREPARANDO_EXPORTACAO) { "nao deve rodar" })
        assertNull(controle.executar(FasePortabilidade.EXPORTANDO) { "nao deve rodar" })
        assertNull(controle.executar(FasePortabilidade.LENDO_PREVIA) { "nao deve rodar" })

        liberarGravacao.complete(Unit)
        primeira.join()
        segunda.join()

        assertEquals(1, restauracoesExecutadas)
        assertEquals(1, mensagens.size)
        assertEquals("5 explicador(es) importado(s) como rascunho para revisão.", mensagens.single())
        assertEquals(FasePortabilidade.OCIOSA, controle.fase)
        assertFalse(controle.ocupada)
    }

    @Test fun cancelarDuranteRestauracaoEhRejeitadoEPreservaPreviaAteTerminar() = runBlocking {
        var previa: PreviaRestauracao? = previaRestauracao(pacote().texto, emptyList())
        var mensagem: String? = null
        val perfil = PerfilFalso()
        val controle = ControlePortabilidade()
        val liberarGravacao = CompletableDeferred<Unit>()

        val restauracao = launch(start = CoroutineStart.UNDISPATCHED) {
            controle.executar(FasePortabilidade.RESTAURANDO) {
                val p = previa ?: return@executar
                liberarGravacao.await()
                val resultado = restaurarPortavel(p, perfil, confirmado = true)
                previa = null
                mensagem = mensagemResultado(resultado)
            }
        }

        // Cancelar enquanto restaura não limpa a prévia nem sobrescreve a mensagem.
        val cancelouDurante = controle.executarCancelamento {
            previa = null
            mensagem = mensagemResultado(ResultadoRestauracao.NaoConfirmada)
        }
        assertFalse(cancelouDurante)
        assertNotNull(previa)
        assertNull(mensagem)

        liberarGravacao.complete(Unit)
        restauracao.join()

        assertNull(previa)
        assertEquals("5 explicador(es) importado(s) como rascunho para revisão.", mensagem)
        assertEquals(FasePortabilidade.OCIOSA, controle.fase)

        // Quando ocioso, cancelar uma nova prévia volta a funcionar normalmente.
        previa = previaRestauracao(pacote().texto, emptyList())
        val cancelouOcioso = controle.executarCancelamento {
            previa = null
            mensagem = mensagemResultado(ResultadoRestauracao.NaoConfirmada)
        }
        assertTrue(cancelouOcioso)
        assertNull(previa)
        assertEquals("Importação cancelada. Nada foi alterado.", mensagem)
    }

    @Test fun portabilidadeViewModelRetemPreviaESubstituicaoELimpaAoTrocarOuCancelar() {
        val vm = PortabilidadeViewModel()
        assertNull(vm.previaPortavel)
        assertFalse(vm.substituirConflitos)

        // Sem prévia ativa, marcar substituição ou restauração da lixeira não tem efeito.
        vm.definirSubstituirConflitos(true)
        vm.definirRestaurarDaLixeira(true)
        assertFalse(vm.substituirConflitos)
        assertFalse(vm.restaurarDaLixeira)

        val previa1 = previaRestauracao(pacote().texto, listOf(ficha("b", "gb", d = dados("Texto local"))))
        val previa2 = previaRestauracao(pacote().texto, emptyList())

        vm.definirPrevia(previa1)
        assertEquals(previa1, vm.previaPortavel)
        assertFalse(vm.substituirConflitos)
        assertFalse(vm.restaurarDaLixeira)

        vm.definirSubstituirConflitos(true)
        vm.definirRestaurarDaLixeira(true)
        assertTrue(vm.substituirConflitos)
        assertTrue(vm.restaurarDaLixeira)

        // Carregar uma nova prévia reinicia ambas as escolhas.
        vm.definirPrevia(previa2)
        assertEquals(previa2, vm.previaPortavel)
        assertFalse(vm.substituirConflitos)
        assertFalse(vm.restaurarDaLixeira)

        // Cancelar ou encerrar restauração limpa prévia e escolhas.
        vm.definirSubstituirConflitos(true)
        vm.definirRestaurarDaLixeira(true)
        assertTrue(vm.substituirConflitos)
        assertTrue(vm.restaurarDaLixeira)
        vm.limparPrevia()
        assertNull(vm.previaPortavel)
        assertFalse(vm.substituirConflitos)
        assertFalse(vm.restaurarDaLixeira)
    }

    @Test fun resumoDaPreviaEMensagemResultadoInformamItensNaLixeiraERetencao() {
        val tLixo = 1_800_000_000_000L
        val agora = tLixo + 10 * MS_POR_DIA
        val naLixeira1 = ficha("a1", "ga", 1).copy(excluidaEm = tLixo)
        val naLixeira2 = ficha("b", "gb").copy(excluidaEm = tLixo + 5 * MS_POR_DIA)
        val ativaEmConflito = ficha("outra", "gr", cliente = "Cliente Exemplo Dois", d = dados("Alterada localmente"))
        val previa = previaRestauracao(pacote().texto, listOf(naLixeira1, naLixeira2, ativaEmConflito))

        val resumo = resumoDaPrevia(previa, agora = agora)
        assertEquals(1, resumo.conflitosAtivos)
        assertEquals(2, resumo.conflitosNaLixeira)
        assertEquals(3, resumo.conflitos)
        assertTrue(resumo.linhas.first().contains("Conflitos ativos: 1 · Na lixeira: 2"))
        assertNotNull(resumo.avisoLixeira)
        assertTrue(resumo.avisoLixeira!!.contains("2 explicadores deste backup estão na lixeira"))
        assertTrue(resumo.avisoLixeira!!.contains("expiram em até 20 dias"))

        val msgVazioComLixeira = mensagemResultado(
            ResultadoRestauracao.Restaurada(gravadas = emptyList(), mantidosNaLixeira = 2)
        )
        assertTrue(msgVazioComLixeira.contains("2 explicadores deste backup continuaram na lixeira"))
        assertTrue(msgVazioComLixeira.contains("30 dias"))

        val msgImportadoComUmNaLixeira = mensagemResultado(
            ResultadoRestauracao.Restaurada(gravadas = listOf(ficha("novo")), mantidosNaLixeira = 1)
        )
        assertTrue(msgImportadoComUmNaLixeira.contains("1 explicador(es) importado(s)"))
        assertTrue(msgImportadoComUmNaLixeira.contains("1 explicador deste backup continuou na lixeira"))
    }
}
