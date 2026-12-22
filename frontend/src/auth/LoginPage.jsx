import { useState } from 'react';
import AccountField from './AccountField.jsx';
import { useAuth } from './AuthContext.js';

export default function LoginPage({ notice }) {
  const { login } = useAuth();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [pending, setPending] = useState(false);
  const submit = async (event) => {
    event.preventDefault();
    if (pending) return;
    setPending(true);
    setError('');
    try {
      await login(username, password);
    } catch (reason) {
      setError(reason.message);
    } finally {
      setPending(false);
    }
  };
  return <main className="page-shell">
    <section className="card account-form">
      <h1>Вход в систему</h1>
      {notice && <p role="status" className="note">{notice}</p>}
      <form className="stack" onSubmit={submit}>
        <AccountField label="Имя пользователя" value={username} onChange={event => setUsername(event.target.value)} autoComplete="username" required />
        <AccountField label="Пароль" type="password" value={password} onChange={event => setPassword(event.target.value)}
          autoComplete="current-password" required error={error} />
        <button className="primary" type="submit" disabled={pending}>{pending ? 'Вход…' : 'Войти'}</button>
      </form>
    </section>
  </main>;
}
