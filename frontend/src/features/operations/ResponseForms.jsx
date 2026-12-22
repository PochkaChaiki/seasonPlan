import { useState } from 'react';
import { DateTimeField } from '../../components/dateTime/DateTimeField.jsx';
import { actorId, toInstant } from './operationsApi.js';
import { OperationEditor, OperationError, SelectField, TextField } from './OperationControls.jsx';
import { correctionStatuses, incidentTypes, mutableCorrection, severities } from './responseDisplay.js';

const transitions = { OPEN: ['IN_PROGRESS', 'CANCELLED'], IN_PROGRESS: ['OPEN', 'DONE', 'CANCELLED'] };
const operational = incident => ['OPEN', 'IN_PROGRESS'].includes(incident.status);

function Options({ labels, values = Object.keys(labels) }) {
  return values.map(value => <option key={value} value={value}>{labels[value]}</option>);
}

function IncidentOptions({ items, selected, emptyLabel }) {
  return <>
    <option value="">{emptyLabel}</option>
    {selected && !items.some(item => item.id === selected) && <option value={selected} disabled>Выбранный инцидент вне списка</option>}
    {items.map(item => <option key={item.id} value={item.id}>{incidentTypes[item.type]} — {item.cause}</option>)}
  </>;
}

function Registration({ submit, locked }) {
  const [values, setValues] = useState({ type: 'CLIMATE', cause: '', consequences: '' });
  return <form aria-label="Регистрация инцидента" onSubmit={event => submit(event, {
    kind: 'REGISTER', type: values.type, cause: values.cause.trim(), consequences: values.consequences.trim()
  }, values.cause.trim())}>
    <fieldset className="ops-form" disabled={locked}>
      <TextField label="Причина" value={values.cause} pattern=".*\S.*" onChange={cause => setValues({ ...values, cause })} />
      <SelectField label="Тип" value={values.type} onChange={type => setValues({ ...values, type })}><Options labels={incidentTypes} /></SelectField>
      <TextField label="Последствия" value={values.consequences} pattern=".*\S.*" onChange={consequences => setValues({ ...values, consequences })} />
      <button className="primary" type="submit">Зарегистрировать</button>
    </fieldset>
  </form>;
}

function IncidentResponse({ incidents, corrections, incidentsLoaded, correctionsLoaded, canClassify, submit, locked }) {
  const [selected, setSelected] = useState('');
  const [reason, setReason] = useState('');
  const [severity, setSeverity] = useState('');
  const [severityReason, setSeverityReason] = useState('');
  const incident = incidents.find(item => item.id === selected);
  const newSeverity = severity || incident?.severity;
  const incomplete = incident && corrections.some(item => item.incidentId === incident.id && mutableCorrection(item));
  const resolveBlock = !correctionsLoaded ? 'Не удалось проверить связанные коррекции. Обновите данные.'
    : incomplete ? 'Связанные коррекции не завершены. Сначала завершите или отмените их.' : '';
  function select(id) {
    setSelected(id); setReason(''); setSeverity(''); setSeverityReason('');
  }
  return <>
    <form className="ops-form" onSubmit={event => event.preventDefault()}>
      <SelectField label="Инцидент для обработки" value={selected} onChange={select} disabled={locked || !incidentsLoaded}>
        <IncidentOptions items={incidents} selected={selected} emptyLabel="Выберите инцидент" />
      </SelectField>
    </form>
    {!incidentsLoaded ? <p>Дождитесь загрузки инцидентов или обновите данные.</p>
      : selected && !incident ? <p>Выбранного инцидента нет на этой странице. Вернитесь к нему или выберите другой.</p>
        : !incident ? <p>Выберите инцидент из текущего списка.</p> : <>
          <p className="ops-selected"><strong>{incident.cause}</strong> · {incidentTypes[incident.type]}</p>
          <form aria-label="Обработка инцидента" onSubmit={event => submit(event, {
            kind: operational(incident) ? 'RESOLVE' : 'REOPEN', incidentId: incident.id, reason: reason.trim()
          }, incident.cause, !operational(incident) || !resolveBlock)}>
            <fieldset className="ops-form" disabled={locked}>
              <TextField label="Основание обработки" value={reason} pattern=".*\S.*" onChange={setReason} />
              {operational(incident) ? <button className="primary" type="submit" disabled={Boolean(resolveBlock)} aria-describedby={resolveBlock ? 'ops-resolve-block' : undefined}>Устранить инцидент</button>
                : <button className="primary" type="submit">Открыть повторно</button>}
              {operational(incident) && resolveBlock && <p className="ops-form-wide" id="ops-resolve-block">{resolveBlock}</p>}
            </fieldset>
          </form>
          {canClassify && <form aria-label="Изменение тяжести" onSubmit={event => submit(event, { kind: 'CLASSIFY', incidentId: incident.id, severity: newSeverity, reason: severityReason.trim() }, incident.cause)}>
            <fieldset className="ops-form" disabled={locked}>
              <SelectField label="Новая тяжесть" value={newSeverity} onChange={setSeverity}><Options labels={severities} /></SelectField>
              <TextField label="Причина изменения тяжести" value={severityReason} pattern=".*\S.*" onChange={setSeverityReason} />
              <button type="submit">Изменить тяжесть</button>
            </fieldset>
          </form>}
        </>}
  </>;
}

