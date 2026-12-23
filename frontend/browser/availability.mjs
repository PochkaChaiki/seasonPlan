// TC-17-4, TestPlan_solo appendix В.4. Use --help for the live and offline commands.
import { readFile } from 'node:fs/promises';
import { setTimeout as waitFor } from 'node:timers/promises';
import { loopbackProxyEnvironment } from './proxy-env.mjs';

const step = 30_000;
const outcomes = ['ok', 'down', 'unknown'];
const help = `TC-17-4 — isolated local stand only
  node browser/availability.mjs <API base URL> <plan UUID> SPRING ACTIVE <UTC start> <UTC end>
  node browser/availability.mjs --reconcile <saved live JSON> <confirmed-outages JSON>
Use AVAILABILITY_USER and AVAILABILITY_PASSWORD. Save the single JSON report from
stdout (in Windows PowerShell, pipe to Out-File -Encoding utf8). A live run
cannot give a final PASS. After checking independent evidence
for the full window at the same entry and control object, provide a JSON array
of confirmed system outage timestamps (UTC ISO strings ending in Z). Use [] only
if that review found none. Shared boundary events count in both adjacent intervals.
Exit codes: 0 PASS, 1 FAIL, 2 BLOCKED.`;

async function usingResponse(pending, consume) {
  const response = await pending;
  try { return await consume(response); }
  finally { await response.dispose(); }
}

export async function readPlan(api, expected) {
  try {
    return await usingResponse(api.get(`season-plans/${expected.id}`, {
      timeout: 10_000, maxRedirects: 0, headers: { 'Cache-Control': 'no-cache' }
    }), async response => {
      const status = response.status();
      // Session or routing problems do not prove an application outage.
      if ([401, 403].includes(status) || status < 200) return 'unknown';
      if (status !== 200) return 'down';
      const plan = await response.json();
      return Object.entries(expected).every(([key, value]) => plan?.[key] === value) ? 'ok' : 'down';
    });
  } catch {
    // Without independent evidence of a working network, a timeout is inconclusive.
    return 'unknown';
  }
}

function checkWindow(start, end) {
  if (!(end > start) || start % step !== 0 || end % step !== 0) {
    throw new Error('Use a positive window aligned to 30-second UTC boundaries.');
  }
}

function classify({ start, end, probes }, confirmedOutages) {
  checkWindow(start, end);
  if (!Array.isArray(probes) || probes.length !== (end - start) / step + 1
    || !probes.every((probe, i) => {
      const { boundary, at, durationMs, outcome } = probe ?? {};
      return boundary === start + i * step && outcomes.includes(outcome)
        && (at === null ? durationMs === null && outcome === 'unknown'
          : Number.isFinite(at) && at >= boundary && at <= boundary + 2000
            && Number.isFinite(durationMs) && durationMs >= 0 && (outcome === 'unknown' || durationMs <= 10_000));
    })) throw new Error('Invalid saved boundary probes.');
  const reconciled = confirmedOutages !== undefined;
  if (reconciled && (!Array.isArray(confirmedOutages) || Array.from(confirmedOutages).some(at =>
    !Number.isSafeInteger(at) || at < start || at > end))) {
    throw new Error('Confirmed outages must be timestamps inside the saved observation window.');
  }
  const outages = [...new Set(confirmedOutages)].sort((a, b) => a - b);
  let outageIndex = 0;
  let availableSeconds = 0;
  let downSeconds = 0;
  let unknownSeconds = 0;
  for (let i = 1; i < probes.length; i++) {
    const left = probes[i - 1];
    const right = probes[i];
    // A confirmed event on the shared boundary affects both adjacent intervals.
    while (outages[outageIndex] < left.boundary) outageIndex++;
    if (outages[outageIndex] <= right.boundary || left.outcome === 'down' || right.outcome === 'down') {
      downSeconds += 30;
    } else if (reconciled && left.outcome === 'ok' && right.outcome === 'ok') {
      availableSeconds += 30;
    } else {
      unknownSeconds += 30;
    }
  }
  const total = (end - start) / 1000;
  const kDown = (downSeconds + unknownSeconds) / total;
  const verdict = availableSeconds / total >= 0.8 ? 'PASS'
    : (availableSeconds + unknownSeconds) / total < 0.8 ? 'FAIL' : 'BLOCKED';
  return { start, end, verdict, reconciled, confirmedOutages: outages, availableSeconds, downSeconds,
    unknownSeconds, kDown, probes };
}

export function reconcileAvailability(run, confirmedOutages) {
  if (confirmedOutages === undefined) throw new Error('Explicit outage evidence is required for reconciliation.');
  return classify(run, confirmedOutages);
}

