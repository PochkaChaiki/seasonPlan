export const PASSWORD_HELP = 'От 12 символов. До 72 латинских букв без акцентов или 36 русских. Для смеси предел зависит от символов.';

export function validateNewPassword(password) {
  if (!password) return 'Введите новый пароль.';
  if (password.length < 12) return 'Введите не менее 12 символов.';
  return new TextEncoder().encode(password).length > 72 ? 'Пароль слишком длинный. Сократите его.' : '';
}

export function validatePasswordConfirmation(password, confirmation) {
  if (!confirmation) return 'Введите новый пароль ещё раз.';
  return confirmation === password ? '' : 'Пароли не совпадают. Введите одинаковые пароли.';
}
