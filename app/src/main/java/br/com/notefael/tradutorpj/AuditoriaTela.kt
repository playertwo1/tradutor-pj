package br.com.notefael.tradutorpj

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun textoSituacao(s: Situacao) = when (s) {
    Situacao.PENDENTE -> "pendente"
    Situacao.APLICADO -> "aplicada na cópia"
    Situacao.MANTIDO -> "mantida como está"
}

private const val FALHA_AO_LER = "Não foi possível ler as revisões deste explicador no aparelho. Nada foi alterado."
private const val FALHA_AO_GRAVAR = "A cópia não pôde ser gravada: falha ao acessar o banco do aparelho. Nada foi alterado."
private const val FALHA_NO_DEBATE = "O debate não pôde ser concluído. Nada foi alterado."
private const val FALHA_AO_ENTREGAR =
    "A revisão foi registrada, mas o rascunho não pôde ser salvo. Atualize a biblioteca e confira o histórico antes de repetir."

/**
 * M27 + M28: prévia mínima, ação explícita, cancelamento, parecer separado do original e divergências por gravidade.
 * A cópia de trabalho vive só nesta tela até o gerente gravá-la como rascunho novo (nunca aprovado, D7).
 *
 * Tudo que toca Room ou rede roda em IO pelo coordenador (`…EmIo`) e volta aqui como valor. Enquanto algo está em curso
 * ([ocupado] ou [gravando]) os demais toques são ignorados: um pedido por vez, sem resultado de um pedido cair sobre outro.
 */
