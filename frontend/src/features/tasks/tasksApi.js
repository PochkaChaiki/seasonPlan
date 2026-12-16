import { apiRequest } from '../../api/lifecycleApi.js';

export const TASK_STATUSES = ['TODO', 'READY', 'BLOCKED', 'COMPLETED'];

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
  participants(talent = '', offset = 0) {
    const query = new URLSearchParams({ limit: '20', offset: String(offset) });
    if (talent.trim()) query.set('talent', talent.trim());
    return apiRequest(`/work-participants?${query}`);
  },
  provision: (body) => apiRequest('/work-participants', { method: 'POST', body }),
  confirm: (taskId, assignmentId) => apiRequest(`/tasks/${taskId}/assignments/${assignmentId}/confirm`, { method: 'POST' }),
  replace: (taskId, assignmentId, body) => apiRequest(`/tasks/${taskId}/assignments/${assignmentId}/replace`, { method: 'POST', body }),
  execute: (taskId, body) => apiRequest(`/tasks/${taskId}/execution`, { method: 'POST', body })
};
