import { test, expect } from './browser-test.mjs';
import { installFormApi, formIncidentId, participantId, formEditToken } from './form-api.mjs';
import { planPath, planId, taskId, actorId } from './synthetic-api.mjs';

// §5.2.4 steps 4/7 form inventory, including text editors outside <form>:
// UC-1 planning create/edit; UC-2 review return/condition; UC-3 task create/edit,
// assignment/provision/execution and pollen request/confirm/reject/amend/consumption;
// UC-4 incident register/resolve/reopen/classify, correction create/progress,
// manual metric/import and ritual event/failure/condition evidence; UC-5 report
// generation/presentation; shared login/registration/credentials and query inputs.
// Read-only directory/task/incident/participant searches have length caps or fixed
// options, not a save operation. Interval filters and UUID navigation are below.
// Execution history and condition-evidence reread are explicit UI/API residuals.
const selects = new Set(['season-type', 'Статус задачи', 'Исполнитель назначения', 'Статус назначения',
  'Новая тяжесть', 'Связанный инцидент', 'Новый статус коррекции', 'Метрика наблюдения', 'Событие выполнения']);
const textareas = new Set(['Целевые территории', 'Описание задачи', 'Наблюдения источника (JSON)',
  'Комментарий к решению', 'Данные события', 'Причина отказа', 'Результат выполнения']);
const label = (page, name) => selects.has(name) ? page.getByRole('combobox', { name, exact: true })
  : textareas.has(name) ? page.getByRole('textbox', { name, exact: true }) : page.getByLabel(name, { exact: true });
async function fill(page, values) {
  for (const [name, value] of Object.entries(values)) await label(page, name).fill(value);
}
async function retained(page, values) {
  for (const [name, value] of Object.entries(values)) await expect(label(page, name)).toHaveValue(value);
}
async function invalidRequired(page, name) {
  await expect(label(page, name)).toBeFocused();
  expect(await label(page, name).evaluate(element => ({ valid: element.validity.valid,
    missing: element.validity.valueMissing, message: Boolean(element.validationMessage) })))
    .toEqual({ valid: false, missing: true, message: true });
}
async function noWrites(api) {
  expect(api.attempts, 'client-invalid input must not send a command').toEqual([]);
  expect(api.persisted, 'client-invalid input must not persist a command').toEqual([]);
}
async function submit(page, api, button, count = 1) {
  const response = page.waitForResponse(response => response.request().method() !== 'GET'
    && response.url().includes('/api/') && !response.url().endsWith('/auth/csrf'));
  await page.getByRole('button', { name: button, exact: true }).click();
  expect((await response).ok(), 'successful response required, not just request dispatch').toBe(true);
  await expect.poll(() => api.persisted.length).toBe(count);
  expect(api.persisted.at(-1).csrf).toBe('synthetic-csrf');
  return api.persisted.at(-1).body;
}
async function reread(page, suffix) {
  // A command refresh can still be in flight when reload starts. Observe only
  // requests from the new document, not a response from the discarded document.
  let committed = false;
  const reads = new Set();
  const navigation = frame => { if (frame === page.mainFrame()) committed = true; };
  const request = request => {
    if (committed && request.method() === 'GET' && new URL(request.url()).pathname === `/api${suffix}`) reads.add(request);
  };
  page.on('framenavigated', navigation);
  page.on('request', request);
  const data = page.waitForResponse(response => reads.has(response.request())).then(response => response.json());
  try {
    const [result] = await Promise.all([data, page.reload()]);
    return result;
  } finally {
    page.off('framenavigated', navigation);
    page.off('request', request);
  }
}
async function definitionList(region, expected) {
  for (const [name, value] of Object.entries(expected)) {
    await expect(region.locator('dt').filter({ hasText: new RegExp(`^${name}$`) })
      .locator('xpath=following-sibling::dd[1]')).toHaveText(String(value));
  }
}
async function trace(api, scenario) {
  await test.info().attach('form-contract-evidence', { contentType: 'application/json',
    body: JSON.stringify({ scenario, route: test.info().title, attempts: api.attempts,
      persistedWrites: api.persisted }, null, 2) });
}

for (const mode of ['create', 'edit']) {
  test(`§5.2.4/4,7 planning ${mode}: invalid territory, one-field correction and complete reread`, async ({ page }) => {
    const api = await installFormApi(page, 'FAIRY_PLANNER');
    await page.goto('/season-plans/new');
    if (mode === 'edit') {
      await submit(page, api, 'Сохранить новый черновик');
      await expect(page).toHaveURL(`${planPath}/edit`);
      await expect(label(page, 'Целевые территории')).toBeEnabled();
      api.attempts.length = 0; api.persisted.length = 0;
    }
    const valid = { 'Период сезона: начало': '2027-03-01T00:00:00', 'Период сезона: окончание': '2027-06-01T00:00:00',
      'Окно запуска: начало': '2027-03-01T09:00:00', 'Окно запуска: окончание': '2027-03-05T18:00:00',
      'Окно завершения: начало': '2027-05-30T09:00:00', 'Окно завершения: окончание': '2027-05-31T18:00:00',
      'Окно 1: начало': '2027-03-01T09:00:00', 'Окно 1: окончание': '2027-03-05T18:00:00',
      'Параметры природных явлений: ключ 1': 'blooming', 'blooming: значение 1': 'synthetic-early',
      'Целевые климатические метрики: ключ 1': 'temperature', 'temperature: значение 1': '14.5',
      'Целевые климатические метрики: ключ 2': 'humidity', 'humidity: значение 2': '61',
      'Целевые климатические метрики: ключ 3': 'pollen_density', 'pollen_density: значение 3': '1.5' };
    await fill(page, valid);
    await label(page, 'season-type').selectOption('SUMMER');
    await label(page, 'Целевые территории').fill('');
    const button = mode === 'create' ? 'Сохранить новый черновик' : 'Обновить текущий черновик';
    await page.getByRole('button', { name: button, exact: true }).click();
    await expect(page.getByRole('alert').filter({ hasText: /^Исправьте значения в форме\.$/ })).toHaveText('Исправьте значения в форме.');
    await expect(page.getByText('Укажите хотя бы одну территорию.', { exact: true })).toBeVisible();
    await expect(label(page, 'Целевые территории')).toHaveAttribute('aria-invalid', 'true');
    await noWrites(api); await retained(page, valid);
    await expect(label(page, 'season-type')).toHaveValue('SUMMER');
    await label(page, 'Целевые территории').fill('Синтетический лес, Синтетическая долина');
    const body = await submit(page, api, button);
    if (mode === 'edit') expect(api.persisted.at(-1).editToken).toBe(formEditToken);
    expect(body).toEqual({ seasonType: 'SUMMER', targetTerritories: ['Синтетический лес', 'Синтетическая долина'],
      timeWindows: [{ start: valid['Окно 1: начало'], end: valid['Окно 1: окончание'] }],
      schedule: { seasonPeriod: { start: valid['Период сезона: начало'], end: valid['Период сезона: окончание'] },
        launchWindow: { start: valid['Окно запуска: начало'], end: valid['Окно запуска: окончание'] },
        completionWindow: { start: valid['Окно завершения: начало'], end: valid['Окно завершения: окончание'] } },
      naturalPhenomenonParameters: { blooming: 'synthetic-early' },
      targetClimateMetrics: { temperature: 14.5, humidity: 61, pollen_density: 1.5 } });
    await expect(page).toHaveURL(`${planPath}/edit`);
    await expect(label(page, 'Целевые территории')).toBeEnabled();
    await reread(page, `${planPath}/material-history`);
    await retained(page, { ...valid, 'Целевые территории': body.targetTerritories.join(', '), 'season-type': body.seasonType });
    await trace(api, `planning ${mode}; all editable fields reread`);
  });
}

