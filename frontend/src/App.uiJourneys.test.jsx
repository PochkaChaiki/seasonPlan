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
  it('distinguishes two approved seasons from lightweight browse summaries', async () => {
    const summary = { seasonType: 'SPRING', status: 'APPROVED', createdBy: actorId,
      updatedBy: actorId, updatedAt: '2027-03-07T12:00:00Z', materialRevision: 1 };
    const otherId = '11111111-1111-4111-8111-111111111112';
    mockSession(chief, path => path.startsWith('/season-plans/search?') ? Response.json({ items: [
      { ...summary, id: planId, createdAt: '2027-03-01T10:00:00Z' },
      { ...summary, id: otherId, createdAt: '2027-03-01T12:00:00Z' }
    ], hasMore: false }) : undefined);
    show();
    expect(await screen.findByRole('link', { name: /Весна.*01\.03\.2027.*10:00/ })).toHaveAttribute('href', planPath);
    expect(screen.getByRole('link', { name: /Весна.*01\.03\.2027.*12:00/ })).toHaveAttribute('href', `/season-plans/${otherId}`);
  });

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
    expect(screen.queryByText('Активен')).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Разделы сезона' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
    expect(await screen.findByText('Активен')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'К списку сезонов' }));
    expect(await screen.findByRole('link', { name: 'Весна — Северный лес' })).toBeInTheDocument();
    expect(reads).toBe(2);
  });

  it('recovers a failed operational summary without hiding the persisted season', async () => {
    let reads = 0;
    mockSession(chief, path => path === `${planPath}/dashboard`
      ? (++reads === 1 ? Response.json({ message: 'Сводка временно недоступна.' }, { status: 503 }) : Response.json(overview)) : undefined);
    const user = userEvent.setup();
    show(planPath);
    expect(await screen.findByRole('alert')).toHaveTextContent('Сводка временно недоступна.');
    expect(screen.getByText('Активен')).toBeInTheDocument();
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
    expect(screen.queryByText('Весна — Северный лес')).not.toBeInTheDocument();
    expect(screen.queryByText('Активен')).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Разделы сезона' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'Мои задачи сезона' }));
    expect(await screen.findByRole('heading', { name: 'Задачи и назначения' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Применить фильтры' })).toBeEnabled();
    expect(screen.getByRole('table', { name: 'Задачи плана' })).not.toHaveTextContent(planId);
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
    await user.click(await screen.findByRole('link', { name: 'Согласование' }));
    expect(await screen.findByText('Нет подтверждённого резерва.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Проверить план' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    await user.click(screen.getByRole('link', { name: 'К карточке сезона' }));
    expect(await screen.findByText('На согласовании')).toBeInTheDocument();
    expect(screen.getByText('Весна — Северный лес')).toBeInTheDocument();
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
    await user.click(await screen.findByRole('link', { name: 'Подготовка' }));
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
    await user.click(await screen.findByRole('link', { name: 'Весна — Северный лес' }));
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
    await user.click(await screen.findByRole('link', { name: 'Весна — Северный лес' }));
    await user.click(await screen.findByRole('link', { name: 'Отчёты и архив' }));
    expect(await screen.findByRole('heading', { name: 'Итоговые отчёты сезона' })).toBeInTheDocument();
    expect(await screen.findByText('Отчётов пока нет.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Утвердить отчёт и завершить сезон' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Архивировать сезон' })).not.toBeInTheDocument();
  });
});

describe('shared season workspace', () => {
  const egor = { id: actorId, displayName: 'Егор', roles: [
    'TALENT_COORDINATOR', 'POLLEN_GUARDIAN', 'FAIRY_PLANNER', 'CHIEF_GUARDIAN'
  ] };
  const approved = { ...plan, status: 'APPROVED', timeWindows: [{ start: '2027-03-01T10:00:00Z' }] };

  it.each(['pollen', 'tasks', 'ritual'])('lets Егор return directly from %s to preparation', async section => {
    mockSession(egor, path => path === planPath ? Response.json(approved) : undefined);
    const user = userEvent.setup();
    show(`${planPath}/${section}`);
    const nav = await screen.findByRole('navigation', { name: 'Разделы сезона' });
    expect(nav.querySelector('[aria-current="page"]')).toHaveAttribute('href', `${planPath}/${section}`);
    expect(screen.getByText('Весна 2027 — Северный лес')).toBeInTheDocument();
    const adjacent = screen.getByRole('navigation', { name: 'Соседние разделы сезона' });
    expect(within(adjacent).getByRole('link', { name: /предыдущий/i })).toBeVisible();
    expect(within(adjacent).getByRole('link', { name: /следующий/i })).toBeVisible();
    await user.click(within(nav).getByRole('link', { name: 'Подготовка' }));
    expect(await screen.findByRole('heading', { name: 'Подготовка сезона к запуску', level: 1 })).toBeVisible();
    expect(document.querySelectorAll('h1')).toHaveLength(1);
  });

  it.each(['reports', 'audit-log'])('shows active season context on the scoped %s route', async section => {
    mockSession(egor);
    show(`${planPath}/${section}`);
    const nav = await screen.findByRole('navigation', { name: 'Разделы сезона' });
    expect(nav.querySelector('[aria-current="page"]')).toHaveAttribute('href', `${planPath}/${section}`);
    expect(screen.getByRole('link', { name: 'К карточке сезона' })).toHaveAttribute('href', planPath);
  });

  it('updates the shared phase from the verified plan without sending an extra command', async () => {
    const submitted = { ...approved, status: 'SUBMITTED' };
    const requests = mockSession(egor, path => {
      if (path === planPath) return Response.json(submitted);
      if (path === `${planPath}/verify`) return Response.json({ ...submitted, status: 'VERIFIED' });
      if (path === `${planPath}/review-history`) return Response.json([]);
      if (path === `${planPath}/readiness`) return Response.json({ ready: true });
    });
    const user = userEvent.setup();
    show(`${planPath}/review`);
    expect(await screen.findByText('На согласовании')).toBeVisible();
    await user.click(await screen.findByRole('button', { name: 'Проверить план' }));
    expect(await screen.findByText('Проверен', { exact: true })).toBeVisible();
    expect(screen.queryByText('На согласовании', { exact: true })).not.toBeInTheDocument();
    expect(requests.mock.calls.filter(([, options]) => options.method === 'POST').map(([url]) => url))
      .toEqual([`/api${planPath}/verify`]);
  });

  it('recomputes workspace stages when the server activates a season after ritual completion', async () => {
    let status = 'RITUAL_READY';
    const session = { id: 'synthetic-session', seasonPlanId: planId, attempt: 1, participants: [], events: [] };
    const requests = mockSession(egor, path => {
      if (path === planPath) return Response.json({ ...approved, status });
      if (path === `${planPath}/readiness`) return Response.json({ ready: true });
      if (path === `${planPath}/pollen-resources`) return Response.json({ planId, materialRevision: 1 });
      if (path === `${planPath}/ritual-sessions`) return Response.json([{ ...session, result: status === 'ACTIVE' ? 'SUCCESS' : null }]);
      if (path === '/ritual-sessions/synthetic-session/finish') {
        status = 'ACTIVE';
        return Response.json({ ...session, result: 'SUCCESS' });
      }
    });
    const user = userEvent.setup();
    show(`${planPath}/ritual`);
    const nav = within(await screen.findByRole('navigation', { name: 'Разделы сезона' }));
    expect(nav.getByRole('link', { name: 'Подготовка' })).toBeVisible();
    expect(nav.queryByRole('link', { name: 'Отчёты и архив' })).not.toBeInTheDocument();
    await user.click(await screen.findByRole('button', { name: 'Завершить успешно' }));
    expect(await screen.findByText('Активен', { exact: true })).toBeVisible();
    expect(nav.queryByRole('link', { name: 'Подготовка' })).not.toBeInTheDocument();
    expect(nav.getByRole('link', { name: 'Отчёты и архив' })).toHaveAttribute('href', `${planPath}/reports`);
    expect(nav.getByRole('link', { name: 'Ритуал' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    expect(document.body).not.toHaveTextContent(planId);
    expect(requests.mock.calls.filter(([, options]) => options.method === 'POST').map(([url]) => url))
      .toEqual(['/api/ritual-sessions/synthetic-session/finish']);
  });

  it('retries missing navigation without blocking the scoped audit page', async () => {
    let reads = 0;
    mockSession(egor, path => {
      if (path === planPath) return ++reads === 1 ? new Response(null, { status: 503 }) : Response.json(plan);
      if (path.startsWith('/audit-log?')) return Response.json({ items: [], hasMore: false });
    });
    const user = userEvent.setup();
    show(`${planPath}/audit-log`);
    expect(await screen.findByRole('heading', { name: 'Журнал аудита' })).toBeVisible();
    expect(screen.queryByRole('navigation', { name: 'Разделы сезона' })).not.toBeInTheDocument();
    await user.click(await screen.findByRole('button', { name: 'Повторить загрузку разделов' }));
    expect(await screen.findByRole('navigation', { name: 'Разделы сезона' })).toBeVisible();
    expect(reads).toBe(2);
  });

  it('puts a keyboard-operated summary beside its season and links to available work', async () => {
    mockSession(egor, path => path === `${planPath}/dashboard` ? Response.json({ ...overview,
      activeIncidents: { items: [{ id: 'incident', severity: 'CRITICAL', cause: 'Резкий мороз' }] }
    }) : undefined);
    const user = userEvent.setup();
    show();
    const open = await screen.findByRole('button', { name: 'Показать сводку' });
    expect(open).toHaveAttribute('aria-expanded', 'false');
    open.focus();
    await user.keyboard('{Enter}');
    expect(open).toHaveAccessibleName('Скрыть сводку');
    expect(open).toHaveFocus();
    expect(open).toHaveAttribute('aria-expanded', 'true');
    const summary = await screen.findByRole('region', { name: 'Оперативная сводка' });
    expect(summary.id).toBe(open.getAttribute('aria-controls'));
    expect(within(summary).getByRole('link', { name: /Резкий мороз/ })).toHaveAttribute('href', `${planPath}/incidents`);
    expect(within(summary).getByRole('link', { name: 'Все задачи' })).toHaveAttribute('href', `${planPath}/tasks`);
    expect(within(summary).getByRole('link', { name: 'К метрикам' })).toHaveAttribute('href', `${planPath}/climate-metrics`);
    await user.keyboard('{Enter}');
    expect(open).toHaveAttribute('aria-expanded', 'false');
    expect(summary).not.toBeVisible();
    expect(document.body).not.toHaveTextContent(planId);
  });

  it('shows no additional stages or summary for a restricted anomaly controller', async () => {
    const actor = { id: actorId, displayName: 'Контролёр', roles: ['MAGIC_ANOMALY_CONTROLLER'] };
    const requests = mockSession(actor);
    show(`${planPath}/incidents`);
    const nav = await screen.findByRole('navigation', { name: 'Разделы сезона' });
    expect(within(nav).getAllByRole('link').map(link => link.textContent)).toEqual(['Инциденты и коррекции']);
    expect(screen.queryByRole('button', { name: /сводку/i })).not.toBeInTheDocument();
    expect(requests.mock.calls.some(([url]) => String(url).endsWith('/dashboard'))).toBe(false);
  });
});
