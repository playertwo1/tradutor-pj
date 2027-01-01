package br.com.notefael.tradutorpj

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val FORMATO_DATA_FILTRO: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

/** Três abas da Biblioteca v2 mapeadas para [SituacaoRevisao]. */
enum class AbaBiblioteca(
    val rotulo: String,
    val situacao: SituacaoRevisao,
    val subtituloSecao: String
) {
    APROVADOS("Aprovados", SituacaoRevisao.APROVADO, "APROVADOS · DISPONÍVEIS OFFLINE"),
    RASCUNHOS("Rascunhos", SituacaoRevisao.RASCUNHO, "RASCUNHOS · REVISAR"),
    REVER("Rever", SituacaoRevisao.DESATUALIZADO, "REVER · FONTES ANTIGAS")
    ;

    companion object {
        fun porRotulo(rotulo: String): AbaBiblioteca = when (rotulo) {
            RASCUNHOS.rotulo -> RASCUNHOS
            REVER.rotulo, "Desatualizados" -> REVER
            else -> APROVADOS
        }
    }
}

/** Critérios da folha de filtros da Biblioteca. Limpar preserva o texto digitado em busca. */
data class FiltrosBiblioteca(
    val produto: String? = null,
    val desdeTexto: String = "",
    val somenteFavoritos: Boolean = false,
    val colecaoId: String? = null
) {
    fun ativosCount(colecoes: EstadoColecoes = EstadoColecoes()): Int {
        var total = 0
        if (!produto.isNullOrBlank()) total++
        if (millisDoDia(desdeTexto) != null) total++
        if (somenteFavoritos) total++
        if (colecaoId != null && colecoes.colecoes.any { it.id == colecaoId }) total++
        return total
    }

    fun limpar(): FiltrosBiblioteca = FiltrosBiblioteca()

    fun paraFiltroColecao(
        busca: String,
        situacao: SituacaoRevisao?,
        colecoes: EstadoColecoes = EstadoColecoes(),
        ordenacao: OrdenacaoBiblioteca = OrdenacaoBiblioteca()
    ): FiltroColecao {
        val idValido = colecaoId?.takeIf { id -> colecoes.colecoes.any { it.id == id } }
        return FiltroColecao(
            texto = busca,
            produto = produto?.takeIf { it.isNotBlank() },
            desde = millisDoDia(desdeTexto),
            ate = null,
            situacao = situacao,
            colecaoId = idValido,
            somenteFavoritos = somenteFavoritos,
            ordenacao = ordenacao
        )
    }
}

internal val filtrosBibliotecaSaver: Saver<FiltrosBiblioteca, Any> = listSaver(
    save = {
        listOf(
            it.produto,
            it.desdeTexto,
            it.somenteFavoritos,
            it.colecaoId
        )
    },
    restore = { salvo ->
        FiltrosBiblioteca(
            produto = salvo.getOrNull(0) as? String,
            desdeTexto = (salvo.getOrNull(1) as? String).orEmpty(),
            somenteFavoritos = (salvo.getOrNull(2) as? Boolean) ?: false,
            colecaoId = salvo.getOrNull(3) as? String
        )
    }
)

/** Converte epoch millis UTC do DatePicker do Material 3 para dd/MM/uuuu compatível com [millisDoDia]. */
fun formatarDataFiltroUtc(utcMillis: Long): String = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().format(FORMATO_DATA_FILTRO)

/** Converte texto dd/MM/uuuu para epoch millis UTC para pré-selecionar o DatePicker do Material 3. */
fun millisUtcDoTexto(texto: String): Long? {
    val limpo = texto.trim()
    if (limpo.isBlank()) return null
    val data = runCatching { LocalDate.parse(limpo, FORMATO_DATA_FILTRO) }.getOrNull()
        ?: runCatching { LocalDate.parse(limpo) }.getOrNull()
        ?: return null
    return data.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}

private val IconeBusca: ImageVector by lazy {
    ImageVector.Builder("Search", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(15.5f, 14f)
            horizontalLineToRelative(-0.79f)
            lineToRelative(-0.28f, -0.27f)
            curveTo(15.41f, 12.59f, 16f, 11.11f, 16f, 9.5f)
            curveTo(16f, 5.91f, 13.09f, 3f, 9.5f, 3f)
            reflectiveCurveTo(3f, 5.91f, 3f, 9.5f)
            reflectiveCurveTo(5.91f, 16f, 9.5f, 16f)
            curveToRelative(1.61f, 0f, 3.09f, -0.59f, 4.23f, -1.57f)
            lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f)
            lineToRelative(5f, 4.99f)
            lineTo(20.49f, 19f)
            lineToRelative(-4.99f, -5f)
            close()
            moveTo(9.5f, 14f)
            curveTo(7.01f, 14f, 5f, 11.99f, 5f, 9.5f)
            reflectiveCurveTo(7.01f, 5f, 9.5f, 5f)
            reflectiveCurveTo(14f, 7.01f, 14f, 9.5f)
            reflectiveCurveTo(11.99f, 14f, 9.5f, 14f)
            close()
        }
    }.build()
}

private val IconeLimpar: ImageVector by lazy {
    ImageVector.Builder("Close", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(19f, 6.41f)
            lineTo(17.59f, 5f)
            lineTo(12f, 10.59f)
            lineTo(6.41f, 5f)
            lineTo(5f, 6.41f)
            lineTo(10.59f, 12f)
            lineTo(5f, 17.59f)
            lineTo(6.41f, 19f)
            lineTo(12f, 13.41f)
            lineTo(17.59f, 19f)
            lineTo(19f, 17.59f)
            lineTo(13.41f, 12f)
            close()
        }
    }.build()
}

