package br.com.notefael.tradutorpj

import java.util.UUID

/*
 * M09 · Conversa e revisões preservadas (Kotlin puro).
 * Revisões são imutáveis e ligadas a um atendimento (H9). Um ajuste nunca altera uma revisão existente: cria outra,
 * com `origemId`. Tentativas inválidas não viram revisão, então reiniciar no meio de um ajuste recupera a última válida.
 *
 * Integração (feita pelo coordenador, não aqui): implementar RepositorioRevisoes sobre Room ou arquivos do app e
 * trocar o estado `remember` da tela por Historico + Pedidos. RepositorioMemoria serve aos testes.
 */

data class Cenario(val nome: String, val valores: Map<String, Double>) {
    init {
        require(nome.isNotBlank() && nome.length <= 120) { "Nome de cenário inválido" }
        require(valores.size <= 64 && valores.values.all { it.isFinite() }) { "Valores do cenário inválidos" }
    }
}

/** Conteúdo de uma revisão. `valores` reúne taxas, prazos e controles; `premissas` guarda as hipóteses declaradas. */
data class Conteudo(
    val texto: String,
    val premissas: List<String>,
    val valores: Map<String, Double>,
    val cenarios: List<Cenario>,
) {
    init {
        require(texto.isNotBlank() && texto.length <= 20_000) { "Texto inválido" }
        require(premissas.size <= 32 && premissas.all { it.isNotBlank() && it.length <= 500 }) { "Premissas inválidas" }
        require(valores.size <= 64 && valores.values.all { it.isFinite() }) { "Valores inválidos" }
        require(cenarios.size <= 16) { "Cenários demais" }
    }
}

data class Revisao(
    val id: String,
    val atendimentoId: String,
    val numero: Int,
    val origemId: String?,
    val conteudo: Conteudo,
)

/** Pedido pontual de ajuste. Cada tipo define o que deve permanecer constante. */
sealed class Ajuste(val pedido: String) {
    init {
        require(pedido.isNotBlank() && pedido.length <= 1_000) { "Pedido de ajuste inválido" }
    }

    /** "Mude só a linguagem": texto pode mudar; valores, premissas e cenários permanecem. */
    class SoLinguagem(pedido: String) : Ajuste(pedido)

    /** "Adicione um cenário": acrescenta ao fim; valores, premissas e cenários anteriores permanecem. */
    class NovoCenario(pedido: String, val cenario: Cenario) : Ajuste(pedido)

    /** Nomes dos campos que o ajuste não pode alterar, para o pedido à IA e para a conferência. */
    fun camposConstantes(origem: Conteudo): Set<String> = origem.valores.keys.map { "valor:$it" }.toSet() + "premissas" + "cenarios"

    /** Conteúdo esperado, exceto o texto, depois do ajuste. */
    internal fun cenariosEsperados(origem: Conteudo): List<Cenario> = when (this) {
        is SoLinguagem -> origem.cenarios
        is NovoCenario -> origem.cenarios + cenario
    }
}

data class Mudanca(val campo: String, val antes: String, val depois: String)

interface RepositorioRevisoes {
    fun gravar(revisao: Revisao)
    fun listar(atendimentoId: String): List<Revisao>
    fun aprovada(atendimentoId: String): String?
    fun marcarAprovada(atendimentoId: String, revisaoId: String)
}

class RepositorioMemoria : RepositorioRevisoes {
    private val revisoes = HashMap<String, MutableList<Revisao>>()
    private val aprovadas = HashMap<String, String>()

    @Synchronized override fun gravar(revisao: Revisao) {
        revisoes.getOrPut(revisao.atendimentoId) { mutableListOf() }.add(revisao)
    }

    @Synchronized override fun listar(atendimentoId: String): List<Revisao> = revisoes[atendimentoId]?.toList() ?: emptyList()

    @Synchronized override fun aprovada(atendimentoId: String): String? = aprovadas[atendimentoId]

    @Synchronized override fun marcarAprovada(atendimentoId: String, revisaoId: String) {
        require(revisoes[atendimentoId]?.any { it.id == revisaoId } == true) { "Revisão desconhecida" }
        aprovadas[atendimentoId] = revisaoId
    }
}

