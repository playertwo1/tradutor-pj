package br.com.notefael.tradutorpj

/** Abas da tela Revisar: prévia em tela inteira ou painel completo de revisão. */
enum class AbaRevisar { PREVIA, REVISAO }

/** Indicador de atenção ou bloqueio exibido na aba Revisão. */
enum class IndicadorRevisao { NENHUM, ATENCAO, BLOQUEIO }

/** Grupo único de ações principais exibido na barra fixa inferior da tela Revisar. */
sealed class GrupoAcaoRevisar {
    data object AprovarRascunho : GrupoAcaoRevisar()
    data object ConferirAntesDeAprovar : GrupoAcaoRevisar()
    data object BloqueadoPorInconsistencia : GrupoAcaoRevisar()
    data class Aprovado(val podeCompartilhar: Boolean) : GrupoAcaoRevisar()
}

/**
 * Define o indicador da aba Revisão conforme o laudo e eventual correção automática.
 * Inconsistência tem prioridade máxima (bloqueio); revisão necessária ou correção automática mostram atenção.
 */
fun indicadorAbaRevisao(laudo: LaudoConferencia?, temCorrecaoAutomatica: Boolean): IndicadorRevisao = when {
    laudo?.classificacao == ClassificacaoConferencia.Inconsistencia -> IndicadorRevisao.BLOQUEIO
    laudo?.classificacao == ClassificacaoConferencia.RevisaoNecessaria || temCorrecaoAutomatica -> IndicadorRevisao.ATENCAO
    else -> IndicadorRevisao.NENHUM
}

/**
 * Decide qual grupo de ações principais fica fixo no rodapé da tela Revisar.
 * Preserva D7 (rascunho não apresenta nem compartilha) e H2 (inconsistência bloqueia sem liberação manual).
 */
fun grupoAcaoRevisar(
    aprovada: Boolean,
    laudo: LaudoConferencia?,
    conferenciaExplicita: Boolean,
    podeCompartilhar: Boolean,
): GrupoAcaoRevisar {
    if (aprovada) return GrupoAcaoRevisar.Aprovado(podeCompartilhar = podeCompartilhar)
    if (laudo?.classificacao == ClassificacaoConferencia.Inconsistencia) {
        return GrupoAcaoRevisar.BloqueadoPorInconsistencia
    }
    if (laudo?.classificacao == ClassificacaoConferencia.RevisaoNecessaria && !conferenciaExplicita) {
        return GrupoAcaoRevisar.ConferirAntesDeAprovar
    }
    return GrupoAcaoRevisar.AprovarRascunho
}

/** Rótulo do botão de aprovação conforme o estado de gravação em andamento. */
fun rotuloAprovar(aprovando: Boolean): String = if (aprovando) "Aprovando e salvando…" else "Aprovar e salvar"

/** Selo compacto de estado exibido no cabeçalho da tela Revisar. */
fun rotuloSeloRevisar(aprovada: Boolean, versao: Int): String =
    if (aprovada) "✓ Aprovado v$versao" else "Rascunho · Revisar"
