import '@testing-library/jest-dom/vitest';
import { act, cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import AuditLogPage from './AuditLogPage.jsx';

const chief = { id: 'chief-id', roles: ['CHIEF_GUARDIAN'] };
const item = { id: 'audit-1', seasonPlanId: 'plan-1', objectId: 'report-1',
  action: 'SEASON_REPORT_APPROVED', actorId: 'chief', createdAt: '2027-01-02T00:00:00Z',
  comment: '<img src=x onerror=alert(1)>', payloadHash: 'hash-1' };
let fetchMock;
function renderPage(path = '/audit-log', actor = chief, props = {}) {
  return render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/audit-log" element={<AuditLogPage currentActor={actor} {...props} />} />
    <Route path="/season-plans/:id/audit-log" element={<AuditLogPage currentActor={actor} {...props} />} />
  </Routes></MemoryRouter>);
}
beforeEach(() => {
  fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => Response.json({ items: [item], hasMore: false }));
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('AuditLogPage', () => {
  it('loads authorized global audit records as escaped read-only text', async () => {
    const { container } = renderPage();
    expect(await screen.findByText('report-1')).toBeInTheDocument();
    expect(screen.getByText('chief')).toBeInTheDocument();
    expect(screen.getByText(item.comment)).toBeInTheDocument();
    expect(screen.getByText('hash-1')).toBeInTheDocument();
    expect(container.querySelector('img')).toBeNull();
    expect(screen.queryByRole('button', { name: /Удалить|Изменить/ })).not.toBeInTheDocument();
    expect(fetchMock.mock.calls[0][0]).toBe('/api/audit-log?limit=50&offset=0');
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: 'GET', credentials: 'include' });
  });

  it('applies supported filters to server queries, paginates with hasMore, and resets offset on filtering', async () => {
    fetchMock.mockImplementation(async (url) => Response.json({ items: [item], hasMore: !url.includes('offset=25') }));
    const user = userEvent.setup();
    renderPage();
    await screen.findByText('report-1');
    await user.type(screen.getByLabelText('Объект'), 'task-77');
    await user.type(screen.getByLabelText('Пользователь'), 'planner');
    await user.selectOptions(screen.getByLabelText('Действие'), 'SEASON_REPORT_APPROVED');
    await user.selectOptions(screen.getByLabelText('Записей на странице'), '25');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    await waitFor(() => expect(fetchMock.mock.calls.at(-1)[0]).toContain('objectId=task-77'));
    let query = new URL(fetchMock.mock.calls.at(-1)[0], 'https://test').searchParams;
    expect(Object.fromEntries(query)).toEqual({ objectId: 'task-77', actorId: 'planner', action: 'SEASON_REPORT_APPROVED', limit: '25', offset: '0' });
    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled());
    query = new URL(fetchMock.mock.calls.at(-1)[0], 'https://test').searchParams;
    expect(query.get('offset')).toBe('25');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    await waitFor(() => expect(fetchMock.mock.calls.at(-1)[0]).toContain('offset=0'));
    expect(fetchMock.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
  });

  it('supports optional plan route and cannot change its plan filter', async () => {
    renderPage('/season-plans/plan-1/audit-log');
    await screen.findByText('report-1');
    expect(fetchMock.mock.calls[0][0]).toContain('seasonPlanId=plan-1');
    expect(screen.queryByRole('textbox', { name: 'План сезона' })).not.toBeInTheDocument();
  });

  it('validates date order before requesting and sends UTC instants for valid dates', async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByText('report-1');
    await user.type(screen.getByLabelText('С даты'), '2027-02-02T12:00');
    await user.type(screen.getByLabelText('До даты'), '2027-02-01T12:00');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Начало периода должно быть раньше конца');
    expect(fetchMock).toHaveBeenCalledOnce();
    await user.clear(screen.getByLabelText('До даты'));
    await user.type(screen.getByLabelText('До даты'), '2027-02-03T12:00');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
    const query = new URL(fetchMock.mock.calls.at(-1)[0], 'https://test').searchParams;
    expect(query.get('from')).toBe(new Date('2027-02-02T12:00').toISOString());
    expect(query.get('to')).toBe(new Date('2027-02-03T12:00').toISOString());
  });

  it('requires an authenticated chief or planner, not administrator status alone', () => {
    const first = renderPage('/audit-log', null);
    expect(screen.getByRole('alert')).toHaveTextContent('Войдите');
    expect(fetchMock).not.toHaveBeenCalled();
    first.unmount();
    renderPage('/audit-log', { roles: [], administrator: true });
    expect(screen.getByRole('alert')).toHaveTextContent('Недостаточно прав');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each([401, 403, 400, 503])('handles server %s without retaining unauthorized entries and supports retry', async (status) => {
    fetchMock.mockResolvedValueOnce(Response.json({}, { status }));
    const user = userEvent.setup();
    renderPage();
    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(screen.queryByText('report-1')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
    expect(await screen.findByText('report-1')).toBeInTheDocument();
  });

  it('ignores a previous actor’s pending response after the actor changes', async () => {
    let resolveOld;
    fetchMock.mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve; }))
      .mockImplementation(async () => Response.json({ items: [{ ...item, id: 'new-audit', objectId: 'new-object' }], hasMore: false }));
    const view = render(<MemoryRouter><AuditLogPage currentActor={chief} /></MemoryRouter>);
    view.rerender(<MemoryRouter><AuditLogPage currentActor={{ id: 'planner', roles: ['FAIRY_PLANNER'] }} /></MemoryRouter>);
    expect(await screen.findByText('new-object')).toBeInTheDocument();
    await act(async () => { resolveOld(Response.json({ items: [item], hasMore: false })); });
    expect(screen.queryByText('report-1')).not.toBeInTheDocument();
    expect(screen.getByText('new-object')).toBeInTheDocument();
  });

  it('shows an empty result without a made-up total count', async () => {
    fetchMock.mockResolvedValue(Response.json({ items: [], hasMore: false }));
    renderPage('/audit-log', { id: 'planner-id', roles: ['FAIRY_PLANNER'] });
    expect(await screen.findByText('Записей нет.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Предыдущая страница' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled();
  });
});
