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
const revisionNames = { CREATE: 'Создание', EDIT: 'Правка', LEGACY_BASELINE: 'Исходная версия' };
const serverFields = {
  seasonType: 'Выберите другой тип сезона.', targetTerritories: 'Проверьте территории и их пересечение с окнами других планов.',
  timeWindows: 'Проверьте, что окна проведения не пересекаются.',
  naturalPhenomenonParameters: 'Проверьте параметры природных явлений.', targetClimateMetrics: 'Проверьте целевые значения климата.',
  naturalCalendar: 'Календарь не подтвердил план. Проверьте даты и повторите проверку.'
};

function calendarFindings(preview) {
  const findings = preview.evidence?.findings;
  if (!Array.isArray(findings)) return ['Не удалось получить результат проверки. Повторите попытку.'];
  return [...new Set(findings.map(finding => finding === 'natural calendar rules reject this season plan'
    ? 'Календарь отклонил план. Проверьте даты и параметры явлений.'
    : 'Календарь нашёл ограничения. Проверьте окна проведения и повторите проверку.'))];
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
  const [reload, setReload] = useState(0);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [issues, setIssues] = useState({});
  const [historyError, setHistoryError] = useState('');
  const [preview, setPreview] = useState(null);
  const [templates, setTemplates] = useState(null);
  const editable = canPlan && (!id || (plan?.status === 'DRAFT' && plan?.createdBy === actorId && Boolean(plan?.editToken)));
  const dirty = savedForm !== JSON.stringify(form);
  const restricted = plan && !editable && (plan.status !== 'DRAFT' ? 'Редактировать можно только черновик.' : 'Редактировать черновик может только его автор.');
  const blocked = stale ? 'План изменён на сервере. Перечитайте план: несохранённые изменения будут заменены.' : restricted;
  const submitReason = !id ? 'Сначала сохраните черновик.' : dirty && editable ? 'Сохраните изменения перед отправкой.' : '';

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
      setStale(false);
    }).catch(failure => {
      if (!active) return;
      setError(failure.status === 403 ? 'Нет доступа к плану или его истории.' : 'Не удалось загрузить план. Перечитайте его.');
    }).finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [id, canPlan, reload]);

  function changeForm(next, example) {
    if (example) markEdited(example);
    setForm(next);
    setPreview(null);
    setTemplates(null);
    setIssues({});
    setError('');
  }
  function requestReload() {
    setBusy(true);
    setPlan(null);
    setError('');
    setIssues({});
    setMessage('');
    setHistoryError('');
    setReload(value => value + 1);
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
    if (validYear(value)) { setAppliedYear(value); applyExample(form.seasonType, value); }
  }
  async function run(command, onSuccess, failureMessage) {
    setBusy(true);
    setError('');
    setIssues({});
    setMessage('');
    try { await onSuccess(await command()); }
    catch (failure) {
      if (failure.status === 412) setStale(true);
      else if (failure.validation) {
        setError('Исправьте отмеченные поля.');
        setIssues(failure.validation);
      } else {
        const fieldIssues = Object.fromEntries(Object.keys(failure.errors ?? {}).map(key => [key, serverFields[key]
          ?? (key.startsWith('schedule.') ? 'Проверьте начало и конец периода.' : 'Проверьте данные плана и повторите попытку.')]));
        setIssues(fieldIssues);
        setError(failure.code === 'CSRF_INVALID' ? failure.message : failure.status === 403 ? 'У вас нет прав на это действие.' : failureMessage);
      }
    } finally { setBusy(false); }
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
    if (!event.currentTarget.form.reportValidity()) return;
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
  const findings = preview ? calendarFindings(preview) : null;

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
            <button type="button" disabled={busy || !editable || stale} onClick={event => validateAndRun(event, planningApi.previewCalendar, setPreview, 'Не удалось проверить календарь.')}>Проверить календарь</button>
            {!id && <button type="button" disabled={busy} onClick={event => validateAndRun(event, planningApi.findTemplates, setTemplates, 'Архивные шаблоны недоступны. Повторите попытку позже.')}>Найти архивные шаблоны</button>}
            {id && <button type="button" disabled={busy} onClick={requestReload}>Перечитать план</button>}
            {id && <Link to="/season-plans/new">Начать новый черновик</Link>}
          </div>
        </div>
        {message && <p role="status" className="note">{message}</p>}
        {error && <p role="alert" className="note rose">{error}</p>}
        {issues.naturalCalendar && <p role="alert" className="planning-error">{issues.naturalCalendar}</p>}
        {findings && <section className={`note${findings.length ? ' warn' : ''}`} aria-live="polite"><h3>Проверка календаря</h3>
          {findings.length ? <ul>{findings.map(finding => <li key={finding}>{finding}</li>)}</ul> : <p>Календарных ограничений не найдено.</p>}
        </section>}
        {templates && <section className="note" aria-live="polite"><h3>Архивные шаблоны</h3>
          {templates.candidates.length === 0 && <p>Шаблоны не найдены.</p>}
          {templates.candidates.map(candidate => <div className="planning-template" key={candidate.archivedPlanId}>
            <p>{seasonNames[candidate.parameters.seasonType] ?? 'Сезон'} — {candidate.parameters.targetTerritories.join(', ')}</p>
            <button type="button" disabled={busy} onClick={() => run(() => planningApi.copyDraft(candidate.archivedPlanId), openDraft, 'Не удалось скопировать шаблон.')}>Копировать в черновик</button>
          </div>)}
        </section>}
        <fieldset className="planning-fields" disabled={busy || !editable || stale}>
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
            {form.schedule ? Object.entries(scheduleNames).map(([key, title]) => <IntervalEditor key={key} title={title} startLabel={key === 'seasonPeriod' ? `${title}: начало` : undefined} value={form.schedule[key]} issue={issues[`schedule.${key}`]} onEdit={() => markEdited(key)} onChange={period => changeForm({ ...form, schedule: { ...form.schedule, [key]: period } }, key)} />) : <>
              <p>Именованное расписание отсутствует.</p>
              <button type="button" onClick={() => changeForm({ ...form, schedule: Object.fromEntries(Object.keys(scheduleNames).map(key => [key, emptyPeriod()])) })}>Задать расписание</button>
            </>}
          </section>
          <section className="planning-section"><h3>Окна проведения</h3>
            {issues.timeWindows && <p role="alert" className="planning-error">{issues.timeWindows}</p>}
            {form.timeWindows.map(({ key, period }, index) => <div className="planning-window" key={key}>
              <IntervalEditor title={`Окно ${index + 1}`} value={period} issue={issues[`timeWindows.${index}`]} onEdit={() => markEdited(windowExampleKey(key))} onChange={value => changeForm({ ...form, timeWindows: form.timeWindows.map(item => item.key === key ? { ...item, period: value } : item) }, windowExampleKey(key))} />
              <button type="button" disabled={form.timeWindows.length === 1} aria-describedby={form.timeWindows.length === 1 ? 'planning-last-window' : undefined} onClick={() => changeForm({ ...form, timeWindows: form.timeWindows.filter(item => item.key !== key) })}>Удалить окно {index + 1}</button>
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
      {!plan && id && error && <div className="card planning-form"><p role="alert">{error}</p><button type="button" disabled={busy} onClick={requestReload}>Перечитать план</button></div>}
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


function IntervalEditor({ title, value, issue, onEdit, onChange, startLabel }) {
  return <div onChangeCapture={onEdit}>
    <DateTimePeriod label={title} startLabel={startLabel} value={value} invalid={Boolean(issue)} onChange={onChange} required />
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
