# APK publicado

[Baixar APK da main](winterhold-demo-debug.apk)

O APK versionado também fornece o runtime Android verificado usado como alternativa pelo script `android/prepare-runtime.py` quando os pacotes fixados não estão mais disponíveis. Preserve o binário e os hashes de `android/runtime-fallback-sha256.json`.

A publicação na `main` atualiza o binário após build e testes Android. Confira a versão instalada no próprio Android. O APK é assinado com a chave pública de desenvolvimento do repositório; use assinatura privada própria para produção.

## Binário atualmente versionado

O arquivo `winterhold-demo-debug.apk` é o último APK publicado pela `main`; poderá preceder o código-fonte desta revisão até a conclusão do workflow de publicação. Confira a versão instalada no Android. Os ensaios em bancada continuam necessários para sensores, relé, IR e recebimento externo dos alertas.
