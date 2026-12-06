import { execFile } from 'node:child_process';
import {
  mkdir,
  mkdtemp,
  readFile,
  readdir,
  realpath,
  rm,
  symlink,
  writeFile,
} from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { promisify } from 'node:util';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { assertAttachAllowed } from '@tpi/core';
import {
  AUTOMATIC_COMMIT_MESSAGE,
  MAX_ATTACH_COMMAND_ARGS,
  SUBMISSION_MAX_BYTES,
  SUBMISSION_MAX_FILES,
  commitWorkingTree,
  containerCommand,
  createContainerGitRunner,
  type GitInvocation,
  type GitRun,
  type GitRunResult,
} from './workspace-commit';

const exec = promisify(execFile);
const posix = (path: string): string => path.replaceAll('\\', '/');

/**
 * Real git against a temp directory, with the same invocation the container would get. The cleanup
 * (`rm`) is done on the host and the process check (`sh`) always finds nothing left.
 */
function realRunner(extraEnv: Record<string, string> = {}): GitRun {
  return async (invocation: GitInvocation): Promise<GitRunResult> => {
    const done = (code: number, stdout = '', stderr = ''): GitRunResult => ({
      code,
      stdout,
      stderr,
      truncated: false,
    });
    if (invocation.program === '/bin/rm') {
      await Promise.all(invocation.args.slice(2).map((path) => rm(path, { force: true })));
      return done(0);
    }
    if (invocation.program === '/bin/sh') return done(0);
    try {
      const result = await exec('git', [...invocation.args], {
        env: {
          ...invocation.env,
          ...extraEnv,
          PATH: process.env['PATH'] ?? '',
          SYSTEMROOT: process.env['SYSTEMROOT'] ?? '',
        },
        maxBuffer: 64 * 1024 * 1024,
      });
      return done(0, result.stdout, result.stderr);
    } catch (error) {
      const failure = error as { code?: number | string; stdout?: string; stderr?: string };
      return done(
        typeof failure.code === 'number' ? failure.code : 1,
        failure.stdout ?? '',
        failure.stderr ?? '',
      );
    }
  };
}

/** The real runner, except that the git commands in `failing` answer with `code` without running. */
function failingRunner(failing: readonly string[], code = 128): GitRun {
  const real = realRunner();
  return (invocation) =>
    invocation.program === undefined && invocation.args.some((arg) => failing.includes(arg))
      ? Promise.resolve({ code, stdout: '', stderr: 'fatal: boom', truncated: false })
      : real(invocation);
}

async function git(cwd: string, ...args: string[]): Promise<string> {
  const result = await exec('git', args, {
    cwd,
    env: {
      PATH: process.env['PATH'] ?? '',
      SYSTEMROOT: process.env['SYSTEMROOT'] ?? '',
      GIT_CONFIG_GLOBAL: '/dev/null',
      GIT_CONFIG_SYSTEM: '/dev/null',
      GIT_AUTHOR_NAME: 'Test',
      GIT_AUTHOR_EMAIL: 'test@example.invalid',
      GIT_COMMITTER_NAME: 'Test',
      GIT_COMMITTER_EMAIL: 'test@example.invalid',
    },
  });
  return result.stdout.trim();
}

let dir: string;
let workspace: string;
/** Where the throw-away index of the submission lives on the host (it is `/tmp` in the container). */
let tempDir: string;
/** Files some tests have to put next to the workspace, in the shared tmpdir: removed after each test. */
let strays: string[] = [];
const stray = (path: string): string => {
  strays.push(path);
  return path;
};

beforeEach(async () => {
  dir = await realpath(await mkdtemp(join(tmpdir(), 'tpi-commit-')));
  workspace = dir.replaceAll('\\', '/');
  tempDir = await realpath(await mkdtemp(join(tmpdir(), 'tpi-commit-index-')));
  await git(dir, 'init', '-q', '-b', 'main');
  await writeFile(join(dir, 'kept.txt'), 'kept\n');
  await writeFile(join(dir, 'removed.txt'), 'removed\n');
  await git(dir, 'add', '-A');
  await git(dir, 'commit', '-q', '-m', 'student commit');
});

afterEach(async () => {
  await rm(dir, { recursive: true, force: true });
  await rm(tempDir, { recursive: true, force: true });
  await Promise.all(strays.map((path) => rm(path, { recursive: true, force: true })));
  strays = [];
});

const run = (runner: GitRun = realRunner()) =>
  commitWorkingTree(runner, { workspace, tempDir: tempDir.replaceAll('\\', '/') });

