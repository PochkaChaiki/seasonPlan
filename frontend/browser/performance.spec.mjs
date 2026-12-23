// Runner smoke test only. The stand profile never installs synthetic API handlers.
import { createServer } from 'node:http';
import { once } from 'node:events';
import { setTimeout as delay } from 'node:timers/promises';
import { test, expect } from './browser-test.mjs';
import { actorId, installSyntheticApi, planId, planPath } from './synthetic-api.mjs';
import { formEditToken, installFormApi } from './form-api.mjs';
import { runAttempt } from './performance/journey.mjs';
import { withStandBrowser } from './performance/cli.mjs';

const control = {
  planId, title: 'Весна — Северный лес', status: 'Активен',
  tasks: [['Подготовить северную поляну', 'Готово'], ['Подготовить запас пыльцы', 'Готово']],
  incidents: [['Синтетический сбой контура', 'Открыт']],
  dashboard: ['Критический: Синтетический сбой контура', 'Подготовить северную поляну', 'Температура: 18 °C']
};

const apiPlan = `/api${planPath}`;
const otherId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';

async function installReadFixture(page, dependency = '', failure = false) {
  const { fixtures } = await installSyntheticApi(page, 'FAIRY_PLANNER');
  const observedAt = '2027-03-01T12:00:00Z';
  const dashboard = { season: fixtures.plan, hasCriticalIncident: true,
    activeIncidents: { hasMore: false, items: [{ id: '44444444-4444-4444-8444-444444444444', seasonPlanId: planId,
      type: 'RITUAL', severity: 'CRITICAL', status: 'OPEN', cause: control.incidents[0][0],
      consequences: 'Остановка подготовки', openedBy: actorId, openedAt: observedAt }] },
    overdueTasks: { hasMore: false, items: [fixtures.task] },
    latestMetrics: [{ metric: { id: '55555555-5555-4555-8555-555555555555', seasonPlanId: planId,
      definition: 'TEMPERATURE', unit: 'CELSIUS', value: 18, target: 18, tolerance: 2,
      source: 'synthetic', sourceEventId: 'smoke-temperature', observedAt }, assessment: null, evidence: null }] };
  await page.route(url => url.pathname === `${apiPlan}/dashboard`, route => route.fulfill({ json: dashboard }));
  const path = '/api/work-participants';
  const people = fixtures.supportingAssignments.map(({ fairyId }, i) => ({ id: fairyId, displayName: `Исполнитель ${i + 1}` }));
  await page.route(url => url.pathname.startsWith(path) || url.pathname === apiPlan, async route => {
    const requested = new URL(route.request().url()).pathname;
    const person = people.find(({ id }) => requested === `${path}/${id}`);
    if (requested === dependency && new URL(page.url()).pathname !== planPath) {
      if (failure) return route.fulfill({ status: 503, json: {} });
      await delay(3200);
    }
    if (requested === apiPlan) return route.fallback();
    // A delayed name must render. A failed detail read must fail even if the directory has that name.
    const directory = !failure && dependency.startsWith(`${path}/`) ? [] : people;
    return route.fulfill({ json: requested === path ? directory : person });
  });
  return dashboard;
}

// Model the real write contract: detail omits the schedule and version changes on edit.
async function installRotatingWriteFixture(page, historySchedule = material => material.schedule) {
  await installFormApi(page, 'FAIRY_PLANNER');
  let material;
  let number = 0;
  const tag = () => number === 1 ? formEditToken : `"${otherId}"`;
  const detail = () => {
    const fields = { ...material };
    delete fields.schedule;
    return { ...fields, id: planId, status: 'DRAFT', createdBy: actorId };
  };
  await page.route(url => [apiPlan, '/api/season-plans', `${apiPlan}/material-history`].includes(url.pathname), route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (request.method() === 'GET') {
      if (!number) return route.fallback();
      if (path.endsWith('/material-history')) return route.fulfill({ json: [{ seasonPlanId: planId,
        stamp: { number }, material: { ...material, schedule: historySchedule(material) } }] });
      return route.fulfill({ json: detail(), headers: { etag: tag() } });
    }
    if (request.method() === 'PATCH' && request.headers()['if-match'] !== tag()) return route.fulfill({ status: 412 });
    material = request.postDataJSON();
    number++;
    return route.fulfill({ json: detail(), headers: { etag: tag() } });
  });
}

