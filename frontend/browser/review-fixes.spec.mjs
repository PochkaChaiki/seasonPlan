import { test, expect } from './browser-test.mjs';
import { actorId, installSyntheticApi, planId, planPath, taskId } from './synthetic-api.mjs';

const createdAt = '2027-03-01T10:00:00Z';
const secondId = '11111111-1111-4111-8111-111111111112';
const readinessMessage = 'readiness requirement is not satisfied';

test('season directory distinguishes two approved plans using browse summary dates', async ({ page }, info) => {
  const api = await installSyntheticApi(page, 'CHIEF_GUARDIAN', { status: 'APPROVED' });
  const summary = { seasonType: 'SPRING', status: 'APPROVED', createdBy: actorId,
    updatedBy: actorId, updatedAt: '2027-03-07T12:00:00Z', materialRevision: 1 };
  await page.route('**/api/season-plans/search?*', route => route.fulfill({ json: { items: [
    { ...summary, id: planId, createdAt },
    { ...summary, id: secondId, createdAt: '2027-03-01T12:00:00Z' }
  ], hasMore: false } }));
  await page.goto('/');
  await expect(page.getByRole('link', { name: /Весна.*10:00:00/ })).toHaveAttribute('href', planPath);
  await expect(page.getByRole('link', { name: /Весна.*12:00:00/ })).toHaveAttribute('href', `/season-plans/${secondId}`);
  expect(api.writes).toEqual([]);
  await page.screenshot({ path: info.outputPath('corrected-season-directory.png') });
});

test('winter draft refreshes starter rows after an added window and parameter are removed', async ({ page }, info) => {
  const api = await installSyntheticApi(page, 'FAIRY_PLANNER');
  await page.goto('/season-plans/new');
  for (const [add, remove] of [['Добавить окно', 'Удалить окно 2'], ['Добавить параметр', 'Удалить параметр 2']]) {
    await page.getByRole('button', { name: add, exact: true }).click();
    await page.getByRole('button', { name: remove, exact: true }).click();
  }
  await page.getByLabel('Тип сезона').selectOption('WINTER');
  const window = page.getByRole('group', { name: 'Окно 1', exact: true });
  await expect(window.getByRole('group', { name: 'Начало' }).getByLabel('Дата')).toHaveValue('01.12.2027');
  await expect(page.getByLabel('Заморозки')).toHaveValue('Заморозки');
  await expect(page.getByLabel('Цветение')).toHaveCount(0);
  expect(api.writes).toEqual([]);
  await window.scrollIntoViewIfNeeded();
  await page.screenshot({ path: info.outputPath('corrected-winter-draft.png') });
});

test('review explains task readiness and preparation leads to Chief Guardian calendar renewal', async ({ page }, info) => {
  const api = await installSyntheticApi(page, 'CHIEF_GUARDIAN', { status: 'APPROVED' });
  const errors = Object.fromEntries(['calendar-evidence', 'category:WEATHER', `task:${taskId}`].map(key => [key, [readinessMessage]]));
  await page.route(`**/api${planPath}/readiness`, route => route.fulfill({ json: { ready: false, errors } }));
  await page.goto(`${planPath}/review`);
  const ready = page.getByText('Переведите подготовленные задачи в статус «Готово».', { exact: true });
  await expect(ready).toBeVisible();
  await expect(page.getByText('Нет задачи в категории «Погода».', { exact: true })).toBeVisible();
  await ready.scrollIntoViewIfNeeded();
  await page.screenshot({ path: info.outputPath('corrected-review-readiness.png') });
  await page.goto(`${planPath}/preparation`);
  const link = page.getByRole('link', { name: 'Открыть ритуал' });
  await expect(link).toHaveAttribute('href', `${planPath}/ritual`);
  await page.screenshot({ path: info.outputPath('corrected-preparation-calendar.png') });
  await link.click();
  await expect(page.getByText(/Главный хранитель должен выбрать «Обновить календарное подтверждение»/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Обновить календарное подтверждение' })).toBeEnabled();
  expect(api.writes).toEqual([]);
  await page.screenshot({ path: info.outputPath('corrected-ritual-calendar.png') });
});

test('audit shows readable calendar and sanction records from another actor', async ({ page }, info) => {
  const api = await installSyntheticApi(page);
  const item = { createdAt, actorId: secondId, seasonPlanId: planId, objectId: actorId };
  await page.route('**/api/audit-log?*', route => route.fulfill({ json: { items: [
    { ...item, id: 'renewal', action: 'SEASON_CALENDAR_RENEWED', comment: `approval=${actorId} previous=${taskId} policy=renewal-v1` },
    { ...item, id: 'sanction', action: 'RITUAL_LAUNCH_SANCTIONED', comment: `approval=${actorId} revision=4` },
    { ...item, id: 'review', action: 'SEASON_PLAN_APPROVED', comment: 'Замечания устранены.' }
  ], hasMore: false } }));
  await page.goto(`${planPath}/audit-log`);
  const records = page.getByRole('region', { name: 'Записи аудита' });
  for (const text of ['Календарное подтверждение заменено.', 'Санкция выдана для версии плана 4.', 'Замечания устранены.']) {
    await expect(records.getByText(text, { exact: true })).toBeVisible();
  }
  await expect(records.getByText('Другой пользователь', { exact: true })).toHaveCount(3);
  await expect(records).not.toContainText(secondId);
  await expect(records).not.toContainText('policy=');
  expect(api.writes).toEqual([]);
  await page.screenshot({ path: info.outputPath('corrected-audit-evidence.png') });
});

test('assignment names stay visible after paging the directory and identify replacement targets', async ({ page }, info) => {
  const api = await installSyntheticApi(page, 'TALENT_COORDINATOR', { status: 'APPROVED', prerequisites: 'eligible' });
  const fairy = { id: actorId, displayName: 'Алёна', talents: ['GROWTH'], availability: [] };
  const other = { ...fairy, id: secondId, displayName: 'Марина' };
  await page.route('**/api/work-participants?*', route => route.fulfill({ json: new URL(route.request().url()).searchParams.get('offset') === '20'
    ? [other] : [fairy, ...Array.from({ length: 19 }, (_, i) => ({ ...fairy, id: `page-one-${i}`, displayName: `Участник ${i + 1}` }))] }));
  await page.route(`**/api/work-participants/${actorId}`, route => route.fulfill({ json: fairy }));
  await page.goto(`${planPath}/tasks`);
  const assigned = page.getByText(/Алёна · Ведущий ритуала/);
  await expect(assigned).toBeVisible();
  await page.getByRole('button', { name: 'Следующие исполнители' }).click();
  await expect(page.getByLabel('Фильтр исполнителя').getByRole('option', { name: 'Марина' })).toHaveCount(1);
  await expect(assigned).toBeVisible();
  await page.getByRole('button', { name: `Назначения ${api.fixtures.task.title}` }).click();
  const replace = page.getByRole('button', { name: 'Заменить исполнителя: Алёна · Ведущий ритуала' });
  await expect(replace).toBeVisible();
  await expect(replace).toBeDisabled();
  expect(api.writes).toEqual([]);
  await replace.scrollIntoViewIfNeeded();
  await page.screenshot({ path: info.outputPath('corrected-assignment-target.png') });
});
