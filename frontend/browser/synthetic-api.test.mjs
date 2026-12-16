import { test } from 'node:test';
import assert from 'node:assert/strict';
import { installSyntheticApi, planPath, ritualHistorySessions } from './synthetic-api.mjs';

async function fixture(role, options) {
  let handler;
  const page = { unroute: async () => {}, route: async (matcher, callback) => {
    if (matcher(new URL(`http://127.0.0.1:4175/api${planPath}`))) handler = callback;
  } };
  const api = await installSyntheticApi(page, role, options);
  return { ...api, get: async (path, method = 'GET') => {
    let body;
    await handler({ request: () => ({ url: () => `http://127.0.0.1:4175/api${path}`, method: () => method, postDataJSON: () => null, headers: () => ({ 'x-xsrf-token': 'synthetic-csrf' }) }),
      fulfill: async response => { body = response.json; } });
    return body;
  } };
}

test('eligible launch has completed checklist, current funding, confirmed assignment and no critical incident', async () => {
  const api = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible', status: 'RITUAL_READY' });
  const plan = await api.get(planPath);
  assert.ok(plan.readinessChecklist.length > 0);
  assert.ok(plan.readinessChecklist.every(item => item.complete));
  const resources = await api.get(`${planPath}/pollen-resources`);
  assert.equal(resources.latest.id, resources.authoritativeConfirmed.id);
  assert.equal(resources.authoritativeConfirmed.status, 'CONFIRMED');
  assert.equal(resources.authoritativeConfirmed.materialRevision, plan.materialRevision);
  const [task] = (await api.get(`${planPath}/tasks/page`)).items;
  const [assignment] = await api.get(`/tasks/${task.id}/assignments`);
  assert.equal(task.status, 'READY');
  assert.equal(assignment.status, 'CONFIRMED');
  assert.equal(assignment.magicTaskId, task.id);
  assert.equal(Object.hasOwn(assignment, 'confirmedAt'), false);
  assert.equal(assignment.talent, task.requiredTalent);
  assert.equal((await api.get(`${planPath}/dashboard`)).hasCriticalIncident, false);
  assert.deepEqual(await api.get(`${planPath}/readiness`), { ready: true, errors: {} });
});

test('eligible report snapshot has complete sources; blocked variant retains the critical blocker', async () => {
  for (const prerequisites of ['eligible', 'blocked']) {
    const api = await fixture('CHIEF_GUARDIAN', { prerequisites, status: 'ACTIVE', reportStatus: 'DRAFT' });
    const report = await api.get(`${planPath}/reports/versions/1`);
    assert.ok(report.snapshot.tasks.length > 0);
    assert.ok(report.snapshot.tasks.every(task => task.completed));
    assert.deepEqual(report.snapshot.tasks.map(task => task.id), (await api.get(`${planPath}/tasks/page`)).items.map(task => task.id));
    assert.deepEqual(report.snapshot.metrics.map(metric => metric.definition), ['TEMPERATURE', 'HUMIDITY', 'POLLEN_DENSITY']);
    assert.equal(report.snapshot.rituals[0].result, 'SUCCESS');
    assert.ok(report.snapshot.pollen.reservationId);
    assert.deepEqual(report.blockers, prerequisites === 'blocked' ? ['critical-incidents'] : []);
    assert.equal((await api.get(`${planPath}/dashboard`)).hasCriticalIncident, prerequisites === 'blocked');
  }
});

test('pending reservation and participant proposal are not reported as launch-ready', async () => {
  for (const [role, options, blocker] of [
    ['POLLEN_GUARDIAN', { pendingReservation: true }, 'pollen-confirmed'],
    ['FAIRY_PARTICIPANT', {}, 'assignment:33333333-3333-4333-8333-333333333333']
  ]) {
    const api = await fixture(role, { prerequisites: 'eligible', ...options });
    const readiness = await api.get(`${planPath}/readiness`);
    assert.equal(readiness.ready, false);
    assert.deepEqual(readiness.errors[blocker], ['readiness requirement is not satisfied']);
  }
});

test('critical fixture reread reflects mutable control facts used by the preserved UR-03 test', async () => {
  const options = { critical: false };
  const api = await fixture('MAGIC_ANOMALY_CONTROLLER', options);
  assert.deepEqual((await api.get(`${planPath}/incidents/page`)).items, []);
  options.critical = true;
  assert.equal((await api.get(`${planPath}/incidents/page`)).items[0].severity, 'CRITICAL');
});


test('isolated role fixtures share only assignment confirmation and preserve other readiness blockers', async () => {
  const assignmentState = { confirmed: false };
  const coordinator = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible', assignmentState,
    sessionActorId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa' });
  const participant = await fixture('FAIRY_PARTICIPANT', { prerequisites: 'eligible', assignmentState });
  assert.notEqual((await coordinator.get('/auth/me')).id, (await participant.get('/auth/me')).id);
  const task = coordinator.fixtures.task;
  const path = `/tasks/${task.id}/assignments`;
  assert.equal((await coordinator.get(`${planPath}/readiness`)).ready, false);
  assert.deepEqual(Object.keys((await coordinator.get(`${planPath}/readiness`)).errors), [`assignment:${task.id}`]);
  const result = await participant.get(`${path}/77777777-7777-4777-8777-777777777777/confirm`, 'POST');
  assert.equal(result.status, 'CONFIRMED');
  assert.ok(result.confirmedAt);
  assert.equal(result.magicTaskId, task.id);
  assert.equal(Object.hasOwn(result, 'taskId'), false);
  assert.equal((await coordinator.get(path))[0].status, 'CONFIRMED');
  assert.equal(Object.hasOwn((await coordinator.get(path))[0], 'confirmedAt'), false);
  assert.equal((await coordinator.get(`${planPath}/readiness`)).ready, true);
  const blocked = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible', assignmentState, pendingReservation: true });
  assert.equal((await blocked.get(`${planPath}/readiness`)).ready, false);
  assert.equal(coordinator.writes.length, 0);
});

