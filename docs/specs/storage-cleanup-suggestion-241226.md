# feat(storage): sugerir limpeza segura de caches/backups antigos quando o uso passar do limite

**C6 · tradutor-pj · 24/12/2026**

## Escopo
- Aproveitar a medição de espaço e a checagem de backup de `8ec03dc`. Acima do limite, sugerir limpeza, discriminar cache e backups antigos elegíveis e estimar o espaço recuperável; manter os últimos N backups verificados.
- Mostrar prévia e pedir confirmação explícita antes de remover. Revalidar alvos, a integridade dos backups a preservar e o limite de retenção na execução; sem backup verificado, não remover backups. Não mostrar que o espaço foi liberado se a remoção falhar.
## Fora de escopo
- Sem exclusão automática, arquivos de usuário, credenciais, backups externos ou mudanças no formato de backup.
## Aceite
- Testes garantem que o backup verificado mais recente nunca é removido, inclusive com timestamps iguais, backups corrompidos ou lista modificada após a prévia; cobrir cancelamento e falha parcial. APK release superior a 0.2.0 e à última versão publicada, com changelog.

## Entrega
- Antes de editar, verificar o estado atual na branch principal e ler a orientação existente no repo. Mapear arquivos, evitar duplicar mudanças já presentes e executar testes, lint e build pertinentes.
- Documentar comandos, SHA, versões e PASS / FAIL / NOT RUN. Para mudança funcional com APK/EXE, manter identidade/assinatura existentes, incrementar a versão e documentar o changelog; não publicar binário sem as validações requeridas.

Esta PR contém somente a especificação. Implementação, testes, build e release: NOT RUN nesta etapa.
