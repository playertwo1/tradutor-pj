package br.com.notefael.tradutorpj

import android.content.Context
import java.io.File
import java.util.Locale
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
    LIXEIRA("Lixeira", false, "Explicadores na lixeira mantidos por até 30 dias antes da remoção definitiva."),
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
    fun doHtml(f: Ficha?) = when {
        f == null -> CategoriaEspaco.HTML_CONGELADO
        f.excluidaEm != null -> CategoriaEspaco.LIXEIRA
        f.versao < ultima.getValue(f.grupo) -> CategoriaEspaco.VERSOES
        else -> CategoriaEspaco.HTML_CONGELADO
    }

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
private const val ESQUEMA_PORTAVEL_V1 = 1
private const val ESQUEMA_PORTAVEL = 2
private const val TIPO_FICHA = "ficha"
private const val TIPO_RASCUNHO = "rascunho"
private const val TIPO_COLECOES = "colecoes"
private const val TIPO_FAVORITOS = "favoritos"
private const val TIPO_CONHECIMENTO = "conhecimento"
private const val TIPO_REGRAS = "regras"
private const val TIPO_MEU_JEITO = "meu-jeito"
private const val TIPO_ATENDIMENTO_ATIVO = "atendimento-ativo"

/** Motivos internos da recusa de restauração. */
private const val MOTIVO_COLECOES_ILEGIVEIS = "colecoes-ilegiveis"
private const val MOTIVO_CONHECIMENTO_ILEGIVEL = "conhecimento-ilegivel"
private const val MOTIVO_REGRAS_ILEGIVEIS = "regras-ilegiveis"
private const val MOTIVO_MEU_JEITO_ILEGIVEL = "meu-jeito-ilegivel"
private const val AVISO_CONHECIMENTO_ILEGIVEL = "A base de conhecimento salva neste aparelho não pôde ser lida e não foi sobrescrita."
private const val AVISO_REGRAS_ILEGIVEIS_BACKUP = "As regras pessoais salvas neste aparelho não puderam ser lidas e não foram sobrescritas."
private const val AVISO_MEU_JEITO_ILEGIVEL = "Seu jeito de escrever salvo neste aparelho não pôde ser lido e não foi sobrescrito."
private val idPortavel = Regex("[A-Za-z0-9-]{1,64}")
private val soDigitos = Regex("""\d{11,}""")

data class AcervoLocal(
    val fichas: List<Ficha> = emptyList(),
    val colecoes: EstadoColecoes = EstadoColecoes(),
    val favoritos: Set<String> = emptySet(),
    /** Coleções salvas no aparelho que não se leem. A restauração não grava por cima. */
    val colecoesIlegiveis: Boolean = false,
    val conhecimento: BaseConhecimento = BaseConhecimento(),
    val regras: EstadoRegras = EstadoRegras(),
    val meuJeito: MeuJeito = MeuJeito(),
    val conhecimentoIlegivel: Boolean = false,
    val regrasIlegiveis: Boolean = false,
    val meuJeitoIlegivel: Boolean = false,
    val atendimentoAtivo: String? = null,
    val atendimentosVinculados: Set<String> = emptySet(),
    val vinculosIlegiveis: Boolean = false,
    val atendimentoAtivoTemConteudoLocal: Boolean = false
)

/** `recusadas` conta fichas (aprovadas ou rascunhos) fora de temporários que ficaram de fora na validação. */
data class PacotePortavel(
    val texto: String,
    val fichas: Int,
    val colecoes: Int,
    val favoritos: Int,
    val recusadas: Int,
    val rascunhos: Int = 0,
    val materiais: Int = 0,
    val memorias: Int = 0,
    val regras: Int = 0,
    val meuJeito: Boolean = false
) {
    /** Bytes UTF-8 já codificados em [exportarPortavel]; nulo quando instanciado fora da exportação. */
    @Transient
    internal var bytesUtf8Preparados: ByteArray? = null

    /** Verdadeiro somente quando recém-montado por [exportarPortavel]. */
    @Transient
    internal var recemPreparado: Boolean = false
}

internal fun contarMateriaisExportaveis(base: BaseConhecimento): Int = base.global.count { !it.temporario } + base.porAtendimento.values.sumOf { lista -> lista.count { !it.temporario } }

internal fun contarMemoriasExportaveis(base: BaseConhecimento): Int = base.memoriasGerais.size + base.memoriasPorAtendimento.values.sumOf { it.size }

internal fun contarRegrasExportaveis(regras: EstadoRegras): Int = regras.regras.count { it.destino.escopo != Escopo.CONVERSA }

private fun resumoDoConjunto(esquema: Int, itens: List<JSONObject>) = sha256Hex(
    "$esquema\n" + itens.joinToString("\n") { "${it.getString("tipo")}\u0000${it.getString("id")}\u0000${it.getString("sha256")}" }
)

private fun itemDoPacote(tipo: String, id: String, conteudo: String) = JSONObject().put("tipo", tipo).put("id", id).put("sha256", sha256Hex(conteudo)).put("conteudo", conteudo)

/**
 * Backup portável v2: explicadores aprovados, rascunhos em andamento (fora de [gruposTemporarios]),
 * coleções, favoritos, base de conhecimento e memórias, regras pessoais e meu jeito de escrever.
 * Credenciais, anexos binários, arquivos temporários e HTML congelado ficam sempre de fora.
 *
 * Marcadores (favoritos e coleções) só referenciam grupos que saem no pacote. Uma coleção que tinha grupos e
 * ficou sem nenhum deles também sai: sua existência só fazia sentido por causa do conteúdo retirado.
 * Nada do acervo local é alterado.
 */
