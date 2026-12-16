#include <Arduino.h>
#include <ArduinoJson.h>
#include <DHT.h>
#include <IRac.h>
#include <IRrecv.h>
#include <IRsend.h>
#include <IRutils.h>
#include <PubSubClient.h>
#include <ESP8266WiFi.h>
#include <ESP8266mDNS.h>
#include <bearssl/bearssl_hash.h>
#include <time.h>

#include "config.h"

namespace {
constexpr uint8_t TIPO_DHT = DHT22;
constexpr unsigned long INTERVALO_RECONEXAO_WIFI_MS = 10000;
constexpr unsigned long INTERVALO_RECONEXAO_MQTT_MS = 5000;
constexpr uint16_t TAMANHO_BUFFER_MQTT = 1024;
constexpr unsigned long INTERVALO_REINSCRICAO_MS = 30000;

DHT sensorTemperaturaUmidade(DHT_PIN, TIPO_DHT);
IRsend emissorIr(IR_EMITTER_PIN);
IRac controleAr(IR_EMITTER_PIN);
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
char topicoIrProtocolos[96];
char topicoIrEnviado[96];
float temperatura = NAN;
float umidade = NAN;
int estadoPresenca = LOW;
bool presencaPublicada = false;
int estadoRele = LOW;
unsigned long ultimaPublicacao = 0;
unsigned long ultimaLeituraDht = 0;
unsigned long ultimaTentativaWifi = 0;
unsigned long ultimaTentativaMqtt = 0;
unsigned long ultimaInscricao = 0;
unsigned long esperaMqtt = INTERVALO_RECONEXAO_MQTT_MS;
bool mdnsAtivo = false;
IPAddress ipWifi;
IPAddress ipCentral;
uint16_t portaCentral = MQTT_PORT;
String servicoCentral;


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
  char temperaturaJson[16] = "null";
  char umidadeJson[16] = "null";
  if (isfinite(temperatura)) {
    snprintf(temperaturaJson, sizeof(temperaturaJson), "%.2f", temperatura);
  }
  if (isfinite(umidade)) {
    snprintf(umidadeJson, sizeof(umidadeJson), "%.2f", umidade);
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
           "\"temperatura_c\":%s,\"umidade_pct\":%s,"
           "\"rele\":\"%s\"}",
           DEVICE_ID, horarioJson, temperaturaJson, umidadeJson,
           estadoRele == HIGH ? "HIGH" : "LOW");

  if (clienteMqtt.publish(topicoLeituras, mensagemJson)) {
    Serial.printf("Publicado em %s: %s\n", topicoLeituras, mensagemJson);
  } else {
    Serial.println("Leitura nao enviada: falha no publish MQTT");
  }
}

