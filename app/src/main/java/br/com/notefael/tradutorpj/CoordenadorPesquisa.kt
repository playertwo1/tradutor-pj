package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject

/*
 * M24–M28 · Coordenador da jornada real. Sem Compose e sem rede própria: cada adaptador entra por parâmetro
 * (reais em AdaptadoresPesquisa.kt, falsos nos testes). Onde não há acesso, o adaptador [SemAcesso] falha com motivo.
 * Nenhum caminho devolve dado inventado. Nada aqui aprova ou envia (D7). A cópia da auditoria vive em memória
 * até o gerente gravá-la, com [CoordenadorPesquisa.gravarCopiaComoRascunho], como rascunho novo.
 */

const val MOTIVO_SEM_BUSCA = "Busca pública não conectada nesta versão. Nenhuma fonte foi consultada."
const val MOTIVO_SEM_SGS = "Consulta ao SGS não conectada nesta versão. Nada foi substituído."
const val MOTIVO_SEM_REVISOR = "Revisor não conectado nesta versão (R7). Nenhuma resposta foi recebida."

/** Motivos de recusa da gravação da cópia (M28.4). Em todos, nada é gravado. */
const val MOTIVO_COPIA_BLOQUEADA = "Há bloqueio pendente ou a validação da cópia não passou. Nada foi gravado."
const val MOTIVO_COPIA_SEM_DIFERENCA = "A cópia não tem diferenças em relação à versão atual. Nada foi gravado."
const val MOTIVO_BASE_MUDOU = "O explicador mudou depois da auditoria. Refaça a auditoria sobre a versão atual. Nada foi gravado."
const val MOTIVO_SEM_REVISAO = "Esta versão não tem revisão registrada para servir de base. Nada foi gravado."
const val MOTIVO_REVISAO_MAIS_NOVA =
    "Já existe uma revisão mais nova que esta versão (ou esta cópia já foi gravada). Reabra a versão atual. Nada foi gravado."
const val MOTIVO_HIBRIDO =
    "Este explicador traz visual próprio (HTML, controles e script) que a cópia não reescreve. Ao reabrir, o leitor poderia mostrar " +
        "números antigos ao lado da memória nova, e isso não é demonstrável aqui. Ajuste pelo fluxo de geração. Nada foi gravado."
const val MOTIVO_TEXTO_INVALIDO = "A cópia não passou no leitor do pacote ou no registro financeiro. Nada foi gravado."
const val MOTIVO_VERSAO_ANTIGA =
    "Existe versão mais nova deste explicador, ou não foi possível conferir. Nenhum rascunho foi criado para não repetir o número de versão."

private val DATA_COORDENADOR: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

/** Adaptadores que esta versão não tem. Cada um falha com motivo; nenhum devolve dado. */
object SemAcesso {
    val busca = BuscaPublica { throw IOException(MOTIVO_SEM_BUSCA) }
    val sgs = TransporteSgs { throw IOException(MOTIVO_SEM_SGS) }
    val revisor = Revisor { _, _ -> throw IOException(MOTIVO_SEM_REVISOR) }
}

/** O que a tela de pesquisa mostra: critérios, fontes com motivo e avisos. [aviso] vazio quando a busca rodou. */
data class ResultadoPesquisa(
    val restricoes: Restricoes,
    val questoes: List<ResultadoQuestao>,
    val aviso: String = ""
)

/** Dado observado e projeção ficam separados (H7; DESIGN: rótulos distintos). */
data class Separacao(val historico: List<Fonte>, val projecoes: List<Fonte>)

fun separarHistoricoEProjecoes(questoes: List<ResultadoQuestao>): Separacao {
    val incluidas = questoes.flatMap { it.incluidas }.distinct()
    return Separacao(
        historico = incluidas.filter { !it.achado.projecao },
        projecoes = incluidas.filter { it.achado.projecao }
    )
}

/** Prévia da segunda opinião. Qualquer variante dela não chama o revisor. */
sealed class Previa {
    data class Pronta(val proposta: PropostaRevisao) : Previa()
    data class SemRevisao(val motivo: String) : Previa()
}

