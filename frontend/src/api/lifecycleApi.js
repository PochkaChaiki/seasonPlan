const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? '/api';
let csrfToken = null;
let csrfHeaderName = 'X-XSRF-TOKEN';
let sessionRevision = 0;
const expiryListeners = new Set();
const expiryMessage = 'Сеанс завершён. Войдите снова.';

export function clearApiSession() {
  sessionRevision += 1;
  setCsrfToken(null);
}

export function subscribeToSessionExpiry(listener) {
  expiryListeners.add(listener);
  return () => { expiryListeners.delete(listener); };
}

function requireCurrentSession(revision) {
  if (revision !== sessionRevision) throw { status: 401, message: expiryMessage, errors: {} };
}

// Use only for protected endpoints. Return the raw response so attachment callers can check it.
export async function protectedFetch(path, options) {
  const revision = sessionRevision;
  let response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, { ...options, credentials: 'include' });
  } catch {
    throw { message: 'Нет связи с сервером. Проверьте подключение и повторите попытку.', errors: {} };
  }
  requireCurrentSession(revision);
  if (response.status === 401) {
    clearApiSession();
    expiryListeners.forEach(listener => listener(expiryMessage));
  }
  return response;
}

export function setCsrfToken(token, headerName = 'X-XSRF-TOKEN') {
  csrfToken = token;
  csrfHeaderName = headerName;
}

export async function apiRequest(path, { method = 'GET', body, editToken, planSnapshot = false } = {}) {
  const headers = { Accept: 'application/json' };
  if (editToken) headers['If-Match'] = editToken;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET' && method !== 'HEAD' && csrfToken) headers[csrfHeaderName] = csrfToken;
  const revision = sessionRevision;
  const response = await protectedFetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  if (response.status === 401) throw { status: 401, code: 'UNAUTHENTICATED', message: expiryMessage, errors: {} };
  requireCurrentSession(revision);
  if (response.status === 204 || (response.ok && method === 'HEAD')) return {};
  const data = await response.json().catch(() => null);
  requireCurrentSession(revision);
  if (!response.ok) throw {
    status: response.status,
    code: data?.code,
    operationId: data?.operationId,
    policy: data?.policy,
    message: apiErrorMessage(response.status, data?.code, data?.message),
    errors: data?.errors ?? {}
  };
  if (data === null) throw { code: 'INVALID_RESPONSE', message: 'Сервер вернул некорректный ответ.', errors: {} };
  return planSnapshot ? { ...data, editToken: response.headers.get('ETag') } : data;
}

function apiErrorMessage(status, code, message) {
  if (code === 'CSRF_INVALID') return 'Защитный токен сеанса недействителен. Перезагрузите страницу.';
  if (code === 'POLLEN_OPERATION_PENDING') return 'Результат операции пока неизвестен. Выполните сверку.';
  if (code === 'UNAUTHENTICATED') return 'Сеанс завершён. Войдите снова.';
  if (code === 'ACCESS_DENIED') return 'У вас нет прав на эту операцию.';
  if (message) return message;
  switch (status) {
    case 400: return 'Сервер отклонил введённые данные.';
    case 401: return 'Сеанс завершён. Войдите снова.';
    case 403: return 'У вас нет прав на эту операцию.';
    case 404: return 'Запись не найдена.';
    case 412: return 'План изменён на сервере. Загрузите актуальную версию.';
    case 503: return 'Операция временно недоступна на сервере.';
    default: return `Ошибка сервера (${status}).`;
  }
}

export const lifecycleApi = {
  listNotifications: () => apiRequest('/notifications'),
  createPlan: (payload) => apiRequest('/season-plans', { method: 'POST', body: payload, planSnapshot: true }),
  updatePlan: (id, payload, editToken) => apiRequest(`/season-plans/${id}`, { method: 'PATCH', body: payload, editToken, planSnapshot: true }),
  submitPlan: (id) => apiRequest(`/season-plans/${id}/submit`, { method: 'POST' }),
  getReviewHistory: (id) => apiRequest(`/season-plans/${id}/review-history`),
  verifyPlan: (id) => apiRequest(`/season-plans/${id}/verify`, { method: 'POST' }),
  approvePlan: (id, payload) => apiRequest(`/season-plans/${id}/approve`, { method: 'POST', body: payload }),
  returnPlan: (id, payload) => apiRequest(`/season-plans/${id}/return`, { method: 'POST', body: payload }),
  getPlan: (id) => apiRequest(`/season-plans/${id}`, { planSnapshot: true }),
  getReadiness: (id) => apiRequest(`/season-plans/${id}/readiness`),
  createTask: (id, payload) => apiRequest(`/season-plans/${id}/tasks`, { method: 'POST', body: payload }),
  updateTask: (id, payload) => apiRequest(`/tasks/${id}`, { method: 'PATCH', body: payload }),
  listAssignments: (id) => apiRequest(`/tasks/${id}/assignments`),
  assignFairy: (id, payload) => apiRequest(`/tasks/${id}/assignments`, { method: 'POST', body: payload }),
  completeReadinessChecklistItem: (id, key) => apiRequest(`/season-plans/${id}/readiness-checklist/${encodeURIComponent(key)}/complete`, { method: 'POST' }),
  markRitualReady: (id) => apiRequest(`/season-plans/${id}/mark-ritual-ready`, { method: 'POST' })
};
