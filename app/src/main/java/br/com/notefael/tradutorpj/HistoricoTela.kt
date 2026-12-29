package br.com.notefael.tradutorpj

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** Rótulo do botão de restauração conforme o estado de gravação em andamento. */
fun rotuloRestaurarRevisao(restaurando: Boolean): String = if (restaurando) "Restaurando…" else "Restaurar como novo rascunho"

/** Alterna uma revisão na seleção de comparação mantendo no máximo duas revisões selecionadas. */
fun alternarEscolhaHistorico(escolhas: List<String>, id: String): List<String> = when {
    id in escolhas -> escolhas - id
    escolhas.size < 2 -> escolhas + id
    else -> listOf(escolhas.last(), id)
}

/** Título do cartão fixo de comparação com os números das revisões selecionadas quando disponíveis. */
fun tituloComparacaoHistorico(linhas: List<LinhaHistorico>?, escolhas: List<String>): String {
    if (escolhas.size != 2 || linhas == null) return "Valores que mudaram"
    val porId = linhas.associateBy { it.id }
    val numeros = escolhas.mapNotNull { porId[it]?.numero }.sorted()
    return if (numeros.size == 2) {
        "Valores que mudaram (Rev. ${numeros[0]} para Rev. ${numeros[1]})"
    } else {
        "Valores que mudaram"
    }
}

private fun correspondeVista(linha: LinhaHistorico, vista: RevisaoVista): Boolean = if (vista.id.isNotBlank()) linha.id == vista.id else linha.numero == vista.numero

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaHistoricoRevisoes(
    linhas: List<LinhaHistorico>?,
    escolhas: List<String>,
    diferencas: List<ValorAlterado>?,
    vista: RevisaoVista?,
    corRascunho: Color,
    aoFechar: () -> Unit,
    aoEscolher: (String) -> Unit,
    aoReabrir: (String) -> Unit,
    aoRestaurar: ((String) -> Unit)? = null,
    restaurando: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = aoFechar,
        sheetState = sheetState
    ) {
        HistoricoPainel(
            linhas = linhas,
            escolhas = escolhas,
            diferencas = diferencas,
            vista = vista,
            corRascunho = corRascunho,
            aoFechar = aoFechar,
            aoEscolher = aoEscolher,
            aoReabrir = aoReabrir,
            aoRestaurar = aoRestaurar,
            restaurando = restaurando,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 16.dp)
        )
    }
}

@Composable
private fun DetalhesRevisaoReaberta(
    vista: RevisaoVista,
    corRascunho: Color,
    aoRestaurar: ((String) -> Unit)?,
    restaurando: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Revisão ${vista.numero} reaberta",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                if (vista.aprovada) "Aprovada" else "Rascunho",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (vista.aprovada) MaterialTheme.colorScheme.primary else corRascunho
            )
        }
        if (vista.texto.isNotBlank()) {
            Text(vista.texto, style = MaterialTheme.typography.bodyMedium)
        }
        if (vista.valores.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                vista.valores.forEach { valor ->
                    Text(
                        valor,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            "A revisão ${vista.atualNumero} continua sendo a atual. Nada foi substituído.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!vista.atual && aoRestaurar != null && vista.id.isNotBlank()) {
            Text(
                "Restaurar cria um novo rascunho para revisão e preserva a revisão atual e a versão aprovada.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Botao(rotuloRestaurarRevisao(restaurando), enabled = !restaurando) { aoRestaurar(vista.id) }
        }
    }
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
    modifier: Modifier = Modifier,
    restaurando: Boolean = false
) {
    val ordenadas = linhas?.sortedByDescending { it.numero }
    val vistaNaLista = vista != null && ordenadas?.any { correspondeVista(it, vista) } == true

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Histórico de revisões",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                TextButton(
                    onClick = aoFechar,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Fechar histórico") }
            }
            Text(
                "Reabrir mostra a revisão e mantém a atual. Só a aprovada pode ser apresentada.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (escolhas.size == 2) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tituloComparacaoHistorico(linhas, escolhas),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    when {
                        diferencas == null -> Text("Comparando…", style = MaterialTheme.typography.bodyMedium)
                        diferencas.isEmpty() -> Text("Nenhum valor mudou.", style = MaterialTheme.typography.bodyMedium)
                        else -> diferencas.forEachIndexed { index, diferenca ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    diferenca.campo,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                                Text(
                                    "${diferenca.antes} para ${diferenca.depois}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        } else if ((linhas?.size ?: 0) > 1) {
            Text(
                "Escolha duas revisões para comparar os valores.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (vista != null && !vistaNaLista) {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(Modifier.padding(16.dp)) {
                        DetalhesRevisaoReaberta(vista, corRascunho, aoRestaurar, restaurando)
                    }
                }
            }
            when {
                ordenadas == null -> Text("Carregando histórico…")
                ordenadas.isEmpty() -> Text("Nenhuma revisão neste atendimento.")
                else -> ordenadas.forEach { linha ->
                    val naComparacao = linha.id in escolhas
                    val reaberta = vista?.takeIf { correspondeVista(linha, it) }
                    val seloTexto = (if (linha.aprovada) "Aprovada" else "Rascunho") + if (linha.atual) " · Atual" else ""
                    val seloFundo = if (linha.aprovada) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        corRascunho.copy(alpha = 0.14f)
                    }
                    val seloCor = if (linha.aprovada) MaterialTheme.colorScheme.primary else corRascunho

                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        border = if (reaberta != null) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            "Revisão ${linha.numero}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            linha.data,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                    Text(
                                        linha.motivo,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    color = seloFundo,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        seloTexto,
                                        color = seloCor,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (naComparacao) {
                                    FilledTonalButton(
                                        onClick = { aoEscolher(linha.id) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    ) { Text("Na comparação") }
                                } else {
                                    TextButton(
                                        onClick = { aoEscolher(linha.id) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("Comparar") }
                                }

                                if (reaberta != null) {
                                    FilledTonalButton(
                                        onClick = { aoReabrir(linha.id) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("Reaberta") }
                                } else {
                                    TextButton(
                                        onClick = { aoReabrir(linha.id) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("Reabrir") }
                                }
                            }

                            if (reaberta != null) {
                                HorizontalDivider()
                                DetalhesRevisaoReaberta(reaberta, corRascunho, aoRestaurar, restaurando)
                            }
                        }
                    }
                }
            }
        }
    }
}
