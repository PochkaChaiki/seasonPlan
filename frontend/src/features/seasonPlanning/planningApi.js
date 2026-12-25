import { apiRequest, lifecycleApi } from '../../api/lifecycleApi.js';

export const planningApi = {
  materialHistory: (id) => apiRequest(`/season-plans/${id}/material-history`),
  previewCalendar: (payload) => apiRequest('/reference/calendar-preview', { method: 'POST', body: payload }),
  deleteDraft: (id, editToken) => apiRequest(`/season-plans/${encodeURIComponent(id)}`, { method: 'DELETE', editToken }),
  findTemplates: (payload) => apiRequest('/season-plans/template-search', { method: 'POST', body: payload }),
  copyDraft: (id) => apiRequest(`/season-plans/${id}/copy-draft`, { method: 'POST', planSnapshot: true })
};

function materialIdentity(material) {
  const sortedPairs = (values) => Object.entries(values ?? {}).sort(([a], [b]) => a.localeCompare(b));
  return JSON.stringify({
    seasonType: material.seasonType,
    targetTerritories: [...(material.targetTerritories ?? [])].sort(),
    timeWindows: (material.timeWindows ?? []).map(({ start, end }) => [start, end]).sort(),
    naturalPhenomenonParameters: sortedPairs(material.naturalPhenomenonParameters),
    targetClimateMetrics: sortedPairs(material.targetClimateMetrics)
  });
}

export async function loadPlanningSnapshot(id) {
  // Detail supplies the edit token; only authorized material history supplies the named schedule.
  const plan = await lifecycleApi.getPlan(id);
  const history = await planningApi.materialHistory(id);
  const latest = history.reduce((result, entry) => !result || entry.stamp.number > result.stamp.number ? entry : result, null);
  if (!latest || latest.seasonPlanId !== id) {
    throw { message: 'Материальная история плана недоступна. Перечитайте план.', errors: {} };
  }
  // Bracket history with detail reads: a schedule-only edit is invisible in detail JSON.
  const confirmed = await lifecycleApi.getPlan(id);
  if (!plan.editToken || confirmed.editToken !== plan.editToken || plan.id !== id
    || materialIdentity(plan) !== materialIdentity(latest.material)) {
    throw { code: 'PLAN_SNAPSHOT_CHANGED', message: 'План изменился при загрузке. Перечитайте план.', errors: {} };
  }
  return { plan, history, schedule: latest.material.schedule ?? null };
}
