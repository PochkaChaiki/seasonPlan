import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import IncidentsPage from './IncidentsPage.jsx';

const planId = 'c61e1f06-c66b-48ce-8fa4-d53a8eaa4836';
const actor = { userId: '4ee38e6c-25bd-4eb6-a3d0-7665df49f291', roles: ['MAGIC_ANOMALY_CONTROLLER'] };
const incident = { id: '810a9be3-874f-442f-901a-7acb42807360', seasonPlanId: planId, type: 'CLIMATE', severity: 'CRITICAL', status: 'OPEN', cause: 'Заморозки', consequences: 'Повреждение бутонов', openedBy: actor.userId, openedAt: '2027-03-01T12:00:00Z' };
const correction = { id: '5c728992-5e1e-4e27-a8c0-187f77ae03e4', seasonPlanId: planId, incidentId: incident.id, deduplicationKey: 'response:correct-1', description: 'Укрыть бутоны', owner: actor.userId, deadline: '2027-03-02T12:00:00Z', status: 'OPEN', cancellationReason: null };
const change = { command: { operationId: '774bc25a-8714-43c6-ab94-7c0929f375c4', planId, kind: 'REGISTER', type: 'CLIMATE', cause: incident.cause, consequences: incident.consequences }, actorId: actor.userId, recordedAt: '2027-03-01T12:00:00Z', policyVersion: 'educational-response-v1', incident, correction: null };
let requests;
let incidents;
let corrections;
let critical;
let postError;
function show(currentActor = actor) {
  return render(<MemoryRouter><IncidentsPage id={planId} currentActor={currentActor} /></MemoryRouter>);
}
function posts() { return requests.filter(r => r.options.method === 'POST'); }