fun textoHistorico(l: LeituraOficial): String {
    val fim = l.dataFim?.let { " até ${it.format(DATA_COORDENADOR)}" }.orEmpty()
    return "${l.serie.rotulo} (SGS ${l.serie.codigo}): ${decimalLegivel(l.valor)} ${l.serie.unidade} · " +
        "referência ${l.dataReferencia.format(DATA_COORDENADOR)}$fim · consultado em ${l.dataObtencao.format(DATA_COORDENADOR)}. " +
        "Dado observado, não é o valor de hoje."
}

fun textoFonte(f: Fonte): String = "${f.classe.rotulo} · ${f.achado.titulo} · ${f.achado.url}"

fun textoEfeito(e: EfeitoResultado): String {
    fun valor(x: BigDecimal) = if (e.campo.monetario) reais(x.toDouble()) else decimalLegivel(x)
    return "${e.campo.rotulo}: ${valor(e.antes)} → ${valor(e.depois)}"
}

fun rotuloGravidade(g: Gravidade): String = when (g) {
    Gravidade.CRITICO -> "Crítica · erro comprovado, bloqueia"
    Gravidade.ALTO -> "Alta · premissa sem comprovação"
    Gravidade.MEDIO -> "Média · risco relevante omitido"
    Gravidade.BAIXO -> "Baixa · melhoria opcional"
    Gravidade.INFORMATIVO -> "Informativa · explicação alternativa"
}

fun rotuloFalha(f: FalhaRevisao): String = when (f) {
    FalhaRevisao.SEM_SESSAO -> "Sem sessão no provedor revisor. Nada foi alterado."
    FalhaRevisao.INDISPONIVEL -> "Revisor indisponível. Nada foi alterado."
    FalhaRevisao.DEMOROU -> "O revisor demorou além do limite. A resposta atrasada não é usada."
    FalhaRevisao.CANCELADO -> "Pedido cancelado. Nenhuma resposta foi usada."
}

fun rotuloPosicao(p: Posicao): String = when (p) {
    Posicao.MANTEM -> "O revisor mantém o ponto."
    Posicao.RETIRA -> "O revisor retira o ponto. Quem decide é o gerente."
    Posicao.INCONCLUSIVO -> "Debate inconclusivo: a divergência continua visível."
}

/** Resultado da gravação da cópia: rascunho novo ou recusa com motivo. Nenhuma das duas mexe no original nem no aprovado. */
sealed class Gravacao {
    data class Gravada(val rascunho: Ficha) : Gravacao()
    data class Recusada(val motivo: String) : Gravacao()
}

/**
 * Desfecho do pedido ao revisor e, se houve parecer desta revisão, a cópia de trabalho já montada. [leituraFalhou]: o parecer
 * chegou, mas o repositório não respondeu ao conferir a revisão; o parecer não é perdido nem tratado como "de outra revisão".
 */
data class ConsultaAoRevisor(val desfecho: DesfechoRevisao, val auditoria: Auditoria?, val leituraFalhou: Boolean = false)

/** Recusa interna da cópia, com o motivo que a tela mostra. */
private class RecusaDaCopia(val motivo: String) : Exception(motivo)

/**
 * As funções sem sufixo são síncronas e, ao tocar o repositório (Room), bloqueiam a thread: só chame de uma thread de fundo.
 * As `…EmIo` são o caminho das telas: trocam para [io], devolvem [Result] e nunca deixam a falha subir para a UI.
 */
