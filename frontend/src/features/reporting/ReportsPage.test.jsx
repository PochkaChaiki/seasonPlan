import '@testing-library/jest-dom/vitest';
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ReportsPage from './ReportsPage.jsx';

const chief = { id: 'chief-id', username: 'chief', roles: ['CHIEF_GUARDIAN'] };
const planner = { id: 'planner-id', username: 'planner', roles: ['FAIRY_PLANNER'] };
const snapshot = {
  seasonType: 'SPRING', catalogVersion: 'catalog-7', materialRevision: 12,
  territories: ['Лес'], phenomena: { bloom: '<img src=x onerror=alert(1)>' },
  targets: { temperature: 15 },
  tasks: [{ id: 'task-1', title: 'Цветение', completed: true, participants: [] }],
  metrics: [{ id: 'metric-1', deviationScore: 2 }], incidents: [], actions: [],
  rituals: [{ id: 'ritual-1', result: 'SUCCESS' }], pollen: { actual: 10 }
};
const draft = { id: 'report-1', seasonPlanId: 'plan-1', version: 1, title: 'Итоги',
  status: 'DRAFT', snapshot, blockers: [], createdBy: 'planner', createdAt: '2027-01-01T00:00:00Z' };
let plan;
let history;
let fetchMock;
let fail;

function renderPage(actor = chief, props = {}) {
  return render(<MemoryRouter initialEntries={['/season-plans/plan-1/reports']}>
    <Routes><Route path="/season-plans/:id/reports" element={<ReportsPage currentActor={actor} {...props} />} /></Routes>
  </MemoryRouter>);
}

