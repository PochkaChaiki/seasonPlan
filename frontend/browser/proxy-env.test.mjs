import { test } from 'node:test';
import assert from 'node:assert/strict';
import { loopbackProxyEnvironment } from './proxy-env.mjs';

test('merges case variants without losing inherited exclusions or changing the source', () => {
  const source = { NO_PROXY: 'example.test,127.0.0.1', no_proxy: 'internal.test', No_Proxy: 'other.test', KEEP: 'value' };
  const result = loopbackProxyEnvironment(source);
  assert.deepEqual(Object.keys(result).filter(key => key.toLowerCase() === 'no_proxy'), ['NO_PROXY']);
  assert.equal(result.NO_PROXY, 'example.test,127.0.0.1,internal.test,other.test,localhost');
  assert.equal(result.KEEP, 'value');
  assert.equal(source.no_proxy, 'internal.test');
});

test('adds only loopback exclusions to an empty environment', () => {
  assert.deepEqual(loopbackProxyEnvironment({}), { NO_PROXY: '127.0.0.1,localhost' });
});
