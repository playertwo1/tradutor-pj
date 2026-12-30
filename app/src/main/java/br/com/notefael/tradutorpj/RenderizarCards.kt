package br.com.notefael.tradutorpj

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * M45 · Renderização na central. Usa o motor de CardsExport (montarCards, montarImagemUnica,
 * verificarCards, pngDoCard); não desenha layout novo. Fonte ausente, rodapé cortado ou imagem
 * incompleta lançam erro e impedem o envio.
 */

/** Cards prontos para gravar. `unica` troca a série pela imagem vertical única (M45.1). */
fun cardsDoCentral(f: Ficha, indice: Int?, unica: Boolean): List<CardExplicador> {
    val medida = medidaAndroid()
    val cards = if (unica) listOf(montarImagemUnica(f, medida, indice)) else montarCards(f, medida, indice)
    verificarCards(cards, medida)
    return cards
}

class PreviaImagens(val linhas: List<String>, val miniatura: ImageBitmap)

/** Prévia do primeiro card e a ordem da série. Gera fora da main; o erro aparece como bloqueio. */
@Composable
fun PreviaDeImagens(
    f: Ficha,
    indice: Int?,
    unica: Boolean,
    emSegundoPlano: CoroutineDispatcher = Dispatchers.IO
) {
    val previa by produceState<Result<PreviaImagens>?>(null, f.id, f.dados, indice, unica, emSegundoPlano) {
        value = withContext(emSegundoPlano) {
            runCatching {
                val cards = cardsDoCentral(f, indice, unica)
                val bytes = pngDoCard(cards.first())
                val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Imagem não pôde ser lida." }
                PreviaImagens(
                    cards.map { "Card ${it.sequencia} · ${it.secao}" },
                    bitmap.asImageBitmap()
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val resultado = previa
        if (resultado == null) {
            Text("Gerando prévia…", style = MaterialTheme.typography.bodyMedium)
        } else {
            resultado.fold(
                onSuccess = { p ->
                    Image(
                        bitmap = p.miniatura,
                        contentDescription = "Prévia do primeiro card",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        contentScale = ContentScale.Fit
                    )
                    p.linhas.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                },
                onFailure = { Text("Bloqueado: ${it.message ?: "imagem incompleta"}", color = MaterialTheme.colorScheme.error) }
            )
        }
    }
}
