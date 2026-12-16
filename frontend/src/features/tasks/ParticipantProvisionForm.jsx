import { useState } from 'react';

export default function ParticipantProvisionForm({ busy, onSave, onClose }) {
  const [form, setForm] = useState({ id: '', displayName: '', talents: '', accountId: '', start: '', end: '' });
  const change = key => event => setForm({ ...form, [key]: event.target.value });
  return (
    <form className="card stack" onSubmit={event => {
      event.preventDefault();
      onSave({
        accountId: form.accountId || null,
        participant: { id: form.id, displayName: form.displayName, talents: form.talents.split(',').map(talent => talent.trim()).filter(Boolean), availability: form.start && form.end ? [{ start: form.start, end: form.end }] : [] }
      });
    }}>
      <h4>Данные участника</h4>
      <p className="note">Право добавления определяет политика сервера. Роль учётной записи не заменяет талант и доступность.</p>
      <div className="field-grid">
        <label className="field">ID участника<input required maxLength={120} value={form.id} onChange={change('id')} /></label>
        <label className="field">Имя участника<input required value={form.displayName} onChange={change('displayName')} /></label>
        <label className="field">Таланты участника<input required placeholder="WIND, WATER" value={form.talents} onChange={change('talents')} /></label>
        <label className="field">ID учётной записи<input placeholder="UUID, необязательно" value={form.accountId} onChange={change('accountId')} /></label>
        <label className="field">Доступен с<input required placeholder="2027-03-02T09:00:00" value={form.start} onChange={change('start')} /></label>
        <label className="field">Доступен до<input required placeholder="2027-03-02T12:00:00" value={form.end} onChange={change('end')} /></label>
      </div>
      <div className="button-row"><button disabled={busy}>Сохранить участника</button><button type="button" disabled={busy} onClick={onClose}>Закрыть данные участника</button></div>
    </form>
  );
}
