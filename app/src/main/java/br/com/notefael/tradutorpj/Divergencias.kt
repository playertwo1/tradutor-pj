package br.com.notefael.tradutorpj

import org.json.JSONObject

/*
 * M28 · Divergências e debate (Kotlin puro). Trabalha sobre uma cópia dos dados do explicador: a versão inicial
 * nunca é alterada. Nada aqui aprova, envia ou grava revisão (D7).
 */

enum class Tratamento { BLOQUEAR, CONFIRMAR_PREMISSA, OFERECER_RISCO, SUGESTAO, NOTA }

enum class Gravidade(val tratamento: Tratamento) {
    CRITICO(Tratamento.BLOQUEAR),
    ALTO(Tratamento.CONFIRMAR_PREMISSA),
    MEDIO(Tratamento.OFERECER_RISCO),
    BAIXO(Tratamento.SUGESTAO),
    INFORMATIVO(Tratamento.NOTA),
}

/** `diferenca.campo` é uma chave dos dados do explicador; nula quando o achado não propõe mudança. */
data class AchadoAuditoria(
    val id: String,
    val gravidade: Gravidade,
    val achado: String,
    val justificativa: String,
    val referencia: String,
    val diferenca: Mudanca? = null,
)

private val CAMPOS_NUMERICOS = setOf("valor", "prazo", "taxa", "reserva", "lance", "resultado")
private val CAMPOS_AJUSTAVEIS = CAMPOS_NUMERICOS + setOf("explicacao", "risco", "fonte", "formula", "calculo")

/** Validações repetidas sobre a cópia. `laudo` é nulo quando o produto não tem conferência matemática. */
data class Validacao(val formatoValido: Boolean, val privacidadeLivre: Boolean, val laudo: LaudoConferencia?) {
    val passou = formatoValido && privacidadeLivre && laudo?.classificacao != ClassificacaoConferencia.Inconsistencia
}

enum class Situacao { PENDENTE, APLICADO, MANTIDO }

class Auditoria(
    parecer: Parecer,
    revisao: Revisao,
    private val produto: String,
    val dadosIniciais: String,
) {
    val achados: List<AchadoAuditoria> = parecer.achados.toList()
    private val situacoes = achados.associate { it.id to Situacao.PENDENTE }.toMutableMap()

    /** Cópia de trabalho. */
    var dados: String = dadosIniciais
        private set

    init {
        require(parecer.valePara(revisao)) { "Parecer de outra revisão" }
        require(situacoes.size == achados.size) { "Achados com identificador repetido" }
    }

    fun situacao(id: String): Situacao = situacoes.getValue(achado(id).id)

    private fun achado(id: String) = achados.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Achado desconhecido")

    fun validacao(): Validacao {
        val o = runCatching { JSONObject(dados) }.getOrNull()
        val formato = o != null && runCatching { validar(o) }.isSuccess
        val livre = o != null && CAMPOS_AJUSTAVEIS.none { it !in CAMPOS_NUMERICOS && bloqueado(o.optString(it)) }
        return Validacao(formato, livre, laudoParaRevisao(produto, dados))
    }

    fun diferencas(): List<Mudanca> {
        val a = JSONObject(dadosIniciais)
        val b = JSONObject(dados)
        return CAMPOS_AJUSTAVEIS.sorted().mapNotNull { k ->
            val antes = a.opt(k)?.toString() ?: "—"
            val depois = b.opt(k)?.toString() ?: "—"
            if (antes == depois) null else Mudanca(k, antes, depois)
        }
    }

    private fun conferida(m: Mudanca): Any {
        require(m.campo in CAMPOS_AJUSTAVEIS) { "Campo não ajustável" }
        if (m.campo !in CAMPOS_NUMERICOS) return protegido(m.depois) { m.depois }
        val n = m.depois.toDoubleOrNull()
        require(n != null && n.isFinite()) { "Número inválido" }
        return n
    }

    private fun gravar(campo: String, valor: Any) {
        dados = JSONObject(dados).put(campo, valor).toString()
    }

    /** Aceite isolado: aplica a diferença na cópia. Crítico, alto e médio só andam um a um. */
    fun aceitar(id: String) {
        val a = achado(id)
        check(situacoes[id] == Situacao.PENDENTE) { "Achado já decidido" }
        val m = checkNotNull(a.diferenca) { "Achado sem diferença proposta" }
        gravar(m.campo, conferida(m))
        situacoes[id] = Situacao.APLICADO
    }

    /** Em lote só sugestões (baixo e informativo). Os demais são ignorados. Devolve os ids aplicados. */
    fun aceitarEmLote(ids: Collection<String> = achados.map { it.id }): List<String> {
        val alvos = achados.filter {
            it.id in ids && it.diferenca != null && situacoes[it.id] == Situacao.PENDENTE &&
                (it.gravidade == Gravidade.BAIXO || it.gravidade == Gravidade.INFORMATIVO)
        }
        // Valida tudo antes de gravar: um item recusado não deixa o lote pela metade.
        val valores = alvos.map { it.diferenca!!.campo to conferida(it.diferenca) }
        valores.forEach { (campo, valor) -> gravar(campo, valor) }
        alvos.forEach { situacoes[it.id] = Situacao.APLICADO }
        return alvos.map { it.id }
    }

    /** Alto: o gerente confirma a premissa como está. */
    fun confirmarPremissa(id: String) = manter(id, Gravidade.ALTO)

    /** Médio: acrescenta o achado ao campo de risco da cópia. */
    fun incluirRisco(id: String) {
        val a = achado(id)
        check(a.gravidade == Gravidade.MEDIO && situacoes[id] == Situacao.PENDENTE) { "Inclusão de risco não se aplica" }
        val novo = (JSONObject(dados).optString("risco") + " " + a.achado).trim()
        gravar("risco", protegido(novo) { novo })
        situacoes[id] = Situacao.APLICADO
    }

    /** Dispensa médio, baixo ou informativo. Crítico nunca é dispensado. */
    fun dispensar(id: String) {
        val g = achado(id).gravidade
        check(g != Gravidade.CRITICO && g != Gravidade.ALTO) { "Exige decisão própria" }
        manter(id, g)
    }

    private fun manter(id: String, gravidade: Gravidade) {
        check(achado(id).gravidade == gravidade && situacoes[id] == Situacao.PENDENTE) { "Decisão não se aplica" }
        situacoes[id] = Situacao.MANTIDO
    }

    /** O que impede seguir para a aprovação. Crítico aplicado só sai da lista se a cópia passar nas validações. */
    fun bloqueios(): List<AchadoAuditoria> {
        val passou = validacao().passou
        return achados.filter {
            val pendente = situacoes[it.id] == Situacao.PENDENTE
            when (it.gravidade) {
                Gravidade.CRITICO -> pendente || !passou
                Gravidade.ALTO -> pendente
                else -> false
            }
        }
    }

    /** Divergências ainda sem decisão: continuam visíveis, inclusive depois de debate inconclusivo. */
    fun divergencias(): List<AchadoAuditoria> =
        (achados.filter { situacoes[it.id] == Situacao.PENDENTE } + bloqueios()).distinct()

    /** Só informa se a cópia pode ir para a tela de aprovação. Quem aprova é o gerente. */
    fun podeSeguirParaAprovacao(conferenciaExplicita: Boolean = false): Boolean {
        val v = validacao()
        return v.passou && bloqueios().isEmpty() &&
            (v.laudo == null || podeAprovar(v.laudo.classificacao, conferenciaExplicita))
    }
}

