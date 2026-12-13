package br.com.notefael.tradutorpj

import java.security.MessageDigest

/**
 * Revisão do material enviado (M34, H8, H9, D9). Lógica pura: sem Android, rede ou persistência.
 * [PreviaEnvio.conteudo] é exatamente o texto que sai; nada além dele é entregue ao transporte.
 * Na dúvida, o envio inteiro é bloqueado.
 */

/** Confiança mínima (0 a 1) do texto obtido por OCR. */
const val CONFIANCA_MINIMA_OCR = 0.80

/** Únicos metadados que podem sair. Nome de arquivo, caminho, hash e ids não têm lugar aqui. */
enum class MetadadoEnvio(val rotulo: String) {
    DATA_DE_REFERENCIA("data de referência"),
    PAGINAS("páginas")
}

data class TabelaEnvio(val colunas: List<String>, val linhas: List<List<String>>) {
    override fun toString() = "TabelaEnvio"
}

/** Um material escolhido para a consulta, já reduzido aos trechos necessários. */
data class ItemEnvio(
    val id: String,
    /** Nulo: material da base geral. */
    val atendimentoId: String?,
    val tipo: TipoAnexo?,
    val trechos: List<String> = emptyList(),
    val tabelas: List<TabelaEnvio> = emptyList(),
    val metadados: Map<MetadadoEnvio, String> = emptyMap(),
    /** Nunca sai; serve para apagar o nome caso apareça no conteúdo. */
    val nomeOriginal: String? = null,
    /** Obrigatória para imagem; nos demais tipos, informe quando o texto vier de OCR. */
    val confiancaOcr: Double? = null,
    val confidencial: Boolean = false,
    /** Permissão explícita para enviar material confidencial. */
    val permitido: Boolean = false,
    /** Restrição de uso do material: não sai nem anonimizado nem com permissão. */
    val usoProibido: Boolean = false,
    /** Há dado proibido na planilha de origem, mesmo fora dos trechos escolhidos. */
    val documentoNaOrigem: Boolean = false
) {
    /** Sem nome nem conteúdo: seguro para log. */
    override fun toString() = "ItemEnvio(id=$id)"
}

private val ItemEnvio.planilha get() = tipo == TipoAnexo.CSV || tipo == TipoAnexo.PLANILHA

/**
 * Item a partir de um anexo com prévia pronta. [linhas] são as linhas necessárias do texto extraído, a partir de 1;
 * em CSV, inclua a linha de cabeçalho se ela for necessária.
 */
fun itemDeAnexo(
    anexo: Anexo,
    linhas: Set<Int>,
    metadados: Map<MetadadoEnvio, String> = emptyMap(),
    confiancaOcr: Double? = null,
    confidencial: Boolean = false,
    permitido: Boolean = false,
    usoProibido: Boolean = false
): ItemEnvio {
    val texto = (anexo.estado as? EstadoAnexo.PreviaPronta)?.texto
    require(!texto.isNullOrBlank()) { "Anexo sem texto revisável" }
    val todas = texto.lines()
    require(linhas.isNotEmpty() && linhas.all { it in 1..todas.size }) { "Escolha linhas existentes do anexo" }
    val item = ItemEnvio(
        id = anexo.id, atendimentoId = anexo.atendimentoId, tipo = anexo.tipo,
        trechos = linhas.sorted().map { todas[it - 1] }, metadados = metadados, nomeOriginal = anexo.nome,
        confiancaOcr = confiancaOcr, confidencial = confidencial, permitido = permitido, usoProibido = usoProibido
    )
    return if (item.planilha) item.copy(documentoNaOrigem = todas.any { bloqueado(it) }) else item
}

/**
 * Item a partir da base de conhecimento. Título e origem não saem. Material restrito (do atendimento)
 * é tratado como confidencial e exige [permitido].
 */
