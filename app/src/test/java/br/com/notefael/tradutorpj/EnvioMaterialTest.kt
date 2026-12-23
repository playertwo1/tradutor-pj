package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dados fictícios; transporte falso, sem rede. */
class EnvioMaterialTest {
    private class TransporteFalso : TransporteEnvio {
        val recebidos = mutableListOf<Pair<String, String>>()
        override fun transmitir(destino: String, conteudo: String) {
            recebidos += destino to conteudo
        }
    }

    private val transporte = TransporteFalso()

    private fun item(vararg trechos: String, id: String = "a1") = ItemEnvio(id, "atendimento-1", TipoAnexo.TEXTO, trechos.toList())

    private fun anexo(nome: String, texto: String, tipo: TipoAnexo = TipoAnexo.TEXTO) = Anexo(
        "x1",
        "atendimento-1",
        nome,
        null,
        tipo,
        OrigemAnexo.ARQUIVOS,
        10,
        EstadoAnexo.PreviaPronta(texto)
    )

    private fun causas(vararg itens: ItemEnvio) = previaDeEnvio(itens.toList()).impedimentos.map { it.causa }

    private fun naoEnvia(itens: List<ItemEnvio>) {
        assertThrows(IllegalArgumentException::class.java) { enviarMaterial(itens, "gemini", transporte) }
        assertTrue(transporte.recebidos.isEmpty())
    }

    @Test fun previaTemSoOsTrechosETransporteRecebeExatamenteEla() {
        val origem = anexo("balanco-ficticio.txt", "linha interna\nTaxa de 1,5% ao mês\noutra linha\nPrazo de 60 meses")
        val itens = listOf(
            itemDeAnexo(origem, setOf(4, 2), mapOf(MetadadoEnvio.DATA_DE_REFERENCIA to "10/12/2026")),
            ItemEnvio(
                "t1",
                null,
                TipoAnexo.PDF,
                tabelas = listOf(TabelaEnvio(listOf("Parcela", "Valor"), listOf(listOf("1", "R$ 1.500,00"), listOf("2", "R$ 1.480,00"))))
            )
        )
        val previa = previaDeEnvio(itens)
        assertEquals(
            "Material 1 (texto; data de referência: 10/12/2026)\nTaxa de 1,5% ao mês\nPrazo de 60 meses\n\n" +
                "Material 2 (PDF)\n| Parcela | Valor |\n| 1 | R$ 1.500,00 |\n| 2 | R$ 1.480,00 |",
            previa.conteudo
        )
        enviarMaterial(itens, "gemini", transporte)
        assertEquals(listOf("gemini" to previa.conteudo), transporte.recebidos.toList())
        assertFalse(transporte.recebidos.single().second.contains("linha interna"))
    }

    @Test fun ocrDuvidosoBloqueia() {
        val foto = item("Saldo 100").copy(tipo = TipoAnexo.IMAGEM)
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(foto))
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(foto.copy(confiancaOcr = 0.79)))
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(foto.copy(confiancaOcr = Double.NaN)))
        assertEquals(listOf(BloqueioEnvio.OCR_DUVIDOSO), causas(item("Saldo 100").copy(confiancaOcr = 0.5)))
        assertTrue(causas(foto.copy(confiancaOcr = CONFIANCA_MINIMA_OCR)).isEmpty())
    }

    @Test fun restricaoDeUsoNuncaSai() {
        val proibido = item("texto qualquer").copy(usoProibido = true)
        assertEquals(listOf(BloqueioEnvio.USO_PROIBIDO), causas(proibido))
        naoEnvia(listOf(proibido))
    }

    @Test fun materialDaBaseSegueSemEtapaDeAutorizacao() {
        val material = Material(
            "m1",
            "atendimento-1",
            "Tabela fictícia",
            "Coleção",
            "Origem",
            "Tarifa de R$ 10,00",
            null,
            false
        )
        val trechos = BaseConhecimento(porAtendimento = mapOf("atendimento-1" to listOf(material)))
            .consultar(SessaoConhecimento("atendimento-1"), "tarifa").trechos
        enviarMaterial(listOf(itemDeMaterial(material, trechos)), "gemini", transporte)
        assertEquals(listOf("gemini" to "Material 1 (texto)\nTarifa de R$ 10,00"), transporte.recebidos.toList())
    }

    @Test fun listaVaziaNaoSai() {
        assertEquals(listOf(BloqueioEnvio.SEM_CONTEUDO), causas())
        naoEnvia(emptyList())
    }
}
