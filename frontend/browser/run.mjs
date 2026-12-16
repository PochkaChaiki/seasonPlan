import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { loopbackProxyEnvironment } from './proxy-env.mjs';

// Node can capture proxy settings at startup. Set loopback exclusions before
// starting the runner; preserve all other inherited proxy configuration.
const env = loopbackProxyEnvironment(process.env);
const cli = fileURLToPath(import.meta.resolve('@playwright/test/cli'));
const result = spawnSync(process.execPath, [cli, 'test', ...process.argv.slice(2)], {
  env, stdio: 'inherit'
});
if (result.error) throw result.error;
process.exitCode = result.status ?? 1;
