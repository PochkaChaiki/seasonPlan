import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import StatusPill from '../../components/StatusPill.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { phaseNames, seasonTitle } from '../../components/seasonDisplay.js';
import WorkShortcuts from '../tasks/WorkShortcuts.jsx';
import OverviewDisclosure from './OverviewDisclosure.jsx';
import { canDiscoverPlans, canViewOverview, planPath, seasonLinks } from './seasonNavigation.js';
import { useRead } from './useRead.js';

const pageSize = 20;
const emptyFilters = { q: '', status: '', territory: '', user: '' };

function noticeMessage(item) {
  if (item.eventType === 'ASSIGNMENT_CONFIRMATION_REQUESTED') {
    if (item.message === 'A task assignment was proposed for your confirmation') return 'Подтвердите назначение в задачах сезона.';
    if (item.message === 'A task assignment was proposed without a linked participant account') return 'Привяжите учётную запись участника, чтобы он мог подтвердить назначение.';
  }
  if (item.eventType === 'SEASON_PLAN_SUBMITTED' && item.message === 'Season plan submitted for approval') return 'План отправлен на согласование.';
  return item.message;
}

function Notifications({ taskLinks }) {
  const [refresh, setRefresh] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setRefresh((value) => value + 1), 60_000);
    return () => clearInterval(timer);
  }, []);
  const { data: items, error, loading } = useRead('/notifications', refresh);
  return <section className="card dashboard-card" aria-label="Уведомления">
    <div className="section-toolbar"><h2>Уведомления</h2>
      <button type="button" disabled={loading} onClick={() => setRefresh(refresh + 1)}>Обновить уведомления</button></div>
    {loading && <p role="status">Загрузка уведомлений…</p>}
    {error && <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить уведомления.'}</p>}
    {!loading && !error && !items?.length && <p>Уведомлений пока нет.</p>}
    {Array.isArray(items) && items.length > 0 && <ul className="notice-list">{items.map((item) => {
      const taskLink = taskLinks || item.eventType?.startsWith('ASSIGNMENT_');
      return <li key={item.eventId}>
        {item.occurredAt && <time dateTime={item.occurredAt}>{formatDateTime(item.occurredAt)}</time>}
        <p>{noticeMessage(item)}</p>
        {item.seasonPlanId && <Link to={`${planPath(item.seasonPlanId)}${taskLink ? '/tasks' : ''}`}>
          {taskLink ? 'Открыть задачи сезона' : 'Открыть план'}</Link>}
      </li>;
    })}</ul>}
  </section>;
}

function seasonSearch(filters, offset) {
  const query = new URLSearchParams();
  for (const [field, value] of Object.entries(filters)) {
    if (value.trim()) query.set(field, value.trim());
  }
  query.set('limit', pageSize);
  query.set('offset', offset);
  return `/season-plans/search?${query}`;
}

export default function SeasonDirectory({ actor, focus }) {
  const initialFilters = { ...emptyFilters, status: ['incidents', 'climate-metrics'].includes(focus) ? 'ACTIVE' : '' };
  const [filters, setFilters] = useState(initialFilters);
  const [applied, setApplied] = useState(initialFilters);
  const [offset, setOffset] = useState(0);
  const [refresh, setRefresh] = useState(0);
  const canDiscover = canDiscoverPlans(actor);
  const participantOnly = !canDiscover && actor.roles.includes('FAIRY_PARTICIPANT');
  const { data, error, loading } = useRead(canDiscover ? seasonSearch(applied, offset) : null, refresh);
  const plans = Array.isArray(data?.items) ? data.items : [];
  const update = (event) => setFilters({ ...filters, [event.target.name]: event.target.value });

  function search(event) {
    event.preventDefault();
    setApplied(filters);
    setOffset(0);
    setRefresh(refresh + 1);
  }

  return <main className="page-shell">
    <header className="site-header"><h1>Управление сезонами</h1>
      {actor.roles.includes('FAIRY_PLANNER') && <Link className="primary" to="/season-plans/new">Создать план</Link>}
    </header>
    {!focus && <WorkShortcuts participant={actor.roles.includes('FAIRY_PARTICIPANT')} coordinator={actor.roles.includes('TALENT_COORDINATOR')} />}
    {canDiscover && <section className="card dashboard-card stack" aria-label="Доступные планы сезона">
      <form className="stack" onSubmit={search}>
        <div className="season-filters">
          <label className="field">Поиск<input name="q" maxLength={80} value={filters.q} onChange={update} /></label>
          <label className="field">Статус<select name="status" value={filters.status} onChange={update}>
            <option value="">Все статусы</option>
            {Object.entries(phaseNames).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select></label>
          <label className="field">Территория<input name="territory" maxLength={160} value={filters.territory} onChange={update} /></label>
          <label className="field">Автор<input name="user" maxLength={120} value={filters.user} onChange={update} /></label>
        </div>
        <div className="button-row"><button type="submit" disabled={loading}>Найти сезоны</button></div>
      </form>
      {loading && <p role="status">Загрузка планов…</p>}
      {error && <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить планы.'}</p>}
      {!loading && !error && !plans.length && <p>Планы не найдены.</p>}
      {plans.length > 0 && <ul className="mini-list plan-list">{plans.map((plan) => {
        const links = seasonLinks(plan, actor);
        const created = formatDateTime(plan.createdAt, { seconds: true });
        const shortcuts = links.filter(([segment]) => focus ? segment === focus
          : ['edit', 'review', 'preparation', 'pollen', 'tasks'].includes(segment));
        return <li className="plan-list-item" key={plan.id}>
          <div className="section-toolbar">
            <h2><Link to={planPath(plan.id)}>{seasonTitle(plan)}
              {created !== '—' && <> · создан <time dateTime={plan.createdAt}>{created}</time></>}
            </Link></h2>
            <StatusPill status={plan.status} />
          </div>
          <div className="button-row directory-shortcuts">
            {shortcuts.map(([segment, label]) => <Link key={segment} to={`${planPath(plan.id)}/${segment}`}>{label}</Link>)}
          </div>
          {!focus && canViewOverview(plan, actor) && <OverviewDisclosure plan={plan} actor={actor} />}
        </li>;
      })}</ul>}
      {(offset > 0 || data?.hasMore) && <div className="button-row">
        {offset > 0 && <button type="button" disabled={loading} onClick={() => setOffset(offset - pageSize)}>Предыдущая страница</button>}
        {data?.hasMore && <button type="button" onClick={() => setOffset(offset + pageSize)}>Следующая страница</button>}
      </div>}
    </section>}
    {participantOnly && <p>Откройте задачи сезона по ссылке из уведомления или по полученной ссылке.</p>}
    <Notifications taskLinks={participantOnly} />
  </main>;
}