class CoordenadorPesquisa(
    private val busca: BuscaPublica,
    private val sgs: TransporteSgs,
    private val revisor: Revisor,
    private val repositorio: RepositorioRevisoes,
    private val hoje: () -> LocalDate = { LocalDate.now() },
    /** Falso quando o revisor é o placeholder desta versão: a tela mostra a prévia, mas não envia. */
    val revisorConectado: Boolean = true,
    /** Onde rodam Room e rede das telas. Os testes trocam por um executor próprio para provar que não é a thread do chamador. */
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    companion object {
        /**
         * Adaptadores reais desta versão: busca nas séries oficiais suportadas e SGS, ambos só quando o gerente toca.
         * O revisor só é ligado com [cofre] e, ainda assim, só chama a rede com sessão ativa e envio autorizado.
         * Sem [cofre], o revisor é o [SemAcesso] e a tela desliga o envio.
         */
        fun nesteAparelho(repositorio: RepositorioRevisoes, cofre: Cofre? = null): CoordenadorPesquisa = CoordenadorPesquisa(
            busca = BuscaSeriesSuportadas(transporteSgsReal),
            sgs = transporteSgsReal,
            revisor = cofre?.let(::revisorDoCofre) ?: SemAcesso.revisor,
            repositorio = repositorio,
            revisorConectado = cofre != null
        )
    }

    /** M24: consulta só o que o pedido define. Pedido vazio ou sem questão não chama a busca. */
    fun pesquisarPedido(pedido: String): ResultadoPesquisa {
        if (pedido.isBlank()) return ResultadoPesquisa(Restricoes(), emptyList(), "Escreva a pergunta para pesquisar.")
        return runCatching {
            val extracao = extrairQuestoes(pedido, hoje()) as Extracao.Questoes
            if (extracao.questoes.isEmpty()) {
                ResultadoPesquisa(extracao.restricoes, emptyList(), "Nenhuma questão pesquisável no pedido. Nenhuma fonte foi consultada.")
            } else {
                ResultadoPesquisa(extracao.restricoes, pesquisar(extracao, busca))
            }
        }.getOrElse { ResultadoPesquisa(Restricoes(), emptyList(), "Pesquisa não concluída: o pedido não pôde ser lido.") }
    }

    /** M25: histórico gravado no explicador. Lê o texto guardado; não consulta a rede. */
    fun historicoDo(ficha: Ficha): List<LeituraOficial> = runCatching {
        observacoesDoTexto(registroPlano(ficha.dados).optString("indices"))
    }.getOrDefault(emptyList())

    /**
     * M25: nunca altera [ficha]. Só [DecisaoReabertura.ATUALIZAR] pode devolver um rascunho novo, sem aprovação (D7).
     * Sem acesso ao SGS, o resultado é "Atualização incompleta" e nada é substituído.
     */
    fun atualizarIndicadores(ficha: Ficha, decisao: DecisaoReabertura, taxaNova: BigDecimal? = null): Reabertura {
        val reabertura = runCatching {
            reabrirExplicador(decisao, ficha, HistoricoIndices(sgs, hoje), taxaNova)
        }.getOrElse { return Reabertura(ficha, aviso = "Explicador sem dados para atualizar. Nada foi substituído.") }
        if (reabertura.rascunho == null) return reabertura
        // Partir de uma versão antiga repetiria o número de versão de um rascunho que já existe.
        val atual = runCatching { ehVersaoAtual(ficha) }.getOrDefault(false)
        return if (atual) reabertura else reabertura.copy(rascunho = null, aviso = MOTIVO_VERSAO_ANTIGA)
    }

    private fun conteudoDaFicha(ficha: Ficha): Conteudo? = runCatching { conteudoDe(registroPlano(ficha.dados)) }.getOrNull()

    private fun revisaoDe(ficha: Ficha, conteudo: Conteudo, revisoes: List<Revisao>): Revisao? = revisoes.lastOrNull { (it.id == ficha.id || it.origemId == ficha.id) && it.conteudo == conteudo }

    /** Verdadeiro se nenhuma revisão do atendimento é mais nova que a da [ficha]. Sem revisão registrada ainda, vale como atual. Lê o repositório. */
    private fun ehVersaoAtual(ficha: Ficha): Boolean {
        val conteudo = conteudoDaFicha(ficha) ?: return false
        val revisoes = repositorio.listar(ficha.grupo)
        val atual = revisaoDe(ficha, conteudo, revisoes) ?: return true
        return revisoes.none { it.numero > atual.numero }
    }

    /** Revisão já registrada que corresponde ao conteúdo atual. Só leitura: não grava nada. */
    fun revisaoDo(ficha: Ficha): Revisao? {
        val conteudo = conteudoDaFicha(ficha) ?: return null
        return revisaoDe(ficha, conteudo, repositorio.listar(ficha.grupo))
    }

    /** M27.1–2: prévia com provedor, texto exato e aviso de cota. Nenhuma chamada ao revisor. */
    fun preverSegundaOpiniao(ficha: Ficha, origem: String): Previa {
        val revisao = revisaoDo(ficha) ?: return Previa.SemRevisao(
            "Esta revisão ainda não foi registrada. Gere ou ajuste o explicador antes de pedir segunda opinião."
        )
        val registro = runCatching { registroPlano(ficha.dados) }.getOrNull()
        val formulas = listOfNotNull(registro?.optString("formula")?.takeIf { it.isNotBlank() })
        val fontes = observacoesDoTexto(registro?.optString("indices").orEmpty()).map { l ->
            "${l.orgao}, SGS ${l.serie.codigo} ${l.serie.rotulo}, referência ${l.dataReferencia.format(DATA_COORDENADOR)}, " +
                "consultado em ${l.dataObtencao.format(DATA_COORDENADOR)}"
        }
        return Previa.Pronta(proporRevisao(revisao, origem, formulas, fontes))
    }

    /**
     * M27.3: uma chamada, com a [autorizacao] que a tela cria só no toque do gerente. Bloqueia a thread chamadora.
     */
    fun pedirSegundaOpiniao(
        autorizacao: Autorizacao,
        controle: ControleRevisao = ControleRevisao(),
        tempoMaximoMs: Long = TEMPO_MAXIMO_REVISAO_MS
    ): DesfechoRevisao = pedirParecer(autorizacao, revisor, controle, tempoMaximoMs)

    /** M28: cópia de trabalho sobre os dados atuais. Nulo se o parecer não é desta revisão. */
    fun auditar(parecer: Parecer, ficha: Ficha): Auditoria? {
        val revisao = revisaoDo(ficha) ?: return null
        if (!parecer.valePara(revisao)) return null
        return Auditoria(parecer, revisao, ficha.produto, ficha.dadosDoLeitor())
    }

    /** M28.3: debate de um achado. [autorizacao] vem de `proporDebate(...).autorizar()`, no toque do gerente. */
    fun debaterPonto(
        autorizacao: Autorizacao,
        controle: ControleRevisao = ControleRevisao(),
        tempoMaximoMs: Long = TEMPO_MAXIMO_REVISAO_MS
    ): Debate = debater(autorizacao, revisor, controle, tempoMaximoMs)

    /**
     * Motivo pelo qual a cópia não pode ser gravada agora, ou nulo. Só olha a cópia e a [ficha]: não toca o repositório,
     * então a tela pode chamar na composição. A conferência da revisão mais nova fica na gravação.
     */
    fun recusaDaCopia(ficha: Ficha, auditoria: Auditoria): String? = try {
        textoDaCopia(ficha, auditoria)
        null
    } catch (e: RecusaDaCopia) {
        e.motivo
    }

    /** Texto do registro com as diferenças da cópia aplicadas, ou [RecusaDaCopia]. Puro: não lê nem grava. */
    private fun textoDaCopia(ficha: Ficha, auditoria: Auditoria): String {
        if (!auditoria.validacao().passou || auditoria.bloqueios().isNotEmpty()) throw RecusaDaCopia(MOTIVO_COPIA_BLOQUEADA)
        val diferencas = auditoria.diferencas()
        if (diferencas.isEmpty()) throw RecusaDaCopia(MOTIVO_COPIA_SEM_DIFERENCA)
        // A cópia foi tirada de outro estado do explicador: aplicar as diferenças desfaria o que mudou depois.
        if (runCatching { ficha.dadosDoLeitor() }.getOrNull() != auditoria.dadosIniciais) throw RecusaDaCopia(MOTIVO_BASE_MUDOU)
        // O leitor abre pacote com visual pelo visual (HTML, controles e JS), que a cópia não reescreve.
        if (visualEmbutido(ficha.dados) != null) throw RecusaDaCopia(MOTIVO_HIBRIDO)
        return runCatching {
            val copia = JSONObject(auditoria.dados)
            val raiz = JSONObject(ficha.dados)
            val alvo = alvoDoRegistro(raiz)
            for (m in diferencas) alvo.put(m.campo, copia.get(m.campo))
            val texto = raiz.toString()
            PacoteHibrido.ler(texto)
            conteudoDe(registroPlano(texto))
            texto
        }.getOrElse { throw RecusaDaCopia(MOTIVO_TEXTO_INVALIDO) }
    }

    /**
     * M28.4: grava a cópia de trabalho escolhida como revisão rascunho nova, sem aprovação (D7). A [ficha] original e
     * a revisão anterior não mudam. Só com as validações passando e sem bloqueio; senão devolve [Gravacao.Recusada] com
     * o motivo e nada é gravado. Também recusa: base diferente da auditada, pacote com visual próprio (a cópia não o
     * reescreve, então o número reaberto não seria demonstrável) e versão que não é a última do atendimento
     * (partir de uma antiga repetiria o número de versão; gravar a mesma cópia duas vezes duplicaria a revisão).
     * Sincronizada: duas chamadas ao mesmo tempo gravam no máximo uma. Lê e grava no repositório: só de thread de fundo.
     * Quem chama persiste a ficha devolvida (a revisão já fica registrada aqui).
     */
    @Synchronized
    fun gravarCopiaComoRascunho(
        ficha: Ficha,
        auditoria: Auditoria,
        novoId: String = UUID.randomUUID().toString(),
        agora: Long = System.currentTimeMillis()
    ): Gravacao {
        val texto = try {
            textoDaCopia(ficha, auditoria)
        } catch (e: RecusaDaCopia) {
            return Gravacao.Recusada(e.motivo)
        }
        val conteudo = conteudoDaFicha(ficha) ?: return Gravacao.Recusada(MOTIVO_SEM_REVISAO)
        val revisoes = repositorio.listar(ficha.grupo)
        val atual = revisaoDe(ficha, conteudo, revisoes) ?: return Gravacao.Recusada(MOTIVO_SEM_REVISAO)
        if (revisoes.any { it.numero > atual.numero || it.id == novoId }) return Gravacao.Recusada(MOTIVO_REVISAO_MAIS_NOVA)
        val rascunho = ficha.copy(id = novoId, versao = ficha.versao + 1, dados = texto, data = agora, aprovada = false)
        registrarRevisao(repositorio, ficha.grupo, rascunho.id, rascunho.dados)
        return Gravacao.Gravada(rascunho)
    }

    // ---------- Caminho das telas: tudo que toca Room ou rede roda em [io] e a falha volta como valor ----------

    /** M24: pesquisa em [io]. Não lança: [pesquisarPedido] já devolve o aviso. */
    suspend fun pesquisarEmIo(pedido: String): ResultadoPesquisa = withContext(io) { pesquisarPedido(pedido) }

    /** M25: atualização em [io]. Só lê o repositório (versão atual) e consulta o SGS; nada é gravado. */
    suspend fun atualizarEmIo(ficha: Ficha, decisao: DecisaoReabertura, taxaNova: BigDecimal? = null): Result<Reabertura> = withContext(io) { runCatching { atualizarIndicadores(ficha, decisao, taxaNova) } }

    /** M27.1–2: prévia em [io] (lê as revisões no Room). Falha do repositório volta em [Result]. */
    suspend fun preverEmIo(ficha: Ficha, origem: String): Result<Previa> = withContext(io) { runCatching { preverSegundaOpiniao(ficha, origem) } }

    /**
     * M27.3 + M28: um pedido ao revisor e, havendo parecer desta revisão, a cópia de trabalho. Tudo em [io]: o envio
     * bloqueia até o prazo ou o cancelamento do [controle], e a leitura das revisões vai ao Room.
     */
    suspend fun consultarRevisorEmIo(
        autorizacao: Autorizacao,
        controle: ControleRevisao,
        ficha: Ficha,
        tempoMaximoMs: Long = TEMPO_MAXIMO_REVISAO_MS
    ): Result<ConsultaAoRevisor> = withContext(io) {
        runCatching {
            val desfecho = pedirSegundaOpiniao(autorizacao, controle, tempoMaximoMs)
            val copia = (desfecho as? DesfechoRevisao.Recebido)?.let { runCatching { auditar(it.parecer, ficha) } }
            ConsultaAoRevisor(desfecho, copia?.getOrNull(), leituraFalhou = copia?.isFailure == true)
        }
    }

    /** M28.3: debate em [io]. */
    suspend fun debaterEmIo(autorizacao: Autorizacao, controle: ControleRevisao): Result<Debate> = withContext(io) { runCatching { debaterPonto(autorizacao, controle) } }

    /**
     * M28.4: gravação em [io] e sem cancelamento no meio: a revisão e o devolvido andam juntos. Quem chama deve entregar o
     * rascunho a quem persiste a ficha mesmo se a tela fechar, senão a revisão fica sem ficha (use `NonCancellable`).
     */
    suspend fun gravarCopiaEmIo(ficha: Ficha, auditoria: Auditoria): Result<Gravacao> = withContext(io + NonCancellable) { runCatching { gravarCopiaComoRascunho(ficha, auditoria) } }
}

