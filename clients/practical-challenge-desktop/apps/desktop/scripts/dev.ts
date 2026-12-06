/**
 * `npm run dev` for the desktop app: starts `electron-vite dev`. On Linux, when Electron's
 * `chrome-sandbox` helper is not root-owned with the setuid bit, Chromium aborts before opening a
 * window, so this adds `--noSandbox` (development only) and says why. Elsewhere it changes nothing.
 * Extra arguments are passed through to `electron-vite dev`.
 */
import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import { dirname, join } from 'node:path';
import { electronSandboxHelper } from './support/electron-sandbox';
import { SANDBOX_FIX_HINT, exitStatusOf, needsNoSandbox } from '../src/main/linux-sandbox';

const require = createRequire(import.meta.url);

const args = process.argv.slice(2);
if (
  !args.includes('--noSandbox') &&
  needsNoSandbox({ platform: process.platform, sandbox: electronSandboxHelper(import.meta.url) })
) {
  args.push('--noSandbox');
  console.log(
    "[dev] Electron's chrome-sandbox is not owned by root with mode 4755, so Chromium would abort " +
      'on start. Running with --noSandbox (development only).',
  );
  console.log(`[dev] ${SANDBOX_FIX_HINT}`);
}

const cli = join(dirname(require.resolve('electron-vite/package.json')), 'bin/electron-vite.js');
const child = spawn(process.execPath, [cli, 'dev', ...args], { stdio: 'inherit' });
for (const signal of ['SIGINT', 'SIGTERM'] as const) {
  process.on(signal, () => child.kill(signal));
}
child.on('exit', (code, signal) => {
  process.exit(exitStatusOf(code, signal));
});
