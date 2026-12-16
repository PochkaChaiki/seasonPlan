import { apiRequest } from '../../api/lifecycleApi.js';

export const PAGE_SIZE = 20;
export const METRIC_REFRESH_MS = 60_000;
export const isUuid = (value) => typeof value === 'string'
  && /^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(value);
export const actorId = (actor) => actor?.id ?? actor?.userId;
export const hasRole = (actor, ...roles) => Boolean(actorId(actor))
  && roles.some(role => actor?.roles?.includes(role));

function planPath(id) {
  if (!isUuid(id)) throw new Error('Идентификатор плана должен быть UUID.');
  return `/season-plans/${id}`;
}
function page(id, resource, filters) {
  const query = new URLSearchParams(Object.entries(filters).filter(([, value]) => value !== '' && value != null));
  return apiRequest(`${planPath(id)}/${resource}/page?${query}`);
}
export const operationsApi = {
  catalogue: () => apiRequest('/reference/metrics'),
  measurements: (id, filters) => page(id, 'measurements', filters),
  incidents: (id, filters) => page(id, 'incidents', filters),
  history: (id, filters) => page(id, 'response-history', filters),
  corrections: (id) => apiRequest(`${planPath(id)}/corrections`),
  record: (id, body) => apiRequest(`${planPath(id)}/measurements`, { method: 'POST', body }),
  importMetrics: (id, body) => apiRequest(`${planPath(id)}/measurement-imports`, { method: 'POST', body }),
  respond: (id, body) => apiRequest(`${planPath(id)}/response-commands`, { method: 'POST', body })
};

function intentKey(actor, id, channel) {
  planPath(id);
  if (!isUuid(actorId(actor))) throw new Error('Нет подтверждённого пользователя сессии.');
  return `seasonPlan.operations.${actorId(actor)}.${id}.${channel}`;
}
export function readIntent(actor, id, channel) {
  if (!isUuid(id) || !isUuid(actorId(actor))) return null;
  const saved = sessionStorage.getItem(intentKey(actor, id, channel));
  return saved ? JSON.parse(saved) : null;
}

// Keep the full body until acknowledgement. A timeout does not prove that the server rolled back.
export function prepareIntent(actor, id, channel, payload) {
  const key = intentKey(actor, id, channel);
  const previous = readIntent(actor, id, channel);
  if (previous) {
    if (JSON.stringify(previous.payload) !== JSON.stringify(payload)) {
      throw new Error('Есть незавершённый запрос. Сначала повторите его без изменений.');
    }
    return previous.body;
  }
  const body = channel === 'response' ? { ...payload, planId: id, operationId: crypto.randomUUID() }
    : channel === 'measurement' ? { ...payload, eventId: crypto.randomUUID() } : payload;
  sessionStorage.setItem(key, JSON.stringify({ payload, body }));
  return body;
}
export function finishIntent(actor, id, channel) {
  sessionStorage.removeItem(intentKey(actor, id, channel));
}

export function toInstant(value) {
  const date = new Date(value);
  if (!value || Number.isNaN(date.getTime())) throw new Error('Укажите корректные дату и время.');
  return date.toISOString();
}

export function parseImport(text, catalogue) {
  let observations;
  try { observations = JSON.parse(text); } catch { throw new Error('Некорректный JSON наблюдений.'); }
  if (!Array.isArray(observations) || observations.length < 1 || observations.length > 500) {
    throw new Error('JSON должен содержать массив из 1–500 наблюдений.');
  }
  for (const observation of observations) {
    if (!observation || ['territory', 'source', 'eventId', 'sourceVersion', 'metric', 'unit', 'observedAt']
      .some(key => typeof observation[key] !== 'string' || !observation[key].trim())
      || typeof observation.value !== 'number' || !Number.isFinite(observation.value)
      || !catalogue.some(metric => metric.key === observation.metric && metric.unit === observation.unit)
      || Number.isNaN(Date.parse(observation.observedAt))
      || !/(Z|[+-]\d{2}:\d{2})$/i.test(observation.observedAt)) {
      throw new Error('JSON: проверьте источник, eventId, версию, территорию, метрику, единицу, значение и время с часовым поясом.');
    }
  }
  return { observations: observations.map(({ territory, source, eventId, sourceVersion, metric, unit, value, observedAt }) =>
    ({ territory, source, eventId, sourceVersion, metric, unit, value, observedAt })) };
}

export function metricName(definition) {
  return ({ temperature: 'Температура', humidity: 'Влажность', pollen_density: 'Плотность пыльцы', migration_index: 'Индекс миграции' })[definition?.toLowerCase()] ?? definition;
}