void publicarJson(const char* topic, const JsonDocument& json) {
  char mensagem[768];
  if (json.overflowed() || measureJson(json) >= sizeof(mensagem)) {
    Serial.println("Mensagem IR rejeitada: buffer JSON insuficiente");
    return;
  }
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

// Enumerate the AC protocols actually compiled into IRac, in bounded MQTT chunks.
void publicarProtocolosAr() {
  StaticJsonDocument<512> mensagem;
  mensagem["device_id"] = DEVICE_ID;
  mensagem["reset"] = true;
  JsonArray protocolos = mensagem.createNestedArray("protocols");
  for (int i = 1; i <= kLastDecodeType; ++i) {
    const auto protocolo = static_cast<decode_type_t>(i);
    if (!IRac::isProtocolSupported(protocolo)) continue;
    protocolos.add(typeToString(protocolo));
    if (protocolos.size() == 8) {
      publicarJson(topicoIrProtocolos, mensagem);
      mensagem.clear();
      mensagem["device_id"] = DEVICE_ID;
      mensagem["reset"] = false;
      protocolos = mensagem.createNestedArray("protocols");
      yield();
    }
  }
  if (protocolos.size() > 0) publicarJson(topicoIrProtocolos, mensagem);
}

bool enviarControleAr(const JsonDocument& comando) {
  const auto protocolo = strToDecodeType(comando["protocol"] | "");
  if (!IRac::isProtocolSupported(protocolo)) return false;
  if (!comando["power"].is<bool>() || !comando["temperature"].is<int>() ||
      !comando["model"].is<int>() || !comando["mode"].is<int>() || !comando["fan"].is<int>()) return false;
  const int graus = comando["temperature"];
  const int modelo = comando["model"];
  const int modo = comando["mode"];
  const int ventilacao = comando["fan"];
  if (graus < 16 || graus > 32 || modelo < -1 || modelo > 255 ||
      modo < 0 || modo > 4 || ventilacao < 0 || ventilacao > 6) return false;
  if (controleAr.next.protocol != protocolo || controleAr.next.model != modelo) {
    IRac::initState(&controleAr.next);
    controleAr.markAsSent();
  }
  controleAr.next.protocol = protocolo;
  controleAr.next.model = modelo;
  controleAr.next.power = comando["power"];
  controleAr.next.celsius = true;
  controleAr.next.degrees = graus;
  controleAr.next.mode = static_cast<stdAc::opmode_t>(modo);
  controleAr.next.fanspeed = static_cast<stdAc::fanspeed_t>(ventilacao);
  controleAr.next.swingv = (comando["swing"] | false) ? stdAc::swingv_t::kAuto : stdAc::swingv_t::kOff;
  controleAr.next.swingh = (comando["swingHorizontal"] | false) ? stdAc::swingh_t::kAuto : stdAc::swingh_t::kOff;
  controleAr.next.turbo = comando["turbo"] | false;
  controleAr.next.quiet = comando["quiet"] | false;
  return controleAr.sendAc();
}

bool enviarComandoIr(const JsonDocument& comando) {
  if (strcmp(comando["kind"] | "", "ac") == 0) return enviarControleAr(comando);
  const char* nomeProtocolo = comando["protocol"] | "";
  const decode_type_t protocolo = strToDecodeType(nomeProtocolo);
  if (protocolo == UNKNOWN) {
    Serial.println("Comando IR rejeitado: protocolo desconhecido");
    return false;
  }

  if (comando["state"].is<const char*>()) {
    uint8_t estado[kStateSizeMax];
    uint16_t bytesEstado = 0;
    if (!decodificarHex(comando["state"], estado, sizeof(estado), bytesEstado)) {
      Serial.println("Comando IR rejeitado: estado hexadecimal invalido");
      return false;
    }
    if (!emissorIr.send(protocolo, estado, bytesEstado)) {
      Serial.println("Comando IR rejeitado: estado nao suportado pelo protocolo");
      return false;
    }
  } else {
    const char* textoValor = comando["value"] | "";
    if (textoValor[0] == '\0' || textoValor[0] == '-') {
      Serial.println("Comando IR rejeitado: campo value invalido");
      return false;
    }
    char* fim = nullptr;
    const uint64_t valor = strtoull(textoValor, &fim, 0);
    const uint16_t bits = comando["bits"] | 0;
    const uint16_t repeticoes = comando["repeat"] | 0;
    if (fim == textoValor || *fim != '\0' || bits == 0 || bits > 64 || repeticoes > 10) {
      Serial.println("Comando IR rejeitado: value/bits/repeat invalidos");
      return false;
    }
    if (protocolo == COOLIX) {
      if (bits != 24) {
        Serial.println("Comando IR rejeitado: COOLIX requer 24 bits");
        return false;
      }
      if (repeticoes != 0) {
        Serial.println("Comando IR rejeitado: COOLIX nao permite repeticao extra");
        return false;
      }
      emissorIr.sendCOOLIX(valor, 24, 0);
      Serial.printf("Comando IR enviado: COOLIX 24 bits sem repeticao extra\n");
      return true;
    }
    if (!emissorIr.send(protocolo, valor, bits, repeticoes)) {
      Serial.println("Comando IR rejeitado: value nao suportado pelo protocolo");
      return false;
    }
  }
  Serial.printf("Comando IR enviado: %s\n", nomeProtocolo);
  return true;
}


void tratarComandoIr(const byte* payload, unsigned int tamanho) {
  StaticJsonDocument<512> comando;
  if (deserializeJson(comando, payload, tamanho)) {
    Serial.println("Comando IR rejeitado: JSON invalido");
    return;
  }
  // Do not learn our own transmission as a new original-remote command.
  receptorIr.disableIRIn();
  const bool enviado = enviarComandoIr(comando);
  receptorIr.enableIRIn();
  const char* pedido = comando["request_id"] | "";
  if (strlen(pedido) == 0 || strlen(pedido) > 40) return;
  StaticJsonDocument<256> resposta;
  resposta["device_id"] = DEVICE_ID;
  resposta["request_id"] = pedido;
  resposta["ok"] = enviado;
  if (!enviado) resposta["error"] = "Protocolo, modelo ou comando nao suportado pelo firmware";
  publicarJson(topicoIrEnviado, resposta);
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
    tratarComandoIr(payload, tamanho);
  }
}

