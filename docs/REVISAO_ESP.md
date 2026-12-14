# Revisão técnica da branch ESP

## Escopo

Revisão solicitada em 14/12/2026 a partir do commit `76d46ff8930d54a94bca47968fee4be991fb54da`. As contas locais demonstrativas foram preservadas; não foi implementado backend de login. O PR [#5](https://github.com/ThHSzR/winterhold/pull/5) foi aberto como rascunho e não foi feito merge na main.

## Correções

| Problema observado | Correção |
| --- | --- |
| Servidor HTTP chamava membros de DemoCentral sem referência ao objeto. | Qualificação explícita das funções e propriedades. |
| Interface nativa escrevia em propriedades com setter privado. | Escrita interna dos estados de porta e agenda, preservando a leitura nas telas. |
| Testes chamavam resetPassword removido pelo protótipo. | Uso do fluxo de edição existente; nenhuma alteração da implementação de login. |
| Testes administrativos autenticavam como student. | Credencial admin somente nas fixtures que exercitam ações administrativas. |
| Fixture de cadastro não informava responsável e porta. | Fixture staff com telefone fictício e campos obrigatórios. |
| Teste antigo não considerava proteção automática de sala-01. | Expectativa considera isTestPoint, preservando o teste de rejeição de limites inválidos. |
| Roteiro de boot gravava hash no formato anterior de autenticação. | Login demonstrativo admin/admin, sem gravar formato obsoleto. |
| HIGH de presença antigo podia ser reutilizado em novas janelas. | Exige amostra inicial com até 15 segundos e teste de regressão. |
| Firmware só informava presença quando o nível mudava. | Republicação de presença junto à telemetria. |
| Janela de presença podia permanecer desabilitada entre agendas adjacentes. | Reinício explícito do acompanhamento na nova ocorrência. |
| Edição de agenda podia perder a referência da sala anteriormente ativa. | Registro independente das salas e identificação diária das ocorrências. |
| Aberturas repetidas podiam sobrepor pulsos HIGH/LOW. | Bloqueio por sala durante o pulso em andamento. |
| Estado e temperatura solicitados ao ar eram compartilhados entre salas. | Estado de comando separado por ID na interface e no snapshot web. |
| Admin não via a agenda na web apesar de ter permissão. | Exibição para admin e professor. |
| Teste lia o índice zero do histórico antes de a publicação MQTT ser processada. | Espera explícita pela chegada de amostra, eliminando a corrida com o cadastro prévio da sala. |
| Push em ESP não acionava as verificações. | Inclusão da branch nos workflows; build de firmware em workflow próprio. |

## Execução

Código da aplicação: `d5f20f6478cb1d3ba1690693e6dc3ed7e06c90c3`. A rodada final usa `d4e5746ed3e5278f606ee55c6f31cb39338034b6`, que modifica somente a espera da fixture MQTT.

- Web: 11 testes aprovados localmente e [workflow aprovado](https://github.com/ThHSzR/winterhold/actions/runs/49373808114).
- Android: build e 22 testes unitários aprovados no [workflow](https://github.com/ThHSzR/winterhold/actions/runs/49373807953); artefato `winterhold-demo-debug` gerado.
- Firmware ESP8266: [compilação aprovada](https://github.com/ThHSzR/winterhold/actions/runs/49373807990), artefato `winterhold-esp8266`.
- Emuladores Android 11/API 30 e Android 15/API 35: aprovados no workflow final. Instrumentação, retomada START_STICKY, persistência e BOOT_COMPLETED concluídos. Os logs e relatórios estão no mesmo workflow Android.
- Build local Android: tentativa bloqueada na resolução de dependências/SDK; a compilação foi concluída na CI. Firmware local teve falhas de espelhos de pacotes; a CI concluiu a compilação.
- Verificação documental: PDF com 20 páginas, sumário conferido, texto dentro dos limites de página e revisão visual. Word editável acompanha a versão PDF. A redação do README foi revisada nas 25 seções/subseções usando as orientações do Humanizer, commit `a7d8ee075f06e624024beac0d4485b179a5e16ab`, sem alterar resultados.

APK obtido do [build da aplicação](https://github.com/ThHSzR/winterhold/actions/runs/49373214595), artefato `16800412376`, com 62.192.687 bytes. SHA-256 do APK gerado: `525d4d051c887e1d98018a0c046baef0f6c9514b8ad8cb0021403d7d070e84d6`.

## Limites do aceite

A compilação não comprova o acionamento real dos equipamentos. Não houve acesso a uma bancada com ESP, sensores, relé, fechadura ou ar-condicionado nesta revisão. Permanecem pendentes os ensaios de presença e compatibilidade IR, a calibração RMS, o fechamento físico das portas e a entrega real por cada canal externo.

A porta elétrica recebe HIGH e LOW enviados pela central; uma interrupção entre os comandos pode deixar a saída ativa. O firmware não possui temporizador local para esse pulso. Os estados do ar e da porta são estimativas de comando, não feedback físico. O estado de comando do ar é separado por ambiente, mas não é uma leitura física de cada aparelho.

O protótipo mantém senhas previsíveis em JSON e MQTT sem TLS, conforme o escopo solicitado. Não foi promovido a sistema de autenticação de produção. O PR permanece em rascunho para a revisão de integração, inclusive resolução dos conflitos com main.
