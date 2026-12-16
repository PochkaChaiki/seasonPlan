import { test, expect } from './browser-test.mjs';
import { installSyntheticApi, ritualHistorySessions, planPath, planId } from './synthetic-api.mjs';

// TestPlan_solo §3.3; §5.2.4 step 5: seven screens × six browser/viewports.
const screens = [
  ['дашборд', '/', 'Управление сезонами', 'Обновить сводку'],
  ['карточка', planPath, 'Весна — план сезона', 'Обновить сводку'],
  ['задачи', `${planPath}/tasks`, 'Задачи и назначения', 'Применить фильтры'],
  ['инциденты', `${planPath}/incidents`, 'Инциденты и коррекции', 'Обновить операционные данные'],
  ['метрики', `${planPath}/climate-metrics`, 'Климатические метрики', 'Обновить метрики'],
  ['аудит', `${planPath}/audit-log`, 'Журнал аудита', 'Применить фильтры'],
  ['отчёты', `${planPath}/reports`, 'Итоговые отчёты сезона', 'Сформировать новую версию']
];

// Required controls are fixed independently of what the DOM happens to render.
const requiredControls = {
  'дашборд': { selects: ['Статус'], labels: ['Поиск', 'Территория', 'Автор'], buttons: ['Найти сезоны', 'Сводка', 'Обновить уведомления'], links: [`Открыть план ${planId}`] },
  'карточка': { selects: [], labels: [], buttons: ['Обновить сводку'], links: ['Задачи', 'Метрики', 'Отчёты и архив', 'Ритуал'] },
  'задачи': { selects: ['Фильтр статуса'], labels: ['Фильтр таланта', 'Фильтр исполнителя'], buttons: ['Применить фильтры', 'Предыдущая страница', 'Следующая страница'], links: ['Проверка готовности'] },
  'инциденты': { selects: ['Тяжесть фильтра', 'Статус фильтра', 'Статус коррекций', 'Инцидент в истории'], labels: [], buttons: ['Обновить операционные данные', 'Применить фильтр инцидентов'], links: [] },
  'метрики': { selects: ['Метрика фильтра'], labels: ['Территория фильтра', 'От', 'До'], buttons: ['Применить фильтр', 'Обновить метрики'], links: [] },
  'аудит': { selects: ['Действие', 'Записей на странице'], labels: ['Объект', 'Пользователь', 'С даты', 'До даты'], buttons: ['Применить фильтры', 'Предыдущая страница', 'Следующая страница'], links: [] },
  'отчёты': { selects: [], labels: ['Название новой версии'], buttons: ['Сформировать новую версию', 'Создать версию представления'], links: ['Журнал аудита сезона'] }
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
    if (name === 'дашборд') await page.getByRole('button', { name: 'Сводка', exact: true }).click();
    await unobstructed(page.getByRole('heading', { name: heading, exact: true }));
    const control = page.getByRole('button', { name: button, exact: true });
    if (name === 'отчёты') await page.getByLabel('Название новой версии').fill('Синтетический отчёт');
    await expect(control).toBeEnabled();
    await unobstructed(control);
    // Trial click uses browser hit testing without sending a command.
    await control.click({ trial: true });
    const content = {
      'дашборд': 'Критическое операционное условие', 'карточка': 'Территории: Северный лес',
      'задачи': 'Подготовить северную поляну', 'инциденты': 'Синтетический сбой контура',
      'метрики': 'История наблюдений', 'аудит': 'Проверка синтетического плана',
      'отчёты': 'Версии отчёта'
    }[name];
    await unobstructed(name === 'задачи'
      ? page.getByRole('cell').filter({ hasText: content })
      : page.getByText(content, { exact: true }));
    for (const select of requiredControls[name].selects) await unobstructed(page.getByRole('combobox', { name: select, exact: true }));
    for (const label of requiredControls[name].labels) await unobstructed(page.getByLabel(label, { exact: true }));
    for (const nameOfButton of requiredControls[name].buttons) await unobstructed(page.getByRole('button', { name: nameOfButton, exact: true }));
    for (const link of requiredControls[name].links) await unobstructed(page.getByRole('link', { name: link, exact: true }));
    for (const element of await page.locator('a:visible, button:visible, input:visible, select:visible, textarea:visible, h2:visible').all()) {
      await unobstructed(element);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  });
}

test('§5.2.4/2 BrowserRouter back, forward and deep-link reload preserve season and route', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('link', { name: `Открыть план ${planId}`, exact: true }).click();
  await page.getByRole('link', { name: 'Метрики', exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`${planPath}/climate-metrics$`));
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Климатические метрики' })).toBeVisible();
  await page.goBack();
  await expect(page.getByText('Территории: Северный лес', { exact: true })).toBeVisible();
  await page.goForward();
  await expect(page.getByRole('heading', { name: 'Климатические метрики' })).toBeVisible();
});

