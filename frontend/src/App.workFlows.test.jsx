import '@testing-library/jest-dom/vitest';
import { readFileSync } from 'node:fs';
import { act, cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, expect, it, vi } from 'vitest';
import App from './App.jsx';

const workStyles = readFileSync('src/features/tasks/tasks.css', 'utf8');

const window = { start: '2027-03-02T09:00:00.123456', end: '2027-03-02T12:00:00' };
const task = { id: 'hidden-task', title: 'Проверить ветер', requiredTalent: 'WIND', category: 'WEATHER', status: 'BLOCKED',
  seasonType: 'SPRING', seasonStatus: 'ACTIVE', timeWindow: window, assignments: [{ id: 'hidden-assignment', role: 'WEATHER_WEAVER', status: 'PROPOSED' }] };
const profile = { id: 'hidden-member', displayName: 'Фея ветра', talents: ['WIND', 'Ветер', 'LEGACY_X'], availability: [window] };
const snapshot = (data, token) => Response.json(data, { headers: { ETag: token } });

function open(roles, handler, route = '/') {
  const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
    const path = String(url).replace(/^\/api/, '');
    if (path === '/auth/csrf') return Response.json({ token: 'fixture-csrf', headerName: 'X-XSRF-TOKEN' });
    if (path === '/auth/me') return Response.json({ id: 'account', roles, displayName: 'Фея' });
    if (path === '/notifications') return Response.json([]);
    if (path.startsWith('/season-plans/search')) return Response.json({ items: [], hasMore: false });
    return handler(path, options) ?? new Response(null, { status: 404 });
  });
  render(<MemoryRouter initialEntries={[route]}><App /></MemoryRouter>);
  return fetch;
}
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

it('opens both scoped pages as a multi-role participant, ignores late scope responses and confirms only an own proposal', async () => {
  const user = userEvent.setup();
  let release;
  const late = new Promise(resolve => { release = resolve; });
  let own = 0;
  let confirmed = false;
  const fetch = open(['FAIRY_PARTICIPANT', 'TALENT_COORDINATOR'], (path, options) => {
    if (path === '/me/tasks/open?scope=OWN&limit=50&offset=0') return ++own === 1 ? late : Response.json({ items: [confirmed ? { ...task, assignments: [] } : task], hasMore: true });
    if (path === '/me/tasks/open?scope=OWN&limit=50&offset=50') return Response.json({ items: [], hasMore: false });
    if (path === '/me/tasks/open?scope=FREE&limit=50&offset=0') return Response.json({ items: [{ ...task, title: 'Свободный ветер', assignments: [] }], hasMore: false });
    if (path === '/tasks/hidden-task/assignments/hidden-assignment/confirm' && options.method === 'POST') { confirmed = true; return Response.json({ status: 'CONFIRMED' }); }
  });
  await user.click(await screen.findByRole('link', { name: 'Мои задачи' }));
  await user.click(screen.getByRole('link', { name: 'Свободные задачи' }));
  expect(await screen.findByRole('heading', { name: 'Свободный ветер' })).toBeVisible();
  await act(() => release(Response.json({ items: [task], hasMore: true })));
  expect(screen.queryByText(task.title)).not.toBeInTheDocument();
  expect(screen.getByText('Заблокировано')).toBeVisible();
  expect(screen.queryByRole('button', { name: 'Подтвердить моё участие' })).not.toBeInTheDocument();
  await user.click(screen.getByRole('link', { name: 'Мои задачи' }));
  expect(await screen.findByText('Весна · Активен')).toBeVisible();
  expect(screen.getByText(/02\.03\.2027/)).toBeVisible();
  await user.click(screen.getByRole('button', { name: 'Подтвердить моё участие' }));
  expect(await screen.findByText('Участие подтверждено')).toBeVisible();
  await user.click(await screen.findByRole('button', { name: 'Следующая страница' }));
  expect(await screen.findByText('У вас нет открытых назначений на этой странице.')).toBeVisible();
  expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled();
  expect(fetch.mock.calls.filter(([url]) => /\/tasks\/|work-participants|\/season-plans\//.test(url)).map(([url]) => url)).toEqual([
    '/api/season-plans/search?limit=20&offset=0', '/api/me/tasks/open?scope=OWN&limit=50&offset=0', '/api/me/tasks/open?scope=FREE&limit=50&offset=0',
    '/api/me/tasks/open?scope=OWN&limit=50&offset=0', '/api/tasks/hidden-task/assignments/hidden-assignment/confirm',
    '/api/me/tasks/open?scope=OWN&limit=50&offset=0', '/api/me/tasks/open?scope=OWN&limit=50&offset=50'
  ]);
});

it('shows registration-required and keeps coordinator links hidden from a participant', async () => {
  const user = userEvent.setup();
  const fetch = open(['FAIRY_PARTICIPANT'], path => path.startsWith('/me/tasks/open?') && Response.json({ code: 'PARTICIPANT_REGISTRATION_REQUIRED' }, { status: 403 }));
  await user.click(await screen.findByRole('link', { name: 'Мои задачи' }));
  expect(await screen.findByRole('alert')).toHaveTextContent(/обратитесь к координатору/i);
  expect(fetch.mock.calls.some(([url]) => url.includes('/work-participants'))).toBe(false);
  expect(screen.queryByRole('link', { name: 'Участники' })).not.toBeInTheDocument();
});

