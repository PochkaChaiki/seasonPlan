import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { seasonNames } from '../../components/seasonDisplay.js';
import { roleNames } from '../seasonDirectory/seasonNavigation.js';
import ReportError from './ReportError.jsx';

const metricLabels = {
  temperature: 'Температура', humidity: 'Влажность', pollen_density: 'Плотность пыльцы', migration_index: 'Индекс миграции'
};
const metricUnits = { temperature: '°C', humidity: '%', pollen_density: 'г/м³' };
const severityLabels = { LOW: 'Низкая', MEDIUM: 'Средняя', HIGH: 'Высокая', CRITICAL: 'Критическая' };
const incidentTypes = { RITUAL: 'Ритуал', POLLEN: 'Пыльца', CLIMATE: 'Климат', ASSIGNMENT: 'Назначение', SECURITY: 'Безопасность' };
const workStatuses = { OPEN: 'Открыт', IN_PROGRESS: 'В работе', RESOLVED: 'Устранён', CLOSED: 'Закрыт', DONE: 'Выполнено', CANCELLED: 'Отменено' };
const ritualResults = { SUCCESS: 'Успешно', FAILED: 'Неудачно' };
const ritualRoles = { RITUAL_LEAD: 'Ведущий ритуала', SUPPORT: 'Помощник' };
const phenomenaLabels = { bloom: 'Цветение', blooming: 'Цветение', migration: 'Миграция' };
const phenomenaValues = { early: 'Раннее', late: 'Позднее' };
const unitLabels = { G: 'г', GRAMS: 'г', PERCENT: '%', CELSIUS: '°C', G_PER_M3: 'г/м³' };
const numberFormat = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 20 });

function label(labels, key, fallback) {
  return Object.hasOwn(labels, key) ? labels[key] : fallback;
}

function number(value, unit) {
  return typeof value === 'number' && Number.isFinite(value)
    ? `${numberFormat.format(value)}${unit ? ` ${unit}` : ''}` : '—';
}

function Table({ columns, rows }) {
  if (!rows.length) return <p>Нет данных.</p>;
  return <table className="table report-table">
    <thead><tr>{columns.map((column) => <th key={column} scope="col">{column}</th>)}</tr></thead>
    <tbody>{rows.map(({ key, cells }) => <tr key={key}>
      {cells.map((cell, index) => <td key={columns[index]}>{cell}</td>)}
    </tr>)}</tbody>
  </table>;
}

function EvidenceGroup({ title, children }) {
  return <details className="report-evidence-group"><summary>{title}</summary>{children}</details>;
}

function Participation({ participants }) {
  if (!participants?.length) return '—';
  return <ul className="report-participants">{participants.map((participant, index) => <li key={participant.assignmentId ?? index}>
    {label(roleNames, participant.role, label(ritualRoles, participant.role, 'Участник'))}
    {participant.confirmedAt && <> · <time dateTime={participant.confirmedAt}>{formatDateTime(participant.confirmedAt)}</time></>}
  </li>)}</ul>;
}