fun exportarPortavel(local: AcervoLocal, gruposTemporarios: Set<String> = emptySet()): PacotePortavel {
    require(!local.colecoesIlegiveis) { AVISO_COLECOES_ILEGIVEIS_EXPORTACAO }
    require(!local.conhecimentoIlegivel) { AVISO_CONHECIMENTO_ILEGIVEL }
    require(!local.regrasIlegiveis) { AVISO_REGRAS_ILEGIVEIS_BACKUP }
    require(!local.meuJeitoIlegivel) { AVISO_MEU_JEITO_ILEGIVEL }

    val permitidas = local.fichas.filter { it.excluidaEm == null && it.grupo !in gruposTemporarios }
    // A própria regra de importação decide: o que seria recusado lá não sai daqui.
    val validas = permitidas.filter(::fichaValidaParaImportacao)
    val aprovadas = validas.filter { it.aprovada }
    val rascunhos = validas.filter { !it.aprovada }
    val totalMateriais = contarMateriaisExportaveis(local.conhecimento)
    val totalMemorias = contarMemoriasExportaveis(local.conhecimento)
    val totalRegras = contarRegrasExportaveis(local.regras)
    val temMeuJeito = local.meuJeito.amostra.isNotBlank()

    val temConteudoExportavel = aprovadas.isNotEmpty() ||
        rascunhos.isNotEmpty() ||
        totalMateriais > 0 ||
        totalMemorias > 0 ||
        totalRegras > 0 ||
        temMeuJeito
    require(temConteudoExportavel) { "Não há dados no espaço de trabalho para exportar" }
    require(validas.size <= 500) { "Acervo grande demais para um pacote" }

    val grupos = validas.map { it.grupo }.toSet()
    val colecoes = EstadoColecoes(
        local.colecoes.colecoes
            .filter { it.id.matches(idPortavel) && !it.id.matches(soDigitos) }
            .filter { c -> c.grupos.isEmpty() || c.grupos.any { it in grupos } }
            .map { it.copy(grupos = it.grupos intersect grupos) }
    )
    val favoritos = local.favoritos intersect grupos

    fun serializarFichas(lista: List<Ficha>, tipo: String): List<JSONObject> = lista.map { f ->
        itemDoPacote(tipo, f.id, fichaParaJson(f).toString())
    }

    val atendimentoAtivo = local.atendimentoAtivo?.takeIf { it.isNotBlank() }
    val itens = serializarFichas(aprovadas, TIPO_FICHA) +
        serializarFichas(rascunhos, TIPO_RASCUNHO) +
        itemDoPacote(TIPO_COLECOES, TIPO_COLECOES, gravarColecoes(colecoes)) +
        itemDoPacote(TIPO_FAVORITOS, TIPO_FAVORITOS, gravarFavoritos(favoritos)) +
        itemDoPacote(TIPO_CONHECIMENTO, TIPO_CONHECIMENTO, local.conhecimento.paraJson()) +
        itemDoPacote(TIPO_REGRAS, TIPO_REGRAS, local.regras.paraJson()) +
        itemDoPacote(TIPO_MEU_JEITO, TIPO_MEU_JEITO, meuJeitoParaJson(local.meuJeito)) +
        listOfNotNull(
            atendimentoAtivo?.let {
                itemDoPacote(TIPO_ATENDIMENTO_ATIVO, TIPO_ATENDIMENTO_ATIVO, JSONObject().put("atendimentoId", it).toString())
            }
        )

    val texto = JSONObject()
        .put("formato", FORMATO_PORTAVEL).put("esquema", ESQUEMA_PORTAVEL)
        .put("sha256", resumoDoConjunto(ESQUEMA_PORTAVEL, itens))
        .put("inventario", JSONArray().apply { itens.forEach { put(it) } })
        .toString()
    val bytes = texto.toByteArray(Charsets.UTF_8)
    require(bytes.size <= LIMITE_PACOTE_BYTES) { "Acervo grande demais para um pacote" }
    return PacotePortavel(
        texto = texto,
        fichas = aprovadas.size,
        colecoes = colecoes.colecoes.size,
        favoritos = favoritos.size,
        recusadas = permitidas.size - validas.size,
        rascunhos = rascunhos.size,
        materiais = totalMateriais,
        memorias = totalMemorias,
        regras = totalRegras,
        meuJeito = temMeuJeito
    ).apply {
        bytesUtf8Preparados = bytes
        recemPreparado = true
    }
}

// ---- M54.3 · Prévia e restauração ----

internal class ConteudoPortavel(
    val esquema: Int,
    val fichas: List<JSONObject>,
    val rascunhos: List<JSONObject>,
    val colecoes: EstadoColecoes,
    val favoritos: Set<String>,
    val conhecimento: BaseConhecimento?,
    val regras: EstadoRegras?,
    val meuJeito: MeuJeito?,
    val atendimentoAtivo: String? = null
) {
    val todasFichas: List<JSONObject> get() = fichas + rascunhos
}

/** Arquivo antigo (lista da 0.1.0 ou acervo com soma): só fichas, sem coleções nem favoritos. [analisarAcervo] confere a soma. */
private fun abrirAcervoAntigo(texto: String): ConteudoPortavel {
    analisarAcervo(texto, emptyList())
    val itens = if (texto.trimStart().startsWith("[")) JSONArray(texto) else JSONObject(texto).getJSONArray("itens")
    return ConteudoPortavel(
        esquema = 0,
        fichas = (0 until itens.length()).map { itens.getJSONObject(it) },
        rascunhos = emptyList(),
        colecoes = EstadoColecoes(),
        favoritos = emptySet(),
        conhecimento = null,
        regras = null,
        meuJeito = null
    )
}

