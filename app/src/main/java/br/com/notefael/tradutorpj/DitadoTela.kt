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
    permissaoConcedida: Boolean?
): BloqueioDitado? = when {
    !reconhecimentoLocal -> BloqueioDitado.SEM_RECONHECIMENTO
    !ptBr -> BloqueioDitado.SEM_IDIOMA
    permissaoConcedida == false -> BloqueioDitado.SEM_PERMISSAO
    else -> null
}

fun mensagemDitado(bloqueio: BloqueioDitado): String = when (bloqueio) {
    BloqueioDitado.SEM_RECONHECIMENTO ->
        "Este aparelho não faz ditado sem internet. Seu texto permanece aqui e você pode digitar."
    BloqueioDitado.SEM_IDIOMA ->
        "Falta o português do Brasil no ditado deste aparelho. Seu texto permanece aqui e você pode digitar."
    BloqueioDitado.SEM_PERMISSAO ->
        "O app está sem permissão para o microfone. Seu texto permanece aqui e você pode digitar."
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
    val ouvindo: Boolean = false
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
    FimCaptura.SILENCIO -> "Não ouvi nada. Seu texto permanece aqui. Tente de novo, ou pode digitar."
    FimCaptura.INTERRUPCAO -> "O ditado parou no meio. Seu texto permanece aqui e você pode digitar."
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
    val ambiguidades: List<Ambiguidade>
)

/**
 * Produto da conferência. Só a escolha ou edição manual ([manual]) prevalece. Sem ela, vale o que o
 * [pedido] atual diz, nunca um produto inferido de um pedido anterior.
 */
fun produtoDaConferencia(manual: String, pedido: String): String = manual.ifBlank { interpretarDitado(pedido).produto.orEmpty() }

/**
 * Ambiguidades de produto. Escolha manual resolve a pergunta do texto; sobra a divergência com ela.
 * A divergência só aparece na tela. Nada é trocado.
 */
fun ambiguidadesDeProduto(manual: String, pedido: String): List<Ambiguidade> {
    val d = interpretarDitado(pedido)
    val doTexto = if (manual.isBlank()) d.ambiguidades.filter { it.campo == CampoDitado.PRODUTO } else emptyList()
    val ditado = d.produto
    val divergencia = if (manual.isNotBlank() && ditado != null && ditado != manual) {
        listOf(
            Ambiguidade(
                CampoDitado.PRODUTO,
                ditado,
                "Produto escolhido: $manual. O pedido traz $ditado. Qual é o produto? Nada foi trocado."
            )
        )
    } else {
        emptyList()
    }
    return doTexto + divergencia
}

/**
 * Preenche só campo vazio. Prazo em anos, ou sem unidade, não entra em "prazo em meses".
 * O pedido original não é reescrito.
 * M41: produto já escolhido prevalece. Se o ditado trouxe outro, a divergência aparece e nada é trocado.
 * [produto] é só a escolha manual; o produto do texto entra por [produtoDaConferencia].
 */
fun completarComDitado(
    produto: String,
    valor: String,
    prazo: String,
    taxa: String,
    reserva: String,
    pedido: String
): PainelDitado {
    val d = interpretarDitado(pedido)
    return PainelDitado(
        produto = produtoDaConferencia(produto, pedido),
        valor = valor.ifBlank { d.valor?.let(::decimalPt).orEmpty() },
        prazo = prazo.ifBlank {
            if (d.unidadePrazo == Periodo.MES) d.prazo?.let(::decimalPt).orEmpty() else prazoAproximado(d)?.meses?.toString().orEmpty()
        },
        taxa = taxa.ifBlank { d.taxas.singleOrNull()?.let(::taxaPt).orEmpty() },
        reserva = reserva.ifBlank { d.reserva?.let(::decimalPt).orEmpty() },
        correcoes = d.correcoes,
        ambiguidades = ambiguidadesNaTela(d).filter { it.campo != CampoDitado.PRODUTO } +
            ambiguidadesDeProduto(produto, pedido)
    )
}

/** "Uns dois anos" como único prazo do pedido. */
private fun prazoAproximado(d: PedidoDitado): PrazoFalado? = prazosFalados(d.texto).lastOrNull { it.aproximado && it.meses == d.prazoMeses }

