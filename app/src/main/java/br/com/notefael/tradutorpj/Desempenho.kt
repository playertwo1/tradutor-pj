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

/**
 * M58.3 · Registro monotônico em memória para separar provedor, renderização, captura e controle utilizável.
 * Não guarda nenhum texto do cliente, pedido ou resposta.
 */
class RegistroDesempenho(private val agoraMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private val marcos = mutableMapOf<MarcoDesempenho, Long>()

    @Synchronized fun marcar(marco: MarcoDesempenho) {
        marcos[marco] = agoraMs()
    }

    @Synchronized fun marcarSeAusente(marco: MarcoDesempenho) {
        if (marco !in marcos) marcos[marco] = agoraMs()
    }

    @Synchronized fun reiniciarLeitura() {
        marcos.remove(MarcoDesempenho.RENDER_INICIO)
        marcos.remove(MarcoDesempenho.RENDER_FIM)
        marcos.remove(MarcoDesempenho.CAPTURA_INICIO)
        marcos.remove(MarcoDesempenho.CAPTURA_FIM)
        marcos.remove(MarcoDesempenho.CONTROLE_UTILIZAVEL)
    }

    @Synchronized fun limpar() {
        marcos.clear()
    }

    @Synchronized fun duracoes(): DuracoesDesempenho = medirDuracoes(marcos.toMap())

    @Synchronized fun resumo(): String {
        val d = medirDuracoes(marcos.toMap())
        fun fmt(v: Long?) = v?.let { "${it}ms" } ?: "NOT_RUN"
        return "provedor=${fmt(d.provedor)} render=${fmt(d.renderizacao)} captura=${fmt(d.captura)} controle=${fmt(d.controle)}"
    }
}

object DesempenhoApp {
    val atual = RegistroDesempenho()
}
