package br.com.notefael.tradutorpj

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/*
 * M54 · Camada de arquivo da portabilidade. A lógica do pacote fica em Portabilidade.kt.
 * Todas as funções daqui são bloqueantes: chame fora da thread principal.
 * Nada aqui apaga acervo, temporário ou arquivo do usuário.
 */

const val LIMITE_PACOTE_BYTES = 5_000_000

/** Folga de espaço exigida além do dobro do pacote antes de começar a exportação. */
const val MARGEM_ESPACO_BYTES = 1_048_576L
const val MENSAGEM_ESPACO_FALHA = "Espaço insuficiente ou falha de escrita. O arquivo escolhido pode estar incompleto: apague-o e exporte de novo. O acervo do app não foi alterado."

private const val LIMIAR_CACHE_ENTREGA_BYTES = 512 * 1024

internal fun lerPacoteBytes(entrada: InputStream, limite: Int = LIMITE_PACOTE_BYTES): ByteArray {
    val buffer = ByteArrayOutputStream()
    val bloco = ByteArray(8192)
    while (true) {
        val n = entrada.read(bloco)
        if (n < 0) break
        buffer.write(bloco, 0, n)
        require(buffer.size() <= limite) { "Arquivo grande demais" }
    }
    return buffer.toByteArray()
}

/** Lê o pacote com limite de tamanho. Nada é gravado. */
fun lerPacote(entrada: InputStream, limite: Int = LIMITE_PACOTE_BYTES): String = lerPacoteBytes(entrada, limite).toString(Charsets.UTF_8)

/** Mede o que o app ocupa, por categoria. Não apaga nada. */
fun medirAreaDoApp(contexto: Context, bib: Biblioteca): MedicaoEspaco = medirEspaco(listagemDoApp(contexto), bib.dao.todas() + bib.dao.lixeira())

/** Lê o resumo ao vivo dos 5 conjuntos incluídos no backup completo. */
fun resumoEscopoDoApp(contexto: Context, bib: Biblioteca): ResumoEscopoBackup = resumoEscopoBackup(
    local = bib.acervoLocal(),
    gruposTemporarios = gruposTemporariosPersistidos(repositorioDeMateriais(contexto)).orEmpty()
)

sealed class ResultadoExportacao {
    data class Exportada(val pacote: PacotePortavel) : ResultadoExportacao()
    data class Falhou(val motivo: String) : ResultadoExportacao()
}

sealed class PreparoExportacao {
    data class Pronto(val pacote: PacotePortavel) : PreparoExportacao()
    data class Bloqueado(val motivo: String) : PreparoExportacao()
}

/** Texto sem ponto final: [mensagemFalhaExportacao] acrescenta ". Nada foi gravado.". */
const val MENSAGEM_TEMPORARIO_DESCONHECIDO =
    "O app ainda não consegue confirmar quais fichas vieram de conversa temporária, então não exporta"

private fun recusaTemporarioDesconhecido(): Result<PacotePortavel> = Result.failure(IllegalArgumentException(MENSAGEM_TEMPORARIO_DESCONHECIDO))

/**
 * Lê os grupos marcados como conversa temporária em [repositorio].
 * Devolve `null` se o arquivo de vínculos estiver ilegível ou inválido, preservando a recusa segura na exportação.
 */
fun gruposTemporariosPersistidos(repositorio: RepositorioMateriais): Set<String>? = try {
    repositorio.gruposTemporarios()
} catch (_: Exception) {
    null
}

/**
 * Monta o pacote a partir do acervo local. Não grava nada e não altera o acervo.
 *
 * [gruposTemporarios] são os grupos de fichas ligadas a conversa temporária: ficam fora do pacote, com seus
 * favoritos e coleções. `null` quer dizer que a origem temporária não pôde ser confirmada (não informada ou vínculos
 * ilegíveis) e recusa a exportação como falha segura. Fichas aprovadas fora do conjunto continuam saindo normalmente.
 */
fun montarPacote(bib: Biblioteca, gruposTemporarios: Set<String>?): Result<PacotePortavel> = if (gruposTemporarios == null) {
    recusaTemporarioDesconhecido()
} else {
    runCatching { exportarPortavel(bib.acervoLocal(), gruposTemporarios) }
}

/** Mesma regra de [montarPacote], sobre um acervo já lido (sem Room). */
fun montarPacoteDoAcervo(local: AcervoLocal, gruposTemporarios: Set<String>?): Result<PacotePortavel> = if (gruposTemporarios == null) {
    recusaTemporarioDesconhecido()
} else {
    runCatching { exportarPortavel(local, gruposTemporarios) }
}

private fun validarEstruturaPacotePreparado(pacote: PacotePortavel, bytes: ByteArray): Boolean {
    if (bytes.isEmpty() || pacote.texto.isEmpty()) return false
    return pacote.texto.startsWith("{") &&
        pacote.texto.endsWith("}") &&
        pacote.texto.contains("\"formato\":\"tradutor-pj-portavel\"") &&
        pacote.texto.contains("\"esquema\":2") &&
        pacote.texto.contains("\"inventario\":[")
}

