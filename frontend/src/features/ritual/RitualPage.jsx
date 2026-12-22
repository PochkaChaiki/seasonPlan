import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { roleNames, seasonLinks } from '../seasonDirectory/seasonNavigation.js';
import { completeRitualIntent, readRitualIntent, ritualApi, ritualIntent } from './ritualApi.js';
import { calendarRenewalAction, checklistLabels, eventNames, participantRoles, readinessBlock, readableText, recordedText, ritualError, sanctionRequired } from './ritualDisplay.js';

import './ritual.css';

export default function RitualPage({ currentActor, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  if (!currentActor) return <main><h1>Ритуал запуска</h1><p role="alert">Требуется вход в систему</p></main>;
  return <RitualView key={`${currentActor.id ?? currentActor.username}:${id}`} id={id} actor={currentActor} />;
}

function RitualView({ id, actor }) {
  const [plan, setPlan] = useState(null);
  const [readiness, setReadiness] = useState(null);
  const [revision, setRevision] = useState(null);
  const [sessions, setSessions] = useState(null);
  const [busy, setBusy] = useState(true);
  const [errors, setErrors] = useState([]);
  const [message, setMessage] = useState('');
  const [pendingStart, setPendingStart] = useState(null);
  const [missingSanction, setMissingSanction] = useState(false);
  const [type, setType] = useState('');
  const [payload, setPayload] = useState('');
  const [failureCode, setFailureCode] = useState('');
  const [failureMessage, setFailureMessage] = useState('');
  const launchButton = useRef(null);
  const focusLaunch = useRef(false);
  const roles = actor.roles ?? (actor.role ? [actor.role] : []);
  const canCoordinate = roles.includes('TALENT_COORDINATOR');
  const isChief = roles.includes('CHIEF_GUARDIAN');

  const load = useCallback(async () => {
    // History currently lacks server-side plan authorization. Never request it before this check.
    const loadedPlan = await ritualApi.plan(id);
    const results = await Promise.allSettled([ritualApi.readiness(id), ritualApi.resources(id), ritualApi.history(id)]);
    return {
      plan: loadedPlan,
      readiness: results[0].status === 'fulfilled' ? results[0].value : null,
      revision: results[1].status === 'fulfilled' ? results[1].value.materialRevision : null,
      sessions: results[2].status === 'fulfilled' ? results[2].value : null,
      errors: results.filter((r) => r.status === 'rejected').map((r) => r.reason)
    };
  }, [id]);

  const apply = useCallback((loaded) => {
    setPlan(loaded.plan);
    setReadiness(loaded.readiness);
    setRevision(loaded.revision);
    setSessions(loaded.sessions);
    if (loaded.errors.length) setErrors(loaded.errors);
  }, []);

  useEffect(() => {
    let active = true;
    load().then((loaded) => {
      if (!active) return;
      apply(loaded);
      setPendingStart(readRitualIntent(actor, id, 'start'));
    })
      .catch((error) => { if (active) setErrors([error]); })
      .finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [load, apply, actor, id]);

  useEffect(() => {
    if (!busy && focusLaunch.current) {
      focusLaunch.current = false;
      launchButton.current?.focus();
    }
  }, [busy]);

  async function refresh() {
    setReadiness(null);
    setRevision(null);
    setSessions(null);
    try { apply(await load()); }
    catch (error) { setPlan(null); throw error; }
  }

  async function run(command) {
    setBusy(true);
    setErrors([]);
    setMessage('');
    try { await command(); }
    catch (error) { setErrors([error]); }
    finally { setBusy(false); }
  }

  async function start() {
    const intent = pendingStart ?? ritualIntent(actor, id, 'start', revision);
    setPendingStart(intent);
    let result;
    try { result = await ritualApi.start(id, intent.operationId); }
    catch (error) {
      if (!sanctionRequired(error)) throw error;
      completeRitualIntent(actor, id, 'start');
      setPendingStart(null);
      setMissingSanction(true);
      return;
    }
    if (result.launchOutcome !== 'STARTED' || result.session?.seasonPlanId !== id || !result.session.id) {
      throw new Error('Результат запуска не подтвержден. Повторите исходную операцию.');
    }
    completeRitualIntent(actor, id, 'start');
    setPendingStart(null);
    await refresh();
  }

  async function sanction() {
    const intent = ritualIntent(actor, id, 'sanction', revision);
    const result = await ritualApi.sanction(id, intent);
    if (!result.id) throw new Error('Санкция не подтверждена');
    completeRitualIntent(actor, id, 'sanction');
    await refresh();
    setMissingSanction(false);
    setMessage('Санкция выдана. Ритуал не запущен.');
    focusLaunch.current = canCoordinate;
  }

  const blockers = Object.entries(readiness?.errors ?? {});
  const critical = blockers.some(([key]) => key === 'critical-incident');
  const active = sessions?.find((session) => !session.result);
  const successful = sessions?.some((session) => session.result === 'SUCCESS');
  const ready = readiness?.ready === true && !critical;
  const usableRevision = Number.isInteger(revision) && revision >= 1;
  const diagnostic = canCoordinate && active && plan?.status === 'RITUAL_READY';
  const preparing = ['APPROVED', 'RITUAL_READY'].includes(plan?.status);
  const conditions = plan?.approvalConditions ?? [];
  const links = plan ? seasonLinks(plan, { ...actor, roles }).map(([section]) => section) : [];
  const availableLink = section => links.includes(section) ? `/season-plans/${encodeURIComponent(id)}/${section}` : null;
  const mainBlock = blockers.find(([key]) => key === 'critical-incident') ?? blockers[0];
  const blockedReadiness = !readiness ? 'Готовность недоступна. Нажмите «Обновить».' : !ready
    ? mainBlock ? readinessBlock(...mainBlock, conditions) : 'Готовность не подтверждена. Проверьте подготовку и обновите данные.' : '';
  const blockedRevision = !usableRevision ? 'Данные текущей версии плана недоступны. Нажмите «Обновить».' : '';
  const launchBlock = pendingStart ? 'Ответ на запрос запуска не получен. Повторите исходный запрос.'
    : active ? 'Ритуал уже идёт. Откройте протокол текущей попытки.'
      : successful ? 'Ритуал уже завершён успешно.'
        : !preparing ? 'Запуск недоступен на этом этапе сезона.'
          : blockedReadiness || (plan.status === 'APPROVED' ? 'Сначала переведите план в готовность.' : '') || blockedRevision
            || (!sessions ? 'История попыток недоступна. Нажмите «Обновить».' : '')
            || (missingSanction ? 'Главный хранитель должен дать санкцию на запуск.' : '');
  const approvalBlock = !preparing ? 'Действие доступно после утверждения плана и до активации сезона.' : blockedRevision;
  const blockerLinks = {
    'critical-incident': ['incidents', 'Открыть инциденты'],
    'pollen-confirmed': ['pollen', 'Открыть резерв пыльцы'], pollenReservation: ['pollen', 'Открыть резерв пыльцы'],
    readinessChecklist: ['preparation', 'Открыть подготовку'], task: ['tasks', 'Открыть задачи'],
    'task-category': ['tasks', 'Открыть задачи'], category: ['tasks', 'Открыть задачи'],
    assignment: ['tasks', 'Открыть назначения'], role: ['tasks', 'Открыть назначения']
  };
  const blockerLink = launchBlock === blockedReadiness && mainBlock ? blockerLinks[mainBlock[0].split(':')[0]] : null;

  return <AppShell title="Ритуал запуска" plan={plan}>
    <div className="ritual-page stack">
      <div className="button-row">
        <button disabled={busy} onClick={() => run(async () => { await refresh(); setMissingSanction(false); })}>Обновить</button>
        {busy && <span role="status">Загрузка…</span>}
      </div>
      {errors.map((error, index) => <p role="alert" key={index}>{ritualError(error)}</p>)}
      {message && <p role="status">{message}</p>}
      {plan && <>
        {(canCoordinate || isChief) && <div className="ritual-actions">
          {canCoordinate && <section className="card stack"><h2>Запуск</h2>
            <div className="button-row">
              {plan.status === 'APPROVED' && <button className="primary" disabled={busy || !ready} aria-describedby={blockedReadiness ? 'ritual-launch-block' : undefined}
                onClick={() => run(async () => {
                  await ritualApi.markReady(id);
                  await refresh();
                  focusLaunch.current = true;
                })}>Перевести в готовность</button>}
              <button ref={launchButton} className={plan.status === 'RITUAL_READY' ? 'primary' : undefined} disabled={busy || !!launchBlock}
                aria-describedby={launchBlock ? 'ritual-launch-block' : undefined} onClick={() => run(start)}>Начать ритуал</button>
              {pendingStart && <button disabled={busy} onClick={() => run(start)}>Повторить запрос запуска</button>}
            </div>
            {launchBlock ? <div id="ritual-launch-block" className={`note ${critical ? 'warn' : ''}`} role="status">
              <p>{launchBlock}</p>
              {blockerLink && availableLink(blockerLink[0]) && <Link to={availableLink(blockerLink[0])}>{blockerLink[1]}</Link>}
            </div> : <p>Координатор начинает ритуал после санкции Главного хранителя. Сезон станет активным после успешного завершения.</p>}
          </section>}
          {isChief && <section className="card stack"><h2>Санкция Главного хранителя</h2>
            <p>Санкция разрешает запуск. Она не запускает ритуал.</p>
            <div className="button-row">
              <button disabled={busy || !!approvalBlock} aria-describedby={approvalBlock ? 'ritual-sanction-block' : undefined}
                onClick={() => run(sanction)}>Санкционировать запуск</button>
              <button disabled={busy || !!approvalBlock} onClick={() => run(async () => {
                await ritualApi.renewCalendar(id, revision);
                await refresh();
                setMessage('Календарное подтверждение обновлено.');
              })}>{calendarRenewalAction}</button>
            </div>
            {approvalBlock && <p id="ritual-sanction-block">{approvalBlock}</p>}
          </section>}
        </div>}
        <section className="card stack"><h2>Готовность и чек-лист</h2>
          <p>Критическая блокировка: {!readiness ? 'неизвестно' : critical ? 'есть' : 'нет'}</p>
          <p>{!readiness ? 'Готовность недоступна' : ready ? 'Проверка готовности пройдена' : 'Готовность не подтверждена'}</p>
          {blockers.length > 0 && <ul>{blockers.map(([key, values]) => <li key={key}>{readinessBlock(key, values, conditions)}</li>)}</ul>}
          {plan.readinessChecklist?.length ? <ul>{plan.readinessChecklist.map(item => <li key={item.key}>
            {checklistLabels[item.key] ?? readableText(item.key, 'Дополнительная проверка')}: {item.complete ? 'выполнено' : 'не выполнено'}
          </li>)}</ul> : <p>Чек-лист подготовки пуст.</p>}
        </section>
        {conditions.length > 0 && <section className="card stack"><h2>Условия утверждения</h2>
          {conditions.map((condition, index) => <ConditionEvidence key={condition.key} condition={condition} index={index}
            canSubmit={roles.includes(condition.ownerRole)} blocked={busy || !!approvalBlock} blocker={approvalBlock}
            save={async (evidenceReference) => {
              setBusy(true);
              try {
                await ritualApi.condition(id, condition.key, { materialRevision: revision, evidenceReference });
                await refresh();
              } finally { setBusy(false); }
            }} />)}
        </section>}
        {diagnostic && <section className="card stack"><h2>Протокол текущей попытки</h2>
          <label className="field">Тип события<input value={type} onChange={(e) => setType(e.target.value)}
            aria-describedby={!type.trim() ? 'ritual-event-type-hint' : undefined} /></label>
          {!type.trim() && <small id="ritual-event-type-hint">Укажите тип события.</small>}
          <label className="field">Данные события<textarea value={payload} onChange={(e) => setPayload(e.target.value)} /></label>
          <button disabled={busy || !type.trim()} onClick={() => run(async () => { await ritualApi.event(active.id, { type, payload }); await refresh(); })}>Записать событие</button>
          <button disabled={busy || !ready} aria-describedby={!ready ? 'ritual-finish-block' : undefined} onClick={() => run(async () => { await ritualApi.finish(active.id, { failureCode: null, failureMessage: null }); await refresh(); })}>Завершить успешно</button>
          {!ready && <p id="ritual-finish-block" className="note">{blockedReadiness}</p>}
          <label className="field">Код отказа<input value={failureCode} onChange={(e) => setFailureCode(e.target.value)} /></label>
          <label className="field">Причина отказа<textarea value={failureMessage} onChange={(e) => setFailureMessage(e.target.value)}
            aria-describedby={!failureMessage.trim() ? 'ritual-failure-reason-hint' : undefined} /></label>
          {!failureMessage.trim() && <small id="ritual-failure-reason-hint">Укажите причину отказа.</small>}
          <button disabled={busy || !failureCode.trim() || !failureMessage.trim()} onClick={() => run(async () => { await ritualApi.finish(active.id, { failureCode, failureMessage }); await refresh(); })}>Завершить с отказом</button>
        </section>}
        <section className="card stack"><h2>История сессий</h2>
          {!sessions ? <p>История недоступна</p> : sessions.length === 0 ? <p>История пуста</p> : sessions.map((session) => <SessionHistory key={session.id} session={session} />)}
        </section>
      </>}
    </div>
  </AppShell>;
}

function ConditionEvidence({ condition, index, canSubmit, blocked, blocker, save }) {
  const [reference, setReference] = useState('');
  const [error, setError] = useState('');
  const [result, setResult] = useState('');
  const [saving, setSaving] = useState(false);
  const name = recordedText(condition.displayText, `Условие ${index + 1}`);
  const fieldId = `ritual-condition-${index}`;
  const hint = error || (!reference.trim() ? 'Укажите ссылку или номер подтверждающего документа.' : '');
  return <article className="stack">
    <h3>{name}</h3>
    <p>{recordedText(condition.evidenceRequirement, 'Нужен подтверждающий документ.')} Ответственный: {roleNames[condition.ownerRole] ?? 'не указан'}.</p>
    {canSubmit && <form className="stack" onSubmit={async event => {
      event.preventDefault();
      if (blocked || saving || !reference.trim() || reference.length > 512) return;
      setSaving(true);
      setResult('');
      setError('');
      try { await save(reference); setResult('Доказательство сохранено.'); }
      catch (failure) {
        setError(failure.errors?.evidenceReference || failure.errors?.condition
          ? 'Сервер не принял ссылку. Проверьте её и повторите отправку.' : ritualError(failure));
      } finally { setSaving(false); }
    }}>
      <label className="field" htmlFor={fieldId}>Доказательство: {name}
        <input id={fieldId} value={reference} required maxLength={512} aria-invalid={error ? true : undefined}
          aria-describedby={hint ? `${fieldId}-feedback` : undefined}
          onChange={event => { setReference(event.target.value); setError(''); setResult(''); }} />
      </label>
      {hint && <p id={`${fieldId}-feedback`} role={error ? 'alert' : undefined}>{hint}</p>}
      <button disabled={blocked || saving || !reference.trim()}>Подтвердить условие {name}</button>
      {blocker && <p>{blocker}</p>}
      {result && <p role="status">{result}</p>}
    </form>}
  </article>;
}

function SessionHistory({ session }) {
  const result = session.result === 'SUCCESS' ? 'успешно' : session.result === 'FAILED' ? 'с отказом' : 'выполняется';
  return <article className="stack">
    <h3>Попытка {session.attempt} · {result}</h3>
    <p>Начало: {formatDateTime(session.startedAt)} · Окончание: {formatDateTime(session.completedAt)}</p>
    {session.failureCode && <p>{recordedText(session.failureMessage, 'Попытка завершена с отказом.')}</p>}
    <details>
      <summary>Участники и протокол</summary>
      <h4>Участники</h4>
      <ul>{session.participants.map((participant, index) => <li key={index}>
        {participantRoles[participant.role] ?? 'Участник'} · {formatDateTime(participant.confirmedAt)}
      </li>)}</ul>
      <h4>Протокол</h4>
      <ol>{session.events.map((event, index) => {
        const details = recordedText(event.payload);
        return <li key={index}>
          {formatDateTime(event.occurredAt)} · {eventNames[event.type] ?? readableText(event.type, 'Событие')}
          {details && ` · ${details}`}
        </li>;
      })}</ol>
    </details>
  </article>;
}
