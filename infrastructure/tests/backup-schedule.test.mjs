import assert from 'node:assert/strict';
import { test } from 'node:test';
import { checkSchedule } from './backup-schedule.mjs';

const at = (hours, ms = 0) => new Date(Date.UTC(2030, 2, 1, hours, 0, 0, ms)).toISOString();
const window = { start: at(0), end: at(24), precisionMs: 1000 };
const success = hour => ({ id: `scheduled-${hour}`, kind: 'scheduled', completedAt: at(hour) });
const segment = (hours, from = -4, through = 28) => ({
  from: at(from), through: at(through), successes: hours.map(success)
});
function check(...segments) {
  return checkSchedule({ ...window, segments });
}

test('TC-17-5: exactly four hours is valid; include both edges and retain the IDs', () => {
  const result = check(segment([26, 22, 18, 14, 10, 6, 2, -2]));
  assert.equal(result.verdict, 'PASS');
  assert.deepEqual(result.checkedIds, [-2, 2, 6, 10, 14, 18, 22, 26].map(hour => success(hour).id));
  assert.equal(check(segment([0, 4, 8, 12, 16, 20, 24], 0, 24)).verdict, 'PASS');
});

test('TC-17-5: manual backups cannot close a gap in scheduled completions', () => {
  const log = segment([0, 4, 8, 12, 16, 20, 24]);
  log.successes[2].kind = 'manual';
  const result = check(log);
  assert.equal(result.verdict, 'FAIL');
  assert.deepEqual(result.gap, { from: at(4), through: at(12) });
});

test('TC-17-5: no next success is needed to prove an overdue backup', () => {
  const log = segment([0, 4, 8, 12, 16, 20], 0, 24);
  assert.equal(check(log).verdict, 'BLOCKED');
  log.through = at(24, 1000);
  assert.equal(check(log).verdict, 'FAIL');
  const startup = segment([], 0, 5);
  assert.equal(check(startup).verdict, 'BLOCKED');
  assert.equal(check({ ...startup, enabledAt: at(0) }).verdict, 'FAIL');
});

test('TC-17-5: an unobserved edge or journal gap blocks a pass but not an established failure', () => {
  assert.equal(check(segment([2, 6, 10, 14, 18, 22, 26])).verdict, 'BLOCKED');
  const left = segment([0, 4, 8], 0, 10);
  assert.equal(check(left, segment([12, 16, 20, 24], 11, 24)).verdict, 'BLOCKED');
  assert.equal(check(left, segment([12, 17], 11, 18)).verdict, 'FAIL');
  assert.equal(check(segment([-3, 2, 6, 10, 14, 18, 22, 26])).verdict, 'FAIL');
});

test('TC-17-5: respect the observation deadline and reject short windows or ambiguous IDs', () => {
  const log = segment([0, 4, 8, 12, 16, 20, 23, 31], 0, 32);
  assert.deepEqual(check(log).gap, { from: at(23), through: at(28, 1000) });
  assert.throws(() => checkSchedule({ ...window, end: at(23), segments: [log] }), /window/);
  log.successes[1].id = log.successes[0].id;
  assert.throws(() => check(log), /backup/);
});
