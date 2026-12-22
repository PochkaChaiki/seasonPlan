import '@testing-library/jest-dom/vitest';
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ClimateMetricsPage from './ClimateMetricsPage.jsx';

const planId = 'c61e1f06-c66b-48ce-8fa4-d53a8eaa4836';
const actor = { userId: '4ee38e6c-25bd-4eb6-a3d0-7665df49f291', roles: ['CLIMATE_BALANCER'] };
const item = {
  metric: { id: '1c541e5d-4c02-4be6-bbee-34a2cb89ade0', seasonPlanId: planId, definition: 'TEMPERATURE', unit: 'CELSIUS', value: 18.5, target: 16, tolerance: 2, source: 'sensor-north', sourceEventId: 'reading-42', observedAt: '2027-03-01T12:00:00Z' },
  assessment: { score: 1.25, deviating: true, critical: false },
  evidence: { metricId: '1c541e5d-4c02-4be6-bbee-34a2cb89ade0', observation: { territory: 'Лес', source: 'sensor-north', eventId: 'reading-42', sourceVersion: 'sensor-v2', metric: 'temperature', unit: 'CELSIUS', value: 18.5, observedAt: '2027-03-01T12:00:00Z' }, actorId: actor.userId, receivedAt: '2027-03-01T12:01:00Z', targetRevision: 7, ruleVersion: 'climate-v1', policyVersion: 'educational-metric-assessment-v1' }
};
let requests;
function setupFetch() {
  requests = [];
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, options) => {
    requests.push({ url, options });
    if (url.endsWith('/reference/metrics')) return Response.json([{ key: 'temperature', unit: 'CELSIUS' }, { key: 'humidity', unit: 'PERCENT' }, { key: 'pollen_density', unit: 'G_PER_M3' }, { key: 'migration_index', unit: 'INDEX' }]);
    if (url.includes('/measurements/page')) return Response.json({ items: [item, { ...item, metric: { ...item.metric, id: '7c147ec1-2641-42eb-b143-27e4496c03a7' }, assessment: null, evidence: null }], hasMore: true });
    if (options.method === 'POST') {
      const fact = { metric: { ...item.metric, deviationScore: item.assessment.score, classification: { deviating: true, critical: false } }, evidence: item.evidence };
      return Response.json(url.endsWith('/measurement-imports') ? [fact] : fact);
    }
    throw new Error(`Unexpected ${url}`);
  });
}
function show(currentActor = actor, id = planId) {
  return render(<MemoryRouter initialEntries={[`/season-plans/${id}/metrics`]}><Routes><Route path="/season-plans/:id/metrics" element={<ClimateMetricsPage currentActor={currentActor} />} /></Routes></MemoryRouter>);
}
async function fillManual(user) {
  await user.click(screen.getByRole('button', { name: 'Записать наблюдение' }));
  await user.type(screen.getByLabelText('Территория наблюдения'), 'Лес');
  await user.type(screen.getByLabelText('Источник наблюдения'), 'manual-climate');
  await user.type(screen.getByLabelText('Версия источника'), 'manual-v1');
  await user.type(screen.getByLabelText('Значение'), '18.5');
  const date = within(screen.getByRole('group', { name: 'Время наблюдения' }));
  await user.type(date.getByLabelText('Дата'), '01.03.2027');
  await user.type(date.getByLabelText('Время'), '12:00');
}

