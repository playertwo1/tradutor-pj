# QA — Base instalada (`cota` e `offline`)

- **Pacote:** `br.com.notefael.tradutorpj.qa`
- **Versão instalada:** `versionName=0.1.0-qa`, `versionCode=1` (`minSdk=28`, `targetSdk=36`)
- **Dispositivo alvo:** `hostId=local`, `deviceId=emulator-5554` (`cgh_api36`)
- **Data:** 2026-12-14

## Bloqueio na execução UI (`agent-device`)

Ao chamar `open br.com.notefael.tradutorpj.qa` via `agent-device` retornado por `device_open` (`session: t3-c41ec6846347456b6ba38d77`), o dispositivo retornou `DEVICE_IN_USE` por estar preso à sessão alheia `t3-ff24badd62a5d25aefb33066`.

Seguindo a orientação do erro uma vez (`open br.com.notefael.tradutorpj.qa --wait 5000`), sem reutilizar nem fechar a sessão alheia:

```text
Error (DEVICE_IN_USE): Device is already in use by session "t3-ff24badd62a5d25aefb33066". Not dispatched. Next: Waited 4755ms for this device and it stayed busy. The holding session may belong to another agent or user. Run agent-device devices and open another device with a device selector. Only if that session is yours: reuse --session t3-ff24badd62a5d25aefb33066, or run agent-device close --session t3-ff24badd62a5d25aefb33066 first.
```

Nenhum dado foi apagado, nenhuma sessão alheia foi fechada e nenhum build/instalação foi executado.

## Casos de teste

| Caso | Resultado | Observação |
| --- | --- | --- |
| Simular `'cota'` com ChatGPT (`consórcio R$ 200 mil 120 meses`) | `NOT_RUN` | Bloqueado por `DEVICE_IN_USE` na sessão `t3-ff24badd62a5d25aefb33066`. |
| Verificar opção Gemini e troca sem envio automático | `NOT_RUN` | Bloqueado por `DEVICE_IN_USE` na sessão `t3-ff24badd62a5d25aefb33066`. |
| Conferência e geração sintética após confirmação | `NOT_RUN` | Bloqueado por `DEVICE_IN_USE` na sessão `t3-ff24badd62a5d25aefb33066`. |
| Testar `'offline'` e tentativa manual preservando pedido (sem mudar a rede) | `NOT_RUN` | Bloqueado por `DEVICE_IN_USE` na sessão `t3-ff24badd62a5d25aefb33066`. |
