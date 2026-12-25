import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { statusLabel } from '../../components/seasonDisplay.js';
import { lifecycleApi } from '../../api/lifecycleApi.js';
import RequiredWork from '../preparation/RequiredWork.jsx';
import { TASK_STATUSES, tasksApi } from './tasksApi.js';
import TaskEditor from './TaskEditor.jsx';
import AssignmentEditor from './AssignmentEditor.jsx';
import ExecutionEditor from './ExecutionEditor.jsx';
import ParticipantProvisionForm from './ParticipantProvisionForm.jsx';
import { actionError, assignmentRoleName, categoryName, periodText, russianText, talentCode, talentName, workStatus } from './workDisplay.js';
import './tasks.css';

const terminal = task => ['COMPLETED', 'CANCELLED'].includes(task.status);

export default function TasksPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? (currentActor?.role ? [currentActor.role] : []);
  const coordinator = roles.includes('TALENT_COORDINATOR');
  const participant = roles.includes('FAIRY_PARTICIPANT');
  const canRead = coordinator || participant || roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER');
  const canReadRequired = coordinator || roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER');
  return id && canRead ? <TasksWorkspace key={`${id}-${currentActor?.id}-${roles.join(',')}`} id={id} coordinator={coordinator} participant={participant} canReadRequired={canReadRequired} />
    : <AppShell title="Задачи и назначения" plan={{ id }}><p>Раздел задач недоступен с вашей ролью. Откройте доступный раздел сезона.</p></AppShell>;
}

