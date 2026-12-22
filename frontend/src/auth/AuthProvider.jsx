import { useEffect, useMemo, useState } from 'react';
import { apiRequest, clearApiSession, setCsrfToken, subscribeToSessionExpiry } from '../api/lifecycleApi.js';
import { AuthContext } from './AuthContext.js';

const base = import.meta.env.VITE_API_BASE_URL ?? '/api';

async function csrf() {
  const response = await fetch(`${base}/auth/csrf`, { credentials: 'include' });
  if (!response.ok) throw new Error('Не удалось получить защитный токен сеанса.');
  const token = await response.json();
  if (!token?.token || !token.headerName) throw new Error('Сервер не вернул защитный токен сеанса.');
  return token;
}

function clearLegacySnapshot() {
  // Scoped pending operations must survive reauthentication.
  try { sessionStorage.removeItem('seasonPlan.workflow'); } catch { /* Storage may be disabled. */ }
}

function signedOut(reauthenticationNotice = '') {
  clearLegacySnapshot();
  return { loading: false, user: null, reauthenticationNotice };
}

export function AuthProvider({ children }) {
  const [state, setState] = useState({ loading: true, user: null, reauthenticationNotice: '' });
  useEffect(() => {
    let active = true;
    clearApiSession();
    clearLegacySnapshot();
    const unsubscribe = subscribeToSessionExpiry(notice => setState(signedOut(notice)));
    async function restore() {
      try {
        const token = await csrf();
        const response = await fetch(`${base}/auth/me`, { credentials: 'include' });
        const user = response.ok ? await response.json() : null;
        if (!active) return;
        if (user) setCsrfToken(token.token, token.headerName);
        setState({ loading: false, user, reauthenticationNotice: '' });
      } catch { if (active) setState(signedOut()); }
    }
    void restore();
    return () => { active = false; unsubscribe(); clearApiSession(); };
  }, []);
  const value = useMemo(() => ({ ...state,
    login: async (username, password) => {
      const token = await csrf();
      const response = await fetch(`${base}/auth/login`, { method: 'POST', credentials: 'include',
        headers: { 
          'Content-Type': 'application/x-www-form-urlencoded', 
          [token.headerName]: token.token 
        },
        body: new URLSearchParams({ username, password }) });
      const data = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(response.status === 401 ? 'Неверное имя пользователя или пароль.' :
          'Не удалось войти в систему. Повторите попытку.');
      }
      clearApiSession();
      const refreshed = await csrf();
      setCsrfToken(refreshed.token, refreshed.headerName);
      setState({ loading: false, user: data, reauthenticationNotice: '' });
    },
    logout: async () => {
      const token = await csrf();
      const response = await fetch(`${base}/auth/logout`, {
        method: 'POST', credentials: 'include', headers: { [token.headerName]: token.token }
      });
      if (response.status !== 204 && response.status !== 401) throw new Error('Сеанс не завершён.');
      clearApiSession();
      setState(signedOut());
    },
    createUser: (payload) => apiRequest('/admin/users', { method: 'POST', body: payload }),
    changeOwnCredentials: async (payload) => {
      await apiRequest('/auth/me/credentials', { method: 'PUT', body: payload });
      clearApiSession();
      setState(signedOut('Учетные данные изменены. Войдите снова с новыми данными.'));
    }
  }), [state]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
