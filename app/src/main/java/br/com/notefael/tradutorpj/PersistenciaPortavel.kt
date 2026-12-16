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
fun medirAreaDoApp(contexto: Context, bib: Biblioteca): MedicaoEspaco =
    medirEspaco(listagemDoApp(contexto), bib.dao.todas())

sealed class ResultadoExportacao {
    data class Exportada(val pacote: PacotePortavel) : ResultadoExportacao()
    data class Falhou(val motivo: String) : ResultadoExportacao()
}

/** Texto sem ponto final: [mensagemFalhaExportacao] acrescenta ". Nada foi gravado.". */
const val MENSAGEM_TEMPORARIO_DESCONHECIDO =
    "O app ainda não consegue confirmar quais fichas vieram de conversa temporária, então não exporta"

private fun recusaTemporarioDesconhecido(): Result<PacotePortavel> =
    Result.failure(IllegalArgumentException(MENSAGEM_TEMPORARIO_DESCONHECIDO))

/**
 * Monta o pacote a partir do acervo local. Não grava nada e não altera o acervo.
 *
 * [gruposTemporarios] são os grupos de fichas ligadas a conversa temporária: ficam fora do pacote, com seus
 * favoritos e coleções. `null` quer dizer "o app não sabe quais são" e recusa a exportação (falha segura):
 * hoje nenhuma marca de conversa temporária é gravada (ver M54.md), então não há como inferir o conjunto do disco.
 * Fichas aprovadas fora do conjunto continuam saindo normalmente.
 */
fun montarPacote(bib: Biblioteca, gruposTemporarios: Set<String>?): Result<PacotePortavel> =
    if (gruposTemporarios == null) recusaTemporarioDesconhecido()
    else runCatching { exportarPortavel(bib.acervoLocal(), gruposTemporarios) }

/** Mesma regra de [montarPacote], sobre um acervo já lido (sem Room). */
fun montarPacoteDoAcervo(local: AcervoLocal, gruposTemporarios: Set<String>?): Result<PacotePortavel> =
    if (gruposTemporarios == null) recusaTemporarioDesconhecido()
    else runCatching { exportarPortavel(local, gruposTemporarios) }

/**
 * Grava [pacote] em [abrirSaida] só depois de conferir espaço e integridade.
 * Se a gravação falhar, ou o que ficou no destino não for igual ao pacote, a exportação é informada como falha.
 * [espacoLivre] é o espaço conhecido do app; o destino escolhido pelo usuário não tem tamanho verificável aqui.
 */
fun gravarPacoteSeguro(
    pacote: PacotePortavel,
    espacoLivre: Long,
    abrirSaida: () -> OutputStream?,
    reler: () -> String?,
): ResultadoExportacao {
    val bytes = pacote.texto.toByteArray(Charsets.UTF_8)
    if (espacoLivre < bytes.size.toLong() * 2 + MARGEM_ESPACO_BYTES) {
        return ResultadoExportacao.Falhou("Espaço livre insuficiente para exportar. Nada foi gravado.")
    }
    if (runCatching { previaRestauracao(pacote.texto, emptyList()) }.isFailure) {
        return ResultadoExportacao.Falhou("O pacote não passou na conferência. Nada foi gravado.")
    }
    val saida = runCatching { abrirSaida() }.getOrNull()
        ?: return ResultadoExportacao.Falhou("Não foi possível abrir o arquivo de destino. Nada foi gravado.")
    try {
        saida.use { it.write(bytes) }
    } catch (e: IOException) {
        return ResultadoExportacao.Falhou(MENSAGEM_ESPACO_FALHA)
    }
    val lido = runCatching { reler() }.getOrNull()
    return if (lido == pacote.texto) ResultadoExportacao.Exportada(pacote)
    else ResultadoExportacao.Falhou("O arquivo gravado não confere com o pacote. Exporte de novo em outro local.")
}

/**
 * Exporta o acervo aprovado para [uri]. Sem [gruposTemporarios] (padrão `null`) a exportação é recusada antes de abrir
 * o destino: quem chama precisa informar quais grupos vieram de conversa temporária (ver [montarPacote]).
 */
fun exportarBibliotecaPara(
    contexto: Context,
    bib: Biblioteca,
    uri: Uri,
    gruposTemporarios: Set<String>? = null,
): ResultadoExportacao {
    val pacote = montarPacote(bib, gruposTemporarios).getOrElse { return ResultadoExportacao.Falhou(mensagemFalhaExportacao(it)) }
    val resolver = contexto.contentResolver
    return gravarPacoteSeguro(
        pacote,
        espacoLivre = contexto.filesDir.usableSpace,
        abrirSaida = { resolver.openOutputStream(uri, "wt") },
        reler = { resolver.openInputStream(uri)?.use { lerPacote(it) } },
    )
}

/** Lê o arquivo escolhido e prepara a prévia. Nada é gravado. */
fun lerPreviaDoArquivo(contexto: Context, bib: Biblioteca, uri: Uri): PreviaRestauracao {
    val texto = contexto.contentResolver.openInputStream(uri)?.use { lerPacote(it) }
        ?: throw IOException("Sem entrada de arquivo")
    return previaRestauracao(texto, bib.dao.todas())
}

/** Só grava com [confirmado]; sem ele o resultado é NaoConfirmada e nada muda. */
fun restaurarNaBiblioteca(
    bib: Biblioteca,
    previa: PreviaRestauracao,
    confirmado: Boolean,
    substituirConflitos: Boolean,
): ResultadoRestauracao =
    restaurarPortavel(previa, bib.destinoDeRestauracao(), confirmado = confirmado, substituirConflitos = substituirConflitos)
