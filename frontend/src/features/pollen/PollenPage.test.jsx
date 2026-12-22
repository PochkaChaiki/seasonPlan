import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setCsrfToken } from '../../api/lifecycleApi.js';
import PollenPage from './PollenPage.jsx';

const actor = { id: 'guardian', roles: ['POLLEN_GUARDIAN'] };
let plan;
const reservation = { id: 'reserve-1', seasonPlanId: 'plan-1', requestedAmount: 100, confirmedAmount: null, status: 'PENDING', materialRevision: 2 };
let resources;
let handlers;
let calls;
function page(currentActor = actor) {
  return render(<MemoryRouter initialEntries={['/season-plans/plan-1/pollen']}><Routes>
    <Route path="/season-plans/:id/pollen" element={<PollenPage currentActor={currentActor} />} />
  </Routes></MemoryRouter>);
}
function reply(body, status = 200) { return Response.json(body, { status }); }
function activeFundedPlan() {
  plan.status = 'ACTIVE';
  resources.latest = { ...reservation, status: 'CONFIRMED', confirmedAmount: 100 };
  resources.authoritativeConfirmed = resources.latest;
}
function posts(path) { return calls.filter(([url, options]) => url.endsWith(path) && options.method === 'POST'); }

beforeEach(() => {
  sessionStorage.clear();
  setCsrfToken('session-token', 'X-CSRF-TEST');
  plan = { id: 'plan-1', status: 'SUBMITTED' };
  resources = { planId: 'plan-1', materialRevision: 2, latest: null, authoritativeConfirmed: null, unresolvedOperationId: null };
  handlers = {};
  calls = [];
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options = {}) => {
    calls.push([url, options]);
    const path = url.replace('/api', '');
    if (handlers[path]) return handlers[path](options);
    if (path === '/auth/csrf') return reply({ token: 'csrf-token', headerName: 'X-CSRF-TEST' });
    if (path === '/season-plans/plan-1') return reply(plan);
    if (path.endsWith('/pollen-resources')) return reply(resources);
    if (path === '/pollen-capacity') return reply({ availableGrams: 250.125, version: 'tree-v3' });
    if (path.endsWith('/pollen-usage')) return reply({}, 404);
    throw new Error(`Unexpected ${path}`);
  });
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); setCsrfToken(null); });

