import { useState } from 'react';
import { PlanWorkspaceContext } from '../../components/PlanWorkspaceContext.js';
import PlanNavigation from './PlanNavigation.jsx';
import { canDiscoverPlans, planPath } from './seasonNavigation.js';
import { useRead } from './useRead.js';

export default function PlanWorkspace({ id, section, actor, children }) {
  const [refresh, setRefresh] = useState(0);
  const [featurePlan, setFeaturePlan] = useState(null);
  // Participant-only task access is independent of permission to read the plan.
  const { data, error } = useRead(canDiscoverPlans(actor) ? planPath(id) : null, refresh);
  const plan = featurePlan?.id === id ? featurePlan : data;
  const retryable = !plan && error && (!error.status || error.status >= 500);
  return <PlanWorkspaceContext.Provider value={setFeaturePlan}>
    <div className="page-shell plan-workspace-nav">
      <PlanNavigation id={id} plan={plan} actor={actor} section={section} />
      {retryable && <div className="button-row plan-nav-retry">
        <p role="alert">Не удалось загрузить разделы сезона.</p>
        <button type="button" onClick={() => setRefresh(refresh + 1)}>Повторить загрузку разделов</button>
      </div>}
    </div>
    {children}
  </PlanWorkspaceContext.Provider>;
}
