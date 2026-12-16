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
