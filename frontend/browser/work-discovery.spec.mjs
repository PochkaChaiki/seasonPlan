import { test, expect } from './browser-test.mjs';

const member = { id: '11111111-1111-4111-8111-111111111111', displayName: 'Фея ветра', talents: ['WIND', 'Ветер', 'LEGACY_X'],
  availability: [{ start: '2027-03-02T09:00:00.123456', end: '2027-03-02T12:00:00' }] };
const taskId = '22222222-2222-4222-8222-222222222222';
const assignmentId = '33333333-3333-4333-8333-333333333333';
const task = { id: taskId, title: 'Проверить ветер', requiredTalent: 'WIND', category: 'WEATHER', seasonType: 'SPRING',
  seasonStatus: 'ACTIVE', status: 'BLOCKED', timeWindow: member.availability[0] };
const result = items => ({ items, hasMore: false });

async function install(page, roles, handler) {
  const requests = [];
  await page.route(url => url.origin !== 'http://127.0.0.1:4175', route => route.abort('blockedbyclient'));
  await page.route(url => url.origin === 'http://127.0.0.1:4175' && url.pathname.startsWith('/api/'), async route => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.slice(4);
    const method = request.method();
    const body = request.postDataJSON();
    const headers = request.headers();
    const reply = (json, status = 200, etag) => route.fulfill({ json, status, headers: etag ? { ETag: etag } : {} });
    if (path === '/auth/csrf') return reply({ token: 'fixture-csrf', headerName: 'X-XSRF-TOKEN' });
    if (path === '/auth/me') return reply({ id: 'fixture-account', roles, displayName: 'Синтетическая фея' });
    if (path === '/notifications') return reply([]);
    if (path === '/season-plans/search') return reply(result([]));
    requests.push({ path, method, body, query: Object.fromEntries(url.searchParams), csrf: headers['x-xsrf-token'], version: headers['if-match'] });
    return handler({ path, method, body, url, reply }) ?? reply({}, 404);
  });
  return requests;
}

