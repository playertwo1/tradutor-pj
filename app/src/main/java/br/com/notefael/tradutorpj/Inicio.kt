package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Boas-vindas (antes do uso) e Início (H5) são telas diferentes. */
const val TELA_BOAS_VINDAS = "Boas-vindas"
const val TELA_INICIO = "Início"
const val TELA_BIBLIOTECA = "Biblioteca"
const val TELA_COLECOES = "Coleções"
const val TELA_LIXEIRA = "Lixeira"

/** O rótulo da navegação é Ajustes; a tela já se chama Configurações. */
const val TELA_AJUSTES = "Configurações"
const val CHAVE_MODO = "modo"
const val CHAVE_FAVORITOS = "favoritos"

/** Três modos de criação (H4). Automático é a preferência padrão, não um quarto modo. */
val MODOS_PEDIDO = listOf("Rápido", "Conversacional", "Detalhado")
val ABAS_PRINCIPAIS = setOf(TELA_INICIO, TELA_BIBLIOTECA, TELA_AJUSTES)
val TELAS_DE_FICHA = setOf("Detalhe", "Revisar", "Apresentar", "Compartilhar com o cliente", "Ajustar pedido")
private val TELAS_SO_APROVADO = setOf("Apresentar", "Compartilhar com o cliente")

/** Preferência dos próximos pedidos. O modo da conversa aberta é outro valor. */
fun modoPersistido(valor: String?) = preferenciaGravada(valor)

/** R7: o autor liberou ChatGPT e Gemini em 22/12/2026. O pacote de teste (.qa) segue sem login real. */
fun loginRealLiberado(pacote: String) = !pacote.endsWith(".qa")

/**
 * Primeira abertura sem sessão cai nas boas-vindas.
 * Sessão vencida não força login: Início e Biblioteca seguem alcançáveis.
 */
fun destinoInicial(estado: Estado, acervoVazio: Boolean): String = when (estado) {
    is Estado.Ativa, is Estado.Entrando, Estado.Expirada -> TELA_INICIO
    Estado.Ausente, Estado.Recusada -> if (acervoVazio) TELA_BOAS_VINDAS else TELA_INICIO
}

@Immutable
data class CartaoInicio(
    val id: String,
    val grupo: String,
    val produto: String,
    val cliente: String,
    val versao: Int,
    val data: Long,
    val aprovada: Boolean,
    val favorito: Boolean
)

@Immutable
data class SecoesInicio(
    val rascunhos: List<CartaoInicio>,
    val favoritos: List<CartaoInicio>,
    val aprovados: List<CartaoInicio>
) {
    val temAlguma get() = rascunhos.isNotEmpty() || favoritos.isNotEmpty() || aprovados.isNotEmpty()
}

fun cartaoDe(f: Ficha) = CartaoInicio(f.id, f.grupo, f.produto, f.cliente, f.versao, f.data, f.aprovada, false)

private fun secoesInicioDeFichas(lista: List<Ficha>, favoritos: Set<String>): SecoesInicio = secoesInicio(lista.map { cartaoDe(it) }, favoritos)

@Composable
internal fun lembrarSecoesInicio(
    lista: List<Ficha>,
    favoritos: Set<String>,
    derivar: (List<Ficha>, Set<String>) -> SecoesInicio = ::secoesInicioDeFichas
): SecoesInicio = remember(lista, favoritos) { derivar(lista, favoritos) }

/** Um grupo pode ter rascunho novo e aprovado antigo ao mesmo tempo. Os dois aparecem, cada um com o próprio selo. */
fun secoesInicio(itens: List<CartaoInicio>, favoritos: Set<String>): SecoesInicio {
    fun ultimas(filtro: (CartaoInicio) -> Boolean) = itens.filter(filtro)
        .groupBy { it.grupo }
        .values
        .map { grupo -> grupo.maxWith(compareBy<CartaoInicio> { it.versao }.thenBy { it.data }) }
        .map { it.copy(favorito = it.grupo in favoritos) }
        .sortedByDescending { it.data }
    val aprovados = ultimas { it.aprovada }
    val versaoAprovada = aprovados.associate { it.grupo to it.versao }
    val rascunhos = ultimas { !it.aprovada }.filter { rascunho ->
        val aprovada = versaoAprovada[rascunho.grupo]
        aprovada == null || rascunho.versao > aprovada
    }
    val favoritosLista = (rascunhos + aprovados)
        .filter { it.favorito }
        .groupBy { it.grupo }
        .values
        .map { grupo -> grupo.maxBy { it.data } }
        .sortedByDescending { it.data }
    return SecoesInicio(rascunhos, favoritosLista, aprovados)
}

