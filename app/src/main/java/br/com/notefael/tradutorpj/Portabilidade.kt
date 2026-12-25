package br.com.notefael.tradutorpj

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/*
 * M54 · Armazenamento e portabilidade (H9, H12, D7, D12). Sem rede.
 * Funções de `Biblioteca` acessam o Room e o disco: chame fora da thread principal.
 */

// ---- M54.1 · Espaço ----

data class ArquivoListado(val caminho: String, val bytes: Long)

fun interface ListagemArquivos {
    fun arquivos(): List<ArquivoListado>
}

enum class CategoriaEspaco(val rotulo: String, val recriavel: Boolean, val explicacao: String) {
    HTML_CONGELADO("Explicadores aprovados", false, "Cópia congelada na aprovação. Não é gerada de novo igual."),
    VERSOES("Versões anteriores", false, "Histórico aprovado de cada atendimento. Não é gerado de novo igual."),
    DOCUMENTOS("Documentos e anexos", false, "Cópias dos arquivos anexados. Só voltam anexando outra vez."),
    MATERIAIS("Materiais e memórias", false, "Base de conhecimento, memórias, vínculos dos atendimentos e seu jeito de escrever. Só existem neste aparelho."),
    MIDIA("Imagens, áudio e vídeo", false, "Não são recriados pelo app."),
    REGISTROS("Registros da biblioteca", false, "Fichas, revisões, regras, preferências e histórico de envios. Apagar perde o acervo."),
    INDICE("Índices", true, "Montados de novo a partir dos registros."),
    TEMPORARIOS("Temporários", true, "Sobras de envio, de gravação e do leitor. O app cria outros quando precisar."),
    OUTROS("Outros", false, "Origem não identificada. Não apagar sem conferir.")
}

data class UsoEspaco(val categoria: CategoriaEspaco, val arquivos: Int, val bytes: Long)

/** `usos` traz todas as categorias, inclusive as vazias. Nada é apagado aqui. */
data class MedicaoEspaco(val usos: List<UsoEspaco>) {
    val total get() = usos.sumOf { it.bytes }
    val recriavel get() = usos.filter { it.categoria.recriavel }.sumOf { it.bytes }
}

/** Pastas que o Android e o leitor refazem sozinhos. */
private val PASTAS_RECRIAVEIS = setOf("cache", "code_cache", "app_webview")

private val EXTENSOES_DE_MIDIA = setOf("png", "jpg", "jpeg", "webp", "heic", "gif", "mp3", "m4a", "wav", "ogg", "mp4", "webm")

fun medirEspaco(listagem: ListagemArquivos, fichas: List<Ficha>): MedicaoEspaco {
    val arquivos = listagem.arquivos()
    val nomes = arquivos.map { it.caminho.replace('\\', '/').substringAfterLast('/') }.toSet()
    val porId = fichas.associateBy { it.id }
    val ultima = fichas.groupBy { it.grupo }.mapValues { g -> g.value.maxOf { it.versao } }
    fun doHtml(f: Ficha?) = if (f != null && f.versao < ultima.getValue(f.grupo)) CategoriaEspaco.VERSOES else CategoriaEspaco.HTML_CONGELADO

    fun categoria(caminho: String): CategoriaEspaco {
        val partes = caminho.replace('\\', '/').split('/')
        val nome = partes.last()
        return when {
            partes.first() in PASTAS_RECRIAVEIS -> CategoriaEspaco.TEMPORARIOS
            "anexos" in partes -> CategoriaEspaco.DOCUMENTOS
            nome.endsWith(".html.parte") -> {
                // Aprovado sem o arquivo final: o temporário é a única cópia (ver recuperarPendencia).
                val f = porId[nome.removeSuffix(".html.parte")]
                if (f?.aprovada == true && "${f.id}.html" !in nomes) doHtml(f) else CategoriaEspaco.TEMPORARIOS
            }
            nome.endsWith(".tmp") || nome == "profileInstalled" -> CategoriaEspaco.TEMPORARIOS
            "materiais" in partes || nome == ARQUIVO_MEU_JEITO -> CategoriaEspaco.MATERIAIS
            nome == ARQUIVO_PREPARACOES || partes.first() == "shared_prefs" -> CategoriaEspaco.REGISTROS
            nome.endsWith(".db-shm") || "indice" in partes.dropLast(1) -> CategoriaEspaco.INDICE
            partes.first() == "databases" || nome.endsWith(".db") || nome.endsWith(".db-wal") -> CategoriaEspaco.REGISTROS
            nome.endsWith(".html") -> doHtml(porId[nome.removeSuffix(".html")])
            nome.substringAfterLast('.', "").lowercase() in EXTENSOES_DE_MIDIA -> CategoriaEspaco.MIDIA
            else -> CategoriaEspaco.OUTROS
        }
    }

    val grupos = arquivos.groupBy { categoria(it.caminho) }
    return MedicaoEspaco(
        CategoriaEspaco.values().map { c ->
            val itens = grupos[c].orEmpty()
            UsoEspaco(c, itens.size, itens.sumOf { it.bytes })
        }
    )
}

