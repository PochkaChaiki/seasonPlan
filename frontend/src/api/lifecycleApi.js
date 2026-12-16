const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? '/api';
let csrfToken = null;
let csrfHeaderName = 'X-XSRF-TOKEN';

export function setCsrfToken(token, headerName = 'X-XSRF-TOKEN') {
  csrfToken = token;
  csrfHeaderName = headerName;
}

export async function apiRequest(path, { method = 'GET', body, editToken, planSnapshot = false } = {}) {
  const headers = { Accept: 'application/json' };
  if (editToken) headers['If-Match'] = editToken;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET' && method !== 'HEAD' && csrfToken) headers[csrfHeaderName] = csrfToken;
  let response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      method, headers, credentials: 'include', body: body === undefined ? undefined : JSON.stringify(body)
    });
  } catch {
    throw { message: 'Нет связи с сервером. Проверьте подключение и повторите попытку.', errors: {} };
  }
  if (response.status === 204 || (response.ok && method === 'HEAD')) return {};
  const data = await response.json().catch(() => null);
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
