import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import LoadingState from '../../components/LoadingState.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { seasonNames } from '../../components/seasonDisplay.js';
import { calendarRenewalBlock } from '../ritual/ritualDisplay.js';
import { categoryName } from '../tasks/workDisplay.js';
import { roleNames } from '../seasonDirectory/seasonNavigation.js';
import { formatPeriod, metricNames, phenomenonNames, phenomenonValue } from '../seasonPlanning/planningForm.js';
import './planReview.css';
import { lifecycleApi } from '../../api/lifecycleApi.js';

const newCondition = () => ({ key: '', displayText: '', evidenceRequirement: '', ownerRole: 'TALENT_COORDINATOR' });
const ownerRoles = ['TALENT_COORDINATOR', 'POLLEN_GUARDIAN', 'CHIEF_GUARDIAN', 'FAIRY_PLANNER'];
const ownerName = role => role === 'FAIRY_PLANNER' ? 'Автор плана' : roleNames[role] ?? 'Роль не указана';
const conditionFields = {
  key: ['Ключ условия', 'Введите обозначение условия.'],
  displayText: ['Название условия', 'Введите название условия.'],
  evidenceRequirement: ['Требуемое подтверждение', 'Укажите, чем подтвердить условие.']
};
const auditActions = {
  SEASON_PLAN_SUBMITTED: 'План отправлен на согласование', SEASON_PLAN_VERIFIED: 'План проверен',
  SEASON_PLAN_APPROVED: 'План утверждён', SEASON_PLAN_RETURNED: 'План возвращён на доработку'
};
const decisionErrors = {
  pollenReservation: 'Для утверждения нужен подтверждённый резерв пыльцы по текущей версии плана.',
  naturalCalendar: 'Календарь не подтвердил план. Проверьте даты.',
  status: 'Статус плана изменился. Обновите страницу перед повтором.'
};