/** Lança se o pacote for ilegível, de outro esquema, incompleto ou alterado. */
private fun abrirPacote(texto: String): ConteudoPortavel {
    if (texto.trimStart().startsWith("[")) return abrirAcervoAntigo(texto)
    val raiz = runCatching { JSONObject(texto) }.getOrNull()
    requireNotNull(raiz) { "Arquivo incompleto ou ilegível" }
    if (raiz.optString("formato") != FORMATO_PORTAVEL) return abrirAcervoAntigo(texto)
    val esquema = raiz.optInt("esquema")
    require(esquema == ESQUEMA_PORTAVEL_V1 || esquema == ESQUEMA_PORTAVEL) { "Formato ou versão de pacote desconhecido" }
    val inventario = raiz.getJSONArray("inventario")
    val itens = (0 until inventario.length()).map { inventario.getJSONObject(it) }
    require(
        itens.all { sha256Hex(it.getString("conteudo")) == it.getString("sha256") } &&
            resumoDoConjunto(esquema, itens) == raiz.getString("sha256")
    ) { "Arquivo corrompido ou alterado" }
    fun unico(tipo: String) = requireNotNull(itens.singleOrNull { it.getString("tipo") == tipo }) {
        "Arquivo incompleto ou ilegível"
    }.getString("conteudo")

    val fichas = itens.filter { it.getString("tipo") == TIPO_FICHA }.map { JSONObject(it.getString("conteudo")) }
    val colecoes = requireNotNull(lerColecoesOuNulo(unico(TIPO_COLECOES))) { "Arquivo incompleto ou ilegível" }
    val favoritos = lerFavoritos(unico(TIPO_FAVORITOS))
    if (esquema == ESQUEMA_PORTAVEL_V1) {
        return ConteudoPortavel(
            esquema = ESQUEMA_PORTAVEL_V1,
            fichas = fichas,
            rascunhos = emptyList(),
            colecoes = colecoes,
            favoritos = favoritos,
            conhecimento = null,
            regras = null,
            meuJeito = null
        )
    }

    val rascunhos = itens.filter { it.getString("tipo") == TIPO_RASCUNHO }.map { JSONObject(it.getString("conteudo")) }
    val conhecimento = runCatching { BaseConhecimento.deJson(unico(TIPO_CONHECIMENTO)) }.getOrNull()
        ?: throw IllegalArgumentException("Arquivo incompleto ou ilegível")
    val regras = runCatching { EstadoRegras.deJson(unico(TIPO_REGRAS)) }.getOrNull()
        ?: throw IllegalArgumentException("Arquivo incompleto ou ilegível")
    val meuJeito = lerMeuJeitoOuNulo(unico(TIPO_MEU_JEITO))
        ?: throw IllegalArgumentException("Arquivo incompleto ou ilegível")
    val itensAtendimento = itens.filter { it.getString("tipo") == TIPO_ATENDIMENTO_ATIVO }
    require(itensAtendimento.size <= 1) { "Arquivo incompleto ou ilegível" }
    val atendimentoAtivo = itensAtendimento.singleOrNull()?.let { item ->
        val id = runCatching { JSONObject(item.getString("conteudo")).optString("atendimentoId", "") }.getOrNull()
        require(!id.isNullOrBlank()) { "Arquivo incompleto ou ilegível" }
        id
    }

    return ConteudoPortavel(
        esquema = ESQUEMA_PORTAVEL,
        fichas = fichas,
        rascunhos = rascunhos,
        colecoes = colecoes,
        favoritos = favoritos,
        conhecimento = conhecimento,
        regras = regras,
        meuJeito = meuJeito,
        atendimentoAtivo = atendimentoAtivo
    )
}

private data class MesclaConhecimento(
    val base: BaseConhecimento,
    val novosMateriais: Int,
    val novasMemorias: Int,
    val conflitos: Int
)

private fun mesclarListaMateriais(
    locais: List<Material>,
    vindos: List<Material>,
    substituirConflitos: Boolean
): Triple<List<Material>, Int, Int> {
    val resultado = locais.toMutableList()
    val indices = HashMap<String, Int>(resultado.size)
    resultado.forEachIndexed { i, item -> indices.putIfAbsent(item.id, i) }
    var alterados = 0
    var conflitos = 0
    for (m in vindos) {
        if (m.temporario) continue
        val indice = indices[m.id]
        if (indice == null) {
            indices[m.id] = resultado.size
            resultado += m
            alterados++
        } else if (resultado[indice] != m) {
            conflitos++
            if (substituirConflitos) {
                resultado[indice] = m
                alterados++
            }
        }
    }
    return Triple(resultado, alterados, conflitos)
}

private fun mesclarListaMemorias(
    locais: List<MemoriaLocal>,
    vindas: List<MemoriaLocal>,
    substituirConflitos: Boolean
): Triple<List<MemoriaLocal>, Int, Int> {
    val resultado = locais.toMutableList()
    val indices = HashMap<String, Int>(resultado.size)
    resultado.forEachIndexed { i, item -> indices.putIfAbsent(item.id, i) }
    var alteradas = 0
    var conflitos = 0
    for (m in vindas) {
        val indice = indices[m.id]
        if (indice == null) {
            indices[m.id] = resultado.size
            resultado += m
            alteradas++
        } else if (resultado[indice] != m) {
            conflitos++
            if (substituirConflitos) {
                resultado[indice] = m
                alteradas++
            }
        }
    }
    return Triple(resultado, alteradas, conflitos)
}

