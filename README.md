# Tradutor PJ

Aplicativo Android (Kotlin + Jetpack Compose) para gerentes de relacionamento PJ apresentarem simulações financeiras claras, interativas e verificadas diretamente aos clientes.

## Baixar

Versão 0.2.0, apenas para Android: baixe o `tradutor-pj-v0.2.0.apk` na [release v0.2.0](https://github.com/playertwo1/tradutor-pj/releases/tag/v0.2.0) e instale no celular. É a primeira release publicada; as próximas usam o mesmo certificado e instalam por cima.

## Atualizações da Última Semana (10 a 17 de Dezembro de 2026)

Implementações e melhorias recentes incorporadas à `main`:

- **Melhorias em Prompts e Explicações:** Aprimoramento dos prompts de criação de cenários, conversas com clientes e explicações financeiras detalhadas.
- **Performance e Memoização:** Memoização do estado da Biblioteca e otimização para leitura de JSON de explicadores uma única vez.
- **Acervo e Restauração:** Recarregamento automático do acervo após a restauração de backups e manutenção do aviso de índice defasado quando sem conexão.
- **Autenticação OAuth PKCE:** Login com PKCE em Custom Tabs, retorno local e refresh token cifrado. O login real funciona só na versão release.
- **Portabilidade e Backups:** Liberação da exportação de backup com filtro de temporários e teto UTF-8, conciliando a central de compartilhamento com a exportação de cenários aprovados e explorados.
- **Estabilização e Correções:** Correção na compilação de vínculos de materiais, estabilização dos testes de integração e pesquisa, remoção das regras de privacidade e correção de 15 bugs da varredura.
- **Base e Roadmap:** Criação da base do app Android, estruturação do roadmap V0.2 a V1.0 e inclusão das 112 referências visuais.

## Plataforma e Tecnologias
- Android (Jetpack Compose, WebView, Room)
- Kotlin
- Suporte a OAuth (ChatGPT / Gemini)
