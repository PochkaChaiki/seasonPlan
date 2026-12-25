import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { statusLabel } from '../../components/seasonDisplay.js';

const categories = { WEATHER: 'Погода', POLLEN: 'Пыльца', WATER: 'Вода', HARVEST: 'Урожай', FROST: 'Мороз', SHELTER: 'Укрытие' };
export const knownTalents = { WIND: 'Ветер', WATER: 'Вода', GROWTH: 'Рост', POLLEN: 'Пыльца', FROST: 'Мороз' };
const roles = { RITUAL_LEAD: 'Ведущий ритуала', WEATHER_WEAVER: 'Мастер погоды', WATER_KEEPER: 'Хранитель воды', HARVEST_WARDEN: 'Хранитель урожая', FROST_WARDEN: 'Хранитель мороза' };
const workStatuses = { PROPOSED: 'Предложено', SUPERSEDED: 'Заменено', CANCELLED: 'Отменено' };

function label(names, value, fallback) {
  return Object.hasOwn(names, value) ? names[value] : russianText(value, fallback);
}
function code(names, value) {
  const trimmed = value.trim();
  return Object.keys(names).find(key => names[key].toLowerCase() === trimmed.toLowerCase()) ?? trimmed;
}

export const categoryName = (value, fallback = russianText(value, 'Другая категория')) =>
  Object.hasOwn(categories, value) ? categories[value] : fallback;
export const talentName = value => label(knownTalents, value, 'Другой талант');
export const assignmentRoleName = value => label(roles, value, 'Другая роль');
export const workStatus = value => label(workStatuses, value, statusLabel(value));
export const talentCode = value => code(knownTalents, value);
export const assignmentRoleCode = value => code(roles, value);
export const localPeriodBody = ({ start, end }) => ({ start: localWithSeconds(start), end: localWithSeconds(end) });
const localWithSeconds = value => value.length === 16 ? `${value}:00` : value;
export const periodText = period => period ? `${formatDateTime(period.start)} — ${formatDateTime(period.end)}` : 'Срок не указан';

export function russianText(value, fallback) {
  return typeof value === 'string' && /[А-Яа-яЁё]/.test(value)
    ? value.replace(/\b[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}\b/gi, 'запись') : fallback;
}

export function actionError(error, fallback) {
  if (error.status === 401) return 'Сеанс завершён. Войдите снова.';
  if (error.status === 409 && error.code === 'ASSIGNEE_ACCOUNT_DISABLED') return 'Учётная запись исполнителя отключена. Выберите другого исполнителя.';
  if (error.code === 'CSRF_INVALID') return 'Сеанс изменился. Обновите страницу и повторите действие.';
  return russianText(error.message, error.status === 403 ? 'Недостаточно прав. Проверьте свою роль.' : fallback);
}
