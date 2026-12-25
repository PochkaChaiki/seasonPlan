import { useState } from 'react';
import AppShell from '../../components/AppShell.jsx';
import { seasonTitle, statusLabel } from '../../components/seasonDisplay.js';
import { useRead } from '../seasonDirectory/useRead.js';
import { openTasksPath, tasksApi } from './tasksApi.js';
import WorkShortcuts from './WorkShortcuts.jsx';
import { actionError, assignmentRoleName, categoryName, periodText, talentName, workStatus } from './workDisplay.js';

const pageSize = 50;

export default function OpenTasksPage({ scope, coordinator }) {
  const own = scope === 'OWN';
  const [offset, setOffset] = useState(0);
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [confirmation, setConfirmation] = useState(null);
  const { data, error, loading } = useRead(openTasksPath(scope, offset, pageSize), revision);

  function refresh() { setRevision(value => value + 1); }
  function goTo(next) { setConfirmation(null); setOffset(next); refresh(); }
  async function confirm(task, assignment) {
    setBusy(true); setConfirmation(null);
    try {
      await tasksApi.confirm(task.id, assignment.id);
      setConfirmation({ message: 'Участие подтверждено' });
    } catch (error) {
      const guidance = 'Проверьте обновлённый список или обратитесь к координатору.';
      const message = error.status === 409 && error.code === 'ASSIGNMENT_SUPERSEDED'
        ? `Это назначение заменено. ${guidance}`
        : actionError(error, `Не удалось подтвердить участие. ${guidance}`);
      setConfirmation({ failed: true, message });
    } finally { refresh(); setBusy(false); }
  }
  const unlinked = error?.code === 'PARTICIPANT_REGISTRATION_REQUIRED';
  return <AppShell title={own ? 'Мои задачи' : 'Свободные задачи'} subtitle={own ? 'Ваши открытые назначения на задачи' : 'Открытые задачи без исполнителей. Список доступен только для просмотра.'}>
    <div className="stack">
      <WorkShortcuts participant coordinator={coordinator} />
      {confirmation && <p role={confirmation.failed ? 'alert' : 'status'}>{confirmation.message}</p>}
      {loading && <p role="status">Загружаем задачи…</p>}
      {error && <div className="note rose" role="alert">
        {unlinked ? 'Ваша учётная запись не связана с участником. Для регистрации обратитесь к координатору.'
          : actionError(error, 'Не удалось загрузить задачи.')}
      </div>}
      {data?.items.length === 0 && <p>{own ? 'У вас нет открытых назначений на этой странице.' : 'На этой странице нет свободных задач.'}</p>}
      {data?.items.length > 0 && <ul className="work-results stack" aria-label="Результаты поиска задач">
        {data.items.map(task => <li className="card stack" key={task.id}>
          <div className="section-toolbar"><h2>{task.title}</h2><strong className={task.status === 'BLOCKED' ? 'work-field-error' : undefined}>{workStatus(task.status)}</strong></div>
          <p>{seasonTitle(task)} · {statusLabel(task.seasonStatus)}</p>
          <p>Период: {periodText(task.timeWindow)}</p>
          <p>Талант: {talentName(task.requiredTalent)}{task.category && ` · Категория: ${categoryName(task.category)}`}</p>
          {own && task.assignments.map(assignment => <div key={assignment.id} className="button-row work-actions">
            <span>{assignmentRoleName(assignment.role)} · {workStatus(assignment.status)}</span>
            {assignment.status === 'PROPOSED' && <button type="button" disabled={busy} onClick={() => confirm(task, assignment)}>Подтвердить моё участие</button>}
          </div>)}
        </li>)}
      </ul>}
      <div className="button-row work-actions">
        <button type="button" disabled={busy || loading || offset === 0} onClick={() => goTo(offset - pageSize)}>Предыдущая страница</button>
        <span>Страница {offset / pageSize + 1}</span>
        <button type="button" disabled={busy || loading || !data?.hasMore || offset + pageSize > 100000} onClick={() => goTo(offset + pageSize)}>Следующая страница</button>
        <button type="button" disabled={busy || loading} onClick={refresh}>Обновить задачи</button>
      </div>
    </div>
  </AppShell>;
}