for (const mode of ['create', 'edit']) {
  test(`§5.2.4/4,7 task ${mode}: missing title, preserved inputs and full task reread`, async ({ page }) => {
    const api = await installFormApi(page, 'TALENT_COORDINATOR');
    await page.goto(`${planPath}/tasks`);
    await page.getByRole('button', { name: mode === 'create' ? 'Новая задача' : `Изменить ${api.fixtures.task.title}`, exact: true }).click();
    const valid = { 'Описание задачи': 'Синтетическое описание', 'Категория задачи': 'WEATHER',
      'Требуемый талант': 'GROWTH', 'Начало задачи': '2027-03-01T12:00:00Z', 'Окончание задачи': '2027-03-02T12:00:00Z' };
    await fill(page, { ...valid, 'Название задачи': '' });
    await label(page, 'Статус задачи').selectOption('READY');
    const button = mode === 'create' ? 'Создать задачу' : 'Сохранить задачу';
    await page.getByRole('button', { name: button, exact: true }).click();
    await invalidRequired(page, 'Название задачи'); await noWrites(api); await retained(page, valid);
    await label(page, 'Название задачи').fill('Синтетическая задача формы');
    const body = await submit(page, api, button);
    expect(body).toEqual({ title: 'Синтетическая задача формы', description: valid['Описание задачи'],
      category: valid['Категория задачи'], requiredTalent: valid['Требуемый талант'], status: 'READY',
      timeWindow: { start: valid['Начало задачи'], end: valid['Окончание задачи'] } });
    const data = await reread(page, `${planPath}/tasks/page`);
    const write = api.persisted.at(-1);
    expect({ path: write.path, method: write.method }).toEqual(mode === 'create'
      ? { path: `${planPath}/tasks`, method: 'POST' } : { path: `/tasks/${taskId}`, method: 'PATCH' });
    expect(data.items).toHaveLength(mode === 'create' ? 3 : 2);
    expect(data.items).toContainEqual(api.fixtures.pollenTask);
    const saved = data.items.find(task => task.title === body.title);
    expect(saved).toEqual({ ...body, id: expect.any(String), seasonPlanId: planId });
    if (mode === 'create') {
      expect(saved.id).not.toBe(taskId);
      expect(data.items).toContainEqual(api.fixtures.task);
    } else expect(saved.id).toBe(taskId);
    const row = page.getByRole('row').filter({ hasText: body.title });
    for (const value of [saved.id, body.title, body.description, body.category, body.requiredTalent,
      body.status, body.timeWindow.start, body.timeWindow.end]) await expect(row).toContainText(value);
    await page.getByRole('button', { name: `Изменить ${body.title}`, exact: true }).click();
    await retained(page, { ...valid, 'Название задачи': body.title, 'Статус задачи': body.status });
    await trace(api, `task ${mode}; row and reopened editor`);
  });
}

test('§5.2.4/7 task server rejection is a request, not a persisted write; correction retains other fields', async ({ page }) => {
  const api = await installFormApi(page, 'TALENT_COORDINATOR');
  await page.goto(`${planPath}/tasks`);
  await page.getByRole('button', { name: `Изменить ${api.fixtures.task.title}`, exact: true }).click();
  const before = { 'Название задачи': api.fixtures.task.title, 'Описание задачи': api.fixtures.task.description,
    'Категория задачи': api.fixtures.task.category, 'Требуемый талант': api.fixtures.task.requiredTalent,
    'Начало задачи': api.fixtures.task.timeWindow.start, 'Статус задачи': 'READY' };
  await label(page, 'Окончание задачи').fill('2027-02-01T12:00:00Z');
  api.rejectNext(`/tasks/${taskId}`, 'timeWindow', 'Начало должно быть раньше окончания.');
  await page.getByRole('button', { name: 'Сохранить задачу', exact: true }).click();
  await expect(page.getByRole('alert').filter({ hasText: /^timeWindow/ })).toContainText('Начало должно быть раньше окончания.');
  expect(api.attempts).toHaveLength(1); expect(api.persisted).toEqual([]);
  await retained(page, before);
  await label(page, 'Окончание задачи').fill('2027-03-03T12:00:00Z');
  const body = await submit(page, api, 'Сохранить задачу');
  const data = await reread(page, `${planPath}/tasks/page`);
  expect(data.items[0]).toEqual({ ...body, id: taskId, seasonPlanId: planId });
  await page.getByRole('button', { name: `Изменить ${body.title}`, exact: true }).click();
  await retained(page, { ...before, 'Окончание задачи': body.timeWindow.end });
  await trace(api, 'server-only rejection; one rejected attempt, one persisted write');
});

