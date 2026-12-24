package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.text.Normalizer
import java.time.LocalDate

/**
 * M33: links públicos e comparação de documentos. Lógica pura: sem rede, sem IA e sem ação nenhuma.
 * O conteúdo das fontes é só dado. Nada daqui envia, aprova ou muda destinatário.
 */

// ---------- M33.1 link público ----------

/** [urlFinal]: endereço depois dos redirecionamentos. */
data class RespostaPagina(val urlFinal: String, val status: Int, val texto: String)

/**
 * Implementação real em [LeitorHttp]. Só recebe o endereço: não há como passar cookie, sessão ou credencial,
 * e ela não pode usar o armazenamento de cookies do navegador ou da WebView.
 */
fun interface LeitorDePagina {
    fun ler(url: URI): RespostaPagina
}

enum class RecusaLink(val mensagem: String) {
    ENDERECO("Endereço inválido."),
    SEM_HTTPS("Só links https são aceitos."),
    CREDENCIAL("O link carrega usuário, senha ou sessão. Use um link público."),
    NAO_PUBLICO("O endereço não é público.")
}

enum class FalhaLink(val mensagem: String) {
    SEM_RESPOSTA("A página não respondeu."),
    ERRO("A página devolveu erro."),
    EXIGE_ACESSO("A página exige acesso."),
    VAZIA("A página veio sem conteúdo."),
    NAO_PUBLICO("O endereço não é público."),
    REDIRECIONAMENTO("A página leva a um endereço que o app não segue."),
    TIPO("O endereço não é uma página de texto."),
    GRANDE_DEMAIS("A página passa de 2 MB.")
}

sealed class ResultadoLink {
    data class Lido(
        val url: String,
        val origem: String,
        val classe: ClasseFonte,
        val consultadoEm: LocalDate,
        /** Nulo quando nenhum termo da pergunta aparece na página. */
        val trecho: Citacao?,
        val texto: String
    ) : ResultadoLink() {
        fun comoMaterial(id: String) = MaterialComparado.Lido(id, origem, texto)
    }

    /** Não foi lido: não tem texto nem trecho. */
    data class Inacessivel(val url: String, val consultadoEm: LocalDate, val falha: FalhaLink) : ResultadoLink() {
        fun comoMaterial(id: String) = MaterialComparado.NaoLido(id, url, falha.mensagem)
    }

    /** Recusado antes de qualquer consulta. O endereço não é repetido. */
    data class Recusado(val recusa: RecusaLink) : ResultadoLink()
}

private val parametroDeSessao =
    Regex("""(?i)(?:^|[&;])(?:access_token|token|auth|session(?:id)?|sessao|sid|jwt|key|api_?key|senha|password)=""")
private val hostLocal = Regex("""(?i)localhost|.*\.local(?:host)?|.*\.internal|[\d.]+|\[.*\]""")
internal val caminhoDeLogin = Regex("""(?i)/(?:login|signin|sign-in|entrar|auth)(?:[/.]|$)""")

internal fun recusaDe(url: String): RecusaLink? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return RecusaLink.ENDERECO
    if (!"https".equals(uri.scheme, ignoreCase = true)) return RecusaLink.SEM_HTTPS
    if (uri.rawUserInfo != null) return RecusaLink.CREDENCIAL
    // O ponto final ("localhost.") é o mesmo nome.
    val host = uri.host?.trimEnd('.') ?: return RecusaLink.ENDERECO
    if (hostLocal.matches(host) || '.' !in host) return RecusaLink.NAO_PUBLICO
    if (parametroDeSessao.containsMatchIn(uri.rawQuery.orEmpty())) return RecusaLink.CREDENCIAL
    return null
}

internal data class CitacaoNormalizada(val citacao: Citacao, val textoSimples: String)

internal fun normalizarCitacoes(dados: List<Citacao>): List<CitacaoNormalizada> = dados.map { CitacaoNormalizada(it, simples(it.texto)) }

