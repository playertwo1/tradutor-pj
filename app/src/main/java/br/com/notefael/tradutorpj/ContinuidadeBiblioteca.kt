package br.com.notefael.tradutorpj

import java.time.LocalDate

/*
 * M52 + M53 · Liga Modelos.kt e Colecoes.kt à Biblioteca (H1, H5, H9, D7). Lógica pura, sem Android, rede, Room ou arquivo.
 * Nada aqui grava HTML, muda aprovação ou chama a IA: a cópia sempre nasce rascunho e a nova geração é uma ação à parte.
 */

/** Os três caminhos de M52.2, com o texto que a tela mostra ao lado de cada um. */
enum class EscolhaReuso(val rotulo: String, val explicacao: String, val caminho: CaminhoReuso) {
    REUTILIZAR(
        "Reutilizar estrutura",
        "Leva só a estrutura. Textos, valores, cliente e notas começam neutros.",
        CaminhoReuso.REUTILIZAR_ESTRUTURA,
    ),
    ADAPTAR(
        "Adaptar cópia",
        "Mantém textos sem número e troca valores e cliente. Revise tudo antes de aprovar.",
        CaminhoReuso.ADAPTAR_COPIA,
    ),
    DO_ZERO("Criar do zero", "Nada de outro atendimento é levado.", CaminhoReuso.DO_ZERO),
}

/** Sugestões já justificadas, ou o motivo de não haver nenhuma. */
data class PainelModelos(val sugestoes: List<EstruturaSugerida>, val aviso: String?)

/** Campos separados por vírgula, ponto e vírgula ou linha. Sem texto, não filtra por campo. */
fun camposDoTexto(texto: String): Set<String> =
    texto.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/**
 * M52.1. Só aprovados e só do produto escolhido. Com a memória desligada nada de outro atendimento aparece,
 * mesmo que o acervo tenha estruturas parecidas (o `grupoAtual` é a única exceção, como em [sugerirEstruturas]).
 */
fun painelDeModelos(
    fichas: List<Ficha>,
    produto: String,
    camposTexto: String,
    memoriaLigada: Boolean,
    grupoAtual: String? = null,
): PainelModelos {
    if (produto.isBlank()) return PainelModelos(emptyList(), "Escolha o produto para ver estruturas parecidas.")
    if (!memoriaLigada && grupoAtual == null) {
        val iniciais = sugerirEstruturas(fichas.filter(::ehModeloInicial), PedidoDeReuso(produto, camposDoTexto(camposTexto)), false, null)
        if (iniciais.isEmpty()) {
            return PainelModelos(emptyList(), "Memória desligada: nenhuma sugestão de outro atendimento. Você pode criar do zero.")
        }
        return PainelModelos(iniciais, "Memória desligada: exibindo apenas modelos iniciais ilustrativos.")
    }
    val sugestoes = sugerirEstruturas(fichas, PedidoDeReuso(produto, camposDoTexto(camposTexto)), memoriaLigada, grupoAtual)
    val aviso = if (sugestoes.isEmpty()) "Nenhuma estrutura aprovada deste produto no acervo. Você pode criar do zero." else null
    return PainelModelos(sugestoes, aviso)
}

/** Produtos que têm ao menos um aprovado para servir de base, na ordem de aparição. */
fun produtosComEstrutura(fichas: List<Ficha>): List<String> = fichas.filter { it.aprovada }.map { it.produto }.distinct()

/** O que a tela mostra depois de pedir a cópia. `rascunho` só existe quando a cópia foi criada. */
data class ResumoReuso(val titulo: String, val linhas: List<String>, val rascunho: Ficha?, val recusado: Boolean)

/** M52.2 e M52.3: avisos da cópia e o que precisa ser revalidado antes da nova geração. */
fun resumoDoReuso(r: ResultadoReuso): ResumoReuso = when (r) {
    is ResultadoReuso.DoZero ->
        ResumoReuso("Novo explicador do zero", listOf("Nada de outro atendimento é levado."), null, false)
    is ResultadoReuso.Recusado -> ResumoReuso("Não foi possível copiar", listOf(r.motivo), null, true)
    is ResultadoReuso.Criado -> {
        val v = r.revalidacao
        val linhas = r.avisos +
            v.referencias.map { "Referência: $it" } +
            v.limites.map { "Limite: $it" } +
            v.dependencias.map { "Dependência: $it" } +
            "Nada foi consultado nem gerado. Revalide as fontes e gere o novo rascunho pelo pedido; só a sua aprovação libera apresentar."
        ResumoReuso("Rascunho criado", linhas, r.ficha, false)
    }
}

fun rotuloDaSituacao(s: SituacaoRevisao): String = when (s) {
    SituacaoRevisao.RASCUNHO -> "Rascunho"
    SituacaoRevisao.APROVADO -> "Aprovado"
    SituacaoRevisao.DESATUALIZADO -> "Desatualizado"
}

/** Linha de recente: produto, cliente, revisão, situação e a ação diferenciada (M53.2). */
fun rotuloRecente(r: Recente, hoje: LocalDate = LocalDate.now()): String =
    "${r.ficha.produto} · ${r.ficha.cliente} · v${r.ficha.versao} · ${rotuloDaSituacao(situacaoDaFicha(r.ficha, hoje))} · ${r.acao.rotulo}"

/**
 * Recentes que respeitam a busca, o produto, a data, a coleção e os favoritos da Biblioteca. A situação não filtra:
 * aprovado, rascunho e desatualizado aparecem, cada um com a própria ação. Mesma ordem e mesma versão de [recentes].
 */
fun recentesFiltrados(
    fichas: List<Ficha>,
    favoritos: Set<String>,
    estado: EstadoColecoes,
    filtro: FiltroColecao,
    hoje: LocalDate,
    limite: Int = 5,
): List<Recente> =
    filtrarBiblioteca(fichas, favoritos, estado, filtro.copy(situacao = null), hoje)
        .sortedByDescending { it.ficha.data }
        .take(limite.coerceAtLeast(0))
        .map { Recente(it.ficha, it.acao) }

/** Grava só o rascunho novo. `cliente` em branco usa o nome neutro; valores nunca vêm da origem. */
fun Biblioteca.copiarComoRascunho(escolha: EscolhaReuso, origem: Ficha, cliente: String): ResultadoReuso =
    if (cliente.isBlank()) reusarNoAcervo(escolha.caminho, origem)
    else reusarNoAcervo(escolha.caminho, origem, cliente.trim())
