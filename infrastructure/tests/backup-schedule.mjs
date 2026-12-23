// TC-17-5, TestPlan_solo В.4: interval evidence only. Restore must be assessed separately.
// node infrastructure/tests/backup-schedule.mjs <journal.json>
// Reconcile the schedule and time zone with the operations log first. Supply UTC timestamps:
// { start, end, precisionMs, segments: [{ from, through, enabledAt?, successes: [
//   { id, kind: 'scheduled' | 'manual', completedAt } ] }] }
// Each segment is a continuous, complete part of the journal. Split at every missing section.
// enabledAt is the known start of scheduled backups, NOT the first line of the log.
import { readFile } from 'node:fs/promises';

const limit = 4 * 60 * 60 * 1000;
const utc = time => new Date(time).toISOString();
function time(value) {
  const ms = Date.parse(value);
  if (!Number.isFinite(ms) || !value.endsWith('Z')) throw new Error('Expected a UTC timestamp');
  return ms;
}

export function checkSchedule({ start, end, precisionMs, segments }) {
  const left = time(start);
  const right = time(end);
  if (right - left < 6 * limit || !Number.isSafeInteger(precisionMs) || precisionMs <= 0) {
    throw new Error('Require a window of at least 24 hours and the journal precision in ms');
  }
  const deadline = right + limit + precisionMs;
  const ids = new Set();
  let verdict = 'BLOCKED';
  const checkedIds = [];
  for (const { from, through, enabledAt, successes } of segments) {
    const first = time(from);
    const last = time(through);
    if (last < first) throw new Error('Invalid journal segment');
    const scheduled = [];
    for (const { id, kind, completedAt } of successes) {
      const at = time(completedAt);
      if (at < first || at > last || typeof id !== 'string' || !id.trim() || ids.has(id)
          || !['scheduled', 'manual'].includes(kind)) throw new Error('Invalid backup evidence');
      ids.add(id);
      if (kind === 'scheduled' && at <= deadline) scheduled.push({ id, at });
    }
    scheduled.sort((a, b) => a.at - b.at);
    const preceding = scheduled.findLastIndex(row => row.at <= left);
    const records = scheduled.slice(Math.max(0, preceding));
    const enabled = enabledAt == null ? null : time(enabledAt);
    let previous = enabled !== null && enabled >= first ? enabled : null;
    // The final boundary can prove an outage, but never takes the place of a successful copy.
    for (const { at, id } of [...records, { at: Math.min(last, deadline) }]) {
      if (id) checkedIds.push(id);
      if (previous !== null && previous < right && at > left && at - previous > limit) {
        return { verdict: 'FAIL', checkedIds, gap: { from: utc(previous), through: utc(at) } };
      }
      if (at >= right) {
        if (id && preceding >= 0) verdict = 'PASS';
        break;
      }
      previous = at;
    }
  }
  return { verdict, checkedIds };
}

if (import.meta.main) {
  try {
    const result = checkSchedule(JSON.parse(await readFile(process.argv[2], 'utf8')));
    console.log(JSON.stringify({ case: 'TC-17-5', check: 'scheduled intervals', ...result }));
    process.exitCode = { PASS: 0, FAIL: 1, BLOCKED: 2 }[result.verdict];
  } catch {
    console.error('TC-17-5 BLOCKED: missing or invalid schedule evidence.');
    process.exitCode = 2;
  }
}
