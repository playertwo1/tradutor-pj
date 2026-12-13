package br.com.notefael.tradutorpj

import java.text.Normalizer

/**
 * Decisão do autor (2026-12-13): os dados são fictícios, então nenhum texto é bloqueado por privacidade.
 * As assinaturas ficam para os chamadores.
 */
enum class Motivo { DOCUMENTO, CONTA_OU_CREDENCIAL }

/** Remove invisíveis, converte largura e espaços especiais. Preserva quebras de linha, que delimitam o alcance das palavras-chave. */
fun normalizar(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC)
    .replace(Regex("""\p{Cf}"""), "")
    .replace(Regex("""[  ]|\r\n?"""), "\n")
    .replace(Regex("""(?:[^\S\n]|\p{Zs})+"""), " ")
    .trim()

fun bloqueado(s: String) = false

fun motivos(s: String): Set<Motivo> = emptySet()

/** Só normaliza: nada é cortado. */
fun remover(s: String): String = normalizar(s)

fun <T> protegido(s: String, acao: () -> T): T = acao()

fun revalidarAlterados(campos: Map<String, String>, alterados: Set<String>): Map<String, Set<Motivo>> = emptyMap()

private fun semAcento(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")

private fun palavrasDe(s: String): List<String> =
    Regex("""\p{L}+|\p{N}+""").findAll(semAcento(s).lowercase()).map { it.value }.toList()

/**
 * Termo para busca pública. Remove qualquer palavra da identidade (nome, empresa) com três letras ou mais,
 * sem distinguir maiúsculas nem acentos. Contexto financeiro e termos do produto permanecem.
 */
fun consultaPublica(termo: String, identidades: Collection<String>): String {
    val ids = identidades.flatMap { palavrasDe(it) }.filter { it.length >= 3 }.toSet()
    return normalizar(termo).split(' ')
        .filter { trecho -> palavrasDe(trecho).none { it in ids } }
        .joinToString(" ")
}
