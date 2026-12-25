import { afterEach, describe, expect, it, vi } from 'vitest';
import { auditActions, auditApi } from './auditApi.js';

afterEach(() => vi.restoreAllMocks());

describe('auditApi', () => {
  it('labels draft deletion in Russian', () => {
    expect(Object.fromEntries(auditActions).SEASON_PLAN_DELETED).toBe('Черновик удалён');
  });

  it('sends only supported filters and preserves falsey numeric pagination values', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json({ items: [], hasMore: false }));
    await auditApi.search({ seasonPlanId: 'plan-id', actorId: 'a & b', objectId: '', q: 'unsupported',
      status: 'APPROVED', action: 'SEASON_REPORT_APPROVED', from: '2027-01-01T00:00:00Z', limit: 100, offset: 0 });
    const query = new URL(fetchMock.mock.calls[0][0], 'https://test').searchParams;
    expect(Object.fromEntries(query)).toEqual({ seasonPlanId: 'plan-id', actorId: 'a & b',
      action: 'SEASON_REPORT_APPROVED', from: '2027-01-01T00:00:00Z', limit: '100', offset: '0' });
    expect(fetchMock.mock.calls[0][1].method).toBe('GET');
  });

  it.each([{}, [], { items: null, hasMore: false }, { items: [], hasMore: 'yes' }])('rejects malformed page responses: %j', async (body) => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json(body));
    await expect(auditApi.search({ limit: 50, offset: 0 })).rejects.toThrow('формат');
  });

  it('rejects a redirected HTML login page without rendering it as audit data', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<html>login</html>'));
    await expect(auditApi.search({ limit: 50, offset: 0 })).rejects.toMatchObject({ code: 'INVALID_RESPONSE' });
  });
});
