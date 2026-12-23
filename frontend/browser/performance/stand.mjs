import { execFile } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { get as httpGet } from 'node:http';
import { get as httpsGet } from 'node:https';
import { promisify } from 'node:util';
import { isId, matrix, measureRow, verdict } from './profile.mjs';

export function localOrigin(config) {
  if (config?.isolated !== true || typeof config.snapshot !== 'string'
      || !/^[\w.-]{1,100}$/.test(config.snapshot) || typeof config.origin !== 'string'
      || !/^https?:\/\/127\.0\.0\.1:[1-9]\d{0,4}$/.test(config.origin)) {
    throw new Error('Isolated loopback stand and baseline snapshot required.');
  }
  new URL(config.origin); // Also rejects an out-of-range explicit port.
  return config.origin;
}

export function browserProfile(current, initial) {
  return current.maximized && current.width > 0 && current.height > 0 && current.screenWidth === 1920 && current.screenHeight === 1080
    && current.dpr === 1 && current.scale === 1 && current.width === initial.width
    && current.height === initial.height;
}

async function pingLoopback() {
  // The host profile is Windows. Avoid parsing localized ping.exe output.
  const script = `$p = New-Object System.Net.NetworkInformation.Ping
    try { 1..20 | ForEach-Object {
      $reply = $p.Send('127.0.0.1', 1000)
      if ($reply.Status -eq 'Success') { $reply.RoundtripTime } else { -1 }
    } } finally { $p.Dispose() }`;
  const { stdout } = await promisify(execFile)('powershell.exe',
    ['-NoProfile', '-NonInteractive', '-Command', script], { timeout: 25000 });
  return stdout.trim().split(/\s+/).map(Number);
}

export async function networkProbe(origin, ping = pingLoopback) {
  origin = localOrigin({ origin, isolated: true, snapshot: 'validated' });
  const started = new Date().toISOString();
  const roundTrips = await ping().catch(() => []);
  const downloads = [];
  for (let i = 0; i < 3; i++) {
    const start = performance.now();
    let status = null;
    let bytes = 0;
    let reason;
    try {
      const get = origin.startsWith('https:') ? httpsGet : httpGet;
      const response = await new Promise((resolve, reject) => {
        get(`${origin}/pr02-1mib.bin?probe=${randomUUID()}`, {
          headers: { 'Cache-Control': 'no-cache', 'Accept-Encoding': 'identity' },
          agent: false, signal: AbortSignal.timeout(10000)
        }, resolve).on('error', reject);
      });
      status = response.statusCode;
      if (status !== 200 || !['identity', undefined].includes(response.headers['content-encoding'])) {
        response.destroy();
        reason = 'File must return an uncompressed 200 without redirects.';
      } else {
        for await (const chunk of response) {
          bytes += chunk.length;
          if (bytes > 1048576) break;
        }
      }
    } catch { reason = 'Download failed or timed out.'; }
    const ms = performance.now() - start;
    downloads.push({ status, bytes, ms, mbps: bytes * 8 / ms / 1000, ...(reason && { reason }) });
  }
  return { started, roundTrips, downloads };
}

function prerequisite({ control, completion }, row) {
  if (['create', 'edit'].includes(row)) {
    return completion === 'synchronous-200-etag' ? null : 'No approved completed-write marker';
  }
  if (!isId(control?.planId)) return 'Missing control plan';
  const text = value => typeof value === 'string' && value.trim();
  if (row === 'card') return text(control.title) && text(control.status) ? null : 'Missing card controls';
  const expected = control[row.split('-')[0]];
  const valid = row === 'dashboard' ? Array.isArray(expected) && expected.length === 3 && expected.every(text)
    : Array.isArray(expected) && expected.length && expected.every(pair =>
      Array.isArray(pair) && pair.length === 2 && pair.every(text));
  return valid ? null : 'Missing expected first page or dashboard controls';
}

export async function performanceSeries(config, probe, perform) {
  const rows = [];
  const drafts = new Map();
  const created = new Set();
  // Read before writing so that the new equivalent drafts cannot displace the control season.
  const order = ['card', 'tasks', 'incidents', 'dashboard', 'tasks-screen', 'incidents-screen', 'create', 'edit'];
  for (const id of order) {
    const row = matrix.find(item => item.id === id);
    const reason = prerequisite(config, id);
    if (reason) {
      rows.push({ ...row, verdict: 'BLOCKED', reason, attempts: [] });
      continue;
    }
    rows.push(await measureRow(row, probe, async ({ index }) => {
      const actionId = randomUUID();
      const editId = id === 'edit' ? drafts.get(index) : undefined;
      if (id === 'edit' && !editId) return { actionId, outcome: 'BLOCKED', reason: 'Missing new equivalent draft' };
      const result = await perform(id, actionId, editId);
      if (id === 'create' && result.outcome === 'PASS') {
        if (!result.objectId || created.has(result.objectId)) {
          return { ...result, outcome: 'FAIL', reason: 'No unique object ID' };
        }
        created.add(result.objectId);
        drafts.set(index, result.objectId);
      }
      return { ...result, actionId };
    }));
  }
  return { case: 'TC-21-7', snapshot: config.snapshot,
    rows: matrix.map(({ id }) => rows.find(row => row.id === id)), verdict: verdict(rows.map(row => row.verdict)) };
}
