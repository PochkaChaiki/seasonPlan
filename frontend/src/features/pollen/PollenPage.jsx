import { useCallback, useEffect, useRef, useState } from 'react';
import { useParams } from 'react-router-dom';
import { preparePollenRequest, completePollenRequest } from '../../api/pollenRequestIntent.js';
import AppShell from '../../components/AppShell.jsx';
import { statusLabel } from '../../components/seasonDisplay.js';
import { pollenApi } from './pollenApi.js';
import { completePollenIntent, pendingPollenIntent, preparePollenIntent, readPollenIntent, rememberPollenRequest } from './pollenIntent.js';

import './pollen.css';

function requireUsage(result) {
  if (!result.reservationId || !result.sourceVersion || !(Number(result.confirmedGrams) > 0) || result.actualGrams == null || !Number.isFinite(Number(result.actualGrams)) || Number(result.actualGrams) < 0) {
    throw new Error('Ответ расхода не подтвержден. Повторите исходную операцию.');
  }
  return result;
}

const gramsFormat = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 });
const displayGrams = value => gramsFormat.format(value);
const parseGrams = value => Number(value.replace(',', '.'));
const gramsError = 'Введите число больше нуля, не более трёх знаков после запятой.';
const validGrams = value => /^\d+([.,]\d{1,3})?$/.test(value) && Number.isFinite(parseGrams(value)) && parseGrams(value) > 0;
const fieldNames = ['requestedAmount', 'confirmedAmount', 'comment', 'reason', 'grams'];
const operationNames = { REQUEST: 'Запрос резерва', AMEND: 'Изменение объёма', CONFIRM: 'Подтверждение резерва', REJECT: 'Отклонение резерва' };
const operationStates = { DISPATCHED: 'отправлена', UNKNOWN: 'результат пока неизвестен', RECEIVED: 'ответ получен', APPLIED: 'выполнена', OBSOLETE: 'устарела', DENIED: 'отклонена' };

function errorText(error) {
  if (error.code === 'POLLEN_POLICY_UNAVAILABLE') return 'Расчёт потребности недоступен. Повторите позже или введите объём вручную.';
  if (error.status === 403 && error.code !== 'CSRF_INVALID') return 'У вас нет доступа. Откройте доступный раздел сезона.';
  if (error.errors?.materialRevision) return 'Данные плана изменились. Обновите страницу раздела и повторите действие.';
  if (error.errors?.status) return 'Операция недоступна на этом этапе сезона. Обновите состояние.';
  return /[а-яё]/i.test(error.message ?? '') ? error.message : 'Не удалось получить данные о пыльце. Нажмите «Обновить» и повторите действие.';
}

function fieldError(errors, field) {
  const messages = errors.flatMap(error => error.errors?.[field] ?? []);
  if (!messages.length) return '';
  if (messages.includes('insufficient Pollen Tree capacity')) return 'В Древе не хватает пыльцы. Уменьшите объём.';
  if (messages.some(message => /amount (must be|is required)/.test(message))) return gramsError;
  return messages.find(message => /[а-яё]/i.test(message)) ?? 'Сервер не принял это значение. Проверьте его и повторите действие.';
}

function PollenField({ field, label, value, onChange, error, hint, decimal, inputRef }) {
  const feedback = error || hint;
  return <div className="field">
    <label htmlFor={`pollen-${field}`}>{label}</label>
    <input id={`pollen-${field}`} ref={inputRef} value={value} onChange={(event) => onChange(event.target.value)}
      inputMode={decimal ? 'decimal' : undefined} aria-invalid={error ? true : undefined}
      aria-describedby={feedback ? `pollen-${field}-feedback` : undefined} />
    {feedback && <small id={`pollen-${field}-feedback`} role={error ? 'alert' : undefined}>{feedback}</small>}
  </div>;
}

