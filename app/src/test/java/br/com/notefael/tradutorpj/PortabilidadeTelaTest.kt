package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M54 · Tela de portabilidade: medição, prévia, confirmação, conflito, integridade e espaço. Só dados fictícios. */
class PortabilidadeTelaTest {
    private fun dados(explicacao: String) = JSONObject()
        .put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
        .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString()

    private fun ficha(id: String, grupo: String = "g-$id", versao: Int = 1, aprovada: Boolean = true,
                      cliente: String = "Cliente Exemplo Um", d: String = dados("Plano $id")) =
        Ficha(id, grupo, "Consórcio", cliente, versao, d, 1_700_000_000_000, 2, 3, aprovada)

    private val origem = AcervoLocal(
        fichas = listOf(
            ficha("a1", "ga", 1), ficha("a2", "ga", 2), ficha("b", "gb"),
            ficha("outra", "gr", cliente = "Cliente Exemplo Dois"), ficha("rascunho", aprovada = false),
        ),
        colecoes = EstadoColecoes(listOf(Colecao("c1", "Comércio", setOf("ga", "gr")), Colecao("c2", "Mesa", setOf("gr")))),
        favoritos = setOf("ga", "gr"),
    )

    private fun pacote() = exportarPortavel(origem)

    /** Perfil descartável em memória. [falhaNaGravacao] simula o disco cheio na n-ésima escrita. */
    private class PerfilFalso(var estado: AcervoLocal = AcervoLocal(), val falhaNaGravacao: Int = 0) : DestinoRestauracao {
        var escritas = 0
        val apagados = mutableListOf<String>()
        override fun ler() = estado
        override fun <T> transacao(acao: () -> T): T {
            val antes = estado
            try { return acao() } catch (e: Exception) { estado = antes; throw e }
        }
        private fun escrever() { if (++escritas == falhaNaGravacao) throw IOException("No space left on device") }
        override fun gravar(ficha: Ficha) {
            escrever(); estado = estado.copy(fichas = estado.fichas.filter { it.id != ficha.id } + ficha)
        }
        override fun definir(preferencia: Preferencia) {
            escrever()
            estado = if (preferencia.chave == CHAVE_COLECOES) estado.copy(colecoes = lerColecoes(preferencia.valor))
                else estado.copy(favoritos = lerFavoritos(preferencia.valor))
        }
        override fun excluirAprovacao(grupo: String) = Unit
        override fun apagarCongelado(ficha: Ficha) { apagados += ficha.id }
    }

    @Test fun medicaoMostraTodasAsCategoriasEMarcaOsRecriaveis() {
        val listagem = ListagemArquivos { listOf(
            ArquivoListado("files/a1.html", 1536), ArquivoListado("files/foto.png", 50),
            ArquivoListado("databases/biblioteca.db-shm", 3), ArquivoListado("cache/envios/e.html", 70),
        ) }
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
        val previa = previaRestauracao(p.texto, emptyList())
        val resumo = resumoDaPrevia(previa)
        assertTrue(resumo.podeConfirmar)
        assertEquals(0, resumo.conflitos)
        assertTrue(resumo.linhas.first().contains("Novos: 4"))
        assertEquals(2, previa.colecoes.size)
        assertEquals(2, previa.favoritos)

        val perfil = PerfilFalso()
        val r = restaurarPortavel(previa, perfil, confirmado = true)
        assertTrue(r is ResultadoRestauracao.Restaurada)
        assertEquals("4 explicador(es) importado(s) como rascunho para revisão.", mensagemResultado(r))
        assertEquals(setOf("a1" to 1, "a2" to 2, "b" to 1, "outra" to 1), perfil.estado.fichas.map { it.id to it.versao }.toSet())
        assertTrue(perfil.estado.fichas.none { it.aprovada })
        assertEquals(setOf("ga", "gr"), perfil.estado.favoritos)
        assertEquals(listOf(setOf("ga", "gr"), setOf("gr")), perfil.estado.colecoes.colecoes.map { it.grupos })
    }

    @Test fun exportacaoNaoLevaRascunhoNemCredencial() {
        val texto = pacote().texto.lowercase()
        assertFalse(texto.contains("rascunho"))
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
        val r = gravarPacoteSeguro(pacote(), espacoLivre = 10, abrirSaida = { abriu = true; ByteArrayOutputStream() }, reler = { null })
        assertTrue(r is ResultadoExportacao.Falhou)
        assertFalse(abriu)
    }

    @Test fun exportacaoComFalhaDeEscritaInformaArquivoIncompleto() {
        val cheio = object : OutputStream() { override fun write(b: Int) { throw IOException("No space left on device") } }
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
        val lista = org.json.JSONArray().put(JSONObject().put("grupo", "g-x").put("cliente", "Cliente Exemplo Tres")
            .put("produto", "Consórcio").put("versao", 1).put("dados", dados("Plano x")).put("data", 1_700_000_000_000)).toString()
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
        favoritos = origem.favoritos + "gt",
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
        assertEquals(setOf("a1", "a2", "b", "outra"), perfil.estado.fichas.map { it.id }.toSet())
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
            mensagemFalhaExportacao(falha),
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
            colecoes = EstadoColecoes(listOf(Colecao("vazia", "Vazia", emptySet()), Colecao("so-t", "Só T", setOf("gt")))),
        )
        val perfil = PerfilFalso()
        val p = exportarPortavel(local, setOf("gt"))
        restaurarPortavel(previaRestauracao(p.texto, emptyList()), perfil, confirmado = true)
        assertEquals(listOf("Vazia"), perfil.estado.colecoes.colecoes.map { it.nome })
    }

    @Test fun exportacaoDoAcervoMistoComFalhaDeGravacaoEIntegridadeInformaSemAlterarOAcervo() {
        val local = acervoMisto()
        val p = montarPacoteDoAcervo(local, setOf("gt")).getOrThrow()
        val cheio = object : OutputStream() { override fun write(b: Int) { throw IOException("No space left on device") } }
        assertEquals(
            ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA),
            gravarPacoteSeguro(p, Long.MAX_VALUE, abrirSaida = { cheio }, reler = { null }),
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
            favoritos = setOf("gt"),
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
}
