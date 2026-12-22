import { formatDateTime } from '../src/components/dateTime/dateTime.js';
import { eventNames, participantRoles } from '../src/features/ritual/ritualDisplay.js';
import { test, expect } from './browser-test.mjs';
import { installSyntheticApi, ritualHistorySessions, planPath, planId } from './synthetic-api.mjs';

// TestPlan_solo §3.3; §5.2.4 step 5: seven screens × six browser/viewports.
const screens = [
  ['дашборд', '/', 'Управление сезонами', 'Обновить сводку'],
  ['карточка', planPath, 'Весна — Северный лес', 'Обновить сводку'],
  ['задачи', `${planPath}/tasks`, 'Задачи и назначения', 'Применить фильтры'],
  ['инциденты', `${planPath}/incidents`, 'Инциденты и коррекции', 'Обновить операционные данные'],
  ['метрики', `${planPath}/climate-metrics`, 'Климатические метрики', 'Обновить метрики'],
  ['аудит', `${planPath}/audit-log`, 'Журнал аудита', 'Применить фильтры'],
  ['отчёты', `${planPath}/reports`, 'Итоговые отчёты сезона', 'Сформировать новую версию']
];

// Required controls are fixed independently of what the DOM happens to render.
const requiredControls = {
  'дашборд': { selects: ['Статус'], labels: ['Поиск', 'Территория', 'Автор'], buttons: ['Найти сезоны', 'Скрыть сводку', 'Обновить уведомления'], links: ['Весна · создан 01.03.2027, 12:00:00 (UTC)'] },
  'карточка': { selects: [], labels: [], buttons: ['Обновить сводку'], links: ['Задачи', 'Метрики', 'Отчёты и архив', 'Ритуал'] },
  'задачи': { selects: ['Фильтр статуса', 'Фильтр исполнителя'], labels: ['Фильтр таланта'], buttons: ['Применить фильтры', 'Предыдущая страница', 'Следующая страница'], links: [] },
  'инциденты': { selects: ['Тяжесть фильтра', 'Статус фильтра', 'Статус коррекций', 'Инцидент в истории'], labels: [], buttons: ['Обновить операционные данные', 'Применить фильтр инцидентов'], links: [] },
  'метрики': { selects: ['Метрика фильтра'], labels: ['Территория фильтра'], buttons: ['Применить фильтр', 'Обновить метрики'], links: [] },
  'аудит': { selects: ['Действие', 'Записей на странице'], labels: ['Объект', 'Пользователь'], buttons: ['Применить фильтры', 'Предыдущая страница', 'Следующая страница'], links: [] },
  'отчёты': { selects: [], labels: ['Название новой версии'], buttons: ['Сформировать новую версию'], links: ['Журнал аудита'] }
};

async function unobstructed(locator) {
  await expect(locator).toBeVisible();
  // Center small targets: native nearest scrolling can leave a fractional pixel
  // below the viewport edge after integer scroll-position rounding.
  await locator.evaluate(element => element.scrollIntoView({ block: 'center', inline: 'center' }));
  const geometry = await locator.evaluate(element => {
    const rect = element.getBoundingClientRect();
    const x = rect.left + rect.width / 2;
    const y = rect.top + rect.height / 2;
    const hit = document.elementFromPoint(x, y);
    return { left: rect.left, right: rect.right, top: rect.top, bottom: rect.bottom,
      width: rect.width, height: rect.height, viewportWidth: innerWidth, viewportHeight: innerHeight,
      hit: hit === element || element.contains(hit) };
  });
  expect(geometry, 'Element must fit in the viewport after scrolling and receive pointer input')
    .toMatchObject({ hit: true });
  expect(geometry.width).toBeGreaterThan(0);
  expect(geometry.height).toBeGreaterThan(0);
  expect(geometry.left).toBeGreaterThanOrEqual(0);
  expect(geometry.right).toBeLessThanOrEqual(geometry.viewportWidth);
  expect(geometry.top).toBeGreaterThanOrEqual(0);
  expect(geometry.bottom).toBeLessThanOrEqual(geometry.viewportHeight);
}

test.beforeEach(async ({ page }) => { await installSyntheticApi(page); });

