import '@testing-library/jest-dom/vitest';
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { lifecycleApi, setCsrfToken } from '../../api/lifecycleApi.js';
import SeasonPlanningPage from './SeasonPlanningPage.jsx';
import { readFileSync } from 'node:fs';

const actor = { id: 'planner', roles: ['FAIRY_PLANNER'] };
const interval = { start: '2027-03-01T09:00:00', end: '2027-03-05T18:00:00' };
const schedule = {
  seasonPeriod: { start: '2027-03-01T00:00:00', end: '2027-06-01T00:00:00' },
  launchWindow: interval,
  completionWindow: { start: '2027-05-30T09:00:00', end: '2027-05-31T18:00:00' }
};
const draft = {
  id: 'draft', status: 'DRAFT', createdBy: 'planner', seasonType: 'SPRING',
  targetTerritories: ['Original'], timeWindows: [interval],
  naturalPhenomenonParameters: { blooming: 'late' },
  targetClimateMetrics: { temperature: 12, humidity: 60, pollen_density: 1 }
};
function revision(materialSchedule = schedule) {
  return { seasonPlanId: 'draft', stamp: { number: 2, reason: 'EDIT', actorId: 'planner', capturedAt: '2026-01-01T00:00:00Z' }, material: { ...draft, schedule: materialSchedule } };
}
function mockApi({ plan = draft, history = [revision()], patch, create, submit, preview, templates, copy, deletion } = {}) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
    const path = String(url).replace('/api', '');
    if (path === '/season-plans/draft' && options.method === 'GET') return Response.json(plan, { headers: { ETag: '"original"' } });
    if (path === '/season-plans/draft/material-history') return history instanceof Response ? history.clone() : Response.json(history);
    if (path === '/season-plans/draft' && options.method === 'DELETE') return deletion ?? new Response(null, { status: 204 });
    if (options.method === 'PATCH') return patch ?? Response.json(plan, { headers: { ETag: '"updated"' } });
    if (path === '/season-plans' && options.method === 'POST') return create ?? Response.json(draft, { headers: { ETag: '"created"' } });
    if (path.endsWith('/submit')) return submit ?? Response.json({ ...draft, status: 'SUBMITTED' });
    if (path === '/reference/calendar-preview') return preview instanceof Response ? preview.clone()
      : Response.json(preview ?? { source: 'MOCK', findings: ['window is closed'] });
    if (path === '/season-plans/template-search') return templates ?? Response.json({ policyVersion: 'similarity-v1', candidates: [{ archivedPlanId: 'archive', parameters: { ...draft, schedule } }] });
    if (path === '/season-plans/archive/copy-draft') return copy ?? Response.json(draft, { headers: { ETag: '"copy"' } });
    return Response.json({ message: `Unexpected request ${path}` }, { status: 404 });
  });
}
function renderPage(path = '/season-plans/new', currentActor = actor) {
  return render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/" element={<h1>Управление сезонами</h1>} />
    <Route path="/season-plans/new" element={<SeasonPlanningPage currentActor={currentActor} />} />
    <Route path="/season-plans/:id/edit" element={<SeasonPlanningPage currentActor={currentActor} />} />
  </Routes></MemoryRouter>);
}
const button = (name) => screen.getByRole('button', { name });
const date = (period, endpoint, part = 'Дата') => within(within(screen.getByRole('group', { name: period })).getByRole('group', { name: endpoint })).getByLabelText(part);
const requests = (fetch, method) => fetch.mock.calls.filter(([, options]) => options.method === method);

