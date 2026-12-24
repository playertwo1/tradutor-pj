package br.com.notefael.tradutorpj

import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Base de conhecimento e memória local (M35). Lógica pura: nada é gravado nem enviado aqui.
 * Toda operação devolve uma nova [BaseConhecimento]; quem chama decide quando persistir com [BaseConhecimento.paraJson].
 * O índice global e o de cada atendimento são separados, e a consulta percorre o global e o da conversa ativa.
 */
enum class EstadoFonte(val rotulo: String) {
    ATUALIZADO("Atualizado"),
    REVISAR("Revisar"),
    DESATUALIZADO("Desatualizado"),
    REFERENCIA("Referência")
}

/** Validade a menos destes dias pede revisão. */
const val DIAS_PARA_REVISAR = 30L
private const val TRECHOS_POR_MATERIAL = 3

/** Dados digitados no cadastro manual. */
data class MaterialNovo(
    val titulo: String,
    val colecao: String,
    val origem: String,
    val texto: String,
    val validade: LocalDate? = null,
    val somenteReferencia: Boolean = false
)

/** [atendimentoId] nulo: índice global. */
data class Material(
    val id: String,
    val atendimentoId: String?,
    val titulo: String,
    val colecao: String,
    val origem: String,
    val texto: String,
    val validade: LocalDate?,
    val somenteReferencia: Boolean,
    /** Cadastrado em conversa temporária: nunca é serializado. */
    val temporario: Boolean = false
) {
    fun vencido(hoje: LocalDate): Boolean = validade != null && validade.isBefore(hoje)

    /**
     * Calculado a cada consulta e nunca gravado, então reutilizar não renova a vigência.
     * Vencido prevalece sobre referência; sem validade, pede revisão.
     */
    fun estado(hoje: LocalDate): EstadoFonte = when {
        vencido(hoje) -> EstadoFonte.DESATUALIZADO
        somenteReferencia -> EstadoFonte.REFERENCIA
        validade == null || validade.isBefore(hoje.plusDays(DIAS_PARA_REVISAR)) -> EstadoFonte.REVISAR
        else -> EstadoFonte.ATUALIZADO
    }

    internal val termosIndexados: Set<String> by lazy { termosDeBusca("$titulo\n$colecao\n$texto") }

    internal val trechosIndexados: List<Pair<String, Set<String>>> by lazy {
        dividirEmTrechos(texto).map { it to termosDeBusca(it) }
    }
}

/** Conversa em andamento. [temporaria] é escolhida antes de iniciar. */
data class SessaoConhecimento(val atendimentoId: String, val temporaria: Boolean = false) {
    init {
        require(atendimentoId.isNotBlank()) { "Atendimento inválido" }
    }
}

/** O que a conversa lê e grava, para mostrar antes de iniciar (M35.3). */
data class Persistencia(
    val usaMemorias: Boolean,
    val gravaMemorias: Boolean,
    val gravaMateriais: Boolean,
    val descricao: String
)

/** [atendimentoId] nulo: memória geral. [fontes] são ids dos materiais em que a memória se apoia. */
data class MemoriaLocal(
    val id: String,
    val atendimentoId: String?,
    val texto: String,
    val fontes: List<String> = emptyList(),
    /** Desativada continua guardada e visível, mas não entra na consulta. */
    val ativa: Boolean = true
) {
    internal val termosIndexados: Set<String> by lazy { termosDeBusca(texto) }
}

data class TrechoCitavel(
    val materialId: String,
    val titulo: String,
    val colecao: String,
    val origem: String,
    val validade: LocalDate?,
    /** Posição do trecho no material, a partir de 1. */
    val posicao: Int,
    /** Cópia literal de parte do material. */
    val texto: String,
    val estado: EstadoFonte,
    val vencido: Boolean
) {
    fun citacao(): String {
        val ate = validade?.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))?.let { "válido até $it" } ?: "sem validade informada"
        return "$titulo · $origem · $ate · trecho $posicao"
    }
}