void tratarRecepcaoIr() {
  if (!receptorIr.decode(&resultadoIr)) return;

  StaticJsonDocument<768> mensagem;
  mensagem["device_id"] = DEVICE_ID;
  mensagem["protocol"] = typeToString(resultadoIr.decode_type);
  mensagem["bits"] = resultadoIr.bits;
  mensagem["repeat"] = resultadoIr.repeat;
  mensagem["overflow"] = resultadoIr.overflow;
  if (hasACState(resultadoIr.decode_type)) {
    const uint16_t bytesEstado = min(
        static_cast<uint16_t>((resultadoIr.bits + 7) / 8),
        static_cast<uint16_t>(kStateSizeMax));
    mensagem["state"] = hexadecimal(resultadoIr.state, bytesEstado);
  } else {
    mensagem["value"] = String("0x") + uint64ToString(resultadoIr.value, HEX);
  }
  stdAc::state_t estadoAr;
  const stdAc::state_t anterior = controleAr.getStatePrev();
  const stdAc::state_t* anteriorValido = anterior.protocol == resultadoIr.decode_type ? &anterior : nullptr;
  if (!resultadoIr.repeat && !resultadoIr.overflow &&
      IRAcUtils::decodeToState(&resultadoIr, &estadoAr, anteriorValido)) {
    JsonObject ar = mensagem.createNestedObject("ac");
    ar["protocol"] = typeToString(estadoAr.protocol);
    ar["model"] = estadoAr.model;
    ar["power"] = estadoAr.power;
    const float grausAr = estadoAr.celsius ? estadoAr.degrees : (estadoAr.degrees - 32) * 5 / 9;
    ar["temperature"] = isfinite(grausAr) && grausAr >= 16 && grausAr <= 32 ? grausAr : 25;
    ar["mode"] = estadoAr.mode == stdAc::opmode_t::kOff ? 1 : static_cast<int>(estadoAr.mode);
    ar["fan"] = static_cast<int>(estadoAr.fanspeed);
    ar["swing"] = estadoAr.swingv != stdAc::swingv_t::kOff;
    ar["swingHorizontal"] = estadoAr.swingh != stdAc::swingh_t::kOff;
    ar["turbo"] = estadoAr.turbo;
    ar["quiet"] = estadoAr.quiet;
    controleAr.next = estadoAr;
    controleAr.markAsSent();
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

String identificarCentral() {
  constexpr char dominio[] = "winterhold-mqtt-v1:";
  br_sha256_context contexto;
  uint8_t digest[32];
  br_sha256_init(&contexto);
  br_sha256_update(&contexto, dominio, sizeof(dominio) - 1);
  br_sha256_update(&contexto, MQTT_PASSWORD, strlen(MQTT_PASSWORD));
  br_sha256_out(&contexto, digest);
  String nome = "wh-";
  for (uint8_t i = 0; i < 6; ++i) {
    char par[3];
    snprintf(par, sizeof(par), "%02x", digest[i]);
    nome += par;
  }
  return nome;
}

void atualizarRede() {
  const IPAddress atual = WiFi.status() == WL_CONNECTED ? WiFi.localIP() : IPAddress();
  if (atual != ipWifi) {
    clienteMqtt.disconnect();
    if (mdnsAtivo) MDNS.close();
    mdnsAtivo = false;
    ipWifi = atual;
    ipCentral = IPAddress();
    esperaMqtt = INTERVALO_RECONEXAO_MQTT_MS;
    ultimaTentativaMqtt = millis() - esperaMqtt;
  }
  if (atual == IPAddress()) return;
  if (!mdnsAtivo) {
    String hostname = String("winterhold-") + DEVICE_ID;
    hostname.replace('_', '-');
    mdnsAtivo = MDNS.begin(hostname);
  }
  if (mdnsAtivo) MDNS.update();
}

bool localizarCentral() {
  if (!mdnsAtivo) return false;
  const uint32_t quantidade = MDNS.queryService(servicoCentral.c_str(), "tcp", 1200);
  for (uint32_t i = 0; i < quantidade; ++i) {
    const IPAddress endereco = MDNS.IP(i);
    const uint16_t porta = MDNS.port(i);
    if (endereco == IPAddress() || endereco[0] == 127 || endereco[0] >= 224 || porta == 0) continue;
    ipCentral = endereco;
    portaCentral = porta;
    Serial.printf("Central descoberta por mDNS: %s:%u\n", endereco.toString().c_str(), porta);
    return true;
  }
  return false;
}

bool inscreverComandos() {
  // SUBSCRIBE must precede telemetry. Retry on every new clean MQTT session,
  // and periodically repair subscriptions without replaying actuator commands.
  if (!clienteMqtt.subscribe(topicoReleSet) || !clienteMqtt.subscribe(topicoIrEnviar)) {
    Serial.println("Falha ao inscrever comandos; reconectando MQTT");
    clienteMqtt.disconnect();
    return false;
  }
  ultimaInscricao = millis();
  clienteMqtt.loop();
  Serial.printf("Inscricoes MQTT solicitadas: %s e %s\n", topicoReleSet, topicoIrEnviar);
  return clienteMqtt.connected();
}

void conectarMqtt() {
  if (WiFi.status() != WL_CONNECTED || clienteMqtt.connected() ||
      millis() - ultimaTentativaMqtt < esperaMqtt) {
    return;
  }
  if (ipCentral == IPAddress() && !localizarCentral() && MQTT_HOST[0] == '\0') {
    ultimaTentativaMqtt = millis();
    esperaMqtt = min(esperaMqtt * 2, 30000UL);
    Serial.println("Central ainda nao descoberta; nova tentativa automatica");
    return;
  }
  if (ipCentral != IPAddress()) clienteMqtt.setServer(ipCentral, portaCentral);
  else clienteMqtt.setServer(MQTT_HOST, MQTT_PORT);
  const bool conectado = MQTT_USER[0] == '\0'
                             ? clienteMqtt.connect(DEVICE_ID)
                             : clienteMqtt.connect(DEVICE_ID, MQTT_USER, MQTT_PASSWORD);
  ultimaTentativaMqtt = millis();
  if (!conectado) {
    Serial.printf("Falha MQTT, estado: %d\n", clienteMqtt.state());
    ipCentral = IPAddress(); // Resolve again; a stale DHCP address must not pin retries.
    esperaMqtt = min(esperaMqtt * 2, 30000UL);
    return;
  }
  esperaMqtt = INTERVALO_RECONEXAO_MQTT_MS;
  if (!inscreverComandos()) return;
  Serial.println("Conectado ao broker MQTT local");
  publicarProtocolosAr();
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
  WiFi.persistent(false);
  WiFi.setAutoReconnect(true);
  servicoCentral = identificarCentral();
  clienteMqtt.setKeepAlive(20);
  clienteMqtt.setSocketTimeout(3);
  clienteMqtt.setBufferSize(TAMANHO_BUFFER_MQTT);
  clienteMqtt.setCallback(receberComandoMqtt);
  snprintf(topicoLeituras, sizeof(topicoLeituras), "%s/%s/leituras", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoPresenca, sizeof(topicoPresenca), "%s/%s/presenca", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoIrRecebido, sizeof(topicoIrRecebido), "%s/%s/ir/recebido", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoReleSet, sizeof(topicoReleSet), "%s/%s/rele/set", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoReleEstado, sizeof(topicoReleEstado), "%s/%s/rele/estado", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoIrEnviar, sizeof(topicoIrEnviar), "%s/%s/ir/enviar", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoIrProtocolos, sizeof(topicoIrProtocolos), "%s/%s/ir/protocolos", MQTT_TOPIC_PREFIX, DEVICE_ID);
  snprintf(topicoIrEnviado, sizeof(topicoIrEnviado), "%s/%s/ir/enviado", MQTT_TOPIC_PREFIX, DEVICE_ID);
  configTime(0, 0, "pool.ntp.org", "time.google.com");

  ultimaTentativaWifi = millis() - INTERVALO_RECONEXAO_WIFI_MS;
  ultimaLeituraDht = millis() - DHT_READ_INTERVAL_MS;
  ultimaPublicacao = millis() - PUBLISH_INTERVAL_MS;
  estadoPresenca = digitalRead(PIR_PIN);
  Serial.println("Winterhold: automacao da sala pronta para testes");
}

void loop() {
  conectarWifi();
  atualizarRede();
  conectarMqtt();
  clienteMqtt.loop();
  if (clienteMqtt.connected() && millis() - ultimaInscricao >= INTERVALO_REINSCRICAO_MS) {
    inscreverComandos();
  }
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
