package br.com.notefael.tradutorpj

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

class Sha256HexTest {

    @Test
    fun `sha256Hex de texto vazio bate com o vetor padrao`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex("")
        )
    }

    @Test
    fun `sha256Hex de textos ASCII bate com vetores NIST`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc")
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            sha256Hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq")
        )
    }

    @Test
    fun `sha256Hex de textos UTF-8 multibyte preserva codificacao UTF-8`() {
        assertEquals(
            "243fd46e14384e46407f507e3139acf0ade4a66e8e2c96938c38f39e60ca5325",
            sha256Hex("ação café")
        )
        assertEquals(
            "d45263657ef9227deda6c6e39d7e4f530453af6296515da336e095bde9010937",
            sha256Hex("Consórcio R$ 100.000,00 🚀")
        )
    }

    @Test
    fun `sha256Hex de bytes brutos funciona para vazio e bytes com sinal negativo`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex(ByteArray(0))
        )
        val entrada = byteArrayOf(0x00, 0x0a, 0x7f, 0x80.toByte(), 0xff.toByte())
        assertEquals(
            "eaae9b9a29ac856e7ba5c3adcbdd6d7297df2608af7e0d51e6823047c606b530",
            sha256Hex(entrada)
        )
    }

    @Test
    fun `bytesParaHex formata bytes em hexadecimal minusculo com zero a esquerda`() {
        assertEquals("", bytesParaHex(ByteArray(0)))
        assertEquals(
            "00010a0f7f80ff",
            bytesParaHex(
                byteArrayOf(
                    0x00,
                    0x01,
                    0x0a,
                    0x0f,
                    0x7f,
                    0x80.toByte(),
                    0xff.toByte()
                )
            )
        )
        val digest = MessageDigest.getInstance("SHA-256").digest("abc".toByteArray(Charsets.UTF_8))
        assertEquals(sha256Hex("abc"), bytesParaHex(digest))
    }
}