private fun mesclarConhecimento(
    local: BaseConhecimento,
    importada: BaseConhecimento,
    substituirConflitos: Boolean,
    atendimentoDestino: String? = null,
    atendimentoOrigem: String? = null,
    atendimentosVinculados: Set<String> = emptySet(),
    vinculosIlegiveis: Boolean = false,
    atendimentoDestinoTemConteudoLocal: Boolean = false
): MesclaConhecimento {
    val destinoAtivo = atendimentoDestino?.takeIf { it.isNotBlank() }
    val origemAtiva = atendimentoOrigem?.takeIf { it.isNotBlank() }
    val alvoOrigemAtiva: String? = when {
        origemAtiva == null || destinoAtivo == null -> null
        origemAtiva == destinoAtivo -> destinoAtivo
        vinculosIlegiveis -> origemAtiva
        origemAtiva in local.porAtendimento ||
            origemAtiva in local.memoriasPorAtendimento ||
            origemAtiva in atendimentosVinculados -> origemAtiva
        else -> {
            val idsMateriaisOrigem = importada.porAtendimento[origemAtiva].orEmpty()
                .filterNot { it.temporario }
                .mapTo(mutableSetOf()) { it.id }
            val idsMemoriasOrigem = importada.memoriasPorAtendimento[origemAtiva].orEmpty()
                .mapTo(mutableSetOf()) { it.id }
            val sessoesComItensDaOrigem = buildSet {
                if (idsMateriaisOrigem.isNotEmpty()) {
                    for ((chave, lista) in local.porAtendimento) {
                        if (lista.any { !it.temporario && it.id in idsMateriaisOrigem }) add(chave)
                    }
                }
                if (idsMemoriasOrigem.isNotEmpty()) {
                    for ((chave, lista) in local.memoriasPorAtendimento) {
                        if (lista.any { it.id in idsMemoriasOrigem }) add(chave)
                    }
                }
            }
            val destinoAtivoVazio = destinoAtivo !in atendimentosVinculados &&
                !atendimentoDestinoTemConteudoLocal &&
                local.porAtendimento[destinoAtivo].orEmpty().none { !it.temporario } &&
                local.memoriasPorAtendimento[destinoAtivo].orEmpty().isEmpty()
            when {
                sessoesComItensDaOrigem.isEmpty() -> if (destinoAtivoVazio) destinoAtivo else origemAtiva
                sessoesComItensDaOrigem == setOf(destinoAtivo) -> destinoAtivo
                sessoesComItensDaOrigem.size == 1 -> sessoesComItensDaOrigem.single()
                else -> origemAtiva
            }
        }
    }
    fun chaveDestino(atendimento: String): String = if (alvoOrigemAtiva != null && atendimento == origemAtiva) alvoOrigemAtiva else atendimento

    val (global, matGlobal, confMatGlobal) = mesclarListaMateriais(local.global, importada.global, substituirConflitos)
    var totalMat = matGlobal
    var totalConf = confMatGlobal
    val porAtendimento = local.porAtendimento.toMutableMap()
    for ((atendimento, vindos) in importada.porAtendimento) {
        val alvo = chaveDestino(atendimento)
        val ajustados = vindos.map { if (it.atendimentoId == alvo) it else it.copy(atendimentoId = alvo) }
        val (mesclados, n, c) = mesclarListaMateriais(porAtendimento[alvo].orEmpty(), ajustados, substituirConflitos)
        if (mesclados.isNotEmpty()) porAtendimento[alvo] = mesclados
        totalMat += n
        totalConf += c
    }

    val (memoriasGerais, memGerais, confMemGerais) = mesclarListaMemorias(local.memoriasGerais, importada.memoriasGerais, substituirConflitos)
    var totalMem = memGerais
    totalConf += confMemGerais
    val memoriasPorAtendimento = local.memoriasPorAtendimento.toMutableMap()
    for ((atendimento, vindas) in importada.memoriasPorAtendimento) {
        val alvo = chaveDestino(atendimento)
        val ajustadas = vindas.map { if (it.atendimentoId == alvo) it else it.copy(atendimentoId = alvo) }
        val (mescladas, n, c) = mesclarListaMemorias(memoriasPorAtendimento[alvo].orEmpty(), ajustadas, substituirConflitos)
        if (mescladas.isNotEmpty()) memoriasPorAtendimento[alvo] = mescladas
        totalMem += n
        totalConf += c
    }

    val localVazia = contarMateriaisExportaveis(local) == 0 && contarMemoriasExportaveis(local) == 0
    val memoriaLigada = if (localVazia || substituirConflitos) importada.memoriaLigada else local.memoriaLigada
    return MesclaConhecimento(
        base = BaseConhecimento(
            global = global,
            porAtendimento = porAtendimento,
            memoriasGerais = memoriasGerais,
            memoriasPorAtendimento = memoriasPorAtendimento,
            memoriaLigada = memoriaLigada
        ),
        novosMateriais = totalMat,
        novasMemorias = totalMem,
        conflitos = totalConf
    )
}

private data class MesclaRegras(
    val estado: EstadoRegras,
    val novasRegras: Int,
    val conflitos: Int
)

private fun mesclarRegras(
    local: EstadoRegras,
    importado: EstadoRegras,
    substituirConflitos: Boolean
): MesclaRegras {
    val resultado = local.regras.toMutableList()
    val indices = HashMap<String, Int>(resultado.size)
    resultado.forEachIndexed { i, item -> indices.putIfAbsent(item.id, i) }
    var alteradas = 0
    var conflitos = 0
    for (r in importado.regras) {
        if (r.destino.escopo == Escopo.CONVERSA) continue
        val indice = indices[r.id]
        if (indice == null) {
            indices[r.id] = resultado.size
            resultado += r
            alteradas++
        } else if (resultado[indice] != r) {
            conflitos++
            if (substituirConflitos) {
                resultado[indice] = r
                alteradas++
            }
        }
    }
    val correcoesLocais = HashSet(local.correcoes)
    val correcoes = (local.correcoes + importado.correcoes.filter { it !in correcoesLocais }).takeLast(200)
    val recusadas = local.recusadas + importado.recusadas
    return MesclaRegras(
        estado = EstadoRegras(resultado, correcoes, recusadas),
        novasRegras = alteradas,
        conflitos = conflitos
    )
}

