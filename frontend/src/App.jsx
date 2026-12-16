import { useState } from 'react';
import { Link, Route, Routes, useParams } from 'react-router-dom';
import { useAuth } from './auth/AuthContext.js';
import { AuthProvider } from './auth/AuthProvider.jsx';
import LoginPage from './auth/LoginPage.jsx';
import ProfileSecurityPage from './auth/ProfileSecurityPage.jsx';
import UserRegistrationPage from './auth/UserRegistrationPage.jsx';
import AuditLogPage from './features/audit/AuditLogPage.jsx';
import ClimateMetricsPage from './features/operations/ClimateMetricsPage.jsx';
import IncidentsPage from './features/operations/IncidentsPage.jsx';
import PollenPage from './features/pollen/PollenPage.jsx';
import PreparationPage from './features/preparation/PreparationPage.jsx';
import PlanReviewPage from './features/planReview/PlanReviewPage.jsx';
import ReportsPage from './features/reporting/ReportsPage.jsx';
import RitualPage from './features/ritual/RitualPage.jsx';
import SeasonDetail from './features/seasonDirectory/SeasonDetail.jsx';
import SeasonDirectory from './features/seasonDirectory/SeasonDirectory.jsx';
import { canAudit, roleNames } from './features/seasonDirectory/seasonNavigation.js';
import SeasonPlanningPage from './features/seasonPlanning/SeasonPlanningPage.jsx';
import TasksPage from './features/tasks/TasksPage.jsx';
import './styles/global.css';

function RouteMessage({ title, children }) {
  return <main className="page-shell"><section className="card compact">
    <h1>{title}</h1>
    <p>{children}</p>
    <Link className="back-link" to="/">На главную</Link>
  </section></main>;
}

function PlanRoute({ page: Page, actor }) {
  const { id } = useParams();
  return <Page key={id} id={id} currentActor={actor} />;
}

function Workspace({ user, logout }) {
  const [logoutPending, setLogoutPending] = useState(false);
  const [logoutError, setLogoutError] = useState(false);
  async function endSession() {
    setLogoutPending(true);
    setLogoutError(false);
    try { await logout(); }
    catch { setLogoutError(true); }
    finally { setLogoutPending(false); }
  }
  const planner = user.roles.includes('FAIRY_PLANNER');
  const denied = <RouteMessage title="Доступ запрещен">У вас нет прав для этого раздела.</RouteMessage>;
  return <>
    <header className="auth-bar">
      <Link className="workspace-brand" to="/">Долина Фей</Link>
      <span>{user.displayName} · {user.roles.map((role) => roleNames[role] ?? role).join(', ')}</span>
      <nav aria-label="Учетная запись" className="auth-nav">
        <Link to="/">Сезоны</Link>
        {canAudit(user) && <Link to="/audit-log">Журнал аудита</Link>}
        <Link to="/profile/security">Профиль и безопасность</Link>
        {user.administrator && <Link to="/admin/users">Управление пользователями</Link>}
        <button type="button" disabled={logoutPending} onClick={endSession}>Выйти</button>
      </nav>
    </header>
    {logoutError && <p className="note rose" role="alert">Не удалось завершить сеанс. Повторите попытку.</p>}
    <Routes>
      <Route path="/" element={<SeasonDirectory actor={user} />} />
      <Route path="/season-plans/new" element={planner ? <SeasonPlanningPage key="new" currentActor={user} /> : denied} />
      <Route path="/season-plans/:id" element={<PlanRoute page={SeasonDetail} actor={user} />} />
      <Route path="/season-plans/:id/edit" element={planner ? <PlanRoute page={SeasonPlanningPage} actor={user} /> : denied} />
      <Route path="/season-plans/:id/review" element={<PlanRoute page={PlanReviewPage} actor={user} />} />
      <Route path="/season-plans/:id/preparation" element={<PlanRoute page={PreparationPage} actor={user} />} />
      <Route path="/season-plans/:id/tasks" element={<PlanRoute page={TasksPage} actor={user} />} />
      <Route path="/season-plans/:id/pollen" element={<PlanRoute page={PollenPage} actor={user} />} />
      <Route path="/season-plans/:id/ritual" element={<PlanRoute page={RitualPage} actor={user} />} />
      <Route path="/season-plans/:id/climate-metrics" element={<PlanRoute page={ClimateMetricsPage} actor={user} />} />
      <Route path="/season-plans/:id/incidents" element={<PlanRoute page={IncidentsPage} actor={user} />} />
      <Route path="/season-plans/:id/reports" element={<PlanRoute page={ReportsPage} actor={user} />} />
      <Route path="/season-plans/:id/audit-log" element={canAudit(user) ? <PlanRoute page={AuditLogPage} actor={user} /> : denied} />
      <Route path="/audit-log" element={canAudit(user) ? <AuditLogPage currentActor={user} /> : denied} />
      {['incidents', 'climate-metrics', 'reports'].map((section) => <Route key={section} path={`/${section}`}
        element={<SeasonDirectory key={section} actor={user} focus={section} />} />)}
      <Route path="/profile/security" element={<ProfileSecurityPage />} />
      <Route path="/admin/users" element={user.administrator ? <UserRegistrationPage /> : denied} />
      <Route path="*" element={<RouteMessage title="Страница не найдена">Проверьте адрес или вернитесь к списку сезонов.</RouteMessage>} />
    </Routes>
  </>;
}

function AuthenticatedApp() {
  const { loading, user, logout, reauthenticationNotice } = useAuth();
  if (loading) return <main className="page-shell"><p role="status">Загрузка сеанса…</p></main>;
  if (!user) return <LoginPage notice={reauthenticationNotice} />;
  return <Workspace key={user.id} user={user} logout={logout} />;
}

export default function App() { return <AuthProvider><AuthenticatedApp /></AuthProvider>; }
