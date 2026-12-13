package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Dados fictícios. */
class AnexosTest {
    @get:Rule val pasta = TemporaryFolder()

    private class Memoria(var capacidade: Long = 1_000_000) : ArmazenamentoAnexos {
        val arquivos = LinkedHashMap<String, ByteArray>()
        var falhaNaEscrita = false
        override fun espacoLivre() = capacidade - arquivos.values.sumOf { it.size.toLong() }
        override fun gravar(caminho: String): OutputStream {
            val copia = ByteArrayOutputStream()
            arquivos[caminho] = ByteArray(0)
            return object : OutputStream() {
                override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (falhaNaEscrita) throw IOException("falha fictícia")
                    copia.write(b, off, len)
                    arquivos[caminho] = copia.toByteArray()
                }
            }
        }
        override fun abrir(caminho: String): InputStream = ByteArrayInputStream(arquivos.getValue(caminho))
        override fun apagar(caminho: String) { arquivos.remove(caminho) }
    }

    private class Fonte(
        override val nome: String,
        private val conteudo: ByteArray,
        override val mime: String? = null,
        override val tamanho: Long? = conteudo.size.toLong(),
        private val falhaAoAbrir: Exception? = null,
        var aoLer: () -> Unit = {}
    ) : FonteAnexo {
        override val origem = OrigemAnexo.ARQUIVOS
        var aberturas = 0
        var maiorPedido = 0
        var leituras = 0

        override fun abrir(): InputStream {
            aberturas++
            falhaAoAbrir?.let { throw it }
            return object : FilterInputStream(ByteArrayInputStream(conteudo)) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    maiorPedido = maxOf(maiorPedido, len)
                    leituras++
                    val n = super.read(b, off, len)
                    aoLer()
                    return n
                }
            }
        }
    }

    private fun fonte(nome: String, texto: String) = Fonte(nome, texto.toByteArray())

    private var seq = 0
    private val pequenos = LimitesAnexo(porArquivo = 100, porAtendimento = 200, quantidade = 5, bloco = 4, reservaLivre = 0)

    private fun atendimento(id: String = "atendimento-a", disco: ArmazenamentoAnexos = Memoria(), limites: LimitesAnexo = pequenos) =
        AnexosAtendimento(id, disco, limites, novoId = { "anexo-${++seq}" })

    private fun AnexosAtendimento.ler(f: FonteAnexo, c: Cancelamento = Cancelamento()) =
        processar(selecionar(listOf(f)).single().id, c)

    private fun falha(a: Anexo) = (a.estado as EstadoAnexo.Falha).motivo
    private fun texto(a: Anexo) = (a.estado as EstadoAnexo.PreviaPronta).texto

    @Test fun arquivosHomonimosEmDoisAtendimentosFicamDistintos() {
        val disco = Memoria()
        val a = atendimento("atendimento-a", disco)
        val b = atendimento("atendimento-b", disco)
        val x = a.ler(fonte("proposta.txt", "Padaria Exemplo"))
        val y = b.ler(fonte("proposta.txt", "Oficina Modelo"))
        assertEquals("Padaria Exemplo", texto(x))
        assertEquals("Oficina Modelo", texto(y))
        assertNotEquals(x.id, y.id)
        assertNotEquals(x.caminho, y.caminho)
        assertNotEquals(x.caminho!!.substringBeforeLast('/'), y.caminho!!.substringBeforeLast('/'))
        assertFalse(x.caminho!!.contains("proposta"))
        assertEquals("Padaria Exemplo", disco.arquivos.getValue(x.caminho!!).decodeToString())
        assertEquals("Oficina Modelo", disco.arquivos.getValue(y.caminho!!).decodeToString())
        assertEquals(listOf(x), a.itens())
        assertThrows(IllegalArgumentException::class.java) { a.item(y.id) }
        assertThrows(IllegalArgumentException::class.java) { a.remover(y.id) }
        assertThrows(IllegalArgumentException::class.java) { a.autorizar(y, "provedor") }
        a.remover(x.id)
        assertEquals(setOf(y.caminho), disco.arquivos.keys)
    }

    @Test fun homonimosNoMesmoAtendimentoNaoSeSobrescrevem() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val x = a.ler(fonte("nota.txt", "primeira"))
        val y = a.ler(fonte("nota.txt", "segunda"))
        assertNotEquals(x.caminho, y.caminho)
        assertEquals(2, disco.arquivos.size)
    }

    @Test fun tipoExigeExtensaoEMimeCompativeis() {
        assertEquals(TipoAnexo.PDF, tipoDeAnexo("contrato.PDF", "application/pdf"))
        assertEquals(TipoAnexo.PDF, tipoDeAnexo("contrato.pdf", "application/octet-stream"))
        assertEquals(TipoAnexo.CSV, tipoDeAnexo("base.csv", "text/comma-separated-values"))
        assertEquals(TipoAnexo.IMAGEM, tipoDeAnexo("foto", "image/jpeg"))
        assertNull(tipoDeAnexo("contrato.pdf", "image/png"))
        assertNull(tipoDeAnexo("programa.apk", null))
        assertNull(tipoDeAnexo("sem-extensao", null))
    }

    @Test fun arquivoIncompativelNaoEAberto() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val f = fonte("programa.apk", "ficticio")
        val x = a.ler(f)
        assertEquals(FalhaAnexo.TIPO_INCOMPATIVEL, falha(x))
        assertEquals(0, f.aberturas)
        assertTrue(disco.arquivos.isEmpty())
        assertEquals(x, a.repetir(x.id))
    }

    @Test fun limitePorArquivoValeParaDeclaradoEParaBytesLidos() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val declarado = Fonte("a.txt", ByteArray(101) { 'a'.code.toByte() })
        assertEquals(FalhaAnexo.GRANDE_DEMAIS, falha(a.ler(declarado)))
        assertEquals(0, declarado.aberturas)
        for (informado in listOf(null, 1L)) {
            val real = Fonte("b.txt", ByteArray(101) { 'b'.code.toByte() }, tamanho = informado)
            assertEquals(FalhaAnexo.GRANDE_DEMAIS, falha(a.ler(real)))
        }
        assertTrue(disco.arquivos.isEmpty())
        assertTrue(a.ler(fonte("c.txt", "c".repeat(100))).estado is EstadoAnexo.PreviaPronta)
        assertEquals(FalhaAnexo.ARQUIVO_VAZIO, falha(a.ler(fonte("d.txt", ""))))
    }

    @Test fun totalPorAtendimentoLiberaAoRemover() {
        val a = atendimento(limites = pequenos.copy(porAtendimento = 10))
        val x = a.ler(fonte("a.txt", "aaaaaa"))
        val y = a.ler(fonte("b.txt", "bbbbbb"))
        assertEquals(FalhaAnexo.TOTAL_EXCEDIDO, falha(y))
        val semTamanho = a.ler(Fonte("c.txt", "cccccc".toByteArray(), tamanho = null))
        assertEquals(FalhaAnexo.TOTAL_EXCEDIDO, falha(semTamanho))
        a.remover(x.id)
        a.repetir(y.id)
        assertEquals("bbbbbb", texto(a.processar(y.id)))
    }

    @Test fun quantidadeLimitada() {
        val a = atendimento(limites = pequenos.copy(quantidade = 2))
        val (x, _, z) = a.selecionar(listOf(fonte("a.txt", "a"), fonte("b.txt", "b"), fonte("c.txt", "c")))
        assertEquals(FalhaAnexo.QUANTIDADE_EXCEDIDA, falha(z))
        assertEquals(FalhaAnexo.QUANTIDADE_EXCEDIDA, falha(a.repetir(z.id)))
        a.remover(x.id)
        assertEquals(EstadoAnexo.Recebido, a.repetir(z.id).estado)
    }

    @Test fun leituraAcontecEmBlocos() {
        val f = fonte("a.txt", "0123 4567 ab")
        atendimento().ler(f)
        assertEquals(4, f.maiorPedido)
        assertTrue(f.leituras >= 4)
    }

    @Test fun cancelarLeituraImpedeChamadaExternaEMantemOsOutros() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val x = a.ler(fonte("a.txt", "proposta ficticia"))
        a.autorizar(x, "provedor")
        val c = Cancelamento()
        val f = fonte("b.txt", "outra proposta ficticia")
        f.aoLer = { c.cancelar() }
        val y = a.ler(f, c)
        assertEquals(FalhaAnexo.CANCELADO, falha(y))
        assertEquals(1, f.leituras)
        assertEquals(setOf(x.caminho), disco.arquivos.keys)
        assertEquals(x, a.item(x.id))

        var chamadas = 0
        assertThrows(IllegalArgumentException::class.java) { a.enviar(listOf(y.id), "provedor") { chamadas++ } }
        assertThrows(IllegalArgumentException::class.java) { a.enviar(listOf(x.id, y.id), "provedor") { chamadas++ } }
        assertThrows(LeituraCancelada::class.java) { a.enviar(listOf(x.id), "provedor", c) { chamadas++ } }
        assertEquals(0, chamadas)
        a.enviar(listOf(x.id), "provedor") { chamadas++ }
        assertEquals(1, chamadas)
    }

    @Test fun cancelarItemDuranteALeituraOuNaFila() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val f = fonte("a.txt", "proposta ficticia")
        val naFila = fonte("b.txt", "segunda ficticia")
        val (x, y) = a.selecionar(listOf(f, naFila))
        a.cancelar(y.id)
        f.aoLer = { a.cancelar(x.id) }
        assertEquals(FalhaAnexo.CANCELADO, falha(a.processar(x.id)))
        assertEquals(FalhaAnexo.CANCELADO, falha(a.processar(y.id)))
        assertEquals(0, naFila.aberturas)
        assertTrue(disco.arquivos.isEmpty())
        f.aoLer = {}
        assertEquals(EstadoAnexo.Recebido, a.repetir(x.id).estado)
        assertEquals("proposta ficticia", texto(a.processar(x.id)))
    }

    @Test fun removerDuranteALeituraNaoRessuscitaOItem() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val f = fonte("a.txt", "proposta ficticia")
        val x = a.selecionar(listOf(f)).single()
        f.aoLer = { a.remover(x.id) }
        assertEquals(EstadoAnexo.Removido, a.processar(x.id).estado)
        assertTrue(disco.arquivos.isEmpty())
        assertEquals(EstadoAnexo.Removido, a.repetir(x.id).estado)
    }

    @Test fun permissaoRevogadaAoAbrirOuDuranteALeitura() {
        val disco = Memoria()
        val a = atendimento(disco = disco)
        val x = a.ler(fonte("a.txt", "intacto"))
        val aoAbrir = Fonte("b.txt", "b".toByteArray(), falhaAoAbrir = SecurityException("revogada"))
        assertEquals(FalhaAnexo.PERMISSAO_REVOGADA, falha(a.ler(aoAbrir)))
        val noMeio = fonte("c.txt", "conteudo ficticio")
        noMeio.aoLer = { if (noMeio.leituras == 2) throw SecurityException("revogada") }
        val z = a.ler(noMeio)
        assertEquals(FalhaAnexo.PERMISSAO_REVOGADA, falha(z))
        assertEquals(setOf(x.caminho), disco.arquivos.keys)
        noMeio.aoLer = {}
        a.repetir(z.id)
        assertEquals("conteudo ficticio", texto(a.processar(z.id)))
    }

    @Test fun copiaDuplicadaSoERecusadaNoMesmoAtendimento() {
        val disco = Memoria()
        val a = atendimento("atendimento-a", disco)
        val b = atendimento("atendimento-b", disco)
        val x = a.ler(fonte("a.txt", "igual"))
        val copia = a.ler(fonte("outro-nome.txt", "igual"))
        assertEquals(FalhaAnexo.DUPLICADO, falha(copia))
        assertNull(copia.caminho)
        assertEquals("igual", texto(b.ler(fonte("a.txt", "igual"))))
        assertEquals(2, disco.arquivos.size)
        a.remover(x.id)
        assertEquals("igual", texto(a.ler(fonte("a.txt", "igual"))))
    }

    @Test fun espacoInsuficienteNaoDeixaCopiaParcial() {
        val disco = Memoria(capacidade = 6)
        val a = atendimento(disco = disco)
        val declarado = fonte("a.txt", "0123456789")
        assertEquals(FalhaAnexo.ESPACO_INSUFICIENTE, falha(a.ler(declarado)))
        assertEquals(0, declarado.aberturas)
        assertEquals(FalhaAnexo.ESPACO_INSUFICIENTE, falha(a.ler(Fonte("b.txt", "0123456789".toByteArray(), tamanho = null))))
        assertTrue(disco.arquivos.isEmpty())
        disco.capacidade = 1000
        disco.falhaNaEscrita = true
        assertEquals(FalhaAnexo.ARMAZENAMENTO, falha(a.ler(fonte("c.txt", "abc"))))
        assertTrue(disco.arquivos.isEmpty())
    }

    @Test fun envioExigeRevisaoEAutorizacaoParaODestino() {
        val a = atendimento()
        val x = a.ler(fonte("cliente-ficticio.txt", "taxa de 16% em 120 meses"))
        var chamadas = 0
        assertThrows(IllegalArgumentException::class.java) { a.enviar(listOf(x.id), "provedor-1") { chamadas++ } }
        a.autorizar(x, "provedor-1")
        assertThrows(IllegalArgumentException::class.java) { a.enviar(listOf(x.id), "provedor-2") { chamadas++ } }
        assertEquals(0, chamadas)
        val enviado = a.enviar(listOf(x.id), "provedor-1") { chamadas++; it }
        assertEquals(listOf("taxa de 16% em 120 meses"), enviado)
        assertThrows(IllegalArgumentException::class.java) { a.enviar(listOf(x.id), "provedor-1") { chamadas++ } }
        a.autorizar(x, "provedor-1")
        a.remover(x.id)
        assertThrows(IllegalArgumentException::class.java) { a.enviar(listOf(x.id), "provedor-1") { chamadas++ } }
        assertThrows(IllegalArgumentException::class.java) { a.autorizar(x, "provedor-1") }
        assertEquals(1, chamadas)
    }

    @Test fun codificacaoEVolumeDoTextoSaoControlados() {
        val a = atendimento()
        val latino = a.ler(Fonte("a.csv", "Consórcio;120".toByteArray(charset("windows-1252"))))
        assertEquals("Consórcio;120", texto(latino))
        val utf16 = a.ler(Fonte("b.txt", "000.000.000-00".toByteArray(Charsets.UTF_16LE)))
        assertEquals(FalhaAnexo.EXTRACAO, falha(utf16))
        val curto = atendimento(limites = pequenos.copy(textoMaximo = 5))
        assertEquals(FalhaAnexo.TEXTO_GRANDE, falha(curto.ler(fonte("c.txt", "x".repeat(10)))))
        assertEquals(FalhaAnexo.TEXTO_GRANDE, falha(curto.ler(fonte("d.txt", "y".repeat(30)))))
    }

    @Test fun tipoSemExtratorFicaDisponivelMasNaoSai() {
        val a = atendimento()
        val x = a.ler(fonte("a.pdf", "%PDF ficticio"))
        assertNull(texto(x))
        assertThrows(IllegalArgumentException::class.java) { a.autorizar(x, "provedor") }
    }

    @Test fun armazenamentoEmArquivosFicaDentroDaAreaPrivada() {
        val raiz = pasta.newFolder("privado")
        val disco = ArmazenamentoArquivos(raiz)
        val a = atendimento("../../fora", disco)
        val x = a.ler(fonte("../../nome.txt", "ficticio"))
        val copia = File(raiz, x.caminho!!)
        assertEquals("ficticio", copia.readText())
        assertTrue(copia.canonicalPath.startsWith(raiz.canonicalPath + File.separator))
        assertThrows(IllegalArgumentException::class.java) { disco.gravar("../fora.txt") }
        a.remover(x.id)
        assertFalse(copia.exists())
    }
}
