import { test, expect } from './browser-test.mjs';
import { installSyntheticApi, planId, planPath } from './synthetic-api.mjs';

// TestPlan_solo §5.2.4 step 2: fixed before execution. Each independent row
// starts on the role's real home screen, never a destination URL. No command is sent.
const matrix = [
  { uc: 'UC-1', role: 'FAIRY_PLANNER', state: 'ACTIVE', links: ['Создать план'],
    action: 'Сохранить новый черновик' },
  { uc: 'UC-2', role: 'CHIEF_GUARDIAN', state: 'VERIFIED',
    links: ['Согласование'], action: 'Утвердить план' },
  { uc: 'UC-3 резерв', role: 'POLLEN_GUARDIAN', state: 'APPROVED',
    links: ['Пыльца'], pendingReservation: true, fill: ['К подтверждению, г', '100'], action: 'Подтвердить резерв' },
  { uc: 'UC-3 задачи', role: 'TALENT_COORDINATOR', state: 'APPROVED',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Задачи'], action: 'Новая задача' },
  { uc: 'UC-3 назначения', role: 'TALENT_COORDINATOR', state: 'APPROVED',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Задачи'], action: 'Назначения Подготовить северную поляну' },
  { uc: 'UC-3 участие', role: 'FAIRY_PARTICIPANT', state: 'APPROVED',
    links: ['Открыть задачи сезона'], action: 'Подтвердить моё участие' },
  { uc: 'UC-4 запуск', role: 'TALENT_COORDINATOR', state: 'RITUAL_READY',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Ритуал'], action: 'Начать ритуал' },
  { uc: 'UC-4 метрика', role: 'CLIMATE_BALANCER', state: 'ACTIVE',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Метрики'], action: 'Записать наблюдение' },
  { uc: 'UC-4 инцидент', role: 'MAGIC_ANOMALY_CONTROLLER', state: 'ACTIVE',
    critical: true, links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Инциденты и коррекции'], action: 'Обработать инцидент' },
  { uc: 'UC-5 черновик', role: 'FAIRY_PLANNER', state: 'ACTIVE',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Отчёты и архив'],
    fill: ['Название новой версии', 'Синтетические итоги'], action: 'Сформировать новую версию' },
  { uc: 'UC-5 утверждение', role: 'CHIEF_GUARDIAN', state: 'ACTIVE', reportStatus: 'DRAFT',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Отчёты и архив'], action: 'Утвердить отчёт и завершить сезон' },
  { uc: 'UC-5 архив', role: 'CHIEF_GUARDIAN', state: 'COMPLETED', reportStatus: 'APPROVED',
    links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)', 'Отчёты и архив'], action: 'Архивировать сезон' }
];

const destinations = {
  'Создать план': { path: '/season-plans/new', heading: 'Планирование сезона', objectId: null },
  'Весна · создан 01.03.2027, 12:00:00 (UTC)': { path: planPath, heading: 'Весна — Северный лес', objectId: planId },
  'Согласование': { path: `${planPath}/review`, heading: 'Согласование сезонного плана', objectId: planId },
  'Пыльца': { path: `${planPath}/pollen`, heading: 'Пыльца', objectId: planId },
  'Задачи': { path: `${planPath}/tasks`, heading: 'Задачи и назначения', objectId: planId },
  'Открыть задачи сезона': { path: `${planPath}/tasks`, heading: 'Задачи и назначения', objectId: planId },
  'Ритуал': { path: `${planPath}/ritual`, heading: 'Ритуал запуска', objectId: planId },
  'Метрики': { path: `${planPath}/climate-metrics`, heading: 'Климатические метрики', objectId: planId },
  'Инциденты и коррекции': { path: `${planPath}/incidents`, heading: 'Инциденты и коррекции', objectId: planId },
  'Отчёты и архив': { path: `${planPath}/reports`, heading: 'Итоговые отчёты сезона', objectId: planId }
};

for (const row of matrix) {
  test(`UR-04 ${row.uc} / ${row.role}`, async ({ page }) => {
    const api = await installSyntheticApi(page, row.role, { prerequisites: 'eligible', status: row.state, reportStatus: row.reportStatus,
      pendingReservation: row.pendingReservation, critical: row.critical });
    const destinationObjects = [];
    page.on('response', response => {
      const path = new URL(response.url()).pathname;
      if (path.startsWith(`/api${planPath}`) && response.ok()) {
        destinationObjects.push({ objectId: path.split('/')[3], resource: path });
      }
    });
    await page.goto('/');
    await expect(page.getByRole('heading', { name: 'Управление сезонами' })).toBeVisible();
    const transitions = [];
    const observe = frame => {
      if (frame === page.mainFrame()) transitions.push(new URL(frame.url()).pathname);
    };
    page.on('framenavigated', observe);
    for (const name of row.links) {
      const previous = page.url();
      await page.getByRole('link', { name, exact: true }).click();
      await expect.poll(() => page.url()).not.toBe(previous);
      const destination = destinations[name];
      await expect(page).toHaveURL(`http://127.0.0.1:4175${destination.path}`);
      await expect(page.getByRole('heading', { name: destination.heading, exact: true })).toBeVisible();
      if (destination.objectId) {
        await expect.poll(() => destinationObjects.map(object => object.objectId)).toContain(destination.objectId);
        expect(new URL(page.url()).pathname.split('/')[2]).toBe(destination.objectId);
      }
    }
    if (row.fill) await page.getByLabel(row.fill[0], { exact: true }).fill(row.fill[1]);
    const action = page.getByRole('button', { name: row.action, exact: true });
    await expect(action).toBeVisible();
    await expect(action).toBeEnabled();
    await action.click({ trial: true });
    if (row.uc === 'UC-4 метрика') {
      await action.click();
      await expect(page.getByRole('form', { name: 'Ручное наблюдение' }).getByRole('button', { name: 'Сохранить наблюдение' })).toBeEnabled();
    }
    if (row.uc === 'UC-4 инцидент') {
      await action.click();
      const selector = page.getByLabel('Инцидент для обработки');
      await selector.selectOption({ index: 1 });
      await expect(page.getByRole('button', { name: 'Устранить инцидент' })).toBeEnabled();
    }
    await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
    await expect(page.locator('body')).not.toContainText(planId);
    page.off('framenavigated', observe);
    expect(transitions).toEqual(row.links.map(name => destinations[name].path));
    expect(transitions.length).toBeLessThanOrEqual(3);
    expect(api.writes).toEqual([]);
    await test.info().attach('UR-04-route', { contentType: 'application/json',
      body: JSON.stringify({ ...row, start: '/', expectedDestination: destinations[row.links.at(-1)], destinationObjects, transitions, destination: page.url() }, null, 2) });
  });
}

// Separate inadmissible inputs: never mix these blockers into eligible route rows.
test('UR-04 blocked ritual prerequisites keep launch unavailable', async ({ page }) => {
  const api = await installSyntheticApi(page, 'TALENT_COORDINATOR', {
    prerequisites: 'blocked', status: 'RITUAL_READY'
  });
  await page.goto('/');
  await page.getByRole('link', { name: 'Весна · создан 01.03.2027, 12:00:00 (UTC)', exact: true }).click();
  await page.getByRole('link', { name: 'Ритуал', exact: true }).click();
  await expect(page.getByText('Критическая блокировка: есть', { exact: true })).toBeVisible();
  await expect(page.getByText('Готовность не подтверждена', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Начать ритуал', exact: true })).toBeDisabled();
  expect(api.writes).toEqual([]);
});

test('UR-04 blocked report snapshot keeps approval unavailable', async ({ page }) => {
  const api = await installSyntheticApi(page, 'CHIEF_GUARDIAN', {
    prerequisites: 'blocked', status: 'ACTIVE', reportStatus: 'DRAFT'
  });
  await page.goto('/');
  await page.getByRole('link', { name: 'Весна · создан 01.03.2027, 12:00:00 (UTC)', exact: true }).click();
  await page.getByRole('link', { name: 'Отчёты и архив', exact: true }).click();
  await expect(page.getByText('Закройте открытые критические инциденты.', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Утвердить отчёт и завершить сезон', exact: true })).toBeDisabled();
  expect(api.writes).toEqual([]);
});