describe('automatic commit of the working tree (real git)', () => {
  it('commits modified, new and deleted files on top of the student HEAD', async () => {
    const before = await git(dir, 'rev-parse', 'HEAD');
    await writeFile(join(dir, 'kept.txt'), 'changed\n');
    await writeFile(join(dir, 'new.txt'), 'new\n');
    await rm(join(dir, 'removed.txt'));

    await expect(run()).resolves.toEqual({ kind: 'committed' });

    expect(await git(dir, 'rev-parse', 'HEAD^')).toBe(before);
    expect((await git(dir, 'ls-tree', '-r', '--name-only', 'HEAD')).split('\n').sort()).toEqual([
      'kept.txt',
      'new.txt',
    ]);
    expect(await git(dir, 'show', 'HEAD:kept.txt')).toBe('changed');
    expect(await git(dir, 'status', '--porcelain')).toBe('');
    expect(await git(dir, 'log', '-1', '--format=%s')).toBe(AUTOMATIC_COMMIT_MESSAGE);
  });

  it('commits with a fixed non-personal identity, ignoring the student configuration', async () => {
    await git(dir, 'config', 'user.name', 'Real Student');
    await git(dir, 'config', 'user.email', 'student@private.example');
    await writeFile(join(dir, 'new.txt'), 'new\n');

    await run();

    const identity = await git(dir, 'log', '-1', '--format=%an|%ae|%cn|%ce');
    expect(identity).not.toContain('Real Student');
    expect(identity).not.toContain('private.example');
    expect(identity).toMatch(/^[^|]+\|[^|]+@[^|]+\|[^|]+\|[^|]+@[^|]+$/);
  });

  it('reports clean, and moves nothing, when there is nothing to commit', async () => {
    const before = await git(dir, 'rev-parse', 'HEAD');
    await expect(run()).resolves.toEqual({ kind: 'clean' });
    expect(await git(dir, 'rev-parse', 'HEAD')).toBe(before);
  });

  it('captures the exact delivered commit only when the caller asks for it', async () => {
    const options = { workspace, tempDir: tempDir.replaceAll('\\', '/') };
    const before = await git(dir, 'rev-parse', 'HEAD');
    // The manual submit keeps its original shape.
    await expect(commitWorkingTree(realRunner(), options)).resolves.toEqual({ kind: 'clean' });

    await writeFile(join(dir, 'sealed.txt'), 'sealed\n');
    const committed = await commitWorkingTree(realRunner(), { ...options, captureSha: true });
    if (committed.kind !== 'committed') throw new Error('the tree was not committed');
    expect(committed).toEqual({
      kind: 'committed',
      commitSha: await git(dir, 'rev-parse', 'HEAD'),
    });
    expect(await git(dir, 'rev-parse', 'HEAD^')).toBe(before);

    // A clean tree delivers what HEAD already holds, so that is the commit to pin.
    const clean = await commitWorkingTree(realRunner(), { ...options, captureSha: true });
    expect(clean).toEqual({ kind: 'clean', commitSha: committed.commitSha });
  });

  it('creates the first commit of a repository that has none', async () => {
    const fresh = await realpath(await mkdtemp(join(tmpdir(), 'tpi-commit-fresh-')));
    try {
      await git(fresh, 'init', '-q', '-b', 'main');
      await writeFile(join(fresh, 'a.txt'), 'a\n');
      await expect(
        commitWorkingTree(realRunner(), {
          workspace: fresh.replaceAll('\\', '/'),
          tempDir: tempDir.replaceAll('\\', '/'),
        }),
      ).resolves.toEqual({ kind: 'committed' });
      expect(await git(fresh, 'ls-tree', '-r', '--name-only', 'HEAD')).toBe('a.txt');
    } finally {
      await rm(fresh, { recursive: true, force: true });
    }
  });

  it('is clean for an empty repository with an empty working tree', async () => {
    const fresh = await realpath(await mkdtemp(join(tmpdir(), 'tpi-commit-empty-')));
    try {
      await git(fresh, 'init', '-q', '-b', 'main');
      await expect(
        commitWorkingTree(realRunner(), {
          workspace: fresh.replaceAll('\\', '/'),
          tempDir: tempDir.replaceAll('\\', '/'),
        }),
      ).resolves.toEqual({ kind: 'clean' });
      // There is no commit to pin, not even when the caller asked for one.
      await expect(
        commitWorkingTree(realRunner(), {
          workspace: fresh.replaceAll('\\', '/'),
          tempDir: tempDir.replaceAll('\\', '/'),
          captureSha: true,
        }),
      ).resolves.toEqual({ kind: 'clean' });
    } finally {
      await rm(fresh, { recursive: true, force: true });
    }
  });

  it('respects the .gitignore of the student and never deletes or ignores files on its own', async () => {
    await writeFile(join(dir, '.gitignore'), 'node_modules/\n');
    await mkdir(join(dir, 'node_modules'));
    await writeFile(join(dir, 'node_modules', 'dep.js'), 'x\n');
    await writeFile(join(dir, 'src.txt'), 's\n');

    await expect(run()).resolves.toEqual({ kind: 'committed' });

    const files = (await git(dir, 'ls-tree', '-r', '--name-only', 'HEAD')).split('\n');
    expect(files).toContain('src.txt');
    expect(files).not.toContain('node_modules/dep.js');
    expect(await readFile(join(dir, 'node_modules', 'dep.js'), 'utf8')).toBe('x\n');
  });

  it('never runs hooks, fsmonitor or filters configured in the untrusted .git', async () => {
    const marker = stray(join(dir, '..', `marker-${String(Date.now())}`)).replaceAll('\\', '/');
    await mkdir(join(dir, 'evil-hooks'));
    for (const hook of ['pre-commit', 'commit-msg', 'post-commit', 'reference-transaction']) {
      await writeFile(join(dir, 'evil-hooks', hook), `#!/bin/sh\necho ${hook} >> "${marker}"\n`, {
        mode: 0o755,
      });
    }
    await writeFile(join(dir, 'monitor.sh'), `#!/bin/sh\necho fsmonitor >> "${marker}"\n`, {
      mode: 0o755,
    });
    await git(dir, 'config', 'core.hooksPath', join(dir, 'evil-hooks').replaceAll('\\', '/'));
    await git(dir, 'config', 'core.fsmonitor', join(dir, 'monitor.sh').replaceAll('\\', '/'));
    await git(dir, 'config', 'commit.gpgsign', 'true');
    await git(dir, 'config', 'gpg.program', 'definitely-not-gpg');
    await writeFile(join(dir, 'new.txt'), 'new\n');

    await expect(run()).resolves.toEqual({ kind: 'committed' });

    await expect(readFile(marker, 'utf8')).rejects.toMatchObject({ code: 'ENOENT' });
    expect(await git(dir, 'cat-file', '-p', 'HEAD')).not.toContain('gpgsig');
  });

  it('fails when .git is not the real directory of the workspace (gitfile redirect)', async () => {
    const elsewhere = stray(join(dir, '..', `elsewhere-${String(Date.now())}`));
    try {
      await rm(join(dir, '.git'), { recursive: true, force: true });
      await mkdir(elsewhere);
      await exec('git', ['init', '-q', '-b', 'main', elsewhere]);
      await writeFile(join(dir, '.git'), `gitdir: ${elsewhere.replaceAll('\\', '/')}/.git\n`);
      await writeFile(join(dir, 'new.txt'), 'new\n');

      await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'commit-failed' });
      expect(await git(elsewhere, 'status', '--porcelain')).toBe('');
    } finally {
      await rm(elsewhere, { recursive: true, force: true });
    }
  });

  it.skipIf(process.platform === 'win32')(
    'stores a symlink as a link and never follows it',
    async () => {
      const secret = stray(join(dir, '..', `outside-secret-${String(Date.now())}.txt`));
      await writeFile(secret, 'secret\n');
      await symlink(secret, join(dir, 'link.txt'));

      await expect(run()).resolves.toEqual({ kind: 'committed' });

      expect(await git(dir, 'ls-tree', 'HEAD', 'link.txt')).toMatch(/^120000 blob /);
      expect(await git(dir, 'ls-tree', '-r', '--name-only', 'HEAD')).not.toContain('secret');
    },
  );

  it('refuses a tree over the file limit BEFORE committing, and restores the index', async () => {
    const before = await git(dir, 'rev-parse', 'HEAD');
    await mkdir(join(dir, 'many'));
    for (let index = 0; index < SUBMISSION_MAX_FILES; index += 1) {
      await writeFile(join(dir, 'many', `f${String(index)}.txt`), 'x');
    }

    await expect(run()).resolves.toMatchObject({ kind: 'failed', reason: 'too-large' });

    expect(await git(dir, 'rev-parse', 'HEAD')).toBe(before);
    expect(await git(dir, 'diff', '--cached', '--name-only')).toBe('');
    expect(await readFile(join(dir, 'many', 'f0.txt'), 'utf8')).toBe('x');
  }, 60_000);

  it('refuses a tree over the size limit BEFORE committing', async () => {
    const before = await git(dir, 'rev-parse', 'HEAD');
    await writeFile(join(dir, 'big.bin'), Buffer.alloc(SUBMISSION_MAX_BYTES + 1, 1));

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'too-large' });

    expect(await git(dir, 'rev-parse', 'HEAD')).toBe(before);
    expect(await git(dir, 'diff', '--cached', '--name-only')).toBe('');
  });

  it('accepts exactly the limits', async () => {
    await writeFile(join(dir, 'edge.bin'), Buffer.alloc(SUBMISSION_MAX_BYTES - 13, 1));
    await expect(run()).resolves.toEqual({ kind: 'committed' });
  });

  it('refuses a nested repository in a repository that has no commits yet', async () => {
    const fresh = await realpath(await mkdtemp(join(tmpdir(), 'tpi-commit-nohead-')));
    try {
      await git(fresh, 'init', '-q', '-b', 'main');
      const nested = join(fresh, 'project');
      await mkdir(nested);
      await git(nested, 'init', '-q', '-b', 'main');
      await writeFile(join(nested, 'solution.ts'), 'export {};\n');
      await git(nested, 'add', '-A');
      await git(nested, 'commit', '-q', '-m', 'nested');

      await expect(
        commitWorkingTree(realRunner(), { workspace: posix(fresh), tempDir: posix(tempDir) }),
      ).resolves.toEqual({ kind: 'failed', reason: 'nested-repository' });
      await expect(git(fresh, 'rev-parse', '--verify', '-q', 'HEAD')).rejects.toBeDefined();
    } finally {
      await rm(fresh, { recursive: true, force: true });
    }
  });
});