test('§5.2.4/4,7 assignment: required role, retained participant/status and complete assignment reread', async ({ page }) => {
  const api = await installFormApi(page, 'TALENT_COORDINATOR');
  await page.goto(`${planPath}/tasks`);
  await page.getByRole('button', { name: `Назначения ${api.fixtures.task.title}`, exact: true }).click();
  await label(page, 'Исполнитель назначения').selectOption(participantId);
  await page.getByRole('button', { name: 'Назначить исполнителя', exact: true }).click();
  await invalidRequired(page, 'Роль назначения'); await noWrites(api);
  await retained(page, { 'Исполнитель назначения': participantId, 'Статус назначения': 'PROPOSED' });
  await label(page, 'Роль назначения').fill('RITUAL_LEAD');
  const body = await submit(page, api, 'Назначить исполнителя');
  expect(body).toEqual({ fairyId: participantId, role: 'RITUAL_LEAD', talent: 'GROWTH', status: 'PROPOSED' });
  const data = await reread(page, `/tasks/${taskId}/assignments`);
  expect(data[0]).toMatchObject(body);
  const cell = page.getByRole('cell').filter({ hasText: `${body.fairyId} / ${body.role} / ${body.talent} / ${body.status}` });
  await expect(cell).toBeVisible();
  expect(data[0].magicTaskId).toBe(taskId);
  expect(Object.hasOwn(data[0], 'confirmedAt')).toBe(false);
  await trace(api, 'assignment; all four editable/derived fields reread; ID and timestamp not rendered by coordinator list');
});

test('§5.2.4/4,7 participant provision: required name, retained availability/talents and directory reread', async ({ page }) => {
  const api = await installFormApi(page, 'TALENT_COORDINATOR');
  await page.goto(`${planPath}/tasks`);
  await page.getByRole('button', { name: 'Добавить участника', exact: true }).click();
  const valid = { 'ID участника': 'synthetic-new-participant', 'Таланты участника': 'GROWTH, WATER',
    'ID учётной записи': '', 'Доступен с': '2027-03-01T12:00:00Z', 'Доступен до': '2027-03-03T12:00:00Z' };
  await fill(page, valid);
  await page.getByRole('button', { name: 'Сохранить участника', exact: true }).click();
  await invalidRequired(page, 'Имя участника'); await noWrites(api); await retained(page, valid);
  await label(page, 'Имя участника').fill('Новая синтетическая фея');
  const body = await submit(page, api, 'Сохранить участника');
  expect(body).toEqual({ accountId: null, participant: { id: valid['ID участника'], displayName: 'Новая синтетическая фея',
    talents: ['GROWTH', 'WATER'], availability: [{ start: valid['Доступен с'], end: valid['Доступен до'] }] } });
  await page.reload();
  const response = page.waitForResponse(response => new URL(response.url()).pathname === '/api/work-participants');
  await page.getByRole('button', { name: `Назначения ${api.fixtures.task.title}`, exact: true }).click();
  const data = await (await response).json();
  expect(data).toContainEqual(body.participant);
  await label(page, 'Исполнитель назначения').selectOption(body.participant.id);
  await expect(label(page, 'Исполнитель назначения').locator('option:checked')).toHaveText(body.participant.displayName);
  const section = page.getByRole('heading', { name: `Назначения: ${api.fixtures.task.title}`, exact: true }).locator('..');
  for (const value of [body.participant.id, ...body.participant.talents, ...Object.values(body.participant.availability[0])]) await expect(section).toContainText(value);
  await trace(api, 'participant directory reread; account link not observable in this UI');
});

const responseScenarios = [
  { name: 'register incident', form: 'Регистрация инцидента', button: 'Зарегистрировать', missing: 'Причина', correction: 'Синтетическая причина',
    values: { 'Последствия': 'Синтетические последствия' }, kind: 'REGISTER' },
  { name: 'resolve incident', form: 'Обработка инцидента', button: 'Устранить инцидент', missing: 'Основание обработки', correction: 'Контур восстановлен', values: {}, kind: 'RESOLVE' },
  { name: 'reopen incident', form: 'Обработка инцидента', button: 'Открыть повторно', missing: 'Основание обработки', correction: 'Сбой повторился', values: {}, kind: 'REOPEN', options: { incidentStatus: 'RESOLVED' } },
  { name: 'classify incident', form: 'Изменение тяжести', button: 'Изменить тяжесть', missing: 'Причина изменения тяжести', correction: 'Влияние подтверждено', values: {}, selects: { 'Новая тяжесть': 'HIGH' }, kind: 'CLASSIFY' },
  { name: 'create correction', form: 'Новая коррекция', button: 'Создать коррекцию', missing: 'Описание коррекции', correction: 'Синтетическая коррекция',
    values: { 'Ответственный (идентификатор)': actorId, 'Срок': '2027-03-03T12:00' }, selects: { 'Связанный инцидент': formIncidentId }, kind: 'CREATE_CORRECTION' },
  { name: 'progress correction', form: 'Изменение коррекции', button: 'Изменить коррекцию', missing: 'Основание перехода', correction: 'Работа начата',
    values: {}, selects: { 'Новый статус коррекции': 'IN_PROGRESS' }, kind: 'PROGRESS', options: { correction: true } }
];
for (const scenario of responseScenarios) {
  test(`§5.2.4/4,7 ${scenario.name}: invalid, retained fields, correction and complete history reread`, async ({ page }) => {
    const api = await installFormApi(page, 'CHIEF_GUARDIAN', { planStatus: 'ACTIVE', ...scenario.options });
    await page.goto(`${planPath}/incidents`);
    const form = page.getByRole('form', { name: scenario.form, exact: true });
    await expect(form.getByRole('button')).toBeEnabled();
    await fill(page, scenario.values);
    for (const [name, value] of Object.entries(scenario.selects ?? {})) await label(page, name).selectOption(value);
    await form.getByRole('button', { name: scenario.button, exact: true }).click();
    await invalidRequired(page, scenario.missing); await noWrites(api);
    await retained(page, { ...scenario.values, ...scenario.selects });
    await label(page, scenario.missing).fill(scenario.correction);
    const body = await submit(page, api, scenario.button);
    expect(body).toMatchObject({ kind: scenario.kind, planId, operationId: expect.any(String) });
    expect(api.persisted.at(-1)).toMatchObject({ path: `${planPath}/response-commands`, method: 'POST' });
    if (scenario.kind === 'REGISTER') expect(body).toMatchObject({ type: 'CLIMATE', cause: scenario.correction, consequences: scenario.values['Последствия'] });
    else if (scenario.kind === 'CREATE_CORRECTION') expect(body).toMatchObject({ incidentId: formIncidentId,
      description: scenario.correction, owner: actorId, deadline: '2027-03-03T12:00:00.000Z' });
    else expect(body.reason).toBe(scenario.correction);
    const data = await reread(page, `${planPath}/response-history/page`);
    const change = data.items.find(change => change.command.operationId === body.operationId);
    expect(change.command).toEqual(body);
    const history = page.getByRole('region', { name: 'История обработки', exact: true });
    await history.getByText('Команда и сохранённый результат', { exact: true }).click();
    await expect(history.locator('pre')).toHaveText(JSON.stringify({ command: change.command, incident: change.incident, correction: change.correction }, null, 2));
    await definitionList(history, { 'Операция': body.operationId, 'Пользователь': change.actorId, 'Время': change.recordedAt,
      'Версия политики': change.policyVersion, ...(body.reason ? { 'Основание': body.reason } : {}) });
    if (change.incident) {
      const incident = change.incident;
      if (scenario.kind === 'RESOLVE') expect(incident.status).toBe('RESOLVED');
      if (scenario.kind === 'REOPEN') expect(incident.status).toBe('OPEN');
      if (scenario.kind === 'CLASSIFY') expect(incident.severity).toBe('HIGH');
      const region = page.getByRole('region', { name: 'Инциденты', exact: true });
      const article = region.getByRole('article').filter({ has: page.getByText(incident.id, { exact: true }) });
      if (scenario.kind === 'REGISTER') {
        expect(incident.id).not.toBe(formIncidentId);
        await expect(region.getByRole('article')).toHaveCount(2);
        await expect(region.getByText(formIncidentId, { exact: true })).toBeVisible();
      }
      await expect(article.getByRole('heading', { level: 3 })).toHaveText(`${incident.type} — ${incident.severity} — ${incident.status}`);
      await definitionList(article, { 'Идентификатор': incident.id, 'Причина': incident.cause, 'Последствия': incident.consequences,
        'Зарегистрировал': incident.openedBy, 'Открыт': incident.openedAt });
    }
    if (change.correction) {
      const correction = change.correction;
      expect(correction.status).toBe(scenario.kind === 'PROGRESS' ? 'IN_PROGRESS' : 'OPEN');
      const region = page.getByRole('region', { name: 'Коррекции', exact: true });
      await expect(region.getByRole('heading', { level: 3 })).toHaveText(correction.description);
      await definitionList(region, { 'Идентификатор коррекции': correction.id, 'Инцидент': correction.incidentId ?? 'Без инцидента',
        'Ответственный': correction.owner, 'Срок': correction.deadline, 'Статус': correction.status,
        'Ключ дедупликации': correction.deduplicationKey,
        ...(correction.cancellationReason ? { 'Сохранённое основание перехода': correction.cancellationReason } : {}) });
    }
    await trace(api, scenario.name);
  });
}

