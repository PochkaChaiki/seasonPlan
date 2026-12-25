import { useEffect, useId, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { seasonNames } from '../../components/seasonDisplay.js';
import { lifecycleApi } from '../../api/lifecycleApi.js';
import { loadPlanningSnapshot, planningApi } from './planningApi.js';
import { checkedPayload, emptyPeriod, formatPeriod, metricNames, phenomenonNames, phenomenonValue, planToForm, requiredMetrics, scheduleNames, seasonalExample, validYear } from './planningForm.js';
import './seasonPlanning.css';

const initialYear = '2027';
const windowExampleKey = key => `window:${key}`;
const phenomenonExampleKey = key => `phenomenon:${key}`;
const reloadHelp = 'Загрузите сохранённые параметры и историю плана с сервера. Это не сохраняет правки в форме.';
const deleteHelp = 'Черновик исчезнет из списка планов. Продолжить работу с ним будет нельзя. Запись об удалении останется в журнале аудита.';
const calendarSources = { MOCK: 'Источник: учебный календарь (имитация).', PROVIDER: 'Источник: поставщик Природного календаря.' };
const previewClass = { pending: '', valid: '', conflict: ' warn', unavailable: ' rose' };
const calendarUnavailable = 'Результат проверки недоступен. Повторите попытку позже.';
const deleteErrors = {
  PLAN_DELETE_NOT_DRAFT: 'Удалить можно только черновик. Перечитайте план и проверьте его статус.',
  PLAN_DELETE_POLLEN_PENDING: 'Сначала сверьте состояние запроса на резерв пыльцы с хранителем пыльцы.',
  PLAN_DELETE_POLLEN_ACTIVE: 'Сначала закройте действующий резерв с помощью хранителя пыльцы.',
  PLAN_DELETE_DEPENDENCIES_ACTIVE: 'Сначала завершите связанные работы или согласуйте их закрытие.',
  PLAN_DELETE_EVIDENCE_UNAVAILABLE: 'Не удалось проверить состояние резерва пыльцы. Повторите попытку позже.'
};
const revisionNames = { CREATE: 'Создание', EDIT: 'Правка', LEGACY_BASELINE: 'Исходная версия' };
const serverFields = {
  seasonType: 'Выберите другой тип сезона.', targetTerritories: 'Проверьте территории и их пересечение с окнами других планов.',
  timeWindows: 'Проверьте, что окна проведения не пересекаются.',
  naturalPhenomenonParameters: 'Проверьте параметры природных явлений.', targetClimateMetrics: 'Проверьте целевые значения климата.',
  naturalCalendar: 'Календарь не подтвердил план. Проверьте даты и повторите проверку.'
};

function calendarResult({ source, findings }) {
  if (!Object.hasOwn(calendarSources, source) || !Array.isArray(findings) || !findings.every(finding => typeof finding === 'string')) {
    return { status: 'unavailable', message: calendarUnavailable };
  }
  return { source, status: findings.length ? 'conflict' : 'valid', findings: [...new Set(findings.map(finding =>
    finding === 'natural calendar rules reject this season plan'
      ? 'Календарь отклонил план. Проверьте даты и параметры явлений.'
      : 'Календарь нашёл ограничения. Проверьте окна проведения и повторите проверку.'))] };
}

function fieldIssues(failure) {
  return Object.fromEntries(Object.keys(failure.errors ?? {}).map(key => [key, serverFields[key]
    ?? (key.startsWith('schedule.') ? 'Проверьте начало и конец периода.' : 'Проверьте данные плана и повторите попытку.')]));
}

function needsSnapshot(failure) {
  return failure.status === 412 || failure.status === 428 || failure.code === 'PLAN_EDIT_TOKEN_INVALID';
}

export default function SeasonPlanningPage({ currentActor, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  const canPlan = currentActor?.roles?.includes('FAIRY_PLANNER') || currentActor?.role === 'FAIRY_PLANNER';
  return <PlanningEditor key={`${currentActor?.id}-${canPlan}-${id ?? 'new'}`} id={id} canPlan={canPlan} actorId={currentActor?.id} />;
}

function PlanningEditor({ id, canPlan, actorId }) {
  const navigate = useNavigate();
  const [form, setForm] = useState(() => ({ ...seasonalExample('SPRING', initialYear), targetTerritories: 'Северный лес, Центральная долина' }));
  const [year, setYear] = useState(initialYear);
  const [appliedYear, setAppliedYear] = useState(initialYear);
  const [editedExamples, setEditedExamples] = useState(() => new Set());
  const nextWindowKey = useRef(1);
  const [plan, setPlan] = useState(null);
  const [history, setHistory] = useState([]);
  const [savedForm, setSavedForm] = useState('');
  const [busy, setBusy] = useState(Boolean(id));
  const [stale, setStale] = useState(false);
  const [reload, setReload] = useState(null);
  const [fieldsVersion, setFieldsVersion] = useState(0);
  const [dateDrafts, setDateDrafts] = useState({});
  const [deleteError, setDeleteError] = useState('');
  const commandInFlight = useRef(false);
  const mounted = useRef(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [commandIssues, setCommandIssues] = useState({});
  const [historyError, setHistoryError] = useState('');
  const [preview, setPreview] = useState(null);
  const issues = { ...commandIssues, ...preview?.issues };
  const [templates, setTemplates] = useState(null);
  const ownedDraft = canPlan && plan?.status === 'DRAFT' && plan.createdBy === actorId;
  const editable = canPlan && (!id || (ownedDraft && Boolean(plan.editToken)));
  const dirty = savedForm !== JSON.stringify(form) || Object.values(dateDrafts).some(Boolean);
  const restricted = plan && !editable && (plan.status !== 'DRAFT' ? 'Редактировать можно только черновик.'
    : ownedDraft ? 'Перечитайте план перед редактированием.' : 'Редактировать черновик может только его автор.');
  const blocked = stale ? 'План изменён на сервере или версия не подтверждена. Перечитайте план, чтобы продолжить.' : restricted;
  const submitReason = !id ? 'Сначала сохраните черновик.' : dirty && editable ? 'Сохраните изменения перед отправкой.' : '';
  const deleteReason = dirty ? 'Сначала сохраните правки или перечитайте план, чтобы отказаться от них.' : '';
  const deleteBlocked = busy || Boolean(blocked || deleteReason);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    if (!id || !canPlan) return undefined;
    let active = true;
    loadPlanningSnapshot(id).then(snapshot => {
      if (!active) return;
      const loaded = planToForm(snapshot.plan, snapshot.schedule);
      nextWindowKey.current = loaded.timeWindows.length;
      setPlan(snapshot.plan);
      setForm(loaded);
      setSavedForm(JSON.stringify(loaded));
      setHistory(snapshot.history);
      setDateDrafts({});
      setFieldsVersion(version => version + 1);
      setStale(false);
      setHistoryError('');
      if (reload) setMessage(reload.discarding ? 'План перечитан. Несохранённые изменения отброшены.'
        : reload.editToken === snapshot.plan.editToken ? 'План на сервере не изменился.' : 'Загружена актуальная версия плана.');
    }).catch(failure => {
      if (!active) return;
      if (reload?.editToken) {
        if (failure.code === 'PLAN_SNAPSHOT_CHANGED' || failure.status === 404 || failure.status === 403) setStale(true);
        setError(reload.discarding ? 'Не удалось перечитать план. Правки остались в форме.'
          : 'Не удалось перечитать план. Повторите попытку.');
      } else setError(failure.status === 403 ? 'Нет доступа к плану или его истории.' : 'Не удалось загрузить план. Перечитайте его.');
    }).finally(() => {
      if (!active) return;
      commandInFlight.current = false;
      setBusy(false);
    });
    return () => { active = false; };
  }, [id, canPlan, reload]);

  function changeForm(next, example) {
    if (example) markEdited(example);
    setForm(next);
    setPreview(null);
    setTemplates(null);
    setCommandIssues({});
    setError('');
    setMessage('');
    setDeleteError('');
  }
  function changeDateDraft(key, endpoint, invalid) {
    setDateDrafts(previous => ({ ...previous, [`${key}:${endpoint}`]: invalid }));
    setPreview(null);
    setMessage('');
    setDeleteError('');
  }
  function changeSchedule(key, period) {
    changeForm({ ...form, schedule: { ...form.schedule, [key]: period } }, key);
  }
  function removeWindow(key) {
    setDateDrafts(previous => {
      const next = { ...previous };
      delete next[`${windowExampleKey(key)}:start`];
      delete next[`${windowExampleKey(key)}:end`];
      return next;
    });
    changeForm({ ...form, timeWindows: form.timeWindows.filter(row => row.key !== key) });
  }
  function requestReload() {
    if (busy || commandInFlight.current) return;
    const discarding = Boolean(plan && dirty);
    if (discarding && !window.confirm('Перечитать план с сервера? Несохранённые изменения будут отброшены только после успешной загрузки.')) return;
    commandInFlight.current = true;
    setBusy(true);
    setPreview(null);
    setError('');
    setDeleteError('');
    setCommandIssues({});
    setMessage('');
    setReload({ editToken: plan?.editToken, discarding });
  }
  function markEdited(example) {
    setEditedExamples(previous => previous.has(example) ? previous : new Set([...previous, example]));
  }
  function applyExample(seasonType, startYear) {
    if (id) return changeForm({ ...form, seasonType });
    const example = seasonalExample(seasonType, startYear);
    changeForm({ ...form, seasonType,
      timeWindows: form.timeWindows.map(row => row.key === example.timeWindows[0].key && !editedExamples.has(windowExampleKey(row.key))
        ? example.timeWindows[0] : row),
      schedule: Object.fromEntries(Object.entries(example.schedule).map(([key, period]) => [key, editedExamples.has(key) ? form.schedule[key] : period])),
      naturalPhenomenonParameters: form.naturalPhenomenonParameters.map(row => row.catalogued && !editedExamples.has(phenomenonExampleKey(row.key))
        ? example.naturalPhenomenonParameters[0] : row),
      targetClimateMetrics: { ...form.targetClimateMetrics, ...Object.fromEntries(Object.entries(example.targetClimateMetrics).filter(([key]) => !editedExamples.has(key))) }
    });
  }
  function changeYear(value) {
    setYear(value);
    setPreview(null);
    if (validYear(value)) { setAppliedYear(value); applyExample(form.seasonType, value); }
  }
  async function run(command, onSuccess, failureMessage, onFailure) {
    if (busy || commandInFlight.current) return;
    commandInFlight.current = true;
    setBusy(true);
    setPreview(null);
    setError('');
    setDeleteError('');
    setCommandIssues({});
    setMessage('');
    try {
      const result = await command();
      if (mounted.current) await onSuccess(result);
    } catch (failure) {
      if (needsSnapshot(failure)) setStale(true);
      if (onFailure) onFailure(failure);
      else if (failure.validation) {
        setError('Исправьте отмеченные поля.');
        setCommandIssues(failure.validation);
      } else if (!needsSnapshot(failure)) {
        setCommandIssues(fieldIssues(failure));
        setError(failure.code === 'CSRF_INVALID' ? failure.message : failure.status === 403 ? 'У вас нет прав на это действие.' : failureMessage);
      }
    } finally {
      commandInFlight.current = false;
      setBusy(false);
    }
  }
  async function checkCalendar(event) {
    if (busy || commandInFlight.current || !editable || stale || preview?.status === 'pending') return;
    setPreview(null);
    if (!event.currentTarget.form.reportValidity()) return;
    setError('');
    setCommandIssues({});
    let payload;
    try { payload = checkedPayload(form); }
    catch (failure) {
      setError('Исправьте отмеченные поля.');
      setCommandIssues(failure.validation);
      return;
    }
    const pending = { status: 'pending' };
    setPreview(pending);
    function finish(result) {
      setPreview(current => current === pending ? result : current);
    }
    try {
      finish(calendarResult(await planningApi.previewCalendar(payload)));
    } catch (failure) {
      finish({ status: 'unavailable', issues: fieldIssues(failure), message: failure.code === 'CSRF_INVALID' ? failure.message
        : failure.status === 403 ? 'У вас нет прав на проверку календаря.'
        : failure.status === 400 ? 'Результат проверки недоступен. Проверьте поля плана и повторите попытку.' : calendarUnavailable });
    }
  }
  function deleteDraft() {
    if (commandInFlight.current || !ownedDraft || !editable || deleteBlocked) return;
    if (!window.confirm(`Удалить черновик? ${deleteHelp}`)) return;
    run(() => planningApi.deleteDraft(id, plan.editToken), () => navigate('/', { replace: true }), '', failure => {
      if (needsSnapshot(failure)) setDeleteError('Черновик не удалён. Перечитайте план и повторите попытку.');
      else if (failure.status === 404) {
        setStale(true);
        setDeleteError('Черновик не найден. Вернитесь в каталог планов и проверьте список.');
      } else if (failure.code === 'CSRF_INVALID') setDeleteError(failure.message);
      else if (failure.status === 403) setDeleteError('У вас нет прав на удаление этого черновика.');
      else if (Object.hasOwn(deleteErrors, failure.code)) {
        if (failure.code === 'PLAN_DELETE_NOT_DRAFT') setStale(true);
        setDeleteError(`Черновик не удалён. ${deleteErrors[failure.code]}`);
      } else setDeleteError('Не удалось подтвердить удаление. Перечитайте план или проверьте каталог перед повторной попыткой.');
    });
  }
  async function refreshHistory() {
    try { setHistory(await planningApi.materialHistory(id)); setHistoryError(''); }
    catch { setHistoryError('Не удалось обновить историю изменений.'); }
  }
  const openDraft = result => navigate(`/season-plans/${encodeURIComponent(result.id)}/edit`, { replace: true });
  function validateAndRun(event, command, onSuccess, failureMessage) {
    const editor = event.currentTarget.form ?? event.currentTarget;
    if (editor.reportValidity()) run(() => command(checkedPayload(form)), onSuccess, failureMessage);
  }
  function save(event) {
    event.preventDefault();
    if (busy || !editable || stale) return;
    if (!id) validateAndRun(event, lifecycleApi.createPlan, openDraft, 'Не удалось сохранить черновик.');
    else validateAndRun(event, payload => lifecycleApi.updatePlan(id, payload, plan.editToken), async result => {
      setPlan(result); setSavedForm(JSON.stringify(form)); setMessage('Черновик сохранён.'); await refreshHistory();
    }, 'Не удалось сохранить изменения.');
  }
  function submit(event) {
    if (!id || !editable || dirty || stale || !event.currentTarget.form.reportValidity()) return;
    run(() => lifecycleApi.submitPlan(id), async result => {
      setPlan(result); setMessage('План отправлен на согласование.'); await refreshHistory();
    }, 'Не удалось отправить план.');
  }
  function changeParameter(index, field, value) {
    const parameter = form.naturalPhenomenonParameters[index];
    changeForm({ ...form, naturalPhenomenonParameters: form.naturalPhenomenonParameters.map((row, i) => i === index ? { ...row, [field]: value } : row) },
      parameter.catalogued ? phenomenonExampleKey(parameter.key) : undefined);
  }
  const optionalMetric = 'migration_index';
  const metrics = [...new Set([...requiredMetrics, ...Object.keys(form.targetClimateMetrics)])];
  const addMetricReason = metrics.includes(optionalMetric) ? 'Все доступные метрики уже добавлены.' : '';

  return <AppShell title="Планирование сезона" plan={plan}>
    {!canPlan ? null : <div className="planning-work">
      {busy && !plan && id && <p role="status">Загружаем план…</p>}
      {(!id || plan) && <form className="card planning-form" noValidate onSubmit={save}>
        <div className="planning-toolbar">
          <h2>{id ? 'Параметры плана' : 'Новый черновик'}</h2>
          <div className="button-row">
            <button type="submit" className="primary" disabled={busy || !editable || stale} aria-describedby={blocked ? 'planning-blocked' : undefined}>{id ? 'Обновить текущий черновик' : 'Сохранить новый черновик'}</button>
            <button type="button" disabled={busy || !editable || stale || !plan || dirty} aria-describedby={blocked ? 'planning-blocked' : submitReason ? 'planning-submit-reason' : undefined} onClick={submit}>Отправить на согласование</button>
          </div>
          {blocked && <p className="note warn" id="planning-blocked" role="status">{blocked}</p>}
          {!blocked && submitReason && <p className="planning-help" id="planning-submit-reason">{submitReason}</p>}
          <div className="button-row">
            <button type="button" disabled={busy || !editable || stale || preview?.status === 'pending'} onClick={checkCalendar}>Проверить календарь</button>
            {!id && <button type="button" disabled={busy} onClick={event => validateAndRun(event, planningApi.findTemplates, setTemplates, 'Архивные шаблоны недоступны. Повторите попытку позже.')}>Найти архивные шаблоны</button>}
            {id && <button type="button" disabled={busy} aria-describedby="planning-reload-help" onClick={requestReload}>Перечитать план</button>}
            {id && <Link to="/season-plans/new">Начать новый черновик</Link>}
          </div>
          {id && <p className="planning-help" id="planning-reload-help">{reloadHelp}</p>}
        </div>
        {message && <p role="status" className="note">{message}</p>}
        {error && <p role="alert" className="note rose">{error}</p>}
        {issues.naturalCalendar && <p role="alert" className="planning-error">{issues.naturalCalendar}</p>}
        <div aria-live="polite">
          {preview && <section className={`note${previewClass[preview.status]}`}><h3>Предварительная проверка календаря</h3>
            {preview.source && <p>{calendarSources[preview.source]}</p>}
            {preview.status === 'pending' && <p>Проверяем календарь…</p>}
            {preview.status === 'valid' && <p>Календарных ограничений не найдено.</p>}
            {preview.status === 'conflict' && <ul>{preview.findings.map(finding => <li key={finding}>{finding}</li>)}</ul>}
            {preview.status === 'unavailable' && <p>{preview.message}</p>}
            <p className="planning-help">Это не согласование, не проверка пересечений с другими планами и не заменяет проверку при сохранении и отправке.</p>
          </section>}
        </div>
        {templates && <section className="note" aria-live="polite"><h3>Архивные шаблоны</h3>
          {templates.candidates.length === 0 && <p>Шаблоны не найдены.</p>}
          {templates.candidates.map(candidate => <div className="planning-template" key={candidate.archivedPlanId}>
            <p>{seasonNames[candidate.parameters.seasonType] ?? 'Сезон'} — {candidate.parameters.targetTerritories.join(', ')}</p>
            <button type="button" disabled={busy} onClick={() => run(() => planningApi.copyDraft(candidate.archivedPlanId), openDraft, 'Не удалось скопировать шаблон.')}>Копировать в черновик</button>
          </div>)}
        </section>}
        <fieldset key={fieldsVersion} className="planning-fields" disabled={busy || !editable || stale}>
          <div className="planning-season-fields">
            <PlanningField label="Тип сезона" issue={issues.seasonType}>{props => <select {...props} value={form.seasonType} onChange={event => applyExample(event.target.value, appliedYear)}>
              {!Object.hasOwn(seasonNames, form.seasonType) && <option value={form.seasonType}>Сезон вне справочника</option>}
              {Object.entries(seasonNames).map(([type, label]) => <option key={type} value={type}>{label}</option>)}
            </select>}</PlanningField>
            {!id && <PlanningField label="Год начала сезона" issue={year && !validYear(year) ? 'Введите год от 1000 до 9998.' : ''}>{props => <input {...props} required pattern="[1-9][0-9]{3}" maxLength={4} inputMode="numeric" value={year} onChange={event => {
              event.target.setCustomValidity(validYear(event.target.value) ? '' : 'Введите год от 1000 до 9998.');
              changeYear(event.target.value);
            }} />}</PlanningField>}
          </div>
          {!id && <p className="planning-help">Это пример для нового плана. При смене сезона или года ваши правки и территории сохранятся.</p>}
          <PlanningField label="Целевые территории" issue={issues.targetTerritories}>{props => <textarea {...props} rows={2} value={form.targetTerritories} onChange={event => changeForm({ ...form, targetTerritories: event.target.value })} />}</PlanningField>
          <section className="planning-section"><h3>Расписание</h3>
            {form.schedule ? Object.entries(scheduleNames).map(([key, title]) => <IntervalEditor key={key}
              title={title} startLabel={key === 'seasonPeriod' ? `${title}: начало` : undefined}
              value={form.schedule[key]} issue={issues[`schedule.${key}`]} onEdit={() => markEdited(key)}
              onDraftChange={(endpoint, invalid) => changeDateDraft(key, endpoint, invalid)}
              onChange={period => changeSchedule(key, period)} />) : <>
              <p>Именованное расписание отсутствует.</p>
              <button type="button" onClick={() => changeForm({ ...form, schedule: Object.fromEntries(Object.keys(scheduleNames).map(key => [key, emptyPeriod()])) })}>Задать расписание</button>
            </>}
          </section>
          <section className="planning-section"><h3>Окна проведения</h3>
            {issues.timeWindows && <p role="alert" className="planning-error">{issues.timeWindows}</p>}
            {form.timeWindows.map(({ key, period }, index) => <div className="planning-window" key={key}>
              <IntervalEditor title={`Окно ${index + 1}`} value={period} issue={issues[`timeWindows.${index}`]}
                onEdit={() => markEdited(windowExampleKey(key))}
                onDraftChange={(endpoint, invalid) => changeDateDraft(windowExampleKey(key), endpoint, invalid)}
                onChange={value => changeForm({ ...form, timeWindows: form.timeWindows.map(item => item.key === key ? { ...item, period: value } : item) }, windowExampleKey(key))} />
              <button type="button" disabled={form.timeWindows.length === 1} aria-describedby={form.timeWindows.length === 1 ? 'planning-last-window' : undefined} onClick={() => removeWindow(key)}>Удалить окно {index + 1}</button>
              {form.timeWindows.length === 1 && <p className="planning-help" id="planning-last-window">Оставьте хотя бы одно окно.</p>}
            </div>)}
            <button type="button" onClick={() => changeForm({ ...form, timeWindows: [...form.timeWindows, { key: nextWindowKey.current++, period: emptyPeriod() }] })}>Добавить окно</button>
          </section>
          <section className="planning-section"><h3>Природные явления</h3>
            {issues.naturalPhenomenonParameters && <p role="alert" className="planning-error">{issues.naturalPhenomenonParameters}</p>}
            {form.naturalPhenomenonParameters.map(({ key, value, catalogued }, index) => <div className="planning-pair" key={index}>
              {catalogued
                ? <PlanningField label={phenomenonNames[key]} issue={issues[`parameter.${index}.value`]}>{props => <input {...props} value={phenomenonValue(key, value)} onChange={event => changeParameter(index, 'value', event.target.value)} />}</PlanningField>
                : <>
                  <PlanningField label={`Обозначение параметра ${index + 1}`} issue={issues[`parameter.${index}.key`]}>{props => <input {...props} value={key} onChange={event => changeParameter(index, 'key', event.target.value)} />}</PlanningField>
                  <PlanningField label={`Значение параметра ${index + 1}`} issue={issues[`parameter.${index}.value`]}>{props => <input {...props} value={value} onChange={event => changeParameter(index, 'value', event.target.value)} />}</PlanningField>
                </>}
              <button type="button" disabled={form.naturalPhenomenonParameters.length === 1} aria-describedby={form.naturalPhenomenonParameters.length === 1 ? 'planning-last-phenomenon' : undefined} onClick={() => changeForm({ ...form, naturalPhenomenonParameters: form.naturalPhenomenonParameters.filter((_, i) => index !== i) })}>Удалить параметр {index + 1}</button>
            </div>)}
            {form.naturalPhenomenonParameters.length === 1 && <p className="planning-help" id="planning-last-phenomenon">Оставьте хотя бы одно природное явление.</p>}
            <button type="button" onClick={() => changeForm({ ...form, naturalPhenomenonParameters: [...form.naturalPhenomenonParameters, { key: '', value: '' }] })}>Добавить параметр</button>
          </section>
          <section className="planning-section"><h3>Целевые значения климата</h3>
            {issues.targetClimateMetrics && <p role="alert" className="planning-error">{issues.targetClimateMetrics}</p>}
            <div className="planning-metrics">{metrics.map(key => <div key={key} className="planning-metric">
              <PlanningField label={Object.hasOwn(metricNames, key) ? metricNames[key] : 'Неизвестная метрика'} issue={issues[`metric.${key}`]}>{props => <input {...props} inputMode="decimal" value={form.targetClimateMetrics[key] ?? ''} onChange={event => changeForm({ ...form, targetClimateMetrics: { ...form.targetClimateMetrics, [key]: event.target.value } }, key)} />}</PlanningField>
              {!requiredMetrics.includes(key) && <button type="button" onClick={() => changeForm({ ...form, targetClimateMetrics: Object.fromEntries(Object.entries(form.targetClimateMetrics).filter(([name]) => name !== key)) }, key)}>Удалить: {Object.hasOwn(metricNames, key) ? metricNames[key] : 'неизвестная метрика'}</button>}
            </div>)}</div>
            <button type="button" disabled={Boolean(addMetricReason)} aria-describedby={addMetricReason ? 'planning-add-metric' : undefined} onClick={() => changeForm({ ...form, targetClimateMetrics: { ...form.targetClimateMetrics, [optionalMetric]: '' } }, optionalMetric)}>Добавить метрику</button>
            {addMetricReason && <p className="planning-help" id="planning-add-metric">{addMetricReason}</p>}
          </section>
        </fieldset>
      </form>}
      {!plan && id && error && <div className="card planning-form">
        <p role="alert">{error}</p>
        <p className="planning-help" id="planning-reload-help">{reloadHelp}</p>
        <button type="button" disabled={busy} aria-describedby="planning-reload-help" onClick={requestReload}>Перечитать план</button>
      </div>}
      {ownedDraft && <section className="card planning-delete" aria-labelledby="planning-delete-title">
        <h2 id="planning-delete-title">Удаление черновика</h2>
        <p id="planning-delete-help">{deleteHelp}</p>
        {deleteReason && <p className="planning-help" id="planning-delete-reason">{deleteReason}</p>}
        {deleteError && <p className="note rose" role="alert">{deleteError}</p>}
        <button type="button" disabled={deleteBlocked} className="planning-delete-button"
          aria-describedby={['planning-delete-help', blocked && 'planning-blocked', deleteReason && 'planning-delete-reason'].filter(Boolean).join(' ')} onClick={deleteDraft}>Удалить черновик</button>
      </section>}
      {plan && <section className="card planning-history">
        <h2>История изменений</h2>
        {!plan.approvalComment ? null : <p><strong>Комментарий согласования:</strong> {plan.approvalComment}</p>}
        {historyError && <p role="alert">{historyError}</p>}
        {history.map(({ stamp, material }) => <details key={stamp.number}>
          <summary>Версия {stamp.number} — {revisionNames[stamp.reason] ?? 'Изменение'} — {formatDateTime(stamp.capturedAt, { seconds: true })}</summary>
          <p>{seasonNames[material.seasonType] ?? 'Сезон'} · {(material.targetTerritories ?? []).join(', ')}</p>
          <ul>
            {Object.entries(material.schedule ?? {}).map(([key, period]) => period && <li key={key}>{scheduleNames[key]}: {formatPeriod(period)}</li>)}
            {(material.timeWindows ?? []).map((period, index) => <li key={index}>Окно {index + 1}: {formatPeriod(period)}</li>)}
            {Object.entries(material.naturalPhenomenonParameters ?? {}).map(([key, value]) => <li key={key}>{phenomenonNames[key] ?? 'Природное явление'}: {phenomenonValue(key, value)}</li>)}
            {Object.entries(material.targetClimateMetrics ?? {}).map(([key, value]) => <li key={key}>{metricNames[key] ?? 'Метрика'}: {value}</li>)}
          </ul>
        </details>)}
      </section>}
    </div>}
  </AppShell>;
}


function IntervalEditor({ title, value, issue, onEdit, onChange, onDraftChange, startLabel }) {
  return <div onChangeCapture={onEdit}>
    <DateTimePeriod label={title} startLabel={startLabel} value={value} invalid={Boolean(issue)} onChange={onChange} onDraftChange={onDraftChange} required />
    {issue && <p role="alert" className="planning-error">{issue}</p>}
  </div>;
}

function PlanningField({ label, issue, children }) {
  const id = useId();
  return <div className="field planning-field">
    <label htmlFor={id}>{label}</label>
    {children({ id, 'aria-invalid': Boolean(issue) || undefined, 'aria-describedby': issue ? `${id}-error` : undefined })}
    {issue && <p id={`${id}-error`} className="planning-error" role="alert">{issue}</p>}
  </div>;
}