describe('PollenPage', () => {
  it('fills only the editable request from the server estimate for Егор, then separates the pending decision', async () => {
    const user = userEvent.setup();
    handlers['/season-plans/plan-1/pollen-demand'] = () => reply({ estimate: { grams: 77.125 } });
    handlers['/season-plans/plan-1/pollen-reservations'] = () => {
      resources.latest = { ...reservation, requestedAmount: 70.5 };
      return reply(resources.latest);
    };
    page({ id: 'egor', roles: ['FAIRY_PLANNER', 'CHIEF_GUARDIAN', 'TALENT_COORDINATOR', 'POLLEN_GUARDIAN'] });
    await user.click(await screen.findByRole('button', { name: 'Рассчитать потребность' }));
    const amount = screen.getByLabelText('Запрос, г');
    expect(amount).toHaveValue('77,125');
    expect(amount).toHaveFocus();
    expect(screen.queryByRole('button', { name: 'Подтвердить резерв' })).not.toBeInTheDocument();
    await user.clear(amount);
    await user.type(amount, '70,5000');
    expect(amount).toHaveAccessibleDescription('Введите число больше нуля, не более трёх знаков после запятой.');
    await user.clear(amount);
    await user.type(amount, '70,5');
    await user.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    expect(await screen.findByRole('heading', { name: 'Решение по заявке' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Подтвердить резерв' })).toBeDisabled();
    expect(JSON.parse(posts('/pollen-reservations')[0][1].body).requestedAmount).toBe(70.5);
    expect(posts('/confirm')).toHaveLength(0);
  });

  it.each([[79.999, 'Резерв расходуется'], [80, 'Израсходовано не менее 80%'], [100, 'Резерв исчерпан'], [100.001, 'Резерв превышен']])('shows visible threshold feedback for %s grams', async (actualGrams, label) => {
    activeFundedPlan();
    handlers['/season-plans/plan-1/pollen-usage'] = () => reply({ actualGrams, confirmedGrams: 100 });
    page();
    expect(await screen.findByText(label)).toBeVisible();
  });

  it('loads fresh resources without readiness or cached workflow data', async () => {
    sessionStorage.setItem('seasonPlan.workflow', JSON.stringify({ reservationsByPlan: { 'plan-1': { status: 'CONFIRMED' } } }));
    resources.latest = reservation;
    page();
    expect(await screen.findByText('Ожидает')).toBeInTheDocument();
    expect(screen.getByText('В Древе доступно: 250,125 г')).toBeInTheDocument();
    expect(screen.getByText('Подтверждённого резерва нет')).toBeInTheDocument();
    expect(calls.some(([url]) => url.includes('readiness'))).toBe(false);
  });

  it('does not fetch resources after plan access is denied', async () => {
    handlers['/season-plans/plan-1'] = () => reply({ message: 'Access denied' }, 403);
    page();
    expect(await screen.findByText(/У вас нет доступа/)).toBeInTheDocument();
    expect(calls).toHaveLength(1);
    expect(screen.queryByRole('button', { name: 'Запросить резерв' })).not.toBeInTheDocument();
  });

  it('does not expose mutations to a coordinator', async () => {
    page({ id: 'coordinator', roles: ['TALENT_COORDINATOR'] });
    await screen.findByText('В Древе доступно: 250,125 г');
    expect(screen.queryByRole('button', { name: 'Запросить резерв' })).not.toBeInTheDocument();
  });

  it('shows missing demand policy, without a local estimate', async () => {
    handlers['/season-plans/plan-1/pollen-demand'] = () => reply({ code: 'POLLEN_POLICY_UNAVAILABLE', policy: 'demand-v1' }, 503);
    page();
    await userEvent.click(await screen.findByRole('button', { name: 'Рассчитать потребность' }));
    expect(await screen.findByText(/Расчёт потребности недоступен/)).toBeInTheDocument();
    expect(screen.queryByText(/Расчёт: /)).not.toBeInTheDocument();
    const [, options] = posts('/pollen-demand')[0];
    expect(JSON.parse(options.body)).toMatchObject({ materialRevision: 2 });
    expect(options.headers['X-CSRF-TEST']).toBe('session-token');
    expect(calls.some(([url]) => url.endsWith('/auth/csrf'))).toBe(false);
  });

  it('displays the server demand without exposing policy metadata', async () => {
    handlers['/season-plans/plan-1/pollen-demand'] = () => reply({ estimate: { grams: 77.125, policyVersion: 'approved-v2' }, historicalEvidenceCount: 3 });
    page();
    await userEvent.click(await screen.findByRole('button', { name: 'Рассчитать потребность' }));
    expect(await screen.findByText('Расчёт: 77,125 г')).toBeInTheDocument();
    expect(screen.queryByText(/approved-v2/)).not.toBeInTheDocument();
  });

  it('keeps request identity across a lost response and remount', async () => {
    handlers['/season-plans/plan-1/pollen-reservations'] = () => { throw new Error('offline'); };
    const view = page();
    await userEvent.type(await screen.findByLabelText('Запрос, г'), '100');
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    await screen.findByText(/Нет связи с сервером/);
    view.unmount();
    page();
    const amount = await screen.findByLabelText('Запрос, г');
    handlers['/season-plans/plan-1/pollen-demand'] = () => reply({ estimate: { grams: 77.125 } });
    await userEvent.click(screen.getByRole('button', { name: 'Рассчитать потребность' }));
    await screen.findByText('Расчёт: 77,125 г');
    expect(amount).toHaveValue('100');
    handlers['/season-plans/plan-1/pollen-reservations'] = () => { resources.latest = reservation; return reply(reservation); };
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    await screen.findByText('Ожидает');
    expect(posts('/pollen-reservations').map(([, o]) => JSON.parse(o.body).requestId)[0]).toBe(JSON.parse(posts('/pollen-reservations')[1][1].body).requestId);
    expect(screen.getByText('Подтверждённого резерва нет')).toBeInTheDocument();
  });

  it('allows a lower-volume request after an authoritative validation denial', async () => {
    handlers['/season-plans/plan-1/pollen-reservations'] = () => reply({ errors: { requestedAmount: ['insufficient Pollen Tree capacity'] } }, 400);
    page();
    await userEvent.type(await screen.findByLabelText('Запрос, г'), '300');
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    await screen.findByText(/В Древе не хватает пыльцы/);
    await userEvent.clear(screen.getByLabelText('Запрос, г'));
    await userEvent.type(screen.getByLabelText('Запрос, г'), '100');
    handlers['/season-plans/plan-1/pollen-reservations'] = () => { resources.latest = reservation; return reply(reservation); };
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    await screen.findByText('Ожидает');
    expect(JSON.parse(posts('/pollen-reservations')[0][1].body).requestId).not.toBe(JSON.parse(posts('/pollen-reservations')[1][1].body).requestId);
  });

  it('preserves pending operation metadata and reconciles before reporting confirmation', async () => {
    const operationId = '77777777-7777-4777-8777-777777777777';
    handlers['/season-plans/plan-1/pollen-reservations'] = () => { resources.unresolvedOperationId = operationId; return reply({ code: 'POLLEN_OPERATION_PENDING', operationId }, 503); };
    handlers[`/season-plans/plan-1/pollen-operations/${operationId}`] = () => reply({ id: operationId, kind: 'REQUEST', state: 'UNKNOWN' });
    handlers[`/pollen-operations/${operationId}/reconcile`] = () => { resources = { ...resources, latest: reservation, unresolvedOperationId: null }; return reply(reservation); };
    page();
    await userEvent.type(await screen.findByLabelText('Запрос, г'), '100');
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    expect(await screen.findByText('Операция ожидает сверки')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Проверить операцию' }));
    expect(await screen.findByText('Запрос резерва: результат пока неизвестен')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Сверить резерв' }));
    await screen.findByText('Ожидает');
    expect(screen.queryByText('Операция ожидает сверки')).not.toBeInTheDocument();
    const firstRequestId = JSON.parse(posts('/pollen-reservations')[0][1].body).requestId;
    handlers['/season-plans/plan-1/pollen-reservations'] = () => reply(reservation);
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    await waitFor(() => expect(posts('/pollen-reservations')).toHaveLength(2));
    expect(JSON.parse(posts('/pollen-reservations')[1][1].body).requestId).toBe(firstRequestId);
  });

  it.each(['Подтвердить резерв', 'Отклонить резерв', 'Изменить объём'])('sends %s through the current backend route', async (action) => {
    resources.latest = reservation;
    const suffix = action === 'Подтвердить резерв' ? '/pollen-reservations/reserve-1/confirm' : action === 'Отклонить резерв' ? '/pollen-reservations/reserve-1/reject' : '/season-plans/plan-1/pollen-reservations/reserve-1/amend';
    handlers[suffix] = () => reply(action === 'Изменить объём' ? { reservation, operation: { id: 'amend' } } : reservation);
    page();
    await screen.findByText('Ожидает');
    await userEvent.type(screen.getByLabelText('Запрос, г'), '110.125');
    if (action === 'Подтвердить резерв') await userEvent.type(screen.getByLabelText('К подтверждению, г'), '90,125');
    await userEvent.type(screen.getByLabelText(action === 'Изменить объём' ? 'Причина изменения' : 'Комментарий к решению'), 'Уточнение');
    await userEvent.click(screen.getByRole('button', { name: action }));
    await waitFor(() => expect(posts(suffix)).toHaveLength(1));
    const body = JSON.parse(posts(suffix)[0][1].body);
    if (action === 'Подтвердить резерв') expect(body).toEqual({ confirmedAmount: 90.125, comment: 'Уточнение' });
    if (action === 'Отклонить резерв') expect(body).toEqual({ comment: 'Уточнение' });
    if (action === 'Изменить объём') expect(body).toMatchObject({ requestedAmount: 110.125, reason: 'Уточнение', operationId: expect.any(String) });
  });

  it('allows a corrected amendment after authoritative validation denial', async () => {
    resources.latest = reservation;
    handlers['/season-plans/plan-1/pollen-reservations/reserve-1/amend'] = () => reply({ errors: { requestedAmount: ['insufficient Pollen Tree capacity'] } }, 400);
    page();
    await userEvent.type(await screen.findByLabelText('Запрос, г'), '300');
    await userEvent.type(screen.getByLabelText('Причина изменения'), 'Уточнение');
    await userEvent.click(screen.getByRole('button', { name: 'Изменить объём' }));
    await screen.findByText(/В Древе не хватает пыльцы/);
    await userEvent.clear(screen.getByLabelText('Запрос, г'));
    await userEvent.type(screen.getByLabelText('Запрос, г'), '110');
    handlers['/season-plans/plan-1/pollen-reservations/reserve-1/amend'] = () => reply({ reservation, operation: { id: 'corrected-amend' } });
    await userEvent.click(screen.getByRole('button', { name: 'Изменить объём' }));
    await waitFor(() => expect(posts('/amend')).toHaveLength(2));
    expect(JSON.parse(posts('/amend')[0][1].body).operationId).not.toBe(JSON.parse(posts('/amend')[1][1].body).operationId);
  });

  it('keeps the amendment retry key after reconciling a separate server operation ID', async () => {
    resources.latest = reservation;
    const reconciliationId = 'server-amendment';
    let operationId;
    handlers['/season-plans/plan-1/pollen-reservations/reserve-1/amend'] = (o) => {
      operationId = JSON.parse(o.body).operationId;
      handlers[`/season-plans/plan-1/pollen-operations/${reconciliationId}`] = () => reply({ id: reconciliationId, kind: 'AMEND', state: 'UNKNOWN' });
      handlers[`/pollen-operations/${reconciliationId}/reconcile`] = () => reply(reservation);
      return reply({ code: 'POLLEN_OPERATION_PENDING', operationId: reconciliationId }, 503);
    };
    page();
    await userEvent.type(await screen.findByLabelText('Запрос, г'), '110');
    await userEvent.type(screen.getByLabelText('Причина изменения'), 'Уточнение');
    await userEvent.click(screen.getByRole('button', { name: 'Изменить объём' }));
    await screen.findByText(/Операция ожидает сверки/);
    await userEvent.click(screen.getByRole('button', { name: 'Проверить операцию' }));
    await screen.findByText('Изменение объёма: результат пока неизвестен');
    await userEvent.click(screen.getByRole('button', { name: 'Сверить резерв' }));
    await waitFor(() => expect(screen.queryByText(/Операция ожидает сверки/)).not.toBeInTheDocument());
    handlers['/season-plans/plan-1/pollen-reservations/reserve-1/amend'] = () => reply({ reservation, operation: { id: reconciliationId } });
    await userEvent.click(screen.getByRole('button', { name: 'Повторить исходное изменение объёма' }));
    await waitFor(() => expect(posts('/amend')).toHaveLength(2));
    expect(JSON.parse(posts('/amend')[1][1].body)).toEqual({ operationId, requestedAmount: 110, reason: 'Уточнение' });
  });

  it('replays the original amendment after a lost response and atomic reservation replacement', async () => {
    resources.latest = { ...reservation, status: 'CONFIRMED' };
    const replacement = { ...reservation, id: 'replacement', requestedAmount: 110 };
    const amendPath = '/season-plans/plan-1/pollen-reservations/reserve-1/amend';
    const user = userEvent.setup();
    handlers[amendPath] = () => { throw new Error('offline'); };
    const view = page();
    await user.type(await screen.findByLabelText('Запрос, г'), '110');
    await user.type(screen.getByLabelText('Причина изменения'), 'Замена');
    await user.click(screen.getByRole('button', { name: 'Изменить объём' }));
    await screen.findByText(/Нет связи с сервером/);
    view.unmount();
    resources.unresolvedOperationId = 'unknown-amend';
    handlers['/season-plans/plan-1/pollen-operations/unknown-amend'] = () => reply({ id: 'unknown-amend', kind: 'AMEND', state: 'UNKNOWN' });
    handlers['/pollen-operations/unknown-amend/reconcile'] = () => {
      resources = { ...resources, latest: replacement, unresolvedOperationId: null };
      return reply(replacement);
    };
    handlers[amendPath] = () => reply({ reservation: replacement, operation: { id: 'unknown-amend' } });
    page();
    await user.click(await screen.findByRole('button', { name: 'Проверить операцию' }));
    await screen.findByText('Изменение объёма: результат пока неизвестен');
    await user.click(screen.getByRole('button', { name: 'Сверить резерв' }));
    await screen.findByText('Запрошено: 110 г');
    await user.click(screen.getByRole('button', { name: 'Повторить исходное изменение объёма' }));
    await waitFor(() => expect(posts('/amend')).toHaveLength(2));
    expect(posts('/amend')[1][0]).toBe(`/api${amendPath}`);
    expect(posts('/amend')[1][1].body).toBe(posts('/amend')[0][1].body);
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Повторить исходное изменение объёма' })).not.toBeInTheDocument());
  });

  it('can calculate demand for a new revision after an unavailable-policy response', async () => {
    handlers['/season-plans/plan-1/pollen-demand'] = () => reply({ code: 'POLLEN_POLICY_UNAVAILABLE' }, 503);
    page();
    await userEvent.click(await screen.findByRole('button', { name: 'Рассчитать потребность' }));
    await screen.findByText(/Расчёт потребности недоступен/);
    resources.materialRevision = 3;
    await userEvent.click(screen.getByRole('button', { name: 'Обновить' }));
    await screen.findByText('В Древе доступно: 250,125 г');
    handlers['/season-plans/plan-1/pollen-demand'] = () => reply({ estimate: { grams: 80, policyVersion: 'approved-v3' }, historicalEvidenceCount: 0 });
    await userEvent.click(screen.getByRole('button', { name: 'Рассчитать потребность' }));
    await screen.findByText('Расчёт: 80 г');
    expect(JSON.parse(posts('/pollen-demand')[1][1].body).materialRevision).toBe(3);
  });

  it('blocks new consumption during review and while any resource operation is unresolved', async () => {
    const view = page();
    await userEvent.type(await screen.findByLabelText('Расход, г'), '10');
    expect(screen.getByRole('button', { name: 'Записать расход' })).toBeDisabled();
    view.unmount();
    activeFundedPlan();
    resources.unresolvedOperationId = 'pending-reservation';
    page();
    await userEvent.type(await screen.findByLabelText('Расход, г'), '10');
    expect(screen.getByRole('button', { name: 'Записать расход' })).toBeDisabled();
    expect(posts('/pollen-consumption')).toHaveLength(0);
  });

  it('allows a new consumption amount after a definitive server validation error', async () => {
    activeFundedPlan();
    handlers['/season-plans/plan-1/pollen-consumption'] = () => reply({ errors: { grams: ['Объём отклонён.'] } }, 400);
    page();
    const grams = await screen.findByLabelText('Расход, г');
    await userEvent.type(grams, '10');
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText(/Объём отклонён/);
    await userEvent.clear(grams);
    await userEvent.type(grams, '20');
    handlers['/season-plans/plan-1/pollen-consumption'] = () => reply({ reservationId: 'reserve-1', confirmedGrams: 100, actualGrams: 20, sourceVersion: 'usage-v4' });
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    expect(await screen.findByText('Расход: 20 / 100 г')).toBeInTheDocument();
    expect(posts('/pollen-consumption').map(([, options]) => JSON.parse(options.body).grams)).toEqual([10, 20]);
  });

  it('does not send a reservation operation to consumption reconciliation', async () => {
    activeFundedPlan();
    handlers['/season-plans/plan-1/pollen-consumption'] = () => reply({ code: 'POLLEN_OPERATION_PENDING', operationId: 'pending-reservation' }, 503);
    handlers['/season-plans/plan-1/pollen-operations/pending-reservation'] = () => reply({ id: 'pending-reservation', kind: 'CONFIRM', state: 'UNKNOWN' });
    page();
    await userEvent.type(await screen.findByLabelText('Расход, г'), '10');
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Проверить операцию' }));
    expect(await screen.findByText('Подтверждение резерва: результат пока неизвестен')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Сверить расход' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Сверить резерв' })).toBeEnabled();
  });

  it('records consumption with a stable event key and reconciles its pending operation', async () => {
    activeFundedPlan();
    const operationId = '88888888-8888-4888-8888-888888888888';
    handlers[`/season-plans/plan-1/pollen-operations/${operationId}`] = () => reply({ id: operationId, kind: 'CONSUME', state: 'UNKNOWN' });
    let attempts = 0;
    handlers['/season-plans/plan-1/pollen-consumption'] = () => { attempts++; return attempts === 1 ? Promise.reject(new Error('offline')) : reply({ code: 'POLLEN_OPERATION_PENDING', operationId }, 503); };
    handlers[`/pollen-consumption-operations/${operationId}/reconcile`] = () => reply({ reservationId: 'reserve-1', confirmedGrams: 100, actualGrams: 80.125, sourceVersion: 'usage-v4' });
    page();
    await userEvent.type(await screen.findByLabelText('Расход, г'), '80.125');
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText(/Нет связи с сервером/);
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Проверить операцию' }));
    await screen.findByText('Расход ожидает сверки');
    const bodies = posts('/pollen-consumption').map(([, o]) => JSON.parse(o.body));
    expect(bodies[0]).toEqual(bodies[1]);
    expect(bodies[0].grams).toBe(80.125);
    await userEvent.click(screen.getByRole('button', { name: 'Сверить расход' }));
    expect(await screen.findByText('Расход: 80,125 / 100 г')).toBeInTheDocument();
  });

  it('keeps the first lost consumption key after reconciling a different operation', async () => {
    activeFundedPlan();
    const consumePath = '/season-plans/plan-1/pollen-consumption';
    const firstUsage = { reservationId: 'reserve-1', confirmedGrams: 100, actualGrams: 10, sourceVersion: 'usage-first' };
    const view = page();
    handlers[consumePath] = () => { throw new Error('offline'); };
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Расход, г'), '10');
    await user.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText(/Нет связи с сервером/);
    view.unmount();
    resources.unresolvedOperationId = 'other-consume';
    handlers['/season-plans/plan-1/pollen-operations/other-consume'] = () => reply({ id: 'other-consume', kind: 'CONSUME', state: 'UNKNOWN' });
    handlers['/pollen-consumption-operations/other-consume/reconcile'] = () => {
      resources.unresolvedOperationId = null;
      return reply({ ...firstUsage, actualGrams: 20, sourceVersion: 'usage-other' });
    };
    page();
    await user.click(await screen.findByRole('button', { name: 'Проверить операцию' }));
    await user.click(await screen.findByRole('button', { name: 'Сверить расход' }));
    await screen.findByText('Расход: 20 / 100 г');
    handlers[consumePath] = () => reply(firstUsage);
    await user.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText('Расход: 10 / 100 г');
    expect(posts('/pollen-consumption')[1][1].body).toBe(posts('/pollen-consumption')[0][1].body);
  });

  it('preserves a reconciled rejection receipt when the plan becomes invisible', async () => {
    resources.latest = reservation;
    resources.unresolvedOperationId = 'pending-reject';
    handlers['/season-plans/plan-1/pollen-operations/pending-reject'] = () => reply({ id: 'pending-reject', reservationId: 'reserve-1', kind: 'REJECT', state: 'UNKNOWN' });
    handlers['/pollen-operations/pending-reject/reconcile'] = () => {
      handlers['/season-plans/plan-1'] = () => reply({ code: 'ACCESS_DENIED' }, 403);
      return reply({ ...reservation, status: 'REJECTED' });
    };
    page();
    await userEvent.click(await screen.findByRole('button', { name: 'Проверить операцию' }));
    await screen.findByText('Отклонение резерва: результат пока неизвестен');
    await userEvent.click(screen.getByRole('button', { name: 'Сверить резерв' }));
    expect(await screen.findByText('Резерв отклонён.')).toBeInTheDocument();
    expect(await screen.findByText('После отказа план больше недоступен для этой роли.')).toBeInTheDocument();
  });

  it('associates the missing rejection reason with the decision input', async () => {
    resources.latest = reservation;
    page();
    const reason = await screen.findByLabelText('Комментарий к решению');
    expect(reason).toHaveAccessibleDescription('Укажите причину отказа.');
    expect(screen.getByRole('button', { name: 'Отклонить резерв' })).toBeDisabled();
    await userEvent.type(reason, 'Недостаточно пыльцы');
    expect(reason).not.toHaveAccessibleDescription();
    expect(screen.getByRole('button', { name: 'Отклонить резерв' })).toBeEnabled();
  });

  it('shows the rejection receipt if returning the plan to draft revokes the guardian read', async () => {
    resources.latest = reservation;
    handlers['/pollen-reservations/reserve-1/reject'] = () => {
      handlers['/season-plans/plan-1'] = () => reply({ code: 'ACCESS_DENIED' }, 403);
      return reply({ ...reservation, status: 'REJECTED' });
    };
    page();
    await userEvent.type(await screen.findByLabelText('Комментарий к решению'), 'Недостаточно пыльцы');
    await userEvent.click(screen.getByRole('button', { name: 'Отклонить резерв' }));
    expect(await screen.findByText('Резерв отклонён.')).toBeInTheDocument();
    expect(await screen.findByText('После отказа план больше недоступен для этой роли.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Подтвердить резерв' })).not.toBeInTheDocument();
  });

  it('does not present a previous confirmed reserve as funded during replacement', async () => {
    resources.latest = { ...reservation, id: 'replacement' };
    resources.authoritativeConfirmed = { ...reservation, status: 'CONFIRMED', confirmedAmount: 100 };
    resources.unresolvedOperationId = 'pending-amend';
    page();
    await screen.findByText('Ожидает');
    expect(screen.queryByText('Обеспечение: 100 г')).not.toBeInTheDocument();
    expect(screen.getByText('Подтверждённого резерва нет')).toBeInTheDocument();
  });

  it('does not retain access or action controls after a denied refresh', async () => {
    page();
    await screen.findByLabelText('Расход, г');
    handlers['/season-plans/plan-1'] = () => reply({ message: 'Access revoked' }, 403);
    await userEvent.click(screen.getByRole('button', { name: 'Обновить' }));
    await screen.findByText(/У вас нет доступа/);
    expect(screen.queryByLabelText('Расход, г')).not.toBeInTheDocument();
  });

  it('retains the consumption key on an unconfirmed response', async () => {
    activeFundedPlan();
    handlers['/season-plans/plan-1/pollen-consumption'] = () => reply({});
    page();
    await userEvent.type(await screen.findByLabelText('Расход, г'), '10.125');
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText(/Ответ расхода не подтвержден/);
    handlers['/season-plans/plan-1/pollen-consumption'] = () => reply({ reservationId: 'reserve-1', confirmedGrams: 100, actualGrams: 10.125, sourceVersion: 'usage-v5' });
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText('Расход: 10,125 / 100 г');
    expect(JSON.parse(posts('/pollen-consumption')[0][1].body).eventId).toBe(JSON.parse(posts('/pollen-consumption')[1][1].body).eventId);
  });

  it('uses the consumption reconciliation route for a server-discovered CONSUME operation', async () => {
    resources.unresolvedOperationId = 'server-consumption';
    handlers['/season-plans/plan-1/pollen-operations/server-consumption'] = () => reply({ id: 'server-consumption', kind: 'CONSUME', state: 'UNKNOWN' });
    handlers['/pollen-consumption-operations/server-consumption/reconcile'] = () => { resources.unresolvedOperationId = null; return reply({ reservationId: 'reserve-1', confirmedGrams: 100, actualGrams: 20.125, sourceVersion: 'usage-v6' }); };
    page();
    await screen.findByText('Операция ожидает сверки');
    await userEvent.click(screen.getByRole('button', { name: 'Проверить операцию' }));
    await screen.findByText('Расход ожидает сверки');
    expect(screen.queryByRole('button', { name: 'Сверить резерв' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Сверить расход' }));
    await screen.findByText('Расход: 20,125 / 100 г');
    expect(posts('/pollen-consumption-operations/server-consumption/reconcile')).toHaveLength(1);
  });

  it('restores an unclassified operation after a consumption refusal and remount', async () => {
    activeFundedPlan();
    handlers['/season-plans/plan-1/pollen-consumption'] = () => reply({ code: 'POLLEN_OPERATION_PENDING', operationId: 'consume-pending' }, 503);
    const view = page();
    await userEvent.type(await screen.findByLabelText('Расход, г'), '10');
    await userEvent.click(screen.getByRole('button', { name: 'Записать расход' }));
    await screen.findByText('Операция ожидает сверки');
    view.unmount();
    page();
    expect(await screen.findByText('Операция ожидает сверки')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Сверить расход' })).not.toBeInTheDocument();
  });

  it('reports an expired CSRF token without treating the rejected request as a reservation', async () => {
    handlers['/season-plans/plan-1/pollen-reservations'] = () => reply({ code: 'CSRF_INVALID', message: 'Access is denied' }, 403);
    page();
    await userEvent.type(await screen.findByLabelText('Запрос, г'), '10');
    await userEvent.click(screen.getByRole('button', { name: 'Запросить резерв' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Защитный токен сеанса недействителен. Перезагрузите страницу.');
    expect(screen.getByText('Заявка отсутствует')).toBeInTheDocument();
    expect(posts('/pollen-reservations')).toHaveLength(1);
  });

  it('invalidates old resource evidence if refresh fails', async () => {
    resources.latest = { ...reservation, status: 'CONFIRMED', confirmedAmount: 100 };
    resources.authoritativeConfirmed = resources.latest;
    page();
    await screen.findByText('Обеспечение: 100 г');
    handlers['/season-plans/plan-1/pollen-resources'] = () => reply({ message: 'Tree unavailable' }, 503);
    await userEvent.click(screen.getByRole('button', { name: 'Обновить' }));
    await screen.findByText(/Не удалось получить данные о пыльце/);
    expect(screen.queryByText('Обеспечение: 100 г')).not.toBeInTheDocument();
  });
});