/** Tudo o que o app grava no aparelho: `files/`, `databases/`, `no_backup/`, `cache/` e o que o leitor cria. */
fun listagemDoApp(contexto: Context) = ListagemArquivos {
    val raiz = contexto.dataDir
    // Em aparelho de 32 bits, "lib" é atalho para os binários instalados: não é dado do app.
    raiz.walkTopDown().onEnter { it.parentFile != raiz || it.name != "lib" }.filter { it.isFile }
        .map { ArquivoListado(it.relativeTo(raiz).invariantSeparatorsPath, it.length()) }.toList()
}

// ---- M54.2 · Exportar ----

private const val FORMATO_PORTAVEL = "tradutor-pj-portavel"
private const val ESQUEMA_PORTAVEL = 1
private const val TIPO_FICHA = "ficha"
private const val TIPO_COLECOES = "colecoes"
private const val TIPO_FAVORITOS = "favoritos"

/** Motivo interno da recusa de restauração (vira [AVISO_COLECOES_ILEGIVEIS_RESTAURACAO] na tela). */
private const val MOTIVO_COLECOES_ILEGIVEIS = "colecoes-ilegiveis"
private val idPortavel = Regex("[A-Za-z0-9-]{1,64}")
private val soDigitos = Regex("""\d{11,}""")

data class AcervoLocal(
    val fichas: List<Ficha> = emptyList(),
    val colecoes: EstadoColecoes = EstadoColecoes(),
    val favoritos: Set<String> = emptySet(),
    /** Coleções salvas no aparelho que não se leem. A restauração não grava por cima. */
    val colecoesIlegiveis: Boolean = false
)

/** `recusadas` conta fichas aprovadas que ficaram de fora. */
data class PacotePortavel(
    val texto: String,
    val fichas: Int,
    val colecoes: Int,
    val favoritos: Int,
    val recusadas: Int
)

private fun resumoDoConjunto(esquema: Int, itens: List<JSONObject>) = sha256Hex(
    "$esquema\n" + itens.joinToString("\n") { "${it.getString("tipo")}\u0000${it.getString("id")}\u0000${it.getString("sha256")}" }
)

private fun itemDoPacote(tipo: String, id: String, conteudo: String) = JSONObject().put("tipo", tipo).put("id", id).put("sha256", sha256Hex(conteudo)).put("conteudo", conteudo)

/**
 * Só fichas aprovadas (D7), fora de [gruposTemporarios],
 * legíveis pela importação; coleções e favoritos apenas com esses grupos. Credenciais, anexos, base de
 * conhecimento, rascunhos, arquivos temporários e HTML congelado não entram.
 *
 * Marcadores (favoritos e coleções) só referenciam grupos que saem no pacote. Uma coleção que tinha grupos e
 * ficou sem nenhum deles também sai: sua existência só fazia sentido por causa do conteúdo retirado.
 * Nada do acervo local é alterado.
 */
fun exportarPortavel(local: AcervoLocal, gruposTemporarios: Set<String> = emptySet()): PacotePortavel {
    require(!local.colecoesIlegiveis) { AVISO_COLECOES_ILEGIVEIS_EXPORTACAO }
    val aprovadas = local.fichas.filter { it.aprovada }
    val permitidas = aprovadas.filter { it.grupo !in gruposTemporarios }
    // A própria leitura de importação decide: o que seria recusado lá não sai daqui.
    val fichas = permitidas.filter { f ->
        runCatching { analisarAcervo(acervoParaJson(listOf(f)), emptyList()).rejeitados.isEmpty() }.getOrDefault(false)
    }
    require(fichas.isNotEmpty()) { "Não há explicador aprovado que possa ser exportado" }
    require(fichas.size <= 500) { "Acervo grande demais para um pacote" }
    val grupos = fichas.map { it.grupo }.toSet()
    val colecoes = EstadoColecoes(
        local.colecoes.colecoes
            .filter { it.id.matches(idPortavel) && !it.id.matches(soDigitos) }
            .filter { c -> c.grupos.isEmpty() || c.grupos.any { it in grupos } }
            .map { it.copy(grupos = it.grupos intersect grupos) }
    )
    val favoritos = local.favoritos intersect grupos

    val linhas = JSONObject(acervoParaJson(fichas)).getJSONArray("itens")
    val itens = (0 until linhas.length()).map { linhas.getJSONObject(it) }
        .map { itemDoPacote(TIPO_FICHA, it.getString("id"), it.toString()) } +
        itemDoPacote(TIPO_COLECOES, TIPO_COLECOES, gravarColecoes(colecoes)) +
        itemDoPacote(TIPO_FAVORITOS, TIPO_FAVORITOS, gravarFavoritos(favoritos))
    val texto = JSONObject()
        .put("formato", FORMATO_PORTAVEL).put("esquema", ESQUEMA_PORTAVEL)
        .put("sha256", resumoDoConjunto(ESQUEMA_PORTAVEL, itens))
        .put("inventario", JSONArray().apply { itens.forEach { put(it) } })
        .toString()
    require(texto.toByteArray(Charsets.UTF_8).size <= LIMITE_PACOTE_BYTES) { "Acervo grande demais para um pacote" }
    return PacotePortavel(
        texto,
        fichas.size,
        colecoes.colecoes.size,
        favoritos.size,
        recusadas = permitidas.size - fichas.size
    )
}

