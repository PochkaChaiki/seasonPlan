import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import TalentSelector from './TalentSelector.jsx';
import { tasksApi } from './tasksApi.js';
import { actionError, localPeriodBody, periodText, talentName } from './workDisplay.js';

const emptyPeriod = { start: '', end: '' };
const periodRow = (key, value) => ({ key, value, incomplete: {} });
const profileDraft = (profile, nextKey) => ({ ...profile,
  availability: profile.availability.map(value => periodRow(nextKey.current++, value)) });
const sameWindows = (a, b) => a.length === b.length && a.every(({ start, end }, i) => start === b[i].start && end === b[i].end);

function reconcile(base, draft, current) {
  // Retain local intent without putting back talents that another editor removed.
  const added = draft.talents.filter(talent => !base.talents.includes(talent));
  const removed = base.talents.filter(talent => !draft.talents.includes(talent));
  const windows = draft.availability.map(row => row.value);
  return { ...current, talents: [...new Set([...current.talents.filter(talent => !removed.includes(talent)), ...added])],
    displayName: draft.displayName === base.displayName ? current.displayName : draft.displayName,
    availability: sameWindows(windows, base.availability) ? current.availability : windows };
}

function profileError(error, own) {
  if (error.status === 404) return own ? 'Ваша учётная запись не связана с участником. Обратитесь к координатору.' : 'Запись участника не найдена. Вернитесь в справочник.';
  if ([412, 428].includes(error.status) || error.code === 'PARTICIPANT_EDIT_TOKEN_INVALID') {
    return 'Данные изменились или не удалось проверить версию. Загрузите актуальные данные. Ваши правки сохранятся в форме.'
      + (own ? '' : ' Незавершённый ввод дат и времени будет сброшен только с вашего согласия.');
  }
  if (error.status === 409) return 'Изменения затрагивают действующее назначение. Сохраните нужные для него таланты и доступность или обратитесь к координатору.';
  if (error.status === 400) return 'Проверьте имя, список талантов и периоды доступности.';
  if (error.status === 503) return 'Сохранение временно недоступно. Повторите попытку позже.';
  return actionError(error, 'Не удалось получить или сохранить данные участника.');
}

export default function ParticipantProfilePage({ own = false }) {
  const { id } = useParams();
  return <ParticipantEditor key={own ? 'own' : `participant:${id}`} id={own ? undefined : id} own={own} />;
}

