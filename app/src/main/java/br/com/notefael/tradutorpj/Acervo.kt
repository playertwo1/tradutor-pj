package br.com.notefael.tradutorpj

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/*
 * M19 · Biblioteca e reuso offline: busca, reabertura congelada, troca de cliente e acervo (D12, D15, H9).
 * Nenhuma função daqui usa rede. As de `Biblioteca` acessam o Room: chame fora da thread principal.
 */

// ---- M19.2 · Busca ----

enum class EstadoAcervo { TODOS, RASCUNHO, APROVADO }

/** `produto` nulo aceita todos. */
data class FiltroAcervo(val texto: String = "", val produto: String? = null, val estado: EstadoAcervo = EstadoAcervo.TODOS)

/** Um atendimento. `versoes` traz só as que passaram no filtro, da maior para a menor; `ausentes` são ids aprovados sem HTML. */
data class ItemAcervo(val versoes: List<Ficha>, val ausentes: Set<String>) {
    val atual get() = versoes.first()
    val data get() = versoes.maxOf { it.data }
}

sealed class ResultadoBusca {
    object AcervoVazio : ResultadoBusca()
    object SemResultado : ResultadoBusca()
    data class Itens(val itens: List<ItemAcervo>) : ResultadoBusca()
}

private val REGEX_ACENTOS = Regex("""\p{M}""")
private val REGEX_ESPACOS = Regex("""\s+""")
private val DATA_ACERVO: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT)

