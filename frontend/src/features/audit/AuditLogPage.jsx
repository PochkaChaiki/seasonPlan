import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { auditActions, auditApi, auditErrorMessage } from './auditApi.js';
import './auditLog.css';

const emptyFilters = { seasonPlanId: '', objectId: '', actorId: '', action: '', period: { start: '', end: '' }, limit: '50' };
const planIdPattern = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const filterErrors = {
  seasonPlanId: 'Проверьте код плана сезона.', objectId: 'Сократите код объекта до 200 символов.',
  actorId: 'Сократите имя или код пользователя до 120 символов.', action: 'Выберите действие из списка.',
  from: 'Проверьте начало периода.', to: 'Проверьте конец периода.', limit: 'Выберите число записей из списка.'
};
const actionLabels = Object.fromEntries(auditActions);
const uuid = '[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}';
const launchSanctionComment = new RegExp(`^approval=${uuid} revision=(\\d+)$`, 'i');
const calendarRenewalComment = new RegExp(`^approval=${uuid} previous=${uuid} policy=.+$`, 'i');

export default function AuditLogPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? [];
  const actorKey = `${currentActor?.id ?? currentActor?.userId}:${roles.join(',')}`;
  if (!currentActor) return <main className="page-shell"><p role="alert">Войдите для просмотра журнала аудита.</p></main>;
  if (!roles.some((role) => ['CHIEF_GUARDIAN', 'FAIRY_PLANNER'].includes(role))) {
    return <main className="page-shell"><p role="alert">Недостаточно прав для просмотра журнала аудита.</p></main>;
  }
  return <AuditLogContent key={`${id ?? 'global'}:${actorKey}`} id={id} currentActor={currentActor} />;
}

