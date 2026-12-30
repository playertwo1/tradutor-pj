package br.com.notefael.tradutorpj

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PortabilidadeRestauracaoIndexadaTest {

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

    private fun dadosEnvelope010(explicacao: String = "Plano legado 0.1.0") = JSONObject()
        .put("formato", "0.1.0")
        .put("dados", JSONObject(dados(explicacao)))
        .toString()

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        versao: Int = 1,
        aprovada: Boolean = true,
        cliente: String = "Padaria Aurora Ltda",
        produto: String = "Consórcio",
        d: String = dados("Plano $id"),
        excluidaEm: Long? = null
    ) = Ficha(id, grupo, produto, cliente, versao, d, 1_700_000_000_000, 2, 3, aprovada, excluidaEm)

    private class DestinoContado(
        estadoInicial: AcervoLocal = AcervoLocal(),
        private val simularCustoLeitura: (() -> Unit)? = null
    ) : DestinoRestauracao {
        private var estadoBase: AcervoLocal = estadoInicial
        private val fichasPorId = LinkedHashMap<String, Ficha>(estadoInicial.fichas.size).apply {
            for (f in estadoInicial.fichas) put(f.id, f)
        }
        private val temDuplicataLocal = fichasPorId.size != estadoInicial.fichas.size
        private var fichasLista: MutableList<Ficha>? = if (temDuplicataLocal) estadoInicial.fichas.toMutableList() else null

        val estado: AcervoLocal
            get() = estadoBase.copy(fichas = fichasLista?.toList() ?: fichasPorId.values.toList())

        var leituras = 0
        val aprovacoesExcluidas = mutableListOf<String>()
        val apagados = mutableListOf<String>()

        override fun ler(): AcervoLocal {
            leituras++
            simularCustoLeitura?.invoke()
            return estado
        }

        override fun <T> transacao(acao: () -> T): T {
            val antes = estado
            return try {
                acao()
            } catch (e: Exception) {
                estadoBase = antes
                if (fichasLista != null) {
                    fichasLista = antes.fichas.toMutableList()
                } else {
                    fichasPorId.clear()
                    for (f in antes.fichas) fichasPorId[f.id] = f
                }
                throw e
            }
        }

        override fun gravar(ficha: Ficha) {
            val lista = fichasLista
            if (lista != null) {
                lista.removeAll { it.id == ficha.id }
                lista.add(ficha)
            } else {
                fichasPorId.remove(ficha.id)
                fichasPorId[ficha.id] = ficha
            }
        }

        override fun definir(preferencia: Preferencia) {
            estadoBase = when (preferencia.chave) {
                CHAVE_COLECOES -> estadoBase.copy(colecoes = lerColecoes(preferencia.valor))
                CHAVE_REGRAS -> estadoBase.copy(regras = EstadoRegras.deJson(preferencia.valor))
                else -> estadoBase.copy(favoritos = lerFavoritos(preferencia.valor))
            }
        }

        override fun prepararConhecimento(base: BaseConhecimento) {
            estadoBase = estadoBase.copy(conhecimento = base)
        }

        override fun prepararMeuJeito(jeito: MeuJeito) {
            estadoBase = estadoBase.copy(meuJeito = jeito)
        }

        override fun excluirAprovacao(grupo: String) {
            aprovacoesExcluidas += grupo
        }

        override fun apagarCongelado(ficha: Ficha) {
            apagados += ficha.id
        }
    }

    @Test fun restaurarPortavelLeDestinoApenasUmaVezComESemSubstituicao() {
        val local = AcervoLocal(
            fichas = listOf(
                ficha("f1", "g1", versao = 1, aprovada = true, d = dados("Local v1")),
                ficha("f2", "g2", versao = 1, aprovada = true, d = dados("Local g2"))
            ),
            colecoes = EstadoColecoes(listOf(Colecao("c1", "Carteira", setOf("g1"))))
        )
        val pacote = exportarPortavel(
            AcervoLocal(
                fichas = listOf(
                    ficha("f1", "g1", versao = 1, aprovada = true, d = dados("Importado v1")),
                    ficha("f3", "g3", versao = 1, aprovada = true, d = dados("Novo g3"))
                ),
                colecoes = EstadoColecoes(listOf(Colecao("c1", "Carteira", setOf("g1", "g3"))))
            )
        )
        val previa = previaRestauracao(pacote.texto, local)
        assertEquals(1, previa.acervo.conflitos.size)
        assertEquals(1, previa.acervo.novos.size)

        val destinoSemSubstituir = DestinoContado(local)
        val resSem = restaurarPortavel(previa, destinoSemSubstituir, confirmado = true, substituirConflitos = false)
        assertTrue(resSem is ResultadoRestauracao.Restaurada)
        assertEquals("ler() deve ser chamado exatamente uma vez sem substituição", 1, destinoSemSubstituir.leituras)
        assertTrue(destinoSemSubstituir.aprovacoesExcluidas.isEmpty())

        val destinoComSubstituir = DestinoContado(local)
        val resCom = restaurarPortavel(previa, destinoComSubstituir, confirmado = true, substituirConflitos = true)
        assertTrue(resCom is ResultadoRestauracao.Restaurada)
        assertEquals("ler() deve ser chamado exatamente uma vez com substituição", 1, destinoComSubstituir.leituras)
        assertEquals(listOf("g1"), destinoComSubstituir.aprovacoesExcluidas)
    }

    @Test fun excluirAprovacaoSoChamadoParaGruposQuePerdemUltimaAprovada() {
        val local = AcervoLocal(
            fichas = listOf(
                // g-unico: única aprovada -> substituída -> deve excluir aprovação
                ficha("u1", "g-unico", versao = 1, aprovada = true, d = dados("Local u1")),
                // g-parcial: duas aprovadas, só p1 substituída -> p2 continua aprovada -> NÃO exclui aprovação
                ficha("p1", "g-parcial", versao = 1, aprovada = true, d = dados("Local p1")),
                ficha("p2", "g-parcial", versao = 2, aprovada = true, d = dados("Local p2")),
                // g-todos: duas aprovadas, ambas substituídas -> deve excluir aprovação uma única vez
                ficha("t1", "g-todos", versao = 1, aprovada = true, d = dados("Local t1")),
                ficha("t2", "g-todos", versao = 2, aprovada = true, d = dados("Local t2")),
                // g-rascunho: rascunho substituído sem nenhuma aprovada -> exclui aprovação (paridade com depois.none)
                ficha("r1", "g-rascunho", versao = 1, aprovada = false, d = dados("Local r1"))
            )
        )
        val pacote = exportarPortavel(
            AcervoLocal(
                fichas = listOf(
                    ficha("u1", "g-unico", versao = 1, aprovada = true, d = dados("Novo u1")),
                    ficha("p1", "g-parcial", versao = 1, aprovada = true, d = dados("Novo p1")),
                    ficha("t1", "g-todos", versao = 1, aprovada = true, d = dados("Novo t1")),
                    ficha("t2", "g-todos", versao = 2, aprovada = true, d = dados("Novo t2")),
                    ficha("r1", "g-rascunho", versao = 1, aprovada = false, d = dados("Novo r1"))
                )
            )
        )
        val previa = previaRestauracao(pacote.texto, local)
        assertEquals(5, previa.acervo.conflitos.size)

        val destino = DestinoContado(local)
        val resultado = restaurarPortavel(previa, destino, confirmado = true, substituirConflitos = true)
        assertTrue(resultado is ResultadoRestauracao.Restaurada)
        assertEquals(1, destino.leituras)

        // Paridade exata com a consulta pós-gravação anterior: depois.none { it.grupo == g && it.aprovada }
        val gruposSubstituidos = listOf("g-unico", "g-parcial", "g-todos", "g-rascunho")
        val esperadoPosGravacao = gruposSubstituidos.filter { g ->
            destino.estado.fichas.none { it.grupo == g && it.aprovada }
        }
        assertEquals(listOf("g-unico", "g-todos", "g-rascunho"), esperadoPosGravacao)
        assertEquals(esperadoPosGravacao, destino.aprovacoesExcluidas)
        assertFalse("g-parcial ainda tem p2 aprovada", "g-parcial" in destino.aprovacoesExcluidas)
    }

    @Test fun mesclaColecoesIgnorandoCaixaEPreservaPrimeiraOcorrenciaEmChavesDuplicadas() {
        val local = AcervoLocal(
            fichas = listOf(
                // Duplicata intencional de ID na entrada local para validar semântica de primeiro match (putIfAbsent)
                ficha("dup-1", "g-dup-primeiro", versao = 1, aprovada = true, d = dados("Primeiro local")),
                ficha("dup-1", "g-dup-segundo", versao = 1, aprovada = true, d = dados("Segundo local"))
            ),
            colecoes = EstadoColecoes(
                listOf(
                    Colecao("c-local-1", "Carteira VIP", setOf("g-dup-primeiro")),
                    Colecao("c-local-2", "carteira vip", setOf("g-outro"))
                )
            ),
            conhecimento = BaseConhecimento(
                global = listOf(
                    Material("mat-dup", null, "Primeiro", "C", "O", "Texto 1", null, false),
                    Material("mat-dup", null, "Segundo", "C", "O", "Texto 2", null, false)
                ),
                memoriasGerais = listOf(
                    MemoriaLocal("mem-dup", null, "Primeira memória"),
                    MemoriaLocal("mem-dup", null, "Segunda memória")
                )
            ),
            regras = EstadoRegras(
                regras = listOf(
                    Regra("reg-dup", "Primeira regra", Destino.global),
                    Regra("reg-dup", "Segunda regra", Destino.global)
                )
            )
        )
        val pacote = exportarPortavel(
            AcervoLocal(
                fichas = listOf(
                    ficha("dup-1", "g-dup-importado", versao = 1, aprovada = true, d = dados("Importado conflito")),
                    ficha("nova-1", "g-nova-1", versao = 1, aprovada = true, d = dados("Nova 1")),
                    ficha("nova-2", "g-nova-2", versao = 1, aprovada = true, d = dados("Nova 2"))
                ),
                colecoes = EstadoColecoes(
                    listOf(
                        Colecao("c-imp-1", "CARTEIRA VIP", setOf("g-nova-1")),
                        Colecao("c-imp-2", "Nova Pasta", setOf("g-nova-2")),
                        Colecao("c-imp-3", "nova pasta", setOf("g-dup-importado"))
                    )
                ),
                conhecimento = BaseConhecimento(
                    global = listOf(Material("mat-dup", null, "Importado", "C", "O", "Texto importado", null, false)),
                    memoriasGerais = listOf(MemoriaLocal("mem-dup", null, "Memória importada"))
                ),
                regras = EstadoRegras(
                    regras = listOf(Regra("reg-dup", "Regra importada", Destino.global))
                )
            )
        )

        val previa = previaRestauracao(pacote.texto, local)
        // Primeiro match em locais: g-dup-primeiro
        assertEquals("g-dup-primeiro", previa.acervo.conflitos.single().local.grupo)
        assertEquals(2, previa.conflitosConhecimento)
        assertEquals(1, previa.conflitosRegras)

        val destino = DestinoContado(local)
        val resultado = restaurarPortavel(previa, destino, confirmado = true, substituirConflitos = true)
        assertTrue(resultado is ResultadoRestauracao.Restaurada)

        // Coleção "CARTEIRA VIP" mesclou na PRIMEIRA ocorrência ("c-local-1", "Carteira VIP"), deixando "c-local-2" intacta
        val colecoes = destino.estado.colecoes.colecoes
        assertEquals(3, colecoes.size)
        assertEquals(Colecao("c-local-1", "Carteira VIP", setOf("g-dup-primeiro", "g-nova-1")), colecoes[0])
        assertEquals(Colecao("c-local-2", "carteira vip", setOf("g-outro")), colecoes[1])
        // "nova pasta" (c-imp-3) mesclou com "Nova Pasta" (c-imp-2) recém-adicionada no mesmo pacote
        assertEquals(Colecao("c-imp-2", "Nova Pasta", setOf("g-nova-2", "g-dup-primeiro")), colecoes[2])

        // Materiais, memórias e regras substituíram o PRIMEIRO índice de cada chave duplicada
        assertEquals("Importado", destino.estado.conhecimento.global[0].titulo)
        assertEquals("Segundo", destino.estado.conhecimento.global[1].titulo)
        assertEquals("Memória importada", destino.estado.conhecimento.memoriasGerais[0].texto)
        assertEquals("Segunda memória", destino.estado.conhecimento.memoriasGerais[1].texto)
        assertEquals("Regra importada", destino.estado.regras.regras[0].texto)
        assertEquals("Segunda regra", destino.estado.regras.regras[1].texto)
    }

    @Test fun analisarAcervoReusaJsonEmEnvelopeLegado010SemQuebrarDuplicatasNemConflitos() {
        val local = ficha("leg-1", "g-leg", versao = 1, d = dadosEnvelope010("Texto legado"))
        val mesma = acervoParaJson(listOf(local))
        val analiseDuplicada = analisarAcervo(mesma, listOf(local))
        assertEquals(1, analiseDuplicada.duplicadas)
        assertTrue(analiseDuplicada.novos.isEmpty())
        assertTrue(analiseDuplicada.conflitos.isEmpty())

        val alterada = acervoParaJson(listOf(local.copy(dados = dadosEnvelope010("Texto alterado"))))
        val analiseConflito = analisarAcervo(alterada, listOf(local))
        assertEquals(0, analiseConflito.duplicadas)
        assertEquals(1, analiseConflito.conflitos.size)
    }

    /** Reproduz exatamente o algoritmo anterior (scans lineares + re-serialização JSON + segunda leitura do destino). */
    private fun executarBaselineRestauracao(
        textoPacote: String,
        localInicial: AcervoLocal,
        substituirConflitos: Boolean,
        simularLeitura: () -> Unit
    ): Pair<AcervoLocal, List<String>> {
        fun canonicoLocal(v: Any?): String = when (v) {
            is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonicoLocal(v.get(it)) }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonicoLocal(v.get(it)) }
            is String -> JSONObject.quote(v)
            else -> v.toString()
        }

        fun chaveConteudoLocal(f: Ficha) = listOf(f.produto, f.cliente, f.versao.toString(), canonicoLocal(JSONObject(f.dados))).joinToString("\u0000")

        fun analisarAcervoLegado(itens: List<JSONObject>, locais: List<Ficha>): AnaliseAcervo {
            val textoArray = JSONArray().apply { itens.forEach { put(it) } }.toString()
            val arr = JSONArray(textoArray)
            val novos = mutableListOf<Ficha>()
            val conflitos = mutableListOf<Conflito>()
            val rejeitados = mutableListOf<Rejeitado>()
            var duplicadas = 0
            val conhecidos = locais.filter { it.excluidaEm == null }
                .mapNotNull { runCatching { chaveConteudoLocal(it) }.getOrNull() }
                .toMutableSet()
            val idsNovos = mutableSetOf<String>()
            val gruposTrocados = mutableMapOf<List<String>, String>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                var f = Ficha(
                    id = o.optString("id"),
                    grupo = o.getString("grupo"),
                    cliente = o.getString("cliente"),
                    produto = o.getString("produto"),
                    versao = o.getInt("versao"),
                    dados = o.getString("dados"),
                    data = o.getLong("data"),
                    prompt = o.optInt("prompt", 1),
                    modelo = o.optInt("modelo", 1),
                    aprovada = false
                )
                validarFichaImportada(f)
                if (!conhecidos.add(chaveConteudoLocal(f))) {
                    duplicadas++
                    continue
                }
                val doGrupo = locais.filter { it.grupo == f.grupo }
                val local = locais.find { it.id == f.id }
                    ?: doGrupo.find { it.versao == f.versao && it.cliente == f.cliente && it.produto == f.produto }
                if (local != null) {
                    conflitos += Conflito(local, f)
                    continue
                }
                if (doGrupo.any { it.cliente != f.cliente || it.produto != f.produto }) {
                    f = f.copy(grupo = gruposTrocados.getOrPut(listOf(f.grupo, f.cliente, f.produto)) { java.util.UUID.randomUUID().toString() })
                }
                if (!idsNovos.add(f.id)) f = f.copy(id = java.util.UUID.randomUUID().toString())
                novos += f
            }
            return AnaliseAcervo(novos, duplicadas, conflitos, rejeitados)
        }

        fun mesclarMateriaisLegado(locais: List<Material>, vindos: List<Material>): List<Material> {
            val resultado = locais.toMutableList()
            for (m in vindos) {
                if (m.temporario) continue
                val indice = resultado.indexOfFirst { it.id == m.id }
                if (indice < 0) {
                    resultado += m
                } else if (resultado[indice] != m && substituirConflitos) {
                    resultado[indice] = m
                }
            }
            return resultado
        }

        fun mesclarMemoriasLegado(locais: List<MemoriaLocal>, vindas: List<MemoriaLocal>): List<MemoriaLocal> {
            val resultado = locais.toMutableList()
            for (m in vindas) {
                val indice = resultado.indexOfFirst { it.id == m.id }
                if (indice < 0) {
                    resultado += m
                } else if (resultado[indice] != m && substituirConflitos) {
                    resultado[indice] = m
                }
            }
            return resultado
        }

        fun mesclarRegrasLegado(local: EstadoRegras, importado: EstadoRegras): EstadoRegras {
            val resultado = local.regras.toMutableList()
            for (r in importado.regras) {
                if (r.destino.escopo == Escopo.CONVERSA) continue
                val indice = resultado.indexOfFirst { it.id == r.id }
                if (indice < 0) {
                    resultado += r
                } else if (resultado[indice] != r && substituirConflitos) {
                    resultado[indice] = r
                }
            }
            val correcoes = (local.correcoes + importado.correcoes.filter { it !in local.correcoes }).takeLast(200)
            return EstadoRegras(resultado, correcoes, local.recusadas + importado.recusadas)
        }

        fun abrirItens(texto: String): Triple<List<JSONObject>, EstadoColecoes, Triple<Set<String>, BaseConhecimento, EstadoRegras>> {
            val raiz = JSONObject(texto)
            val esquema = raiz.optInt("esquema")
            val inv = raiz.getJSONArray("inventario")
            val itens = (0 until inv.length()).map { inv.getJSONObject(it) }
            val resumo = sha256Hex(
                "$esquema\n" + itens.joinToString("\n") {
                    "${it.getString("tipo")}\u0000${it.getString("id")}\u0000${it.getString("sha256")}"
                }
            )
            require(itens.all { sha256Hex(it.getString("conteudo")) == it.getString("sha256") } && resumo == raiz.getString("sha256"))
            val fichas = itens.filter { it.getString("tipo") == "ficha" || it.getString("tipo") == "rascunho" }
                .map { JSONObject(it.getString("conteudo")) }
            val colecoes = lerColecoes(itens.single { it.getString("tipo") == "colecoes" }.getString("conteudo"))
            val favoritos = lerFavoritos(itens.single { it.getString("tipo") == "favoritos" }.getString("conteudo"))
            val conhecimento = BaseConhecimento.deJson(itens.single { it.getString("tipo") == "conhecimento" }.getString("conteudo"))
            val regras = EstadoRegras.deJson(itens.single { it.getString("tipo") == "regras" }.getString("conteudo"))
            lerMeuJeitoOuNulo(itens.single { it.getString("tipo") == "meu-jeito" }.getString("conteudo"))
            return Triple(fichas, colecoes, Triple(favoritos, conhecimento, regras))
        }

        // 1) Prévia legada
        val (fichasPrevia, _, extrasPrevia) = abrirItens(textoPacote)
        analisarAcervoLegado(fichasPrevia, localInicial.fichas)
        mesclarMateriaisLegado(localInicial.conhecimento.global, extrasPrevia.second.global)
        mesclarMemoriasLegado(localInicial.conhecimento.memoriasGerais, extrasPrevia.second.memoriasGerais)
        mesclarRegrasLegado(localInicial.regras, extrasPrevia.third)

        // 2) Restauração legada com duas leituras do destino
        val destino = DestinoContado(localInicial, simularLeitura)
        val local = destino.ler()
        val (todasFichas, colecoesImp, extras) = abrirItens(textoPacote)
        val (favoritosImp, conhecimentoImp, regrasImp) = extras
        val analise = analisarAcervoLegado(todasFichas, local.fichas)
        val trocas = if (substituirConflitos) analise.conflitos.distinctBy { it.local.id } else emptyList()
        val substitutas = trocas.map { it.importada.copy(id = it.local.id, grupo = it.local.grupo, aprovada = false) }
        val novas = analise.novos.map { it.copy(aprovada = false) } + substitutas
        novas.forEach(destino::gravar)

        val vinculos = mutableMapOf<String, MutableSet<String>>()
        todasFichas.forEach { o ->
            val id = o.optString("id")
            val cliente = o.getString("cliente")
            val produto = o.getString("produto")
            val alvo = analise.novos.find { it.id == id }?.grupo
                ?: (
                    analise.conflitos.find { it.importada.id == id }?.local
                        ?: local.fichas.find { it.id == id }
                        ?: local.fichas.find {
                            it.cliente == cliente &&
                                it.produto == produto &&
                                it.versao == o.getInt("versao") &&
                                it.dados == o.getString("dados")
                        }
                    )?.takeIf { it.cliente == cliente && it.produto == produto }?.grupo
            if (alvo != null) vinculos.getOrPut(o.getString("grupo")) { mutableSetOf() } += alvo
        }
        fun mapear(grupos: Set<String>) = grupos.flatMap { vinculos[it].orEmpty() }.toSet()

        var colecoes = local.colecoes.colecoes
        colecoesImp.colecoes.forEach { vinda ->
            val existente = colecoes.find { it.id == vinda.id }
                ?: colecoes.find { it.nome.equals(vinda.nome, ignoreCase = true) }
            colecoes = if (existente == null) {
                colecoes + vinda.copy(grupos = mapear(vinda.grupos))
            } else {
                colecoes.map {
                    if (it === existente) it.copy(grupos = it.grupos + mapear(vinda.grupos)) else it
                }
            }
        }
        destino.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(EstadoColecoes(colecoes))))
        destino.definir(Preferencia(CHAVE_FAVORITOS, gravarFavoritos(local.favoritos + mapear(favoritosImp))))
        val regrasMescladas = mesclarRegrasLegado(local.regras, regrasImp)
        if (regrasMescladas != local.regras) destino.definir(regrasMescladas.paraPreferencia())

        // Segunda leitura incondicional do algoritmo antigo
        val depois = destino.ler().fichas
        substitutas.map { it.grupo }.distinct()
            .filter { g -> depois.none { it.grupo == g && it.aprovada } }
            .forEach(destino::excluirAprovacao)

        val baseMesclada = local.conhecimento.copy(
            global = mesclarMateriaisLegado(local.conhecimento.global, conhecimentoImp.global),
            memoriasGerais = mesclarMemoriasLegado(local.conhecimento.memoriasGerais, conhecimentoImp.memoriasGerais),
            memoriaLigada = if (substituirConflitos) conhecimentoImp.memoriaLigada else local.conhecimento.memoriaLigada
        )
        if (baseMesclada != local.conhecimento) destino.prepararConhecimento(baseMesclada)
        return destino.estado to destino.aprovacoesExcluidas
    }

    private fun executarCenarioRestauracao500(verificarLatencia: Boolean) {
        val detalhe = "Simulação de capital de giro e fluxo de caixa empresarial com revisão periódica çãõéáíóú. ".repeat(40)
        val textoMaterial = "Condições gerais de linha de crédito empresarial, prazos, carência e garantias aceitas. ".repeat(20)
        // 500 locais: 400 ativas + 100 na lixeira
        val fichasLocais = (1..500).map { i ->
            ficha(
                id = "loc-$i",
                grupo = "g-$i",
                versao = 1,
                aprovada = i % 4 != 0,
                cliente = "Cliente Local $i Ltda",
                d = dados("Local $i: $detalhe"),
                excluidaEm = if (i > 400) 1_700_000_000_000L else null
            )
        }
        // 500 importadas: 150 conflitos (1..150), 50 duplicatas mesmo ID (151..200),
        // 50 duplicatas com outro ID (201..250, exercita busca por assinatura), 250 novas (501..750)
        val fichasImportadas = (1..150).map { i ->
            ficha(
                id = "loc-$i",
                grupo = "g-$i",
                versao = 1,
                aprovada = true,
                cliente = "Cliente Local $i Ltda",
                d = dados("Atualizado $i: $detalhe")
            )
        } + (151..200).map { i ->
            ficha(
                id = "loc-$i",
                grupo = "g-$i",
                versao = 1,
                aprovada = i % 4 != 0,
                cliente = "Cliente Local $i Ltda",
                d = dados("Local $i: $detalhe")
            )
        } + (201..250).map { i ->
            ficha(
                id = "outro-$i",
                grupo = "g-imp-$i",
                versao = 1,
                aprovada = i % 4 != 0,
                cliente = "Cliente Local $i Ltda",
                d = dados("Local $i: $detalhe")
            )
        } + (501..750).map { i ->
            ficha(
                id = "imp-$i",
                grupo = "g-$i",
                versao = 1,
                aprovada = i % 5 != 0,
                cliente = "Cliente Novo $i Ltda",
                d = dados("Novo $i: $detalhe")
            )
        }

        val colecoesLocais = (1..50).map { c ->
            Colecao("col-$c", "Carteira $c", setOf("g-$c", "g-${c + 50}"))
        }
        val colecoesImportadas = (1..25).map { c ->
            Colecao("col-imp-$c", "carteira $c", setOf("g-${500 + c}"))
        } + (26..50).map { c ->
            Colecao("col-nova-$c", "Nova Carteira $c", setOf("g-${500 + c}", "g-${550 + c}"))
        }

        val materiaisLocais = (1..200).map { i ->
            Material("mat-$i", null, "Material $i", "Geral", "Manual", "Conteúdo local $i: $textoMaterial", null, false)
        }
        val materiaisImportados = (1..100).map { i ->
            Material("mat-$i", null, "Material $i rev", "Geral", "Manual", "Conteúdo atualizado $i: $textoMaterial", null, false)
        } + (201..300).map { i ->
            Material("mat-$i", null, "Material novo $i", "Geral", "Manual", "Conteúdo novo $i: $textoMaterial", null, false)
        }

        val memoriasLocais = (1..200).map { i ->
            MemoriaLocal("mem-$i", null, "Memória local $i")
        }
        val memoriasImportadas = (1..100).map { i ->
            MemoriaLocal("mem-$i", null, "Memória atualizada $i")
        } + (201..300).map { i ->
            MemoriaLocal("mem-$i", null, "Memória nova $i")
        }

        val regrasLocais = (1..200).map { i ->
            Regra("reg-$i", "Regra local número $i", Destino.global)
        }
        val regrasImportadas = (1..100).map { i ->
            Regra("reg-$i", "Regra atualizada número $i", Destino.global)
        } + (201..300).map { i ->
            Regra("reg-$i", "Regra nova número $i", Destino.global)
        }
        val correcoesLocais = (1..100).map { i -> CorrecaoRegistrada("Correção $i", "Consórcio") }
        val correcoesImportadas = (51..150).map { i -> CorrecaoRegistrada("Correção $i", "Consórcio") }

        val local = AcervoLocal(
            fichas = fichasLocais,
            colecoes = EstadoColecoes(colecoesLocais),
            favoritos = (1..50).map { "g-$it" }.toSet(),
            conhecimento = BaseConhecimento(global = materiaisLocais, memoriasGerais = memoriasLocais),
            regras = EstadoRegras(regrasLocais, correcoesLocais)
        )
        val pacote = exportarPortavel(
            AcervoLocal(
                fichas = fichasImportadas,
                colecoes = EstadoColecoes(colecoesImportadas),
                favoritos = (501..550).map { "g-$it" }.toSet(),
                conhecimento = BaseConhecimento(global = materiaisImportados, memoriasGerais = memoriasImportadas),
                regras = EstadoRegras(regrasImportadas, correcoesImportadas)
            )
        )

        val contexto = org.robolectric.RuntimeEnvironment.getApplication()
        val bib = Biblioteca(contexto)
        try {
            val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                executor.submit(
                    java.util.concurrent.Callable {
                        bib.db.runInTransaction {
                            fichasLocais.forEach(bib.dao::gravar)
                            bib.dao.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(local.colecoes)))
                            bib.dao.definir(Preferencia(CHAVE_FAVORITOS, gravarFavoritos(local.favoritos)))
                            bib.dao.definir(local.regras.paraPreferencia())
                        }
                        val arquivoBase = java.io.File(contexto.filesDir, "materiais/base.json")
                        arquivoBase.parentFile?.mkdirs()
                        arquivoBase.writeText(local.conhecimento.paraJson(), Charsets.UTF_8)

                        val lerDoRoom = { bib.acervoLocal(incluirLixeira = true) }

                        fun executarOtimizado(): Pair<AcervoLocal, List<String>> {
                            val previa = previaRestauracao(pacote.texto, local)
                            val destino = DestinoContado(local) { lerDoRoom() }
                            val res = restaurarPortavel(previa, destino, confirmado = true, substituirConflitos = true)
                            assertTrue(res is ResultadoRestauracao.Restaurada)
                            assertEquals(1, destino.leituras)
                            return destino.estado to destino.aprovacoesExcluidas
                        }

                        if (!verificarLatencia) {
                            val (estadoBaseline, aprovacoesBaseline) = executarBaselineRestauracao(
                                pacote.texto,
                                local,
                                substituirConflitos = true,
                                simularLeitura = { lerDoRoom() }
                            )
                            val (estadoOtimizado, aprovacoesOtimizadas) = executarOtimizado()
                            assertEquals(estadoBaseline, estadoOtimizado)
                            assertEquals(aprovacoesBaseline, aprovacoesOtimizadas)
                            return@Callable
                        }

                        // Aquecimento de JIT + validação de paridade completa
                        repeat(2) {
                            val (estadoBaselineWarm, aprovacoesBaselineWarm) = executarBaselineRestauracao(
                                pacote.texto,
                                local,
                                substituirConflitos = true,
                                simularLeitura = { lerDoRoom() }
                            )
                            val (estadoOtimWarm, aprovacoesOtimWarm) = executarOtimizado()
                            assertEquals(estadoBaselineWarm, estadoOtimWarm)
                            assertEquals(aprovacoesBaselineWarm, aprovacoesOtimWarm)
                        }

                        val rodadas = 5
                        val temposBaseline = DoubleArray(rodadas)
                        val temposOtimizado = DoubleArray(rodadas)
                        var estadoBaseline: AcervoLocal? = null
                        var aprovacoesBaseline: List<String>? = null
                        var estadoOtimizado: AcervoLocal? = null
                        var aprovacoesOtimizadas: List<String>? = null

                        for (i in 0 until rodadas) {
                            val inicioBase = System.nanoTime()
                            val (eb, ab) = executarBaselineRestauracao(
                                pacote.texto,
                                local,
                                substituirConflitos = true,
                                simularLeitura = { lerDoRoom() }
                            )
                            temposBaseline[i] = (System.nanoTime() - inicioBase) / 1_000_000.0
                            estadoBaseline = eb
                            aprovacoesBaseline = ab

                            val inicioOtim = System.nanoTime()
                            val (eo, ao) = executarOtimizado()
                            temposOtimizado[i] = (System.nanoTime() - inicioOtim) / 1_000_000.0
                            estadoOtimizado = eo
                            aprovacoesOtimizadas = ao
                        }

                        temposBaseline.sort()
                        temposOtimizado.sort()
                        val duracaoBaselineMs = temposBaseline[rodadas / 2]
                        val duracaoOtimizadaMs = temposOtimizado[rodadas / 2]

                        assertEquals(estadoBaseline, estadoOtimizado)
                        assertEquals(aprovacoesBaseline, aprovacoesOtimizadas)
                        val ganho = duracaoBaselineMs / duracaoOtimizadaMs.coerceAtLeast(0.1)
                        println(
                            "BENCHMARK_RESTAURACAO_500: baseline=${"%.1f".format(duracaoBaselineMs)}ms, " +
                                "otimizado=${"%.1f".format(duracaoOtimizadaMs)}ms, ganho=${"%.2f".format(ganho)}x"
                        )
                        assertTrue(
                            "Esperado otimizado mais rápido que o baseline: baseline=${duracaoBaselineMs}ms, otimizado=${duracaoOtimizadaMs}ms",
                            duracaoOtimizadaMs < duracaoBaselineMs
                        )
                    }
                ).get()
            } finally {
                executor.shutdown()
            }
        } finally {
            bib.db.close()
        }
    }

    @Test fun quinhentasFichasPreviaERestauracaoIndexadasMantemEstadoIdenticoELeituraUnica() {
        executarCenarioRestauracao500(verificarLatencia = false)
    }

    @Category(BenchmarkLocal::class)
    @Test
    fun benchmarkQuinhentasFichasPreviaERestauracaoIndexadasReduzemLatenciaMantendoEstadoIdentico() {
        executarCenarioRestauracao500(verificarLatencia = true)
    }
}
