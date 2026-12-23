// TestPlan_solo §5.2.5 / В.1. No browser, transport or database is simulated here.
import { isDeepStrictEqual } from 'node:util';

export const matrix = ['card', 'tasks', 'incidents', 'create', 'edit', 'dashboard',
  'tasks-screen', 'incidents-screen'].map((id, i) => ({ id, limitMs: i < 5 ? 5000 : 3000 }));

export function verdict(outcomes) {
  if (outcomes.includes('FAIL')) return 'FAIL';
  return outcomes.length && outcomes.every(value => value === 'PASS') ? 'PASS' : 'BLOCKED';
}

export function gradeNetwork(sample) {
  return sample?.profileValid !== false && sample?.roundTrips?.length === 20 && sample.roundTrips.every(ms =>
    Number.isFinite(ms) && ms >= 0 && ms <= 30) && sample.downloads?.length === 3
    && sample.downloads.every(({ bytes, ms, status = 200, reason }) =>
      status === 200 && !reason && bytes === 1048576 && Number.isFinite(ms) && ms > 0 && bytes * 8 / ms >= 10000) ? 'PASS' : 'BLOCKED';
}

export function percentile(values) {
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.ceil(sorted.length * 0.95) - 1] ?? null;
}

export const isId = value => typeof value === 'string'
  && /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(value);
const isVersion = value => typeof value === 'string' && value.startsWith('"')
  && value.endsWith('"') && isId(value.slice(1, -1));

export function assessWrite({ expected, expectedId, before, etag, status, response, readback,
  readbackEtag, requestMatches, confirmedId, ms, completedMs }) {
  const id = response?.id;
  const matches = data => data?.id === id && Object.entries(expected)
    .every(([field, value]) => isDeepStrictEqual(data[field], value));
  if (status !== 200 || !isId(id) || (expectedId && expectedId !== id) || confirmedId !== id
      || !requestMatches || !matches(response) || !matches(readback)) {
    return { outcome: 'FAIL', reason: 'Write, UI and independent read must agree on ID and fields.' };
  }
  if (!isVersion(etag)) {
    return { outcome: 'BLOCKED', reason: 'Missing versioned completion.' };
  }
  if ((expectedId && !isVersion(before)) || before === etag || readbackEtag !== etag
      || (Number.isFinite(completedMs) && (completedMs < 0 || completedMs > ms))) {
    return { outcome: 'FAIL', reason: 'Stale version or confirmation before completion.' };
  }
  if (!Number.isFinite(completedMs)) {
    return { outcome: 'BLOCKED', reason: 'Missing completed-write timing.' };
  }
  return { outcome: 'PASS' };
}

async function sample(probe) {
  try { return await probe(); } catch { return null; }
}

export async function measureRow(row, probe, perform) {
  const before = await sample(probe);
  const attempts = [];
  if (gradeNetwork(before) === 'PASS') {
    for (let index = 0; index < 23; index++) {
      const attempt = { index, warmup: index < 3, started: new Date().toISOString(), ms: null, requests: [] };
      try {
        const result = await perform(attempt);
        Object.assign(attempt, result);
        if (result.outcome === 'PASS' && (!Number.isFinite(result.ms) || result.ms < 0)) {
          attempt.outcome = 'BLOCKED';
        } else if (result.outcome === 'PASS' && result.ms > 10000) {
          attempt.outcome = 'FAIL';
          attempt.reason = '10 s timeout';
        } else if (!attempt.warmup && result.outcome === 'PASS' && result.ms > row.limitMs) {
          attempt.outcome = 'FAIL';
          attempt.reason = 'PR-02 limit exceeded';
        }
      } catch (error) {
        attempt.outcome = 'FAIL';
        attempt.reason = error.name === 'TimeoutError' ? '10 s timeout' : 'Attempt failed';
      }
      attempt.finished = new Date().toISOString();
      attempts.push(attempt);
    }
  }
  const after = await sample(probe);
  const warmups = attempts.filter(a => a.warmup);
  const warmed = warmups.length === 3 && warmups.every(a => Number.isFinite(a.ms) && a.ms >= 0);
  const measured = attempts.filter(a => !a.warmup);
  const times = measured.filter(a => a.outcome === 'PASS' || a.reason === 'PR-02 limit exceeded')
    .map(a => a.ms);
  const qualified = gradeNetwork(before) === 'PASS' && gradeNetwork(after) === 'PASS';
  const counts = Object.fromEntries(['PASS', 'FAIL', 'BLOCKED'].map(outcome =>
    [outcome, measured.filter(attempt => attempt.outcome === outcome).length]));
  const measuredVerdict = verdict(measured.map(a => a.outcome));
  const reason = !qualified ? 'Network or Chrome profile not confirmed before and after the series.'
    : !warmed ? 'Three timed warmups were not confirmed.' : null;
  return { ...row, before, after, attempts, counts,
    verdict: qualified && measured.length === 20 && (warmed || measuredVerdict === 'FAIL') ? measuredVerdict : 'BLOCKED',
    ...(reason && { reason }),
    p95Ms: percentile(times), maxMs: times.length ? Math.max(...times) : null,
    tAvgSeconds: times.length ? times.reduce((a, b) => a + b) / times.length / 1000 : null };
}
