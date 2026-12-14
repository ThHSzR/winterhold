#include <Arduino.h>
#include <ArduinoJson.h>
#include <DHT.h>
#include <IRrecv.h>
#include <IRsend.h>
#include <IRutils.h>
#include <PubSubClient.h>
#include <ESP8266WiFi.h>
#include <time.h>

#include "config.h"

namespace {
constexpr uint8_t TIPO_DHT = DHT22;
constexpr unsigned long JANELA_AMOSTRAGEM_TENSAO_MS = 200;
constexpr unsigned long INTERVALO_RECONEXAO_WIFI_MS = 10000;
constexpr unsigned long INTERVALO_RECONEXAO_MQTT_MS = 5000;
constexpr uint16_t TAMANHO_BUFFER_MQTT = 512;

DHT sensorTemperaturaUmidade(DHT_PIN, TIPO_DHT);
IRsend emissorIr(IR_EMITTER_PIN);
IRrecv receptorIr(IR_RECEIVER_PIN, 1024, 50, true);
decode_results resultadoIr;
WiFiClient clienteRede;
PubSubClient clienteMqtt(clienteRede);
char topicoLeituras[96];
char topicoPresenca[96];
char topicoIrRecebido[96];
char topicoReleSet[96];
char topicoReleEstado[96];
char topicoIrEnviar[96];
float temperatura = NAN;
float umidade = NAN;
int estadoPresenca = LOW;
bool presencaPublicada = false;
int estadoRele = LOW;
unsigned long ultimaPublicacao = 0;
unsigned long ultimaLeituraDht = 0;
unsigned long ultimaTentativaWifi = 0;
unsigned long ultimaTentativaMqtt = 0;

float lerTensaoRms() {
  const unsigned long inicioAmostragem = millis();
  double soma = 0.0;
  double somaQuadrados = 0.0;
  uint32_t quantidadeAmostras = 0;

  while (millis() - inicioAmostragem < JANELA_AMOSTRAGEM_TENSAO_MS) {
    // O ADC do ESP8266 retorna valores brutos de 10 bits. A conversao final
    // para a tensao da rede e feita pelo fator de calibracao do ZMPT101B.
    const float tensaoAmostra = static_cast<float>(analogRead(ZMPT_PIN));
    soma += tensaoAmostra;
    somaQuadrados += tensaoAmostra * tensaoAmostra;
    ++quantidadeAmostras;
    delay(1);
  }

  if (quantidadeAmostras == 0 || ZMPT_CALIBRATION <= 0.0f) {
    return NAN;
  }

  const double media = soma / quantidadeAmostras;
  const double variancia = (somaQuadrados / quantidadeAmostras) - (media * media);
  const float tensaoRmsSensor = sqrtf(static_cast<float>(fmax(variancia, 0.0)));
  return tensaoRmsSensor * ZMPT_CALIBRATION;
}

void publicarPresenca() {
  char mensagem[96];
  snprintf(mensagem, sizeof(mensagem),
           "{\"device_id\":\"%s\",\"presence\":%s}",
           DEVICE_ID, estadoPresenca == HIGH ? "true" : "false");
  if (clienteMqtt.publish(topicoPresenca, mensagem)) {
    Serial.printf("Presenca publicada em %s: %s\n", topicoPresenca, mensagem);
    presencaPublicada = true;
  } else {
    Serial.println("Falha ao publicar presenca");
  }
}

void publicarRele() {
  const char* valor = estadoRele == HIGH ? "HIGH" : "LOW";
  if (!clienteMqtt.publish(topicoReleEstado, valor)) {
    Serial.println("Falha ao publicar estado do rele");
  }
}

void publicarLeitura() {
  const float tensao = lerTensaoRms();
  char temperaturaJson[16] = "null";
  char umidadeJson[16] = "null";
  char tensaoJson[16] = "null";
  if (isfinite(temperatura)) {
    snprintf(temperaturaJson, sizeof(temperaturaJson), "%.2f", temperatura);
  }
  if (isfinite(umidade)) {
    snprintf(umidadeJson, sizeof(umidadeJson), "%.2f", umidade);
  }

  if (isfinite(tensao)) {
    snprintf(tensaoJson, sizeof(tensaoJson), "%.2f", tensao);
  }

  char horarioJson[25] = "null";
  const time_t agora = time(nullptr);
  if (agora > 1700000000) {
    struct tm horarioUtc;
    gmtime_r(&agora, &horarioUtc);
    strftime(horarioJson, sizeof(horarioJson), "\"%Y-%m-%dT%H:%M:%SZ\"", &horarioUtc);
  }

  char mensagemJson[256];
  snprintf(mensagemJson, sizeof(mensagemJson),
           "{\"device_id\":\"%s\",\"timestamp\":%s,"
           "\"temperatura_c\":%s,\"umidade_pct\":%s,\"tensao_rms_v\":%s,"
           "\"rele\":\"%s\"}",
           DEVICE_ID, horarioJson, temperaturaJson, umidadeJson, tensaoJson,
           estadoRele == HIGH ? "HIGH" : "LOW");

  if (clienteMqtt.publish(topicoLeituras, mensagemJson)) {
    Serial.printf("Publicado em %s: %s\n", topicoLeituras, mensagemJson);
  } else {
    Serial.println("Leitura nao enviada: falha no publish MQTT");
  }
}

void publicarJson(const char* topic, const JsonDocument& json) {
  char mensagem[384];
  const size_t tamanho = serializeJson(json, mensagem, sizeof(mensagem));
  if (tamanho == 0 || !clienteMqtt.publish(topic, mensagem)) {
    Serial.printf("Falha ao publicar em %s\n", topic);
  } else {
    Serial.printf("Publicado em %s: %s\n", topic, mensagem);
  }
}

String hexadecimal(const uint8_t* bytes, uint16_t tamanho) {
  String valor;
  valor.reserve(tamanho * 2);
  for (uint16_t i = 0; i < tamanho; ++i) {
    if (bytes[i] < 16) valor += '0';
    valor += String(bytes[i], HEX);
  }
  valor.toUpperCase();
  return valor;
}

bool decodificarHex(const char* texto, uint8_t* destino, uint16_t maxBytes,
                    uint16_t& tamanho) {
  if (texto == nullptr) return false;
  if (texto[0] == '0' && (texto[1] == 'x' || texto[1] == 'X')) texto += 2;
  const size_t caracteres = strlen(texto);
  if (caracteres == 0 || caracteres % 2 != 0 || caracteres / 2 > maxBytes) return false;
  tamanho = static_cast<uint16_t>(caracteres / 2);
  for (uint16_t i = 0; i < tamanho; ++i) {
    char par[3] = {texto[i * 2], texto[i * 2 + 1], '\0'};
    char* fim = nullptr;
    const unsigned long byte = strtoul(par, &fim, 16);
    if (fim != par + 2 || byte > 0xFF) return false;
    destino[i] = static_cast<uint8_t>(byte);
  }
  return true;
}

void enviarComandoIr(const byte* payload, unsigned int tamanho) {
  StaticJsonDocument<256> comando;
  const DeserializationError erro = deserializeJson(comando, payload, tamanho);
  if (erro) {
    Serial.printf("Comando IR rejeitado: JSON invalido (%s)\n", erro.c_str());
    return;
  }

  const char* nomeProtocolo = comando["protocol"] | "";
  const decode_type_t protocolo = strToDecodeType(nomeProtocolo);
  if (protocolo == UNKNOWN) {
    Serial.println("Comando IR rejeitado: protocolo desconhecido");
    return;
  }

  if (comando["state"].is<const char*>()) {
    uint8_t estado[kStateSizeMax];
    uint16_t bytesEstado = 0;
    if (!decodificarHex(comando["state"], estado, sizeof(estado), bytesEstado)) {
      Serial.println("Comando IR rejeitado: estado hexadecimal invalido");
      return;
    }
    if (!emissorIr.send(protocolo, estado, bytesEstado)) {
      Serial.println("Comando IR rejeitado: estado nao suportado pelo protocolo");
      return;
    }
  } else {
    const char* textoValor = comando["value"] | "";
    if (textoValor[0] == '\0' || textoValor[0] == '-') {
      Serial.println("Comando IR rejeitado: campo value invalido");
      return;
    }
    char* fim = nullptr;
    const uint64_t valor = strtoull(textoValor, &fim, 0);
    const uint16_t bits = comando["bits"] | 0;
    const uint16_t repeticoes = comando["repeat"] | 0;
    if (fim == textoValor || *fim != '\0' || bits == 0 || bits > 64 || repeticoes > 10) {
      Serial.println("Comando IR rejeitado: value/bits/repeat invalidos");
      return;
    }
    if (protocolo == COOLIX) {
      if (bits != 24) {
        Serial.println("Comando IR rejeitado: COOLIX requer 24 bits");
        return;
      }
      if (repeticoes != 0) {
        Serial.println("Comando IR rejeitado: COOLIX nao permite repeticao extra");
        return;
      }
      emissorIr.sendCOOLIX(valor, 24, 0);
      Serial.printf("Comando IR enviado: COOLIX 24 bits sem repeticao extra\n");
      return;
    }
    if (!emissorIr.send(protocolo, valor, bits, repeticoes)) {
      Serial.println("Comando IR rejeitado: value nao suportado pelo protocolo");
      return;
    }
  }
  Serial.printf("Comando IR enviado: %s\n", nomeProtocolo);
}

void receberComandoMqtt(char* topic, byte* payload, unsigned int tamanho) {
  if (strcmp(topic, topicoReleSet) == 0) {
    String comando;
    comando.reserve(tamanho);
    for (unsigned int i = 0; i < tamanho; ++i) comando += static_cast<char>(payload[i]);
    comando.trim();
    comando.toUpperCase();
    if (comando == "HIGH") {
      estadoRele = HIGH;
    } else if (comando == "LOW") {
      estadoRele = LOW;
    } else {
      Serial.println("Comando do rele rejeitado: use HIGH ou LOW");
      return;
    }
    digitalWrite(RELAY_PIN, estadoRele);
    Serial.printf("Rele definido para %s\n", estadoRele == HIGH ? "HIGH" : "LOW");
    publicarRele();
    return;
  }
  if (strcmp(topic, topicoIrEnviar) == 0) {
    enviarComandoIr(payload, tamanho);
  }
}

void tratarRecepcaoIr() {
  if (!receptorIr.decode(&resultadoIr)) return;

  StaticJsonDocument<384> mensagem;
  mensagem["device_id"] = DEVICE_ID;
  mensagem["protocol"] = typeToString(resultadoIr.decode_type);
  mensagem["bits"] = resultadoIr.bits;
  mensagem["repeat"] = resultadoIr.repeat;
  if (hasACState(resultadoIr.decode_type)) {
    const uint16_t bytesEstado = min(
        static_cast<uint16_t>((resultadoIr.bits + 7) / 8),
        static_cast<uint16_t>(kStateSizeMax));
    mensagem["state"] = hexadecimal(resultadoIr.state, bytesEstado);
  } else {
    mensagem["value"] = String("0x") + uint64ToString(resultadoIr.value, HEX);
  }
  publicarJson(topicoIrRecebido, mensagem);
  receptorIr.resume();
}

void conectarWifi() {
  if (WiFi.status() == WL_CONNECTED ||
      millis() - ultimaTentativaWifi < INTERVALO_RECONEXAO_WIFI_MS) {
    return;
  }
  ultimaTentativaWifi = millis();
  Serial.printf("Conectando ao Wi-Fi %s\n", WIFI_SSID);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
}

void conectarMqtt() {
  if (WiFi.status() != WL_CONNECTED || clienteMqtt.connected() ||
      millis() - ultimaTentativaMqtt < INTERVALO_RECONEXAO_MQTT_MS) {
    return;
  }
  ultimaTentativaMqtt = millis();
  const bool conectado = MQTT_USER[0] == '\0'
                             ? clienteMqtt.connect(DEVICE_ID)
                             : clienteMqtt.connect(DEVICE_ID, MQTT_USER, MQTT_PASSWORD);
  if (!conectado) {
    Serial.printf("Falha MQTT, estado: %d\n", clienteMqtt.state());
    return;
  }
  Serial.println("Conectado ao broker MQTT local");
  clienteMqtt.subscribe(topicoReleSet);
  clienteMqtt.subscribe(topicoIrEnviar);
  publicarRele();
  presencaPublicada = false;
}
}  // namespace

