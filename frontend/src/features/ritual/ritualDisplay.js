const categories = {
  WEATHER: 'Погода', POLLEN: 'Пыльца', WATER: 'Вода', HARVEST: 'Урожай', FROST: 'Мороз', SHELTER: 'Укрытие'
};

export const participantRoles = {
  LEAD: 'Ведущий ритуала', RITUAL_LEAD: 'Ведущий ритуала', WEATHER_WEAVER: 'Мастер погоды',
  WATER_KEEPER: 'Хранитель воды', HARVEST_WARDEN: 'Хранитель урожая', FROST_WARDEN: 'Хранитель мороза'
};

export const eventNames = {
  LAUNCH_VALIDATED: 'Запуск проверен', PREPARED: 'Подготовка завершена', COMPLETED: 'Работа завершена'
};

export const checklistLabels = { 'calendar-reviewed': 'Календарь проверен', 'roles-reviewed': 'Роли проверены' };

export const sanctionRequired = error => error.status === 400 && error.errors?.sanction?.some(message =>
  ['current unused Chief Keeper sanction required', 'launch sanction revision is stale'].includes(message));

export function recordedText(value, fallback = '') {
  return typeof value === 'string' && value.trim()
    ? value.replace(/\b[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}\b|\b(?:sha(?:256|512):)?[\da-f]{32,}\b/gi, '…') : fallback;
}

export function readableText(value, fallback = '') {
  return /[а-яё]/i.test(value ?? '') ? recordedText(value, fallback) : fallback;
}

export const calendarRenewalAction = 'Обновить календарное подтверждение';
export const calendarRenewalBlock = `Главный хранитель должен выбрать «${calendarRenewalAction}» в разделе «Ритуал».`;

export function readinessBlock(key, reasons, conditions) {
  const [type, name] = key.split(':');
  switch (type) {
    case 'calendar-evidence': return calendarRenewalBlock;
    case 'critical-incident': return 'Есть критический инцидент. Устраните его перед запуском.';
    case 'pollen-confirmed':
    case 'pollenReservation': return 'Резерв пыльцы не подтверждён. Хранитель пыльцы должен подтвердить резерв.';
    case 'category': return `${categories[name] ? `Нет задачи в категории «${categories[name]}»` : 'Нет задачи в обязательной категории'}. Откройте задачи.`;
    case 'task-category': return 'У задачи нет допустимой категории. Проверьте категории в задачах.';
    case 'task': return 'Не все задачи готовы. Завершите подготовку задач.';
    case 'assignment': return 'Не все задачи имеют подтверждённого исполнителя с нужным талантом. Проверьте назначения.';
    case 'role': return participantRoles[name] ? `Не подтверждена роль «${participantRoles[name]}». Проверьте назначения.` : 'Не подтверждена обязательная роль. Проверьте назначения.';
    case 'readinessChecklist': return 'Чек-лист подготовки не выполнен. Завершите его в разделе «Подготовка».';
    default: {
      const condition = conditions.find(item => item.key === key);
      if (condition) return `Не подтверждено условие «${recordedText(condition.displayText, 'Условие утверждения')}». Добавьте доказательство.`;
      return reasons.map(value => readableText(value)).filter(Boolean).join(' ') || 'Сервер сообщил о другом препятствии. Уточните причину у координатора.';
    }
  }
}

export function ritualError(error) {
  if (error.code === 'RITUAL_POLICY_UNAVAILABLE') return 'Сервис ритуала недоступен. Обновите данные позже или обратитесь к администратору.';
  if (error.status === 403 && error.code !== 'CSRF_INVALID') return 'У вас нет доступа. Откройте доступный раздел сезона.';
  if (error.errors?.materialRevision) return 'Данные плана изменились. Нажмите «Обновить» и повторите действие.';
  if (error.errors?.status) return 'Действие недоступно на этом этапе. Обновите состояние плана.';
  return readableText(error.message, 'Не удалось выполнить действие. Обновите данные и повторите попытку.');
}