export async function measureAvailability({ start, end, probe, now = Date.now, wait = waitFor }) {
  checkWindow(start, end);
  const probes = [];
  for (let boundary = start; boundary <= end; boundary += step) {
    while (now() < boundary) await wait(boundary - now());
    const at = now();
    const missed = at - boundary > 2000;
    const observed = missed ? 'unknown' : await probe();
    const elapsed = now() - at;
    const outcome = elapsed > 10_000 || !outcomes.includes(observed) ? 'unknown' : observed;
    probes.push({ boundary, at: missed ? null : at, durationMs: missed ? null : elapsed, outcome });
  }
  return classify({ start, end, probes });
}

export async function withTestSession(api, credentials, observe) {
  async function csrf() {
    const { headerName, token } = await usingResponse(api.get('auth/csrf'), response => response.json());
    if (!headerName || !token) throw new Error('No CSRF token.');
    return { [headerName]: token };
  }
  async function logout() {
    return usingResponse(api.post('auth/logout', { headers: await csrf() }), response => response.ok());
  }
  const loggedIn = await usingResponse(api.post('auth/login', { form: credentials, headers: await csrf() }),
    response => response.ok());
  if (!loggedIn) throw new Error('Login failed.');
  try {
    const account = await usingResponse(api.get('auth/me'), response => response.ok() ? response.json() : null);
    if (account?.username !== credentials.username || !account.roles?.length) throw new Error('Unverified test account.');
    return await observe(account.roles);
  } finally {
    // Never replace a measured outage with a setup error if the stand is still down.
    if (!await logout().catch(() => false)) {
      console.error('TC-17-4: logout not confirmed; invalidate the test session on the stand.');
    }
  }
}

async function live([baseURL, id, seasonType, status, from, to, ...unexpected]) {
  const start = Date.parse(from);
  const end = Date.parse(to);
  const username = process.env.AVAILABILITY_USER;
  const password = process.env.AVAILABILITY_PASSWORD;
  if (unexpected.length || !/^https?:\/\/127\.0\.0\.1:\d+\/(api\/)?$/.test(baseURL)
      || !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(id)
      || !username || !password || !status || !seasonType || !from?.endsWith('Z') || !to?.endsWith('Z')
      || !(end > start && start >= Date.now()) || start % step || end % step) {
    throw new Error('Check the local API URL (including trailing slash), test account, control plan and future UTC window.');
  }
  const proxy = loopbackProxyEnvironment(process.env);
  for (const key of Object.keys(process.env)) if (key.toLowerCase() === 'no_proxy') delete process.env[key];
  process.env.NO_PROXY = proxy.NO_PROXY;
  // Playwright can log session and CSRF headers if the inherited debug environment is active.
  delete process.env.DEBUG;
  delete process.env.PWDEBUG;
  const { request } = await import('@playwright/test');
  const api = await request.newContext({ baseURL, timeout: 10_000, maxRedirects: 0 });
  try {
    return await withTestSession(api, { username, password }, async roles => {
      const probe = () => readPlan(api, { id, seasonType, status });
      if (await probe() !== 'ok') throw new Error('Control plan unavailable before the run.');
      if (Date.now() > start) throw new Error('Setup did not finish before the agreed window.');
      return { case: 'TC-17-4', baseURL, roles, id, seasonType, status,
        ...await measureAvailability({ start, end, probe }) };
    });
  } finally {
    await api.dispose();
  }
}

async function readJson(path) {
  return JSON.parse((await readFile(path, 'utf8')).replace(/^\uFEFF/, ''));
}

async function reconcile([reportFile, evidenceFile, ...unexpected]) {
  if (!reportFile || !evidenceFile || unexpected.length) throw new Error('Use --reconcile with two JSON paths.');
  const report = await readJson(reportFile);
  const evidence = await readJson(evidenceFile);
  if (report?.case !== 'TC-17-4' || report.reconciled !== false || !Array.isArray(evidence)) {
    throw new Error('Expected a saved live TC-17-4 report and a JSON array of UTC outage timestamps.');
  }
  const timestamps = evidence.map(value => typeof value === 'string' && value.endsWith('Z') ? Date.parse(value) : NaN);
  return { ...report, ...reconcileAvailability(report, timestamps) };
}

if (import.meta.main) {
  try {
    const args = process.argv.slice(2);
    if (args.length === 1 && args[0] === '--help') console.log(help);
    else {
      const result = await (args[0] === '--reconcile' ? reconcile(args.slice(1)) : live(args));
      console.log(JSON.stringify(result));
      process.exitCode = { PASS: 0, FAIL: 1, BLOCKED: 2 }[result.verdict];
    }
  } catch {
    console.error('TC-17-4 BLOCKED: check the stand, control fields, UTC window or reconciliation evidence. See --help.');
    process.exitCode = 2;
  }
}
