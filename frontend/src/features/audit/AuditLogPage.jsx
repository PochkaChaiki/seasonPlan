import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { auditActions, auditApi, auditErrorMessage } from './auditApi.js';

const emptyFilters = { seasonPlanId: '', objectId: '', actorId: '', action: '', from: '', to: '', limit: '50' };
const actionLabels = Object.fromEntries(auditActions);

export default function AuditLogPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? [];
  const actorKey = `${currentActor?.id ?? currentActor?.userId}:${roles.join(',')}`;
  if (!currentActor) return <main className="page-shell"><p role="alert">Войдите для просмотра журнала аудита.</p></main>;
  if (!roles.some((role) => ['CHIEF_GUARDIAN', 'FAIRY_PLANNER'].includes(role))) {
    return <main className="page-shell"><p role="alert">Недостаточно прав для просмотра журнала аудита.</p></main>;
  }
  return <AuditLogContent key={`${id ?? 'global'}:${actorKey}`} id={id} />;
}

function AuditLogContent({ id }) {
  const [filters, setFilters] = useState(emptyFilters);
  const [query, setQuery] = useState({ ...(id ? { seasonPlanId: id } : {}), limit: 50, offset: 0 });
  const [page, setPage] = useState(null);
  const [error, setError] = useState(null);
  const [validationError, setValidationError] = useState('');
  const [loading, setLoading] = useState(true);
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    let active = true;
    setLoading(true); setError(null); setPage(null);
    auditApi.search(query)
      .then((value) => { if (active) setPage(value); })
      .catch((reason) => { if (active) setError(reason); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [query, retry]);

  function update(key, value) { setFilters((current) => ({ ...current, [key]: value })); }

  function applyFilters(event) {
    event.preventDefault();
    const from = filters.from ? new Date(filters.from) : null;
    const to = filters.to ? new Date(filters.to) : null;
    if ((from && !Number.isFinite(from.getTime())) || (to && !Number.isFinite(to.getTime()))) {
      setValidationError('Введите корректную дату и время.'); return;
    }
    if (from && to && from >= to) {
      setValidationError('Начало периода должно быть раньше конца.'); return;
    }
    setValidationError('');
    setQuery({
      seasonPlanId: id ?? filters.seasonPlanId.trim(),
      objectId: filters.objectId.trim(), actorId: filters.actorId.trim(), action: filters.action,
      from: from?.toISOString(), to: to?.toISOString(), limit: Number(filters.limit), offset: 0
    });
  }

  return <main className="page-shell">
    <header className="site-header"><div><h1>Журнал аудита</h1>
      <p>{id ? `План сезона: ${id}` : 'Все доступные записи'}</p></div></header>
    <p>Только чтение. Видимость записей, порядок и фильтры проверяет сервер. Указанное время фильтров — местное; сервер получает UTC.</p>
    <section className="card"><h2>Фильтры</h2>
      <form className="stack" onSubmit={applyFilters}>
        <fieldset disabled={loading}>
          {!id && <label className="field">План сезона<input value={filters.seasonPlanId} onChange={(event) => update('seasonPlanId', event.target.value)}
            pattern="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}" title="UUID плана сезона" /></label>}
          <label className="field">Объект<input maxLength={200} value={filters.objectId} onChange={(event) => update('objectId', event.target.value)} /></label>
          <label className="field">Пользователь<input maxLength={120} value={filters.actorId} onChange={(event) => update('actorId', event.target.value)} /></label>
          <label className="field">Действие<select value={filters.action} onChange={(event) => update('action', event.target.value)}>
            <option value="">Все действия</option>
            {auditActions.map(([value, label]) => <option key={value} value={value}>{label} ({value})</option>)}
          </select></label>
          <label className="field">С даты<input type="datetime-local" min="0001-01-01T00:00" max="9999-12-31T23:59" value={filters.from} onChange={(event) => update('from', event.target.value)} /></label>
          <label className="field">До даты<input type="datetime-local" min="0001-01-01T00:00" max="9999-12-31T23:59" value={filters.to} onChange={(event) => update('to', event.target.value)} /></label>
          <label className="field">Записей на странице<select value={filters.limit} onChange={(event) => update('limit', event.target.value)}>
            {[25, 50, 100].map((limit) => <option key={limit} value={limit}>{limit}</option>)}
          </select></label>
          <button type="submit">Применить фильтры</button>
        </fieldset>
      </form>
    </section>
    {validationError && <p role="alert" className="field-errors">{validationError}</p>}
    {error && <div role="alert" className="field-errors"><p>{auditErrorMessage(error)}</p>
      {Object.entries(error.errors ?? {}).map(([field, messages]) => <p key={field}>{field}: {(Array.isArray(messages) ? messages : [messages]).map(String).join('; ')}</p>)}
    </div>}
    {error && <button type="button" disabled={loading} onClick={() => setRetry((value) => value + 1)}>Повторить загрузку</button>}
    {loading && <p role="status">Загрузка журнала…</p>}
    {page && <section className="card"><h2>Записи аудита</h2>
      {page.items.length ? <div style={{ overflowX: 'auto' }}><table>
        <thead><tr>{['Дата и время (UTC)', 'Пользователь', 'Действие', 'План', 'Объект', 'Детали', 'Хеш данных'].map((label) => <th key={label} scope="col">{label}</th>)}</tr></thead>
        <tbody>{page.items.map((item) => <tr key={item.id}>
          <td><time dateTime={item.createdAt}>{item.createdAt}</time></td><td>{item.actorId}</td>
          <td>{actionLabels[item.action] ?? item.action}<br /><small>{item.action}</small></td>
          <td>{item.seasonPlanId ?? '—'}</td><td>{item.objectId ?? '—'}</td>
          <td>{item.comment ?? '—'}</td><td>{item.payloadHash ?? '—'}</td>
        </tr>)}</tbody>
      </table></div> : <p>Записей нет.</p>}
      <p>Смещение: {query.offset}. Получено записей: {page.items.length}.</p>
    </section>}
    <nav className="button-row" aria-label="Страницы журнала">
      <button type="button" disabled={loading || query.offset === 0}
        onClick={() => setQuery((value) => ({ ...value, offset: Math.max(0, value.offset - value.limit) }))}>Предыдущая страница</button>
      <button type="button" disabled={loading || !page?.hasMore || query.offset + query.limit > 100000}
        onClick={() => setQuery((value) => ({ ...value, offset: value.offset + value.limit }))}>Следующая страница</button>
    </nav>
    {page?.hasMore && query.offset + query.limit > 100000 && <p>Достигнут предел пагинации. Уточните фильтры.</p>}
  </main>;
}