// ---- M54.3 · Prévia e restauração ----

private class ConteudoPortavel(val fichas: List<JSONObject>, val colecoes: EstadoColecoes, val favoritos: Set<String>)

/** Arquivo antigo (lista da 0.1.0 ou acervo com soma): só fichas, sem coleções nem favoritos. [analisarAcervo] confere a soma. */
private fun abrirAcervoAntigo(texto: String): ConteudoPortavel {
    analisarAcervo(texto, emptyList())
    val itens = if (texto.trimStart().startsWith("[")) JSONArray(texto) else JSONObject(texto).getJSONArray("itens")
    return ConteudoPortavel((0 until itens.length()).map { itens.getJSONObject(it) }, EstadoColecoes(), emptySet())
}

/** Lança se o pacote for ilegível, de outro esquema, incompleto ou alterado. */
private fun abrirPacote(texto: String): ConteudoPortavel {
    if (texto.trimStart().startsWith("[")) return abrirAcervoAntigo(texto)
    val raiz = runCatching { JSONObject(texto) }.getOrNull()
    requireNotNull(raiz) { "Arquivo incompleto ou ilegível" }
    if (raiz.optString("formato") != FORMATO_PORTAVEL) return abrirAcervoAntigo(texto)
    require(raiz.optInt("esquema") == ESQUEMA_PORTAVEL) { "Formato ou versão de pacote desconhecido" }
    val inventario = raiz.getJSONArray("inventario")
    val itens = (0 until inventario.length()).map { inventario.getJSONObject(it) }
    require(
        itens.all { sha256Hex(it.getString("conteudo")) == it.getString("sha256") } &&
            resumoDoConjunto(ESQUEMA_PORTAVEL, itens) == raiz.getString("sha256")
    ) { "Arquivo corrompido ou alterado" }
    fun unico(tipo: String) = requireNotNull(itens.singleOrNull { it.getString("tipo") == tipo }) {
        "Arquivo incompleto ou ilegível"
    }.getString("conteudo")
    return ConteudoPortavel(
        itens.filter { it.getString("tipo") == TIPO_FICHA }.map { JSONObject(it.getString("conteudo")) },
        requireNotNull(lerColecoesOuNulo(unico(TIPO_COLECOES))) { "Arquivo incompleto ou ilegível" },
        lerFavoritos(unico(TIPO_FAVORITOS))
    )
}

/** Nada foi gravado. Com `acervo.rejeitados`, a restauração inteira é recusada. */
class PreviaRestauracao internal constructor(
    internal val texto: String,
    val acervo: AnaliseAcervo,
    val colecoes: List<Colecao>,
    val favoritos: Int
) {
    val podeRestaurar get() = acervo.rejeitados.isEmpty()
}

private fun analisarConteudo(c: ConteudoPortavel, locais: List<Ficha>) = analisarAcervo(JSONArray().apply { c.fichas.forEach { put(it) } }.toString(), locais)

fun previaRestauracao(texto: String, locais: List<Ficha>): PreviaRestauracao {
    val conteudo = abrirPacote(texto)
    return PreviaRestauracao(texto, analisarConteudo(conteudo, locais), conteudo.colecoes.colecoes, conteudo.favoritos.size)
}

/** Onde a restauração grava. [transacao] precisa desfazer todas as gravações se a ação lançar. */
interface DestinoRestauracao {
    fun ler(): AcervoLocal
    fun <T> transacao(acao: () -> T): T
    fun gravar(ficha: Ficha)
    fun definir(preferencia: Preferencia)
    fun excluirAprovacao(grupo: String)

    /** Chamado só depois da transação concluída. */
    fun apagarCongelado(ficha: Ficha)
}

sealed class ResultadoRestauracao {
    object NaoConfirmada : ResultadoRestauracao()

