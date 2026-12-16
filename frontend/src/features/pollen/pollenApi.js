import { apiRequest } from '../../api/lifecycleApi.js';

const path = (id) => `/season-plans/${encodeURIComponent(id)}`;
const post = (url, body) => apiRequest(url, { method: 'POST', body });

export const pollenApi = {
  plan: (id) => apiRequest(path(id)),
  resources: (id) => apiRequest(`${path(id)}/pollen-resources`),
  capacity: () => apiRequest('/pollen-capacity'),
  usage: (id) => apiRequest(`${path(id)}/pollen-usage`),
  demand: (id, body) => post(`${path(id)}/pollen-demand`, body),
  reserve: (id, body) => post(`${path(id)}/pollen-reservations`, body),
  confirm: (id, body) => post(`/pollen-reservations/${encodeURIComponent(id)}/confirm`, body),
  reject: (id, body) => post(`/pollen-reservations/${encodeURIComponent(id)}/reject`, body),
  amend: (id, reservationId, body) => post(`${path(id)}/pollen-reservations/${encodeURIComponent(reservationId)}/amend`, body),
  operation: (id, operationId) => apiRequest(`${path(id)}/pollen-operations/${encodeURIComponent(operationId)}`),
  reconcile: (operationId) => post(`/pollen-operations/${encodeURIComponent(operationId)}/reconcile`),
  consume: (id, body) => post(`${path(id)}/pollen-consumption`, body),
  reconcileConsumption: (operationId) => post(`/pollen-consumption-operations/${encodeURIComponent(operationId)}/reconcile`)
};
