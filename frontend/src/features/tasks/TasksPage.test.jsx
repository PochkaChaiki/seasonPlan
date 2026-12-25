import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { setCsrfToken } from '../../api/lifecycleApi.js';
import TasksPage from './TasksPage.jsx';

const coordinator = { id: 'account-1', roles: ['TALENT_COORDINATOR'] };
const participant = { id: 'account-2', roles: ['FAIRY_PARTICIPANT'] };
const task = { id: 'task-1', seasonPlanId: 'plan-1', title: 'Погода', description: 'Проверить ветер', category: 'WEATHER', requiredTalent: 'WIND', status: 'READY', timeWindow: { start: '2027-03-02T09:00:00', end: '2027-03-02T12:00:00' } };
const assignment = { id: 'assignment-1', magicTaskId: 'task-1', fairyId: 'participant-7', role: 'WEATHER_WEAVER', talent: 'WIND', status: 'PROPOSED' };
const fairy = { id: 'participant-7', displayName: 'Ветер', talents: ['WIND'], availability: [task.timeWindow] };
const egor = { roles: ['FAIRY_PLANNER', 'CHIEF_GUARDIAN', 'POLLEN_GUARDIAN', 'TALENT_COORDINATOR'] };
const account = { id: '11111111-1111-4111-8111-111111111111', displayName: 'Новый участник' };
function LocationProbe() { return <output aria-label="Параметры адреса">{useLocation().search}</output>; }
function renderPage(actor = coordinator, search = '') {
  return render(<MemoryRouter initialEntries={[`/season-plans/plan-1/tasks${search}`]}><Routes><Route path="/season-plans/:id/tasks" element={<><TasksPage currentActor={actor} /><LocationProbe /></>} /></Routes></MemoryRouter>);
}
function mockApi(handler = () => undefined) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
    const path = String(url).replace('/api', '');
    const body = options?.body ? JSON.parse(options.body) : undefined;
    const response = handler(path, options?.method, body);
    if (response !== undefined) return response;
    if (path.includes('/tasks/page')) return Response.json({ items: [task], hasMore: false });
    if (path.endsWith('/task-creation-options')) return Response.json({ categories: ['POLLEN', 'WEATHER'] });
    if (path.endsWith('/required-work')) return Response.json([{ taskId: task.id, category: 'WEATHER', complete: false }]);
    if (path.endsWith('/assignments') && options?.method === 'GET') return Response.json([assignment]);
    if (path.startsWith('/work-participants/registration/eligible-accounts?')) return Response.json({ items: [account], hasMore: false });
    if (path === `/work-participants/${fairy.id}`) return Response.json(fairy);
    if (path.startsWith('/work-participants?')) return Response.json([fairy]);
    if (path === '/tasks/task-1') return Response.json(task);
    if (path === '/season-plans/plan-1') return Response.json({ id: 'plan-1', status: 'APPROVED' });
    throw new Error(`Unexpected request ${path} ${options?.method}`);
  });
}
function row() { return screen.getByRole('cell', { name: /^Погода Проверить ветер$/ }).closest('tr'); }
afterEach(() => { cleanup(); vi.restoreAllMocks(); setCsrfToken(null); });
async function fillPeriod(user, label) {
  const period = within(screen.getByRole('group', { name: label }));
  for (const [part, time] of [['Начало', '09:00'], ['Конец', '12:00']]) {
    const endpoint = within(period.getByRole('group', { name: part }));
    await user.type(endpoint.getByLabelText('Дата'), '02.03.2027');
    await user.type(endpoint.getByLabelText('Время'), time);
  }
}
describe('TasksPage', () => {
  it('loads bounded server tasks and assignments without requiring PLAN read access', async () => {
    const fetch = mockApi(); renderPage(participant);
    expect(await screen.findByText('Погода')).toBeInTheDocument();
    expect(await screen.findByText(/Участник.*Предложено/)).toBeInTheDocument();
    expect(screen.queryByText(/participant-7/)).not.toBeInTheDocument();
    expect(fetch.mock.calls.some(([url]) => String(url).includes('/tasks/page?limit=20&offset=0'))).toBe(true);
    expect(fetch.mock.calls.every(([url]) => !String(url).endsWith('/season-plans/plan-1'))).toBe(true);
    expect(fetch.mock.calls.every(([url]) => !String(url).includes('/required-work') && !String(url).includes('/work-participants'))).toBe(true);
    expect(screen.queryByRole('button', { name: 'Создать задачу' })).not.toBeInTheDocument();
  });
  it('keeps task data visible and reports assignment read errors', async () => {
    mockApi((path) => path.endsWith('/assignments') ? Response.json({ message: 'Назначения недоступны' }, { status: 502 }) : undefined);
    renderPage();
    expect(await screen.findByText('Погода')).toBeInTheDocument();
    expect(await screen.findByText('Назначения недоступны')).toBeInTheDocument();
  });
  it('filters and pages on the server, clearing old selections when filters change', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path) => path.includes('/tasks/page') ? Response.json({ items: [task], hasMore: !path.includes('offset=20') }) : undefined);
    renderPage(); await screen.findByText('Погода');
    await user.click(within(row()).getByRole('checkbox'));
    await user.selectOptions(screen.getByLabelText('Фильтр статуса'), 'BLOCKED');
    await user.type(screen.getByLabelText('Фильтр таланта'), 'WIND');
    await screen.findByRole('option', { name: 'Ветер' });
    await user.selectOptions(screen.getByLabelText('Фильтр исполнителя'), 'participant-7');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    await waitFor(() => expect(fetch.mock.calls.some(([url]) => String(url).includes('status=BLOCKED&talent=WIND&assignee=participant-7'))).toBe(true));
    expect(within(row()).getByRole('checkbox')).not.toBeChecked();
    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    await waitFor(() => expect(fetch.mock.calls.some(([url]) => String(url).includes('offset=20'))).toBe(true));
    expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled();
  });
  it('resolves assignment targets independently of the participant filter page', async () => {
    const user = userEvent.setup();
    const other = { ...fairy, id: 'participant-8', displayName: 'Иней' };
    mockApi(path => {
      if (path === `/work-participants/${other.id}`) return Response.json(other);
      if (path.endsWith('/assignments')) return Response.json([assignment,
        { ...assignment, id: 'assignment-2', fairyId: other.id, role: 'RITUAL_LEAD' }]);
      if (path.startsWith('/work-participants?')) return Response.json(path.includes('offset=20') ? [other]
        : [fairy, ...Array.from({ length: 19 }, (_, i) => ({ ...fairy, id: `other-${i}`, displayName: `Фея ${i}` }))]);
    });
    renderPage();
    await screen.findByText(/Ветер · Мастер погоды/);
    expect(await screen.findByText(/Иней · Ведущий ритуала/)).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Следующие исполнители' }));
    const filter = within(screen.getByLabelText('Фильтр исполнителя'));
    expect(await filter.findByRole('option', { name: 'Иней' })).toBeVisible();
    expect(filter.queryByRole('option', { name: 'Ветер' })).not.toBeInTheDocument();
    expect(screen.getByText(/Ветер · Мастер погоды/)).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Назначения Погода' }));
    expect(screen.getByRole('button', { name: 'Заменить исполнителя: Ветер · Мастер погоды' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Заменить исполнителя: Иней · Ведущий ритуала' })).toBeVisible();
  });

  it('loads the selected task into the editor and sends category and the four supported statuses', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path, method, body) => method === 'PATCH' ? Response.json({ ...task, ...body }) : undefined);
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Изменить Погода' }));
    expect(screen.getByLabelText('Название задачи')).toHaveValue(task.title);
    expect(screen.getByLabelText('Категория задачи')).toHaveDisplayValue('Погода');
    expect(Array.from(screen.getByLabelText('Статус задачи').options).map(o => o.value)).toEqual(['TODO', 'READY', 'BLOCKED', 'COMPLETED']);
    await user.selectOptions(screen.getByLabelText('Категория задачи'), 'POLLEN');
    await user.click(screen.getByRole('button', { name: 'Сохранить задачу' }));
    await waitFor(() => expect(fetch.mock.calls.some(([url, o]) => String(url).endsWith('/tasks/task-1') && o.method === 'PATCH' && JSON.parse(o.body).category === 'POLLEN')).toBe(true));
  });
  it.each(['RITUAL_READY', 'ACTIVE'])('does not offer task creation for a %s plan but keeps task editing', async status => {
    const fetch = mockApi(path => path === '/season-plans/plan-1' ? Response.json({ id: 'plan-1', status }) : undefined);
    renderPage();
    expect(await screen.findByText(/Новую задачу можно создать только на этапе «Утверждён»/)).toHaveTextContent(status === 'ACTIVE' ? 'Активен' : 'Готов к ритуалу');
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Создать задачу' })).not.toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Изменить Погода' })).toBeEnabled();
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith('/season-plans/plan-1'))).toBe(true);
  });
  it('keeps task reads available but does not permit creation when plan status cannot be read', async () => {
    mockApi(path => path === '/season-plans/plan-1' ? Response.json({ message: 'PLAN denied' }, { status: 403 }) : undefined);
    renderPage();
    expect(await screen.findByText('Не удалось проверить статус плана. Откройте карточку сезона и проверьте доступ.')).toBeInTheDocument();
    expect(await screen.findByText('Погода')).toBeInTheDocument();
    expect(await screen.findByText(/Ветер.*Предложено/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
  });
  it('waits for authorized APPROVED plan status before offering task creation', async () => {
    let resolvePlan;
    const pendingPlan = new Promise(resolve => { resolvePlan = resolve; });
    mockApi(path => path === '/season-plans/plan-1' ? pendingPlan : undefined);
    renderPage();
    await screen.findByText('Погода');
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
    resolvePlan(Response.json({ id: 'plan-1', status: 'APPROVED' }));
    expect(await screen.findByRole('button', { name: 'Новая задача' })).toBeEnabled();
  });
  it('uses only approved server category choices in an ACTIVE task editor and recovers from a read failure', async () => {
    const user = userEvent.setup(); let reads = 0;
    const fetch = mockApi((path, method, body) => {
      if (path === '/season-plans/plan-1') return Response.json({ id: 'plan-1', status: 'ACTIVE' });
      if (path.endsWith('/task-creation-options')) return ++reads === 1 ? Response.json({}, { status: 503 }) : Response.json({ categories: ['POLLEN'] });
      if (method === 'PATCH') return Response.json({ ...task, ...body });
    });
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Изменить Погода' }));
    const select = screen.getByRole('combobox', { name: 'Категория задачи' });
    const retry = await screen.findByRole('button', { name: 'Повторить загрузку категорий' });
    expect(select).toBeDisabled(); expect(select).toHaveValue('WEATHER');
    expect(screen.getByRole('button', { name: 'Сохранить задачу' })).toBeEnabled();
    await user.click(retry);
    expect(await within(select).findByRole('option', { name: 'Пыльца' })).toBeVisible();
    expect(Array.from(select.options).map(option => option.value)).toEqual(['', 'WEATHER', 'POLLEN']);
    expect(within(select).getByRole('option', { name: /Погода/ })).toBeDisabled();
    await user.selectOptions(select, 'POLLEN');
    await user.click(screen.getByRole('button', { name: 'Сохранить задачу' }));
    await waitFor(() => expect(fetch.mock.calls.some(([, options]) => options.method === 'PATCH' && JSON.parse(options.body).category === 'POLLEN')).toBe(true));
  });
  it.each(['create', 'edit'])('shows exact unknown pinned codes and translated known choices in %s', async mode => {
    const user = userEvent.setup(); const sent = [];
    mockApi((path, method, body) => {
      if (path.endsWith('/task-creation-options')) return Response.json({ categories: ['CUSTOM-SPRING', 'WEATHER', 'CUSTOM-WINTER'] });
      if (method === 'PATCH' || method === 'POST') { sent.push(body); return Response.json({ ...task, ...body }); }
    });
    renderPage();
    const creating = mode === 'create';
    await user.click(await screen.findByRole('button', { name: creating ? 'Новая задача' : 'Изменить Погода' }));
    const select = screen.getByRole('combobox', { name: 'Категория задачи' });
    expect(await within(select).findByRole('option', { name: 'CUSTOM-SPRING', exact: true })).toHaveValue('CUSTOM-SPRING');
    expect(within(select).getByRole('option', { name: 'Погода', exact: true })).toHaveValue('WEATHER');
    expect(within(select).getByRole('option', { name: 'CUSTOM-WINTER', exact: true })).toHaveValue('CUSTOM-WINTER');
    const pin = creating ? 'CUSTOM-SPRING' : 'CUSTOM-WINTER';
    await user.selectOptions(select, within(select).getByRole('option', { name: pin, exact: true }));
    if (creating) {
      await user.type(screen.getByLabelText('Название задачи'), 'Новая работа');
      await user.selectOptions(screen.getByLabelText('Требуемый талант'), 'WIND');
      await fillPeriod(user, 'Период задачи');
    }
    await user.click(screen.getByRole('button', { name: creating ? 'Создать задачу' : 'Сохранить задачу' }));
    expect(sent).toEqual([expect.objectContaining({ category: pin })]);
  });
  it('keeps an absent category absent when saving unrelated changes', async () => {
    const user = userEvent.setup(); const sent = [];
    mockApi((path, method, body) => {
      if (path.includes('/tasks/page')) return Response.json({ items: [{ ...task, category: null }], hasMore: false });
      if (method === 'PATCH') { sent.push(body); return Response.json({ ...task, ...body }); }
    });
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Изменить Погода' }));
    expect(screen.getByRole('combobox', { name: 'Категория задачи' })).toHaveDisplayValue('Без категории');
    await user.click(screen.getByRole('button', { name: 'Сохранить задачу' }));
    expect(await screen.findByText('Задача обновлена')).toBeVisible();
    expect(sent[0].category).toBeNull();
  });
  it('creates a task from entered values rather than sample data', async () => {
    const user = userEvent.setup(); let created;
    const fetch = mockApi((path, method, body) => {
      if (path.endsWith('/tasks') && method === 'POST') { created = { ...task, id: 'new-task', ...body }; return Response.json(created); }
      if (created && path.includes('/tasks/page')) return Response.json({ items: [task, created], hasMore: false });
    });
    renderPage(egor, '?editor=task');
    await screen.findByLabelText('Название задачи');
    expect(Array.from(screen.getByLabelText('Статус задачи').options).map(option => option.value)).toEqual(['TODO', 'READY', 'BLOCKED']);
    await user.type(screen.getByLabelText('Название задачи'), 'Северный ветер');
    await user.type(screen.getByLabelText('Описание задачи'), 'Подготовить поток');
    await user.selectOptions(screen.getByLabelText('Категория задачи'), 'WEATHER');
    await user.selectOptions(screen.getByLabelText('Требуемый талант'), 'WIND');
    await fillPeriod(user, 'Период задачи');
    await user.click(screen.getByRole('button', { name: 'Создать задачу' }));
    await waitFor(() => expect(fetch.mock.calls.some(([, o]) => o.method === 'POST' && JSON.parse(o.body).title === 'Северный ветер')).toBe(true));
    const body = JSON.parse(fetch.mock.calls.find(([url, o]) => String(url).endsWith('/tasks') && o.method === 'POST')[1].body);
    expect(await screen.findByRole('cell', { name: /^Северный ветер Подготовить поток$/ })).toBeInTheDocument();
    expect(screen.getByLabelText('Параметры адреса')).toBeEmptyDOMElement();
    expect(body).toEqual({ title: 'Северный ветер', description: 'Подготовить поток', category: 'WEATHER', requiredTalent: 'WIND', status: 'TODO', timeWindow: task.timeWindow });
  });
  it('sends one atomic group command and keeps the prior task states on rejection', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path) => path.endsWith('/tasks/status') ? Response.json({ message: 'Группа отклонена', errors: { task: ['Групповой переход запрещён'] } }, { status: 400 }) : path.includes('/tasks/page') ? Response.json({ items: [task, { ...task, id: 'task-2', title: 'Ресурс' }], hasMore: false }) : undefined);
    renderPage(); await screen.findByText('Погода'); await user.click(within(row()).getByRole('checkbox'));
    await user.click(screen.getByRole('checkbox', { name: 'Выбрать Ресурс' }));
    await user.selectOptions(screen.getByLabelText('Групповой статус'), 'COMPLETED');
    await user.click(screen.getByRole('button', { name: 'Изменить статусы выбранных' }));
    expect(await screen.findByText('Групповой переход запрещён')).toBeInTheDocument();
    expect(within(row()).getByText('Готово')).toBeInTheDocument();
    const writes = fetch.mock.calls.filter(([, o]) => o.method !== 'GET');
    expect(writes).toHaveLength(1); expect(JSON.parse(writes[0][1].body)).toEqual({ taskIds: ['task-1', 'task-2'], status: 'COMPLETED' });
    expect(within(screen.getByRole('row', { name: /Ресурс/ })).getByText('Готово')).toBeInTheDocument();
  });
  it('does not offer edits or selection for completed tasks', async () => {
    mockApi(path => path.includes('/tasks/page') ? Response.json({ items: [{ ...task, status: 'COMPLETED' }], hasMore: false }) : undefined); renderPage();
    await screen.findByText('Погода'); expect(screen.queryByRole('button', { name: 'Изменить Погода' })).not.toBeInTheDocument();
    expect(within(row()).getByRole('checkbox')).toBeDisabled();
  });
  it('uses the participant directory and actual availability to make an assignment', async () => {
    const user = userEvent.setup();
    const fetch = mockApi((path, method, body) => {
      if (path !== `/tasks/${task.id}/assignments`) return;
      if (method === 'GET') return Response.json([]);
      if (method === 'POST') return Response.json({ ...assignment, ...body });
    });
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Назначения Погода' }));
    expect(await within(screen.getByLabelText('Исполнитель назначения')).findByRole('option', { name: 'Ветер' })).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Исполнитель назначения'), 'participant-7');
    expect(screen.getByText('02.03.2027, 09:00 — 02.03.2027, 12:00', { selector: 'li' })).toBeInTheDocument();
    await user.type(screen.getByLabelText('Роль назначения'), 'WEATHER_WEAVER');
    await user.click(screen.getByRole('button', { name: 'Назначить исполнителя' }));
    await waitFor(() => expect(fetch.mock.calls.some(([, o]) => o.method === 'POST' && o.body.includes('WEATHER_WEAVER'))).toBe(true));
    expect(JSON.parse(fetch.mock.calls.find(([, o]) => o.method === 'POST')[1].body)).toEqual({ fairyId: 'participant-7', role: 'WEATHER_WEAVER', talent: 'WIND', status: 'PROPOSED' });
    expect(await screen.findByText('Исполнитель назначен')).toBeInTheDocument();
    expect(within(row()).getAllByText(/Ветер · Мастер погоды.*Предложено/)).toHaveLength(1);
  });
  it('explains the disabled assignee conflict without making a second assignment', async () => {
    const user = userEvent.setup();
    const fetch = mockApi((path, method) => path.endsWith('/assignments') && method === 'POST'
      ? Response.json({ code: 'ASSIGNEE_ACCOUNT_DISABLED', message: 'Disabled account' }, { status: 409 }) : undefined);
    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Назначения Погода' }));
    await within(screen.getByLabelText('Исполнитель назначения')).findByRole('option', { name: 'Ветер' });
    await user.selectOptions(screen.getByLabelText('Исполнитель назначения'), fairy.id);
    await user.type(screen.getByLabelText('Роль назначения'), 'WEATHER_WEAVER');
    await user.click(screen.getByRole('button', { name: 'Назначить исполнителя' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/Учётная запись исполнителя отключена.*Выберите другого/);
    expect(fetch.mock.calls.filter(([, options]) => options.method === 'POST')).toHaveLength(1);
  });
  it('retries the directory with the original task talent when the label is not in the local catalog', async () => {
    const user = userEvent.setup(); let requests = 0;
    const fetch = mockApi(path => {
      if (path.includes('/tasks/page')) return Response.json({ items: [{ ...task, requiredTalent: 'CUSTOM' }], hasMore: false });
      if (path.includes('talent=CUSTOM')) return ++requests === 1
        ? Response.json({ message: 'Не удалось прочитать справочник' }, { status: 502 }) : Response.json([fairy]);
    });
    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Назначения Погода' }));
    expect(await screen.findByText('Не удалось прочитать справочник')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Найти участников' }));
    expect(await within(screen.getByLabelText('Исполнитель назначения')).findByRole('option', { name: 'Ветер' })).toBeInTheDocument();
    expect(fetch.mock.calls.filter(([url]) => String(url).includes('talent=CUSTOM'))).toHaveLength(2);
  });
  it('confirms participation using the task-scoped own-assignment endpoint', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path) => path.endsWith('/confirm') ? Response.json({ ...assignment, status: 'CONFIRMED', confirmedAt: '2027-03-01T10:00:00Z' }) : undefined);
    renderPage(participant); await user.click(await screen.findByRole('button', { name: /Подтвердить моё участие/ }));
    expect(await screen.findByText(/01.03.2027, 10:00/)).toBeInTheDocument();
    expect(fetch.mock.calls.some(([url, o]) => String(url).endsWith('/tasks/task-1/assignments/assignment-1/confirm') && o.method === 'POST')).toBe(true);
  });
  it('records execution and reuses the operation key after an uncertain failure', async () => {
    const user = userEvent.setup(); let attempts = 0;
    const fetch = mockApi((path, method, body) => path.endsWith('/execution') && method === 'POST' ? (++attempts === 1 ? Response.json({ message: 'Повторите запрос' }, { status: 503 }) : Response.json({ request: body, recordedAt: '2027-03-02T10:00:00Z' })) : undefined);
    renderPage(participant); await user.click(await screen.findByRole('button', { name: 'Выполнение Погода' }));
    await user.selectOptions(screen.getByLabelText('Событие выполнения'), 'RESULT');
    await user.type(screen.getByLabelText('Результат выполнения'), 'Ветер проверен');
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText('Повторите запрос')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText(/Выполнение сохранено/)).toBeInTheDocument();
    const bodies = fetch.mock.calls.filter(([url, o]) => String(url).endsWith('/execution') && o.method === 'POST').map(([, o]) => JSON.parse(o.body));
    expect(bodies).toHaveLength(2); expect(bodies[1]).toEqual(bodies[0]); expect(bodies[0]).toMatchObject({ kind: 'RESULT', result: 'Ветер проверен', operationId: expect.any(String) });
  });
  it('shows replacement policy refusal without making a substitute assignment', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path) => path.endsWith('/replace') ? Response.json({ message: 'replacement policy unavailable' }, { status: 503 }) : path.startsWith('/work-participants?') ? Response.json([{ ...fairy, id: 'replacement-8' }]) : undefined);
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Назначения Погода' }));
    await within(screen.getByLabelText('Исполнитель назначения')).findByRole('option', { name: 'Ветер' }); await user.selectOptions(screen.getByLabelText('Исполнитель назначения'), 'replacement-8');
    await user.click(screen.getByRole('button', { name: 'Заменить исполнителя: Ветер · Мастер погоды' }));
    expect(await screen.findByText('Замена исполнителя сейчас недоступна. Сохраните текущее назначение и обратитесь к администратору.')).toBeInTheDocument();
    expect(fetch.mock.calls.filter(([, o]) => o.method === 'POST')).toHaveLength(1);
  });
  it('refreshes completed execution from the server and removes the task from group selection', async () => {
    const user = userEvent.setup(); let completed = false;
    mockApi((path, method, body) => {
      if (path.endsWith('/execution') && method === 'POST') { completed = true; return Response.json({ request: body }); }
      if (path.includes('/tasks/page')) return Response.json({ items: [{ ...task, status: completed ? 'COMPLETED' : 'READY' }], hasMore: false });
      if (path.endsWith('/task-creation-options')) return Response.json({ categories: ['POLLEN', 'WEATHER'] });
    if (path.endsWith('/required-work')) return Response.json([{ taskId: task.id, category: 'WEATHER', complete: completed }]);
    });
    renderPage({ roles: ['TALENT_COORDINATOR', 'FAIRY_PARTICIPANT'] });
    await screen.findByText('Погода'); await user.click(within(row()).getByRole('checkbox'));
    await user.click(screen.getByRole('button', { name: 'Выполнение Погода' }));
    await user.selectOptions(screen.getByLabelText('Событие выполнения'), 'COMPLETE');
    await user.type(screen.getByLabelText('Результат выполнения'), 'Работа завершена');
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText('Погода: задача выполнена')).toBeInTheDocument();
    expect(within(row()).getByRole('checkbox')).not.toBeChecked();
    expect(within(row()).getByRole('checkbox')).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Изменить Погода' })).not.toBeInTheDocument();
  });
  it('does not require a narrative to complete a task when the server accepts completion', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path, method, body) => path.endsWith('/execution') && method === 'POST' ? Response.json({ request: body }) : undefined);
    renderPage(participant); await user.click(await screen.findByRole('button', { name: 'Выполнение Погода' }));
    await user.selectOptions(screen.getByLabelText('Событие выполнения'), 'COMPLETE');
    expect(screen.getByLabelText('Результат выполнения')).not.toBeRequired();
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText('Выполнение сохранено')).toBeInTheDocument();
    expect(JSON.parse(fetch.mock.calls.find(([, o]) => o.method === 'POST')[1].body)).toMatchObject({ kind: 'COMPLETE', result: '' });
  });
  it('keeps task state unchanged when execution policy or assignment ownership is denied', async () => {
    const user = userEvent.setup(); const fetch = mockApi(path => path.endsWith('/confirm') || path.endsWith('/execution') ? Response.json({ message: 'Личное подтверждённое назначение обязательно' }, { status: 403 }) : undefined);
    renderPage(participant); await user.click(await screen.findByRole('button', { name: /Подтвердить моё участие/ }));
    expect(await screen.findByText('Личное подтверждённое назначение обязательно')).toBeInTheDocument();
    expect(within(row()).getByText(/Предложено/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Выполнение Погода' }));
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText('Личное подтверждённое назначение обязательно')).toBeInTheDocument();
    expect(within(row()).getByText('Готово')).toBeInTheDocument();
    expect(fetch.mock.calls.filter(([, o]) => o.method === 'POST')).toHaveLength(2);
  });
  it('does not request tasks or open registration for pollen-only users', () => {
    const fetch = vi.spyOn(globalThis, 'fetch'); renderPage({ roles: ['POLLEN_GUARDIAN'] }, '?editor=participant');
    expect(fetch).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Учётная запись участника')).not.toBeInTheDocument();
  });
  it('opens the requested task editor above the results with focus while assignments load', async () => {
    mockApi(path => path.endsWith('/assignments') ? new Promise(() => {}) : undefined);
    renderPage(egor, '?editor=task');
    const title = await screen.findByLabelText('Название задачи');
    expect(title).toHaveFocus();
    expect(title.compareDocumentPosition(screen.getByRole('table')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Добавить участника' })).toBeEnabled();
  });
  it('selects an eligible account, saves with CSRF and rereads the account list and directory', async () => {
    const user = userEvent.setup(); let saved = false;
    setCsrfToken('test-token');
    const fetch = mockApi((path, method, body) => {
      if (path === '/work-participants' && method === 'POST') { saved = true; return Response.json(body.participant); }
      if (saved && path.startsWith('/work-participants/registration/eligible-accounts?')) return Response.json({ items: [], hasMore: false });
      if (saved && path.startsWith('/work-participants?')) return Response.json([fairy, { ...fairy, id: 'new-id', displayName: account.displayName }]);
    });
    renderPage(egor, '?editor=participant');
    const select = await screen.findByLabelText('Учётная запись участника');
    expect(select).toHaveFocus();
    expect(screen.queryByRole('textbox', { name: /ID/ })).not.toBeInTheDocument();
    await user.selectOptions(select, account.id);
    expect(screen.getByLabelText('Имя участника')).toHaveValue(account.displayName);
    await user.selectOptions(screen.getByLabelText('Добавить талант'), 'WIND');
    await user.selectOptions(screen.getByLabelText('Добавить талант'), 'WATER');
    await fillPeriod(user, 'Доступность участника');
    await user.click(screen.getByRole('button', { name: 'Сохранить участника' }));
    expect(await screen.findByText('Участник добавлен')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Открыть данные участника' })).toHaveAttribute('href', expect.stringMatching(/^\/participants\//));
    expect(await screen.findByRole('option', { name: account.displayName })).toBeInTheDocument();
    expect(await screen.findByText(/Нет свободных учётных записей/)).toBeInTheDocument();
    const request = fetch.mock.calls.find(([, options]) => options.method === 'POST')[1];
    expect(request.headers['X-XSRF-TOKEN']).toBe('test-token');
    expect(JSON.parse(request.body)).toEqual({ accountId: account.id, participant: { id: expect.stringMatching(/^[a-f0-9-]{36}$/), displayName: account.displayName, talents: ['WIND', 'WATER'], availability: [task.timeWindow] } });
    expect(fetch.mock.calls.filter(([url]) => String(url).includes('eligible-accounts?limit=50&offset=0'))).toHaveLength(2);
  });
  it.each([404, 405, 503])('keeps task actions usable when eligible accounts return %s', async status => {
    const user = userEvent.setup();
    const fetch = mockApi(path => path.includes('eligible-accounts') ? new Response(null, { status }) : undefined);
    renderPage(egor, '?editor=participant');
    expect(await screen.findByRole('alert')).toHaveTextContent(/Регистрация сейчас недоступна.*Обратитесь к администратору/);
    expect(screen.getByLabelText('Учётная запись участника')).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Сохранить участника' })).toBeDisabled();
    expect(screen.queryByText('Участник добавлен')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Закрыть данные участника' }));
    await user.click(screen.getByRole('button', { name: 'Новая задача' }));
    expect(await screen.findByLabelText('Название задачи')).toBeVisible();
    expect(fetch.mock.calls.filter(([, options]) => options.method === 'POST')).toHaveLength(0);
  });
  it('pages account options and explains a fail-closed registration without discarding entered facts', async () => {
    const user = userEvent.setup();
    const fetch = mockApi((path, method) => {
      if (path.endsWith('eligible-accounts?limit=50&offset=0')) return Response.json({ items: [], hasMore: true });
      if (path.endsWith('eligible-accounts?limit=50&offset=50')) return Response.json({ items: [account], hasMore: false });
      if (path === '/work-participants' && method === 'POST') return Response.json({ code: 'WORK_POLICY_UNAVAILABLE', policy: 'participant-provision', message: 'policy unavailable' }, { status: 503 });
    });
    renderPage(egor, '?editor=participant');
    await user.click(await screen.findByRole('button', { name: 'Следующие записи' }));
    await screen.findByRole('option', { name: account.displayName });
    await user.selectOptions(screen.getByLabelText('Учётная запись участника'), account.id);
    await user.selectOptions(screen.getByLabelText('Добавить талант'), 'WIND');
    await fillPeriod(user, 'Доступность участника');
    await user.click(screen.getByRole('button', { name: 'Сохранить участника' }));
    expect(await screen.findByText(/Регистрация сейчас недоступна/)).toBeInTheDocument();
    expect(screen.queryByText(/policy unavailable/)).not.toBeInTheDocument();
    expect(screen.getByRole('list', { name: 'Таланты участника' })).toHaveTextContent('Ветер');
    expect(fetch.mock.calls.filter(([, options]) => options.method === 'POST')).toHaveLength(1);
  });
  it('places account conflicts beside the selector and refreshes eligibility without losing the form', async () => {
    const user = userEvent.setup(); let conflict = false;
    mockApi((path, method) => {
      if (method === 'POST') { conflict = true; return Response.json({ code: 'PARTICIPANT_ACCOUNT_ALREADY_LINKED' }, { status: 409 }); }
      if (conflict && path.includes('eligible-accounts')) return Response.json({ items: [{ ...account, id: 'other', displayName: 'Другая фея' }], hasMore: false });
    });
    renderPage(egor);
    await user.click(screen.getByRole('button', { name: 'Добавить участника' }));
    await user.selectOptions(await screen.findByLabelText('Учётная запись участника'), account.id);
    await user.selectOptions(screen.getByLabelText('Добавить талант'), 'WIND');
    await fillPeriod(user, 'Доступность участника');
    await user.click(screen.getByRole('button', { name: 'Сохранить участника' }));
    const select = screen.getByLabelText('Учётная запись участника');
    expect(select).toHaveAccessibleDescription(/уже связана/);
    expect(select).toHaveValue('');
    expect(await screen.findByRole('option', { name: 'Другая фея' })).toBeInTheDocument();
    expect(screen.getByRole('list', { name: 'Таланты участника' })).toHaveTextContent('Ветер');
  });
});
