import { test } from 'node:test';
import assert from 'node:assert/strict';
import { installFormApi } from './form-api.mjs';
import { planPath, taskId } from './synthetic-api.mjs';

async function fixture(options = {}) {
  const handlers = [];
  const page = { unroute: async () => {}, route: async (matcher, handler) => handlers.push({ matcher, handler }) };
  const api = await installFormApi(page, 'TALENT_COORDINATOR', options);
  async function request(path, method = 'GET', body) {
    const url = new URL(`http://127.0.0.1:4175/api${path}`);
    let result;
    for (const { matcher, handler } of [...handlers].reverse()) {
      if (typeof matcher !== 'function' || !matcher(url)) continue;
      let fallback = false;
      await handler({ request: () => ({ url: () => url.href, method: () => method,
        postDataJSON: () => body, postData: () => new URLSearchParams(body).toString(), headers: () => ({ 'x-xsrf-token': 'synthetic-csrf' }) }),
      fallback: async () => { fallback = true; }, fulfill: async response => { result = response; } });
      if (!fallback) break;
    }
    return result;
  }
  return { api, request };
}

test('synthetic identity uses captured credentials, rejects wrong passwords and follows 201/204 contracts', async () => {
  const { api, request } = await fixture();
  const user = { username: 'synthetic-new', displayName: 'Новая фея', roles: ['FAIRY_PLANNER'], password: 'synthetic-password-12' };
  assert.equal((await request('/admin/users', 'POST', user)).status, 201);
  assert.equal((await request('/auth/logout', 'POST')).status, 204);
  const count = api.persisted.length;
  assert.equal((await request('/auth/login', 'POST', { username: user.username, password: 'wrong-password' })).status, 401);
  assert.equal(api.persisted.length, count);
  assert.equal((await request('/auth/login', 'POST', { username: user.username, password: user.password })).status, 200);
  assert.equal((await request('/auth/me')).json.username, user.username);
  assert.equal((await request('/auth/me/credentials', 'PUT', { currentPassword: user.password, username: 'synthetic-renamed', newPassword: 'new-synthetic-password' })).status, 204);
  assert.equal((await request('/auth/me')).status, 401);
  assert.equal((await request('/auth/login', 'POST', { username: 'synthetic-renamed', password: user.password })).status, 401);
  assert.equal((await request('/auth/login', 'POST', { username: 'synthetic-renamed', password: 'new-synthetic-password' })).status, 200);
});

test('account listing and deactivation retain the account but reject further authentication', async () => {
  const { api, request } = await fixture();
  const credentials = { username: 'egor', displayName: 'Егор', password: 'synthetic-password-egor',
    roles: ['TALENT_COORDINATOR', 'POLLEN_GUARDIAN', 'FAIRY_PLANNER', 'CHIEF_GUARDIAN'] };
  const created = (await request('/admin/users', 'POST', credentials)).json;
  const summary = { id: created.id, username: credentials.username, displayName: 'Егор', roles: credentials.roles,
    administrator: false, enabled: true };
  assert.deepEqual((await request('/admin/users?limit=1&offset=0')).json, { items: [summary], hasMore: true });
  const command = `/admin/users/${created.id}/deactivate`;
  assert.equal((await request(command, 'POST', { confirmed: false })).status, 400);
  assert.equal(api.persisted.length, 1);
  assert.equal((await request(command, 'POST', { confirmed: true })).status, 204);
  assert.equal((await request(command, 'POST', { confirmed: true })).status, 204);
  assert.equal(api.persisted.length, 2);
  assert.deepEqual((await request('/admin/users?limit=1&offset=0')).json.items, [{ ...summary, enabled: false }]);
  assert.equal((await request('/auth/login', 'POST', { username: credentials.username, password: credentials.password })).status, 401);
  api.expireSession();
  assert.equal((await request('/admin/users')).status, 401);
  assert.equal((await request('/auth/me/credentials', 'PUT', {})).status, 401);
  assert.equal(api.persisted.length, 2);
});

test('form fixture separates rejected requests from persisted writes and retains prior task', async () => {
  const { api, request } = await fixture();
  const before = structuredClone((await request(`${planPath}/tasks/page`)).json);
  api.rejectNext('/tasks/' + taskId, 'timeWindow', 'Начало должно быть раньше окончания.');
  const rejected = await request('/tasks/' + taskId, 'PATCH', { title: 'Не сохранять' });
  assert.equal(rejected.status, 400);
  assert.equal(api.attempts.length, 1);
  assert.equal(api.persisted.length, 0);
  assert.deepEqual((await request(`${planPath}/tasks/page`)).json, before);
});