describe('SeasonPlanningPage', () => {
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });
  afterEach(() => { cleanup(); setCsrfToken(null); });

  it('starts new without reading prior-account cached plans or fetching them', async () => {
    sessionStorage.setItem('seasonPlan.workflow', JSON.stringify({ latestPlan: { ...draft, targetTerritories: ['PRIVATE OLD ACCOUNT'] } }));
    const storage = vi.spyOn(Storage.prototype, 'getItem');
    const fetch = mockApi();
    renderPage();
    expect(screen.queryByDisplayValue('PRIVATE OLD ACCOUNT')).not.toBeInTheDocument();
    expect(storage).not.toHaveBeenCalled();
    expect(fetch).not.toHaveBeenCalled();
    expect(button('Отправить на согласование')).toBeDisabled();
  });

  it('fills only untouched starting values and handles leap February', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    const year = screen.getByLabelText('Год начала сезона');
    await user.clear(year);
    await user.type(year, '2031');
    const territories = screen.getByLabelText('Целевые территории');
    await user.clear(territories);
    await user.type(territories, 'Западный лес');
    const season = screen.getByLabelText('Тип сезона');
    await user.selectOptions(season, 'SUMMER');
    expect(date('Период сезона', 'Период сезона: начало')).toHaveValue('01.06.2031');
    expect(screen.getByDisplayValue('Тёплая погода')).toBeInTheDocument();
    expect(screen.getByLabelText('Температура, °C')).toHaveValue('23');
    await user.selectOptions(season, 'AUTUMN');
    expect(date('Период сезона', 'Период сезона: начало')).toHaveValue('01.09.2031');
    expect(screen.getByDisplayValue('Листопад')).toBeInTheDocument();
    expect(screen.getByLabelText('Плотность пыльцы, г/м³')).toHaveValue('0,5');
    const temperature = screen.getByLabelText('Температура, °C');
    await user.clear(temperature);
    await user.type(temperature, '10');
    await user.selectOptions(season, 'WINTER');
    expect(year).toHaveValue('2031');
    expect(territories).toHaveValue('Западный лес');
    expect(date('Период сезона', 'Период сезона: начало')).toHaveValue('01.12.2031');
    expect(date('Окно завершения', 'Конец')).toHaveValue('29.02.2032');
    expect(screen.getByDisplayValue('Заморозки')).toBeInTheDocument();
    await user.click(button('Сохранить новый черновик'));
    await screen.findByDisplayValue('Original');
    const payload = JSON.parse(requests(fetch, 'POST')[0][1].body);
    expect(payload.schedule.seasonPeriod.end).toBe('2032-03-01T00:00:00');
    expect(payload.naturalPhenomenonParameters).not.toHaveProperty('blooming');
    expect(payload.targetClimateMetrics).toEqual({ temperature: 10, humidity: 80, pollen_density: 0 });
  });

  it.each([false, true])('refreshes default rows after adding rows (keep custom rows: %s)', async keepCustom => {
    const user = userEvent.setup();
    renderPage();
    await user.click(button('Добавить окно'));
    await user.click(button('Добавить параметр'));
    if (keepCustom) {
      await user.type(date('Окно 2', 'Начало'), '07.12.2027');
      await user.type(date('Окно 2', 'Начало', 'Время'), '09:30');
      await user.type(screen.getByLabelText('Обозначение параметра 2'), 'mist');
      await user.type(screen.getByLabelText('Значение параметра 2'), 'Туман');
    } else {
      await user.click(button('Удалить окно 2'));
      await user.click(button('Удалить параметр 2'));
    }
    await user.selectOptions(screen.getByLabelText('Тип сезона'), 'WINTER');
    expect(date('Окно 1', 'Начало')).toHaveValue('01.12.2027');
    expect(screen.getByLabelText('Заморозки')).toHaveValue('Заморозки');
    expect(screen.queryByLabelText('Цветение')).not.toBeInTheDocument();
    if (keepCustom) {
      expect(date('Окно 2', 'Начало')).toHaveValue('07.12.2027');
      expect(screen.getByLabelText('Значение параметра 2')).toHaveValue('Туман');
    }
  });

  it('keeps edits to the starter rows on season switch', async () => {
    const user = userEvent.setup();
    renderPage();
    await user.clear(screen.getByLabelText('Цветение'));
    await user.type(screen.getByLabelText('Цветение'), 'Позднее');
    await user.clear(date('Окно 1', 'Начало'));
    await user.type(date('Окно 1', 'Начало'), '02.03.2027');
    await user.selectOptions(screen.getByLabelText('Тип сезона'), 'WINTER');
    expect(screen.getByLabelText('Цветение')).toHaveValue('Позднее');
    expect(date('Окно 1', 'Начало')).toHaveValue('02.03.2027');
  });

  it('protects invalid date drafts on season switch and never saves the previous hidden value', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    const start = date('Окно запуска', 'Начало');
    await user.clear(start);
    await user.type(start, '31.02.2027');
    await user.selectOptions(screen.getByLabelText('Тип сезона'), 'SUMMER');
    expect(start).toHaveValue('31.02.2027');
    await user.click(button('Сохранить новый черновик'));
    expect(await screen.findByText('Укажите дату в формате ДД.ММ.ГГГГ.')).toBeInTheDocument();
    expect(requests(fetch, 'POST')).toHaveLength(0);
  });

  it('protects required rows and does not send blank or duplicate extra targets', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    expect(button('Удалить окно 1')).toBeDisabled();
    expect(button('Удалить параметр 1')).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Удалить: Температура, °C' })).not.toBeInTheDocument();
    await user.click(button('Добавить метрику'));
    const optional = screen.getByLabelText('Индекс миграции');
    await user.click(button('Сохранить новый черновик'));
    expect(optional).toHaveAttribute('aria-invalid', 'true');
    expect(requests(fetch, 'POST')).toHaveLength(0);
    expect(button('Добавить метрику')).toBeDisabled();
    await user.click(button('Удалить: Индекс миграции'));
    expect(screen.queryByLabelText('Индекс миграции')).not.toBeInTheDocument();
    await user.click(button('Добавить параметр'));
    await user.type(screen.getByLabelText('Обозначение параметра 2'), 'blooming');
    await user.type(screen.getByLabelText('Значение параметра 2'), 'Другое');
    await user.click(button('Сохранить новый черновик'));
    expect(screen.getByLabelText('Обозначение параметра 2')).toHaveAttribute('aria-invalid', 'true');
    expect(requests(fetch, 'POST')).toHaveLength(0);
  });

  it('does not replace existing periods, phenomena, or metrics when editing a season', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    expect(screen.queryByLabelText('Год начала сезона')).not.toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Тип сезона'), 'WINTER');
    await user.click(button('Обновить текущий черновик'));
    expect(JSON.parse(requests(fetch, 'PATCH')[0][1].body)).toEqual(expect.objectContaining({
      seasonType: 'WINTER', schedule, naturalPhenomenonParameters: draft.naturalPhenomenonParameters,
      targetClimateMetrics: draft.targetClimateMetrics
    }));
  });

  it('starts in Russian and explains a calendar rejection without showing technical evidence', async () => {
    const fetch = mockApi({ preview: { source: 'PROVIDER', findings: ['natural calendar rules reject this season plan'] } });
    renderPage();
    const user = userEvent.setup();
    expect(screen.getByLabelText('Целевые территории')).toHaveValue('Северный лес, Центральная долина');
    await user.click(button('Проверить календарь'));
    expect(await screen.findByText('Календарь отклонил план. Проверьте даты и параметры явлений.')).toBeInTheDocument();
    expect(screen.queryByText(/calendar-v1|natural calendar/)).not.toBeInTheDocument();
    expect(requests(fetch, 'POST').map(([url]) => url)).toEqual(['/api/reference/calendar-preview']);
  });

  it('saves after removing added rows without changing the remaining period or metrics', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    await user.click(button('Добавить окно'));
    await user.type(date('Окно 2', 'Начало'), '10.03.2027');
    await user.type(date('Окно 2', 'Начало', 'Время'), '09:00');
    await user.type(date('Окно 2', 'Конец'), '12.03.2027');
    await user.type(date('Окно 2', 'Конец', 'Время'), '11:00');
    await user.click(button('Удалить окно 1'));
    await user.click(button('Добавить метрику'));
    await user.type(screen.getByLabelText('Индекс миграции'), '0,5');
    await user.click(button('Удалить: Индекс миграции'));
    await user.click(button('Добавить параметр'));
    await user.click(button('Удалить параметр 2'));
    await user.click(button('Сохранить новый черновик'));
    await screen.findByDisplayValue('Original');
    const payload = JSON.parse(requests(fetch, 'POST')[0][1].body);
    expect(payload.timeWindows).toEqual([{ start: '2027-03-10T09:00', end: '2027-03-12T11:00' }]);
    expect(payload.targetClimateMetrics).toEqual({ temperature: 12, humidity: 60, pollen_density: 1 });
    expect(payload.naturalPhenomenonParameters).toEqual({ blooming: 'early' });
  });

  it('creates with named schedule and all required catalogue targets, then opens server-id edit', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    await user.click(button('Сохранить новый черновик'));
    await screen.findByDisplayValue('Original');
    const [url, options] = requests(fetch, 'POST')[0];
    expect(url).toBe('/api/season-plans');
    const payload = JSON.parse(options.body);
    expect(payload.schedule).toEqual(expect.objectContaining({ seasonPeriod: expect.any(Object), launchWindow: expect.any(Object), completionWindow: expect.any(Object) }));
    expect(payload.targetClimateMetrics).toEqual(expect.objectContaining({ temperature: expect.any(Number), humidity: expect.any(Number), pollen_density: expect.any(Number) }));
    expect(options.credentials).toBe('include');
    expect(options.headers['X-Actor-Role']).toBeUndefined();
    expect(button('Обновить текущий черновик')).toBeInTheDocument();
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/draft/material-history'))).toBe(true);
  });

  it('re-reads edit route detail and material schedule/history, and uses that form ETag on 412 without retry', async () => {
    const fetch = mockApi({ patch: Response.json({ message: 'Reload before editing', errors: {} }, { status: 412 }) });
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    expect(date('Период сезона', 'Период сезона: начало')).toHaveValue('01.03.2027');
    expect(screen.getByText(/Версия 2 — Правка/)).toBeInTheDocument();
    fetch.mockResolvedValueOnce(Response.json({ ...draft, targetTerritories: ['Newer'] }, { headers: { ETag: '"newer"' } }));
    await lifecycleApi.getPlan('draft');
    await user.click(button('Обновить текущий черновик'));
    expect(await screen.findByText(/План изменён на сервере/)).toBeInTheDocument();
    expect(requests(fetch, 'PATCH')).toHaveLength(1);
    expect(requests(fetch, 'PATCH')[0][1].headers['If-Match']).toBe('"original"');
    expect(JSON.parse(requests(fetch, 'PATCH')[0][1].body).schedule).toEqual(schedule);
    expect(JSON.parse(requests(fetch, 'PATCH')[0][1].body).targetTerritories).toEqual(['Original']);
    expect(button('Обновить текущий черновик')).toBeDisabled();
    expect(button('Отправить на согласование')).toBeDisabled();
    await user.click(button('Перечитать план'));
    await waitFor(() => expect(button('Обновить текущий черновик')).toBeEnabled());
  });

  it('retains a legacy schedule as null rather than inferring roles from old window positions', async () => {
    const fetch = mockApi({ history: [revision(null)] });
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    expect(screen.getByText(/Именованное расписание отсутствует/)).toBeInTheDocument();
    await user.click(button('Обновить текущий черновик'));
    expect(JSON.parse(requests(fetch, 'PATCH')[0][1].body).schedule).toBeNull();
  });

  it('fails closed when material history cannot be read instead of silently dropping schedule', async () => {
    const fetch = mockApi({ history: Response.json({ message: 'history forbidden' }, { status: 403 }) });
    renderPage('/season-plans/draft/edit');
    expect(await screen.findByText('Нет доступа к плану или его истории.')).toBeInTheDocument();
    expect(screen.queryByDisplayValue('Original')).not.toBeInTheDocument();
    expect(requests(fetch, 'PATCH')).toHaveLength(0);
    expect(screen.queryByRole('button', { name: 'Сохранить новый черновик' })).not.toBeInTheDocument();
  });

  it('requires saving edits before submit and submits only the saved draft id', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    const territories = await screen.findByLabelText('Целевые территории');
    await screen.findByDisplayValue('Original');
    await user.type(territories, ', New');
    expect(button('Отправить на согласование')).toBeDisabled();
    await user.click(button('Обновить текущий черновик'));
    await waitFor(() => expect(button('Отправить на согласование')).toBeEnabled());
    await user.click(button('Отправить на согласование'));
    expect(await screen.findByText(/План отправлен на согласование/)).toBeInTheDocument();
    expect(requests(fetch, 'POST').map(([url]) => url)).toEqual(['/api/season-plans/draft/submit']);
    expect(button('Отправить на согласование')).toBeDisabled();
  });

  it('shows backend save and submit errors without changing draft status', async () => {
    const fetch = mockApi({ submit: Response.json({ message: 'Conflict', errors: { naturalCalendar: ['Calendar unavailable'] } }, { status: 409 }) });
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    await user.click(button('Отправить на согласование'));
    expect(await screen.findByText('Календарь не подтвердил план. Проверьте даты и повторите проверку.')).toBeInTheDocument();
    expect(button('Отправить на согласование')).toBeEnabled();
    expect(requests(fetch, 'PATCH')).toHaveLength(0);
  });

  it('does not send an incomplete plan or a reversed interval to the server', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    const territory = screen.getByLabelText('Целевые территории');
    await user.clear(territory);
    await user.click(button('Сохранить новый черновик'));
    expect(await screen.findByText('Укажите хотя бы одну территорию.')).toBeInTheDocument();
    expect(territory).toHaveAttribute('aria-invalid', 'true');
    expect(requests(fetch, 'POST')).toHaveLength(0);
    await user.type(territory, 'Northern Forest');
    const finish = date('Окно запуска', 'Конец', 'Время');
    const finishDate = date('Окно запуска', 'Конец');
    await user.clear(finishDate);
    await user.type(finishDate, '01.03.2027');
    await user.clear(finish);
    await user.type(finish, '08:00');
    await user.click(button('Сохранить новый черновик'));
    expect(await screen.findByText('Начало периода должно быть раньше конца.')).toBeInTheDocument();
    expect(finishDate).toHaveAttribute('aria-invalid', 'true');
    expect(requests(fetch, 'POST')).toHaveLength(0);
  });

  it('shows create field errors', async () => {
    mockApi({ create: Response.json({ message: 'validation failed', errors: { seasonType: ['season type is required'] } }, { status: 400 }) });
    renderPage();
    await userEvent.click(button('Сохранить новый черновик'));
    expect(await screen.findByText('Выберите другой тип сезона.')).toBeInTheDocument();
  });

  it('previews calendar findings without saving or granting approval', async () => {
    const fetch = mockApi();
    renderPage();
    await userEvent.click(button('Проверить календарь'));
    expect(await screen.findByText('Календарь нашёл ограничения. Проверьте окна проведения и повторите проверку.')).toBeInTheDocument();
    expect(requests(fetch, 'POST').map(([url]) => url)).toEqual(['/api/reference/calendar-preview']);
    expect(button('Отправить на согласование')).toBeDisabled();
  });


  it('explains reload, reports unchanged, and installs an updated snapshot and ETag', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const reload = button('Перечитать план');
    expect(reload).toHaveAccessibleDescription(/с сервера/);
    await user.click(reload);
    expect(await screen.findByText('План на сервере не изменился.')).toBeInTheDocument();
    const newer = { ...draft, targetTerritories: ['Новый лес'] };
    fetch.mockResolvedValueOnce(Response.json(newer, { headers: { ETag: '"newer"' } }))
      .mockResolvedValueOnce(Response.json([{ ...revision(), material: { ...newer, schedule } }]))
      .mockResolvedValueOnce(Response.json(newer, { headers: { ETag: '"newer"' } }));
    await user.click(reload);
    expect(await screen.findByText('Загружена актуальная версия плана.')).toBeInTheDocument();
    expect(screen.getByLabelText('Целевые территории')).toHaveValue('Новый лес');
    await user.click(button('Обновить текущий черновик'));
    expect(requests(fetch, 'PATCH')[0][1].headers['If-Match']).toBe('"newer"');
  });

  it('confirms reload even for an incomplete date; cancels silently and keeps all edits until a successful read', async () => {
    const fetch = mockApi();
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true);
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const dateField = () => date('Окно запуска', 'Начало');
    await user.clear(dateField());
    expect(button('Удалить черновик')).toBeDisabled();
    const reload = button('Перечитать план');
    const calls = fetch.mock.calls.length;
    await user.click(reload);
    expect(confirm).toHaveBeenCalledWith(expect.stringMatching(/несохранённые изменения/i));
    expect(fetch.mock.calls).toHaveLength(calls);
    expect(dateField()).toHaveValue('');
    await user.click(button('Добавить окно'));
    fetch.mockResolvedValueOnce(new Response(null, { status: 503 }));
    await user.click(reload);
    expect(await screen.findByText('Не удалось перечитать план. Правки остались в форме.')).toHaveAttribute('role', 'alert');
    expect(dateField()).toHaveValue('');
    expect(screen.getByRole('group', { name: 'Окно 2' })).toBeInTheDocument();
    await user.click(reload);
    expect(await screen.findByText('План перечитан. Несохранённые изменения отброшены.')).toBeInTheDocument();
    expect(dateField()).toHaveValue('01.03.2027');
    expect(screen.queryByRole('group', { name: 'Окно 2' })).not.toBeInTheDocument();
    expect(button('Удалить черновик')).toBeEnabled();
  });

  it.each([
    [{ source: 'MOCK', findings: [] }, 'Источник: учебный календарь (имитация).', 'Календарных ограничений не найдено.'],
    [{ source: 'PROVIDER', findings: ['raw finding'] }, 'Источник: поставщик Природного календаря.', /Календарь нашёл ограничения/],
    [{ source: 'unknown', findings: [] }, null, /Результат проверки недоступен/],
    [new Response(JSON.stringify({ code: 'REFERENCE_UNAVAILABLE', capability: 'calendar-freshness' }), { status: 503 }), null, /Результат проверки недоступен/]
  ])('renders calendar source and a distinct outcome without presenting approval', async (preview, source, outcome) => {
    const fetch = mockApi({ preview });
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    await user.click(button('Проверить календарь'));
    expect(await screen.findByText(outcome)).toBeInTheDocument();
    if (source) expect(screen.getByText(source)).toBeInTheDocument();
    expect(screen.getByText(/не заменяет проверку при сохранении и отправке/)).toBeInTheDocument();
    expect(screen.queryByText(/raw finding|calendar-freshness|REFERENCE_UNAVAILABLE/)).not.toBeInTheDocument();
    expect(requests(fetch, 'POST')).toHaveLength(1);
    expect(button('Отправить на согласование')).toBeEnabled();
  });

  it.each(['date', 'reload', 'save', 'submit'])('ignores a pending preview after %s', async transition => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const pending = Promise.withResolvers();
    fetch.mockReturnValueOnce(pending.promise);
    await user.click(button('Проверить календарь'));
    expect(button('Проверить календарь')).toBeDisabled();
    if (transition === 'date') await user.clear(date('Окно запуска', 'Начало'));
    else await user.click(button({ reload: 'Перечитать план', save: 'Обновить текущий черновик', submit: 'Отправить на согласование' }[transition]));
    await act(async () => pending.resolve(Response.json({ source: 'MOCK', findings: [] })));
    expect(screen.queryByText('Календарных ограничений не найдено.')).not.toBeInTheDocument();
    expect(screen.queryByText(/учебный календарь/)).not.toBeInTheDocument();
  });

  it('keeps unsaved edits after a stale save and lets the planner cancel the recovery read', async () => {
    const fetch = mockApi({ patch: Response.json({ code: 'PLAN_EDIT_TOKEN_STALE' }, { status: 412 }) });
    const user = userEvent.setup();
    vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true);
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const territory = screen.getByLabelText('Целевые территории');
    await user.type(territory, ', Долина');
    await user.click(button('Обновить текущий черновик'));
    await screen.findByText(/План изменён на сервере/);
    expect(territory).toHaveValue('Original, Долина');
    const calls = fetch.mock.calls.length;
    await user.click(button('Перечитать план'));
    expect(fetch.mock.calls).toHaveLength(calls);
    expect(territory).toHaveValue('Original, Долина');
    await user.click(button('Перечитать план'));
    expect(await screen.findByText('План перечитан. Несохранённые изменения отброшены.')).toBeInTheDocument();
    expect(screen.getByLabelText('Целевые территории')).toHaveValue('Original');
    expect(requests(fetch, 'PATCH')).toHaveLength(1);
  });

  it('does not replace a new preview or its field state with an older failed preview', async () => {
    const fetch = mockApi({ preview: { source: 'MOCK', findings: [] } });
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const pending = Promise.withResolvers();
    fetch.mockReturnValueOnce(pending.promise);
    await user.click(button('Проверить календарь'));
    await user.type(screen.getByLabelText('Целевые территории'), ', Долина');
    await user.click(button('Проверить календарь'));
    expect(await screen.findByText('Календарных ограничений не найдено.')).toBeInTheDocument();
    await act(async () => pending.resolve(Response.json({ errors: { targetTerritories: ['old issue'] } }, { status: 400 })));
    expect(screen.getByText('Календарных ограничений не найдено.')).toBeInTheDocument();
    expect(screen.getByLabelText('Целевые территории')).not.toHaveAttribute('aria-invalid');
    expect(requests(fetch, 'POST')).toHaveLength(2);
  });

  it('separates destructive deletion from save, cancels without requests, and uses one snapshot DELETE before leaving', async () => {
    const fetch = mockApi({ plan: { ...draft, approvalComment: 'Верните уточнённый план' } });
    const user = userEvent.setup();
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true);
    setCsrfToken('synthetic-csrf');
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const remove = button('Удалить черновик');
    expect(remove.closest('form')).toBeNull();
    expect(remove).toHaveAccessibleDescription(/исчезнет из списка/);
    const calls = fetch.mock.calls.length;
    await user.click(remove);
    expect(confirm).toHaveBeenCalledTimes(1);
    expect(fetch.mock.calls).toHaveLength(calls);
    const pending = Promise.withResolvers();
    fetch.mockReturnValueOnce(pending.promise);
    await user.dblClick(remove);
    expect(remove).toBeDisabled();
    expect(requests(fetch, 'DELETE')).toEqual([['/api/season-plans/draft', expect.objectContaining({
      body: undefined, credentials: 'include', headers: expect.objectContaining({ 'If-Match': '"original"', 'X-XSRF-TOKEN': 'synthetic-csrf' })
    })]]);
    await act(async () => pending.resolve(new Response(null, { status: 204 })));
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
  });

  it.each([{ status: 'SUBMITTED' }, { createdBy: 'other' }])('does not expose deletion on a non-owned or non-draft plan', async fields => {
    mockApi({ plan: { ...draft, ...fields } });
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    expect(screen.queryByRole('button', { name: 'Удалить черновик' })).not.toBeInTheDocument();
  });

  it.each([
    [409, 'PLAN_DELETE_POLLEN_PENDING', /сверьте состояние запроса/],
    [409, 'PLAN_DELETE_POLLEN_ACTIVE', /закройте действующий резерв/],
    [409, 'PLAN_DELETE_DEPENDENCIES_ACTIVE', /завершите связанные работы/],
    [409, 'PLAN_DELETE_NOT_DRAFT', /Удалить можно только черновик/],
    [503, 'PLAN_DELETE_EVIDENCE_UNAVAILABLE', /Повторите попытку позже/],
    [412, 'PLAN_EDIT_TOKEN_STALE', /Перечитайте план/],
    [404, undefined, /планов и проверьте список/]
  ])('preserves the editor and gives a next step after a refused delete (%s %s)', async (status, code, instruction) => {
    const fetch = mockApi({ deletion: Response.json({ code, message: 'raw backend error' }, { status }) });
    const user = userEvent.setup();
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    await user.click(button('Удалить черновик'));
    expect(await screen.findByRole('alert')).toHaveTextContent(instruction);
    expect(screen.queryByText('raw backend error')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Целевые территории')).toHaveValue('Original');
    expect(requests(fetch, 'DELETE')).toHaveLength(1);
    if (status === 412) {
      expect(button('Удалить черновик')).toBeDisabled();
      await user.click(button('Перечитать план'));
      await waitFor(() => expect(button('Удалить черновик')).toBeEnabled());
    }
  });

  it('styles destructive controls as a separate wrapping-safe section', async () => {
    mockApi();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const sheet = document.createElement('style');
    sheet.textContent = readFileSync('src/features/seasonPlanning/seasonPlanning.css', 'utf8');
    document.head.append(sheet);
    try {
      const remove = button('Удалить черновик');
      const region = within(screen.getByRole('region', { name: 'Удаление черновика' }));
      expect(region.getByRole('button')).toBe(remove);
      expect(getComputedStyle(remove).whiteSpace).toBe('normal');
      expect(getComputedStyle(remove).borderTopColor).toBe('rgb(158, 63, 54)');
    } finally { sheet.remove(); }
  });

  it('searches archived templates and copies only through the server copy command', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage();
    await user.click(button('Найти архивные шаблоны'));
    await user.click(await screen.findByRole('button', { name: 'Копировать в черновик' }));
    await screen.findByDisplayValue('Original');
    expect(requests(fetch, 'POST').map(([url]) => url)).toEqual(['/api/season-plans/template-search', '/api/season-plans/archive/copy-draft']);
  });

  it('supports a provided server id and discards the old actor form on account change', async () => {
    const fetch = mockApi();
    const view = render(<MemoryRouter><SeasonPlanningPage id="draft" currentActor={actor} /></MemoryRouter>);
    await screen.findByDisplayValue('Original');
    fetch.mockResolvedValueOnce(Response.json({ message: 'not your plan' }, { status: 403 }));
    view.rerender(<MemoryRouter><SeasonPlanningPage id="draft" currentActor={{ id: 'other', roles: ['FAIRY_PLANNER'] }} /></MemoryRouter>);
    expect(screen.queryByDisplayValue('Original')).not.toBeInTheDocument();
    expect(await screen.findByText('Нет доступа к плану или его истории.')).toBeInTheDocument();
  });

  it('saves edited schedule values and does not render a configurable tolerance', async () => {
    const fetch = mockApi();
    const user = userEvent.setup();
    renderPage('/season-plans/draft/edit');
    await screen.findByDisplayValue('Original');
    const start = date('Период сезона', 'Период сезона: начало');
    await user.clear(start);
    await user.type(start, '28.02.2027');
    await user.click(button('Обновить текущий черновик'));
    expect(JSON.parse(requests(fetch, 'PATCH')[0][1].body).schedule.seasonPeriod.start).toBe('2027-02-28T00:00:00');
    expect(screen.queryByLabelText(/tolerance|допуск/i)).not.toBeInTheDocument();
  });

  it('does not issue anonymous planning reads or commands', () => {
    const fetch = mockApi();
    renderPage('/season-plans/draft/edit', null);
    expect(screen.queryByRole('button', { name: 'Обновить текущий черновик' })).not.toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
  });

  it('surfaces template policy failures without creating a draft', async () => {
    const fetch = mockApi({ templates: Response.json({ message: 'season-template policy unavailable' }, { status: 503 }) });
    renderPage();
    await userEvent.click(button('Найти архивные шаблоны'));
    expect(await screen.findByText('Архивные шаблоны недоступны. Повторите попытку позже.')).toBeInTheDocument();
    expect(requests(fetch, 'POST')).toHaveLength(1);
  });

  it('does not expose planning controls to other roles', () => {
    const fetch = mockApi();
    renderPage('/season-plans/new', { id: 'coordinator', roles: ['TALENT_COORDINATOR'] });
    expect(screen.queryByRole('button', { name: 'Сохранить новый черновик' })).not.toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
  });
});
