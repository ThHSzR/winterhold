import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';
import * as demo from '../demo.js';

async function page() {
  const listeners = new Map();
  const source = (await readFile(new URL('../app.js', import.meta.url), 'utf8'))
    .replace(/^import[\s\S]*?from '\.\/demo\.js';\s*/, '').replace('\nboot();', '');
  const context = vm.createContext({ ...demo, sessionStorage: { removeItem() {} },
    document: { querySelector: () => ({ addEventListener() {} }),
      addEventListener(type, handler) {
        if (!listeners.has(type)) listeners.set(type, []);
        listeners.get(type).push(handler);
      } },
    window: { addEventListener() {} }, setInterval() {} });
  vm.runInContext(source, context);
  vm.runInContext(`backend = 'android'; state.mode = 'esp'; state.mqttAvailable = true;
    state.selectedDeviceId = 'lab'; state.physicalTests = [{ deviceId: 'lab', name: '<img src=x>',
      temperature: 0, humidity: null, presence: false, presenceAt: 1000, lastSeen: 1000,
      state: 'LOW', relayAt: 1000, available: true, pending: false,
      irAvailable: true, acPower: false, acTemperature: 25, acStatus: 'COOLIX pronto',
      ir: { protocol: '<script>', bits: 152, repeat: true, code: '<b>11DA</b>', receivedAt: 1000 } }];`, context);
  return { context, render: () => vm.runInContext('physicalTestsPage()', context),
    click: async target => { for (const handler of listeners.get('click') || []) await handler({ target }); } };
}

test('protocol setup learns or steps through firmware candidates and applies configuration to existing controls', async () => {
  const { context, render } = await page();
  vm.runInContext(`state.role = 'admin'; Object.assign(state.physicalTests[0], {
    acProtocol: 'DAIKIN152', acConfigured: true, acProtocols: ['COOLIX', 'DAIKIN152', 'GREE'],
    acCandidate: { protocol: 'GREE', model: 1 }, acCandidateTested: false,
    acRemotePending: false, learnedIrStatus: '<script>unsafe()</script>'
  }); protocolSearchDevices.add('lab');`, context);
  let html = render();
  assert.match(html, /Ar-condicionado DAIKIN152/);
  assert.match(html, /Em uso no sistema: <strong>DAIKIN152/);
  assert.match(html, /Aprender com controle original/);
  assert.match(html, /3\/3 · GREE/);
  assert.match(html, /data-action="step-ac-protocol" data-id="lab" data-direction="-1" >/);
  assert.match(html, /data-action="step-ac-protocol" data-id="lab" data-direction="1" >/);
  assert.match(html, /data-action="confirm-ac-protocol"[^>]* disabled/);
  assert.match(html, /botões e automações existentes/);
  assert.doesNotMatch(html, /<script>|Mini controle|<select[^>]*protocol/);
  assert.match(html, /&lt;script&gt;unsafe\(\)&lt;\/script&gt;/);
  vm.runInContext('state.physicalTests[0].acCandidateTested = true', context);
  assert.match(render(), /data-action="confirm-ac-protocol"[^>]*data-protocol="GREE" >/);
  vm.runInContext('state.physicalTests[0].acRemotePending = true', context);
  assert.match(render(), /data-action="test-ac-protocol"[^>]* disabled/);
  assert.match(render(), /data-action="confirm-ac-protocol"[^>]* disabled/);
});

test('learning and replay are disabled for invalid captures and unavailable transport', async () => {
  const { context, render } = await page();
  vm.runInContext(`state.role = 'admin'; Object.assign(state.physicalTests[0], {
    ir: { protocol: 'COOLIX', bits: 24, code: '0xB21F08', receivedAt: 2000, replayable: true },
    learnedIr: { protocol: 'COOLIX', bits: 24, code: '0xB27BE0', receivedAt: 1000 },
    learnedIrAvailable: true, acProtocols: ['COOLIX']
  });`, context);
  assert.match(render(), /data-action="learn-last-ir"[^>]*data-received-at="2000" >/);
  assert.match(render(), /data-action="send-learned-ir" data-id="lab" >/);
  for (const change of ['state.physicalTests[0].ir.replayable = false', 'state.role = "student"']) {
    vm.runInContext(change, context);
    assert.match(render(), /data-action="learn-last-ir"[^>]* disabled/);
  }
  vm.runInContext('state.role = "admin"; state.mqttAvailable = false', context);
  assert.match(render(), /data-action="send-learned-ir"[^>]* disabled/);
  assert.match(render(), /data-action="begin-ir-learning"[^>]* disabled/);
});

test('setup actions target the bench device and submit the tested protocol rather than a raw captured value', async () => {
  const { context, click } = await page();
  context.FormData = class { get() { return '2'; } };
  vm.runInContext(`state.role = 'admin'; const commands = [];
    sendAction = async (payload, preview, savedFormId) => { commands.push({ payload, savedFormId }); return true; };
  `, context);
  const form = { reportValidity: () => true };
  for (const dataset of [
    { action: 'begin-ir-learning', id: 'other-room' },
    { action: 'step-ac-protocol', id: 'other-room', direction: '1' },
    { action: 'test-ac-protocol', id: 'other-room' },
    { action: 'confirm-ac-protocol', id: 'other-room', protocol: 'GREE' },
    { action: 'learn-last-ir', id: 'other-room', receivedAt: '2000' }
  ]) {
    const target = { dataset, closest: selector => selector === 'form' ? form : target };
    await click(target);
  }
  const commands = JSON.parse(vm.runInContext('JSON.stringify(commands)', context));
  assert.deepEqual(commands.map(item => item.payload), [
    { type: 'beginIrLearning', id: 'other-room' },
    { type: 'stepAcProtocol', id: 'other-room', direction: 1 },
    { type: 'testAcProtocol', id: 'other-room', model: 2 },
    { type: 'confirmAcProtocol', id: 'other-room', protocol: 'GREE', model: 2 },
    { type: 'learnLastIr', id: 'other-room', receivedAt: 2000 }
  ]);
  assert.equal(commands[3].savedFormId, 'ac-protocol-form-other-room');
  vm.runInContext('state.role = "student"', context);
  const target = { dataset: { action: 'begin-ir-learning', id: 'other-room' }, closest: () => target };
  await click(target);
  assert.equal(vm.runInContext('commands.length', context), 5);
});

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
