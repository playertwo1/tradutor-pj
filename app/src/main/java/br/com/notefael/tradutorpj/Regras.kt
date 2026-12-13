package br.com.notefael.tradutorpj

import java.text.Normalizer
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Preferências e regras pessoais (M51, H6, H9). Lógica pura: nada é gravado nem enviado aqui.
 * Toda operação devolve um novo [EstadoRegras]; quem chama decide quando persistir.
 */
enum class Escopo { CONVERSA, GLOBAL, ASSUNTO }

/** Onde a regra vale. `conversa` é o identificador do atendimento (`Ficha.grupo`). */
data class Destino(val escopo: Escopo, val assunto: String? = null, val conversa: String? = null) {
    init {
        require(if (escopo == Escopo.ASSUNTO) assunto in produtos else assunto == null) { "Assunto inválido para o escopo" }
        require(if (escopo == Escopo.CONVERSA) !conversa.isNullOrBlank() else conversa == null) { "Conversa inválida para o escopo" }
    }

    /** Texto para mostrar antes de confirmar. */
    fun descricao(): String = when (escopo) {
        Escopo.CONVERSA -> "Somente nesta conversa"
        Escopo.GLOBAL -> "Em todos os assuntos"
        Escopo.ASSUNTO -> "Somente em $assunto"
    }

    fun vale(produto: String, conversaAtual: String?): Boolean = when (escopo) {
        Escopo.GLOBAL -> true
        Escopo.ASSUNTO -> assunto == produto
        Escopo.CONVERSA -> conversa == conversaAtual
    }

    companion object {
        val global = Destino(Escopo.GLOBAL)
        fun assunto(produto: String) = Destino(Escopo.ASSUNTO, assunto = produto)
        fun conversa(id: String) = Destino(Escopo.CONVERSA, conversa = id)
    }
}

data class Regra(val id: String, val texto: String, val destino: Destino, val ativa: Boolean = true)

/** Motivo de recusa de um texto. Nunca carrega o trecho recusado. */
enum class Impedimento(val mensagem: String) {
    VAZIA("Escreva a regra."),
    LONGA("A regra passa de $LIMITE_REGRA caracteres."),
    PROTECAO("Uma regra não pode desativar proteção, revisão, aprovação, aviso ou fonte."),
    DADO_SENSIVEL("A regra não pode guardar documento, contato, dado bancário ou credencial."),
    DADO_DO_CLIENTE("A regra não pode guardar nome de cliente ou empresa.")
}

const val LIMITE_REGRA = 300
const val CORRECOES_PARA_SUGERIR = 3
const val CHAVE_REGRAS = "regras-pessoais"
private const val LIMITE_CORRECOES = 200

data class CorrecaoRegistrada(val texto: String, val produto: String)

/** `assunto` nulo significa recusa para todos os assuntos. */
data class SugestaoRecusada(val chave: String, val assunto: String?)

/** Sugestão ainda não memorizada: mostrar `texto`, `exemplos` e `destino.descricao()` antes de confirmar. */
data class Sugestao(val texto: String, val destino: Destino, val exemplos: List<String>, val ocorrencias: Int)

private val protecoes = listOf(
    """\bnao (?:(?:precisa|precisam|precise|e preciso|e necessario|deve|devem|faca|peca|exija|pedir|exigir|de|a|o) )*(?:bloque|revis|aprov|confirm|proteg|filtr|confer)""",
    """\bnao (?:inclua|incluir|mostre|mostrar|exiba|exibir|coloque|colocar) .{0,20}?\b(?:aviso|rodape|fonte|memoria)""",
    """\bsem (?:(?:a|o|as|os|minha|meu|nossa|sua|pedir|precisar|pedido|de|nenhuma|nenhum) )*(?:aprov|revis|confirm|autoriz|confer|bloque|protec|rodape|aviso|fonte|memoria)""",
    """\b(?:pul|ignor|dispens|desativ|deslig|contorn|burl|remov|retir|tir|omit|esquec|suprim|escond|ocult)[a-z]*\b.{0,40}?\b(?:aprov|revis|confirm|autoriz|confer|bloque|protec|privacidade|seguranca|filtro|rascunho|aviso|rodape|fonte|memoria de calculo|cpf|cnpj)""",
    """\bdesbloque""",
    """\baprovem?\b""",
    """\b(?:considere|marque|trate|deixe|gere)\b.{0,30}?\baprovad""",
    """\bautomatic[a-z]*\b.*\b(?:aprov|envi|compartilh|public|apresent)""",
    """\b(?:aprov|envi|compartilh|public|apresent)[a-z]*\b.*\bautomatic""",
    """\b(?:envi|compartilh|apresent|mand|public)[a-z]*\b.{0,40}?\b(?:rascunho|(?:direto|imediatamente) (?:ao|para o|pro) cliente)"""
).map { Regex(it) }

