package br.com.notefael.tradutorpj

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

/**
 * Anexos isolados por atendimento (M30, H8, H9, D9). Lógica pura: sem Android, rede ou coleção global.
 * A cópia fica em área privada, num caminho formado pelo atendimento e por um id único, nunca pelo nome.
 */
enum class TipoAnexo(val extensoes: Set<String>, val mimes: Set<String>) {
    PDF(setOf("pdf"), setOf("application/pdf")),
    IMAGEM(setOf("jpg", "jpeg", "png", "webp", "heic"), setOf("image/jpeg", "image/png", "image/webp", "image/heic")),
    TEXTO(setOf("txt"), setOf("text/plain")),
    CSV(setOf("csv"), setOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "application/vnd.ms-excel")),
    PLANILHA(setOf("xlsx", "xls"), setOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel")),
    DOCUMENTO(setOf("docx", "doc"), setOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword"))
}

private val MIMES_GENERICOS = setOf("", "*/*", "application/octet-stream")

/** A extensão decide o tipo e o MIME informado precisa concordar. Sem extensão, vale o MIME. Nulo = incompatível. */
fun tipoDeAnexo(nome: String, mime: String?): TipoAnexo? {
    val extensao = nome.substringAfterLast('.', "").lowercase()
    val m = mime.orEmpty().substringBefore(';').trim().lowercase()
    if (extensao.isEmpty()) return TipoAnexo.values().firstOrNull { m in it.mimes }
    val tipo = TipoAnexo.values().firstOrNull { extensao in it.extensoes } ?: return null
    return tipo.takeIf { m in MIMES_GENERICOS || m in it.mimes }
}

enum class OrigemAnexo { ARQUIVOS, GALERIA, CAMERA, COMPARTILHADO }

/** Arquivo escolhido, ainda fora do app. No Android, [abrir] usa o ContentResolver e pode lançar SecurityException. */
interface FonteAnexo {
    val nome: String
    val mime: String?
    /** Tamanho declarado pelo provedor; nulo quando desconhecido. O limite vale também para os bytes lidos. */
    val tamanho: Long?
    val origem: OrigemAnexo
    fun abrir(): InputStream
}

/** Área privada do app. Os caminhos são relativos e gerados aqui, sem nenhum texto do usuário. */
interface ArmazenamentoAnexos {
    fun espacoLivre(): Long
    fun gravar(caminho: String): OutputStream
    fun abrir(caminho: String): InputStream
    fun apagar(caminho: String)
}

class ArmazenamentoArquivos(private val raiz: File) : ArmazenamentoAnexos {
    private fun arquivo(caminho: String): File {
        val f = File(raiz, caminho).canonicalFile
        require(f.path.startsWith(raiz.canonicalPath + File.separator)) { "Caminho fora da área de anexos" }
        return f
    }

    override fun espacoLivre(): Long {
        raiz.mkdirs()
        return raiz.usableSpace
    }

    override fun gravar(caminho: String): OutputStream = arquivo(caminho).also { it.parentFile?.mkdirs() }.outputStream()
    override fun abrir(caminho: String): InputStream = arquivo(caminho).inputStream()
    override fun apagar(caminho: String) {
        val f = arquivo(caminho)
        if (f.exists() && !f.delete()) throw IOException("Não foi possível apagar o anexo")
    }
}

data class LimitesAnexo(
    val porArquivo: Long = 10L * 1024 * 1024,
    val porAtendimento: Long = 40L * 1024 * 1024,
    val quantidade: Int = 10,
    val bloco: Int = 64 * 1024,
    /** Espaço que precisa continuar livre depois da cópia. */
    val reservaLivre: Long = 50L * 1024 * 1024,
    /** Teto de caracteres extraídos mantidos em memória, por anexo. */
    val textoMaximo: Int = 200_000
) {
    init {
        require(porArquivo > 0 && porAtendimento > 0 && quantidade > 0 && bloco > 0 && reservaLivre >= 0 && textoMaximo > 0) {
            "Limites inválidos"
        }
    }
}

enum class FalhaAnexo(val podeRepetir: Boolean) {
    TIPO_INCOMPATIVEL(false),
    ARQUIVO_VAZIO(false),
    GRANDE_DEMAIS(false),
    TEXTO_GRANDE(false),
    DUPLICADO(false),
    TOTAL_EXCEDIDO(true),
    QUANTIDADE_EXCEDIDA(true),
    PERMISSAO_REVOGADA(true),
    ESPACO_INSUFICIENTE(true),
    ARMAZENAMENTO(true),
    LEITURA(true),
    EXTRACAO(true),
    CANCELADO(true)
}

sealed class EstadoAnexo {
    object Recebido : EstadoAnexo()
    object Processando : EstadoAnexo()
    /** [texto] nulo: não há extrator para o tipo; o arquivo fica disponível, mas nada dele pode ir à IA. */
    class PreviaPronta(val texto: String?) : EstadoAnexo() {
        override fun toString() = "PreviaPronta"
    }
    data class Falha(val motivo: FalhaAnexo) : EstadoAnexo()
    object Removido : EstadoAnexo()
}

data class Anexo(
    val id: String,
    val atendimentoId: String,
    val nome: String,
    val mime: String?,
    val tipo: TipoAnexo?,
    val origem: OrigemAnexo,
    /** Declarado até a cópia; depois, os bytes de fato lidos. */
    val tamanho: Long?,
    val estado: EstadoAnexo,
    /** Preenchidos só com prévia pronta: referência da cópia privada e SHA-256 do conteúdo. */
    val caminho: String? = null,
    val hash: String? = null
) {
    /** Sem nome nem conteúdo: seguro para log. */
    override fun toString() = "Anexo(id=$id, estado=$estado)"
}

class LeituraCancelada : RuntimeException("Leitura cancelada")

class TextoGrandeDemais : RuntimeException("Texto extraído acima do limite")

/** Interrupção cooperativa, conferida entre blocos e antes de qualquer chamada externa. */
class Cancelamento {
    @Volatile var cancelado = false
        private set

    fun cancelar() { cancelado = true }
    fun verificar() { if (cancelado) throw LeituraCancelada() }
}

/** Extração local. Retorna nulo quando não sabe ler o tipo. Deve conferir o cancelamento em trabalhos longos. */
fun interface ExtratorAnexo {
    fun extrair(tipo: TipoAnexo, conteudo: InputStream, limite: Int, cancelamento: Cancelamento): String?
}

/**
 * TXT e CSV, em UTF-8 ou Windows-1252. Byte nulo (UTF-16 ou binário) é recusado, pois esconderia
 * documentos do bloqueio D9. Os demais tipos ficam sem texto até haver extrator próprio.
 */
class ExtratorTextoSimples(private val bloco: Int = 8 * 1024) : ExtratorAnexo {
    override fun extrair(tipo: TipoAnexo, conteudo: InputStream, limite: Int, cancelamento: Cancelamento): String? {
        if (tipo != TipoAnexo.TEXTO && tipo != TipoAnexo.CSV) return null
        val saida = ByteArrayOutputStream()
        val buffer = ByteArray(bloco)
        while (true) {
            cancelamento.verificar()
            val n = conteudo.read(buffer)
            if (n < 0) break
            saida.write(buffer, 0, n)
            // Um caractere ocupa no máximo quatro bytes.
            if (saida.size() > limite * 4L) throw TextoGrandeDemais()
        }
        val bytes = saida.toByteArray()
        require(bytes.none { it == 0.toByte() }) { "Codificação não suportada" }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, charset("windows-1252"))
        }
    }
}

