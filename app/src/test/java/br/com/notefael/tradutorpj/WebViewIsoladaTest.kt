package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verificações puras da política e dos limites; não criam WebView nem dependem de Android. */
class WebViewIsoladaTest {
    @Test fun tamanhoDoDocumentoConsideraBytesUtf8NoLimiteExato() {
        val ascii = "a".repeat(WEBVIEW_MAX_DOCUMENT_BYTES)
        assertTrue(webViewDocumentoCabe(ascii))
        assertFalse(webViewDocumentoCabe(ascii + "a"))

        val acentuado = "ç".repeat(WEBVIEW_MAX_DOCUMENT_BYTES / 2)
        assertTrue(webViewDocumentoCabe(acentuado))
        assertFalse(webViewDocumentoCabe(acentuado + "ç"))
    }

    @Test fun nenhumaUrlDeNavegacaoOuRecursoEPermitida() {
        listOf(
            "https://example.com/",
            "http://127.0.0.1/",
            "file:///data/local/tmp/a.html",
            "content://br.com.notefael.tradutorpj/item",
            "intent://open/#Intent;scheme=https;end",
            "data:text/html,<script>alert(1)</script>"
        ).forEach { assertFalse("URL deveria ser recusada: $it", webViewPermiteUrl(it)) }
    }

    @Test fun temposDeCargaExecucaoEObservacaoSaoLimitados() {
        assertTrue(WEBVIEW_LOAD_TIMEOUT_MS in 1_000L..30_000L)
        assertTrue(WEBVIEW_SCRIPT_TIMEOUT_MS in 250L..5_000L)
        assertTrue(WEBVIEW_SNAPSHOT_INTERVAL_MS in 250L..5_000L)
    }

    @Test fun falhaDoLeitorPreservaAprovadoERecuperaUltimoSnapshotDoRascunho() {
        assertEquals("""{"valor":200000}""", webViewDadosAposFalha(true, """{"valor":200000}""", """{"valor":999}"""))
        assertEquals("""{"valor":999}""", webViewDadosAposFalha(false, """{"valor":200000}""", """{"valor":999}"""))
    }

    @Test fun comparacaoDeSnapshotIgnoraFormatacaoNumericaDoJavaScript() {
        assertTrue(
            webViewJsonEquivalente(
                """{"valor":200000.0,"reserva":2.0,"campos":[1.0,2]}""",
                """{"valor":200000,"reserva":2,"campos":[1,2.0]}"""
            )
        )
        assertFalse(
            webViewJsonEquivalente(
                """{"valor":200000,"reserva":2}""",
                """{"valor":200001,"reserva":2}"""
            )
        )
    }
}
