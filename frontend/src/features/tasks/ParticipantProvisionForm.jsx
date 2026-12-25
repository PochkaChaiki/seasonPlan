import { useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import TalentSelector from './TalentSelector.jsx';
import { DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import { tasksApi } from './tasksApi.js';
import { actionError, localPeriodBody } from './workDisplay.js';

const emptyForm = { accountId: '', displayName: '', talents: [], availability: { start: '', end: '' } };
const emptyPage = { items: [], hasMore: false };

function registrationError(error) {
  if (error.code === 'WORK_POLICY_UNAVAILABLE' || [404, 405, 503].includes(error.status)) return 'Регистрация сейчас недоступна. Обратитесь к администратору и повторите позже.';
  if (error.code === 'PARTICIPANT_ID_UNAVAILABLE') return 'Не удалось создать запись участника. Повторите сохранение.';
  if (error.status === 400) return 'Проверьте имя, таланты и период доступности.';
  if (error.status === 403 && error.code !== 'CSRF_INVALID') return 'Регистрация недоступна. Проверьте права координатора или обновите страницу.';
  return actionError(error, 'Не удалось сохранить участника. Повторите попытку.');
}

export default function ParticipantProvisionForm({ busy, onBusyChange, onSaved, onClose }) {
  const id = useId();
  const selectRef = useRef(null);
  const headingRef = useRef(null);
  const focused = useRef(false);
  const participantId = useRef(null);
  const [form, setForm] = useState(emptyForm);
  const [accountPage, setAccountPage] = useState(emptyPage);
  const [offset, setOffset] = useState(0);
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [lookupError, setLookupError] = useState(null);
  const [error, setError] = useState(null);
  const [saved, setSaved] = useState(null);
  const [periodKey, setPeriodKey] = useState(0);

  useEffect(() => {
    let active = true;
    tasksApi.eligibleAccounts(offset).then(page => { if (active) setAccountPage(page); })
      .catch(error => { if (active) setLookupError(error); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [offset, revision]);

  useEffect(() => {
    if (focused.current || loading) return;
    (selectRef.current?.disabled ? headingRef.current : selectRef.current)?.focus();
    focused.current = true;
  }, [loading]);

  function refresh(nextOffset = offset) {
    setOffset(nextOffset); setRevision(value => value + 1);
    setLoading(true); setLookupError(null); setAccountPage(emptyPage);
    setForm(previous => ({ ...previous, accountId: '' }));
  }
  function update(key, value) {
    setForm(previous => ({ ...previous, [key]: value }));
    setError(null); setSaved(null);
  }

  async function submit(event) {
    event.preventDefault();
    if (!form.accountId || loading || busy) return;
    const { talents } = form;
    if (!talents.length) { setError({ errors: { talents: [] } }); return; }
    if (!form.displayName.trim()) { setError({ errors: { displayName: [] } }); return; }
    participantId.current ??= crypto.randomUUID();
    onBusyChange(true); setError(null); setSaved(null);
    try {
      const participant = await tasksApi.provision({ accountId: form.accountId, participant: {
        id: participantId.current, displayName: form.displayName.trim(), talents, availability: [localPeriodBody(form.availability)]
      } });
      setSaved(participant.id ?? participantId.current);
      participantId.current = null;
      setForm(emptyForm); setPeriodKey(value => value + 1);
      refresh(0); onSaved();
    } catch (error) {
      setError(error);
      if (error.code === 'PARTICIPANT_ID_UNAVAILABLE') participantId.current = null;
      if (error.code === 'PARTICIPANT_ACCOUNT_ALREADY_LINKED' || error.errors?.accountId) refresh();
    } finally { onBusyChange(false); }
  }

  const accountError = error?.code === 'PARTICIPANT_ACCOUNT_ALREADY_LINKED' ? 'Учётная запись уже связана. Выберите другую из обновлённого списка.'
    : error?.errors?.accountId ? 'Эта учётная запись недоступна. Выберите другую из обновлённого списка.' : '';
  const empty = !loading && !lookupError && accountPage.items.length === 0;
  const fields = error?.errors ?? {};
  const fieldMessages = { displayName: fields.displayName && 'Введите имя участника.',
    talents: fields.talents && 'Укажите хотя бы один талант.',
    availability: fields.availability && 'Проверьте период доступности.' };
  const hasFieldMessage = Boolean(accountError || Object.values(fieldMessages).some(Boolean));
  const fieldProps = key => ({ 'aria-invalid': fieldMessages[key] ? true : undefined, 'aria-describedby': fieldMessages[key] ? `${id}-${key}` : undefined });
  function feedback(key) { return fieldMessages[key] && <small id={`${id}-${key}`} className="work-field-error" role="alert">{fieldMessages[key]}</small>; }

  return <form className="card stack work-editor" aria-labelledby={`${id}-title`} onSubmit={submit}>
    <h2 id={`${id}-title`} ref={headingRef} tabIndex={-1}>Новый участник</h2>
    <div className="field-grid">
      <div className="stack work-account">
        <label className="field" htmlFor={`${id}-account`}>Учётная запись участника</label>
        <select id={`${id}-account`} ref={selectRef} required value={form.accountId} disabled={busy || loading || empty || Boolean(lookupError)}
          aria-invalid={Boolean(accountError) || undefined} aria-describedby={`${id}-account-note`} onChange={event => {
            const selected = accountPage.items.find(account => account.id === event.target.value);
            setForm(previous => ({ ...previous, accountId: selected?.id ?? '', displayName: selected?.displayName ?? '' }));
            setError(null); setSaved(null);
          }}>
          <option value="">Выберите учётную запись</option>
          {accountPage.items.map(account => <option key={account.id} value={account.id}>{account.displayName}</option>)}
        </select>
        <div id={`${id}-account-note`}>
          {accountError && <p className="work-field-error" role="alert">{accountError}</p>}
          {loading && <p role="status">Загружаем подходящие учётные записи…</p>}
          {empty && <p>Нет свободных учётных записей на этой странице. Попросите администратора создать или включить учётную запись с ролью «Участник».</p>}
          {lookupError && <p role="alert">{registrationError(lookupError)}</p>}
        </div>
        {(offset > 0 || accountPage.hasMore || lookupError) && <div className="button-row work-actions">
          {offset > 0 && <button type="button" disabled={busy || loading} onClick={() => refresh(offset - 50)}>Предыдущие записи</button>}
          {accountPage.hasMore && <button type="button" disabled={busy || loading || offset >= 100000} onClick={() => refresh(offset + 50)}>Следующие записи</button>}
          {lookupError && <button type="button" disabled={busy} onClick={() => refresh()}>Обновить список</button>}
        </div>}
      </div>
      <label className="field">Имя участника<input required {...fieldProps('displayName')} value={form.displayName} onChange={event => update('displayName', event.target.value)} />{feedback('displayName')}</label>
      <div><TalentSelector multiple label="Таланты участника" {...fieldProps('talents')} value={form.talents} onChange={value => update('talents', value)} />{feedback('talents')}</div>
    </div>
    <DateTimePeriod key={periodKey} label="Доступность участника" value={form.availability} onChange={value => update('availability', value)} required invalid={Boolean(fieldMessages.availability)} />
    {feedback('availability')}
    {error && !hasFieldMessage && <p role="alert" className="work-field-error">{registrationError(error)}</p>}
    {saved && <div><p role="status">Участник добавлен</p><Link to={`/participants/${encodeURIComponent(saved)}`}>Открыть данные участника</Link></div>}
    <div className="button-row work-actions">
      <button className="primary" disabled={busy || loading || !form.accountId}>Сохранить участника</button>
      <button type="button" disabled={busy} onClick={onClose}>Закрыть данные участника</button>
    </div>
  </form>;
}
