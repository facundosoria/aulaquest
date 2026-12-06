import { describe, expect, it } from 'vitest';
import { mkdtemp, rm, symlink, writeFile, mkdir } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createFsdServer } from './tpi-fsd.mjs';
import { createFsdClient } from './tpi-fsd-client.mjs';

// Windows may not permit creating symlinks without extra privileges.
const test = it.skipIf(process.platform === 'win32');

describe('tpi-fsd server', () => {
  it('creates server and handles basic operations (write, read, stat, rename, delete, list)', async () => {
    const root = await mkdtemp(join(tmpdir(), 'fsd-test-'));
    try {
      const server = createFsdServer({ root });

      // Stat non-existent
      const statMissing = await server.handle({ id: '1', op: 'stat', path: 'missing.txt' });
      expect(statMissing).toEqual({ id: '1', ok: true, path: 'missing.txt', exists: false });

      // Write file
      const writeRes = await server.handle({
        id: '2',
        op: 'write',
        path: 'hello.txt',
        text: 'world',
      });
      expect(writeRes).toEqual({ id: '2', ok: true, path: 'hello.txt', bytesWritten: 5 });

      // Read file
      const readRes = await server.handle({ id: '3', op: 'read', path: 'hello.txt' });
      expect(readRes).toEqual({
        id: '3',
        ok: true,
        path: 'hello.txt',
        text: 'world',
        sizeBytes: 5,
        truncated: false,
      });

      // Stat existing file
      const statRes = await server.handle({ id: '4', op: 'stat', path: 'hello.txt' });
      expect(statRes).toEqual({
        id: '4',
        ok: true,
        path: 'hello.txt',
        exists: true,
        entry: { type: 'file', sizeBytes: 5 },
      });

      // List files
      const listRes = await server.handle({ id: '5', op: 'list' });
      expect(listRes).toEqual({
        id: '5',
        ok: true,
        path: '.',
        paths: ['hello.txt'],
        entries: [{ path: 'hello.txt', type: 'file' }],
      });

      // Rename file
      const renameRes = await server.handle({
        id: '6',
        op: 'rename',
        oldPath: 'hello.txt',
        newPath: 'renamed.txt',
      });
      expect(renameRes).toEqual({ id: '6', ok: true });

      // Delete file
      const delRes = await server.handle({ id: '7', op: 'delete', path: 'renamed.txt' });
      expect(delRes).toEqual({ id: '7', ok: true, path: 'renamed.txt' });

      // Confirm deleted
      const statDeleted = await server.handle({ id: '8', op: 'stat', path: 'renamed.txt' });
      expect(statDeleted.exists).toBe(false);
    } finally {
      await rm(root, { recursive: true, force: true });
    }
  });

  it('rejects path traversal and invalid path segments', async () => {
    const root = await mkdtemp(join(tmpdir(), 'fsd-test-'));
    try {
      const server = createFsdServer({ root });
      const badPaths = ['../outside.txt', '/etc/passwd', '.git/config', 'foo/lost+found/bar'];
      for (const bad of badPaths) {
        const readRes = await server.handle({ id: 'bad', op: 'read', path: bad });
        expect(readRes.ok).toBe(false);
        expect(readRes.error).toBe('invalid-path');
      }
    } finally {
      await rm(root, { recursive: true, force: true });
    }
  });

  test('prevents reading or writing outside workspace when a symlink is swapped', async () => {
    const temp = await mkdtemp(join(tmpdir(), 'fsd-sym-test-'));
    try {
      const outside = join(temp, 'outside');
      const root = join(temp, 'workspace');
      await mkdir(outside);
      await mkdir(root);

      const secretFile = join(outside, 'secret.txt');
      await writeFile(secretFile, 'super-secret-host-data');

      // Create a symlink inside workspace pointing to outside
      const symlinkPath = join(root, 'link-to-outside.txt');
      await symlink(secretFile, symlinkPath);

      const server = createFsdServer({ root });

      // Reading through symlink must be rejected by O_NOFOLLOW / assertNoSymlinkInPath
      const readRes = await server.handle({ id: 'sym1', op: 'read', path: 'link-to-outside.txt' });
      expect(readRes.ok).toBe(false);
      expect(readRes.error).toBe('invalid-path');

      // Writing through symlink must be rejected
      const writeRes = await server.handle({
        id: 'sym2',
        op: 'write',
        path: 'link-to-outside.txt',
        text: 'tampered',
      });
      expect(writeRes.ok).toBe(false);
      expect(writeRes.error).toBe('invalid-path');

      // Stat on symlink must also be rejected
      const statRes = await server.handle({ id: 'sym3', op: 'stat', path: 'link-to-outside.txt' });
      expect(statRes.ok).toBe(false);
      expect(statRes.error).toBe('invalid-path');

      // Also if a directory component is a symlink pointing outside
      const symlinkDir = join(root, 'symdir');
      await symlink(outside, symlinkDir);

      const dirReadRes = await server.handle({ id: 'sym4', op: 'read', path: 'symdir/secret.txt' });
      expect(dirReadRes.ok).toBe(false);
      expect(dirReadRes.error).toBe('invalid-path');
    } finally {
      await rm(temp, { recursive: true, force: true });
    }
  });

  test('recursive delete does not follow directory symlinks outside workspace', async () => {
    const temp = await mkdtemp(join(tmpdir(), 'fsd-del-test-'));
    try {
      const outside = join(temp, 'outside');
      const root = join(temp, 'workspace');
      await mkdir(outside);
      await mkdir(root);

      const secretFile = join(outside, 'important.txt');
      await writeFile(secretFile, 'precious');

      const insideDir = join(root, 'folder');
      await mkdir(insideDir);
      const linkInside = join(insideDir, 'sym_to_outside');
      await symlink(outside, linkInside);

      const server = createFsdServer({ root });
      const delRes = await server.handle({
        id: 'del1',
        op: 'delete',
        path: 'folder',
        recursive: true,
      });
      expect(delRes.ok).toBe(true);

      // Verify the outside directory and its content were NOT deleted
      const statOutside = await fspStat(secretFile);
      expect(statOutside).toBeDefined();
    } finally {
      await rm(temp, { recursive: true, force: true });
    }
  });

  it('enforces maximum response size threshold', async () => {
    const root = await mkdtemp(join(tmpdir(), 'fsd-test-'));
    try {
      const server = createFsdServer({
        root,
        operations: {
          huge() {
            return { data: 'a'.repeat(600 * 1024) };
          },
        },
      });
      const res = await server.handle({ id: 'huge', op: 'huge' });
      expect(res.ok).toBe(false);
      expect(res.error).toBe('response-too-large');
    } finally {
      await rm(root, { recursive: true, force: true });
    }
  });

  describe('T7: ls, tree, cat read-only operations', () => {
    it('handles ls for root and subdirectories with formatting and limits', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-t7-ls-'));
      try {
        const server = createFsdServer({ root });
        await writeFile(join(root, 'b.txt'), 'hello');
        await writeFile(join(root, 'a.txt'), 'world');
        await mkdir(join(root, 'dir1'));
        await writeFile(join(root, 'dir1', 'c.txt'), 'foo');
        await mkdir(join(root, '.git'));
        await writeFile(join(root, '.git', 'secret'), 'shh');
        await mkdir(join(root, 'lost+found'));
        await writeFile(join(root, '.tpi-provisioned'), 'marker');

        const lsRoot = await server.handle({ id: 'ls1', op: 'ls' });
        expect(lsRoot.ok).toBe(true);
        expect(lsRoot.entries).toEqual([
          { name: 'a.txt', type: 'file' },
          { name: 'b.txt', type: 'file' },
          { name: 'dir1', type: 'directory' },
        ]);

        const lsSub = await server.handle({ id: 'ls2', op: 'ls', path: 'dir1' });
        expect(lsSub.ok).toBe(true);
        expect(lsSub.entries).toEqual([{ name: 'c.txt', type: 'file' }]);

        // ls on a regular file fails with ENOTDIR or not-a-directory
        const lsFile = await server.handle({ id: 'ls3', op: 'ls', path: 'a.txt' });
        expect(lsFile.ok).toBe(false);

        // ls on non-existent path
        const lsMissing = await server.handle({ id: 'ls4', op: 'ls', path: 'no_such_dir' });
        expect(lsMissing.ok).toBe(false);
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    it('handles tree with depth limits and formatting', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-t7-tree-'));
      try {
        const server = createFsdServer({ root });
        // Structure:
        // root/
        //   d1/
        //     d2/
        //       d3/
        //         d4/
        //           deep.txt
        //         file3.txt
        //     file1.txt
        //   top.txt
        await mkdir(join(root, 'd1', 'd2', 'd3', 'd4'), { recursive: true });
        await writeFile(join(root, 'top.txt'), 'top');
        await writeFile(join(root, 'd1', 'file1.txt'), 'f1');
        await writeFile(join(root, 'd1', 'd2', 'd3', 'file3.txt'), 'f3');
        await writeFile(join(root, 'd1', 'd2', 'd3', 'd4', 'deep.txt'), 'f4');

        // depth = 1: only root direct entries
        const tree1 = await server.handle({ id: 't1', op: 'tree', depth: 1 });
        expect(tree1.ok).toBe(true);
        expect(tree1.nodes).toEqual([
          { path: 'd1', name: 'd1', type: 'directory', depth: 1 },
          { path: 'top.txt', name: 'top.txt', type: 'file', depth: 1 },
        ]);

        // depth = 2
        const tree2 = await server.handle({ id: 't2', op: 'tree', depth: 2 });
        expect(tree2.ok).toBe(true);
        const paths2 = tree2.nodes.map((n) => n.path);
        expect(paths2).toContain('d1');
        expect(paths2).toContain('d1/d2');
        expect(paths2).toContain('d1/file1.txt');
        expect(paths2).not.toContain('d1/d2/d3');
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    it('handles cat: UTF-8 regular file, binary detection, truncation >256 KiB', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-t7-cat-'));
      try {
        const server = createFsdServer({ root });

        // Normal UTF-8 file
        await writeFile(join(root, 'sample.txt'), 'Hello UTF-8 text!\nSecond line.\n');
        const catRes = await server.handle({ id: 'c1', op: 'cat', path: 'sample.txt' });
        expect(catRes.ok).toBe(true);
        expect(catRes.isBinary).toBe(false);
        expect(catRes.truncated).toBe(false);
        expect(catRes.text).toBe('Hello UTF-8 text!\nSecond line.\n');

        // Binary file with NUL byte
        const binBuf = Buffer.from([0x48, 0x65, 0x00, 0x6c, 0x6f]);
        await writeFile(join(root, 'bin.dat'), binBuf);
        const catBin = await server.handle({ id: 'c2', op: 'cat', path: 'bin.dat' });
        expect(catBin.ok).toBe(true);
        expect(catBin.isBinary).toBe(true);
        expect(catBin.text).toBe('archivo-binario');

        // Invalid UTF-8 sequence
        const invBuf = Buffer.from([0xff, 0xfe, 0xfd]);
        await writeFile(join(root, 'invalid-utf8.dat'), invBuf);
        const catInv = await server.handle({ id: 'c3', op: 'cat', path: 'invalid-utf8.dat' });
        expect(catInv.ok).toBe(true);
        expect(catInv.isBinary).toBe(true);
        expect(catInv.text).toBe('archivo-binario');

        // File > 256 KiB truncated
        const largeBuf = Buffer.alloc(300 * 1024, 'a');
        await writeFile(join(root, 'large.txt'), largeBuf);
        const catLarge = await server.handle({ id: 'c4', op: 'cat', path: 'large.txt' });
        expect(catLarge.ok).toBe(true);
        expect(catLarge.isBinary).toBe(false);
        expect(catLarge.truncated).toBe(true);
        expect(Buffer.byteLength(catLarge.text, 'utf8')).toBe(256 * 1024);

        // Cat on directory fails
        await mkdir(join(root, 'mydir'));
        const catDir = await server.handle({ id: 'c5', op: 'cat', path: 'mydir' });
        expect(catDir.ok).toBe(false);
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    test('rejects symlinks pointing outside workspace or inside workspace (assertNoSymlinkInPath + O_NOFOLLOW)', async () => {
      const temp = await mkdtemp(join(tmpdir(), 'fsd-t7-sym-'));
      try {
        const outside = join(temp, 'outside');
        const root = join(temp, 'workspace');
        await mkdir(outside);
        await mkdir(root);

        await writeFile(join(outside, 'secret.txt'), 'classified');
        await symlink(join(outside, 'secret.txt'), join(root, 'sym_secret.txt'));
        await symlink(outside, join(root, 'sym_outside_dir'));

        const server = createFsdServer({ root });

        const catSym = await server.handle({ id: 's1', op: 'cat', path: 'sym_secret.txt' });
        expect(catSym.ok).toBe(false);
        expect(catSym.error).toBe('invalid-path');

        const lsSym = await server.handle({ id: 's2', op: 'ls', path: 'sym_outside_dir' });
        expect(lsSym.ok).toBe(false);
        expect(lsSym.error).toBe('invalid-path');

        const treeSym = await server.handle({ id: 's3', op: 'tree', path: 'sym_outside_dir' });
        expect(treeSym.ok).toBe(false);
        expect(treeSym.error).toBe('invalid-path');
      } finally {
        await rm(temp, { recursive: true, force: true });
      }
    });
  });

  describe('T8: git read-only operations (git-status, git-diff, git-log)', () => {
    it('handles git-status, git-diff, and git-log directly on fsd server', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-t8-git-'));
      try {
        const { default: gitLib } = await import('isomorphic-git');
        const fsLib = await import('node:fs');
        await gitLib.init({ fs: fsLib, dir: root });

        await writeFile(join(root, 'hello.txt'), 'line 1\nline 2\n');
        await gitLib.add({ fs: fsLib, dir: root, filepath: 'hello.txt' });
        await gitLib.commit({
          fs: fsLib,
          dir: root,
          author: { name: 'Student', email: 'student@tpi.invalid' },
          message: 'Initial commit\n\nExtended body\n',
        });

        // Modify file
        await writeFile(join(root, 'hello.txt'), 'line 1\nline 2 (modified)\n');
        // Add untracked
        await writeFile(join(root, 'untracked.txt'), 'new\n');

        const server = createFsdServer({ root });

        // Test git-status
        const statusRes = await server.handle({ id: 'g1', op: 'git-status' });
        expect(statusRes.ok).toBe(true);
        expect(statusRes.lines).toContain(' M hello.txt');
        expect(statusRes.lines).toContain('?? untracked.txt');

        // Test git-diff
        const diffRes = await server.handle({ id: 'g2', op: 'git-diff' });
        expect(diffRes.ok).toBe(true);
        expect(diffRes.diff).toContain('--- a/hello.txt\n+++ b/hello.txt\n');
        expect(diffRes.diff).toContain('-line 2\n+line 2 (modified)\n');

        // Test git-log
        const logRes = await server.handle({ id: 'g3', op: 'git-log', n: 5 });
        expect(logRes.ok).toBe(true);
        expect(logRes.entries).toHaveLength(1);
        expect(logRes.entries[0].author).toBe('Student');
        expect(logRes.entries[0].message).toBe('Initial commit');
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    it('uses local identity for both commit operations and falls back when absent', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-identity-'));
      try {
        const git = (await import('isomorphic-git')).default;
        const fs = await import('node:fs');
        await git.init({ fs, dir: root });
        const server = createFsdServer({ root });
        const verify = async (oid, name, email) => {
          const { commit } = await git.readCommit({ fs, dir: root, oid });
          expect(commit.author).toMatchObject({ name, email });
          expect(commit.committer).toMatchObject({ name, email });
        };
        await writeFile(join(root, 'work'), 'one');
        const first = await server.handle({ id: '1', op: 'git-commit' });
        await verify(first.oid, 'Alumno TPI', 'alumno@tpi.local');
        await writeFile(join(root, 'work'), 'two changed');
        const second = await server.handle({ id: '2', op: 'git-snapshot' });
        await verify(second.commitOid, 'Student', 'student@tpi.invalid');
        await git.setConfig({ fs, dir: root, path: 'user.name', value: 'student-login' });
        await git.setConfig({ fs, dir: root, path: 'user.email', value: 'student@example.com' });
        await writeFile(join(root, 'work'), 'three changed again');
        const third = await server.handle({ id: '3', op: 'git-commit' });
        await verify(third.oid, 'student-login', 'student@example.com');
        await writeFile(join(root, 'work'), 'four changed once again');
        const fourth = await server.handle({
          id: '4',
          op: 'git-snapshot',
          author: { name: 'Other', email: 'other@example.com' },
        });
        await verify(fourth.commitOid, 'student-login', 'student@example.com');
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    test('handles git-commit: commits on branch, rejects sin-cambios, detached head, and symlinks', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-git-commit-'));
      const outside = await mkdtemp(join(tmpdir(), 'fsd-git-commit-outside-'));
      try {
        const { default: gitLib } = await import('isomorphic-git');
        const fsLib = await import('node:fs');
        await gitLib.init({ fs: fsLib, dir: root });

        const server = createFsdServer({ root });

        // 1. sin-cambios when working tree is clean
        const emptyRes = await server.handle({ id: 'c0', op: 'git-commit' });
        expect(emptyRes.ok).toBe(false);
        expect(emptyRes.error).toBe('sin-cambios');

        // 2. successful commit of new file
        await writeFile(join(root, 'work.txt'), 'hello student');
        const commitRes = await server.handle({ id: 'c1', op: 'git-commit' });
        expect(commitRes.ok).toBe(true);
        expect(typeof commitRes.oid).toBe('string');
        expect(commitRes.oid).toHaveLength(40);

        // Verify commit author and message in git log
        const logRes = await server.handle({ id: 'c1-log', op: 'git-log', n: 1 });
        expect(logRes.ok).toBe(true);
        expect(logRes.entries[0].author).toBe('Alumno TPI');
        expect(logRes.entries[0].message).toContain('tpi: checkpoint ');

        // 3. sin-cambios after commit
        const cleanRes = await server.handle({ id: 'c2', op: 'git-commit' });
        expect(cleanRes.ok).toBe(false);
        expect(cleanRes.error).toBe('sin-cambios');

        // 4. commit modified and deleted files
        await writeFile(join(root, 'work.txt'), 'hello student modified');
        await writeFile(join(root, 'extra.txt'), 'temp');
        await gitLib.add({ fs: fsLib, dir: root, filepath: 'extra.txt' });
        await gitLib.commit({
          fs: fsLib,
          dir: root,
          author: { name: 'Alumno TPI', email: 'alumno@tpi.local' },
          message: 'checkpoint',
        });
        await rm(join(root, 'extra.txt'));

        const commit2Res = await server.handle({ id: 'c3', op: 'git-commit' });
        expect(commit2Res.ok).toBe(true);
        expect(commit2Res.oid).toHaveLength(40);

        // 5. detached head: rama-no-permitida
        await writeFile(join(root, 'work.txt'), 'modify for detached test');
        const headFile = join(root, '.git', 'HEAD');
        await writeFile(headFile, `${commit2Res.oid}\n`);

        const detachedRes = await server.handle({ id: 'c4', op: 'git-commit' });
        expect(detachedRes.ok).toBe(false);
        expect(detachedRes.error).toBe('rama-no-permitida');

        // Restore HEAD to master/main
        const branchRef = (await fspStat(join(root, '.git', 'refs', 'heads', 'main')))
          ? 'ref: refs/heads/main\n'
          : 'ref: refs/heads/master\n';
        await writeFile(headFile, branchRef);

        // 6. symlink in git rejects with symlink-in-git
        const secretFile = join(outside, 'secret.txt');
        await writeFile(secretFile, 'classified');
        const targetRef = (await fspStat(join(root, '.git', 'refs', 'heads', 'main')))
          ? join(root, '.git', 'refs', 'heads', 'main')
          : join(root, '.git', 'refs', 'heads', 'master');
        await rm(targetRef);
        await symlink(secretFile, targetRef);

        const symlinkRes = await server.handle({ id: 'c5', op: 'git-commit' });
        expect(symlinkRes.ok).toBe(false);
        expect(symlinkRes.error).toContain('symlink-in-git');
      } finally {
        await rm(root, { recursive: true, force: true });
        await rm(outside, { recursive: true, force: true });
      }
    });

    it('creates snapshots and packs objects with git-snapshot and git-pack', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-t04b-git-'));
      try {
        const { default: gitLib } = await import('isomorphic-git');
        const fsLib = await import('node:fs');
        await gitLib.init({ fs: fsLib, dir: root });

        await writeFile(join(root, 'work.txt'), 'student code');
        const server = createFsdServer({ root });

        // git-snapshot should stage and commit work.txt
        const snapRes = await server.handle({
          id: 's1',
          op: 'git-snapshot',
          message: 'My snapshot commit',
        });
        expect(snapRes.ok).toBe(true);
        expect(snapRes.committed).toBe(true);
        expect(typeof snapRes.commitOid).toBe('string');
        expect(snapRes.commitOid).toHaveLength(40);

        // Submitting again with no changes returns committed: false
        const snapClean = await server.handle({ id: 's2', op: 'git-snapshot' });
        expect(snapClean.ok).toBe(true);
        expect(snapClean.committed).toBe(false);

        // git-pack packs the commit object
        const packRes = await server.handle({
          id: 'p1',
          op: 'git-pack',
          oids: [snapRes.commitOid],
        });
        expect(packRes.ok).toBe(true);
        expect(typeof packRes.packBase64).toBe('string');
        expect(packRes.packBase64.length).toBeGreaterThan(0);
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    it('leaves the Maven build output in target/ out of git status, commits and snapshots', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-git-target-'));
      try {
        const { default: gitLib } = await import('isomorphic-git');
        const fsLib = await import('node:fs');
        await gitLib.init({ fs: fsLib, dir: root });
        const server = createFsdServer({ root });

        await writeFile(join(root, 'Main.java'), 'class Main {}');
        const first = await server.handle({ id: 't1', op: 'git-commit' });
        expect(first.ok).toBe(true);

        await mkdir(join(root, 'target', 'surefire-reports'), { recursive: true });
        await writeFile(join(root, 'target', 'surefire-reports', 'TEST.xml'), '<testsuite/>');
        await writeFile(join(root, 'targets.txt'), 'not build output');

        const status = await server.handle({ id: 't2', op: 'git-status' });
        expect(status.lines).toEqual(['?? targets.txt']);

        const snap = await server.handle({ id: 't3', op: 'git-snapshot' });
        expect(snap.committed).toBe(true);
        const files = await gitLib.listFiles({ fs: fsLib, dir: root });
        expect(files.sort()).toEqual(['Main.java', 'targets.txt']);

        await writeFile(
          join(root, 'target', 'surefire-reports', 'TEST.xml'),
          '<testsuite time="2"/>',
        );
        const clean = await server.handle({ id: 't4', op: 'git-status' });
        expect(clean.lines).toEqual([]);
        const nothing = await server.handle({ id: 't5', op: 'git-commit' });
        expect(nothing.error).toBe('sin-cambios');
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });

    it('runs an overlapping snapshot and git commit one after the other, so both stay on the branch', async () => {
      const root = await mkdtemp(join(tmpdir(), 'fsd-git-overlap-'));
      try {
        const { default: gitLib } = await import('isomorphic-git');
        const fsLib = await import('node:fs');
        await gitLib.init({ fs: fsLib, dir: root });
        const server = createFsdServer({ root });
        await writeFile(join(root, 'Main.java'), 'class Main {}');
        expect((await server.handle({ id: 'o0', op: 'git-commit' })).ok).toBe(true);

        await writeFile(join(root, 'Main.java'), 'class Main { int a; }');
        await writeFile(join(root, 'Other.java'), 'class Other {}');
        const [snap, commit] = await Promise.all([
          server.handle({ id: 'o1', op: 'git-snapshot' }),
          server.handle({ id: 'o2', op: 'git-commit' }),
        ]);

        expect(snap.committed).toBe(true);
        expect(commit.error).toBe('sin-cambios');
        const log = await gitLib.log({ fs: fsLib, dir: root });
        expect(log[0].oid).toBe(snap.commitOid);
        expect(log).toHaveLength(2);
      } finally {
        await rm(root, { recursive: true, force: true });
      }
    });
    test('rejects git-snapshot and git-pack with symlink-in-git when .git/refs or objects are symlinks', async () => {
      const temp = await mkdtemp(join(tmpdir(), 'fsd-t04b-sym-'));
      try {
        const outside = join(temp, 'outside');
        const root = join(temp, 'workspace');
        await mkdir(outside);
        await mkdir(root);

        const secretFile = join(outside, 'secret.txt');
        await writeFile(secretFile, 'classified-info');

        const { default: gitLib } = await import('isomorphic-git');
        const fsLib = await import('node:fs');
        await gitLib.init({ fs: fsLib, dir: root });
        await writeFile(join(root, 'file.txt'), 'regular');
        await gitLib.add({ fs: fsLib, dir: root, filepath: 'file.txt' });
        const initialOid = await gitLib.commit({
          fs: fsLib,
          dir: root,
          author: { name: 'Student', email: 'student@tpi.invalid' },
          message: 'Init',
        });

        const server = createFsdServer({ root });

        // 1. Symlink in .git/refs/heads/master or main
        const branchRef = join(root, '.git', 'refs', 'heads', 'master');
        const altBranchRef = join(root, '.git', 'refs', 'heads', 'main');
        const targetRef = (await fspStat(branchRef)) ? branchRef : altBranchRef;
        if (await fspStat(targetRef)) {
          await rm(targetRef);
          await symlink(secretFile, targetRef);
        }

        const snapErrRef = await server.handle({ id: 'err-ref', op: 'git-snapshot' });
        expect(snapErrRef.ok).toBe(false);
        expect(snapErrRef.error).toContain('symlink-in-git');

        const packErrRef = await server.handle({
          id: 'err-pack-ref',
          op: 'git-pack',
          oids: [initialOid],
        });
        expect(packErrRef.ok).toBe(false);
        expect(packErrRef.error).toContain('symlink-in-git');

        // Restore ref, now symlink an object
        if (await fspStat(targetRef)) {
          await rm(targetRef);
          await writeFile(targetRef, initialOid + '\n');
        }

        const objDir = join(root, '.git', 'objects', initialOid.slice(0, 2));
        const objFile = join(objDir, initialOid.slice(2));
        await rm(objFile);
        await symlink(secretFile, objFile);

        const snapErrObj = await server.handle({ id: 'err-obj', op: 'git-snapshot' });
        expect(snapErrObj.ok).toBe(false);
        expect(snapErrObj.error).toContain('symlink-in-git');

        const packErrObj = await server.handle({
          id: 'err-pack-obj',
          op: 'git-pack',
          oids: [initialOid],
        });
        expect(packErrObj.ok).toBe(false);
        expect(packErrObj.error).toContain('symlink-in-git');
      } finally {
        await rm(temp, { recursive: true, force: true });
      }
    });
  });
});

async function fspStat(path) {
  const { stat } = await import('node:fs/promises');
  return stat(path).catch(() => undefined);
}

describe('tpi-fsd client sandbox requirement', () => {
  it('refuses to start the daemon unsandboxed unless explicitly allowed', async () => {
    const spawnProcess = () => {
      throw new Error('must not spawn');
    };
    const client = createFsdClient({
      workspace: '/workspace',
      spawnProcess,
      fsClient: { existsSync: () => false },
    });
    await expect(client.send('stat', { path: 'a.txt' })).rejects.toThrow('fsd-sandbox-unavailable');
  });
});