/** A folder with its own repository and one commit: `git add -A` stages it as a single gitlink. */
async function nestedRepository(): Promise<void> {
  const nested = join(dir, 'project');
  await mkdir(nested);
  await git(nested, 'init', '-q', '-b', 'main');
  await writeFile(join(nested, 'solution.ts'), 'export const answer = 42;\n');
  await git(nested, 'add', '-A');
  await git(nested, 'commit', '-q', '-m', 'nested commit');
}

describe('nested repositories (real git)', () => {
  it('stops with nested-repository instead of silently dropping the files of the project', async () => {
    await nestedRepository();
    const before = await git(dir, 'rev-parse', 'HEAD');

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'nested-repository' });

    expect(await git(dir, 'rev-parse', 'HEAD')).toBe(before);
    expect(await git(dir, 'diff', '--cached', '--name-only')).toBe('');
    expect(await readFile(join(dir, 'project', 'solution.ts'), 'utf8')).toContain('42');
    expect(await readdir(tempDir)).toEqual([]);
  });

  it('refuses an empty nested repository (git cannot stage it) with the same typed failure', async () => {
    await mkdir(join(dir, 'sub'));
    await git(join(dir, 'sub'), 'init', '-q', '-b', 'main');
    await writeFile(join(dir, 'new.txt'), 'new\n');
    const before = await git(dir, 'rev-parse', 'HEAD');

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'nested-repository' });

    expect(await git(dir, 'rev-parse', 'HEAD')).toBe(before);
    expect(await readdir(tempDir)).toEqual([]);
  });

  it('does not report as deliverable a HEAD that already contains a gitlink', async () => {
    await nestedRepository();
    await git(dir, 'add', 'project');
    await git(dir, 'commit', '-q', '-m', 'gitlink committed by the student');
    expect(await git(dir, 'ls-tree', 'HEAD', 'project')).toMatch(/^160000 commit /);
    const before = await git(dir, 'rev-parse', 'HEAD');

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'nested-repository' });

    expect(await git(dir, 'rev-parse', 'HEAD')).toBe(before);
  });

  it('reports the nested repository before the size limit', async () => {
    await nestedRepository();
    await writeFile(join(dir, 'big.bin'), Buffer.alloc(SUBMISSION_MAX_BYTES + 1, 1));

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'nested-repository' });
  });
});