test('pollen snapshots and realistic inbox items follow all cumulative warning boundaries', async () => {
  for (const [actualGrams, keys] of [[79.999, []], [80, ['80']], [100, ['80', '100']], [100.001, ['80', '100', 'OVER_100']]]) {
    const api = await fixture('POLLEN_GUARDIAN', { prerequisites: 'eligible', pollenActualGrams: actualGrams });
    const usage = await api.get(`${planPath}/pollen-usage`);
    assert.equal(usage.actualGrams, actualGrams);
    assert.equal(usage.confirmedGrams, 100);
    const notices = await api.get('/notifications');
    assert.deepEqual(notices.map(item => item.eventType), keys.map(key => `POLLEN_${key}`));
    assert.ok(notices.every(item => item.eventId && item.seasonPlanId === api.fixtures.plan.id && item.occurredAt && item.message));
    assert.ok(notices.every(item => item.message === `Расход пыльцы: ${actualGrams} / 100 g`));
  }
});

test('SPRING fixtures cover both categories and confirmed roles before the isolated assignment is confirmed', async () => {
  const api = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible', assignmentState: { confirmed: false } });
  const tasks = (await api.get(`${planPath}/tasks/page`)).items;
  assert.deepEqual(new Set(tasks.map(task => task.category)), new Set(['WEATHER', 'POLLEN']));
  const assignments = (await Promise.all(tasks.map(task => api.get(`/tasks/${task.id}/assignments`)))).flat();
  assert.deepEqual(new Set(assignments.filter(item => item.status === 'CONFIRMED').map(item => item.role)), new Set(['RITUAL_LEAD', 'WEATHER_WEAVER']));
});

test('successful ritual sources contain the configured synthetic required event and confirmed participants', async () => {
  const api = await fixture('CHIEF_GUARDIAN', { prerequisites: 'eligible', reportStatus: 'DRAFT' });
  const sessions = await api.get(`${planPath}/ritual-sessions`);
  assert.deepEqual(sessions, api.fixtures.report.snapshot.rituals);
  assert.ok(sessions[0].events.some(event => event.type === 'LAUNCH_VALIDATED'));
  assert.deepEqual(new Set(sessions[0].participants.map(item => item.role)), new Set(['RITUAL_LEAD', 'WEATHER_WEAVER']));
});


test('synthetic task assignments never double-book a participant across overlapping tasks', async () => {
  const api = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible' });
  const tasks = (await api.get(`${planPath}/tasks/page`)).items;
  for (const task of tasks) {
    const assignments = await api.get(`/tasks/${task.id}/assignments`);
    for (const other of tasks.filter(item => item.id !== task.id)) {
      const others = await api.get(`/tasks/${other.id}/assignments`);
      if (task.timeWindow.start < other.timeWindow.end && other.timeWindow.start < task.timeWindow.end) {
        assert.ok(assignments.every(item => !others.some(candidate => candidate.fairyId === item.fairyId)));
      }
    }
  }
});

test('successful ritual participants equal all confirmed task participants, including the primary assignment', async () => {
  const api = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible' });
  const tasks = (await api.get(`${planPath}/tasks/page`)).items;
  const assignments = (await Promise.all(tasks.map(task => api.get(`/tasks/${task.id}/assignments`)))).flat();
  const expected = assignments.map(({ fairyId, role }) => ({ fairyId, role, confirmedAt: '2027-03-01T12:00:00Z' }));
  assert.deepEqual(api.fixtures.successfulRitual.participants, expected);
});

test('eligible report draft uses the current plan targets and stored measurement facts', async () => {
  const api = await fixture('CHIEF_GUARDIAN', { prerequisites: 'eligible', reportStatus: 'DRAFT' });
  const plan = await api.get(planPath);
  const report = await api.get(`${planPath}/reports/versions/1`);
  const measurements = (await api.get(`${planPath}/measurements/page`)).items;
  assert.deepEqual(plan.targetClimateMetrics, { temperature: 18, humidity: 60, pollen_density: 2 });
  assert.deepEqual(report.snapshot.targets, plan.targetClimateMetrics);
  assert.deepEqual(measurements.map(item => item.metric), report.snapshot.metrics);
  assert.equal(measurements.length, 3);
});

test('synthetic incident uses a supported MagicIncident type', async () => {
  const api = await fixture('CHIEF_GUARDIAN', { critical: true });
  const incident = (await api.get(`${planPath}/incidents/page`)).items[0];
  assert.ok(['RITUAL', 'POLLEN', 'CLIMATE', 'ASSIGNMENT', 'SECURITY'].includes(incident.type));
});


test('TC-05-6 history fixture preserves confirmed participants and ordered successful completion events', async () => {
  const api = await fixture('TALENT_COORDINATOR', { prerequisites: 'eligible' });
  const sessions = ritualHistorySessions(api.fixtures.successfulRitual);
  assert.deepEqual(sessions.map(item => item.result), ['FAILED', 'SUCCESS']);
  for (const session of sessions) {
    assert.deepEqual(session.participants, api.fixtures.successfulRitual.participants);
    assert.ok(session.participants.every(item => item.confirmedAt <= session.startedAt));
    assert.ok(session.events.every(event => event.occurredAt >= session.startedAt && event.occurredAt <= session.completedAt));
    assert.deepEqual(session.events.map(event => event.occurredAt), session.events.map(event => event.occurredAt).sort());
  }
  assert.deepEqual(sessions[1].events.map(event => event.type), ['PREPARED', 'LAUNCH_VALIDATED']);
});