void setup() {
  Serial.begin(115200);
  pinMode(PIR_PIN, INPUT);
  pinMode(RELAY_PIN, OUTPUT);
  digitalWrite(RELAY_PIN, LOW);
  estadoRele = LOW;
  sensorTemperaturaUmidade.begin();
  emissorIr.begin();
  receptorIr.enableIRIn();

  WiFi.mode(WIFI_STA);
  clienteMqtt.setServer(MQTT_HOST, MQTT_PORT);
  clienteMqtt.setBufferSize(TAMANHO_BUFFER_MQTT);
  clienteMqtt.setCallback(receberComandoMqtt);
  snprintf(topicoLeituras, sizeof(topicoLeituras), "%s/%s/leituras", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoPresenca, sizeof(topicoPresenca), "%s/%s/presenca", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoIrRecebido, sizeof(topicoIrRecebido), "%s/%s/ir/recebido", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoReleSet, sizeof(topicoReleSet), "%s/%s/rele/set", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoReleEstado, sizeof(topicoReleEstado), "%s/%s/rele/estado", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoIrEnviar, sizeof(topicoIrEnviar), "%s/%s/ir/enviar", MQTT_TOPIC_PREFIX, DEVICE_ID);
  configTime(0, 0, "pool.ntp.org", "time.google.com");

  ultimaTentativaWifi = millis() - INTERVALO_RECONEXAO_WIFI_MS;
  ultimaLeituraDht = millis() - DHT_READ_INTERVAL_MS;
  ultimaPublicacao = millis() - PUBLISH_INTERVAL_MS;
  estadoPresenca = digitalRead(PIR_PIN);
  Serial.println("Winterhold: automacao da sala pronta para testes");
}

void loop() {
  conectarWifi();
  conectarMqtt();
  clienteMqtt.loop();
  tratarRecepcaoIr();

  const int presencaAtual = digitalRead(PIR_PIN);
  if (presencaAtual != estadoPresenca) {
    estadoPresenca = presencaAtual;
    presencaPublicada = false;
  }
  if (clienteMqtt.connected() && !presencaPublicada) publicarPresenca();

  if (millis() - ultimaLeituraDht >= DHT_READ_INTERVAL_MS) {
    ultimaLeituraDht = millis();
    temperatura = sensorTemperaturaUmidade.readTemperature();
    umidade = sensorTemperaturaUmidade.readHumidity();
  }

  if (millis() - ultimaPublicacao >= PUBLISH_INTERVAL_MS) {
    ultimaPublicacao = millis();
    if (clienteMqtt.connected()) { publicarLeitura(); publicarPresenca(); }
  }
  delay(2);
}
