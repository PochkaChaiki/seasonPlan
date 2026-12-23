import { once } from 'node:events';
import { readFile } from 'node:fs/promises';
import { createServer } from 'node:net';
import { loopbackProxyEnvironment } from '../proxy-env.mjs';
import { runAttempt } from './journey.mjs';
import { isId, matrix } from './profile.mjs';
import { browserProfile, localOrigin, networkProbe, performanceSeries } from './stand.mjs';

const help = `TC-21-7 / TestPlan_solo §5.2.5 — live, isolated stand only
  npm.cmd run --silent performance:live -- --live .\\browser\\performance\\input.local.json
  npm.cmd run performance:smoke  (synthetic; not acceptance evidence)

Copy browser/performance/input.example.json. Restore the named baseline snapshot before
an independent run. Verify V.3 isolation, versions, limits and fixture outside this
runner; no production DB, standard Compose stand, load generator or synthetic server.
Set isolated, baselineRestored and normalNetwork to true only after verification.
Set the expected role set, plan UUID and exact visible fixture values. historyPlanId
must identify a visible season with exactly 1,000 measurements. The control plan must
be visible on the first directory page and have tasks, incidents and dashboard data.
Use a test account permitted to create drafts and edit its own drafts. The runner
leaves drafts in place; stop the stand and restore the snapshot after use as needed.
Set completion to "synchronous-200-etag" only for the approved POST/PATCH contract:
HTTP 200 with a strong UUID ETag after the write, plus separate reads of that version and its material history.
Leave completion null to block both write rows. Read rows use the fixture's exact
onscreen strings in first-page order; dashboard entries match one item per block.

Use the Windows desktop at 1920×1080 with OS and browser scale 100%, installed Chrome,
and PowerShell ICMP. Serve an uncompressed 1,048,576-byte static file at
/pr02-1mib.bin through the same HTTP(S) 127.0.0.1:<port> entry (no redirects).
For example, from the isolated stand's static file directory in PowerShell:
  [IO.File]::WriteAllBytes((Join-Path $PWD 'pr02-1mib.bin'), (New-Object byte[] 1048576))
Set PERFORMANCE_USER and PERFORMANCE_PASSWORD in the environment only. Do not put
secrets in JSON, snapshot labels or command arguments. Keep only this session active.
Standard output is one JSON report. Save it to an ignored target if needed.
Exit codes: 0 PASS, 1 FAIL, 2 BLOCKED. --help prints this help without a live run.`;

const blocked = reason => ({ verdict: 'BLOCKED', reason,
  rows: matrix.map(row => ({ ...row, verdict: 'BLOCKED', reason, attempts: [] })) });
const rolesSupported = ['FAIRY_PLANNER', 'CHIEF_GUARDIAN', 'TALENT_COORDINATOR', 'POLLEN_GUARDIAN',
  'CLIMATE_BALANCER', 'MAGIC_ANOMALY_CONTROLLER', 'FAIRY_PARTICIPANT'];

export async function withStandBrowser(origin, headless, run) {
  localOrigin({ origin, isolated: true, snapshot: 'validated' });
  // The chosen origin connects directly. All other proxy connections are closed without forwarding.
  // Unlike route handlers, this also covers redirects and does not disable the HTTP cache.
  const deny = createServer(socket => socket.destroy()).listen(0, '127.0.0.1');
  await once(deny, 'listening');
  try {
    const { chromium } = await import('@playwright/test');
    const browser = await chromium.launch({ channel: 'chrome', headless,
      env: loopbackProxyEnvironment(process.env), args: ['--disable-extensions', '--start-maximized',
        `--proxy-server=http://127.0.0.1:${deny.address().port}`, `--proxy-bypass-list=<-loopback>;${origin}`,
        '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1', '--dns-prefetch-disable',
        '--force-webrtc-ip-handling-policy=disable_non_proxied_udp'] });
    try { return await run(browser); } finally { await browser.close(); }
  } finally { deny.close(); }
}

async function dimensions(page, cdp) {
  const { bounds } = await cdp.send('Browser.getWindowForTarget');
  return { maximized: bounds.windowState === 'maximized', ...await page.evaluate(() => ({
    screenWidth: screen.width, screenHeight: screen.height, width: innerWidth, height: innerHeight,
    dpr: devicePixelRatio, scale: visualViewport.scale
  })) };
}

function sessionApi(request) {
  const options = { maxRedirects: 0, timeout: 10000 };
  return {
    get: async path => {
      const response = await request.get(path, { ...options, headers: { 'Cache-Control': 'no-cache' } });
      if (path === 'auth/csrf' && response.status() !== 200) {
        await response.dispose();
        throw new Error('Unusable CSRF response.');
      }
      return response;
    },
    post: (path, operation) => request.post(path, { ...operation, ...options })
  };
}

