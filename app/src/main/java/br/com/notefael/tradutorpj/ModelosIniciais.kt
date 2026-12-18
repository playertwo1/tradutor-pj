package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import org.json.JSONObject

/*
 * Catálogo embutido somente leitura com quatro explicadores iniciais para avaliação offline.
 * Nunca é gravado no Room nem entra em exportações do usuário; duplicar sempre gera um rascunho independente (D7).
 */

const val ROTULO_EXEMPLO_ILUSTRATIVO = "Exemplo ilustrativo"
const val ROTULO_DADOS_ILUSTRATIVOS = "Dados ilustrativos"
const val FONTE_MODELO_INICIAL = "Valores hipotéticos ilustrativos · sem órgão oficial · referência 12/12/2026"
const val DATA_MODELOS_INICIAIS = 1_797_033_600_000L // 2026-12-12T00:00:00Z

private const val PREFIXO_MODELO_INICIAL = "modelo-inicial-"

private fun dadosIniciaisJson(
    produto: String,
    valor: Double,
    prazo: Int,
    taxa: Double,
    explicacao: String,
    risco: String,
    formula: String,
    calculo: String,
    reserva: Double? = null,
    lance: Double? = null,
): String {
    val esperado = requireNotNull(resultadoEsperado(produto, valor, prazo, taxa, reserva ?: 0.0)) {
        "Produto sem fórmula no catálogo: $produto"
    }
    val resultado = arredondarCentavos(BigDecimal.valueOf(esperado)).toDouble()
    return JSONObject()
        .put("produto", produto)
        .put("cliente", ROTULO_DADOS_ILUSTRATIVOS)
        .put("valor", valor)
        .put("prazo", prazo)
        .put("taxa", taxa)
        .apply {
            if (reserva != null) put("reserva", reserva)
            if (lance != null) put("lance", lance)
        }
        .put("resultado", resultado)
        .put("explicacao", explicacao)
        .put("risco", risco)
        .put("fonte", FONTE_MODELO_INICIAL)
        .put("formula", formula)
        .put("calculo", calculo)
        .put("aviso", aviso)
        .toString()
}

private fun fichaInicial(
    slug: String,
    produto: String,
    dados: String,
): Ficha = Ficha(
    id = "$PREFIXO_MODELO_INICIAL$slug",
    grupo = "$PREFIXO_MODELO_INICIAL$slug",
    produto = produto,
    cliente = ROTULO_DADOS_ILUSTRATIVOS,
    versao = 1,
    dados = dados,
    data = DATA_MODELOS_INICIAIS,
    prompt = promptVersao,
    modelo = modeloVersao,
    aprovada = true,
)

/** Quatro modelos iniciais prontos para apresentar offline e duplicar como rascunho. */
val MODELOS_INICIAIS: List<Ficha> = listOf(
    fichaInicial(
        slug = "consorcio",
        produto = "Consórcio",
        dados = dadosIniciaisJson(
            produto = "Consórcio",
            valor = 200_000.0,
            prazo = 120,
            taxa = 16.0,
            reserva = 2.0,
            lance = 20.0,
            explicacao = "Exemplo ilustrativo de carta de crédito empresarial com taxa de administração total, fundo de reserva e simulação de lance.",
            risco = "Sem garantia de contemplação por sorteio ou lance; parcelas podem sofrer reajuste conforme o bem de referência.",
            formula = "Parcela = Crédito × (1 + administração + reserva) ÷ prazo",
            calculo = "200000 × (1 + 0,16 + 0,02) ÷ 120 = 1966,67 por mês; lance de 20% = 40000,00.",
        ),
    ),
    fichaInicial(
        slug = "sac-price",
        produto = "SAC × Price",
        dados = dadosIniciaisJson(
            produto = "SAC × Price",
            valor = 300_000.0,
            prazo = 120,
            taxa = 1.0,
            explicacao = "Exemplo ilustrativo comparando financiamento empresarial em parcelas decrescentes (SAC) e parcelas fixas (Price).",
            risco = "A parcela inicial do SAC pesa mais no caixa no começo; a Price acumula mais juros totais ao longo do prazo.",
            formula = "Price = Valor × i ÷ (1 − (1 + i)⁻ⁿ); SAC inicial = Valor ÷ n + Valor × i",
            calculo = "300000 em 120 meses a 1,0% a.m.: Price constante 4304,13; SAC começa em 5500,00 e termina em 2525,00.",
        ),
    ),
    fichaInicial(
        slug = "capital-giro",
        produto = "Capital de giro",
        dados = dadosIniciaisJson(
            produto = "Capital de giro",
            valor = 100_000.0,
            prazo = 24,
            taxa = 1.8,
            explicacao = "Exemplo ilustrativo de linha de capital de giro parcelada para reforço de fluxo de caixa empresarial.",
            risco = "Compromete o caixa mensal em parcelas fixas mesmo em meses de faturamento menor; incidem encargos e IOF na contratação real.",
            formula = "Parcela = Valor × i ÷ (1 − (1 + i)⁻ⁿ)",
            calculo = "100000 em 24 meses a 1,8% a.m.: parcela estimada de 5167,90 e total de 124029,49.",
        ),
    ),
    fichaInicial(
        slug = "antecipacao",
        produto = "Antecipação",
        dados = dadosIniciaisJson(
            produto = "Antecipação",
            valor = 50_000.0,
            prazo = 3,
            taxa = 1.5,
            explicacao = "Exemplo ilustrativo de antecipação de recebíveis empresariais mostrando o valor líquido liberado e o desconto aplicado.",
            risco = "Reduz a margem da venda antecipada e pode exigir recomposição caso o sacado atrase ou não pague o título.",
            formula = "Líquido = Valor × (1 − taxa mensal × meses)",
            calculo = "50000 antecipados em 3 meses a 1,5% a.m.: desconto de 2250,00 e valor líquido de 47750,00.",
        ),
    ),
)

