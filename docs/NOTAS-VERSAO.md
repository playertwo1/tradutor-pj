# Tradutor PJ · Notas de versão

Mudanças desde a 0.1.0 até a base de 24/12/2026 (commit `30ed74d`). **A 1.0 ainda não existe.** O [guia de uso](GUIA-DE-USO.md) explica os fluxos.

## Requisitos

- Android 9 ou mais novo (API 28); alvo API 36.
- Android System WebView atualizado. O leitor exige recursos de bloqueio de rede da WebView e não abre o documento sem eles.
- Internet para login e geração; aprovados abrem offline.
- Conta ChatGPT ou Gemini.
- Pacote `br.com.notefael.tradutorpj`, instalado por APK, fora da Play Store.

## Depois da 0.3.0 (não publicado)

Ainda no código, com o mesmo número 0.3.0 (código 3). Testado em JVM e, em parte, no emulador com o pacote `.qa`. **Release assinado: NOT_RUN.**

- Aprovação e histórico gravados juntos: se um falhar, nenhum fica pela metade ([M56](reviews/M56.md)).
- Explicador ligado a conversa temporária não é salvo se a marca não puder ser gravada ([M55](reviews/M55.md)).
- Regras pessoais que tentam desligar avisos ou revisão são recusadas ([M55](reviews/M55.md)).
- Coleções ilegíveis: aviso na tela, sem regravar por cima, e exportação bloqueada ([M55](reviews/M55.md), [M56](reviews/M56.md)).
- Cópia para outro cliente mantém anos no texto e constantes pequenas de fórmula ([M55](reviews/M55.md), [M56](reviews/M56.md)).
- Apresentar e Biblioteca ajustados para fonte 200%; falta repetir a conferência ([M58](reviews/M58.md)).
- Medição interna de tempos, só em memória ([M58](reviews/M58.md)).

## 0.3.0 (código 3) · 24/12/2026

Publicada na [release v0.3.0](https://github.com/playertwo1/tradutor-pj/releases/tag/v0.3.0). Atualização por cima da 0.2.0 com dados preservados: PASS no emulador ([M55](reviews/M55.md)).

- Leitura de PDF e foto no aparelho e de links públicos ([M31](reviews/M31.md), [M33](reviews/M33.md)).
- Conferência dos números do pedido e bloqueio quando a IA troca valor, prazo ou taxa ([M17](reviews/M17.md)).
- Origem dos números no HTML, PDF, PowerPoint, Excel, cards e vídeo; comparação de documentos ([M26](reviews/M26.md), [M33](reviews/M33.md)).
- Histórico de período na pesquisa e ajustes na consulta ao Banco Central ([M16](reviews/M16.md), [M25](reviews/M25.md)).
- Memórias editáveis, outro formato pedido por escrito e capítulos no explicador aprovado ([M35](reviews/M35.md), [M37](reviews/M37.md)–[M39](reviews/M39.md)).
- Textos e conversa mais naturais ([M64](reviews/M64.md)–[M67](reviews/M67.md); efeito com IA real NOT_RUN).
- Logins reais liberados no release (decisão R7 de 22/12/2026); execução autenticada NOT_RUN ([M03](reviews/M03.md)).
- Correções: valor antigo na apresentação após aprovar ([M20](reviews/M20.md)), queda ao rolar Compartilhar ([M44](reviews/M44.md)) e fechamento ao abrir.
- Medição de espaço completa e conferência do backup ([M54](reviews/M54.md)).

Ressalva: o APK publicado não tem atestação de build; o CI da tag atestou outro arquivo, que difere só na identificação da revisão ([M55](reviews/M55.md)).

## 0.2.0 (código 2) · 18/12/2026

Baseado no histórico do Git.

- Integração das funções locais do roadmap: central de compartilhamento, cenários aprovados ou explorados, vínculos de materiais.
- Exportação do backup com filtro de temporários e limite de tamanho; acervo recarregado após restaurar ([M54](reviews/M54.md)).
- Fluxo de login OAuth com renovação de token cifrada.
- Prompts de cenário e explicação revistos; Biblioteca mais rápida; ícones e diálogos ajustados.
- Regras de privacidade de dados retiradas por decisão do autor ([decisões](questionario/2026-12-12-reestruturacao.md)). O app não bloqueia CPF, CNPJ ou conta: use só dados fictícios.

## 0.1.0 (código 1) · 12/12/2026

Base: boas-vindas com ChatGPT e Gemini, biblioteca de aprovados, conferência do pedido, rascunho, memória "Como calculei", PDF, HTML, exportação e importação em JSON ([QA 0.1.0](reviews/qa-0.1.0/README.md)). Atualização direta da 0.1.0 para a versão atual: NOT_RUN.

## Pendências antes da 1.0

| Pendência | Situação | Depende de |
|---|---|---|
| Login e geração reais com ChatGPT e Gemini | NOT_RUN | autor |
| Celular físico: instalar, apresentar, compartilhar, ditar | NOT_RUN | autor e aparelho |
| TalkBack e medições no aparelho ([M58](reviews/M58.md)) | NOT_RUN | autor e aparelho |
| Repetir fonte 200% em Apresentar e Biblioteca | NOT_RUN | emulador |
| Release assinado com as correções e código maior que 3 | NOT_RUN | chave de assinatura |
| Atualização da 0.1.0 e disco cheio real ([M56](reviews/M56.md)) | NOT_RUN | — |
| PowerPoint e Excel no Office real; vídeo em aparelho ([M46](reviews/M46.md)–[M48](reviews/M48.md)) | NOT_RUN | autor |
| Quatro semanas de uso real ([M59](reviews/M59.md)) | NOT_RUN | autor |
| Candidata final e rollback ensaiado ([M61](reviews/M61.md)) | NOT_RUN | autor |
| Aceite do autor nos marcos V0.2 a V0.9 | aberto | autor |
