import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App.jsx';

function renderApp(route = '/') { return render(<MemoryRouter initialEntries={[route]}><App /></MemoryRouter>); }

describe('session authentication', () => {
  afterEach(() => cleanup());
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });

  it('shows the login screen when session restoration returns 401', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation((url) => Promise.resolve(
      String(url).endsWith('/auth/csrf') ? Response.json({ token: 'csrf', headerName: 'X-XSRF-TOKEN' }) : new Response('', { status: 401 })
    ));
    renderApp();
    expect(await screen.findByRole('heading', { name: 'Вход в систему' })).toBeInTheDocument();
  });

  it('removes legacy unscoped workflow snapshots without erasing scoped pending operations', async () => {
    sessionStorage.setItem('seasonPlan.workflow', JSON.stringify({ latestPlan: { status: 'DRAFT' } }));
    sessionStorage.setItem('seasonPlan.pollenRequestIntents', 'pending-data');
    const actor = { id: 'planner', displayName: 'Планировщик', roles: ['FAIRY_PLANNER'] };
    mockAuthenticatedSession(actor, (path) => path.includes('/season-plans/search')
      ? Response.json({ items: [], hasMore: false }) : Response.json([]));
    renderApp();
    await screen.findByRole('heading', { name: 'Управление сезонами' });
    expect(sessionStorage.getItem('seasonPlan.workflow')).toBeNull();
    expect(sessionStorage.getItem('seasonPlan.pollenRequestIntents')).toBe('pending-data');
  });

  it('does not open protected forms until login obtains the new CSRF token', async () => {
    const planner = { id: 'planner', displayName: 'Планировщик', roles: ['FAIRY_PLANNER'] };
    let csrfRequests = 0;
    let finishRotation;
    const rotated = new Promise((resolve) => { finishRotation = resolve; });
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => {
      const path = String(url);
      if (path.endsWith('/auth/csrf')) {
        return ++csrfRequests === 3 ? rotated : Response.json({ token: 'before-login', headerName: 'X-XSRF-TOKEN' });
      }
      if (path.endsWith('/auth/me')) return new Response(null, { status: 401 });
      if (path.endsWith('/auth/login')) return Response.json(planner);
      if (path.includes('/season-plans/search')) return Response.json({ items: [], hasMore: false });
      return Response.json([]);
    });
    renderApp();
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Имя пользователя'), 'planner');
    await user.type(screen.getByLabelText('Пароль'), 'secret');
    await user.click(screen.getByRole('button', { name: 'Войти' }));
    await waitFor(() => expect(csrfRequests).toBe(3));
    expect(screen.queryByRole('link', { name: 'Создать план' })).not.toBeInTheDocument();
    expect(fetch.mock.calls.some(([url]) => String(url).includes('/season-plans/search'))).toBe(false);
    finishRotation(Response.json({ token: 'after-login', headerName: 'X-XSRF-TOKEN' }));
    expect(await screen.findByRole('link', { name: 'Создать план' })).toBeInTheDocument();
  });

  it('reports a rejected logout and allows a retry instead of implying that the session ended', async () => {
    const actor = { id: 'planner', displayName: 'Планировщик', roles: ['FAIRY_PLANNER'] };
    let attempt = 0;
    mockAuthenticatedSession(actor, (path) => {
      if (path.endsWith('/auth/logout')) return new Response(null, { status: ++attempt === 1 ? 503 : 204 });
      if (path.includes('/season-plans/search')) return Response.json({ items: [], hasMore: false });
      return Response.json([]);
    });
    const user = userEvent.setup();
    renderApp();
    await user.click(await screen.findByRole('button', { name: 'Выйти' }));
    expect(await screen.findByText('Не удалось завершить сеанс. Повторите попытку.')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Вход в систему' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Выйти' }));
    expect(await screen.findByRole('heading', { name: 'Вход в систему' })).toBeInTheDocument();
  });

  it('restores the server session and sends no actor simulator headers', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation((url) => Promise.resolve(
      String(url).endsWith('/auth/csrf') ? Response.json({ token: 'csrf', headerName: 'X-XSRF-TOKEN' }) :
        Response.json({ id: '00000000-0000-0000-0000-000000000001', username: 'planner', displayName: 'Planner', roles: ['FAIRY_PLANNER'] })
    ));
    renderApp();
    expect(await screen.findByRole('heading', { name: 'Управление сезонами' })).toBeInTheDocument();
    expect(screen.getByText(/Planner/)).toBeInTheDocument();
    expect(fetch.mock.calls.every(([, options]) => !options?.headers?.['X-Actor-Id'] && !options?.headers?.['X-Actor-Role'])).toBe(true);
  });
});