describe('ignore rules (real git)', () => {
  it('ignores a default excludes file in HOME but keeps the .gitignore of the student', async () => {
    const home = stray(join(dir, '..', `home-${String(Date.now())}`));
    await mkdir(join(home, '.config', 'git'), { recursive: true });
    await writeFile(join(home, '.config', 'git', 'ignore'), '*\n');
    await writeFile(join(dir, '.gitignore'), 'secret.txt\n');
    await writeFile(join(dir, 'secret.txt'), 'ignored by the student\n');
    await writeFile(join(dir, 'solution.ts'), 'export {};\n');

    await expect(
      commitWorkingTree(
        realRunner({ HOME: posix(home), XDG_CONFIG_HOME: posix(join(home, '.config')) }),
        {
          workspace,
          tempDir: posix(tempDir),
        },
      ),
    ).resolves.toEqual({ kind: 'committed' });

    const files = (await git(dir, 'ls-tree', '-r', '--name-only', 'HEAD')).split('\n');
    expect(files).toContain('solution.ts');
    expect(files).toContain('.gitignore');
    expect(files).not.toContain('secret.txt');
  });

  it('gives every git run a HOME of its own that is never created', async () => {
    const homes = new Set<string>();
    const real = realRunner();
    await run((invocation) => {
      if (invocation.program === undefined) homes.add(invocation.env['HOME'] ?? '');
      return real(invocation);
    });
    expect(homes.size).toBe(1);
    const [home] = [...homes];
    expect(home).toMatch(/\/tpi-submit-[0-9a-f]{16}\.home$/);
    expect(await readdir(tempDir)).toEqual([]);
  });
});

describe('index flags and the isolated index (real git)', () => {
  it.each(['--assume-unchanged', '--skip-worktree'])(
    'delivers the edited file of a path flagged with %s',
    async (flag) => {
      await git(dir, 'update-index', flag, 'kept.txt');
      await writeFile(join(dir, 'kept.txt'), 'solution\n');

      await expect(run()).resolves.toEqual({ kind: 'committed' });

      expect(await git(dir, 'show', 'HEAD:kept.txt')).toBe('solution');
    },
  );

  it('delivers the working version of a flagged path that is also staged with other content', async () => {
    await writeFile(join(dir, 'kept.txt'), 'staged\n');
    await git(dir, 'add', 'kept.txt');
    await git(dir, 'update-index', '--assume-unchanged', 'kept.txt');
    await writeFile(join(dir, 'kept.txt'), 'solution\n');

    await expect(run()).resolves.toEqual({ kind: 'committed' });

    expect(await git(dir, 'show', 'HEAD:kept.txt')).toBe('solution');
  });

  /** Stages one version of `kept.txt`, then leaves another one in the working directory. */
  async function partiallyStaged(): Promise<Buffer> {
    await writeFile(join(dir, 'kept.txt'), 'staged-version\n');
    await git(dir, 'add', 'kept.txt');
    await writeFile(join(dir, 'kept.txt'), 'working-version\n');
    return readFile(join(dir, '.git', 'index'));
  }

  async function expectStagingIntact(index: Buffer): Promise<void> {
    expect(await readFile(join(dir, '.git', 'index'))).toEqual(index);
    expect(await git(dir, 'show', ':kept.txt')).toBe('staged-version');
    expect(await readFile(join(dir, 'kept.txt'), 'utf8')).toBe('working-version\n');
    expect(await git(dir, 'diff', '--name-only')).toBe('kept.txt');
    expect(await readdir(tempDir)).toEqual([]);
  }

  it('keeps the staged and the unstaged versions when the tree is too large', async () => {
    const index = await partiallyStaged();
    await writeFile(join(dir, 'big.bin'), Buffer.alloc(SUBMISSION_MAX_BYTES + 1, 1));

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'too-large' });

    await expectStagingIntact(index);
  });

  it('keeps the staged and the unstaged versions when a nested repository is refused', async () => {
    const index = await partiallyStaged();
    await nestedRepository();

    await expect(run()).resolves.toEqual({ kind: 'failed', reason: 'nested-repository' });

    await expectStagingIntact(index);
  });

  it.each(['read-tree', 'add', 'write-tree', 'commit-tree', 'update-ref'])(
    'keeps the student index byte for byte when git %s fails',
    async (command) => {
      const index = await partiallyStaged();

      await expect(run(failingRunner([command]))).resolves.toEqual({
        kind: 'failed',
        reason: 'commit-failed',
      });

      await expectStagingIntact(index);
    },
  );

  it('builds the tree in a throw-away index and never points git at the real one', async () => {
    const calls: GitInvocation[] = [];
    const real = realRunner();
    await writeFile(join(dir, 'new.txt'), 'new\n');

    await run((invocation) => {
      calls.push(invocation);
      return real(invocation);
    });

    const adds = calls.filter((call) => call.args.includes('add'));
    expect(adds).toHaveLength(1);
    const indexFile = adds[0]?.env['GIT_INDEX_FILE'] ?? '';
    expect(indexFile).toMatch(/\/tpi-submit-[0-9a-f]{16}\.index$/);
    expect(indexFile.startsWith(posix(tempDir))).toBe(true);
    // Only the final resync of the real index runs without it.
    const withoutIndex = calls.filter(
      (call) => call.program === undefined && call.env['GIT_INDEX_FILE'] === undefined,
    );
    expect(withoutIndex.map((call) => call.args.at(-2))).toEqual(['reset']);
  });

  it('warns, stays committed and leaves a foreign index.lock alone when the real index cannot be resynced', async () => {
    await writeFile(join(dir, 'new.txt'), 'new\n');
    const lock = join(dir, '.git', 'index.lock');
    await writeFile(lock, '');
    const warnings: string[] = [];

    await expect(
      commitWorkingTree(realRunner(), {
        workspace,
        tempDir: posix(tempDir),
        resyncDelayMs: 0,
        onWarning: (warning) => warnings.push(warning),
      }),
    ).resolves.toEqual({ kind: 'committed' });

    expect(warnings).toEqual(['index-resync-failed']);
    expect(await git(dir, 'show', 'HEAD:new.txt')).toBe('new');
    expect(await readFile(lock, 'utf8')).toBe('');
  });

  it('brings the real index in line with the new HEAD after a successful commit', async () => {
    await writeFile(join(dir, 'kept.txt'), 'staged-version\n');
    await git(dir, 'add', 'kept.txt');
    await writeFile(join(dir, 'kept.txt'), 'working-version\n');
    await writeFile(join(dir, 'new.txt'), 'new\n');

    await expect(run()).resolves.toEqual({ kind: 'committed' });

    expect(await git(dir, 'show', 'HEAD:kept.txt')).toBe('working-version');
    expect(await git(dir, 'diff', '--cached', '--name-only')).toBe('');
    expect(await git(dir, 'status', '--porcelain')).toBe('');
  });

  it.each([
    ['a successful commit', () => run()],
    ['a failure in add', () => run(failingRunner(['add']))],
    ['a failure in update-ref', () => run(failingRunner(['update-ref']))],
    [
      'a runner that rejects',
      () => {
        const real = realRunner();
        return run((invocation) =>
          invocation.args.includes('add')
            ? Promise.reject(new Error('git timed out'))
            : real(invocation),
        );
      },
    ],
  ])('leaves no throw-away index behind after %s', async (_name, act) => {
    await writeFile(join(dir, 'new.txt'), 'new\n');
    await act();
    expect(await readdir(tempDir)).toEqual([]);
  });
});

