import { afterEach, describe, expect, it, vi } from 'vitest';
import { loadPlanningSnapshot } from './planningApi.js';

const plan = {
  id: 'draft', seasonType: 'SPRING', targetTerritories: ['B', 'A'],
  timeWindows: [{ start: '2027-01-01T00:00:00', end: '2027-01-02T00:00:00' }],
  naturalPhenomenonParameters: { bloom: 'early', migration: 'late' },
  targetClimateMetrics: { temperature: 12, humidity: 60, pollen_density: 1 }
};
const revision = (number, material = plan) => ({ seasonPlanId: 'draft', stamp: { number }, material });
function mockSnapshot(history, detail = plan) {
  vi.spyOn(globalThis, 'fetch')
    .mockResolvedValueOnce(Response.json(detail, { headers: { ETag: '"detail"' } }))
    .mockResolvedValueOnce(Response.json(history))
    .mockResolvedValueOnce(Response.json(detail, { headers: { ETag: '"detail"' } }));
}

describe('loadPlanningSnapshot', () => {
  afterEach(() => vi.restoreAllMocks());

  it('refuses to combine an older ETag/detail with a different material schedule revision', async () => {
    mockSnapshot([revision(3, { ...plan, targetTerritories: ['Changed'] })]);
    await expect(loadPlanningSnapshot('draft')).rejects.toMatchObject({ code: 'PLAN_SNAPSHOT_CHANGED' });
  });

  it('rejects a changed ETag even when only the omitted schedule or status changed', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan, { headers: { ETag: '"before"' } }))
      .mockResolvedValueOnce(Response.json([revision(3)]))
      .mockResolvedValueOnce(Response.json(plan, { headers: { ETag: '"after"' } }));
    await expect(loadPlanningSnapshot('draft')).rejects.toMatchObject({ code: 'PLAN_SNAPSHOT_CHANGED' });
  });

  it('uses the highest revision and tolerates canonical ordering differences', async () => {
    const schedule = { seasonPeriod: { start: '2027-01-01T00:00:00', end: '2027-06-01T00:00:00' } };
    mockSnapshot([
      revision(4, { ...plan, targetTerritories: ['A', 'B'], naturalPhenomenonParameters: { migration: 'late', bloom: 'early' }, schedule }),
      revision(2, { ...plan, schedule: null })
    ]);
    const snapshot = await loadPlanningSnapshot('draft');
    expect(snapshot.schedule).toEqual(schedule);
    expect(snapshot.plan.editToken).toBe('"detail"');
  });

  it('fails closed for missing history and wrong plan identities', async () => {
    mockSnapshot([]);
    await expect(loadPlanningSnapshot('draft')).rejects.toHaveProperty('message');
    vi.restoreAllMocks();
    mockSnapshot([{ ...revision(1), seasonPlanId: 'other' }]);
    await expect(loadPlanningSnapshot('draft')).rejects.toHaveProperty('message');
  });
});