fun itemDeMaterial(
    material: Material,
    trechos: List<TrechoCitavel>,
    permitido: Boolean = false,
    usoProibido: Boolean = false
): ItemEnvio {
    require(trechos.isNotEmpty() && trechos.all { it.materialId == material.id && it.texto in material.texto }) {
        "Trecho não pertence ao material"
    }
    val deAnexo = material.id.startsWith("anexo:")
    val item = ItemEnvio(
        id = material.id, atendimentoId = material.atendimentoId,
        tipo = if (deAnexo) tipoDeAnexo(material.titulo, null) else TipoAnexo.TEXTO,
        trechos = trechos.map { it.texto }, nomeOriginal = material.titulo.takeIf { deAnexo },
        confidencial = material.restrito, permitido = permitido, usoProibido = usoProibido
    )
    return if (item.planilha) item.copy(documentoNaOrigem = material.texto.lines().any { bloqueado(it) }) else item
}

enum class BloqueioEnvio(val mensagem: String) {
    USO_PROIBIDO("O material tem restrição de uso."),
    CONFIDENCIAL_SEM_PERMISSAO("Material confidencial sem permissão."),
    OCR_DUVIDOSO("A leitura do texto ficou duvidosa."),
    DOCUMENTO_EM_PLANILHA("A planilha ou tabela tem documento, conta ou credencial."),
    DADO_PROIBIDO("O conjunto ainda forma um dado proibido."),
    SEM_CONTEUDO("Não há conteúdo para enviar.")
}

/** [itemId] nulo: vale para o conjunto. */
data class ImpedimentoEnvio(val itemId: String?, val causa: BloqueioEnvio)

/** O que o gerente revisa. Com impedimentos, [conteudo] é vazio e nada pode ser autorizado. */
class PreviaEnvio internal constructor(
    val conteudo: String,
    val destino: String,
    val revisaoId: String,
    /** Categorias removidas, por item. Nunca traz o trecho. */
    val removidos: Map<String, Set<Motivo>>,
    val impedimentos: List<ImpedimentoEnvio>,
    /** Vincula conteúdo, conjunto de itens, destino e revisão. */
    val hash: String
) {
    val podeAutorizar: Boolean get() = impedimentos.isEmpty()
    override fun toString() = "PreviaEnvio(impedimentos=${impedimentos.map { it.causa }})"
}

fun interface TransporteEnvio {
    fun transmitir(destino: String, conteudo: String)
}

private val rotulos = mapOf(
    TipoAnexo.PDF to "PDF", TipoAnexo.IMAGEM to "imagem", TipoAnexo.TEXTO to "texto",
    TipoAnexo.CSV to "planilha", TipoAnexo.PLANILHA to "planilha", TipoAnexo.DOCUMENTO to "documento"
)

private fun impedimento(item: ItemEnvio): BloqueioEnvio? {
    val confianca = item.confiancaOcr
    val ocrDuvidoso = if (confianca == null) item.tipo == TipoAnexo.IMAGEM
    else !(confianca >= CONFIANCA_MINIMA_OCR && confianca <= 1.0)
    val tabelasComDado = item.tabelas.any { t -> (listOf(t.colunas) + t.linhas).any { bloqueado(it.joinToString(" | ")) } }
    return when {
        item.usoProibido -> BloqueioEnvio.USO_PROIBIDO
        item.confidencial && !item.permitido -> BloqueioEnvio.CONFIDENCIAL_SEM_PERMISSAO
        ocrDuvidoso -> BloqueioEnvio.OCR_DUVIDOSO
        item.documentoNaOrigem || tabelasComDado || (item.planilha && item.trechos.any { bloqueado(it) }) ->
            BloqueioEnvio.DOCUMENTO_EM_PLANILHA
        else -> null
    }
}

/** Cabeçalho e corpo de um item, sem nome de arquivo nem dados proibidos. Nulo quando não sobra conteúdo. */
private fun bloco(item: ItemEnvio, numero: Int, achados: MutableSet<Motivo>): Pair<String, String>? {
    fun limpar(s: String): String {
        val semNome = item.nomeOriginal?.takeIf { it.isNotBlank() }
            ?.let { normalizar(s).replace(normalizar(it), "", ignoreCase = true) } ?: s
        achados += motivos(semNome)
        return remover(semNome)
    }

    val trechos = item.trechos.map { limpar(it) }.filter { it.isNotEmpty() }
    // Bordas em cada linha: números de linhas vizinhas não se juntam num falso documento.
    val tabelas = item.tabelas.flatMap { t ->
        (listOf(t.colunas) + t.linhas).map { linha -> linha.joinToString(" | ", "| ", " |") { limpar(it) } }
    }
    if (trechos.isEmpty() && tabelas.isEmpty()) return null
    val detalhes = listOf(rotulos[item.tipo] ?: "material") + MetadadoEnvio.values().mapNotNull { m ->
        item.metadados[m]?.let { limpar(it) }?.takeIf { it.isNotEmpty() }?.let { "${m.rotulo}: $it" }
    }
    return "Material $numero (${detalhes.joinToString("; ")})" to (trechos + tabelas).joinToString("\n")
}