test('TC-21-7 runner reaches each read endpoint in the actual React UI', async ({ page }) => {
  await installReadFixture(page);
  for (const id of ['card', 'tasks', 'incidents', 'dashboard', 'tasks-screen', 'incidents-screen']) {
    const result = await runAttempt(page, control, id, 'smoke');
    expect(result, id).toMatchObject({ outcome: 'PASS', objectId: planId });
    expect(result.ms).toBeGreaterThan(0);
    expect(result.requests.length).toBeGreaterThan(0);
  }
});

test('TC-21-7 runner observes create and edit separately, including independent rereads', async ({ page }) => {
  const api = await installFormApi(page, 'FAIRY_PLANNER');
  const created = await runAttempt(page, control, 'create', 'create-smoke');
  expect(created).toMatchObject({ objectId: planId, outcome: 'PASS', reread: true });
  expect(created.completedMs).toBeLessThanOrEqual(created.ms);
  const edited = await runAttempt(page, control, 'edit', 'edit-smoke', planId);
  // The existing synthetic server deliberately returns the same ETag after an edit.
  expect(edited).toMatchObject({ objectId: planId, outcome: 'FAIL', reread: true });
  expect(edited.reason).toContain('Stale version');
  expect(api.persisted).toHaveLength(2);
});

test('TC-21-7 Chrome connects directly to the stand but blocks redirects to another origin', async () => {
  let calls = 0;
  const blocked = createServer((_req, res) => { calls++; res.end(); }).listen(0, '127.0.0.1');
  await once(blocked, 'listening');
  const stand = createServer((req, res) => {
    if (req.url === '/redirect') res.writeHead(302, { Location: `http://127.0.0.1:${blocked.address().port}/` });
    res.end();
  }).listen(0, '127.0.0.1');
  await once(stand, 'listening');
  try {
    const origin = `http://127.0.0.1:${stand.address().port}`;
    await withStandBrowser(origin, true, async browser => {
      const page = await browser.newPage();
      expect((await page.goto(origin)).status()).toBe(200);
      await expect(page.goto(`${origin}/redirect`)).rejects.toThrow(/ERR_(PROXY_CONNECTION_FAILED|EMPTY_RESPONSE|CONNECTION_RESET)/);
      expect(calls).toBe(0);
    });
  } finally { stand.close(); blocked.close(); }
});

test('TC-21-7 detects an edit confirmation displayed before its write response', async ({ page }) => {
  await installFormApi(page, 'FAIRY_PLANNER');
  expect((await runAttempt(page, control, 'create', 'early-fixture')).outcome).toBe('PASS');
  await page.route(url => url.pathname === `/api/season-plans/${planId}`, async route => {
    if (route.request().method() === 'PATCH') {
      await page.evaluate(() => {
        const note = document.createElement('p');
        note.setAttribute('role', 'status');
        note.className = 'note';
        note.textContent = 'Черновик сохранён.';
        document.querySelector('.planning-form').append(note);
      });
    }
    await route.fallback();
  });
  const result = await runAttempt(page, control, 'edit', 'early-smoke', planId);
  expect(result).toMatchObject({ outcome: 'FAIL', reread: true, reason: 'UI confirmed before completed response' });
  expect(result.completedMs).toBeGreaterThan(result.ms);
});

test('TC-21-7 rejects a task status that only matches a substring', async ({ page }) => {
  await installSyntheticApi(page, 'FAIRY_PLANNER');
  const result = await runAttempt(page, { ...control,
    tasks: [[control.tasks[0][0], 'отово'], control.tasks[1]] }, 'tasks', 'wrong-status');
  expect(result).toMatchObject({ outcome: 'FAIL' });
  expect(result.ms).toBeGreaterThanOrEqual(10000);
  expect(result.requests.some(request => request.status === 200)).toBe(true);
});


for (const [label, row, dependency] of [
  ['participant directory', 'tasks-screen', '/api/work-participants'],
  ['participant details', 'tasks-screen', '/api/work-participants/synthetic-support-1'],
  ['task workspace plan', 'tasks-screen', apiPlan],
  ['incident workspace plan', 'incidents-screen', apiPlan]
]) {
  test(`TC-21-7 includes the delayed ${label} in screen timing`, async ({ page }) => {
    await installReadFixture(page, dependency);
    const result = await runAttempt(page, control, row, 'delayed');
    expect(result).toMatchObject({ outcome: 'PASS' });
    expect(result.ms).toBeGreaterThanOrEqual(3200);
  });

  test(`TC-21-7 does not hide a failed ${label} read`, async ({ page }) => {
    await installReadFixture(page, dependency, true);
    const result = await runAttempt(page, control, row, 'failed');
    expect(result).toMatchObject({ outcome: 'FAIL' });
    expect(result.requests).toContainEqual(expect.objectContaining({ path: dependency, status: 503 }));
  });
}

