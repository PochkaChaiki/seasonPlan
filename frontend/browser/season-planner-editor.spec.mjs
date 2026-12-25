import { test, expect } from './browser-test.mjs';
import { actorId, planId, planPath } from './synthetic-api.mjs';

const windowPeriod = { start: '2027-03-01T09:00:00', end: '2027-03-05T18:00:00' };
const schedule = { seasonPeriod: windowPeriod, launchWindow: windowPeriod, completionWindow: windowPeriod };
const draft = { id: planId, createdBy: actorId, status: 'DRAFT', seasonType: 'SPRING',
  targetTerritories: ['Северный лес'], timeWindows: [windowPeriod], naturalPhenomenonParameters: { blooming: 'early' },
  targetClimateMetrics: { temperature: 12, humidity: 60, pollen_density: 1 }, approvalComment: 'Уточните даты.' };
const button = (page, name) => page.getByRole('button', { name, exact: true });

// Fulfill all API traffic locally. Each scenario owns its entire fixture state.
async function installEditorFixture(page) {
  const state = { draft, etag: '"original"', failRead: false, removed: false, calls: [], preview: null, deleteError: null };
  await page.route(url => url.origin === 'http://127.0.0.1:4175' && url.pathname.startsWith('/api/'), async route => {
    const request = route.request();
    const routePath = new URL(request.url()).pathname.slice(4);
    const method = request.method();
    const headers = request.headers();
    state.calls.push({ routePath, method, headers, body: request.postDataJSON() });
    const reply = (json, status = 200, extra = {}) => route.fulfill({ json, status, ...extra });
    if (routePath === '/auth/me') return reply({ id: actorId, displayName: 'Учебная фея', roles: ['FAIRY_PLANNER'] });
    if (routePath === '/auth/csrf') return reply({ token: 'editor-csrf', headerName: 'X-XSRF-TOKEN' });
    if (routePath === '/notifications') return reply([]);
    if (routePath === '/season-plans/search') return reply({ items: state.removed ? [] : [state.draft], hasMore: false });
    if (method === 'GET' && routePath === planPath) {
      if (state.failRead) return reply({}, 503);
      return reply(state.draft, 200, { headers: { ETag: state.etag } });
    }
    if (method === 'GET' && routePath === `${planPath}/material-history`) return reply([{ seasonPlanId: planId,
      stamp: { number: 1, reason: 'CREATE', capturedAt: '2027-01-01T00:00:00Z' }, material: { ...state.draft, schedule } }]);
    if (method === 'POST' && routePath === '/reference/calendar-preview' && headers['x-xsrf-token'] === 'editor-csrf') {
      const { body, status } = await state.preview;
      return reply(body, status);
    }
    if (method === 'DELETE' && routePath === planPath && headers['x-xsrf-token'] === 'editor-csrf') {
      if (headers['if-match'] !== state.etag) return reply({ code: 'PLAN_EDIT_TOKEN_STALE' }, 412);
      if (state.deleteError) return reply({ code: state.deleteError }, 409);
      state.removed = true;
      return route.fulfill({ status: 204, headers: { 'cache-control': 'no-store' } });
    }
    return reply({ message: 'Unexpected synthetic request' }, 404);
  });
  return state;
}

function answerConfirm(page, accept, message) {
  page.once('dialog', async dialog => {
    expect(dialog.type()).toBe('confirm');
    expect(dialog.message()).toMatch(message);
    if (accept) await dialog.accept();
    else await dialog.dismiss();
  });
}

test('reload cancels without reading and preserves invalid dates and rows on read failure', async ({ page }) => {
  const fixture = await installEditorFixture(page);
  await page.goto(`${planPath}/edit`);
  const start = page.getByRole('group', { name: 'Окно запуска', exact: true })
    .getByRole('group', { name: 'Начало', exact: true }).getByLabel('Дата', { exact: true });
  await expect(start).toHaveValue('01.03.2027');
  await start.fill('31.02.2027');
  await button(page, 'Добавить окно').click();
  await expect(button(page, 'Удалить черновик')).toBeDisabled();
  const calls = fixture.calls.length;
  answerConfirm(page, false, /несохранённые изменения/i);
  await button(page, 'Перечитать план').click();
  await expect(start).toHaveValue('31.02.2027');
  expect(fixture.calls).toHaveLength(calls);
  fixture.failRead = true;
  answerConfirm(page, true, /несохранённые изменения/i);
  await button(page, 'Перечитать план').click();
  await expect(page.getByText('Не удалось перечитать план. Правки остались в форме.')).toBeVisible();
  await expect(start).toHaveValue('31.02.2027');
  await expect(page.getByRole('group', { name: 'Окно 2', exact: true })).toBeVisible();
  fixture.failRead = false;
  answerConfirm(page, true, /несохранённые изменения/i);
  await button(page, 'Перечитать план').click();
  await expect(page.getByText('План перечитан. Несохранённые изменения отброшены.')).toBeVisible();
  await expect(start).toHaveValue('01.03.2027');
  await expect(page.getByRole('group', { name: 'Окно 2', exact: true })).toHaveCount(0);
  expect(fixture.calls.filter(call => call.method !== 'GET')).toEqual([]);
});

