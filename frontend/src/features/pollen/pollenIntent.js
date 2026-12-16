function storageKey(actor, planId, kind) {
  return JSON.stringify(['seasonPlan.pollen', actor.id ?? actor.username, planId, kind]);
}

export function readPollenIntent(actor, planId, kind) {
  const value = JSON.parse(sessionStorage.getItem(storageKey(actor, planId, kind)) ?? 'null');
  if (value && (!value.operationId || !value.payload)) throw new Error('Сохраненная операция пыльцы повреждена');
  return value;
}

export function preparePollenIntent(actor, planId, kind, payload) {
  const existing = readPollenIntent(actor, planId, kind);
  if (existing) {
    if (JSON.stringify(existing.payload) !== JSON.stringify(payload)) {
      throw new Error('Предыдущая операция не завершена. Повторите исходные данные.');
    }
    return existing;
  }
  const intent = { operationId: crypto.randomUUID(), payload };
  sessionStorage.setItem(storageKey(actor, planId, kind), JSON.stringify(intent));
  return intent;
}

// Keep the shared request identity, not a second reservation key, for later reconciliation.
export function rememberPollenRequest(actor, planId, intent) {
  const previous = readPollenIntent(actor, planId, 'request');
  sessionStorage.setItem(storageKey(actor, planId, 'request'), JSON.stringify({
    ...(previous?.operationId === intent.requestId ? previous : {}),
    operationId: intent.requestId, payload: { requestedAmount: intent.requestedAmount }
  }));
}

export function pendingPollenIntent(actor, planId, kind, pendingOperationId) {
  const intent = readPollenIntent(actor, planId, kind);
  if (intent) sessionStorage.setItem(storageKey(actor, planId, kind), JSON.stringify({ ...intent, pendingOperationId }));
}

export function completePollenIntent(actor, planId, kind) {
  sessionStorage.removeItem(storageKey(actor, planId, kind));
}
