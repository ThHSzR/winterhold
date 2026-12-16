#pragma once

constexpr char WIFI_SSID[] = "NOME_DA_REDE";
constexpr char WIFI_PASSWORD[] = "SENHA_DA_REDE";

// Empty uses local discovery. A fixed hostname/IP can be supplied as a fallback.
constexpr char MQTT_HOST[] = "";
constexpr uint16_t MQTT_PORT = 1883;
constexpr char MQTT_USER[] = "winterhold";
constexpr char MQTT_PASSWORD[] = "CHAVE_COPIADA_DO_APK";

constexpr char DEVICE_ID[] = "sala-01";
constexpr char MQTT_TOPIC_PREFIX[] = "winterhold";

constexpr uint8_t DHT_PIN = 4;
constexpr uint8_t PIR_PIN = 12;
constexpr uint8_t IR_RECEIVER_PIN = 14;
constexpr uint8_t RELAY_PIN = 13;
constexpr uint8_t IR_EMITTER_PIN = 5;
constexpr unsigned long DHT_READ_INTERVAL_MS = 2000;
constexpr unsigned long PUBLISH_INTERVAL_MS = 1000;
