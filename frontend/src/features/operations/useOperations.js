import { useCallback, useEffect, useState } from 'react';
import { finishIntent, prepareIntent, readIntent } from './operationsApi.js';

export const isReadDenied = error => [401, 403, 404].includes(error?.status);

export function useOperationRead(loader, enabled = true, refreshMs = null) {
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ data: null, error: null, denial: null, loader: null, revision: -1 });
  const refresh = useCallback(() => setRevision(value => value + 1), []);
  useEffect(() => {
    if (!enabled) return;
    let active = true;
    Promise.resolve().then(loader).then(
      data => active && setState({ data, error: null, denial: null, loader, revision }),
      error => active && setState(current => ({ error, loader, revision,
        denial: isReadDenied(error) ? error : current.denial,
        data: isReadDenied(error) || current.loader !== loader ? null : current.data }))
    );
    return () => { active = false; };
  }, [loader, enabled, revision]);
  useEffect(() => {
    if (!enabled || !refreshMs) return;
    const timer = setInterval(refresh, refreshMs);
    return () => clearInterval(timer);
  }, [enabled, refreshMs, refresh]);
  const loading = state.loader !== loader || state.revision !== revision;
  return { data: state.loader === loader ? state.data : null, error: loading ? null : state.error,
    denial: state.denial, loading, refresh };
}

export function useOperationCommand(actor, id, channel, send, refresh) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [message, setMessage] = useState('');
  // Read on each render so a remount can offer the exact original request, not form defaults.
  let pending = null;
  let storageError = null;
  try { pending = readIntent(actor, id, channel); } catch (failure) { storageError = failure; }
  async function run(payload, subject) {
    setBusy(true); setError(null); setMessage('');
    try {
      const body = prepareIntent(actor, id, channel, payload, subject);
      await send(body);
      finishIntent(actor, id, channel);
      setMessage('Запрос сохранён.');
      refresh();
    } catch (failure) {
      // Validation/authorization failures are definitive. Network/5xx outcomes remain retryable.
      if ([400, 403, 404, 409, 422].includes(failure.status)) finishIntent(actor, id, channel);
      setError(failure);
    } finally { setBusy(false); }
  }
  return { run, retry: () => run(pending.payload), pending, busy, error: error ?? storageError, message };
}