private fun validarPacoteAntesDeAbrirDestino(pacote: PacotePortavel, bytes: ByteArray, espacoLivre: Long): String? {
    if (bytes.size > LIMITE_PACOTE_BYTES) {
        return "Acervo grande demais para um pacote. Nada foi gravado."
    }
    if (espacoLivre < bytes.size.toLong() * 2 + MARGEM_ESPACO_BYTES) {
        return "Espaço livre insuficiente para exportar. Nada foi gravado."
    }
    val integro = if (pacote.recemPreparado && pacote.bytesUtf8Preparados != null) {
        validarEstruturaPacotePreparado(pacote, bytes)
    } else {
        runCatching { previaRestauracao(pacote.texto, emptyList()) }.isSuccess
    }
    if (!integro) {
        return "O pacote não passou na conferência. Nada foi gravado."
    }
    return null
}

/**
 * Confere origem temporária, montagem, limite de 5 MB em UTF-8, espaço livre e integridade antes de abrir o seletor.
 * Nada é gravado.
 */
fun prepararExportacaoDoAcervo(
    local: AcervoLocal,
    gruposTemporarios: Set<String>?,
    espacoLivre: Long
): PreparoExportacao {
    val pacote = montarPacoteDoAcervo(local, gruposTemporarios)
        .getOrElse { return PreparoExportacao.Bloqueado(mensagemFalhaExportacao(it)) }
    val bytes = pacote.bytesUtf8Preparados ?: pacote.texto.toByteArray(Charsets.UTF_8)
    val bloqueio = validarPacoteAntesDeAbrirDestino(pacote, bytes, espacoLivre)
    return if (bloqueio != null) PreparoExportacao.Bloqueado(bloqueio) else PreparoExportacao.Pronto(pacote)
}

/** Confere o pacote da biblioteca e os vínculos persistidos de [repositorio] antes de abrir o seletor de destino. */
fun prepararExportacaoBiblioteca(
    contexto: Context,
    bib: Biblioteca,
    repositorio: RepositorioMateriais = repositorioDeMateriais(contexto),
    espacoLivre: Long = contexto.filesDir.usableSpace
): PreparoExportacao = prepararExportacaoDoAcervo(
    local = bib.acervoLocal(),
    gruposTemporarios = gruposTemporariosPersistidos(repositorio),
    espacoLivre = espacoLivre
)

/**
 * Estado transitório dos bytes UTF-8 validados entre a preparação e o retorno do seletor SAF.
 * Pacotes maiores que [LIMIAR_CACHE_ENTREGA_BYTES] podem ser despejados em arquivo temporário no `cacheDir`.
 */
internal class EntregaExportacaoPortavel private constructor(
    private var pacote: PacotePortavel?,
    private var bytesUtf8: ByteArray?,
    internal var arquivoCache: File?
) {
    val ativa: Boolean
        get() = pacote != null && (bytesUtf8 != null || arquivoCache?.isFile == true)

    fun pacoteOuNulo(): PacotePortavel? = pacote

    fun lerBytesOuNulo(): ByteArray? = bytesUtf8 ?: arquivoCache?.takeIf { it.isFile }?.let {
        runCatching { it.readBytes() }.getOrNull()
    }

    fun limpar() {
        pacote?.bytesUtf8Preparados = null
        pacote = null
        bytesUtf8 = null
        arquivoCache?.delete()
        arquivoCache = null
    }

    companion object {
        fun criar(
            pacote: PacotePortavel,
            cacheDir: File? = null,
            limiarCacheBytes: Int = LIMIAR_CACHE_ENTREGA_BYTES
        ): EntregaExportacaoPortavel {
            val bytes = pacote.bytesUtf8Preparados ?: pacote.texto.toByteArray(Charsets.UTF_8)
            if (cacheDir != null && bytes.size > limiarCacheBytes) {
                val temporario = File(cacheDir, "exportacao-portavel-${UUID.randomUUID()}.tmp")
                val gravou = runCatching {
                    cacheDir.mkdirs()
                    temporario.outputStream().use { it.write(bytes) }
                }.isSuccess
                if (gravou) {
                    pacote.bytesUtf8Preparados = null
                    return EntregaExportacaoPortavel(pacote = pacote, bytesUtf8 = null, arquivoCache = temporario)
                }
                temporario.delete()
            }
            return EntregaExportacaoPortavel(pacote = pacote, bytesUtf8 = bytes, arquivoCache = null)
        }
    }
}

