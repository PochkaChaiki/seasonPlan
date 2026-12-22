import { useRef, useState } from 'react';
import { tasksApi } from './tasksApi.js';

export default function ExecutionEditor({ task, busy, onCommand, onRecorded, onClose }) {
  const labels = { START: 'Начать работу', RESULT: 'Записать результат', COMPLETE: 'Завершить работу' };
  const [kind, setKind] = useState('START');
  const [result, setResult] = useState('');
  const [pending, setPending] = useState(false);
  const intent = useRef(null);
  return (
    <form className="card stack work-editor" onSubmit={event => {
      event.preventDefault();
      onCommand(async () => {
        const body = intent.current ?? { operationId: crypto.randomUUID(), kind, result };
        intent.current = body; setPending(true);
        try {
          const recorded = await tasksApi.execute(task.id, body);
          intent.current = null; setPending(false);
          onRecorded(recorded);
          return recorded;
        } catch (error) {
          if (error.status >= 400 && error.status < 500) { intent.current = null; setPending(false); }
          throw error;
        }
      }, 'Выполнение сохранено');
    }}>
      <h2>Выполнение: {task.title}</h2>
      <p className="note">Записывайте события по порядку. Нужно своё подтверждённое назначение. Завершить работу можно после запуска сезона.</p>
      <label className="field">Событие выполнения<select disabled={pending} value={kind} onChange={event => setKind(event.target.value)}>{Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
      <label className="field">Результат выполнения<textarea disabled={pending} required={kind === 'RESULT'} value={result} onChange={event => setResult(event.target.value)} /></label>
      {pending && <p role="status">Исход запроса не подтверждён. Повторите исходный запрос на этом экране; не закрывайте страницу.</p>}
      <div className="button-row"><button disabled={busy}>Записать выполнение</button><button type="button" disabled={busy || pending} onClick={onClose}>Закрыть выполнение</button></div>
    </form>
  );
}
