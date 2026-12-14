import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';
import * as demo from '../demo.js';

test('web shows separate environment identity and bounds without injecting names into markup', async () => {
  const source = (await readFile(new URL('../app.js', import.meta.url), 'utf8'))
    .replace(/^import[\s\S]*?from '\.\/demo\.js';\s*/, '')
    .replace(/\nboot\(\);\s*$/, '');
  const elements = new Map();
  const context = vm.createContext({
    ...demo, sessionStorage: { getItem: () => 'key', removeItem() {} },
    document: {
      querySelector(selector) {
        if (!elements.has(selector)) elements.set(selector, { innerHTML: '', hidden: true, addEventListener() {} });
        return elements.get(selector);
      },
      addEventListener() {}
    },
    location: { hash: '#testes' },
    window: { addEventListener() {} },
    setInterval() {}
  });
  vm.runInContext(source, context);
  const result = vm.runInContext(`
    backend = 'android'; state.role = 'admin'; state.mode = 'esp'; state.selectedDeviceId = 'lab-01';
    state.doorAccessLogs = [{ id: 'access-1', deviceId: 'lab-01', time: 123_456,
      actorName: 'Professora', actorRole: 'professor', action: 'open', method: 'electric',
      status: 'completed', detail: '<script>unsafe()</script>' }];
    state.devices = [{ id: 'lab-01', name: '<script>alert(1)</script>', icon: 'lab', online: true,
      doorType: 'electric', guardName: 'Vigia', guardPhone: '+5511999999999',
      doorState: 'open', doorStateAt: 123_456,
      isTestPoint: false,
      limits: { temperatureMin: 19, temperatureMax: 24, humidityMin: 35, humidityMax: 65, voltageMin: 205, voltageMax: 235 } },
      { id: 'sala-02', name: 'Sala 02', icon: 'classroom', online: false,
      isTestPoint: false,
      limits: { temperatureMin: 18, temperatureMax: 30, humidityMin: 30, humidityMax: 70, voltageMin: 198, voltageMax: 242 } },
      { id: 'sala-01', name: 'Ponto de testes', icon: 'lab', online: false,
      isTestPoint: true,
      limits: { temperatureMin: 18, temperatureMax: 26, humidityMin: 30, humidityMax: 70, voltageMin: 198, voltageMax: 242 } }];
    ({ overview: overview(), environments: environmentsPage() });`, context);
  const roleViews = vm.runInContext(`
    state.selectedDeviceId = 'lab-01';
    state.relayControl = { irAvailable: true, acTemperature: 25 };
    state.acSchedules = [{ id: 'friday', deviceId: 'lab-01', days: [5], start: '16:00', end: '18:00' }];
    state.role = 'student';
    const student = roomOverview(state.devices[0]);
    const studentEnvironments = environmentsPage();
    const restrictedPage = currentPage();
    location.hash = '#ambientes';
    const studentEnvironmentPage = currentPage();
    location.hash = '#testes';
    state.role = 'professor';
    const professor = roomOverview(state.devices[0]);
    const professorRestrictedPage = currentPage();
    const professorClosed = roomOverview({ ...state.devices[0], doorState: 'closed' });
    const professorNonElectricClose = roomOverview({ ...state.devices[0], doorType: 'other' });
    state.role = 'staff';
    const staff = roomOverview(state.devices[0]);
    const staffRestrictedPage = currentPage();
    ({ student, studentEnvironments, restrictedPage, studentEnvironmentPage, professor, professorClosed,
      professorNonElectricClose, staff, professorRestrictedPage, staffRestrictedPage });`, context);
  assert.match(result.overview, /&lt;script&gt;alert\(1\)&lt;\/script&gt;/);
  assert.doesNotMatch(result.overview, /<script>alert\(1\)<\/script>/);
  assert.match(result.overview, /19,0–24,0 °C/);
  assert.match(result.environments, /205,0–235,0 V/);
  assert.match(result.environments, /Sala 02/);
  assert.match(result.environments, /responsável: Vigia/);
  assert.match(result.environments, /WhatsApp \+5511999999999/);
  assert.match(result.environments, /Log de acesso \(1\)/);
  assert.match(result.environments, /Professora \(professor\)/);
  assert.match(result.environments, /&lt;script&gt;unsafe\(\)&lt;\/script&gt;/);
  assert.doesNotMatch(result.environments, /<script>unsafe\(\)<\/script>/);
  assert.match(result.environments, /Último estado: aberta/);
  assert.match(result.environments, /data-action="edit-environment"/);
  assert.match(result.environments, /PONTO DE TESTES PROTEGIDO/);
  assert.match(result.environments, /data-action="remove-environment" data-id="lab-01"/);
  assert.match(roleViews.student, /Ar-condicionado COOLIX/);
  assert.doesNotMatch(roleViews.student, /data-action="open-door"|data-action="close-door"|Agendamento semanal/);
  assert.equal(roleViews.restrictedPage, 'inicio');
  assert.equal(roleViews.studentEnvironmentPage, 'inicio');
  assert.equal(roleViews.professorRestrictedPage, 'inicio');
  assert.equal(roleViews.staffRestrictedPage, 'inicio');
  assert.doesNotMatch(roleViews.studentEnvironments, /data-action="edit-environment"|data-action="add-environment"/);
  assert.doesNotMatch(roleViews.studentEnvironments, /\+5511999999999/);
  assert.doesNotMatch(roleViews.student, /Log de acesso|Acesso à sala|Porta elétrica/);
  assert.doesNotMatch(roleViews.studentEnvironments, /Porta elétrica|responsável: Vigia|Último estado/);
  assert.match(roleViews.professor, /Acesso à sala/);
  assert.match(roleViews.professor, /Agendamento semanal/);
  assert.doesNotMatch(roleViews.professor, /data-action="close-door"/);
  assert.match(roleViews.professor, /O staff registra o fechamento/);
  assert.match(roleViews.professorClosed, /data-action="open-door"/);
  assert.match(roleViews.professorNonElectricClose, /data-action="close-door"/);
  assert.match(roleViews.professorNonElectricClose, /Solicitar fechamento via WhatsApp/);
  assert.match(roleViews.staff, /Acesso à sala/);
  assert.match(roleViews.staff, /data-action="close-door"/);
  assert.match(roleViews.staff, /Log de acesso \(1\)/);
  assert.doesNotMatch(roleViews.professor, /Log de acesso/);
  assert.doesNotMatch(roleViews.staff, /Agendamento semanal/);
});
