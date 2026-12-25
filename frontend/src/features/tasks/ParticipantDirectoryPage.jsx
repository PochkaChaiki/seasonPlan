import { useState } from 'react';
import { Link } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { useRead } from '../seasonDirectory/useRead.js';
import ParticipantProvisionForm from './ParticipantProvisionForm.jsx';
import { participantProfileDirectoryPath } from './tasksApi.js';
import { actionError, talentName } from './workDisplay.js';

const pageSize = 20;

export default function ParticipantDirectoryPage() {
  const [registering, setRegistering] = useState(false);
  const [busy, setBusy] = useState(false);
  const [offset, setOffset] = useState(0);
  const [revision, setRevision] = useState(0);
  const { data, loading, error } = useRead(participantProfileDirectoryPath(offset, pageSize), revision);
  const participants = Array.isArray(data) ? data : [];
  function load(next) { setOffset(next); setRevision(value => value + 1); }

  return <AppShell title="Участники" subtitle="Откройте запись, чтобы исправить имя, таланты или доступность.">
    <div className="stack">
      {!registering && <div><button type="button" onClick={() => setRegistering(true)}>Добавить участника</button></div>}
      {registering && <ParticipantProvisionForm busy={busy} onBusyChange={setBusy} onSaved={() => load(0)} onClose={() => setRegistering(false)} />}
      {loading && <p role="status">Загружаем участников…</p>}
      {error && <p role="alert" className="note rose">{actionError(error, 'Не удалось загрузить участников.')}</p>}
      {data && participants.length === 0 && <p>На этой странице нет участников.</p>}
      {participants.length > 0 && <ul className="work-results stack" aria-label="Список участников">
        {participants.map(person => <li key={person.id} className="card">
          <Link to={`/participants/${encodeURIComponent(person.id)}`}>{person.displayName}</Link>
          <p>{person.talents.map(talentName).join(', ')}</p>
        </li>)}
      </ul>}
      <div className="button-row work-actions">
        <button type="button" disabled={offset === 0 || loading} onClick={() => load(offset - pageSize)}>Предыдущая страница</button>
        <span>Страница {offset / pageSize + 1}</span>
        <button type="button" disabled={loading || participants.length < pageSize || offset + pageSize > 100000} onClick={() => load(offset + pageSize)}>Следующая страница</button>
        <button type="button" disabled={loading} onClick={() => load(offset)}>Обновить список</button>
      </div>
    </div>
  </AppShell>;
}
