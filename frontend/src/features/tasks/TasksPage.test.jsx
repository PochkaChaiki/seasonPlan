import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import TasksPage from './TasksPage.jsx';

const coordinator = { id: 'account-1', roles: ['TALENT_COORDINATOR'] };
const participant = { id: 'account-2', roles: ['FAIRY_PARTICIPANT'] };
const task = { id: 'task-1', seasonPlanId: 'plan-1', title: 'Погода', description: 'Проверить ветер', category: 'WEATHER', requiredTalent: 'WIND', status: 'READY', timeWindow: { start: '2027-03-02T09:00:00', end: '2027-03-02T12:00:00' } };
const assignment = { id: 'assignment-1', magicTaskId: 'task-1', fairyId: 'participant-7', role: 'WEATHER_WEAVER', talent: 'WIND', status: 'PROPOSED' };
const fairy = { id: 'participant-7', displayName: 'Ветер', talents: ['WIND'], availability: [task.timeWindow] };
function renderPage(actor = coordinator) {
  return render(<MemoryRouter initialEntries={['/season-plans/plan-1/tasks']}><Routes><Route path="/season-plans/:id/tasks" element={<TasksPage currentActor={actor} />} /></Routes></MemoryRouter>);
}
function mockApi(handler = () => undefined) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
    const path = String(url).replace('/api', '');
    const body = options?.body ? JSON.parse(options.body) : undefined;
    const response = handler(path, options?.method, body);
    if (response !== undefined) return response;
    if (path.includes('/tasks/page')) return Response.json({ items: [task], hasMore: false });
    if (path.endsWith('/required-work')) return Response.json([{ taskId: task.id, category: 'WEATHER', complete: false }]);
    if (path.endsWith('/assignments') && options?.method === 'GET') return Response.json([assignment]);
    if (path.startsWith('/work-participants?')) return Response.json([fairy]);
    if (path === '/tasks/task-1') return Response.json(task);
    if (path === '/season-plans/plan-1') return Response.json({ id: 'plan-1', status: 'APPROVED' });
    throw new Error(`Unexpected request ${path} ${options?.method}`);
  });
}
function row() { return screen.getByRole('row', { name: /Погода/ }); }
afterEach(() => { cleanup(); vi.restoreAllMocks(); });
describe('TasksPage', () => {
  it('loads bounded server tasks and assignments without requiring PLAN read access', async () => {
    const fetch = mockApi(); renderPage(participant);
    expect(await screen.findByText('Погода')).toBeInTheDocument();
    expect(await screen.findByText(/participant-7/)).toBeInTheDocument();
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
    await user.type(screen.getByLabelText('Фильтр исполнителя'), 'participant-7');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    await waitFor(() => expect(fetch.mock.calls.some(([url]) => String(url).includes('status=BLOCKED&talent=WIND&assignee=participant-7'))).toBe(true));
    expect(within(row()).getByRole('checkbox')).not.toBeChecked();
    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    await waitFor(() => expect(fetch.mock.calls.some(([url]) => String(url).includes('offset=20'))).toBe(true));
    expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled();
  });
  it('loads the selected task into the editor and sends category and the four supported statuses', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path, method, body) => method === 'PATCH' ? Response.json({ ...task, ...body }) : undefined);
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Изменить Погода' }));
    expect(screen.getByLabelText('Название задачи')).toHaveValue(task.title);
    expect(screen.getByLabelText('Категория задачи')).toHaveValue('WEATHER');
    expect(Array.from(screen.getByLabelText('Статус задачи').options).map(o => o.value)).toEqual(['TODO', 'READY', 'BLOCKED', 'COMPLETED']);
    await user.clear(screen.getByLabelText('Категория задачи')); await user.type(screen.getByLabelText('Категория задачи'), 'POLLEN');
    await user.click(screen.getByRole('button', { name: 'Сохранить задачу' }));
    await waitFor(() => expect(fetch.mock.calls.some(([url, o]) => String(url).endsWith('/tasks/task-1') && o.method === 'PATCH' && JSON.parse(o.body).category === 'POLLEN')).toBe(true));
  });
  it.each(['RITUAL_READY', 'ACTIVE'])('does not offer task creation for a %s plan but keeps task editing', async status => {
    const fetch = mockApi(path => path === '/season-plans/plan-1' ? Response.json({ id: 'plan-1', status }) : undefined);
    renderPage();
    expect(await screen.findByText(`Создание задач доступно только для плана APPROVED. Текущий статус: ${status}.`)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Создать задачу' })).not.toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Изменить Погода' })).toBeEnabled();
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith('/season-plans/plan-1'))).toBe(true);
  });
  it('keeps task reads available but does not permit creation when plan status cannot be read', async () => {
    mockApi(path => path === '/season-plans/plan-1' ? Response.json({ message: 'PLAN denied' }, { status: 403 }) : undefined);
    renderPage();
    expect(await screen.findByText('PLAN denied')).toBeInTheDocument();
    expect(await screen.findByText('Погода')).toBeInTheDocument();
    expect(await screen.findByText(/participant-7/)).toBeInTheDocument();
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
  it('creates a task from entered values rather than sample data', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path, method, body) => path.endsWith('/tasks') && method === 'POST' ? Response.json({ ...task, id: 'new-task', ...body }) : undefined);
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Новая задача' }));
    expect(Array.from(screen.getByLabelText('Статус задачи').options).map(option => option.value)).toEqual(['TODO', 'READY', 'BLOCKED']);
    await user.type(screen.getByLabelText('Название задачи'), 'Северный ветер');
    await user.type(screen.getByLabelText('Описание задачи'), 'Подготовить поток');
    await user.type(screen.getByLabelText('Категория задачи'), 'WEATHER');
    await user.type(screen.getByLabelText('Требуемый талант'), 'WIND');
    await user.type(screen.getByLabelText('Начало задачи'), task.timeWindow.start);
    await user.type(screen.getByLabelText('Окончание задачи'), task.timeWindow.end);
    await user.click(screen.getByRole('button', { name: 'Создать задачу' }));
    await waitFor(() => expect(fetch.mock.calls.some(([, o]) => o.method === 'POST' && JSON.parse(o.body).title === 'Северный ветер')).toBe(true));
    const body = JSON.parse(fetch.mock.calls.find(([url, o]) => String(url).endsWith('/tasks') && o.method === 'POST')[1].body);
    expect(body).toEqual({ title: 'Северный ветер', description: 'Подготовить поток', category: 'WEATHER', requiredTalent: 'WIND', status: 'TODO', timeWindow: task.timeWindow });
  });
  it('sends one atomic group command and keeps the prior task states on rejection', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path) => path.endsWith('/tasks/status') ? Response.json({ message: 'Группа отклонена', errors: { task: ['Групповой переход запрещён'] } }, { status: 400 }) : path.includes('/tasks/page') ? Response.json({ items: [task, { ...task, id: 'task-2', title: 'Ресурс' }], hasMore: false }) : undefined);
    renderPage(); await screen.findByText('Погода'); await user.click(within(row()).getByRole('checkbox'));
    await user.click(screen.getByRole('checkbox', { name: 'Выбрать Ресурс' }));
    await user.selectOptions(screen.getByLabelText('Групповой статус'), 'COMPLETED');
    await user.click(screen.getByRole('button', { name: 'Изменить статусы выбранных' }));
    expect(await screen.findByText('Групповой переход запрещён')).toBeInTheDocument();
    expect(within(row()).getByText('READY')).toBeInTheDocument();
    const writes = fetch.mock.calls.filter(([, o]) => o.method !== 'GET');
    expect(writes).toHaveLength(1); expect(JSON.parse(writes[0][1].body)).toEqual({ taskIds: ['task-1', 'task-2'], status: 'COMPLETED' });
    expect(within(screen.getByRole('row', { name: /Ресурс/ })).getByText('READY')).toBeInTheDocument();
  });
  it('does not offer edits or selection for completed tasks', async () => {
    mockApi(path => path.includes('/tasks/page') ? Response.json({ items: [{ ...task, status: 'COMPLETED' }], hasMore: false }) : undefined); renderPage();
    await screen.findByText('Погода'); expect(screen.queryByRole('button', { name: 'Изменить Погода' })).not.toBeInTheDocument();
    expect(within(row()).getByRole('checkbox')).toBeDisabled();
  });
  it('uses the participant directory and actual availability to make an assignment', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path, method, body) => path.endsWith('/assignments') && method === 'POST' ? Response.json({ ...assignment, ...body }) : undefined);
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Назначения Погода' }));
    expect(await screen.findByText('Ветер')).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Исполнитель назначения'), 'participant-7');
    expect(screen.getByText('2027-03-02T09:00:00 — 2027-03-02T12:00:00', { selector: 'li' })).toBeInTheDocument();
    await user.type(screen.getByLabelText('Роль назначения'), 'WEATHER_WEAVER');
    await user.click(screen.getByRole('button', { name: 'Назначить исполнителя' }));
    await waitFor(() => expect(fetch.mock.calls.some(([, o]) => o.method === 'POST' && o.body.includes('WEATHER_WEAVER'))).toBe(true));
    expect(JSON.parse(fetch.mock.calls.find(([, o]) => o.method === 'POST')[1].body)).toEqual({ fairyId: 'participant-7', role: 'WEATHER_WEAVER', talent: 'WIND', status: 'PROPOSED' });
  });
  it('confirms participation using the task-scoped own-assignment endpoint', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path) => path.endsWith('/confirm') ? Response.json({ ...assignment, status: 'CONFIRMED', confirmedAt: '2027-03-01T10:00:00Z' }) : undefined);
    renderPage(participant); await user.click(await screen.findByRole('button', { name: /Подтвердить моё участие/ }));
    expect(await screen.findByText(/2027-03-01T10:00:00Z/)).toBeInTheDocument();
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
    await screen.findByText('Ветер'); await user.selectOptions(screen.getByLabelText('Исполнитель назначения'), 'replacement-8');
    await user.click(screen.getByRole('button', { name: 'Заменить assignment-1' }));
    expect(await screen.findByText('replacement policy unavailable')).toBeInTheDocument();
    expect(fetch.mock.calls.filter(([, o]) => o.method === 'POST')).toHaveLength(1);
  });
  it('refreshes completed execution from the server and removes the task from group selection', async () => {
    const user = userEvent.setup(); let completed = false;
    mockApi((path, method, body) => {
      if (path.endsWith('/execution') && method === 'POST') { completed = true; return Response.json({ request: body }); }
      if (path.includes('/tasks/page')) return Response.json({ items: [{ ...task, status: completed ? 'COMPLETED' : 'READY' }], hasMore: false });
      if (path.endsWith('/required-work')) return Response.json([{ taskId: task.id, category: 'WEATHER', complete: completed }]);
    });
    renderPage({ roles: ['TALENT_COORDINATOR', 'FAIRY_PARTICIPANT'] });
    await screen.findByText('Погода'); await user.click(within(row()).getByRole('checkbox'));
    await user.click(screen.getByRole('button', { name: 'Выполнение Погода' }));
    await user.selectOptions(screen.getByLabelText('Событие выполнения'), 'COMPLETE');
    await user.type(screen.getByLabelText('Результат выполнения'), 'Работа завершена');
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText('WEATHER: task-1 — выполнена')).toBeInTheDocument();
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
    expect(within(row()).getByText(/PROPOSED/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Выполнение Погода' }));
    await user.click(screen.getByRole('button', { name: 'Записать выполнение' }));
    expect(await screen.findByText('Личное подтверждённое назначение обязательно')).toBeInTheDocument();
    expect(within(row()).getByText('READY')).toBeInTheDocument();
    expect(fetch.mock.calls.filter(([, o]) => o.method === 'POST')).toHaveLength(2);
  });
  it('does not request tasks for pollen-only users', () => {
    const fetch = vi.spyOn(globalThis, 'fetch'); renderPage({ roles: ['POLLEN_GUARDIAN'] });
    expect(fetch).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: 'Новая задача' })).not.toBeInTheDocument();
  });
  it('submits provisioned facts and account link, displaying a fail-closed policy reason', async () => {
    const user = userEvent.setup(); const fetch = mockApi((path, method) => path === '/work-participants' && method === 'POST' ? Response.json({ message: 'participant-provision policy unavailable' }, { status: 503 }) : undefined);
    renderPage(); await user.click(await screen.findByRole('button', { name: 'Добавить участника' }));
    await user.type(screen.getByLabelText('ID участника'), 'new-fairy'); await user.type(screen.getByLabelText('Имя участника'), 'Новый участник');
    await user.type(screen.getByLabelText('Таланты участника'), 'WIND, WATER'); await user.type(screen.getByLabelText('ID учётной записи'), '11111111-1111-4111-8111-111111111111');
    await user.type(screen.getByLabelText('Доступен с'), task.timeWindow.start); await user.type(screen.getByLabelText('Доступен до'), task.timeWindow.end);
    await user.click(screen.getByRole('button', { name: 'Сохранить участника' }));
    expect(await screen.findByText('participant-provision policy unavailable')).toBeInTheDocument();
    const body = JSON.parse(fetch.mock.calls.find(([, o]) => o.method === 'POST')[1].body);
    expect(body).toEqual({ accountId: '11111111-1111-4111-8111-111111111111', participant: { id: 'new-fairy', displayName: 'Новый участник', talents: ['WIND', 'WATER'], availability: [task.timeWindow] } });
  });
});
