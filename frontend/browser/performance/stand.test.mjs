import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { once } from 'node:events';
import { performanceSeries, localOrigin, networkProbe, browserProfile } from './stand.mjs';

const origin = 'http://127.0.0.1:4175';
const config = { isolated: true, snapshot: 'control-v1', origin,
  control: { planId: '11111111-1111-4111-8111-111111111111', title: 'Весна', status: 'Активен',
    tasks: [['Rain', 'Готово']], incidents: [['Cold', 'Открыт']], dashboard: ['Cold', 'Rain', '18 °C'] } };
const dimensions = { screenWidth: 1920, screenHeight: 1080, width: 1920, height: 960,
  dpr: 1, scale: 1, maximized: true };
const network = async () => ({ roundTrips: Array(20).fill(1), downloads: Array(3).fill({ bytes: 1048576, ms: 10 }) });

test('TC-21-7: require explicit isolation, snapshot and unscaled maximized Chrome viewport', () => {
  assert.equal(localOrigin(config), origin);
  for (const change of [{ isolated: false }, { snapshot: '' }, { origin: 'https://example.com' },
    { origin: 'http://127.0.0.1:4175@other.test' }, { origin: origin + '/external' }]) {
    assert.throws(() => localOrigin({ ...config, ...change }));
  }
  assert.equal(browserProfile(dimensions, dimensions), true);
  for (const change of [{ height: 800 }, { screenWidth: 1280 }, { scale: 1.2 }, { maximized: false }, { dpr: 2 }]) {
    assert.equal(browserProfile({ ...dimensions, ...change }, dimensions), false);
  }
});

test('TC-21-7: three independent 1 MiB downloads without caching or redirects', async () => {
  let requests = 0;
  let redirect = false;
  const server = createServer((req, res) => {
    requests++;
    assert.equal(req.headers['cache-control'], 'no-cache');
    assert.equal(req.url.split('?')[0], '/pr02-1mib.bin');
    if (redirect) res.writeHead(302, { Location: '/unused' }).end();
    else res.end(Buffer.alloc(1048576));
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  try {
    const sample = await networkProbe(`http://127.0.0.1:${server.address().port}`, async () => Array(20).fill(1));
    assert.equal(requests, 3);
    assert.ok(sample.downloads.every(row => row.bytes === 1048576 && row.ms > 0));
    redirect = true;
    const failed = await networkProbe(`http://127.0.0.1:${server.address().port}`, async () => Array(20).fill(1));
    assert.equal(requests, 6);
    assert.deepEqual(failed.downloads.map(row => row.status), [302, 302, 302]);
    assert.ok(failed.downloads.every(row => row.reason && row.bytes === 0));
  } finally { server.close(); }
});

test('TC-21-7: a missing completion contract blocks both writes, not available read rows', async () => {
  const run = await performanceSeries(config, network, async row => {
    assert.ok(!['create', 'edit'].includes(row));
    return { outcome: 'PASS', ms: 10 };
  });
  assert.equal(run.verdict, 'BLOCKED');
  assert.deepEqual(run.rows.filter(row => row.verdict === 'BLOCKED').map(row => row.id), ['create', 'edit']);
});

test('TC-21-7: use 23 distinct equivalent drafts; no write attempt can reuse an existing ID', async () => {
  const actions = new Set();
  const edited = new Set();
  const run = await performanceSeries({ ...config, completion: 'synchronous-200-etag' }, network,
    async (row, action, id) => {
      assert.ok(!actions.has(action));
      actions.add(action);
      if (row === 'edit') { assert.ok(id); edited.add(id); }
      return { outcome: 'PASS', ms: 10, objectId: row === 'create' ? action : id };
    });
  assert.equal(run.verdict, 'PASS');
  assert.equal(actions.size, 8 * 23);
  assert.equal(edited.size, 23);
  const duplicate = await performanceSeries({ ...config, completion: 'synchronous-200-etag' }, network,
    async () => ({ outcome: 'PASS', ms: 10, objectId: 'same' }));
  assert.equal(duplicate.verdict, 'FAIL');
});
