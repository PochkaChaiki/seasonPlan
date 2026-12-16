import '@testing-library/jest-dom/vitest';
import { act, cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App.jsx';

// TestPlan_solo §3.3, §5.1: real SPA routes, synthetic HTTP responses only.
const planId = '11111111-1111-4111-8111-111111111111';
const actorId = '22222222-2222-4222-8222-222222222222';
const planPath = `/season-plans/${planId}`;
const plan = {
  id: planId, createdBy: actorId, seasonType: 'SPRING', status: 'ACTIVE',
  targetTerritories: ['Северный лес'], timeWindows: [], targetClimateMetrics: {},
  naturalPhenomenonParameters: {}, readinessChecklist: []
};
const overview = {
  season: plan, hasCriticalIncident: false, activeIncidents: { items: [], hasMore: false },
  overdueTasks: { items: [], hasMore: false }, latestMetrics: []
};
const chief = { id: actorId, displayName: 'Главный хранитель', roles: ['CHIEF_GUARDIAN'] };

function show(route = '/') {
  return render(<MemoryRouter initialEntries={[route]}><App /></MemoryRouter>);
}

function mockSession(actor = chief, handler = () => undefined) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options = {}) => {
    const path = String(url).replace(/^\/api/, '');
    if (path === '/auth/csrf') return Response.json({ token: 'synthetic-csrf', headerName: 'X-XSRF-TOKEN' });
    if (path === '/auth/me') return actor ? Response.json(actor) : new Response(null, { status: 401 });
    const response = handler(path, options);
    if (response !== undefined) return response;
    if (path === '/notifications') return Response.json([]);
    if (path.startsWith('/season-plans/search?')) return Response.json({ items: [plan], hasMore: false });
    if (path === planPath) return Response.json(plan);
    if (path === `${planPath}/dashboard`) return Response.json(overview);
    throw new Error(`Unexpected synthetic request: ${options.method ?? 'GET'} ${path}`);
  });
}

beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('TestPlan §3.3 shared loading, feedback and navigation', () => {
  it('keeps protected navigation hidden while the session is loading', async () => {
    let finish;
    const pending = new Promise(resolve => { finish = resolve; });
    mockSession(chief, path => path.startsWith('/season-plans/search?')
      ? Response.json({ items: [], hasMore: false }) : undefined);
    vi.mocked(fetch).mockImplementationOnce(() => pending);
    show();
    expect(screen.getByRole('status')).toHaveTextContent('Загрузка сеанса…');
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument();
    await act(async () => { finish(Response.json({ token: 'synthetic-csrf', headerName: 'X-XSRF-TOKEN' })); });
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
    expect(screen.queryByText('Загрузка сеанса…')).not.toBeInTheDocument();
  });

  it('distinguishes a pending directory, rejected read and an empty successful retry', async () => {
    let finish;
    const pending = new Promise(resolve => { finish = resolve; });
    let reads = 0;
    mockSession(chief, path => path.startsWith('/season-plans/search?')
      ? (++reads === 1 ? pending : Response.json({ items: [], hasMore: false })) : undefined);
    const user = userEvent.setup();
    show();
    expect(await screen.findByText('Загрузка планов…')).toHaveAttribute('role', 'status');
    expect(screen.getByRole('button', { name: 'Найти сезоны' })).toBeDisabled();
    expect(screen.queryByText('Планы не найдены.')).not.toBeInTheDocument();
    await act(async () => { finish(Response.json({ message: 'Список сезонов временно недоступен.' }, { status: 503 })); });
    expect(await screen.findByRole('alert')).toHaveTextContent('Список сезонов временно недоступен.');
    expect(screen.queryByText('Планы не найдены.')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Найти сезоны' }));
    expect(await screen.findByText('Планы не найдены.')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(reads).toBe(2);
  });

  it('retries a missing season without inventing its status, then returns to the directory', async () => {
    let reads = 0;
    mockSession(chief, path => path === planPath
      ? (++reads === 1 ? Response.json({ message: 'Запись не найдена.' }, { status: 404 }) : Response.json(plan)) : undefined);
    const user = userEvent.setup();
    show(planPath);
    expect(await screen.findByRole('alert')).toHaveTextContent('Запись не найдена.');
    expect(screen.queryByText('Активен (ACTIVE)')).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Разделы сезона' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
    expect(await screen.findByText('Активен (ACTIVE)')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'К списку сезонов' }));
    expect(await screen.findByRole('link', { name: `Открыть план ${planId}` })).toBeInTheDocument();
    expect(reads).toBe(2);
  });

  it('recovers a failed operational summary without hiding the persisted season', async () => {
    let reads = 0;
    mockSession(chief, path => path === `${planPath}/dashboard`
      ? (++reads === 1 ? Response.json({ message: 'Сводка временно недоступна.' }, { status: 503 }) : Response.json(overview)) : undefined);
    const user = userEvent.setup();
    show(planPath);
    expect(await screen.findByRole('alert')).toHaveTextContent('Сводка временно недоступна.');
    expect(screen.getByText('Активен (ACTIVE)')).toBeInTheDocument();
    expect(screen.queryByText('Открытых инцидентов нет.')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Повторить загрузку сводки' }));
    expect(await screen.findByText('Открытых инцидентов нет.')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(reads).toBe(2);
  });

  it('offers a working Russian recovery link for an unknown route', async () => {
    mockSession();
    const user = userEvent.setup();
    show('/unknown-synthetic-route');
    expect(await screen.findByRole('heading', { name: 'Страница не найдена' })).toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'На главную' }));
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
  });
});