/** Histórico de um atendimento. Nenhuma operação altera ou apaga revisão existente. */
class Historico(
    private val repositorio: RepositorioRevisoes,
    val atendimentoId: String,
    private val novoId: () -> String = { UUID.randomUUID().toString() },
) {
    init {
        require(atendimentoId.isNotBlank()) { "Atendimento inválido" }
    }

    fun revisoes(): List<Revisao> = repositorio.listar(atendimentoId).sortedBy { it.numero }

    /** Última revisão válida. É o que a tela reabre depois de uma reinicialização. */
    fun ultimaValida(): Revisao = revisoes().lastOrNull() ?: throw IllegalStateException("Atendimento sem revisão")

    /** Reabre uma revisão sem alterá-la nem trocar a última válida. */
    fun reabrir(id: String): Revisao = revisoes().firstOrNull { it.id == id } ?: throw IllegalArgumentException("Revisão desconhecida")

    /** Primeira revisão do atendimento: origem nula. */
    fun iniciar(conteudo: Conteudo): Revisao {
        check(revisoes().isEmpty()) { "Atendimento já iniciado" }
        return Revisao(novoId(), atendimentoId, 1, null, conteudo).also { repositorio.gravar(it) }
    }

    /**
     * Registra a proposta do gerador como nova revisão, se respeitar os campos constantes do ajuste.
     * Falha sem gravar nada quando a proposta altera o que devia permanecer.
     */
    fun ajustar(origem: Revisao, ajuste: Ajuste, proposta: Conteudo): Revisao {
        require(reabrir(origem.id) == origem) { "Origem não corresponde à revisão guardada" }
        require(proposta.valores == origem.conteudo.valores) { "O ajuste alterou valores que deviam permanecer" }
        require(proposta.premissas == origem.conteudo.premissas) { "O ajuste alterou premissas que deviam permanecer" }
        require(proposta.cenarios == ajuste.cenariosEsperados(origem.conteudo)) { "O ajuste alterou cenários além do pedido" }
        val numero = revisoes().maxOf { it.numero } + 1
        return Revisao(novoId(), atendimentoId, numero, origem.id, proposta).also { repositorio.gravar(it) }
    }

    fun aprovar(id: String) {
        reabrir(id)
        repositorio.marcarAprovada(atendimentoId, id)
    }

    /** Revisão aprovada. Nunca é substituída por um ajuste posterior. */
    fun aprovada(): Revisao? = repositorio.aprovada(atendimentoId)?.let { reabrir(it) }

    /** Diferenças entre duas revisões do mesmo atendimento: texto, premissas, valores e cenários. */
    fun comparar(antes: Revisao, depois: Revisao): List<Mudanca> {
        require(antes.atendimentoId == atendimentoId && depois.atendimentoId == atendimentoId) { "Revisões de outro atendimento" }
        val a = antes.conteudo
        val b = depois.conteudo
        val saida = mutableListOf<Mudanca>()
        if (a.texto != b.texto) saida += Mudanca("texto", a.texto, b.texto)
        if (a.premissas != b.premissas) saida += Mudanca("premissas", a.premissas.joinToString("; "), b.premissas.joinToString("; "))
        for (chave in (a.valores.keys + b.valores.keys).sorted()) {
            if (a.valores[chave] != b.valores[chave]) saida += Mudanca("valor:$chave", a.valores[chave]?.toString() ?: "—", b.valores[chave]?.toString() ?: "—")
        }
        if (a.cenarios != b.cenarios) saida += Mudanca("cenarios", a.cenarios.joinToString { it.nome }, b.cenarios.joinToString { it.nome })
        return saida
    }

    /**
     * Único texto que sai do aparelho num ajuste: pedido, texto atual, premissas, constantes e nomes dos cenários
     * da própria revisão. Nada de outro atendimento.
     */
    fun contextoDoAjuste(origem: Revisao, ajuste: Ajuste): String {
        require(reabrir(origem.id) == origem) { "Origem não corresponde à revisão guardada" }
        val c = origem.conteudo
        val orientacao = when (ajuste) {
            is Ajuste.SoLinguagem ->
                "Orientação do ajuste: melhore apenas a clareza, a empatia e a didática do texto para o cliente PJ, traduzindo jargões sem perder precisão, mantendo todos os números, premissas e cenários exatamente iguais e sem inventar dados, tributos ou regras."
            is Ajuste.NovoCenario ->
                "Orientação do ajuste: acrescente somente o novo cenário solicitado ao fim da lista, com premissas explícitas, fórmula e cálculo passo a passo coerentes, preservando intactos todos os valores base, premissas e cenários existentes."
        }
        return buildString {
            appendLine("Pedido de ajuste: ${ajuste.pedido}")
            appendLine(orientacao)
            appendLine("Revisão de origem: ${origem.numero}")
            appendLine("Texto atual: ${c.texto}")
            appendLine("Premissas: ${c.premissas.joinToString("; ")}")
            appendLine("Não altere: ${ajuste.camposConstantes(c).sorted().joinToString(", ")}")
            for ((k, v) in c.valores.toSortedMap()) appendLine("$k = $v")
            append("Cenários existentes: ${c.cenarios.joinToString { it.nome }}")
            if (ajuste is Ajuste.NovoCenario) {
                append("\nCenário a acrescentar: ${ajuste.cenario.nome}")
                if (ajuste.cenario.valores.isNotEmpty()) {
                    val valoresNovo = ajuste.cenario.valores.toSortedMap().entries.joinToString(", ") { "${it.key} = ${it.value}" }
                    append(" ($valoresNovo)")
                }
            }
        }
    }
}

/**
 * Controle de pedidos em andamento (M09.4). Só o pedido corrente do atendimento ativo é aceito, uma única vez.
 * Cancelar, iniciar outro pedido ou trocar de atendimento invalida o anterior. Uma resposta tardia devolve `false`.
 */
class Pedidos {
    data class Pedido(val atendimentoId: String, val sequencia: Long)

    private var ativo: String? = null
    private var atual: Pedido? = null
    private var sequencia = 0L

    @Synchronized fun ativar(atendimentoId: String) {
        require(atendimentoId.isNotBlank()) { "Atendimento inválido" }
        ativo = atendimentoId
        atual = null
        sequencia++
    }

    @Synchronized fun iniciar(): Pedido {
        val id = checkNotNull(ativo) { "Nenhum atendimento ativo" }
        sequencia++
        return Pedido(id, sequencia).also { atual = it }
    }

    @Synchronized fun cancelar() {
        atual = null
        sequencia++
    }

    /** Verdadeiro uma única vez, para o pedido corrente do atendimento ativo. */
    @Synchronized fun aceitar(pedido: Pedido): Boolean {
        if (atual != pedido || pedido.atendimentoId != ativo) return false
        atual = null
        return true
    }
}