/** Onde mora o registro financeiro: `dadosIniciais` no pacote 1.0.0, `dados` no envelope 0.1.0 e a raiz no legado. */
private fun alvoDoRegistro(raiz: JSONObject): JSONObject = when {
    raiz.optString("formato") == PacoteHibrido.VERSAO && raiz.has("visual") ->
        raiz.getJSONObject("visual").getJSONObject("dadosIniciais")
    raiz.optString("formato") == "0.1.0" && raiz.has("dados") -> raiz.getJSONObject("dados")
    else -> raiz
}

// ---------- M26 · Fontes e metodologia (lógica pura) ----------

/** M26.1: de onde vem cada número. [PROJETADA] só aparece na pesquisa, em seção própria; o histórico gravado nunca a traz. */
enum class OrigemNumero(val rotulo: String) {
    OFICIAL("Oficial"),
    INFORMADA("Informada pelo gerente"),
    CALCULADA("Calculada pelo app"),
    PROJETADA("Projetada"),
    HIPOTETICA("Hipótese alterada na cópia"),
    NAO_CONFIRMADA("Não confirmada")
}

/** Um número do explicador (ou da cópia de trabalho), com a origem e o trecho que a comprova. */
data class NumeroOrigem(val campo: String, val valor: String, val origem: OrigemNumero, val detalhe: String)

