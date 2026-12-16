import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { preparePollenRequest, completePollenRequest } from '../../api/pollenRequestIntent.js';
import { pollenApi } from './pollenApi.js';
import { completePollenIntent, pendingPollenIntent, preparePollenIntent, readPollenIntent, rememberPollenRequest } from './pollenIntent.js';

function requireUsage(result) {
  if (!result.reservationId || !result.sourceVersion || !(Number(result.confirmedGrams) > 0) || result.actualGrams == null || !Number.isFinite(Number(result.actualGrams)) || Number(result.actualGrams) < 0) {
    throw new Error('Ответ расхода не подтвержден. Повторите исходную операцию.');
  }
  return result;
}

function errorText(error) {
  return [error.code, error.policy, error.message, ...Object.entries(error.errors ?? {}).map(([key, values]) => `${key}: ${values.join(', ')}`)].filter(Boolean).join(' · ');
}

export default function PollenPage({ currentActor, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  if (!currentActor) return <main><h1>Пыльца</h1><p role="alert">Требуется вход в систему</p></main>;
  return <PollenResources key={`${currentActor.id ?? currentActor.username}:${id}`} id={id} actor={currentActor} />;
}

function PollenResources({ id, actor }) {
  const [plan, setPlan] = useState(null);
  const [resources, setResources] = useState(null);
  const [capacity, setCapacity] = useState(null);
  const [usage, setUsage] = useState(null);
  const [demand, setDemand] = useState(null);
  const [pendingId, setPendingId] = useState(null);
  const [consumptionPendingId, setConsumptionPendingId] = useState(null);
  const [operation, setOperation] = useState(null);
  const [amendmentRetry, setAmendmentRetry] = useState(null);
  const [busy, setBusy] = useState(true);
  const [errors, setErrors] = useState([]);
  const [notice, setNotice] = useState('');
  const [amount, setAmount] = useState('');
  const [confirmed, setConfirmed] = useState('');
  const [comment, setComment] = useState('');
  const [grams, setGrams] = useState('');
  const roles = actor.roles ?? (actor.role ? [actor.role] : []);
  const canManage = roles.includes('POLLEN_GUARDIAN');

  const applySnapshot = useCallback((snapshot) => {
    setPlan(snapshot.plan);
    setResources(snapshot.resources);
    setCapacity(snapshot.capacity);
    setUsage(snapshot.usage);
    setPendingId(snapshot.resources?.unresolvedOperationId ?? null);
  }, []);

  const snapshot = useCallback(async () => {
    const loadedPlan = await pollenApi.plan(id);
    const results = await Promise.allSettled([pollenApi.resources(id), pollenApi.capacity(), pollenApi.usage(id)]);
    return {
      plan: loadedPlan,
      resources: results[0].status === 'fulfilled' ? results[0].value : null,
      capacity: results[1].status === 'fulfilled' ? results[1].value : null,
      usage: results[2].status === 'fulfilled' ? results[2].value : null,
      errors: results.filter((r, index) => r.status === 'rejected' && !(index === 2 && r.reason.status === 404)).map((r) => r.reason)
    };
  }, [id]);

  useEffect(() => {
    let active = true;
    snapshot().then((loaded) => {
      if (!active) return;
      applySnapshot(loaded);
      setErrors(loaded.errors);
      try {
        const consumptionIntent = readPollenIntent(actor, id, 'consume');
        const requestIntent = readPollenIntent(actor, id, 'request');
        const amendmentIntent = readPollenIntent(actor, id, 'amend');
        if (consumptionIntent) setGrams(String(consumptionIntent.payload.grams));
        if (requestIntent || amendmentIntent) setAmount(String((requestIntent ?? amendmentIntent).payload.requestedAmount));
        if (amendmentIntent) {
          setComment(amendmentIntent.payload.reason);
          setAmendmentRetry(amendmentIntent);
        }
        const pending = loaded.resources?.unresolvedOperationId ?? consumptionIntent?.pendingOperationId
          ?? amendmentIntent?.pendingOperationId ?? requestIntent?.pendingOperationId;
        if (pending) setPendingId(pending);
      } catch (error) { setErrors((previous) => [...previous, error]); }
    }).catch((error) => { if (active) setErrors([error]); })
      .finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [snapshot, applySnapshot, actor, id]);

  async function refresh() {
    setResources(null);
    setCapacity(null);
    setUsage(null);
    try {
      const loaded = await snapshot();
      applySnapshot(loaded);
      if (loaded.errors.length) setErrors(loaded.errors);
    } catch (error) { setPlan(null); throw error; }
  }

  async function run(command, kind = 'reservation') {
    setBusy(true);
    setErrors([]);
    setNotice('');
    try { await command(); }
    catch (error) {
      setErrors([error]);
      if (error.operationId) {
        if (kind === 'consume') {
          pendingPollenIntent(actor, id, 'consume', error.operationId);
          setConsumptionPendingId(null);
        }
        setOperation(null);
        setPendingId(error.operationId);
      }
    } finally { setBusy(false); }
  }

  async function requestReservation() {
    const intent = preparePollenRequest(actor, id, Number(amount));
    rememberPollenRequest(actor, id, intent);
    let result;
    try { result = await pollenApi.reserve(id, intent); }
    catch (error) {
      if (error.operationId) pendingPollenIntent(actor, id, 'request', error.operationId);
      else if (error.status === 400 && Object.keys(error.errors ?? {}).length) {
        completePollenRequest(actor, id, intent.requestId);
        completePollenIntent(actor, id, 'request');
      }
      throw error;
    }
    if (!result.id || result.seasonPlanId !== id || Number(result.requestedAmount) !== intent.requestedAmount || !['PENDING', 'CONFIRMED', 'REJECTED'].includes(result.status)) {
      throw new Error('Ответ резерва не подтвержден. Повторите исходный запрос.');
    }
    completePollenRequest(actor, id, intent.requestId);
    completePollenIntent(actor, id, 'request');
    await refresh();
  }

  async function calculateDemand() {
    setDemand(null);
    const payload = { materialRevision: resources.materialRevision };
    const kind = `demand:${payload.materialRevision}`;
    const intent = preparePollenIntent(actor, id, kind, payload);
    const result = await pollenApi.demand(id, { ...payload, operationId: intent.operationId });
    setDemand(result);
    completePollenIntent(actor, id, kind);
  }

  function newAmendment() {
    return amend(preparePollenIntent(actor, id, 'amend', {
      reservationId: resources.latest.id, requestedAmount: Number(amount), reason: comment
    }));
  }

  async function amend(intent) {
    const { reservationId, requestedAmount, reason } = intent.payload;
    setAmendmentRetry(intent);
    try {
      const receipt = await pollenApi.amend(id, reservationId, { operationId: intent.operationId, requestedAmount, reason });
      if (!receipt.operation?.id || !receipt.reservation?.id || receipt.reservation.seasonPlanId !== id) {
        throw new Error('Сервер не подтвердил изменение резерва. Повторите исходную операцию.');
      }
    } catch (error) {
      if (error.operationId) pendingPollenIntent(actor, id, 'amend', error.operationId);
      else if (error.status === 400 && Object.keys(error.errors ?? {}).length) {
        completePollenIntent(actor, id, 'amend');
        setAmendmentRetry(null);
      }
      throw error;
    }
    completePollenIntent(actor, id, 'amend');
    setAmendmentRetry(null);
    await refresh();
  }

  function resolvePendingLink(operationId, kinds) {
    // The operation ID in a pending response can belong to another command that blocked this one.
    // Only the original command's own response can settle its client key.
    for (const kind of kinds) {
      if (readPollenIntent(actor, id, kind)?.pendingOperationId === operationId) {
        pendingPollenIntent(actor, id, kind, null);
      }
    }
  }

  async function reconcileReservation() {
    const result = await pollenApi.reconcile(pendingId);
    if (result.seasonPlanId !== id || !result.id || !['PENDING', 'CONFIRMED', 'REJECTED'].includes(result.status)) {
      throw new Error('Сервер не подтвердил результат сверки резерва.');
    }
    resolvePendingLink(pendingId, ['request', 'amend', 'consume']);
    if (operation.kind === 'REJECT' && result.status === 'REJECTED') {
      await showRejection(result, operation.reservationId);
    } else await refresh();
  }

  async function showRejection(receipt, reservationId) {
    if (receipt.status !== 'REJECTED' || receipt.id !== reservationId || receipt.seasonPlanId !== id) {
      throw new Error('Сервер не подтвердил отказ по этой заявке. Обновите состояние резерва.');
    }
    setNotice(`Резерв ${receipt.id} отклонён.`);
    try { await refresh(); }
    catch (error) {
      if (error.status !== 403) throw error;
      setErrors([{ message: 'После отказа план больше недоступен для этой роли.' }]);
    }
  }

  async function inspectOperation() {
    const result = await pollenApi.operation(id, pendingId);
    if (result.id !== pendingId || !['REQUEST', 'CONFIRM', 'REJECT', 'AMEND', 'CONSUME'].includes(result.kind)) {
      throw new Error('Сервер не подтвердил тип ожидающей операции.');
    }
    setOperation(result);
    if (result.kind === 'CONSUME') {
      setConsumptionPendingId(pendingId);
      setPendingId(null);
    }
  }

  async function reconcileConsumption() {
    const result = requireUsage(await pollenApi.reconcileConsumption(consumptionPendingId));
    resolvePendingLink(consumptionPendingId, ['consume']);
    setConsumptionPendingId(null);
    await refresh();
    setUsage(result);
  }

  async function consume() {
    const intent = preparePollenIntent(actor, id, 'consume', { grams: Number(grams) });
    let result;
    try { result = requireUsage(await pollenApi.consume(id, { eventId: intent.operationId, ...intent.payload })); }
    catch (error) {
      if (!error.operationId && error.status === 400 && Object.keys(error.errors ?? {}).length) completePollenIntent(actor, id, 'consume');
      throw error;
    }
    completePollenIntent(actor, id, 'consume');
    setConsumptionPendingId(null);
    setUsage(result);
  }

  const latest = resources?.latest;
  const authoritative = resources?.authoritativeConfirmed;
  const unresolved = !!pendingId || !!consumptionPendingId || !!resources?.unresolvedOperationId;
  const funded = !unresolved && latest?.status === 'CONFIRMED' && latest.id === authoritative?.id && !latest.unresolvedOperation && authoritative?.status === 'CONFIRMED' && !authoritative.unresolvedOperation && authoritative.materialRevision === resources.materialRevision;
  const validAmount = Number(amount) > 0 && /^\d+(\.\d{1,3})?$/.test(amount);
  const validConfirmed = Number(confirmed) > 0 && /^\d+(\.\d{1,3})?$/.test(confirmed);
  const validGrams = Number(grams) > 0 && /^\d+(\.\d{1,3})?$/.test(grams);

  const mayConsume = plan?.status === 'ACTIVE' && funded;
  return <main className="page-shell stack">
    <header className="site-header"><h1>Пыльца</h1><Link className="back-link" to={`/season-plans/${encodeURIComponent(id)}`}>К карточке сезона</Link></header>
    {plan && <p>Статус плана: {plan.status}</p>}
    {notice && <p role="status">{notice}</p>}
    {errors.map((error, index) => <p role="alert" key={index}>{errorText(error)}</p>)}
    {busy && <p role="status">Загрузка...</p>}
    <button disabled={busy} onClick={() => run(refresh)}>Обновить</button>
    {plan && <>
      <section className="card stack"><h2>Ресурсы Древа Пыльцы</h2>
        <p>{capacity ? `${capacity.availableGrams} г · ${capacity.version}` : 'Емкость недоступна'}</p>
        {!resources ? <p>Состояние резерва недоступно</p> : <>
          <p>Материальная ревизия: {resources.materialRevision}</p>
          <p>{latest ? latest.status : 'Заявка отсутствует'}</p>
          {latest && <p>Резерв {latest.id} · запрошено {latest.requestedAmount} г</p>}
          <p>{funded ? `Обеспечение: ${authoritative.confirmedAmount} г` : 'Подтвержденное обеспечение отсутствует'}</p>
          {(pendingId || (latest && latest.status !== 'CONFIRMED')) && <p>Готовность не подтверждена. Ожидание заявки не означает обеспечение.</p>}
        </>}
        {pendingId && <div className="stack"><p>Операция ожидает сверки: {pendingId}</p>
          {operation && <p>{operation.kind} · {operation.state}</p>}
          <button disabled={busy} onClick={() => run(inspectOperation)}>Проверить операцию</button>
          {canManage && <button disabled={busy || operation?.id !== pendingId || operation?.kind === 'CONSUME'} onClick={() => run(reconcileReservation)}>Сверить резерв</button>}
        </div>}
      </section>
      {canManage && resources && <section className="card stack"><h2>Заявка и решение</h2>
        <button disabled={busy || resources.materialRevision < 1} onClick={() => run(calculateDemand)}>Рассчитать потребность</button>
        {demand && <p>Расчет: {demand.estimate.grams} г · {demand.estimate.policyVersion} · история: {demand.historicalEvidenceCount}</p>}
        <label>Запрошенный объем, г<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /></label>
        <label>Подтвержденный объем, г<input value={confirmed} onChange={(e) => setConfirmed(e.target.value)} inputMode="decimal" /></label>
        <label>Причина / комментарий<input value={comment} onChange={(e) => setComment(e.target.value)} /></label>
        <div className="button-row">
          <button disabled={busy || !validAmount || unresolved} onClick={() => run(requestReservation)}>Запросить резерв</button>
          <button disabled={busy || latest?.status !== 'PENDING' || !validConfirmed || unresolved} onClick={() => run(async () => { await pollenApi.confirm(latest.id, { confirmedAmount: Number(confirmed), comment }); await refresh(); })}>Подтвердить резерв</button>
          <button disabled={busy || latest?.status !== 'PENDING' || !comment.trim() || unresolved} onClick={() => run(async () => {
            await showRejection(await pollenApi.reject(latest.id, { comment }), latest.id);
          })}>Отклонить резерв</button>
          <button disabled={busy || !latest || !validAmount || !comment.trim() || unresolved || !!amendmentRetry} onClick={() => run(newAmendment)}>Изменить объем</button>
          {amendmentRetry && <button disabled={busy || unresolved} onClick={() => run(() => amend(amendmentRetry))}>Повторить исходное изменение объёма</button>}
        </div>
      </section>}
      <section className="card stack"><h2>Фактический расход</h2>
        <p>{usage ? `Расход: ${usage.actualGrams} / ${usage.confirmedGrams} г · ${usage.sourceVersion}` : 'Данные расхода отсутствуют или недоступны'}</p>
        {canManage && <>
          <label>Расход, г<input value={grams} onChange={(e) => setGrams(e.target.value)} inputMode="decimal" /></label>
          <button disabled={busy || !validGrams || !mayConsume} onClick={() => run(consume, 'consume')}>Записать расход</button>
          {!mayConsume && <p className="note">Для записи расхода нужен активный сезон, действующий подтверждённый резерв и отсутствие операций на сверке.</p>}
          {consumptionPendingId && <><p>Расход ожидает сверки: {consumptionPendingId}</p>
            <button disabled={busy} onClick={() => run(reconcileConsumption, 'consume')}>Сверить расход</button>
          </>}
        </>}
      </section>
    </>}
  </main>;
}