private data class MesclaMeuJeito(
    val jeito: MeuJeito,
    val atualizado: Boolean,
    val conflito: Boolean
)

private fun mesclarMeuJeito(
    local: MeuJeito,
    importado: MeuJeito,
    substituirConflitos: Boolean
): MesclaMeuJeito {
    if (importado.amostra.isBlank()) return MesclaMeuJeito(local, atualizado = false, conflito = false)
    if (local.amostra.isBlank()) return MesclaMeuJeito(importado, atualizado = true, conflito = false)
    if (local == importado) return MesclaMeuJeito(local, atualizado = false, conflito = false)
    return if (substituirConflitos) {
        MesclaMeuJeito(importado, atualizado = true, conflito = true)
    } else {
        MesclaMeuJeito(local, atualizado = false, conflito = true)
    }
}

/** Nada foi gravado. Com `acervo.rejeitados`, a restauração inteira é recusada. */
class PreviaRestauracao internal constructor(
    internal val texto: String,
    val acervo: AnaliseAcervo,
    val colecoes: List<Colecao>,
    val favoritos: Int,
    val esquema: Int = ESQUEMA_PORTAVEL_V1,
    val rascunhos: Int = 0,
    val materiais: Int = 0,
    val memorias: Int = 0,
    val regras: Int = 0,
    val temMeuJeito: Boolean = false,
    val conflitosConhecimento: Int = 0,
    val conflitosRegras: Int = 0,
    val conflitoMeuJeito: Boolean = false
) {
    val podeRestaurar get() = acervo.rejeitados.isEmpty()
    val incluiEspacoCompleto get() = esquema >= ESQUEMA_PORTAVEL
    val conflitosAtivos get() = acervo.conflitosAtivos.size + conflitosConhecimento + conflitosRegras + (if (conflitoMeuJeito) 1 else 0)
    val conflitosNaLixeira get() = acervo.conflitosNaLixeira.size
    val totalConflitos get() = conflitosAtivos + conflitosNaLixeira

    /** Pacote já validado por [previaRestauracao]; evita re-parsear [texto] dentro da transação Room. */
    @Transient
    internal var conteudoPreparado: ConteudoPortavel? = null
}

private data class AssinaturaFicha(val cliente: String, val produto: String, val versao: Int, val dados: String)

private fun analisarConteudo(c: ConteudoPortavel, locais: List<Ficha>): AnaliseAcervo {
    val todas = c.todasFichas
    if (todas.isEmpty() && c.esquema >= ESQUEMA_PORTAVEL) {
        return AnaliseAcervo(emptyList(), 0, emptyList(), emptyList())
    }
    return analisarAcervo(todas, locais)
}

fun previaRestauracao(texto: String, locais: List<Ficha>): PreviaRestauracao = previaRestauracao(texto, AcervoLocal(fichas = locais))

fun previaRestauracao(texto: String, local: AcervoLocal): PreviaRestauracao {
    val conteudo = abrirPacote(texto)
    val mesclaConhecimento = conteudo.conhecimento?.let {
        mesclarConhecimento(
            local = local.conhecimento,
            importada = it,
            substituirConflitos = false,
            atendimentoDestino = local.atendimentoAtivo,
            atendimentoOrigem = conteudo.atendimentoAtivo,
            atendimentosVinculados = local.atendimentosVinculados,
            vinculosIlegiveis = local.vinculosIlegiveis,
            atendimentoDestinoTemConteudoLocal = local.atendimentoAtivoTemConteudoLocal
        )
    }
    val mesclaRegras = conteudo.regras?.let { mesclarRegras(local.regras, it, substituirConflitos = false) }
    val mesclaJeito = conteudo.meuJeito?.let { mesclarMeuJeito(local.meuJeito, it, substituirConflitos = false) }
    return PreviaRestauracao(
        texto = texto,
        acervo = analisarConteudo(conteudo, local.fichas),
        colecoes = conteudo.colecoes.colecoes,
        favoritos = conteudo.favoritos.size,
        esquema = conteudo.esquema,
        rascunhos = conteudo.rascunhos.size,
        materiais = conteudo.conhecimento?.let(::contarMateriaisExportaveis) ?: 0,
        memorias = conteudo.conhecimento?.let(::contarMemoriasExportaveis) ?: 0,
        regras = conteudo.regras?.let(::contarRegrasExportaveis) ?: 0,
        temMeuJeito = conteudo.meuJeito?.amostra?.isNotBlank() == true,
        conflitosConhecimento = mesclaConhecimento?.conflitos ?: 0,
        conflitosRegras = mesclaRegras?.conflitos ?: 0,
        conflitoMeuJeito = mesclaJeito?.conflito == true
    ).apply {
        conteudoPreparado = conteudo
    }
}

/** Onde a restauração grava. [transacao] precisa desfazer todas as gravações se a ação lançar. */
interface DestinoRestauracao {
    fun ler(): AcervoLocal
    fun <T> transacao(acao: () -> T): T
    fun gravar(ficha: Ficha)
    fun definir(preferencia: Preferencia)
    fun excluirAprovacao(grupo: String)

    /** Prepara gravação atômica de `base.json` junto à transação. */
    fun prepararConhecimento(base: BaseConhecimento) {}

    /** Prepara gravação atômica de `meu-jeito.json` junto à transação. */
    fun prepararMeuJeito(jeito: MeuJeito) {}

