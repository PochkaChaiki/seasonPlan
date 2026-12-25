import '@testing-library/jest-dom/vitest';
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react';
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
async function findApprovalRecord() {
  const records = await screen.findByRole('region', { name: 'Записи аудита' });
  return within(records).getByText('Отчёт утверждён');
}
beforeEach(() => {
  fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => Response.json({ items: [item], hasMore: false }));
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('AuditLogPage', () => {
  it('shows readable, read-only entries immediately without hashes or technical fields', async () => {
    const { container } = renderPage();
    expect(await findApprovalRecord()).toBeVisible();
    expect(screen.getByText('chief')).toBeInTheDocument();
    expect(screen.getByText(item.comment)).toBeInTheDocument();
    expect(screen.getByText('02.01.2027, 00:00:00 (UTC)')).toBeVisible();
    expect(screen.getByText('Фильтры').closest('details')).not.toHaveAttribute('open');
    expect(container).not.toHaveTextContent(/hash-1|report-1|plan-1|SEASON_REPORT_APPROVED/);
    expect(container.querySelector('img')).toBeNull();
    expect(screen.queryByRole('button', { name: /Удалить|Изменить/ })).not.toBeInTheDocument();
    expect(fetchMock.mock.calls[0][0]).toBe('/api/audit-log?limit=50&offset=0');
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: 'GET', credentials: 'include' });
  });

  it('localizes approval evidence from other actors and preserves human comments', async () => {
    const actorId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
    const approvalId = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';
    const calendarId = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc';
    fetchMock.mockResolvedValue(Response.json({ hasMore: false, items: [
      { ...item, id: 's', actorId, action: 'RITUAL_LAUNCH_SANCTIONED', comment: `approval=${approvalId} revision=4` },
      { ...item, id: 'r', actorId, action: 'SEASON_CALENDAR_RENEWED', comment: `approval=${approvalId} previous=${calendarId} policy=renewal-v1` },
      { ...item, actorId, comment: 'Замечания устранены. Сезон принят.' }
    ] }));
    renderPage();
    const region = await screen.findByRole('region', { name: 'Записи аудита' });
    const records = within(region);
    expect(records.getAllByText('Другой пользователь')).toHaveLength(3);
    expect(records.getByText('Санкция выдана для версии плана 4.')).toBeVisible();
    expect(records.getByText('Календарное подтверждение заменено.')).toBeVisible();
    expect(records.getByText('Замечания устранены. Сезон принят.')).toBeVisible();
    expect(region).not.toHaveTextContent(/aaaaaaaa|bbbbbbbb|cccccccc|renewal-v1/);
  });

  it('translates both participant profile audit comments', async () => {
    fetchMock.mockResolvedValue(Response.json({ hasMore: false, items: [
      { ...item, id: 'one', action: 'WORK_PARTICIPANT_PROFILE_UPDATED', comment: 'Participant profile updated' },
      { ...item, id: 'two', action: 'WORK_PARTICIPANT_PROFILE_UPDATED', comment: 'Own participant talents updated' }
    ] }));
    renderPage();
    const records = within(await screen.findByRole('region', { name: 'Записи аудита' }));
    expect(records.getAllByText('Данные участника изменены')).toHaveLength(2);
    expect(screen.getByText('Координатор обновил данные участника.')).toBeVisible();
    expect(screen.getByText('Участник обновил свои таланты.')).toBeVisible();
  });

  it('applies supported filters to server queries, paginates with hasMore, and resets offset on filtering', async () => {
    fetchMock.mockImplementation(async (url) => Response.json({ items: [item], hasMore: !url.includes('offset=25') }));
    const user = userEvent.setup();
    renderPage();
    await findApprovalRecord();
    await user.click(screen.getByText('Фильтры'));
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
    await findApprovalRecord();
    expect(fetchMock.mock.calls[0][0]).toContain('seasonPlanId=plan-1');
    await userEvent.setup().click(screen.getByText('Фильтры'));
    expect(screen.queryByRole('textbox', { name: 'План сезона' })).not.toBeInTheDocument();
  });

  it('validates date order before requesting and sends UTC instants for valid dates', async () => {
    const user = userEvent.setup();
    renderPage();
    await findApprovalRecord();
    await user.click(screen.getByText('Фильтры'));
    const start = within(screen.getByRole('group', { name: 'Начало' }));
    const end = within(screen.getByRole('group', { name: 'Конец' }));
    await user.type(start.getByLabelText('Дата'), '02.02.2027');
    await user.type(start.getByLabelText('Время'), '12:00');
    await user.type(end.getByLabelText('Дата'), '01.02.2027');
    await user.type(end.getByLabelText('Время'), '12:00');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Начало периода должно быть раньше конца');
    expect(fetchMock).toHaveBeenCalledOnce();
    await user.clear(end.getByLabelText('Дата'));
    await user.type(end.getByLabelText('Дата'), '03.02.2027');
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
    expect(screen.queryByText(item.comment)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
    expect(await findApprovalRecord()).toBeVisible();
  });

  it('ignores a previous actor’s pending response after the actor changes', async () => {
    let resolveOld;
    fetchMock.mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve; }))
      .mockImplementation(async () => Response.json({ items: [{ ...item, id: 'new-audit', comment: 'Новая запись' }], hasMore: false }));
    const view = render(<MemoryRouter><AuditLogPage currentActor={chief} /></MemoryRouter>);
    view.rerender(<MemoryRouter><AuditLogPage currentActor={{ id: 'planner', roles: ['FAIRY_PLANNER'] }} /></MemoryRouter>);
    expect(await screen.findByText('Новая запись')).toBeInTheDocument();
    await act(async () => { resolveOld(Response.json({ items: [item], hasMore: false })); });
    expect(screen.queryByText(item.comment)).not.toBeInTheDocument();
    expect(screen.getByText('Новая запись')).toBeInTheDocument();
  });

  it('shows an empty result without a made-up total count', async () => {
    fetchMock.mockResolvedValue(Response.json({ items: [], hasMore: false }));
    renderPage('/audit-log', { id: 'planner-id', roles: ['FAIRY_PLANNER'] });
    expect(await screen.findByText('Записей нет.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Предыдущая страница' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled();
  });
});
