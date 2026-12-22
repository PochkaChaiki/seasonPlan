export const seasonNames = { SPRING: 'Весна', SUMMER: 'Лето', AUTUMN: 'Осень', WINTER: 'Зима' };
export const phaseNames = {
  DRAFT: 'Черновик', SUBMITTED: 'На согласовании', VERIFIED: 'Проверен', APPROVED: 'Утверждён',
  RITUAL_READY: 'Готов к ритуалу', ACTIVE: 'Активен', COMPLETED: 'Завершён', ARCHIVED: 'В архиве'
};

const statusNames = {
  ...phaseNames, PENDING: 'Ожидает', CONFIRMED: 'Подтверждено', REJECTED: 'Отклонено',
  READY: 'Готово', BLOCKED: 'Заблокировано', TODO: 'Нужно сделать'
};

export const statusLabel = status => statusNames[status] ?? 'Статус неизвестен';

export function seasonTitle(plan) {
  const season = seasonNames[plan?.seasonType] ?? 'План сезона';
  const year = plan?.timeWindows?.map(({ start }) => /^\d{4}(?=-\d{2}-\d{2})/.exec(start)?.[0])
    .filter(Boolean).sort()[0];
  const territories = plan?.targetTerritories?.filter(Boolean).join(', ');
  return `${season}${year ? ` ${year}` : ''}${territories ? ` — ${territories}` : ''}`;
}
