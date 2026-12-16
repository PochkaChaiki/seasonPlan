import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import StatusPill from '../../components/StatusPill.jsx';
import SeasonOverview from './SeasonOverview.jsx';
import { canDiscoverPlans, canViewOverview, phaseNames, planPath, seasonLinks, seasonNames } from './seasonNavigation.js';
import { useRead } from './useRead.js';

const pageSize = 20;
const emptyFilters = { q: '', status: '', territory: '', user: '' };
const formatTime = (time) => new Date(time).toLocaleString('ru-RU');

function SeasonLink({ plan, segment, label }) {
  return <Link className="back-link" aria-label={`${label} плана ${plan.id}`} to={`${planPath(plan.id)}/${segment}`}>
    {label}
  </Link>;
}

function Notifications({ taskLinks }) {
  const [refresh, setRefresh] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setRefresh((value) => value + 1), 60_000);
    return () => clearInterval(timer);
  }, []);
  const { data: items, error, loading } = useRead('/notifications', refresh);
  return <section className="card dashboard-card" aria-label="Уведомления">
    <h2>Уведомления</h2>
    <button type="button" disabled={loading} onClick={() => setRefresh(refresh + 1)}>Обновить уведомления</button>
    {loading && <p role="status">Загрузка уведомлений…</p>}
    {error && <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить уведомления.'}</p>}
    {!loading && !error && !items?.length && <p>Уведомлений пока нет.</p>}
    {Array.isArray(items) && items.length > 0 && <ul className="notice-list">{items.map((item) => <li key={item.eventId}>
      {item.occurredAt && <time dateTime={item.occurredAt}>{formatTime(item.occurredAt)}</time>}
      <p>{item.message}</p>
      {item.seasonPlanId && <Link to={`${planPath(item.seasonPlanId)}${taskLinks || item.eventType?.startsWith('ASSIGNMENT_') ? '/tasks' : ''}`}
        aria-label={`Открыть план ${item.seasonPlanId}`}>Открыть план</Link>}
    </li>)}</ul>}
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

function ParticipantTaskLink() {
  const [input, setInput] = useState('');
  const id = input.trim();
  const valid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(id);
  return <section className="card dashboard-card stack" aria-label="Мои задачи">
    <h2>Мои задачи</h2>
    <p>Откройте задачи из уведомления или введите известный идентификатор сезона.</p>
    <label className="field">Идентификатор плана<input value={input} onChange={(event) => setInput(event.target.value)} /></label>
    {valid && <div><Link className="primary" to={`${planPath(id)}/tasks`}>Открыть задачи сезона</Link></div>}
    {id && !valid && <p className="note">Введите идентификатор в формате UUID.</p>}
  </section>;
}

export default function SeasonDirectory({ actor, focus }) {
  const initialFilters = { ...emptyFilters, status: ['incidents', 'climate-metrics'].includes(focus) ? 'ACTIVE' : '' };
  const [filters, setFilters] = useState(initialFilters);
  const [applied, setApplied] = useState(initialFilters);
  const [offset, setOffset] = useState(0);
  const [refresh, setRefresh] = useState(0);
  const [overviewId, setOverviewId] = useState('');
  const canDiscover = canDiscoverPlans(actor);
  const participantOnly = !canDiscover && actor.roles.includes('FAIRY_PARTICIPANT');
  const { data, error, loading } = useRead(canDiscover ? seasonSearch(applied, offset) : null, refresh);
  const plans = Array.isArray(data?.items) ? data.items : [];
  const openOverview = plans.find((plan) => plan.id === overviewId && canViewOverview(plan, actor));
  const update = (event) => setFilters({ ...filters, [event.target.name]: event.target.value });

  function search(event) {
    event.preventDefault();
    setApplied(filters);
    setOffset(0);
    setOverviewId('');
    setRefresh(refresh + 1);
  }

  return <main className="page-shell">
    <header className="site-header"><div><h1>Управление сезонами</h1>
      <p>{focus ? 'Выберите сезон, чтобы открыть нужный раздел.' : 'Найдите сезон, проверьте его состояние и перейдите к работе.'}</p></div>
      {actor.roles.includes('FAIRY_PLANNER') && <Link className="primary" to="/season-plans/new">Создать план</Link>}
    </header>
    {canDiscover && <section className="card dashboard-card stack" aria-label="Доступные планы сезона">
      <h2>Доступные планы сезона</h2>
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
        const shortcuts = links.filter(([segment]) => focus ? segment === focus : ['edit', 'review', 'preparation', 'pollen', 'climate-metrics', 'incidents'].includes(segment));
        return <li className="mini-item wrap" key={plan.id}>
          <div><strong>{seasonNames[plan.seasonType] ?? plan.seasonType}</strong><br />{plan.id}</div>
          <StatusPill status={plan.status} />
          <div className="button-row wrap">
            <Link className="back-link" aria-label={`Открыть план ${plan.id}`} to={planPath(plan.id)}>Открыть план</Link>
            {shortcuts.map(([segment, label]) => <SeasonLink key={segment} {...{ plan, segment, label }} />)}
            {!focus && canViewOverview(plan, actor) && <button type="button" aria-pressed={overviewId === plan.id}
              onClick={() => setOverviewId(overviewId === plan.id ? '' : plan.id)}>Сводка</button>}
          </div>
        </li>;
      })}</ul>}
      <div className="button-row">
        {offset > 0 && <button type="button" disabled={loading} onClick={() => setOffset(offset - pageSize)}>Предыдущая страница</button>}
        {data?.hasMore && <button type="button" onClick={() => setOffset(offset + pageSize)}>Следующая страница</button>}
      </div>
    </section>}
    {openOverview && <SeasonOverview id={openOverview.id} key={openOverview.id} />}
    {participantOnly && <ParticipantTaskLink />}
    <Notifications taskLinks={participantOnly} />
  </main>;
}