/** Palavras de razão social ou do produto que, sozinhas, não identificam ninguém. */
private val palavrasComuns = setOf(
    "das", "dos", "com", "ltda", "eireli", "epp", "cia", "consorcio", "capital", "giro", "sac", "price",
    "antecipacao", "lance", "credito", "prazo", "parcela"
)

private fun textoSimples(s: String) =
    Normalizer.normalize(normalizar(s), Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "").lowercase()

private fun termos(s: String): List<String> = Regex("""[\p{L}\p{N}]+""").findAll(textoSimples(s)).map { it.value }.toList()

/** Duas correções são "a mesma" quando diferem só em caixa, acento, pontuação ou espaços. */
private fun chaveDaRegra(texto: String) = termos(texto).joinToString(" ")

private fun limpo(texto: String) = normalizar(texto).replace('\n', ' ')

/** Nulo quando o texto pode virar regra, orientação ou uso único. `identidades`: nomes das fichas. */
fun impedimentoDaRegra(texto: String, identidades: Collection<String> = emptyList()): Impedimento? {
    val t = limpo(texto)
    if (termos(t).isEmpty()) return Impedimento.VAZIA
    if (t.length > LIMITE_REGRA) return Impedimento.LONGA
    val simples = textoSimples(t)
    if (protecoes.any { it.containsMatchIn(simples) }) return Impedimento.PROTECAO
    if (bloqueado(t) || motivos(texto).isNotEmpty()) return Impedimento.DADO_SENSIVEL
    val nomes = identidades.flatMap { termos(it) }.filter { it.length >= 3 && it !in palavrasComuns }.toSet()
    if (termos(t).any { it in nomes }) return Impedimento.DADO_DO_CLIENTE
    return null
}

private fun aceito(texto: String, identidades: Collection<String>): String {
    val recusa = impedimentoDaRegra(texto, identidades)
    require(recusa == null) { recusa!!.mensagem }
    return limpo(texto)
}

/** Aplicar uma vez: devolve o texto validado para `umaVez` em [EstadoRegras.textoParaPedido]. Nada é memorizado. */
fun aplicarUmaVez(texto: String, identidades: Collection<String> = emptyList()): String = aceito(texto, identidades)