private val IDS_MODELOS_INICIAIS: Set<String> = MODELOS_INICIAIS.mapTo(mutableSetOf()) { it.id }

fun ehModeloInicialId(id: String): Boolean = id in IDS_MODELOS_INICIAIS

fun ehModeloInicial(f: Ficha): Boolean = ehModeloInicialId(f.id)

/** Mantém os registros do usuário primeiro e acrescenta os modelos iniciais sem duplicar ids. */
fun combinarComModelosIniciais(fichas: List<Ficha>): List<Ficha> {
    val existentes = fichas.mapTo(mutableSetOf()) { it.id }
    return fichas + MODELOS_INICIAIS.filterNot { it.id in existentes }
}

/**
 * Navegação de volta para modelos iniciais somente leitura.
 * Eles nunca entram em Revisar nem gravam rascunho ao sair.
 */
fun voltarDeModeloInicial(tela: String, origem: String): String = when (tela) {
    "Compartilhar com o cliente" -> "Apresentar"
    else -> if (origem in ABAS_PRINCIPAIS) origem else TELA_BIBLIOTECA
}

/** Linha curta com os parâmetros hipotéticos exibida em cada cartão da galeria. */
fun resumoDoModeloInicial(f: Ficha): String {
    val o = runCatching { JSONObject(f.dados) }.getOrNull() ?: return ROTULO_DADOS_ILUSTRATIVOS
    val valor = o.optDouble("valor", 0.0)
    val prazo = o.optInt("prazo", 0)
    val taxa = o.optDouble("taxa", 0.0)
    val taxaTexto = if (f.produto == "Consórcio") "adm. ${formatarTaxaInicial(taxa)}%" else "${formatarTaxaInicial(taxa)}% a.m."
    return "${reais(valor)} · $prazo meses · $taxaTexto"
}

private fun formatarTaxaInicial(valor: Double): String =
    if (valor % 1.0 == 0.0) valor.toInt().toString() else valor.toString().replace('.', ',')

@Composable
fun GaleriaModelosIniciais(
    ocupado: Boolean = false,
    aoApresentar: (Ficha) -> Unit,
    aoDuplicar: (Ficha) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Modelos iniciais", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "Teste controles ao vivo, gráficos, Como calculei e compartilhamento offline com um toque. $ROTULO_DADOS_ILUSTRATIVOS.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MODELOS_INICIAIS.forEach { modelo ->
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "$ROTULO_EXEMPLO_ILUSTRATIVO · $ROTULO_DADOS_ILUSTRATIVOS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(modelo.produto, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(resumoDoModeloInicial(modelo), style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { aoApresentar(modelo) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "Apresentar ${modelo.produto}, $ROTULO_EXEMPLO_ILUSTRATIVO" },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Apresentar")
                        }
                        OutlinedButton(
                            onClick = { aoDuplicar(modelo) },
                            enabled = !ocupado,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "Duplicar modelo de ${modelo.produto}, $ROTULO_EXEMPLO_ILUSTRATIVO" },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Duplicar")
                        }
                    }
                }
            }
        }
    }
}