it('preserves exact talent values after a stale update and retries only after an explicit refresh', async () => {
  const user = userEvent.setup();
  let reads = 0;
  const commands = [];
  open(['FAIRY_PARTICIPANT'], (path, options) => {
    if (path === '/me/work-participant') return ++reads === 1 ? snapshot(profile, '"one"')
      : snapshot({ ...profile, talents: [...profile.talents, 'FROST'] }, '"two"');
    if (path === '/me/work-participant/talents') {
      commands.push([options.method, options.headers['If-Match'], options.headers['X-XSRF-TOKEN'], JSON.parse(options.body)]);
      return commands.length === 1 ? Response.json({ code: 'PARTICIPANT_EDIT_TOKEN_STALE' }, { status: 412 }) : snapshot(profile, '"three"');
    }
  });
  await user.click(await screen.findByRole('link', { name: 'Мои таланты' }));
  await user.selectOptions(await screen.findByLabelText('Добавить талант'), 'WATER');
  await user.click(screen.getByRole('button', { name: 'Сохранить таланты' }));
  expect(await screen.findByRole('alert')).toHaveTextContent(/изменил/i);
  expect(screen.getByRole('button', { name: 'Удалить талант: Вода' })).toBeVisible();
  expect(screen.queryByText(/LEGACY_X|hidden-member|"one"/)).not.toBeInTheDocument();
  expect(commands).toHaveLength(1);
  await user.click(screen.getByRole('button', { name: 'Загрузить актуальные данные' }));
  expect(await screen.findByText(/Проверьте изменения/)).toBeVisible();
  await user.click(screen.getByRole('button', { name: 'Сохранить таланты' }));
  expect(await screen.findByText('Таланты сохранены')).toBeVisible();
  expect(commands).toEqual(['"one"', '"two"'].map(token => ['PUT', token, 'fixture-csrf', { talents: [...profile.talents, ...(token === '"two"' ? ['FROST'] : []), 'WATER'] }]));
});

it('uses session roles to guard direct links and does not issue forbidden profile reads', async () => {
  const fetch = open(['FAIRY_PARTICIPANT'], () => undefined, `/participants/${profile.id}`);
  expect(await screen.findByRole('heading', { name: 'Доступ запрещен' })).toBeVisible();
  expect(fetch.mock.calls.some(([url]) => url.includes('/work-participants'))).toBe(false);
});

it('takes a participant back to login if a protected profile read returns 401', async () => {
  open(['FAIRY_PARTICIPANT'], path => path === '/me/work-participant' ? new Response(null, { status: 401 }) : undefined, '/my-talents');
  expect(await screen.findByRole('heading', { name: 'Вход в систему' })).toBeVisible();
  expect(screen.getByText('Сеанс завершён. Войдите снова.')).toBeVisible();
});

it('opens the coordinator directory without a season and saves only operational profile facts', async () => {
  const user = userEvent.setup();
  const commands = [];
  open(['TALENT_COORDINATOR'], (path, options) => {
    if (path === '/work-participants/profiles/page?limit=20&offset=0') {
      const { id, displayName, talents } = profile;
      return Response.json([{ id, displayName, talents }]);
    }
    if (path.startsWith('/work-participants?')) return Response.json([{ ...profile, id: 'legacy', displayName: 'Архивная фея' }, profile]);
    if (path === '/work-participants/hidden-member/profile') {
      if (options.method === 'GET') return snapshot(profile, '"original"');
      const body = JSON.parse(options.body);
      commands.push([options.headers['If-Match'], body]);
      return snapshot({ ...profile, ...body }, '"next"');
    }
  });
  await user.click(await screen.findByRole('link', { name: 'Участники' }));
  const editableProfile = await screen.findByRole('link', { name: 'Фея ветра' });
  expect(screen.queryByText('Архивная фея')).not.toBeInTheDocument();
  await user.click(editableProfile);
  const name = await screen.findByLabelText('Имя участника');
  await user.clear(name); await user.type(name, 'Фея воды');
  await user.click(screen.getByRole('button', { name: 'Сохранить данные участника' }));
  expect(await screen.findByText('Данные участника сохранены')).toBeVisible();
  expect(commands).toEqual([['"original"', { displayName: 'Фея воды', talents: profile.talents, availability: [window] }]]);
});

it('allows long task text to wrap in the rendered home-task list', async () => {
  const style = document.createElement('style'); style.textContent = workStyles; document.head.append(style);
  try {
    open(['FAIRY_PARTICIPANT'], path => path.startsWith('/me/tasks/open?') && Response.json({ items: [task], hasMore: false }), '/my-tasks');
    const list = await screen.findByRole('list', { name: 'Результаты поиска задач' });
    const card = within(list).getByRole('listitem');
    expect(getComputedStyle(card).overflowWrap).toBe('anywhere');
  } finally { style.remove(); }
});