/** Resultado de uma consulta, com as memórias de fato usadas (inspeção). */
data class ConsultaConhecimento(
    val trechos: List<TrechoCitavel>,
    val memoriasUsadas: List<MemoriaLocal>
)

enum class RecusaCadastro(val mensagem: String) {
    CAMPO_VAZIO("Preencha título, coleção, origem e texto."),
    GLOBAL_EM_TEMPORARIA("Conversa temporária não alimenta a base geral."),
    ANEXO_SEM_TEXTO("O anexo não tem texto revisável.")
}

sealed class ResultadoCadastro {
    data class Aceito(val base: BaseConhecimento, val material: Material) : ResultadoCadastro()
    data class Recusado(val causa: RecusaCadastro) : ResultadoCadastro()
}

enum class RecusaMemoria(val mensagem: String) {
    DESLIGADA("A memória está desligada."),
    TEMPORARIA("Conversa temporária não grava memória."),
    TEXTO_RECUSADO("Esse texto não pode virar memória."),
    FONTE_INDISPONIVEL("A fonte não está disponível neste destino.")
}

sealed class ResultadoMemoria {
    data class Gravada(val base: BaseConhecimento, val memoria: MemoriaLocal) : ResultadoMemoria()
    data class Recusada(val causa: RecusaMemoria) : ResultadoMemoria()
}

private val palavrasVazias = setOf(
    "que", "com", "para", "por", "uma", "umas", "uns", "das", "dos", "nos", "nas", "como", "qual", "quais", "sobre", "sem", "mais"
)

private val regexAcentos = Regex("""\p{M}""")
private val regexFimFrase = Regex("""(?<=[.!?])\s+""")

private fun ehLetraOuNumero(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
    Character.UPPERCASE_LETTER,
    Character.LOWERCASE_LETTER,
    Character.TITLECASE_LETTER,
    Character.MODIFIER_LETTER,
    Character.OTHER_LETTER,
    Character.DECIMAL_DIGIT_NUMBER,
    Character.LETTER_NUMBER,
    Character.OTHER_NUMBER -> true
    else -> false
}

private fun termosDeBusca(s: String): Set<String> {
    val base = normalizar(s)
    val semAcentos = if (base.all { it.code <= 0x7F }) {
        base
    } else {
        Normalizer.normalize(base, Normalizer.Form.NFD).replace(regexAcentos, "")
    }
    val texto = semAcentos.lowercase()
    val termos = HashSet<String>()
    var i = 0
    val n = texto.length
    while (i < n) {
        val cp = texto.codePointAt(i)
        if (!ehLetraOuNumero(cp)) {
            i += Character.charCount(cp)
            continue
        }
        val inicio = i
        i += Character.charCount(cp)
        while (i < n) {
            val prox = texto.codePointAt(i)
            if (!ehLetraOuNumero(prox)) break
            i += Character.charCount(prox)
        }
        if (i - inicio >= 3) {
            val palavra = texto.substring(inicio, i)
            if (palavra !in palavrasVazias) termos.add(palavra)
        }
    }
    return termos
}

/** Quantos termos do assunto aparecem no conjunto de palavras indexadas, aceitando o plural simples. */
internal fun acertos(assunto: Set<String>, palavras: Set<String>): Int = assunto.count { it in palavras || "${it}s" in palavras || (it.endsWith("s") && it.dropLast(1) in palavras) }

/** O corte respeita o limite da guarda dos trechos do pedido, medido como ela mede (texto normalizado). */
private fun cabe(trecho: String) = normalizar(trecho).length <= LIMITE_REGRA

/** Linhas do material; linha que não cabe num trecho é dividida por frase. */
private fun frases(texto: String): List<String> = texto.split('\n')
    .flatMap { if (cabe(it)) listOf(it) else it.split(regexFimFrase) }
    .map { it.trim() }
    .filter { it.isNotEmpty() }