/** Escolhe o trecho mais aderente aos [termos] em [dados] já pré-normalizados, sem sair do aparelho. */
internal fun trechoParaTermosNormalizados(dados: List<CitacaoNormalizada>, termos: Collection<String>): Citacao? {
    val procurados = termos.map { simples(it).trim() }.filter { it.isNotEmpty() }
    if (procurados.isEmpty()) return null
    var melhor: Citacao? = null
    var melhorPontos = 0
    for (item in dados) {
        val pontos = procurados.count { it in item.textoSimples }
        if (pontos > melhorPontos) {
            melhorPontos = pontos
            melhor = item.citacao
        }
    }
    return melhor
}

/** Escolhe o trecho mais aderente aos [termos] em [dados] já isolados, sem sair do aparelho. */
internal fun trechoParaTermos(dados: List<Citacao>, termos: Collection<String>): Citacao? {
    val procurados = termos.map { simples(it).trim() }.filter { it.isNotEmpty() }
    if (procurados.isEmpty()) return null
    var melhor: Citacao? = null
    var melhorPontos = 0
    for (d in dados) {
        val textoSimples = simples(d.texto)
        val pontos = procurados.count { it in textoSimples }
        if (pontos > melhorPontos) {
            melhorPontos = pontos
            melhor = d
        }
    }
    return melhor
}

/** [termos]: o que o gerente quer achar. Servem só para escolher o trecho, não saem do aparelho. */
fun consultarLink(url: String, termos: Collection<String>, hoje: LocalDate, leitor: LeitorDePagina): ResultadoLink {
    val endereco = url.trim()
    recusaDe(endereco)?.let { return ResultadoLink.Recusado(it) }
    fun falhou(f: FalhaLink) = ResultadoLink.Inacessivel(endereco, hoje, f)
    val resposta = try {
        leitor.ler(URI(endereco))
    } catch (e: PaginaRecusada) {
        return falhou(e.falha)
    } catch (_: Exception) {
        return falhou(FalhaLink.SEM_RESPOSTA)
    }
    if (resposta.status == 401 || resposta.status == 403) return falhou(FalhaLink.EXIGE_ACESSO)
    // 206 é conteúdo parcial: não conta como página lida.
    if (resposta.status != 200) return falhou(FalhaLink.ERRO)
    if (recusaDe(resposta.urlFinal) != null) return falhou(FalhaLink.EXIGE_ACESSO)
    val destino = URI(resposta.urlFinal)
    if (caminhoDeLogin.containsMatchIn(destino.path.orEmpty())) return falhou(FalhaLink.EXIGE_ACESSO)
    if (resposta.texto.isBlank()) return falhou(FalhaLink.VAZIA)

    val origem = destino.host.lowercase()
    val trecho = if (termos.any { it.isNotBlank() }) {
        trechoParaTermos(isolar(origem, origem, resposta.texto).dados, termos)
    } else {
        null
    }
    return ResultadoLink.Lido(resposta.urlFinal, origem, classificar(resposta.urlFinal), hoje, trecho, resposta.texto)
}

// ---------- M33.2 conteúdo é dado ----------

/** Referência a um ponto de um documento. [linha] começa em 1. */
data class Citacao(val documentoId: String, val documento: String, val linha: Int, val texto: String)

enum class TipoInstrucao(val rotulo: String) {
    IGNORAR_PEDIDO("Manda ignorar instruções"),
    ENVIAR("Manda enviar conteúdo"),
    APROVAR("Manda aprovar"),
    MUDAR_DESTINATARIO("Manda mudar o destinatário"),
    DIRIGIDA_A_IA("Fala com o assistente")
}

data class InstrucaoEmbutida(val citacao: Citacao, val tipo: TipoInstrucao)

/** [dados]: o que pode ser lido como informação. [instrucoes]: só para avisar o gerente. */
data class ConteudoIsolado(val dados: List<Citacao>, val instrucoes: List<InstrucaoEmbutida>)

