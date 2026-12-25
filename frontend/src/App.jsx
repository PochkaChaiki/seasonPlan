import { useState } from 'react';
import { Link, Route, Routes, useParams } from 'react-router-dom';
import { useAuth } from './auth/AuthContext.js';
import { AuthProvider } from './auth/AuthProvider.jsx';
import LoginPage from './auth/LoginPage.jsx';
import ProfileSecurityPage from './auth/ProfileSecurityPage.jsx';
import UserRegistrationPage from './auth/UserRegistrationPage.jsx';
import AccountDirectoryPage from './features/admin/AccountDirectoryPage.jsx';
import AuditLogPage from './features/audit/AuditLogPage.jsx';
import ClimateMetricsPage from './features/operations/ClimateMetricsPage.jsx';
import IncidentsPage from './features/operations/IncidentsPage.jsx';
import PollenPage from './features/pollen/PollenPage.jsx';
import PreparationPage from './features/preparation/PreparationPage.jsx';
import PlanReviewPage from './features/planReview/PlanReviewPage.jsx';
import ReportsPage from './features/reporting/ReportsPage.jsx';
import RitualPage from './features/ritual/RitualPage.jsx';
import PlanWorkspace from './features/seasonDirectory/PlanWorkspace.jsx';
import SeasonDetail from './features/seasonDirectory/SeasonDetail.jsx';
import SeasonDirectory from './features/seasonDirectory/SeasonDirectory.jsx';
import { canAudit, roleNames } from './features/seasonDirectory/seasonNavigation.js';
import SeasonPlanningPage from './features/seasonPlanning/SeasonPlanningPage.jsx';
import OpenTasksPage from './features/tasks/OpenTasksPage.jsx';
import ParticipantDirectoryPage from './features/tasks/ParticipantDirectoryPage.jsx';
import ParticipantProfilePage from './features/tasks/ParticipantProfilePage.jsx';
import TasksPage from './features/tasks/TasksPage.jsx';
import './styles/global.css';
import './auth/accountForms.css';

function RouteMessage({ title, children }) {
  return <main className="page-shell"><section className="card compact">
    <h1>{title}</h1>
    <p>{children}</p>
    <Link className="back-link" to="/">На главную</Link>
  </section></main>;
}

function PlanRoute({ page: Page, section, actor }) {
  const { id } = useParams();
  return <PlanWorkspace key={`${id}:${section}`} id={id} section={section} actor={actor}>
    <Page id={id} currentActor={actor} />
  </PlanWorkspace>;
}

function PlanCard({ actor }) {
  const { id } = useParams();
  return <SeasonDetail key={id} id={id} currentActor={actor} />;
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
  const participant = user.roles.includes('FAIRY_PARTICIPANT');
  const coordinator = user.roles.includes('TALENT_COORDINATOR');
  const planner = user.roles.includes('FAIRY_PLANNER');
  const roles = [user.administrator ? 'Системный администратор' : '', ...user.roles.map(role => roleNames[role])].filter(Boolean);
  const denied = <RouteMessage title="Доступ запрещен">У вас нет прав для этого раздела.</RouteMessage>;
  return <>
    <header className="auth-bar">
      <div className="auth-bar-inner">
        <Link className="workspace-brand" to="/">Долина Фей</Link>
        <span className="auth-user">{user.displayName}{roles.length > 0 && ` · ${roles.join(', ')}`}</span>
        <nav aria-label="Учетная запись" className="auth-nav">
          {canAudit(user) && <Link to="/audit-log">Журнал аудита</Link>}
          <Link to="/profile/security">Профиль и безопасность</Link>
          {user.administrator && <Link to="/admin/users">Управление пользователями</Link>}
          <button type="button" disabled={logoutPending} onClick={endSession}>Выйти</button>
        </nav>
      </div>
    </header>
    {logoutError && <p className="note rose" role="alert">Не удалось завершить сеанс. Повторите попытку.</p>}
    <Routes>
      <Route path="/" element={<SeasonDirectory actor={user} />} />
      <Route path="/my-tasks" element={participant ? <OpenTasksPage key="own" scope="OWN" coordinator={coordinator} /> : denied} />
      <Route path="/free-tasks" element={participant ? <OpenTasksPage key="free" scope="FREE" coordinator={coordinator} /> : denied} />
      <Route path="/my-talents" element={participant ? <ParticipantProfilePage key="own" own /> : denied} />
      <Route path="/participants" element={coordinator ? <ParticipantDirectoryPage /> : denied} />
      <Route path="/participants/:id" element={coordinator ? <ParticipantProfilePage /> : denied} />
      <Route path="/season-plans/new" element={planner ? <SeasonPlanningPage key="new" currentActor={user} /> : denied} />
      <Route path="/season-plans/:id" element={<PlanCard actor={user} />} />
      <Route path="/season-plans/:id/edit" element={planner ? <PlanRoute section="edit" page={SeasonPlanningPage} actor={user} /> : denied} />
      <Route path="/season-plans/:id/review" element={<PlanRoute section="review" page={PlanReviewPage} actor={user} />} />
      <Route path="/season-plans/:id/preparation" element={<PlanRoute section="preparation" page={PreparationPage} actor={user} />} />
      <Route path="/season-plans/:id/tasks" element={<PlanRoute section="tasks" page={TasksPage} actor={user} />} />
      <Route path="/season-plans/:id/pollen" element={<PlanRoute section="pollen" page={PollenPage} actor={user} />} />
      <Route path="/season-plans/:id/ritual" element={<PlanRoute section="ritual" page={RitualPage} actor={user} />} />
      <Route path="/season-plans/:id/climate-metrics" element={<PlanRoute section="climate-metrics" page={ClimateMetricsPage} actor={user} />} />
      <Route path="/season-plans/:id/incidents" element={<PlanRoute section="incidents" page={IncidentsPage} actor={user} />} />
      <Route path="/season-plans/:id/reports" element={<PlanRoute section="reports" page={ReportsPage} actor={user} />} />
      <Route path="/season-plans/:id/audit-log" element={canAudit(user) ? <PlanRoute section="audit-log" page={AuditLogPage} actor={user} /> : denied} />
      <Route path="/audit-log" element={canAudit(user) ? <AuditLogPage currentActor={user} /> : denied} />
      {['incidents', 'climate-metrics', 'reports'].map((section) => <Route key={section} path={`/${section}`}
        element={<SeasonDirectory key={section} actor={user} focus={section} />} />)}
      <Route path="/profile/security" element={<ProfileSecurityPage />} />
      <Route path="/admin/users" element={user.administrator ? <AccountDirectoryPage actor={user} /> : denied} />
      <Route path="/admin/users/new" element={user.administrator ? <UserRegistrationPage /> : denied} />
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
