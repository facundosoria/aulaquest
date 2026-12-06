/** One-command local preview. Ctrl+C stops both child processes. */
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const env = {
  ...process.env,
  MOCK_AUTH_PORT: '8398',
  CREATE_CHALLENGE_PREVIEW: '1',
  PRACTICAL_AUTHORING_MOCK: '1',
};
const mock = spawn(process.execPath, ['mock-server/server.mjs'], {
  cwd: root,
  env,
  stdio: 'inherit',
});
const front = spawn(
  process.execPath,
  [
    'node_modules/@angular/cli/bin/ng.js',
    'serve',
    '--host',
    '127.0.0.1',
    '--port',
    '4398',
    '--proxy-config',
    'proxy.conf.practical-mock.cjs',
  ],
  { cwd: root, env, stdio: 'inherit' },
);

function stop() {
  mock.kill();
  front.kill();
}
process.once('SIGINT', stop);
process.once('SIGTERM', stop);
mock.once('error', error => {
  process.stderr.write(`${error.message}\n`);
  stop();
});
front.once('error', error => {
  process.stderr.write(`${error.message}\n`);
  stop();
});
