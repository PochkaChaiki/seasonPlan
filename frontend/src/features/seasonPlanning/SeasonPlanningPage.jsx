import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import FieldErrors from '../../components/FieldErrors.jsx';
import { lifecycleApi } from '../../api/lifecycleApi.js';
import { loadPlanningSnapshot, planningApi } from './planningApi.js';

const seasonTypes = ['SPRING', 'SUMMER', 'AUTUMN', 'WINTER'];
const scheduleNames = { seasonPeriod: 'Период сезона', launchWindow: 'Окно запуска', completionWindow: 'Окно завершения' };
const initialWindow = { start: '2027-03-01T09:00:00', end: '2027-03-05T18:00:00' };
function newForm() {
  return {
    seasonType: 'SPRING', targetTerritories: 'Northern Forest, Central Valley',
    timeWindows: [{ ...initialWindow }],
    schedule: {
      seasonPeriod: { start: '2027-03-01T00:00:00', end: '2027-06-01T00:00:00' },
      launchWindow: { ...initialWindow },
      completionWindow: { start: '2027-05-30T09:00:00', end: '2027-05-31T18:00:00' }
    },
    naturalPhenomenonParameters: [{ key: 'blooming', value: 'early' }],
    targetClimateMetrics: [{ key: 'temperature', value: '12' }, { key: 'humidity', value: '60' }, { key: 'pollen_density', value: '1' }]
  };
}
function planToForm(plan, schedule) {
  return {
    seasonType: plan.seasonType,
    targetTerritories: (plan.targetTerritories ?? []).join(', '),
    timeWindows: plan.timeWindows ?? [], schedule,
    naturalPhenomenonParameters: Object.entries(plan.naturalPhenomenonParameters ?? {}).map(([key, value]) => ({ key, value })),
    targetClimateMetrics: Object.entries(plan.targetClimateMetrics ?? {}).map(([key, value]) => ({ key, value: String(value) }))
  };
}
function toPayload(form) {
  const pairs = (rows, numeric = false) => Object.fromEntries(rows.filter((row) => row.key.trim()).map((row) => [row.key.trim(), numeric ? Number(row.value) : row.value]));
  return {
    seasonType: form.seasonType,
    targetTerritories: form.targetTerritories.split(',').map((item) => item.trim()).filter(Boolean),
    timeWindows: form.timeWindows, schedule: form.schedule,
    naturalPhenomenonParameters: pairs(form.naturalPhenomenonParameters),
    targetClimateMetrics: pairs(form.targetClimateMetrics, true)
  };
}

function checkedPayload(form) {
  const payload = toPayload(form);
  const errors = {};
  if (!payload.targetTerritories.length) errors.targetTerritories = ['Укажите хотя бы одну территорию.'];
  if (!form.timeWindows.length) errors.timeWindows = ['Добавьте хотя бы одно окно проведения.'];
  const timestamp = (value) => /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d{1,9})?)?$/.test(value ?? '')
    ? Date.parse(`${value}Z`) : NaN;
  const intervalError = ({ start, end }, title) => {
    const begin = timestamp(start);
    const finish = timestamp(end);
    if (!Number.isFinite(begin) || !Number.isFinite(finish)) return `${title}: укажите дату и время начала и окончания.`;
    if (begin >= finish) return `${title}: начало должно быть раньше окончания.`;
    return null;
  };
  for (const [index, window] of form.timeWindows.entries()) {
    const reason = intervalError(window, `Окно ${index + 1}`);
    if (reason) errors[`timeWindows.${index}`] = [reason];
  }
  if (form.schedule) {
    for (const [key, title] of Object.entries(scheduleNames)) {
      const reason = intervalError(form.schedule[key], title);
      if (reason) errors[`schedule.${key}`] = [reason];
    }
  }
  for (const key of ['temperature', 'humidity', 'pollen_density']) {
    if (!form.targetClimateMetrics.some((row) => row.key.trim() === key && row.value.trim() && Number.isFinite(Number(row.value)))) {
      (errors.targetClimateMetrics ??= []).push(`Укажите числовую цель метрики ${key}.`);
    }
  }
  if (Object.keys(errors).length) throw { message: 'Исправьте значения в форме.', errors };
  return payload;
}