async function measurementReread(page, body, expectedScore) {
  const data = await reread(page, `${planPath}/measurements/page`);
  expect(data.items).toHaveLength(1);
  const { metric, evidence, assessment } = data.items[0];
  expect(assessment).toEqual({ score: expectedScore, deviating: false, critical: false });
  expect(evidence.observation).toEqual(body);
  expect(metric).toMatchObject({ definition: body.metric.toUpperCase(), value: body.value, unit: body.unit,
    source: body.source, sourceEventId: body.eventId, observedAt: body.observedAt });
  const history = page.getByRole('region', { name: 'История метрик' });
  await expect(history.getByRole('heading', { level: 3 })).toHaveText('Температура');
  await definitionList(history, { 'Идентификатор': metric.id, 'Значение': body.value, 'Единица': body.unit,
    'Цель': metric.target, 'Допуск': metric.tolerance, 'Источник': body.source, 'Событие источника': body.eventId,
    'Время наблюдения': body.observedAt, 'Сохранённая оценка отклонения': assessment.score,
    'Отклонение': assessment.deviating ? 'Да' : 'Нет', 'Критическое отклонение': assessment.critical ? 'Да' : 'Нет',
    'Территория': body.territory, 'Версия источника': body.sourceVersion, 'Получено': evidence.receivedAt,
    'Пользователь': evidence.actorId, 'Ревизия целей': evidence.targetRevision,
    'Версия правила': evidence.ruleVersion, 'Версия политики': evidence.policyVersion });
}

test('TC-11-5 §5.2.4/4,7 manual metric: one invalid field and all observation/evidence values reread', async ({ page }) => {
  const api = await installFormApi(page, 'CLIMATE_BALANCER', { planStatus: 'ACTIVE' });
  await page.goto(`${planPath}/climate-metrics`);
  const values = { 'Территория наблюдения': 'Северный лес', 'Источник наблюдения': 'synthetic-manual-form',
    'Версия источника': 'form-v2', 'Время наблюдения': '2027-03-02T12:34' };
  await fill(page, values);
  await page.getByRole('button', { name: 'Сохранить наблюдение', exact: true }).click();
  await invalidRequired(page, 'Значение'); await noWrites(api); await retained(page, values);
  await expect(label(page, 'Метрика наблюдения')).toHaveValue('temperature');
  await label(page, 'Значение').fill('19.75');
  const body = await submit(page, api, 'Сохранить наблюдение');
  expect(body).toEqual({ territory: values['Территория наблюдения'], source: values['Источник наблюдения'],
    sourceVersion: values['Версия источника'], metric: 'temperature', unit: 'CELSIUS', value: 19.75,
    observedAt: '2027-03-02T12:34:00.000Z', eventId: expect.any(String) });
  await measurementReread(page, body, 0.875);
  await trace(api, 'TC-11-5 full observation and all rendered provenance/assessment fields');
});

