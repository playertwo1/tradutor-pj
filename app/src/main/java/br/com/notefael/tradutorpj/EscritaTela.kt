package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File

/** M65 · Aviso da aba Revisão. Sem [aoReescrever] (fila de importação), só mostra os trechos. */
@Composable
fun AvisoDeEscrita(apontamentos: List<ApontamentoEscrita>, cor: Color, aoReescrever: (() -> Unit)?) {
    if (apontamentos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Este texto está com cara de IA", color = cor, fontWeight = FontWeight.Bold)
        apontamentos.forEach { Text("${it.campo}: “${it.trecho}”\nMotivo: ${it.motivos.joinToString()}") }
        Text("Você pode aprovar assim mesmo.")
        if (aoReescrever != null) {
            TextButton(aoReescrever, Modifier.heightIn(min = 48.dp)) { Text("Reescrever só o texto") }
        }
    }
}

/** M66 · Campo dos Ajustes. Grava a cada mudança, então o próximo pedido já usa o que está na tela. */
@Composable
fun MeuJeitoDeEscrever(pasta: File) {
    var jeito by remember { mutableStateOf(lerMeuJeito(pasta)) }
    fun guardar(novo: MeuJeito) {
        jeito = novo
        gravarMeuJeito(pasta, novo)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Meu jeito de escrever")
        Campo("Dois ou três parágrafos seus", jeito.amostra, true, apoio = "${jeito.amostra.length} / $MAXIMO_AMOSTRA") {
            val texto = it.take(MAXIMO_AMOSTRA)
            guardar(MeuJeito(texto, jeito.ligado && texto.isNotEmpty()))
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(jeito.ligado, enabled = jeito.amostra.isNotBlank(), role = Role.Checkbox) { guardar(jeito.copy(ligado = it)) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Usar nos próximos pedidos")
            Checkbox(jeito.ligado, null, enabled = jeito.amostra.isNotBlank())
        }
        Text("Ligado, esta amostra é enviada ao ChatGPT ou ao Gemini junto com o pedido. Ela fica só neste aparelho e fora do backup.")
        if (jeito.amostra.isNotEmpty()) {
            TextButton({ guardar(MeuJeito()) }, Modifier.heightIn(min = 48.dp)) { Text("Apagar amostra") }
        }
    }
}