test('calendar preview distinguishes sources and unavailable results and drops an outdated response', async ({ page }) => {
  const fixture = await installEditorFixture(page);
  await page.goto(`${planPath}/edit`);
  const check = button(page, 'Проверить календарь');
  fixture.preview = { body: { source: 'MOCK', findings: [] }, status: 200 };
  await check.click();
  await expect(page.getByText('Источник: учебный календарь (имитация).')).toBeVisible();
  await expect(page.getByText('Календарных ограничений не найдено.')).toBeVisible();
  fixture.preview = { body: { source: 'PROVIDER', findings: ['synthetic-only-finding'] }, status: 200 };
  await check.click();
  await expect(page.getByText('Источник: поставщик Природного календаря.')).toBeVisible();
  await expect(page.getByText(/Календарь нашёл ограничения/)).toBeVisible();
  await expect(page.getByText('synthetic-only-finding')).toHaveCount(0);
  fixture.preview = { body: { code: 'REFERENCE_UNAVAILABLE', capability: 'calendar-freshness' }, status: 503 };
  await check.click();
  await expect(page.getByText(/Результат проверки недоступен/)).toBeVisible();
  const deferred = Promise.withResolvers();
  fixture.preview = deferred.promise;
  const requested = page.waitForRequest(request => request.url().endsWith('/reference/calendar-preview'));
  await check.click();
  await requested;
  await page.getByLabel('Целевые территории').fill('Новая долина');
  const responded = page.waitForResponse(response => response.url().endsWith('/reference/calendar-preview'));
  deferred.resolve({ body: { source: 'MOCK', findings: [] }, status: 200 });
  expect((await responded).ok()).toBe(true);
  await expect(check).toBeEnabled();
  await expect(page.getByText('Календарных ограничений не найдено.')).toHaveCount(0);
  expect(fixture.calls.filter(call => call.method !== 'GET')).toHaveLength(4);
  const firstPreview = fixture.calls.find(call => call.method === 'POST');
  expect(firstPreview.body).toEqual({ seasonType: draft.seasonType, targetTerritories: draft.targetTerritories,
    timeWindows: draft.timeWindows, naturalPhenomenonParameters: draft.naturalPhenomenonParameters,
    targetClimateMetrics: draft.targetClimateMetrics, schedule });
  expect(firstPreview.headers['if-match']).toBeUndefined();
});

test('returned draft deletion stays separate at a narrow viewport and refreshes the directory', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const fixture = await installEditorFixture(page);
  await page.goto('/');
  await page.getByRole('link', { name: 'Редактировать черновик', exact: true }).click();
  const remove = button(page, 'Удалить черновик');
  const danger = page.getByRole('region', { name: 'Удаление черновика' });
  await expect(danger.getByRole('button')).toBeVisible();
  await expect(remove).toHaveCSS('border-top-color', 'rgb(158, 63, 54)');
  const bounds = await danger.boundingBox();
  expect(bounds.x).toBeGreaterThanOrEqual(0);
  expect(bounds.x + bounds.width).toBeLessThanOrEqual(390);
  answerConfirm(page, false, /исчезнет из списка/);
  await remove.click();
  expect(fixture.calls.filter(call => call.method === 'DELETE')).toHaveLength(0);
  fixture.deleteError = 'PLAN_DELETE_POLLEN_PENDING';
  answerConfirm(page, true, /исчезнет из списка/);
  await remove.click();
  await expect(page.getByRole('alert')).toContainText('сверьте состояние запроса');
  fixture.deleteError = null;
  fixture.etag = '"changed"';
  answerConfirm(page, true, /исчезнет из списка/);
  await remove.click();
  await expect(page.getByRole('alert')).toContainText('Перечитайте план');
  await expect(remove).toBeDisabled();
  await button(page, 'Перечитать план').click();
  await expect(page.getByText('Загружена актуальная версия плана.')).toBeVisible();
  answerConfirm(page, true, /исчезнет из списка/);
  await remove.dblclick();
  await expect(page).toHaveURL('/');
  await expect(page.getByText('Планы не найдены.')).toBeVisible();
  const writes = fixture.calls.filter(call => call.method !== 'GET');
  expect(writes.map(call => [call.method, call.headers['if-match'], call.body])).toEqual([
    ['DELETE', '"original"', null], ['DELETE', '"original"', null], ['DELETE', '"changed"', null]
  ]);
  const directoryReads = fixture.calls.filter(call => call.routePath === '/season-plans/search');
  expect(directoryReads.length).toBeGreaterThanOrEqual(2);
  expect(fixture.calls.indexOf(directoryReads.at(-1))).toBeGreaterThan(fixture.calls.indexOf(writes.at(-1)));
});