beforeEach(() => {
  plan = { id: 'plan-1', status: 'ACTIVE', createdBy: 'planner-id' };
  history = [draft];
  fail = null;
  fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options = {}) => {
    const path = String(url).replace('/api', '');
    const failure = fail?.(path, options);
    if (failure) return failure;
    if (path === '/season-plans/plan-1') return Response.json(plan);
    if (path.endsWith('/kpis') || path.endsWith('/comparison')) {
      return Response.json({ code: 'REPORT_POLICY_UNAVAILABLE' }, { status: 503 });
    }
    if (path.endsWith('/approve')) {
      history = history.map((r) => ({ ...r, status: 'APPROVED', approvedBy: 'chief', approvedAt: '2027-01-02T00:00:00Z' }));
      plan = { ...plan, status: 'COMPLETED' };
      return Response.json(history.at(-1));
    }
    if (path.endsWith('/archive')) { plan = { ...plan, status: 'ARCHIVED' }; return Response.json(plan); }
    if (options.method === 'POST' && (path.endsWith('/reports') || path.endsWith('/presentation'))) {
      const body = JSON.parse(options.body);
      const next = { ...draft, id: 'report-2', version: 2, title: body.title };
      history = [...history, next];
      return Response.json(next);
    }
    if (path.startsWith('/season-plans/plan-1/reports/page?')) {
      const params = new URL(path, 'http://localhost').searchParams;
      const limit = Number(params.get('limit'));
      const offset = Number(params.get('offset'));
      const entries = history.toSorted((a, b) => b.version - a.version).map(({ id, version, status, title }) => ({ id, version, status, title }));
      return Response.json({ items: entries.slice(offset, offset + limit), hasMore: entries.length > offset + limit });
    }
    if (path.endsWith('/reports')) return Response.json(history);
    const version = path.match(/\/versions\/(\d+)$/)?.[1];
    if (version) return Response.json(history.filter((r) => r.version === Number(version)).at(-1));
    throw new Error(`Unexpected request: ${path}`);
  });
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('ReportsPage', () => {
  it('puts actions and blockers before a closed, readable source disclosure', async () => {
    history = [{ ...draft, blockers: ['completed-tasks', 'pollen-totals'] }];
    const { container } = renderPage();
    expect(await screen.findByRole('heading', { name: 'Итоги' })).toBeInTheDocument();
    expect(screen.getByText('Не все обязательные задачи завершены.')).toBeInTheDocument();
    expect(screen.getByText('Нет итоговых данных по пыльце.')).toBeInTheDocument();
    const evidence = screen.getByText('Данные отчёта').closest('details');
    const approve = screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' });
    expect(evidence).not.toHaveAttribute('open');
    expect(approve.compareDocumentPosition(evidence) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(approve).toHaveAccessibleDescription(/Не все обязательные задачи завершены/);
    expect(screen.getByLabelText('Версия отчёта').selectedOptions[0]).toHaveTextContent(/^Версия 1 — Черновик$/);
    const user = userEvent.setup();
    await user.click(screen.getByText('Данные отчёта'));
    const tasks = within(evidence).getByText('Задачи и участие');
    await user.click(tasks);
    expect(within(tasks.closest('details')).getByRole('cell', { name: 'Цветение' })).toBeVisible();
    expect(container).not.toHaveTextContent(/task-1|metric-1|catalog-7|plan-1|2027-01-01T/);
    expect(container.querySelector('pre')).toBeNull();
    await user.click(within(evidence).getByText('Природные явления'));
    expect(within(evidence).getByText(snapshot.phenomena.bloom)).toBeVisible();
    expect(container.querySelector('img')).toBeNull();
    expect(await screen.findByText('Показатели пока недоступны.')).toBeInTheDocument();
    expect(await screen.findByText('Сравнение пока недоступно.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Скачать PDF' })).not.toBeInTheDocument();
  });

  it('shows blockers to an authorized planner without offering approval', async () => {
    history = [{ ...draft, blockers: ['critical-incidents'] }];
    renderPage(planner);
    expect(await screen.findByText('Закройте открытые критические инциденты.')).toBeVisible();
    expect(screen.queryByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).not.toBeInTheDocument();
  });

  it('reads report versions in bounded pages and downloads the full snapshot only for a selected version', async () => {
    history = Array.from({ length: 21 }, (_, index) => ({ ...draft, id: `report-${index + 1}`, version: index + 1, title: `Итоги ${index + 1}` }));
    renderPage();
    const user = userEvent.setup();
    expect(await screen.findByRole('heading', { name: 'Итоги 21' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Версия 1 — Черновик' })).not.toBeInTheDocument();
    expect(fetchMock.mock.calls.some(([url]) => url.endsWith('/versions/1'))).toBe(false);
    await user.click(screen.getByRole('button', { name: 'Загрузить предыдущие версии' }));
    await screen.findByRole('option', { name: 'Версия 1 — Черновик' });
    expect(fetchMock.mock.calls.some(([url]) => url.endsWith('/reports/page?limit=20&offset=20'))).toBe(true);
    await user.selectOptions(screen.getByLabelText('Версия отчёта'), '1');
    expect(await screen.findByRole('heading', { name: 'Итоги 1' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).toBeDisabled();
  });

  it('approves the current draft, reads resulting plan state from server, and archives only by a separate command', async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' }));
    expect(await screen.findByText('Завершён')).toBeInTheDocument();
    expect(screen.getByText('Утверждён')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Скачать HTML' })).toBeEnabled();
    expect(fetchMock.mock.calls.some(([url]) => url.endsWith('/archive'))).toBe(false);
    await user.click(screen.getByRole('button', { name: 'Архивировать сезон' }));
    expect(await screen.findByText('В архиве')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Сформировать новую версию' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Создать версию представления' })).not.toBeInTheDocument();
  });

  it('creates new draft versions for generation and presentation without editing source data', async () => {
    const user = userEvent.setup();
    renderPage(planner);
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByText('Новая версия отчёта'));
    await user.type(screen.getByLabelText('Название новой версии'), 'Новый итог');
    await user.click(screen.getByRole('button', { name: 'Создать версию представления' }));
    expect(await screen.findByRole('heading', { name: 'Новый итог' })).toBeInTheDocument();
    const presentation = fetchMock.mock.calls.find(([url]) => url.endsWith('/presentation'));
    expect(JSON.parse(presentation[1].body)).toEqual({ sourceReportId: 'report-1', title: 'Новый итог' });
    await user.click(screen.getByRole('button', { name: 'Сформировать новую версию' }));
    const generation = fetchMock.mock.calls.find(([url, opts]) => url.endsWith('/reports') && opts.method === 'POST');
    expect(JSON.parse(generation[1].body)).toEqual({ title: 'Новый итог' });
    expect(screen.queryByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).not.toBeInTheDocument();
  });

  it('selects canonical approved history versions and prevents approval of an old draft', async () => {
    history = [draft, { ...draft, id: 'report-2', version: 2, title: 'Актуальный' }];
    const user = userEvent.setup();
    renderPage();
    await screen.findByRole('heading', { name: 'Актуальный' });
    await user.selectOptions(screen.getByLabelText('Версия отчёта'), '1');
    await screen.findByRole('heading', { name: 'Итоги' });
    expect(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).toHaveAccessibleDescription('Выберите последнюю версию отчёта.');
    expect(fetchMock.mock.calls.some(([url]) => url.endsWith('/versions/1'))).toBe(true);
  });

  it('keeps state on rejected approval and safely renders server validation details', async () => {
    fail = (path) => path.endsWith('/approve') ? Response.json({ errors: { report: ['source data changed <b>regenerate</b>'] } }, { status: 409 }) : null;
    const user = userEvent.setup();
    const { container } = renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Исходные данные изменились. Сформируйте новую версию.');
    expect(container.querySelector('b')).toBeNull();
    expect(screen.getByText('Активен')).toBeInTheDocument();
    expect(screen.getByText('Черновик')).toBeInTheDocument();
  });

  it('does not infer COMPLETED when the post-approval state refresh fails', async () => {
    let approved = false;
    fail = (path) => {
      if (path.endsWith('/approve')) { approved = true; return null; }
      if (approved && path === '/season-plans/plan-1') return Response.json({}, { status: 503 });
      return null;
    };
    const user = userEvent.setup();
    renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось обновить состояние');
    expect(screen.queryByText('Завершён')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Архивировать сезон' })).not.toBeInTheDocument();
  });

  it('uses provided id instead of route id and denies anonymous or unsupported role access', async () => {
    const { unmount } = renderPage(null);
    expect(screen.getByRole('alert')).toHaveTextContent('Войдите');
    expect(fetchMock).not.toHaveBeenCalled();
    unmount();
    const unsupported = renderPage({ roles: ['POLLEN_GUARDIAN'] });
    expect(screen.getByRole('alert')).toHaveTextContent('Недостаточно прав');
    expect(fetchMock).not.toHaveBeenCalled();
    unsupported.unmount();
    renderPage(chief, { id: 'provided-plan' });
    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url.startsWith('/api/season-plans/provided-plan/reports/page?'))).toBe(true));
  });

  it('shows empty history and a recoverable read error without fabricating a draft', async () => {
    history = [];
    const page = renderPage();
    expect(await screen.findByText('Отчётов пока нет.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).not.toBeInTheDocument();
    page.unmount();
    fail = () => Response.json({}, { status: 403 });
    renderPage();
    expect(await screen.findByRole('alert')).toHaveTextContent('Нет доступа');
    expect(screen.getByRole('button', { name: 'Повторить загрузку' })).toBeInTheDocument();
  });

  it('does not repeat an uncertain command until server state is reloaded', async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'));
    await user.click(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Результат команды неизвестен');
    expect(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Сформировать новую версию' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).toBeEnabled());
  });

  it('uses the approved record when append-only history contains draft and approved rows of the same version', async () => {
    const approved = { ...draft, status: 'APPROVED', approvedBy: 'chief', approvedAt: '2027-01-02T00:00:00Z' };
    history = [approved, draft];
    fail = (path) => path.endsWith('/versions/1') ? Response.json(approved) : null;
    plan.status = 'ARCHIVED';
    renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    const options = screen.getByLabelText('Версия отчёта').querySelectorAll('option');
    expect(options).toHaveLength(1);
    expect(options[0]).toHaveTextContent('Утверждён');
    expect(screen.getByText('Утверждён')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).not.toBeInTheDocument();
  });

  it('keeps the approved snapshot and COMPLETED state when separate archival fails', async () => {
    history = [{ ...draft, status: 'APPROVED', approvedBy: 'chief', approvedAt: '2027-01-02T00:00:00Z' }];
    plan.status = 'COMPLETED';
    fail = (path) => path.endsWith('/archive') ? Response.json({ errors: { incidents: ['critical incident blocks archival'] } }, { status: 422 }) : null;
    const user = userEvent.setup();
    renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByRole('button', { name: 'Архивировать сезон' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Закройте критические инциденты перед архивированием.');
    expect(screen.getByText('Завершён')).toBeInTheDocument();
    expect(screen.getByText('Утверждён')).toBeInTheDocument();
  });

  it('shows policy rejection on approval and does not fabricate completion', async () => {
    fail = (path) => path.endsWith('/approve') ? Response.json({ code: 'REPORT_POLICY_UNAVAILABLE' }, { status: 503 }) : null;
    const user = userEvent.setup();
    renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByRole('button', { name: 'Утвердить отчёт и завершить сезон' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Операция пока недоступна');
    expect(screen.getByText('Активен')).toBeInTheDocument();
  });

  it('shows download failures without opening or embedding server HTML', async () => {
    history = [{ ...draft, status: 'APPROVED', approvedBy: 'chief', approvedAt: '2027-01-02T00:00:00Z' }];
    fail = (path) => path.includes('/export?') ? Response.json({}, { status: 403 }) : null;
    const user = userEvent.setup();
    const { container } = renderPage();
    await screen.findByRole('heading', { name: 'Итоги' });
    await user.click(screen.getByRole('button', { name: 'Скачать HTML' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Нет доступа');
    expect(fetchMock.mock.calls.some(([url]) => url.endsWith('/versions/1/export?format=HTML'))).toBe(true);
    expect(container.querySelector('iframe')).toBeNull();
    expect(screen.getByRole('button', { name: 'Скачать PDF' })).toBeEnabled();
  });

  it('ignores a previous actor’s pending load after the actor changes', async () => {
    let resolveOld;
    fetchMock.mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve; }));
    const view = render(<MemoryRouter><ReportsPage currentActor={chief} id="plan-1" /></MemoryRouter>);
    history = [{ ...draft, title: 'Новый сеанс' }];
    view.rerender(<MemoryRouter><ReportsPage currentActor={planner} id="plan-1" /></MemoryRouter>);
    expect(await screen.findByRole('heading', { name: 'Новый сеанс' })).toBeInTheDocument();
    await act(async () => { resolveOld(Response.json({ ...plan, status: 'ARCHIVED' })); });
    expect(screen.getByText('Активен')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Новый сеанс' })).toBeInTheDocument();
  });

  it('displays stored server KPI values and comparison results without client calculation', async () => {
    fail = (path) => path.endsWith('/kpis') ? Response.json({ meanDeviation: 91, roleKpis: [] })
      : path.endsWith('/comparison') ? Response.json([{ ...draft, id: 'historical-report', title: 'Прошлый сезон', status: 'APPROVED' }]) : null;
    renderPage();
    expect(await screen.findByText('91')).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(screen.getByText('Итоговые показатели'));
    expect(screen.getByRole('row', { name: 'Среднее отклонение 91' })).toBeVisible();
    await user.click(screen.getByText('Сравнение сезонов'));
    expect(await screen.findByText('Прошлый сезон')).toBeVisible();
  });
});