describe('persisted season plan access', () => {
  afterEach(() => cleanup());
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });

  const persistedPlan = {
    id: '11111111-1111-1111-1111-111111111111',
    seasonType: 'SPRING',
    targetTerritories: ['Northern Forest'],
    timeWindows: [],
    targetClimateMetrics: {},
    naturalPhenomenonParameters: {},
    readinessChecklist: []
  };

  it('shows own in-app notifications as escaped text with plan links and refreshes', async () => {
    const planner = { id: '00000000-0000-0000-0000-000000000001', username: 'planner', displayName: 'Planner', roles: ['FAIRY_PLANNER'] };
    let requests = 0;
    const fetch = mockAuthenticatedSession(planner, (path) => {
      if (path.endsWith('/notifications')) {
        requests++;
        return Response.json([{ eventId: 'event-1', seasonPlanId: persistedPlan.id, eventType: 'SEASON_PLAN_RETURNED',
          message: requests === 1 ? '<img src=x onerror=alert(1)>' : 'revised', occurredAt: '2026-01-01T00:00:00Z' }]);
      }
      if (path.includes('/season-plans/search')) return Response.json({ items: [], hasMore: false });
      return new Response('', { status: 404 });
    });
    const user = userEvent.setup();
    renderApp();
    expect(await screen.findByText('<img src=x onerror=alert(1)>')).toBeInTheDocument();
    expect(screen.getByText('01.01.2026, 00:00 (UTC)')).toHaveAttribute('datetime', '2026-01-01T00:00:00Z');
    expect(document.querySelector('img')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Открыть план' })).toHaveAttribute('href', `/season-plans/${persistedPlan.id}`);
    await user.click(screen.getByRole('button', { name: 'Обновить уведомления' }));
    expect(await screen.findByText('revised')).toBeInTheDocument();
    expect(fetch.mock.calls.filter(([url]) => String(url).endsWith('/notifications'))).toHaveLength(2);
  });

  it('shows the participant a Russian prompt for a server assignment notice', async () => {
    const actor = { id: 'participant', displayName: 'Участник', roles: ['FAIRY_PARTICIPANT'] };
    mockAuthenticatedSession(actor, path => path.endsWith('/notifications') ? Response.json([{
      eventId: 'confirmation-request', eventType: 'ASSIGNMENT_CONFIRMATION_REQUESTED',
      seasonPlanId: persistedPlan.id, message: 'A task assignment was proposed for your confirmation'
    }]) : new Response(null, { status: 403 }));
    renderApp();
    expect(await screen.findByText('Подтвердите назначение в задачах сезона.')).toBeVisible();
    expect(screen.getByRole('link', { name: 'Открыть задачи сезона' }))
      .toHaveAttribute('href', `/season-plans/${persistedPlan.id}/tasks`);
  });

  it('reports notification fetch failures and allows refresh', async () => {
    const planner = { id: 'planner', username: 'planner', displayName: 'Planner', roles: ['FAIRY_PLANNER'] };
    let requests = 0;
    mockAuthenticatedSession(planner, (path) => {
      if (path.endsWith('/notifications')) return ++requests === 1
        ? Response.json({ message: 'Notifications unavailable' }, { status: 503 }) : Response.json([]);
      return Response.json([]);
    });
    const user = userEvent.setup();
    renderApp();
    expect(await screen.findByRole('alert')).toHaveTextContent('Notifications unavailable');
    await user.click(screen.getByRole('button', { name: 'Обновить уведомления' }));
    expect(await screen.findByText('Уведомлений пока нет.')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('lets a chief guardian open a submitted plan returned by the backend with an empty browser cache', async () => {
    const guardian = {
      id: '22222222-2222-2222-2222-222222222222', username: 'guardian', displayName: 'Guardian',
      roles: ['CHIEF_GUARDIAN'], administrator: false
    };
    const plan = { ...persistedPlan, status: 'SUBMITTED' };
    const fetch = mockAuthenticatedSession(guardian, (path) => {
      if (path.includes('/season-plans/search')) return Response.json({ items: [plan], hasMore: false });
      if (path.endsWith(`/season-plans/${plan.id}`)) return Response.json(plan);
      if (path.endsWith(`/season-plans/${plan.id}/readiness`)) return Response.json({ ready: false, errors: {} });
      if (path.endsWith(`/season-plans/${plan.id}/review-history`)) return Response.json([]);
      return new Response('', { status: 404 });
    });
    const user = userEvent.setup();

    renderApp();
    const openReview = await screen.findByRole('link', { name: 'Согласование' });
    expect(openReview).toHaveAttribute('href', `/season-plans/${plan.id}/review`);
    await user.click(openReview);

    expect(await screen.findByRole('button', { name: 'Проверить план' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    expect(fetch.mock.calls.some(([url]) => String(url).includes('/season-plans/search'))).toBe(true);
  });

  it('lets a preparation role open an approved plan returned by the backend with an empty browser cache', async () => {
    const coordinator = {
      id: '33333333-3333-3333-3333-333333333333', username: 'coordinator', displayName: 'Coordinator',
      roles: ['TALENT_COORDINATOR'], administrator: false
    };
    const plan = { ...persistedPlan, status: 'APPROVED' };
    mockAuthenticatedSession(coordinator, (path) => {
      if (path.includes('/season-plans/search')) return Response.json({ items: [plan], hasMore: false });
      if (path.endsWith(`/season-plans/${plan.id}`)) return Response.json(plan);
      if (path.endsWith(`/season-plans/${plan.id}/readiness`)) return Response.json({ ready: false, errors: {} });
      if (path.endsWith(`/season-plans/${plan.id}/review-history`)) return Response.json([]);
      if (path.endsWith(`/season-plans/${plan.id}/tasks`)) return Response.json([]);
      return new Response('', { status: 404 });
    });

    renderApp();
    const openPreparation = await screen.findByRole('link', { name: 'Подготовка' });
    expect(openPreparation).toHaveAttribute('href', `/season-plans/${plan.id}/preparation`);
  });

  it('filters and pages the server directory rather than choosing an implicit first plan', async () => {
    const plan = { ...persistedPlan, status: 'ACTIVE' };
    const chief = { id: 'chief', displayName: 'Хранитель', roles: ['CHIEF_GUARDIAN'] };
    const fetch = mockAuthenticatedSession(chief, (path) => {
      if (!path.includes('/season-plans/search')) return Response.json([]);
      if (path.includes('offset=20')) return Response.json({ items: [], hasMore: false });
      return Response.json({ items: [plan], hasMore: true });
    });
    const user = userEvent.setup();
    renderApp();
    await screen.findByRole('link', { name: 'Весна — Northern Forest' });
    await user.type(screen.getByLabelText('Поиск'), 'Север');
    await user.selectOptions(screen.getByLabelText('Статус'), 'ACTIVE');
    await user.type(screen.getByLabelText('Территория'), 'Лес');
    await user.type(screen.getByLabelText('Автор'), 'planner');
    await user.click(screen.getByRole('button', { name: 'Найти сезоны' }));
    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    expect(await screen.findByText('Планы не найдены.')).toBeInTheDocument();
    const paths = fetch.mock.calls.map(([url]) => new URL(url, 'http://localhost'));
    const page = paths.find(({ searchParams }) => searchParams.get('offset') === '20');
    expect(Object.fromEntries(page.searchParams)).toEqual({ q: 'Север', status: 'ACTIVE', territory: 'Лес', user: 'planner', limit: '20', offset: '20' });
  });

  it('loads the linked season from the server and shows critical condition independently from status', async () => {
    const plan = { ...persistedPlan, status: 'ACTIVE' };
    sessionStorage.setItem('seasonPlan.workflow', JSON.stringify({ latestPlan: { ...plan, status: 'DRAFT' } }));
    const chief = { id: 'chief', displayName: 'Хранитель', roles: ['CHIEF_GUARDIAN'] };
    mockAuthenticatedSession(chief, (path) => {
      if (path.endsWith(`/${plan.id}`)) return Response.json(plan);
      if (path.includes(`/${plan.id}/dashboard`)) return Response.json({ season: plan, hasCriticalIncident: true,
        activeIncidents: { items: [{ id: 'incident', severity: 'CRITICAL', type: 'CLIMATE', cause: 'Резкий мороз' }] },
        overdueTasks: { items: [{ id: 'task', title: 'Проверить поля' }] },
        latestMetrics: [{ metric: { id: 'metric', definition: 'TEMPERATURE', value: 18, unit: 'CELSIUS' } }]
      });
      return new Response(null, { status: 404 });
    });
    renderApp(`/season-plans/${plan.id}`);
    expect(await screen.findByText('Активен')).toBeInTheDocument();
    expect(await screen.findByText('Критический инцидент')).toBeInTheDocument();
    expect(screen.getByText('Резкий мороз', { exact: false })).toBeInTheDocument();
    expect(screen.getByText('Проверить поля')).toBeInTheDocument();
    expect(screen.getByText(/18/)).toBeInTheDocument();
    expect(screen.queryByText('Черновик')).not.toBeInTheDocument();
  });

  it('lets a pollen guardian find the ritual evidence screen for an approved plan', async () => {
    const plan = { ...persistedPlan, status: 'APPROVED' };
    const guardian = { id: 'pollen', displayName: 'Хранитель пыльцы', roles: ['POLLEN_GUARDIAN'] };
    mockAuthenticatedSession(guardian, (url) => url.endsWith(`/${plan.id}`) ? Response.json(plan) : new Response(null, { status: 404 }));
    renderApp(`/season-plans/${plan.id}`);
    expect(await screen.findByRole('link', { name: 'Ритуал' })).toHaveAttribute('href', `/season-plans/${plan.id}/ritual`);
  });

  it.each([
    ['tasks', '/tasks/page'], ['pollen', '/pollen-resources'], ['ritual', '/ritual-sessions'],
    ['climate-metrics', '/measurements/page'], ['incidents', '/incidents/page'], ['reports', '/reports/page'],
    ['audit-log', '/audit-log']
  ])('opens the %s feature from a season deep link', async (section, resource) => {
    const plan = { ...persistedPlan, status: 'ACTIVE', createdBy: 'chief' };
    const chief = { id: 'chief', displayName: 'Хранитель', roles: ['CHIEF_GUARDIAN'] };
    const planUrl = `/api/season-plans/${plan.id}`;
    const expectedUrl = section === 'audit-log' ? '/api/audit-log' : `${planUrl}${resource}`;
    const fetch = mockAuthenticatedSession(chief, (url) => {
      const path = new URL(url, 'http://localhost').pathname;
      if (path === planUrl) return Response.json(plan);
      if (path === expectedUrl && (path.endsWith('/page') || path.endsWith('/audit-log'))) {
        return Response.json({ items: [], hasMore: false });
      }
      if (path === expectedUrl && section === 'ritual') return Response.json([]);
      return new Response(null, { status: 404 });
    });
    renderApp(`/season-plans/${plan.id}/${section}`);
    await waitFor(() => expect(fetch.mock.calls.some(([url, options]) =>
      new URL(url, 'http://localhost').pathname === expectedUrl && (options.method ?? 'GET') === 'GET'
    )).toBe(true));
    expect(screen.queryByRole('heading', { name: 'Страница не найдена' })).not.toBeInTheDocument();
  });

  it('opens a known participant tasks link directly without asking for a plan ID', async () => {
    const actor = { id: 'participant', displayName: 'Участник', roles: ['FAIRY_PARTICIPANT'] };
    const fetch = mockAuthenticatedSession(actor, path => path.includes('/tasks/page?')
      ? Response.json({ items: [], hasMore: false }) : new Response(null, { status: 403 }));
    renderApp(`/season-plans/${persistedPlan.id}/tasks`);
    expect(await screen.findByText('Задачи не найдены.')).toBeInTheDocument();
    expect(screen.queryByRole('textbox', { name: /идентификатор/i })).not.toBeInTheDocument();
    const paths = fetch.mock.calls.map(([url]) => String(url));
    expect(paths.some(path => path.includes(`/season-plans/${persistedPlan.id}/tasks/page?`))).toBe(true);
    expect(paths.some(path => path.endsWith(`/season-plans/${persistedPlan.id}`))).toBe(false);
  });

  it('does not request plan discovery for a participant-only account and links inbox items to tasks', async () => {
    const actor = { id: 'participant', displayName: 'Участник', roles: ['FAIRY_PARTICIPANT'] };
    const fetch = mockAuthenticatedSession(actor, (path) => path.endsWith('/notifications')
      ? Response.json([{ eventId: 'assignment-event', eventType: 'ASSIGNMENT_PROPOSED', message: 'Ваше назначение', seasonPlanId: persistedPlan.id }])
      : new Response(null, { status: 403 }));
    renderApp();
    expect(await screen.findByRole('link', { name: 'Открыть задачи сезона' }))
      .toHaveAttribute('href', `/season-plans/${persistedPlan.id}/tasks`);
    expect(fetch.mock.calls.some(([url]) => String(url).includes('/season-plans'))).toBe(false);
    expect(screen.queryByRole('textbox', { name: /идентификатор/i })).not.toBeInTheDocument();
  });
});

const admin = {
  id: '00000000-0000-0000-0000-000000000001', username: 'admin', displayName: 'Администратор',
  roles: ['FAIRY_PLANNER'], administrator: true
};

function mockAuthenticatedSession(user, handler = () => Response.json({})) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation((url, options = {}) => {
    const path = String(url);
    if (path.endsWith('/auth/csrf')) return Promise.resolve(Response.json({ token: 'csrf', headerName: 'X-XSRF-TOKEN' }));
    if (path.endsWith('/auth/me')) return Promise.resolve(Response.json(user));
    return Promise.resolve(handler(path, options));
  });
}

describe('authentication administration', () => {
  afterEach(() => cleanup());
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });

  it('shows the administration link only to an administrator and sends user registration with CSRF', async () => {
    const fetch = mockAuthenticatedSession(admin, (path) => {
      if (path.endsWith('/admin/users')) return Response.json({ id: 'new-user', username: 'fairy' }, { status: 201 });
      if (path.includes('/admin/users?')) return Response.json({ items: [], hasMore: false });
      return new Response(null, { status: 404 });
    });
    const user = userEvent.setup();
    renderApp();
    await user.click(await screen.findByRole('link', { name: 'Управление пользователями' }));
    await user.click(await screen.findByRole('link', { name: 'Создать пользователя' }));
    await user.type(screen.getByLabelText('Имя пользователя'), 'fairy');
    await user.type(screen.getByLabelText('Отображаемое имя'), 'Новая фея');
    await user.type(screen.getByLabelText('Новый пароль'), 'Secret-password-123');
    await user.type(screen.getByLabelText('Введите новый пароль ещё раз'), 'Secret-password-123');
    await user.click(screen.getByLabelText('Планировщик сезона'));
    await user.click(screen.getByRole('button', { name: 'Создать пользователя' }));

    await screen.findByText('Пользователь создан. Передайте учетные данные безопасным способом.');
    const call = fetch.mock.calls.find(([url, options]) => String(url).endsWith('/admin/users') && options.method === 'POST');
    expect(call[1].headers['X-XSRF-TOKEN']).toBe('csrf');
    expect(JSON.parse(call[1].body)).toEqual({ username: 'fairy', displayName: 'Новая фея', password: 'Secret-password-123', roles: ['FAIRY_PLANNER'] });
  });

  it('hides administrator navigation and denies the registration route to an ordinary user', async () => {
    mockAuthenticatedSession({ ...admin, username: 'dev_admin', administrator: false });
    renderApp('/admin/users');
    expect(await screen.findByRole('heading', { name: 'Доступ запрещен' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Управление пользователями' })).not.toBeInTheDocument();
  });

  it('validates registration roles, renders backend field errors, and clears its password after failure', async () => {
    mockAuthenticatedSession(admin, (path) => path.endsWith('/admin/users')
      ? new Response(JSON.stringify({ message: 'Проверьте введенные данные', errors: { username: ['Имя уже занято'] } }), { status: 400, headers: { 'Content-Type': 'application/json' } })
      : new Response('', { status: 404 }));
    const user = userEvent.setup();
    renderApp('/admin/users/new');
    await screen.findByRole('heading', { name: 'Регистрация пользователя' });
    await user.click(screen.getByRole('button', { name: 'Создать пользователя' }));
    expect(await screen.findByText('Выберите хотя бы одну роль.')).toBeInTheDocument();
    await user.type(screen.getByLabelText('Имя пользователя'), 'fairy');
    await user.type(screen.getByLabelText('Отображаемое имя'), 'Новая фея');
    await user.type(screen.getByLabelText('Новый пароль'), 'Secret-password-123');
    await user.type(screen.getByLabelText('Введите новый пароль ещё раз'), 'Secret-password-123');
    await user.click(screen.getByLabelText('Планировщик сезона'));
    await user.click(screen.getByRole('button', { name: 'Создать пользователя' }));
    expect(await screen.findByText('Имя уже занято')).toBeInTheDocument();
    expect(screen.getByLabelText('Новый пароль')).toHaveValue('');
    expect(screen.getByLabelText('Введите новый пароль ещё раз')).toHaveValue('');
  });

  it('changes own credentials with CSRF and returns to login after session invalidation', async () => {
    const fetch = mockAuthenticatedSession(admin, (path) => path.endsWith('/auth/me/credentials')
      ? new Response(null, { status: 204 }) : new Response('', { status: 404 }));
    const user = userEvent.setup();
    renderApp('/profile/security');
    await screen.findByRole('heading', { name: 'Профиль и безопасность' });
    await user.type(screen.getByLabelText('Текущий пароль'), 'Old-secret');
    await user.clear(screen.getByLabelText('Имя пользователя'));
    await user.type(screen.getByLabelText('Имя пользователя'), 'new-admin');
    await user.type(screen.getByLabelText('Новый пароль'), 'New-secret-123');
    await user.type(screen.getByLabelText('Введите новый пароль ещё раз'), 'New-secret-123');
    await user.click(screen.getByRole('button', { name: 'Сохранить учетные данные' }));

    expect(await screen.findByRole('heading', { name: 'Вход в систему' })).toBeInTheDocument();
    expect(screen.getByText('Учетные данные изменены. Войдите снова с новыми данными.')).toBeInTheDocument();
    await waitFor(() => {
      const call = fetch.mock.calls.find(([url, options]) => String(url).endsWith('/auth/me/credentials') && options.method === 'PUT');
      expect(call[1].headers['X-XSRF-TOKEN']).toBe('csrf');
      expect(JSON.parse(call[1].body)).toEqual({ currentPassword: 'Old-secret', username: 'new-admin', newPassword: 'New-secret-123' });
    });
  });

  it('rejects a password shorter than 12 characters in both forms without sending a command', async () => {
    const registrationFetch = mockAuthenticatedSession(admin);
    const user = userEvent.setup();
    renderApp('/admin/users/new');
    await screen.findByRole('heading', { name: 'Регистрация пользователя' });
    await user.type(screen.getByLabelText('Имя пользователя'), 'fairy');
    await user.type(screen.getByLabelText('Отображаемое имя'), 'Новая фея');
    await user.type(screen.getByLabelText('Новый пароль'), 'короткий');
    await user.click(screen.getByLabelText('Планировщик сезона'));
    await user.click(screen.getByRole('button', { name: 'Создать пользователя' }));
    expect(await screen.findByText('Введите не менее 12 символов.')).toBeInTheDocument();
    expect(registrationFetch.mock.calls.some(([url, options]) => String(url).endsWith('/admin/users') && options.method === 'POST')).toBe(false);

    cleanup();
    vi.restoreAllMocks();
    const credentialFetch = mockAuthenticatedSession(admin);
    renderApp('/profile/security');
    await screen.findByRole('heading', { name: 'Профиль и безопасность' });
    await user.type(screen.getByLabelText('Текущий пароль'), 'Old-secret');
    await user.type(screen.getByLabelText('Новый пароль'), 'короткий');
    await user.click(screen.getByRole('button', { name: 'Сохранить учетные данные' }));
    expect(await screen.findByText('Введите не менее 12 символов.')).toBeInTheDocument();
    expect(credentialFetch.mock.calls.some(([url, options]) => String(url).endsWith('/auth/me/credentials') && options.method === 'PUT')).toBe(false);
  });

  it('rejects a new password exceeding 72 UTF-8 bytes without sending a command', async () => {
    const fetch = mockAuthenticatedSession(admin);
    const user = userEvent.setup();
    renderApp('/profile/security');
    await screen.findByRole('heading', { name: 'Профиль и безопасность' });
    await user.type(screen.getByLabelText('Текущий пароль'), 'Old-secret');
    await user.type(screen.getByLabelText('Новый пароль'), 'я'.repeat(37));
    await user.click(screen.getByRole('button', { name: 'Сохранить учетные данные' }));
    expect(await screen.findByText('Пароль слишком длинный. Сократите его.')).toBeInTheDocument();
    expect(fetch.mock.calls.some(([url, options]) => String(url).endsWith('/auth/me/credentials') && options.method === 'PUT')).toBe(false);
  });
});

describe('account directory and safe deactivation', () => {
  const account = { id: '22222222-2222-4222-8222-222222222222', username: 'fairy', displayName: 'Новая фея',
    roles: ['FAIRY_PLANNER', 'POLLEN_GUARDIAN'], enabled: true, administrator: false };
  const command = `/api/admin/users/${account.id}/deactivate`;
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });
  afterEach(cleanup);

  it.each([404, 405, 503])('keeps account creation available when account listing returns %s', async status => {
    const fetch = mockAuthenticatedSession(admin, () => new Response(null, { status }));
    const user = userEvent.setup();
    renderApp('/admin/users');
    expect(await screen.findByRole('alert')).toHaveTextContent(/Список учётных записей недоступен.*Создать пользователя/);
    expect(screen.queryByText('Учётные записи не найдены.')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Отключить учётную запись/ })).not.toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: 'Создать пользователя' }));
    expect(await screen.findByRole('heading', { name: 'Регистрация пользователя' })).toBeVisible();
    expect(fetch.mock.calls.filter(([, options]) => options.method === 'POST')).toHaveLength(0);
  });

  it.each([404, 405, 503])('does not claim deactivation after an unavailable response (%s)', async status => {
    const fetch = mockAuthenticatedSession(admin, path => path === command ? new Response(null, { status })
      : Response.json({ items: [account], hasMore: false }));
    const user = userEvent.setup();
    renderApp('/admin/users');
    await user.click(await screen.findByRole('button', { name: /Отключить учётную запись/ }));
    await user.click(screen.getByRole('button', { name: 'Подтвердить отключение' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/Отключение недоступно.*Обратитесь к администратору/);
    expect(screen.getByText('Активна')).toBeVisible();
    expect(screen.queryByText(/История сохранена/)).not.toBeInTheDocument();
    expect(fetch.mock.calls.filter(([url, options]) => url === command && options.method === 'POST')).toHaveLength(1);
  });

  it('pages accounts, protects self and other administrators, and deactivates only after confirmation', async () => {
    let enabled = true;
    const fetch = mockAuthenticatedSession(admin, (path, options) => {
      if (path === command && options.method === 'POST') { enabled = false; return new Response(null, { status: 204 }); }
      if (path.endsWith('?limit=50&offset=0')) return Response.json({ items: [
        { ...admin, enabled: true }, { ...admin, id: 'other-admin', displayName: 'Другой администратор', enabled: true },
        { ...account, enabled }
      ], hasMore: true });
      if (path.endsWith('?limit=50&offset=50')) return Response.json({ items: [], hasMore: false });
      return new Response(null, { status: 404 });
    });
    const user = userEvent.setup();
    renderApp('/admin/users');
    await screen.findByText('Новая фея');
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    expect(screen.getByText('Свою учётную запись нельзя отключить.')).toBeVisible();
    expect(screen.getByText('Системного администратора нельзя отключить.')).toBeVisible();
    expect(screen.getByText(/Планировщик сезона, Хранитель пыльцы/)).toBeVisible();
    expect(document.body).not.toHaveTextContent(account.id);
    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    expect(await screen.findByText('Учётные записи не найдены.')).toBeVisible();
    expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Предыдущая страница' }));
    const open = await screen.findByRole('button', { name: /Отключить учётную запись/ });
    await user.click(open);
    const cancel = screen.getByRole('button', { name: 'Отмена' });
    expect(cancel).toHaveFocus();
    expect(fetch.mock.calls.filter(([url]) => url === command)).toHaveLength(0);
    await user.click(cancel);
    expect(open).toHaveFocus();
    await user.click(open);
    await user.click(screen.getByRole('button', { name: 'Подтвердить отключение' }));
    expect(await screen.findByText('Отключена')).toBeVisible();
    expect(screen.getByText('Новая фея')).toBeVisible();
    expect(screen.queryByRole('button', { name: /Отключить учётную запись/ })).not.toBeInTheDocument();
    const calls = fetch.mock.calls.filter(([url]) => url === command);
    expect(calls).toHaveLength(1);
    expect(calls[0][1]).toMatchObject({ method: 'POST', headers: { 'X-XSRF-TOKEN': 'csrf' }, body: '{"confirmed":true}' });
  });

  it.each([
    ['ACCOUNT_HAS_UNRESOLVED_ASSIGNMENTS', /Переназначьте незавершённые задачи/],
    ['ACCOUNT_HAS_UNRESOLVED_CORRECTIONS', /Завершите или отмените открытые коррекции/],
    ['ACCOUNT_HAS_UNRESOLVED_PLANS', /Завершите согласование планов, созданных этим пользователем/],
    ['ACCOUNT_PROTECTED', /Нельзя отключить свою учётную запись или запись системного администратора/],
    ['FUTURE_WORK_CONFLICT', /Проверьте незавершённую работу пользователя/]
  ])('shows the specific next step for %s and keeps the account active', async (code, message) => {
    mockAuthenticatedSession(admin, path => path === command ? Response.json({ code, message: 'Conflict' }, { status: 409 })
      : Response.json({ items: [account], hasMore: false }));
    const user = userEvent.setup();
    renderApp('/admin/users');
    await user.click(await screen.findByRole('button', { name: /Отключить учётную запись/ }));
    await user.click(screen.getByRole('button', { name: 'Подтвердить отключение' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(message);
    expect(screen.getByText('Активна')).toBeVisible();
  });

  it.each([
    ['/admin/users/new', 'Регистрация пользователя', 'Создать пользователя'],
    ['/profile/security', 'Профиль и безопасность', 'Сохранить учетные данные']
  ])('requires exact confirmation before sending a command from %s', async (route, heading, submit) => {
    const fetch = mockAuthenticatedSession(admin);
    const user = userEvent.setup();
    renderApp(route);
    await screen.findByRole('heading', { name: heading });
    if (route.startsWith('/admin')) {
      await user.type(screen.getByLabelText('Имя пользователя'), 'fairy');
      await user.type(screen.getByLabelText('Отображаемое имя'), 'Новая фея');
      await user.click(screen.getByLabelText('Планировщик сезона'));
    } else await user.type(screen.getByLabelText('Текущий пароль'), 'Old-secret');
    const password = screen.getByLabelText('Новый пароль');
    await user.type(password, 'Длинный Secret ');
    const repeat = screen.getByLabelText('Введите новый пароль ещё раз');
    expect(repeat).toBeRequired();
    await user.click(screen.getByRole('button', { name: submit }));
    expect(repeat).toHaveAccessibleDescription('Введите новый пароль ещё раз.');
    await user.type(repeat, 'Длинный Secret');
    await user.click(screen.getByRole('button', { name: submit }));
    expect(repeat).toHaveAccessibleDescription('Пароли не совпадают. Введите одинаковые пароли.');
    expect(fetch.mock.calls.filter(([, options]) => ['POST', 'PUT'].includes(options.method))).toHaveLength(0);
    expect(password).toHaveAccessibleDescription(/72.*латинских.*36.*русских.*зависит/i);
  });
});

describe('protected session expiry', () => {
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); });
  afterEach(cleanup);

  it('distinguishes login failure from protected 401 and never replays a protected mutation', async () => {
    const actor = { ...admin, displayName: 'Егор', roles: ['TALENT_COORDINATOR', 'POLLEN_GUARDIAN', 'FAIRY_PLANNER', 'CHIEF_GUARDIAN'], administrator: false };
    let attempts = 0;
    const fetch = mockAuthenticatedSession(actor, path => {
      if (path.endsWith('/auth/login')) return ++attempts === 1 ? new Response(null, { status: 401 }) : Response.json(actor);
      if (path.endsWith('/auth/me/credentials')) return new Response(null, { status: 401 });
      return new Response(null, { status: 403 });
    });
    const user = userEvent.setup();
    renderApp('/profile/security');
    await screen.findByRole('heading', { name: 'Профиль и безопасность' });
    const nav = screen.getByRole('navigation', { name: 'Учетная запись' });
    expect(within(nav).getByRole('link', { name: 'Журнал аудита' })).toBeVisible();
    expect(within(nav).queryByRole('link', { name: 'Управление пользователями' })).not.toBeInTheDocument();
    sessionStorage.setItem('seasonPlan.workflow', 'stale sensitive snapshot');
    sessionStorage.setItem('seasonPlan.pollenRequestIntents', 'scoped pending command');
    await user.type(screen.getByLabelText('Текущий пароль'), 'Old-secret');
    await user.type(screen.getByLabelText('Новый пароль'), 'New-secret-123');
    await user.type(screen.getByLabelText('Введите новый пароль ещё раз'), 'New-secret-123');
    await user.click(screen.getByRole('button', { name: 'Сохранить учетные данные' }));
    expect(await screen.findByRole('heading', { name: 'Вход в систему' })).toBeVisible();
    expect(screen.getByText('Сеанс завершён. Войдите снова.')).toBeVisible();
    expect(screen.queryByText(/Егор/)).not.toBeInTheDocument();
    expect(sessionStorage.getItem('seasonPlan.workflow')).toBeNull();
    expect(sessionStorage.getItem('seasonPlan.pollenRequestIntents')).toBe('scoped pending command');
    await user.type(screen.getByLabelText('Имя пользователя'), 'egor');
    await user.type(screen.getByLabelText('Пароль'), 'wrong');
    await user.click(screen.getByRole('button', { name: 'Войти' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Неверное имя пользователя или пароль.');
    await user.clear(screen.getByLabelText('Пароль'));
    await user.type(screen.getByLabelText('Пароль'), 'correct');
    await user.click(screen.getByRole('button', { name: 'Войти' }));
    await screen.findByRole('heading', { name: 'Профиль и безопасность' });
    expect(screen.getByLabelText('Текущий пароль')).toHaveValue('');
    expect(screen.getByLabelText('Новый пароль')).toHaveValue('');
    expect(fetch.mock.calls.filter(([url]) => url.endsWith('/auth/me/credentials'))).toHaveLength(1);
  });

  it('recovers the session on a protected report download without creating an attachment', async () => {
    const plan = { id: 'report-plan', status: 'ACTIVE', seasonType: 'SPRING', targetTerritories: [] };
    const report = { id: 'report', version: 1, title: 'Итог', status: 'APPROVED', snapshot: {}, blockers: [] };
    const fetch = mockAuthenticatedSession({ ...admin, roles: ['CHIEF_GUARDIAN'] }, path => {
      if (path.endsWith('/report-plan')) return Response.json(plan);
      if (path.includes('/reports/page')) return Response.json({ items: [report], hasMore: false });
      if (path.endsWith('/versions/1')) return Response.json(report);
      if (path.endsWith('/kpis')) return Response.json({ roleKpis: [] });
      if (path.includes('/export?')) return new Response(null, { status: 401 });
      return new Response(null, { status: 404 });
    });
    const user = userEvent.setup();
    const download = vi.spyOn(HTMLAnchorElement.prototype, 'click');
    renderApp('/season-plans/report-plan/reports');
    await user.click(await screen.findByRole('button', { name: /Скачать PDF/ }));
    expect(await screen.findByRole('heading', { name: 'Вход в систему' })).toBeVisible();
    expect(fetch.mock.calls.filter(([url]) => url.includes('/export?'))).toHaveLength(1);
    expect(download).not.toHaveBeenCalled();
  });

  it('keeps the session and shows an ordinary 403', async () => {
    mockAuthenticatedSession(admin, () => Response.json({ code: 'ACCESS_DENIED' }, { status: 403 }));
    renderApp('/admin/users');
    expect(await screen.findByRole('alert')).toHaveTextContent('У вас нет прав на эту операцию.');
    expect(screen.queryByRole('heading', { name: 'Вход в систему' })).not.toBeInTheDocument();
  });
});
