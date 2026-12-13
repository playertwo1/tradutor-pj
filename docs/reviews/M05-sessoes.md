# M05.3 e M05.4 — Sessões por provedor (V0.2)

**Estado: API pura e testes escritos, verificação NOT_RUN.** CP-M05 não fechado. Faltam M05.1 e M05.2 (documentação vigente e fluxo permitido), a integração em `Ia.kt` e a execução Gradle.

## Identificação

| Campo | Valor |
|---|---|
| Fatia | M05.3 e M05.4 · [ficha](../roadmap/v02/M05.md) |
| Data | 12/12/2026 |
| Responsável | agente de implementação (sessões) |
| Variante | Kotlin puro e teste unitário, sem APK |
| Arquivos tocados | `Sessoes.kt` (novo), `SessoesTest.kt` (novo), este arquivo. `Ia.kt` e `MainActivity.kt` não foram editados |
| Sem commit | sim. Sem login, rede, Gradle, dispositivo ou exclusão |

## API (`Sessoes.kt`)

- `ArmazenamentoSessao`: `guardar(nome, token)`, `ler(nome): String?`, `sair(nome)`. Copia exata das três funções públicas de `Cofre`.
- `Servico { CHATGPT("ChatGPT"), GEMINI("Gemini") }`: `chave` é o nome que `Cofre` já usa, então sessões guardadas hoje continuam legíveis.
- `Estado`: `Ausente`, `Entrando(tentativa)`, `Ativa(expiraEm)`, `Expirada`, `Recusada`. Nenhum carrega token.
- `Sessoes(armazenamento, agora: () -> Long)`: `estado`, `tokenParaUso`, `iniciar`, `concluir`, `cancelar`, `recusar`, `revogar`, `desconectar`. Retornos `Boolean` dizem se a operação foi aplicada.

Regras:

- **Isolamento**: toda operação lê e grava só as chaves do provedor (`ChatGPT`, `ChatGPT.expira`). Estados vivem em mapas por provedor.
- **Expiração**: `agora() >= expiraEm` é Expirada. Token sem validade gravada também é Expirada, o que cobre sessões antigas do `Cofre`.
- **Renovação**: não há refresh token. Renovar é novo login (`iniciar` e `concluir`).
- **Cancelamento**: `cancelar` encerra a tentativa e não toca na sessão anterior nem em outro provedor. Retorno de tentativa antiga, cancelada ou de outro provedor devolve `false` e não grava.
- **Troca de conta**: a conta atual segue utilizável durante `Entrando`. `concluir` só substitui no sucesso. A gravação remove a validade, grava o token e depois a validade, de modo que uma falha no meio deixa Expirada, nunca sessão sem prazo.
- **Recusa e revogação**: `recusar` (login negado) e `revogar` (401 em uso) removem a sessão do provedor e deixam `Recusada` até novo `iniciar` ou `desconectar`.
- **Desconexão**: `desconectar` cancela login em andamento e remove só o provedor informado. Biblioteca e HTML salvos não passam por esta API.
- **Segredos**: o token só entra por `concluir` e só sai por `tokenParaUso`. Estados, exceções e mensagens não o incluem.

## Integração para o coordenador (Ia.kt)