describe('ClimateMetricsPage', () => {
  beforeEach(() => { sessionStorage.clear(); vi.restoreAllMocks(); setupFetch(); });
  afterEach(() => { cleanup(); vi.useRealTimers(); });

  it('opens and closes a focused observation editor', async () => {
    const user = userEvent.setup(); const { container } = show();
    const launch = screen.getByRole('button', { name: 'Записать наблюдение' });
    expect(container.querySelector('.page-shell .site-header h1')).toBeInTheDocument();
    expect(screen.queryByRole('form', { name: 'Ручное наблюдение' })).not.toBeInTheDocument();
    await user.click(launch);
    expect(screen.getByLabelText('Территория наблюдения')).toHaveFocus();
    expect(screen.getByRole('button', { name: 'Календарь: Время наблюдения' })).toBeVisible();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('form', { name: 'Ручное наблюдение' })).not.toBeInTheDocument();
    expect(launch).toHaveFocus();
  });

  it.each([401, 403])('removes previously loaded measurements on a %s refresh', async status => {
    const user = userEvent.setup(); show(); await screen.findByText('1.25');
    const original = fetch.getMockImplementation();
    fetch.mockImplementation((url, options) => url.includes('/measurements/page')
      ? Promise.resolve(Response.json({}, { status })) : original(url, options));
    await user.click(screen.getByRole('button', { name: 'Обновить метрики' }));
    expect(await screen.findByRole('alert')).toBeVisible();
    expect(screen.queryByText('1.25')).not.toBeInTheDocument();
    expect(screen.queryByText('sensor-north')).not.toBeInTheDocument();
  });

  it('displays stored assessment, target, tolerance and provenance without deriving missing facts', async () => {
    show();
    expect(await screen.findByText('1.25')).toBeInTheDocument();
    expect(screen.getAllByText('16')).toHaveLength(2);
    expect(screen.getAllByText('2')).toHaveLength(2);
    expect(screen.queryByText('climate-v1')).not.toBeInTheDocument();
    expect(screen.getByText('sensor-v2')).not.toBeVisible();
    await userEvent.click(screen.getAllByText('Данные наблюдения')[0]);
    expect(screen.getByText('sensor-v2')).toBeVisible();
    expect(screen.getAllByText('01.03.2027, 12:00 (UTC)')).toHaveLength(2);
    expect(screen.getByText('Оценка не сохранена')).toBeInTheDocument();
    expect(screen.getByText('Происхождение не сохранено')).toBeInTheDocument();
    expect(screen.getAllByText(/Температура/).length).toBeGreaterThan(0);
    expect(screen.queryByText(item.metric.id)).not.toBeInTheDocument();
  });

  it('filters persisted history and resets bounded pagination', async () => {
    const user = userEvent.setup(); show();
    await screen.findByText('1.25');
    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    await waitFor(() => expect(requests.some(r => r.url.includes('offset=20'))).toBe(true));
    await user.click(screen.getByText('Фильтры метрик', { selector: 'summary' }));
    await user.type(screen.getByLabelText('Территория фильтра'), 'Лес');
    await user.selectOptions(screen.getByLabelText('Метрика фильтра'), 'temperature');
    await user.click(screen.getByRole('button', { name: 'Применить фильтр' }));
    await waitFor(() => {
      const url = new URL(requests.filter(r => r.url.includes('/measurements/page')).at(-1).url, 'https://test.local');
      expect(url.searchParams.get('offset')).toBe('0');
      expect(url.searchParams.get('metric')).toBe('temperature');
      expect(url.searchParams.get('territory')).toBe('Лес');
    });
  });

  it('rejects reversed date intervals before requesting history', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('1.25');
    const count = requests.length;
    await user.click(screen.getByText('Фильтры метрик', { selector: 'summary' }));
    const period = within(screen.getByRole('group', { name: 'Период (местное время)' }));
    const start = within(period.getByRole('group', { name: 'Начало' }));
    const end = within(period.getByRole('group', { name: 'Конец' }));
    await user.type(start.getByLabelText('Дата'), '02.03.2027');
    await user.type(start.getByLabelText('Время'), '12:00');
    await user.type(end.getByLabelText('Дата'), '01.03.2027');
    await user.type(end.getByLabelText('Время'), '12:00');
    await user.click(screen.getByRole('button', { name: 'Применить фильтр' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Начало периода должно быть раньше конца');
    expect(requests).toHaveLength(count);
  });

  it.each(['503', 'network'])('keeps the manual UUID and body for retry after %s and remount', async (failure) => {
    const user = userEvent.setup();
    const fetchMock = globalThis.fetch;
    const original = fetchMock.getMockImplementation();
    const posts = [];
    fetchMock.mockImplementation((url, options) => {
      if (options.method === 'POST') {
        posts.push(JSON.parse(options.body));
        return failure === 'network' ? Promise.reject(new TypeError('connection lost'))
          : Promise.resolve(Response.json({ code: 'METRIC_POLICY_UNAVAILABLE' }, { status: 503 }));
      }
      return original(url, options);
    });
    const page = show(); await screen.findByText('1.25'); await fillManual(user);
    await user.click(screen.getByRole('button', { name: 'Сохранить наблюдение' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(failure === '503' ? /Сервис временно недоступен/ : /Нет связи с сервером/);
    expect(posts[0]).toMatchObject({ metric: 'temperature', unit: 'CELSIUS', value: 18.5, source: 'manual-climate', observedAt: new Date('2027-03-01T12:00').toISOString() });
    expect(posts[0].eventId).toMatch(/^[a-f0-9-]{36}$/);
    page.unmount(); show();
    await user.click(await screen.findByRole('button', { name: 'Повторить незавершённый запрос' }));
    await waitFor(() => expect(posts).toHaveLength(2));
    expect(posts[1]).toEqual(posts[0]);
  });

  it('saves a manual observation and reloads stored history only after acknowledgement', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('1.25');
    const before = requests.filter(r => r.url.includes('/measurements/page')).length;
    await fillManual(user);
    await user.click(screen.getByRole('button', { name: 'Сохранить наблюдение' }));
    expect(await screen.findByText(/Запрос сохранён/)).toBeInTheDocument();
    await waitFor(() => expect(requests.filter(r => r.url.includes('/measurements/page')).length).toBe(before + 1));
    expect(screen.queryByRole('button', { name: 'Повторить незавершённый запрос' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Сохранить наблюдение' })).toBeEnabled();
  });

  it('imports source observations with their original event identities and rejects invalid JSON', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('1.25');
    await user.click(screen.getByRole('button', { name: 'Импорт наблюдений' }));
    await user.type(screen.getByLabelText('Наблюдения источника (JSON)'), 'not json');
    await user.click(screen.getByRole('button', { name: 'Импортировать' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/JSON/);
    await user.clear(screen.getByLabelText('Наблюдения источника (JSON)'));
    const observation = item.evidence.observation;
    await user.click(screen.getByLabelText('Наблюдения источника (JSON)'));
    await user.paste(JSON.stringify([observation]));
    await user.click(screen.getByRole('button', { name: 'Импортировать' }));
    await waitFor(() => expect(requests.some(r => r.url.endsWith('/measurement-imports'))).toBe(true));
    const request = requests.find(r => r.url.endsWith('/measurement-imports'));
    expect(JSON.parse(request.options.body)).toEqual({ observations: [observation] });
  });

  it('identifies the invalid field and record number without losing imported text', async () => {
    const user = userEvent.setup(); show(); await screen.findByText('1.25');
    await user.click(screen.getByRole('button', { name: 'Импорт наблюдений' }));
    const input = screen.getByLabelText('Наблюдения источника (JSON)');
    const observation = item.evidence.observation;
    const text = JSON.stringify([observation, { ...observation, eventId: 'other', value: 'не число' }]);
    await user.click(input); await user.paste(text);
    await user.click(screen.getByRole('button', { name: 'Импортировать' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Запись 2, значение: укажите число.');
    expect(input).toHaveValue(text);
    expect(requests.every(request => request.options.method === 'GET')).toBe(true);
  });

  it('refreshes the persisted view every minute, without importing or posting', async () => {
    vi.useFakeTimers();
    await act(async () => { show(); });
    const before = requests.filter(r => r.url.includes('/measurements/page')).length;
    await act(async () => { await vi.advanceTimersByTimeAsync(60_000); });
    expect(requests.filter(r => r.url.includes('/measurements/page')).length).toBe(before + 1);
    expect(requests.every(r => r.options.method === 'GET')).toBe(true);
  });

  it('does not expose metric mutations to a chief or an absent session', async () => {
    const page = show({ userId: actor.userId, roles: ['CHIEF_GUARDIAN'] });
    await screen.findByText('1.25');
    expect(screen.queryByRole('button', { name: 'Записать наблюдение' })).not.toBeInTheDocument();
    page.unmount(); show(null); await screen.findByText('1.25');
    expect(screen.queryByRole('button', { name: 'Импорт наблюдений' })).not.toBeInTheDocument();
  });

  it('rejects malformed route UUIDs without a backend request', async () => {
    show(actor, 'plan-1');
    expect(await screen.findByRole('alert')).toHaveTextContent(/Не удалось открыть сезон/);
    expect(globalThis.fetch).not.toHaveBeenCalled();
  });
});
