import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const path = name => fileURLToPath(new URL(name, import.meta.url));
const cli = (...args) => spawnSync(process.execPath, [path('cli.mjs'), ...args], { encoding: 'utf8' });

test('TC-21-7 CLI explains prerequisites and exit codes without starting a browser', () => {
  const result = cli('--help');
  assert.equal(result.status, 0, result.stderr);
  for (const word of ['snapshot', 'fixture', 'pr02-1mib.bin', 'PERFORMANCE_USER', 'PERFORMANCE_PASSWORD',
    '0 PASS', '1 FAIL', '2 BLOCKED']) assert.ok(result.stdout.includes(word), word);
});

test('TC-21-7 CLI is opt-in and returns eight blocked rows without logging input or secrets', () => {
  for (const args of [[], [path('input.example.json')], ['--live', path('input.example.json')],
    ['--live', 'not-an-input.json']]) {
    const result = cli(...args);
    assert.equal(result.status, 2);
    assert.equal(result.stderr, '');
    const report = JSON.parse(result.stdout);
    assert.deepEqual([report.case, report.verdict, report.rows.length], ['TC-21-7', 'BLOCKED', 8]);
    assert.ok(report.rows.every(row => row.verdict === 'BLOCKED' && row.attempts.length === 0));
  }
});
