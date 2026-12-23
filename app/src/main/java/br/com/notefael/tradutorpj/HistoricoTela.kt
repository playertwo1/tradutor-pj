package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId

data class LinhaHistorico(
    val id: String,
    val numero: Int,
    val data: String,
    val motivo: String,
    val aprovada: Boolean,
    val atual: Boolean
)

data class ValorAlterado(val campo: String, val antes: String, val depois: String)

data class RevisaoVista(
    val numero: Int,
    val texto: String,
    val valores: List<String>,
    val atualNumero: Int,
    val aprovada: Boolean,
    val id: String = "",
    val atual: Boolean = numero == atualNumero
)

private val fuso = ZoneId.of("America/Sao_Paulo")

fun rotuloData(millis: Long?): String {
    if (millis == null || millis <= 0L) return "Sem data"
    val z = Instant.ofEpochMilli(millis).atZone(fuso)
    return "%02d/%02d/%04d".format(z.dayOfMonth, z.monthValue, z.year)
}

/** Motivo visível: o que mudou em relação à revisão de origem. A primeira não tem origem. */
fun motivoEntre(anterior: Conteudo?, atual: Conteudo): String {
    if (anterior == null) return "Versão inicial"
    val partes = mutableListOf<String>()
    if (anterior.texto != atual.texto) partes += "texto"
    if (anterior.premissas != atual.premissas) partes += "premissas"
    val chaves = (anterior.valores.keys + atual.valores.keys).filter { anterior.valores[it] != atual.valores[it] }.sorted()
    if (chaves.isNotEmpty()) partes += "valores (" + chaves.joinToString(", ") + ")"
    if (anterior.cenarios != atual.cenarios) partes += "cenários"
    return if (partes.isEmpty()) "Sem alteração de conteúdo" else "Mudou " + partes.joinToString("; ")
}

fun linhasDoHistorico(revisoes: List<Revisao>, datas: Map<String, Long>, aprovadaId: String?): List<LinhaHistorico> {
    val ordenadas = revisoes.sortedBy { it.numero }
    val porId = ordenadas.associateBy { it.id }
    val ultima = ordenadas.lastOrNull()?.id
    return ordenadas.mapIndexed { i, r ->
        val origem = r.origemId?.let { porId[it] }
        val anterior = origem?.conteudo ?: ordenadas.getOrNull(i - 1)?.conteudo
        val motivo = if (origem != null && origem.conteudo == r.conteudo) {
            "Restaurada da revisão ${origem.numero}"
        } else {
            motivoEntre(anterior, r.conteudo)
        }
        LinhaHistorico(r.id, r.numero, rotuloData(datas[r.id]), motivo, r.id == aprovadaId, r.id == ultima)
    }
}

/** Só os controles e taxas. Texto e premissas ficam de fora desta comparação. */
fun valoresAlterados(mudancas: List<Mudanca>): List<ValorAlterado> = mudancas.filter { it.campo.startsWith("valor:") }.map { ValorAlterado(it.campo.removePrefix("valor:"), numeroLegivel(it.antes), numeroLegivel(it.depois)) }

/** "200000.0" vira "200.000"; o que não é número fica como está. */
private fun numeroLegivel(bruto: String): String = bruto.toBigDecimalOrNull()?.let { java.text.DecimalFormat("#,##0.######", java.text.DecimalFormatSymbols(java.util.Locale.forLanguageTag("pt-BR"))).format(it) } ?: bruto

/** Lê a revisão pedida e confere que a última válida do repositório não mudou. */
fun vistaReaberta(historico: Historico, id: String): RevisaoVista {
    val atual = historico.ultimaValida()
    val vista = historico.reabrir(id)
    check(historico.ultimaValida() == atual) { "Reabrir não pode substituir a revisão atual" }
    return RevisaoVista(
        vista.numero,
        vista.conteudo.texto,
        vista.conteudo.valores.toSortedMap().map { "${it.key}: ${it.value}" },
        atual.numero,
        historico.aprovada()?.id == vista.id,
        id = vista.id,
        atual = vista.id == atual.id
    )
}

@Composable
fun HistoricoPainel(
    linhas: List<LinhaHistorico>?,
    escolhas: List<String>,
    diferencas: List<ValorAlterado>?,
    vista: RevisaoVista?,
    corRascunho: Color,
    aoFechar: () -> Unit,
    aoEscolher: (String) -> Unit,
    aoReabrir: (String) -> Unit,
    aoRestaurar: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TituloSecao("Histórico de revisões")
        Text("Reabrir mostra a revisão e mantém a atual. Só a aprovada pode ser apresentada.")
        TextButton(aoFechar, Modifier.heightIn(min = 48.dp)) { Text("Fechar histórico") }
        when {
            linhas == null -> Text("Carregando histórico…")
            linhas.isEmpty() -> Text("Nenhuma revisão neste atendimento.")
            else -> linhas.forEach { linha ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Revisão ${linha.numero} · ${linha.data}", fontWeight = FontWeight.Bold)
                        Text(linha.motivo)
                        Text(
                            (if (linha.aprovada) "Aprovada" else "Rascunho") + if (linha.atual) " · Atual" else "",
                            color = if (linha.aprovada) MaterialTheme.colorScheme.primary else corRascunho
                        )
                        TextButton({ aoEscolher(linha.id) }, Modifier.heightIn(min = 48.dp)) {
                            Text(if (linha.id in escolhas) "Na comparação" else "Comparar")
                        }
                        TextButton({ aoReabrir(linha.id) }, Modifier.heightIn(min = 48.dp)) { Text("Reabrir") }
                    }
                }
            }
        }
        if (escolhas.size == 2) {
            Text("Valores que mudaram", fontWeight = FontWeight.Bold)
            when {
                diferencas == null -> Text("Comparando…")
                diferencas.isEmpty() -> Text("Nenhum valor mudou.")
                else -> diferencas.forEach { Text("${it.campo}: ${it.antes} → ${it.depois}") }
            }
        } else if ((linhas?.size ?: 0) > 1) {
            Text("Escolha duas revisões para comparar os valores.")
        }
        vista?.let {
            Text("Revisão ${it.numero} reaberta", fontWeight = FontWeight.Bold)
            Text(if (it.aprovada) "Aprovada" else "Rascunho", color = if (it.aprovada) MaterialTheme.colorScheme.primary else corRascunho)
            Text(it.texto)
            it.valores.forEach { valor -> Text(valor) }
            Text("A revisão ${it.atualNumero} continua sendo a atual. Nada foi substituído.")
            if (!it.atual && aoRestaurar != null && it.id.isNotBlank()) {
                Text(
                    "Restaurar cria um novo rascunho para revisão e preserva a revisão atual e a versão aprovada.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Botao("Restaurar como novo rascunho") { aoRestaurar(it.id) }
            }
        }
    }
}
