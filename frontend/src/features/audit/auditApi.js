import { apiRequest } from '../../api/lifecycleApi.js';

// Exact AuditAction values accepted by AuditQueryController; there is no action catalog API.
export const auditActions = [
  ['SEASON_PLAN_CREATED', 'Создан план'], ['SEASON_PLAN_UPDATED', 'Изменён план'],
  ['SEASON_PLAN_DELETED', 'Черновик удалён'],
  ['SEASON_PLAN_SUBMITTED', 'План отправлен на согласование'], ['SEASON_PLAN_VERIFIED', 'План проверен'],
  ['SEASON_PLAN_APPROVED', 'План утверждён'], ['SEASON_PLAN_RETURNED', 'План возвращён'],
  ['POLLEN_RESERVATION_CONFIRMED', 'Резерв пыльцы подтверждён'], ['POLLEN_RESERVATION_REJECTED', 'Резерв пыльцы отклонён'],
  ['MAGIC_TASK_CREATED', 'Задача создана'], ['MAGIC_TASK_UPDATED', 'Задача изменена'],
  ['MAGIC_TASK_EXECUTION_RECORDED', 'Выполнение задачи записано'], ['FAIRY_ASSIGNED', 'Фея назначена'],
  ['WORK_PARTICIPANT_PROVISIONED', 'Участник зарегистрирован'], ['WORK_PARTICIPANT_PROFILE_UPDATED', 'Данные участника изменены'], ['FAIRY_PARTICIPATION_CONFIRMED', 'Участие подтверждено'],
  ['FAIRY_ASSIGNMENT_REPLACED', 'Назначение заменено'], ['SEASON_MARKED_RITUAL_READY', 'Готовность к ритуалу подтверждена'],
  ['APPROVAL_CONDITION_SATISFIED', 'Условие согласования выполнено'], ['SEASON_CALENDAR_RENEWED', 'Календарь обновлён'],
  ['RITUAL_LAUNCH_SANCTIONED', 'Запуск ритуала разрешён'], ['RITUAL_SESSION_STARTED', 'Ритуал начат'],
  ['RITUAL_EVENT_RECORDED', 'Событие ритуала записано'], ['RITUAL_SESSION_FINISHED', 'Ритуал завершён'],
  ['SEASON_PLAN_ACTIVATED', 'Сезон активирован'], ['SEASON_EMERGENCY_ENTERED', 'Включено аварийное состояние'],
  ['CLIMATE_METRIC_RECORDED', 'Метрика записана'], ['METRIC_SOURCE_IMPORTED', 'Метрики импортированы'],
  ['CORRECTION_ESCALATION_EVALUATED', 'Эскалация коррекции проверена'], ['TASK_DEADLINE_EVALUATED', 'Срок задачи проверен'],
  ['MAGIC_INCIDENT_REGISTERED', 'Инцидент зарегистрирован'], ['MAGIC_INCIDENT_RESOLVED', 'Инцидент закрыт'],
  ['MAGIC_INCIDENT_REOPENED', 'Инцидент открыт повторно'], ['INCIDENT_DETAILS_UPDATED', 'Детали инцидента изменены'],
  ['INCIDENT_SEVERITY_CHANGED', 'Тяжесть инцидента изменена'], ['CORRECTION_ACTION_CREATED', 'Коррекция создана'],
  ['CORRECTION_ACTION_CHANGED', 'Коррекция изменена'], ['SEASON_REPORT_GENERATED', 'Отчёт сформирован'],
  ['SEASON_REPORT_APPROVED', 'Отчёт утверждён'], ['SEASON_PLAN_COMPLETED', 'Сезон завершён'],
  ['SEASON_PLAN_ARCHIVED', 'Сезон архивирован'], ['SEASON_OPERATIONAL_DECISION', 'Операционное решение записано'],
  ['EMERGENCY_OPERATION_AUTHORIZED', 'Аварийная операция разрешена'], ['POLLEN_DEMAND_CALCULATED', 'Потребность в пыльце рассчитана'],
  ['POLLEN_RESERVATION_AMENDED', 'Резерв пыльцы изменён'], ['POLLEN_CAPACITY_DEFICIT', 'Дефицит пыльцы'],
  ['POLLEN_CONSUMPTION_RECORDED', 'Расход пыльцы записан']
];

export function auditErrorMessage(error) {
  if (error?.status === 401) return 'Сеанс завершён. Войдите снова.';
  if (error?.status === 403) return 'Нет доступа к журналу аудита. Проверьте права и сеанс.';
  if (error?.status === 400) return 'Некорректные фильтры журнала. Проверьте значения и период.';
  if (error?.status >= 500) return 'Журнал временно недоступен. Повторите загрузку позже.';
  return 'Не удалось загрузить журнал. Проверьте соединение и повторите загрузку.';
}

export const auditApi = {
  async search(filters) {
    const query = new URLSearchParams();
    for (const key of ['seasonPlanId', 'objectId', 'actorId', 'action', 'from', 'to', 'limit', 'offset']) {
      const value = filters[key];
      if (value !== undefined && value !== null && value !== '') query.set(key, String(value));
    }
    const page = await apiRequest(`/audit-log?${query}`);
    if (!Array.isArray(page?.items) || typeof page.hasMore !== 'boolean') {
      throw new Error('Сервер вернул неверный формат журнала. Повторите загрузку.');
    }
    return page;
  }
};