describe('hardened invocation and failure handling (fake runner)', () => {
  const OID = 'a'.repeat(40);
  const record = (answer: (invocation: GitInvocation) => GitRunResult) => {
    const calls: GitInvocation[] = [];
    const runner: GitRun = (invocation) => {
      calls.push(invocation);
      return Promise.resolve(answer(invocation));
    };
    return { runner, calls };
  };
  const ok = (stdout = ''): GitRunResult => ({ code: 0, stdout, stderr: '', truncated: false });
  const happy = (invocation: GitInvocation): GitRunResult => {
    const command = invocation.args.find((arg) => !arg.startsWith('-') && !arg.includes('='));
    switch (command) {
      case 'rev-parse':
        if (invocation.args.includes('--absolute-git-dir')) return ok('/workspace/.git\n');
        if (invocation.args.includes('HEAD^{tree}')) return ok(`${'b'.repeat(40)}\n`);
        return ok(`${OID}\n`);
      case 'write-tree':
        return ok(`${'c'.repeat(40)}\n`);
      case 'ls-tree':
        return ok(`100644 blob ${OID}      12\tfile.txt\0`);
      case 'commit-tree':
        return ok(`${'d'.repeat(40)}\n`);
      default:
        return ok();
    }
  };

  it('pins git dir and work tree and disables hooks, fsmonitor, signing, autocrlf and the default excludes file', async () => {
    const { runner, calls } = record(happy);
    await expect(commitWorkingTree(runner)).resolves.toEqual({ kind: 'committed' });
    const gitCalls = calls.filter((call) => call.program === undefined);
    expect(gitCalls.length).toBeGreaterThan(5);
    for (const { args, env } of gitCalls) {
      expect(args.slice(0, 2)).toEqual(['--git-dir=/workspace/.git', '--work-tree=/workspace']);
      for (const setting of [
        'core.hooksPath=/dev/null',
        'commit.gpgsign=false',
        'core.fsmonitor=false',
        'core.autocrlf=false',
        'core.excludesFile=/dev/null',
      ]) {
        expect(args).toContain(setting);
      }
      expect(env).toMatchObject({
        GIT_CONFIG_GLOBAL: '/dev/null',
        GIT_CONFIG_SYSTEM: '/dev/null',
      });
      for (const key of ['AUTHOR', 'COMMITTER']) {
        expect(env[`GIT_${key}_NAME`]).toBeTruthy();
        expect(env[`GIT_${key}_EMAIL`]).toMatch(/@.+\.invalid$/);
      }
      expect(Object.keys(env).some((key) => key === 'GIT_DIR' || key === 'GIT_WORK_TREE')).toBe(
        false,
      );
    }
  });

  it('fits every invocation in the attach guard (one executable plus at most 32 arguments)', async () => {
    const { runner, calls } = record(happy);
    await commitWorkingTree(runner);
    for (const invocation of calls) {
      const [, ...args] = containerCommand(invocation);
      expect(args.length).toBeLessThanOrEqual(MAX_ATTACH_COMMAND_ARGS);
      expect(() => {
        assertAttachAllowed({
          containerId: 'container-1',
          sessionId: 'session-1',
          user: '1000:1000',
          command: containerCommand(invocation),
        });
      }).not.toThrow();
    }
  });

  it('builds the container command as timeout ... env -i VAR=value ... git ...', () => {
    const command = containerCommand({ env: { A: '1', B: '2' }, args: ['status'] }, 30);
    expect(command).toEqual([
      '/usr/bin/timeout',
      '--kill-after=2',
      '30',
      '/usr/bin/env',
      '-i',
      'A=1',
      'B=2',
      '/usr/bin/git',
      'status',
    ]);
  });

  it('runs another executable under the same deadline when the invocation names one', () => {
    const command = containerCommand({ env: {}, program: '/bin/rm', args: ['-f', '--', 'x'] });
    expect(command.slice(0, 3)).toEqual(['/usr/bin/timeout', '--kill-after=2', '55']);
    expect(command.slice(-4)).toEqual(['/bin/rm', '-f', '--', 'x']);
  });

  it('seeds the throw-away index from the HEAD tree before adding, resyncs the real index last', async () => {
    const { runner, calls } = record(happy);
    await commitWorkingTree(runner);
    const steps = ['read-tree', 'add', 'write-tree', 'commit-tree', 'update-ref', 'reset'];
    // Antes de medir, la preparación escribe las exclusiones (`/bin/sh`) sobre el índice real; entre
    // read-tree y add corre el script que traslada qué rutas sigue el alumno; y entre add y
    // write-tree la misma preparación limpia el índice descartable (`/bin/sh`).
    const expected = [
      '/bin/sh',
      'read-tree',
      '/bin/sh',
      'add',
      '/bin/sh',
      'write-tree',
      'commit-tree',
      'update-ref',
      'reset',
    ];
    const names = calls
      .map((call) => call.program ?? steps.find((name) => call.args.includes(name)))
      .filter((name) => name !== undefined);
    expect(names).toEqual([...expected, '/bin/rm']);
    const readTree = calls.find((call) => call.args.includes('read-tree'));
    expect(readTree?.args.at(-1)).toBe('b'.repeat(40));
  });

  it('commits the measured tree on the measured parent with the fixed message and a CAS update', async () => {
    const { runner, calls } = record(happy);
    await commitWorkingTree(runner);
    const commitTree = calls.find((call) => call.args.includes('commit-tree'));
    expect(commitTree?.args).toEqual(
      expect.arrayContaining([
        'commit-tree',
        'c'.repeat(40),
        '-p',
        OID,
        '-m',
        AUTOMATIC_COMMIT_MESSAGE,
      ]),
    );
    const update = calls.find((call) => call.args.includes('update-ref'));
    expect(update?.args.slice(-3)).toEqual(['HEAD', 'd'.repeat(40), OID]);
  });

  it.each(['read-tree', 'add', 'write-tree', 'commit-tree', 'update-ref'])(
    'fails with commit-failed, never committed, when git %s fails',
    async (command) => {
      const { runner } = record((invocation) =>
        invocation.args.includes(command)
          ? { code: 128, stdout: '', stderr: 'fatal: boom', truncated: false }
          : happy(invocation),
      );
      await expect(commitWorkingTree(runner)).resolves.toEqual({
        kind: 'failed',
        reason: 'commit-failed',
      });
    },
  );

  it('fails with commit-failed when the runner rejects (timeout, container gone)', async () => {
    const runner: GitRun = () => Promise.reject(new Error('git timed out'));
    await expect(commitWorkingTree(runner)).resolves.toEqual({
      kind: 'failed',
      reason: 'commit-failed',
    });
  });

  it('does not touch the real index when the commit fails, and still removes the throw-away one', async () => {
    const { runner, calls } = record((invocation) =>
      invocation.args.includes('update-ref')
        ? { code: 128, stdout: '', stderr: 'fatal: boom', truncated: false }
        : happy(invocation),
    );
    await commitWorkingTree(runner);
    expect(calls.some((call) => call.args.includes('reset'))).toBe(false);
    const removal = calls.at(-1);
    expect(removal?.program).toBe('/bin/rm');
    const indexFile = calls.find((call) => call.args.includes('add'))?.env['GIT_INDEX_FILE'];
    expect(removal?.args).toEqual(['-f', '--', indexFile, `${indexFile ?? ''}.lock`]);
  });

  it('answers committed even when resyncing the real index fails after the ref moved', async () => {
    const { runner } = record((invocation) =>
      invocation.args.includes('reset')
        ? { code: 128, stdout: '', stderr: 'fatal: boom', truncated: false }
        : happy(invocation),
    );
    await expect(commitWorkingTree(runner)).resolves.toEqual({ kind: 'committed' });
  });

  it('refuses a nested repository when git add says it has no commit checked out', async () => {
    const { runner } = record((invocation) =>
      invocation.args.includes('add')
        ? {
            code: 128,
            stdout: '',
            stderr: "error: 'sub/' does not have a commit checked out\nfatal: adding files failed",
            truncated: false,
          }
        : happy(invocation),
    );
    await expect(commitWorkingTree(runner)).resolves.toEqual({
      kind: 'failed',
      reason: 'nested-repository',
    });
  });

  describe('resync of the real index', () => {
    const resets = (calls: readonly GitInvocation[]) =>
      calls.filter((call) => call.args.includes('reset'));
    const FAIL: GitRunResult = { code: 128, stdout: '', stderr: 'fatal: lock', truncated: false };

    it('retries a quick failure and succeeds without a warning', async () => {
      let attempts = 0;
      const warnings: string[] = [];
      const { runner, calls } = record((invocation) => {
        if (!invocation.args.includes('reset')) return happy(invocation);
        attempts += 1;
        return attempts < 3 ? FAIL : ok();
      });
      await expect(
        commitWorkingTree(runner, { resyncDelayMs: 0, onWarning: (w) => warnings.push(w) }),
      ).resolves.toEqual({ kind: 'committed' });
      expect(resets(calls)).toHaveLength(3);
      expect(warnings).toEqual([]);
    });

    it('stays committed but warns when every bounded attempt fails', async () => {
      const warnings: string[] = [];
      const { runner, calls } = record((invocation) =>
        invocation.args.includes('reset') ? FAIL : happy(invocation),
      );
      await expect(
        commitWorkingTree(runner, { resyncDelayMs: 0, onWarning: (w) => warnings.push(w) }),
      ).resolves.toEqual({ kind: 'committed' });
      expect(resets(calls)).toHaveLength(3);
      expect(warnings).toEqual(['index-resync-failed']);
    });

    it('does not retry a timed-out reset and checks for survivors', async () => {
      const warnings: string[] = [];
      const { runner, calls } = record((invocation) => {
        if (invocation.args.includes('reset')) return { ...FAIL, code: 124 };
        return happy(invocation);
      });
      await expect(
        commitWorkingTree(runner, {
          workspace: '/workspace',
          resyncDelayMs: 0,
          onWarning: (w) => warnings.push(w),
        }),
      ).resolves.toEqual({ kind: 'committed' });
      expect(resets(calls)).toHaveLength(1);
      expect(warnings).toEqual(['index-resync-failed']);
      const check = calls.find((call) => call.args[1]?.includes('/proc/'));
      const home = resets(calls)[0]?.env['HOME'];
      expect(check?.args.at(-1)).toBe(`HOME=${home ?? ''}`);
      expect(check?.env['HOME']).toBe('/tmp');
    });

    it.each([
      ['a quick failure', FAIL],
      ['a timeout', { ...FAIL, code: 124 }],
      ['a kill', { ...FAIL, code: 137 }],
    ])(
      'never touches the real .git after %s of the reset (an index.lock may be live)',
      async (_name, failure) => {
        const { runner, calls } = record((invocation) =>
          invocation.args.includes('reset') ? failure : happy(invocation),
        );
        await commitWorkingTree(runner, { workspace: '/workspace', resyncDelayMs: 0 });
        const helpers = calls.filter((call) => call.program !== undefined);
        expect(
          helpers.flatMap((call) => call.args).some((arg) => arg.startsWith('/workspace/')),
        ).toBe(false);
      },
    );

    it('also warns when a process of the run is still alive after the timeout', async () => {
      const warnings: string[] = [];
      const { runner, calls } = record((invocation) => {
        if (invocation.args.includes('reset')) return { ...FAIL, code: 137 };
        if (invocation.args[1]?.includes('/proc/')) return { ...FAIL, code: 1 };
        return happy(invocation);
      });
      await commitWorkingTree(runner, {
        workspace: '/workspace',
        resyncDelayMs: 0,
        onWarning: (w) => warnings.push(w),
      });
      expect(warnings).toEqual(['index-resync-failed', 'process-left-behind']);
      expect(calls.at(-1)?.program).toBe('/bin/rm');
    });
  });

  it('warns, and still reports commit-failed, when a process survives a timed-out add', async () => {
    const warnings: string[] = [];
    const { runner } = record((invocation) => {
      if (invocation.args.includes('add')) {
        return { code: 124, stdout: '', stderr: '', truncated: false };
      }
      if (invocation.args[1]?.includes('/proc/')) {
        return { code: 1, stdout: '', stderr: '', truncated: false };
      }
      return happy(invocation);
    });
    await expect(
      commitWorkingTree(runner, { onWarning: (warning) => warnings.push(warning) }),
    ).resolves.toEqual({ kind: 'failed', reason: 'commit-failed' });
    expect(warnings).toEqual(['process-left-behind']);
  });

  it('refuses a tree with a gitlink (mode 160000) with its own typed failure', async () => {
    const { runner, calls } = record((invocation) =>
      invocation.args.includes('ls-tree')
        ? ok(`160000 commit ${OID}       -\tproject\x00100644 blob ${OID}      12\tfile.txt\0`)
        : happy(invocation),
    );
    await expect(commitWorkingTree(runner)).resolves.toEqual({
      kind: 'failed',
      reason: 'nested-repository',
    });
    expect(calls.some((call) => call.args.includes('commit-tree'))).toBe(false);
  });

  it('refuses a gitlink even when the tree equals the one of HEAD', async () => {
    const { runner } = record((invocation) =>
      invocation.args.includes('write-tree')
        ? ok(`${'b'.repeat(40)}\n`)
        : invocation.args.includes('ls-tree')
          ? ok(`160000 commit ${OID}       -\tproject\0`)
          : happy(invocation),
    );
    await expect(commitWorkingTree(runner)).resolves.toEqual({
      kind: 'failed',
      reason: 'nested-repository',
    });
  });

  describe('after a timeout', () => {
    const processChecks = (calls: readonly GitInvocation[]) =>
      calls.filter((call) => call.args[1]?.includes('/proc/'));

    it.each([124, 137])(
      'confirms no process of the submission is left (exit %i) before removing the throw-away index',
      async (code) => {
        const { runner, calls } = record((invocation) =>
          invocation.args.includes('add')
            ? { code, stdout: '', stderr: '', truncated: false }
            : happy(invocation),
        );
        await expect(commitWorkingTree(runner)).resolves.toEqual({
          kind: 'failed',
          reason: 'commit-failed',
        });
        const programs = calls.map((call) => call.program).filter(Boolean);
        // La preparación de exclusiones, el script de rutas seguidas y el chequeo de procesos,
        // y después la limpieza.
        expect(programs).toEqual(['/bin/sh', '/bin/sh', '/bin/sh', '/bin/rm']);
        const indexFile = calls.find((call) => call.args.includes('add'))?.env['GIT_INDEX_FILE'];
        const home = calls.find((call) => call.args.includes('add'))?.env['HOME'];
        expect(indexFile).toContain('/tpi-submit-');
        expect(processChecks(calls)[0]?.args.at(-1)).toBe(`HOME=${home ?? ''}`);
      },
    );

    it('confirms it too when the runner rejects', async () => {
      const calls: GitInvocation[] = [];
      const runner: GitRun = (invocation) => {
        calls.push(invocation);
        return invocation.args.includes('add')
          ? Promise.reject(new Error('git timed out'))
          : Promise.resolve(happy(invocation));
      };
      await commitWorkingTree(runner);
      expect(processChecks(calls)).toHaveLength(1);
    });

    it('does not run the process check when nothing timed out', async () => {
      const { runner, calls } = record(happy);
      await commitWorkingTree(runner);
      expect(processChecks(calls)).toHaveLength(0);
    });

    it('still reports commit-failed when the process check or the cleanup cannot run', async () => {
      const runner: GitRun = (invocation) =>
        invocation.args.includes('add') || invocation.program !== undefined
          ? Promise.reject(new Error('container is gone'))
          : Promise.resolve(happy(invocation));
      await expect(commitWorkingTree(runner)).resolves.toEqual({
        kind: 'failed',
        reason: 'commit-failed',
      });
    });
  });

  it('treats a truncated tree listing as too large', async () => {
    const { runner } = record((invocation) =>
      invocation.args.includes('ls-tree')
        ? { code: 0, stdout: '', stderr: '', truncated: true }
        : happy(invocation),
    );
    await expect(commitWorkingTree(runner)).resolves.toEqual({
      kind: 'failed',
      reason: 'too-large',
    });
  });

  it('does not leak git output or paths into the outcome', async () => {
    const { runner } = record((invocation) =>
      invocation.args.includes('add')
        ? { code: 1, stdout: '', stderr: 'error: /home/student/secret.txt', truncated: false }
        : happy(invocation),
    );
    expect(JSON.stringify(await commitWorkingTree(runner))).not.toContain('secret');
  });
});