function TasksWorkspace({ id, coordinator, participant, canReadRequired }) {
  const [search, setSearch] = useSearchParams();
  const requested = coordinator ? search.get('editor') : null;
  const [newEditor, setNewEditor] = useState(requested === 'task' || requested === 'participant' ? requested : null);
  const [page, setPage] = useState({ items: [], hasMore: false });
  const [assignments, setAssignments] = useState({});
  const [participantNames, setParticipantNames] = useState(() => new Map());
  const participantReads = useRef(new Map());
  const [required, setRequired] = useState(null);
  const [plan, setPlan] = useState(null);
  const [planFailed, setPlanFailed] = useState(false);
  const [directory, setDirectory] = useState([]);
  const [directoryOffset, setDirectoryOffset] = useState(0);
  const [directoryRevision, setDirectoryRevision] = useState(0);
  const [directoryFailed, setDirectoryFailed] = useState(false);
  const [filters, setFilters] = useState({ status: '', talent: '', assignee: '' });
  const [query, setQuery] = useState({ offset: 0 });
  const [revision, setRevision] = useState(0);
  const [selected, setSelected] = useState([]);
  const [editor, setEditor] = useState(null);
  const [assignmentTask, setAssignmentTask] = useState(null);
  const [executionTask, setExecutionTask] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [readError, setReadError] = useState(null);
  const [message, setMessage] = useState('');
  const [groupStatus, setGroupStatus] = useState('READY');
  const reportError = useCallback(error => setError(error), []);

  useEffect(() => {
    let active = true;
    tasksApi.page(id, query).then(async nextPage => {
      if (!active) return;
      setPage(nextPage);
      setLoading(false);
      await Promise.all(nextPage.items.map(async task => {
        try {
          const result = await lifecycleApi.listAssignments(task.id);
          if (active) setAssignments(previous => ({ ...previous, [task.id]: result }));
        } catch (error) { if (active) setReadError(error); }
      }));
    }).catch(error => { if (active) setReadError(error); }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [id, query, revision]);

  useEffect(() => {
    if (!canReadRequired) return;
    let active = true;
    tasksApi.required(id).then(result => { if (active) setRequired(result); }).catch(error => { if (active) setReadError(error); });
    return () => { active = false; };
  }, [id, revision, canReadRequired]);

  useEffect(() => {
    if (!canReadRequired) return;
    let active = true;
    lifecycleApi.getPlan(id).then(result => { if (active) { setPlan(result); setPlanFailed(false); } })
      .catch(() => { if (active) { setPlan(null); setPlanFailed(true); } });
    return () => { active = false; };
  }, [id, canReadRequired, revision]);

  useEffect(() => {
    if (!canReadRequired) return;
    let active = true;
    tasksApi.participants('', directoryOffset).then(items => {
      if (active) {
        setDirectory(items);
        setDirectoryFailed(false);
        setParticipantNames(previous => new Map([...previous, ...items.map(person => [person.id, person.displayName])]));
      }
    })
      .catch(() => { if (active) setDirectoryFailed(true); });
    return () => { active = false; };
  }, [canReadRequired, directoryOffset, directoryRevision]);

  useEffect(() => {
    if (!canReadRequired) return;
    let active = true;
    const ids = new Set(Object.values(assignments).flat().map(assignment => assignment.fairyId).filter(Boolean));
    const reads = participantReads.current;
    for (const id of ids) {
      if (!reads.has(id)) reads.set(id, tasksApi.participant(id).then(person => person.displayName).catch(() => undefined));
    }
    Promise.all([...ids].map(async id => [id, await reads.get(id)])).then(names => {
      if (active && names.length) setParticipantNames(previous => new Map([...previous, ...names.filter(([, name]) => name)]));
    });
    return () => { active = false; };
  }, [assignments, canReadRequired]);

  function participantName(id) {
    return participantNames.get(id) ?? 'Участник';
  }

  async function command(action, successMessage) {
    setBusy(true); setError(null); setMessage('');
    try { await action(); setMessage(successMessage); }
    catch (error) { setError(error); }
    finally { setBusy(false); }
  }
  function updateAssignment(taskId, result) {
    setAssignments(previous => ({ ...previous, [taskId]: (previous[taskId] ?? []).map(assignment => assignment.id === result.id ? result : assignment) }));
  }
  function beginTaskRead() {
    setLoading(true); setReadError(null); setPage({ items: [], hasMore: false }); setAssignments({});
  }
  function changePage(nextQuery) {
    beginTaskRead(); setSelected([]); setQuery(nextQuery);
  }
  function rereadTasks() {
    beginTaskRead(); setRevision(value => value + 1);
  }
  const locked = loading || busy;
  const planStatus = plan?.status;
  const canCreateTask = coordinator && planStatus === 'APPROVED';
  const canEditTasks = coordinator && ['APPROVED', 'RITUAL_READY', 'ACTIVE'].includes(planStatus);
  const activeTaskEditor = newEditor === 'task' && canCreateTask ? { task: null } : editor;
  const planReason = planFailed ? 'Не удалось проверить статус плана. Откройте карточку сезона и проверьте доступ.'
    : planStatus ? `Новую задачу можно создать только на этапе «Утверждён». Текущий статус: ${statusLabel(planStatus)}.`
      : 'Проверяем статус плана для создания задачи…';

  function openEditor(next) {
    setError(null); setMessage(''); setEditor(null); setAssignmentTask(null); setNewEditor(next);
    if (search.has('editor')) {
      const params = new URLSearchParams(search);
      params.delete('editor'); setSearch(params, { replace: true, preventScrollReset: true });
    }
  }
  const commandMessage = actionError(error ?? {}, 'Действие не выполнено. Проверьте данные и повторите попытку.');

  return <AppShell title="Задачи и назначения" plan={plan ?? { id }}>
    <div className="stack tasks-workspace">
      {coordinator && <>
        <div className="button-row work-actions">
          {canCreateTask && <button className="primary" disabled={busy} onClick={() => openEditor('task')}>Новая задача</button>}
          <button disabled={busy} onClick={() => openEditor('participant')}>Добавить участника</button>
          <Link className="back-link" to="/participants">Участники</Link>
          {!canCreateTask && <p>{planReason}</p>}
        </div>
      </>}
      {message && <p role="status">{message}</p>}
      {error && <div role="alert" className="work-field-error">
        <p>{commandMessage}</p>
        {!activeTaskEditor && !assignmentTask && Object.values(error.errors ?? {}).flat().map((entry, index) => {
          const detail = russianText(entry, '');
          return detail && <p key={index}>{detail}</p>;
        })}
      </div>}
      {activeTaskEditor && canEditTasks && <TaskEditor key={activeTaskEditor.task?.id ?? 'new'} task={activeTaskEditor.task} planId={id} error={error} busy={busy} onClose={() => openEditor(null)} onSave={body => command(async () => {
        if (activeTaskEditor.task) await lifecycleApi.updateTask(activeTaskEditor.task.id, body); else await lifecycleApi.createTask(id, body);
        openEditor(null); setSelected([]); rereadTasks();
      }, activeTaskEditor.task ? 'Задача обновлена' : 'Задача создана')} />}
      {coordinator && newEditor === 'participant' && <ParticipantProvisionForm busy={busy} onBusyChange={setBusy} onClose={() => openEditor(null)} onSaved={() => {
        setDirectoryOffset(0); setDirectoryRevision(value => value + 1);
      }} />}
      {assignmentTask && <AssignmentEditor key={assignmentTask.id} task={assignmentTask} assignments={assignments[assignmentTask.id] ?? []} participantName={participantName} busy={busy} error={error} onError={reportError} onClose={() => openEditor(null)} onAssign={body => command(async () => {
        const result = await lifecycleApi.assignFairy(assignmentTask.id, body);
        setAssignments(previous => ({ ...previous, [assignmentTask.id]: [...(previous[assignmentTask.id] ?? []), result] }));
      }, 'Исполнитель назначен')} onReplace={(assignmentId, intent, clearIntent) => command(async () => {
        try { await tasksApi.replace(assignmentTask.id, assignmentId, intent); clearIntent(); }
        catch (error) {
          if (error.status >= 400 && error.status < 500) clearIntent();
          if (error.status === 503) throw { ...error, message: 'Замена исполнителя сейчас недоступна. Сохраните текущее назначение и обратитесь к администратору.' };
          throw error;
        }
        const result = await lifecycleApi.listAssignments(assignmentTask.id);
        setAssignments(previous => ({ ...previous, [assignmentTask.id]: result }));
      }, 'Назначение заменено')} />}
      {executionTask && <ExecutionEditor key={executionTask.id} task={executionTask} busy={busy} onCommand={command} onClose={() => setExecutionTask(null)} onRecorded={recorded => {
        if (recorded.request?.kind === 'COMPLETE') {
          setSelected(previous => previous.filter(id => id !== executionTask.id));
          setExecutionTask(null);
          rereadTasks();
        }
      }} />}
      <form className="card stack work-filters" onSubmit={event => { event.preventDefault(); changePage({ ...filters, talent: talentCode(filters.talent), offset: 0 }); }}>
        <h2>Поиск задач</h2>
        <div className="field-grid">
          <label className="field">Фильтр статуса<select value={filters.status} onChange={event => setFilters({ ...filters, status: event.target.value })}><option value="">Все статусы</option>{TASK_STATUSES.map(status => <option key={status} value={status}>{workStatus(status)}</option>)}</select></label>
          <label className="field">Фильтр таланта<input maxLength={120} value={filters.talent} onChange={event => setFilters({ ...filters, talent: event.target.value })} /></label>
          {canReadRequired && <label className="field">Фильтр исполнителя<select value={filters.assignee} disabled={directoryFailed} onChange={event => setFilters({ ...filters, assignee: event.target.value })}>
            <option value="">Все исполнители</option>{directory.map(person => <option key={person.id} value={person.id}>{person.displayName}</option>)}
          </select></label>}
        </div>
        {directoryFailed && <p role="status">Справочник исполнителей недоступен. <button type="button" onClick={() => setDirectoryRevision(value => value + 1)}>Обновить справочник</button></p>}
        <div className="button-row work-actions">
          <button disabled={locked}>Применить фильтры</button>
          {directoryOffset > 0 && <button type="button" onClick={() => { setFilters({ ...filters, assignee: '' }); setDirectoryOffset(directoryOffset - 20); }}>Предыдущие исполнители</button>}
          {directory.length === 20 && directoryOffset < 100000 && <button type="button" onClick={() => { setFilters({ ...filters, assignee: '' }); setDirectoryOffset(directoryOffset + 20); }}>Следующие исполнители</button>}
        </div>
      </form>
      {loading && <p role="status">Загружаем задачи…</p>}
      {readError && <p role="alert">{actionError(readError, 'Не удалось загрузить задачи или назначения. Повторите поиск.')}</p>}
      <div className="table-scroll" role="region" aria-label="Результаты поиска задач" tabIndex={0}>
      <table className="table">
        <caption>Задачи плана</caption>
        <thead><tr>{coordinator && <th>Выбор</th>}<th>Задача</th><th>Категория / талант</th><th>Срок</th><th>Статус</th><th>Назначения</th><th>Действия</th></tr></thead>
        <tbody>{page.items.map(task => <tr key={task.id}>
          {coordinator && <td><input aria-label={`Выбрать ${task.title}`} type="checkbox" disabled={locked || terminal(task)} checked={selected.includes(task.id)} onChange={event => setSelected(event.target.checked ? [...selected, task.id] : selected.filter(id => id !== task.id))} /></td>}
          <td>{task.title}{task.description && <p>{task.description}</p>}</td>
          <td>{task.category ? categoryName(task.category) : 'Категория не указана'} / {talentName(task.requiredTalent)}</td>
          <td>{periodText(task.timeWindow)}</td><td>{workStatus(task.status)}</td>
          <td>{!assignments[task.id] ? 'Нет данных о назначениях' : assignments[task.id].length === 0 && 'Назначений нет'}{(assignments[task.id] ?? []).map(assignment => <div key={assignment.id}>
            <span>{participantName(assignment.fairyId)} · {assignmentRoleName(assignment.role)} · {talentName(assignment.talent)} · {workStatus(assignment.status)}</span>
            <p>{assignment.confirmedAt ? `Подтверждено: ${formatDateTime(assignment.confirmedAt)}` : ''}</p>
            {participant && assignment.status === 'PROPOSED' && !terminal(task) && <button disabled={locked} onClick={() => command(async () => updateAssignment(task.id, await tasksApi.confirm(task.id, assignment.id)), 'Участие подтверждено')}>Подтвердить моё участие</button>}
          </div>)}</td>
          <td>
            {canEditTasks && !terminal(task) && <>
              <button disabled={locked} onClick={() => { openEditor(null); setEditor({ task }); }}>Изменить {task.title}</button>
              <button disabled={locked || !assignments[task.id]} onClick={() => { openEditor(null); setAssignmentTask(task); }}>Назначения {task.title}</button>
            </>}
            {participant && !terminal(task) && <button disabled={locked} onClick={() => setExecutionTask(task)}>Выполнение {task.title}</button>}
          </td>
        </tr>)}</tbody>
      </table>
      </div>
      {!loading && page.items.length === 0 && <p>Задачи не найдены.</p>}
      {participant && <p className="note">Подтвердить можно только своё назначение, связанное с текущей учётной записью. Если это не ваше назначение, обратитесь к координатору.</p>}
      <div className="button-row">
        <button disabled={locked || query.offset === 0} onClick={() => changePage({ ...query, offset: query.offset - 20 })}>Предыдущая страница</button>
        <span>Страница {query.offset / 20 + 1}</span>
        <button disabled={locked || !page.hasMore || query.offset >= 100000} onClick={() => changePage({ ...query, offset: query.offset + 20 })}>Следующая страница</button>
      </div>
      {canEditTasks && <div className="card stack">
        <label className="field">Групповой статус<select value={groupStatus} onChange={event => setGroupStatus(event.target.value)}>{TASK_STATUSES.map(status => <option key={status} value={status}>{workStatus(status)}</option>)}</select></label>
        <button disabled={locked || selected.length === 0} onClick={() => command(async () => {
          await tasksApi.statuses(id, selected, groupStatus); setSelected([]); rereadTasks();
        }, 'Статусы группы изменены')}>Изменить статусы выбранных</button>
        <p className="note">Выберите задачи на этой странице. Если хотя бы одну нельзя изменить, статус всех выбранных задач сохранится.</p>
      </div>}
      {canReadRequired && <RequiredWork items={required} />}
    </div>
  </AppShell>;
}