function UsageStatus({ usage }) {
  if (!usage) return <p>Данные расхода отсутствуют или недоступны</p>;
  const actual = Number(usage.actualGrams);
  const limit = Number(usage.confirmedGrams);
  const over = actual > limit;
  const empty = actual === limit;
  const near = Math.round(actual * 1000) * 5 >= Math.round(limit * 1000) * 4;
  return <>
    <p>Расход: {displayGrams(actual)} / {displayGrams(limit)} г</p>
    {limit > 0 && <p className={`pill ${over ? 'pollen-over' : near ? 'warn' : 'accent'}`} role="status">
      {over ? 'Резерв превышен' : empty ? 'Резерв исчерпан' : near ? 'Израсходовано не менее 80%' : 'Резерв расходуется'}
    </p>}
  </>;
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
  const [reason, setReason] = useState('');
  const [grams, setGrams] = useState('');
  const amountInput = useRef(null);
  const roles = actor.roles ?? (actor.role ? [actor.role] : []);
  const canManage = roles.includes('POLLEN_GUARDIAN');

  const applySnapshot = useCallback((snapshot) => {
    setPlan(snapshot.plan);
    setResources(snapshot.resources);
    setCapacity(snapshot.capacity);
    setUsage(snapshot.usage);
    setDemand(previous => previous?.revision === snapshot.resources?.materialRevision ? previous : null);
    setPendingId(snapshot.resources?.unresolvedOperationId ?? null);
    setConfirmed('');
    setComment('');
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
          setReason(amendmentIntent.payload.reason);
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
    const intent = preparePollenRequest(actor, id, parseGrams(amount));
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
    const estimate = result.estimate?.grams;
    if (estimate == null || !validGrams(String(estimate))) {
      throw new Error('Сервер не вернул объём потребности. Повторите расчёт или введите объём вручную.');
    }
    setDemand({ revision: payload.materialRevision, grams: estimate });
    if (!readPollenIntent(actor, id, 'request') && !amendmentRetry) {
      setAmount(String(estimate).replace('.', ','));
      amountInput.current?.focus();
    }
    completePollenIntent(actor, id, kind);
  }

  function newAmendment() {
    return amend(preparePollenIntent(actor, id, 'amend', {
      reservationId: resources.latest.id, requestedAmount: parseGrams(amount), reason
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
    setNotice('Резерв отклонён.');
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
    const intent = preparePollenIntent(actor, id, 'consume', { grams: parseGrams(grams) });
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
  const mutable = !['COMPLETED', 'ARCHIVED'].includes(plan?.status);
  const pending = latest?.status === 'PENDING';
  const canAdjust = ['PENDING', 'CONFIRMED'].includes(latest?.status);
  const blocked = unresolved ? 'Сначала выполните сверку.' : !mutable ? 'Сезон завершён. Изменения резерва недоступны.' : '';
  const consumptionBlock = unresolved ? 'Сначала выполните сверку.' : plan?.status !== 'ACTIVE'
    ? 'Расход можно записать после запуска сезона.' : !funded ? 'Сначала подтвердите действующий резерв.' : '';
  const globals = errors.filter(error => !Object.keys(error.errors ?? {}).length || Object.keys(error.errors).some(key => !fieldNames.includes(key)));
  const change = (field, setter) => value => {
    setter(value);
    setErrors(previous => previous.filter(error => !error.errors?.[field]));
  };
  const amountError = fieldError(errors, 'requestedAmount') || (amount && !validGrams(amount) ? gramsError : '');
  const confirmedError = fieldError(errors, 'confirmedAmount') || (confirmed && !validGrams(confirmed) ? gramsError : '');
  const usageError = fieldError(errors, 'grams') || (grams && !validGrams(grams) ? gramsError : '');

  return <AppShell title="Пыльца" plan={plan}>
    <div className="pollen-page stack">
      <div className="button-row">
        <button disabled={busy} onClick={() => run(refresh)}>Обновить</button>
        {busy && <span role="status">Загрузка…</span>}
      </div>
      {notice && <p role="status">{notice}</p>}
      {globals.map((error, index) => <p role="alert" key={index}>{errorText(error)}</p>)}
      {plan && <>
        {pendingId && <section className="card stack"><h2>Операция ожидает сверки</h2>
          {operation?.id === pendingId && <p>{operationNames[operation.kind]}: {operationStates[operation.state] ?? 'состояние неизвестно'}</p>}
          <div className="button-row">
            <button disabled={busy} onClick={() => run(inspectOperation)}>Проверить операцию</button>
            {canManage && <button disabled={busy || operation?.id !== pendingId || operation?.kind === 'CONSUME'} onClick={() => run(reconcileReservation)}>Сверить резерв</button>}
          </div>
        </section>}
        {canManage && resources && <div className="pollen-work">
          <section className="card stack"><h2>Расчёт и запрос</h2>
            <div className="button-row">
              <button disabled={busy || resources.materialRevision < 1} onClick={() => run(calculateDemand)}>Рассчитать потребность</button>
              {demand && <p role="status">Расчёт: {displayGrams(demand.grams)} г</p>}
            </div>
            {resources.materialRevision < 1 && <p>Данные плана не готовы для расчёта. Обновите раздел или введите объём вручную.</p>}
            <PollenField field="requestedAmount" label="Запрос, г" value={amount} onChange={change('requestedAmount', setAmount)} error={amountError} decimal inputRef={amountInput} />
            <div className="button-row">
              <button className="primary" disabled={busy || !validGrams(amount) || !!blocked} onClick={() => run(requestReservation)}>Запросить резерв</button>
            </div>
            <p>{blocked || (!amount ? 'Рассчитайте потребность или введите объём вручную.' : 'Запрос не подтверждает резерв.')}</p>
            {canAdjust && <>
              <PollenField field="reason" label="Причина изменения" value={reason} onChange={change('reason', setReason)} error={fieldError(errors, 'reason')} />
              <button disabled={busy || !validGrams(amount) || !reason.trim() || !!blocked || !!amendmentRetry} onClick={() => run(newAmendment)}>Изменить объём</button>
              {(!amount || !reason.trim()) && <p>Для изменения укажите новый объём в поле «Запрос, г» и причину.</p>}
            </>}
            {amendmentRetry && <button disabled={busy || unresolved} onClick={() => run(() => amend(amendmentRetry))}>Повторить исходное изменение объёма</button>}
          </section>
          {pending && <section className="card stack"><h2>Решение по заявке</h2>
            <p>Запрошено {displayGrams(latest.requestedAmount)} г. Решение принимает Хранитель пыльцы.</p>
            <PollenField field="confirmedAmount" label="К подтверждению, г" value={confirmed} onChange={change('confirmedAmount', setConfirmed)} error={confirmedError} decimal />
            <PollenField field="comment" label="Комментарий к решению" value={comment} onChange={change('comment', setComment)}
              error={fieldError(errors, 'comment')} hint={!comment.trim() ? 'Укажите причину отказа.' : undefined} />
            <div className="button-row">
              <button disabled={busy || !validGrams(confirmed) || !!blocked} onClick={() => run(async () => {
                await pollenApi.confirm(latest.id, { confirmedAmount: parseGrams(confirmed), comment });
                await refresh();
              })}>Подтвердить резерв</button>
              <button disabled={busy || !comment.trim() || !!blocked} onClick={() => run(async () => {
                await showRejection(await pollenApi.reject(latest.id, { comment }), latest.id);
              })}>Отклонить резерв</button>
            </div>
            {(blocked || !confirmed) && <p>{blocked || 'Для подтверждения укажите объём.'}</p>}
          </section>}
        </div>}
        <section className="card stack"><h2>Пыльца и резерв</h2>
          <div className="button-row">
            <span>{capacity ? `В Древе доступно: ${displayGrams(capacity.availableGrams)} г` : 'Запас Древа недоступен'}</span>
            <span>{!resources ? 'Состояние резерва недоступно' : latest ? statusLabel(latest.status) : 'Заявка отсутствует'}</span>
            {latest && <span>Запрошено: {displayGrams(latest.requestedAmount)} г</span>}
            {resources && <strong>{funded ? `Обеспечение: ${displayGrams(authoritative.confirmedAmount)} г` : 'Подтверждённого резерва нет'}</strong>}
          </div>
        </section>
        <section className="card stack"><h2>Фактический расход</h2>
          <UsageStatus usage={usage} />
          {canManage && <>
            <PollenField field="grams" label="Расход, г" value={grams} onChange={change('grams', setGrams)} error={usageError} decimal />
            <button disabled={busy || !validGrams(grams) || !!consumptionBlock} onClick={() => run(consume, 'consume')}>Записать расход</button>
            {(consumptionBlock || !grams) && <p>{consumptionBlock || 'Укажите объём расхода.'}</p>}
            {consumptionPendingId && <><p>Расход ожидает сверки</p>
              <button disabled={busy} onClick={() => run(reconcileConsumption, 'consume')}>Сверить расход</button>
            </>}
          </>}
        </section>
      </>}
    </div>
  </AppShell>;
}
