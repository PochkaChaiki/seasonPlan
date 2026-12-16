import { useState } from 'react';
import { TASK_STATUSES } from './tasksApi.js';

export default function TaskEditor({ task, busy, onSave, onClose }) {
  const [form, setForm] = useState(() => ({
    title: task?.title ?? '', description: task?.description ?? '', category: task?.category ?? '',
    requiredTalent: task?.requiredTalent ?? '', status: task?.status ?? 'TODO',
    start: task?.timeWindow?.start ?? '', end: task?.timeWindow?.end ?? ''
  }));
  const change = (key) => (event) => setForm({ ...form, [key]: event.target.value });
  const statusOptions = task ? TASK_STATUSES : TASK_STATUSES.filter(status => status !== 'COMPLETED');
  return (
    <form className="card stack" onSubmit={event => {
      event.preventDefault();
      onSave({ title: form.title, description: form.description, category: form.category, requiredTalent: form.requiredTalent, status: form.status, timeWindow: { start: form.start, end: form.end } });
    }}>
      <h4>{task ? `Изменить задачу ${task.id}` : 'Новая задача'}</h4>
      <div className="field-grid">
        <label className="field">Название задачи<input required value={form.title} onChange={change('title')} /></label>
        <label className="field">Описание задачи<textarea value={form.description} onChange={change('description')} /></label>
        <label className="field">Категория задачи<input required value={form.category} onChange={change('category')} /></label>
        <label className="field">Требуемый талант<input required value={form.requiredTalent} onChange={change('requiredTalent')} /></label>
        <label className="field">Статус задачи<select value={form.status} onChange={change('status')}>{statusOptions.map(status => <option key={status}>{status}</option>)}</select></label>
        <label className="field">Начало задачи<input required placeholder="2027-03-02T09:00:00" value={form.start} onChange={change('start')} /></label>
        <label className="field">Окончание задачи<input required placeholder="2027-03-02T12:00:00" value={form.end} onChange={change('end')} /></label>
      </div>
      <p className="note">Категорию проверяет закреплённый каталог сервера. COMPLETED означает выполнение в ACTIVE; завершённая задача неизменяема.</p>
      <div className="button-row"><button className="primary" disabled={busy}>{task ? 'Сохранить задачу' : 'Создать задачу'}</button><button type="button" disabled={busy} onClick={onClose}>Закрыть редактор</button></div>
    </form>
  );
}