    /** `gravadas` entram como rascunho, para revisão. */
    data class Restaurada(val gravadas: List<Ficha>) : ResultadoRestauracao()

    /** O acervo anterior continua como estava. */
    data class Falhou(val motivo: String) : ResultadoRestauracao()
}

/**
 * Grava tudo ou nada. Sem [confirmado] não muda nada; registro local só é substituído com
 * [substituirConflitos] (mesma regra de [gravarImportacao]).
 */
fun restaurarPortavel(
    previa: PreviaRestauracao,
    destino: DestinoRestauracao,
    confirmado: Boolean,
    substituirConflitos: Boolean = false
): ResultadoRestauracao {
    if (!confirmado) return ResultadoRestauracao.NaoConfirmada
    if (!previa.podeRestaurar) return ResultadoRestauracao.Falhou("Há registros recusados no pacote")
    var substituidas = emptyList<Ficha>()
    val gravadas = try {
        destino.transacao {
            val local = destino.ler()
            // Antes de qualquer gravação: coleções ilegíveis no aparelho não podem ser trocadas em silêncio.
            check(!local.colecoesIlegiveis) { MOTIVO_COLECOES_ILEGIVEIS }
            val conteudo = abrirPacote(previa.texto)
            val analise = analisarConteudo(conteudo, local.fichas)
            check(
                analise.rejeitados.isEmpty() &&
                    analise.conflitos.map { it.local.id }.toSet() == previa.acervo.conflitos.map { it.local.id }.toSet()
            ) {
                "mudou"
            }
            val trocas = if (substituirConflitos) analise.conflitos.distinctBy { it.local.id } else emptyList()
            val substitutas = trocas.map { it.importada.copy(id = it.local.id, grupo = it.local.grupo, aprovada = false) }
            val novas = analise.novos.map { it.copy(aprovada = false) } + substitutas
            novas.forEach(destino::gravar)

            // Grupo do pacote -> grupo local. A importação pode ter separado atendimentos (H9).
            val vinculos = mutableMapOf<String, MutableSet<String>>()
            conteudo.fichas.forEach { o ->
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
            conteudo.colecoes.colecoes.forEach { vinda ->
                val existente = colecoes.find { it.id == vinda.id }
                    ?: colecoes.find { it.nome.equals(vinda.nome, ignoreCase = true) }
                colecoes = if (existente == null) {
                    colecoes + vinda.copy(grupos = mapear(vinda.grupos))
                } else {
                    colecoes.map {
                        if (it === existente) {
                            it.copy(grupos = it.grupos + mapear(vinda.grupos))
                        } else {
                            it
                        }
                    }
                }
            }
            destino.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(EstadoColecoes(colecoes))))
            destino.definir(Preferencia(CHAVE_FAVORITOS, gravarFavoritos(local.favoritos + mapear(conteudo.favoritos))))

            val depois = destino.ler().fichas
            substitutas.map { it.grupo }.distinct()
                .filter { g -> depois.none { it.grupo == g && it.aprovada } }
                .forEach(destino::excluirAprovacao)
            substituidas = substitutas
            novas
        }
    } catch (e: Exception) {
        return ResultadoRestauracao.Falhou(
            when (e.message) {
                "mudou" -> "O acervo mudou. Refaça a prévia."
                MOTIVO_COLECOES_ILEGIVEIS -> AVISO_COLECOES_ILEGIVEIS_RESTAURACAO
                else -> "Não foi possível gravar. Confira o espaço livre; o acervo anterior foi mantido."
            }
        )
    }
    substituidas.forEach { runCatching { destino.apagarCongelado(it) } }
    return ResultadoRestauracao.Restaurada(gravadas)
}

/** Sem mudança de schema: usa as tabelas e preferências que já existem. */
fun Biblioteca.destinoDeRestauracao(): DestinoRestauracao = object : DestinoRestauracao {
    override fun ler() = acervoLocal()
    override fun <T> transacao(acao: () -> T): T = db.runInTransaction(java.util.concurrent.Callable { acao() })
    override fun gravar(ficha: Ficha) = dao.gravar(ficha)
    override fun definir(preferencia: Preferencia) = dao.definir(preferencia)
    override fun excluirAprovacao(grupo: String) = db.revisoes().excluirAprovacao(grupo)
    override fun apagarCongelado(ficha: Ficha) {
        arquivo(ficha).delete()
    }
}

fun Biblioteca.acervoLocal(): AcervoLocal {
    val preferencias = dao.preferencias().associate { it.chave to it.valor }
    val colecoes = lerColecoesOuNulo(preferencias[CHAVE_COLECOES])
    return AcervoLocal(
        dao.todas(),
        colecoes ?: EstadoColecoes(),
        lerFavoritos(preferencias[CHAVE_FAVORITOS]),
        colecoesIlegiveis = colecoes == null
    )
}
