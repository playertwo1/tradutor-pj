package br.com.notefael.tradutorpj

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** M55 · Coleções ilegíveis e vínculo dos materiais. Dados fictícios; sem Android, rede ou Room. */
class M55BackupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun repositorio() = RepositorioMateriais(File(tmp.root, "materiais"))

    private fun dados(explicacao: String) = JSONObject()
        .put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
        .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString()

    private fun ficha(id: String, grupo: String = "g-$id") = Ficha(id, grupo, "Consórcio", "Cliente Exemplo Um", 1, dados("Plano $id"), 1_700_000_000_000, 2, 3, true)

    /** Atendimento com a marca de conversa temporária, como a tela grava. */
    private fun gravarAtendimento(repo: RepositorioMateriais, id: String, temporario: Boolean) {
        repo.gravar(DadosAtendimento(id, BaseConhecimento(), emptyList(), emptyMap(), emptyMap(), emptyList(), origemTemporaria = temporario))
    }

    // ---- Coleções: valor ilegível nunca vira lista vazia para quem grava.

    @Test
    fun colecoesIlegiveisSaoDetectadasEmCadaCaso() {
        val semLista = """{"versao":1}"""
        val versaoNova = """{"versao":2,"colecoes":[]}"""
        val semGrupos = """{"versao":1,"colecoes":[{"id":"c1","nome":"Visitas"}]}"""
        val semId = """{"versao":1,"colecoes":[{"nome":"Visitas","grupos":[]}]}"""
        val itemTexto = """{"versao":1,"colecoes":["Visitas"]}"""
        for (valor in listOf("{", "não é json", versaoNova, semLista, semGrupos, semId, itemTexto)) {
            assertNull("deveria ser ilegível: $valor", lerColecoesOuNulo(valor))
            assertEquals(EstadoColecoes(), lerColecoes(valor))
        }
    }

    @Test
    fun valorAusenteOuVazioContinuaSendoListaVaziaNormal() {
        for (valor in listOf(null, "", "   ")) {
            assertEquals(EstadoColecoes(), lerColecoesOuNulo(valor))
        }
        val gravado = gravarColecoes(EstadoColecoes(listOf(Colecao("c1", "Visitas", setOf("g1")))))
        assertEquals(EstadoColecoes(listOf(Colecao("c1", "Visitas", setOf("g1")))), lerColecoesOuNulo(gravado))
    }

    // ---- Vínculo dos materiais à ficha gerada.

    @Test
    fun vinculoComVinculosCorrompidoLancaESemMexerNoArquivo() {
        File(tmp.root, "materiais").mkdirs()
        File(tmp.root, "materiais/vinculos.json").writeText("{")
        val repo = repositorio()

        val erro = assertThrows(FalhaVinculoMateriais::class.java) {
            vincularMateriaisDaGeracao(repo, "g1", fichaNova = true, materiaisNoEnvio = false)
        }

        assertNotNull(erro.cause)
        assertEquals("{", File(tmp.root, "materiais/vinculos.json").readText())
    }

    @Test
    fun origemTemporariaMarcaAVersaoUmEAVersaoSeguinteComMateriais() {
        val repo = repositorio()
        val primeiro = repo.rascunhoAtual()
        gravarAtendimento(repo, primeiro, temporario = true)

        vincularMateriaisDaGeracao(repo, "g1", fichaNova = true, materiaisNoEnvio = true)

        assertEquals("g1", repo.grupoDo(primeiro))
        assertEquals(setOf("g1"), repo.gruposTemporarios())

        val segundo = repo.rascunhoAtual()
        assertNotEquals(primeiro, segundo)
        gravarAtendimento(repo, segundo, temporario = true)

        vincularMateriaisDaGeracao(repo, "g1", fichaNova = false, materiaisNoEnvio = true)

        assertEquals("g1", repo.grupoDo(segundo))
        assertEquals(setOf("g1"), repo.gruposTemporarios())
    }

    @Test
    fun versaoSeguinteSemMateriaisNaoAlteraNada() {
        val repo = repositorio()
        val id = repo.rascunhoAtual()
        gravarAtendimento(repo, id, temporario = true)

        vincularMateriaisDaGeracao(repo, "g1", fichaNova = false, materiaisNoEnvio = false)

        assertEquals(id, repo.rascunhoAtual())
        assertNull(repo.grupoDo(id))
        assertTrue(repo.gruposTemporarios().isEmpty())
        assertFalse(File(tmp.root, "materiais/vinculos.json").exists())
    }

    // ---- Backup: coleções ilegíveis não são sobrescritas nem viram pacote silencioso.

    /** Perfil em memória que conta as gravações. Igual ao de PortabilidadeTelaTest, sem dependência entre arquivos de teste. */
    private class PerfilEmMemoria(var estado: AcervoLocal = AcervoLocal()) : DestinoRestauracao {
        var escritas = 0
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
        override fun gravar(ficha: Ficha) {
            escritas++
            estado = estado.copy(fichas = estado.fichas + ficha)
        }
        override fun definir(preferencia: Preferencia) {
            escritas++
        }
        override fun excluirAprovacao(grupo: String) = Unit
        override fun apagarCongelado(ficha: Ficha) = Unit
    }

    /** Pacote no formato atual com a coleção em [conteudoColecoes] (texto livre, para testar valores ruins). */
    private fun pacoteComColecoes(conteudoColecoes: String): String {
        val itens = listOf(
            itemDePacoteDeTeste("colecoes", conteudoColecoes),
            itemDePacoteDeTeste("favoritos", gravarFavoritos(emptySet()))
        )
        val resumo = sha256Hex("1\n" + itens.joinToString("\n") { "${it.getString("tipo")}\u0000${it.getString("id")}\u0000${it.getString("sha256")}" })
        return JSONObject()
            .put("formato", "tradutor-pj-portavel").put("esquema", 1).put("sha256", resumo)
            .put("inventario", JSONArray(itens))
            .toString()
    }

    private fun itemDePacoteDeTeste(tipo: String, conteudo: String) = JSONObject()
        .put("tipo", tipo).put("id", tipo).put("sha256", sha256Hex(conteudo)).put("conteudo", conteudo)

    @Test
    fun restauracaoNaoSobrescreveColecoesIlegiveisNemGravaFichas() {
        val pacote = exportarPortavel(AcervoLocal(listOf(ficha("n1", "gn"))))
        val previa = previaRestauracao(pacote.texto, emptyList())
        val antes = AcervoLocal(
            listOf(ficha("l1", "gl")),
            colecoesIlegiveis = true
        )
        val destino = PerfilEmMemoria(antes)

        val resultado = restaurarPortavel(previa, destino, confirmado = true)

        assertEquals(ResultadoRestauracao.Falhou(AVISO_COLECOES_ILEGIVEIS_RESTAURACAO), resultado)
        assertEquals(antes, destino.estado)
        assertEquals(0, destino.escritas)
    }

    @Test
    fun restauracaoComColecoesLegiveisContinuaFuncionando() {
        val pacote = exportarPortavel(AcervoLocal(listOf(ficha("n1", "gn"))))
        val previa = previaRestauracao(pacote.texto, emptyList())
        val destino = PerfilEmMemoria()

        val resultado = restaurarPortavel(previa, destino, confirmado = true)

        assertTrue(resultado is ResultadoRestauracao.Restaurada)
        assertTrue(destino.escritas > 0)
    }

    @Test
    fun pacoteComColecoesIlegiveisEhRecusadoComoArquivoIlegivel() {
        val pacote = pacoteComColecoes("""{"versao":1}""")

        val erro = assertThrows(IllegalArgumentException::class.java) {
            previaRestauracao(pacote, emptyList())
        }

        assertEquals("Arquivo incompleto ou ilegível", erro.message)
    }

    @Test
    fun pacoteComColecoesLegiveisPassaNaPrevia() {
        val local = AcervoLocal(listOf(ficha("n1", "g1")), EstadoColecoes(listOf(Colecao("c1", "Visitas", setOf("g1")))))

        val previa = previaRestauracao(exportarPortavel(local).texto, emptyList())

        assertEquals(listOf(Colecao("c1", "Visitas", setOf("g1"))), previa.colecoes)
    }

    @Test
    fun exportacaoRecusaQuandoColecoesLocaisSaoIlegiveis() {
        val local = AcervoLocal(listOf(ficha("n1", "g1")), colecoesIlegiveis = true)

        val preparo = prepararExportacaoDoAcervo(local, emptySet(), espacoLivre = 10_000_000L)

        assertEquals(
            PreparoExportacao.Bloqueado("$AVISO_COLECOES_ILEGIVEIS_EXPORTACAO. Nada foi gravado."),
            preparo
        )
    }
}