/** Frase que não cabe é cortada entre palavras. Uma palavra sozinha maior que o limite fica inteira. */
private fun cortar(frase: String): List<String> {
    if (cabe(frase)) return listOf(frase)
    val inicios = ArrayList<Int>()
    val fins = ArrayList<Int>()
    var pos = 0
    val n = frase.length
    while (pos < n) {
        while (pos < n && frase[pos].isWhitespace()) pos++
        if (pos >= n) break
        val ini = pos
        while (pos < n && !frase[pos].isWhitespace()) pos++
        inicios.add(ini)
        fins.add(pos)
    }
    val total = inicios.size
    if (total == 0) return listOf(frase)
    val partes = ArrayList<String>()
    var i = 0
    while (i < total) {
        val inicio = if (i == 0) 0 else inicios[i]
        var lo = i
        while (lo + 1 < total && fins[lo + 1] - inicio <= LIMITE_REGRA) {
            lo++
        }
        if (!cabe(frase.substring(inicio, fins[lo]))) {
            var hi = lo - 1
            lo = i
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (cabe(frase.substring(inicio, fins[mid]))) {
                    lo = mid
                } else {
                    hi = mid - 1
                }
            }
        } else if (lo + 1 < total && cabe(frase.substring(inicio, fins[lo + 1]))) {
            lo++
            var passo = 1
            while (lo + passo < total && cabe(frase.substring(inicio, fins[lo + passo]))) {
                lo += passo
                passo *= 2
            }
            var hi = minOf(lo + passo, total - 1)
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (cabe(frase.substring(inicio, fins[mid]))) {
                    lo = mid
                } else {
                    hi = mid - 1
                }
            }
        }
        partes += frase.substring(inicio, fins[lo])
        i = lo + 1
    }
    return partes
}

/** Cada trecho é cópia literal do material. */
private fun dividirEmTrechos(texto: String): List<String> = frases(texto).flatMap { cortar(it) }

/** A frase inteira de onde o trecho foi cortado, quando ela não cabe num trecho; senão, nulo. */
internal fun fraseCortada(textoDoMaterial: String, trecho: String): String? = frases(textoDoMaterial).firstOrNull { !cabe(it) && trecho in it }