private fun sha256(partes: List<String>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    // Tamanho antes de cada parte: fronteiras diferentes nunca produzem o mesmo resumo.
    partes.forEach { p ->
        val bytes = p.toByteArray()
        digest.update("${bytes.size}:".toByteArray())
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * Autorização e saída de um único atendimento (H9). Recusar ou invalidar só mexe nesta autorização:
 * anexos, base de conhecimento e demais funções locais não são tocados.
 */
class EnvioAtendimento(val atendimentoId: String) {
    init {
        require(atendimentoId.isNotBlank()) { "Atendimento inválido" }
    }

    private var autorizado: String? = null

    fun previa(itens: List<ItemEnvio>, destino: String, revisaoId: String): PreviaEnvio {
        require(destino.isNotBlank() && revisaoId.isNotBlank()) { "Destino ou revisão inválidos" }
        require(itens.all { it.atendimentoId == null || it.atendimentoId == atendimentoId }) {
            "Material de outro atendimento"
        }
        require(itens.map { it.id }.distinct().size == itens.size) { "Material repetido" }

        val impedimentos = itens.mapNotNull { item -> impedimento(item)?.let { ImpedimentoEnvio(item.id, it) } }.toMutableList()
        val removidos = LinkedHashMap<String, Set<Motivo>>()
        val blocos = mutableListOf<Pair<String, String>>()
        if (impedimentos.isEmpty()) {
            itens.forEachIndexed { i, item ->
                val achados = mutableSetOf<Motivo>()
                val texto = bloco(item, i + 1, achados)
                if (texto == null) impedimentos += ImpedimentoEnvio(item.id, BloqueioEnvio.SEM_CONTEUDO)
                else blocos += texto
                if (achados.isNotEmpty()) removidos[item.id] = achados
            }
            if (itens.isEmpty()) impedimentos += ImpedimentoEnvio(null, BloqueioEnvio.SEM_CONTEUDO)
        }
        var conteudo = blocos.joinToString("\n\n") { "${it.first}\n${it.second}" }
        // Revalida o que sai e também os corpos juntos: materiais diferentes podem formar um documento.
        if (impedimentos.isEmpty() && (bloqueado(conteudo) || bloqueado(blocos.joinToString("\n") { it.second }))) {
            impedimentos += ImpedimentoEnvio(null, BloqueioEnvio.DADO_PROIBIDO)
        }
        if (impedimentos.isNotEmpty()) conteudo = ""
        val hash = sha256(listOf(atendimentoId, destino, revisaoId) + itens.map { it.id } + conteudo)
        return PreviaEnvio(conteudo, destino, revisaoId, removidos, impedimentos, hash)
    }

    /** Autorização explícita sobre a prévia revisada. Substitui a anterior. */
    @Synchronized fun autorizar(revisada: PreviaEnvio) {
        autorizado = null
        require(revisada.podeAutorizar) { "Envio bloqueado: ${revisada.impedimentos.joinToString { it.causa.name }}" }
        autorizado = revisada.hash
    }

    @Synchronized fun recusar() {
        autorizado = null
    }

    /**
     * Única saída. Refaz a prévia com os itens, o destino e a revisão atuais: se algo mudou desde a autorização,
     * nada sai. A autorização é consumida em qualquer tentativa.
     */
    fun enviar(itens: List<ItemEnvio>, destino: String, revisaoId: String, transporte: TransporteEnvio) {
        val dado = synchronized(this) { autorizado.also { autorizado = null } }
        requireNotNull(dado) { "Envio sem autorização" }
        val atual = previa(itens, destino, revisaoId)
        require(atual.podeAutorizar && atual.hash == dado) { "A autorização não vale para este conteúdo, destino ou revisão" }
        transporte.transmitir(destino, atual.conteudo)
    }
}