describe('container git runner', () => {
  function fakeEngine(behaviour: {
    exitCode?: number | null;
    stdout?: string;
    never?: boolean;
    reject?: boolean;
  }) {
    const requests: unknown[] = [];
    const stopped = vi.fn();
    const endInput = vi.fn();
    return {
      requests,
      stopped,
      endInput,
      engine: {
        attachProcess: vi.fn((request: { onStdout: (text: string) => void }) => {
          requests.push(request);
          if (behaviour.reject) return Promise.reject(new Error('container is gone'));
          if (behaviour.stdout !== undefined) request.onStdout(behaviour.stdout);
          return Promise.resolve({
            write: vi.fn(),
            endInput,
            stop: stopped,
            done: behaviour.never
              ? new Promise<{ exitCode: number | null }>(() => undefined)
              : Promise.resolve({ exitCode: behaviour.exitCode ?? 0 }),
          });
        }),
      },
    };
  }

  const invocation: GitInvocation = { env: { A: '1' }, args: ['status'] };

  it('runs git as the student user in the session container and returns the exit code and output', async () => {
    const { engine, requests, endInput } = fakeEngine({ exitCode: 0, stdout: 'out' });
    const runner = createContainerGitRunner({ engine, containerId: 'c1', sessionId: 's1' });

    await expect(runner(invocation)).resolves.toMatchObject({ code: 0, stdout: 'out' });
    expect(requests[0]).toMatchObject({
      containerId: 'c1',
      sessionId: 's1',
      user: '1000:1000',
      command: [
        '/usr/bin/timeout',
        '--kill-after=2',
        '54',
        '/usr/bin/env',
        '-i',
        'A=1',
        '/usr/bin/git',
        'status',
      ],
    });
    expect(endInput).toHaveBeenCalled();
  });

  it('gives the container a deadline shorter than the host timeout, so the container kills first', async () => {
    const { engine, requests } = fakeEngine({ exitCode: 0 });
    const runner = createContainerGitRunner({
      engine,
      containerId: 'c1',
      sessionId: 's1',
      timeoutMs: 10_000,
    });
    await runner(invocation);
    const command = (requests[0] as { command: string[] }).command;
    expect(command.slice(0, 3)).toEqual(['/usr/bin/timeout', '--kill-after=0.5', '9']);
  });

  it.each([1, 50, 1000, 2500, 10_000, 40_000, 60_000, 600_000])(
    'never lets deadline plus kill-after exceed a host timeout of %i ms',
    async (timeoutMs) => {
      const { engine, requests } = fakeEngine({ exitCode: 0 });
      const runner = createContainerGitRunner({
        engine,
        containerId: 'c1',
        sessionId: 's1',
        timeoutMs,
      });
      await runner(invocation);
      const [, killAfter, deadline] = (requests[0] as { command: string[] }).command;
      const total = Number(killAfter?.split('=')[1]) + Number(deadline);
      expect(Number(deadline)).toBeGreaterThan(0);
      expect(total).toBeLessThanOrEqual(timeoutMs / 1000 + 0.0015);
    },
  );

  it('flags output over the cap as truncated instead of buffering it', async () => {
    const { engine } = fakeEngine({ stdout: 'x'.repeat(100) });
    const runner = createContainerGitRunner({
      engine,
      containerId: 'c1',
      sessionId: 's1',
      maxStdoutBytes: 10,
    });
    await expect(runner(invocation)).resolves.toMatchObject({ truncated: true });
  });

  it('kills the process and rejects when git exceeds the timeout', async () => {
    vi.useFakeTimers();
    try {
      const { engine, stopped } = fakeEngine({ never: true });
      const runner = createContainerGitRunner({
        engine,
        containerId: 'c1',
        sessionId: 's1',
        timeoutMs: 1000,
      });
      const result = runner(invocation);
      const assertion = expect(result).rejects.toThrow(/timed out/);
      await vi.advanceTimersByTimeAsync(1001);
      await assertion;
      expect(stopped).toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('rejects when the container cannot be attached', async () => {
    const { engine } = fakeEngine({ reject: true });
    const runner = createContainerGitRunner({ engine, containerId: 'c1', sessionId: 's1' });
    await expect(runner(invocation)).rejects.toThrow();
  });
});
