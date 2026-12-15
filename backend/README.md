# Firmware ESP8266

Firmware PlatformIO para **ESP8266/NodeMCU v2** com DHT22, HC-SR501, emissor IR, receptor IR e relé. O celular Android executa a central e o broker MQTT local: não é necessário broker externo, assinatura paga ou computador dedicado. O dispositivo e o celular precisam estar na mesma rede Wi-Fi.

## Configuração

Edite `include/config.h`: configure `WIFI_SSID`, `WIFI_PASSWORD`, o IP do celular em `MQTT_HOST`, a chave mostrada em **Ajustes → MQTT** em `MQTT_PASSWORD` e um `DEVICE_ID` único. Mantenha `MQTT_PORT = 1883`, `MQTT_USER = "winterhold"` e o prefixo `winterhold`. Os valores versionados são exemplos. Não publique credenciais reais no Git.

O firmware suporta os tópicos:

| Tópico | Direção | Payload |
| --- | --- | --- |
| `winterhold/<id>/leituras` | ESP → central | JSON com `device_id`, `timestamp`, `temperatura_c`, `umidade_pct` e `rele` (`HIGH`/`LOW`) para manter o estado sincronizado. |
| `winterhold/<id>/presenca` | ESP → central | `{"device_id":"<id>","presence":true}` ou `false`; publicado ao conectar, nas mudanças de estado e junto à telemetria periódica. |
| `winterhold/<id>/ir/recebido` | ESP → assinantes | JSON com `protocol`, `bits`, `repeat`, `overflow`, `value` ou `state` e `ac` quando o estado comum é decodificado. |
| `winterhold/<id>/ir/protocolos` | ESP → central | Protocolos suportados pelo IRac compilado, em blocos de até 8, publicados ao conectar; `reset: true` inicia a lista. |
| `winterhold/<id>/ir/enviado` | ESP → central | `device_id`, `request_id`, `ok` e `error` opcional para confirmar a emissão/rejeição. |
| `winterhold/<id>/rele/set` | cliente → ESP | Texto `HIGH` ou `LOW`, aplicado diretamente ao GPIO do relé. |
| `winterhold/<id>/rele/estado` | ESP → assinantes | Texto `HIGH` ou `LOW`, publicado após receber o comando. |
| `winterhold/<id>/ir/enviar` | cliente → ESP | JSON `{"protocol":"NEC","bits":32,"value":"0x20DF10EF","repeat":0}`; para estado de ar-condicionado use `{"protocol":"PROTOCOLO","state":"HEX_BYTES"}`. |

O acionamento manual do relé está disponível para admin na tela Testes do APK e da web em modo real. As operações de porta seguem as permissões e regras do manual principal. A interface mostra os níveis elétricos HIGH e LOW; a polaridade e o estado físico da carga dependem da montagem. O botão fica bloqueado sem estado e telemetria recentes ou enquanto aguarda confirmação. Os botões de ligar/desligar, temperatura, agendas e desligamento por ausência usam o protocolo configurado para o ambiente. Sem configuração, permanece o formato COOLIX legado. O aprendizado pelo controle original ou a busca passo a passo fica na seção de sinal de controle da aba Testes; a busca só substitui a configuração quando o usuário confirma que o ar respondeu.

O firmware aceita também o comando comum IRac, gerado pela central a partir da configuração salva:

```json
{"kind":"ac","request_id":"pedido-1","protocol":"GREE","model":1,"power":true,"temperature":25,"mode":1,"fan":0,"swing":false,"swingHorizontal":false,"turbo":false,"quiet":false}
```

O intervalo aceito pelo comando comum é 16–32 °C; a interface existente mantém 17–30 °C e cada protocolo pode ajustar a temperatura aos limites próprios. A lista é enumerada com `IRac::isProtocolSupported`, sem prometer suporte a protocolos desconhecidos. O receptor é suspenso durante o envio e o estado comum decodificado do controle original mantém o contexto para comandos que usam alternância. O buffer MQTT é de 1024 bytes. A confirmação indica que o firmware executou a emissão; a resposta física do ar deve ser observada pelo usuário. Este recurso exige atualizar firmware e APK juntos.

O broker aceita conexões MQTT 3.1.1 com usuário `winterhold` e a chave do APK. Use um cliente MQTT na mesma rede para publicar os comandos ou assinar os tópicos de presença e IR. O tráfego MQTT é TCP sem TLS; mantenha-o em uma rede confiável.

## Pinagem para protoboard

| Módulo | NodeMCU v2 |
| --- | --- |
| DHT22, dados | GPIO 4 (D2) |
| HC-SR501, saída | GPIO 12 (D6) |
| Receptor IR, saída | GPIO 14 (D5) |
| Relé, entrada lógica | GPIO 13 (D7) |
| LED IR, sinal do driver | GPIO 5 (D1) |

Una os GNDs dos módulos e alimente cada módulo dentro das especificações. O sinal OUT do HC-SR501 deve ser compatível com 3,3 V do ESP8266. O VIN de 5 V alimenta a bobina/módulo do relé; a base do transistor é controlada pelo GPIO 13. Não deixe 5 V chegar a um GPIO. Não conecte o LED IR diretamente ao GPIO: use transistor/driver e resistor limitador. Inicialmente a saída do relé fica em `LOW`; confirme a polaridade do seu módulo antes de energizá-lo. Para os primeiros testes, use apenas carga de baixa tensão isolada; não comute rede elétrica na protoboard. O receptor IR deve ser um módulo demodulador compatível com 3,3 V.

O DHT22 é lido a cada 2 segundos e as leituras são publicadas a cada segundo. O campo `rele` leva o estado HIGH/LOW atual em cada leitura, mantendo o painel sincronizado; o tópico de estado dedicado também é publicado ao conectar e após cada comando. O PIR publica o estado inicial após a conexão, cada mudança de presença e o estado corrente junto à telemetria periódica.

## Compilar e gravar

Com PlatformIO instalado:

```sh
pio run -d backend
pio run -d backend -t upload
pio device monitor -d backend
```

O ambiente é `nodemcuv2`. Confirme a porta serial USB usada pela placa antes de gravar. Dependências: DHT sensor library, Adafruit Unified Sensor, PubSubClient, IRremoteESP8266 e ArduinoJson.

Para validar na bancada, inicie a central no APK, desative **Ajustes → Usar leituras fictícias** para ver a telemetria, e conecte o ESP ao mesmo Wi-Fi. Copie a chave MQTT da tela de ajustes. Um cliente MQTT conectado ao IP do celular na porta 1883 pode publicar, por exemplo, `HIGH` em `winterhold/sala-01/rele/set` e assinar `winterhold/sala-01/ir/recebido`.

Sem Wi-Fi/MQTT, as mensagens não ficam em fila e não serão reenviadas. Veja o [manual completo](../README.md) para a operação do APK, alertas e diagnóstico.
