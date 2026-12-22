import { useId, useLayoutEffect, useRef } from 'react';
import { PAGE_SIZE } from './operationsApi.js';

const fieldNames = {
  cause: 'Причина', consequences: 'Последствия', description: 'Описание коррекции',
  owner: 'Ответственный', deadline: 'Срок', reason: 'Основание', progress: 'Новый статус',
  type: 'Тип', severity: 'Тяжесть', incidentId: 'Инцидент', actionId: 'Коррекция',
  territory: 'Территория', source: 'Источник', sourceVersion: 'Версия источника',
  metric: 'Метрика', unit: 'Единица измерения', value: 'Значение', observedAt: 'Время наблюдения',
  observations: 'Файл наблюдений'
};

export function OperationError({ error }) {
  if (!error) return null;
  const fields = Object.keys(error.errors ?? {});
  const message = error.status === 401 ? 'Сессия истекла. Войдите снова.'
    : error.status === 403 ? 'Нет прав для этой операции.'
      : error.status === 404 ? 'Данные сезона недоступны. Откройте сезон из списка.'
        : error.status === 503 ? 'Сервис временно недоступен. Повторите запрос позже.'
          : error.status === 409 && error.code === 'ASSIGNEE_ACCOUNT_DISABLED' ? 'Учётная запись ответственного отключена. Укажите другого ответственного.'
            : error.status === 409 ? 'Данные изменились. Обновите записи и попробуйте снова.'
              : error.status === 400 || error.status === 422 ? 'Проверьте введённые данные.'
                : error.status ? 'Не удалось выполнить запрос. Попробуйте снова.' : error.message ?? 'Не удалось получить данные.';
  return <div className="ops-feedback ops-error" role="alert"><p>{message}</p>
    {fields.length > 0 && <ul>{fields.map(field => <li key={field}>{fieldNames[field] ?? 'Запись'}: проверьте поле.</li>)}</ul>}
  </div>;
}

export function Pagination({ offset, hasMore, loading, onChange, suffix = '' }) {
  if (offset === 0 && !hasMore) return null;
  return <nav className="ops-pagination" aria-label={`Страницы${suffix}`}>
    <button type="button" aria-label={`Предыдущая страница${suffix}`} disabled={loading || offset === 0}
      onClick={() => onChange(Math.max(0, offset - PAGE_SIZE))}>Назад</button>
    <span>Страница {Math.floor(offset / PAGE_SIZE) + 1}</span>
    <button type="button" aria-label={`Следующая страница${suffix}`} disabled={loading || !hasMore || offset >= 100_000}
      onClick={() => onChange(offset + PAGE_SIZE)}>Далее</button>
  </nav>;
}

export function CommandFeedback({ command, subject }) {
  return <>
    <OperationError error={command.error} />
    {command.message && <p className="ops-feedback" role="status">{command.message}</p>}
    {command.pending && <aside className="ops-feedback">
      <p>Не удалось подтвердить сохранение{subject ? `: ${subject}` : ''}. Повтор отправит тот же запрос без изменений.</p>
      <button type="button" disabled={command.busy} onClick={command.retry}>Повторить незавершённый запрос</button>
    </aside>}
  </>;
}

export function OperationEditor({ title, onClose, children }) {
  const id = useId();
  const panel = useRef(null);
  useLayoutEffect(() => {
    const first = panel.current.querySelector('form [data-initial-focus]:not(:disabled), form input:not(:disabled), form textarea:not(:disabled), form select:not(:disabled)');
    (first ?? panel.current).focus();
  }, []);
  return <section className="ops-editor" ref={panel} tabIndex={-1} aria-labelledby={id}
    onKeyDown={event => { if (event.key === 'Escape' && !event.defaultPrevented) { event.preventDefault(); onClose(); } }}>
    <header className="ops-section-head"><h2 id={id}>{title}</h2><button type="button" onClick={onClose}>Закрыть редактор</button></header>
    {children}
  </section>;
}

export function TextField({ label, value, onChange, type = 'text', required = true, ...props }) {
  const id = useId();
  return <div className="ops-field">
    <label htmlFor={id}>{label}</label>
    <input id={id} type={type} required={required} value={value}
      onChange={event => { event.target.setCustomValidity(''); onChange(event.target.value); }}
      onInvalid={event => event.target.setCustomValidity(event.target.validity.valueMissing || event.target.validity.patternMismatch
        ? `Заполните поле «${label}».` : '')} {...props} />
  </div>;
}

export function SelectField({ label, value, onChange, children, ...props }) {
  const id = useId();
  return <div className="ops-field"><label htmlFor={id}>{label}</label>
    <select id={id} value={value} onChange={event => onChange(event.target.value)} {...props}>{children}</select>
  </div>;
}
