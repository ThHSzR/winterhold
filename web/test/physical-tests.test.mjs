import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';
import * as demo from '../demo.js';

async function page() {
  const source = (await readFile(new URL('../app.js', import.meta.url), 'utf8'))
    .replace(/^import[\s\S]*?from '\.\/demo\.js';\s*/, '').replace('\nboot();', '');
  const context = vm.createContext({ ...demo, sessionStorage: { removeItem() {} },
    document: { querySelector: () => ({ addEventListener() {} }), addEventListener() {} },
    window: { addEventListener() {} }, setInterval() {} });
  vm.runInContext(source, context);
  vm.runInContext(`backend = 'android'; state.mode = 'esp'; state.mqttAvailable = true;
    state.selectedDeviceId = 'lab'; state.physicalTests = [{ deviceId: 'lab', name: '<img src=x>',
      temperature: 0, humidity: null, presence: false, presenceAt: 1000, lastSeen: 1000,
      state: 'LOW', relayAt: 1000, available: true, pending: false,
      irAvailable: true, acPower: false, acTemperature: 25, acStatus: 'COOLIX pronto',
      ir: { protocol: '<script>', bits: 152, repeat: true, code: '<b>11DA</b>', receivedAt: 1000 } }];`, context);
  return { context, render: () => vm.runInContext('physicalTestsPage()', context) };
}

test('physical diagnostics show timestamps, nulls, PIR and IR safely without sending commands', async () => {
  const { render } = await page();
  const html = render();
  assert.match(html, /Testes físicos/);
  assert.match(html, /0,0 °C · —%/);
  assert.match(html, /Sem presença/);
  assert.match(html, /Última alteração recebida/);
  assert.match(html, /&lt;img src=x&gt;/);
  assert.match(html, /&lt;script&gt;/);
  assert.match(html, /&lt;b&gt;11DA&lt;\/b&gt;/);
  assert.doesNotMatch(html, /<script>|<img src=x>/);
  assert.match(html, /data-action="toggle-relay" data-id="lab" >Definir saída HIGH/);
  assert.match(html, /Ar-condicionado COOLIX/);
  assert.match(html, /COOLIX · 24 bits · sem repetição extra/);
  assert.match(html, /data-action="set-ac-power"/);
  assert.match(html, /data-action="set-ac-temperature"/);
});

test('relay is disabled with stale state, pending command, missing MQTT or different selection', async () => {
  for (const change of ['state.physicalTests[0].available = false',
    'state.physicalTests[0].pending = true', 'state.mqttAvailable = false',
    'state.selectedDeviceId = "another-device"']) {
    const { context, render } = await page();
    vm.runInContext(change, context);
    assert.match(render(), /data-action="toggle-relay" data-id="lab" disabled/);
  }
});

test('demo, preview and missing data never pretend to be physical telemetry', async () => {
  const { context, render } = await page();
  vm.runInContext('state.mode = "demo"', context);
  assert.match(render(), /exigem a central Android em modo real/);
  assert.doesNotMatch(render(), /data-action="toggle-relay"/);
  vm.runInContext('state.mode = "esp"; backend = "preview"', context);
  assert.doesNotMatch(render(), /data-action="toggle-relay"/);
  vm.runInContext('backend = "android"; state.physicalTests = []', context);
  assert.match(render(), /Aguardando o primeiro pacote MQTT/);
  vm.runInContext(`state.physicalTests = [{deviceId:'pir-only', presence:true, available:false}]`, context);
  assert.match(render(), /Presença detectada/);
  assert.match(render(), /— °C · —%/);
  assert.match(render(), /Aguardando sinal/);
});