export default function SeasonPlanningPage({ currentActor, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  const canPlan = currentActor?.roles?.includes('FAIRY_PLANNER') || currentActor?.role === 'FAIRY_PLANNER';
  return <PlanningEditor key={`${currentActor?.id}-${canPlan}-${id ?? 'new'}`} id={id} canPlan={canPlan} actorId={currentActor?.id} />;
}

function PlanningEditor({ id, canPlan, actorId }) {
  const navigate = useNavigate();
  const [form, setForm] = useState(newForm);
  const [plan, setPlan] = useState(null);
  const [history, setHistory] = useState([]);
  const [savedForm, setSavedForm] = useState('');
  const [busy, setBusy] = useState(Boolean(id));
  const [stale, setStale] = useState(false);
  const [reload, setReload] = useState(0);
  const [message, setMessage] = useState('');
  const [error, setError] = useState(null);
  const [historyError, setHistoryError] = useState('');
  const [preview, setPreview] = useState(null);
  const [templates, setTemplates] = useState(null);
  const editable = canPlan && (!id || (plan?.status === 'DRAFT' && plan?.createdBy === actorId && Boolean(plan?.editToken)));
  const dirty = savedForm !== JSON.stringify(form);

  useEffect(() => {
    if (!id || !canPlan) return undefined;
    let active = true;
    setBusy(true);
    setPlan(null);
    setError(null);
    setHistoryError('');
    loadPlanningSnapshot(id).then((snapshot) => {
      if (!active) return;
      const loaded = planToForm(snapshot.plan, snapshot.schedule);
      setPlan(snapshot.plan);
      setForm(loaded);
      setSavedForm(JSON.stringify(loaded));
      setHistory(snapshot.history);
      setStale(false);
    }).catch((failure) => { if (active) setError(failure); })
      .finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [id, canPlan, reload]);

  function changeForm(next) {
    setForm(next);
    setPreview(null);
    setTemplates(null);
  }
  async function run(command, onSuccess) {
    setBusy(true);
    setError(null);
    setMessage('');
    try { await onSuccess(await command()); }
    catch (failure) { setError(failure); if (failure.status === 412) setStale(true); }
    finally { setBusy(false); }
  }
  async function refreshHistory() {
    try { setHistory(await planningApi.materialHistory(id)); setHistoryError(''); }
    catch { setHistoryError('Не удалось обновить материальную историю'); }
  }
  function updatePair(group, index, field, value) {
    changeForm({ ...form, [group]: form[group].map((row, i) => i === index ? { ...row, [field]: value } : row) });
  }

  return <AppShell title="Планирование сезона" activeStep={1} plan={plan}>
    {!canPlan ? null : <div className="content-grid two-col">
      <section className="card stack">
        <h4>{id ? 'Черновик SeasonPlan' : 'Новый черновик SeasonPlan'}</h4>
        {busy && !plan && id && <p role="status">Загружаем план...</p>}
        {(!id || plan) && <form onSubmit={(event) => event.preventDefault()}>
          <fieldset className="stack" disabled={busy || !editable || stale}>
            <label className="field">Тип сезона
              <select aria-label="season-type" value={form.seasonType} onChange={(event) => changeForm({ ...form, seasonType: event.target.value })}>
                {!seasonTypes.includes(form.seasonType) && <option value={form.seasonType}>{form.seasonType} (legacy)</option>}
                {seasonTypes.map((type) => <option key={type}>{type}</option>)}
              </select>
            </label>
            <label className="field">Целевые территории<textarea value={form.targetTerritories}
              aria-invalid={Boolean(error?.errors?.targetTerritories)} aria-describedby={error?.errors?.targetTerritories ? 'planning-errors' : undefined}
              onChange={(event) => changeForm({ ...form, targetTerritories: event.target.value })} /></label>
            <h4>Именованное расписание</h4>
            {form.schedule ? Object.entries(scheduleNames).map(([key, title]) => <IntervalEditor key={key} title={title} value={form.schedule[key]} invalid={Boolean(error?.errors?.[`schedule.${key}`])} onChange={(value) => changeForm({ ...form, schedule: { ...form.schedule, [key]: value } })} />) : <>
              <p>Именованное расписание отсутствует (legacy). Роли старых окон не определены.</p>
              <button type="button" onClick={() => changeForm({ ...form, schedule: { seasonPeriod: { start: '', end: '' }, launchWindow: { start: '', end: '' }, completionWindow: { start: '', end: '' } } })}>Задать именованное расписание</button>
            </>}
            <h4>Окна проведения</h4>
            {form.timeWindows.map((window, index) => <div key={index}>
              <IntervalEditor title={`Окно ${index + 1}`} value={window} invalid={Boolean(error?.errors?.[`timeWindows.${index}`])} onChange={(value) => changeForm({ ...form, timeWindows: form.timeWindows.map((item, i) => i === index ? value : item) })} />
              <button type="button" onClick={() => changeForm({ ...form, timeWindows: form.timeWindows.filter((_, i) => i !== index) })}>Удалить окно {index + 1}</button>
            </div>)}
            <button type="button" onClick={() => changeForm({ ...form, timeWindows: [...form.timeWindows, { start: '', end: '' }] })}>Добавить окно</button>
            <KeyValueEditor title="Параметры природных явлений" rows={form.naturalPhenomenonParameters} onChange={(...args) => updatePair('naturalPhenomenonParameters', ...args)} onAdd={() => changeForm({ ...form, naturalPhenomenonParameters: [...form.naturalPhenomenonParameters, { key: '', value: '' }] })} />
            <KeyValueEditor title="Целевые климатические метрики" rows={form.targetClimateMetrics} onChange={(...args) => updatePair('targetClimateMetrics', ...args)} onAdd={() => changeForm({ ...form, targetClimateMetrics: [...form.targetClimateMetrics, { key: '', value: '' }] })} />
            <p>Метрики: temperature/CELSIUS, humidity/PERCENT, pollen_density/G_PER_M3; migration_index/INDEX — необязательная. Допуски закрепляет сервер, форма их не изменяет.</p>
            {!id ? <button type="button" className="primary" onClick={() => run(() => lifecycleApi.createPlan(checkedPayload(form)), (result) => navigate(`/season-plans/${result.id}/edit`, { replace: true }))}>Сохранить новый черновик</button>
              : <button type="button" onClick={() => run(() => lifecycleApi.updatePlan(id, checkedPayload(form), plan.editToken), async (result) => {
                setPlan(result); setSavedForm(JSON.stringify(form)); setMessage(`Обновлен черновик ${result.id}`); await refreshHistory();
              })}>Обновить текущий черновик</button>}
            <button type="button" onClick={() => run(() => planningApi.previewCalendar(checkedPayload(form)), setPreview)}>Проверить календарь</button>
            {!id && <button type="button" onClick={() => run(() => planningApi.findTemplates(toPayload(form)), setTemplates)}>Найти архивные шаблоны</button>}
          </fieldset>
          <button type="button" disabled={busy || !editable || stale || !plan || dirty} onClick={() => run(() => lifecycleApi.submitPlan(id), async (result) => {
            setPlan(result); setMessage(`План ${result.id} отправлен на согласование`); await refreshHistory();
          })}>Отправить на согласование</button>
          {id && dirty && editable && <p>Сохраните изменения перед отправкой.</p>}
        </form>}
        {id && <button type="button" disabled={busy} onClick={() => setReload((value) => value + 1)}>Перечитать план</button>}
        {id && <Link to="/season-plans/new">Начать новый черновик</Link>}
      </section>
      <aside className="card stack">
        {message && <p role="status">{message}</p>}
        {error && <p role="alert">{error.message}</p>}
        <div id="planning-errors"><FieldErrors errors={error?.errors} /></div>
        {stale && <p role="alert">План изменён на сервере. Перечитайте план перед повторным сохранением. Несохранённые изменения будут заменены.</p>}
        {preview && <section><h4>Предварительная проверка календаря</h4><p>Это не сохранение плана и не разрешение на запуск.</p><p>{preview.evidence?.ruleVersion}</p><ul>{(preview.evidence?.findings ?? []).map((finding, i) => <li key={i}>{finding}</li>)}</ul></section>}
        {templates && <section><h4>Архивные шаблоны</h4><p>Политика: {templates.policyVersion}</p>{templates.candidates.length === 0 && <p>Шаблоны не найдены</p>}{templates.candidates.map((candidate) => <div key={candidate.archivedPlanId}>
          <p>{candidate.parameters.seasonType} — {candidate.parameters.targetTerritories.join(', ')}</p>
          <button type="button" disabled={busy} onClick={() => run(() => planningApi.copyDraft(candidate.archivedPlanId), (result) => navigate(`/season-plans/${result.id}/edit`, { replace: true }))}>Копировать {candidate.archivedPlanId}</button>
        </div>)}</section>}
        {plan && <><p>Plan id: {plan.id}</p><p>Статус: {plan.status}</p><p>Комментарий согласования: {plan.approvalComment || 'нет'}</p>
          <h4>Материальная история</h4>{historyError && <p role="alert">{historyError}</p>}
          <ul>{history.map((entry) => <li key={entry.stamp.number}><details><summary>#{entry.stamp.number} — {entry.stamp.reason} — {entry.stamp.actorId} — {entry.stamp.capturedAt}</summary><pre>{JSON.stringify(entry.material, null, 2)}</pre></details></li>)}</ul>
        </>}
      </aside>
    </div>}
  </AppShell>;
}

function IntervalEditor({ title, value, invalid, onChange }) {
  const issue = { 'aria-invalid': invalid, 'aria-describedby': invalid ? 'planning-errors' : undefined };
  return <div className="field-grid">
    <label className="field">{title}: начало<input {...issue} value={value?.start ?? ''} onChange={(event) => onChange({ ...value, start: event.target.value })} /></label>
    <label className="field">{title}: окончание<input {...issue} value={value?.end ?? ''} onChange={(event) => onChange({ ...value, end: event.target.value })} /></label>
  </div>;
}
function KeyValueEditor({ title, rows, onChange, onAdd }) {
  return <section className="stack"><h4>{title}</h4>{rows.map((row, index) => <div className="field-grid" key={index}>
    <label className="field">{title}: ключ {index + 1}<input value={row.key} onChange={(event) => onChange(index, 'key', event.target.value)} /></label>
    <label className="field">{row.key || title}: значение {index + 1}<input value={row.value} onChange={(event) => onChange(index, 'value', event.target.value)} /></label>
  </div>)}<button type="button" onClick={onAdd}>Добавить строку: {title}</button></section>;
}
