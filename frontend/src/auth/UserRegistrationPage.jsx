import { useState } from 'react';
import { Link } from 'react-router-dom';
import AppShell from '../components/AppShell.jsx';
import { roleNames } from '../features/seasonDirectory/seasonNavigation.js';
import { useAuth } from './AuthContext.js';
import AccountField from './AccountField.jsx';
import NewPasswordFields from './NewPasswordFields.jsx';
import { usernameError } from './accountValidation.js';
import { validateNewPassword, validatePasswordConfirmation } from './passwordPolicy.js';

const emptyForm = { username: '', displayName: '', password: '', roles: [] };

export default function UserRegistrationPage() {
  const { createUser } = useAuth();
  const [form, setForm] = useState(emptyForm);
  const [confirmation, setConfirmation] = useState('');
  const [errors, setErrors] = useState({});
  const [globalError, setGlobalError] = useState('');
  const [success, setSuccess] = useState('');
  const [busy, setBusy] = useState(false);

  const update = (field, value) => setForm((current) => ({ ...current, [field]: value }));
  const toggleRole = (role) => update('roles', form.roles.includes(role) ? form.roles.filter((item) => item !== role) : [...form.roles, role]);
  const submit = async (event) => {
    event.preventDefault();
    if (busy) return;
    setSuccess(''); setGlobalError('');
    const displayName = form.displayName.trim();
    const validationErrors = {
      username: usernameError(form.username),
      displayName: !displayName ? 'Введите отображаемое имя.' : displayName.length > 200 ? 'Сократите имя до 200 символов.' : '',
      password: validateNewPassword(form.password),
      confirmation: validatePasswordConfirmation(form.password, confirmation),
      roles: form.roles.length ? '' : 'Выберите хотя бы одну роль.'
    };
    setErrors(validationErrors);
    if (Object.values(validationErrors).some(Boolean)) return;
    setBusy(true);
    try {
      await createUser({ ...form, username: form.username.trim(), displayName });
      setForm(emptyForm);
      setConfirmation('');
      setSuccess('Пользователь создан. Передайте учетные данные безопасным способом.');
    } catch (reason) {
      setForm((current) => ({ ...current, password: '' }));
      setConfirmation('');
      if (reason.code === 'USERNAME_CONFLICT') setErrors({ username: 'Это имя занято. Введите другое имя пользователя.' });
      else if (reason.errors && Object.keys(reason.errors).length) {
        setErrors(Object.fromEntries(Object.entries(reason.errors).map(([field, messages]) => [field, messages.join(' ')])));
      } else setGlobalError(reason.status === 403 ? 'У вас нет прав на эту операцию.' : 'Не удалось создать пользователя. Проверьте поля и повторите попытку.');
    } finally { setBusy(false); }
  };

  return <AppShell title="Регистрация пользователя" backLink={<Link className="back-link" to="/admin/users">К учётным записям</Link>}>
    <section className="card account-form">
      {success && <p role="status" className="note">{success}</p>}
      <form className="stack" onSubmit={submit} noValidate>
        <AccountField label="Имя пользователя" autoComplete="off" required value={form.username}
          onChange={event => update('username', event.target.value)} error={errors.username} />
        <AccountField label="Отображаемое имя" autoComplete="off" required value={form.displayName}
          onChange={event => update('displayName', event.target.value)} error={errors.displayName} />
        <NewPasswordFields password={form.password} confirmation={confirmation} onPassword={value => update('password', value)}
          onConfirmation={setConfirmation} passwordError={errors.password} confirmationError={errors.confirmation} />
        <fieldset className="role-checkboxes" aria-describedby={errors.roles ? 'registration-roles-error' : undefined}>
          <legend>Роли</legend>
          {Object.entries(roleNames).map(([role, label]) => <label key={role}>
            <input type="checkbox" checked={form.roles.includes(role)} onChange={() => toggleRole(role)} />{label}
          </label>)}
          {errors.roles && <p id="registration-roles-error" role="alert" className="account-field-error">{errors.roles}</p>}
        </fieldset>
        {globalError && <p role="alert" className="field-errors">{globalError}</p>}
        <button className="primary" type="submit" disabled={busy}>{busy ? 'Создание…' : 'Создать пользователя'}</button>
      </form>
    </section>
  </AppShell>;
}