test('participant home shortcuts and scoped confirmation fit a narrow viewport', async ({ page }) => {
  let confirmed = false;
  const requests = await install(page, ['FAIRY_PARTICIPANT', 'TALENT_COORDINATOR'], ({ path, url, reply }) => {
    if (path === '/me/tasks/open') return reply(result(url.searchParams.get('scope') === 'FREE'
      ? [{ ...task, title: 'ДлиннаяЗадача'.repeat(12), assignments: [] }]
      : [{ ...task, assignments: [{ id: assignmentId, role: 'WEATHER_WEAVER', status: confirmed ? 'CONFIRMED' : 'PROPOSED' }] }]));
    if (path === `/tasks/${taskId}/assignments/${assignmentId}/confirm`) { confirmed = true; return reply({ status: 'CONFIRMED' }); }
  });
  await page.setViewportSize({ width: 360, height: 800 });
  await page.goto('/');
  await expect(page.getByRole('link', { name: 'Мои таланты' })).toBeVisible();
  await page.getByRole('link', { name: 'Свободные задачи' }).click();
  await expect(page.getByRole('heading', { name: /ДлиннаяЗадача/ })).toBeVisible();
  await expect(page.getByText('Заблокировано')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Подтвердить моё участие' })).toHaveCount(0);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  await page.getByRole('link', { name: 'Мои задачи' }).click();
  await expect(page.getByText('Весна · Активен')).toBeVisible();
  await page.getByRole('button', { name: 'Подтвердить моё участие' }).click();
  await expect(page.getByText('Участие подтверждено')).toBeVisible();
  await expect(page.getByText(/Мастер погоды · Подтверждено/)).toBeVisible();
  const read = scope => ({ path: '/me/tasks/open', method: 'GET', body: null,
    query: { scope, limit: '50', offset: '0' }, csrf: undefined, version: undefined });
  // The development server replays each route's mount effects in StrictMode.
  expect(requests).toEqual([
    read('FREE'), read('FREE'), read('OWN'), read('OWN'),
    { path: `/tasks/${taskId}/assignments/${assignmentId}/confirm`, method: 'POST', body: null,
      query: {}, csrf: 'fixture-csrf', version: undefined },
    read('OWN')
  ]);
});

test('personal talent conflict retains exact custom and legacy values for explicit retry', async ({ page }) => {
  let version = '"one"';
  const requests = await install(page, ['FAIRY_PARTICIPANT'], ({ path, method, body, reply }) => {
    if (path === '/me/work-participant' && method === 'GET') return reply(member, 200, version);
    if (path === '/me/work-participant/talents' && method === 'PUT') {
      // A competing edit advances the version at the first save, not on profile reads.
      if (version === '"one"') { version = '"two"'; return reply({ code: 'PARTICIPANT_EDIT_TOKEN_STALE' }, 412); }
      return reply({ ...member, ...body }, 200, '"three"');
    }
  });
  await page.goto('/');
  await page.getByRole('link', { name: 'Мои таланты' }).click();
  await page.getByLabel('Добавить талант').selectOption({ label: 'Свой вариант' });
  await page.getByLabel('Свой талант').fill('Лёд, туман');
  await page.getByRole('button', { name: 'Добавить свой талант' }).click();
  await page.getByRole('button', { name: 'Сохранить таланты' }).click();
  await expect(page.getByRole('alert')).toContainText('Ваши правки сохранятся');
  await expect(page.getByRole('button', { name: 'Удалить талант: Лёд, туман (свой)' })).toBeVisible();
  await page.getByRole('button', { name: 'Загрузить актуальные данные' }).click();
  await expect(page.getByText('Проверьте изменения перед сохранением')).toBeVisible();
  await page.getByRole('button', { name: 'Сохранить таланты' }).click();
  await expect(page.getByRole('status')).toContainText('Таланты сохранены');
  await expect(page.locator('main')).not.toContainText('LEGACY_X');
  expect(requests.filter(request => request.method === 'PUT').map(({ version, body, csrf }) => ({ version, body, csrf })))
    .toEqual(['"one"', '"two"'].map(version => ({ version, body: { talents: [...member.talents, 'Лёд, туман'] }, csrf: 'fixture-csrf' })));
});

test('coordinator opens the directory and corrects profile facts without opening a season', async ({ page }) => {
  const requests = await install(page, ['TALENT_COORDINATOR'], ({ path, method, body, reply }) => {
    if (path === '/work-participants/profiles/page') {
      const { id, displayName, talents } = member;
      return reply([{ id, displayName, talents }]);
    }
    if (path === '/work-participants') return reply([{ ...member, id: 'legacy-id', displayName: 'Архивная фея' }, member]);
    if (path === `/work-participants/${member.id}/profile`) return method === 'GET'
      ? reply(member, 200, '"one"') : reply({ ...member, ...body }, 200, '"two"');
  });
  await page.goto('/');
  await page.getByRole('link', { name: 'Участники' }).click();
  await expect(page.getByRole('link', { name: 'Фея ветра' })).toBeVisible();
  await expect(page.getByText('Архивная фея')).toHaveCount(0);
  expect(requests.find(request => request.path === '/work-participants/profiles/page')).toMatchObject({
    method: 'GET', query: { limit: '20', offset: '0' }
  });
  expect(requests.some(request => request.path === '/work-participants')).toBe(false);
  await page.getByRole('link', { name: 'Фея ветра' }).click();
  await page.getByLabel('Имя участника').fill('Фея воды');
  await page.getByLabel('Добавить талант').selectOption({ label: 'Вода' });
  await page.getByRole('button', { name: 'Сохранить данные участника' }).click();
  await expect(page.getByRole('status')).toContainText('Данные участника сохранены');
  expect(requests.at(-1)).toMatchObject({ method: 'PUT', version: '"one"', csrf: 'fixture-csrf',
    body: { displayName: 'Фея воды', talents: [...member.talents, 'WATER'], availability: member.availability } });
});


test('profile directory fails closed without an approved profile edit policy', async ({ page }) => {
  const requests = await install(page, ['TALENT_COORDINATOR'], ({ path, reply }) => {
    if (path === '/work-participants/profiles/page') return reply({ code: 'WORK_POLICY_UNAVAILABLE', policy: 'participant-provision' }, 503);
    if (path === '/work-participants') return reply([member]);
  });
  await page.goto('/participants');
  await expect(page.getByRole('alert')).toHaveText('Операция временно недоступна на сервере.');
  await expect(page.getByRole('link', { name: member.displayName })).toHaveCount(0);
  expect(requests.map(({ path }) => path)).toEqual([
    '/work-participants/profiles/page', '/work-participants/profiles/page'
  ]);
});

const profilePath = `/work-participants/${member.id}/profile`;
const laterPeriod = { start: '2027-03-04T09:00:00', end: '2027-03-04T12:00:00' };
const availabilityControl = (page, row, endpoint, label) => page.getByRole('group', { name: `Период доступности ${row}`, exact: true })
  .getByRole('group', { name: endpoint, exact: true }).getByLabel(label, { exact: true });
const saveProfile = page => page.getByRole('button', { name: 'Сохранить данные участника' });

for (const [remove, keep, endpoint, label, raw, corrected, expected] of [
  [2, 1, 'Начало', 'Дата', '31.02.2027', '01.03.2027', { ...member.availability[0], start: '2027-03-01T09:00:00.123456' }],
  [1, 2, 'Конец', 'Время', '1:', '13:00', { ...laterPeriod, end: '2027-03-04T13:00:00' }]
]) {
  test(`removing availability row ${remove} preserves and validates the other row at 390px`, async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    const requests = await install(page, ['TALENT_COORDINATOR'], ({ path, method, body, reply }) => {
      if (path === profilePath) return method === 'GET'
        ? reply({ ...member, availability: [...member.availability, laterPeriod] }, 200, '"one"')
        : reply({ ...member, ...body }, 200, '"two"');
    });
    const writes = () => requests.filter(({ method }) => method === 'PUT');
    await page.goto(`/participants/${member.id}`);
    const edited = availabilityControl(page, keep, endpoint, label);
    await edited.fill(raw);
    await edited.blur();
    await expect(edited).toHaveAttribute('aria-invalid', 'true');
    await page.getByRole('button', { name: `Удалить период ${remove}`, exact: true }).click();
    const remaining = availabilityControl(page, 1, endpoint, label);
    await expect(remaining).toHaveValue(raw);
    await expect(remaining).toHaveAttribute('aria-invalid', 'true');
    await saveProfile(page).click();
    expect(await remaining.evaluate(input => input.validity.valid)).toBe(false);
    expect(writes()).toEqual([]);
    const region = page.getByRole('region', { name: 'Доступность участника' });
    expect(await region.evaluate(element => element.scrollWidth <= element.clientWidth)).toBe(true);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    await remaining.fill(corrected);
    await saveProfile(page).click();
    await expect(page.getByRole('status')).toContainText('Данные участника сохранены');
    expect(writes()).toEqual([expect.objectContaining({ version: '"one"', body: {
      displayName: member.displayName, talents: member.talents, availability: [expected]
    } })]);
  });
}

