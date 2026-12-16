import { beforeEach, describe, expect, it, vi } from 'vitest';
import { operationsApi, prepareIntent, finishIntent, parseImport } from './operationsApi.js';

const planId = 'c61e1f06-c66b-48ce-8fa4-d53a8eaa4836';
const actor = { userId: '4ee38e6c-25bd-4eb6-a3d0-7665df49f291', roles: ['CLIMATE_BALANCER'] };

describe('operationsApi', () => {
  beforeEach(() => {
    sessionStorage.clear();
    vi.restoreAllMocks();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => Response.json({ items: [], hasMore: false }));
  });

  it('uses bounded reads with exact metric keys and encoded filters', async () => {
    await operationsApi.measurements(planId, { metric: 'temperature', territory: 'Лес & река', from: '2027-03-01T00:00:00Z', limit: 20, offset: 20 });
    const url = new URL(fetch.mock.calls[0][0], 'https://test.local');
    expect(url.pathname).toBe(`/api/season-plans/${planId}/measurements/page`);
    expect(Object.fromEntries(url.searchParams)).toEqual({ metric: 'temperature', territory: 'Лес & река', from: '2027-03-01T00:00:00Z', limit: '20', offset: '20' });
    await operationsApi.incidents(planId, { severity: 'CRITICAL', status: 'IN_PROGRESS', limit: 1, offset: 0 });
    expect(fetch.mock.calls[1][0]).toContain('/incidents/page?');
    await operationsApi.history(planId, { incidentId: '810a9be3-874f-442f-901a-7acb42807360', limit: 20, offset: 0 });
    expect(fetch.mock.calls[2][0]).toContain('/response-history/page?incidentId=');
  });

  it('preserves the full request and UUID across uncertain outcomes and reloads', () => {
    const payload = { kind: 'RESOLVE', incidentId: '810a9be3-874f-442f-901a-7acb42807360', reason: 'Проверено' };
    const first = prepareIntent(actor, planId, 'response', payload);
    expect(first.operationId).toMatch(/^[a-f0-9-]{36}$/);
    expect(first.planId).toBe(planId);
    expect(prepareIntent({ ...actor }, planId, 'response', payload)).toEqual(first);
    expect(() => prepareIntent(actor, planId, 'response', { ...payload, reason: 'Изменено' })).toThrow(/незавершённый запрос/);
    expect(prepareIntent({ ...actor, userId: 'ad961f8f-7ce4-40d3-8feb-a00b41f56834' }, planId, 'response', payload).operationId).not.toBe(first.operationId);
    finishIntent(actor, planId, 'response');
    expect(prepareIntent(actor, planId, 'response', payload).operationId).not.toBe(first.operationId);
  });

  it('uses a client UUID as manual eventId and sends only observation DTO fields', async () => {
    const observation = { territory: 'Лес', source: 'manual-climate', sourceVersion: 'manual-v1', metric: 'temperature', unit: 'CELSIUS', value: 18.5, observedAt: '2027-03-01T12:00:00.000Z' };
    const intent = prepareIntent(actor, planId, 'measurement', observation);
    expect(intent.eventId).toMatch(/^[a-f0-9-]{36}$/);
    await operationsApi.record(planId, intent);
    const options = fetch.mock.calls[0][1];
    expect(options.method).toBe('POST');
    expect(options.credentials).toBe('include');
    expect(JSON.parse(options.body)).toEqual({ ...observation, eventId: intent.eventId });
    expect(options.body).not.toContain('actor');
  });

  it('accepts the real /auth/me id field without an invented actor', () => {
    const body = prepareIntent({ id: actor.userId, roles: actor.roles }, planId, 'response', { kind: 'REGISTER', type: 'CLIMATE', cause: 'Холод', consequences: 'Лёд' });
    expect(body).toMatchObject({ planId, kind: 'REGISTER' });
    expect(body).not.toHaveProperty('actorId');
  });

  it.each([
    { unit: 'PERCENT' }, { eventId: '' }, { sourceVersion: '' }, { value: '18.5' }, { observedAt: '2027-03-01T12:00:00' }
  ])('rejects invalid imported source metadata or catalogue mismatch: %j', (invalid) => {
    const observation = { territory: 'Лес', source: 'sensor-north', eventId: 'reading-42', sourceVersion: 'sensor-v2', metric: 'temperature', unit: 'CELSIUS', value: 18.5, observedAt: '2027-03-01T12:00:00Z' };
    expect(() => parseImport(JSON.stringify([{ ...observation, ...invalid }]), [{ key: 'temperature', unit: 'CELSIUS' }])).toThrow(/JSON/);
    expect(fetch).not.toHaveBeenCalled();
  });

  it.each([{ observations: [] }, { observations: Array(501).fill({}) }])('rejects an import outside the 1–500 bound', ({ observations }) => {
    expect(() => parseImport(JSON.stringify(observations), [])).toThrow(/1–500/);
  });

  it('rejects invalid plan and missing session actor without creating an intent', async () => {
    expect(() => prepareIntent(null, planId, 'response', { kind: 'REGISTER' })).toThrow(/сессии/);
    expect(() => operationsApi.incidents('plan-1', {})).toThrow(/UUID/);
    expect(fetch).not.toHaveBeenCalled();
  });
});
