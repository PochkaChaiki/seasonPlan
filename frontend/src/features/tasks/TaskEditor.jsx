import { useId, useState } from 'react';
import { DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import { useRead } from '../seasonDirectory/useRead.js';
import TalentSelector from './TalentSelector.jsx';
import { TASK_STATUSES } from './tasksApi.js';
import { actionError, categoryName, localPeriodBody, russianText, workStatus } from './workDisplay.js';

const correction = {
  title: 'Введите название задачи.',
  category: 'Укажите категорию из списка обязательных работ или каталога сезона.',
  requiredTalent: 'Укажите талант, который нужен для этой задачи.',
  timeWindow: 'Проверьте даты: начало должно быть раньше окончания.',
  status: 'Проверьте статус задачи и подтверждённое назначение.',
  assignments: 'Сначала подтвердите назначение исполнителя с нужным талантом.'
};

export default function TaskEditor({ task, planId, busy, onSave, onClose, error }) {
  const id = useId();
  const [form, setForm] = useState(() => ({
    title: task?.title ?? '', description: task?.description ?? '', category: task?.category ?? null,
    requiredTalent: task?.requiredTalent ?? '', status: task?.status ?? 'TODO',
    timeWindow: task?.timeWindow ?? { start: '', end: '' }
  }));
  const [revision, setRevision] = useState(0);
  const [missingTalent, setMissingTalent] = useState(false);
  const options = useRead(`/season-plans/${encodeURIComponent(planId)}/task-creation-options`, revision);
  const categories = options.data?.categories ?? [];
  const historicalCategory = task?.category && !categories.includes(task.category) ? task.category : null;
  const unavailable = !options.data;
  const invalidCategory = form.category && form.category !== task?.category && !categories.includes(form.category);
  const statusOptions = task ? TASK_STATUSES : TASK_STATUSES.filter(status => status !== 'COMPLETED');
  function update(key, value) { setForm(previous => ({ ...previous, [key]: value })); }
  const fieldError = key => error?.errors?.[key] && russianText(error.errors[key][0], correction[key]);
  const fieldProps = key => ({ value: form[key], onChange: event => update(key, event.target.value),
    'aria-invalid': Boolean(fieldError(key)) || undefined, 'aria-describedby': fieldError(key) ? `${id}-${key}` : undefined });
  const fieldMessage = key => fieldError(key) && <small className="work-field-error" id={`${id}-${key}`} role="alert">{fieldError(key)}</small>;

  return <form className="card stack work-editor" aria-labelledby={`${id}-title`} onSubmit={event => {
    event.preventDefault();
    if (busy || invalidCategory || (!task && unavailable)) return;
    if (!form.requiredTalent.trim()) { setMissingTalent(true); return; }
    onSave({ ...form, title: form.title.trim(), timeWindow: localPeriodBody(form.timeWindow) });
  }}>
    <h2 id={`${id}-title`}>{task ? `Изменить задачу: ${task.title}` : 'Новая задача'}</h2>
    <div className="field-grid">
      <label className="field">Название задачи<input required autoFocus {...fieldProps('title')} />{fieldMessage('title')}</label>
      <div className="stack">
        <label className="field">Категория задачи<select {...fieldProps('category')} value={form.category ?? ''} disabled={busy || unavailable} aria-describedby={`${id}-category-note${fieldError('category') ? ` ${id}-category` : ''}`}>
          <option value="">Без категории</option>
          {historicalCategory && <option value={historicalCategory} disabled>{categoryName(historicalCategory)} (сохранённая категория)</option>}
          {categories.map(category => <option value={category} key={category}>{categoryName(category, category)}</option>)}
        </select></label>
        <small id={`${id}-category-note`}>Категория необязательна, пока задача не завершена.</small>
        {options.loading && <small role="status">Загружаем категории…</small>}
        {options.error && <div><p role="alert">{actionError(options.error, 'Не удалось загрузить категории задач.')}</p>
          <button type="button" disabled={busy} onClick={() => setRevision(value => value + 1)}>Повторить загрузку категорий</button></div>}
        {fieldMessage('category')}
      </div>
      <div><TalentSelector label="Требуемый талант" value={form.requiredTalent} aria-invalid={Boolean(fieldError('requiredTalent') || missingTalent) || undefined}
        aria-describedby={fieldError('requiredTalent') ? `${id}-requiredTalent` : undefined}
        onChange={value => { update('requiredTalent', value); setMissingTalent(false); }} />
        {missingTalent && <small role="alert" className="work-field-error">{correction.requiredTalent}</small>}{fieldMessage('requiredTalent')}
      </div>
      <label className="field">Статус задачи<select {...fieldProps('status')}>{statusOptions.map(status => <option key={status} value={status}>{workStatus(status)}</option>)}</select>{fieldMessage('status')}{fieldMessage('assignments')}</label>
    </div>
    <label className="field">Описание задачи<textarea rows={2} {...fieldProps('description')} /></label>
    <DateTimePeriod label="Период задачи" value={form.timeWindow} onChange={value => update('timeWindow', value)} invalid={Boolean(fieldError('timeWindow'))} required />
    {fieldMessage('timeWindow')}
    <div className="button-row work-actions"><button className="primary" disabled={busy || Boolean(invalidCategory) || (!task && unavailable)}>{task ? 'Сохранить задачу' : 'Создать задачу'}</button><button type="button" disabled={busy} onClick={onClose}>Закрыть редактор</button></div>
  </form>;
}