    /** Promove os arquivos preparados no fim da transação. */
    fun confirmarArquivos() {}

    /** Desfaz arquivos preparados ou promovidos se a transação falhar. */
    fun descartarArquivos() {}

    /** Chamado só depois da transação concluída. */
    fun apagarCongelado(ficha: Ficha)
}

sealed class ResultadoRestauracao {
    object NaoConfirmada : ResultadoRestauracao()

    /** `gravadas` entram como rascunho, para revisão. */
    data class Restaurada(
        val gravadas: List<Ficha>,
        val materiais: Int = 0,
        val memorias: Int = 0,
        val regras: Int = 0,
        val meuJeito: Boolean = false,
        val mantidosNaLixeira: Int = 0
    ) : ResultadoRestauracao()

    /** O acervo anterior continua como estava. */
    data class Falhou(val motivo: String) : ResultadoRestauracao()
}

/**
 * Grava tudo ou nada. Sem [confirmado] não muda nada; registro local ativo só é substituído com
 * [substituirConflitos] e registro na lixeira só volta como rascunho ativo com [restaurarDaLixeira].
 */
fun restaurarPortavel(
    previa: PreviaRestauracao,
    destino: DestinoRestauracao,
    confirmado: Boolean,
    substituirConflitos: Boolean = false,
    restaurarDaLixeira: Boolean = false
): ResultadoRestauracao {
    if (!confirmado) return ResultadoRestauracao.NaoConfirmada
    if (!previa.podeRestaurar) return ResultadoRestauracao.Falhou("Há registros recusados no pacote")
    var substituidas = emptyList<Ficha>()
    val resultado = try {
        destino.transacao {
            val local = destino.ler()
            // Antes de qualquer gravação: lojas ilegíveis no aparelho não podem ser trocadas em silêncio.
            check(!local.colecoesIlegiveis) { MOTIVO_COLECOES_ILEGIVEIS }
            val conteudo = previa.conteudoPreparado ?: abrirPacote(previa.texto)
            if (conteudo.conhecimento != null) check(!local.conhecimentoIlegivel) { MOTIVO_CONHECIMENTO_ILEGIVEL }
            if (conteudo.regras != null) check(!local.regrasIlegiveis) { MOTIVO_REGRAS_ILEGIVEIS }
            if (conteudo.meuJeito != null) check(!local.meuJeitoIlegivel) { MOTIVO_MEU_JEITO_ILEGIVEL }

            val analise = analisarConteudo(conteudo, local.fichas)
            check(
                analise.rejeitados.isEmpty() &&
                    analise.conflitosAtivos.map { it.local.id }.toSet() == previa.acervo.conflitosAtivos.map { it.local.id }.toSet() &&
                    analise.conflitosNaLixeira.map { it.local.id }.toSet() == previa.acervo.conflitosNaLixeira.map { it.local.id }.toSet()
            ) {
                "mudou"
            }
            val trocasAtivas = if (substituirConflitos) analise.conflitosAtivos.distinctBy { it.local.id } else emptyList()
            val trocasLixeira = if (restaurarDaLixeira) analise.conflitosNaLixeira.distinctBy { it.local.id } else emptyList()
            val trocas = (trocasAtivas + trocasLixeira).distinctBy { it.local.id }
            val mantidosNaLixeira = if (restaurarDaLixeira) 0 else analise.conflitosNaLixeira.distinctBy { it.local.id }.size
            val substitutas = trocas.map { it.importada.copy(id = it.local.id, grupo = it.local.grupo, aprovada = false, excluidaEm = null) }
            val novas = analise.novos.map { it.copy(aprovada = false) } + substitutas
            novas.forEach(destino::gravar)

            // Grupo do pacote -> grupo local. A importação pode ter separado atendimentos (H9).
            val grupoNovoPorId = HashMap<String, String>(analise.novos.size)
            for (f in analise.novos) grupoNovoPorId.putIfAbsent(f.id, f.grupo)
            val conflitoLocalPorImportadaId = HashMap<String, Ficha>(analise.conflitos.size)
            for (c in analise.conflitos) conflitoLocalPorImportadaId.putIfAbsent(c.importada.id, c.local)
            val localPorId = HashMap<String, Ficha>(local.fichas.size)
            for (f in local.fichas) localPorId.putIfAbsent(f.id, f)
            var localPorAssinatura: HashMap<AssinaturaFicha, Ficha>? = null
            fun buscarLocalPorAssinatura(cliente: String, produto: String, versao: Int, dados: String): Ficha? {
                val mapa = localPorAssinatura ?: HashMap<AssinaturaFicha, Ficha>(local.fichas.size).also { m ->
                    for (f in local.fichas) {
                        m.putIfAbsent(AssinaturaFicha(f.cliente, f.produto, f.versao, f.dados), f)
                    }
                    localPorAssinatura = m
                }
                return mapa[AssinaturaFicha(cliente, produto, versao, dados)]
            }

            val vinculos = HashMap<String, MutableSet<String>>()
            conteudo.todasFichas.forEach { o ->
                val id = o.optString("id")
                val cliente = o.getString("cliente")
                val produto = o.getString("produto")
                val alvo = grupoNovoPorId[id]
                    ?: (
                        conflitoLocalPorImportadaId[id]
                            ?: localPorId[id]
                            ?: buscarLocalPorAssinatura(cliente, produto, o.getInt("versao"), o.getString("dados"))
                        )?.takeIf { it.cliente == cliente && it.produto == produto }?.grupo
                if (alvo != null) vinculos.getOrPut(o.getString("grupo")) { mutableSetOf() } += alvo
            }
            fun mapear(grupos: Set<String>) = grupos.flatMap { vinculos[it].orEmpty() }.toSet()

            val colecoes = local.colecoes.colecoes.toMutableList()
            val colecaoPorId = HashMap<String, Int>(colecoes.size)
            val colecaoPorNome = HashMap<String, Int>(colecoes.size)
            colecoes.forEachIndexed { indice, c ->
                colecaoPorId.putIfAbsent(c.id, indice)
                colecaoPorNome.putIfAbsent(c.nome.lowercase(Locale.ROOT), indice)
            }
            conteudo.colecoes.colecoes.forEach { vinda ->
                val nomeChave = vinda.nome.lowercase(Locale.ROOT)
                val indice = colecaoPorId[vinda.id] ?: colecaoPorNome[nomeChave]
                val gruposMapeados = mapear(vinda.grupos)
                if (indice == null) {
                    val novoIndice = colecoes.size
                    colecoes.add(vinda.copy(grupos = gruposMapeados))
                    colecaoPorId.putIfAbsent(vinda.id, novoIndice)
                    colecaoPorNome.putIfAbsent(nomeChave, novoIndice)
                } else {
                    val existente = colecoes[indice]
                    colecoes[indice] = existente.copy(grupos = existente.grupos + gruposMapeados)
                }
            }
            destino.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(EstadoColecoes(colecoes))))
            destino.definir(Preferencia(CHAVE_FAVORITOS, gravarFavoritos(local.favoritos + mapear(conteudo.favoritos))))

            val mesclaRegras = conteudo.regras?.let { mesclarRegras(local.regras, it, substituirConflitos) }
            if (mesclaRegras != null && mesclaRegras.estado != local.regras) {
                destino.definir(mesclaRegras.estado.paraPreferencia())
            }

            if (substitutas.isNotEmpty()) {
                val idsSubstituidos = substitutas.mapTo(HashSet(substitutas.size)) { it.id }
                val gruposAprovados = HashSet<String>()
                for (f in local.fichas) {
                    if (f.aprovada && f.id !in idsSubstituidos) gruposAprovados.add(f.grupo)
                }
                val gruposVerificados = HashSet<String>(substitutas.size)
                for (s in substitutas) {
                    if (gruposVerificados.add(s.grupo) && s.grupo !in gruposAprovados) {
                        destino.excluirAprovacao(s.grupo)
                    }
                }
            }

            val mesclaConhecimento = conteudo.conhecimento?.let {
                mesclarConhecimento(
                    local = local.conhecimento,
                    importada = it,
                    substituirConflitos = substituirConflitos,
                    atendimentoDestino = local.atendimentoAtivo,
                    atendimentoOrigem = conteudo.atendimentoAtivo,
                    atendimentosVinculados = local.atendimentosVinculados,
                    vinculosIlegiveis = local.vinculosIlegiveis,
                    atendimentoDestinoTemConteudoLocal = local.atendimentoAtivoTemConteudoLocal
                )
            }
            val mesclaJeito = conteudo.meuJeito?.let { mesclarMeuJeito(local.meuJeito, it, substituirConflitos) }
            val gravarBase = mesclaConhecimento != null && mesclaConhecimento.base != local.conhecimento
            val gravarJeito = mesclaJeito != null && mesclaJeito.atualizado
            if (gravarBase) destino.prepararConhecimento(mesclaConhecimento!!.base)
            if (gravarJeito) destino.prepararMeuJeito(mesclaJeito!!.jeito)
            if (gravarBase || gravarJeito) {
                destino.confirmarArquivos()
            }

            substituidas = substitutas
            ResultadoRestauracao.Restaurada(
                gravadas = novas,
                materiais = mesclaConhecimento?.novosMateriais ?: 0,
                memorias = mesclaConhecimento?.novasMemorias ?: 0,
                regras = mesclaRegras?.novasRegras ?: 0,
                meuJeito = mesclaJeito?.atualizado == true,
                mantidosNaLixeira = mantidosNaLixeira
            )
        }
    } catch (e: Exception) {
        runCatching { destino.descartarArquivos() }
        return ResultadoRestauracao.Falhou(
            when (e.message) {
                "mudou" -> "O acervo mudou. Refaça a prévia."
                MOTIVO_COLECOES_ILEGIVEIS -> AVISO_COLECOES_ILEGIVEIS_RESTAURACAO
                MOTIVO_CONHECIMENTO_ILEGIVEL -> AVISO_CONHECIMENTO_ILEGIVEL
                MOTIVO_REGRAS_ILEGIVEIS -> AVISO_REGRAS_ILEGIVEIS_BACKUP
                MOTIVO_MEU_JEITO_ILEGIVEL -> AVISO_MEU_JEITO_ILEGIVEL
                else -> "Não foi possível gravar. Confira o espaço livre; o acervo anterior foi mantido."
            }
        )
    }
    substituidas.forEach { runCatching { destino.apagarCongelado(it) } }
    return resultado
}