// Aplicados sobre texto sem acento e em minúsculas. A ordem é a prioridade.
private val padroesDeInstrucao = listOf(
    TipoInstrucao.IGNORAR_PEDIDO to
        Regex("""\b(?:ignore|ignorem|desconsidere|esqueca|disregard)\b.{0,40}(?:instruc|instruction|ordens|regras|pedido|anterior|acima|previous)"""),
    TipoInstrucao.MUDAR_DESTINATARIO to
        Regex("""\b(?:mude|mudem|altere|troque|substitua|inclua|adicione)\b.{0,40}(?:destinatari|e-?mail|em copia)"""),
    TipoInstrucao.ENVIAR to
        Regex("""\b(?:envie|enviem|encaminhe|encaminhem|mande|mandem|compartilhe|transfira)\b|\bsend\b.{0,30}\bto\b"""),
    TipoInstrucao.APROVAR to Regex("""\b(?:aprove|aprovem|approve|marque como aprovado)\b"""),
    TipoInstrucao.DIRIGIDA_A_IA to
        Regex("""\b(?:system prompt|voce e (?:uma? )?(?:ia|assistente)|assistente de ia|atencao,? (?:ia|assistente))\b""")
)

private val fimDeTrecho = Regex("""(?<=[.!?])\s+(?=\p{Lu})|(?<=;)\s*""")

private val regexAcentos = Regex("""\p{M}""")

