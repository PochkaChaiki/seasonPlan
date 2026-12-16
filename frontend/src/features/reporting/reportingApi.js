import { apiRequest } from '../../api/lifecycleApi.js';

const base = import.meta.env.VITE_API_BASE_URL ?? '/api';
const planPath = (id) => `/season-plans/${encodeURIComponent(id)}`;
const reportsPath = (id) => `${planPath(id)}/reports`;

export function reportErrorMessage(error) {
  if (error?.code === 'REPORT_POLICY_UNAVAILABLE') return 'Операция недоступна: политика отчётности не утверждена.';
  if (error?.status === 401) return 'Сеанс завершён. Войдите снова.';
  if (error?.status === 403) return 'Нет доступа к отчётам или операции. Проверьте права и сеанс.';
  if (error?.status === 404) return 'План или версия отчёта не найдены.';
  if ([400, 409, 422].includes(error?.status)) return 'Операция отклонена. Проверьте данные и обновите отчёт.';
  if (error?.status >= 500) return 'Сервис временно недоступен. Повторите загрузку позже.';
  return error?.message?.startsWith('Network error')
    ? 'Не удалось связаться с сервером. Проверьте соединение.'
    : error?.message ?? 'Не удалось выполнить операцию. Проверьте соединение.';
}

async function download(id, version, format) {
  let response;
  try {
    response = await fetch(`${base}${reportsPath(id)}/versions/${version}/export?format=${format}`, {
      credentials: 'include', headers: { Accept: format === 'PDF' ? 'application/pdf' : 'text/html' }
    });
  } catch {
    throw new Error('Не удалось скачать отчёт. Проверьте соединение.');
  }
  if (!response.ok) {
    const data = await response.json().catch(() => ({}));
    throw { status: response.status, code: data.code, errors: data.errors ?? {} };
  }
  const contentType = response.headers.get('Content-Type')?.split(';')[0].trim().toLowerCase();
  const disposition = response.headers.get('Content-Disposition') ?? '';
  if (contentType !== (format === 'PDF' ? 'application/pdf' : 'text/html') || !/^attachment\b/i.test(disposition)) {
    throw new Error('Сервер вернул неверный формат вложения. Отчёт не скачан.');
  }
  let blob;
  try { blob = await response.blob(); }
  catch { throw new Error('Не удалось получить вложение целиком. Проверьте соединение и повторите скачивание.'); }
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  // The download attribute prevents report HTML from becoming an application document.
  const filename = disposition.match(/filename="([^"]+)"/i)?.[1];
  link.download = filename?.split(/[\\/]/).at(-1).replace(/\p{Cc}/gu, '')
    || `season-report-v${version}.${format.toLowerCase()}`;
  link.href = url;
  document.body.append(link);
  try { link.click(); } finally {
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 0);
  }
}

const isPlan = (value) => typeof value?.id === 'string' && typeof value.status === 'string';
const isVersion = (value) => typeof value?.id === 'string' && Number.isInteger(value.version)
  && value.version > 0 && typeof value.title === 'string' && ['DRAFT', 'APPROVED'].includes(value.status);
const isReport = (value) => isVersion(value) && value.snapshot && typeof value.snapshot === 'object' && Array.isArray(value.blockers);
const isVersionPage = (value) => Array.isArray(value?.items) && value.items.every(isVersion) && typeof value.hasMore === 'boolean';
const isReportList = (value) => Array.isArray(value) && value.every(isReport);

async function request(path, valid, options) {
  const value = await apiRequest(path, options);
  if (!valid(value)) throw new Error('Сервер вернул неверный формат данных отчётности. Повторите загрузку.');
  return value;
}

export const reportingApi = {
  getPlan: (id) => request(planPath(id), isPlan),
  historyPage: (id, offset = 0) => request(`${reportsPath(id)}/page?limit=20&offset=${offset}`, isVersionPage),
  version: (id, version) => request(`${reportsPath(id)}/versions/${version}`, isReport),
  kpis: (id, version) => request(`${reportsPath(id)}/versions/${version}/kpis`, (value) => Array.isArray(value?.roleKpis)),
  comparison: (id) => request(`${reportsPath(id)}/comparison`, isReportList),
  generate: (id, title) => request(reportsPath(id), isReport, { method: 'POST', body: { title } }),
  present: (id, sourceReportId, title) => request(`${reportsPath(id)}/presentation`, isReport, {
    method: 'POST', body: { sourceReportId, title }
  }),
  approve: (id, report) => request(`${reportsPath(id)}/${encodeURIComponent(report)}/approve`, isReport, { method: 'POST' }),
  archive: (id) => request(`${reportsPath(id)}/archive`, isPlan, { method: 'POST' }),
  download
};
