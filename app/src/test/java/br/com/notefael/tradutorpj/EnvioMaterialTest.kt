package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dados fictícios; transporte falso, sem rede. */
class EnvioMaterialTest {
    private val cpf = "123.456.789-09"

    private class TransporteFalso : TransporteEnvio {
        val recebidos = mutableListOf<Pair<String, String>>()
        override fun transmitir(destino: String, conteudo: String) {
            recebidos += destino to conteudo
        }
    }

    private val envio = EnvioAtendimento("atendimento-1")
    private val transporte = TransporteFalso()

    private fun item(vararg trechos: String, id: String = "a1") =
        ItemEnvio(id, "atendimento-1", TipoAnexo.TEXTO, trechos.toList(), nomeOriginal = "Contrato Padaria Fictícia.txt")

    private fun anexo(nome: String, texto: String, tipo: TipoAnexo = TipoAnexo.TEXTO) = Anexo(
        "x1", "atendimento-1", nome, null, tipo, OrigemAnexo.ARQUIVOS, 10, EstadoAnexo.PreviaPronta(texto)
    )

    private fun causas(vararg itens: ItemEnvio) =
        envio.previa(itens.toList(), "gemini", "r1").impedimentos.map { it.causa }

    private fun naoEnvia(itens: List<ItemEnvio>, destino: String = "gemini", revisao: String = "r1") {
        assertThrows(IllegalArgumentException::class.java) { envio.enviar(itens, destino, revisao, transporte) }
        assertTrue(transporte.recebidos.isEmpty())
    }

    @Test fun previaTemSoOsTrechosETransporteRecebeExatamenteEla() {
        val origem = anexo("balanco-ficticio.txt", "linha interna\nTaxa de 1,5% ao mês\noutra linha\nPrazo de 60 meses")
        val itens = listOf(
            itemDeAnexo(origem, setOf(4, 2), mapOf(MetadadoEnvio.DATA_DE_REFERENCIA to "10/12/2026")),
            ItemEnvio(
                "t1", null, TipoAnexo.PDF,
                tabelas = listOf(TabelaEnvio(listOf("Parcela", "Valor"), listOf(listOf("1", "R$ 1.500,00"), listOf("2", "R$ 1.480,00"))))
            )
        )
        val previa = envio.previa(itens, "gemini", "r1")
        assertEquals(
            "Material 1 (texto; data de referência: 10/12/2026)\nTaxa de 1,5% ao mês\nPrazo de 60 meses\n\n" +
                "Material 2 (PDF)\n| Parcela | Valor |\n| 1 | R$ 1.500,00 |\n| 2 | R$ 1.480,00 |",
            previa.conteudo
        )
        envio.autorizar(previa)
        envio.enviar(itens, "gemini", "r1", transporte)
        assertEquals(listOf("gemini" to previa.conteudo), transporte.recebidos.toList())
        assertFalse(transporte.recebidos.single().second.contains("balanco-ficticio"))
        assertFalse(transporte.recebidos.single().second.contains("linha interna"))
    }

    @Test fun nomeDeArquivoNaoSai() {
        val itens = listOf(
            item("Cliente Padaria Fictícia, CPF $cpf, parcela de R$ 2.000,00", "Ver contrato padaria fictícia.txt, anexo")
                .copy(metadados = mapOf(MetadadoEnvio.PAGINAS to "CNPJ 11.222.333/0001-81"))
        )
        val previa = envio.previa(itens, "gemini", "r1")
        assertTrue(previa.podeAutorizar)
        envio.autorizar(previa)
        envio.enviar(itens, "gemini", "r1", transporte)
        val saiu = transporte.recebidos.single().second
        assertFalse(saiu.contains(".txt"))
        assertTrue(saiu.contains("Padaria Fictícia"))
        assertTrue(saiu.contains("R$ 2.000,00"))
    }

