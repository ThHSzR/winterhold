# Especificacao simples do projeto Winterhold

## Objetivo

O Winterhold monitora ambientes por temperatura, umidade e tensao eletrica. Uma central Android recebe dados de dispositivos por MQTT, registra o historico e eventos, envia alertas configurados e disponibiliza uma interface web.

O firmware aceita sensores adicionais, controle por IR, sinal de presenca e um rele. O projeto foi preparado para ESP8266 NodeMCU v2.

## Componentes

| Componente | Funcao |
| --- | --- |
| ESP8266/NodeMCU v2 | Le sensores, recebe comandos MQTT e controla os atuadores. |
| DHT22 | Mede temperatura e umidade. |
| ZMPT101B | Fornece a medicao de tensao RMS, quando calibrado. |
| HC-SR501 | Detecta presenca na area monitorada. |
| Receptor IR | Decodifica sinais de controles remotos. |
| Emissor IR | Envia comandos para equipamentos, inclusive ar-condicionado COOLIX. |
| Modulo de rele | Comuta uma carga no GPIO configurado. |
| Central Android | Recebe MQTT, salva estado, avalia limites e serve o painel web. |
| Interface web | Permite consulta e operacao autenticada pela rede local. |

## Pinagem do NodeMCU v2

| Hardware | GPIO |
| --- | --- |
| DHT22 | GPIO 4 / D2 |
| ZMPT101B | A0 |
| HC-SR501 | GPIO 12 / D6 |
| Receptor IR | GPIO 14 / D5 |
| Rele | GPIO 13 / D7 |
| Emissor IR | GPIO 5 / D1 |

Os modulos devem compartilhar GND e usar tensoes compativeis com o ESP8266. O emissor IR deve utilizar transistor/driver; nao conecte o LED IR diretamente ao GPIO. Cargas da rede eletrica exigem montagem segura e nao devem ser testadas na protoboard.

## Funcionalidades implementadas

### Medicao ambiente

- DHT22: temperatura e umidade.
- ZMPT101B: tensao RMS quando `ZMPT_CALIBRATION` estiver configurado.
- Leituras publicadas no topoico MQTT `winterhold/<device_id>/leituras`.
- DHT22 lido a cada dois segundos e telemetria publicada a cada segundo.
- Leituras invalidas ou nulas sao representadas como `null`.

### Presenca

- HC-SR501 ligado ao GPIO 12.
- Publicacao em `winterhold/<device_id>/presenca`.
- Payload:

```json
{"device_id":"sala-01","presence":true}
```

O estado inicial e as mudancas do sensor sao publicados.

### Receptor IR

- Recepcao em `winterhold/<device_id>/ir/recebido`.
- Payload inclui dispositivo, protocolo, quantidade de bits, estado de repeticao e valor ou estado hexadecimal.
- Protocolos estao sujeitos ao suporte da biblioteca IRremoteESP8266.

### Emissor IR COOLIX

- A central envia JSON em `winterhold/<device_id>/ir/enviar`.
- O protocolo de ar-condicionado esta limitado a **COOLIX, 24 bits**.
- A emissao nao possui repeticao extra.
- Controles de ligar, desligar e ajustar temperatura de 17 a 30 graus Celsius.
- Exemplo:

```json
{"protocol":"COOLIX","bits":24,"value":"0xB25F50","repeat":0}
```

O firmware aceita somente COOLIX de 24 bits com `repeat: 0`.

### Rele

- Comando de saida em `winterhold/<device_id>/rele/set`.
- Valores aceitos: `HIGH` ou `LOW`.
- Confirmacao em `winterhold/<device_id>/rele/estado`.
- O estado atual tambem e incluido nas leituras.
- A central exige MQTT ativo, telemetria recente e confirmacao nova antes de liberar outro comando.
- HIGH/LOW representa o nivel informado pelo ESP e nao comprova eletricamente o estado da carga.

## Arquitetura

