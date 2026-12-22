import { useId, useState } from 'react';
import { DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import { TASK_STATUSES } from './tasksApi.js';
import { categoryCode, categoryName, localPeriodBody, russianText, talentCode, talentName, workStatus } from './workDisplay.js';

const correction = {
  title: 'Введите название задачи.',
  category: 'Укажите категорию из списка обязательных работ или каталога сезона.',
  requiredTalent: 'Укажите талант, который нужен для этой задачи.',
  timeWindow: 'Проверьте даты: начало должно быть раньше окончания.',
  status: 'Проверьте статус задачи и подтверждённое назначение.',
  assignments: 'Сначала подтвердите назначение исполнителя с нужным талантом.'
};

export default function TaskEditor({ task, busy, onSave, onClose, error }) {
  const id = useId();
  const [form, setForm] = useState(() => ({
    title: task?.title ?? '', description: task?.description ?? '', category: task?.category ? categoryName(task.category) : '',
    requiredTalent: task?.requiredTalent ? talentName(task.requiredTalent) : '', status: task?.status ?? 'TODO',
    timeWindow: task?.timeWindow ?? { start: '', end: '' }
  }));
  const [edited, setEdited] = useState({});
  const statusOptions = task ? TASK_STATUSES : TASK_STATUSES.filter(status => status !== 'COMPLETED');
  function update(key, value) { setForm(previous => ({ ...previous, [key]: value })); setEdited(previous => ({ ...previous, [key]: true })); }
  const fieldError = key => error?.errors?.[key] && russianText(error.errors[key][0], correction[key]);
  const fieldProps = key => ({ value: form[key], onChange: event => update(key, event.target.value),
    'aria-invalid': Boolean(fieldError(key)) || undefined, 'aria-describedby': fieldError(key) ? `${id}-${key}` : undefined });
  const fieldMessage = key => fieldError(key) && <small className="work-field-error" id={`${id}-${key}`} role="alert">{fieldError(key)}</small>;

  return <form className="card stack work-editor" aria-labelledby={`${id}-title`} onSubmit={event => {
    event.preventDefault();
    onSave({ ...form, title: form.title.trim(), timeWindow: localPeriodBody(form.timeWindow),
      category: task?.category && !edited.category ? task.category : categoryCode(form.category),
      requiredTalent: task?.requiredTalent && !edited.requiredTalent ? task.requiredTalent : talentCode(form.requiredTalent) });
  }}>
    <h2 id={`${id}-title`}>{task ? `Изменить задачу: ${task.title}` : 'Новая задача'}</h2>
    <div className="field-grid">
      <label className="field">Название задачи<input required autoFocus {...fieldProps('title')} />{fieldMessage('title')}</label>
      <label className="field">Категория задачи<input required placeholder="Например, Погода" {...fieldProps('category')} />{fieldMessage('category')}</label>
      <label className="field">Требуемый талант<input required placeholder="Например, Ветер" {...fieldProps('requiredTalent')} />{fieldMessage('requiredTalent')}</label>
      <label className="field">Статус задачи<select {...fieldProps('status')}>{statusOptions.map(status => <option key={status} value={status}>{workStatus(status)}</option>)}</select>{fieldMessage('status')}{fieldMessage('assignments')}</label>
    </div>
    <label className="field">Описание задачи<textarea rows={2} {...fieldProps('description')} /></label>
    <DateTimePeriod label="Период задачи" value={form.timeWindow} onChange={value => update('timeWindow', value)} invalid={Boolean(fieldError('timeWindow'))} required />
    {fieldMessage('timeWindow')}
    <div className="button-row work-actions"><button className="primary" disabled={busy}>{task ? 'Сохранить задачу' : 'Создать задачу'}</button><button type="button" disabled={busy} onClick={onClose}>Закрыть редактор</button></div>
  </form>;
}