test('form fixture persists captured task data independently and serves subsequent reads', async () => {
  const { api, request } = await fixture();
  const body = { title: 'Контрольная задача', description: 'Описание', category: 'WEATHER',
    requiredTalent: 'GROWTH', status: 'READY', timeWindow: { start: '2027-03-01T12:00:00Z', end: '2027-03-02T12:00:00Z' } };
  const response = await request('/tasks/' + taskId, 'PATCH', body);
  assert.equal(response.status, 200);
  body.title = 'Не менять сохранённое';
  const task = (await request(`${planPath}/tasks/page`)).json.items[0];
  assert.equal(task.title, 'Контрольная задача');
  assert.deepEqual(task, { ...api.persisted[0].body, id: taskId, seasonPlanId: api.fixtures.plan.id });
  assert.equal(api.attempts.length, 1);
});

test('form fixture measurement imports retain every observation and expose evidence from captured data', async () => {
  const { api, request } = await fixture({ planStatus: 'ACTIVE' });
  const observation = { territory: 'Северный лес', source: 'synthetic-source', eventId: 'form-import-1',
    sourceVersion: 'v2', metric: 'temperature', unit: 'CELSIUS', value: 19.25, observedAt: '2027-03-02T12:00:00Z' };
  await request(`${planPath}/measurement-imports`, 'POST', { observations: [observation] });
  const item = (await request(`${planPath}/measurements/page`)).json.items[0];
  assert.deepEqual(item.evidence.observation, observation);
  assert.equal(item.metric.value, observation.value);
  assert.equal(item.metric.sourceEventId, observation.eventId);
  const plan = (await request(planPath)).json;
  assert.equal(plan.status, 'ACTIVE');
  assert.ok(plan.targetTerritories.includes(observation.territory));
  assert.equal(item.metric.target, plan.targetClimateMetrics[observation.metric]);
  assert.equal((await request(`${planPath}/ritual-sessions`)).json[0].result, 'SUCCESS');
  assert.equal(api.persisted.length, 1);
});

test('review fixture saves comment and full approval condition data on plan reread', async () => {
  const { request } = await fixture({ planStatus: 'VERIFIED' });
  const body = { comment: 'Синтетическое решение', conditions: [{ key: 'contour', displayText: 'Контур', evidenceRequirement: 'Акт', ownerRole: 'TALENT_COORDINATOR' }] };
  await request(`${planPath}/approve`, 'POST', body);
  const plan = (await request(planPath)).json;
  assert.equal(plan.status, 'APPROVED');
  assert.equal(plan.approvalComment, body.comment);
  assert.deepEqual(plan.approvalConditions.map(({ key, displayText, evidenceRequirement, ownerRole }) => ({ key, displayText, evidenceRequirement, ownerRole })), body.conditions);
});

test('report fixture persists generated and presentation titles with immutable captured source snapshots', async () => {
  const { request } = await fixture({ planStatus: 'ACTIVE' });
  const first = (await request(`${planPath}/reports`, 'POST', { title: 'Исходный снимок' })).json;
  const second = (await request(`${planPath}/reports/presentation`, 'POST', { sourceReportId: first.id, title: 'Новое представление' })).json;
  assert.equal(second.version, 2);
  assert.equal(second.title, 'Новое представление');
  assert.deepEqual(second.snapshot, first.snapshot);
  assert.equal((await request(`${planPath}/reports/versions/1`)).json.title, first.title);
  assert.equal((await request(`${planPath}/reports/versions/2/kpis`)).status, 503);
});

test('ritual fixture appends captured protocol values and rereads failure without inventing activation', async () => {
  const { request } = await fixture({ planStatus: 'RITUAL_READY', activeRitual: true });
  const session = (await request(`${planPath}/ritual-sessions`)).json[0];
  const event = { type: 'PREPARED', payload: 'Синтетический контур' };
  await request(`/ritual-sessions/${session.id}/events`, 'POST', event);
  await request(`/ritual-sessions/${session.id}/finish`, 'POST', { failureCode: 'CONTOUR_UNSTABLE', failureMessage: 'Контур нестабилен' });
  const saved = (await request(`${planPath}/ritual-sessions`)).json[0];
  assert.equal(saved.events[0].payload, event.payload);
  assert.equal(saved.result, 'FAILED');
  assert.equal(saved.failureCode, 'CONTOUR_UNSTABLE');
  assert.equal((await request(planPath)).json.status, 'RITUAL_READY');
});