    @Test fun ocrDuvidosoBloqueia() {
        val foto = item("Saldo 100").copy(tipo = TipoAnexo.IMAGEM)
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(foto))
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(foto.copy(confiancaOcr = 0.79)))
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(foto.copy(confiancaOcr = Double.NaN)))
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(item("Saldo 100").copy(confiancaOcr = 0.5)))
        assertTrue(causas(foto.copy(confiancaOcr = CONFIANCA_MINIMA_OCR)).isEmpty())
    }

    @Test fun confidencialExigePermissaoERestricaoDeUsoNuncaSai() {
        val segredo = item("Margem interna de 2%").copy(confidencial = true)
        assertEquals(listOf(BloqueioEnvio.CONFIDENCIAL_SEM_PERMISSAO), causas(segredo))
        naoEnvia(listOf(segredo))
        assertTrue(causas(segredo.copy(permitido = true)).isEmpty())
        val proibido = item("texto já anonimizado").copy(usoProibido = true, permitido = true)
        assertEquals(listOf(BloqueioEnvio.USO_PROIBIDO), causas(proibido))
    }

    @Test fun materialRestritoDaBaseExigePermissaoENaoLevaTitulo() {
        val material = Material(
            "m1", "atendimento-1", "Tabela interna fictícia", "Coleção", "Origem", "Tarifa de R$ 10,00", null, false
        )
        val trechos = BaseConhecimento(porAtendimento = mapOf("atendimento-1" to listOf(material)))
            .consultar(SessaoConhecimento("atendimento-1"), "tarifa").trechos
        assertEquals(listOf(BloqueioEnvio.CONFIDENCIAL_SEM_PERMISSAO), causas(itemDeMaterial(material, trechos)))
        val previa = envio.previa(listOf(itemDeMaterial(material, trechos, permitido = true)), "gemini", "r1")
        assertEquals("Material 1 (texto)\nTarifa de R$ 10,00", previa.conteudo)
    }

    @Test fun mudancaDeConjuntoRevisaoProvedorOuConteudoInvalida() {
        val itens = listOf(item("Taxa 1%"))
        fun autorizar() = envio.autorizar(envio.previa(itens, "gemini", "r1"))

        autorizar(); naoEnvia(itens + item("Prazo 12", id = "a2"))
        autorizar(); naoEnvia(itens, destino = "chatgpt")
        autorizar(); naoEnvia(itens, revisao = "r2")
        autorizar(); naoEnvia(listOf(item("Taxa 2%")))
        autorizar(); naoEnvia(listOf(item("Taxa 1%", id = "outro")))
        // A tentativa recusada consumiu a autorização.
        naoEnvia(itens)
    }

    @Test fun autorizacaoValeUmaVezERecusaNaoAfetaOLocal() {
        val origem = anexo("nota.txt", "Taxa 1%")
        val itens = listOf(itemDeAnexo(origem, setOf(1)))
        envio.autorizar(envio.previa(itens, "gemini", "r1"))
        envio.recusar()
        naoEnvia(itens)
        // Local segue disponível: nova prévia e o anexo intactos.
        assertEquals("Material 1 (texto)\nTaxa 1%", envio.previa(itens, "gemini", "r1").conteudo)
        assertTrue(origem.estado is EstadoAnexo.PreviaPronta)

        envio.autorizar(envio.previa(itens, "gemini", "r1"))
        envio.enviar(itens, "gemini", "r1", transporte)
        assertThrows(IllegalArgumentException::class.java) { envio.enviar(itens, "gemini", "r1", transporte) }
        assertEquals(1, transporte.recebidos.size)
    }

    @Test fun outroAtendimentoEListaVaziaRecusados() {
        assertThrows(IllegalArgumentException::class.java) { causas(item("x").copy(atendimentoId = "atendimento-2")) }
        assertEquals(listOf(BloqueioEnvio.SEM_CONTEUDO), causas())
    }
}
