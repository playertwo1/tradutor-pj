# Tradutor PJ · Guia de uso

Vale para a base do código de 24/12/2026. A versão publicada é a 0.3.0, e algumas correções descritas aqui ainda não estão nela (veja as [notas de versão](NOTAS-VERSAO.md)). O guia foi escrito a partir do código e das revisões; **ainda não foi conferido passo a passo num celular físico (NOT_RUN)**.

Todos os nomes e valores abaixo são inventados.

## 1. O que você precisa

- Celular com Android 9 ou mais novo.
- **Android System WebView** atualizado pela loja do aparelho. É ele que mostra os explicadores; se for antigo demais, o explicador não abre.
- Internet para entrar e para gerar. Abrir e apresentar o que já foi aprovado funciona sem internet.
- Conta do ChatGPT ou do Gemini.

## 2. Instalar

1. Baixe o APK na [release v0.3.0](https://github.com/playertwo1/tradutor-pj/releases/tag/v0.3.0): `tradutor-pj-v0.3.0.apk`.
2. Toque no arquivo. Se o Android pedir, permita instalar apps dessa origem.
3. Toque em **Instalar** (ou **Atualizar**).

Para atualizar, instale por cima. **Não desinstale antes:** desinstalar apaga tudo o que está no app. A atualização da 0.2.0 para a 0.3.0 foi conferida em emulador.

O SHA-256 do APK 0.3.0 publicado é `721c9205c3cca9ba4674c0a830c74c41ee6e4a6a6ba751da500dba876484ce7c`.

## 3. Entrar

Na primeira tela:

- **Entrar com ChatGPT:** abre o navegador. Entre na conta e volte ao app.
- **Entrar com Gemini:** abre a autorização do Google. Escolha a conta e permita o acesso.
- **Continuar offline** ou **Abrir biblioteca offline:** usa o app sem entrar. Sem login não há geração.

Para trocar ou sair: **Ajustes → Conta de IA → Desconectar**.

Atenção: o app usa o login da sua assinatura, e o provedor pode recusar ou suspender a conta. Para o Gemini, use uma conta Google separada das que você usa em outras ferramentas de programação. Se o provedor recusar o acesso, o app desativa aquele provedor e os explicadores salvos continuam. **O login real ainda não tem execução registrada (NOT_RUN).**

## 4. Permissões

| Permissão | Para quê | Se você negar |
|---|---|---|
| Internet | Entrar, gerar, consultar o Banco Central, ler link | — (o Android concede na instalação) |
| Microfone | Ditar o pedido | O app avisa e você digita |

O ditado usa o reconhecimento de voz do próprio aparelho e depende dele. Ditado em celular físico: NOT_RUN. Arquivos e fotos são escolhidos pela janela do Android; o app não pede acesso a todo o armazenamento.

## 5. Criar um explicador

Exemplo fictício:

> Explica consórcio de R$ 200 mil em 120 meses para a Padaria Aurora Fictícia.

1. Na tela **Início**, escreva ou toque em **Ditar pedido**. Na Biblioteca, use **+ Novo explicador**.
2. Toque em **Conferir pedido**.
3. Confira **Produto, Cliente, Valor, Prazo em meses, Taxas** e, no consórcio, **Fundo de reserva**. Corrija o que estiver errado. O que o app oferecer como exemplo continua editável.
4. Se quiser, troque o modo (Rápido, Conversacional ou Detalhado). Em **Automático**, o app escolhe.
5. Toque em **Gerar com ChatGPT** ou **Gerar com Gemini**. A meta é até 1 minuto; o tempo com IA real ainda não foi medido.

Se a cota acabar ou a rede cair, o app avisa e oferece tentar de novo, usar o outro provedor ou abrir um salvo.

## 6. Revisar e aprovar

Todo explicador nasce **rascunho**. Rascunho não é apresentado nem compartilhado.

1. Na tela de revisão, confira os valores, **Memória** (como a conta foi feita), **Fontes** e **Riscos**.
2. Leia o resultado da verificação:
   - **Verificado:** o app refez a conta. Ainda falta a sua aprovação.
   - **Revisão necessária:** confira você mesmo e toque em **Conferi esta revisão**.
   - **Inconsistência:** não dá para aprovar. Corrija o pedido.
3. Para mudar, use **Editar texto** ou **Ajustar pedido** (cria nova versão).
4. Toque em **Aprovar e salvar**.

No exemplo (administração 16%, fundo de reserva 2%), a parcela é de R$ 1.966,67. Um lance de 20% seria R$ 40.000,00, pago à parte.

Se aparecer "Conta não conferida pelo app", o produto está fora do catálogo: refaça a conta antes de aprovar.

## 7. Apresentar sem internet

1. **Biblioteca → Aprovados** e toque no explicador.
2. Toque em **Apresentar**. A tela fica limpa para o cliente ver.
3. Mexa nos controles para mostrar outros cenários. **Restaurar valores** volta ao aprovado.
4. Em **Ver em capítulos**, há formatos em sequência.
5. **Fechar** volta ao app.

Antes de uma visita, abra o explicador uma vez em modo avião para ter certeza.

## 8. Compartilhar

1. No explicador aprovado, toque em **Compartilhar**.
2. Se você mexeu nos controles, escolha **Valores aprovados** ou **Exploração atual**. A exploração sai identificada no arquivo.
3. Escolha o formato: PDF, HTML, PNG, cards, PowerPoint, Excel, vídeo (MP4) ou mensagem.
4. Confira a prévia e o arquivo. O envio é pelo compartilhamento do Android, por sua ação.

O app não sabe se o cliente recebeu. Todo material leva o aviso de que é simulação educativa, sem proposta nem oferta.

Limites: PowerPoint e Excel ainda não foram abertos no Office real; o vídeo depende do aparelho saber gravar H.264 e não foi testado em celular; o envio pelo WhatsApp em celular é NOT_RUN.

## 9. Fazer backup

**Ajustes → Exportar biblioteca.** Escolha onde salvar `Tradutor-PJ.json`. Guarde uma cópia fora do celular.

| Vai no arquivo | **Não** vai |
|---|---|
| Explicadores aprovados, coleções, favoritos | Rascunhos, anexos, materiais, memórias, regras pessoais, preferências, login, conversas temporárias |

O arquivo não é cifrado: quem o abrir lê o conteúdo. O pacote tem limite de 5 MB. A mensagem final diz quantos entraram e se algum ficou de fora.

## 10. Restaurar

1. **Ajustes → Importar biblioteca** e escolha o arquivo.
2. Leia a prévia: novos, em conflito e já existentes.
3. Conflitos ficam como estão. Só marque **Substituir** se quiser trocar o que está no celular.
4. Toque em **Confirmar importação** ou **Cancelar importação**.

**Tudo volta como rascunho.** Revise e aprove de novo antes de apresentar. Arquivo cortado ou alterado é recusado e nada muda.

Exemplo: exporte com "Oficina Horizonte Fictícia" favoritada. Num celular novo, importe: ela volta como rascunho, ainda favorita.

## 11. Limites conhecidos

- Testado em emulador e testes automáticos. Celular físico, TalkBack e login real: NOT_RUN.
- A IA pode errar. Confira números, fontes e riscos antes de aprovar.
- Índices do Banco Central dependem do serviço deles e podem vir atrasados; o app mostra a data.
- Link de página montada por JavaScript não é lido; o app avisa.
- Leitura de PDF e foto (OCR) pode errar. Confira antes de usar. O texto é reconhecido no aparelho, mas a biblioteca do Google envia métricas de uso.
- Com fonte muito grande, Apresentar e Biblioteca tiveram falhas, corrigidas no código e ainda sem nova conferência. Se a tela ficar em branco, reduza a fonte do sistema.
- Na cópia de um explicador para outro cliente, alguns números podem ser zerados ou mantidos; revise o rascunho inteiro.
- O app não é simulador oficial, não recomenda crédito e não substitui a análise do banco.

## 12. Ajuda

Menu **Ajustes**: o final da tela mostra a versão instalada e o espaço usado. Ao relatar um problema, informe a versão, o que você tocou, o que esperava e o que apareceu, sem dados de cliente. Não limpe os dados nem desinstale o app antes de exportar.