for (const [name, path, heading, button] of screens) {
  test(`§5.2.4/5 rendered ${name}`, async ({ page }) => {
    await page.goto(path);
    const dimensions = await page.evaluate(() => ({ width: innerWidth, height: innerHeight,
      deviceScaleFactor: devicePixelRatio, scale: visualViewport.scale }));
    expect(dimensions).toEqual({ ...test.info().project.use.viewport, deviceScaleFactor: 1, scale: 1 });
    if (name === 'дашборд') await page.getByRole('button', { name: 'Показать сводку', exact: true }).click();
    if (name === 'инциденты') {
      await page.getByText('Фильтры инцидентов', { exact: true }).click();
      await page.getByText('История обработки', { exact: true }).click();
    }
    if (name === 'метрики') await page.getByText('Фильтры метрик', { exact: true }).click();
    if (name === 'аудит') await page.getByText('Фильтры', { exact: true }).click();
    if (['аудит', 'метрики'].includes(name)) {
      const period = page.getByRole('group', { name: 'Период (местное время)' });
      for (const end of ['Начало', 'Конец']) {
        const endpoint = period.getByRole('group', { name: end });
        await unobstructed(endpoint.getByLabel('Дата', { exact: true }));
        await unobstructed(endpoint.getByLabel('Время', { exact: true }));
      }
    }
    await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
    await unobstructed(page.getByRole('heading', { name: heading, exact: true }));
    const control = page.getByRole('button', { name: button, exact: true });
    if (name === 'отчёты') await page.getByLabel('Название новой версии').fill('Синтетический отчёт');
    await expect(control).toBeEnabled();
    await unobstructed(control);
    // Trial click uses browser hit testing without sending a command.
    await control.click({ trial: true });
    const content = {
      'дашборд': 'Критический инцидент', 'карточка': 'Весна — Северный лес',
      'задачи': 'Подготовить северную поляну', 'инциденты': 'Синтетический сбой контура',
      'метрики': 'История наблюдений', 'аудит': 'Проверка синтетического плана',
      'отчёты': 'Отчётов пока нет.'
    }[name];
    await unobstructed(name === 'задачи'
      ? page.getByRole('cell').filter({ hasText: content })
      : name === 'инциденты' ? page.getByRole('heading', { name: content, exact: true }) : page.getByText(content, { exact: true }));
    for (const select of requiredControls[name].selects) await unobstructed(page.getByRole('combobox', { name: select, exact: true }));
    for (const label of requiredControls[name].labels) await unobstructed(page.getByLabel(label, { exact: true }));
    for (const nameOfButton of requiredControls[name].buttons) await unobstructed(page.getByRole('button', { name: nameOfButton, exact: true }));
    for (const link of requiredControls[name].links) await unobstructed((name === 'отчёты' ? page.getByRole('navigation', { name: 'Разделы сезона' }) : page).getByRole('link', { name: link, exact: true }));
    for (const element of await page.locator('a:visible, button:visible, input:visible, select:visible, textarea:visible, h2:visible').all()) {
      await unobstructed(element);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  });
}

test('§5.2.4/2 BrowserRouter back, forward and deep-link reload preserve season and route', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('link', { name: 'Весна · создан 01.03.2027, 12:00:00 (UTC)', exact: true }).click();
  await page.getByRole('link', { name: 'Метрики', exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`${planPath}/climate-metrics$`));
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Климатические метрики' })).toBeVisible();
  await page.goBack();
  await expect(page.getByRole('heading', { name: 'Весна — Северный лес', exact: true })).toBeVisible();
  await page.goForward();
  await expect(page.getByRole('heading', { name: 'Климатические метрики' })).toBeVisible();
});