1. `class Cofre(ctx:Context) : ArmazenamentoSessao` e `override` em `guardar`, `ler` e `sair`. Corpo e assinaturas ficam como estão.
2. Instanciar `Sessoes(cofre) { System.currentTimeMillis() }` junto do `Cofre`.
3. `loginCodex` hoje devolve só `access_token`. Devolver também `expires_in` (segundos) e chamar `concluir(servico, tentativa, token, agora + expires_in*1000)`. Para Gemini, definir de onde vem a validade (Google devolve `expires_in` no token).
4. Fluxo de login: `val t = sessoes.iniciar(s)`, abrir o navegador, e no retorno `concluir`, `cancelar` (usuário voltou sem concluir, `soTimeout`) ou `recusar` (erro ou `access_denied` no redirecionamento). Guardar `t` na tela, pois o `loginCodex` bloqueia até 180 s.
5. Em `gerar`, trocar `cofre.ler(provedor)` por `sessoes.tokenParaUso(servico)` e lançar `Falha(401)` se vier null. Em `Falha(401)` ou `403` da chamada, chamar `revogar`.
6. Botão de sair: `sessoes.desconectar(servico)` no lugar de `cofre.sair(nome)`.
7. A tela mostra `estado(servico)`: Ausente e Expirada oferecem entrar, Recusada oferece entrar e explica o motivo, Entrando mostra cancelar. Nunca sugerir acesso inexistente.

## Casos (`SessoesTest.kt`, 18 testes, dados fictícios)

| Caso | Entrada | Esperado | Observado |
|---|---|---|---|
| Sessão ausente | nenhuma | `Ausente`, `tokenParaUso` null | NOT_RUN |
| Isolamento e desconexão | entrar nos dois, desconectar ChatGPT | Gemini ativo e chaves só de Gemini | NOT_RUN |
| Login/recusa em um não altera o outro | Gemini ativo, recusa em ChatGPT | Gemini intacto | NOT_RUN |
| Expiração no limite | relógio em `expiraEm-1` e `expiraEm` | Ativa, depois Expirada sem token | NOT_RUN |
| Renovação | expirada, novo login | token novo, nova validade | NOT_RUN |
| Token sem validade | token gravado direto | Expirada | NOT_RUN |
| Validade passada / token vazio | `concluir` inválido | `IllegalArgumentException`, nada gravado | NOT_RUN |
| Cancelamento | com e sem sessão anterior | volta a Ativa ou Ausente, sessão preservada | NOT_RUN |
| Retorno atrasado | duas tentativas, retorno da velha, retorno após cancelar | `false`, nada gravado | NOT_RUN |
| Troca de conta | A ativa, novo login, depois B | A até concluir, B depois | NOT_RUN |
| Recusa no login | A ativa, `recusar` | `Recusada`, armazenamento vazio, `iniciar` limpa | NOT_RUN |
| Revogação em uso | `revogar` | `Recusada`, `desconectar` leva a `Ausente` | NOT_RUN |
| Desconexão durante login | `desconectar` com tentativa aberta | `Ausente`, `concluir` tardio é `false` | NOT_RUN |
| Segredos | token fictício em estados e mensagens | nenhum texto contém o token | NOT_RUN |

## Comandos para o verificador (NOT_RUN por instrução)

~~~powershell
.\gradlew.bat :app:testReleaseUnitTest --tests "br.com.notefael.tradutorpj.SessoesTest"
~~~

Conferir `app/build/test-results/testReleaseUnitTest/TEST-br.com.notefael.tradutorpj.SessoesTest.xml`: 18 testes, 0 falhas.

## Lacunas e pendências

- Nada foi compilado nem executado: sem Gradle e sem `kotlinc` disponível. Conferido só por leitura.
- `Ia.kt` não usa `Sessoes` ainda; a seção de integração é o que falta. Até lá, o app continua lendo o `Cofre` direto.
- `loginCodex` não devolve validade. Sem isso, sessões gravadas ficam Expiradas por regra de segurança.
- Escolha desta fatia, sujeita a revisão do autor: recusa no login encerra também a sessão anterior do provedor. A alternativa seria preservá-la. Escolhi encerrar para não manter uma conta que o provedor acabou de rejeitar.
- Estado vive em memória (tentativas, recusa). Após reinício do processo, a tentativa se perde (retorno tardio vira `false`) e `Recusada` volta a `Ausente`, pois o token já foi removido.
- Testes autenticados continuam NOT_RUN enquanto R7 vigorar. Matriz de requisitos e fontes por provedor (M05.1 e M05.2) não faz parte deste arquivo.
