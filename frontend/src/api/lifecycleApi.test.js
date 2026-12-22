import { afterEach, describe, expect, it, vi } from 'vitest';
import { apiRequest, setCsrfToken } from './lifecycleApi.js';

afterEach(() => { vi.restoreAllMocks(); setCsrfToken(null); });

describe('lifecycle transport', () => {
  it('preserves the operation identifier and field errors when a pollen command is uncertain', async () => {
    setCsrfToken('session-token', 'X-CSRF-TOKEN');
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json({
      code: 'POLLEN_OPERATION_PENDING', operationId: 'server-operation',
      errors: { pollenReservation: ['Требуется сверка.'] }
    }, { status: 409 }));
    await expect(apiRequest('/pollen-operations/request', { method: 'POST' })).rejects.toMatchObject({
      code: 'POLLEN_OPERATION_PENDING', status: 409, operationId: 'server-operation',
      errors: { pollenReservation: ['Требуется сверка.'] }
    });
    expect(fetch).toHaveBeenCalledWith('/api/pollen-operations/request', expect.objectContaining({
      credentials: 'include', headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'session-token' })
    }));
  });

  it('does not interpret the HTML shell as a successful JSON API response', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<!doctype html>', {
      headers: { 'Content-Type': 'text/html' }
    }));
    await expect(apiRequest('/season-plans/search')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' });
  });
});

describe('protected response handling', () => {
  it('notifies on raw downloads before reading the response body and sends no mutation or retry', async () => {
    const { protectedFetch, subscribeToSessionExpiry } = await import('./lifecycleApi.js');
    const listener = vi.fn();
    const unsubscribe = subscribeToSessionExpiry(listener);
    try {
      const response = new Response(null, { status: 401 });
      const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response);
      await expect(protectedFetch('/report/export', { headers: { Accept: 'application/pdf' } })).resolves.toBe(response);
      expect(listener).toHaveBeenCalledOnce();
      expect(response.bodyUsed).toBe(false);
      expect(fetch).toHaveBeenCalledExactlyOnceWith('/api/report/export', { credentials: 'include', headers: { Accept: 'application/pdf' } });
    } finally { unsubscribe(); }
  });

  it('ignores a delayed response from an earlier session', async () => {
    const { protectedFetch, subscribeToSessionExpiry, clearApiSession } = await import('./lifecycleApi.js');
    const listener = vi.fn();
    const unsubscribe = subscribeToSessionExpiry(listener);
    try {
      let finish;
      vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise(resolve => { finish = resolve; }));
      const pending = protectedFetch('/previous-session');
      clearApiSession();
      setCsrfToken('fresh');
      finish(new Response(null, { status: 401 }));
      await expect(pending).rejects.toMatchObject({ status: 401 });
      expect(listener).not.toHaveBeenCalled();
    } finally { unsubscribe(); }
  });
});