private fun semAcentos(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(REGEX_ACENTOS, "").lowercase()

private fun indice(f: Ficha) = semAcentos(
    "${f.produto} ${f.cliente} v${f.versao} ${Instant.ofEpochMilli(f.data).atZone(ZoneId.systemDefault()).format(DATA_ACERVO)}"
)

/** Todas as palavras do texto precisam aparecer em produto, cliente, versão ou data. Sem acento nem caixa. */
fun buscarAcervo(fichas: List<Ficha>, filtro: FiltroAcervo, temArquivo: (Ficha) -> Boolean): ResultadoBusca {
    val ativas = fichas.filter { it.excluidaEm == null }
    if (ativas.isEmpty()) return ResultadoBusca.AcervoVazio
    val palavras = if (filtro.texto.isBlank()) {
        emptyList()
    } else {
        semAcentos(filtro.texto).split(REGEX_ESPACOS).filter { it.isNotEmpty() }
    }
    val itens = ativas.filter { f ->
        (filtro.produto == null || f.produto == filtro.produto) &&
            (filtro.estado == EstadoAcervo.TODOS || f.aprovada == (filtro.estado == EstadoAcervo.APROVADO)) &&
            (palavras.isEmpty() || indice(f).let { i -> palavras.all { it in i } })
    }.groupBy { it.grupo }.values.map { grupo ->
        val versoes = grupo.sortedWith(compareByDescending<Ficha> { it.versao }.thenByDescending { it.data })
        ItemAcervo(versoes, versoes.filter { it.aprovada && !temArquivo(it) }.map { it.id }.toSet())
    }.sortedByDescending { it.data }
    return if (itens.isEmpty()) ResultadoBusca.SemResultado else ResultadoBusca.Itens(itens)
}

fun Biblioteca.buscar(filtro: FiltroAcervo): ResultadoBusca = buscarAcervo(dao.todas(), filtro) { arquivo(it).isFile }

// ---- M19.3 · Reabrir e trocar cliente ----

sealed class ReaberturaAcervo {
    /** HTML gravado na aprovação, byte a byte. Não passa pelo modelo atual. */
    data class Congelado(val html: String) : ReaberturaAcervo()

    /** Rascunho não tem arquivo: é montado a partir dos dados. */
    data class Rascunho(val html: String) : ReaberturaAcervo()

    /** Aprovado sem arquivo (ou ilegível). Não é regenerado em silêncio. */
    object ArquivoAusente : ReaberturaAcervo()
}

fun Biblioteca.reabrir(f: Ficha, escuro: Boolean? = null): ReaberturaAcervo {
    if (ehModeloInicial(f)) return ReaberturaAcervo.Congelado(htmlParaLeitor(f, escuro))
    if (!f.aprovada) return ReaberturaAcervo.Rascunho(htmlParaLeitor(f, escuro))
    val texto = runCatching { arquivo(f).readText() }.getOrNull()
    return if (texto.isNullOrBlank()) ReaberturaAcervo.ArquivoAusente else ReaberturaAcervo.Congelado(texto)
}

/** `restos`: palavras do nome anterior que sobraram soltas nos textos, para conferir antes de aprovar. */
data class CopiaLimpa(val ficha: Ficha, val restos: List<String>)

private const val SEM_CLIENTE = "Dados ilustrativos"
private val sufixoSocial = Regex("""(?i)[\s,]+(ltda\.?|me|epp|eireli|s\.?\s?a\.?|s/a)$""")

private fun padraoDoNome(nome: String): Regex {
    val corpo = semAcentos(nome).trim().split(Regex("""\s+""")).joinToString("""(?:\s|&nbsp;)+""") { palavra ->
        palavra.map { c ->
            when (c) {
                'a' -> "[aáàâãä]"
                'e' -> "[eéèêë]"
                'i' -> "[iíìîï]"
                'o' -> "[oóòôõö]"
                'u' -> "[uúùûü]"
                'c' -> "[cç]"
                'n' -> "[nñ]"
                '&' -> "(?:&amp;|&)"
                '\'', '’' -> """(?:\\?['’]|&#39;)"""
                else -> Regex.escape(c.toString())
            }
        }.joinToString("")
    }
    return Regex("""(?<![\p{L}\p{N}])(?:$corpo)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
}

private fun mapear(valor: Any, transformar: (String) -> String): Any = when (valor) {
    is String -> if (valor.startsWith("data:")) valor else transformar(valor)
    is JSONObject -> JSONObject().also { o -> valor.keys().forEach { o.put(it, mapear(valor.get(it), transformar)) } }
    is JSONArray -> JSONArray().also { a -> for (i in 0 until valor.length()) a.put(mapear(valor.get(i), transformar)) }
    else -> valor
}

/**
 * Cópia para outro cliente: id e grupo novos, versão 1, rascunho, mesmo prompt e modelo. A origem não muda.
 * O nome anterior (também sem acento, em outra caixa ou sem "Ltda") é trocado em todos os textos dos dados.
 */
fun copiaParaCliente(origem: Ficha, novoCliente: String, agora: Long = System.currentTimeMillis()): CopiaLimpa {
    val novo = Normalizer.normalize(novoCliente.trim(), Normalizer.Form.NFC).replace('\'', '’')
    require(novo.isNotEmpty() && novo.length <= 120 && novo.none { it in "<>\"\\`\n" }) { "Nome de cliente inválido" }
    val anterior = origem.cliente.trim()
    require(semAcentos(anterior) != semAcentos(novo)) { "O cliente é o mesmo" }
    val nomes = if (anterior.isEmpty() || anterior == SEM_CLIENTE) {
        emptyList()
    } else {
        listOf(anterior, anterior.replace(sufixoSocial, "")).filter { it.length >= 2 }.distinct()
    }
    val padroes = nomes.map(::padraoDoNome)
    fun trocar(s: String) = padroes.fold(Normalizer.normalize(s, Normalizer.Form.NFC)) { t, p -> p.replace(t) { novo } }

    val id = UUID.randomUUID().toString()
    val grupo = UUID.randomUUID().toString()
    val dados = mapear(JSONObject(origem.dados), ::trocar) as JSONObject
    if (dados.has("cliente")) dados.put("cliente", novo)
    dados.optJSONObject("pedido")?.put("atendimentoId", grupo)?.put("revisaoOrigem", id)
    dados.optJSONObject("visual")?.optJSONObject("dadosIniciais")?.let { if (it.has("cliente")) it.put("cliente", novo) }
    val ficha = origem.copy(id = id, grupo = grupo, cliente = novo, versao = 1, dados = dados.toString(), data = agora, aprovada = false)

    val textos = semAcentos(folhas(dados).joinToString("\n"))
    val doNovo = semAcentos(novo)
    val restos = nomes.firstOrNull()?.split(Regex("""[^\p{L}\p{N}]+""")).orEmpty().filter {
        val p = semAcentos(it)
        p.length >= 4 && p !in doNovo && Regex("""(?<![\p{L}\p{N}])${Regex.escape(p)}(?![\p{L}\p{N}])""").containsMatchIn(textos)
    }
    return CopiaLimpa(ficha, restos)
}

/** Grava a cópia como rascunho. A origem e o arquivo dela ficam como estão. */
fun Biblioteca.trocarCliente(origem: Ficha, novoCliente: String): CopiaLimpa = copiaParaCliente(origem, novoCliente).also { dao.gravar(it.ficha) }

// ---- Textos da ficha ----

private val IDENTIFICADORES_TECNICOS = setOf("atendimentoId", "revisaoOrigem", "css", "js", "html", "recursos")

private fun folhas(valor: Any?): Sequence<String> = when (valor) {
    is String -> sequenceOf(valor)
    is JSONObject -> valor.keys().asSequence().filter { it !in IDENTIFICADORES_TECNICOS }.flatMap { folhas(valor.get(it)) }
    is JSONArray -> (0 until valor.length()).asSequence().flatMap { folhas(valor.get(it)) }
    else -> emptySequence()
}

// ---- M19.4 · Exportar e reimportar ----

private const val FORMATO_ACERVO = "tradutor-pj-acervo"
private const val MAX_ITENS = 500

/** JSON com chaves ordenadas, para comparar conteúdo e conferir integridade. */
private fun canonico(v: Any?): String = when (v) {
    is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonico(v.get(it)) }
    is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonico(v.get(it)) }
    is String -> JSONObject.quote(v)
    else -> v.toString()
}

internal fun fichaParaJson(f: Ficha): JSONObject = JSONObject()
    .put("id", f.id)
    .put("grupo", f.grupo)
    .put("cliente", f.cliente)
    .put("produto", f.produto)
    .put("versao", f.versao)
    .put("dados", f.dados)
    .put("data", f.data)
    .put("prompt", f.prompt)
    .put("modelo", f.modelo)

/** Só aprovados (D7) por padrão. Com [incluirRascunhos], inclui rascunhos para o backup portável. A soma detecta arquivo truncado ou editado; não é assinatura. */
fun acervoParaJson(fichas: List<Ficha>, incluirRascunhos: Boolean = false): String {
    val itens = JSONArray()
    fichas.filter { it.excluidaEm == null && (incluirRascunhos || it.aprovada) }.forEach { f ->
        itens.put(fichaParaJson(f))
    }
    return JSONObject().put("formato", FORMATO_ACERVO).put("versao", 1).put("sha256", sha256Hex(canonico(itens))).put("itens", itens).toString()
}

/** Inclui aprovados e rascunhos não temporários para o pacote portável v2. */
fun acervoCompletoParaJson(fichas: List<Ficha>): String = acervoParaJson(fichas, incluirRascunhos = true)

data class Conflito(val local: Ficha, val importada: Ficha)

/** `posicao` começa em 1. O motivo não repete o conteúdo recusado. */
data class Rejeitado(val posicao: Int, val motivo: String)
data class AnaliseAcervo(
    val novos: List<Ficha>,
    val duplicadas: Int,
    val conflitos: List<Conflito>,
    val rejeitados: List<Rejeitado>
) {
    val conflitosAtivos: List<Conflito> get() = conflitos.filter { it.local.excluidaEm == null }
    val conflitosNaLixeira: List<Conflito> get() = conflitos.filter { it.local.excluidaEm != null }
}

private val idSeguro = Regex("[A-Za-z0-9-]{1,64}")

internal fun validarFichaImportada(f: Ficha) {
    require(f.id.matches(idSeguro) && f.grupo.matches(idSeguro)) { "Identificador inválido" }
    require(f.versao >= 1 && f.cliente.length <= 120 && f.produto.isNotBlank() && f.produto.length <= 80) { "Campo inválido" }
    val leitura = PacoteHibrido.ler(f.dados)
    if (leitura is PacoteHibrido.Leitura.Legado) validar(leitura.dados.optJSONObject("dados") ?: leitura.dados)
}

internal fun fichaValidaParaImportacao(f: Ficha): Boolean = runCatching {
    validarFichaImportada(if (f.id.isEmpty()) f.copy(id = "0") else f)
}.isSuccess

private fun fichaImportada(o: JSONObject): Ficha {
    // O id vira nome de arquivo: nada de separadores de caminho.
    val id = o.optString("id").ifEmpty { UUID.randomUUID().toString() }
    val grupo = o.getString("grupo")
    val f = Ficha(
        id = id, grupo = grupo, cliente = o.getString("cliente"), produto = o.getString("produto"),
        versao = o.getInt("versao"), dados = o.getString("dados"), data = o.getLong("data"),
        prompt = o.optInt("prompt", 1), modelo = o.optInt("modelo", 1), aprovada = false
    )
    validarFichaImportada(f)
    return f
}

private fun chaveDeConteudo(f: Ficha) = listOf(f.produto, f.cliente, f.versao.toString(), canonico(JSONObject(f.dados))).joinToString("\u0000")

/**
 * Lê o arquivo sem gravar nada. Aceita o acervo com soma e a lista antiga (0.1.0).
 * Falha inteira se o arquivo for ilegível, adulterado ou de versão desconhecida; item ruim vai para `rejeitados`.
 */
fun analisarAcervo(texto: String, locais: List<Ficha>): AnaliseAcervo {
    val itens = if (texto.trimStart().startsWith("[")) {
        JSONArray(texto)
    } else {
        val raiz = JSONObject(texto)
        require(raiz.getString("formato") == FORMATO_ACERVO && raiz.getInt("versao") == 1) { "Formato de acervo desconhecido" }
        raiz.getJSONArray("itens").also { require(sha256Hex(canonico(it)) == raiz.getString("sha256")) { "Arquivo corrompido ou alterado" } }
    }
    require(itens.length() in 1..MAX_ITENS) { "Acervo vazio ou grande demais" }
    val novos = mutableListOf<Ficha>()
    val conflitos = mutableListOf<Conflito>()
    val rejeitados = mutableListOf<Rejeitado>()
    var duplicadas = 0
    val conhecidos = locais.filter { it.excluidaEm == null }
        .mapNotNull { runCatching { chaveDeConteudo(it) }.getOrNull() }
        .toMutableSet()
    val idsNovos = mutableSetOf<String>()
    val gruposTrocados = mutableMapOf<List<String>, String>()
    for (i in 0 until itens.length()) {
        var f = runCatching { fichaImportada(itens.getJSONObject(i)) }.getOrElse {
            rejeitados += Rejeitado(i + 1, "Registro inválido")
            null
        } ?: continue
        if (!conhecidos.add(chaveDeConteudo(f))) {
            duplicadas++
            continue
        }
        val doGrupo = locais.filter { it.grupo == f.grupo }
        val local = locais.find { it.id == f.id }
            ?: doGrupo.find { it.versao == f.versao && it.cliente == f.cliente && it.produto == f.produto }
        if (local != null) {
            conflitos += Conflito(local, f)
            continue
        }
        // Mesmo grupo com outro cliente ou produto é outro atendimento.
        if (doGrupo.any { it.cliente != f.cliente || it.produto != f.produto }) {
            f = f.copy(grupo = gruposTrocados.getOrPut(listOf(f.grupo, f.cliente, f.produto)) { UUID.randomUUID().toString() })
        }
        if (!idsNovos.add(f.id)) f = f.copy(id = UUID.randomUUID().toString())
        novos += f
    }
    return AnaliseAcervo(novos, duplicadas, conflitos, rejeitados)
}

fun Biblioteca.analisarAcervo(texto: String): AnaliseAcervo = analisarAcervo(texto, dao.todas() + dao.lixeira())

/**
 * Grava os itens novos como rascunho e devolve o que foi gravado, para revisão.
 * Registro local só é substituído com `confirmarSubstituicao`; sem ela os conflitos não alteram nada.
 */
fun Biblioteca.gravarImportacao(
    analise: AnaliseAcervo,
    confirmarSubstituicao: Boolean = false,
    restaurarDaLixeira: Boolean = false
): List<Ficha> {
    val trocasAtivas = if (confirmarSubstituicao) analise.conflitosAtivos.distinctBy { it.local.id } else emptyList()
    val trocasLixeira = if (restaurarDaLixeira) analise.conflitosNaLixeira.distinctBy { it.local.id } else emptyList()
    val trocas = (trocasAtivas + trocasLixeira).distinctBy { it.local.id }
    val substitutas = trocas.map { it.importada.copy(id = it.local.id, grupo = it.local.grupo, aprovada = false, excluidaEm = null) }
    val gravadas = analise.novos.map { it.copy(aprovada = false) } + substitutas
    db.runInTransaction {
        gravadas.forEach(dao::gravar)
        val todas = dao.todas()
        substitutas.map { it.grupo }.distinct()
            .filter { g -> todas.none { it.grupo == g && it.aprovada } }
            .forEach { db.revisoes().excluirAprovacao(it) }
    }
    gravadas.forEach { arquivo(it).delete() }
    return gravadas
}

const val DIAS_RETENCAO_LIXEIRA = 30
const val MS_POR_DIA = 24L * 60L * 60L * 1000L
const val RETENCAO_LIXEIRA_MS = DIAS_RETENCAO_LIXEIRA * MS_POR_DIA

/** Grupo de versões na lixeira, ordenado da versão mais recente para a mais antiga. */
data class ItemLixeira(
    val grupo: String,
    val versoes: List<Ficha>,
    val excluidaEm: Long
) {
    val atual: Ficha get() = versoes.first()
}

/** Agrupa fichas da lixeira por atendimento, da exclusão mais recente para a mais antiga. */
fun agruparLixeira(fichas: List<Ficha>): List<ItemLixeira> = fichas
    .filter { it.excluidaEm != null }
    .groupBy { it.grupo }
    .map { (grupo, versoesGrupo) ->
        val ordenadas = versoesGrupo.sortedWith(compareByDescending<Ficha> { it.versao }.thenByDescending { it.data })
        val excluidaEm = versoesGrupo.maxOf { it.excluidaEm!! }
        ItemLixeira(grupo = grupo, versoes = ordenadas, excluidaEm = excluidaEm)
    }
    .sortedByDescending { it.excluidaEm }

/** Dias restantes até a remoção definitiva (0 quando já venceu ou vence hoje). */
fun diasRestantesNaLixeira(excluidaEm: Long, agora: Long = System.currentTimeMillis()): Int {
    val restanteMs = (excluidaEm + RETENCAO_LIXEIRA_MS - agora).coerceAtLeast(0L)
    if (restanteMs == 0L) return 0
    return ((restanteMs + MS_POR_DIA - 1L) / MS_POR_DIA).toInt().coerceAtMost(DIAS_RETENCAO_LIXEIRA)
}

fun rotuloExpiracaoLixeira(diasRestantes: Int): String = when {
    diasRestantes <= 0 -> "Expira hoje"
    diasRestantes == 1 -> "Expira em 1 dia"
    else -> "Expira em $diasRestantes dias"
}

/** Move todas as versões do atendimento para a lixeira somente com confirmação explícita. Sem ela, nada muda. */
fun Biblioteca.excluirComConfirmacao(
    grupo: String,
    confirmado: Boolean,
    agora: Long = System.currentTimeMillis()
): Boolean {
    if (!confirmado) return false
    return dao.moverParaLixeira(grupo, agora) > 0
}

/** Restaura todas as versões do atendimento da lixeira para a biblioteca ativa. */
fun Biblioteca.restaurarDaLixeira(grupo: String): Boolean = dao.restaurarDaLixeira(grupo) > 0

/** Apaga definitivamente apenas as versões na lixeira de [grupo] somente com confirmação. */
fun Biblioteca.excluirDefinitivamenteComConfirmacao(grupo: String, confirmado: Boolean): Boolean {
    if (!confirmado) return false
    return excluirDaLixeira(grupo)
}

/** Esvazia toda a lixeira permanentemente somente com confirmação, preservando versões ativas. Retorna quantos grupos foram limpos. */
fun Biblioteca.esvaziarLixeiraComConfirmacao(confirmado: Boolean): Int {
    if (!confirmado) return 0
    return esvaziarLixeira()
}
