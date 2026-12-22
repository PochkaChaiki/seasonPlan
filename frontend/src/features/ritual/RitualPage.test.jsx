import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import RitualPage from './RitualPage.jsx';

const coordinator = { id: 'coordinator', roles: ['TALENT_COORDINATOR'] };
const chief = { id: 'chief', roles: ['CHIEF_GUARDIAN'] };
let plan;
let readiness;
let sessions;
let calls;
let handlers;
const session = { id: 'session-1', seasonPlanId: 'plan-1', attempt: 1, starter: 'coordinator', startedAt: '2027-03-01T10:00:00Z', result: null, participants: [{ fairyId: 'fairy-1', role: 'LEAD', confirmedAt: '2027-02-01T10:00:00Z' }], events: [{ type: 'PREPARED', payload: 'Проверено', actorId: 'coordinator', occurredAt: '2027-03-01T10:01:00Z' }] };
function page(actor = coordinator) { return render(<MemoryRouter><RitualPage id="plan-1" currentActor={actor} /></MemoryRouter>); }
function reply(body, status = 200) { return Response.json(body, { status }); }
function posts(path) { return calls.filter(([url, o]) => url.endsWith(path) && o.method === 'POST'); }
beforeEach(() => {
  sessionStorage.clear();
  plan = { id: 'plan-1', status: 'RITUAL_READY', approvalConditions: [] };
  readiness = { ready: true, errors: {} };
  sessions = [];
  calls = [];
  handlers = {};
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options = {}) => {
    calls.push([url, options]);
    const path = url.replace('/api', '');
    if (handlers[path]) return handlers[path](options);
    if (path === '/season-plans/plan-1') return reply(plan);
    if (path.endsWith('/readiness')) return reply(readiness);
    if (path.endsWith('/pollen-resources')) return reply({ planId: 'plan-1', materialRevision: 3 });
    if (path.endsWith('/ritual-sessions')) return reply(sessions);
    throw new Error(`Unexpected ${path}`);
  });
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('RitualPage', () => {
  it('puts a translated launch blocker beside the disabled action and links to the required work', async () => {
    plan.status = 'APPROVED';
    plan.readinessChecklist = [{ key: 'calendar-reviewed', complete: false }];
    readiness = { ready: false, errors: { 'pollen-confirmed': ['readiness requirement is not satisfied'] } };
    page();
    const launch = await screen.findByRole('button', { name: 'Начать ритуал' });
    expect(launch).toBeDisabled();
    expect(launch).toHaveAccessibleDescription(/Резерв пыльцы не подтверждён/);
    expect(screen.getByRole('link', { name: 'Открыть резерв пыльцы' })).toHaveAttribute('href', '/season-plans/plan-1/pollen');
    expect(screen.getByText('Календарь проверен: не выполнено')).toBeVisible();
  });

  it('gives calendar renewal instructions and shows the action only to the Chief Guardian', async () => {
    readiness = { ready: false, errors: { 'calendar-evidence': ['readiness requirement is not satisfied'] } };
    const view = page();
    const launch = await screen.findByRole('button', { name: 'Начать ритуал' });
    expect(launch).toBeDisabled();
    expect(launch).toHaveAccessibleDescription(/Главный хранитель.*Обновить календарное подтверждение/);
    expect(screen.queryByRole('button', { name: 'Обновить календарное подтверждение' })).not.toBeInTheDocument();
    view.unmount();
    page(chief);
    expect(await screen.findByRole('button', { name: 'Обновить календарное подтверждение' })).toBeVisible();
  });

  it('lets Егор recover from a missing sanction without confusing it with launch', async () => {
    const user = userEvent.setup();
    handlers['/season-plans/plan-1/ritual-sessions'] = (o) => o.method === 'POST'
      ? reply({ errors: { sanction: ['current unused Chief Keeper sanction required'] } }, 400) : reply(sessions);
    handlers['/season-plans/plan-1/ritual-sanctions'] = () => reply({ id: 'private-sanction-id' });
    page({ id: 'egor', roles: ['POLLEN_GUARDIAN', 'FAIRY_PLANNER', 'TALENT_COORDINATOR', 'CHIEF_GUARDIAN'] });
    const launch = await screen.findByRole('button', { name: 'Начать ритуал' });
    await user.click(launch);
    expect(launch).toBeDisabled();
    expect(launch).toHaveAccessibleDescription(/Главный хранитель должен дать санкцию/);
    expect(screen.queryByRole('button', { name: 'Повторить запрос запуска' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Санкционировать запуск' }));
    await screen.findByText('Санкция выдана. Ритуал не запущен.');
    expect(launch).toBeEnabled();
    expect(launch).toHaveFocus();
    expect(posts('/ritual-sessions')).toHaveLength(1);
    expect(screen.queryByText(/private-sanction-id/)).not.toBeInTheDocument();
  });

  it('associates a rejected evidence reference with its field', async () => {
    plan.approvalConditions = [{ key: 'weather', displayText: 'Проверить погоду', ownerRole: 'TALENT_COORDINATOR' }];
    handlers['/season-plans/plan-1/approval-conditions/weather/evidence'] = () => reply({ errors: { evidenceReference: ['evidence reference is required'] } }, 400);
    page();
    const field = await screen.findByLabelText('Доказательство: Проверить погоду');
    await userEvent.type(field, 'ref');
    await userEvent.click(screen.getByRole('button', { name: 'Подтвердить условие Проверить погоду' }));
    await waitFor(() => expect(field).toHaveAccessibleDescription('Сервер не принял ссылку. Проверьте её и повторите отправку.'));
    expect(field).toHaveAttribute('aria-invalid', 'true');
    expect(field).toHaveValue('ref');
  });

  it('checks plan access before history and does not load it after denial', async () => {
    handlers['/season-plans/plan-1'] = () => reply({ message: 'Access denied' }, 403);
    page();
    await screen.findByText(/У вас нет доступа/);
    expect(calls).toHaveLength(1);
    expect(screen.queryByRole('button', { name: 'Начать ритуал' })).not.toBeInTheDocument();
  });

  it('loads server readiness on visit and shows critical condition apart from persisted status', async () => {
    readiness = { ready: false, errors: { 'critical-incident': ['readiness requirement is not satisfied'], pollenReservation: ['Pollen is pending'] } };
    page();
    expect(await screen.findByText('Критическая блокировка: есть')).toBeInTheDocument();
    expect(screen.getByText('Готов к ритуалу')).toBeInTheDocument();
    expect(screen.getByText('Резерв пыльцы не подтверждён. Хранитель пыльцы должен подтвердить резерв.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Начать ритуал' })).toBeDisabled();
    expect(calls.findIndex(([url]) => url.endsWith('/ritual-sessions'))).toBeGreaterThan(calls.findIndex(([url]) => url.endsWith('/plan-1')));
  });

  it('keeps the start operation id across a lost response and remount', async () => {
    handlers['/season-plans/plan-1/ritual-sessions'] = (o) => o.method === 'POST' ? Promise.reject(new Error('offline')) : reply(sessions);
    const view = page();
    await userEvent.click(await screen.findByRole('button', { name: 'Начать ритуал' }));
    await screen.findByText(/Нет связи с сервером/);
    view.unmount();
    page();
    handlers['/season-plans/plan-1/ritual-sessions'] = (o) => {
      if (o.method !== 'POST') return reply(sessions);
      sessions = [session];
      return reply({ session, launchOutcome: 'STARTED' });
    };
    await userEvent.click(await screen.findByRole('button', { name: 'Повторить запрос запуска' }));
    await screen.findByText('Попытка 1 · выполняется');
    expect(posts('/ritual-sessions').map(([, o]) => JSON.parse(o.body).operationId)[0]).toBe(JSON.parse(posts('/ritual-sessions')[1][1].body).operationId);
    expect(screen.getByText('Готов к ритуалу')).toBeInTheDocument();
  });

  it('can reconcile a lost start response even when history already has its session', async () => {
    handlers['/season-plans/plan-1/ritual-sessions'] = (o) => {
      if (o.method !== 'POST') return reply(sessions);
      sessions = [session];
      throw new Error('offline');
    };
    const view = page();
    await userEvent.click(await screen.findByRole('button', { name: 'Начать ритуал' }));
    await screen.findByText(/Нет связи с сервером/);
    view.unmount();
    page();
    await screen.findByText('Попытка 1 · выполняется');
    handlers['/season-plans/plan-1/ritual-sessions'] = (o) => o.method === 'POST' ? reply({ session, launchOutcome: 'STARTED' }) : reply(sessions);
    await userEvent.click(screen.getByRole('button', { name: 'Повторить запрос запуска' }));
    await waitFor(() => expect(posts('/ritual-sessions')).toHaveLength(2));
    expect(JSON.parse(posts('/ritual-sessions')[0][1].body).operationId).toBe(JSON.parse(posts('/ritual-sessions')[1][1].body).operationId);
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Повторить запрос запуска' })).not.toBeInTheDocument());
  });

  it('does not expose evidence submission to a non-owner role', async () => {
    plan.approvalConditions = [{ key: 'pollen', displayText: 'Проверка пыльцы', ownerRole: 'POLLEN_GUARDIAN' }];
    page();
    await screen.findByText(/Проверка пыльцы/);
    expect(screen.queryByLabelText('Доказательство: Проверка пыльцы')).not.toBeInTheDocument();
  });

  it('keeps session history usable if readiness policy is unavailable', async () => {
    sessions = [session];
    handlers['/season-plans/plan-1/readiness'] = () => reply({ code: 'RITUAL_POLICY_UNAVAILABLE' }, 503);
    page();
    await screen.findByText(/Сервис ритуала недоступен/);
    expect(screen.getByText('Попытка 1 · выполняется')).toBeInTheDocument();
    expect(screen.getByText('Критическая блокировка: неизвестно')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Начать ритуал' })).toBeDisabled();
  });

  it('shows ritual authority unavailable and does not invent a session', async () => {
    handlers['/season-plans/plan-1/ritual-sessions'] = (o) => o.method === 'POST' ? reply({ code: 'RITUAL_POLICY_UNAVAILABLE', message: 'Ritual authority policy unavailable' }, 503) : reply([]);
    page();
    await userEvent.click(await screen.findByRole('button', { name: 'Начать ритуал' }));
    expect(await screen.findByText(/Сервис ритуала недоступен/)).toBeInTheDocument();
    expect(screen.queryByText(/Попытка 1/)).not.toBeInTheDocument();
  });

  it('renders session participants and ordered protocol history', async () => {
    sessions = [{ ...session, result: 'FAILED', failureCode: 'READINESS_BLOCKED', failureMessage: 'Проверка готовности не пройдена', completedAt: '2027-03-01T10:02:00Z' }];
    page();
    await userEvent.click(await screen.findByText('Участники и протокол'));
    expect(screen.getByText(/Ведущий ритуала · 01.02.2027, 10:00/)).toBeVisible();
    expect(screen.getByText(/Подготовка завершена · Проверено/)).toBeVisible();
    expect(screen.getByText('Проверка готовности не пройдена')).toBeVisible();
    expect(screen.queryByText(/fairy-1|coordinator|READINESS_BLOCKED/)).not.toBeInTheDocument();
  });

  it('keeps entered protocol evidence while hiding internal identifiers', async () => {
    sessions = [{ ...session, events: [{ ...session.events[0], payload: 'Reading 17, receipt 22222222-2222-4222-8222-222222222222' }] }];
    page();
    await userEvent.click(await screen.findByText('Участники и протокол'));
    expect(screen.getByText(/Reading 17, receipt …/)).toBeVisible();
    expect(screen.queryByText(/22222222-2222/)).not.toBeInTheDocument();
  });

  it('explains which protocol fields block recording or finishing with failure', async () => {
    sessions = [session];
    page();
    const type = await screen.findByLabelText('Тип события');
    const reason = screen.getByLabelText('Причина отказа');
    expect(type).toHaveAccessibleDescription('Укажите тип события.');
    expect(reason).toHaveAccessibleDescription('Укажите причину отказа.');
    expect(screen.getByRole('button', { name: 'Записать событие' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Завершить с отказом' })).toBeDisabled();
    expect(posts('/events')).toHaveLength(0);
    expect(posts('/finish')).toHaveLength(0);
  });

  it('records an event for the active session', async () => {
    sessions = [session];
    handlers['/ritual-sessions/session-1/events'] = (o) => { sessions = [{ ...session, events: [...session.events, { ...JSON.parse(o.body), occurredAt: '2027-03-01T10:02:00Z', actorId: 'coordinator' }] }]; return reply(sessions[0]); };
    page();
    await screen.findByText('Попытка 1 · выполняется');
    await userEvent.type(screen.getByLabelText('Тип события'), 'COMPLETED');
    await userEvent.type(screen.getByLabelText('Данные события'), 'Готово');
    await userEvent.click(screen.getByRole('button', { name: 'Записать событие' }));
    await userEvent.click(await screen.findByText('Участники и протокол'));
    expect(await screen.findByText(/Работа завершена · Готово/)).toBeVisible();
    expect(JSON.parse(posts('/events')[0][1].body)).toEqual({ type: 'COMPLETED', payload: 'Готово' });
  });

  it.each(['SUCCESS', 'FAILED'])('uses backend finish result %s and reloads persisted plan status', async (result) => {
    sessions = [session];
    handlers['/ritual-sessions/session-1/finish'] = () => {
      sessions = [{ ...session, result, completedAt: '2027-03-01T10:03:00Z', failureCode: result === 'FAILED' ? 'MISSING_EVENTS' : null, failureMessage: result === 'FAILED' ? 'Не завершены обязательные события ритуала' : null }];
      if (result === 'SUCCESS') plan = { ...plan, status: 'ACTIVE' };
      return reply(sessions[0]);
    };
    page();
    await screen.findByText('Попытка 1 · выполняется');
    await userEvent.click(screen.getByRole('button', { name: 'Завершить успешно' }));
    expect(await screen.findByText(`Попытка 1 · ${result === 'SUCCESS' ? 'успешно' : 'с отказом'}`)).toBeInTheDocument();
    expect(screen.getByText(result === 'SUCCESS' ? 'Активен' : 'Готов к ритуалу')).toBeInTheDocument();
    expect(JSON.parse(posts('/finish')[0][1].body)).toEqual({ failureCode: null, failureMessage: null });
  });

  it('submits explicit failure without blocking diagnostics during a critical condition', async () => {
    sessions = [session];
    readiness = { ready: false, errors: { 'critical-incident': ['blocked'] } };
    handlers['/ritual-sessions/session-1/finish'] = () => reply({ ...session, result: 'FAILED' });
    page();
    await screen.findByText('Попытка 1 · выполняется');
    expect(screen.getByRole('button', { name: 'Завершить успешно' })).toBeDisabled();
    expect(posts('/finish')).toHaveLength(0);
    await userEvent.type(screen.getByLabelText('Код отказа'), 'OPERATOR_ABORT');
    await userEvent.type(screen.getByLabelText('Причина отказа'), 'Проверка не пройдена');
    await userEvent.click(screen.getByRole('button', { name: 'Завершить с отказом' }));
    await waitFor(() => expect(posts('/finish')).toHaveLength(1));
    expect(JSON.parse(posts('/finish')[0][1].body)).toEqual({ failureCode: 'OPERATOR_ABORT', failureMessage: 'Проверка не пройдена' });
  });

  it('lets Chief sanction and renew calendar at the server material revision', async () => {
    handlers['/season-plans/plan-1/ritual-sanctions'] = () => reply({ id: 'sanction-1' });
    handlers['/season-plans/plan-1/calendar-renewals'] = () => reply({ receiptId: 'calendar-1' });
    page(chief);
    await userEvent.click(await screen.findByRole('button', { name: 'Санкционировать запуск' }));
    await screen.findByText('Санкция выдана. Ритуал не запущен.');
    expect(JSON.parse(posts('/ritual-sanctions')[0][1].body)).toMatchObject({ materialRevision: 3, operationId: expect.any(String) });
    await userEvent.click(screen.getByRole('button', { name: 'Обновить календарное подтверждение' }));
    await screen.findByText('Календарное подтверждение обновлено.');
    expect(JSON.parse(posts('/calendar-renewals')[0][1].body)).toEqual({ materialRevision: 3 });
    expect(screen.queryByRole('button', { name: 'Начать ритуал' })).not.toBeInTheDocument();
  });

  it('records existing condition evidence only for its owner role', async () => {
    plan.approvalConditions = [{ key: 'weather/check', displayText: 'Проверка погоды', evidenceRequirement: 'Signed weather receipt', ownerRole: 'TALENT_COORDINATOR' }];
    handlers['/season-plans/plan-1/approval-conditions/weather%2Fcheck/evidence'] = () => reply({ conditionKey: 'weather/check', evidenceReference: 'ref-1' });
    page();
    await userEvent.type(await screen.findByLabelText('Доказательство: Проверка погоды'), 'ref-1');
    await userEvent.click(screen.getByRole('button', { name: 'Подтвердить условие Проверка погоды' }));
    await waitFor(() => expect(posts('/approval-conditions/weather%2Fcheck/evidence')).toHaveLength(1));
    expect(JSON.parse(posts('/approval-conditions/weather%2Fcheck/evidence')[0][1].body)).toEqual({ materialRevision: 3, evidenceReference: 'ref-1' });
    expect(await screen.findByText('Доказательство сохранено.')).toBeVisible();
    expect(screen.getByText(/Signed weather receipt/)).toBeVisible();
  });

  it('marks readiness only through the persisted transition endpoint', async () => {
    plan.status = 'APPROVED';
    handlers['/season-plans/plan-1/mark-ritual-ready'] = () => { plan = { ...plan, status: 'RITUAL_READY' }; return reply(plan); };
    page();
    await userEvent.click(await screen.findByRole('button', { name: 'Перевести в готовность' }));
    expect(await screen.findByText('Готов к ритуалу')).toBeInTheDocument();
    expect(posts('/mark-ritual-ready')).toHaveLength(1);
    expect(screen.getByRole('button', { name: 'Начать ритуал' })).toHaveFocus();
  });
});