internal fun gravarBytesPreparadosSeguro(
    pacote: PacotePortavel,
    bytes: ByteArray,
    abrirSaida: () -> OutputStream?,
    relerBytes: () -> ByteArray?
): ResultadoExportacao {
    val saida = runCatching { abrirSaida() }.getOrNull()
        ?: return ResultadoExportacao.Falhou("Não foi possível abrir o arquivo de destino. Nada foi gravado.")
    try {
        saida.use { it.write(bytes) }
    } catch (e: IOException) {
        return ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA)
    }
    val lido = runCatching { relerBytes() }.getOrNull()
    return if (lido != null && lido.contentEquals(bytes)) {
        ResultadoExportacao.Exportada(pacote)
    } else {
        ResultadoExportacao.Falhou("O arquivo gravado não confere com o pacote. Exporte de novo em outro local.")
    }
}

internal fun exportarEntregaPreparadaPara(
    contexto: Context,
    bib: Biblioteca,
    uri: Uri,
    entrega: EntregaExportacaoPortavel
): ResultadoExportacao = try {
    val pacote = entrega.pacoteOuNulo()
    val bytes = entrega.lerBytesOuNulo()
    if (pacote == null || bytes == null) {
        exportarBibliotecaPara(contexto, bib, uri)
    } else {
        val resolver = contexto.contentResolver
        gravarBytesPreparadosSeguro(
            pacote = pacote,
            bytes = bytes,
            abrirSaida = { resolver.openOutputStream(uri, "wt") },
            relerBytes = { resolver.openInputStream(uri)?.use { lerPacoteBytes(it) } }
        )
    }
} finally {
    entrega.limpar()
}

/**
 * Grava [pacote] em [abrirSaida] só depois de conferir limite de bytes, espaço e integridade.
 * Se a gravação falhar, ou o que ficou no destino não for igual ao pacote, a exportação é informada como falha.
 * [espacoLivre] é o espaço conhecido do app; o destino escolhido pelo usuário não tem tamanho verificável aqui.
 */
fun gravarPacoteSeguro(
    pacote: PacotePortavel,
    espacoLivre: Long,
    abrirSaida: () -> OutputStream?,
    reler: () -> String?
): ResultadoExportacao {
    val bytes = pacote.bytesUtf8Preparados ?: pacote.texto.toByteArray(Charsets.UTF_8)
    validarPacoteAntesDeAbrirDestino(pacote, bytes, espacoLivre)?.let { return ResultadoExportacao.Falhou(it) }
    val saida = runCatching { abrirSaida() }.getOrNull()
        ?: return ResultadoExportacao.Falhou("Não foi possível abrir o arquivo de destino. Nada foi gravado.")
    try {
        saida.use { it.write(bytes) }
    } catch (e: IOException) {
        return ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA)
    }
    val lido = runCatching { reler() }.getOrNull()
    return if (lido == pacote.texto) {
        ResultadoExportacao.Exportada(pacote)
    } else {
        ResultadoExportacao.Falhou("O arquivo gravado não confere com o pacote. Exporte de novo em outro local.")
    }
}

/**
 * Exporta o acervo aprovado para [uri], filtrando por padrão os grupos temporários persistidos do app.
 * Com [gruposTemporarios] `null` (não informados ou vínculos ilegíveis), recusa antes de abrir o destino.
 */
fun exportarBibliotecaPara(
    contexto: Context,
    bib: Biblioteca,
    uri: Uri,
    gruposTemporarios: Set<String>? = gruposTemporariosPersistidos(repositorioDeMateriais(contexto))
): ResultadoExportacao {
    val pacote = montarPacote(bib, gruposTemporarios).getOrElse { return ResultadoExportacao.Falhou(mensagemFalhaExportacao(it)) }
    val resolver = contexto.contentResolver
    return gravarPacoteSeguro(
        pacote,
        espacoLivre = contexto.filesDir.usableSpace,
        abrirSaida = { resolver.openOutputStream(uri, "wt") },
        reler = { resolver.openInputStream(uri)?.use { lerPacote(it) } }
    )
}

/** Lê o arquivo escolhido e prepara a prévia. Nada é gravado. */
fun lerPreviaDoArquivo(contexto: Context, bib: Biblioteca, uri: Uri): PreviaRestauracao {
    val texto = contexto.contentResolver.openInputStream(uri)?.use { lerPacote(it) }
        ?: throw IOException("Sem entrada de arquivo")
    return previaRestauracao(texto, bib.acervoLocal(incluirLixeira = true))
}

/** Só grava com [confirmado]; sem ele o resultado é NaoConfirmada e nada muda. */
fun restaurarNaBiblioteca(
    bib: Biblioteca,
    previa: PreviaRestauracao,
    confirmado: Boolean,
    substituirConflitos: Boolean,
    restaurarDaLixeira: Boolean = false
): ResultadoRestauracao = restaurarPortavel(
    previa,
    bib.destinoDeRestauracao(),
    confirmado = confirmado,
    substituirConflitos = substituirConflitos,
    restaurarDaLixeira = restaurarDaLixeira
)