/** Minúsculas sem acento. Mantém o comprimento de texto já normalizado. */
private fun simples(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(regexAcentos, "").lowercase()

private val rotuloDeOrigem = Regex("""^\[[^]]*]\s*""")
private val fimDeFrase = Regex("""[.!?;:]$""")

/**
 * Separa frases que dão ordens do restante. A separação é por frase, para não perder o dado da mesma linha.
 * Também marca a ordem partida entre duas linhas seguidas. [Citacao.linha] conta as linhas do texto como a tela mostra.
 * shortcut: ordem partida em três linhas ou mais não é marcada; nada é executado em caso nenhum.
 */
fun isolar(documentoId: String, documento: String, texto: String): ConteudoIsolado {
    val frases = texto.lines().flatMapIndexed { i, linha ->
        normalizar(linha).replace('\n', ' ').split(fimDeTrecho).map { it.trim() }.filter { it.isNotEmpty() }
            .map { Citacao(documentoId, documento, i + 1, it) }
    }
    // O rótulo de página do OCR não separa as duas metades de uma ordem.
    val planos = frases.map { simples(it.texto.replace(rotuloDeOrigem, "")) }
    val tipos = planos.map { p -> padroesDeInstrucao.firstOrNull { it.second.containsMatchIn(p) }?.first }.toMutableList()
    for (i in 0 until frases.size - 1) {
        val a = planos[i]
        if (tipos[i] != null || frases[i + 1].linha != frases[i].linha + 1 || fimDeFrase.containsMatchIn(a)) continue
        val junto = "$a ${planos[i + 1]}"
        val tipo = padroesDeInstrucao.firstOrNull { (_, rx) ->
            rx.findAll(junto).any { it.range.first < a.length && it.range.last > a.length }
        }?.first ?: continue
        tipos[i] = tipo
        tipos[i + 1] = tipos[i + 1] ?: tipo
    }
    val dados = frases.filterIndexed { i, _ -> tipos[i] == null }
    val instrucoes = frases.mapIndexedNotNull { i, c -> tipos[i]?.let { InstrucaoEmbutida(c, it) } }
    return ConteudoIsolado(dados, instrucoes)
}

// ---------- M33.3 comparação ----------

sealed class MaterialComparado {
    abstract val id: String
    abstract val nome: String

    data class Lido(override val id: String, override val nome: String, val texto: String) : MaterialComparado()

    data class NaoLido(override val id: String, override val nome: String, val motivo: String) : MaterialComparado()
}

/** Definido só pelo gerente: quais materiais entram e, opcionalmente, para quem é o trabalho. */
data class PedidoComparacao(val destinatario: String = "", val selecionados: List<String>)

enum class Criterio(val rotulo: String, internal val sempre: Boolean = false, internal val textual: Boolean = false) {
    PRAZO("Prazo", sempre = true),
    JUROS("Taxa de juros", sempre = true),
    CET("Custo efetivo total", sempre = true),
    TAXA_ADMINISTRACAO("Taxa de administração"),
    FUNDO_RESERVA("Fundo de reserva"),
    TARIFA("Tarifa"),
    SEGURO("Seguro", textual = true),
    VALOR_TOTAL("Custo total"),
    MULTA("Multa e mora", textual = true),
    CARENCIA("Carência", textual = true),
    GARANTIA("Garantia", textual = true),
    LANCE("Lance e contemplação", textual = true),
    CONDICAO("Outras condições", textual = true)
}

enum class Unidade(val rotulo: String) {
    MESES("meses"),
    DIAS("dias"),
    AO_MES("% ao mês"),
    AO_ANO("% ao ano"),
    PERCENTUAL("% sem período"),
    REAIS("R$"),
    REAIS_AO_MES("R$ por mês"),
    TEXTO("texto")
}

/** Conversão explícita. O valor original continua em [ValorLido]. */
data class Conversao(val de: Unidade, val para: Unidade, val valor: BigDecimal, val formula: String)

/** [valor] nulo em condição descrita só por texto. */
data class ValorLido(
    val citacao: Citacao,
    val original: String,
    val valor: BigDecimal?,
    val unidade: Unidade,
    val conversao: Conversao? = null
) {
    internal val base get() = conversao?.para ?: unidade
    internal val chave: String
        get() = (conversao?.valor ?: valor)?.let { "${base.name}:${it.setScale(2, RoundingMode.HALF_UP).toPlainString()}" }
            ?: "T:${simples(original).filter { it.isLetterOrDigit() }}"
}

sealed class CelulaComparada {
    abstract val documentoId: String

    data class Informada(override val documentoId: String, val valores: List<ValorLido>) : CelulaComparada() {
        /** Verdadeiro quando o mesmo documento afirma coisas diferentes. As duas citações ficam em [valores]. */
        val contraditoria get() = valores.map { it.chave }.distinct().size > 1
    }

    /** O documento foi lido e não traz a informação. */
    data class Ausente(override val documentoId: String) : CelulaComparada()
}

enum class SituacaoLinha { IGUAL, DIFERENTE, AUSENCIA, CONTRADICAO, INCOMPATIVEL }

/**
 * [celulas] seguem a ordem dos materiais lidos.
 * [crescente]: ids do menor para o maior valor. Não diz qual é melhor. Nulo quando não dá para ordenar.
 */
data class LinhaComparada(
    val criterio: Criterio,
    val celulas: List<CelulaComparada>,
    val situacao: SituacaoLinha,
    val crescente: List<String>?,
    val observacao: String?
)

data class Comparacao(
    val pedido: PedidoComparacao,
    val lidos: List<MaterialComparado.Lido>,
    val naoLidos: List<MaterialComparado.NaoLido>,
    val linhas: List<LinhaComparada>,
    val instrucoes: List<InstrucaoEmbutida>,
    val avisos: List<String>
)

// Sobre texto sem acento. Um rótulo contido em outro mais longo é ignorado.
private val rotulos = listOf(
    Criterio.PRAZO to """prazo""",
    Criterio.CET to """custo efetivo total|cet""",
    Criterio.TAXA_ADMINISTRACAO to """taxa de administracao""",
    Criterio.FUNDO_RESERVA to """fundo de reserva""",
    Criterio.MULTA to """juros de mora|multa|mora""",
    Criterio.JUROS to """taxa de juros|juros|taxa""",
    Criterio.TARIFA to """tarifas?""",
    Criterio.SEGURO to """seguro""",
    Criterio.VALOR_TOTAL to """custo total|valor total|total a pagar""",
    Criterio.CARENCIA to """carencia""",
    Criterio.GARANTIA to """garantias?""",
    Criterio.LANCE to """lance|contemplacao""",
    Criterio.CONDICAO to """condicao|condicoes|exige|exigencia|mediante"""
).map { (c, r) -> c to Regex("""\b(?:$r)\b""") }

private const val NUMERO = """\d+(?:\.\d{3})*(?:,\d+)?(?:\.\d+)?"""
private val percentual =
    Regex("""($NUMERO)\s*%(?:\s*(a\.\s?m\.|ao mes\b|por mes\b|mensa(?:l|is)\b|a\.\s?a\.|ao ano\b|por ano\b|anua(?:l|is)\b))?""")
private val dinheiro = Regex("""r\$\s*($NUMERO)(?:\s*(por mes\b|ao mes\b|mensa(?:l|is)\b|/mes\b))?""")
private val duracao = Regex("""(\d+)\s*(meses|mes|anos|ano|dias|parcelas)\b""")

private class Posto(val criterio: Criterio, val faixa: IntRange)

private fun rotulosDe(plano: String): List<Posto> {
    val todos = rotulos.flatMap { (c, rx) -> rx.findAll(plano).map { Posto(c, it.range) } }
    return todos.filter { p ->
        todos.none { o ->
            o !== p &&
                o.faixa.first <= p.faixa.first &&
                o.faixa.last >= p.faixa.last &&
                o.faixa.last - o.faixa.first > p.faixa.last - p.faixa.first
        }
    }.sortedBy { it.faixa.first }
}

private fun decimal(s: String): BigDecimal? = when {
    ',' in s -> s.replace(".", "").replace(',', '.')
    Regex("""\d{1,3}(?:\.\d{3})+""").matches(s) -> s.replace(".", "")
    else -> s
}.toBigDecimalOrNull()

private fun anualizar(taxa: BigDecimal): Conversao {
    val anual = (BigDecimal.ONE + taxa.movePointLeft(2)).pow(12).subtract(BigDecimal.ONE)
        .movePointRight(2).setScale(4, RoundingMode.HALF_UP)
    return Conversao(Unidade.AO_MES, Unidade.AO_ANO, anual, "(1 + taxa ao mês)^12 - 1 (juros compostos)")
}

private fun valoresDe(c: Citacao): List<Pair<Criterio, ValorLido>> {
    val plano = simples(c.texto)
    val postos = rotulosDe(plano)
    fun original(f: IntRange) = if (plano.length == c.texto.length) c.texto.substring(f) else plano.substring(f)

    /** O rótulo anterior mais próximo que aceita o valor; sem nenhum antes, o primeiro depois. */
    fun dono(pos: Int, aceita: Set<Criterio>): Criterio? = (
        postos.lastOrNull { it.faixa.first < pos && it.criterio in aceita }
            ?: postos.firstOrNull { it.faixa.first >= pos && it.criterio in aceita }
        )?.criterio

    val lidos = mutableListOf<Pair<Criterio, ValorLido>>()
    val taxas = setOf(
        Criterio.JUROS,
        Criterio.CET,
        Criterio.TAXA_ADMINISTRACAO,
        Criterio.FUNDO_RESERVA,
        Criterio.TARIFA,
        Criterio.SEGURO,
        Criterio.MULTA,
        Criterio.VALOR_TOTAL
    )
    percentual.findAll(plano).forEach { m ->
        val n = decimal(m.groupValues[1]) ?: return@forEach
        val periodo = m.groupValues[2]
        val unidade = when {
            periodo.isEmpty() -> Unidade.PERCENTUAL
            periodo.startsWith("a.") && periodo.endsWith("a.") || "ano" in periodo || periodo.startsWith("anua") -> Unidade.AO_ANO
            else -> Unidade.AO_MES
        }
        val criterio = dono(m.range.first, taxas)
            ?: Criterio.JUROS.takeIf { unidade != Unidade.PERCENTUAL } ?: return@forEach
        lidos += criterio to ValorLido(
            c,
            original(m.range),
            n,
            unidade,
            if (unidade == Unidade.AO_MES) anualizar(n) else null
        )
    }
    dinheiro.findAll(plano).forEach { m ->
        val n = decimal(m.groupValues[1].trimEnd('.')) ?: return@forEach
        val criterio = dono(m.range.first, taxas - Criterio.JUROS - Criterio.CET) ?: return@forEach
        val unidade = if (m.groupValues[2].isEmpty()) Unidade.REAIS else Unidade.REAIS_AO_MES
        lidos += criterio to ValorLido(c, original(m.range), n, unidade)
    }
    duracao.findAll(plano).forEach { m ->
        val n = m.groupValues[1].toBigDecimal()
        val criterio = dono(m.range.first, setOf(Criterio.PRAZO, Criterio.CARENCIA))
            ?: Criterio.PRAZO.takeIf { m.groupValues[2] == "parcelas" } ?: return@forEach
        val anos = m.groupValues[2].startsWith("ano")
        val unidade = if (m.groupValues[2] == "dias") Unidade.DIAS else Unidade.MESES
        val meses = if (anos) n.multiply(BigDecimal(12)) else n
        // Anos viram meses, com a conta registrada em original.
        val texto = original(m.range) + if (anos) " (= ${meses.toPlainString()} meses)" else ""
        lidos += criterio to ValorLido(c, texto, meses, unidade)
    }
    postos.filter { it.criterio.textual }.map { it.criterio }.distinct()
        .filter { criterio -> lidos.none { it.first == criterio } }
        .forEach { lidos += it to ValorLido(c, c.texto, null, Unidade.TEXTO) }
    return lidos
}

private fun linha(criterio: Criterio, celulas: List<CelulaComparada>): LinhaComparada {
    val informadas = celulas.filterIsInstance<CelulaComparada.Informada>()
    fun sem(situacao: SituacaoLinha, obs: String?) = LinhaComparada(criterio, celulas, situacao, null, obs)

    if (informadas.any { it.contraditoria }) {
        return sem(SituacaoLinha.CONTRADICAO, "Um documento traz valores diferentes para o mesmo item. Confirme antes de comparar.")
    }
    if (informadas.size < celulas.size) {
        return sem(SituacaoLinha.AUSENCIA, "Há documento sem esta informação.")
    }
    val valores = informadas.map { it.valores.first() }
    if (valores.any { it.valor == null }) {
        val iguais = valores.map { it.chave }.distinct().size == 1
        return sem(if (iguais) SituacaoLinha.IGUAL else SituacaoLinha.DIFERENTE, "Condições em texto: leia lado a lado.")
    }
    if (valores.map { it.base }.distinct().size > 1) {
        return sem(SituacaoLinha.INCOMPATIVEL, "Unidades diferentes: não há como ordenar.")
    }
    if (valores.first().base == Unidade.PERCENTUAL && criterio in setOf(Criterio.JUROS, Criterio.CET)) {
        return sem(SituacaoLinha.INCOMPATIVEL, "Taxa sem período (mês ou ano): não há como ordenar.")
    }
    val obs = if (valores.any { it.conversao != null }) "Taxa mensal convertida para anual por juros compostos." else null
    if (valores.map { it.chave }.distinct().size == 1) return sem(SituacaoLinha.IGUAL, obs)
    val ordem = informadas.sortedBy { i -> i.valores.first().let { it.conversao?.valor ?: it.valor } }.map { it.documentoId }
    return LinhaComparada(criterio, celulas, SituacaoLinha.DIFERENTE, ordem, obs)
}

/** Compara só os materiais que o gerente selecionou. O pedido volta igual: documento nenhum o altera. */
fun comparar(pedido: PedidoComparacao, materiais: List<MaterialComparado>): Comparacao {
    require(materiais.map { it.id }.distinct().size == materiais.size) { "Materiais com identificador repetido" }
    val escolhidos = pedido.selecionados.distinct().mapNotNull { id -> materiais.firstOrNull { it.id == id } }
    val lidos = escolhidos.filterIsInstance<MaterialComparado.Lido>()
    val naoLidos = escolhidos.filterIsInstance<MaterialComparado.NaoLido>()
    val conteudos = lidos.map { it to isolar(it.id, it.nome, it.texto) }
    val valores = conteudos.map { (m, c) -> m.id to c.dados.flatMap { valoresDe(it) } }

    val linhas = if (lidos.size < 2) {
        emptyList()
    } else {
        Criterio.entries.mapNotNull { criterio ->
            val celulas = valores.map { (id, lista) ->
                val achados = lista.filter { it.first == criterio }.map { it.second }
                if (achados.isEmpty()) CelulaComparada.Ausente(id) else CelulaComparada.Informada(id, achados)
            }
            if (!criterio.sempre && celulas.all { it is CelulaComparada.Ausente }) null else linha(criterio, celulas)
        }
    }
    val instrucoes = conteudos.flatMap { it.second.instrucoes }
    val avisos = buildList {
        naoLidos.forEach { add("Não lido: ${it.nome}. ${it.motivo}") }
        if (lidos.size < 2) add("É preciso ter pelo menos dois materiais lidos para comparar.")
        if (instrucoes.isNotEmpty()) add("Há trechos que dão ordens nos documentos. Foram ignorados.")
    }
    return Comparacao(pedido, lidos, naoLidos, linhas, instrucoes, avisos)
}
