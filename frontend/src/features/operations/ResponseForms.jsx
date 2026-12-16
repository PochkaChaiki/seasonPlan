import { useState } from 'react';
import { actorId, hasRole, toInstant } from './operationsApi.js';
import { SelectField, TextField } from './OperationControls.jsx';

const types = ['RITUAL', 'POLLEN', 'CLIMATE', 'ASSIGNMENT', 'SECURITY'];
const severities = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
const transitions = { OPEN: ['IN_PROGRESS', 'CANCELLED'], IN_PROGRESS: ['OPEN', 'DONE', 'CANCELLED'], DONE: [], CANCELLED: [] };
const operational = incident => ['OPEN', 'IN_PROGRESS'].includes(incident.status);
const terminal = action => ['DONE', 'CANCELLED'].includes(action.status);

export default function ResponseForms({ currentActor, incidents, corrections, correctionsLoaded, command, onError }) {
  const [registration, setRegistration] = useState({ type: 'CLIMATE', cause: '', consequences: '' });
  const [incidentId, setIncidentId] = useState('');
  const [reason, setReason] = useState('');
  const [severity, setSeverity] = useState('LOW');
  const [severityReason, setSeverityReason] = useState('');
  const [newAction, setNewAction] = useState({ incidentId: '', description: '', owner: '', deadline: '' });
  const [actionId, setActionId] = useState('');
  const [progress, setProgress] = useState('');
  const [progressReason, setProgressReason] = useState('');
  const canManage = hasRole(currentActor, 'CHIEF_GUARDIAN', 'MAGIC_ANOMALY_CONTROLLER', 'CLIMATE_BALANCER');
  const canProgress = canManage || hasRole(currentActor, 'TALENT_COORDINATOR', 'FAIRY_PARTICIPANT');
  const incident = incidents.find(item => item.id === incidentId) ?? incidents[0];
  const ownedActions = corrections.filter(action => canManage || action.owner === actorId(currentActor));
  const mutableActions = ownedActions.filter(action => !terminal(action));
  const action = mutableActions.find(item => item.id === actionId) ?? mutableActions[0];
  const legalTransitions = transitions[action?.status] ?? [];
  const nextStatus = legalTransitions.includes(progress) ? progress : legalTransitions[0] ?? '';
  const incomplete = incident && corrections.some(item => item.incidentId === incident.id && !terminal(item));
  const locked = command.busy || Boolean(command.pending);
  async function submit(event, payload) {
    event.preventDefault(); onError(null);
    await command.run(payload);
  }
  async function createAction(event) {
    event.preventDefault(); onError(null);
    try {
      await command.run({ kind: 'CREATE_CORRECTION', incidentId: newAction.incidentId || null, description: newAction.description.trim(), owner: newAction.owner.trim(), deadline: toInstant(newAction.deadline) });
    } catch (error) { onError(error); }
  }
  const incidentOptions = incidents.map(item => <option key={item.id} value={item.id}>{item.type} — {item.cause} ({item.id})</option>);

  return <>
    {canManage && <>
      <h2>Регистрация инцидента</h2>
      <p>Тяжесть нового инцидента определяет сервер по каталогу. Изменить тяжесть может только Главный хранитель с причиной.</p>
      <form aria-label="Регистрация инцидента" onSubmit={event => submit(event, { kind: 'REGISTER', type: registration.type, cause: registration.cause.trim(), consequences: registration.consequences.trim() })}>
        <fieldset disabled={locked}>
          <SelectField label="Тип" value={registration.type} onChange={value => setRegistration({ ...registration, type: value })}>{types.map(type => <option key={type}>{type}</option>)}</SelectField>
          <TextField label="Причина" value={registration.cause} pattern=".*\S.*" onChange={value => setRegistration({ ...registration, cause: value })} />
          <TextField label="Последствия" value={registration.consequences} pattern=".*\S.*" onChange={value => setRegistration({ ...registration, consequences: value })} />
          <button type="submit">Зарегистрировать</button>
        </fieldset>
      </form>
      {incident && <>
        <h2>Обработка инцидента</h2>
        <p>Выбор инцидента — из текущей страницы истории инцидентов.</p>
        <SelectField label="Инцидент для обработки" value={incident.id} onChange={setIncidentId}>{incidentOptions}</SelectField>
        <form aria-label="Обработка инцидента" onSubmit={event => submit(event, { kind: operational(incident) ? 'RESOLVE' : 'REOPEN', incidentId: incident.id, reason: reason.trim() })}>
          <fieldset disabled={locked}>
            <TextField label="Основание обработки" value={reason} pattern=".*\S.*" onChange={setReason} />
            {operational(incident) ? <button type="submit" disabled={!correctionsLoaded || incomplete}>Устранить инцидент</button> : <button type="submit">Открыть повторно</button>}
            {incomplete && <p>Связанные коррекции не завершены. Сначала завершите или отмените их.</p>}
          </fieldset>
        </form>
        {hasRole(currentActor, 'CHIEF_GUARDIAN') && <form aria-label="Изменение тяжести" onSubmit={event => submit(event, { kind: 'CLASSIFY', incidentId: incident.id, severity, reason: severityReason.trim() })}>
          <fieldset disabled={locked}>
            <SelectField label="Новая тяжесть" value={severity} onChange={setSeverity}>{severities.map(value => <option key={value}>{value}</option>)}</SelectField>
            <TextField label="Причина изменения тяжести" value={severityReason} pattern=".*\S.*" onChange={setSeverityReason} />
            <button type="submit">Изменить тяжесть</button>
          </fieldset>
        </form>}
      </>}
      <h2>Новая коррекция</h2>
      <form aria-label="Новая коррекция" onSubmit={createAction}><fieldset disabled={locked}>
        <SelectField label="Связанный инцидент" value={newAction.incidentId} onChange={value => setNewAction({ ...newAction, incidentId: value })}><option value="">Без инцидента</option>{incidentOptions}</SelectField>
        <TextField label="Описание коррекции" value={newAction.description} pattern=".*\S.*" onChange={value => setNewAction({ ...newAction, description: value })} />
        <TextField label="Ответственный (идентификатор)" value={newAction.owner} pattern=".*\S.*" onChange={value => setNewAction({ ...newAction, owner: value })} />
        <TextField label="Срок" type="datetime-local" value={newAction.deadline} onChange={value => setNewAction({ ...newAction, deadline: value })} />
        <button type="submit">Создать коррекцию</button>
      </fieldset></form>
    </>}
    {canProgress && action && <>
      <h2>Изменение коррекции</h2>
      <form aria-label="Изменение коррекции" onSubmit={event => submit(event, { kind: 'PROGRESS', actionId: action.id, progress: nextStatus, reason: progressReason.trim() })}>
        <fieldset disabled={locked || !correctionsLoaded}>
          <SelectField label="Коррекция для изменения" value={action.id} onChange={value => { setActionId(value); setProgress(''); }}>{mutableActions.map(item => <option key={item.id} value={item.id}>{item.description} ({item.id})</option>)}</SelectField>
          <SelectField label="Новый статус коррекции" value={nextStatus} onChange={setProgress}>{legalTransitions.map(value => <option key={value}>{value}</option>)}</SelectField>
          <TextField label="Основание перехода" value={progressReason} pattern=".*\S.*" onChange={setProgressReason} />
          <button type="submit">Изменить коррекцию</button>
        </fieldset>
      </form>
    </>}
  </>;
}
