export const seasonNames = { SPRING: 'Весна', SUMMER: 'Лето', AUTUMN: 'Осень', WINTER: 'Зима' };
export const phaseNames = {
  DRAFT: 'Черновик', SUBMITTED: 'На согласовании', VERIFIED: 'Проверен', APPROVED: 'Утверждён',
  RITUAL_READY: 'Готов к ритуалу', ACTIVE: 'Активен', COMPLETED: 'Завершён', ARCHIVED: 'В архиве'
};
export const roleNames = {
  FAIRY_PLANNER: 'Планировщик сезона', CHIEF_GUARDIAN: 'Главный хранитель',
  TALENT_COORDINATOR: 'Координатор талантов', POLLEN_GUARDIAN: 'Хранитель пыльцы',
  CLIMATE_BALANCER: 'Балансировщик климата', MAGIC_ANOMALY_CONTROLLER: 'Контролёр аномалий',
  FAIRY_PARTICIPANT: 'Участник'
};

export const planPath = (id) => `/season-plans/${encodeURIComponent(id)}`;
export const canDiscoverPlans = ({ roles = [] }) => roles.some((role) => role in roleNames && role !== 'FAIRY_PARTICIPANT');
export const canAudit = ({ roles = [] }) => roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER');

function planAccess(plan, { id, roles = [] }) {
  const chief = roles.includes('CHIEF_GUARDIAN');
  const owner = roles.includes('FAIRY_PLANNER') && id === plan.createdBy;
  const coordinating = roles.includes('TALENT_COORDINATOR') && ['APPROVED', 'RITUAL_READY', 'ACTIVE'].includes(plan.status);
  return { chief, owner, coordinating, roles };
}

export function canViewOverview(plan, actor) {
  const { chief, owner } = planAccess(plan, actor);
  return chief || owner;
}

// Links are display hints. All reads and commands still require server authorization.
export function seasonLinks(plan, actor) {
  const { chief, owner, coordinating, roles } = planAccess(plan, actor);
  const broadAccess = chief || owner;
  const preparing = ['APPROVED', 'RITUAL_READY'].includes(plan.status);
  const active = plan.status === 'ACTIVE';
  const pollen = roles.includes('POLLEN_GUARDIAN') && !['DRAFT', 'COMPLETED', 'ARCHIVED'].includes(plan.status);
  return [
    owner && plan.status === 'DRAFT' && ['edit', 'Редактировать черновик'],
    broadAccess && ['review', 'Согласование'],
    (broadAccess || coordinating || pollen) && preparing && ['preparation', 'Подготовка'],
    (broadAccess || coordinating || roles.includes('FAIRY_PARTICIPANT')) && plan.status !== 'DRAFT' && ['tasks', 'Задачи'],
    (broadAccess || coordinating || pollen) && plan.status !== 'DRAFT' && ['pollen', 'Пыльца'],
    (broadAccess || coordinating || (pollen && preparing)) && ['APPROVED', 'RITUAL_READY', 'ACTIVE', 'COMPLETED', 'ARCHIVED'].includes(plan.status) && ['ritual', 'Ритуал'],
    (broadAccess || (active && roles.includes('CLIMATE_BALANCER'))) && ['climate-metrics', 'Метрики'],
    (broadAccess || (active && roles.some((role) => ['CLIMATE_BALANCER', 'MAGIC_ANOMALY_CONTROLLER'].includes(role)))) && ['incidents', 'Инциденты и коррекции'],
    broadAccess && ['ACTIVE', 'COMPLETED', 'ARCHIVED'].includes(plan.status) && ['reports', 'Отчёты и архив'],
    broadAccess && ['audit-log', 'Журнал аудита']
  ].filter(Boolean);
}