function AuditLogContent({ id, currentActor }) {
  const [filters, setFilters] = useState(emptyFilters);
  const [query, setQuery] = useState({ ...(id ? { seasonPlanId: id } : {}), limit: 50, offset: 0 });
  const [page, setPage] = useState(null);
  const [error, setError] = useState(null);
  const [validationError, setValidationError] = useState({});
  const [loading, setLoading] = useState(true);
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    let active = true;
    auditApi.search(query)
      .then((value) => { if (active) setPage(value); })
      .catch((reason) => { if (active) setError(reason); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [query, retry]);

  function resetResult() {
    setLoading(true); setError(null); setPage(null);
  }

  function changePage(offset) {
    resetResult();
    setQuery((value) => ({ ...value, offset }));
  }

  function update(key, value) {
    setFilters((current) => ({ ...current, [key]: value }));
    setValidationError({});
  }

  function applyFilters(event) {
    event.preventDefault();
    const seasonPlanId = id ?? filters.seasonPlanId.trim();
    if (!id && seasonPlanId && !planIdPattern.test(seasonPlanId)) {
      setValidationError({ seasonPlanId: 'Проверьте код плана сезона.' });
      return;
    }
    const from = filters.period.start ? new Date(filters.period.start) : null;
    const to = filters.period.end ? new Date(filters.period.end) : null;
    if (from && to && from >= to) {
      setValidationError({ period: 'Конец периода по местному времени должен быть позже начала.' });
      return;
    }
    setValidationError({});
    resetResult();
    setQuery({
      seasonPlanId, objectId: filters.objectId.trim(), actorId: filters.actorId.trim(), action: filters.action,
      from: from?.toISOString(), to: to?.toISOString(), limit: Number(filters.limit), offset: 0
    });
  }

  return <main className="page-shell audit-log">
    <header className="site-header"><div><h1>Журнал аудита</h1>
      <p>{id ? 'Записи по сезону' : 'Все доступные записи'}</p></div></header>
    <details className="audit-filters">
      <summary>Фильтры</summary>
      <form onSubmit={applyFilters}>
        <fieldset className="audit-filter-set" aria-label="Фильтры журнала" disabled={loading}>
          <label className="field">Действие<select value={filters.action} onChange={(event) => update('action', event.target.value)}>
            <option value="">Все действия</option>
            {auditActions.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
          <DateTimePeriod label="Период (местное время)" value={filters.period} onChange={(value) => update('period', value)}
            invalid={Boolean(validationError.period)} />
          {validationError.period && <p className="audit-validation" role="alert">{validationError.period}</p>}
          <div className="audit-filter-fields">
            {!id && <div className="field"><label htmlFor="audit-plan">План сезона</label>
              <input id="audit-plan" value={filters.seasonPlanId} maxLength={36}
              aria-invalid={Boolean(validationError.seasonPlanId) || undefined}
              aria-describedby={validationError.seasonPlanId ? 'audit-plan-error' : 'audit-plan-hint'}
              onChange={(event) => update('seasonPlanId', event.target.value)} />
              <small id="audit-plan-hint">Код плана</small>
              {validationError.seasonPlanId && <small id="audit-plan-error" className="audit-validation" role="alert">{validationError.seasonPlanId}</small>}
            </div>}
            <label className="field">Объект<input maxLength={200} value={filters.objectId} onChange={(event) => update('objectId', event.target.value)} /></label>
            <label className="field">Пользователь<input maxLength={120} value={filters.actorId} onChange={(event) => update('actorId', event.target.value)} /></label>
            <label className="field">Записей на странице<select value={filters.limit} onChange={(event) => update('limit', event.target.value)}>
              {[25, 50, 100].map((limit) => <option key={limit} value={limit}>{limit}</option>)}
            </select></label>
          </div>
          <button type="submit" className="primary">Применить фильтры</button>
        </fieldset>
      </form>
    </details>
    {error && <div role="alert" className="field-errors"><p>{auditErrorMessage(error)}</p>
      {Object.keys(error.errors ?? {}).filter((field) => Object.hasOwn(filterErrors, field))
        .map((field) => <p key={field}>{filterErrors[field]}</p>)}
    </div>}
    {error && <button type="button" disabled={loading} onClick={() => { resetResult(); setRetry((value) => value + 1); }}>Повторить загрузку</button>}
    {loading && <p role="status">Загрузка журнала…</p>}
    {page && <section aria-label="Записи аудита" className="audit-records">
      {page.items.length ? <ol>
        {page.items.map((item) => {
          const comment = auditComment(item);
          return <li key={item.id}>
            <div className="audit-record-meta">
              <time dateTime={item.createdAt}>{formatDateTime(item.createdAt, { seconds: true })}</time>
              <span>{actorLabel(item.actorId, currentActor)}</span>
            </div>
            <div className="audit-record-body">
              <strong>{Object.hasOwn(actionLabels, item.action) ? actionLabels[item.action] : 'Другое действие'}</strong>
              {comment && <p>{comment}</p>}
            </div>
          </li>;
        })}
      </ol> : <p>Записей нет.</p>}
    </section>}
    <nav className="button-row audit-pagination" aria-label="Страницы журнала">
      <button type="button" disabled={loading || query.offset === 0}
        onClick={() => changePage(Math.max(0, query.offset - query.limit))}>Предыдущая страница</button>
      <button type="button" disabled={loading || !page?.hasMore || query.offset + query.limit > 100000}
        onClick={() => changePage(query.offset + query.limit)}>Следующая страница</button>
    </nav>
    {page?.hasMore && query.offset + query.limit > 100000 && <p>Уточните фильтры, чтобы увидеть более ранние записи.</p>}
  </main>;
}

function actorLabel(actorId, currentActor) {
  if (!actorId) return 'Пользователь не указан';
  if (actorId === 'system') return 'Система';
  if ([currentActor.id, currentActor.userId, currentActor.username].includes(actorId)) {
    return currentActor.displayName || currentActor.username || 'Вы';
  }
  return planIdPattern.test(actorId) ? 'Другой пользователь' : actorId;
}

function auditComment({ action, comment }) {
  if (action === 'RITUAL_LAUNCH_SANCTIONED') {
    const revision = launchSanctionComment.exec(comment)?.[1];
    if (revision) return `Санкция выдана для версии плана ${revision}.`;
  }
  if (action === 'SEASON_CALENDAR_RENEWED' && calendarRenewalComment.test(comment)) {
    return 'Календарное подтверждение заменено.';
  }
  if (action === 'WORK_PARTICIPANT_PROFILE_UPDATED') {
    if (comment === 'Participant profile updated') return 'Координатор обновил данные участника.';
    if (comment === 'Own participant talents updated') return 'Участник обновил свои таланты.';
  }
  return comment;
}
