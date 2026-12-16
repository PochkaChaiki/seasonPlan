import { useState } from 'react';
import { Link } from 'react-router-dom';
import StatusPill from '../../components/StatusPill.jsx';
import SeasonOverview from './SeasonOverview.jsx';
import { canViewOverview, planPath, seasonLinks, seasonNames } from './seasonNavigation.js';
import { useRead } from './useRead.js';

export default function SeasonDetail({ id, currentActor }) {
  const [refresh, setRefresh] = useState(0);
  const { data: plan, error, loading } = useRead(planPath(id), refresh);
  return <main className="page-shell">
    <header className="site-header"><div><h1>{plan ? `${seasonNames[plan.seasonType] ?? plan.seasonType} — план сезона` : 'План сезона'}</h1>
      <p>{id}</p></div><Link className="back-link" to="/">К списку сезонов</Link></header>
    {loading && <p role="status">Загрузка плана…</p>}
    {error && <section className="card stack">
      <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить план.'}</p>
      {currentActor.roles.includes('FAIRY_PARTICIPANT') && <Link to={`${planPath(id)}/tasks`}>Мои задачи сезона</Link>}
      <button type="button" onClick={() => setRefresh(refresh + 1)}>Повторить загрузку</button>
    </section>}
    {plan && !error && <>
      <section className="card stack"><div className="pill-row"><StatusPill status={plan.status} /></div>
        <p>Территории: {plan.targetTerritories?.join(', ') || 'не указаны'}</p>
        {plan.approvalComment && <p>Комментарий к решению: {plan.approvalComment}</p>}
        <nav className="button-row wrap" aria-label="Разделы сезона">
          {seasonLinks(plan, currentActor).map(([segment, label]) => <Link className="back-link"
            key={segment} to={`${planPath(id)}/${segment}`}>{label}</Link>)}
        </nav>
      </section>
      {canViewOverview(plan, currentActor) && <SeasonOverview id={id} />}
    </>}
  </main>;
}