test('the summary toggle and neighboring stages preserve the season without exposing plan identifiers or audit hashes', async ({ page }) => {
  const api = await installSyntheticApi(page);
  await page.goto('/');
  const summary = page.getByRole('region', { name: 'Оперативная сводка' });
  const show = page.getByRole('button', { name: 'Показать сводку', exact: true });
  const hide = page.getByRole('button', { name: 'Скрыть сводку', exact: true });
  await expect(show).toHaveAttribute('aria-expanded', 'false');
  await expect(summary).toBeHidden();
  await show.press('Enter');
  await expect(hide).toHaveAttribute('aria-expanded', 'true');
  await expect(summary.getByText('Критический инцидент', { exact: true })).toBeVisible();
  await hide.press('Enter');
  await expect(show).toBeFocused();
  await expect(summary).toBeHidden();

  await page.getByRole('link', { name: 'Весна · создан 01.03.2027, 12:00:00 (UTC)', exact: true }).click();
  const stages = page.getByRole('navigation', { name: 'Соседние разделы сезона' });
  const tabs = page.getByRole('navigation', { name: 'Разделы сезона' });
  await stages.getByRole('link', { name: 'Следующий раздел: Согласование', exact: true }).click();
  await expect(tabs.getByRole('link', { name: 'Согласование', exact: true })).toHaveAttribute('aria-current', 'page');
  await stages.getByRole('link', { name: 'Следующий раздел: Задачи', exact: true }).click();
  await expect(page).toHaveURL(`${planPath}/tasks`);
  await expect(tabs.getByRole('link', { name: 'Задачи', exact: true })).toHaveAttribute('aria-current', 'page');
  await stages.getByRole('link', { name: 'Предыдущий раздел: Согласование', exact: true }).click();
  await expect(page).toHaveURL(`${planPath}/review`);
  await tabs.getByRole('link', { name: 'Журнал аудита', exact: true }).click();
  await expect(page).toHaveURL(`${planPath}/audit-log`);
  await expect(page.getByText('Проверка синтетического плана', { exact: true })).toBeVisible();
  expect(await page.getByRole('main').innerText()).not.toMatch(new RegExp(`${planId}|synthetic-hash`));
  expect(api.writes).toEqual([]);
});

for (const mobile of [false, true]) {
  test(`UC-4/5 compact editors and disclosures at ${mobile ? '390 px' : 'desktop'} width`, async ({ page }) => {
    if (mobile) await page.setViewportSize({ width: 390, height: 844 });
    const incidents = await installSyntheticApi(page, 'MAGIC_ANOMALY_CONTROLLER');
    await page.goto(`${planPath}/incidents`);
    const opener = page.getByRole('button', { name: 'Новый инцидент', exact: true });
    const form = page.getByRole('form', { name: 'Регистрация инцидента' });
    await expect(opener).toHaveAttribute('aria-expanded', 'false');
    await expect(form).toBeHidden();
    const filters = page.getByText('Фильтры инцидентов', { exact: true });
    const severity = page.getByRole('combobox', { name: 'Тяжесть фильтра', exact: true });
    await expect(severity).toBeHidden();
    await filters.press('Enter');
    await expect(severity).toBeVisible();
    await filters.press('Enter');
    await expect(severity).toBeHidden();
    await opener.press('Enter');
    await expect(opener).toHaveAttribute('aria-expanded', 'true');
    const cause = form.getByLabel('Причина', { exact: true });
    const type = form.getByLabel('Тип', { exact: true });
    await expect(cause).toBeVisible();
    const a = await cause.boundingBox();
    const b = await type.boundingBox();
    if (mobile) {
      expect(b.x).toBe(a.x);
      expect(b.y).toBeGreaterThan(a.y);
    } else {
      expect(b.x).toBeGreaterThan(a.x + a.width);
      expect(Math.abs(b.y - a.y)).toBeLessThan(3);
    }
    await unobstructed(form.getByRole('button', { name: 'Зарегистрировать', exact: true }));
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(page.viewportSize().width);
    expect(incidents.writes).toEqual([]);

    const reports = await installSyntheticApi(page, 'CHIEF_GUARDIAN', { reportStatus: 'DRAFT', prerequisites: 'eligible' });
    await page.goto(`${planPath}/reports`);
    await expect(page.getByRole('heading', { name: 'Синтетические итоги', exact: true })).toBeVisible();
    const disclosure = page.getByText('Новая версия отчёта', { exact: true });
    const title = page.getByLabel('Название новой версии', { exact: true });
    await expect(title).toBeHidden();
    await disclosure.press('Enter');
    await title.fill('Синтетическая версия');
    await unobstructed(title);
    expect((await title.boundingBox()).width).toBeLessThanOrEqual(544);
    const generate = page.getByRole('button', { name: 'Сформировать новую версию', exact: true });
    await expect(generate).toBeEnabled();
    await unobstructed(generate);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(page.viewportSize().width);
    await disclosure.press('Enter');
    await expect(title).toBeHidden();
    expect(reports.writes).toEqual([]);
  });
}

test('§3.3 shared keyboard navigation has visible focus and activates the real profile route', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Управление сезонами' })).toBeVisible();
  const links = ['Долина Фей', 'Журнал аудита', 'Профиль и безопасность'];
  for (const name of links) {
    await page.keyboard.press('Tab');
    const link = page.getByRole('link', { name, exact: true });
    await expect(link).toBeFocused();
    expect(await link.evaluate(element => {
      const style = getComputedStyle(element);
      return style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) >= 2;
    })).toBe(true);
    await unobstructed(link);
  }
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/\/profile\/security$/);
  await expect(page.getByRole('heading', { name: 'Профиль и безопасность' })).toBeVisible();
});

