import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import FieldErrors from '../../components/FieldErrors.jsx';
import { lifecycleApi } from '../../api/lifecycleApi.js';
import RequiredWork from '../preparation/RequiredWork.jsx';
import { TASK_STATUSES, tasksApi } from './tasksApi.js';
import TaskEditor from './TaskEditor.jsx';
import AssignmentEditor from './AssignmentEditor.jsx';
import ExecutionEditor from './ExecutionEditor.jsx';
import ParticipantProvisionForm from './ParticipantProvisionForm.jsx';

const terminal = task => ['COMPLETED', 'CANCELLED'].includes(task.status);

export default function TasksPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? (currentActor?.role ? [currentActor.role] : []);
  const coordinator = roles.includes('TALENT_COORDINATOR');
  const participant = roles.includes('FAIRY_PARTICIPANT');
  const canRead = coordinator || participant || roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER');
  return (
    <AppShell title="Задачи и назначения" activeStep={3} plan={{ id }}>
      <Link to={`/season-plans/${id}/preparation`}>Проверка готовности</Link>
      {id && canRead ? <TasksWorkspace key={`${id}-${currentActor?.id}-${roles.join(',')}`} id={id} coordinator={coordinator} participant={participant} canReadRequired={coordinator || roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER')} /> : <p>Нет доступа к разделу задач. Откройте план по известному ID с подходящей ролью.</p>}
    </AppShell>
  );
}

function TasksWorkspace({ id, coordinator, participant, canReadRequired }) {
  const [page, setPage] = useState({ items: [], hasMore: false });
  const [assignments, setAssignments] = useState({});
  const [required, setRequired] = useState(null);
  const [planStatus, setPlanStatus] = useState(null);
  const [filters, setFilters] = useState({ status: '', talent: '', assignee: '' });
  const [query, setQuery] = useState({ offset: 0 });
  const [revision, setRevision] = useState(0);
  const [selected, setSelected] = useState([]);
  const [editor, setEditor] = useState(null);
  const [assignmentTask, setAssignmentTask] = useState(null);
  const [executionTask, setExecutionTask] = useState(null);
  const [provision, setProvision] = useState(false);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [message, setMessage] = useState('');
  const [groupStatus, setGroupStatus] = useState('READY');
  const reportError = useCallback(error => setError(error), []);

  useEffect(() => {
    let active = true;
    setLoading(true); setError(null); setPage({ items: [], hasMore: false }); setAssignments({});
    tasksApi.page(id, query).then(async nextPage => {
      if (!active) return;
      setPage(nextPage);
      await Promise.all(nextPage.items.map(async task => {
        try {
          const result = await lifecycleApi.listAssignments(task.id);
          if (active) setAssignments(previous => ({ ...previous, [task.id]: result }));
        } catch (error) { if (active) setError(error); }
      }));
    }).catch(error => { if (active) setError(error); }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [id, query, revision]);

  useEffect(() => {
    if (!canReadRequired) return;
    let active = true;
    tasksApi.required(id).then(result => { if (active) setRequired(result); }).catch(error => { if (active) setError(error); });
    return () => { active = false; };
  }, [id, revision, canReadRequired]);

  useEffect(() => {
    if (!coordinator) return;
    let active = true;
    setPlanStatus(null);
    lifecycleApi.getPlan(id).then(plan => { if (active) setPlanStatus(plan.status); })
      .catch(error => { if (active) setError(error); });
    return () => { active = false; };
  }, [id, coordinator, revision]);

  async function command(action, successMessage) {
    setBusy(true); setError(null); setMessage('');
    try { await action(); setMessage(successMessage); }
    catch (error) { setError(error); }
    finally { setBusy(false); }
  }
  function updateAssignment(taskId, result) {
    setAssignments(previous => ({ ...previous, [taskId]: (previous[taskId] ?? []).map(assignment => assignment.id === result.id ? result : assignment) }));
  }
  function changePage(nextQuery) {
    setSelected([]); setEditor(null); setAssignmentTask(null); setExecutionTask(null); setQuery(nextQuery);
  }
  const locked = loading || busy;
  const canCreateTask = coordinator && planStatus === 'APPROVED';
  return (
    <div className="stack">
      <form className="card stack" onSubmit={event => { event.preventDefault(); changePage({ ...filters, offset: 0 }); }}>
        <h4>Поиск в открытом плане</h4>
        <div className="field-grid">
          <label className="field">Фильтр статуса<select value={filters.status} onChange={event => setFilters({ ...filters, status: event.target.value })}><option value="">Все статусы</option>{TASK_STATUSES.map(status => <option key={status}>{status}</option>)}</select></label>
          <label className="field">Фильтр таланта<input maxLength={120} value={filters.talent} onChange={event => setFilters({ ...filters, talent: event.target.value })} /></label>
          <label className="field">Фильтр исполнителя<input maxLength={120} value={filters.assignee} onChange={event => setFilters({ ...filters, assignee: event.target.value })} /></label>
        </div>
        <button disabled={locked}>Применить фильтры</button>
        <p className="note">По 20 задач на страницу. Для участника сервер возвращает только его текущие назначения. ID учётной записи не считается ID участника.</p>
      </form>
      {loading && <p role="status">Загружаем задачи и назначения…</p>}
      {coordinator && <div className="button-row">
        {canCreateTask && <button disabled={locked} onClick={() => { setEditor({ task: null }); setAssignmentTask(null); }}>Новая задача</button>}
        <button disabled={locked} onClick={() => setProvision(true)}>Добавить участника</button>
      </div>}
      {coordinator && !canCreateTask && <p className="note">Создание задач доступно только для плана APPROVED. Текущий статус: {planStatus ?? 'не получен'}.</p>}
      <div className="table-scroll">
      <table className="table">
        <caption>Задачи плана {id}</caption>
        <thead><tr>{coordinator && <th>Выбор</th>}<th>Задача</th><th>Категория / талант</th><th>Срок</th><th>Статус</th><th>Назначения</th><th>Действия</th></tr></thead>
        <tbody>{page.items.map(task => <tr key={task.id}>
          {coordinator && <td><input aria-label={`Выбрать ${task.title}`} type="checkbox" disabled={locked || terminal(task)} checked={selected.includes(task.id)} onChange={event => setSelected(event.target.checked ? [...selected, task.id] : selected.filter(id => id !== task.id))} /></td>}
          <td>{task.title}<p>{task.description}</p><small>{task.id}</small></td>
          <td>{task.category || 'Категория не указана'} / {task.requiredTalent}</td>
          <td>{task.timeWindow?.start} — {task.timeWindow?.end}</td><td>{task.status}</td>
          <td>{assignments[task.id]?.length === 0 && 'Назначений нет'}{(assignments[task.id] ?? []).map(assignment => <div key={assignment.id}>
            <span>{assignment.fairyId} / {assignment.role} / {assignment.talent} / {assignment.status}</span>
            <p>{assignment.confirmedAt ? `Подтверждено: ${assignment.confirmedAt}` : assignment.status === 'CONFIRMED' ? 'Дата подтверждения не передана API списка.' : ''}</p>
            {participant && assignment.status === 'PROPOSED' && !terminal(task) && <button disabled={locked} onClick={() => command(async () => updateAssignment(task.id, await tasksApi.confirm(task.id, assignment.id)), 'Участие подтверждено')}>Подтвердить моё участие {assignment.id}</button>}
          </div>)}</td>
          <td>
            {coordinator && !terminal(task) && <>
              <button disabled={locked} onClick={() => { setEditor({ task }); setAssignmentTask(null); }}>Изменить {task.title}</button>
              <button disabled={locked} onClick={() => { setAssignmentTask(task); setEditor(null); }}>Назначения {task.title}</button>
            </>}
            {participant && !terminal(task) && <button disabled={locked} onClick={() => setExecutionTask(task)}>Выполнение {task.title}</button>}
          </td>
        </tr>)}</tbody>
      </table>
      </div>
      {!loading && page.items.length === 0 && <p>Задачи не найдены.</p>}
      {participant && <p className="note">Подтвердить можно только своё назначение, связанное с текущей учётной записью. Сервер проверяет владельца; подтверждение другого участника запрещено.</p>}
      <div className="button-row">
        <button disabled={locked || query.offset === 0} onClick={() => changePage({ ...query, offset: query.offset - 20 })}>Предыдущая страница</button>
        <span>Страница {query.offset / 20 + 1}</span>
        <button disabled={locked || !page.hasMore || query.offset >= 100000} onClick={() => changePage({ ...query, offset: query.offset + 20 })}>Следующая страница</button>
      </div>
      {coordinator && <div className="card stack">
        <label className="field">Групповой статус<select value={groupStatus} onChange={event => setGroupStatus(event.target.value)}>{TASK_STATUSES.map(status => <option key={status}>{status}</option>)}</select></label>
        <button disabled={locked || selected.length === 0} onClick={() => command(async () => {
          await tasksApi.statuses(id, selected, groupStatus); setSelected([]); setRevision(value => value + 1);
        }, 'Статусы группы изменены')}>Изменить статусы выбранных</button>
        <p className="note">Одна атомарная команда для выбранных задач текущей страницы. При отказе вся группа остаётся без изменений.</p>
      </div>}
      {editor && (editor.task || canCreateTask) && <TaskEditor key={editor.task?.id ?? 'new'} task={editor.task} busy={busy} onClose={() => setEditor(null)} onSave={body => command(async () => {
        if (editor.task) await lifecycleApi.updateTask(editor.task.id, body); else await lifecycleApi.createTask(id, body);
        setEditor(null); setSelected([]); setRevision(value => value + 1);
      }, editor.task ? 'Задача обновлена' : 'Задача создана')} />}
      {assignmentTask && <AssignmentEditor key={assignmentTask.id} task={assignmentTask} assignments={assignments[assignmentTask.id] ?? []} busy={busy} onError={reportError} onClose={() => setAssignmentTask(null)} onAssign={body => command(async () => {
        const result = await lifecycleApi.assignFairy(assignmentTask.id, body);
        setAssignments(previous => ({ ...previous, [assignmentTask.id]: [...(previous[assignmentTask.id] ?? []), result] }));
      }, 'Исполнитель назначен')} onReplace={(assignmentId, intent, clearIntent) => command(async () => {
        try { await tasksApi.replace(assignmentTask.id, assignmentId, intent); clearIntent(); }
        catch (error) { if (error.status >= 400 && error.status < 500) clearIntent(); throw error; }
        const result = await lifecycleApi.listAssignments(assignmentTask.id);
        setAssignments(previous => ({ ...previous, [assignmentTask.id]: result }));
      }, 'Назначение заменено')} />}
      {executionTask && <ExecutionEditor key={executionTask.id} task={executionTask} busy={busy} onCommand={command} onClose={() => setExecutionTask(null)} onRecorded={recorded => {
        if (recorded.request?.kind === 'COMPLETE') {
          setPage(previous => ({ ...previous, items: previous.items.map(task => task.id === executionTask.id ? { ...task, status: 'COMPLETED' } : task) }));
          setSelected(previous => previous.filter(id => id !== executionTask.id));
          setExecutionTask(null);
          setRevision(value => value + 1);
        }
      }} />}
      {provision && <ParticipantProvisionForm busy={busy} onClose={() => setProvision(false)} onSave={body => command(async () => { await tasksApi.provision(body); setProvision(false); setAssignmentTask(null); }, 'Участник добавлен')} />}
      {canReadRequired && <RequiredWork items={required} />}
      {message && <p role="status">{message}</p>}
      {error && <div role="alert"><p>{error.message}</p><FieldErrors errors={error.errors} /></div>}
    </div>
  );
}
