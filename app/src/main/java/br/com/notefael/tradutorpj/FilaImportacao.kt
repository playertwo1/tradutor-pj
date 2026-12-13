package br.com.notefael.tradutorpj

/**
 * Fila da importação. Ela só existe enquanto o usuário revisa esses itens.
 * Terminar ou cancelar a importação, e abrir outra ficha, esvaziam a fila.
 */
sealed class PassoFila {
    data class Importou(val ids: List<String>) : PassoFila()
    data object TerminouOuCancelou : PassoFila()
    data class AbriuFicha(val id: String) : PassoFila()
    data object Aprovou : PassoFila()
}

fun filaApos(ids: List<String>, passo: PassoFila): List<String> = when (passo) {
    is PassoFila.Importou -> passo.ids
    PassoFila.TerminouOuCancelou -> emptyList()
    is PassoFila.AbriuFicha -> if (passo.id.isNotEmpty() && passo.id == ids.firstOrNull()) ids else emptyList()
    PassoFila.Aprovou -> ids.drop(1)
}
