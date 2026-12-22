import { Link, NavLink } from 'react-router-dom';
import StatusPill from '../../components/StatusPill.jsx';
import { seasonTitle } from '../../components/seasonDisplay.js';
import { planPath, seasonLinks } from './seasonNavigation.js';

export default function PlanNavigation({ id, plan, actor, section }) {
  const root = planPath(id);
  const links = plan ? seasonLinks(plan, actor) : [];
  const current = links.findIndex(([segment]) => segment === section);
  const previous = current > 0 ? links[current - 1] : null;
  const next = section == null || current >= 0 ? links[current + 1] : null;
  return <div className="plan-navigation">
    <div className="plan-context">
      <nav className="button-row" aria-label="Расположение">
        <Link to="/">К списку сезонов</Link>
        {section && plan && <Link to={root}>К карточке сезона</Link>}
      </nav>
      {section && <p className="plan-title">{plan ? seasonTitle(plan) : 'План сезона'}</p>}
      {plan && <StatusPill status={plan.status} />}
    </div>
    {links.length > 0 && <nav className="plan-tabs" aria-label="Разделы сезона">
      {links.map(([segment, label]) => <NavLink key={segment} to={`${root}/${segment}`} end>{label}</NavLink>)}
    </nav>}
    {(previous || next) && <nav className="stage-neighbors" aria-label="Соседние разделы сезона">
      {previous && <Link to={`${root}/${previous[0]}`} aria-label={`Предыдущий раздел: ${previous[1]}`}>← {previous[1]}</Link>}
      {next && <Link to={`${root}/${next[0]}`} aria-label={`Следующий раздел: ${next[1]}`}>{next[1]} →</Link>}
    </nav>}
  </div>;
}