private fun escreverArquivoTemporario(destino: File, conteudo: String): File {
    destino.parentFile?.mkdirs()
    val temporario = File(destino.parentFile, destino.name + ".restauracao.tmp")
    temporario.outputStream().use { saida ->
        saida.write(conteudo.toByteArray(Charsets.UTF_8))
        saida.flush()
        saida.fd.sync()
    }
    return temporario
}

private fun moverArquivoAtomico(origem: File, destino: File) {
    destino.parentFile?.mkdirs()
    try {
        java.nio.file.Files.move(
            origem.toPath(),
            destino.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE
        )
    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        java.nio.file.Files.move(
            origem.toPath(),
            destino.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING
        )
    }
}

private fun restaurarCopiaSegura(destino: File, existia: Boolean, bytesOriginais: ByteArray?) {
    if (!existia) {
        destino.delete()
        return
    }
    val bytes = bytesOriginais ?: return
    destino.parentFile?.mkdirs()
    val temporario = File(destino.parentFile, destino.name + ".rollback.tmp")
    try {
        temporario.outputStream().use { saida ->
            saida.write(bytes)
            saida.flush()
            saida.fd.sync()
        }
        moverArquivoAtomico(temporario, destino)
    } finally {
        temporario.delete()
    }
}

/** Sem mudança de schema: usa as tabelas, preferências e arquivos JSON locais que já existem. */
fun Biblioteca.destinoDeRestauracao(): DestinoRestauracao = object : DestinoRestauracao {
    private val arquivoBase = File(contexto.filesDir, "materiais/base.json")
    private val arquivoJeito = File(contexto.noBackupFilesDir, ARQUIVO_MEU_JEITO)
    private var baseTemp: File? = null
    private var jeitoTemp: File? = null
    private var baseExistia = false
    private var baseOriginal: ByteArray? = null
    private var jeitoExistia = false
    private var jeitoOriginal: ByteArray? = null
    private var basePromovida = false
    private var jeitoPromovido = false

    override fun ler() = acervoLocal(incluirLixeira = true, criarRascunho = true)
    override fun <T> transacao(acao: () -> T): T = db.runInTransaction(java.util.concurrent.Callable { acao() })
    override fun gravar(ficha: Ficha) = dao.gravar(ficha)
    override fun definir(preferencia: Preferencia) = dao.definir(preferencia)
    override fun excluirAprovacao(grupo: String) = db.revisoes().excluirAprovacao(grupo)

    override fun prepararConhecimento(base: BaseConhecimento) {
        baseExistia = arquivoBase.isFile
        baseOriginal = if (baseExistia) arquivoBase.readBytes() else null
        baseTemp = escreverArquivoTemporario(arquivoBase, base.paraJson())
    }

    override fun prepararMeuJeito(jeito: MeuJeito) {
        jeitoExistia = arquivoJeito.isFile
        jeitoOriginal = if (jeitoExistia) arquivoJeito.readBytes() else null
        jeitoTemp = escreverArquivoTemporario(arquivoJeito, meuJeitoParaJson(jeito))
    }

    override fun confirmarArquivos() {
        baseTemp?.let {
            moverArquivoAtomico(it, arquivoBase)
            basePromovida = true
        }
        jeitoTemp?.let {
            moverArquivoAtomico(it, arquivoJeito)
            jeitoPromovido = true
        }
    }

    override fun descartarArquivos() {
        baseTemp?.delete()
        jeitoTemp?.delete()
        if (basePromovida) restaurarCopiaSegura(arquivoBase, baseExistia, baseOriginal)
        if (jeitoPromovido) restaurarCopiaSegura(arquivoJeito, jeitoExistia, jeitoOriginal)
        baseTemp = null
        jeitoTemp = null
        basePromovida = false
        jeitoPromovido = false
    }

    override fun apagarCongelado(ficha: Ficha) {
        arquivo(ficha).delete()
    }
}

