import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { completeRitualIntent, readRitualIntent, ritualApi, ritualIntent } from './ritualApi.js';

function errorText(error) {
  return [error.code, error.message, ...Object.entries(error.errors ?? {}).map(([key, values]) => `${key}: ${values.join(', ')}`)].filter(Boolean).join(' · ');
}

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
  const [type, setType] = useState('');
  const [payload, setPayload] = useState('');
  const [failureCode, setFailureCode] = useState('');
  const [failureMessage, setFailureMessage] = useState('');
  const [evidence, setEvidence] = useState({});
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
    const result = await ritualApi.start(id, intent.operationId);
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
    setMessage(`Санкция: ${result.id}`);
  }

  const critical = readiness ? Object.hasOwn(readiness.errors ?? {}, 'critical-incident') : null;
  const active = sessions?.find((session) => !session.result);
  const successful = sessions?.some((session) => session.result === 'SUCCESS');
  const ready = readiness?.ready === true && !critical;
  const usableRevision = Number.isInteger(revision) && revision >= 1;
  const diagnostic = canCoordinate && active && plan?.status === 'RITUAL_READY';

  return <main className="page-shell stack">
    <header className="site-header"><h1>Ритуал запуска</h1><Link className="back-link" to={`/season-plans/${encodeURIComponent(id)}`}>К карточке сезона</Link></header>
    {plan && <p>Статус плана: {plan.status}</p>}
    {errors.map((error, index) => <p role="alert" key={index}>{errorText(error)}</p>)}
    {message && <p role="status">{message}</p>}
    {busy && <p role="status">Загрузка...</p>}
    <button disabled={busy} onClick={() => run(refresh)}>Обновить</button>
    {plan && <>
      <section className="card stack"><h2>Проверка готовности сервера</h2>
        <p>Критическая блокировка: {critical === null ? 'неизвестно' : critical ? 'есть' : 'нет'}</p>
        <p>{!readiness ? 'Готовность недоступна' : ready ? 'Проверка готовности пройдена' : 'Готовность не подтверждена'}</p>
        {Object.entries(readiness?.errors ?? {}).filter(([key]) => key !== 'critical-incident').map(([key, values]) => <p key={key}>{key}: {values.join(', ')}</p>)}
        <p>Операционная блокировка не меняет статус плана. Старт не означает активацию.</p>
        {canCoordinate && <div className="button-row">
          <button disabled={busy || plan.status !== 'APPROVED' || !ready} onClick={() => run(async () => { await ritualApi.markReady(id); await refresh(); })}>Перевести в готовность</button>
          <button disabled={busy || plan.status !== 'RITUAL_READY' || !ready || !usableRevision || !sessions || !!active || successful || !!pendingStart} onClick={() => run(start)}>Начать ритуал</button>
          {pendingStart && <button disabled={busy} onClick={() => run(start)}>Повторить запрос запуска</button>}
        </div>}
      </section>
      <section className="card stack"><h2>Условия утверждения</h2>
        {(plan.approvalConditions ?? []).map((condition) => <div key={condition.key} className="stack">
          <p>{condition.displayText} · {condition.evidenceRequirement} · {condition.ownerRole}</p>
          {roles.includes(condition.ownerRole) && <>
            <label>Доказательство: {condition.displayText}<input value={evidence[condition.key] ?? ''} onChange={(e) => setEvidence({ ...evidence, [condition.key]: e.target.value })} /></label>
            <button disabled={busy || !usableRevision || !evidence[condition.key]?.trim()} onClick={() => run(async () => {
              await ritualApi.condition(id, condition.key, { materialRevision: revision, evidenceReference: evidence[condition.key] });
              await refresh();
              setMessage(`Доказательство сохранено: ${condition.key}`);
            })}>Подтвердить условие {condition.displayText}</button>
          </>}
        </div>)}
        {isChief && <div className="button-row">
          <button disabled={busy || !usableRevision || !['APPROVED', 'RITUAL_READY'].includes(plan.status)} onClick={() => run(sanction)}>Санкционировать запуск</button>
          <button disabled={busy || !usableRevision || !['APPROVED', 'RITUAL_READY'].includes(plan.status)} onClick={() => run(async () => {
            const receipt = await ritualApi.renewCalendar(id, revision);
            await refresh();
            setMessage(`Календарное подтверждение: ${receipt.receiptId}`);
          })}>Обновить календарное подтверждение</button>
        </div>}
      </section>
      {diagnostic && <section className="card stack"><h2>Протокол текущей попытки</h2>
        <label>Тип события<input value={type} onChange={(e) => setType(e.target.value)} /></label>
        <label>Данные события<textarea value={payload} onChange={(e) => setPayload(e.target.value)} /></label>
        <button disabled={busy || !type.trim()} onClick={() => run(async () => { await ritualApi.event(active.id, { type, payload }); await refresh(); })}>Записать событие</button>
        <p>Обязательные события определяет сервер. Успешное завершение может вернуть FAILED.</p>
        <button disabled={busy || !ready} onClick={() => run(async () => { await ritualApi.finish(active.id, { failureCode: null, failureMessage: null }); await refresh(); })}>Завершить успешно</button>
        {!ready && <p className="note">Успешное завершение заблокировано до подтверждения готовности сервером.</p>}
        <label>Код отказа<input value={failureCode} onChange={(e) => setFailureCode(e.target.value)} /></label>
        <label>Причина отказа<textarea value={failureMessage} onChange={(e) => setFailureMessage(e.target.value)} /></label>
        <button disabled={busy || !failureCode.trim() || !failureMessage.trim()} onClick={() => run(async () => { await ritualApi.finish(active.id, { failureCode, failureMessage }); await refresh(); })}>Завершить с отказом</button>
      </section>}
      <section className="card stack"><h2>История сессий</h2>
        {!sessions ? <p>История недоступна</p> : sessions.length === 0 ? <p>История пуста</p> : sessions.map((session) => <article key={session.id} className="stack">
          <h3>Попытка {session.attempt} · {session.result ?? 'выполняется'}</h3>
          <p>{session.id} · инициатор {session.starter} · начало {session.startedAt} · окончание {session.completedAt ?? '—'}</p>
          {session.failureCode && <p>{session.failureCode} · {session.failureMessage}</p>}
          <h4>Участники</h4>
          <ul>{session.participants.map((participant, index) => <li key={index}>{participant.fairyId} · {participant.role} · {participant.confirmedAt}</li>)}</ul>
          <h4>Протокол</h4>
          <ol>{session.events.map((event, index) => <li key={index}>{event.occurredAt} · {event.type} · {event.payload} · {event.actorId ?? 'автор не указан'}</li>)}</ol>
        </article>)}
      </section>
    </>}
  </main>;
}
