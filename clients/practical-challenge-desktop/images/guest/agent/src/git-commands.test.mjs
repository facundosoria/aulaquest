import { describe, expect, it, beforeEach } from 'vitest';
import { mkdtemp, rm, writeFile, unlink, symlink } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import git from 'isomorphic-git';
import * as fs from 'node:fs';
import { createExecDispatcher } from './exec-dispatcher.mjs';
import { registerGitCommands } from './git-commands.mjs';
import { createFsdServer } from './tpi-fsd.mjs';

// Windows may not permit creating symlinks without extra privileges.
const test = it.skipIf(process.platform === 'win32');

describe('git-commands (git status, git diff, git log) and security (H6)', () => {
  let lines;
  let sent;

  beforeEach(() => {
    lines = [];
    sent = (frame) => lines.push(frame);
  });

  it('prints a friendly message when git status has no changes', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-clean-status-'));
    try {
      await git.init({ fs, dir: ws });
      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });
      await dispatcher.handleExec({ line: 'git status' });
      expect(lines[0].data).toBe('No hay cambios sin guardar en un commit.\n');
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  function setupDispatcher({ workspace, fsdServer, onCommitted }) {
    const fakeFsdClient = {
      async send(op, payload) {
        return fsdServer.handle({ id: 'test-id', op, ...payload });
      },
    };

    const dispatcher = createExecDispatcher({
      workspace,
      send: sent,
      spawnSandboxed: () => {
        throw new Error('should not spawn');
      },
      toolchainResolver: () => ({}),
      fsClient: fakeFsdClient,
    });

    registerGitCommands({
      dispatcher,
      fsdClient: fakeFsdClient,
      ...(onCommitted ? { onCommitted } : {}),
    });

    return dispatcher;
  }

  it('runs git status showing modified, untracked, and deleted files', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-status-'));
    try {
      await git.init({ fs, dir: ws });

      // Create committed file
      await writeFile(join(ws, 'tracked.txt'), 'version 1\n');
      // Create file to be deleted
      await writeFile(join(ws, 'to-delete.txt'), 'will delete\n');

      await git.add({ fs, dir: ws, filepath: 'tracked.txt' });
      await git.add({ fs, dir: ws, filepath: 'to-delete.txt' });
      await git.commit({
        fs,
        dir: ws,
        author: { name: 'Student', email: 'student@tpi.invalid' },
        message: 'Initial commit',
      });

      // Modify tracked.txt
      await writeFile(join(ws, 'tracked.txt'), 'version 2 (modified)\n');
      // Delete to-delete.txt
      await unlink(join(ws, 'to-delete.txt'));
      // Create new untracked file
      await writeFile(join(ws, 'untracked.txt'), 'new file\n');

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'git status' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stdout',
      });
      expect(lines[0].data).toContain(' D to-delete.txt\n');
      expect(lines[0].data).toContain(' M tracked.txt\n');
      expect(lines[0].data).toContain('?? untracked.txt\n');

      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 0,
        terminatedBy: 'EXIT',
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs git diff generating correct unified diff with 3 lines of context', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-diff-'));
    try {
      await git.init({ fs, dir: ws });

      const initialLines = [
        'line 1',
        'line 2',
        'line 3',
        'line 4',
        'line 5',
        'line 6',
        'line 7',
        'line 8',
      ];
      await writeFile(join(ws, 'file.txt'), initialLines.join('\n') + '\n');
      await git.add({ fs, dir: ws, filepath: 'file.txt' });
      await git.commit({
        fs,
        dir: ws,
        author: { name: 'Student', email: 'student@tpi.invalid' },
        message: 'Initial commit',
      });

      // Modify line 4
      const modifiedLines = [...initialLines];
      modifiedLines[3] = 'line 4 modified';
      await writeFile(join(ws, 'file.txt'), modifiedLines.join('\n') + '\n');

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'git diff' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stdout',
      });

      const diffOutput = lines[0].data;
      expect(diffOutput).toContain('--- a/file.txt\n+++ b/file.txt\n');
      expect(diffOutput).toContain('@@ -1,7 +1,7 @@\n');
      expect(diffOutput).toContain(' line 1\n line 2\n line 3\n');
      expect(diffOutput).toContain('-line 4\n+line 4 modified\n');
      expect(diffOutput).toContain(' line 5\n line 6\n line 7\n');

      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 0,
        terminatedBy: 'EXIT',
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs git diff for a specific path', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-diff-path-'));
    try {
      await git.init({ fs, dir: ws });

      await writeFile(join(ws, 'a.txt'), 'a\n');
      await writeFile(join(ws, 'b.txt'), 'b\n');
      await git.add({ fs, dir: ws, filepath: 'a.txt' });
      await git.add({ fs, dir: ws, filepath: 'b.txt' });
      await git.commit({
        fs,
        dir: ws,
        author: { name: 'Student', email: 'student@tpi.invalid' },
        message: 'Initial commit',
      });

      await writeFile(join(ws, 'a.txt'), 'a-modified\n');
      await writeFile(join(ws, 'b.txt'), 'b-modified\n');

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'git diff a.txt' });

      expect(lines).toHaveLength(2);
      expect(lines[0].data).toContain('--- a/a.txt\n+++ b/a.txt\n');
      expect(lines[0].data).not.toContain('b.txt');
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs git log with default depth and custom -n count', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-log-'));
    try {
      await git.init({ fs, dir: ws });

      for (let i = 1; i <= 3; i++) {
        await writeFile(join(ws, 'f.txt'), `v${i}\n`);
        await git.add({ fs, dir: ws, filepath: 'f.txt' });
        await git.commit({
          fs,
          dir: ws,
          author: {
            name: 'Student',
            email: 'student@tpi.invalid',
            timestamp: 1700000000 + i * 100,
            timezoneOffset: 0,
          },
          message: `Commit ${i}\n\nBody details ${i}\n`,
        });
      }

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      // Run with -n 2
      await dispatcher.handleExec({ line: 'git log -n 2' });

      expect(lines).toHaveLength(2);
      expect(lines[0].stream).toBe('stdout');
      const logLines = lines[0].data.trim().split('\n');
      expect(logLines).toHaveLength(2);
      expect(logLines[0]).toContain('Commit 3');
      expect(logLines[1]).toContain('Commit 2');

      // Verify format: <oid-7> <author> <isoDate> <first-line>
      const match = /^[0-9a-f]{7} Student \d{4}-\d{2}-\d{2}T.* Commit \d$/.test(logLines[0]);
      expect(match).toBe(true);

      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 0,
        terminatedBy: 'EXIT',
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('rejects git log when -n is out of range or malformed', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-log-invalid-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      // -n 0
      await dispatcher.handleExec({ line: 'git log -n 0' });
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'argumento-invalido\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        terminatedBy: 'REJECTED',
        reason: 'argumento-invalido',
      });

      // -n 51
      lines = [];
      await dispatcher.handleExec({ line: 'git log -n 51' });
      expect(lines[0]).toMatchObject({
        stream: 'stderr',
        data: 'argumento-invalido\n',
      });
      expect(lines[1]).toMatchObject({
        terminatedBy: 'REJECTED',
        reason: 'argumento-invalido',
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  test('H6 security test: symlink in .git/refs/heads does not leak outside file contents', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-h6-ws-'));
    const outside = await mkdtemp(join(tmpdir(), 'git-test-h6-out-'));
    try {
      const secretFile = join(outside, 'secret-credentials.txt');
      await writeFile(secretFile, 'AWS_SECRET_ACCESS_KEY=TOP_SECRET_CONTENT_12345\n');

      await git.init({ fs, dir: ws });
      await writeFile(join(ws, 'code.txt'), 'hello\n');
      await git.add({ fs, dir: ws, filepath: 'code.txt' });
      await git.commit({
        fs,
        dir: ws,
        author: { name: 'Student', email: 'student@tpi.invalid' },
        message: 'Commit 1',
      });

      // Find current branch ref and replace it with a symlink to secretFile
      const branch = await git.currentBranch({ fs, dir: ws });
      const branchRefPath = join(ws, '.git', 'refs', 'heads', branch);
      await unlink(branchRefPath);
      await symlink(secretFile, branchRefPath);

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      // 1. Check git log
      await dispatcher.handleExec({ line: 'git log' });

      // Must fail and MUST NOT leak any part of secret-credentials.txt
      const logOutput = lines.map((l) => l.data ?? '').join('');
      expect(logOutput).not.toContain('TOP_SECRET_CONTENT');
      expect(logOutput).not.toContain('AWS_SECRET_ACCESS_KEY');
      expect(lines.at(-1)).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
      });

      // 2. Check git diff
      lines = [];
      await dispatcher.handleExec({ line: 'git diff' });
      const diffOutput = lines.map((l) => l.data ?? '').join('');
      expect(diffOutput).not.toContain('TOP_SECRET_CONTENT');
      expect(diffOutput).not.toContain('AWS_SECRET_ACCESS_KEY');
      expect(lines.at(-1)).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
      });

      // 3. Check git status
      lines = [];
      await dispatcher.handleExec({ line: 'git status' });
      const statusOutput = lines.map((l) => l.data ?? '').join('');
      expect(statusOutput).not.toContain('TOP_SECRET_CONTENT');
      expect(statusOutput).not.toContain('AWS_SECRET_ACCESS_KEY');
      expect(lines.at(-1)).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
      });

      // 4. Check git commit
      lines = [];
      await dispatcher.handleExec({ line: 'git commit' });
      const commitOutput = lines.map((l) => l.data ?? '').join('');
      expect(commitOutput).not.toContain('TOP_SECRET_CONTENT');
      expect(commitOutput).not.toContain('AWS_SECRET_ACCESS_KEY');
      expect(commitOutput).toContain('ruta-invalida\n');
      expect(lines.at(-1)).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
      await rm(outside, { recursive: true, force: true });
    }
  });

  it('runs git commit successfully on tracked/untracked changes', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-commit-'));
    try {
      await git.init({ fs, dir: ws });
      await writeFile(join(ws, 'file1.txt'), 'version 1\n');

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'git commit' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stdout',
      });
      // stdout should be "<oid>\n"
      expect(lines[0].data).toMatch(/^[0-9a-f]{40}\n$/);

      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 0,
        terminatedBy: 'EXIT',
      });

      // Status should now be clean, and say so
      lines = [];
      await dispatcher.handleExec({ line: 'git status' });
      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({ t: 'exec-output', stream: 'stdout' });
      expect(lines[0].data).toBe('No hay cambios sin guardar en un commit.\n');
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 0,
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs git commit returning sin-cambios when working tree is clean', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-commit-clean-'));
    try {
      await git.init({ fs, dir: ws });

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'git commit' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'sin-cambios\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
        terminatedBy: 'EXIT',
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('tells the agent a commit was made, so the next push sends it, and only then', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-commit-notify-'));
    try {
      await git.init({ fs, dir: ws });
      const commits = [];
      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({
        workspace: ws,
        fsdServer,
        onCommitted: () => commits.push('committed'),
      });

      await dispatcher.handleExec({ line: 'git commit' });
      expect(commits).toEqual([]);

      await writeFile(join(ws, 'file1.txt'), 'version 1\n');
      await dispatcher.handleExec({ line: 'git commit' });
      expect(commits).toEqual(['committed']);
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs git commit returning rama-no-permitida when HEAD is detached', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'git-test-commit-detached-'));
    try {
      await git.init({ fs, dir: ws });
      await writeFile(join(ws, 'init.txt'), 'init\n');
      await git.add({ fs, dir: ws, filepath: 'init.txt' });
      const oid = await git.commit({
        fs,
        dir: ws,
        author: { name: 'Student', email: 'student@tpi.invalid' },
        message: 'Initial',
      });

      // Detach HEAD
      await writeFile(join(ws, '.git', 'HEAD'), `${oid}\n`);

      // Add pending changes
      await writeFile(join(ws, 'init.txt'), 'modified in detached\n');

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'git commit' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'rama-no-permitida\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
        terminatedBy: 'EXIT',
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });
});
