# Interface web

O Android serve o painel em `https://IP_DO_CELULAR:8792/`, usando a mesma central, os mesmos ambientes e as permissões de cada perfil. Confira a impressão SHA-256 do certificado exibida no APK antes de entrar. A administração das contas é feita no aplicativo Android. Consulte [contas e permissões](../README.md#4-contas-e-permissões), [API](../README.md#11-api-web) e [diagnóstico](../README.md#14-diagnóstico).

A sala selecionada é compartilhada. A tela **Testes**, exclusiva de admin, mostra sensores, presença, IR e nível do relé. Acionamento manual depende de modo real, MQTT, amostra e estado recentes, sem confirmação pendente. HIGH/LOW é o sinal informado pelo ESP, não a posição física da carga. Abrir ou atualizar uma página não envia comandos.

## Prévia independente

Com Node.js 20+, execute:

```sh
cd web
npm start
```

Abra `http://127.0.0.1:8787/`. `HOST=0.0.0.0 PORT=8787 npm start` expõe a prévia na rede. Ela usa dados fictícios no navegador, sem ESP, persistência ou envios externos.

## Testes

```sh
node --check app.js
node --check demo.js
node --check server.mjs
npm test
```