private val CAMPOS_INFORMADOS = listOf("valor", "prazo", "taxa", "reserva", "lance")

/** Origem dos números gravados no explicador. Lê o registro guardado; não consulta a rede. Aviso sem valor não vira número. */
fun origensDoExplicador(ficha: Ficha): List<NumeroOrigem> {
    val registro = runCatching { registroComMarca(ficha.dados) }.getOrNull() ?: return emptyList()
    val marcados = informadosDoRegistro(registro)
    val informados = CAMPOS_INFORMADOS.filter { registro.has(it) }.map {
        val valor = registro.get(it).toString()
        when {
            marcados == null -> NumeroOrigem(it, valor, OrigemNumero.INFORMADA, "Entrada conferida pelo gerente na revisão")
            it in marcados -> NumeroOrigem(it, valor, OrigemNumero.INFORMADA, "Entrada do pedido do gerente")
            else -> NumeroOrigem(it, valor, OrigemNumero.NAO_CONFIRMADA, "Premissa do explicador: não constava no pedido")
        }
    }
    val calculado = if (registro.has("resultado")) {
        val escrita = registro.optString("formula")
        val formula = if (escrita.isBlank()) escrita else formulaDoApp(ficha.produto, registro) ?: escrita
        listOf(
            NumeroOrigem(
                "resultado",
                registro.get("resultado").toString(),
                // Sem fórmula registrada não há como comprovar a conta.
                if (formula.isBlank()) OrigemNumero.NAO_CONFIRMADA else OrigemNumero.CALCULADA,
                "Fórmula: " + formula.ifBlank { "não registrada" }
            )
        )
    } else {
        emptyList()
    }
    val indices = registro.optString("indices")
    val oficiais = observacoesDoTexto(indices).map { l ->
        NumeroOrigem(
            "SGS ${l.serie.codigo} ${l.serie.rotulo}",
            "${l.valor.toPlainString()} ${l.serie.unidade}",
            OrigemNumero.OFICIAL,
            "${l.orgao} · ${textoHistorico(l)}"
        )
    }
    val semValor = when {
        indices.contains("Aviso:") ->
            listOf(NumeroOrigem("índice oficial", "sem valor", OrigemNumero.NAO_CONFIRMADA, "Consulta indisponível. Nenhum número foi usado."))
        indices.isNotBlank() && oficiais.isEmpty() ->
            listOf(NumeroOrigem("índice citado", "sem valor confirmado", OrigemNumero.NAO_CONFIRMADA, indices))
        else -> emptyList()
    }
    return informados + calculado + derivados(ficha.produto, registro) + origensDosCenarios(registro) + oficiais + semValor
}

