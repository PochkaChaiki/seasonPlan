import { PAGE_SIZE } from './operationsApi.js';

export function OperationError({ error }) {
  if (!error) return null;
  const policyMessage = {
    METRIC_POLICY_UNAVAILABLE: 'Политика оценки метрик недоступна. Данные не подменены. Повторите исходный запрос после восстановления политики.',
    RESPONSE_POLICY_UNAVAILABLE: 'Политика обработки инцидентов недоступна. Повторите исходный запрос после восстановления политики.'
  }[error.code];
  const message = policyMessage ?? (error.status === 503
    ? 'Сервис недоступен (503). Результат запроса не подтверждён. Повторите исходный запрос.'
    : error.status === 403 ? 'Нет прав для этой операции.'
      : error.status === 401 ? 'Сессия истекла. Войдите снова.' : error.message ?? 'Не удалось получить данные.');
  return <div role="alert"><p>{message}</p>{error.code && <p>{error.code}</p>}
    {Object.entries(error.errors ?? {}).map(([field, messages]) => <p key={field}>{field}: {Array.isArray(messages) ? messages.join('; ') : messages}</p>)}
  </div>;
}

export function Pagination({ offset, hasMore, loading, onChange, suffix = '' }) {
  return <nav aria-label={`Страницы${suffix}`}>
    <button type="button" disabled={loading || offset === 0} onClick={() => onChange(Math.max(0, offset - PAGE_SIZE))}>Предыдущая страница{suffix}</button>
    <span> Страница {Math.floor(offset / PAGE_SIZE) + 1} </span>
    <button type="button" disabled={loading || !hasMore || offset >= 100_000} onClick={() => onChange(offset + PAGE_SIZE)}>Следующая страница{suffix}</button>
  </nav>;
}

export function CommandFeedback({ command }) {
  return <>
    <OperationError error={command.error} />
    {command.message && <p role="status">{command.message}</p>}
    {command.pending && <aside>
      <p>Есть незавершённый запрос. Повтор использует исходные данные и тот же ключ.</p>
      <details><summary>Исходный запрос</summary><pre>{JSON.stringify(command.pending.body, null, 2)}</pre></details>
      <button type="button" disabled={command.busy} onClick={command.retry}>Повторить незавершённый запрос</button>
    </aside>}
  </>;
}

export function TextField({ label, value, onChange, type = 'text', required = true, ...props }) {
  return <label>{label}<input type={type} required={required} value={value} onChange={event => onChange(event.target.value)} {...props} /></label>;
}

export function SelectField({ label, value, onChange, children, ...props }) {
  return <label>{label}<select value={value} onChange={event => onChange(event.target.value)} {...props}>{children}</select></label>;
}
