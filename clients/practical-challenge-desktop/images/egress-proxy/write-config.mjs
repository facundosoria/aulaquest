// One-shot helper: writes the session client/proxy config into the config volume. The app runs it
// in a throwaway container (the proxy and the toolchains mount the volume read-only), so the
// allowlist reaches the proxy as a file and never as environment.
// Usage: node write-config.mjs <file-name> <content> [<file-name> <content> ...]
import { chmodSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { POLICY_VERSION } from './policy.mjs';

const DIRECTORY = '/etc/egress';
const SAFE_NAME = /^[a-z0-9][a-z0-9.-]*$/;

const args = process.argv.slice(2);
if (args.length === 0 || args.length % 2 !== 0) {
  process.stderr.write('write-config: expected <file-name> <content> pairs\n');
  process.exit(1);
}
for (let i = 0; i < args.length; i += 2) {
  const name = args[i];
  const content = args[i + 1];
  try {
    if (!SAFE_NAME.test(name)) throw new Error(`unsafe file name "${name}"`);
    if (name === 'policy.json') {
      const parsed = JSON.parse(content);
      if (parsed === null || typeof parsed !== 'object' || parsed.version !== POLICY_VERSION) {
        throw new Error(`expected a version ${POLICY_VERSION} policy object`);
      }
    }
    const target = join(DIRECTORY, name);
    writeFileSync(target, content);
    chmodSync(target, 0o444);
  } catch (error) {
    process.stderr.write(`write-config: ${error.message}\n`);
    process.exit(1);
  }
}