test('stale coordinator profile asks before discarding partial availability and keeps valid edits at 390px', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  let stale = false;
  let reloadUnavailable = false;
  const requests = await install(page, ['TALENT_COORDINATOR'], ({ path, method, body, reply }) => {
    if (path !== profilePath) return;
    if (method === 'GET') {
      if (reloadUnavailable) return reply({}, 503);
      return stale ? reply({ ...member, talents: [...member.talents, 'FROST'] }, 200, '"two"') : reply(member, 200, '"one"');
    }
    if (!stale) { stale = true; return reply({ code: 'PARTICIPANT_EDIT_TOKEN_STALE' }, 412); }
    return reply({ ...member, ...body }, 200, '"three"');
  });
  await page.goto(`/participants/${member.id}`);
  const name = page.getByLabel('Имя участника');
  const endDate = availabilityControl(page, 1, 'Конец', 'Дата');
  const startTime = availabilityControl(page, 1, 'Начало', 'Время');
  await name.fill('Фея с правками');
  await endDate.fill('03.03.2027');
  await saveProfile(page).click();
  await expect(saveProfile(page)).toBeDisabled();
  await startTime.fill('1:');
  const reload = page.getByRole('button', { name: 'Загрузить актуальные данные' });
  const before = requests.length;
  let notice;
  page.once('dialog', async dialog => { notice = dialog.message(); await dialog.dismiss(); });
  await reload.click();
  expect(notice).toMatch(/незавершённый ввод/i);
  await expect(startTime).toHaveValue('1:');
  await expect(endDate).toHaveValue('03.03.2027');
  await expect(name).toHaveValue('Фея с правками');
  await expect(saveProfile(page)).toBeDisabled();
  expect(requests).toHaveLength(before);
  reloadUnavailable = true;
  page.once('dialog', dialog => dialog.accept());
  const failedReload = page.waitForResponse(response => response.url().endsWith(profilePath) && response.status() === 503);
  await reload.click();
  await failedReload;
  await expect(reload).toBeEnabled();
  await expect(startTime).toHaveValue('1:');
  await expect(endDate).toHaveValue('03.03.2027');
  await expect(name).toHaveValue('Фея с правками');
  await expect(saveProfile(page)).toBeDisabled();
  reloadUnavailable = false;
  page.once('dialog', dialog => dialog.accept());
  await reload.click();
  await expect(page.getByText(/незавершённый ввод.*отброшен/i)).toBeVisible();
  await expect(startTime).toHaveValue('09:00');
  await expect(endDate).toHaveValue('03.03.2027');
  await expect(name).toHaveValue('Фея с правками');
  await saveProfile(page).click();
  await expect(page.getByRole('status')).toContainText('Данные участника сохранены');
  expect(requests.filter(({ method }) => method === 'PUT').map(({ version }) => version)).toEqual(['"one"', '"two"']);
  expect(requests.at(-1).body).toEqual({ displayName: 'Фея с правками', talents: [...member.talents, 'FROST'],
    availability: [{ ...member.availability[0], end: '2027-03-03T12:00:00' }] });
});