describe('IncidentsPage', () => {
  beforeEach(() => {
    sessionStorage.clear(); vi.restoreAllMocks(); requests = []; incidents = [incident]; corrections = [correction]; critical = true; postError = null;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
      requests.push({ url, options });
      if (options.method === 'POST') return postError ? Response.json(postError, { status: 503 }) : Response.json(change);
      if (url.endsWith('/corrections')) return Response.json(corrections);
      if (url.includes('/response-history/page')) return Response.json({ items: [change], hasMore: true });
      if (url.includes('/incidents/page')) {
        const params = new URL(url, 'https://test.local').searchParams;
        return Response.json({ items: params.get('limit') === '1' ? (critical && params.get('status') === 'OPEN' ? [incident] : []) : incidents, hasMore: params.get('limit') !== '1' });
      }
      throw new Error(`Unexpected ${url}`);
    });
  });
  afterEach(() => cleanup());

  it('browses persisted incidents, corrections and evidence; critical condition is not a lifecycle transition', async () => {
    show();
    expect(await screen.findByText('Критическое операционное условие активно')).toBeInTheDocument();
    expect(screen.getAllByText('Заморозки').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Укрыть бутоны').length).toBeGreaterThan(0);
    expect(screen.getByText('educational-response-v1')).toBeInTheDocument();
    expect(screen.getByText(/Статус сезона не изменяется/)).toBeInTheDocument();
    expect(requests.some(r => r.url.includes('status=IN_PROGRESS'))).toBe(true);
    expect(requests.every(r => !r.url.includes('/dashboard'))).toBe(true);
  });

  it('registers via REGISTER with session authority and UUID, not a user-selected severity', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('educational-response-v1');
    const form = screen.getByRole('form', { name: 'Регистрация инцидента' });
    await user.selectOptions(within(form).getByLabelText('Тип'), 'SECURITY');
    await user.type(within(form).getByLabelText('Причина'), 'Нарушена защита');
    await user.type(within(form).getByLabelText('Последствия'), 'Доступ к участку закрыт');
    await user.click(within(form).getByRole('button', { name: 'Зарегистрировать' }));
    await waitFor(() => expect(posts()).toHaveLength(1));
    expect(JSON.parse(posts()[0].options.body)).toMatchObject({ planId, kind: 'REGISTER', type: 'SECURITY', cause: 'Нарушена защита', consequences: 'Доступ к участку закрыт' });
    const body = JSON.parse(posts()[0].options.body);
    expect(body.operationId).toMatch(/^[a-f0-9-]{36}$/);
    expect(body).not.toHaveProperty('severity');
    expect(body).not.toHaveProperty('actorId');
  });

  it('supports legal correction progress with a reason and immutable stored history', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('educational-response-v1');
    const form = screen.getByRole('form', { name: 'Изменение коррекции' });
    expect(within(form).queryByRole('option', { name: 'DONE' })).not.toBeInTheDocument();
    await user.type(within(form).getByLabelText('Основание перехода'), 'Бригада приступила');
    await user.click(within(form).getByRole('button', { name: 'Изменить коррекцию' }));
    await waitFor(() => expect(posts()).toHaveLength(1));
    expect(JSON.parse(posts()[0].options.body)).toMatchObject({ kind: 'PROGRESS', actionId: correction.id, progress: 'IN_PROGRESS', reason: 'Бригада приступила' });
  });

  it('creates a linked correction with owner and deadline, without a fabricated actor', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('educational-response-v1');
    const form = screen.getByRole('form', { name: 'Новая коррекция' });
    await user.selectOptions(within(form).getByLabelText('Связанный инцидент'), incident.id);
    await user.type(within(form).getByLabelText('Описание коррекции'), 'Проверить укрытие');
    await user.type(within(form).getByLabelText('Ответственный (идентификатор)'), actor.userId);
    await user.type(within(form).getByLabelText('Срок'), '2027-03-03T10:00');
    await user.click(within(form).getByRole('button', { name: 'Создать коррекцию' }));
    await waitFor(() => expect(posts()).toHaveLength(1));
    expect(JSON.parse(posts()[0].options.body)).toMatchObject({ kind: 'CREATE_CORRECTION', incidentId: incident.id, description: 'Проверить укрытие', owner: actor.userId, deadline: new Date('2027-03-03T10:00').toISOString() });
  });

  it('does not resolve an incident with unfinished linked corrections', async () => {
    show(); await screen.findByText('educational-response-v1');
    expect(screen.getByRole('button', { name: 'Устранить инцидент' })).toBeDisabled();
    expect(screen.getByText(/Связанные коррекции не завершены/)).toBeInTheDocument();
  });

  it.each([['OPEN', 'RESOLVE', 'Устранить инцидент'], ['RESOLVED', 'REOPEN', 'Открыть повторно']])('sends %s incident command with mandatory reason', async (status, kind, button) => {
    incidents = [{ ...incident, status }]; corrections = [{ ...correction, status: 'DONE' }];
    const user = userEvent.setup(); show(); await screen.findByText('educational-response-v1');
    const form = screen.getByRole('form', { name: 'Обработка инцидента' });
    await user.click(within(form).getByRole('button', { name: button }));
    expect(posts()).toHaveLength(0);
    await user.type(within(form).getByLabelText('Основание обработки'), 'Проверка завершена');
    await user.click(within(form).getByRole('button', { name: button }));
    await waitFor(() => expect(posts()).toHaveLength(1));
    expect(JSON.parse(posts()[0].options.body)).toMatchObject({ kind, incidentId: incident.id, reason: 'Проверка завершена' });
  });

  it('permits severity override only for chief, with CLASSIFY and reason', async () => {
    const user = userEvent.setup(); const page = show(); await screen.findByText('educational-response-v1');
    expect(screen.queryByRole('form', { name: 'Изменение тяжести' })).not.toBeInTheDocument();
    page.unmount(); show({ ...actor, roles: ['CHIEF_GUARDIAN'] }); await screen.findByText('educational-response-v1');
    const form = screen.getByRole('form', { name: 'Изменение тяжести' });
    await user.selectOptions(within(form).getByLabelText('Новая тяжесть'), 'HIGH');
    await user.type(within(form).getByLabelText('Причина изменения тяжести'), 'Угроза локализована');
    await user.click(within(form).getByRole('button', { name: 'Изменить тяжесть' }));
    await waitFor(() => expect(posts()).toHaveLength(1));
    expect(JSON.parse(posts()[0].options.body)).toMatchObject({ kind: 'CLASSIFY', incidentId: incident.id, severity: 'HIGH', reason: 'Угроза локализована' });
  });

  it('uses bounded incident/history filters and does not infer a clear condition from the filtered page', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('educational-response-v1');
    await user.selectOptions(screen.getByLabelText('Тяжесть фильтра'), 'LOW');
    await user.click(screen.getByRole('button', { name: 'Применить фильтр инцидентов' }));
    await waitFor(() => expect(requests.some(r => r.url.includes('severity=LOW'))).toBe(true));
    expect(screen.getByText('Критическое операционное условие активно')).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Инцидент в истории'), incident.id);
    await waitFor(() => expect(requests.some(r => r.url.includes(`/response-history/page?incidentId=${incident.id}`))).toBe(true));
    await user.click(screen.getByRole('button', { name: 'Следующая страница истории' }));
    await waitFor(() => expect(requests.some(r => r.url.includes('/response-history/page?') && r.url.includes('offset=20'))).toBe(true));
  });

  it('surfaces response policy 503 and retries the same UUID after remount', async () => {
    corrections = []; postError = { code: 'RESPONSE_POLICY_UNAVAILABLE' };
    const user = userEvent.setup(); const page = show(); await screen.findByText('educational-response-v1');
    await user.type(screen.getByLabelText('Основание обработки'), 'Угроза устранена');
    await user.click(screen.getByRole('button', { name: 'Устранить инцидент' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/Политика обработки инцидентов недоступна/);
    const original = JSON.parse(posts()[0].options.body);
    page.unmount(); show();
    await user.click(await screen.findByRole('button', { name: 'Повторить незавершённый запрос' }));
    await waitFor(() => expect(posts()).toHaveLength(2));
    expect(JSON.parse(posts()[1].options.body)).toEqual(original);
  });

  it('hides mutations from absent session and terminal correction transitions', async () => {
    corrections = [{ ...correction, status: 'DONE' }]; show(null);
    await screen.findByText('educational-response-v1');
    expect(screen.queryByRole('button', { name: 'Зарегистрировать' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Изменить коррекцию' })).not.toBeInTheDocument();
  });

  it('does not expose a saved mutation retry after the session loses its command role', async () => {
    corrections = []; postError = { code: 'RESPONSE_POLICY_UNAVAILABLE' };
    const user = userEvent.setup(); const page = show(); await screen.findByText('educational-response-v1');
    await user.type(screen.getByLabelText('Основание обработки'), 'Угроза устранена');
    await user.click(screen.getByRole('button', { name: 'Устранить инцидент' }));
    await screen.findByRole('alert'); page.unmount();
    show({ ...actor, roles: ['FAIRY_PLANNER'] });
    await screen.findByText('educational-response-v1');
    expect(screen.queryByRole('button', { name: 'Повторить незавершённый запрос' })).not.toBeInTheDocument();
  });

  it('does not offer terminal correction transitions to an authorized chief', async () => {
    corrections = [{ ...correction, status: 'DONE' }];
    show({ ...actor, roles: ['CHIEF_GUARDIAN'] }); await screen.findByText('educational-response-v1');
    expect(screen.queryByRole('form', { name: 'Изменение коррекции' })).not.toBeInTheDocument();
  });

  it('offers DONE only after the stored correction is IN_PROGRESS', async () => {
    corrections = [{ ...correction, status: 'IN_PROGRESS' }];
    show(); await screen.findByText('educational-response-v1');
    const form = screen.getByRole('form', { name: 'Изменение коррекции' });
    expect(within(form).getAllByRole('option').map(option => option.value)).toEqual([correction.id, 'OPEN', 'DONE', 'CANCELLED']);
  });

  it('shows definitive backend validation errors and unlocks the rejected command', async () => {
    corrections = [];
    const original = fetch.getMockImplementation();
    fetch.mockImplementation((url, options) => options.method === 'POST' ? Promise.resolve(Response.json({ errors: { reason: ['reason rejected by policy'] } }, { status: 400 })) : original(url, options));
    const user = userEvent.setup(); show(); await screen.findByText('educational-response-v1');
    await user.type(screen.getByLabelText('Основание обработки'), 'Угроза устранена');
    await user.click(screen.getByRole('button', { name: 'Устранить инцидент' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('reason rejected by policy');
    expect(screen.queryByRole('button', { name: 'Повторить незавершённый запрос' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Устранить инцидент' })).toBeEnabled();
    expect(screen.queryByText(/Запрос сохранён/)).not.toBeInTheDocument();
  });

  it('does not label the critical condition clear when its read fails', async () => {
    const original = fetch.getMockImplementation();
    fetch.mockImplementation((url, options) => url.includes('limit=1&') ? Promise.resolve(Response.json({ message: 'denied' }, { status: 403 })) : original(url, options));
    show();
    expect(await screen.findByText('Критическое операционное условие: нет данных')).toBeInTheDocument();
    expect(screen.queryByText('Критическое операционное условие отсутствует')).not.toBeInTheDocument();
  });
});