/** Anos explícitos e mais de uma taxa aparecem na tela. Só o prazo aproximado é convertido, à vista. */
fun ambiguidadesNaTela(d: PedidoDitado): List<Ambiguidade> {
    val extra = mutableListOf<Ambiguidade>()
    val aproximado = prazoAproximado(d)
    if (aproximado != null) {
        extra += Ambiguidade(CampoDitado.PRAZO, aproximado.trecho, "Entendi ${aproximado.meses} meses. Se não for isso, corrija o prazo.")
    } else if (d.unidadePrazo == Periodo.ANO && d.prazo != null && d.ambiguidades.none { it.campo == CampoDitado.PRAZO }) {
        extra += Ambiguidade(
            CampoDitado.PRAZO,
            decimalPt(d.prazo) + " anos",
            "Prazo dito em anos. Confirme o prazo em meses. Nada foi convertido."
        )
    }
    if (d.taxas.size > 1 && d.ambiguidades.none { it.campo == CampoDitado.TAXA }) {
        extra += Ambiguidade(
            CampoDitado.TAXA,
            d.taxas.joinToString(" / ") { decimalPt(it.percentual) + "%" },
            "Qual é a taxa?"
        )
    }
    return d.ambiguidades + extra
}

private fun decimalPt(v: BigDecimal): String = (if (v.signum() == 0) "0" else v.stripTrailingZeros().toPlainString()).replace('.', ',')

/** Taxa mensal e anual não podem sair iguais: o período vai junto. Sem período dito, fica só o percentual. */
private fun taxaPt(t: TaxaDitada): String = decimalPt(t.percentual) + "%" + when (t.periodo) {
    Periodo.MES -> " ao mês"
    Periodo.ANO -> " ao ano"
    null -> ""
}

/** Leitura da conferência. Abertura e edição do pedido usam esta mesma regra. */
fun leituraDaConferencia(manual: String, pedido: String): PainelDitado {
    val lidos = camposDe(pedido)
    // A reserva vem do ditado: a mesma regra que a separa da taxa.
    return completarComDitado(
        manual,
        lidos.valor.orEmpty(),
        lidos.prazo.orEmpty(),
        lidos.taxa.orEmpty(),
        "",
        pedido
    )
}

/** Campos da conferência que vêm do ditado. Reserva vazia mostra "2", como na abertura. */
data class CamposInferidos(
    val cliente: String = "",
    val valor: String = "",
    val prazo: String = "",
    val taxa: String = "",
    val reserva: String = ""
)

fun camposInferidos(painel: PainelDitado, cliente: String) = CamposInferidos(
    cliente = cliente,
    valor = painel.valor,
    prazo = painel.prazo,
    taxa = painel.taxa,
    reserva = painel.reserva.ifBlank { "2" }
)

/** Campos da conferência que o ditado preenche e que a pessoa pode editar à mão. */
enum class CampoConferido { CLIENTE, VALOR, PRAZO, TAXA, RESERVA }

/**
 * Marca campo editado à mão, inclusive limpo ou igual ao que o ditado inferiu. A marca não compara valores.
 * Fica até a próxima leitura do pedido: [conferir] zera a lista.
 */
fun marcarEditado(manuais: List<CampoConferido>, campo: CampoConferido): List<CampoConferido> = if (campo in manuais) manuais else manuais + campo

/**
 * Edição da transcrição. Campo marcado em [manuais] fica com o valor [mostrado], mesmo vazio ou igual ao
 * inferido antes. Os demais recebem a leitura nova [depois], inclusive vazia: nada do pedido anterior sobra.
 * A taxa leva o período ("ao mês"/"ao ano") junto, vindo de [depois] ou de [mostrado] quando marcada.
 */
fun trocarInferidos(
    mostrado: CamposInferidos,
    manuais: List<CampoConferido>,
    depois: CamposInferidos
): CamposInferidos {
    fun campo(c: CampoConferido, m: String, d: String) = if (c in manuais) m else d
    return CamposInferidos(
        cliente = campo(CampoConferido.CLIENTE, mostrado.cliente, depois.cliente),
        valor = campo(CampoConferido.VALOR, mostrado.valor, depois.valor),
        prazo = campo(CampoConferido.PRAZO, mostrado.prazo, depois.prazo),
        taxa = campo(CampoConferido.TAXA, mostrado.taxa, depois.taxa),
        reserva = campo(CampoConferido.RESERVA, mostrado.reserva, depois.reserva)
    )
}
