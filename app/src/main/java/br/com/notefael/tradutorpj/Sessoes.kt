package br.com.notefael.tradutorpj

/**
 * Ciclo de vida das sessões por provedor (M05.3). Kotlin puro: sem Android, rede ou relógio do sistema.
 * A hora entra pela função `agora`; o armazenamento entra pela interface `ArmazenamentoSessao`.
 *
 * Integração (feita pelo coordenador em Ia.kt, não aqui):
 * - `class Cofre(ctx:Context) : ArmazenamentoSessao`, com `override` em guardar, ler e sair. Assinaturas e corpo
 *   não mudam. As chaves continuam `ChatGPT` e `Gemini`, então sessões já guardadas seguem legíveis.
 * - `loginCodex` deve devolver também `expires_in` do token. `Sessoes.concluir` recebe `expiraEm` pronto.
 * - Antes de cada `gerar`, usar `Sessoes.tokenParaUso(servico)`. Se vier null, lançar `Falha(401)`.
 * - Um 401 durante o uso chama `revogar`. Recusa no login chama `recusar`. Sair da conta chama `desconectar`.
 */

/** Mesmo contrato de Cofre (Ia.kt): nomes e assinaturas idênticos. Cofre passa a implementar esta interface. */
interface ArmazenamentoSessao {
    fun guardar(nome: String, token: String)
    fun ler(nome: String): String?
    fun sair(nome: String)
}

/** `chave` é o nome usado no armazenamento, o mesmo que Cofre já usa. */
enum class Servico(val chave: String) { CHATGPT("ChatGPT"), GEMINI("Gemini") }

/** Estado exibível. Nunca carrega o token. */
sealed class Estado {
    /** Sem sessão guardada e sem login em andamento. */
    object Ausente : Estado()

    /** Login em andamento. Uma sessão anterior continua válida até `concluir`. */
    data class Entrando(val tentativa: Long) : Estado()

    /** Sessão válida até `expiraEm` (milissegundos, mesma base de `agora`). */
    data class Ativa(val expiraEm: Long) : Estado()

    /** Há token sem validade conhecida, ou a validade já passou. Exige novo login. */
    object Expirada : Estado()

    /** O provedor recusou o login ou revogou a sessão. Sem sessão utilizável até novo login. */
    object Recusada : Estado()
}

/**
 * Estado independente por provedor. Cada operação mexe só na chave do provedor informado.
 * Retornos `Boolean` indicam se a operação foi aplicada. Uma tentativa antiga ou cancelada devolve `false`.
 */
class Sessoes(
    private val armazenamento: ArmazenamentoSessao,
    private val agora: () -> Long
) {
    private val tentativas = HashMap<Servico, Long>()
    private val recusadas = HashSet<Servico>()
    private var sequencia = 0L

    @Synchronized
    fun estado(servico: Servico): Estado {
        tentativas[servico]?.let { return Estado.Entrando(it) }
        if (servico in recusadas) return Estado.Recusada
        return situacaoGuardada(servico)
    }

    /** Token para uso em `gerar`. Só devolve token de sessão ativa; login em andamento não o invalida. */
    @Synchronized
    fun tokenParaUso(servico: Servico): String? {
        if (servico in recusadas) return null
        if (situacaoGuardada(servico) !is Estado.Ativa) return null
        return armazenamento.ler(servico.chave)
    }

    /** Abre uma tentativa de login. Uma tentativa anterior do mesmo provedor fica obsoleta. */
    @Synchronized
    fun iniciar(servico: Servico): Long {
        sequencia++
        tentativas[servico] = sequencia
        recusadas.remove(servico)
        return sequencia
    }

    /** Conclui o login e troca a conta do provedor. A conta anterior deste provedor é substituída. */
    @Synchronized
    @JvmOverloads
    fun concluir(servico: Servico, tentativa: Long, token: String, expiraEm: Long, refreshToken: String? = null): Boolean {
        if (tentativas[servico] != tentativa) return false
        require(token.isNotBlank()) { "Token vazio" }
        require(expiraEm > agora()) { "Validade já passou" }
        // Ordem segura: sem validade gravada, o token vira Expirada em vez de valer sem prazo.
        armazenamento.sair(validade(servico))
        armazenamento.guardar(servico.chave, token)
        armazenamento.guardar(validade(servico), expiraEm.toString())
        if (refreshToken.isNullOrBlank()) {
            armazenamento.sair(renovacao(servico))
        } else {
            armazenamento.guardar(renovacao(servico), refreshToken)
        }
        tentativas.remove(servico)
        return true
    }

    /** Refresh token disponível mesmo quando o access token expirou. */
    @Synchronized
    fun refreshTokenParaUso(servico: Servico): String? {
        if (servico in recusadas || armazenamento.ler(servico.chave) == null) return null
        return armazenamento.ler(renovacao(servico))?.takeIf { it.isNotBlank() }
    }

    /** Aplica a nova credencial sem perder o refresh token quando o provedor não o rotaciona. */
    @Synchronized
    @JvmOverloads
    fun aplicarRenovacao(servico: Servico, novoToken: String, novoExpiraEm: Long, novoRefreshToken: String? = null): Boolean {
        if (servico in recusadas || refreshTokenParaUso(servico) == null) return false
        require(novoToken.isNotBlank()) { "Token vazio" }
        require(novoExpiraEm > agora()) { "Validade já passou" }
        armazenamento.sair(validade(servico))
        armazenamento.guardar(servico.chave, novoToken)
        armazenamento.guardar(validade(servico), novoExpiraEm.toString())
        if (!novoRefreshToken.isNullOrBlank()) armazenamento.guardar(renovacao(servico), novoRefreshToken)
        return true
    }

    /** Cancela o login (retorno não concluído). Sessão anterior e demais provedores não mudam. */
    @Synchronized
    fun cancelar(servico: Servico, tentativa: Long): Boolean {
        if (tentativas[servico] != tentativa) return false
        tentativas.remove(servico)
        return true
    }

    /** Login recusado pelo provedor. Encerra a tentativa e a sessão deste provedor. */
    @Synchronized
    fun recusar(servico: Servico, tentativa: Long): Boolean {
        if (tentativas[servico] != tentativa) return false
        tentativas.remove(servico)
        limpar(servico)
        recusadas.add(servico)
        return true
    }

    /** Provedor rejeitou o token durante o uso (401 em `gerar`). Remove a sessão deste provedor. */
    @Synchronized
    fun revogar(servico: Servico) {
        limpar(servico)
        recusadas.add(servico)
    }

    /** Desconexão de um provedor. Cancela login em andamento e remove só a sessão deste provedor. */
    @Synchronized
    fun desconectar(servico: Servico) {
        tentativas.remove(servico)
        recusadas.remove(servico)
        limpar(servico)
    }

    private fun situacaoGuardada(servico: Servico): Estado {
        if (armazenamento.ler(servico.chave) == null) return Estado.Ausente
        val expiraEm = armazenamento.ler(validade(servico))?.toLongOrNull()
        return if (expiraEm == null || agora() >= expiraEm) Estado.Expirada else Estado.Ativa(expiraEm)
    }

    private fun limpar(servico: Servico) {
        armazenamento.sair(servico.chave)
        armazenamento.sair(validade(servico))
        armazenamento.sair(renovacao(servico))
    }

    private fun validade(servico: Servico) = "${servico.chave}.expira"
    private fun renovacao(servico: Servico) = "${servico.chave}.renova"
}
