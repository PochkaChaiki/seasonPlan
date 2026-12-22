import { useId } from 'react';

export default function AccountField({ label, error, ...input }) {
  const id = useId();
  return <div className="field">
    <label htmlFor={id}>{label}</label>
    <input {...input} id={id} aria-invalid={Boolean(error)} aria-describedby={error ? `${id}-error` : undefined} />
    {error && <p id={`${id}-error`} role="alert" className="account-field-error">{error}</p>}
  </div>;
}