@Composable
fun AuditoriaTela(ficha: Ficha, coordenador: CoordenadorPesquisa, aoCriarRascunho: (Ficha) -> Unit) {
    val escopo = rememberCoroutineScope()
    var origem by remember { mutableStateOf(GPT) }
    var previa by remember { mutableStateOf<Previa?>(null) }
    var controle by remember { mutableStateOf<ControleRevisao?>(null) }
    var desfecho by remember { mutableStateOf<DesfechoRevisao?>(null) }

    /** Leitura das revisões, pedido ao revisor ou debate em curso. */
    var ocupado by remember { mutableStateOf(false) }

    /** Gravação da cópia em curso. A cópia de trabalho não pode mudar enquanto grava. */
    var gravando by remember { mutableStateOf(false) }

    /** Rascunho já gravado desta cópia: o botão some e não há segunda gravação. */
    var gravada by remember { mutableStateOf<Ficha?>(null) }
    var auditoria by remember { mutableStateOf<Auditoria?>(null) }
    var debate by remember { mutableStateOf<Debate?>(null) }
    var versao by remember { mutableStateOf(0) }
    var erro by remember { mutableStateOf("") }

    // Fechar a tela cancela o pedido pendente: a thread do envio não espera uma resposta que ninguém vai ler.
    DisposableEffect(Unit) { onDispose { controle?.cancelar() } }

    /** [Auditoria] é mutável fora do Compose: cada decisão incrementa [versao] para recompor. Recusada durante a gravação. */
    fun aplicar(acao: () -> Unit) {
        if (gravando) return
        if (gravada != null) {
            erro = "Esta cópia já foi gravada. Peça uma nova segunda opinião para decidir de novo."
            return
        }
        erro = ""
        runCatching { acao() }.onFailure { erro = "Ação recusada: ${it.message ?: "estado inválido"}" }
        versao++
    }

    fun limparResultados() {
        desfecho = null
        auditoria = null
        debate = null
        gravada = null
    }

    TituloSecao("Segunda opinião (opcional)")
    Text("Só é consultada a pedido seu. Sem pedido, nenhuma chamada é feita. Cada envio pode gastar cota do provedor revisor.")
    Text("Provedor que gerou este explicador:")
    Escolha(listOf(GPT, GEM), origem) {
        if (!ocupado && !gravando) {
            origem = it
            previa = null
            limparResultados()
        }
    }
    Botao(if (ocupado && previa == null) "Lendo a revisão…" else "Ver o que seria enviado") {
        if (!ocupado && !gravando) {
            ocupado = true
            previa = null
            limparResultados()
            erro = ""
            escopo.launch {
                try {
                    coordenador.preverEmIo(ficha, origem)
                        .onSuccess { previa = it }
                        .onFailure { erro = FALHA_AO_LER }
                } finally {
                    ocupado = false
                }
            }
        }
    }

    val proposta = (previa as? Previa.Pronta)?.proposta
    when (val p = previa) {
        null -> Unit
        is Previa.SemRevisao -> Text(p.motivo)
        is Previa.Pronta -> {
            Text("Revisor: ${p.proposta.provedor}")
            Text(p.proposta.aviso)
            Text("Texto exato que sairia (fórmulas, premissas, fontes e números; sem o texto do explicador):")
            Text(p.proposta.dados)
            if (!coordenador.revisorConectado) {
                Text("Revisor não conectado nesta versão. O envio está desligado e nenhuma chamada será feita.")
            } else {
                Botao(if (ocupado) "Aguardando o revisor…" else "Enviar ao revisor") {
                    if (!ocupado && !gravando) {
                        val c = ControleRevisao()
                        controle = c
                        limparResultados()
                        erro = ""
                        ocupado = true
                        val autorizacao = p.proposta.autorizar()
                        escopo.launch {
                            try {
                                coordenador.consultarRevisorEmIo(autorizacao, c, ficha)
                                    .onSuccess { r ->
                                        desfecho = r.desfecho
                                        auditoria = r.auditoria
                                        if (r.leituraFalhou) {
                                            erro = "O parecer chegou, mas não foi possível conferir a revisão no aparelho. Nada foi alterado; peça de novo."
                                        } else if (r.desfecho is DesfechoRevisao.Recebido && r.auditoria == null) {
                                            erro = "O parecer não corresponde à revisão atual e foi descartado."
                                        }
                                    }
                                    .onFailure { erro = FALHA_AO_LER }
                                versao++
                            } finally {
                                ocupado = false
                                controle = null
                            }
                        }
                    }
                }
            }
            if (ocupado) Botao("Cancelar pedido") { controle?.cancelar() }
        }
    }

    desfecho?.let { d ->
        when (d) {
            is DesfechoRevisao.Recebido -> {
                Text("Parecer de ${d.parecer.provedor}: ${d.parecer.resumo}")
                Text("O parecer é uma opinião, separada do original. Não valida a revisão nem altera o rascunho.")
            }
            is DesfechoRevisao.Falhou -> Text(rotuloFalha(d.motivo))
        }
    }
    if (erro.isNotEmpty()) Text(erro)

    val a = auditoria
    if (a != null) {
        key(versao) {
            TituloSecao("Divergências por gravidade")
            Text("Dois modelos concordarem não substitui a conferência matemática do app.")
            val bloqueios = a.bloqueios()
            Text(
                if (bloqueios.isEmpty()) {
                    "Nada bloqueia apresentar ou compartilhar."
                } else {
                    "Bloqueios: ${bloqueios.size}. Crítica sem correção aplicada, ou premissa alta sem confirmação, impede apresentar e compartilhar."
                }
            )
            Text("Divergências ainda sem decisão: ${a.divergencias().size}")
            Botao("Aceitar sugestões baixas e informativas") { aplicar { a.aceitarEmLote() } }

            Gravidade.entries.forEach { g ->
                val doGrupo = a.achados.filter { it.gravidade == g }
                if (doGrupo.isNotEmpty()) {
                    TituloSecao(rotuloGravidade(g))
                    doGrupo.forEach { ponto ->
                        val situacao = a.situacao(ponto.id)
                        Text(
                            "${ponto.achado}\nPor quê: ${ponto.justificativa}\nReferência: ${ponto.referencia}\n" +
                                "Situação: ${textoSituacao(situacao)}"
                        )
                        ponto.diferenca?.let { m ->
                            Text("Diferença proposta em ${m.campo}: de \"${m.antes}\" para \"${m.depois}\"")
                        }
                        if (situacao == Situacao.PENDENTE) {
                            when (g) {
                                Gravidade.CRITICO ->
                                    if (ponto.diferenca != null) {
                                        Botao("Aplicar correção na cópia") { aplicar { a.aceitar(ponto.id) } }
                                    } else {
                                        Text("Sem correção proposta. Corrija o explicador: esta crítica continua bloqueando.")
                                    }
                                Gravidade.ALTO -> Botao("Confirmar premissa") { aplicar { a.confirmarPremissa(ponto.id) } }
                                Gravidade.MEDIO -> {
                                    Botao("Incluir risco na cópia") { aplicar { a.incluirRisco(ponto.id) } }
                                    Botao("Dispensar") { aplicar { a.dispensar(ponto.id) } }
                                }
                                Gravidade.BAIXO -> {
                                    if (ponto.diferenca != null) Botao("Aceitar sugestão") { aplicar { a.aceitar(ponto.id) } }
                                    Botao("Dispensar") { aplicar { a.dispensar(ponto.id) } }
                                }
                                Gravidade.INFORMATIVO -> Botao("Dispensar") { aplicar { a.dispensar(ponto.id) } }
                            }
                        }
                        if (proposta != null && coordenador.revisorConectado && !ocupado && !gravando) {
                            Botao("Debater este ponto (até $MAXIMO_RODADAS_DEBATE rodadas)") {
                                if (!ocupado && !gravando) {
                                    val c = ControleRevisao()
                                    controle = c
                                    debate = null
                                    erro = ""
                                    ocupado = true
                                    val autorizacao = proporDebate(proposta, ponto).autorizar()
                                    escopo.launch {
                                        try {
                                            coordenador.debaterEmIo(autorizacao, c)
                                                .onSuccess { debate = it }
                                                .onFailure { erro = FALHA_NO_DEBATE }
                                            versao++
                                        } finally {
                                            ocupado = false
                                            controle = null
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TituloSecao("Cópia de trabalho")
            Text("A versão inicial não muda. As diferenças abaixo existem só nesta tela até você gravar.")
            val diferencas = a.diferencas()
            if (diferencas.isEmpty()) Text("Sem diferenças em relação à versão inicial.")
            diferencas.forEach { Text("${it.campo}: \"${it.antes}\" → \"${it.depois}\"") }
            val validacao = a.validacao()
            Text(
                "Validações repetidas na cópia: " + (if (validacao.passou) "passaram" else "não passaram") +
                    (validacao.laudo?.let { " · ${rotuloConferencia(it.classificacao)}" } ?: "")
            )
            Text(
                if (a.podeSeguirParaAprovacao()) {
                    "A cópia pode seguir para a aprovação. Quem aprova é você (D7)."
                } else {
                    "A cópia ainda não pode seguir para a aprovação."
                }
            )
            val hipoteses = origensDaCopia(a)
            if (hipoteses.isNotEmpty()) {
                TituloSecao("Hipóteses alteradas na cópia")
                hipoteses.forEach { Text("${it.campo}: ${it.valor} · ${it.origem.rotulo} · ${it.detalhe}") }
            }
            val feita = gravada
            if (feita != null) {
                Text("Rascunho novo gravado (versão ${feita.versao}), não aprovado. O explicador atual e o aprovado não mudaram.")
            } else {
                val recusa = coordenador.recusaDaCopia(ficha, a)
                Text(
                    if (recusa == null) {
                        "Gravar cria um rascunho novo, não aprovado. O explicador atual e o aprovado não mudam."
                    } else {
                        "Gravar fica bloqueado: $recusa"
                    }
                )
                Botao(if (gravando) "Gravando…" else "Gravar cópia como rascunho novo (não aprovado)") {
                    if (recusa == null && !gravando && !ocupado) {
                        gravando = true
                        erro = ""
                        escopo.launch {
                            try {
                                // A revisão é registrada na gravação: se a tela fechar no meio, o rascunho ainda tem de chegar a quem salva a ficha.
                                withContext(NonCancellable) {
                                    coordenador.gravarCopiaEmIo(ficha, a)
                                        .onSuccess { r ->
                                            if (r is Gravacao.Gravada) {
                                                gravada = r.rascunho
                                                runCatching { aoCriarRascunho(r.rascunho) }.onFailure { erro = FALHA_AO_ENTREGAR }
                                            } else if (r is Gravacao.Recusada) {
                                                erro = r.motivo
                                            }
                                        }
                                        .onFailure { erro = FALHA_AO_GRAVAR }
                                }
                            } finally {
                                gravando = false
                                versao++
                            }
                        }
                    }
                }
            }
        }
    }

    debate?.let { d ->
        TituloSecao("Debate")
        d.rodadas.forEachIndexed { i, r -> Text("Rodada ${i + 1}: ${r.resumo} · ${rotuloPosicao(r.posicao)}") }
        Text(rotuloPosicao(d.posicao) + (d.falha?.let { " ${rotuloFalha(it)}" } ?: ""))
        Text("O debate não decide o achado nem aprova. A decisão é sua, ponto a ponto.")
    }
}