test('TC-11-5 native required validation blocks writes; correction sends and rereads the synthetic value', async ({ page }) => {
  const api = await installSyntheticApi(page, 'CLIMATE_BALANCER');
  await page.goto(`${planPath}/climate-metrics`);
  await page.getByRole('button', { name: 'Записать наблюдение', exact: true }).click();
  const form = page.getByRole('form', { name: 'Ручное наблюдение' });
  await expect(form.getByRole('button', { name: 'Сохранить наблюдение', exact: true })).toBeEnabled();
  await page.getByLabel('Территория наблюдения').fill('Северный лес');
  await page.getByLabel('Источник наблюдения', { exact: true }).fill('synthetic-manual');
  await page.getByLabel('Версия источника', { exact: true }).fill('fixture-v1');
  const observed = form.getByRole('group', { name: 'Время наблюдения' });
  await observed.getByLabel('Дата', { exact: true }).fill('01.03.2027');
  await observed.getByLabel('Время', { exact: true }).fill('12:00');
  await form.getByRole('button', { name: 'Сохранить наблюдение' }).click();
  const value = page.getByLabel('Значение', { exact: true });
  await expect(value).toBeFocused();
  expect(await value.evaluate(element => ({ missing: element.validity.valueMissing,
    message: element.validationMessage.length > 0 }))).toEqual({ missing: true, message: true });
  expect(api.writes).toEqual([]);
  await value.fill('18.5');
  await form.getByRole('button', { name: 'Сохранить наблюдение' }).click();
  await expect.poll(() => api.writes.length).toBe(1);
  expect(api.writes[0].body).toMatchObject({ territory: 'Северный лес', metric: 'temperature',
    unit: 'CELSIUS', value: 18.5, source: 'synthetic-manual', sourceVersion: 'fixture-v1',
    observedAt: '2027-03-01T12:00:00.000Z' });
  expect(api.writes[0].csrf).toBe('synthetic-csrf');
  await expect(page.getByRole('region', { name: 'История наблюдений' }).getByRole('heading', { name: 'Температура · 18.5 °C' })).toBeVisible();
  await page.reload();
  await expect(page.getByRole('region', { name: 'История наблюдений' }).getByRole('heading', { name: 'Температура · 18.5 °C' })).toBeVisible();
});

// §5.2.4 step 3: compare actual painted styles, not class names or a fixed palette.
test('UR-03 dashboard critical warning is visually distinct from ordinary summary text', async ({ page }) => {
  await page.goto(planPath);
  const summary = page.getByRole('region', { name: 'Оперативная сводка' });
  const warning = summary.getByRole('alert');
  await expect(warning).toContainText('Устраните инцидент');
  await unobstructed(warning);
  const warningPaint = await warning.evaluate(element => {
    const style = getComputedStyle(element);
    return { background: style.backgroundColor, color: style.color, border: style.borderTopColor };
  });
  const ordinaryPaint = await summary.evaluate(element => {
    const style = getComputedStyle(element);
    return { background: style.backgroundColor, color: style.color, border: style.borderTopColor };
  });
  expect(warningPaint).not.toEqual(ordinaryPaint);
  await expect(warning.getByText('Критический инцидент', { exact: true })).toBeVisible();
});

test('UR-03 incident journal gives the critical condition distinct visual emphasis', async ({ page }) => {
  const options = { critical: false };
  await installSyntheticApi(page, 'MAGIC_ANOMALY_CONTROLLER', options);
  await page.goto(`${planPath}/incidents`);
  const condition = page.getByRole('complementary', { name: 'Критические инциденты' });
  await expect(condition.locator('strong')).toHaveText('Открытых критических инцидентов нет');
  const paint = element => [element, element.querySelector('strong')].map(node => {
    const style = getComputedStyle(node);
    return { background: style.backgroundColor, color: style.color, border: style.borderTopColor,
      borderWidth: style.borderTopWidth, weight: style.fontWeight, size: style.fontSize,
      outline: style.outlineStyle, shadow: style.boxShadow, decoration: style.textDecorationLine };
  });
  const ordinary = await condition.evaluate(paint);
  options.critical = true;
  await page.getByRole('button', { name: 'Обновить операционные данные' }).click();
  await expect(condition.locator('strong')).toHaveText('Есть критические инциденты');
  await unobstructed(condition.locator('strong'));
  expect(await condition.evaluate(paint), 'Critical state must change visual emphasis, not only wording').not.toEqual(ordinary);
});

