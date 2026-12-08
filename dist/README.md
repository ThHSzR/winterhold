# APK Winterhold

[Pré-release v0.8.0](https://github.com/ThHSzR/winterhold/releases/tag/v0.8.0) · [APK direto da main](winterhold-demo-debug.apk)

Android **0.8.0**, código **9**, ARM64. Inclui os controles de relé/PIR/IR já integrados e a página web Testes com diagnóstico completo, horários e bloqueios de atuação. O envio de temperatura por IR permanece indisponível até implementar o protocolo do equipamento.

- Código compilado: `26cefde8e1cccf0d039f3f6d7ee97ceebea33b4c`.
- [Build e testes Android](https://github.com/ThHSzR/winterhold/actions/runs/48110356619).
- [Testes web](https://github.com/ThHSzR/winterhold/actions/runs/48110356713).
- Tamanho: 62,102,323 bytes (59.23 MiB).
- SHA-256: `3538dd382f1243604cff40748b817b70ed29b8cb08d183363caccd3e97955c53`.
- Assinatura pública de desenvolvimento do repositório; use chave própria para uma distribuição de produção.

## Validação desta atualização

**PASSOU:** 11 testes web, checagens de sintaxe, verificação de DOM da preservação de formulários, build/unitários Android e instrumentação/ciclo de vida API 30 e 35. A instrumentação verifica PIR/IR/relé com clientes MQTT isolados, diagnósticos sem amostra válida e bloqueio no demo. O ZIP, o JavaScript incluído e os hashes do runtime ARM64 foram conferidos.

**NÃO EXECUTADO:** atualização e validação desta versão no A30, que não estava acessível por ADB na execução da automação. Nenhum dispositivo físico foi acionado. A configuração elétrica, a polaridade do relé e o protocolo do ar exigem validação específica de bancada. O A10 não foi alterado.

Instale como atualização com assinatura compatível, preservando os dados. Não desinstale nem limpe dados para atualizar. Recarregue a página web para obter os assets novos; pode ser necessário novo login após reiniciar o processo.

SMS continua dependendo de SIM/permissão; SMTP exige credenciais e habilitação de acesso no provedor; pareamento e recebimento WhatsApp precisam ser verificados na instalação real. Código original sob [MIT](../LICENSE), com [licenças próprias dos terceiros](../THIRD_PARTY_NOTICES.md). Consulte o [manual](../README.md) e a [documentação dos controles](../docs/IMPLEMENTACAO_CONTROLES_AR.md).
