// Windows environment keys are case-insensitive. Emit one key so child-process
// deduplication cannot discard exclusions inherited under another spelling.
export function loopbackProxyEnvironment(source) {
  const env = { ...source };
  const exclusions = [];
  for (const key of Object.keys(env)) {
    if (key.toLowerCase() !== 'no_proxy') continue;
    exclusions.push(...(env[key] ?? '').split(',').map(value => value.trim()).filter(Boolean));
    delete env[key];
  }
  env.NO_PROXY = [...new Set([...exclusions, '127.0.0.1', 'localhost'])].join(',');
  return env;
}
