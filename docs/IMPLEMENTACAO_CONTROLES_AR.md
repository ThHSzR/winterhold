# Implementação de automação da sala

Resumo das mudanças a incluir no commit para a tela de testes físicos, controle do relé e preparação do controle do ar-condicionado.

## Alterações incluídas

- **Broker MQTT local no APK**
  - Preserva porta `1883`, usuário `winterhold`, segredo gerado no aplicativo e configuração do firmware (`MQTT_HOST`, `MQTT_PORT`, `MQTT_USER`, `MQTT_PASSWORD`).
  - Dá suporte a assinaturas e encaminhamento MQTT QoS 0.
  - Continua validando e ingerindo o tópico de telemetria existente.
  - Recebe estado de presença, sinais IR decodificados e confirmação do relé para uso na interface.
- **Firmware NodeMCU v2**
  - Pinagem: DHT22 GPIO 4; HC-SR501 GPIO 12; receptor IR GPIO 14; transistor do relé GPIO 13; emissor IR GPIO 5.
  - Mantém publicação de temperatura/umidade a cada segundo e leitura do DHT22 a cada dois segundos.
  - Inclui o estado `rele` (`HIGH`/`LOW`) no JSON de telemetria existente, para manter o estado sincronizado sem criar uma conexão nova.
  - Publica presença e protocolo/valor ou estado IR recebido; assina comandos para o relé e emissor IR.
- **Tela Testes**
  - Disponível também na web em `#testes`, com horários de recepção e seleção de dispositivos, inclusive IDs conhecidos apenas por PIR/IR antes da primeira amostra válida.
  - A API autenticada expõe `physicalTests` e preserva `relayControl` para o ambiente em foco. A web bloqueia atuação no demo e quando não há estado atual ou há confirmação pendente.
  - Mostra temperatura, umidade, presença e detalhes do último sinal IR captado: protocolo, bits, repetição e valor/estado hexadecimal.
  - Permite alternar o relé apenas quando MQTT, telemetria e estado do relé forem recentes.
  - Aguarda uma confirmação MQTT nova antes de permitir outro comando.
- **Tela principal**
  - Inclui ligar/desligar o ar pela saída de relé, sujeito às mesmas verificações de estado atual e confirmação.
  - Inclui seletor visual de temperatura desejada. O botão de envio IR fica desabilitado até identificar e implementar o protocolo do modelo de ar.
- **Documentação e testes**
  - README principal e manual do backend descrevem pinagem, contrato MQTT e os controles.
  - Teste de integração cobre encaminhamento MQTT, recebimento de presença/IR/relé, publicação de comando e confirmação do estado.

## Validação e limitações

### Atualização 0.8.0 — paridade do diagnóstico web

- **PASSOU:** 11 testes web e verificação de DOM da preservação dos formulários. A tela distingue ausência de dado, `false` e zero, escapa conteúdo recebido e bloqueia relé com MQTT/estado inválidos ou confirmação pendente.
- **PASSOU:** build/unitários e instrumentação/ciclo de vida em emuladores API 30 e 35. O teste MQTT verifica também IDs conhecidos apenas por PIR, horários recebidos, estado incompleto sem autorização de relé e diagnóstico vazio no demo.
- **NÃO EXECUTADO:** instalação e validação desta atualização no A30, indisponível por ADB durante a automação. A publicação é uma pré-release. Nenhum comando foi enviado a hardware real. O A10 não foi alterado.

### Validações anteriores e condições da bancada

- Firmware: `pio run -d backend` compilou para `nodemcuv2`.
- Android: testes unitários e compilação dos testes instrumentados passaram. As suítes de integração e segurança foram executadas no Galaxy A30 em uma instalação isolada, com identificador e portas diferentes da instalação existente.
- Web: `node --test web/test/*.test.mjs` valida também a apresentação do relé no modo real e a ausência do controle no modo demo.
- Teste físico pendente: confirmar a polaridade do módulo de relé, a recepção do controle IR, os sensores e a segurança elétrica da montagem. A confirmação MQTT indica o nível informado pelo ESP, não comprova o estado da carga. Testar inicialmente somente com carga isolada de baixa tensão.
- Ajuste de temperatura por IR permanece indisponível até identificar e implementar o protocolo do modelo de ar.
- A telemetria de tensão do ZMPT101B foi preservada; sem calibração o campo permanece `null`.
