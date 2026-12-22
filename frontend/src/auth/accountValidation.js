export function usernameError(username) {
  const trimmed = username.trim();
  if (!trimmed) return 'Введите имя пользователя.';
  return /^[a-z0-9][a-z0-9._-]{0,99}$/i.test(trimmed) ? '' :
    'Используйте до 100 латинских букв, цифр, точек, дефисов или знаков подчёркивания. Начните с буквы или цифры.';
}
