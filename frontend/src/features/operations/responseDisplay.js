export const incidentTypes = {
  RITUAL: 'Ритуал', POLLEN: 'Пыльца', CLIMATE: 'Климат', ASSIGNMENT: 'Назначения', SECURITY: 'Безопасность'
};
export const severities = { LOW: 'Низкая', MEDIUM: 'Средняя', HIGH: 'Высокая', CRITICAL: 'Критическая' };
export const incidentStatuses = { OPEN: 'Открыт', IN_PROGRESS: 'В работе', RESOLVED: 'Устранён', CLOSED: 'Закрыт' };
export const correctionStatuses = { OPEN: 'Открыта', IN_PROGRESS: 'В работе', DONE: 'Завершена', CANCELLED: 'Отменена' };
export const responseKinds = {
  REGISTER: 'Регистрация инцидента', CLASSIFY: 'Изменение тяжести', UPDATE_DETAILS: 'Уточнение инцидента',
  CREATE_CORRECTION: 'Добавление коррекции', PROGRESS: 'Изменение коррекции', RESOLVE: 'Устранение инцидента', REOPEN: 'Повторное открытие'
};
export const mutableCorrection = action => ['OPEN', 'IN_PROGRESS'].includes(action.status);