private val IconeFiltros: ImageVector by lazy {
    ImageVector.Builder("Tune", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(3f, 17f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(6f)
            verticalLineToRelative(-2f)
            lineTo(3f, 17f)
            close()
            moveTo(3f, 5f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(10f)
            lineTo(13f, 5f)
            lineTo(3f, 5f)
            close()
            moveTo(13f, 21f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(-8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(2f)
            close()
            moveTo(7f, 9f)
            verticalLineToRelative(2f)
            lineTo(3f, 11f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(4f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            lineTo(9f, 9f)
            lineTo(7f, 9f)
            close()
            moveTo(21f, 13f)
            verticalLineToRelative(-2f)
            lineTo(11f, 11f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(10f)
            close()
            moveTo(15f, 9f)
            horizontalLineToRelative(2f)
            lineTo(17f, 7f)
            horizontalLineToRelative(4f)
            lineTo(21f, 5f)
            horizontalLineToRelative(-4f)
            lineTo(17f, 3f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(6f)
            close()
        }
    }.build()
}

private val IconeEstrelaCheia: ImageVector by lazy {
    ImageVector.Builder("StarFilled", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 17.27f)
            lineTo(18.18f, 21f)
            lineToRelative(-1.64f, -7.03f)
            lineTo(22f, 9.24f)
            lineToRelative(-7.19f, -0.61f)
            lineTo(12f, 2f)
            lineTo(9.19f, 8.63f)
            lineTo(2f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21f)
            close()
        }
    }.build()
}

private val IconeEstrelaVazia: ImageVector by lazy {
    ImageVector.Builder("StarOutline", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(22f, 9.24f)
            lineToRelative(-7.19f, -0.62f)
            lineTo(12f, 2f)
            lineTo(9.19f, 8.63f)
            lineTo(2f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21f)
            lineTo(12f, 17.27f)
            lineTo(18.18f, 21f)
            lineToRelative(-1.63f, -7.03f)
            lineTo(22f, 9.24f)
            close()
            moveTo(12f, 15.4f)
            lineToRelative(-3.76f, 2.27f)
            lineToRelative(1f, -4.28f)
            lineToRelative(-3.32f, -2.88f)
            lineToRelative(4.38f, -0.38f)
            lineTo(12f, 6.1f)
            lineToRelative(1.71f, 4.04f)
            lineToRelative(4.38f, 0.38f)
            lineToRelative(-3.32f, 2.88f)
            lineToRelative(1f, 4.28f)
            lineTo(12f, 15.4f)
            close()
        }
    }.build()
}

private val IconeMais: ImageVector by lazy {
    ImageVector.Builder("MoreVert", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 8f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            reflectiveCurveToRelative(-2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            close()
            moveTo(12f, 10f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            reflectiveCurveToRelative(2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            close()
            moveTo(12f, 16f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            reflectiveCurveToRelative(2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            close()
        }
    }.build()
}

private val IconePasta: ImageVector by lazy {
    ImageVector.Builder("Folder", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(10f, 4f)
            horizontalLineTo(4f)
            curveToRelative(-1.1f, 0f, -1.99f, 0.9f, -1.99f, 2f)
            lineTo(2f, 18f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(16f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(8f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            horizontalLineToRelative(-8f)
            lineToRelative(-2f, -2f)
            close()
        }
    }.build()
}

private val IconeInfo: ImageVector by lazy {
    ImageVector.Builder("Info", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 2f)
            curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
            reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
            reflectiveCurveToRelative(10f, -4.48f, 10f, -10f)
            reflectiveCurveTo(17.52f, 2f, 12f, 2f)
            close()
            moveTo(13f, 17f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(-6f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(6f)
            close()
            moveTo(13f, 9f)
            horizontalLineToRelative(-2f)
            verticalLineTo(7f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            close()
        }
    }.build()
}

private val IconeExpandir: ImageVector by lazy {
    ImageVector.Builder("ExpandMore", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(16.59f, 8.59f)
            lineTo(12f, 13.17f)
            lineTo(7.41f, 8.59f)
            lineTo(6f, 10f)
            lineToRelative(6f, 6f)
            lineToRelative(6f, -6f)
            close()
        }
    }.build()
}

private val IconeCheck: ImageVector by lazy {
    ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(9f, 16.17f)
            lineTo(4.83f, 12f)
            lineToRelative(-1.42f, 1.41f)
            lineTo(9f, 19f)
            lineTo(21f, 7f)
            lineToRelative(-1.41f, -1.41f)
            close()
        }
    }.build()
}

private val IconeSetaCima: ImageVector by lazy {
    ImageVector.Builder("ArrowUpward", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(4f, 12f)
            lineToRelative(1.41f, 1.41f)
            lineTo(11f, 7.83f)
            verticalLineTo(20f)
            horizontalLineToRelative(2f)
            verticalLineTo(7.83f)
            lineToRelative(5.58f, 5.59f)
            lineTo(20f, 12f)
            lineToRelative(-8f, -8f)
            lineToRelative(-8f, 8f)
            close()
        }
    }.build()
}

private val IconeSetaBaixo: ImageVector by lazy {
    ImageVector.Builder("ArrowDownward", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(20f, 12f)
            lineToRelative(-1.41f, -1.41f)
            lineTo(13f, 16.17f)
            verticalLineTo(4f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(12.17f)
            lineToRelative(-5.58f, -5.59f)
            lineTo(4f, 12f)
            lineToRelative(8f, 8f)
            lineToRelative(8f, -8f)
            close()
        }
    }.build()
}

internal fun descricaoMenuOrdenacao(criterio: CriterioOrdenacao): String = "Ordenar por ${criterio.rotulo}. Abrir menu de ordenação"

internal fun descricaoDirecaoOrdenacao(ordenacao: OrdenacaoBiblioteca): String = when (ordenacao.criterio) {
    CriterioOrdenacao.DATA -> if (ordenacao.crescente) "Ordem crescente: mais antigos primeiro" else "Ordem decrescente: mais recentes primeiro"
    CriterioOrdenacao.CLIENTE -> if (ordenacao.crescente) "Ordem crescente: A a Z" else "Ordem decrescente: Z a A"
    CriterioOrdenacao.PRODUTO -> if (ordenacao.crescente) "Ordem crescente: A a Z" else "Ordem decrescente: Z a A"
    CriterioOrdenacao.FAVORITOS -> if (ordenacao.crescente) "Ordem crescente: não favoritos primeiro" else "Ordem decrescente: favoritos primeiro"
}

internal fun rotuloDirecaoOrdenacao(ordenacao: OrdenacaoBiblioteca): String = when (ordenacao.criterio) {
    CriterioOrdenacao.DATA -> if (ordenacao.crescente) "Mais antigos primeiro" else "Mais recentes primeiro"
    CriterioOrdenacao.CLIENTE, CriterioOrdenacao.PRODUTO -> if (ordenacao.crescente) "A a Z" else "Z a A"
    CriterioOrdenacao.FAVORITOS -> if (ordenacao.crescente) "Não favoritos primeiro" else "Favoritos primeiro"
}

private fun siglaProduto(produto: String): String = when {
    produto.startsWith("Consórcio", ignoreCase = true) -> "CS"
    produto.startsWith("SAC", ignoreCase = true) -> "SP"
    produto.startsWith("Capital", ignoreCase = true) -> "CG"
    produto.startsWith("Antecipa", ignoreCase = true) -> "AN"
    else -> produto.take(2).uppercase().ifBlank { "PJ" }
}

private fun contagemExplicadores(quantidade: Int): String = if (quantidade == 1) "1 explicador" else "$quantidade explicadores"

private fun contagemVersoes(quantidade: Int): String = if (quantidade == 1) "1 versão" else "$quantidade versões"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BibliotecaConteudo(
    lista: List<Ficha>,
    favoritos: Set<String>,
    colecoes: EstadoColecoes,
    busca: String,
    aoMudarBusca: (String) -> Unit,
    abaAtual: AbaBiblioteca,
    aoEscolherAba: (AbaBiblioteca) -> Unit,
    filtros: FiltrosBiblioteca,
    aoAbrirFiltros: () -> Unit,
    aoLimparFiltros: () -> Unit,
    aoAbrirColecoes: () -> Unit,
    aoSeguirContinuidade: (Ficha, AcaoContinuidade) -> Unit,
    aoAbrirDetalhes: (Ficha) -> Unit,
    aoAlternarFavorito: (String) -> Unit,
    aoAlternarColecao: (colecaoId: String, grupo: String, dentro: Boolean) -> Unit,
    corRascunho: Color,
    ocupadoModeloInicial: Boolean = false,
    aoApresentarModeloInicial: ((Ficha) -> Unit)? = null,
    aoDuplicarModeloInicial: ((Ficha) -> Unit)? = null,
    quantidadeLixeira: Int = 0,
    aoAbrirLixeira: () -> Unit = {},
    ordenacao: OrdenacaoBiblioteca = OrdenacaoBiblioteca(),
    aoMudarOrdenacao: (OrdenacaoBiblioteca) -> Unit = {}
) {
    val cores = MaterialTheme.colorScheme
    val hoje = remember { LocalDate.now() }
    val indice = remember(lista, hoje) { indexarBiblioteca(lista, hoje) }
    val ativos = filtros.ativosCount(colecoes)
    var sugestoesDispensadasPara by rememberSaveable { mutableStateOf("") }
    var menuOrdenacaoAberto by remember { mutableStateOf(false) }
    val sugestoes = remember(lista, busca, hoje, indice) {
        if (busca.isBlank()) emptyList() else sugestoesGerais(lista, busca, hoje, indice).take(4)
    }
    val mostrarSugestoes = busca.isNotBlank() && sugestoes.isNotEmpty() && sugestoesDispensadasPara != busca

    Text(
        "Biblioteca",
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold
    )

    Box(Modifier.fillMaxWidth()) {
        TextField(
            value = busca,
            onValueChange = {
                sugestoesDispensadasPara = ""
                aoMudarBusca(it)
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Buscar por cliente ou produto") },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            leadingIcon = {
                Icon(
                    imageVector = IconeBusca,
                    contentDescription = null,
                    tint = cores.onSurfaceVariant
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busca.isNotBlank()) {
                        IconButton(
                            onClick = {
                                sugestoesDispensadasPara = ""
                                aoMudarBusca("")
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = IconeLimpar,
                                contentDescription = "Limpar busca",
                                tint = cores.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = aoAbrirFiltros,
                        modifier = Modifier.size(48.dp)
                    ) {
                        if (ativos > 0) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = cores.primary,
                                        contentColor = cores.onPrimary
                                    ) {
                                        Text(ativos.toString())
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = IconeFiltros,
                                    contentDescription = "Abrir filtros ($ativos ativos)",
                                    tint = cores.primary
                                )
                            }
                        } else {
                            Icon(
                                imageVector = IconeFiltros,
                                contentDescription = "Abrir filtros",
                                tint = cores.primary
                            )
                        }
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = cores.secondaryContainer,
                unfocusedContainerColor = cores.secondaryContainer,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                focusedTextColor = cores.onSurface,
                unfocusedTextColor = cores.onSurface,
                focusedPlaceholderColor = cores.onSurfaceVariant,
                unfocusedPlaceholderColor = cores.onSurfaceVariant
            )
        )
        DropdownMenu(
            expanded = mostrarSugestoes,
            onDismissRequest = { sugestoesDispensadasPara = busca },
            properties = PopupProperties(focusable = false),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            sugestoes.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.rotulo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        val termo = s.rotulo.substringBefore(" ·")
                        sugestoesDispensadasPara = termo
                        aoMudarBusca(termo)
                    }
                )
            }
        }
    }

    PrimaryTabRow(selectedTabIndex = abaAtual.ordinal) {
        AbaBiblioteca.entries.forEach { aba ->
            Tab(
                selected = aba == abaAtual,
                onClick = { aoEscolherAba(aba) },
                text = {
                    Text(
                        aba.rotulo,
                        fontWeight = if (aba == abaAtual) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            )
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            abaAtual.subtituloSecao,
            modifier = Modifier.padding(end = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = cores.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                AssistChip(
                    onClick = { menuOrdenacaoAberto = true },
                    label = { Text(ordenacao.criterio.rotulo, maxLines = 1) },
                    trailingIcon = {
                        Icon(
                            imageVector = IconeExpandir,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = descricaoMenuOrdenacao(ordenacao.criterio)
                        }
                )
                DropdownMenu(
                    expanded = menuOrdenacaoAberto,
                    onDismissRequest = { menuOrdenacaoAberto = false }
                ) {
                    CriterioOrdenacao.entries.forEach { criterio ->
                        val selecionado = criterio == ordenacao.criterio
                        DropdownMenuItem(
                            text = {
                                Text(
                                    criterio.rotulo,
                                    fontWeight = if (selecionado) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selecionado) cores.primary else cores.onSurface
                                )
                            },
                            trailingIcon = if (selecionado) {
                                {
                                    Icon(
                                        imageVector = IconeCheck,
                                        contentDescription = null,
                                        tint = cores.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                menuOrdenacaoAberto = false
                                if (criterio != ordenacao.criterio) {
                                    aoMudarOrdenacao(OrdenacaoBiblioteca(criterio, criterio.crescentePadrao))
                                }
                            }
                        )
                    }
                }
            }
            IconButton(
                onClick = { aoMudarOrdenacao(ordenacao.copy(crescente = !ordenacao.crescente)) },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (ordenacao.crescente) IconeSetaCima else IconeSetaBaixo,
                    contentDescription = descricaoDirecaoOrdenacao(ordenacao),
                    tint = cores.primary
                )
            }
        }
    }

    val itens = remember(lista, favoritos, colecoes, busca, abaAtual, filtros, ordenacao, hoje, indice) {
        filtrarBiblioteca(
            lista,
            favoritos,
            colecoes,
            filtros.paraFiltroColecao(busca, abaAtual.situacao, colecoes, ordenacao),
            hoje,
            indice
        )
    }

    if (itens.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                when {
                    lista.isEmpty() ->
                        if (aoApresentarModeloInicial != null && aoDuplicarModeloInicial != null) {
                            "Sua biblioteca está vazia. Peça seu primeiro explicador ou teste um modelo inicial offline."
                        } else {
                            "Sua biblioteca está vazia. Peça seu primeiro explicador por voz ou texto."
                        }
                    ativos > 0 -> "Nenhum explicador encontrado com esses filtros."
                    busca.isNotBlank() -> "Nenhum explicador encontrado para essa busca."
                    abaAtual == AbaBiblioteca.APROVADOS && lista.none { it.aprovada } ->
                        "Nenhum aprovado ainda. Rascunhos ficam na aba Rascunhos ou no Início."
                    abaAtual == AbaBiblioteca.APROVADOS ->
                        "Nenhum aprovado atualizado no momento. Explicadores com fontes antigas ficam na aba Rever."
                    abaAtual == AbaBiblioteca.RASCUNHOS ->
                        "Nenhum rascunho no momento."
                    else -> "Nenhum explicador para rever no momento."
                },
                color = cores.onSurfaceVariant
            )
            if (lista.isEmpty() && aoApresentarModeloInicial != null && aoDuplicarModeloInicial != null) {
                GaleriaModelosIniciais(
                    ocupado = ocupadoModeloInicial,
                    aoApresentar = aoApresentarModeloInicial,
                    aoDuplicar = aoDuplicarModeloInicial
                )
            }
            if (ativos > 0) {
                OutlinedButton(
                    onClick = aoLimparFiltros,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Limpar filtros")
                }
            } else if (lista.isNotEmpty() && busca.isNotBlank()) {
                OutlinedButton(
                    onClick = {
                        sugestoesDispensadasPara = ""
                        aoMudarBusca("")
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Limpar busca")
                }
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itens.forEach { item ->
                CartaoBiblioteca(
                    item = item,
                    colecoes = colecoes,
                    corRascunho = corRascunho,
                    aoAbrir = { aoSeguirContinuidade(item.ficha, item.acao) },
                    aoAbrirDetalhes = { aoAbrirDetalhes(item.ficha) },
                    aoAlternarFavorito = { aoAlternarFavorito(item.ficha.grupo) },
                    aoAlternarColecao = { colId, dentro ->
                        aoAlternarColecao(colId, item.ficha.grupo, dentro)
                    },
                    aoGerenciarColecoes = aoAbrirColecoes
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = aoAbrirLixeira,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                if (quantidadeLixeira > 0) "Lixeira ($quantidadeLixeira)" else "Lixeira",
                fontWeight = FontWeight.SemiBold
            )
        }
        TextButton(
            onClick = aoAbrirColecoes,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text("Ver coleções", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CartaoBiblioteca(
    item: ItemBiblioteca,
    colecoes: EstadoColecoes,
    corRascunho: Color,
    aoAbrir: () -> Unit,
    aoAbrirDetalhes: () -> Unit,
    aoAlternarFavorito: () -> Unit,
    aoAlternarColecao: (colecaoId: String, dentro: Boolean) -> Unit,
    aoGerenciarColecoes: () -> Unit
) {
    val cores = MaterialTheme.colorScheme
    val atual = item.ficha
    var menuAberto by remember { mutableStateOf(false) }

    Card(
        onClick = aoAbrir,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cores.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = cores.secondaryContainer,
                contentColor = if (item.situacao == SituacaoRevisao.APROVADO) cores.onSecondaryContainer else corRascunho
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        siglaProduto(atual.produto),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    atual.cliente,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${atual.produto} · v${atual.versao}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val selo = when (item.situacao) {
                    SituacaoRevisao.RASCUNHO -> "Rascunho · Revisar"
                    SituacaoRevisao.DESATUALIZADO -> "Rever · fonte antiga"
                    SituacaoRevisao.APROVADO -> "Aprovado · offline"
                }
                Text(
                    selo,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.situacao == SituacaoRevisao.APROVADO) cores.primary else corRascunho,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = aoAlternarFavorito) {
                    Icon(
                        imageVector = if (item.favorito) IconeEstrelaCheia else IconeEstrelaVazia,
                        contentDescription = if (item.favorito) "Remover dos favoritos" else "Favoritar",
                        tint = if (item.favorito) cores.primary else cores.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { menuAberto = true }) {
                        Icon(
                            imageVector = IconeMais,
                            contentDescription = "Mais opções de ${atual.cliente}",
                            tint = cores.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = menuAberto,
                        onDismissRequest = { menuAberto = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(item.acao.rotulo) },
                            onClick = {
                                menuAberto = false
                                aoAbrir()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Detalhes e versões") },
                            onClick = {
                                menuAberto = false
                                aoAbrirDetalhes()
                            }
                        )
                        if (colecoes.colecoes.isNotEmpty()) {
                            HorizontalDivider()
                            colecoes.colecoes.forEach { col ->
                                val dentro = atual.grupo in col.grupos
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (dentro) "Remover de ${col.nome}" else "Incluir em ${col.nome}",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    onClick = {
                                        menuAberto = false
                                        aoAlternarColecao(col.id, dentro)
                                    }
                                )
                            }
                        } else {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Organizar coleções") },
                                onClick = {
                                    menuAberto = false
                                    aoGerenciarColecoes()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaFiltrosBiblioteca(
    filtrosAtuais: FiltrosBiblioteca,
    colecoes: EstadoColecoes,
    aoAplicar: (FiltrosBiblioteca) -> Unit,
    aoLimpar: () -> Unit,
    aoFechar: () -> Unit,
    colecoesIlegiveis: Boolean = false,
    ordenacaoAtual: OrdenacaoBiblioteca = OrdenacaoBiblioteca(),
    aoAplicarOrdenacao: (OrdenacaoBiblioteca) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rascunho by rememberSaveable(filtrosAtuais, stateSaver = filtrosBibliotecaSaver) {
        mutableStateOf(filtrosAtuais)
    }
    var criterioRascunho by rememberSaveable(ordenacaoAtual) { mutableStateOf(ordenacaoAtual.criterio.name) }
    var crescenteRascunho by rememberSaveable(ordenacaoAtual) { mutableStateOf(ordenacaoAtual.crescente) }
    val ordenacaoRascunho = OrdenacaoBiblioteca(
        criterio = CriterioOrdenacao.entries.find { it.name == criterioRascunho } ?: CriterioOrdenacao.DATA,
        crescente = crescenteRascunho
    )
    var abrirCalendario by rememberSaveable { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = aoFechar,
        sheetState = sheetState
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "Filtrar biblioteca",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Produto", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Escolha(
                        lista = listOf("Todos") + produtos,
                        atual = rascunho.produto ?: "Todos"
                    ) { escolhido ->
                        rascunho = rascunho.copy(produto = if (escolhido == "Todos") null else escolhido)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("A partir da data", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { abrirCalendario = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                if (rascunho.desdeTexto.isBlank()) "Selecionar data" else "A partir de ${rascunho.desdeTexto}"
                            )
                        }
                        if (rascunho.desdeTexto.isNotBlank()) {
                            TextButton(
                                onClick = { rascunho = rascunho.copy(desdeTexto = "") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Limpar data")
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = rascunho.somenteFavoritos,
                            role = Role.Switch,
                            onValueChange = { rascunho = rascunho.copy(somenteFavoritos = it) }
                        ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Somente favoritos",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Switch(
                        checked = rascunho.somenteFavoritos,
                        onCheckedChange = null
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Coleção", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (colecoesIlegiveis) {
                        Text(
                            AVISO_COLECOES_ILEGIVEIS,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (colecoes.colecoes.isEmpty()) {
                        Text(
                            "Nenhuma coleção criada ainda.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = rascunho.colecaoId == null,
                                onClick = { rascunho = rascunho.copy(colecaoId = null) },
                                label = { Text("Todas") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            colecoes.colecoes.forEach { col ->
                                FilterChip(
                                    selected = rascunho.colecaoId == col.id,
                                    onClick = { rascunho = rascunho.copy(colecaoId = col.id) },
                                    label = { Text(col.nome) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ordenar por", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CriterioOrdenacao.entries.forEach { criterio ->
                            FilterChip(
                                selected = ordenacaoRascunho.criterio == criterio,
                                onClick = {
                                    if (ordenacaoRascunho.criterio != criterio) {
                                        criterioRascunho = criterio.name
                                        crescenteRascunho = criterio.crescentePadrao
                                    }
                                },
                                label = { Text(criterio.rotulo) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { crescenteRascunho = !crescenteRascunho },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            imageVector = if (ordenacaoRascunho.crescente) IconeSetaCima else IconeSetaBaixo,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(rotuloDirecaoOrdenacao(ordenacaoRascunho))
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        rascunho = rascunho.limpar()
                        aoLimpar()
                        aoFechar()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Limpar filtros")
                }
                Button(
                    onClick = {
                        aoAplicar(rascunho)
                        if (ordenacaoRascunho != ordenacaoAtual) {
                            aoAplicarOrdenacao(ordenacaoRascunho)
                        }
                        aoFechar()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Aplicar filtros")
                }
            }
        }
    }

    if (abrirCalendario) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = millisUtcDoTexto(rascunho.desdeTexto)
        )
        DatePickerDialog(
            onDismissRequest = { abrirCalendario = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            rascunho = rascunho.copy(desdeTexto = formatarDataFiltroUtc(millis))
                        }
                        abrirCalendario = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { abrirCalendario = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancelar")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

private enum class AbaColecoes(val rotulo: String) {
    TODOS("Todos"),
    FAVORITOS("Favoritos"),
    RECENTES("Recentes")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ColecoesConteudo(
    lista: List<Ficha>,
    favoritos: Set<String>,
    colecoes: EstadoColecoes,
    corRascunho: Color,
    aoCriarColecao: (String) -> Unit,
    aoRenomearColecao: (id: String, novoNome: String) -> Unit,
    aoRemoverDaColecao: (colecaoId: String, grupo: String) -> Unit,
    aoFiltrarNaBiblioteca: (colecaoId: String) -> Unit,
    aoSeguirContinuidade: (Ficha, AcaoContinuidade) -> Unit,
    aoAlternarFavorito: (String) -> Unit,
    abrirDialogoCriar: Boolean,
    aoFecharDialogoCriar: () -> Unit,
    colecoesIlegiveis: Boolean = false
) {
    val cores = MaterialTheme.colorScheme
    val hoje = remember { LocalDate.now() }
    val indice = remember(lista, hoje) { indexarBiblioteca(lista, hoje) }
    var buscaLocal by rememberSaveable { mutableStateOf("") }
    var aba by rememberSaveable { mutableStateOf(AbaColecoes.TODOS.name) }
    val abaAtual = AbaColecoes.valueOf(aba)
    var colecaoAbertaId by rememberSaveable { mutableStateOf<String?>(null) }
    var renomearAlvoId by rememberSaveable { mutableStateOf<String?>(null) }
    var textoNovoNome by rememberSaveable { mutableStateOf("") }
    var textoNovaColecao by rememberSaveable { mutableStateOf("") }

    Text(
        "Favoritos e coleções",
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold
    )

    TextField(
        value = buscaLocal,
        onValueChange = { buscaLocal = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Buscar no acervo") },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        leadingIcon = {
            Icon(
                imageVector = IconeBusca,
                contentDescription = null,
                tint = cores.onSurfaceVariant
            )
        },
        trailingIcon = if (buscaLocal.isNotBlank()) {
            {
                IconButton(
                    onClick = { buscaLocal = "" },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = IconeLimpar,
                        contentDescription = "Limpar busca",
                        tint = cores.onSurfaceVariant
                    )
                }
            }
        } else {
            null
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cores.secondaryContainer,
            unfocusedContainerColor = cores.secondaryContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedTextColor = cores.onSurface,
            unfocusedTextColor = cores.onSurface,
            focusedPlaceholderColor = cores.onSurfaceVariant,
            unfocusedPlaceholderColor = cores.onSurfaceVariant
        )
    )

    PrimaryTabRow(selectedTabIndex = abaAtual.ordinal) {
        AbaColecoes.entries.forEach { item ->
            Tab(
                selected = item == abaAtual,
                onClick = { aba = item.name },
                text = {
                    Text(
                        item.rotulo,
                        fontWeight = if (item == abaAtual) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            )
        }
    }

    when (abaAtual) {
        AbaColecoes.TODOS -> {
            Text(
                "ORGANIZAR MATERIAIS",
                style = MaterialTheme.typography.labelSmall,
                color = cores.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )

            val totalFavoritos = remember(lista, favoritos, colecoes, hoje, indice) {
                filtrarBiblioteca(
                    lista,
                    favoritos,
                    colecoes,
                    FiltroColecao(somenteFavoritos = true),
                    hoje,
                    indice
                ).size
            }

            Card(
                onClick = { aba = AbaColecoes.FAVORITOS.name },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = cores.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = cores.secondaryContainer,
                        contentColor = cores.onSecondaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(IconeEstrelaVazia, contentDescription = null)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Favoritos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            contagemExplicadores(totalFavoritos),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onSurfaceVariant
                        )
                    }
                }
            }

            val colecoesVisiveis = remember(colecoes, buscaLocal) {
                val termo = buscaLocal.trim().busca()
                if (termo.isBlank()) {
                    colecoes.colecoes
                } else {
                    colecoes.colecoes.filter { it.nome.busca().contains(termo) }
                }
            }

            if (colecoesIlegiveis) {
                Text(
                    AVISO_COLECOES_ILEGIVEIS,
                    color = cores.error,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else if (colecoesVisiveis.isEmpty()) {
                Text(
                    if (colecoes.colecoes.isEmpty()) {
                        "Nenhuma coleção criada ainda. Toque em Criar coleção abaixo."
                    } else {
                        "Nenhuma coleção encontrada para essa busca."
                    },
                    color = cores.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                colecoesVisiveis.forEach { col ->
                    var menuAberto by remember { mutableStateOf(false) }
                    val itensDaColecao = remember(lista, favoritos, colecoes, col.id, hoje, indice) {
                        filtrarBiblioteca(
                            lista,
                            favoritos,
                            colecoes,
                            FiltroColecao(colecaoId = col.id),
                            hoje,
                            indice
                        )
                    }
                    val expandida = colecaoAbertaId == col.id

                    Card(
                        onClick = { colecaoAbertaId = if (expandida) null else col.id },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = cores.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.size(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = cores.secondaryContainer,
                                    contentColor = cores.onSecondaryContainer
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(IconePasta, contentDescription = null)
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        col.nome,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        contagemExplicadores(itensDaColecao.size),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cores.onSurfaceVariant
                                    )
                                }
                                Box {
                                    IconButton(onClick = { menuAberto = true }) {
                                        Icon(
                                            imageVector = IconeMais,
                                            contentDescription = "Opções da coleção ${col.nome}",
                                            tint = cores.onSurfaceVariant
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuAberto,
                                        onDismissRequest = { menuAberto = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Renomear coleção") },
                                            onClick = {
                                                menuAberto = false
                                                textoNovoNome = col.nome
                                                renomearAlvoId = col.id
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Filtrar na Biblioteca") },
                                            onClick = {
                                                menuAberto = false
                                                aoFiltrarNaBiblioteca(col.id)
                                            }
                                        )
                                    }
                                }
                            }

                            if (expandida) {
                                HorizontalDivider()
                                if (itensDaColecao.isEmpty()) {
                                    Text(
                                        "Nenhum explicador nesta coleção. Use o menu de um explicador na Biblioteca para incluir.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cores.onSurfaceVariant
                                    )
                                } else {
                                    itensDaColecao.forEach { item ->
                                        // Sem weight: as ações descem de linha em vez de espremer o nome.
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(Modifier.align(Alignment.CenterVertically)) {
                                                Text(
                                                    item.ficha.cliente,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "${item.ficha.produto} · v${item.ficha.versao}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = cores.onSurfaceVariant
                                                )
                                            }
                                            FlowRow(Modifier.align(Alignment.CenterVertically)) {
                                                TextButton(
                                                    onClick = { aoSeguirContinuidade(item.ficha, item.acao) },
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Text(item.acao.rotulo)
                                                }
                                                TextButton(
                                                    onClick = { aoRemoverDaColecao(col.id, item.ficha.grupo) },
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Text("Remover")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AbaColecoes.FAVORITOS -> {
            val itensFavoritos = remember(lista, favoritos, colecoes, buscaLocal, hoje, indice) {
                filtrarBiblioteca(
                    lista,
                    favoritos,
                    colecoes,
                    FiltroColecao(texto = buscaLocal, somenteFavoritos = true),
                    hoje,
                    indice
                )
            }
            if (itensFavoritos.isEmpty()) {
                Text(
                    if (buscaLocal.isNotBlank()) {
                        "Nenhum explicador encontrado para essa busca."
                    } else {
                        "Nenhum explicador favoritado."
                    },
                    color = cores.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                itensFavoritos.forEach { item ->
                    Card(
                        onClick = { aoSeguirContinuidade(item.ficha, item.acao) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = cores.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.ficha.cliente,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${item.ficha.produto} · v${item.ficha.versao} · ${item.acao.rotulo}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (item.situacao == SituacaoRevisao.APROVADO) cores.primary else corRascunho
                                )
                            }
                            IconButton(onClick = { aoAlternarFavorito(item.ficha.grupo) }) {
                                Icon(
                                    imageVector = IconeEstrelaCheia,
                                    contentDescription = "Remover dos favoritos",
                                    tint = cores.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        AbaColecoes.RECENTES -> {
            val recentesLista = remember(lista, buscaLocal, hoje, indice) {
                val base = recentes(lista, hoje, indice = indice)
                val termo = buscaLocal.trim().busca()
                if (termo.isBlank()) {
                    base
                } else {
                    base.filter { r ->
                        "${r.ficha.cliente} ${r.ficha.produto}".busca().contains(termo)
                    }
                }
            }
            if (recentesLista.isEmpty()) {
                Text(
                    if (buscaLocal.isNotBlank()) {
                        "Nenhum explicador encontrado para essa busca."
                    } else {
                        "Nenhum explicador recente."
                    },
                    color = cores.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                recentesLista.forEach { r ->
                    val situacao = indice.situacaoDe(r.ficha, hoje)
                    Card(
                        onClick = { aoSeguirContinuidade(r.ficha, r.acao) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = cores.surface)
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.align(Alignment.CenterVertically)) {
                                Text(
                                    r.ficha.cliente,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${r.ficha.produto} · v${r.ficha.versao} · ${rotuloDaSituacao(situacao)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (situacao == SituacaoRevisao.APROVADO) cores.onSurfaceVariant else corRascunho
                                )
                            }
                            TextButton(
                                onClick = { aoSeguirContinuidade(r.ficha, r.acao) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .align(Alignment.CenterVertically)
                            ) {
                                Text(r.acao.rotulo)
                            }
                        }
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(84.dp))

    if (abrirDialogoCriar) {
        val erroCriar = validarNomeColecao(colecoes, textoNovaColecao)
        val mostrarErroCriar = erroCriar != null && textoNovaColecao.isNotEmpty()
        AlertDialog(
            onDismissRequest = {
                textoNovaColecao = ""
                aoFecharDialogoCriar()
            },
            title = { Text("Criar coleção") },
            text = {
                OutlinedTextField(
                    value = textoNovaColecao,
                    onValueChange = { textoNovaColecao = it },
                    label = { Text("Nome da coleção") },
                    singleLine = true,
                    isError = mostrarErroCriar,
                    supportingText = if (mostrarErroCriar) {
                        { Text(erroCriar!!.mensagem) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = erroCriar == null,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        if (erroCriar == null) {
                            aoCriarColecao(textoNovaColecao)
                            textoNovaColecao = ""
                            aoFecharDialogoCriar()
                        }
                    }
                ) {
                    Text("Criar")
                }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        textoNovaColecao = ""
                        aoFecharDialogoCriar()
                    }
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    val alvo = renomearAlvoId?.let { id -> colecoes.colecoes.find { it.id == id } }
    if (alvo != null) {
        val erroRenomear = validarNomeColecao(colecoes, textoNovoNome, ignorarId = alvo.id)
        val mostrarErroRenomear = erroRenomear != null && erroRenomear != ErroNomeColecao.SEM_ALTERACAO
        AlertDialog(
            onDismissRequest = { renomearAlvoId = null },
            title = { Text("Renomear coleção") },
            text = {
                OutlinedTextField(
                    value = textoNovoNome,
                    onValueChange = { textoNovoNome = it },
                    label = { Text("Novo nome da coleção") },
                    singleLine = true,
                    isError = mostrarErroRenomear,
                    supportingText = erroRenomear?.let { erro ->
                        { Text(erro.mensagem) }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = erroRenomear == null,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        if (erroRenomear == null) {
                            aoRenomearColecao(alvo.id, textoNovoNome)
                            renomearAlvoId = null
                        }
                    }
                ) {
                    Text("Salvar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { renomearAlvoId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LixeiraConteudo(
    fichasNaLixeira: List<Ficha>,
    corRascunho: Color,
    escuro: Boolean = false,
    agora: Long = System.currentTimeMillis(),
    ocupado: Boolean = false,
    aoRestaurar: (String) -> Unit,
    aoApagarDefinitivamente: (String) -> Unit,
    aoEsvaziarLixeira: () -> Unit
) {
    val cores = MaterialTheme.colorScheme
    val itens = remember(fichasNaLixeira) { agruparLixeira(fichasNaLixeira) }
    var confirmarExclusaoGrupo by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmarEsvaziar by rememberSaveable { mutableStateOf(false) }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Lixeira",
            modifier = Modifier
                .padding(end = 8.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        if (itens.isNotEmpty()) {
            TextButton(
                onClick = { confirmarEsvaziar = true },
                enabled = !ocupado,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = cores.error)
            ) {
                Text(
                    "Esvaziar lixeira",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (ocupado) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(
            "Atualizando lixeira…",
            style = MaterialTheme.typography.bodySmall,
            color = cores.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = cores.secondaryContainer,
        contentColor = cores.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = IconeInfo,
                contentDescription = null,
                tint = cores.onSecondaryContainer
            )
            Text(
                "Itens na lixeira são apagados definitivamente após 30 dias.",
                style = MaterialTheme.typography.bodySmall,
                color = cores.onSecondaryContainer
            )
        }
    }

    if (itens.isEmpty()) {
        Text(
            "A lixeira está vazia.",
            color = cores.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 20.dp)
        )
    } else {
        val fundoAmbar = if (escuro) Color(0xFF452A08) else Color(0xFFFFE5CC)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itens.forEach { item ->
                val atual = item.atual
                val dias = diasRestantesNaLixeira(item.excluidaEm, agora)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cores.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Surface(
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = cores.secondaryContainer,
                                contentColor = cores.onSecondaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        siglaProduto(atual.produto),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    atual.cliente,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${atual.produto} · ${contagemVersoes(item.versoes.size)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cores.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = fundoAmbar,
                                    contentColor = corRascunho
                                ) {
                                    Text(
                                        rotuloExpiracaoLixeira(dias),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { aoRestaurar(item.grupo) },
                                enabled = !ocupado,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = "Restaurar ${atual.cliente}" },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = cores.secondaryContainer,
                                    contentColor = cores.onSecondaryContainer
                                )
                            ) {
                                Text("Restaurar", fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = { confirmarExclusaoGrupo = item.grupo },
                                enabled = !ocupado,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = "Apagar definitivamente ${atual.cliente}" },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = cores.error)
                            ) {
                                Text(
                                    "Apagar definitivamente",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val alvoExclusao = confirmarExclusaoGrupo?.let { grupo -> itens.find { it.grupo == grupo } }
    if (alvoExclusao != null) {
        AlertDialog(
            onDismissRequest = { if (!ocupado) confirmarExclusaoGrupo = null },
            title = { Text("Apagar definitivamente?") },
            text = {
                Text(
                    "Isso apagará ${alvoExclusao.atual.cliente} (${contagemVersoes(alvoExclusao.versoes.size)}) e todos os arquivos salvos. Essa ação não pode ser desfeita."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !ocupado,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = cores.error),
                    onClick = {
                        confirmarExclusaoGrupo = null
                        aoApagarDefinitivamente(alvoExclusao.grupo)
                    }
                ) {
                    Text("Apagar definitivamente")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !ocupado,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { confirmarExclusaoGrupo = null }
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (confirmarEsvaziar && itens.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { if (!ocupado) confirmarEsvaziar = false },
            title = { Text("Esvaziar lixeira?") },
            text = {
                Text(
                    "Isso apagará definitivamente ${contagemExplicadores(itens.size)} da lixeira. Essa ação não pode ser desfeita."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !ocupado,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = cores.error),
                    onClick = {
                        confirmarEsvaziar = false
                        aoEsvaziarLixeira()
                    }
                ) {
                    Text("Esvaziar lixeira")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !ocupado,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { confirmarEsvaziar = false }
                ) {
                    Text("Cancelar")
                }
            }
        )
    }
}