test('§5.2.4/4,7 metric import: correct one JSON field without losing other observation data', async ({ page }) => {
  const api = await installFormApi(page, 'CLIMATE_BALANCER', { planStatus: 'ACTIVE' });
  await page.goto(`${planPath}/climate-metrics`);
  const observation = { territory: 'Северный лес', source: 'synthetic-import-form', eventId: 'form-observation-1',
    sourceVersion: 'form-import-v2', metric: 'temperature', unit: 'CELSIUS', value: 'not-a-number', observedAt: '2027-03-02T10:15:00Z' };
  const input = label(page, 'Наблюдения источника (JSON)');
  await input.fill(JSON.stringify([observation]));
  await page.getByRole('button', { name: 'Импортировать', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('JSON: проверьте источник, eventId, версию, территорию, метрику, единицу, значение и время с часовым поясом.');
  await noWrites(api); await expect(input).toHaveValue(JSON.stringify([observation]));
  const corrected = { ...observation, value: 17.125 };
  await input.fill(JSON.stringify([corrected]));
  const body = await submit(page, api, 'Импортировать');
  expect(body).toEqual({ observations: [corrected] });
  await measurementReread(page, body.observations[0], 0.4375);
  await trace(api, 'import value corrected; complete observation/evidence reread');
});

test('§5.2.4/4,7 shared login: required password, retained username and session reread', async ({ page }) => {
  const api = await installFormApi(page, 'FAIRY_PLANNER', { loggedOut: true });
  await page.goto('/');
  await label(page, 'Имя пользователя').fill('synthetic-user');
  await page.getByRole('button', { name: 'Войти', exact: true }).click();
  await invalidRequired(page, 'Пароль'); await noWrites(api);
  await retained(page, { 'Имя пользователя': 'synthetic-user' });
  await label(page, 'Пароль').fill('synthetic-password-12');
  const body = await submit(page, api, 'Войти');
  expect(body).toEqual({ username: 'synthetic-user', password: 'synthetic-password-12' });
  const user = await reread(page, '/auth/me');
  expect(user.username).toBe(body.username);
  await expect(page.getByRole('banner').first()).toContainText(user.displayName);
  await page.getByRole('link', { name: 'Профиль и безопасность', exact: true }).click();
  await expect(label(page, 'Имя пользователя')).toHaveValue(user.username);
  await expect(label(page, 'Текущий пароль')).toHaveValue('');
  await expect(label(page, 'Новый пароль')).toHaveValue('');
  await trace(api, 'login; session identity reread, passwords not exposed by read contract');
});

test('§5.2.4/4,7 shared registration: invalid password, preserved name/roles and new identity reread', async ({ page }) => {
  const api = await installFormApi(page, 'CHIEF_GUARDIAN');
  await page.goto('/admin/users');
  const values = { 'Имя пользователя': 'synthetic-created-user', 'Отображаемое имя': 'Синтетическая новая фея' };
  await fill(page, { ...values, 'Пароль': 'short' });
  await page.getByRole('checkbox', { name: 'Планировщик сезона', exact: true }).check();
  await page.getByRole('button', { name: 'Создать пользователя', exact: true }).click();
  await expect(page.getByText('Пароль должен содержать не менее 12 символов и не более 72 байт UTF-8.', { exact: true })).toBeVisible();
  await noWrites(api); await retained(page, values);
  await expect(page.getByRole('checkbox', { name: 'Планировщик сезона', exact: true })).toBeChecked();
  await label(page, 'Пароль').fill('synthetic-created-password');
  const body = await submit(page, api, 'Создать пользователя');
  expect(body).toEqual({ username: values['Имя пользователя'], displayName: values['Отображаемое имя'],
    roles: ['FAIRY_PLANNER'], password: 'synthetic-created-password' });
  await expect(page.getByRole('status')).toContainText('Пользователь создан.');
  await submit(page, api, 'Выйти', 2);
  await fill(page, { 'Имя пользователя': body.username, 'Пароль': body.password });
  await submit(page, api, 'Войти', 3);
  const user = await reread(page, '/auth/me');
  expect(user).toMatchObject({ username: body.username, displayName: body.displayName, roles: body.roles });
  await expect(page.getByRole('banner').first()).toContainText(`${body.displayName} · Планировщик сезона`);
  await page.getByRole('link', { name: 'Профиль и безопасность', exact: true }).click();
  await expect(label(page, 'Имя пользователя')).toHaveValue(body.username);
  await trace(api, 'registration; new identity reread through login, no invented user-list endpoint');
});

test('§5.2.4/4,7 shared credentials: invalid new password, retained valid fields and reauthentication reread', async ({ page }) => {
  const api = await installFormApi(page, 'FAIRY_PLANNER');
  await page.goto('/profile/security');
  const valid = { 'Текущий пароль': 'synthetic-password-12', 'Имя пользователя': 'synthetic-renamed-user' };
  await fill(page, { ...valid, 'Новый пароль': 'short' });
  await page.getByRole('button', { name: 'Сохранить учетные данные', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveText('Пароль должен содержать не менее 12 символов и не более 72 байт UTF-8.');
  await noWrites(api); await retained(page, valid);
  await label(page, 'Новый пароль').fill('synthetic-new-password');
  const body = await submit(page, api, 'Сохранить учетные данные');
  expect(body).toEqual({ currentPassword: valid['Текущий пароль'], username: valid['Имя пользователя'], newPassword: 'synthetic-new-password' });
  await expect(page.getByRole('heading', { name: 'Вход в систему', exact: true })).toBeVisible();
  await fill(page, { 'Имя пользователя': body.username, 'Пароль': body.newPassword });
  await submit(page, api, 'Войти', 2);
  const user = await reread(page, '/auth/me');
  expect(user.username).toBe(body.username);
  await expect(label(page, 'Имя пользователя')).toHaveValue(body.username);
  await expect(label(page, 'Текущий пароль')).toHaveValue('');
  await expect(label(page, 'Новый пароль')).toHaveValue('');
  await trace(api, 'credentials; 204 invalidates session, updated username reread after login');
});

for (const scenario of [
  { name: 'metric', path: `${planPath}/climate-metrics`, from: 'От', to: 'До', button: 'Применить фильтр',
    endpoint: `${planPath}/measurements/page`, message: 'Начало интервала должно быть раньше конца.', values: { 'Территория фильтра': 'Синтетический лес' } },
  { name: 'audit', path: `${planPath}/audit-log`, from: 'С даты', to: 'До даты', button: 'Применить фильтры',
    endpoint: '/audit-log', message: 'Начало периода должно быть раньше конца.', values: { 'Объект': planId, 'Пользователь': actorId } }
]) {
  test(`§5.2.4/4 shared read-only ${scenario.name} interval filter: invalid range, correction and query reread`, async ({ page }) => {
    const api = await installFormApi(page, 'CHIEF_GUARDIAN');
    await page.goto(scenario.path);
    await expect(page.getByRole('button', { name: scenario.button, exact: true })).toBeEnabled();
    await fill(page, { ...scenario.values, [scenario.from]: '2027-03-01T10:00', [scenario.to]: '2027-02-28T10:00' });
    const reads = [];
    page.on('request', request => { if (new URL(request.url()).pathname === `/api${scenario.endpoint}`) reads.push(request.url()); });
    await page.getByRole('button', { name: scenario.button, exact: true }).click();
    await expect(page.getByRole('alert')).toContainText(scenario.message);
    await noWrites(api); expect(reads).toEqual([]);
    await retained(page, { ...scenario.values, [scenario.from]: '2027-03-01T10:00' });
    await label(page, scenario.to).fill('2027-03-03T10:00');
    const response = page.waitForResponse(response => new URL(response.url()).pathname === `/api${scenario.endpoint}`);
    await page.getByRole('button', { name: scenario.button, exact: true }).click();
    const accepted = await response;
    expect(accepted.ok()).toBe(true);
    const query = Object.fromEntries(new URL(accepted.url()).searchParams);
    expect(query).toMatchObject({ from: '2027-03-01T10:00:00.000Z', to: '2027-03-03T10:00:00.000Z' });
    await retained(page, { ...scenario.values, [scenario.from]: '2027-03-01T10:00', [scenario.to]: '2027-03-03T10:00' });
    expect(api.persisted).toEqual([]);
    await trace(api, 'read-only filter; GET query, not persisted state');
  });
}

// Disabled save controls prevent a command, but do not by themselves explain
// an invalid field. Keep that missing-feedback failure visible, then exercise
// correction and reread with soft assertions (never skip the success path).
async function blockedInvalid(page, api, button, field) {
  await expect(page.getByRole('button', { name: button, exact: true })).toBeDisabled();
  await label(page, field).press('Enter');
  await noWrites(api);
  const associated = await label(page, field).evaluate(element => [element.validationMessage,
    ...['aria-describedby', 'aria-errormessage'].flatMap(attribute => (element.getAttribute(attribute) ?? '')
      .split(/\s+/).filter(Boolean).map(id => document.getElementById(id)?.textContent ?? ''))].filter(Boolean));
  const messages = [...associated, ...await page.getByRole('alert').allTextContents()];
  const fieldTerms = {
    'Название новой версии': /назван|заголов|title/i, 'Комментарий к решению': /комментар|comment/i,
    'Требуемое подтверждение': /подтвержден|evidence/i, 'Тип события': /тип|type/i,
    'Причина отказа': /причин|failureMessage/i, 'Запрошенный объем, г': /об[ъь]ем|запрош|requested/i,
    'Подтвержденный объем, г': /об[ъь]ем|подтвержд|confirmed/i,
    'Причина / комментарий': /причин|комментар|comment/i, 'Расход, г': /расход|grams/i
  };
  expect.soft(messages.join(' '), `${field}: invalid input needs field-specific feedback, not only a disabled action`)
    .toMatch(fieldTerms[field] ?? /доказательств|evidence/i);
}

for (const mode of ['generate', 'presentation']) {
  test(`§5.2.4/4,7 report ${mode}: invalid title guard, correction and complete snapshot reread`, async ({ page }) => {
    const api = await installFormApi(page, 'FAIRY_PLANNER', { planStatus: 'ACTIVE' });
    await page.goto(`${planPath}/reports`);
    if (mode === 'presentation') {
      await label(page, 'Название новой версии').fill('Синтетический исходный отчёт');
      await submit(page, api, 'Сформировать новую версию');
      await expect(page.getByRole('heading', { name: 'Синтетический исходный отчёт', exact: true })).toBeVisible();
      api.attempts.length = 0; api.persisted.length = 0;
    }
    await label(page, 'Название новой версии').fill('   ');
    const button = mode === 'generate' ? 'Сформировать новую версию' : 'Создать версию представления';
    await blockedInvalid(page, api, button, 'Название новой версии');
    await label(page, 'Название новой версии').fill(`Синтетический отчёт ${mode}`);
    const body = await submit(page, api, button);
    expect(body.title).toBe(`Синтетический отчёт ${mode}`);
    if (mode === 'presentation') expect(body.sourceReportId).toBeTruthy();
    const version = mode === 'generate' ? 1 : 2;
    await expect(page.getByRole('heading', { name: body.title, exact: true })).toBeVisible();
    const report = await reread(page, `${planPath}/reports/versions/${version}`);
    expect(report.title).toBe(body.title);
    await expect(page.getByRole('heading', { name: body.title, exact: true })).toBeVisible();
    for (const text of [`Версия: ${report.version}`, `Состояние отчёта: ${report.status}`,
      `Создан: ${report.createdAt}. Автор: ${report.createdBy}.`]) await expect(page.getByText(text, { exact: true })).toBeVisible();
    const sources = page.getByRole('region', { name: 'Источники отчёта' });
    await expect(sources).toContainText(`План: ${report.seasonPlanId}. Отчёт: ${report.id}.`);
    await expect(sources).toContainText(`Тип сезона: ${report.snapshot.seasonType}. Версия каталога: ${report.snapshot.catalogVersion}. Ревизия данных: ${report.snapshot.materialRevision}.`);
    const fields = { 'Территории': 'territories', 'Природные явления': 'phenomena', 'Целевые метрики': 'targets',
      'Задачи и участие': 'tasks', 'Метрики и отклонения': 'metrics', 'Инциденты': 'incidents',
      'Корректирующие действия': 'actions', 'Ритуалы': 'rituals', 'Расход пыльцы': 'pollen' };
    for (const [summary, key] of Object.entries(fields)) {
      await expect(sources.locator('details').filter({ has: page.getByText(summary, { exact: true }) }).locator('pre'))
        .toHaveText(JSON.stringify(report.snapshot[key], null, 2));
    }
    await trace(api, `report ${mode}; complete rendered snapshot reread; missing invalid-title explanation is product failure`);
  });
}

for (const mode of ['return', 'approve condition']) {
  test(`§5.2.4/4,7 review ${mode}: invalid field guard, retained decision and plan reread`, async ({ page }) => {
    const api = await installFormApi(page, 'CHIEF_GUARDIAN', { planStatus: 'VERIFIED' });
    await page.goto(`${planPath}/review`);
    await expect(page.getByRole('heading', { name: 'Решение', exact: true })).toBeVisible();
    let body;
    if (mode === 'return') {
      await page.getByRole('textbox', { name: 'Комментарий к решению', exact: true }).fill('');
      await blockedInvalid(page, api, 'Вернуть на доработку', 'Комментарий к решению');
      await page.getByRole('textbox', { name: 'Комментарий к решению', exact: true }).fill('Синтетический возврат');
      body = await submit(page, api, 'Вернуть на доработку');
      expect(body).toEqual({ comment: 'Синтетический возврат' });
    } else {
      await page.getByRole('textbox', { name: 'Комментарий к решению', exact: true }).fill('Синтетическое утверждение');
      const valid = { 'Ключ условия': 'synthetic-contour', 'Название условия': 'Контур проверен' };
      await fill(page, valid);
      await blockedInvalid(page, api, 'Добавить условие', 'Требуемое подтверждение');
      await retained(page, valid);
      await expect(page.getByRole('textbox', { name: 'Комментарий к решению', exact: true })).toHaveValue('Синтетическое утверждение');
      await label(page, 'Требуемое подтверждение').fill('Синтетический акт');
      await page.getByRole('button', { name: 'Добавить условие', exact: true }).click();
      await noWrites(api);
      body = await submit(page, api, 'Утвердить план');
      expect(body).toEqual({ comment: 'Синтетическое утверждение', conditions: [{ key: 'synthetic-contour',
        displayText: 'Контур проверен', evidenceRequirement: 'Синтетический акт', ownerRole: 'TALENT_COORDINATOR' }] });
    }
    const plan = await reread(page, planPath);
    expect(plan.approvalComment).toBe(body.comment);
    expect(plan.status).toBe(mode === 'return' ? 'DRAFT' : 'APPROVED');
    const summary = page.getByRole('heading', { name: 'Сводка плана', exact: true }).locator('..');
    await expect(summary).toContainText(body.comment);
    for (const condition of body.conditions ?? []) {
      expect(plan.approvalConditions).toContainEqual(condition);
      await expect(summary).toContainText(`${condition.key}: ${condition.displayText} — ${condition.evidenceRequirement} (${condition.ownerRole})`);
    }
    await trace(api, `review ${mode}; no invented condition-evidence reread; missing invalid-field explanation is product failure`);
  });
}

for (const mode of ['event', 'failure']) {
  test(`§5.2.4/4,7 ritual ${mode}: invalid field guard, retained protocol and complete session reread`, async ({ page }) => {
    const api = await installFormApi(page, 'TALENT_COORDINATOR', { planStatus: 'RITUAL_READY', activeRitual: true });
    await page.goto(`${planPath}/ritual`);
    await expect(page.getByRole('heading', { name: 'Протокол текущей попытки', exact: true })).toBeVisible();
    let body;
    if (mode === 'event') {
      await page.getByRole('textbox', { name: 'Данные события', exact: true }).fill('Синтетические данные контура');
      await blockedInvalid(page, api, 'Записать событие', 'Тип события');
      await expect(page.getByRole('textbox', { name: 'Данные события', exact: true })).toHaveValue('Синтетические данные контура');
      await label(page, 'Тип события').fill('PREPARED');
      body = await submit(page, api, 'Записать событие');
      expect(body).toEqual({ type: 'PREPARED', payload: 'Синтетические данные контура' });
    } else {
      await label(page, 'Код отказа').fill('CONTOUR_UNSTABLE');
      await blockedInvalid(page, api, 'Завершить с отказом', 'Причина отказа');
      await expect(label(page, 'Код отказа')).toHaveValue('CONTOUR_UNSTABLE');
      await page.getByRole('textbox', { name: 'Причина отказа', exact: true }).fill('Синтетический контур нестабилен');
      body = await submit(page, api, 'Завершить с отказом');
      expect(body).toEqual({ failureCode: 'CONTOUR_UNSTABLE', failureMessage: 'Синтетический контур нестабилен' });
    }
    const sessions = await reread(page, `${planPath}/ritual-sessions`);
    const session = sessions[0];
    if (mode === 'event') expect(session.events[0]).toMatchObject(body);
    else expect(session).toMatchObject({ ...body, result: 'FAILED' });
    const article = page.getByRole('article');
    await expect(article.getByRole('heading', { level: 3 })).toHaveText(`Попытка ${session.attempt} · ${session.result ?? 'выполняется'}`);
    await expect(article).toContainText(`${session.id} · инициатор ${session.starter} · начало ${session.startedAt} · окончание ${session.completedAt ?? '—'}`);
    for (const participant of session.participants) await expect(article).toContainText(`${participant.fairyId} · ${participant.role} · ${participant.confirmedAt}`);
    for (const event of session.events) await expect(article).toContainText(`${event.occurredAt} · ${event.type} · ${event.payload} · ${event.actorId}`);
    if (session.failureCode) await expect(article).toContainText(`${session.failureCode} · ${session.failureMessage}`);
    await trace(api, `ritual ${mode}; all observable session fields reread; missing invalid-field explanation is product failure`);
  });
}

const pollenScenarios = [
  { name: 'request', button: 'Запросить резерв', field: 'Запрошенный объем, г', invalid: '-1', correction: '120.125', values: {}, options: { planStatus: 'APPROVED' } },
  { name: 'confirm', button: 'Подтвердить резерв', field: 'Подтвержденный объем, г', invalid: '-1', correction: '99.125', values: { 'Причина / комментарий': 'Синтетическое подтверждение' }, options: { pendingReservation: true } },
  { name: 'reject', button: 'Отклонить резерв', field: 'Причина / комментарий', invalid: '', correction: 'Синтетическая причина отказа', values: { 'Подтвержденный объем, г': '95' }, options: { pendingReservation: true } },
  { name: 'amend', button: 'Изменить объем', field: 'Запрошенный объем, г', invalid: '-1', correction: '125.25', values: { 'Причина / комментарий': 'Синтетическое изменение' }, options: {} },
  { name: 'consume', button: 'Записать расход', field: 'Расход, г', invalid: '-1', correction: '12.125', values: {}, options: { planStatus: 'ACTIVE' } }
];
for (const scenario of pollenScenarios) {
  test(`§5.2.4/4,7 pollen ${scenario.name}: invalid field guard, retained data and resource reread`, async ({ page }) => {
    const api = await installFormApi(page, 'POLLEN_GUARDIAN', scenario.options);
    await page.goto(`${planPath}/pollen`);
    await expect(page.getByRole('button', { name: 'Обновить', exact: true })).toBeEnabled();
    if (scenario.name === 'amend') {
      await expect(page.getByText('CONFIRMED', { exact: true })).toBeVisible();
      await expect(page.getByText(`Резерв ${api.fixtures.reservation.id} · запрошено 100 г`, { exact: true })).toBeVisible();
    }
    await fill(page, { ...scenario.values, [scenario.field]: scenario.invalid });
    await blockedInvalid(page, api, scenario.button, scenario.field);
    await retained(page, scenario.values);
    await label(page, scenario.field).fill(scenario.correction);
    const body = await submit(page, api, scenario.button);
    if (scenario.name === 'request' || scenario.name === 'amend') expect(body.requestedAmount).toBe(Number(scenario.correction));
    if (scenario.name === 'confirm') expect(body.confirmedAmount).toBe(Number(scenario.correction));
    if (scenario.name === 'reject') expect(body.comment).toBe(scenario.correction);
    if (scenario.name === 'amend') expect(body.reason).toBe(scenario.values['Причина / комментарий']);
    if (scenario.name === 'consume') expect(body.grams).toBe(Number(scenario.correction));
    const endpoint = scenario.name === 'consume' ? `${planPath}/pollen-usage` : `${planPath}/pollen-resources`;
    const data = await reread(page, endpoint);
    if (scenario.name === 'consume') {
      expect(data.actualGrams).toBe(body.grams);
      await expect(page.getByText(`Расход: ${data.actualGrams} / ${data.confirmedGrams} г · ${data.sourceVersion}`, { exact: true })).toBeVisible();
    } else {
      const saved = data.latest;
      expect(saved.status).toBe(scenario.name === 'confirm' ? 'CONFIRMED' : scenario.name === 'reject' ? 'REJECTED' : 'PENDING');
      if (body.requestedAmount) expect(saved.requestedAmount).toBe(body.requestedAmount);
      if (body.confirmedAmount) expect(saved.confirmedAmount).toBe(body.confirmedAmount);
      if (scenario.name === 'amend') {
        expect(saved.id).not.toBe(api.fixtures.reservation.id);
        expect(saved.confirmedAmount).toBeNull();
        expect(saved.comment).toBeNull();
        expect(data.authoritativeConfirmed).toMatchObject({ id: api.fixtures.reservation.id, status: 'CONFIRMED', confirmedAmount: 100 });
        expect(api.persisted.at(-1)).toMatchObject({ method: 'POST', path: `${planPath}/pollen-reservations/${api.fixtures.reservation.id}/amend` });
      } else if (body.comment) expect(saved.comment).toBe(body.comment);
      const region = page.getByRole('heading', { name: 'Ресурсы Древа Пыльцы', exact: true }).locator('..');
      await expect(region).toContainText(`Материальная ревизия: ${data.materialRevision}`);
      await expect(region.getByText(saved.status, { exact: true })).toBeVisible();
      await expect(region).toContainText(`Резерв ${saved.id} · запрошено ${saved.requestedAmount} г`);
      await expect(region).toContainText(saved.status === 'CONFIRMED' && saved.id === data.authoritativeConfirmed?.id ? `Обеспечение: ${saved.confirmedAmount} г` : 'Подтвержденное обеспечение отсутствует');
    }
    await trace(api, `pollen ${scenario.name}; complete observable resource values reread; comments not rendered; missing invalid-field explanation is product failure`);
  });
}

test('§5.2.4/4 task execution RESULT: client validation and corrected write; history UI reread unavailable', async ({ page }) => {
  // Synthetic precondition: personal confirmed assignment and prior START.
  const api = await installFormApi(page, 'FAIRY_PARTICIPANT', { planStatus: 'ACTIVE', execution: true });
  await page.goto(`${planPath}/tasks`);
  await page.getByRole('button', { name: `Выполнение ${api.fixtures.task.title}`, exact: true }).click();
  await label(page, 'Событие выполнения').selectOption('RESULT');
  await page.getByRole('button', { name: 'Записать выполнение', exact: true }).click();
  await invalidRequired(page, 'Результат выполнения'); await noWrites(api);
  await expect(label(page, 'Событие выполнения')).toHaveValue('RESULT');
  await label(page, 'Результат выполнения').fill('Синтетический контур подготовлен');
  const body = await submit(page, api, 'Записать выполнение');
  expect(body).toEqual({ operationId: expect.any(String), kind: 'RESULT', result: 'Синтетический контур подготовлен' });
  await expect(page.getByRole('status')).toHaveText('Выполнение сохранено');
  await reread(page, `${planPath}/tasks/page`);
  await page.getByRole('button', { name: `Выполнение ${api.fixtures.task.title}`, exact: true }).click();
  await expect(label(page, 'Результат выполнения')).toHaveValue('');
  test.info().annotations.push({ type: 'reread-blocked', description: 'Execution history GET exists, but actual UI neither requests nor renders it. Step 4 full persisted reread is not credited.' });
  await trace(api, 'execution RESULT; invalid/correction/write passed; persisted result reread BLOCKED by missing UI');
});

test('§5.2.4/4 ritual approval evidence: blank guard and corrected receipt; evidence reread unavailable', async ({ page }) => {
  const api = await installFormApi(page, 'TALENT_COORDINATOR', { planStatus: 'APPROVED', conditionEvidence: true });
  await page.goto(`${planPath}/ritual`);
  const field = 'Доказательство: Синтетический контур';
  const button = 'Подтвердить условие Синтетический контур';
  await expect(page.getByRole('button', { name: 'Обновить', exact: true })).toBeEnabled();
  await blockedInvalid(page, api, button, field);
  await label(page, field).fill('synthetic-evidence:contour');
  const body = await submit(page, api, button);
  expect(body).toEqual({ materialRevision: 1, evidenceReference: 'synthetic-evidence:contour' });
  await expect(page.getByRole('status')).toHaveText('Доказательство сохранено: synthetic-contour');
  const plan = await reread(page, planPath);
  await expect(label(page, field)).toHaveValue('');
  const condition = plan.approvalConditions[0];
  await expect(page.getByText(`${condition.displayText} · ${condition.evidenceRequirement} · ${condition.ownerRole}`, { exact: true })).toBeVisible();
  test.info().annotations.push({ type: 'reread-blocked', description: 'No condition-receipt read route or receipt presentation in this UI. Do not invent evidenceReference on plan response.' });
  await trace(api, 'approval evidence; invalid feedback FAIL, corrected write passed, full receipt reread BLOCKED');
});

test('§5.2.4/4 shared participant plan navigation: invalid UUID does not write; correction opens actual tasks', async ({ page }) => {
  const api = await installFormApi(page, 'FAIRY_PARTICIPANT');
  await page.goto('/');
  await label(page, 'Идентификатор плана').fill('invalid-synthetic-plan');
  await expect(page.getByText('Введите идентификатор в формате UUID.', { exact: true })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Открыть задачи сезона', exact: true })).toHaveCount(0);
  await noWrites(api);
  await label(page, 'Идентификатор плана').fill(planId);
  await page.getByRole('link', { name: 'Открыть задачи сезона', exact: true }).click();
  await expect(page).toHaveURL(`${planPath}/tasks`);
  await expect(page.getByRole('heading', { name: 'Задачи и назначения', exact: true })).toBeVisible();
  await expect(page.getByRole('table')).toContainText(taskId);
  await noWrites(api);
  await trace(api, 'read-only UUID navigation; no persistence contract');
});
