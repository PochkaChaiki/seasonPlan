import { useEffect, useRef, useState } from 'react';
import { tasksApi } from './tasksApi.js';

export default function AssignmentEditor({ task, assignments, busy, onAssign, onReplace, onError, onClose }) {
  const [participants, setParticipants] = useState([]);
  const [loading, setLoading] = useState(true);
  const [offset, setOffset] = useState(0);
  const [talent, setTalent] = useState(task.requiredTalent);
  const [query, setQuery] = useState(task.requiredTalent);
  const [fairyId, setFairyId] = useState('');
  const [role, setRole] = useState('');
  const [status, setStatus] = useState('PROPOSED');
  const replacementIntents = useRef({});
  useEffect(() => {
    let active = true;
    setLoading(true); setParticipants([]); setFairyId('');
    tasksApi.participants(query, offset).then(result => { if (active) setParticipants(result); })
      .catch(error => { if (active) onError(error); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [query, offset, onError]);
  const selected = participants.find(participant => participant.id === fairyId);
  return (
    <section className="card stack">
      <h4>Назначения: {task.title}</h4>
      <form className="button-row" onSubmit={event => { event.preventDefault(); setOffset(0); setQuery(talent); }}>
        <label className="field">Талант в справочнике<input maxLength={120} value={talent} onChange={event => setTalent(event.target.value)} /></label>
        <button disabled={busy || loading}>Найти участников</button>
      </form>
      {loading ? <p>Загружаем справочник участников…</p> : <>
        <label className="field">Исполнитель назначения<select value={fairyId} onChange={event => setFairyId(event.target.value)}>
          <option value="">Выберите участника</option>
          {participants.map(participant => <option key={participant.id} value={participant.id}>{participant.displayName}</option>)}
        </select></label>
        {participants.length === 0 && <p>Участники не найдены. Локальных подставных исполнителей нет.</p>}
        <div className="button-row">
          <button disabled={busy || offset === 0} onClick={() => setOffset(offset - 20)}>Предыдущие участники</button>
          <button disabled={busy || participants.length < 20 || offset >= 100000} onClick={() => setOffset(offset + 20)}>Следующие участники</button>
        </div>
      </>}
      {selected && <div>
        <p>{selected.id}; таланты: {selected.talents.join(', ')}</p>
        <p>Доступность:</p>
        <ul>{selected.availability.map((window, index) => <li key={index}>{window.start} — {window.end}</li>)}</ul>
        {selected.availability.length === 0 && <p>Нет доступных интервалов.</p>}
      </div>}
      <form className="stack" onSubmit={event => {
        event.preventDefault(); onAssign({ fairyId, role, talent: task.requiredTalent, status });
      }}>
        <label className="field">Роль назначения<input required value={role} onChange={event => setRole(event.target.value)} placeholder="Например, WEATHER_WEAVER" /></label>
        <label className="field">Статус назначения<select value={status} onChange={event => setStatus(event.target.value)}><option>PROPOSED</option><option>CONFIRMED</option></select></label>
        <p>Талант назначения: {task.requiredTalent}</p>
        <button disabled={busy || !selected}>Назначить исполнителя</button>
      </form>
      <p className="note">Совместимость и конфликты расписания проверяет сервер. Замена требует доступной политики сервера и создаёт PROPOSED назначение.</p>
      {assignments.filter(assignment => assignment.status !== 'SUPERSEDED').map(assignment => <button key={assignment.id} disabled={busy || !selected || selected.id === assignment.fairyId} onClick={() => {
        const prior = replacementIntents.current[assignment.id];
        if (prior && prior.participantId !== fairyId) {
          onError({ message: 'Сначала повторите незавершённую замену с исходным участником.' }); return;
        }
        const intent = prior ?? { operationId: crypto.randomUUID(), participantId: fairyId };
        replacementIntents.current[assignment.id] = intent;
        onReplace(assignment.id, intent, () => { delete replacementIntents.current[assignment.id]; });
      }}>Заменить {assignment.id}</button>)}
      <button disabled={busy} onClick={onClose}>Закрыть назначения</button>
    </section>
  );
}