function ParticipantEditor({ id, own }) {
  const [base, setBase] = useState(null);
  const [draft, setDraft] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [reloadError, setReloadError] = useState(null);
  const [revision, setRevision] = useState(0);
  const [needsLatest, setNeedsLatest] = useState(false);
  const [review, setReview] = useState(null);
  const [saved, setSaved] = useState(false);
  const nextPeriodKey = useRef(0);
  const mounted = useRef(false);
  const incompleteAvailability = draft?.availability.some(({ incomplete }) => incomplete.start || incomplete.end);

  useEffect(() => {
    let active = true;
    mounted.current = true;
    tasksApi.profile(id).then(profile => {
      if (active) { setBase(profile); setDraft(profileDraft(profile, nextPeriodKey)); }
    }).catch(error => { if (active) setError(error); });
    return () => { active = false; mounted.current = false; };
  }, [id, revision]);

  function editDraft(change) {
    setDraft(change); setSaved(false);
    if (!needsLatest) setError(null);
  }
  function update(key, value) {
    editDraft(previous => ({ ...previous, [key]: value }));
  }
  function editAvailability(change) {
    editDraft(previous => ({ ...previous, availability: change(previous.availability) }));
  }
  function editPeriod(key, change) {
    editAvailability(rows => rows.map(row => row.key === key ? change(row) : row));
  }
  async function reloadLatest() {
    if (incompleteAvailability && !window.confirm('Незавершённый ввод дат и времени будет отброшен только после успешной загрузки. Остальные правки сохранятся. Продолжить?')) return;
    setBusy(true); setReloadError(null);
    try {
      const current = await tasksApi.profile(id);
      if (!current.editToken) throw { status: 428 };
      if (!mounted.current) return;
      setDraft(profileDraft(reconcile(base, draft, current), nextPeriodKey)); setBase(current); setNeedsLatest(false);
      setError(null); setReview({ discardedIncomplete: incompleteAvailability });
    } catch (error) { if (mounted.current) setReloadError(error); }
    finally { if (mounted.current) setBusy(false); }
  }
  async function submit(event) {
    event.preventDefault();
    if (busy || needsLatest || incompleteAvailability) return;
    if (!base.editToken) { setNeedsLatest(true); setError({ status: 428 }); return; }
    if (!draft.talents.length || (!own && (!draft.displayName.trim() || !draft.availability.length))) { setError({ status: 400 }); return; }
    setBusy(true); setError(null); setSaved(false);
    const body = own ? { talents: draft.talents } : {
      displayName: draft.displayName, talents: draft.talents, availability: draft.availability.map(({ value }) => localPeriodBody(value))
    };
    try {
      const current = await tasksApi.saveProfile(id, body, base.editToken);
      if (!mounted.current) return;
      setBase(current); setDraft(profileDraft(current, nextPeriodKey)); setReview(null); setSaved(true);
    } catch (error) {
      if (!mounted.current) return;
      setError(error);
      if ([412, 428].includes(error.status) || error.code === 'PARTICIPANT_EDIT_TOKEN_INVALID') setNeedsLatest(true);
    } finally { if (mounted.current) setBusy(false); }
  }
  return <AppShell title={own ? 'Мои таланты' : 'Данные участника'} backLink={own ? undefined : <Link className="back-link" to="/participants">К списку участников</Link>}>
    {!draft && !error && <p role="status">Загружаем данные участника…</p>}
    {error && <p className="note rose" role="alert">{profileError(error, own)}</p>}
    {!draft && error && <button type="button" onClick={() => { setError(null); setRevision(value => value + 1); }}>Повторить загрузку</button>}
    {draft && <form className="card stack work-profile" onSubmit={submit}>
      {own && <p>Укажите таланты, с которыми можете выполнять задачи.</p>}
      {needsLatest && <div className="stack">
        <div><button type="button" disabled={busy} onClick={reloadLatest}>Загрузить актуальные данные</button></div>
        {reloadError && <p role="alert">{profileError(reloadError, own)}</p>}
      </div>}
      {review && <details open>
        <summary>Проверьте изменения перед сохранением</summary>
        <p>{review.discardedIncomplete ? 'Незавершённый ввод дат и времени отброшен. Остальные правки сохранены в форме.'
          : 'Ваши правки сохранены в форме.'} На сервере сейчас:</p>
        {!own && <p>Имя: {base.displayName}</p>}
        <p>Таланты: {base.talents.map(talentName).join(', ')}</p>
        {!own && <p>Доступность: {base.availability.map(periodText).join('; ') || 'не указана'}</p>}
      </details>}
      <fieldset className="stack work-profile-fields" disabled={busy}>
        <legend>{own ? 'Список талантов' : 'Редактируемые данные'}</legend>
        {!own && <label className="field">Имя участника<input required value={draft.displayName} onChange={event => update('displayName', event.target.value)} /></label>}
        <TalentSelector multiple label="Таланты участника" value={draft.talents} onChange={talents => update('talents', talents)} />
        {!own && <section className="stack" aria-label="Доступность участника">
          <h2>Доступность участника</h2>
          {draft.availability.length === 0 && <p>Периоды доступности не указаны.</p>}
          {draft.availability.map(({ key, value }, index) => <div className="stack" key={key}>
            <DateTimePeriod label={`Период доступности ${index + 1}`} value={value} required
              onChange={value => editPeriod(key, row => ({ ...row, value }))}
              onDraftChange={(endpoint, invalid) => editPeriod(key, row => ({ ...row, incomplete: { ...row.incomplete, [endpoint]: invalid } }))} />
            <div><button type="button" onClick={() => editAvailability(rows => rows.filter(row => row.key !== key))}>Удалить период {index + 1}</button></div>
          </div>)}
          <div><button type="button" onClick={() => {
            const row = periodRow(nextPeriodKey.current++, emptyPeriod);
            editAvailability(rows => [...rows, row]);
          }}>Добавить период</button></div>
        </section>}
      </fieldset>
      {saved && <p role="status">{own ? 'Таланты сохранены' : 'Данные участника сохранены'}</p>}
      <div><button className="primary" disabled={busy || needsLatest}>{own ? 'Сохранить таланты' : 'Сохранить данные участника'}</button></div>
    </form>}
  </AppShell>;
}