describe('TestPlan §3.3 auth form feedback', () => {
  it('keeps an invalid login on the Russian form and permits a corrected retry', async () => {
    let attempts = 0;
    const requests = mockSession(null, path => {
      if (path === '/auth/login') return ++attempts === 1
        ? Response.json({ message: 'Bad credentials' }, { status: 401 }) : Response.json(chief);
    });
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText('Имя пользователя'), 'chief');
    await user.type(screen.getByLabelText('Пароль'), 'incorrect-password');
    await user.click(screen.getByRole('button', { name: 'Войти' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Неверное имя пользователя или пароль.');
    expect(screen.queryByRole('navigation', { name: 'Учетная запись' })).not.toBeInTheDocument();
    await user.clear(screen.getByLabelText('Пароль'));
    await user.type(screen.getByLabelText('Пароль'), 'synthetic-password');
    await user.click(screen.getByRole('button', { name: 'Войти' }));
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    const logins = requests.mock.calls.filter(([url]) => String(url).endsWith('/auth/login'));
    expect(logins).toHaveLength(2);
    expect(Object.fromEntries(logins[1][1].body)).toEqual({ username: 'chief', password: 'synthetic-password' });
    expect(logins[1][1].headers['X-XSRF-TOKEN']).toBe('synthetic-csrf');
  });

  it('disables login while its HTTP result is pending and does not send a second command', async () => {
    let finish;
    const pending = new Promise(resolve => { finish = resolve; });
    const requests = mockSession(null, path => path === '/auth/login' ? pending : undefined);
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText('Имя пользователя'), 'chief');
    await user.type(screen.getByLabelText('Пароль'), 'synthetic-password');
    await user.click(screen.getByRole('button', { name: 'Войти' }));
    const pendingButton = screen.getByRole('button', { name: 'Вход…' });
    expect(pendingButton).toBeDisabled();
    await user.click(pendingButton);
    expect(requests.mock.calls.filter(([url]) => String(url).endsWith('/auth/login'))).toHaveLength(1);
    await act(async () => { finish(Response.json(chief)); });
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
  });
});

describe('TestPlan §3.3 / DC-06 role-specific season navigation', () => {
  // Navigation hints are tested here, not backend authorization or the full operation matrix.
  const broad = ['Согласование', 'Задачи', 'Пыльца', 'Ритуал', 'Метрики', 'Инциденты и коррекции', 'Отчёты и архив', 'Журнал аудита'];
  it.each([
    ['FAIRY_PLANNER', broad],
    ['CHIEF_GUARDIAN', broad],
    ['TALENT_COORDINATOR', ['Задачи', 'Пыльца', 'Ритуал']],
    ['POLLEN_GUARDIAN', ['Пыльца']],
    ['CLIMATE_BALANCER', ['Метрики', 'Инциденты и коррекции']],
    ['MAGIC_ANOMALY_CONTROLLER', ['Инциденты и коррекции']]
  ])('shows only the ACTIVE season links for %s', async (role, expected) => {
    mockSession({ id: actorId, displayName: 'Тестовая фея', roles: [role] });
    show(planPath);
    const navigation = await screen.findByRole('navigation', { name: 'Разделы сезона' });
    expect(within(navigation).getAllByRole('link').map(link => link.textContent)).toEqual(expected);
    expect(screen.queryByRole('link', { name: 'Создать план' })).not.toBeInTheDocument();
    const account = screen.getByRole('navigation', { name: 'Учетная запись' });
    expect(Boolean(within(account).queryByRole('link', { name: 'Журнал аудита' })))
      .toBe(['FAIRY_PLANNER', 'CHIEF_GUARDIAN'].includes(role));
    expect(within(account).queryByRole('link', { name: 'Управление пользователями' })).not.toBeInTheDocument();
  });

  it('UC-3 lets a participant recover from denied PLAN access through the permitted task route', async () => {
    // PlanVisibility denies participant-only PLAN reads; tasks have a separate capability.
    const requests = mockSession({ id: actorId, displayName: 'Участница', roles: ['FAIRY_PARTICIPANT'] }, path => {
      if (path === planPath) return Response.json({ code: 'ACCESS_DENIED' }, { status: 403 });
      if (path.startsWith(`${planPath}/tasks/page?`)) return Response.json({ items: [], hasMore: false });
    });
    const user = userEvent.setup();
    show(planPath);
    expect(await screen.findByRole('alert')).toHaveTextContent('У вас нет прав на эту операцию.');
    expect(screen.queryByText('Территории: Северный лес')).not.toBeInTheDocument();
    expect(screen.queryByText('Активен (ACTIVE)')).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Разделы сезона' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'Мои задачи сезона' }));
    expect(await screen.findByRole('heading', { name: 'Задачи и назначения' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Применить фильтры' })).toBeEnabled();
    expect(screen.getByRole('table', { name: `Задачи плана ${planId}` })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(requests.mock.calls.filter(([url]) => String(url) === `/api${planPath}`)).toHaveLength(1);
    expect(requests.mock.calls.some(([url]) => String(url).startsWith(`/api${planPath}/tasks/page?`))).toBe(true);
    expect(requests.mock.calls.some(([url]) => String(url).endsWith('/dashboard'))).toBe(false);
  });
});

describe('TestPlan §3.3 / UR-04 screen access within three transitions', () => {
  it('UC-1 opens an unsaved planning form from the directory in one transition', async () => {
    const requests = mockSession({ id: actorId, displayName: 'Планировщик', roles: ['FAIRY_PLANNER'] });
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole('link', { name: 'Создать план' }));
    expect(await screen.findByRole('heading', { name: 'Планирование сезона' })).toBeInTheDocument();
    expect(screen.getByLabelText('Период сезона: начало')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Отправить на согласование' })).toBeDisabled();
    expect(requests.mock.calls.every(([, options]) => (options.method ?? 'GET') === 'GET')).toBe(true);
    await user.click(screen.getByRole('link', { name: 'К списку сезонов' }));
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
  });

  it('UC-2 opens review from the directory and returns through the season card', async () => {
    mockSession(chief, path => {
      if (path === `${planPath}/readiness`) return Response.json({ ready: false, errors: { pollen: ['Нет подтверждённого резерва.'] } });
      if (path === `${planPath}/review-history`) return Response.json([]);
      if (path === planPath) return Response.json({ ...plan, status: 'SUBMITTED' });
    });
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole('link', { name: `Согласование плана ${planId}` }));
    expect(await screen.findByText('Нет подтверждённого резерва.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Проверить план' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    await user.click(screen.getByRole('link', { name: 'К карточке сезона' }));
    expect(await screen.findByText('На согласовании (SUBMITTED)')).toBeInTheDocument();
    expect(screen.getByText('Территории: Северный лес')).toBeInTheDocument();
  });

  it('UC-3 opens coordinator preparation and follows the task link with the same season id', async () => {
    const approved = { ...plan, status: 'APPROVED' };
    const requests = mockSession({ id: actorId, displayName: 'Координатор', roles: ['TALENT_COORDINATOR'] }, path => {
      if (path.startsWith('/season-plans/search?')) return Response.json({ items: [approved], hasMore: false });
      if (path === planPath) return Response.json(approved);
      if (path === `${planPath}/readiness`) return Response.json({ ready: false, errors: { tasks: ['Обязательные задачи не готовы.'] } });
      if (path === `${planPath}/required-work`) return Response.json([]);
      if (path.startsWith(`${planPath}/tasks/page?`)) return Response.json({ items: [], hasMore: false });
    });
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole('link', { name: `Подготовка плана ${planId}` }));
    expect(await screen.findByText('Обязательные задачи не готовы.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Подтвердить готовность' })).toBeDisabled();
    await user.click(screen.getByRole('link', { name: 'Задачи и назначения' }));
    expect(await screen.findByRole('heading', { name: 'Задачи и назначения' })).toBeInTheDocument();
    expect(requests.mock.calls.some(([url]) => String(url).startsWith(`/api${planPath}/tasks/page?`))).toBe(true);
    expect(screen.queryByText('Обязательные задачи не готовы.')).not.toBeInTheDocument();
  });

  it('UC-4 opens read-only metrics from a chief season card without a mutation form', async () => {
    mockSession(chief, path => {
      if (path === '/reference/metrics') return Response.json([{ key: 'temperature', unit: 'CELSIUS' }]);
      if (path.startsWith(`${planPath}/measurements/page?`)) return Response.json({ items: [], hasMore: false });
    });
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole('link', { name: `Открыть план ${planId}` }));
    await user.click(await screen.findByRole('link', { name: 'Метрики' }));
    expect(await screen.findByRole('heading', { name: 'Климатические метрики' })).toBeInTheDocument();
    expect(await screen.findByText('Наблюдений по фильтру нет.')).toBeInTheDocument();
    expect(screen.queryByRole('form', { name: 'Ручное наблюдение' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Обновить метрики' })).toBeEnabled();
  });

  it('UC-5 opens report history from the season card without inventing an empty draft', async () => {
    mockSession(chief, path => {
      if (path.startsWith(`${planPath}/reports/page?`)) return Response.json({ items: [], hasMore: false });
      if (path === `${planPath}/reports/comparison`) return Response.json([]);
    });
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole('link', { name: `Открыть план ${planId}` }));
    await user.click(await screen.findByRole('link', { name: 'Отчёты и архив' }));
    expect(await screen.findByRole('heading', { name: 'Итоговые отчёты сезона' })).toBeInTheDocument();
    expect(await screen.findByText('Отчётов пока нет.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Архивировать сезон' })).not.toBeInTheDocument();
  });
});