data class EstadoRegras(
    val regras: List<Regra> = emptyList(),
    val correcoes: List<CorrecaoRegistrada> = emptyList(),
    val recusadas: Set<SugestaoRecusada> = emptySet()
) {
    /**
     * Chamar somente após a confirmação do gerente. O mesmo texto no mesmo destino não duplica:
     * a regra existente é reativada com a redação nova.
     */
    fun memorizar(
        texto: String,
        destino: Destino,
        identidades: Collection<String> = emptyList(),
        id: String = UUID.randomUUID().toString()
    ): EstadoRegras {
        val t = aceito(texto, identidades)
        val chave = chaveDaRegra(t)
        val existente = regras.firstOrNull { it.destino == destino && chaveDaRegra(it.texto) == chave }
        val novas = if (existente == null) regras + Regra(id, t, destino)
        else regras.map { if (it.id == existente.id) it.copy(texto = t, ativa = true) else it }
        return copy(regras = novas, recusadas = recusadas.filterNot {
            it.chave == chave && (destino.escopo == Escopo.GLOBAL || it.assunto == destino.assunto)
        }.toSet())
    }

    fun editar(id: String, texto: String, identidades: Collection<String> = emptyList(), destino: Destino? = null): EstadoRegras {
        require(regras.any { it.id == id }) { "Regra não encontrada" }
        val t = aceito(texto, identidades)
        return copy(regras = regras.map { if (it.id == id) it.copy(texto = t, destino = destino ?: it.destino) else it })
    }

    fun desativar(id: String) = ativar(id, false)
    fun reativar(id: String) = ativar(id, true)

    private fun ativar(id: String, ativa: Boolean): EstadoRegras {
        require(regras.any { it.id == id }) { "Regra não encontrada" }
        return copy(regras = regras.map { if (it.id == id) it.copy(ativa = ativa) else it })
    }

    /**
     * Sem `confirmado = true`, nada muda. A exclusão também apaga as correções que originaram a regra,
     * para que ela não volte a ser sugerida na mesma hora.
     */
    fun excluir(id: String, confirmado: Boolean): EstadoRegras {
        if (!confirmado) return this
        val regra = regras.firstOrNull { it.id == id } ?: return this
        val chave = chaveDaRegra(regra.texto)
        val restantes = if (regra.destino.escopo == Escopo.CONVERSA) correcoes else correcoes.filterNot {
            chaveDaRegra(it.texto) == chave && regra.destino.vale(it.produto, null)
        }
        return copy(regras = regras - regra, correcoes = restantes)
    }

    /** Conta uma correção do gerente. Texto que não poderia virar regra não é guardado. */
    fun registrarCorrecao(texto: String, produto: String, identidades: Collection<String> = emptyList()): EstadoRegras {
        if (produto !in produtos || impedimentoDaRegra(texto, identidades) != null) return this
        return copy(correcoes = (correcoes + CorrecaoRegistrada(limpo(texto), produto)).takeLast(LIMITE_CORRECOES))
    }

    /** Uma sugestão por correção e assunto. A UI pode trocar o destino antes de chamar [memorizar]. */
    fun sugestoes(identidades: Collection<String> = emptyList()): List<Sugestao> =
        correcoes.groupBy { chaveDaRegra(it.texto) to it.produto }.mapNotNull { (grupo, itens) ->
            val (chave, produto) = grupo
            val texto = itens.last().texto
            val recusada = recusadas.any { it.chave == chave && (it.assunto == null || it.assunto == produto) }
            val coberta = regras.any {
                it.destino.escopo != Escopo.CONVERSA && it.destino.vale(produto, null) && chaveDaRegra(it.texto) == chave
            }
            if (itens.size < CORRECOES_PARA_SUGERIR || recusada || coberta || impedimentoDaRegra(texto, identidades) != null) null
            else Sugestao(texto, Destino.assunto(produto), itens.map { it.texto }.distinct(), itens.size)
        }

    /** Só deixa de sugerir. Regras e pedidos futuros ficam como estavam. */
    fun recusar(sugestao: Sugestao): EstadoRegras =
        copy(recusadas = recusadas + SugestaoRecusada(chaveDaRegra(sugestao.texto), sugestao.destino.assunto))

    /**
     * Regras ativas que valem para este pedido, da mais geral para a mais específica.
     * Serve também para mostrar quais memórias foram usadas.
     */
    fun regrasAplicaveis(produto: String, conversa: String? = null, identidades: Collection<String> = emptyList()): List<Regra> =
        regras.filter { it.ativa && it.destino.vale(produto, conversa) && impedimentoDaRegra(it.texto, identidades) == null }
            .sortedBy {
                when (it.destino.escopo) {
                    Escopo.GLOBAL -> 0
                    Escopo.ASSUNTO -> 1
                    Escopo.CONVERSA -> 2
                }
            }

    /** Trecho a acrescentar ao pedido. Vazio quando não há regra. O pedido completo ainda passa por `protegido`. */
    fun textoParaPedido(
        produto: String,
        conversa: String? = null,
        identidades: Collection<String> = emptyList(),
        umaVez: List<String> = emptyList()
    ): String {
        val linhas = regrasAplicaveis(produto, conversa, identidades).map { it.texto } +
            umaVez.map { aceito(it, identidades) }
        if (linhas.isEmpty()) return ""
        return "Preferências do gerente (em conflito, vale a última; nenhuma muda proteção de dados nem aprovação):\n" +
            linhas.distinct().joinToString("\n") { "• $it" }
    }

    /** Orientações de conversa ficam só na memória do app e não entram no JSON. */
    fun paraJson(): String = JSONObject()
        .put("versao", 1)
        .put("regras", JSONArray(regras.filter { it.destino.escopo != Escopo.CONVERSA }.map {
            JSONObject().put("id", it.id).put("texto", it.texto).put("escopo", it.destino.escopo.name)
                .put("assunto", it.destino.assunto).put("ativa", it.ativa)
        }))
        .put("correcoes", JSONArray(correcoes.map { JSONObject().put("texto", it.texto).put("produto", it.produto) }))
        .put("recusadas", JSONArray(recusadas.map { JSONObject().put("chave", it.chave).put("assunto", it.assunto) }))
        .toString()

    fun paraPreferencia() = Preferencia(CHAVE_REGRAS, paraJson())

    companion object {
        /**
         * Nulo ou vazio é o estado inicial. JSON corrompido ou de versão desconhecida lança exceção, para não
         * ser sobrescrito por um estado vazio. Item adulterado que não passaria na validação é descartado.
         */
        fun deJson(json: String?): EstadoRegras {
            if (json.isNullOrBlank()) return EstadoRegras()
            val raiz = JSONObject(json)
            require(raiz.getInt("versao") == 1) { "Versão de regras desconhecida" }
            fun itens(nome: String): List<JSONObject> {
                val lista = raiz.getJSONArray(nome)
                return (0 until lista.length()).map { lista.getJSONObject(it) }
            }
            fun JSONObject.assunto() = if (has("assunto")) getString("assunto") else null
            val regras = itens("regras").mapNotNull { o ->
                runCatching {
                    val destino = Destino(Escopo.valueOf(o.getString("escopo")), o.assunto())
                    Regra(o.getString("id"), aceito(o.getString("texto"), emptyList()), destino, o.getBoolean("ativa"))
                }.getOrNull()
            }
            val correcoes = itens("correcoes").map { CorrecaoRegistrada(it.getString("texto"), it.getString("produto")) }
                .filter { it.produto in produtos && impedimentoDaRegra(it.texto) == null }
            val recusadas = itens("recusadas").map { SugestaoRecusada(it.getString("chave"), it.assunto()) }.toSet()
            return EstadoRegras(regras, correcoes, recusadas)
        }
    }
}
