package br.com.notefael.tradutorpj

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/*
 * M54 · Camada de arquivo da portabilidade. A lógica do pacote fica em Portabilidade.kt.
 * Todas as funções daqui são bloqueantes: chame fora da thread principal.
 * Nada aqui apaga acervo, temporário ou arquivo do usuário.
 */

const val LIMITE_PACOTE_BYTES = 5_000_000

/** Folga de espaço exigida além do dobro do pacote antes de começar a exportação. */
const val MARGEM_ESPACO_BYTES = 1_048_576L
const val MENSAGEM_ESPACO_FALHA = "Espaço insuficiente ou falha de escrita. O arquivo escolhido pode estar incompleto: apague-o e exporte de novo. O acervo do app não foi alterado."

/** Lê o pacote com limite de tamanho. Nada é gravado. */
fun lerPacote(entrada: InputStream, limite: Int = LIMITE_PACOTE_BYTES): String {
    val buffer = ByteArrayOutputStream()
    val bloco = ByteArray(8192)
    while (true) {
        val n = entrada.read(bloco)
        if (n < 0) break
        buffer.write(bloco, 0, n)
        require(buffer.size() <= limite) { "Arquivo grande demais" }
    }
    return buffer.toString("UTF-8")
}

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

private fun validarPacoteAntesDeAbrirDestino(pacote: PacotePortavel, espacoLivre: Long): String? {
    val bytes = pacote.texto.toByteArray(Charsets.UTF_8)
    if (bytes.size > LIMITE_PACOTE_BYTES) {
        return "Acervo grande demais para um pacote. Nada foi gravado."
    }
    if (espacoLivre < bytes.size.toLong() * 2 + MARGEM_ESPACO_BYTES) {
        return "Espaço livre insuficiente para exportar. Nada foi gravado."
    }
    if (runCatching { previaRestauracao(pacote.texto, emptyList()) }.isFailure) {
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
    val bloqueio = validarPacoteAntesDeAbrirDestino(pacote, espacoLivre)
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
    validarPacoteAntesDeAbrirDestino(pacote, espacoLivre)?.let { return ResultadoExportacao.Falhou(it) }
    val bytes = pacote.texto.toByteArray(Charsets.UTF_8)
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
    substituirConflitos: Boolean
): ResultadoRestauracao = restaurarPortavel(previa, bib.destinoDeRestauracao(), confirmado = confirmado, substituirConflitos = substituirConflitos)