/** A conta que o leitor faz nos produtos base, quando ela dá o resultado gravado. Vale mais que a fórmula escrita pela IA. */
private fun formulaDoApp(produto: String, registro: JSONObject): String? {
    if (produto !in produtos) return null
    val esperado = resultadoEsperado(
        produto,
        registro.optDouble("valor"),
        registro.optInt("prazo"),
        registro.optDouble("taxa"),
        registro.optDouble("reserva", 0.0)
    ) ?: return null
    if (!(Math.abs(esperado - registro.optDouble("resultado")) <= 0.01)) return null
    return when (produto) {
        "Consórcio" -> "Crédito × (1 + administração + reserva) ÷ prazo"
        "Antecipação" -> "Valor × (1 − taxa mensal × meses)"
        else -> "Price = valor × i ÷ (1 − (1+i)⁻ⁿ)"
    }
}

/** Números que o leitor dos quatro produtos base mostra além do resultado, cada um com a conta e as entradas. */
private fun derivados(produto: String, registro: JSONObject): List<NumeroOrigem> {
    val v = registro.optDouble("valor")
    val n = registro.optInt("prazo")
    val taxa = registro.optDouble("taxa")
    if (produto !in produtos || v.isNaN() || taxa.isNaN() || n < 1) return emptyList()
    val reserva = registro.optDouble("reserva", 0.0)
    val parcela = resultadoEsperado(produto, v, n, taxa, reserva) ?: return emptyList()
    val entradas = if (produto == "Consórcio") "Entradas: valor, taxa, prazo e reserva." else "Entradas: valor, taxa e prazo."
    fun conta(campo: String, x: Double, formula: String, usadas: String = entradas) = if (x.isFinite()) {
        NumeroOrigem(campo, BigDecimal(x).setScale(2, RoundingMode.HALF_UP).toPlainString(), OrigemNumero.CALCULADA, "Fórmula: $formula. $usadas")
    } else {
        null
    }
    val j = taxa / 100
    return listOfNotNull(
        when (produto) {
            "Consórcio" -> conta("total pago", parcela * n, "parcela × prazo = valor × (1 + administração + reserva)")
            "Antecipação" -> conta("desconto", v - parcela, "valor − valor líquido (valor × taxa mensal × meses)")
            "SAC × Price" -> conta("total Price", parcela * n, "parcela Price × prazo")
            else -> conta("total", parcela * n, "parcela Price × prazo")
        },
        if (produto == "SAC × Price") conta("primeira parcela SAC", v / n + v * j, "valor ÷ prazo + valor × taxa") else null,
        if (produto == "SAC × Price") conta("última parcela SAC", v / n * (1 + j), "valor ÷ prazo × (1 + taxa)") else null,
        registro.optDouble("lance", 0.0).takeIf { produto == "Consórcio" && it > 0 }?.let { conta("lance em reais", v * it / 100, "valor × lance", "Entradas: valor e lance.") }
    )
}