data class BaseConhecimento(
    val global: List<Material> = emptyList(),
    val porAtendimento: Map<String, List<Material>> = emptyMap(),
    val memoriasGerais: List<MemoriaLocal> = emptyList(),
    val memoriasPorAtendimento: Map<String, List<MemoriaLocal>> = emptyMap(),
    val memoriaLigada: Boolean = true
) {
    fun persistencia(sessao: SessaoConhecimento): Persistencia = when {
        sessao.temporaria -> Persistencia(
            usaMemorias = false,
            gravaMemorias = false,
            gravaMateriais = false,
            descricao = "Conversa temporária: não usa nem grava memórias, e materiais cadastrados aqui não são salvos."
        )
        !memoriaLigada -> Persistencia(
            usaMemorias = false,
            gravaMemorias = false,
            gravaMateriais = true,
            descricao = "Memória desligada: não usa nem grava memórias. Materiais cadastrados continuam salvos."
        )
        else -> Persistencia(
            usaMemorias = true,
            gravaMemorias = true,
            gravaMateriais = true,
            descricao = "Usa memórias gerais e desta conversa. Grava somente o que você confirmar."
        )
    }

    fun ligarMemoria(ligada: Boolean): BaseConhecimento = copy(memoriaLigada = ligada)

    /** Materiais que esta conversa pode ver: o índice global e o dela. Ponto único de acesso. */
    fun materiais(sessao: SessaoConhecimento): List<Material> = global + porAtendimento[sessao.atendimentoId].orEmpty()

    /** Sugestões de assunto, apenas a partir do que a conversa pode ver. */
    fun colecoes(sessao: SessaoConhecimento): List<String> = materiais(sessao).map { it.colecao }.distinct().sorted()

    /** Memórias que a conversa pode administrar, mesmo com o uso desligado. */
    fun memorias(sessao: SessaoConhecimento): List<MemoriaLocal> = memoriasGerais + memoriasPorAtendimento[sessao.atendimentoId].orEmpty()

    fun cadastrar(
        sessao: SessaoConhecimento,
        novo: MaterialNovo,
        noIndiceGlobal: Boolean = false,
        id: String = UUID.randomUUID().toString()
    ): ResultadoCadastro {
        val campos = listOf(novo.titulo, novo.colecao, novo.origem, novo.texto)
        if (campos.any { it.isBlank() }) return ResultadoCadastro.Recusado(RecusaCadastro.CAMPO_VAZIO)
        if (noIndiceGlobal && sessao.temporaria) return ResultadoCadastro.Recusado(RecusaCadastro.GLOBAL_EM_TEMPORARIA)

        val material = Material(
            id = id,
            atendimentoId = if (noIndiceGlobal) null else sessao.atendimentoId,
            titulo = novo.titulo.trim(),
            colecao = novo.colecao.trim(),
            origem = novo.origem.trim(),
            texto = novo.texto.trim(),
            validade = novo.validade,
            somenteReferencia = novo.somenteReferencia,
            temporario = sessao.temporaria
        )
        val base = if (noIndiceGlobal) {
            require(global.none { it.id == id }) { "Id de material repetido" }
            copy(global = global + material)
        } else {
            val atuais = porAtendimento[sessao.atendimentoId].orEmpty()
            require(atuais.none { it.id == id }) { "Id de material repetido" }
            copy(porAtendimento = porAtendimento + (sessao.atendimentoId to atuais + material))
        }
        return ResultadoCadastro.Aceito(base, material)
    }

    /**
     * Cadastra o texto revisado de um anexo (Anexos.kt), no índice da conversa.
     * O id é "anexo:<id do anexo>": use-o em [removerFonte] quando o anexo for removido.
     */
    fun cadastrarAnexo(
        sessao: SessaoConhecimento,
        anexo: Anexo,
        colecao: String,
        validade: LocalDate? = null
    ): ResultadoCadastro {
        val texto = (anexo.estado as? EstadoAnexo.PreviaPronta)?.texto
        if (texto.isNullOrBlank()) return ResultadoCadastro.Recusado(RecusaCadastro.ANEXO_SEM_TEXTO)
        return cadastrar(
            sessao,
            MaterialNovo(anexo.nome, colecao, "Anexo do atendimento", texto, validade),
            id = "anexo:${anexo.id}"
        )
    }

    /**
     * Remove uma fonte do índice global ou desta conversa. Memórias apoiadas nela deixam de ser usadas.
     */
    fun removerFonte(sessao: SessaoConhecimento, materialId: String): BaseConhecimento {
        require(materiais(sessao).any { it.id == materialId }) { "Fonte desconhecida" }
        if (global.any { it.id == materialId }) return copy(global = global.filterNot { it.id == materialId })
        val restantes = porAtendimento[sessao.atendimentoId].orEmpty().filterNot { it.id == materialId }
        return copy(porAtendimento = porAtendimento + (sessao.atendimentoId to restantes))
    }

    /** Descarta o que foi cadastrado numa conversa temporária. Chame ao encerrá-la. */
    fun encerrar(sessao: SessaoConhecimento): BaseConhecimento {
        if (!sessao.temporaria) return this
        val restantes = porAtendimento[sessao.atendimentoId].orEmpty().filterNot { it.temporario }
        return copy(porAtendimento = porAtendimento + (sessao.atendimentoId to restantes))
    }

    /**
     * Grava uma memória confirmada pelo gerente. Memória geral não aceita texto que contorne proteções.
     */
    fun memorizar(
        sessao: SessaoConhecimento,
        texto: String,
        geral: Boolean = false,
        fontes: List<String> = emptyList(),
        id: String = UUID.randomUUID().toString()
    ): ResultadoMemoria {
        if (sessao.temporaria) return ResultadoMemoria.Recusada(RecusaMemoria.TEMPORARIA)
        if (!memoriaLigada) return ResultadoMemoria.Recusada(RecusaMemoria.DESLIGADA)
        val recusado = if (geral) impedimentoDaRegra(texto) != null else texto.isBlank()
        if (recusado) return ResultadoMemoria.Recusada(RecusaMemoria.TEXTO_RECUSADO)
        val disponiveis = materiais(sessao).filterNot { it.temporario }.map { it.id }.toSet()
        if (!disponiveis.containsAll(fontes)) return ResultadoMemoria.Recusada(RecusaMemoria.FONTE_INDISPONIVEL)

        val memoria = MemoriaLocal(id, if (geral) null else sessao.atendimentoId, texto.trim(), fontes.distinct())
        val base = if (geral) {
            copy(memoriasGerais = memoriasGerais + memoria)
        } else {
            copy(
                memoriasPorAtendimento = memoriasPorAtendimento +
                    (sessao.atendimentoId to memoriasPorAtendimento[sessao.atendimentoId].orEmpty() + memoria)
            )
        }
        return ResultadoMemoria.Gravada(base, memoria)
    }

    /** Troca o texto de uma memória, com as mesmas recusas de [memorizar]. Lugar e estado continuam. */
    fun editarMemoria(sessao: SessaoConhecimento, memoriaId: String, texto: String): ResultadoMemoria {
        val atual = requireNotNull(memorias(sessao).firstOrNull { it.id == memoriaId }) { "Memória desconhecida" }
        val geral = atual.atendimentoId == null
        val r = esquecer(sessao, memoriaId).memorizar(sessao, texto, geral, atual.fontes, memoriaId)
        if (r !is ResultadoMemoria.Gravada) return r
        val nova = r.memoria.copy(ativa = atual.ativa)
        return ResultadoMemoria.Gravada(trocarMemoria(nova), nova)
    }

    fun ativarMemoria(sessao: SessaoConhecimento, memoriaId: String, ativa: Boolean): BaseConhecimento {
        val atual = requireNotNull(memorias(sessao).firstOrNull { it.id == memoriaId }) { "Memória desconhecida" }
        return trocarMemoria(atual.copy(ativa = ativa))
    }

    private fun trocarMemoria(nova: MemoriaLocal): BaseConhecimento {
        fun List<MemoriaLocal>.trocada() = map { if (it.id == nova.id) nova else it }
        val atendimento = nova.atendimentoId ?: return copy(memoriasGerais = memoriasGerais.trocada())
        val atuais = memoriasPorAtendimento[atendimento].orEmpty()
        return copy(memoriasPorAtendimento = memoriasPorAtendimento + (atendimento to atuais.trocada()))
    }

    fun esquecer(sessao: SessaoConhecimento, memoriaId: String): BaseConhecimento {
        require(memorias(sessao).any { it.id == memoriaId }) { "Memória desconhecida" }
        if (memoriasGerais.any { it.id == memoriaId }) {
            return copy(memoriasGerais = memoriasGerais.filterNot { it.id == memoriaId })
        }
        val restantes = memoriasPorAtendimento[sessao.atendimentoId].orEmpty().filterNot { it.id == memoriaId }
        return copy(memoriasPorAtendimento = memoriasPorAtendimento + (sessao.atendimentoId to restantes))
    }

    /** Pesquisa por assunto, sem distinguir acentos. */
    fun consultar(sessao: SessaoConhecimento, assunto: String, hoje: LocalDate = LocalDate.now()): ConsultaConhecimento {
        val termos = termosDeBusca(assunto)
        if (termos.isEmpty()) return ConsultaConhecimento(emptyList(), emptyList())
        val visiveis = materiais(sessao)

        val trechos = visiveis
            .map { it to acertos(termos, it.termosIndexados) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Material, Int>> { it.second }.thenBy { it.first.vencido(hoje) })
            .flatMap { (m, _) ->
                val partes = m.trechosIndexados.mapIndexed { i, (t, palavras) -> Triple(i + 1, t, acertos(termos, palavras)) }
                // Acerto só no título ou na coleção: cita o começo do material.
                val escolhidas = partes.filter { it.third > 0 }.sortedByDescending { it.third }
                    .take(TRECHOS_POR_MATERIAL).ifEmpty { partes.take(1) }
                escolhidas.map { (posicao, texto, _) ->
                    TrechoCitavel(
                        m.id, m.titulo, m.colecao, m.origem, m.validade, posicao, texto,
                        m.estado(hoje), m.vencido(hoje)
                    )
                }
            }

        val usadas = if (!persistencia(sessao).usaMemorias) {
            emptyList()
        } else {
            // Fonte removida derruba a memória; fonte de outra conversa continua valendo.
            val ids = (global + porAtendimento.values.flatten()).map { it.id }.toSet()
            memorias(sessao).filter { it.ativa && ids.containsAll(it.fontes) && acertos(termos, it.termosIndexados) > 0 }
        }
        return ConsultaConhecimento(trechos, usadas)
    }

    /** Materiais de conversa temporária ficam de fora. */
    fun paraJson(): String {
        fun material(m: Material) = JSONObject()
            .put("id", m.id).put("titulo", m.titulo).put("colecao", m.colecao).put("origem", m.origem)
            .put("texto", m.texto).put("somenteReferencia", m.somenteReferencia)
            .apply { m.validade?.let { put("validade", it.toString()) } }

        fun memoria(m: MemoriaLocal) = JSONObject()
            .put("id", m.id).put("texto", m.texto).put("ativa", m.ativa).put("fontes", JSONArray().apply { m.fontes.forEach { put(it) } })

        fun materiaisJson(l: List<Material>) = JSONArray().apply { l.filterNot { it.temporario }.forEach { put(material(it)) } }
        fun memoriasJson(l: List<MemoriaLocal>) = JSONArray().apply { l.forEach { put(memoria(it)) } }

        val atendimentos = JSONObject()
        porAtendimento.forEach { (id, l) -> if (l.any { !it.temporario }) atendimentos.put(id, materiaisJson(l)) }
        val memoriasDeAtendimento = JSONObject()
        memoriasPorAtendimento.forEach { (id, l) -> if (l.isNotEmpty()) memoriasDeAtendimento.put(id, memoriasJson(l)) }

        return JSONObject()
            .put("versao", 1)
            .put("memoriaLigada", memoriaLigada)
            .put("global", materiaisJson(global))
            .put("atendimentos", atendimentos)
            .put("memoriasGerais", memoriasJson(memoriasGerais))
            .put("memoriasAtendimentos", memoriasDeAtendimento)
            .toString()
    }

    companion object {
        /** Lança exceção em JSON ilegível ou de versão desconhecida. */
        fun deJson(json: String): BaseConhecimento {
            val raiz = JSONObject(json)
            require(raiz.getInt("versao") == 1) { "Versão da base não suportada" }

            fun objetos(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }

            fun materiais(a: JSONArray, atendimento: String?) = objetos(a).map { o ->
                Material(
                    o.getString("id"),
                    atendimento,
                    o.getString("titulo"),
                    o.getString("colecao"),
                    o.getString("origem"),
                    o.getString("texto"),
                    if (o.has("validade")) LocalDate.parse(o.getString("validade")) else null,
                    o.getBoolean("somenteReferencia")
                )
            }

            fun memorias(a: JSONArray, atendimento: String?) = objetos(a).map { o ->
                val fontes = o.getJSONArray("fontes")
                MemoriaLocal(
                    o.getString("id"),
                    atendimento,
                    o.getString("texto"),
                    (0 until fontes.length()).map { fontes.getString(it) },
                    o.optBoolean("ativa", true)
                )
            }

            fun chaves(o: JSONObject): List<String> = o.keys().asSequence().map { it.toString() }.toList()

            val atendimentos = raiz.getJSONObject("atendimentos")
            val deAtendimento = raiz.getJSONObject("memoriasAtendimentos")
            return BaseConhecimento(
                global = materiais(raiz.getJSONArray("global"), null),
                porAtendimento = chaves(atendimentos).associateWith { materiais(atendimentos.getJSONArray(it), it) },
                memoriasGerais = memorias(raiz.getJSONArray("memoriasGerais"), null),
                memoriasPorAtendimento = chaves(deAtendimento).associateWith { memorias(deAtendimento.getJSONArray(it), it) },
                memoriaLigada = raiz.getBoolean("memoriaLigada")
            )
        }
    }
}
