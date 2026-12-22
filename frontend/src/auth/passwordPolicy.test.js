import { describe, expect, it } from 'vitest';
import { validateNewPassword, validatePasswordConfirmation } from './passwordPolicy.js';

describe('new password validation', () => {
  it.each(['a'.repeat(12), 'a'.repeat(72), 'я'.repeat(36), 'я'.repeat(30) + 'a'.repeat(12)])(
    'accepts a password at a supported length', password => expect(validateNewPassword(password)).toBe('')
  );
  it.each(['a'.repeat(73), 'я'.repeat(37), 'я'.repeat(30) + 'a'.repeat(13)])(
    'explains when a password is too long', password => expect(validateNewPassword(password)).toBe('Пароль слишком длинный. Сократите его.')
  );
  it('does not normalize, trim or change case for confirmation', () => {
    expect(validatePasswordConfirmation('Пароль Secret ', 'Пароль Secret ')).toBe('');
    expect(validatePasswordConfirmation('Пароль Secret ', 'Пароль Secret')).toMatch(/не совпадают/);
    expect(validatePasswordConfirmation('Пароль Secret ', 'Пароль secret ')).toMatch(/не совпадают/);
    expect(validatePasswordConfirmation('пароль é', 'пароль e\u0301')).toMatch(/не совпадают/);
  });
});