export function ReportSnapshot({ snapshot }) {
  const pollen = [
    { key: 'reserved', cells: ['В резерве', number(snapshot.pollen?.confirmedGrams, 'г')] },
    { key: 'actual', cells: ['Израсходовано', number(snapshot.pollen?.actualGrams, 'г')] }
  ].filter(({ cells }) => cells[1] !== '—');
  return <details className="report-disclosure">
    <summary>Данные отчёта</summary>
    <p>Сезон: {label(seasonNames, snapshot.seasonType, 'Не указан')}</p>
    <EvidenceGroup title="Территории">
      {snapshot.territories?.length ? <ul>{snapshot.territories.map((name, index) => <li key={index}>{name}</li>)}</ul> : <p>Нет данных.</p>}
    </EvidenceGroup>
    <EvidenceGroup title="Природные явления">
      <Table columns={['Явление', 'Значение']} rows={Object.entries(snapshot.phenomena ?? {}).map(([key, value]) => ({
        key, cells: [label(phenomenaLabels, key, key), label(phenomenaValues, value, value)]
      }))} />
    </EvidenceGroup>
    <EvidenceGroup title="Целевые метрики">
      <Table columns={['Метрика', 'Цель']} rows={Object.entries(snapshot.targets ?? {}).map(([key, value]) => ({
        key, cells: [label(metricLabels, key, 'Другая метрика'), number(value, metricUnits[key])]
      }))} />
    </EvidenceGroup>
    <EvidenceGroup title="Задачи и участие">
      <Table columns={['Задача', 'Итог', 'Участие']} rows={(snapshot.tasks ?? []).map((task) => ({
        key: task.id, cells: [task.title, task.completed ? 'Выполнена' : 'Не выполнена', <Participation key="participation" participants={task.participants} />]
      }))} />
    </EvidenceGroup>
    <EvidenceGroup title="Метрики и отклонения">
      <Table columns={['Метрика', 'Факт / цель', 'Отклонение']} rows={(snapshot.metrics ?? []).map((metric) => {
        const key = String(metric.definition?.key ?? metric.definition ?? '').toLowerCase();
        return { key: metric.id, cells: [
          <>{label(metricLabels, key, 'Другая метрика')}{metric.observedAt && <small>{formatDateTime(metric.observedAt)}</small>}</>,
          `${number(metric.value, metricUnits[key])} / ${number(metric.target, metricUnits[key])}`,
          <>{number(metric.deviationScore)}{metric.classification?.critical && <small>Критическое</small>}</>
        ] };
      })} />
    </EvidenceGroup>
    <EvidenceGroup title="Инциденты">
      <Table columns={['Инцидент', 'Тяжесть', 'Состояние']} rows={(snapshot.incidents ?? []).map((incident) => ({
        key: incident.id, cells: [
          <>{label(incidentTypes, incident.type, 'Инцидент')}{incident.cause && <small>{incident.cause}</small>}{incident.consequences && <small>{incident.consequences}</small>}</>,
          label(severityLabels, incident.severity, '—'), label(workStatuses, incident.status, 'Неизвестно')
        ]
      }))} />
    </EvidenceGroup>
    <EvidenceGroup title="Корректирующие действия">
      <Table columns={['Действие', 'Состояние', 'Срок']} rows={(snapshot.actions ?? []).map((action) => ({
        key: action.id, cells: [
          <>{action.description}{action.cancellationReason && <small>{action.cancellationReason}</small>}</>,
          label(workStatuses, action.status, 'Неизвестно'), formatDateTime(action.deadline)
        ]
      }))} />
    </EvidenceGroup>
    <EvidenceGroup title="Ритуалы">
      <Table columns={['Попытка', 'Итог', 'Завершение']} rows={(snapshot.rituals ?? []).map((ritual) => ({
        key: ritual.id, cells: [ritual.attempt ?? '—', label(ritualResults, ritual.result, 'Не завершён'), formatDateTime(ritual.completedAt)]
      }))} />
    </EvidenceGroup>
    <EvidenceGroup title="Расход пыльцы"><Table columns={['Показатель', 'Значение']} rows={pollen} /></EvidenceGroup>
  </details>;
}

function Result({ title, unavailable, result, children }) {
  return <details className="report-disclosure">
    <summary>{title}</summary>
    {!result && <p role="status">Загрузка…</p>}
    {result?.error?.code === 'REPORT_POLICY_UNAVAILABLE' ? <p>{unavailable}</p>
      : result?.error ? <ReportError error={result.error} /> : result && children}
  </details>;
}

const kpiLabels = {
  pollenVariance: 'Отклонение расхода пыльцы, г', consumptionRatio: 'Доля израсходованной пыльцы',
  meanDeviation: 'Среднее отклонение', criticalDeviationCount: 'Критические отклонения', ritualSuccessRate: 'Доля успешных ритуалов'
};

export function ReportKpis({ result }) {
  const values = result?.value;
  const rows = Object.entries(kpiLabels).filter(([key]) => values?.[key] != null)
    .map(([key, name]) => ({ key, cells: [name, number(values[key])] }));
  for (const [key, count] of Object.entries(values?.incidentCounts ?? {})) {
    rows.push({ key, cells: [`Инциденты: ${label(severityLabels, key, 'прочие').toLowerCase()}`, number(count)] });
  }
  return <Result title="Итоговые показатели" unavailable="Показатели пока недоступны." result={result}>
    <Table columns={['Показатель', 'Значение']} rows={rows} />
    {values?.roleKpis.length > 0 && <>
      <h3>Показатели по ролям</h3>
      <Table columns={['Роль', 'Показатель', 'Значение']} rows={values.roleKpis.map((item, index) => ({
        key: index, cells: [label(roleNames, item.role, 'Другая роль'), label(kpiLabels, item.key, item.key), number(item.value, label(unitLabels, item.unit, item.unit))]
      }))} />
    </>}
  </Result>;
}

export function ReportComparison({ result }) {
  return <Result title="Сравнение сезонов" unavailable="Сравнение пока недоступно." result={result}>
    {result?.value?.length ? <Table columns={['Отчёт', 'Версия', 'Утверждён']} rows={result.value.map((report) => ({
      key: report.id, cells: [report.title, report.version, formatDateTime(report.approvedAt)]
    }))} /> : <p>Нет сезонов для сравнения.</p>}
  </Result>;
}
