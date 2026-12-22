import { useContext, useEffect } from 'react';
import { Link } from 'react-router-dom';
import { PlanWorkspaceContext } from './PlanWorkspaceContext.js';
import StatusPill from './StatusPill.jsx';

export default function AppShell({ title, subtitle, plan, actions, backLink, children }) {
  const showPlan = useContext(PlanWorkspaceContext);
  useEffect(() => {
    if (showPlan && plan?.id && plan.status) showPlan(plan);
  }, [plan, showPlan]);
  return <main className="page-shell">
    <header className="site-header">
      <div><h1>{title}</h1>{subtitle && <p>{subtitle}</p>}</div>
      {(actions || !showPlan) && <div className="button-row">
        {actions}
        {!showPlan && plan?.id && <Link className="back-link" to={`/season-plans/${encodeURIComponent(plan.id)}`}>К карточке сезона</Link>}
        {!showPlan && (backLink ?? <Link className="back-link" to="/">К списку сезонов</Link>)}
      </div>}
    </header>
    {!showPlan && plan?.status && <div className="pill-row"><StatusPill status={plan.status} /></div>}
    {children}
  </main>;
}
