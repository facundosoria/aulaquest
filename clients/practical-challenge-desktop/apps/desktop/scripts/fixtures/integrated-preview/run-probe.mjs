/** External total deadline: node run-probe.mjs <electron|node> <bundled-probe-path>. */
import { spawn, execFileSync } from 'node:child_process';
import { createRequire } from 'node:module';

const [runtime, bundle] = process.argv.slice(2);
if (!['electron', 'node'].includes(runtime) || !bundle) {
  console.error('Usage: node run-probe.mjs <electron|node> <bundled-probe-path>');
  process.exit(2);
}
const reportBlocked = (reason) =>
  console.log(
    JSON.stringify({
      schema: 'tpi.integrated-preview-probe/v1',
      acceptance: Object.fromEntries(
        [
          ...Array.from({ length: 20 }, (_, index) => `A${String(index + 1).padStart(2, '0')}`),
          ...['M01', 'M02', 'M03', 'M04', 'M05', 'M06', 'M07'],
        ].map((id) => [id, { status: 'blocked', evidence: [reason] }]),
      ),
    }),
  );
let executable = process.execPath;
try {
  if (runtime === 'electron') executable = createRequire(import.meta.url)('electron');
} catch (error) {
  reportBlocked(`Electron unavailable: ${String(error)}`);
  process.exit(2);
}
const child = spawn(executable, [bundle], { stdio: 'inherit' });
const timer = setTimeout(() => {
  reportBlocked(
    'External total probe deadline exceeded; terminating only this probe process tree.',
  );
  if (child.pid) {
    if (process.platform === 'win32') {
      try {
        execFileSync('taskkill.exe', ['/pid', String(child.pid), '/t', '/f'], {
          timeout: 3_000,
          stdio: 'ignore',
        });
      } catch {
        child.kill('SIGKILL');
      }
    } else child.kill('SIGKILL');
  }
  process.exit(1);
}, 95_000);
child.once('error', (error) => {
  clearTimeout(timer);
  reportBlocked(String(error));
  process.exitCode = 2;
});
child.once('exit', (code) => {
  clearTimeout(timer);
  process.exitCode = code ?? 1;
});
