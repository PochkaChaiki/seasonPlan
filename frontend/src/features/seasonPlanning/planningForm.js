import { compareDateTimes, dayKey, formatDateTime, utcDay } from '../../components/dateTime/dateTime.js';

export const scheduleNames = { seasonPeriod: 'Период сезона', launchWindow: 'Окно запуска', completionWindow: 'Окно завершения' };
export const metricNames = {
  temperature: 'Температура, °C', humidity: 'Влажность, %', pollen_density: 'Плотность пыльцы, г/м³', migration_index: 'Индекс миграции'
};
export const requiredMetrics = ['temperature', 'humidity', 'pollen_density'];
export const phenomenonNames = {
  blooming: 'Цветение', weather: 'Погода', leafFall: 'Листопад', frost: 'Заморозки', phenomenonMultiplier: 'Коэффициент расхода пыльцы'
};
export function phenomenonValue(key, value) {
  if (key !== 'blooming') return value;
  if (value === 'early') return 'Раннее цветение';
  if (value === 'late') return 'Позднее цветение';
  return value;
}
export const formatPeriod = ({ start, end }) => `${formatDateTime(start)} — ${formatDateTime(end)}`;
export const emptyPeriod = () => ({ start: '', end: '' });

const seasonExamples = {
  SPRING: [2, 'blooming', 'early', ['12', '60', '1']],
  SUMMER: [5, 'weather', 'Тёплая погода', ['23', '55', '2']],
  AUTUMN: [8, 'leafFall', 'Листопад', ['9', '75', '0,5']],
  WINTER: [11, 'frost', 'Заморозки', ['-5', '80', '0']]
};

export const validYear = value => /^[1-9]\d{3}$/.test(value) && Number(value) < 9999;

export function seasonalExample(seasonType, year) {
  const [month, key, value, targets] = seasonExamples[seasonType];
  const at = (m, d, time) => `${dayKey(utcDay(Number(year), m, d))}T${time}:00`;
  const launch = { start: at(month, 1, '09:00'), end: at(month, 5, '18:00') };
  return {
    seasonType,
    timeWindows: [{ key: 0, period: { ...launch } }],
    schedule: {
      seasonPeriod: { start: at(month, 1, '00:00'), end: at(month + 3, 1, '00:00') },
      launchWindow: launch,
      completionWindow: { start: at(month + 3, -1, '09:00'), end: at(month + 3, 0, '18:00') }
    },
    naturalPhenomenonParameters: [{ key, value, catalogued: true }],
    targetClimateMetrics: Object.fromEntries(requiredMetrics.map((metric, index) => [metric, targets[index]]))
  };
}

export function planToForm(plan, schedule) {
  return {
    seasonType: plan.seasonType,
    targetTerritories: (plan.targetTerritories ?? []).join(', '),
    timeWindows: (plan.timeWindows ?? []).map((period, key) => ({ key, period })),
    schedule,
    naturalPhenomenonParameters: Object.entries(plan.naturalPhenomenonParameters ?? {}).map(([key, value]) => ({ key, value, catalogued: Object.hasOwn(phenomenonNames, key) })),
    targetClimateMetrics: Object.fromEntries(Object.entries(plan.targetClimateMetrics ?? {}).map(([key, value]) => [key, String(value).replace('.', ',')]))
  };
}

export function checkedPayload(form) {
  const errors = {};
  const targetTerritories = form.targetTerritories.split(',').map(item => item.trim()).filter(Boolean);
  if (!targetTerritories.length) errors.targetTerritories = 'Укажите хотя бы одну территорию.';
  const timeWindows = form.timeWindows.map(item => item.period);
  if (!timeWindows.length) errors.timeWindows = 'Добавьте окно проведения.';
  function checkPeriod(period, path) {
    if (!(compareDateTimes(period.start, period.end) < 0)) errors[path] = 'Укажите начало и конец периода в правильном порядке.';
  }
  timeWindows.forEach((period, index) => {
    const path = `timeWindows.${index}`;
    checkPeriod(period, path);
    if (timeWindows.slice(0, index).some(other => compareDateTimes(period.start, other.end) < 0 && compareDateTimes(other.start, period.end) < 0)) {
      errors[path] = 'Окно пересекается с предыдущим. Измените даты или время.';
    }
  });
  if (form.schedule) Object.entries(form.schedule).forEach(([key, period]) => checkPeriod(period, `schedule.${key}`));

  const parameters = form.naturalPhenomenonParameters;
  if (!parameters.length) errors.naturalPhenomenonParameters = 'Добавьте параметр природного явления.';
  const seen = new Set();
  const pairs = parameters.map(({ key, value }, index) => {
    const name = key.trim();
    if (!name) errors[`parameter.${index}.key`] = 'Введите обозначение параметра.';
    else if (seen.has(name)) errors[`parameter.${index}.key`] = 'Это обозначение уже используется.';
    seen.add(name);
    if (!String(value).trim()) errors[`parameter.${index}.value`] = 'Введите значение параметра.';
    return [name, value];
  });

  const metrics = form.targetClimateMetrics;
  const metricEntries = [...new Set([...requiredMetrics, ...Object.keys(metrics)])].map(key => {
    const text = (metrics[key] ?? '').trim().replace(',', '.');
    const number = Number(text);
    if (!Object.hasOwn(metricNames, key)) errors[`metric.${key}`] = 'Удалите неизвестную метрику.';
    else if (!/^[+-]?(?:\d+(?:\.\d+)?|\.\d+)(?:e[+-]?\d+)?$/i.test(text) || !Number.isFinite(number)) errors[`metric.${key}`] = 'Введите число.';
    return [key, number];
  });
  if (Object.keys(errors).length) throw { validation: errors };
  return {
    seasonType: form.seasonType, targetTerritories, timeWindows, schedule: form.schedule,
    naturalPhenomenonParameters: Object.fromEntries(pairs), targetClimateMetrics: Object.fromEntries(metricEntries)
  };
}
