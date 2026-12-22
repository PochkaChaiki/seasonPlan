import { useEffect, useId, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { statusLabel } from '../../components/seasonDisplay.js';
import { lifecycleApi } from '../../api/lifecycleApi.js';
import { calendarRenewalBlock } from '../ritual/ritualDisplay.js';
import { planPath } from '../seasonDirectory/seasonNavigation.js';
import { tasksApi } from '../tasks/tasksApi.js';
import { actionError, assignmentRoleName, categoryName, russianText } from '../tasks/workDisplay.js';
import RequiredWork from './RequiredWork.jsx';
import './preparation.css';

const checklist = {
  'calendar-reviewed': ['Календарь', 'Проверить календарь'],
  'roles-reviewed': ['Роли исполнителей', 'Проверить роли исполнителей'],
  contour: ['Контур ритуала', 'Проверить контур ритуала']
};

function readinessReasons(errors, conditions = []) {
  return [...new Set(Object.entries(errors ?? {}).flatMap(([key, messages]) => {
    if (key === 'pollen-confirmed') return []; // The blocker includes an inline reserve link.
    if (key === 'calendar-evidence') return calendarRenewalBlock;
    if (key === 'readinessChecklist') return 'Выполните пункты чек-листа.';
    if (key === 'critical-incident') return 'Есть критический инцидент. Попросите контролёра аномалий устранить его.';
    if (key.startsWith('category:')) return `Нет задачи в категории «${categoryName(key.slice(9))}».`;
    if (key.startsWith('role:')) return `Нет подтверждённого назначения на роль «${assignmentRoleName(key.slice(5))}».`;
    if (key.startsWith('task-category:')) return 'Укажите подходящую категорию у каждой задачи.';
    if (key.startsWith('task:')) return 'Переведите подготовленные задачи в статус «Готово».';
    if (key.startsWith('assignment:')) return 'Для каждой задачи подтвердите назначение исполнителя с нужным талантом.';
    const condition = conditions.find(condition => condition.key === key);
    if (condition) return `Выполните условие согласования: ${russianText(condition.displayText, 'см. карточку сезона')}.`;
    return (Array.isArray(messages) ? messages : [messages]).map(message => russianText(message,
      'Одно из условий ещё не выполнено. Проверьте чек-лист и условия согласования.'));
  }))];
}

export default function PreparationPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? (currentActor?.role ? [currentActor.role] : []);
  return <PreparationWorkspace key={`${id}-${currentActor?.id}-${roles.join(',')}`} id={id} roles={roles} />;
}

