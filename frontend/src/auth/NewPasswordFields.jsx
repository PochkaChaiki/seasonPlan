import { useId } from 'react';
import { PASSWORD_HELP } from './passwordPolicy.js';

export default function NewPasswordFields({ password, confirmation, onPassword, onConfirmation, passwordError, confirmationError }) {
  const id = useId();
  return <>
    <div className="field">
      <label htmlFor={`${id}-password`}>Новый пароль</label>
      <input id={`${id}-password`} type="password" autoComplete="new-password" required value={password}
        onChange={event => onPassword(event.target.value)} aria-invalid={Boolean(passwordError)}
        aria-describedby={`${id}-help${passwordError ? ` ${id}-password-error` : ''}`} />
      <small id={`${id}-help`}>{PASSWORD_HELP}</small>
      {passwordError && <p id={`${id}-password-error`} role="alert" className="account-field-error">{passwordError}</p>}
    </div>
    <div className="field">
      <label htmlFor={`${id}-confirmation`}>Введите новый пароль ещё раз</label>
      <input id={`${id}-confirmation`} type="password" autoComplete="new-password" required value={confirmation}
        onChange={event => onConfirmation(event.target.value)} aria-invalid={Boolean(confirmationError)}
        aria-describedby={confirmationError ? `${id}-confirmation-error` : undefined} />
      {confirmationError && <p id={`${id}-confirmation-error`} role="alert" className="account-field-error">{confirmationError}</p>}
    </div>
  </>;
}
