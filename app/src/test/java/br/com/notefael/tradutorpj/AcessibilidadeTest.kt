package br.com.notefael.tradutorpj

import androidx.compose.ui.graphics.Color
import java.io.File
import kotlin.math.pow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** M58.2 e M42.2/M42.4 · Contraste WCAG 2.x, alvos, fonte, movimento e tela apresentada. Dados fictícios. */
class AcessibilidadeTest {
    private val registro = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"Teste","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""
    private val ficha = Ficha(grupo = "g", produto = "Consórcio", cliente = "Padaria Aurora Ltda", versao = 1, dados = registro, aprovada = true)

    private fun canal(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun luminancia(rgb: Int) = 0.2126 * canal((rgb shr 16 and 255) / 255.0) +
        0.7152 * canal((rgb shr 8 and 255) / 255.0) + 0.0722 * canal((rgb and 255) / 255.0)

    private fun razao(a: Int, b: Int): Double {
        val x = luminancia(a)
        val y = luminancia(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    private data class Cores(val nome: String, val frente: Int, val fundo: Int, val minimo: Double)

    private fun conferir(pares: List<Cores>) {
        pares.forEach { println("%s: %.2f (mínimo %.1f)".format(it.nome, razao(it.frente, it.fundo), it.minimo)) }
        val falhas = pares.filter { razao(it.frente, it.fundo) < it.minimo }
            .map { "%s = %.2f".format(it.nome, razao(it.frente, it.fundo)) }
        assertTrue(falhas.toString(), falhas.isEmpty())
    }

    @Test fun formulaDeContraste() {
        assertEquals(21.0, razao(0x000000, 0xffffff), 0.001)
        assertEquals(1.0, razao(0x777777, 0x777777), 0.001)
    }

    private fun Color.rgb(): Int = ((red * 255 + 0.5f).toInt() shl 16) or ((green * 255 + 0.5f).toInt() shl 8) or (blue * 255 + 0.5f).toInt()

    @Test fun coresDoAppNosDoisTemas() {
        for (escuro in listOf(false, true)) {
            val c = coresDoApp(escuro)
            val rascunho = corDeRascunho(escuro)
            val tema = if (escuro) "escuro" else "claro"
            fun texto(nome: String, frente: Color, fundo: Color) = Cores("$tema $nome", frente.rgb(), fundo.rgb(), 4.5)
            fun grafico(nome: String, frente: Color, fundo: Color) = Cores("$tema $nome", frente.rgb(), fundo.rgb(), 3.0)
            conferir(
                listOf(
                    texto("texto/fundo", c.onSurface, c.background),
                    texto("texto/superfície", c.onSurface, c.surface),
                    texto("texto/cartão", c.onSurface, c.surfaceContainerHighest),
                    texto("ação/fundo", c.primary, c.background),
                    texto("ação/cartão", c.primary, c.surfaceContainerHighest),
                    texto("botão", c.onPrimary, c.primary),
                    texto("rascunho/fundo", rascunho, c.background),
                    texto("rascunho/cartão", rascunho, c.surfaceContainerHighest),
                    texto("erro/fundo", c.error, c.background),
                    texto("chip e rótulo de campo", c.onSurfaceVariant, c.background),
                    texto("chip selecionado", c.onSecondaryContainer, c.secondaryContainer),
                    texto("navegação", c.onSurfaceVariant, c.surfaceContainer),
                    texto("navegação selecionada", c.secondary, c.surfaceContainer),
                    texto("navegação ícone selecionado", c.onSecondaryContainer, c.secondaryContainer),
                    texto("diálogo título", c.onSurface, c.surfaceContainerHigh),
                    texto("diálogo texto", c.onSurfaceVariant, c.surfaceContainerHigh),
                    texto("diálogo ação", c.primary, c.surfaceContainerHigh),
                    texto("faixa de boas-vindas", Color.White, Color(0xff0d3b7a)),
                    grafico("borda de campo", c.outline, c.background),
                    grafico("indicador de espera", c.primary, c.background)
                )
            )
        }
    }

    /** Regras do CSS gerado, na ordem; no escuro as do @media entram por cima. */
    private fun regras(documento: String, escuro: Boolean): Map<String, String> {
        val css = documento.substringAfter("<style>").substringBefore("</style>")
        val base = css.replace(Regex("""@media [^{]*\{(?:[^{}]*\{[^{}]*\})*\}"""), "")
        val noturno = css.substringAfter("@media ${if (escuro) "all" else "not all"}{").substringBefore("}}") + "}"
        val saida = mutableMapOf<String, String>()
        val blocos = if (escuro) base + noturno else base
        for (regra in Regex("""([^{}]+)\{([^{}]*)\}""").findAll(blocos)) {
            for (seletor in regra.groupValues[1].split(",")) {
                for (declaracao in regra.groupValues[2].split(";")) {
                    if (':' !in declaracao) continue
                    saida[seletor.trim() + " " + declaracao.substringBefore(':').trim()] = declaracao.substringAfter(':').trim()
                }
            }
        }
        return saida
    }

    private fun hex(valor: String) = Regex("#([0-9a-fA-F]{6})").find(valor)!!.groupValues[1].toInt(16)

    @Test fun coresDoLeitorNosDoisTemas() {
        for (escuro in listOf(false, true)) {
            val documento = htmlParaLeitor(ficha, escuro)
            val r = regras(documento, escuro)
            val tema = if (escuro) "leitor escuro" else "leitor claro"
            // Sem background no body claro, a WebView pinta branco.
            val pagina = r["body background"]?.let(::hex) ?: 0xffffff
            val cartao = hex(r.getValue("section background"))
            val corpo = hex(r.getValue("body color"))
            val pares = mutableListOf(
                Cores("$tema texto e aviso/página", corpo, pagina, 4.5),
                Cores("$tema texto/cartão", corpo, cartao, 4.5),
                Cores("$tema título/página", hex(r.getValue("h2 color")), pagina, 4.5),
                Cores("$tema destaque/cartão", hex(r.getValue("strong color")), cartao, 4.5),
                Cores("$tema barra/cartão", hex(r.getValue("i background")), cartao, 3.0),
                Cores("$tema slider/página", hex(r.getValue("input accent-color")), pagina, 3.0)
            )
            val partes = listOf("--c1", "--c2", "--c3")
            partes.forEach { pares += Cores("$tema composição $it/cartão", hex(r.getValue(":root $it")), cartao, 3.0) }
            partes.forEach { assertTrue(documento.contains("var($it) ")) }
            val linhas = Regex("""stroke="(#[0-9a-fA-F]{6})"""").findAll(documento).map { it.groupValues[1] }.toList()
            assertEquals(2, linhas.size)
            linhas.forEach { pares += Cores("$tema linha $it/página", hex(it), pagina, 3.0) }
            conferir(pares)
        }
    }

    private fun comPacote(): Ficha {
        val visual = JSONObject().put("html", "<input type=range><button>x</button>").put("css", "button{height:10px;transition:1s}").put("js", "")
        return ficha.copy(dados = JSONObject(registro).put("visual", visual).toString())
    }

    @Test fun alvosMovimentoReduzidoEFonteRelativaNoLeitor() {
        val movimento = "@media (prefers-reduced-motion:reduce){*{transition:none!important;animation:none!important}}"
        val legado = html(ficha)
        assertTrue(legado.contains("input{width:100%;min-height:48px"))
        assertTrue(legado.contains("button,select,summary{min-height:48px}"))
        assertTrue(legado.contains(movimento))
        assertFalse(Regex("""font(-size)?:\s*[\d.]+px""").containsMatchIn(legado))
        val pacote = htmlParaLeitor(comPacote())
        // Depois do CSS do provedor, para valer sobre ele.
        assertTrue(pacote.indexOf("input[type=range],button,select,summary{min-height:48px}") > pacote.indexOf("height:10px"))
        assertTrue(pacote.contains(movimento))
    }

    /** M3 já garante 48 dp em botão, chip, cartão clicável e navegação. Toggleable manual exige altura mínima de 48 dp e Role.Checkbox ou Role.Switch. */
    @Test fun composeSemAlvoFeitoAMaoNemMinimoDesligado() {
        val arquivos = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        val fontes = arquivos.map { it.readText() }
        assertTrue(fontes.isNotEmpty())
        for (proibido in listOf(".clickable", ".selectable(", ".combinedClickable", "LocalMinimumInteractiveComponentSize")) {
            assertTrue(proibido, fontes.none { proibido in it })
        }
        for (arquivo in arquivos) {
            val texto = arquivo.readText()
            if (".toggleable" in texto) {
                assertTrue("${arquivo.name}: .toggleable precisa de heightIn(min = 48.dp)", "heightIn(min = 48.dp)" in texto)
                assertTrue(
                    "${arquivo.name}: .toggleable precisa de Role.Checkbox ou Role.Switch",
                    "Role.Checkbox" in texto || "Role.Switch" in texto
                )
            }
        }
    }

    @Test fun apresentacaoSemLaudoNotasNemEdicao() {
        val chrome = chromeDaApresentacao("Apresentar", true)
        assertFalse(chrome.laudo || chrome.notas || chrome.historico || chrome.edicao)
        val internos = listOf(
            "Ajustar pedido", "Criar nova versão", "Aprovar e salvar", "Conferi esta revisão", "Histórico de revisões",
            "Revisão ativa", "Revisão necessária", "Inconsistência", "Rascunho", "Laudo", "Correção automática", "Apagar"
        )
        val inconsistente = ficha.copy(dados = JSONObject(registro).put("resultado", 1).toString())
        val laudo = textoLaudo(laudoParaRevisao(inconsistente.produto, inconsistente.dados)!!)
        for (escuro in listOf(false, true)) {
            val documento = htmlParaLeitor(inconsistente, escuro)
            internos.forEach { assertFalse(it, documento.contains(it, ignoreCase = true)) }
            assertFalse(documento.contains(laudo))
            assertTrue(documento.contains(aviso))
        }
    }
}
