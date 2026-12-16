import { useState } from 'react';
import { Link } from 'react-router-dom';
import { planPath } from './seasonNavigation.js';
import { useRead } from './useRead.js';

const metricNames = { TEMPERATURE: 'Температура', HUMIDITY: 'Влажность', POLLEN_DENSITY: 'Плотность пыльцы' };
const unitNames = { CELSIUS: '°C', PERCENT: '%', G_PER_M3: 'г/м³' };

export default function SeasonOverview({ id }) {
  const [refresh, setRefresh] = useState(0);
  const { data, error, loading } = useRead(`${planPath(id)}/dashboard`, refresh);
  if (loading) return <p role="status">Загрузка оперативной сводки…</p>;
  if (error) return <div className="card stack">
    <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить оперативную сводку.'}</p>
    <button type="button" onClick={() => setRefresh(refresh + 1)}>Повторить загрузку сводки</button>
  </div>;
  const incidents = data?.activeIncidents;
  const overdue = data?.overdueTasks;
  const metrics = data?.latestMetrics;
  return <section className="card dashboard-card stack" aria-label="Оперативная сводка">
    <div className="button-row wrap"><h2>Оперативная сводка</h2>
      <button type="button" onClick={() => setRefresh(refresh + 1)}>Обновить сводку</button></div>
    {data?.hasCriticalIncident && <div className="note rose" role="alert">
      <strong>Критическое операционное условие</strong>
      <p>Открыт критический инцидент. Готовность, запуск, активация и завершение сезона заблокированы.</p>
    </div>}
    <div className="catalog-grid">
      <section><h3>Активные инциденты</h3>
        {incidents?.items?.length ? <ul>{incidents.items.map((item) => <li key={item.id}>
          {item.severity} — {item.cause}
        </li>)}</ul> : <p>Открытых инцидентов нет.</p>}
        {incidents?.hasMore && <Link to={`${planPath(id)}/incidents`}>Все инциденты</Link>}
      </section>
      <section><h3>Просроченные задачи</h3>
        {overdue?.items?.length ? <ul>{overdue.items.map((item) => <li key={item.id}>{item.title}</li>)}</ul>
          : <p>Просроченных задач нет.</p>}
        {overdue?.hasMore && <Link to={`${planPath(id)}/tasks`}>Все задачи</Link>}
      </section>
      <section><h3>Последние метрики</h3>
        {metrics?.length ? <ul>{metrics.map(({ metric, assessment }) => <li key={metric.id}>
          {metricNames[metric.definition] ?? metric.definition}: {metric.value} {unitNames[metric.unit] ?? metric.unit}
          {assessment?.critical && <strong> — критическое отклонение</strong>}
        </li>)}</ul> : <p>Измерений пока нет.</p>}
      </section>
    </div>
  </section>;
}
