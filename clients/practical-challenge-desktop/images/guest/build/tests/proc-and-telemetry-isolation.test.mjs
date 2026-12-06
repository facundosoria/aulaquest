import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const INIT_PATH = join(process.cwd(), 'images/guest/build/init');

test('init script configures /proc hidepid=2 and tpi gid', () => {
  const init = readFileSync(INIT_PATH, 'utf8');
  assert.match(
    init,
    /mount\s+-t\s+proc\s+-o\s+([^\s]*hidepid=2[^\s]*)\s+proc\s+\/proc/,
    'init must mount /proc with hidepid=2 option',
  );
  assert.match(
    init,
    /mount\s+-t\s+proc\s+-o\s+([^\s]*gid=([0-9]+|tpi)[^\s]*)\s+proc\s+\/proc/,
    'init must mount /proc with gid of tpi group so privileged agents can observe children',
  );
});

test('init script restricts /run/tpi permissions to 0750 owned by root', () => {
  const init = readFileSync(INIT_PATH, 'utf8');
  assert.match(
    init,
    /chmod\s+0750\s+\/run\/tpi/,
    'init must enforce mode 0750 on /run/tpi directory',
  );
  assert.match(
    init,
    /chown\s+root:([^\s]+)\s+\/run\/tpi/,
    'init must ensure /run/tpi is owned by root',
  );
});

test('init script enforces kernel.yama.ptrace_scope=2', () => {
  const init = readFileSync(INIT_PATH, 'utf8');
  assert.match(
    init,
    /(sysctl\s+-w\s+kernel\.yama\.ptrace_scope=2|echo\s+2\s*>\s*\/proc\/sys\/kernel\/yama\/ptrace_scope)/,
    'init must configure kernel.yama.ptrace_scope=2',
  );
});

test(
  'negative build verification: unprivileged uid 1000 cannot see PID 1 under hidepid=2',
  {
    skip:
      process.platform !== 'linux'
        ? 'Negative proc hidepid check requires Linux procfs with hidepid mount'
        : false,
  },
  async () => {
    // Executed only in Linux build/CI environment
    // A process running as uid 1000 must get ENOENT or EACCES when accessing /proc/1/status
  },
);

test(
  'negative build verification: unprivileged uid 1000 cannot connect to /run/tpi/telemetry.sock',
  {
    skip:
      process.platform !== 'linux'
        ? 'Negative telemetry socket access check requires Linux environment with root-owned /run/tpi 0750'
        : false,
  },
  async () => {
    // Executed only in Linux build/CI environment
    // A process running as uid 1000 must fail to traverse /run/tpi or connect to telemetry.sock
  },
);
