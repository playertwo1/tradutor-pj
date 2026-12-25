package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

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
fun AuditoriaTela(
    ficha: Ficha,
    coordenador: CoordenadorPesquisa,
    persistirRascunho: suspend (Ficha) -> Unit = {},
    aoCriarRascunho: (Ficha) -> Unit
) {
    val vm = obterPesquisaAuditoriaViewModel()
    val estado = remember(vm, ficha.id, ficha.versao) { vm.auditoriaPara(ficha) }
    DrenarRascunhosPendentes(vm, aoCriarRascunho)

    val controlesHabilitados = !estado.ocupado && !estado.gravando

    /** [Auditoria] é mutável fora do Compose: cada decisão incrementa [versao] para recompor. Recusada durante a gravação. */
    fun aplicar(acao: () -> Unit) {
        if (estado.gravando || estado.ocupado) return
        if (estado.gravada != null) {
            estado.erro = "Esta cópia já foi gravada. Peça uma nova segunda opinião para decidir de novo."
            return
        }
        estado.erro = ""
        runCatching { acao() }.onFailure { estado.erro = "Ação recusada: ${it.message ?: "estado inválido"}" }
        estado.versao++
    }

    TituloSecao("Segunda opinião (opcional)")
    Text("Só é consultada a pedido seu. Sem pedido, nenhuma chamada é feita. Cada envio pode gastar cota do provedor revisor.")
    Text("Provedor que gerou este explicador:")
    Escolha(listOf(GPT, GEM), estado.origem) {
        if (controlesHabilitados) {
            estado.origem = it
            estado.previa = null
            estado.limparResultados()
        }
    }
    BotaoSecundario(if (estado.ocupado && estado.previa == null) "Lendo a revisão…" else "Ver o que seria enviado", enabled = controlesHabilitados) {
        vm.preverAuditoria(ficha, coordenador, FALHA_AO_LER)
    }
    if (estado.ocupado || estado.gravando) LinearProgressIndicator(Modifier.fillMaxWidth())

    val proposta = (estado.previa as? Previa.Pronta)?.proposta
    when (val p = estado.previa) {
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
                Botao(if (estado.ocupado) "Aguardando o revisor…" else "Enviar ao revisor", enabled = controlesHabilitados) {
                    vm.consultarRevisor(ficha, coordenador, p.proposta, FALHA_AO_LER)
                }
            }
            if (estado.ocupado) BotaoTerciario("Cancelar pedido") { estado.cancelarPedido() }
        }
    }

    estado.desfecho?.let { d ->
        when (d) {
            is DesfechoRevisao.Recebido -> {
                Text("Parecer de ${d.parecer.provedor}: ${d.parecer.resumo}")
                Text("O parecer é uma opinião, separada do original. Não valida a revisão nem altera o rascunho.")
            }
            is DesfechoRevisao.Falhou -> AvisoDeStatus(rotuloFalha(d.motivo), erro = true)
        }
    }
    if (estado.erro.isNotEmpty()) AvisoDeStatus(estado.erro, erro = true)

    val a = estado.auditoria
    if (a != null) {
        key(estado.versao) {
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
            BotaoSecundario("Aceitar sugestões baixas e informativas", enabled = controlesHabilitados) {
                aplicar { a.aceitarEmLote() }
            }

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
                                        Botao("Aplicar correção na cópia", enabled = controlesHabilitados) { aplicar { a.aceitar(ponto.id) } }
                                    } else {
                                        Text("Sem correção proposta. Corrija o explicador: esta crítica continua bloqueando.")
                                    }
                                Gravidade.ALTO -> Botao("Confirmar premissa", enabled = controlesHabilitados) {
                                    aplicar { a.confirmarPremissa(ponto.id) }
                                }
                                Gravidade.MEDIO -> {
                                    BotaoSecundario("Incluir risco na cópia", enabled = controlesHabilitados) {
                                        aplicar { a.incluirRisco(ponto.id) }
                                    }
                                    BotaoTerciario("Dispensar", enabled = controlesHabilitados) {
                                        aplicar { a.dispensar(ponto.id) }
                                    }
                                }
                                Gravidade.BAIXO -> {
                                    if (ponto.diferenca != null) {
                                        BotaoSecundario("Aceitar sugestão", enabled = controlesHabilitados) {
                                            aplicar { a.aceitar(ponto.id) }
                                        }
                                    }
                                    BotaoTerciario("Dispensar", enabled = controlesHabilitados) {
                                        aplicar { a.dispensar(ponto.id) }
                                    }
                                }
                                Gravidade.INFORMATIVO -> BotaoTerciario("Dispensar", enabled = controlesHabilitados) {
                                    aplicar { a.dispensar(ponto.id) }
                                }
                            }
                        }
                        if (proposta != null && coordenador.revisorConectado) {
                            BotaoSecundario("Debater este ponto (até $MAXIMO_RODADAS_DEBATE rodadas)", enabled = controlesHabilitados) {
                                vm.debaterPonto(ficha, coordenador, proposta, ponto, FALHA_NO_DEBATE)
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
                    "A cópia pode seguir para a aprovação. Quem aprova é você."
                } else {
                    "A cópia ainda não pode seguir para a aprovação."
                }
            )
            val hipoteses = origensDaCopia(a)
            if (hipoteses.isNotEmpty()) {
                TituloSecao("Hipóteses alteradas na cópia")
                hipoteses.forEach { Text("${it.campo}: ${it.valor} · ${it.origem.rotulo} · ${it.detalhe}") }
            }
            val feita = estado.gravada
            if (feita != null) {
                Text("Rascunho novo gravado (versão ${feita.versao}), não aprovado. O explicador atual e o aprovado não mudaram.")
            } else {
                val recusa = coordenador.recusaDaCopia(ficha, a)
                if (recusa == null) {
                    Text("Gravar cria um rascunho novo, não aprovado. O explicador atual e o aprovado não mudam.")
                } else {
                    AvisoDeStatus("Gravar fica bloqueado: $recusa", erro = true)
                }
                Botao(
                    if (estado.gravando) "Gravando…" else "Gravar cópia como rascunho novo (não aprovado)",
                    enabled = recusa == null && controlesHabilitados
                ) {
                    vm.gravarCopia(ficha, coordenador, a, FALHA_AO_GRAVAR, FALHA_AO_ENTREGAR, persistirRascunho)
                }
            }
        }
    }

    estado.debate?.let { d ->
        TituloSecao("Debate")
        d.rodadas.forEachIndexed { i, r -> Text("Rodada ${i + 1}: ${r.resumo} · ${rotuloPosicao(r.posicao)}") }
        Text(rotuloPosicao(d.posicao) + (d.falha?.let { " ${rotuloFalha(it)}" } ?: ""))
        Text("O debate não decide o achado nem aprova. A decisão é sua, ponto a ponto.")
    }
}