/** Cada número dos cenários: igual à entrada principal é informado; o resto é premissa sem confirmação. */
private fun origensDosCenarios(registro: JSONObject): List<NumeroOrigem> {
    val lista = registro.optJSONArray("cenarios") ?: return emptyList()
    return (0 until lista.length()).flatMap { i ->
        val c = lista.optJSONObject(i) ?: return@flatMap emptyList<NumeroOrigem>()
        val nome = "${i + 1}. ${c.optString("nome")}"
        val conta = "Fórmula: ${c.optString("formula").ifBlank { "não registrada" }}. Cálculo: ${c.optString("calculo").ifBlank { "não registrado" }}"
        listOf("valor", "prazo", "taxa").filter { c.has(it) }.map { k ->
            val informado = registro.has(k) && registro.optDouble(k) == c.optDouble(k) && informadosDoRegistro(registro)?.contains(k) != false
            NumeroOrigem(
                "cenário $nome · $k",
                c.get(k).toString(),
                if (informado) OrigemNumero.INFORMADA else OrigemNumero.NAO_CONFIRMADA,
                (if (informado) "Igual à entrada do gerente. " else "Premissa do cenário, sem fonte que a confirme. ") + conta
            )
        }
    }
}

/** M26.3: hipóteses que o gerente alterou na cópia de trabalho. Ainda não gravadas. */
fun origensDaCopia(auditoria: Auditoria): List<NumeroOrigem> = auditoria.diferencas().map {
    NumeroOrigem(it.campo, it.depois, OrigemNumero.HIPOTETICA, "Antes: ${it.antes}. Não gravado.")
}

