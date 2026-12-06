/**
 * Integration test of the automatic commit against a REAL Docker daemon and the REAL IDE image
 * (`tpi-ide:dev`): a git that hangs (a clean filter the student configured in `.git/config`) must be
 * killed INSIDE the container when the deadline hits, not just abandoned by the `docker exec` client.
 * It skips cleanly when no daemon answers or the image is not built (`npm run ide:build`).
 *
 * Run it with `npm run test:integration`. Safety: the container and its label carry a per-run id and
 * teardown removes only that container.
 */
import { randomBytes } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { commitWorkingTree, createContainerGitRunner } from './workspace-commit';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';

const IMAGE = 'tpi-ide:dev';
const WORKSPACES = '/tmp/workspaces';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const imageReady =
  reachable && (await runCommand('docker', ['image', 'inspect', IMAGE])).exitCode === 0;
if (!imageReady) {
  console.warn(
    '[integration] No Docker daemon or no tpi-ide:dev image (run "npm run ide:build"): skipping the automatic commit tests.',
  );
}

const session = `tpiwc${randomBytes(3).toString('hex')}`;
const engine = createDockerEngine(deps);

/** One shell script as the student (uid 1000), like the app does. */
const asStudent = (script: string): Promise<string> =>
  docker('exec', '--user', '1000:1000', session, '/bin/sh', '-c', script);

/** A repository with one commit (`a.txt` = base) in a fresh directory, plus extra setup commands. */
async function initWorkspace(name: string, extra: readonly string[] = []): Promise<string> {
  const path = `${WORKSPACES}/${name}`;
  await asStudent(
    [
      `mkdir -p ${path} && cd ${path}`,
      'git init -q -b main',
      'echo base > a.txt',
      'git add -A',
      'git -c user.name=s -c user.email=s@example.invalid commit -q -m base',
      ...extra,
    ].join(' && '),
  );
  return path;
}

const containerRunner = (timeoutMs?: number) =>
  createContainerGitRunner({
    engine,
    containerId: session,
    sessionId: session,
    ...(timeoutMs === undefined ? {} : { timeoutMs }),
  });

describe.skipIf(!imageReady)('automatic commit inside the real image', () => {
  beforeAll(async () => {
    await docker(
      'run',
      '--detach',
      '--name',
      session,
      '--label',
      `tpi.session=${session}`,
      '--entrypoint',
      '/bin/sleep',
      IMAGE,
      '900',
    );
  });

  afterAll(async () => {
    await docker('rm', '--force', session).catch(() => undefined);
  });

  it('commits end to end with the shipped argv as uid 1000 and leaves the real index on the new HEAD', async () => {
    // Partial staging: `staged` is in the index, `solution` is in the working directory.
    const path = await initWorkspace('happy', [
      'echo staged > a.txt',
      'git add a.txt',
      'echo solution > a.txt',
      'echo new > b.txt',
    ]);
    const before = (await asStudent(`cd ${path} && git rev-parse HEAD`)).trim();

    await expect(commitWorkingTree(containerRunner(), { workspace: path })).resolves.toEqual({
      kind: 'committed',
    });

    const inside = async (script: string): Promise<string> =>
      (await asStudent(`cd ${path} && ${script}`)).trim();
    expect(await inside('git rev-parse HEAD^')).toBe(before);
    expect(await inside('git show HEAD:a.txt')).toBe('solution');
    expect(await inside('git show HEAD:b.txt')).toBe('new');
    // The real index matches the new HEAD: nothing staged, nothing modified, no reversals.
    expect(await inside('git status --porcelain')).toBe('');
    expect(await inside('git diff --cached --name-only')).toBe('');
    expect(await inside(`ls /tmp | /bin/grep -c 'tpi-submit' || true`)).toBe('0');
  });

  it('refuses an empty nested repository with the nested-repository outcome', async () => {
    const path = await initWorkspace('empty-nested', [
      'git init -q -b main sub',
      'echo new > b.txt',
    ]);
    const before = (await asStudent(`cd ${path} && git rev-parse HEAD`)).trim();

    await expect(commitWorkingTree(containerRunner(), { workspace: path })).resolves.toEqual({
      kind: 'failed',
      reason: 'nested-repository',
    });

    expect((await asStudent(`cd ${path} && git rev-parse HEAD`)).trim()).toBe(before);
  });

  it('kills a hung git inside the container and does not block the next submit', async () => {
    const path = await initWorkspace('hung', [
      // The student's own configuration: a clean filter that never returns.
      "echo '* filter=hang' > .gitattributes",
      "git config filter.hang.clean 'sleep 600; cat'",
      'echo solution > a.txt',
    ]);

    const startedAt = Date.now();
    await expect(commitWorkingTree(containerRunner(8_000), { workspace: path })).resolves.toEqual({
      kind: 'failed',
      reason: 'commit-failed',
    });
    // The container-side deadline (7.2 s) fired, not a 600 s sleep.
    expect(Date.now() - startedAt).toBeLessThan(30_000);

    // Nothing of the hung submit lives on in the container, and no throw-away index is left behind.
    const count = async (script: string): Promise<string> => (await asStudent(script)).trim();
    expect(
      await count(
        "for f in /proc/[0-9]*/cmdline; do /usr/bin/tr '\\0' ' ' < $f 2>/dev/null; echo; done | /bin/grep -c 'sleep [6]00' || true",
      ),
    ).toBe('0');
    expect(await count(`ls /tmp | /bin/grep -c 'tpi-submit' || true`)).toBe('0');

    // Manual git works (it would fail on a stale index.lock) and the next submit succeeds once the
    // student's filter is gone.
    await asStudent(`cd ${path} && git config --unset filter.hang.clean`);
    await asStudent(`cd ${path} && git add -A && git reset -q`);
    await expect(commitWorkingTree(containerRunner(), { workspace: path })).resolves.toEqual({
      kind: 'committed',
    });
    expect((await asStudent(`cd ${path} && git show HEAD:a.txt`)).trim()).toBe('solution');
  }, 90_000);
});
