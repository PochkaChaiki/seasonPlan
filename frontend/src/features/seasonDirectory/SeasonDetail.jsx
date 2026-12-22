import { useState } from 'react';
import { Link } from 'react-router-dom';
import { seasonTitle } from '../../components/seasonDisplay.js';
import OverviewDisclosure from './OverviewDisclosure.jsx';
import PlanNavigation from './PlanNavigation.jsx';
import { canViewOverview, planPath } from './seasonNavigation.js';
import { useRead } from './useRead.js';

export default function SeasonDetail({ id, currentActor }) {
  const [refresh, setRefresh] = useState(0);
  const { data: plan, error, loading } = useRead(planPath(id), refresh);
  return <main className="page-shell season-detail">
    <header className="site-header"><h1>{seasonTitle(plan)}</h1></header>
    <PlanNavigation id={id} plan={plan} actor={currentActor} />
    {loading && <p role="status">Загрузка плана…</p>}
    {error && <section className="stack">
      <p className="note rose" role="alert">{error.message ?? 'Не удалось загрузить план.'}</p>
      <div className="button-row">
        {currentActor.roles.includes('FAIRY_PARTICIPANT') && <Link className="primary" to={`${planPath(id)}/tasks`}>Мои задачи сезона</Link>}
        <button type="button" onClick={() => setRefresh(refresh + 1)}>Повторить загрузку</button>
      </div>
    </section>}
    {plan?.approvalComment && <p className="note">Комментарий к решению: {plan.approvalComment}</p>}
    {plan && canViewOverview(plan, currentActor) && <OverviewDisclosure plan={plan} actor={currentActor} initiallyOpen />}
  </main>;
}
