import { Link } from 'react-router-dom';
import StatusPill from './StatusPill.jsx';

const steps = ['Планирование сезона', 'Согласование сезонного плана', 'Подготовка сезона к запуску',
  'Выполнение и контроль', 'Завершение и архив'];

export default function AppShell({ title, subtitle, activeStep, plan, children }) {
  return <div className="page-shell">
    <header className="site-header">
      <div><h1>{title}</h1>{subtitle && <p>{subtitle}</p>}</div>
      <div className="button-row wrap">
        {plan?.id && <Link className="back-link" to={`/season-plans/${encodeURIComponent(plan.id)}`}>К карточке сезона</Link>}
        <Link className="back-link" to="/">К списку сезонов</Link>
      </div>
    </header>
    <section className="screen">
      <aside className="sidebar">
        <div className="brand"><h2>Этапы работы</h2></div>
        <ol className="menu season-steps" aria-label="Жизненный цикл">
          {steps.map((step, index) => <li key={step} aria-current={activeStep === index + 1 ? 'step' : undefined}
            className={`menu-item ${activeStep === index + 1 ? 'active' : ''}`}>{index + 1}. {step}</li>)}
        </ol>
      </aside>
      <main className="main">
        <div className="topbar">
          <p>План: {plan?.id ?? 'не сохранён'}</p><StatusPill status={plan?.status} />
        </div>
        {children}
      </main>
    </section>
  </div>;
}