const val MAXIMO_RODADAS_DEBATE = 3

/** Debate pontual sobre um achado. Mesmo consentimento da revisão, com limite de chamadas visível. */
fun proporDebate(
    revisaoEnviada: PropostaRevisao,
    achado: AchadoAuditoria,
    identidades: Collection<String>,
    rodadas: Int = MAXIMO_RODADAS_DEBATE,
): PropostaRevisao {
    require(rodadas in 1..MAXIMO_RODADAS_DEBATE) { "Limite de rodadas inválido" }
    fun limpo(s: String) = semIdentidade(s, identidades)
    val dados = listOfNotNull(
        revisaoEnviada.dados,
        "Achado em debate: ${limpo(achado.achado)}",
        "Justificativa: ${limpo(achado.justificativa)}",
        "Referência: ${limpo(achado.referencia)}",
        achado.diferenca?.let { "Diferença proposta em ${limpo(it.campo)}: de ${limpo(it.antes)} para ${limpo(it.depois)}" },
    ).joinToString("\n")
    protegido(dados) { Unit }
    return PropostaRevisao(revisaoEnviada.atendimentoId, revisaoEnviada.revisaoId, revisaoEnviada.provedor, dados, rodadas)
}

data class Debate(val rodadas: List<RespostaRevisor>, val posicao: Posicao, val falha: FalhaRevisao?)

/**
 * Roda até o limite autorizado, parando em posição conclusiva, falha ou interrupção.
 * Não decide achado nenhum. As réplicas do revisor não voltam no envio seguinte.
 */
fun debater(
    autorizacao: Autorizacao,
    revisor: Revisor,
    controle: ControleRevisao = ControleRevisao(),
    tempoMaximoMs: Long = TEMPO_MAXIMO_REVISAO_MS,
): Debate {
    autorizacao.consumir()
    val p = autorizacao.proposta
    val rodadas = mutableListOf<RespostaRevisor>()
    for (n in 1..p.maximoChamadas) {
        val c = chamar(revisor, p.provedor, "${p.dados}\nRodada $n de ${p.maximoChamadas}.", controle, tempoMaximoMs)
        val r = c.resposta ?: return Debate(rodadas, Posicao.INCONCLUSIVO, c.falha)
        rodadas += r
        if (r.posicao != Posicao.INCONCLUSIVO) return Debate(rodadas, r.posicao, null)
    }
    return Debate(rodadas, Posicao.INCONCLUSIVO, null)
}