test('§5.2.4/3 dashboard reread updates the visible control values without changing plan status', async ({ page }) => {
  const options = { dashboardValue: 18 };
  await installSyntheticApi(page, 'CHIEF_GUARDIAN', options);
  await page.goto(planPath);
  const summary = page.getByRole('region', { name: 'Оперативная сводка' });
  await expect(page.getByText('Активен', { exact: true })).toBeVisible();
  await expect(summary.getByText('Подготовить северную поляну', { exact: true })).toBeVisible();
  await expect(summary.getByText('Критический: Синтетический сбой контура', { exact: true })).toBeVisible();
  await expect(summary.getByText('Температура: 18 °C', { exact: true })).toBeVisible();
  options.dashboardValue = 19;
  await summary.getByRole('button', { name: 'Обновить сводку' }).click();
  await expect(summary.getByText('Температура: 19 °C', { exact: true })).toBeVisible();
  await expect(summary.getByText('Температура: 18 °C', { exact: true })).toHaveCount(0);
  await expect(page.getByText('Активен', { exact: true })).toBeVisible();
});

test('§3.3 rendered loading and error feedback stays readable and recovers on retry', async ({ page }) => {
  let release;
  const pending = new Promise(resolve => { release = resolve; });
  let fail = true;
  await page.route(`**/api${planPath}/dashboard`, async route => {
    if (!fail) return route.fallback();
    // StrictMode can issue more than one initial read; hold all of them.
    await pending;
    return route.fulfill({ status: 503, json: { message: 'Сводка временно недоступна. Повторите загрузку.' } });
  });
  await page.goto(planPath);
  const loading = page.getByRole('status');
  await expect(loading).toHaveText('Загрузка оперативной сводки…');
  await unobstructed(loading);
  release();
  const error = page.getByRole('alert');
  await expect(error).toHaveText('Сводка временно недоступна. Повторите загрузку.');
  await unobstructed(error);
  await expect(loading).toHaveCount(0);
  const retry = page.getByRole('button', { name: 'Повторить загрузку сводки' });
  await unobstructed(retry);
  fail = false;
  await retry.click();
  await expect(page.getByRole('region', { name: 'Оперативная сводка' })).toBeVisible();
  await expect(page.getByText('Сводка временно недоступна. Повторите загрузку.', { exact: true })).toHaveCount(0);
});

test('TC-05-6 ritual history renders success and failure protocols through the role menu', async ({ page }) => {
  const options = { prerequisites: 'eligible' };
  const api = await installSyntheticApi(page, 'TALENT_COORDINATOR', options);
  const sessions = ritualHistorySessions(api.fixtures.successfulRitual);
  options.sessions = sessions;
  await page.goto('/');
  await page.getByRole('link', { name: 'Весна · создан 01.03.2027, 12:00:00 (UTC)', exact: true }).click();
  await page.getByRole('link', { name: 'Ритуал', exact: true }).click();
  for (const [attempt, result] of [[1, 'с отказом'], [2, 'успешно']]) {
    const article = page.getByRole('article').filter({ has: page.getByRole('heading', { name: `Попытка ${attempt} · ${result}`, exact: true }) });
    await unobstructed(article.getByRole('heading', { name: `Попытка ${attempt} · ${result}`, exact: true }));
    const session = sessions.find(item => item.attempt === attempt);
    await article.getByText('Участники и протокол', { exact: true }).click();
    await expect(article.locator('ul').getByRole('listitem')).toHaveText(session.participants
      .map(item => `${participantRoles[item.role]} · ${formatDateTime(item.confirmedAt)}`));
    await expect(article.locator('ol').getByRole('listitem')).toHaveText(session.events
      .map(event => `${formatDateTime(event.occurredAt)} · ${eventNames[event.type]} · ${event.payload}`));
  }
  await unobstructed(page.getByText('Контур нестабилен. Требуется проверка.', { exact: true }));
  await expect(page.getByRole('button', { name: 'Начать ритуал', exact: true })).toBeDisabled();
  await expect(page.getByRole('button', { name: 'Записать событие', exact: true })).toHaveCount(0);
});

