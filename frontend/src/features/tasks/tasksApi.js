import { apiRequest } from '../../api/lifecycleApi.js';

export const TASK_STATUSES = ['TODO', 'READY', 'BLOCKED', 'COMPLETED'];

export function openTasksPath(scope, offset, limit) {
  return `/me/tasks/open?${new URLSearchParams({ scope, limit, offset })}`;
}

export function participantDirectoryPath(talent, offset) {
  const query = new URLSearchParams({ limit: '20', offset: String(offset) });
  if (talent.trim()) query.set('talent', talent.trim());
  return `/work-participants?${query}`;
}

export function participantProfileDirectoryPath(offset, limit) {
  return `/work-participants/profiles/page?${new URLSearchParams({ limit, offset })}`;
}

const profilePath = id => id == null ? '/me/work-participant' : `/work-participants/${encodeURIComponent(id)}/profile`;

export const tasksApi = {
  page(id, { offset = 0, status = '', talent = '', assignee = '' } = {}) {
    const query = new URLSearchParams({ limit: '20', offset: String(offset) });
    if (status) query.set('status', status);
    if (talent.trim()) query.set('talent', talent.trim());
    if (assignee.trim()) query.set('assignee', assignee.trim());
    return apiRequest(`/season-plans/${id}/tasks/page?${query}`);
  },
  required: (id) => apiRequest(`/season-plans/${id}/required-work`),
  statuses: (id, taskIds, status) => apiRequest(`/season-plans/${id}/tasks/status`, { method: 'POST', body: { taskIds, status } }),
  participant: (id) => apiRequest(`/work-participants/${encodeURIComponent(id)}`),
  participants: (talent = '', offset = 0) => apiRequest(participantDirectoryPath(talent, offset)),
  profile: id => apiRequest(profilePath(id), { planSnapshot: true }),
  saveProfile: (id, body, editToken) => apiRequest(id == null ? `${profilePath(id)}/talents` : profilePath(id), {
    method: 'PUT', body, editToken, planSnapshot: true
  }),
  eligibleAccounts(offset) {
    const query = new URLSearchParams({ limit: '50', offset: String(offset) });
    return apiRequest(`/work-participants/registration/eligible-accounts?${query}`);
  },
  provision: (body) => apiRequest('/work-participants', { method: 'POST', body }),
  confirm: (taskId, assignmentId) => apiRequest(`/tasks/${taskId}/assignments/${assignmentId}/confirm`, { method: 'POST' }),
  replace: (taskId, assignmentId, body) => apiRequest(`/tasks/${taskId}/assignments/${assignmentId}/replace`, { method: 'POST', body }),
  execute: (taskId, body) => apiRequest(`/tasks/${taskId}/execution`, { method: 'POST', body })
};
