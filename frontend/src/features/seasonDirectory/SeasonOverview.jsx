import { useState } from 'react';
import { Link } from 'react-router-dom';
import { planPath, seasonLinks } from './seasonNavigation.js';
import { useRead } from './useRead.js';

const metricNames = { TEMPERATURE: 'Температура', HUMIDITY: 'Влажность', POLLEN_DENSITY: 'Плотность пыльцы' };
const unitNames = { CELSIUS: '°C', PERCENT: '%', G_PER_M3: 'г/м³' };
const severityNames = { CRITICAL: 'Критический', HIGH: 'Высокая важность', MEDIUM: 'Средняя важность', LOW: 'Низкая важность' };

export default function SeasonOverview({ plan, actor }) {
  const [refresh, setRefresh] = useState(0);
  const root = planPath(plan.id);
  const { data, error, loading } = useRead(`${root}/dashboard`, refresh);
  const paths = Object.fromEntries(seasonLinks(plan, actor).map(([segment]) => [segment, `${root}/${segment}`]));
  if (loading) return <p role="status">Загрузка оперативной сводки…</p>;
  if (error) return <div className="stack">
    <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить оперативную сводку.'}</p>
    <button type="button" onClick={() => setRefresh(refresh + 1)}>Повторить загрузку сводки</button>
  </div>;
  const incidents = data?.activeIncidents;
  const overdue = data?.overdueTasks;
  const metrics = data?.latestMetrics;
  return <>
    <div className="section-toolbar"><h2>Оперативная сводка</h2>
      <button type="button" onClick={() => setRefresh(refresh + 1)}>Обновить сводку</button></div>
    {data?.hasCriticalIncident && <div className="note rose" role="alert">
      <strong>Критический инцидент</strong>
      <p>Устраните инцидент, чтобы подтвердить готовность, запустить или завершить сезон.</p>
    </div>}
    <div className="catalog-grid">
      <section><h3>Активные инциденты</h3>
        {incidents?.items?.length ? <ul>{incidents.items.map((item) => <li key={item.id}>
          {severityNames[item.severity] && <strong>{severityNames[item.severity]}: </strong>}
          {paths.incidents ? <Link to={paths.incidents}>{item.cause}</Link> : item.cause}
        </li>)}</ul> : <p>Открытых инцидентов нет.</p>}
        {paths.incidents && <Link to={paths.incidents}>Все инциденты</Link>}
      </section>
      <section><h3>Просроченные задачи</h3>
        {overdue?.items?.length ? <ul>{overdue.items.map((item) => <li key={item.id}>{item.title}</li>)}</ul>
          : <p>Просроченных задач нет.</p>}
        {paths.tasks && <Link to={paths.tasks}>Все задачи</Link>}
      </section>
      <section><h3>Последние метрики</h3>
        {metrics?.length ? <ul>{metrics.map(({ metric, assessment }) => <li key={metric.id}>
          {metricNames[metric.definition] ?? 'Измерение'}: {metric.value} {unitNames[metric.unit]}
          {assessment?.critical && <strong> — критическое отклонение</strong>}
        </li>)}</ul> : <p>Измерений пока нет.</p>}
        {paths['climate-metrics'] && <Link to={paths['climate-metrics']}>К метрикам</Link>}
      </section>
    </div>
  </>;
}
