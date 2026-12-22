package br.com.notefael.tradutorpj

/**
 * Revisão do material enviado (M34). Lógica pura: sem Android, rede ou persistência.
 * [PreviaEnvio.conteudo] é exatamente o texto que sai; nada além dele é entregue ao transporte.
 * Leitura duvidosa, restrição de uso ou falta de conteúdo bloqueiam o envio inteiro.
 */

/** Confiança mínima (0 a 1) do texto obtido por OCR. */
const val CONFIANCA_MINIMA_OCR = 0.80

/** Metadados que acompanham o conteúdo. */
enum class MetadadoEnvio(val rotulo: String) {
    DATA_DE_REFERENCIA("data de referência"),
    PAGINAS("páginas")
}

data class TabelaEnvio(val colunas: List<String>, val linhas: List<List<String>>)

/** Um material escolhido para a consulta, já reduzido aos trechos necessários. */
data class ItemEnvio(
    val id: String,
    /** Nulo: material da base geral. */
    val atendimentoId: String?,
    val tipo: TipoAnexo?,
    val trechos: List<String> = emptyList(),
    val tabelas: List<TabelaEnvio> = emptyList(),
    val metadados: Map<MetadadoEnvio, String> = emptyMap(),
    /** Obrigatória para imagem; nos demais tipos, informe quando o texto vier de OCR. */
    val confiancaOcr: Double? = null,
    /** Restrição de uso do material: não sai. */
    val usoProibido: Boolean = false
)

/**
 * Item a partir de um anexo com prévia pronta. [linhas] são as linhas necessárias do texto extraído, a partir de 1;
 * em CSV, inclua a linha de cabeçalho se ela for necessária.
 */
fun itemDeAnexo(
    anexo: Anexo,
    linhas: Set<Int>,
    metadados: Map<MetadadoEnvio, String> = emptyMap(),
    confiancaOcr: Double? = null,
    usoProibido: Boolean = false
): ItemEnvio {
    val texto = (anexo.estado as? EstadoAnexo.PreviaPronta)?.texto
    require(!texto.isNullOrBlank()) { "Anexo sem texto revisável" }
    val todas = texto.lines()
    require(linhas.isNotEmpty() && linhas.all { it in 1..todas.size }) { "Escolha linhas existentes do anexo" }
    return ItemEnvio(
        id = anexo.id,
        atendimentoId = anexo.atendimentoId,
        tipo = anexo.tipo,
        trechos = linhas.sorted().map { todas[it - 1] },
        metadados = metadados,
        confiancaOcr = confiancaOcr,
        usoProibido = usoProibido
    )
}

/** Item a partir da base de conhecimento. */
fun itemDeMaterial(
    material: Material,
    trechos: List<TrechoCitavel>,
    usoProibido: Boolean = false
): ItemEnvio {
    require(trechos.isNotEmpty() && trechos.all { it.materialId == material.id && it.texto in material.texto }) {
        "Trecho não pertence ao material"
    }
    val deAnexo = material.id.startsWith("anexo:")
    return ItemEnvio(
        id = material.id,
        atendimentoId = material.atendimentoId,
        tipo = if (deAnexo) tipoDeAnexo(material.titulo, null) else TipoAnexo.TEXTO,
        trechos = trechos.map { it.texto },
        usoProibido = usoProibido
    )
}

enum class BloqueioEnvio(val mensagem: String) {
    USO_PROIBIDO("O material tem restrição de uso."),
    OCR_DUVIDOSO("A leitura do texto ficou duvidosa."),
    SEM_CONTEUDO("Não há conteúdo para enviar.")
}

/** [itemId] nulo: vale para o conjunto. */
data class ImpedimentoEnvio(val itemId: String?, val causa: BloqueioEnvio)

/** O que a tela mostra antes de enviar. Com impedimentos, [conteudo] é vazio e nada sai. */
data class PreviaEnvio(val conteudo: String, val impedimentos: List<ImpedimentoEnvio>) {
    val podeEnviar: Boolean get() = impedimentos.isEmpty()
}

fun interface TransporteEnvio {
    fun transmitir(destino: String, conteudo: String)
}

private val rotulos = mapOf(
    TipoAnexo.PDF to "PDF",
    TipoAnexo.IMAGEM to "imagem",
    TipoAnexo.TEXTO to "texto",
    TipoAnexo.CSV to "planilha",
    TipoAnexo.PLANILHA to "planilha",
    TipoAnexo.DOCUMENTO to "documento"
)

private fun impedimento(item: ItemEnvio): BloqueioEnvio? {
    val confianca = item.confiancaOcr
    val ocrDuvidoso = if (confianca == null) {
        item.tipo == TipoAnexo.IMAGEM
    } else {
        !(confianca >= CONFIANCA_MINIMA_OCR && confianca <= 1.0)
    }
    return when {
        item.usoProibido -> BloqueioEnvio.USO_PROIBIDO
        ocrDuvidoso -> BloqueioEnvio.OCR_DUVIDOSO
        else -> null
    }
}

/** Cabeçalho e corpo de um item. Nulo quando não sobra conteúdo. */
private fun bloco(item: ItemEnvio, numero: Int): Pair<String, String>? {
    val trechos = item.trechos.map { normalizar(it) }.filter { it.isNotEmpty() }
    // Cada linha da tabela sai entre bordas.
    val tabelas = item.tabelas.flatMap { t ->
        (listOf(t.colunas) + t.linhas).map { linha -> linha.joinToString(" | ", "| ", " |") { normalizar(it) } }
    }
    if (trechos.isEmpty() && tabelas.isEmpty()) return null
    val detalhes = listOf(rotulos[item.tipo] ?: "material") + MetadadoEnvio.values().mapNotNull { m ->
        item.metadados[m]?.let { normalizar(it) }?.takeIf { it.isNotEmpty() }?.let { "${m.rotulo}: $it" }
    }
    return "Material $numero (${detalhes.joinToString("; ")})" to (trechos + tabelas).joinToString("\n")
}

fun previaDeEnvio(itens: List<ItemEnvio>): PreviaEnvio {
    require(itens.map { it.id }.distinct().size == itens.size) { "Material repetido" }

    val impedimentos = itens.mapNotNull { item -> impedimento(item)?.let { ImpedimentoEnvio(item.id, it) } }.toMutableList()
    val blocos = mutableListOf<Pair<String, String>>()
    if (impedimentos.isEmpty()) {
        itens.forEachIndexed { i, item ->
            val texto = bloco(item, i + 1)
            if (texto == null) {
                impedimentos += ImpedimentoEnvio(item.id, BloqueioEnvio.SEM_CONTEUDO)
            } else {
                blocos += texto
            }
        }
        if (itens.isEmpty()) impedimentos += ImpedimentoEnvio(null, BloqueioEnvio.SEM_CONTEUDO)
    }
    val conteudo = if (impedimentos.isNotEmpty()) "" else blocos.joinToString("\n\n") { "${it.first}\n${it.second}" }
    return PreviaEnvio(conteudo, impedimentos)
}

/** Única saída: o transporte recebe exatamente o conteúdo da prévia. */
fun enviarMaterial(itens: List<ItemEnvio>, destino: String, transporte: TransporteEnvio) {
    require(destino.isNotBlank()) { "Destino inválido" }
    val previa = previaDeEnvio(itens)
    require(previa.podeEnviar) { "Envio bloqueado: ${previa.impedimentos.joinToString { it.causa.name }}" }
    transporte.transmitir(destino, previa.conteudo)
}
