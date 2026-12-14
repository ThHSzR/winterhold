# Central Android

O aplicativo Kotlin/Jetpack Compose recebe telemetria MQTT, executa agendas e alertas, persiste dados e serve o painel web. Consulte o [manual técnico](../README.md) para instalação, operação, permissões e comissionamento. O firmware fornecido é para ESP8266/NodeMCU v2, apesar do rótulo **ESP32 / MQTT** no menu.

## Compilar

Requisitos: JDK 17, SDK Android 36, Python com `lief==0.17.6` e Node.js 22+. Na raiz:

```sh
cd backend/whatsapp
npm ci --omit=optional --ignore-scripts
cd ../..
python -m pip install lief==0.17.6
python android/prepare-runtime.py
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon
```

O APK está em `app/build/outputs/apk/debug/app-debug.apk`. Prepare o runtime antes do Gradle para incluir a ponte WhatsApp ARM64. O APK versionado em `dist` é usado como fonte de bibliotecas, certificados e licenças, com verificação de hashes, se um pacote fixado não estiver disponível. Preserve `runtime-lock.json`, `runtime-fallback-sha256.json` e `prepare-runtime.py`.

## Testar

Os testes unitários fazem parte do comando Gradle acima. Em um emulador descartável, execute `bash android/test-local-central.sh` na raiz para instrumentação e ciclo de vida; o roteiro reinicia o emulador. Os ensaios físicos e a entrega pelos canais externos são descritos no [checklist de comissionamento](../README.md#15-comissionamento-e-manutenção).

A assinatura de debug é uma chave de desenvolvimento. Uma distribuição de produção exige assinatura privada própria. Atualizações com assinatura compatível preservam os dados locais.