function NewCorrection({ incidents, incidentsLoaded, submit, locked }) {
  const [values, setValues] = useState({ incidentId: '', description: '', owner: '', deadline: '' });
  const incident = incidents.find(item => item.id === values.incidentId);
  const missedTarget = Boolean(values.incidentId && (!incidentsLoaded || !incident));
  return <form aria-label="Новая коррекция" onSubmit={event => submit(event, () => ({
    kind: 'CREATE_CORRECTION', incidentId: values.incidentId || null, description: values.description.trim(),
    owner: values.owner.trim(), deadline: toInstant(values.deadline)
  }), values.description.trim(), !missedTarget)}>
    <fieldset className="ops-form" disabled={locked}>
      <TextField label="Описание коррекции" value={values.description} pattern=".*\S.*" onChange={description => setValues({ ...values, description })} />
      <SelectField label="Связанный инцидент" value={values.incidentId} onChange={incidentId => setValues({ ...values, incidentId })}>
        <IncidentOptions items={incidents} selected={values.incidentId} emptyLabel="Без инцидента" />
      </SelectField>
      <TextField label="Ответственный (идентификатор)" value={values.owner} pattern=".*\S.*" onChange={owner => setValues({ ...values, owner })} />
      <div className="ops-form-wide ops-date-range">
        <DateTimeField label="Срок" value={values.deadline} onChange={deadline => setValues({ ...values, deadline })} required />
        <p className="ops-muted">Укажите местное время.</p>
      </div>
      <button className="primary" type="submit" disabled={missedTarget} aria-describedby={missedTarget ? 'ops-link-block' : undefined}>Создать коррекцию</button>
      {missedTarget && <p className="ops-form-wide" id="ops-link-block">Выбранный инцидент недоступен. Вернитесь к нему или измените связь.</p>}
    </fieldset>
  </form>;
}

function CorrectionProgress({ actions, correctionsLoaded, submit, locked }) {
  const [selected, setSelected] = useState('');
  const [progress, setProgress] = useState('');
  const [reason, setReason] = useState('');
  const action = actions.find(item => item.id === selected);
  const legalTransitions = transitions[action?.status] ?? [];
  const nextStatus = legalTransitions.includes(progress) ? progress : legalTransitions[0] ?? '';
  return <form aria-label="Изменение коррекции" onSubmit={event => submit(event,
    { kind: 'PROGRESS', actionId: action?.id, progress: nextStatus, reason: reason.trim() }, action?.description, Boolean(action && correctionsLoaded && nextStatus))}>
    <fieldset className="ops-form" disabled={locked || !correctionsLoaded}>
      <SelectField label="Коррекция для изменения" value={selected} onChange={value => { setSelected(value); setProgress(''); setReason(''); }}>
        <option value="">Выберите коррекцию</option>
        {selected && !action && <option value={selected} disabled>Выбранная коррекция недоступна</option>}
        {actions.map(item => <option key={item.id} value={item.id}>{item.description}</option>)}
      </SelectField>
      {action && <>
        <SelectField label="Новый статус коррекции" value={nextStatus} onChange={setProgress}><Options labels={correctionStatuses} values={legalTransitions} /></SelectField>
        <TextField label="Основание перехода" value={reason} pattern=".*\S.*" onChange={setReason} />
        <button className="primary" type="submit">Изменить коррекцию</button>
      </>}
    </fieldset>
    {!correctionsLoaded ? <p>Не удалось загрузить коррекции. Обновите данные.</p>
      : selected && !action ? <p>Эта коррекция больше недоступна для изменения. Выберите другую.</p> : null}
  </form>;
}

const titles = { register: 'Регистрация инцидента', respond: 'Обработка инцидента', correction: 'Новая коррекция', progress: 'Изменение коррекции' };

export default function ResponseForms({ editor, onClose, currentActor, canManage, canClassify, incidents, corrections, incidentsLoaded, correctionsLoaded, command, feedback }) {
  const [error, setError] = useState(null);
  const locked = command.busy || Boolean(command.pending);
  const actions = corrections.filter(action => mutableCorrection(action) && (canManage || action.owner === actorId(currentActor)));
  async function submit(event, payload, subject, allowed = true) {
    event.preventDefault();
    if (locked || !allowed || !event.currentTarget.reportValidity()) return;
    setError(null);
    try { await command.run(typeof payload === 'function' ? payload() : payload, subject); }
    catch (failure) { setError(failure); }
  }
  return <OperationEditor title={titles[editor]} onClose={onClose}>
    {feedback}
    <OperationError error={error} />
    {locked && <p>{command.busy ? 'Сохраняем изменения…' : 'Сначала повторите запрос, сохранение которого не подтверждено.'}</p>}
    {editor === 'register' && <Registration {...{ submit, locked }} />}
    {editor === 'respond' && <IncidentResponse {...{ incidents, corrections, incidentsLoaded, correctionsLoaded, canClassify, submit, locked }} />}
    {editor === 'correction' && <NewCorrection {...{ incidents, incidentsLoaded, submit, locked }} />}
    {editor === 'progress' && <CorrectionProgress {...{ actions, correctionsLoaded, submit, locked }} />}
  </OperationEditor>;
}