/** M26.2: folha "Como calcular": produto, fórmula, cálculo, origem de cada número e resultado da conferência. */
fun folhaDeFormulas(ficha: Ficha): List<String> {
    val registro = runCatching { registroPlano(ficha.dados) }.getOrNull()
        ?: return listOf("Registro ilegível: nenhuma fórmula exibida.")
    val linhas = mutableListOf("Produto: ${ficha.produto}")
    registro.optString("formula").takeIf { it.isNotBlank() }?.let { linhas += "Fórmula: $it" }
    registro.optString("calculo").takeIf { it.isNotBlank() }?.let { linhas += "Cálculo: $it" }
    origensDoExplicador(ficha).forEach { linhas += "${it.campo} = ${it.valor} · ${it.origem.rotulo} · ${it.detalhe}" }
    laudoParaRevisao(ficha.produto, registro.toString())?.let { linhas += "Conferência: ${rotuloConferencia(it.classificacao)}" }
    return linhas
}

/** Uma barra do gráfico offline. [fracao] é relativa ao maior valor da mesma série: unidades diferentes não se misturam. */
data class BarraGrafico(val rotulo: String, val fracao: Float)

/** M26.3: barras do histórico observado, por série e por data de referência, cada uma com rótulo. */
fun barrasDoHistorico(historico: List<LeituraOficial>): List<BarraGrafico> = historico.groupBy { it.serie }.flatMap { (serie, leituras) ->
    val maior = leituras.maxOf { it.valor.abs().toDouble() }
    leituras.sortedBy { it.dataReferencia }.map { l ->
        val fracao = if (maior <= 0.0) 0f else (l.valor.abs().toDouble() / maior).toFloat()
        BarraGrafico(
            "${serie.rotulo} · ref. ${l.dataReferencia.format(DATA_COORDENADOR)} · ${decimalLegivel(l.valor)} ${serie.unidade}",
            fracao
        )
    }
}
