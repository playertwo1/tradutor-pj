package br.com.notefael.tradutorpj

/*
 * M58.3 · Início e fim de cada medição, definidos antes de medir (instantes em ms do mesmo relógio monotônico).
 * Provedor: do envio do pedido à resposta completa.
 * Renderização: da entrega do HTML à WebView até o fim do carregamento da página.
 * Captura: do pedido de captura ao retorno dos dados do leitor.
 * Controle utilizável: da entrega do HTML até o primeiro controle responder. Fim de carga de imagem não conta.
 */
enum class MarcoDesempenho {
    PROVEDOR_INICIO,
    PROVEDOR_FIM,
    RENDER_INICIO,
    RENDER_FIM,
    CAPTURA_INICIO,
    CAPTURA_FIM,
    CONTROLE_UTILIZAVEL
}

/** null = etapa sem os dois marcos, ou fim antes do início: tentativa incompleta, nunca zero. */
data class DuracoesDesempenho(val provedor: Long?, val renderizacao: Long?, val captura: Long?, val controle: Long?)

fun medirDuracoes(marcos: Map<MarcoDesempenho, Long>): DuracoesDesempenho {
    fun entre(inicio: MarcoDesempenho, fim: MarcoDesempenho): Long? {
        val a = marcos[inicio] ?: return null
        val b = marcos[fim] ?: return null
        return (b - a).takeIf { it >= 0 }
    }
    return DuracoesDesempenho(
        provedor = entre(MarcoDesempenho.PROVEDOR_INICIO, MarcoDesempenho.PROVEDOR_FIM),
        renderizacao = entre(MarcoDesempenho.RENDER_INICIO, MarcoDesempenho.RENDER_FIM),
        captura = entre(MarcoDesempenho.CAPTURA_INICIO, MarcoDesempenho.CAPTURA_FIM),
        controle = entre(MarcoDesempenho.RENDER_INICIO, MarcoDesempenho.CONTROLE_UTILIZAVEL)
    )
}