```text
DHT22 / ZMPT101B / HC-SR501 / IR
                |
                v
  ESP8266 --> MQTT TCP porta 1883 --> Central Android
                                       |-- Historico e alertas
                                       |-- Servico Android
                                       |-- Painel web HTTPS porta 8792
                                       `-- SMS, e-mail e WhatsApp
```

O celular e o ESP8266 devem estar na mesma rede Wi-Fi.

## Contrato MQTT

| Topico | Direcao | Conteudo |
| --- | --- | --- |
| `winterhold/<id>/leituras` | ESP -> central | JSON com temperatura, umidade, tensao, rele e horario. |
| `winterhold/<id>/presenca` | ESP -> central | JSON com estado de presenca. |
| `winterhold/<id>/ir/recebido` | ESP -> central | JSON com protocolo IR decodificado. |
| `winterhold/<id>/rele/set` | Central -> ESP | `HIGH` ou `LOW`. |
| `winterhold/<id>/rele/estado` | ESP -> central | Estado confirmado do rele. |
| `winterhold/<id>/ir/enviar` | Central -> ESP | JSON do comando IR. |

Broker: MQTT 3.1.1, porta 1883, usuario `winterhold` e chave configurada no aplicativo. O transporte nao usa TLS nesta versao.

## Aplicativo

- APK Android em Kotlin/Jetpack Compose.
- Painel web integrado ao APK.
- Login de prototipo, sem backend de identidade: a conta fixa `admin/admin` tem acesso total; somente admin cadastra, edita, desativa e remove outros usuarios.
- Contas iniciais de demonstracao: `aluno/aluno` (`student`), `professor/professor` e `staff/staff`; sao gravadas no JSON local uma unica vez e podem ser administradas pelo admin. O staff demo nao tem telefone configurado; cadastre um WhatsApp antes de atribui-lo a uma porta nao eletrica.
- Contas adicionais sao persistidas localmente como JSON no Android, incluindo senha em texto. Esta implementacao e apenas demonstrativa e nao deve ser usada em producao.
- Perfis e visibilidade: `student` ve somente Inicio, pode escolher sala e controlar ar/temperatura, sem pagina de ambientes, dados da porta ou ferramentas de administracao; `professor` ve Inicio/Ambientes, controla ar, agenda semanal e acessa portas; `staff` ve Inicio/Ambientes, opera ar e portas e consulta logs, sem agenda; `admin` tem acesso total, incluindo usuarios, ambientes, configuracoes, testes e logs. Navegacao e API limitam telas, dados e acoes conforme o perfil.
- Modos real e demonstracao.
- Ambientes separados por `DEVICE_ID`, podendo representar salas ou pontos de coleta.
- O cadastro de cada ponto exige nome, tipo de porta (eletrica ou nao eletrica) e contato de um usuario `staff` ativo; o responsavel e selecionado da lista de staff e o WhatsApp cadastrado nessa conta e usado para avisos.
- O estado e horario da ultima atualizacao da porta ficam persistidos por sala. Ao enviar o comando eletrico ou confirmar o envio da solicitacao por WhatsApp, o estado e inferido como aberta.
- Em portas eletricas, o fechamento fisico e feito pelo staff presencialmente; somente staff (ou admin) registra a sala como fechada no app, sem acionar o rele. Em portas nao eletricas, solicitar o fechamento envia uma mensagem de WhatsApp ao staff responsavel; quando enviada, a sala e registrada como fechada.
- Cada sala mantem um log de acesso persistente com horario, usuario, perfil, acao (abrir/fechar), meio (eletrico/WhatsApp), resultado e detalhe. As acoes de professores, staff e admin ficam registradas com o resultado; tentativa de professor registrar fechamento eletrico continua negada e e anotada como tal. Admin e qualquer usuario staff podem consultar os logs de todas as salas. O armazenamento local preserva os 500 registros mais recentes.
- O estado aberto/fechado e uma estimativa baseada no comando, nao uma confirmacao fisica: o rele informa seu proprio sinal e nao existe sensor de posicao da porta. Para porta nao eletrica, o envio do WhatsApp nao comprova que o guarda abriu ou fechou a porta.
- A porta eletrica usa um pulso HIGH/LOW no rele do ESP; a porta nao eletrica envia uma solicitacao por WhatsApp ao staff responsavel.
- Cadastro e edicao de novos pontos na tela **Ambientes**, no APK e na web.
- Professores podem escolher a sala e configurar horarios recorrentes de ligar/desligar por dia, de segunda a sabado (domingo nao e permitido). Horarios da mesma sala nao podem se sobrepor nos dias em comum; horarios adjacentes sao permitidos. A programacao fica salva ate ser removida, nao e um alarme de uma unica vez, e roda semanalmente enquanto APK e central estiverem ativos e conectados ao MQTT.
- Durante cada horario de ar agendado, a central monitora os sinais do sensor de movimento HC-SR501: a primeira janela de observacao de 5 minutos comeca junto com o horario e novas janelas comecam a cada 20 minutos. Se nenhuma presenca for detectada durante uma janela, a central envia pelo MQTT o comando IR COOLIX para desligar o ar. Ele permanece desligado ate o proximo horario agendado; detectar movimento em uma janela evita o desligamento naquela verificacao. O monitoramento depende da central, do MQTT e do ESP estarem ativos.
- Limite atual de 32 dispositivos reais.
- Cada ponto possui nome, icone e limites independentes de temperatura, umidade e tensao.
- Pontos podem ser fixados no inicio e removidos, exceto o ponto de testes protegido.
- O ponto `sala-01` e reservado como ponto de testes e continua acessivel na tela **Testes**.
- Os controles de rele e IR COOLIX ficam disponiveis na visao principal de cada ponto real.
- Regras de temperatura, umidade e tensao.
- Historico persistente no celular.
- Alertas por SMS, e-mail e WhatsApp.
- Tela Testes com sensores, IR e rele.
- Controles COOLIX na tela Testes do APK e da interface web.
- Acoes de usuario sao autorizadas pela API local conforme o perfil, alem das restricoes de navegacao da interface.

No modo demonstracao, dados e eventos sao simulados e nao representam atuadores fisicos.

## Seguranca operacional

- Configure uma chave MQTT propria no firmware e no APK.
- Use Wi-Fi protegido; MQTT nao utiliza TLS.
- O login `admin/admin` e as senhas em JSON sao previsiveis e armazenados sem hash; qualquer pessoa com acesso aos dados do aplicativo pode le-los. Substitua esta autenticacao por um backend seguro antes de qualquer implantacao real.
- Proteja o acesso HTTPS da central com usuario e senha; a autenticacao atual e apenas um prototipo local.
- Confirme a impressao SHA-256 do certificado local no navegador.
- Mantenha o ESP, o modulo de rele e as cargas isolados e protegidos eletricamente.
- O estado recebido do rele nao representa a confirmacao fisica da carga.

## Configuracao do firmware

Editar `backend/include/config.h`:

- `WIFI_SSID`
- `WIFI_PASSWORD`
- `MQTT_HOST`
- `MQTT_PORT`
- `MQTT_USER`
- `MQTT_PASSWORD`
- `DEVICE_ID`

Nao versionar credenciais reais.

## Compilacao

```sh
pio run -d backend
pio run -d backend -t upload
pio device monitor -d backend
```

O ambiente PlatformIO do projeto e `nodemcuv2`.

## Estado de validacao

- Firmware ESP8266 compilado com sucesso.
- Testes web existentes passam.
- APK e interface web incluem os controles COOLIX.
- Controle do rele possui confirmacao MQTT e protecoes contra comandos duplicados.
- A emissao real por IR, a recepcao fisica, o HC-SR501, o DHT22 e o rele dependem de testes na bancada.
- A tensao RMS requer calibracao do ZMPT101B.
- O codigo de exemplo fornecido para COOLIX, `0xB25F50`, nao foi confirmado em um equipamento real neste repositorio.
- O SDK Android nao estava configurado no ambiente usado para a ultima compilacao Android.