test('a replaced proposal leaves my tasks after one confirmation attempt', async ({ page }) => {
  const confirmation = `/tasks/${taskId}/assignments/${assignmentId}/confirm`;
  let replaced = false;
  const requests = await install(page, ['FAIRY_PARTICIPANT'], ({ path, method, reply }) => {
    if (path === '/me/tasks/open') return reply(result(replaced ? []
      : [{ ...task, assignments: [{ id: assignmentId, role: 'WEATHER_WEAVER', status: 'PROPOSED' }] }]));
    if (path === confirmation && method === 'POST') {
      replaced = true;
      return reply({ code: 'ASSIGNMENT_SUPERSEDED', message: 'This assignment has been replaced.' }, 409);
    }
  });
  await page.goto('/');
  await page.getByRole('link', { name: 'Мои задачи' }).click();
  await page.getByRole('button', { name: 'Подтвердить моё участие' }).click();
  await expect(page.getByRole('alert')).toHaveText('Это назначение заменено. Проверьте обновлённый список или обратитесь к координатору.');
  await expect(page.getByText('У вас нет открытых назначений на этой странице.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Подтвердить моё участие' })).toHaveCount(0);
  expect(requests.filter(({ method }) => method !== 'GET')).toEqual([
    { path: confirmation, method: 'POST', body: null, query: {}, csrf: 'fixture-csrf', version: undefined }
  ]);
});