/** D7: rascunho não oferece apresentar nem compartilhar. Favorito não muda essa regra. */
fun atalhosDeApresentacao(aprovada: Boolean): List<String> = if (aprovada) listOf("Apresentar", "Compartilhar") else emptyList()

fun destinoDoCartao(aprovada: Boolean, pedido: String): String {
    if (!aprovada) return "Revisar"
    return when (pedido) {
        "Apresentar" -> "Apresentar"
        "Compartilhar" -> "Compartilhar com o cliente"
        else -> "Revisar"
    }
}

fun lerFavoritos(valor: String?) = valor?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

fun gravarFavoritos(ids: Set<String>) = ids.filter { it.isNotBlank() }.sorted().joinToString("\n")

data class Retomada(
    val tela: String,
    val fichaId: String,
    val revisaoId: String,
    val busca: String,
    val origem: String
)

/**
 * Reabre a mesma ficha e a mesma revisão. Se o id sumiu, volta ao Início sem inventar outra ficha.
 * Apresentar ou compartilhar de um rascunho cai na revisão, ainda com o mesmo id.
 */
fun retomar(salva: Retomada, aprovadas: Map<String, Boolean>): Retomada {
    if (salva.tela !in TELAS_DE_FICHA) return salva
    val aprovada = aprovadas[salva.fichaId] ?: return salva.copy(tela = TELA_INICIO, fichaId = "", revisaoId = "")
    if (!aprovada && salva.tela in TELAS_SO_APROVADO) return salva.copy(tela = "Revisar")
    return salva
}

/** Voltar troca a tela e conserva o id e a busca. A busca da biblioteca sobrevive ao favorito. */
fun voltarSemCopia(atual: Retomada, retomarErro: Boolean, temAjuste: Boolean): Retomada {
    val destino = when (atual.tela) {
        "Conectando" -> if (retomarErro) "Erro" else TELA_BOAS_VINDAS
        "Confira antes de gerar" ->
            if (atual.origem == TELA_INICIO) TELA_INICIO else "Novo explicador"
        "Gerando", "Erro" -> if (temAjuste) "Ajustar pedido" else "Confira antes de gerar"
        "Apresentar", "Compartilhar com o cliente", "Ajustar pedido" -> "Revisar"
        "Novo explicador", "Detalhe", "Revisar", TELA_COLECOES, TELA_LIXEIRA ->
            if (atual.origem in ABAS_PRINCIPAIS) atual.origem else TELA_BIBLIOTECA
        else -> if (atual.tela in ABAS_PRINCIPAIS) atual.tela else TELA_BIBLIOTECA
    }
    return atual.copy(
        tela = destino,
        revisaoId = if (destino in TELAS_DE_FICHA) atual.revisaoId else ""
    )
}

/** Edição de um aprovado, fora da saída, vira outro rascunho. Sair não copia. */
fun criaCopiaAoReceberSnapshot(saindo: Boolean, aprovada: Boolean, conteudoMudou: Boolean) = !saindo && aprovada && conteudoMudou

/** A WebView pode disparar o snapshot depois do toque em voltar. Fora da ficha, isso não grava. */
fun ignorarSnapshotDaFicha(saindo: Boolean, tela: String) = saindo || tela !in TELAS_DE_FICHA