function PreparationWorkspace({ id, roles }) {
  const coordinator = roles.includes('TALENT_COORDINATOR');
  const guardian = roles.includes('POLLEN_GUARDIAN');
  const broadRead = coordinator || roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER');
  const canRead = Boolean(id && (broadRead || guardian));
  const [plan, setPlan] = useState(null);
  const [planState, setPlanState] = useState('loading');
  const [readiness, setReadiness] = useState(null);
  const [required, setRequired] = useState(null);
  const [errors, setErrors] = useState([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const reasonsId = useId();
  const root = planPath(id);

  useEffect(() => {
    if (!canRead) return;
    let active = true;
    function failed(error, fallback) { if (active) setErrors(previous => [...previous, actionError(error, fallback)]); }
    lifecycleApi.getPlan(id).then(result => { if (active) { setPlan(result); setPlanState('loaded'); } }).catch(error => {
      if (active) setPlanState('unavailable');
      if (error.status !== 403) failed(error, 'Не удалось прочитать план. Обновите страницу.');
    });
    lifecycleApi.getReadiness(id).then(result => { if (active) setReadiness(result); })
      .catch(error => failed(error, 'Не удалось проверить готовность. Повторите проверку.'));
    if (broadRead) tasksApi.required(id).then(result => { if (active) setRequired(result); })
      .catch(error => failed(error, 'Не удалось загрузить обязательные работы. Обновите страницу.'));
    return () => { active = false; };
  }, [id, canRead, broadRead]);

  async function check(action, successMessage) {
    setBusy(true); setErrors([]); setMessage('');
    try {
      if (action) {
        setPlan(await action());
        setMessage(successMessage);
      }
      setReadiness(null);
      setReadiness(await lifecycleApi.getReadiness(id));
    } catch (error) {
      setReadiness(null);
      setErrors([actionError(error, 'Не удалось обновить готовность. Проверьте условия и повторите проверку.')]);
    } finally { setBusy(false); }
  }

  const pollenBlocked = Boolean(readiness?.errors?.['pollen-confirmed']);
  const reasons = readinessReasons(readiness?.errors, plan?.approvalConditions);
  const canOpenRitual = !plan || ['APPROVED', 'RITUAL_READY'].includes(plan.status);
  const needsTaskWork = Object.keys(readiness?.errors ?? {}).some(key => /^(?:tasks$|category:|task-category:|task:|assignment:|role:)/.test(key));
  const canConfirm = readiness?.ready === true && (!plan || plan.status === 'APPROVED');
  const nextStep = plan && plan.status !== 'APPROVED' ? `Подтверждение доступно на этапе «Утверждён». Текущий статус: ${statusLabel(plan.status)}.`
    : !readiness ? 'Сначала получите результат проверки готовности.' : readiness.ready !== true && !pollenBlocked && !reasons.length
      ? 'Проверьте чек-лист, задачи и резерв пыльцы, затем повторите проверку.' : '';

  return <AppShell title="Подготовка сезона к запуску" plan={plan ?? { id }}>
    <div className="stack preparation-workspace">
      {canRead ? <>
        {coordinator && <div className="button-row preparation-actions">
          {plan?.status === 'APPROVED'
            ? <Link className="work-action" to={`${root}/tasks?editor=task`}>Новая задача</Link>
            : <span>{planState === 'loading' ? 'Проверяем статус для создания задачи…'
              : 'Новую задачу можно создать только на этапе «Утверждён».'}</span>}
          <Link className="back-link" to={`${root}/tasks?editor=participant`}>Добавить участника</Link>
        </div>}
        <section className="card stack">
          <h2>Готовность к ритуалу</h2>
          {plan?.status && <p>Статус плана: {statusLabel(plan.status)}</p>}
          <div className="preparation-reasons" id={reasonsId}>
            <p>{!readiness ? 'Результат проверки ещё не получен.' : readiness.ready === true ? 'Готовность подтверждена сервером.' : 'Готовность не подтверждена сервером.'}</p>
            {(pollenBlocked || reasons.length > 0) && <ul>
              {pollenBlocked && <li><span>Резерв пыльцы для текущего плана не подтверждён.</span>{' '}
                <Link to={`${root}/pollen`}>Проверить резерв пыльцы</Link></li>}
              {reasons.map(reason => <li key={reason}>{reason}{reason === calendarRenewalBlock && canOpenRitual && <>{' '}
                <Link to={`${root}/ritual`}>Открыть ритуал</Link></>}</li>)}
            </ul>}
            {nextStep && <p>{nextStep}</p>}
            {!coordinator && <p>Готовность подтверждает координатор талантов.</p>}
          </div>
          <div className="button-row preparation-actions">
            {coordinator && <button className="primary" disabled={busy || !canConfirm} aria-describedby={reasonsId} onClick={() => check(
              () => lifecycleApi.markRitualReady(id), 'План готов к ритуалу.'
            )}>Подтвердить готовность</button>}
            <button disabled={busy} onClick={() => check()}>Проверить готовность</button>
            {broadRead && needsTaskWork && <Link to={`${root}/tasks`}>Задачи и назначения</Link>}
          </div>
          {message && <p role="status">{message}</p>}
          {errors.map((error, index) => <p key={index} className="note rose" role="alert">{error}</p>)}
        </section>
        <section className="card stack">
          <h2>Чек-лист</h2>
          {!plan ? <p>{planState === 'loading' ? 'Загружаем чек-лист…' : 'Чек-лист недоступен. Проверьте доступ к карточке сезона.'}</p>
            : plan.readinessChecklist?.length ? <ul className="preparation-checklist">{plan.readinessChecklist.map((item, index) => {
              const [label, action] = Object.hasOwn(checklist, item.key) ? checklist[item.key] : [`Проверка ${index + 1}`, `Отметить проверку ${index + 1}`];
              return <li key={item.key} className="button-row preparation-actions">
                <span>{label}: {item.complete ? 'выполнено' : 'не выполнено'}</span>
                {(coordinator || guardian) && !item.complete && !['COMPLETED', 'ARCHIVED'].includes(plan.status) && <button disabled={busy} onClick={() => check(
                  () => lifecycleApi.completeReadinessChecklistItem(id, item.key), 'Пункт чек-листа выполнен.'
                )}>{action}</button>}
              </li>;
            })}</ul> : <p>Чек-лист пуст. Уточните список проверок у координатора.</p>}
        </section>
        {broadRead && <RequiredWork items={required} />}
      </> : <p>Проверка подготовки недоступна с вашей ролью. Готовность подтверждает координатор талантов.</p>}
    </div>
  </AppShell>;
}
