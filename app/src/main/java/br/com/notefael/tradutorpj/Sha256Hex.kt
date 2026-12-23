package br.com.notefael.tradutorpj

import java.security.MessageDigest

private const val DIGITOS_HEX = "0123456789abcdef"

/** Formata bytes de resumo em hexadecimal minúsculo (dois caracteres por byte). */
internal fun bytesParaHex(bytes: ByteArray): String {
    val saida = StringBuilder(bytes.size * 2)
    for (b in bytes) {
        val valor = b.toInt() and 0xFF
        saida.append(DIGITOS_HEX[valor ushr 4])
        saida.append(DIGITOS_HEX[valor and 0x0F])
    }
    return saida.toString()
}

/** Calcula o resumo SHA-256 em hexadecimal minúsculo de [bytes]. */
internal fun sha256Hex(bytes: ByteArray): String = bytesParaHex(MessageDigest.getInstance("SHA-256").digest(bytes))

/** Calcula o resumo SHA-256 em hexadecimal minúsculo de [texto] codificado em UTF-8. */
internal fun sha256Hex(texto: String): String = sha256Hex(texto.toByteArray(Charsets.UTF_8))
