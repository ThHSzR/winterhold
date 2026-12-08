#pragma once

constexpr char WIFI_SSID[] = "NOME_DA_REDE";
constexpr char WIFI_PASSWORD[] = "SENHA_DA_REDE";

constexpr char MQTT_HOST[] = "192.168.1.100";
constexpr uint16_t MQTT_PORT = 1883;
constexpr char MQTT_USER[] = "winterhold";
constexpr char MQTT_PASSWORD[] = "CHAVE_COPIADA_DO_APK";

constexpr char DEVICE_ID[] = "sala-01";
constexpr char MQTT_TOPIC_PREFIX[] = "winterhold";

constexpr uint8_t DHT_PIN = 4;
constexpr uint8_t ZMPT_PIN = A0;
constexpr float ZMPT_CALIBRATION = 0.0f;
constexpr uint8_t PIR_PIN = 12;
constexpr uint8_t IR_RECEIVER_PIN = 14;
constexpr uint8_t RELAY_PIN = 13;
constexpr uint8_t IR_EMITTER_PIN = 5;
constexpr unsigned long DHT_READ_INTERVAL_MS = 2000;
constexpr unsigned long PUBLISH_INTERVAL_MS = 1000;
