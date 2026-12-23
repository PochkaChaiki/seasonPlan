import { test } from 'node:test';
import assert from 'node:assert/strict';
import { matrix, measureRow, gradeNetwork, assessWrite, percentile, verdict } from './profile.mjs';

const network = () => ({ roundTrips: Array(20).fill(30), downloads: Array.from({ length: 3 },
  () => ({ bytes: 1048576, ms: 800 })) });
const healthy = async () => network();
const record = ms => ({ ms, outcome: 'PASS' });

test('TC-21-7: all eight rows run three warmups then twenty measured attempts', async () => {
  assert.deepEqual(matrix.map(row => row.id), ['card', 'tasks', 'incidents', 'create', 'edit',
    'dashboard', 'tasks-screen', 'incidents-screen']);
  for (const [index, row] of matrix.entries()) {
    const limit = index < 5 ? 5000 : 3000;
    const events = [];
    const report = await measureRow(row, async () => { events.push('probe'); return network(); },
      async attempt => { events.push(attempt.index); return record(attempt.warmup ? 9000 : limit); });
    assert.deepEqual(events, ['probe', ...Array.from({ length: 23 }, (_, i) => i), 'probe']);
    assert.equal(report.attempts.filter(a => a.warmup).length, 3);
    assert.equal(report.verdict, 'PASS');
    assert.equal(report.p95Ms, limit);
    assert.equal(report.tAvgSeconds, limit / 1000);
    assert.equal(report.maxMs, limit);
  }
});

test('TC-21-7: a slow tail, a wrong result or a timeout fails even if the p95 passes', async () => {
  assert.equal(percentile([3, 5, 2, 1, 4]), 5);
  for (const failure of [() => record(5000.01), () => ({ ms: 14, outcome: 'FAIL' }),
    () => { throw new Error('timeout'); }]) {
    const result = await measureRow(matrix[0], healthy, attempt => attempt.index === 22 ? failure() : record(100));
    assert.equal(result.verdict, 'FAIL');
    assert.equal(result.p95Ms, 100);
    assert.equal(result.attempts.length, 23);
  }
});

test('TC-21-7: invalid network evidence and missing checks cannot give PASS', async () => {
  for (const modify of [n => n.roundTrips.pop(), n => { n.roundTrips[3] = null; },
    n => { n.roundTrips[0] = 31; }, n => n.downloads.pop(), n => { n.downloads[0].ms = 840; },
    n => { n.downloads[1].bytes--; }]) {
    const n = network(); modify(n);
    assert.equal(gradeNetwork(n), 'BLOCKED');
  }
  let probes = 0;
  const result = await measureRow(matrix[5], () => ++probes === 1 ? network() : null, () => record(3));
  assert.equal(result.verdict, 'BLOCKED');
  const partial = await measureRow(matrix[5], healthy, a => a.index === 7 ? { outcome: 'BLOCKED' } : record(1));
  assert.equal(partial.verdict, 'BLOCKED');
  assert.equal(verdict(['BLOCKED', 'FAIL']), 'FAIL');
  assert.equal(verdict([]), 'BLOCKED');
});

const expected = { seasonType: 'SPRING', status: 'DRAFT', targetTerritories: ['TC-21-7 sample'] };
const id = '11111111-1111-4111-8111-111111111111';
const saved = { id, ...expected };
const write = { expected, expectedId: id, before: '"11111111-1111-4111-8111-111111111111"',
  etag: '"22222222-2222-4222-8222-222222222222"', status: 200, requestMatches: true,
  readbackEtag: '"22222222-2222-4222-8222-222222222222"', response: saved, readback: saved,
  confirmedId: id, ms: 121, completedMs: 120 };

test('TC-21-7: HTTP acceptance, optimistic UI, stale version, ID mismatch or bad reread cannot pass', () => {
  assert.equal(assessWrite(write).outcome, 'PASS');
  for (const change of [{ status: 202 }, { completedMs: 122 }, { etag: write.before },
    { readbackEtag: write.before }, { requestMatches: false },
    { confirmedId: 'other' }, { response: { ...saved, status: 'ACTIVE' } },
    { readback: { ...saved, id: 'other' } }, { readback: { ...saved, targetTerritories: [] } }]) {
    assert.equal(assessWrite({ ...write, ...change }).outcome, 'FAIL');
  }
  assert.equal(assessWrite({ ...write, completedMs: undefined }).outcome, 'BLOCKED');
  assert.equal(assessWrite({ ...write, etag: null }).outcome, 'BLOCKED');
});

test('TC-21-7: unrun warmups block a complete measured series without hiding measured failures', async () => {
  const perform = a => a.warmup ? { outcome: 'BLOCKED', ms: null } : record(100);
  assert.equal((await measureRow(matrix[0], healthy, perform)).verdict, 'BLOCKED');
  assert.equal((await measureRow(matrix[0], healthy, a => a.index === 22
    ? record(5001) : perform(a))).verdict, 'FAIL');
});