@Composable
fun PainelDoModo(
    efeito: EfeitoModo,
    pendente: String,
    aoPropor: (String) -> Unit,
    aoConfirmar: () -> Unit
) {
    val origem = when (efeito.origem) {
        ORIGEM_AUTOMATICA -> "escolha automática"
        ORIGEM_PREFERENCIA -> "preferência do gerente"
        ORIGEM_MANUAL -> "troca confirmada"
        else -> "instrução no texto"
    }
    Text("Preferência para novos pedidos: ${efeito.preferencia}")
    Text("Modo desta conversa: ${efeito.modo} · $origem", fontWeight = FontWeight.Bold)
    efeito.confirmacao?.let { Text(it) }
    if (efeito.sugestao != null) Text("Sugestão: ${efeito.sugestao}. Só muda se você confirmar.")
    Text("Trocar o modo desta conversa")
    Escolha(MODOS_PEDIDO, pendente.ifBlank { efeito.modo }) { escolhido ->
        aoPropor(if (escolhido == efeito.modo) "" else escolhido)
    }
    if (pendente.isNotBlank() && pendente != efeito.modo) {
        Text("$pendente fica pendente. Até a confirmação continua ${efeito.modo}.")
        BotaoSecundario("Confirmar modo $pendente", acao = aoConfirmar)
    }
    if (efeito.plano.hipoteses.isNotEmpty()) {
        TituloSecao("Hipóteses assumidas")
        efeito.plano.hipoteses.forEach { Text("· $it") }
    }
    // M67.1: uma pergunta por vez.
    efeito.plano.perguntas.firstOrNull()?.let {
        TituloSecao("Falta responder")
        Text("· ${perguntaNaTela(it, efeito.campos)}")
    }
    if (efeito.plano.questionario.isNotEmpty()) {
        TituloSecao("Questionário")
        efeito.plano.questionario.forEach { Text("· $it") }
    }
    if (efeito.plano.cenarios.isNotEmpty() || efeito.plano.rotulosCenarios.isNotEmpty()) {
        TituloSecao("Cenários")
        efeito.plano.cenarios.forEach { Text("· ${it.nome}") }
        efeito.plano.rotulosCenarios.forEach { Text("· $it") }
    }
    if (efeito.plano.pesquisa.isNotBlank()) Text(efeito.plano.pesquisa)
    if (efeito.plano.riscos.isNotBlank()) Text(efeito.plano.riscos)
}

@Composable
fun BarraPrincipal(tela: String, aoEscolher: (String) -> Unit) {
    NavigationBar {
        for ((id, rotulo) in listOf(TELA_INICIO to "Início", TELA_BIBLIOTECA to "Biblioteca", TELA_AJUSTES to "Ajustes")) {
            val selecionada = tela == id
            NavigationBarItem(
                selected = selecionada,
                onClick = { aoEscolher(id) },
                icon = { Icon(iconeDaAba(id, selecionada), contentDescription = null) },
                label = { Text(rotulo) }
            )
        }
    }
}

@Composable
fun ListaInicio(
    secoes: SecoesInicio,
    corRascunho: Color,
    aoAbrir: (CartaoInicio) -> Unit,
    aoAtalho: (CartaoInicio, String) -> Unit,
    aoFavorito: (CartaoInicio) -> Unit
) {
    for ((titulo, itens) in listOf("Rascunhos" to secoes.rascunhos, "Favoritos" to secoes.favoritos, "Aprovados" to secoes.aprovados)) {
        if (itens.isNotEmpty()) {
            TituloSecao(titulo)
            for (item in itens) {
                key("$titulo:${item.id}") {
                    val dataFormatada = remember(item.data) { rotuloData(item.data) }
                    Card(onClick = { aoAbrir(item) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.produto, style = MaterialTheme.typography.titleLarge)
                            Text(item.cliente)
                            Text(dataFormatada, style = MaterialTheme.typography.bodySmall)
                            val selo = if (item.aprovada) "Aprovado · offline" else "Rascunho · Revisar"
                            Text(
                                if (item.favorito) "Favorito · $selo" else selo,
                                color = if (item.aprovada) MaterialTheme.colorScheme.primary else corRascunho,
                                fontWeight = FontWeight.Bold
                            )
                            BarraAcoesCartao {
                                BotaoTerciario(
                                    if (item.favorito) "Remover dos favoritos" else "Favoritar",
                                    modifier = Modifier
                                ) { aoFavorito(item) }
                                for (nome in atalhosDeApresentacao(item.aprovada)) {
                                    BotaoTerciario(nome, modifier = Modifier) { aoAtalho(item, nome) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
