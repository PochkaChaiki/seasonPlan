import { useEffect, useId, useRef, useState } from 'react';
import { tasksApi } from './tasksApi.js';
import { assignmentRoleCode, assignmentRoleName, periodText, russianText, talentCode, talentName, workStatus } from './workDisplay.js';

export default function AssignmentEditor({ task, assignments, participantName, busy, onAssign, onReplace, onError, onClose, error }) {
  const id = useId();
  const [participants, setParticipants] = useState([]);
  const [loading, setLoading] = useState(true);
  const [offset, setOffset] = useState(0);
  const [revision, setRevision] = useState(0);
  const [talent, setTalent] = useState(talentName(task.requiredTalent));
  const [query, setQuery] = useState(task.requiredTalent);
  const [fairyId, setFairyId] = useState('');
  const [role, setRole] = useState('');
  const [status, setStatus] = useState('PROPOSED');
  const replacementIntents = useRef({});
  useEffect(() => {
    let active = true;
    tasksApi.participants(query, offset).then(result => { if (active) setParticipants(result); })
      .catch(error => { if (active) onError(error); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [query, offset, revision, onError]);
  function changeSearch(nextTalent, nextOffset) {
    onError(null); setLoading(true); setParticipants([]); setFairyId('');
    setQuery(nextTalent); setOffset(nextOffset); setRevision(value => value + 1);
  }
  const assignmentError = error?.errors?.fairyId ?? error?.errors?.participantId ?? error?.errors?.availability;
  const roleError = error?.errors?.role;
  const selected = participants.find(participant => participant.id === fairyId);
  return (
    <section className="card stack work-editor">
      <h2>Назначения: {task.title}</h2>
      <form className="button-row" onSubmit={event => { event.preventDefault(); changeSearch(talent === talentName(task.requiredTalent) ? task.requiredTalent : talentCode(talent), 0); }}>
        <label className="field">Талант в справочнике<input autoFocus maxLength={120} value={talent} onChange={event => setTalent(event.target.value)} /></label>
        <button disabled={busy || loading}>Найти участников</button>
      </form>
      {loading ? <p>Загружаем справочник участников…</p> : <>
        <label className="field">Исполнитель назначения<select aria-describedby={assignmentError ? `${id}-participant` : undefined} value={fairyId} onChange={event => setFairyId(event.target.value)}>
          <option value="">Выберите участника</option>
          {participants.map(participant => <option key={participant.id} value={participant.id}>{participant.displayName}</option>)}
        </select></label>
        {assignmentError && <p role="alert" className="work-field-error" id={`${id}-participant`}>{russianText(assignmentError[0], 'Исполнитель недоступен для этой задачи. Проверьте талант, период и другие назначения.')}</p>}
        {participants.length === 0 && <p>Никто не найден. Проверьте талант или добавьте участника с подходящей доступностью.</p>}
        <div className="button-row">
          <button disabled={busy || offset === 0} onClick={() => changeSearch(query, offset - 20)}>Предыдущие участники</button>
          <button disabled={busy || participants.length < 20 || offset >= 100000} onClick={() => changeSearch(query, offset + 20)}>Следующие участники</button>
        </div>
      </>}
      {selected && <div>
        <p>Таланты: {selected.talents.map(talentName).join(', ')}</p>
        <p>Доступность:</p>
        <ul>{selected.availability.map((window, index) => <li key={index}>{periodText(window)}</li>)}</ul>
        {selected.availability.length === 0 && <p>Нет доступных интервалов.</p>}
      </div>}
      <form className="stack" onSubmit={event => {
        event.preventDefault(); onAssign({ fairyId, role: assignmentRoleCode(role), talent: task.requiredTalent, status });
      }}>
        <label className="field">Роль назначения<input required value={role} onChange={event => setRole(event.target.value)} placeholder="Например, Мастер погоды" aria-describedby={roleError ? `${id}-role` : undefined} /></label>
        <label className="field">Статус назначения<select value={status} onChange={event => setStatus(event.target.value)}>{['PROPOSED', 'CONFIRMED'].map(value => <option key={value} value={value}>{workStatus(value)}</option>)}</select></label>
        <p>Талант назначения: {talentName(task.requiredTalent)}</p>
        {roleError && <p role="alert" className="work-field-error" id={`${id}-role`}>Укажите роль исполнителя в этой задаче.</p>}
        {!selected && !loading && <p>Выберите исполнителя, чтобы создать назначение.</p>}
        <button disabled={busy || !selected}>Назначить исполнителя</button>
      </form>
      {assignments.filter(assignment => assignment.status !== 'SUPERSEDED').map(assignment => <button key={assignment.id} disabled={busy || !selected || selected.id === assignment.fairyId} onClick={() => {
        const prior = replacementIntents.current[assignment.id];
        if (prior && prior.participantId !== fairyId) {
          onError({ message: 'Сначала повторите незавершённую замену с исходным участником.' }); return;
        }
        const intent = prior ?? { operationId: crypto.randomUUID(), participantId: fairyId };
        replacementIntents.current[assignment.id] = intent;
        onReplace(assignment.id, intent, () => { delete replacementIntents.current[assignment.id]; });
      }}>Заменить исполнителя: {participantName(assignment.fairyId)} · {assignmentRoleName(assignment.role)}</button>)}
      <button disabled={busy} onClick={onClose}>Закрыть назначения</button>
    </section>
  );
}
