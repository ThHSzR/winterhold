import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';
import * as demo from '../demo.js';

test('web conecta com sessão e retoma o APK após indisponibilidade sem usar dados da prévia', async () => {
  const source = (await readFile(new URL('../app.js', import.meta.url), 'utf8'))
    .replace(/^import[\s\S]*?from '\.\/demo\.js';\s*/, '');
  const elements = new Map();
  const requests = [];
  const timers = [];
  let available = true;
  const snapshot = { ...demo.createDemoState(), running: false };
  const context = vm.createContext({
    ...demo, AbortSignal, console, sessionStorage: { getItem: () => 'test-key', setItem() {}, removeItem() {} },
    document: {
      querySelector(selector) {
        if (!elements.has(selector)) elements.set(selector, { hidden: true, innerHTML: '', textContent: '', addEventListener() {} });
        return elements.get(selector);
      },
      addEventListener() {}
    },
    window: { addEventListener() {} }, location: { protocol: 'http:', hostname: 'localhost' },
    setInterval(callback) { timers.push(callback); },
    fetch: async (path, options) => {
      requests.push({ path, options });
      if (!available) throw new Error('offline');
      return { ok: true, json: async () => path === '/healthz' ? { mode: 'android-demo' } : snapshot };
    }
  });
  // Exercise connection logic without the unrelated navigation/chart rendering.
  vm.runInContext(source + '\nrender = () => {};', context);
  const settle = () => new Promise(resolve => setImmediate(resolve));
  await settle();
  assert.equal(vm.runInContext('backend', context), 'android');
  assert.equal(vm.runInContext('state.running', context), false);
  assert.ok(requests.some(r => r.path === '/api/v1/state'));
  vm.runInContext(`state.mode = 'esp'; state.relayControl = { deviceId: state.selectedDeviceId, state: 'LOW', available: true, presence: true, ir: {protocol:'NEC', bits:32, code:'<unsafe>', repeat:false} };`, context);
  const html = vm.runInContext('overview()', context);
  assert.match(html, /data-action="toggle-relay"/);
  assert.match(html, /Definir saída HIGH/);
  assert.match(html, /&lt;unsafe&gt;/);
  vm.runInContext("state.mode = 'demo'", context);
  assert.doesNotMatch(vm.runInContext('overview()', context), /data-action="toggle-relay"/);
  assert.ok(requests.filter(r => r.path === '/api/v1/state').every(r => r.options.credentials === 'same-origin' && !r.options.headers?.['X-Winterhold-Key']));

  available = false;
  timers[0]();
  await settle();
  assert.equal(vm.runInContext('backend', context), 'error');
  assert.equal(elements.get('#connection-banner').hidden, false);
  assert.equal(await vm.runInContext('sendAction({type:"running",value:true}, () => { throw new Error("fallback") })', context), false);

  available = true;
  timers[0]();
  await settle();
  assert.equal(vm.runInContext('backend', context), 'android');
  assert.equal(elements.get('#connection-banner').hidden, true);
  assert.equal(vm.runInContext('state.running', context), false);
});