test('§3.3 shared keyboard navigation has visible focus and activates the real profile route', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Управление сезонами' })).toBeVisible();
  const links = ['Долина Фей', 'Сезоны', 'Журнал аудита', 'Профиль и безопасность'];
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
  const form = page.getByRole('form', { name: 'Ручное наблюдение' });
  await expect(form.getByRole('button')).toBeEnabled();
  await page.getByLabel('Территория наблюдения').fill('Северный лес');
  await page.getByLabel('Источник наблюдения', { exact: true }).fill('synthetic-manual');
  await page.getByLabel('Версия источника', { exact: true }).fill('fixture-v1');
  await page.getByLabel('Время наблюдения', { exact: true }).fill('2027-03-01T12:00');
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
  await expect(page.getByRole('region', { name: 'История метрик' }).getByText('18.5', { exact: true })).toBeVisible();
  await page.reload();
  await expect(page.getByRole('region', { name: 'История метрик' }).getByText('18.5', { exact: true })).toBeVisible();
});

// §5.2.4 step 3: compare actual painted styles, not class names or a fixed palette.
test('UR-03 dashboard critical warning is visually distinct from ordinary summary text', async ({ page }) => {
  await page.goto(planPath);
  const summary = page.getByRole('region', { name: 'Оперативная сводка' });
  const warning = summary.getByRole('alert');
  await expect(warning).toContainText('Открыт критический инцидент');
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
  await expect(warning.getByText('Критическое операционное условие', { exact: true })).toBeVisible();
});

test('UR-03 incident journal gives the critical condition distinct visual emphasis', async ({ page }) => {
  const options = { critical: false };
  await installSyntheticApi(page, 'MAGIC_ANOMALY_CONTROLLER', options);
  await page.goto(`${planPath}/incidents`);
  const condition = page.getByRole('complementary', { name: 'Критическое операционное условие' });
  await expect(condition.getByRole('heading')).toHaveText('Критическое операционное условие отсутствует');
  const paint = element => [element, element.querySelector('h2')].map(node => {
    const style = getComputedStyle(node);
    return { background: style.backgroundColor, color: style.color, border: style.borderTopColor,
      borderWidth: style.borderTopWidth, weight: style.fontWeight, size: style.fontSize,
      outline: style.outlineStyle, shadow: style.boxShadow, decoration: style.textDecorationLine };
  });
  const ordinary = await condition.evaluate(paint);
  options.critical = true;
  await page.getByRole('button', { name: 'Обновить операционные данные' }).click();
  await expect(condition.getByRole('heading')).toHaveText('Критическое операционное условие активно');
  await unobstructed(condition.getByRole('heading'));
  expect(await condition.evaluate(paint), 'Critical state must change visual emphasis, not only wording').not.toEqual(ordinary);
});

test('§5.2.4/3 dashboard reread updates the visible control values without changing plan status', async ({ page }) => {
  const options = { dashboardValue: 18 };
  await installSyntheticApi(page, 'CHIEF_GUARDIAN', options);
  await page.goto(planPath);
  const summary = page.getByRole('region', { name: 'Оперативная сводка' });
  await expect(page.getByText('Активен (ACTIVE)', { exact: true })).toBeVisible();
  await expect(summary.getByText('Подготовить северную поляну', { exact: true })).toBeVisible();
  await expect(summary.getByText('CRITICAL — Синтетический сбой контура', { exact: true })).toBeVisible();
  await expect(summary.getByText('Температура: 18 °C', { exact: true })).toBeVisible();
  options.dashboardValue = 19;
  await summary.getByRole('button', { name: 'Обновить сводку' }).click();
  await expect(summary.getByText('Температура: 19 °C', { exact: true })).toBeVisible();
  await expect(summary.getByText('Температура: 18 °C', { exact: true })).toHaveCount(0);
  await expect(page.getByText('Активен (ACTIVE)', { exact: true })).toBeVisible();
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
  await page.getByRole('link', { name: `Открыть план ${planId}`, exact: true }).click();
  await page.getByRole('link', { name: 'Ритуал', exact: true }).click();
  for (const [attempt, result] of [[1, 'FAILED'], [2, 'SUCCESS']]) {
    const article = page.getByRole('article').filter({ has: page.getByRole('heading', { name: `Попытка ${attempt} · ${result}`, exact: true }) });
    await unobstructed(article.getByRole('heading', { name: `Попытка ${attempt} · ${result}`, exact: true }));
    const session = sessions.find(item => item.attempt === attempt);
    await expect(article.locator('ul').getByRole('listitem')).toHaveText(session.participants
      .map(item => `${item.fairyId} · ${item.role} · ${item.confirmedAt}`));
    await expect(article.locator('ol').getByRole('listitem')).toHaveText(session.events
      .map(event => `${event.occurredAt} · ${event.type} · ${event.payload} · ${event.actorId}`));
  }
  await unobstructed(page.getByText('CONTOUR_UNSTABLE · Контур нестабилен. Требуется проверка.', { exact: true }));
  await expect(page.getByRole('button', { name: 'Начать ритуал', exact: true })).toBeDisabled();
  await expect(page.getByRole('button', { name: 'Записать событие', exact: true })).toHaveCount(0);
});