async function read(api, path) {
  const response = await api.get(path);
  try {
    return { status: response.status(), etag: response.headers().etag,
      data: response.status() === 200 ? await response.json() : null };
  } finally { await response.dispose(); }
}

async function hasHistory(api, id) {
  const path = `season-plans/${id}/measurements/page?limit=1&offset=999`;
  const { data } = await read(api, path);
  return data?.items?.length === 1 && data.hasMore === false && data.items[0]?.metric?.seasonPlanId === id;
}

async function live(config, origin, credentials) {
  const { withTestSession } = await import('../availability.mjs');
  return withStandBrowser(origin, false, async browser => {
    const context = await browser.newContext({ baseURL: `${origin}/api/`, viewport: null,
      locale: 'ru-RU', timezoneId: 'UTC', serviceWorkers: 'block' });
    context.setDefaultTimeout(10000);
    const page = await context.newPage();
    const cdp = await context.newCDPSession(page);
    const { windowId, bounds } = await cdp.send('Browser.getWindowForTarget');
    if (bounds.windowState !== 'maximized') {
      await cdp.send('Browser.setWindowBounds', { windowId, bounds: { windowState: 'maximized' } });
    }
    const initial = await dimensions(page, cdp);
    if (!browserProfile(initial, initial)) return blocked('Chrome must be maximized at 1920×1080, scale 100%.');
    const api = sessionApi(context.request);
    const report = await withTestSession(api, credentials, async roles => {
      if (JSON.stringify([...roles].sort()) !== JSON.stringify([...config.roles].sort())) {
        return blocked('Test account roles do not match the fixture.');
      }
      if (!await hasHistory(api, config.historyPlanId)) return blocked('The 1,000-metric history fixture was not confirmed.');
      const probe = async () => ({ ...await networkProbe(origin),
        profileValid: browserProfile(await dimensions(page, cdp), initial) });
      const reread = path => read(api, path);
      return performanceSeries(config, probe, async (row, action, id) =>
        browserProfile(await dimensions(page, cdp), initial)
          ? runAttempt(page, config.control, row, action, id, reread)
          : { outcome: 'BLOCKED', reason: 'Chrome viewport or scale changed.' });
    });
    return { ...report, viewport: initial, chromeVersion: browser.version() };
  });
}

async function run([flag, input, ...unexpected]) {
  const started = new Date().toISOString();
  let report;
  let metadata;
  if (flag !== '--live' || !input || unexpected.length) {
    report = blocked('Explicit --live and an input JSON path are required. See --help.');
  } else {
    try {
      const config = JSON.parse(await readFile(input, 'utf8'));
      const origin = localOrigin(config);
      if (config.baselineRestored !== true || config.normalNetwork !== true
          || !isId(config.historyPlanId) || !Array.isArray(config.roles) || !config.roles.length
          || new Set(config.roles).size !== config.roles.length
          || !config.roles.every(role => rolesSupported.includes(role))) {
        throw new Error('Invalid fixture');
      }
      const { PERFORMANCE_USER: username, PERFORMANCE_PASSWORD: password } = process.env;
      metadata = { origin, snapshot: config.snapshot, historyPlanId: config.historyPlanId,
        controlPlanId: isId(config.control?.planId) ? config.control.planId : null, roles: config.roles };
      if (!username || !password) report = blocked('Set PERFORMANCE_USER and PERFORMANCE_PASSWORD.');
      else {
        try { report = await live(config, origin, { username, password }); }
        catch { report = blocked('Stand setup failed: check installed Chrome, local entry, test login and fixture.'); }
      }
    } catch { report = blocked('Check the input JSON and attest the isolated loopback stand, fixture and restored baseline.'); }
  }
  console.log(JSON.stringify({ schemaVersion: 1, case: 'TC-21-7', mode: 'live', started,
    finished: new Date().toISOString(), ...metadata, ...report }));
  return { PASS: 0, FAIL: 1, BLOCKED: 2 }[report.verdict];
}

if (import.meta.main) {
  if (process.argv.length === 3 && process.argv[2] === '--help') console.log(help);
  else {
    const proxy = loopbackProxyEnvironment(process.env);
    for (const key of Object.keys(process.env)) if (key.toLowerCase() === 'no_proxy') delete process.env[key];
    process.env.NO_PROXY = proxy.NO_PROXY;
    // Do not allow inherited Playwright debugging to print headers, cookies or command bodies.
    delete process.env.DEBUG;
    delete process.env.PWDEBUG;
    process.exitCode = await run(process.argv.slice(2));
  }
}