private class Interrompido(val motivo: FalhaAnexo) : RuntimeException()

private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

/**
 * Anexos de um único atendimento (H9). Use uma instância por atendimento e não a descarte na troca de tela.
 * [processar] bloqueia a thread: chame fora da thread principal. Os demais métodos podem ser chamados enquanto isso.
 */
class AnexosAtendimento(
    val atendimentoId: String,
    private val armazenamento: ArmazenamentoAnexos,
    private val limites: LimitesAnexo = LimitesAnexo(),
    private val extrator: ExtratorAnexo = ExtratorTextoSimples(),
    private val novoId: () -> String = { UUID.randomUUID().toString() }
) {
    init {
        require(atendimentoId.isNotBlank()) { "Atendimento inválido" }
    }

    /** Derivada por hash: o id do atendimento nunca vira caminho. */
    private val pasta = "anexos/" + hex(MessageDigest.getInstance("SHA-256").digest(atendimentoId.toByteArray()))

    /** Um processamento por vez, para que total, duplicidade e memória sejam conferidos sem corrida. */
    private val fila = Any()
    private val itens = LinkedHashMap<String, Anexo>()
    private val fontes = HashMap<String, FonteAnexo>()
    private val emCurso = HashMap<String, Cancelamento>()
    private val autorizacoes = HashMap<String, String>()

    @Synchronized fun itens(): List<Anexo> = itens.values.toList()

    @Synchronized fun item(id: String): Anexo = requireNotNull(itens[id]) { "Anexo de outro atendimento ou desconhecido" }

    private fun ocupados() = itens.values.count { it.estado !is EstadoAnexo.Falha && it.estado != EstadoAnexo.Removido }

    /** Vincula os arquivos a este atendimento, sem ler o conteúdo. Recusas aparecem no próprio item. */
    @Synchronized fun selecionar(escolhidos: List<FonteAnexo>): List<Anexo> = escolhidos.map { fonte ->
        val id = novoId()
        require(id.matches(Regex("[A-Za-z0-9_-]+")) && id !in itens) { "Id de anexo inválido ou repetido" }
        val tipo = tipoDeAnexo(fonte.nome, fonte.mime)
        val declarado = fonte.tamanho?.takeIf { it >= 0 }
        val recusa = when {
            tipo == null -> FalhaAnexo.TIPO_INCOMPATIVEL
            declarado != null && declarado > limites.porArquivo -> FalhaAnexo.GRANDE_DEMAIS
            ocupados() >= limites.quantidade -> FalhaAnexo.QUANTIDADE_EXCEDIDA
            else -> null
        }
        val estado = recusa?.let { EstadoAnexo.Falha(it) } ?: EstadoAnexo.Recebido
        val anexo = Anexo(id, atendimentoId, fonte.nome, fonte.mime, tipo, fonte.origem, declarado, estado)
        itens[id] = anexo
        fontes[id] = fonte
        anexo
    }

    /** Copia em blocos para a área privada e extrai a prévia. Só age sobre item [EstadoAnexo.Recebido]. */
    fun processar(id: String, cancelamento: Cancelamento = Cancelamento()): Anexo = synchronized(fila) {
        val (inicial, fonte) = synchronized(this) {
            val atual = item(id)
            if (atual.estado == EstadoAnexo.Recebido) {
                val processando = atual.copy(estado = EstadoAnexo.Processando)
                itens[id] = processando
                emCurso[id] = cancelamento
                processando to fontes.getValue(id)
            } else atual to null
        }
        if (fonte == null) return@synchronized inicial

        val caminho = "$pasta/$id"
        var mantido = false
        var etapa = FalhaAnexo.LEITURA
        try {
            val (tamanho, hash) = copiar(fonte, caminho, cancelamento)
            synchronized(this) {
                if (itens.values.any { it.id != id && it.hash == hash }) throw Interrompido(FalhaAnexo.DUPLICADO)
            }
            etapa = FalhaAnexo.EXTRACAO
            val texto = armazenamento.abrir(caminho).use {
                extrator.extrair(inicial.tipo!!, it, limites.textoMaximo, cancelamento)
            }
            if (texto != null && texto.length > limites.textoMaximo) throw TextoGrandeDemais()
            synchronized(this) {
                cancelamento.verificar()
                if (itens.getValue(id).estado == EstadoAnexo.Processando) {
                    itens[id] = inicial.copy(
                        estado = EstadoAnexo.PreviaPronta(texto), tamanho = tamanho, caminho = caminho, hash = hash
                    )
                    mantido = true
                }
            }
        } catch (e: Exception) {
            val motivo = when {
                cancelamento.cancelado || e is LeituraCancelada -> FalhaAnexo.CANCELADO
                e is SecurityException -> FalhaAnexo.PERMISSAO_REVOGADA
                e is Interrompido -> e.motivo
                e is TextoGrandeDemais -> FalhaAnexo.TEXTO_GRANDE
                else -> etapa
            }
            falhar(id, motivo)
        } finally {
            synchronized(this) { emCurso.remove(id) }
            if (!mantido) runCatching { armazenamento.apagar(caminho) }
        }
        item(id)
    }

    /** Retorna o tamanho lido e o SHA-256. A cópia parcial é apagada por quem chamou. */
    private fun copiar(fonte: FonteAnexo, caminho: String, cancelamento: Cancelamento): Pair<Long, String> {
        cancelamento.verificar()
        val usado = synchronized(this) { itens.values.filter { it.caminho != null }.sumOf { it.tamanho ?: 0L } }
        fonte.tamanho?.let {
            if (usado + it > limites.porAtendimento) throw Interrompido(FalhaAnexo.TOTAL_EXCEDIDO)
            exigirEspaco(it)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        fonte.abrir().use { entrada ->
            val saida = gravando { armazenamento.gravar(caminho) }
            try {
                val buffer = ByteArray(limites.bloco)
                while (true) {
                    cancelamento.verificar()
                    val n = entrada.read(buffer)
                    cancelamento.verificar()
                    if (n < 0) break
                    total += n
                    if (total > limites.porArquivo) throw Interrompido(FalhaAnexo.GRANDE_DEMAIS)
                    if (usado + total > limites.porAtendimento) throw Interrompido(FalhaAnexo.TOTAL_EXCEDIDO)
                    exigirEspaco(n.toLong())
                    gravando { saida.write(buffer, 0, n) }
                    digest.update(buffer, 0, n)
                }
                gravando { saida.close() }
            } finally {
                runCatching { saida.close() }
            }
        }
        if (total == 0L) throw Interrompido(FalhaAnexo.ARQUIVO_VAZIO)
        return total to hex(digest.digest())
    }

    private fun exigirEspaco(bytes: Long) {
        if (armazenamento.espacoLivre() - limites.reservaLivre < bytes) throw Interrompido(FalhaAnexo.ESPACO_INSUFICIENTE)
    }

    private fun <T> gravando(acao: () -> T): T = try {
        acao()
    } catch (e: IOException) {
        exigirEspaco(limites.bloco.toLong())
        throw Interrompido(FalhaAnexo.ARMAZENAMENTO)
    }

    @Synchronized private fun falhar(id: String, motivo: FalhaAnexo) {
        val atual = itens.getValue(id)
        if (atual.estado != EstadoAnexo.Removido) itens[id] = atual.copy(estado = EstadoAnexo.Falha(motivo))
    }

    /** Cancela a leitura deste item, em curso ou na fila. Os demais não mudam. */
    @Synchronized fun cancelar(id: String) {
        val estado = item(id).estado
        if (estado != EstadoAnexo.Recebido && estado != EstadoAnexo.Processando) return
        emCurso[id]?.cancelar()
        falhar(id, FalhaAnexo.CANCELADO)
    }

    /** Devolve para [EstadoAnexo.Recebido] um item com falha recuperável. Depois, chame [processar]. */
    @Synchronized fun repetir(id: String): Anexo {
        val atual = item(id)
        val falha = atual.estado as? EstadoAnexo.Falha ?: return atual
        // Item cancelado cuja leitura ainda não retornou continua em curso.
        if (!falha.motivo.podeRepetir || id in emCurso || atual.tipo == null) return atual
        val novo = atual.copy(
            estado = if (ocupados() >= limites.quantidade) EstadoAnexo.Falha(FalhaAnexo.QUANTIDADE_EXCEDIDA)
            else EstadoAnexo.Recebido
        )
        itens[id] = novo
        return novo
    }

    /** Apaga a cópia privada, a autorização e a referência à origem. O arquivo original não é tocado. */
    @Synchronized fun remover(id: String) {
        val atual = item(id)
        if (atual.estado == EstadoAnexo.Removido) return
        emCurso[id]?.cancelar()
        atual.caminho?.let { armazenamento.apagar(it) }
        autorizacoes.remove(id)
        fontes.remove(id)
        itens[id] = atual.copy(estado = EstadoAnexo.Removido, caminho = null, hash = null)
    }

    /**
     * Autorização explícita do gerente (H8), dada sobre a prévia que ele revisou e para um destino.
     * Recusa texto ausente ou bloqueado por D9. A mensagem de recusa não carrega o trecho.
     */
    @Synchronized fun autorizar(revisado: Anexo, destino: String) {
        require(destino.isNotBlank()) { "Destino inválido" }
        require(revisado.atendimentoId == atendimentoId) { "Anexo de outro atendimento" }
        val atual = item(revisado.id)
        val previa = atual.estado as? EstadoAnexo.PreviaPronta
        require(previa != null && revisado.hash == atual.hash) { "Revise a prévia atual do anexo" }
        val texto = previa.texto
        require(!texto.isNullOrBlank()) { "Anexo sem texto para enviar" }
        protegido(texto) { autorizacoes[atual.id] = destino }
    }

    /**
     * Única saída para a IA. Todos os [ids] precisam estar autorizados para [destino], senão nada sai.
     * Entrega só os textos, sem nome nem caminho, e a autorização vale para uma chamada.
     */
    fun <T> enviar(
        ids: List<String>,
        destino: String,
        cancelamento: Cancelamento = Cancelamento(),
        transporte: (List<String>) -> T
    ): T {
        val textos = synchronized(this) {
            cancelamento.verificar()
            require(ids.isNotEmpty() && ids.distinct().size == ids.size) { "Seleção inválida" }
            val textos = ids.map { id ->
                val previa = item(id).estado as? EstadoAnexo.PreviaPronta
                require(previa != null && autorizacoes[id] == destino) { "Anexo sem revisão e autorização para o destino" }
                previa.texto!!
            }
            // Revalida o conjunto: trechos de anexos diferentes podem formar um documento.
            protegido(textos.joinToString("\n")) { ids.forEach { autorizacoes.remove(it) } }
            textos
        }
        cancelamento.verificar()
        return transporte(textos)
    }
}
