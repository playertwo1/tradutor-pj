package br.com.notefael.tradutorpj

import java.math.BigDecimal

/**
 * Parte de tela do ditado (M15.1 e M15.2) e o preenchimento da conferência.
 * Funções puras: o aparelho só entrega os fatos (permissão, idiomas, erros).
 */

enum class BloqueioDitado { SEM_RECONHECIMENTO, SEM_IDIOMA, SEM_PERMISSAO }

enum class FimCaptura { PARAR, CANCELAR, SILENCIO, INTERRUPCAO, PAUSA }

/** [permissaoConcedida] nula: ainda não perguntamos. Reconhecimento e pt-BR vêm antes. */
fun bloqueioParaGravar(
    reconhecimentoLocal: Boolean,
    ptBr: Boolean,
    permissaoConcedida: Boolean?,
): BloqueioDitado? = when {
    !reconhecimentoLocal -> BloqueioDitado.SEM_RECONHECIMENTO
    !ptBr -> BloqueioDitado.SEM_IDIOMA
    permissaoConcedida == false -> BloqueioDitado.SEM_PERMISSAO
    else -> null
}

fun mensagemDitado(bloqueio: BloqueioDitado): String = when (bloqueio) {
    BloqueioDitado.SEM_RECONHECIMENTO ->
        "Ditado local indisponível neste aparelho. Seu pedido permanece e você pode digitar."
    BloqueioDitado.SEM_IDIOMA ->
        "Reconhecimento local em português do Brasil indisponível. Seu pedido permanece e você pode digitar."
    BloqueioDitado.SEM_PERMISSAO ->
        "Permissão do microfone negada. Seu pedido permanece e você pode digitar."
}

/** Tag BCP-47 instalada no aparelho. Só pt-BR (e variantes) conta. */
fun ptBrInstalado(idiomas: Collection<String>): Boolean = idiomas.any { tag ->
    val t = tag.trim().replace('_', '-').lowercase()
    t == "pt-br" || t.startsWith("pt-br-")
}

fun telaOuveDitado(tela: String) = tela == "Início" || tela == "Novo explicador"

/**
 * [atual] é o texto já confirmado. [parcial] é a hipótese desta fala.
 * [final] não vazio substitui o parcial. As duas não se somam.
 */
fun mesclarTranscricao(atual: String, parcial: String, `final`: String): String {
    val ditado = (if (`final`.isNotBlank()) `final` else parcial).trim()
    if (ditado.isEmpty()) return atual
    if (atual.isEmpty()) return ditado
    if (atual.endsWith(ditado)) return atual
    val cola = if (atual.last().isWhitespace()) "" else " "
    return atual + cola + ditado
}

/**
 * [base] é o pedido antes desta fala. [edicao] trava a hipótese para o parcial seguinte não duplicar.
 */
data class SessaoDitado(
    val base: String = "",
    val parcial: String = "",
    val conclusao: String = "",
    val edicao: String? = null,
    val ouvindo: Boolean = false,
) {
    val texto: String get() = edicao ?: mesclarTranscricao(base, parcial, conclusao)
}

fun iniciarCaptura(pedido: String) = SessaoDitado(base = pedido, ouvindo = true)

fun aplicarParcial(s: SessaoDitado, parcial: String): SessaoDitado {
    if (!s.ouvindo || s.edicao != null) return s
    val texto = parcial.trim()
    if (texto.isEmpty()) return s
    return s.copy(parcial = texto)
}

fun aplicarFinal(s: SessaoDitado, finalTexto: String): SessaoDitado {
    if (!s.ouvindo) return s
    if (s.edicao != null) return s.copy(ouvindo = false)
    val conclusao = finalTexto.trim().ifBlank { s.parcial }
    return s.copy(parcial = "", conclusao = conclusao, ouvindo = false)
}

/** Edição durante a captura trava esta fala. O texto digitado passa a ser o pedido. */
fun editarCaptura(s: SessaoDitado, texto: String): SessaoDitado {
    if (!s.ouvindo) return SessaoDitado(base = texto)
    if (texto == s.texto) return s
    return s.copy(edicao = texto, parcial = "", conclusao = "")
}

/** Parar, silêncio, interrupção e pausa mantêm o que estava na tela. Cancelar descarta só a fala. */
fun encerrarCaptura(s: SessaoDitado, fim: FimCaptura): SessaoDitado = when (fim) {
    FimCaptura.CANCELAR -> SessaoDitado(base = s.edicao ?: s.base)
    else -> SessaoDitado(base = s.texto)
}

fun avisoDeFim(fim: FimCaptura): String? = when (fim) {
    FimCaptura.SILENCIO -> "Não ouvi fala. Seu pedido permanece e você pode digitar."
    FimCaptura.INTERRUPCAO -> "Ditado interrompido. Seu pedido permanece e você pode digitar."
    else -> null
}

/**
 * Códigos de [android.speech.SpeechRecognizer]: 5 é o cancelamento nosso, 6 e 7 são silêncio.
 * Qualquer outro erro encerra e preserva o pedido.
 */
fun fimPorErro(codigo: Int): FimCaptura? = when (codigo) {
    6, 7 -> FimCaptura.SILENCIO
    5 -> null
    else -> FimCaptura.INTERRUPCAO
}

data class PainelDitado(
    val produto: String,
    val valor: String,
    val prazo: String,
    val taxa: String,
    val reserva: String,
    val correcoes: List<CorrecaoDitado>,
    val ambiguidades: List<Ambiguidade>,
)

/**
 * Preenche só campo vazio. Prazo em anos, ou sem unidade, não entra em "prazo em meses".
 * O pedido original não é reescrito.
 */
fun completarComDitado(
    produto: String,
    valor: String,
    prazo: String,
    taxa: String,
    reserva: String,
    pedido: String,
): PainelDitado {
    val d = interpretarDitado(pedido)
    return PainelDitado(
        produto = produto.ifBlank { d.produto.orEmpty() },
        valor = valor.ifBlank { d.valor?.let(::decimalPt).orEmpty() },
        prazo = prazo.ifBlank { if (d.unidadePrazo == Periodo.MES) d.prazo?.let(::decimalPt).orEmpty() else "" },
        taxa = taxa.ifBlank { d.taxas.singleOrNull()?.let { decimalPt(it.percentual) + "%" }.orEmpty() },
        reserva = reserva.ifBlank { d.reserva?.let(::decimalPt).orEmpty() },
        correcoes = d.correcoes,
        ambiguidades = ambiguidadesNaTela(d),
    )
}

/** Anos explícitos e mais de uma taxa aparecem na tela. Nada disso vira número sozinho. */
fun ambiguidadesNaTela(d: PedidoDitado): List<Ambiguidade> {
    val extra = mutableListOf<Ambiguidade>()
    if (d.unidadePrazo == Periodo.ANO && d.prazo != null && d.ambiguidades.none { it.campo == CampoDitado.PRAZO }) {
        extra += Ambiguidade(
            CampoDitado.PRAZO,
            decimalPt(d.prazo) + " anos",
            "Prazo dito em anos. Confirme o prazo em meses. Nada foi convertido.",
        )
    }
    if (d.taxas.size > 1 && d.ambiguidades.none { it.campo == CampoDitado.TAXA }) {
        extra += Ambiguidade(
            CampoDitado.TAXA,
            d.taxas.joinToString(" / ") { decimalPt(it.percentual) + "%" },
            "Qual é a taxa?",
        )
    }
    return d.ambiguidades + extra
}

private fun decimalPt(v: BigDecimal): String =
    (if (v.signum() == 0) "0" else v.stripTrailingZeros().toPlainString()).replace('.', ',')
