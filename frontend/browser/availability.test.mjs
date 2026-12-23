import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { measureAvailability, readPlan, reconcileAvailability, withTestSession } from './availability.mjs';

// Check the TC-17-4 measurement rules without waiting for a real operations window.
const start = Date.parse('2030-03-01T09:00:00Z');
async function measure(outcomes, late = -1, reconcile = true) {
  let now = start;
  const scheduled = [];
  const result = await measureAvailability({
    start, end: start + (outcomes.length - 1) * 30_000,
    now: () => now,
    wait: async delay => { now += delay; if (now === start + late * 30_000) now += 2001; },
    probe: async () => {
      scheduled.push(now);
      return outcomes[(now - start) / 30_000];
    }
  });
  return { ...(reconcile ? reconcileAvailability(result, []) : result), scheduled };
}

test('TC-17-4: exactly 80% proven is sufficient, including both window endpoints', async () => {
  const run = await measure(['unknown', 'ok', 'ok', 'ok', 'ok', 'ok']);
  assert.equal(run.verdict, 'PASS');
  assert.equal(run.availableSeconds, 120);
  assert.equal(run.unknownSeconds, 30);
  assert.equal(run.kDown, 0.2);
  assert.deepEqual(run.scheduled, Array.from({ length: 6 }, (_, i) => start + i * 30_000));
});

test('TC-17-4: a proven failure takes precedence over a missing adjacent probe', async () => {
  const run = await measure(['ok', 'down', 'unknown', 'ok', 'ok', 'ok']);
  assert.equal(run.verdict, 'FAIL');
  assert.equal(run.downSeconds, 60);
  assert.equal(run.unknownSeconds, 30);
  assert.equal(run.availableSeconds, 60);
  assert.equal(run.kDown, 0.6);
});

test('TC-17-4: skip a late boundary without shifting later probes; unknown time can block a verdict', async () => {
  const run = await measure(['ok', 'ok', 'ok', 'ok', 'ok', 'down'], 2);
  assert.equal(run.verdict, 'BLOCKED');
  assert.equal(run.downSeconds, 30);
  assert.equal(run.unknownSeconds, 60);
  assert.deepEqual(run.scheduled, [start, start + 30_000, start + 90_000, start + 120_000, start + 150_000]);
});

test('TC-17-4: invalid windows do not start a probe', async () => {
  for (const end of [start, start - 30_000, start + 30_001]) {
    await assert.rejects(measureAvailability({ start, end, probe: assert.fail }), /30-second/);
  }
});

test('TC-17-4: a probe running longer than ten seconds cannot prove availability', async () => {
  let now = start;
  const run = await measureAvailability({
    start, end: start + 30_000, now: () => now,
    wait: async delay => { now += delay; },
    probe: async () => { now += 10_001; return 'ok'; }
  });
  assert.equal(run.verdict, 'BLOCKED');
  assert.equal(run.unknownSeconds, 30);
});

test('TC-17-4: the HTTP probe checks the control fields and distinguishes unproven timeouts', async () => {
  const expected = { id: 'control', status: 'ACTIVE', seasonType: 'SPRING' };
  const disposed = [];
  const probe = (status, data) => readPlan({ get: async (url, options) => {
    assert.equal(url, 'season-plans/control');
    assert.equal(options.timeout, 10_000);
    if (!status) throw new Error('timeout');
    return { status: () => status, json: async () => data, dispose: async () => { disposed.push(status); } };
  } }, expected);
  assert.equal(await probe(200, { ...expected, extra: true }), 'ok');
  assert.equal(await probe(200, { ...expected, status: 'DRAFT' }), 'down');
  assert.equal(await probe(503), 'down');
  assert.equal(await probe(401), 'unknown');
  assert.equal(await probe(403), 'unknown');
  assert.equal(await probe(null), 'unknown');
  assert.deepEqual(disposed, [200, 200, 503, 401, 403]);
});