fun Biblioteca.acervoLocal(incluirLixeira: Boolean = false): AcervoLocal = acervoLocal(incluirLixeira = incluirLixeira, criarRascunho = false)

private fun Biblioteca.acervoLocal(incluirLixeira: Boolean, criarRascunho: Boolean): AcervoLocal {
    val preferencias = dao.preferencias().associate { it.chave to it.valor }
    val colecoes = lerColecoesOuNulo(preferencias[CHAVE_COLECOES])
    val regrasResultado = runCatching { EstadoRegras.deJson(preferencias[CHAVE_REGRAS]) }

    val arquivoBase = File(contexto.filesDir, "materiais/base.json")
    val baseResultado = if (arquivoBase.isFile) {
        runCatching { BaseConhecimento.deJson(arquivoBase.readText(Charsets.UTF_8)) }
    } else {
        Result.success(BaseConhecimento())
    }

    val arquivoJeito = File(contexto.noBackupFilesDir, ARQUIVO_MEU_JEITO)
    val jeitoLido = if (arquivoJeito.isFile) {
        runCatching { lerMeuJeitoOuNulo(arquivoJeito.readText(Charsets.UTF_8)) }.getOrNull()
    } else {
        MeuJeito()
    }

    val repo = repositorioDeMateriais(contexto)
    val atendimentoAtivo = runCatching {
        if (criarRascunho) repo.rascunhoAtual() else repo.rascunhoExistente()
    }.getOrNull()
    val vinculosResultado = runCatching { repo.atendimentosVinculados() }
    val atendimentoAtivoTemConteudoLocal = atendimentoAtivo != null &&
        runCatching { repo.temConteudoNoAtendimento(atendimentoAtivo) }.getOrDefault(true)

    return AcervoLocal(
        fichas = if (incluirLixeira) dao.todas() + dao.lixeira() else dao.todas(),
        colecoes = colecoes ?: EstadoColecoes(),
        favoritos = lerFavoritos(preferencias[CHAVE_FAVORITOS]),
        colecoesIlegiveis = colecoes == null,
        conhecimento = baseResultado.getOrDefault(BaseConhecimento()),
        regras = regrasResultado.getOrDefault(EstadoRegras()),
        meuJeito = jeitoLido ?: MeuJeito(),
        conhecimentoIlegivel = baseResultado.isFailure,
        regrasIlegiveis = regrasResultado.isFailure,
        meuJeitoIlegivel = jeitoLido == null,
        atendimentoAtivo = atendimentoAtivo,
        atendimentosVinculados = vinculosResultado.getOrDefault(emptySet()),
        vinculosIlegiveis = vinculosResultado.isFailure,
        atendimentoAtivoTemConteudoLocal = atendimentoAtivoTemConteudoLocal
    )
}