test('pollen fixture rereads captured requested/confirmed amounts and consumption from the resource contract', async () => {
  const { request } = await fixture({ planStatus: 'ACTIVE' });
  const reservation = (await request(`${planPath}/pollen-reservations`, 'POST', { requestId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', requestedAmount: 120 })).json;
  assert.equal(reservation.requestedAmount, 120);
  await request(`/pollen-reservations/${reservation.id}/confirm`, 'POST', { confirmedAmount: 110, comment: 'Согласовано' });
  const resources = (await request(`${planPath}/pollen-resources`)).json;
  assert.equal(resources.authoritativeConfirmed.confirmedAmount, 110);
  const usage = (await request(`${planPath}/pollen-consumption`, 'POST', { eventId: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', grams: 12.5 })).json;
  assert.equal(usage.actualGrams, 12.5);
  assert.deepEqual((await request(`${planPath}/pollen-usage`)).json, usage);
});

test('execution and condition evidence fixtures use real receipt contracts, not invented UI reads', async () => {
  const { request } = await fixture({ execution: true, conditionEvidence: true });
  const execution = { operationId: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', kind: 'RESULT', result: 'Контур подготовлен' };
  const recorded = (await request(`/tasks/${taskId}/execution`, 'POST', execution)).json;
  assert.deepEqual(recorded.request, { ...execution, taskId });
  assert.equal(recorded.participants[0].status, 'CONFIRMED');
  const condition = { materialRevision: 1, evidenceReference: 'synthetic-evidence:contour' };
  const receipt = (await request(`${planPath}/approval-conditions/synthetic-contour/evidence`, 'POST', condition)).json;
  assert.equal(receipt.conditionKey, 'synthetic-contour');
  assert.equal(receipt.evidenceReference, condition.evidenceReference);
  assert.ok(receipt.approvalId);
  assert.equal(receipt.policyVersion, 'synthetic-v1');
});

test('form responses match published controller DTOs rather than internal facts', async () => {
  const { request } = await fixture();
  const plan = (await request(planPath)).json;
  assert.equal(Object.hasOwn(plan, 'materialRevision'), false);
  const assignment = (await request(`/tasks/${taskId}/assignments`, 'POST', { fairyId: 'synthetic-growth-participant', role: 'RITUAL_LEAD', talent: 'GROWTH', status: 'PROPOSED' })).json;
  assert.equal(assignment.magicTaskId, taskId);
  assert.equal(Object.hasOwn(assignment, 'taskId'), false);
  assert.equal(Object.hasOwn(assignment, 'confirmedAt'), false);
  const reservation = (await request(`${planPath}/pollen-reservations`, 'POST', { requestId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', requestedAmount: 120 })).json;
  assert.equal(Object.hasOwn(reservation, 'materialRevision'), false);
  assert.equal(Object.hasOwn(reservation, 'unresolvedOperation'), false);
  const user = (await request('/admin/users', 'POST', { username: 'synthetic-dto-user', displayName: 'Фея', password: 'synthetic-password', roles: ['FAIRY_PLANNER'] })).json;
  assert.equal(user.enabled, true);
  assert.equal(Object.hasOwn(user, 'administrator'), false);
});

test('form writes reject incorrect method/path pairs without recording success', async () => {
  const { api, request } = await fixture();
  for (const [path, method] of [[`${planPath}/tasks`, 'PUT'], [`/tasks/${taskId}`, 'POST'], [`${planPath}/response-commands`, 'DELETE'], ['/auth/me/credentials', 'POST']]) {
    await assert.rejects(request(path, method, {}), /Unexpected synthetic write/);
  }
  assert.deepEqual(api.persisted, []);
  assert.deepEqual(api.attempts, []);
});

test('task creation and incident registration allocate new IDs and retain previous records', async () => {
  const { request } = await fixture();
  for (const [read, write, body] of [
    [`${planPath}/tasks/page`, `${planPath}/tasks`, { title: 'New task', category: 'WEATHER' }],
    [`${planPath}/incidents/page`, `${planPath}/response-commands`, { kind: 'REGISTER', type: 'CLIMATE', cause: 'New cause', consequences: 'Consequences' }]
  ]) {
    const before = (await request(read)).json.items;
    const response = (await request(write, 'POST', body)).json;
    const created = response.incident ?? response;
    assert.ok(!before.some(item => item.id === created.id));
    assert.deepEqual((await request(read)).json.items, [...before, created]);
    if (write.endsWith('/tasks')) assert.deepEqual((await request(`/tasks/${created.id}/assignments`)).json, []);
  }
});

test('measurement assessments use independently expected normalized deviations', async () => {
  const { request } = await fixture();
  for (const value of [19.75, 17.125]) await request(`${planPath}/measurements`, 'POST', { metric: 'temperature', unit: 'CELSIUS', value });
  assert.deepEqual((await request(`${planPath}/measurements/page`)).json.items.map(item => item.assessment), [
    { score: 0.875, deviating: false, critical: false }, { score: 0.4375, deviating: false, critical: false }
  ]);
});

test('active ritual form prerequisites have both SPRING categories and confirmed required roles', async () => {
  const { request } = await fixture({ activeRitual: true });
  const tasks = (await request(`${planPath}/tasks/page`)).json.items;
  assert.deepEqual(new Set(tasks.map(task => task.category)), new Set(['WEATHER', 'POLLEN']));
  const assignments = (await Promise.all(tasks.map(task => request(`/tasks/${task.id}/assignments`)))).flatMap(response => response.json);
  assert.deepEqual(new Set(assignments.filter(item => item.status === 'CONFIRMED').map(item => item.role)), new Set(['RITUAL_LEAD', 'WEATHER_WEAVER']));
});


test('form setup has no overlapping assignments and ritual participants match confirmed assignments', async () => {
  for (const options of [{ activeRitual: true }, { planStatus: 'ACTIVE' }, { execution: true }]) {
    const { request } = await fixture(options);
    const tasks = (await request(`${planPath}/tasks/page`)).json.items;
    const assignments = (await Promise.all(tasks.map(task => request(`/tasks/${task.id}/assignments`)))).flatMap(response => response.json);
    for (const assignment of assignments) {
      const task = tasks.find(item => item.id === assignment.magicTaskId);
      for (const other of assignments.filter(item => item.fairyId === assignment.fairyId && item.magicTaskId !== assignment.magicTaskId)) {
        const otherTask = tasks.find(item => item.id === other.magicTaskId);
        assert.ok(task.timeWindow.end <= otherTask.timeWindow.start || otherTask.timeWindow.end <= task.timeWindow.start);
      }
    }
    const directory = (await request('/work-participants')).json;
    assert.ok(assignments.every(item => directory.some(participant => participant.id === item.fairyId)));
    const sessions = (await request(`${planPath}/ritual-sessions`)).json;
    if (sessions.length) assert.deepEqual(sessions[0].participants,
      assignments.map(({ fairyId, role }) => ({ fairyId, role, confirmedAt: '2027-03-01T12:00:00Z' })));
  }
});

test('report presentation rejects unknown sources without creating a report', async () => {
  const { api, request } = await fixture({ planStatus: 'ACTIVE' });
  const response = await request(`${planPath}/reports/presentation`, 'POST', { sourceReportId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', title: 'Unknown source' });
  assert.equal(response.status, 404);
  assert.deepEqual((await request(`${planPath}/reports/page`)).json.items, []);
  assert.deepEqual(api.persisted, []);
});

test('pollen amendment requires confirmed agreement and creates a new pending replacement', async () => {
  const { api, request } = await fixture();
  const before = structuredClone((await request(`${planPath}/pollen-resources`)).json.latest);
  const body = { operationId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', requestedAmount: 125.25, reason: 'Synthetic amendment' };
  const response = await request(`${planPath}/pollen-reservations/${before.id}/amend`, 'POST', body);
  assert.equal(response.status, 200);
  const replacement = response.json.reservation;
  assert.notEqual(replacement.id, before.id);
  assert.equal(replacement.status, 'PENDING');
  assert.equal(replacement.confirmedAmount, null);
  assert.equal(replacement.comment, null);
  assert.equal(replacement.requestedAmount, body.requestedAmount);
  assert.equal(response.json.operation.reservationId, replacement.id);
  const resources = (await request(`${planPath}/pollen-resources`)).json;
  assert.deepEqual(resources.latest, replacement);
  assert.deepEqual(resources.authoritativeConfirmed, before);
  assert.equal(api.persisted.length, 1);
  const pending = await fixture({ pendingReservation: true });
  const rejected = await pending.request(`${planPath}/pollen-reservations/${before.id}/amend`, 'POST', body);
  assert.equal(rejected.status, 403);
  assert.deepEqual(pending.api.persisted, []);
});


test('form report snapshots use current target and measurement facts, including non-temperature targets', async () => {
  const { request } = await fixture({ planStatus: 'ACTIVE' });
  const observation = { territory: 'Северный лес', source: 'synthetic-humidity', eventId: 'humidity-report-1',
    sourceVersion: 'v1', metric: 'humidity', unit: 'PERCENT', value: 60, observedAt: '2027-03-02T12:00:00Z' };
  await request(`${planPath}/measurements`, 'POST', observation);
  const plan = (await request(planPath)).json;
  const measurements = (await request(`${planPath}/measurements/page`)).json.items;
  assert.equal(measurements[0].metric.target, plan.targetClimateMetrics.humidity);
  const report = (await request(`${planPath}/reports`, 'POST', { title: 'Current measurement facts' })).json;
  assert.deepEqual(report.snapshot.targets, plan.targetClimateMetrics);
  assert.deepEqual(report.snapshot.metrics, measurements.map(item => item.metric));
});