export default function PlanReviewPage({ currentActor, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  const roles = currentActor?.roles ?? [currentActor?.role];
  return <ReviewEditor key={`${id}-${currentActor?.id}-${roles.join(',')}`} id={id} actor={currentActor} />;
}

function ReviewEditor({ id, actor }) {
  const canDecide = actor?.roles?.includes('CHIEF_GUARDIAN') || actor?.role === 'CHIEF_GUARDIAN';
  const [plan, setPlan] = useState(null);
  const [readiness, setReadiness] = useState(null);
  const [readinessError, setReadinessError] = useState('');
  const [comment, setComment] = useState('');
  const [history, setHistory] = useState([]);
  const [historyError, setHistoryError] = useState('');
  const [conditions, setConditions] = useState([]);
  const [condition, setCondition] = useState(newCondition);
  const [conditionIssues, setConditionIssues] = useState({});
  const canLoad = Boolean(id && actor);
  const [busy, setBusy] = useState(canLoad);
  const [message, setMessage] = useState('');
  const [error, setError] = useState(null);
  const canVerify = canDecide && plan?.status === 'SUBMITTED';
  const canApprove = canDecide && plan?.status === 'VERIFIED';
  const canReturn = canVerify || canApprove;
  const canViewOwnHistory = !canDecide && (actor?.roles?.includes('FAIRY_PLANNER') || actor?.role === 'FAIRY_PLANNER')
    && Boolean(actor?.id && plan?.createdBy === actor.id);
  const hasUnaddedCondition = [condition.key, condition.displayText, condition.evidenceRequirement].some((value) => value.trim());

  useEffect(() => {
    if (!canLoad) return undefined;
    let active = true;
    lifecycleApi.getPlan(id).then(async (loadedPlan) => {
      const [readinessResult, historyResult] = await Promise.allSettled([
        lifecycleApi.getReadiness(id),
        canDecide ? lifecycleApi.getReviewHistory(id) : Promise.resolve([])
      ]);
      if (!active) return;
      setPlan(loadedPlan);
      if (readinessResult.status === 'fulfilled') setReadiness(readinessResult.value);
      else setReadinessError('Не удалось загрузить готовность к запуску.');
      if (historyResult.status === 'fulfilled') setHistory(historyResult.value);
      else setHistoryError('Не удалось загрузить историю аудита.');
    }).catch((loadError) => { if (active) setError(loadError); })
      .finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [id, canDecide, canLoad]);

  useEffect(() => {
    if (!canViewOwnHistory) return undefined;
    let active = true;
    lifecycleApi.getReviewHistory(id)
      .then((entries) => { if (active) setHistory(entries); })
      .catch(() => { if (active) setHistoryError('Не удалось загрузить историю аудита'); });
    return () => { active = false; };
  }, [id, canViewOwnHistory]);

  async function decide(action) {
    setBusy(true);
    setMessage('');
    setError(null);
    try {
      const result =
        action === 'verify'
          ? await lifecycleApi.verifyPlan(id)
          : action === 'approve'
            ? await lifecycleApi.approvePlan(id, { comment, conditions }, actor)
            : await lifecycleApi.returnPlan(id, { comment }, actor);
      setPlan(result);
      setComment('');
      setConditions([]);
      setCondition(newCondition());
      setConditionIssues({});
      setReadiness(null);
      setReadinessError('');
      setHistory([]);
      setHistoryError('');
      lifecycleApi.getReviewHistory(id).then(setHistory).catch(() => setHistoryError('Не удалось обновить историю аудита'));
      setMessage(action === 'verify' ? 'План проверен' : result.status === 'APPROVED' ? 'План утверждён' : 'План возвращён на доработку');
      try {
        setReadiness(await lifecycleApi.getReadiness(id));
      } catch {
        setReadinessError('Не удалось обновить готовность');
      }
    } catch (decisionError) {
      setError(decisionError);
    } finally {
      setBusy(false);
    }
  }

  function clearCondition() {
    setCondition(newCondition());
    setConditionIssues({});
  }
  function addCondition(event) {
    const next = Object.fromEntries(Object.entries(condition).map(([field, value]) => [field, value.trim()]));
    const issues = Object.fromEntries(Object.entries(conditionFields).filter(([field]) => !next[field]).map(([field, [, required]]) => [field, required]));
    if (conditions.some(item => item.key === next.key)) issues.key = 'Это обозначение уже используется.';
    if (Object.keys(issues).length) {
      setConditionIssues(issues);
      event.currentTarget.form.elements.namedItem(Object.keys(issues)[0])?.focus();
      return;
    }
    setConditions([...conditions, next]);
    clearCondition();
  }

  if (busy && !plan) return <AppShell title="Согласование сезонного плана"><LoadingState label="Загружаем план и готовность…" /></AppShell>;

  const noDecision = plan?.status === 'DRAFT' ? 'Планировщик должен отправить план на согласование.' : 'На этом этапе решение недоступно.';
  const verifyReason = !canVerify ? canApprove ? 'План уже проверен.' : noDecision : '';
  const approveReason = !canApprove ? canVerify ? 'Сначала проверьте план.' : noDecision
    : hasUnaddedCondition ? 'Добавьте условие или очистите его поля.' : '';
  const returnReason = !canReturn ? noDecision : !comment.trim() ? 'Укажите, что нужно исправить.' : '';
  const actions = [
    { kind: 'verify', primary: canVerify, label: 'Проверить план', reason: verifyReason },
    { kind: 'approve', primary: canApprove, label: 'Утвердить план', reason: approveReason },
    { kind: 'return', label: 'Вернуть на доработку', reason: returnReason }
  ];
  if (canApprove) [actions[0], actions[1]] = [actions[1], actions[0]];
  const commentIssue = error?.errors?.comment && 'Укажите, что нужно исправить.';
  const conditionIssue = error?.errors?.conditions && 'Проверьте обозначения, подтверждения и ответственных в добавленных условиях.';
  const blockers = Object.keys(error?.errors ?? {}).filter(key => key !== 'comment' && key !== 'conditions');
  const decisionError = error?.code === 'CSRF_INVALID' ? error.message : error?.status === 403 ? 'У вас нет прав на это действие.'
    : !plan ? 'Не удалось загрузить план. Обновите страницу.' : 'Решение не принято. Проверьте данные и повторите попытку.';

  return <AppShell title="Согласование сезонного плана" plan={plan}>
    <div className="review-work">
      {error && <div role="alert" className="note rose">{decisionError}
        {!!blockers.length && <ul>{[...new Set(blockers.map(key => decisionErrors[key] ?? 'Проверьте параметры плана.'))].map(reason => <li key={reason}>{reason}</li>)}</ul>}
      </div>}
      {canDecide && <>
        <section className="card review-decision">
          <h2>Решение</h2>
          <div className="button-row review-actions">
            {actions.map(({ kind, primary, label, reason }) => {
              const repeats = kind !== 'verify' && reason && reason === verifyReason;
              return <DecisionButton key={kind} kind={kind} primary={primary} label={label} disabled={busy || Boolean(reason)}
                reason={repeats ? '' : reason} describedBy={repeats ? 'review-verify-reason' : undefined} onClick={decide} />;
            })}
          </div>
          {message && <p className="note" role="status">{message}</p>}
          {canReturn && <form className="review-fields" onSubmit={event => event.preventDefault()}>
            <div className="field review-field">
              <label htmlFor="review-comment">Комментарий к решению</label>
              <textarea id="review-comment" value={comment} disabled={busy} aria-invalid={Boolean(commentIssue) || undefined} aria-describedby={commentIssue ? 'review-comment-error' : undefined} onChange={event => setComment(event.target.value)} />
              {commentIssue && <p className="review-field-error" id="review-comment-error" role="alert">{commentIssue}</p>}
            </div>
            {canApprove && <fieldset className="review-fields review-conditions" disabled={busy}>
              <legend>Условия утверждения</legend>
              {conditions.length > 0 && <ul className="review-condition-list">{conditions.map(item => <li key={item.key}>
                <div><strong>{item.displayText}</strong><p>{item.evidenceRequirement} · {ownerName(item.ownerRole)}</p></div>
                <button type="button" aria-label={`Удалить условие: ${item.displayText}`} onClick={() => setConditions(conditions.filter(entry => entry.key !== item.key))}>Удалить</button>
              </li>)}</ul>}
              {conditionIssue && <p className="review-field-error" role="alert">{conditionIssue}</p>}
              <div className="review-condition-fields">
                {Object.entries(conditionFields).map(([field, [label]]) => <div key={field} className="field review-field">
                  <label htmlFor={`review-condition-${field}`}>{label}</label>
                  <input id={`review-condition-${field}`} name={field} value={condition[field]} aria-invalid={Boolean(conditionIssues[field]) || undefined}
                    aria-describedby={conditionIssues[field] ? `review-condition-${field}-error` : undefined} onChange={event => {
                      setCondition({ ...condition, [field]: event.target.value });
                      setConditionIssues({ ...conditionIssues, [field]: undefined });
                    }} />
                  {conditionIssues[field] && <p className="review-field-error" id={`review-condition-${field}-error`} role="alert">{conditionIssues[field]}</p>}
                </div>)}
                <label className="field review-field">Роль владельца<select value={condition.ownerRole} onChange={event => setCondition({ ...condition, ownerRole: event.target.value })}>
                  {ownerRoles.map(role => <option key={role} value={role}>{ownerName(role)}</option>)}
                </select></label>
              </div>
              <div className="button-row">
                <button type="button" onClick={addCondition}>Добавить условие</button>
                {hasUnaddedCondition && <button type="button" onClick={clearCondition}>Очистить поля условия</button>}
              </div>
            </fieldset>}
          </form>}
        </section>
        {plan && <section className="card review-summary">
          <h2>Сводка плана</h2>
          <SummaryRows plan={plan} />
          <Readiness readiness={readiness} plan={plan} error={readinessError} />
        </section>}
      </>}
      {(canViewOwnHistory || canDecide && plan) && <section className="card review-history"><AuditHistory history={history} error={historyError} /></section>}
    </div>
  </AppShell>;
}

function DecisionButton({ kind, primary, label, disabled, reason, describedBy, onClick }) {
  const reasonId = `review-${kind}-reason`;
  return <div>
    <button type="button" className={primary ? 'primary' : undefined} disabled={disabled} aria-describedby={reason ? reasonId : describedBy} onClick={() => onClick(kind)}>{label}</button>
    {reason && <p id={reasonId} className="review-help">{reason}</p>}
  </div>;
}

function Readiness({ readiness, plan, error }) {
  if (error) return <p className="note rose" role="alert">{error}</p>;
  if (!readiness) return null;
  if (readiness.ready === true) return <p className="note">Готовность: да.</p>;
  const blockers = [...new Set(Object.keys(readiness.errors ?? {}).map(key => {
    const condition = plan.approvalConditions?.find(item => item.key === key);
    if (condition) return `Подтвердите условие «${condition.displayText}».`;
    switch (key) {
      case 'pollen-confirmed': case 'pollenReservation': return 'Подтвердите резерв пыльцы.';
      case 'pollen': return 'Нет подтверждённого резерва.';
      case 'critical-incident': return 'Устраните открытые критические инциденты.';
      case 'readinessChecklist': return 'Завершите проверку готовности.';
      case 'calendar-evidence': return calendarRenewalBlock;
      case 'approvalConditions': return 'Проверьте подтверждения условий утверждения.';
      default:
        if (key.startsWith('category:')) return `Нет задачи в категории «${categoryName(key.slice(9))}».`;
        if (key.startsWith('task-category:')) return 'Укажите подходящую категорию у каждой задачи.';
        if (key.startsWith('task:')) return 'Переведите подготовленные задачи в статус «Готово».';
        if (/^(assignment|role):/.test(key)) return 'Подтвердите исполнителей обязательных задач.';
        return 'Проверьте остальные условия готовности.';
    }
  }))];
  return <div className="note warn"><strong>Готовность: нет.</strong>
    {blockers.length ? <ul>{blockers.map(reason => <li key={reason}>{reason}</li>)}</ul> : <p>Причины не получены. Обновите страницу.</p>}
  </div>;
}

function reviewComment(entry) {
  if (entry.action !== 'SEASON_PLAN_RETURNED') return entry.comment;
  return entry.comment?.replace(/ \[reservation=[0-9a-f-]{36}; operation=[0-9a-f-]{36}\]$/i, '');
}

function AuditHistory({ history, error }) {
  const decisions = history.filter(entry => Object.hasOwn(auditActions, entry.action));
  return <>
    <h2>История согласования</h2>
    {error ? <p role="alert" className="note rose">{error}</p> : decisions.length === 0 ? <p>История пуста</p> : <ul>{decisions.map(entry => {
      const comment = reviewComment(entry);
      return <li key={entry.id ?? `${entry.action}-${entry.createdAt}`}>
        <strong>{auditActions[entry.action]}</strong>
        <time dateTime={entry.createdAt}>{formatDateTime(entry.createdAt, { seconds: true })}</time>
        {comment && <p>{comment}</p>}
      </li>;
    })}</ul>}
  </>;
}

function SummaryRows({ plan }) {
  const list = (items) => items.length ? <ul>{items.map((item, index) => <li key={index}>{item}</li>)}</ul> : '—';
  return <dl className="review-facts">
    <dt>Тип сезона</dt><dd>{seasonNames[plan.seasonType] ?? 'Сезон вне справочника'}</dd>
    <dt>Территории</dt><dd>{(plan.targetTerritories ?? []).join(', ') || '—'}</dd>
    <dt>Окна проведения</dt><dd>{list((plan.timeWindows ?? []).map(formatPeriod))}</dd>
    <dt>Климатические цели</dt><dd>{list(Object.entries(plan.targetClimateMetrics ?? {}).map(([key, value]) => `${metricNames[key] ?? 'Метрика'}: ${String(value).replace('.', ',')}`))}</dd>
    <dt>Природные явления</dt><dd>{list(Object.entries(plan.naturalPhenomenonParameters ?? {}).map(([key, value]) => `${phenomenonNames[key] ?? 'Природное явление'}: ${phenomenonValue(key, value)}`))}</dd>
    <dt>Условия утверждения</dt><dd>{list((plan.approvalConditions ?? []).map(item => `${item.displayText} — ${item.evidenceRequirement} (${ownerName(item.ownerRole)})`))}</dd>
    <dt>Комментарий согласования</dt><dd>{plan.approvalComment || '—'}</dd>
  </dl>;
}
