import { apiRequest } from '../../api/lifecycleApi.js';

export const ritualApi = {
  plan: (id) => apiRequest(`/season-plans/${id}`),
  readiness: (id) => apiRequest(`/season-plans/${id}/readiness`),
  resources: (id) => apiRequest(`/season-plans/${id}/pollen-resources`),
  history: (id) => apiRequest(`/season-plans/${id}/ritual-sessions`),
  markReady: (id) => apiRequest(`/season-plans/${id}/mark-ritual-ready`, { method: 'POST' }),
  start: (id, operationId) => apiRequest(`/season-plans/${id}/ritual-sessions`, { method: 'POST', body: { operationId } }),
  event: (id, body) => apiRequest(`/ritual-sessions/${id}/events`, { method: 'POST', body }),
  finish: (id, body) => apiRequest(`/ritual-sessions/${id}/finish`, { method: 'POST', body }),
  sanction: (id, body) => apiRequest(`/season-plans/${id}/ritual-sanctions`, { method: 'POST', body }),
  renewCalendar: (id, materialRevision) => apiRequest(`/season-plans/${id}/calendar-renewals`, { method: 'POST', body: { materialRevision } }),
  condition: (id, key, body) => apiRequest(`/season-plans/${id}/approval-conditions/${encodeURIComponent(key)}/evidence`, { method: 'POST', body })
};

export function readRitualIntent(actor, id, kind) {
  const key = JSON.stringify(['seasonPlan.ritual', actor.id ?? actor.username, id, kind]);
  const stored = sessionStorage.getItem(key);
  if (!stored) return null;
  const intent = JSON.parse(stored);
  if (!intent.operationId || !Number.isInteger(intent.materialRevision)) {
    throw new Error('Сохраненная операция ритуала повреждена');
  }
  return intent;
}

export function ritualIntent(actor, id, kind, materialRevision) {
  const key = JSON.stringify(['seasonPlan.ritual', actor.id ?? actor.username, id, kind]);
  const existing = readRitualIntent(actor, id, kind);
  if (existing) {
    if (existing.materialRevision !== materialRevision) {
      throw new Error('Предыдущая операция ритуала не завершена для этой ревизии');
    }
    return existing;
  }
  const intent = { operationId: crypto.randomUUID(), materialRevision };
  sessionStorage.setItem(key, JSON.stringify(intent));
  return intent;
}

export function completeRitualIntent(actor, id, kind) {
  sessionStorage.removeItem(JSON.stringify(['seasonPlan.ritual', actor.id ?? actor.username, id, kind]));
}