test('TC-17-4: verify the test identity and log out with a fresh CSRF token even if observation fails', async () => {
  const credentials = { username: 'test', password: 'local-only' };
  const calls = [];
  let username = credentials.username;
  const disposed = [];
  const api = {
    async get(path) {
      calls.push(path);
      const data = path === 'auth/me' ? { username, roles: ['CHIEF_GUARDIAN'] }
        : { headerName: 'X-CSRF', token: String(calls.length) };
      return { ok: () => true, json: async () => data, dispose: async () => { disposed.push(path); } };
    },
    async post(path, { headers, form }) {
      calls.push([path, headers['X-CSRF'], form]);
      return { ok: () => true, dispose: async () => { disposed.push(path); } };
    }
  };
  await assert.rejects(withTestSession(api, credentials, roles => {
    assert.deepEqual(roles, ['CHIEF_GUARDIAN']);
    throw new Error('observation interrupted');
  }), /observation interrupted/);
  assert.deepEqual(calls, ['auth/csrf', ['auth/login', '1', credentials], 'auth/me',
    'auth/csrf', ['auth/logout', '4', undefined]]);
  assert.deepEqual(disposed, ['auth/csrf', 'auth/login', 'auth/me', 'auth/csrf', 'auth/logout']);
  username = 'unexpected';
  await assert.rejects(withTestSession(api, credentials, assert.fail), /Unverified/);
  assert.equal(calls.at(-1)[0], 'auth/logout');
});

test('TC-17-4: a saved probe run cannot PASS until explicitly reconciled', async () => {
  const run = await measure(['ok', 'ok'], -1, false);
  assert.equal(run.verdict, 'BLOCKED');
  assert.equal(run.reconciled, false);
  assert.equal(run.kDown, 1);
  const final = reconcileAvailability(run, []);
  assert.equal(final.verdict, 'PASS');
  assert.equal(final.kDown, 0);
});

test('TC-17-4: confirmed outages override success or unknown, including shared boundaries', async () => {
  const one = await measure(['ok', 'ok']);
  assert.equal(reconcileAvailability(one, [start + 15_000]).verdict, 'FAIL');
  const run = await measure(['ok', 'ok', 'unknown', 'ok', 'ok', 'ok']);
  const final = reconcileAvailability(run, [start, start + 30_000, start + 90_001, run.end]);
  assert.equal(final.verdict, 'FAIL');
  assert.equal(final.availableSeconds, 0);
  assert.equal(final.downSeconds, 120);
  assert.equal(final.unknownSeconds, 30);
  assert.equal(final.kDown, 1);
  assert.throws(() => reconcileAvailability(run, [start - 1]), /window/);
  assert.throws(() => reconcileAvailability(run, ['invalid']), /window/);
  assert.throws(() => reconcileAvailability({ ...one, probes: one.probes.slice(1) }, []), /probes/);
});

test('TC-17-4: offline CLI reconciles a saved JSON report without a stand or login', async t => {
  const dir = await mkdtemp(join(tmpdir(), 'tc17-4-'));
  t.after(() => rm(dir, { recursive: true, force: true }));
  const live = join(dir, 'saved.json');
  const outages = join(dir, 'outages.json');
  const runner = fileURLToPath(new URL('./availability.mjs', import.meta.url));
  // Windows PowerShell 5.1 Out-File -Encoding utf8 writes a BOM.
  await writeFile(live, `\uFEFF${JSON.stringify({ case: 'TC-17-4', ...await measure(['ok', 'ok'], -1, false) })}`);
  const reconcile = () => spawnSync(process.execPath, [runner, '--reconcile', live, outages], { encoding: 'utf8' });
  await writeFile(outages, '\uFEFF[]');
  const pass = reconcile();
  assert.equal(pass.status, 0, pass.stderr);
  assert.equal(JSON.parse(pass.stdout).verdict, 'PASS');
  await writeFile(outages, JSON.stringify([new Date(start + 15000).toISOString()]));
  const fail = reconcile();
  assert.equal(fail.status, 1, fail.stderr);
  assert.equal(JSON.parse(fail.stdout).downSeconds, 30);
  await writeFile(outages, '["not a UTC timestamp"]');
  assert.equal(reconcile().status, 2);
});