test('a long territory keeps the primary action in the mobile viewport', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const territory = 'Северныйлес'.repeat(160);
  await page.route(`**/api${planPath}`, route => route.fulfill({ json: {
    id: planId, seasonType: 'SPRING', status: 'ACTIVE', targetTerritories: [territory]
  } }));
  await page.goto(`${planPath}/reports`);
  const title = page.locator('.plan-title');
  await expect(title).toContainText(territory);
  const action = page.getByRole('button', { name: 'Сформировать новую версию' });
  await expect(action).toBeVisible();
  const box = await action.boundingBox();
  expect(box.y + box.height).toBeLessThanOrEqual(844);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});

async function useLongTerritory(page, plan) {
  await page.route(`**/api${planPath}`, route => route.fulfill({ json: {
    ...plan, targetTerritories: ['Северо-восточная пойма Серебряной реки и прилегающие луга у старого дубового леса']
  } }));
}

async function inFirstViewport(page, locator) {
  await expect(locator).toBeVisible();
  const box = await locator.boundingBox();
  expect(box.y).toBeGreaterThanOrEqual(0);
  expect(box.y + box.height).toBeLessThanOrEqual(page.viewportSize().height);
}

for (const status of ['APPROVED', 'DRAFT']) {
  test(`UC-5 mobile first viewport keeps ${status} report actions above a long title`, async ({ page }, info) => {
    await page.setViewportSize({ width: 390, height: 768 });
    const approved = status === 'APPROVED';
    const fixture = await installSyntheticApi(page, 'CHIEF_GUARDIAN', {
      reportStatus: status, status: approved ? 'COMPLETED' : 'ACTIVE', prerequisites: approved ? 'eligible' : 'blocked'
    });
    await useLongTerritory(page, fixture.fixtures.plan);
    const title = 'Весенний сезон в пойме Серебряной реки: итоги наблюдений, контроль восстановительных работ и оценка состояния северо-восточных лугов';
    await page.route(`**/api${planPath}/reports/versions/1`, route => route.fulfill({ json: { ...fixture.fixtures.report, title } }));
    await page.goto(`${planPath}/reports`);
    const report = page.getByRole('region', { name: 'Выбранная версия и действия' });
    await expect(report.getByRole('heading', { name: title, exact: true })).toBeVisible();
    await inFirstViewport(page, report.getByText(approved ? 'Утверждён' : 'Черновик', { exact: true }));
    if (approved) {
      const pdf = report.getByRole('button', { name: 'Скачать PDF' });
      const html = report.getByRole('button', { name: 'Скачать HTML' });
      const archive = report.getByRole('button', { name: 'Архивировать сезон' });
      for (const control of [pdf, html, archive]) await inFirstViewport(page, control);
      expect((await archive.boundingBox()).y).toBeGreaterThan((await html.boundingBox()).y);
    } else {
      const blocker = report.getByText('Закройте открытые критические инциденты.');
      const approve = report.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' });
      await inFirstViewport(page, blocker);
      await inFirstViewport(page, approve);
      await expect(approve).toBeDisabled();
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    expect(fixture.writes).toEqual([]);
    await page.screenshot({ path: info.outputPath(`corrected-reports-${status.toLowerCase()}-390.png`) });
  });
}

test('mobile first viewport keeps the pollen blocker, reserve link and disabled confirmation together', async ({ page }, info) => {
  await page.setViewportSize({ width: 390, height: 768 });
  const fixture = await installSyntheticApi(page, 'TALENT_COORDINATOR', {
    status: 'APPROVED', prerequisites: 'eligible', pendingReservation: true
  });
  await useLongTerritory(page, fixture.fixtures.plan);
  await page.goto(`${planPath}/preparation`);
  const blocker = page.getByText('Резерв пыльцы для текущего плана не подтверждён.', { exact: true });
  const link = page.getByRole('link', { name: 'Проверить резерв пыльцы' });
  const confirm = page.getByRole('button', { name: 'Подтвердить готовность' });
  for (const control of [blocker, link, confirm]) await inFirstViewport(page, control);
  await expect(confirm).toBeDisabled();
  await expect(link).toHaveAttribute('href', `${planPath}/pollen`);
  expect((await link.boundingBox()).y).toBeLessThan((await confirm.boundingBox()).y);
  expect(fixture.writes).toEqual([]);
  await page.screenshot({ path: info.outputPath('corrected-preparation-pollen-390.png') });
});
