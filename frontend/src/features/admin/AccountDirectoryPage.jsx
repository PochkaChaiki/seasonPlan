import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { apiRequest } from '../../api/lifecycleApi.js';
import AppShell from '../../components/AppShell.jsx';
import { roleNames } from '../seasonDirectory/seasonNavigation.js';
import './accountDirectory.css';

const PAGE_SIZE = 50;
const MAX_OFFSET = 100000;

const unavailable = status => [404, 405, 503].includes(status);

function deactivationError({ status, code }) {
  switch (code) {
    case 'ACCOUNT_PROTECTED': return 'Нельзя отключить свою учётную запись или запись системного администратора.';
    case 'ACCOUNT_HAS_UNRESOLVED_ASSIGNMENTS': return 'Переназначьте незавершённые задачи этого пользователя, затем повторите отключение.';
    case 'ACCOUNT_HAS_UNRESOLVED_CORRECTIONS': return 'Завершите или отмените открытые коррекции этого пользователя, затем повторите отключение.';
    case 'ACCOUNT_HAS_UNRESOLVED_PLANS': return 'Завершите согласование планов, созданных этим пользователем, затем повторите отключение.';
    case 'ACCOUNT_NOT_FOUND': return 'Учётная запись не найдена. Обновите список.';
    case 'CSRF_INVALID': return 'Не удалось подтвердить сеанс. Перезагрузите страницу и повторите отключение.';
    default:
      if (status === 409) return 'Учётная запись не отключена. Проверьте незавершённую работу пользователя, затем обновите список и повторите отключение.';
      if (status === 403) return 'У вас нет прав на отключение учётных записей.';
      if (unavailable(status)) return 'Отключение недоступно. Обратитесь к администратору сервиса и обновите список перед повтором.';
      return 'Не удалось отключить учётную запись. Обновите список и проверьте её состояние перед повторной попыткой.';
  }
}

function AccountRow({ account, actorId, selection, select, busy, onDeactivate, error }) {
  const opener = useRef(null);
  const cancel = useRef(null);
  const selected = selection === account.id;
  const protectedReason = account.id === actorId ? 'Свою учётную запись нельзя отключить.' :
    account.administrator ? 'Системного администратора нельзя отключить.' : '';
  const roles = account.roles.map(role => roleNames[role]).filter(Boolean).join(', ');

  useEffect(() => { if (selected) cancel.current?.focus(); }, [selected]);

  function close() {
    select(null);
    opener.current?.focus();
  }

  return <li className="account-row">
    <div>
      <h2>{account.displayName}</h2>
      <p>{account.username}</p>
      {(account.administrator || roles) && <p>{[account.administrator ? 'Системный администратор' : '', roles].filter(Boolean).join(' · ')}</p>}
    </div>
    <div className="account-row-state">
      <strong className={`pill ${account.enabled ? 'accent' : ''}`}>{account.enabled ? 'Активна' : 'Отключена'}</strong>
      {protectedReason && <p>{protectedReason}</p>}
      {account.enabled && !protectedReason && <button type="button" ref={opener} aria-expanded={selected}
        aria-label={`Отключить учётную запись: ${account.displayName}`} disabled={busy}
        onClick={() => selected ? close() : select(account.id)}>Отключить учётную запись</button>}
    </div>
    {selected && <div className="account-confirmation">
      <p>Отключить учётную запись «{account.displayName}» ({account.username})? Пользователь не сможет войти в систему. История сохранится.</p>
      <div className="button-row">
        <button type="button" ref={cancel} onClick={close} disabled={busy}>Отмена</button>
        <button type="button" onClick={() => onDeactivate(account)} disabled={busy}>{busy ? 'Отключение…' : 'Подтвердить отключение'}</button>
      </div>
      {error && <p className="account-field-error" role="alert">{error}</p>}
    </div>}
  </li>;
}

export default function AccountDirectoryPage({ actor }) {
  const [offset, setOffset] = useState(0);
  const [refresh, setRefresh] = useState(0);
  const [result, setResult] = useState(null);
  const [selection, setSelection] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');
  const status = useRef(null);
  const current = result?.offset === offset && result.refresh === refresh ? result : null;

  useEffect(() => {
    let active = true;
    apiRequest(`/admin/users?limit=${PAGE_SIZE}&offset=${offset}`).then(
      data => {
        if (!active) return;
        if (!Array.isArray(data.items) || typeof data.hasMore !== 'boolean') setResult({ offset, refresh, failed: true });
        else setResult({ offset, refresh, data });
      },
      reason => { if (active) setResult({ offset, refresh, failed: true, reason }); }
    );
    return () => { active = false; };
  }, [offset, refresh]);

  useEffect(() => { if (success) status.current?.focus(); }, [success]);

  function select(id) {
    setError('');
    setSelection(id);
  }

  function changePage(nextOffset) {
    select(null);
    setSuccess('');
    setOffset(nextOffset);
  }

  function reload() {
    select(null);
    setRefresh(currentRefresh => currentRefresh + 1);
  }

  async function deactivate(account) {
    if (busy || selection !== account.id || !account.enabled || account.administrator || account.id === actor.id) return;
    setBusy(true);
    setError('');
    setSuccess('');
    try {
      await apiRequest(`/admin/users/${encodeURIComponent(account.id)}/deactivate`, { method: 'POST', body: { confirmed: true } });
      reload();
      setSuccess(`Учётная запись «${account.displayName}» отключена. История сохранена.`);
    } catch (reason) { setError(deactivationError(reason)); }
    finally { setBusy(false); }
  }

  return <AppShell title="Учётные записи" actions={<Link className="primary" to="/admin/users/new">Создать пользователя</Link>}>
    <section className="card stack" aria-label="Список учётных записей">
      <div className="button-row account-paging" role="group" aria-label="Страницы списка">
        <button type="button" disabled={busy || offset === 0 || !current} onClick={() => changePage(offset - PAGE_SIZE)}>Предыдущая страница</button>
        <span>Страница {offset / PAGE_SIZE + 1}</span>
        <button type="button" disabled={busy || !current?.data?.hasMore || offset >= MAX_OFFSET}
          onClick={() => changePage(offset + PAGE_SIZE)}>Следующая страница</button>
        <button type="button" disabled={busy || !current} onClick={reload}>Обновить список</button>
      </div>
      {success && <p className="note" role="status" tabIndex={-1} ref={status}>{success}</p>}
      {!current && <p role="status">Загрузка учётных записей…</p>}
      {current?.failed && <p role="alert" className="account-field-error">{current.reason?.status === 403 ?
        'У вас нет прав на эту операцию.' : unavailable(current.reason?.status)
          ? 'Список учётных записей недоступен. Обновите список или откройте «Создать пользователя».'
          : 'Не удалось загрузить учётные записи. Обновите список.'}</p>}
      {current?.data?.items.length === 0 && <p>Учётные записи не найдены.</p>}
      {current?.data?.items.length > 0 && <ul className="account-list">{current.data.items.map(account =>
        <AccountRow key={account.id} account={account} actorId={actor.id} selection={selection} select={select}
          busy={busy} onDeactivate={deactivate} error={error} />
      )}</ul>}
    </section>
  </AppShell>;
}
