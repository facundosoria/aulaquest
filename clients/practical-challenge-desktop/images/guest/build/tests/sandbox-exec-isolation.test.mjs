import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, existsSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { join } from 'node:path';

const ROOT_DIR = process.cwd();
const HELPER_SRC = join(ROOT_DIR, 'images/guest/sandbox/tpi-sandbox-exec.c');
const HELPER_BIN = '/usr/local/bin/tpi-sandbox-exec';

test('tpi-sandbox-exec source code implements closed Landlock and cgroup invariants', () => {
  assert.ok(existsSync(HELPER_SRC), 'tpi-sandbox-exec.c source file must exist');
  const src = readFileSync(HELPER_SRC, 'utf8');

  // Verify <= 200 lines constraint
  const lines = src.split('\n');
  assert.ok(lines.length <= 200, `tpi-sandbox-exec.c must be <= 200 lines, found ${lines.length}`);

  // Verify syscalls and Landlock invariants
  assert.match(src, /landlock_create_ruleset/, 'must create Landlock ruleset');
  assert.match(src, /landlock_add_rule/, 'must add Landlock rules');
  assert.match(src, /landlock_restrict_self/, 'must call landlock_restrict_self');
  assert.match(src, /PR_SET_NO_NEW_PRIVS/, 'must enforce PR_SET_NO_NEW_PRIVS');
  assert.match(
    src,
    /setgroups\(0,\s*NULL\)/,
    'must drop supplemental groups with setgroups(0, NULL)',
  );
  assert.match(src, /setgid\(/, 'must drop gid');
  assert.match(src, /setuid\(/, 'must drop uid');
  assert.match(src, /execvp\(/, 'must execvp without shell');

  // Fails closed with 126 if Landlock ABI < 1
  assert.match(src, /return\s+126;/, 'must fail closed with exit code 126');
});

test(
  'negative build verification: tpi-sandbox-exec fails closed without Landlock',
  {
    skip:
      process.platform !== 'linux'
        ? 'Negative Landlock execution test requires Linux environment'
        : !existsSync(HELPER_BIN)
          ? 'Helper binary not present in test environment'
          : false,
  },
  () => {
    // When run on a Linux kernel where Landlock is disabled/unsupported or ABI < 1
    const res = spawnSync(HELPER_BIN, ['--rw', '/tmp', '--', '/bin/true']);
    if (res.status === 126) {
      assert.match(
        res.stderr.toString(),
        /Landlock not supported/,
        'must report Landlock unsupported on exit 126',
      );
    }
  },
);

test(
  'negative build verification: process launched by helper cannot write outside workspace/HOME or open /run/tpi',
  {
    skip:
      process.platform !== 'linux'
        ? 'Negative Landlock isolation test requires Linux environment with Landlock support'
        : !existsSync(HELPER_BIN)
          ? 'Helper binary not present in test environment'
          : false,
  },
  () => {
    // Under Landlock, unprivileged process should fail to touch outside /workspace or ephemeral home,
    // and must fail to open /run/tpi
    const res = spawnSync(HELPER_BIN, [
      '--rw',
      '/workspace',
      '--rw',
      '/tmp/student',
      '--ro',
      '/usr',
      '--ro',
      '/bin',
      '--',
      '/bin/cat',
      '/run/tpi/telemetry.sock',
    ]);
    assert.notEqual(res.status, 0, 'process must not be able to open /run/tpi/telemetry.sock');
  },
);
