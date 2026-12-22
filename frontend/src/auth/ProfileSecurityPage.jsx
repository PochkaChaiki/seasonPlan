import { useState } from 'react';
import AppShell from '../components/AppShell.jsx';
import { useAuth } from './AuthContext.js';
import AccountField from './AccountField.jsx';
import NewPasswordFields from './NewPasswordFields.jsx';
import { usernameError } from './accountValidation.js';
import { validateNewPassword, validatePasswordConfirmation } from './passwordPolicy.js';

export default function ProfileSecurityPage() {
  const { user, changeOwnCredentials } = useAuth();
  const [username, setUsername] = useState(user.username);
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [errors, setErrors] = useState({});
  const [globalError, setGlobalError] = useState('');
  const [busy, setBusy] = useState(false);
  const submit = async (event) => {
    event.preventDefault();
    if (busy) return;
    setGlobalError('');
    const validationErrors = {
      currentPassword: currentPassword ? '' : 'Введите текущий пароль.',
      username: usernameError(username),
      newPassword: validateNewPassword(newPassword),
      confirmation: validatePasswordConfirmation(newPassword, confirmation)
    };
    setErrors(validationErrors);
    if (Object.values(validationErrors).some(Boolean)) return;
    setBusy(true);
    try {
      await changeOwnCredentials({ currentPassword, username: username.trim(), newPassword });
    } catch (reason) {
      setCurrentPassword(''); setNewPassword(''); setConfirmation('');
      if (reason.code === 'INVALID_CURRENT_PASSWORD') setErrors({ currentPassword: 'Неверный текущий пароль. Проверьте и введите его снова.' });
      else if (reason.code === 'USERNAME_CONFLICT') setErrors({ username: 'Это имя занято. Введите другое имя пользователя.' });
      else setGlobalError(reason.status === 403 ? 'У вас нет прав на эту операцию.' : 'Не удалось изменить учётные данные. Проверьте поля и повторите попытку.');
    } finally { setBusy(false); }
  };
  return <AppShell title="Профиль и безопасность" subtitle="После сохранения войдите снова с новыми данными.">
    <section className="card account-form">
      <form className="stack" onSubmit={submit} noValidate>
        <AccountField label="Текущий пароль" type="password" autoComplete="current-password" required value={currentPassword}
          onChange={event => setCurrentPassword(event.target.value)} error={errors.currentPassword} />
        <AccountField label="Имя пользователя" autoComplete="username" required value={username}
          onChange={event => setUsername(event.target.value)} error={errors.username} />
        <NewPasswordFields password={newPassword} confirmation={confirmation} onPassword={setNewPassword}
          onConfirmation={setConfirmation} passwordError={errors.newPassword} confirmationError={errors.confirmation} />
        {globalError && <p role="alert" className="field-errors">{globalError}</p>}
        <button className="primary" type="submit" disabled={busy}>{busy ? 'Сохранение…' : 'Сохранить учетные данные'}</button>
      </form>
    </section>
  </AppShell>;
}
