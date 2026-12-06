import { describe, expect, it, beforeEach } from 'vitest';
import { mkdtemp, rm, writeFile, mkdir, symlink } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createExecDispatcher } from './exec-dispatcher.mjs';
import { registerFsCommands } from './fs-commands.mjs';
import { createFsdServer } from './tpi-fsd.mjs';

// Windows may not permit creating symlinks without extra privileges.
const test = it.skipIf(process.platform === 'win32');

describe('fs-commands (ls, tree, cat)', () => {
  let lines;
  let sent;

  beforeEach(() => {
    lines = [];
    sent = (frame) => lines.push(frame);
  });

  function setupDispatcher({ workspace, fsdServer }) {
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

    registerFsCommands({
      dispatcher,
      fsdClient: fakeFsdClient,
    });

    return dispatcher;
  }

  it('runs ls on workspace root and emits formatted output with exitCode 0', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-ls-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      await writeFile(join(ws, 'file1.txt'), 'content');
      await mkdir(join(ws, 'my_folder'));
      await writeFile(join(ws, 'my_folder', 'file2.txt'), 'sub');

      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });
      await dispatcher.handleExec({ line: 'ls' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stdout',
        data: 'file1.txt\nmy_folder/\n',
      });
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

  it('runs ls on subdirectory and escapes special characters in filenames', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-ls-esc-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      // File with ESC (\x1b) and bidi character U+202E
      const badName = `foo\x1bbar\u202Etest`;
      await writeFile(join(ws, badName), 'scary');

      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });
      await dispatcher.handleExec({ line: 'ls' });

      expect(lines).toHaveLength(2);
      expect(lines[0].stream).toBe('stdout');
      expect(lines[0].data).toBe('foo\\x1bbar\\u{202E}test\n');
      expect(lines[1].exitCode).toBe(0);
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs tree with default depth and custom --depth', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-tree-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      await mkdir(join(ws, 'src', 'main'), { recursive: true });
      await writeFile(join(ws, 'src', 'main', 'App.java'), 'class App {}');
      await writeFile(join(ws, 'pom.xml'), '<project/>');

      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      // Default tree
      await dispatcher.handleExec({ line: 'tree' });
      const treeDone = lines.find((l) => l.t === 'exec-done');
      expect(treeDone.exitCode).toBe(0);

      const treeOut = lines.find((l) => l.t === 'exec-output');
      expect(treeOut.data).toContain('pom.xml');
      expect(treeOut.data).toContain('src/');
      expect(treeOut.data).toContain('main/');
      expect(treeOut.data).toContain('App.java');

      // Tree with --depth 1
      lines.length = 0;
      await dispatcher.handleExec({ line: 'tree --depth 1' });
      const tree1Out = lines.find((l) => l.t === 'exec-output');
      expect(tree1Out.data).toContain('pom.xml');
      expect(tree1Out.data).toContain('src/');
      expect(tree1Out.data).not.toContain('main/');
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('runs cat on UTF-8 regular file', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-cat-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      await writeFile(join(ws, 'hello.txt'), 'Hello world!\nLine 2.\n');

      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });
      await dispatcher.handleExec({ line: 'cat hello.txt' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stdout',
        data: 'Hello world!\nLine 2.\n',
      });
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

  it('runs cat on binary file and outputs archivo-binario', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-cat-bin-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      await writeFile(join(ws, 'app.class'), Buffer.from([0xca, 0xfe, 0xba, 0xbe]));

      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });
      await dispatcher.handleExec({ line: 'cat app.class' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stdout',
        data: 'archivo-binario\n',
      });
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

  it('runs cat on >256 KiB file and truncates output with truncated: true', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-cat-trunc-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      const bigText = 'x'.repeat(300 * 1024);
      await writeFile(join(ws, 'big.txt'), bigText);

      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });
      await dispatcher.handleExec({ line: 'cat big.txt' });

      // Multi-chunk output (each <= 16 KiB)
      const outFrames = lines.filter((l) => l.t === 'exec-output');
      const totalLen = outFrames.reduce((acc, f) => acc + f.data.length, 0);
      expect(totalLen).toBe(256 * 1024);

      const doneFrame = lines.find((l) => l.t === 'exec-done');
      expect(doneFrame).toMatchObject({
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: true,
      });
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  it('fails with exitCode 1 and stderr message on invalid-path or non-existent file/dir', async () => {
    const ws = await mkdtemp(join(tmpdir(), 'fs-cmd-err-'));
    try {
      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      // Missing file
      await dispatcher.handleExec({ line: 'cat non_existent.txt' });
      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'no-existe\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
        terminatedBy: 'EXIT',
      });

      // Missing dir for ls
      lines.length = 0;
      await dispatcher.handleExec({ line: 'ls missing_dir' });
      expect(lines).toHaveLength(2);
      expect(lines[0].stream).toBe('stderr');
      expect(lines[0].data).toBe('no-existe\n');
      expect(lines[1].exitCode).toBe(1);
    } finally {
      await rm(ws, { recursive: true, force: true });
    }
  });

  test('fails when target is a symlink pointing outside workspace or to /proc/1', async () => {
    const temp = await mkdtemp(join(tmpdir(), 'fs-cmd-sym-'));
    try {
      const outside = join(temp, 'outside');
      const ws = join(temp, 'workspace');
      await mkdir(outside);
      await mkdir(ws);

      await writeFile(join(outside, 'proc_mock'), 'cmdline_secret');
      await symlink(join(outside, 'proc_mock'), join(ws, 'sym_secret'));

      const fsdServer = createFsdServer({ root: ws });
      const dispatcher = setupDispatcher({ workspace: ws, fsdServer });

      await dispatcher.handleExec({ line: 'cat sym_secret' });
      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'ruta-invalida\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: 1,
        terminatedBy: 'EXIT',
      });
    } finally {
      await rm(temp, { recursive: true, force: true });
    }
  });
});
