import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import PreparationPage from './PreparationPage.jsx';

const actor = { id: 'coordinator', roles: ['TALENT_COORDINATOR'] };
const plan = { id: 'plan-1', status: 'APPROVED', readinessChecklist: [{ key: 'calendar-reviewed', complete: false }] };
function renderPage(currentActor = actor) {
  return render(<MemoryRouter><PreparationPage id="plan-1" currentActor={currentActor} /></MemoryRouter>);
}
function mockApi({ deniedPlan = false, ready = false } = {}) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
    const path = String(url).replace('/api', '');
    if (path.endsWith('/readiness')) return Response.json({ ready, errors: ready ? {} : { tasks: ['Требуется категория WEATHER'] } });
    if (path.endsWith('/required-work')) return Response.json([{ taskId: null, category: 'WEATHER', complete: false }]);
    if (path.includes('/readiness-checklist/')) return Response.json({ ...plan, readinessChecklist: [{ key: 'calendar-reviewed', complete: true }] });
    if (path.endsWith('/mark-ritual-ready')) return Response.json({ ...plan, status: 'RITUAL_READY' });
    if (path === '/season-plans/plan-1' && !options?.body) return deniedPlan ? Response.json({ message: 'PLAN denied' }, { status: 403 }) : Response.json(plan);
    throw new Error(`Unexpected request ${path}`);
  });
}
afterEach(() => { cleanup(); vi.restoreAllMocks(); });
describe('PreparationPage', () => {
  it('replaces legacy pollen controls with the standalone page and sends no requests for pollen-only users', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch');
    renderPage({ roles: ['POLLEN_GUARDIAN'] });
    expect(screen.getByRole('link', { name: 'Пыльца и резерв' })).toHaveAttribute('href', '/season-plans/plan-1/pollen');
    expect(screen.queryByRole('button', { name: 'Запросить резерв' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Задачи и назначения' })).not.toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
  });
  it('shows server readiness reasons, required categories and completes checklist items', async () => {
    const user = userEvent.setup(); const fetch = mockApi(); renderPage();
    expect(await screen.findByText('Требуется категория WEATHER')).toBeInTheDocument();
    expect(await screen.findByText('WEATHER: задача отсутствует')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Подтвердить готовность' })).toBeDisabled();
    await user.click(await screen.findByRole('button', { name: 'Выполнить calendar-reviewed' }));
    expect(await screen.findByText('calendar-reviewed: выполнен')).toBeInTheDocument();
    expect(fetch.mock.calls.some(([url]) => String(url).includes('/readiness-checklist/calendar-reviewed/complete'))).toBe(true);
  });
  it('marks a server-ready plan ready and displays the returned status', async () => {
    const user = userEvent.setup(); mockApi({ ready: true }); renderPage();
    await waitFor(() => expect(screen.getByRole('button', { name: 'Подтвердить готовность' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: 'Подтвердить готовность' }));
    expect((await screen.findAllByText(/RITUAL_READY/)).length).toBeGreaterThan(0);
  });
  it('does not make PLAN access a prerequisite for readiness or tasks navigation', async () => {
    mockApi({ deniedPlan: true }); renderPage();
    expect(await screen.findByText('Требуется категория WEATHER')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Задачи и назначения' })).toHaveAttribute('href', '/season-plans/plan-1/tasks');
    expect(screen.queryByText('PLAN denied')).not.toBeInTheDocument();
    expect(screen.getByText(/Чек-лист недоступен/)).toBeInTheDocument();
  });
  it('does not claim readiness when the server returns false without details', async () => {
    mockApi(); vi.mocked(fetch).mockImplementation(async (url) => String(url).endsWith('/readiness') ? Response.json({ ready: false, errors: {} }) : String(url).endsWith('/required-work') ? Response.json([]) : Response.json(plan));
    renderPage();
    expect(await screen.findByText('Готовность не подтверждена сервером.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Подтвердить готовность' })).toBeDisabled();
  });
});