for (const row of ['card', 'tasks', 'incidents']) {
  test(`TC-21-7 rejects matching visible ${row} data for a different plan`, async ({ page }) => {
    const { fixtures } = await installSyntheticApi(page, 'FAIRY_PLANNER');
    const path = row === 'card' ? apiPlan : `${apiPlan}/${row}/page`;
    await page.route(url => url.pathname === path && !url.searchParams.has('severity'), route => {
      if (row === 'card') return route.fulfill({ json: { ...fixtures.plan, id: otherId } });
      const items = row === 'tasks' ? [fixtures.task, fixtures.pollenTask] : [{ id: otherId,
        cause: control.incidents[0][0], status: 'OPEN', type: 'RITUAL', openedAt: '2027-03-01T12:00:00Z' }];
      return route.fulfill({ json: { items: items.map(item => ({ ...item, seasonPlanId: otherId })), hasMore: false } });
    });
    if (row === 'card') await page.route(url => url.pathname === `/api/season-plans/${otherId}/dashboard`,
      route => route.fulfill({ json: { season: fixtures.plan } }));
    if (row === 'tasks') await page.route(url => url.pathname.startsWith('/api/work-participants/'),
      route => route.fulfill({ json: { displayName: 'Исполнитель' } }));
    const result = await runAttempt(page, control, row, 'wrong-plan');
    expect(result).toMatchObject({ outcome: 'FAIL', reason: 'Unexpected plan or list item identity' });
  });
}

for (const [collection, getItem] of [
  ['activeIncidents', dashboard => dashboard.activeIncidents.items[0]],
  ['overdueTasks', dashboard => dashboard.overdueTasks.items[0]],
  ['latestMetrics', dashboard => dashboard.latestMetrics[0].metric]
]) {
  for (const [label, changeIdentity] of [
    ['a different seasonPlanId', item => { item.seasonPlanId = otherId; }],
    ['a missing seasonPlanId', item => { delete item.seasonPlanId; }],
    ['a missing item id', item => { delete item.id; }]
  ]) {
    test(`TC-21-7 rejects matching visible dashboard ${collection} with ${label}`, async ({ page }) => {
      const dashboard = await installReadFixture(page);
      changeIdentity(getItem(dashboard));
      const result = await runAttempt(page, control, 'dashboard', 'wrong-dashboard-identity');
      expect(result).toMatchObject({ objectId: planId, outcome: 'FAIL', reason: 'Unexpected plan or list item identity' });
    });
  }
}

test('TC-21-7 accepts a rotating ETag and independently rereads the new material revision', async ({ page }) => {
  await installRotatingWriteFixture(page);
  expect(await runAttempt(page, control, 'create', 'rotating-create')).toMatchObject({ outcome: 'PASS', materialRevision: 1 });
  const edited = await runAttempt(page, control, 'edit', 'rotating-edit', planId);
  expect(edited).toMatchObject({ objectId: planId, outcome: 'PASS', reread: true, materialRevision: 2 });
  expect(edited.completedMs).toBeLessThanOrEqual(edited.ms);
});

test('TC-21-7 rejects a schedule lost from persisted material after create', async ({ page }) => {
  await installRotatingWriteFixture(page, () => null);
  expect(await runAttempt(page, control, 'create', 'lost-schedule')).toMatchObject({ outcome: 'FAIL', reread: true });
});

test('TC-21-7 rejects an unexpected submitted schedule even if material history agrees', async ({ page }) => {
  await installRotatingWriteFixture(page, material => ({ ...material.schedule,
    completionWindow: { ...material.schedule.completionWindow, end: '2027-05-31T17:00:00' } }));
  await runAttempt(page, control, 'create', 'seed-altered-schedule');
  const [submitted, edited] = await Promise.all([
    page.waitForRequest(request => request.method() === 'PATCH' && new URL(request.url()).pathname === apiPlan, { timeout: 10000 }),
    runAttempt(page, control, 'edit', 'altered-schedule', planId)
  ]);
  expect(submitted.postDataJSON().schedule.completionWindow.end).toBe('2027-05-31T17:00:00');
  expect(edited).toMatchObject({ outcome: 'FAIL', reread: true, reason: 'Submitted schedule did not match the expected schedule.' });
});
