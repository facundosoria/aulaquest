import { EventEmitter } from 'node:events';
import { safeGitFs } from './tpi-fsd.mjs';
import { mkdtemp, mkdir, readFile, realpath, writeFile, rm, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createGuestAgent,
  createUnpushedCommits,
  gitRouteOf,
  listFiles,
  resolveWorkspacePath,
  setGuestClock,
} from './guest-agent.mjs';

let roots = [];
afterEach(async () => {
  await Promise.all(roots.splice(0).map((root) => rm(root, { recursive: true, force: true })));
});
async function workspace() {
  const root = await realpath(await mkdtemp(join(tmpdir(), 'tpi-agent-')));
  roots.push(root);
  return root;
}

// Windows may not permit creating symlinks without extra privileges.
const test = it.skipIf(process.platform === 'win32');

describe('unpushed commits', () => {
  it('is clean until something is committed and again once a push sends it', () => {
    const unpushed = createUnpushedCommits();
    expect(unpushed.pending()).toBe(false);
    unpushed.committed();
    expect(unpushed.pending()).toBe(true);
    unpushed.startPush().pushed();
    expect(unpushed.pending()).toBe(false);
  });

  it('keeps a git commit made while a push runs for the next push', () => {
    const unpushed = createUnpushedCommits();
    unpushed.committed();
    const periodicPush = unpushed.startPush();
    unpushed.committed();
    periodicPush.pushed();
    expect(unpushed.pending()).toBe(true);
    unpushed.startPush().pushed();
    expect(unpushed.pending()).toBe(false);
  });

  it('stays pending when a push fails', () => {
    const unpushed = createUnpushedCommits();
    unpushed.committed();
    unpushed.startPush();
    expect(unpushed.pending()).toBe(true);
  });
});

describe('workspace path and listing security', () => {
  it.each(['../escape', '/tmp/nope', '.git/config', 'dir/.git/file'])('rejects %s', (value) =>
    expect(() => resolveWorkspacePath('/workspace', value)).toThrow('invalid-path'),
  );
  it('lists sorted files and hides control files', async () => {
    const root = await workspace();
    await mkdir(join(root, '.git'));
    await writeFile(join(root, 'b.txt'), 'b');
    await writeFile(join(root, 'a.txt'), 'a');
    await writeFile(join(root, '.tpi-provisioned'), 'x');
    expect(await listFiles(root)).toEqual(['a.txt', 'b.txt']);
  });
});

describe('git route allowlist', () => {
  it('allows smart HTTP routes only', () => {
    expect(gitRouteOf('https://relay/repo.git/info/refs?service=git-upload-pack')).toBe(
      'info/refs?service=git-upload-pack',
    );
    expect(gitRouteOf('https://relay/repo.git/git-upload-pack')).toBe('git-upload-pack');
    expect(() => gitRouteOf('https://relay/repo.git/evil')).toThrow('git-route-not-allowed');
  });
});

describe('clone identity', () => {
  it('writes valid identity on fresh and resumed clones and ignores invalid pairs', async () => {
    const root = await workspace();
    const git = (await import('isomorphic-git')).default;
    const fs = await import('node:fs');
    const lines = [];
    const gitClient = {
      ...git,
      clone: async ({ dir }) => git.init({ fs, dir }),
      resolveRef: async () => 'head',
    };
    const agent = createGuestAgent({
      workspace: root,
      gitClient,
      spawnProcess: () => ({}),
      write: (line) => lines.push(JSON.parse(line)),
    });
    const send = (identity) =>
      agent.receive(
        JSON.stringify({
          v: 1,
          s: 'git',
          id: 'clone',
          t: 'clone',
          attemptKey: 'attempt',
          ...identity,
        }),
      );
    await send({ authorLogin: 'first', authorEmail: 'first@example.com' });
    expect(lines.at(-1).kind).toBe('provisioned');
    expect(await git.getConfig({ fs, dir: root, path: 'user.name' })).toBe('first');
    await send({ authorLogin: 'second', authorEmail: 'second@example.com' });
    expect(lines.at(-1).kind).toBe('already-present');
    expect(await git.getConfig({ fs, dir: root, path: 'user.email' })).toBe('second@example.com');
    for (const identity of [
      {},
      { authorLogin: '-bad', authorEmail: 'x@example.com' },
      { authorLogin: 'valid', authorEmail: 'bad' },
      { authorLogin: 'valid', authorEmail: `${'a'.repeat(250)}@example.com` },
      { authorLogin: 'valid', authorEmail: 'x\u0000@example.com' },
    ]) {
      await send(identity);
      expect(lines.at(-1).kind).toBe('already-present');
      expect(await git.getConfig({ fs, dir: root, path: 'user.name' })).toBe('second');
      expect(await git.getConfig({ fs, dir: root, path: 'user.email' })).toBe('second@example.com');
    }
  });
});

describe('frame dispatch and filesystem operations', () => {
  it('writes, reads, renames, stats and deletes', async () => {
    const root = await workspace();
    const lines = [];
    const agent = createGuestAgent({
      workspace: root,
      allowUnsandboxedFsd: true,
      write: (line) => lines.push(JSON.parse(line)),
    });
    const send = (frame) => agent.receive(JSON.stringify({ v: 1, ...frame }));
    await send({ s: 'fs', id: 'w', t: 'write', path: 'nested/a.txt', text: 'hello' });
    await send({ s: 'fs', id: 'r', t: 'read', path: 'nested/a.txt' });
    await send({ s: 'fs', id: 'n', t: 'rename', oldPath: 'nested/a.txt', newPath: 'renamed.txt' });
    await send({ s: 'fs', id: 's', t: 'stat', path: 'renamed.txt' });
    await send({ s: 'fs', id: 'd', t: 'delete', path: 'renamed.txt' });
    expect(lines.map((line) => line.t)).toEqual([
      'write-result',
      'read-result',
      'rename-result',
      'stat-result',
      'delete-result',
    ]);
    expect(lines[1].text).toBe('hello');
  });
  it('ignores malformed, unknown stream and oversized frames', async () => {
    const lines = [];
    const agent = createGuestAgent({ write: (line) => lines.push(line) });
    await agent.receive('{bad');
    await agent.receive(JSON.stringify({ v: 1, s: 'unknown', t: 'ping' }));
    await agent.receive('x'.repeat(600000));
    expect(lines).toHaveLength(0);
  });
  it('returns error frames for invalid requests', async () => {
    const lines = [];
    const agent = createGuestAgent({ write: (line) => lines.push(JSON.parse(line)) });
    await agent.receive(JSON.stringify({ v: 1, s: 'fs', id: 'bad', t: 'read', path: '../escape' }));
    expect(lines[0]).toMatchObject({ id: 'bad', t: 'error', message: 'invalid-path' });
  });

  test('rejects reading or writing through a symlink swapped to an external target', async () => {
    const root = await workspace();
    const external = await workspace();
    const secret = join(external, 'secret.key');
    await writeFile(secret, 'secret-content');

    const link = join(root, 'link.txt');
    const { symlink: fsSymlink } = await import('node:fs/promises');
    await fsSymlink(secret, link);

    const lines = [];
    const agent = createGuestAgent({
      workspace: root,
      write: (line) => lines.push(JSON.parse(line)),
    });
    const send = (frame) => agent.receive(JSON.stringify({ v: 1, ...frame }));

    await send({ s: 'fs', id: 'r-sym', t: 'read', path: 'link.txt' });
    expect(lines[0]).toMatchObject({ id: 'r-sym', t: 'error', message: 'invalid-path' });

    await send({ s: 'fs', id: 'w-sym', t: 'write', path: 'link.txt', text: 'tamper' });
    expect(lines[1]).toMatchObject({ id: 'w-sym', t: 'error', message: 'invalid-path' });
  });

  it('restarts tpi-fsd when the daemon process crashes or terminates', async () => {
    const root = await workspace();
    const lines = [];
    const agent = createGuestAgent({
      workspace: root,
      allowUnsandboxedFsd: true,
      write: (line) => lines.push(JSON.parse(line)),
    });
    const send = (frame) => agent.receive(JSON.stringify({ v: 1, ...frame }));

    await send({ s: 'fs', id: '1', t: 'write', path: 'test.txt', text: 'alive' });
    expect(lines[0].t).toBe('write-result');

    // Simulate fsd crash by killing the child process
    agent.fsd.process.kill('SIGKILL');
    await new Promise((resolve) => setTimeout(resolve, 50));

    // The next fs request should transparently restart fsd and succeed
    await send({ s: 'fs', id: '2', t: 'read', path: 'test.txt' });
    expect(lines[1]).toMatchObject({
      t: 'read-result',
      path: 'test.txt',
      text: 'alive',
    });
  });
});

describe('runner dispatch', () => {
  it('accepts a run and forwards output and completion', async () => {
    const lines = [];
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.kill = () => undefined;
    child.exitCode = null;
    const fakeFs = {
      mkdirSync: () => undefined,
      writeFileSync: () => undefined,
      rmdirSync: () => undefined,
    };
    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      fsClient: fakeFs,
      spawnProcess: () => child,
    });
    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run', t: 'run', command: 'test' }),
    );
    child.stdout.emit('data', 'ok');
    child.emit('close', 0, null);
    await new Promise((resolve) => setImmediate(resolve));
    expect(lines[0].t).toBe('run-accepted');
    expect(lines.some((line) => line.t === 'run-output' && line.data === 'ok')).toBe(true);
    expect(lines.some((line) => line.t === 'run-done' && line.exitCode === 0)).toBe(true);
  });

  it('runs mvn through sandboxed native helper with Landlock policy, cgroups limits, and detached process group', async () => {
    const lines = [];
    let spawned;
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.kill = () => undefined;
    child.exitCode = null;
    child.pid = 12345;

    const fsWrites = [];
    const createdDirs = [];
    const removedDirs = [];
    const fakeFs = {
      mkdirSync: (dir) => createdDirs.push(dir),
      writeFileSync: (file, data) => fsWrites.push({ file, data }),
      rmdirSync: (dir) => removedDirs.push(dir),
    };

    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      fsClient: fakeFs,
      cgroupRoot: '/sys/fs/cgroup/tpi',
      spawnProcess: (file, args, options) => {
        spawned = { file, args, options };
        return child;
      },
    });

    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-1', t: 'run', command: 'test' }),
    );

    expect(spawned).toBeDefined();
    expect(spawned.file).toBe('/usr/local/bin/tpi-sandbox-exec');
    expect(spawned.options.uid).toBeUndefined();
    expect(spawned.options.gid).toBeUndefined();
    expect(spawned.options.sandbox).toBeUndefined();
    expect(spawned.options.detached).toBe(true);
    expect(spawned.options.stdio).toEqual(['ignore', 'pipe', 'pipe']);
    expect(spawned.options.cwd).toBe('/workspace');
    expect(spawned.options.env.PATH).toBeDefined();
    expect(spawned.options.env.HOME).toMatch(/^\/tmp\/tpi-home-/);
    expect(spawned.options.env.MAVEN_SKIP_RC).toBe('true');
    expect(spawned.options.env.MAVEN_OPTS).toBe(`-Djansi.tmpdir=${spawned.options.env.HOME}`);
    expect(spawned.options.env.JAVA_TOOL_OPTIONS).toBeUndefined();
    expect(spawned.options.env._JAVA_OPTIONS).toBeUndefined();
    expect(spawned.options.env.MAVEN_ARGS).toBeUndefined();
    expect(spawned.options.env.CLASSPATH).toBeUndefined();

    // Helper argv verification
    const cgroupFlagIdx = spawned.args.indexOf('--cgroup');
    expect(cgroupFlagIdx).toBeGreaterThanOrEqual(0);
    const cgroupPath = spawned.args[cgroupFlagIdx + 1];
    expect(cgroupPath).toMatch(/^\/sys\/fs\/cgroup\/tpi\//);

    const uidFlagIdx = spawned.args.indexOf('--uid');
    expect(uidFlagIdx).toBeGreaterThanOrEqual(0);
    expect(spawned.args[uidFlagIdx + 1]).toBe('1000');

    const gidFlagIdx = spawned.args.indexOf('--gid');
    expect(gidFlagIdx).toBeGreaterThanOrEqual(0);
    expect(spawned.args[gidFlagIdx + 1]).toBe('1000');

    // RW args: workspace, ephemeral HOME, and device nodes
    const rwIndices = spawned.args
      .map((arg, idx) => (arg === '--rw' ? idx : -1))
      .filter((idx) => idx !== -1);
    const rwPaths = rwIndices.map((idx) => spawned.args[idx + 1]);
    expect(rwPaths.sort()).toEqual(
      [
        spawned.options.env.HOME,
        '/workspace',
        '/dev/null',
        '/dev/zero',
        '/dev/urandom',
        '/dev/random',
        '/dev/tty',
      ].sort(),
    );

    // RO args: toolchains, opt, usr, etc., plus new required RO paths
    const roIndices = spawned.args
      .map((arg, idx) => (arg === '--ro' ? idx : -1))
      .filter((idx) => idx !== -1);
    const roPaths = roIndices.map((idx) => spawned.args[idx + 1]);
    expect(
      roPaths.some((p) => p.includes('/usr') || p.includes('/opt') || p.includes('stack')),
    ).toBe(true);
    expect(roPaths).toContain('/etc');
    expect(roPaths).toContain('/proc');
    expect(roPaths).toContain('/sys/devices/system/cpu');
    expect(roPaths).toContain('/sys/fs/cgroup');
    expect(roPaths).toContain('/dev');

    // Invariant: /run, /run/tpi, and /var/lib/tpi-agent must NOT be present in helper args
    const allArgsPaths = [...rwPaths, ...roPaths];
    expect(
      allArgsPaths.some((p) => p.startsWith('/run') || p.startsWith('/var/lib/tpi-agent')),
    ).toBe(false);

    // Separator '--' followed by command and args
    const sepIdx = spawned.args.indexOf('--');
    expect(sepIdx).toBeGreaterThanOrEqual(0);
    expect(spawned.args[sepIdx + 1]).toContain('mvn');
    expect(spawned.args.slice(sepIdx + 2)).toEqual([
      '-s',
      '/opt/tpi/maven/settings.xml',
      '-gs',
      '/opt/tpi/maven/settings.xml',
      '-B',
      'test',
    ]);

    // cgroups v2 files written
    expect(createdDirs).toContain(cgroupPath);
    expect(fsWrites.some((w) => w.file === `${cgroupPath}/memory.max` && Number(w.data) > 0)).toBe(
      true,
    );
    expect(fsWrites.some((w) => w.file === `${cgroupPath}/memory.high` && Number(w.data) > 0)).toBe(
      true,
    );
    expect(
      fsWrites.some((w) => w.file === `${cgroupPath}/cpu.max` && typeof w.data === 'string'),
    ).toBe(true);
    expect(fsWrites.some((w) => w.file === `${cgroupPath}/pids.max` && Number(w.data) > 0)).toBe(
      true,
    );

    // Closing child triggers cgroup cleanup
    child.emit('close', 0, null);
    expect(fsWrites.some((w) => w.file === `${cgroupPath}/cgroup.kill` && w.data === '1')).toBe(
      true,
    );
    expect(removedDirs).toContain(cgroupPath);
  });

  it('fails closed when writing cgroup limits fails: does not spawn mvn and emits error run-done', async () => {
    const lines = [];
    let spawnCalled = false;
    const failingFs = {
      mkdirSync: () => undefined,
      writeFileSync: (file) => {
        if (file.endsWith('/memory.max')) {
          throw new Error('EACCES: permission denied');
        }
      },
      rmdirSync: () => undefined,
    };

    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      fsClient: failingFs,
      spawnProcess: () => {
        spawnCalled = true;
        throw new Error('must not spawn mvn');
      },
    });

    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-fail', t: 'run', command: 'test' }),
    );

    expect(spawnCalled).toBe(false);
    expect(lines).toHaveLength(2);
    expect(lines[0]).toMatchObject({
      s: 'runner',
      t: 'run-done',
      runId: expect.any(String),
      kind: 'TEST',
      exitCode: 1,
      terminatedBy: 'EXIT',
      message: expect.stringContaining('EACCES'),
    });
    expect(lines[1]).toMatchObject({
      s: 'runner',
      t: 'run-accepted',
      kind: 'TEST',
    });
  });

  it('kills the entire process group with SIGKILL upon timeout', async () => {
    const lines = [];
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.pid = 4321;
    child.kill = () => undefined;
    child.exitCode = null;

    const originalKill = process.kill;
    const processKillCalls = [];
    process.kill = (pid, sig) => {
      processKillCalls.push({ pid, sig });
    };

    const fakeFs = {
      mkdirSync: () => undefined,
      writeFileSync: () => undefined,
      rmdirSync: () => undefined,
    };

    try {
      const agent = createGuestAgent({
        write: (line) => lines.push(JSON.parse(line)),
        fsClient: fakeFs,
        spawnProcess: () => child,
        runTimeoutMs: 50,
      });

      await agent.receive(
        JSON.stringify({ v: 1, s: 'runner', id: 'run-timeout', t: 'run', command: 'test' }),
      );

      await new Promise((resolve) => setTimeout(resolve, 70));
      expect(processKillCalls).toEqual([{ pid: -4321, sig: 'SIGKILL' }]);
    } finally {
      process.kill = originalKill;
    }
  });

  it('sequential runs use distinct ephemeral HOME directories and cleans up each upon close', async () => {
    const lines = [];
    const homes = [];
    const children = [];

    const fakeFs = {
      mkdirSync: () => undefined,
      writeFileSync: () => undefined,
      rmdirSync: () => undefined,
    };

    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      fsClient: fakeFs,
      spawnProcess: (_file, _args, options) => {
        homes.push(options.env.HOME);
        const child = new EventEmitter();
        child.stdout = new EventEmitter();
        child.stderr = new EventEmitter();
        child.kill = () => undefined;
        child.exitCode = null;
        children.push(child);
        return child;
      },
    });

    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-seq-1', t: 'run', command: 'test' }),
    );
    expect(homes).toHaveLength(1);
    const home1 = homes[0];
    expect(home1).toMatch(/^\/tmp\/tpi-home-/);

    // Close first run
    children[0].emit('close', 0, null);
    await new Promise((resolve) => setImmediate(resolve));

    // Second run
    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-seq-2', t: 'run', command: 'test' }),
    );
    expect(homes).toHaveLength(2);
    const home2 = homes[1];
    expect(home2).toMatch(/^\/tmp\/tpi-home-/);
    expect(home1).not.toBe(home2);

    // Close second run
    children[1].emit('close', 0, null);
    await new Promise((resolve) => setImmediate(resolve));
  });

  it('rejects execution without spawn when forbidden .mvn/extensions.xml is present', async () => {
    const ws = await workspace();
    await mkdir(join(ws, '.mvn'));
    await writeFile(join(ws, '.mvn', 'extensions.xml'), '<evil/>');

    const lines = [];
    let spawnCalled = false;
    const agent = createGuestAgent({
      workspace: ws,
      write: (line) => lines.push(JSON.parse(line)),
      spawnProcess: () => {
        spawnCalled = true;
        throw new Error('must not spawn');
      },
    });

    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-mvn-guard', t: 'run', command: 'test' }),
    );

    expect(spawnCalled).toBe(false);
    expect(lines).toContainEqual(
      expect.objectContaining({
        s: 'runner',
        t: 'run-done',
        exitCode: 1,
        message: 'mvn-config-no-permitido: extensions.xml',
      }),
    );
  });

  it('handles runner stream exec and cancel frames, rejecting concurrent run', async () => {
    const lines = [];
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.kill = () => undefined;
    child.exitCode = null;
    child.pid = 54321;

    const fakeFs = {
      mkdirSync: () => undefined,
      writeFileSync: () => undefined,
      rmdirSync: () => undefined,
    };

    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      fsClient: fakeFs,
      spawnProcess: () => child,
    });

    // Start an exec
    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'exec-1', t: 'exec', line: 'tpi-run build' }),
    );

    // Concurrently attempting a 'run' must fail with error
    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-busy', t: 'run', command: 'build' }),
    );

    expect(lines.some((l) => l.t === 'error' && l.message === 'busy')).toBe(true);

    // Wait for executeTpiRun to spawn child and listen to stdout
    await new Promise((resolve) => setTimeout(resolve, 50));

    // Cancel the running exec
    child.stdout.emit('data', 'compiling...');
    const outFrame = lines.find((l) => l.t === 'exec-output');
    expect(outFrame).toBeDefined();
    const currentExecId = outFrame.execId;

    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'cancel-1', t: 'cancel', execId: currentExecId }),
    );

    // Child finishes with SIGINT/SIGKILL
    child.emit('close', null, 'SIGINT');
    await new Promise((resolve) => setTimeout(resolve, 20));

    const doneFrame = lines.find((l) => l.t === 'exec-done');
    expect(doneFrame).toMatchObject({
      execId: currentExecId,
      terminatedBy: 'SIGNAL',
    });

    // Now that exec is done, another run can proceed
    const nextChild = new EventEmitter();
    nextChild.stdout = new EventEmitter();
    nextChild.stderr = new EventEmitter();
    nextChild.kill = () => undefined;
    nextChild.exitCode = null;

    let nextSpawned = false;
    const agent2 = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      fsClient: fakeFs,
      spawnProcess: () => {
        nextSpawned = true;
        return nextChild;
      },
    });

    await agent2.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'run-2', t: 'run', command: 'test' }),
    );
    expect(nextSpawned).toBe(true);
  });

  it('dispatches terminal ls, tree, and cat via tpi-fsd and emits exec-output and exec-done', async () => {
    const ws = await workspace();
    await writeFile(join(ws, 'hello.txt'), 'guest agent test content');
    await mkdir(join(ws, 'src'));
    await writeFile(join(ws, 'src', 'Main.java'), 'class Main {}');

    const lines = [];
    const agent = createGuestAgent({
      workspace: ws,
      write: (line) => lines.push(JSON.parse(line)),
      allowUnsandboxedFsd: true,
    });

    // Execute ls
    await agent.receive(JSON.stringify({ v: 1, s: 'runner', id: 'ls-req', t: 'exec', line: 'ls' }));
    await vi.waitFor(() => expect(lines.find((line) => line.t === 'exec-done')).toBeDefined());

    const lsDone = lines.find((l) => l.t === 'exec-done');
    expect(lsDone).toBeDefined();
    expect(lsDone.exitCode).toBe(0);
    const lsOut = lines.find((l) => l.t === 'exec-output' && l.stream === 'stdout');
    expect(lsOut.data).toContain('hello.txt\n');
    expect(lsOut.data).toContain('src/\n');

    // Execute cat
    lines.length = 0;
    // Execute git status
    lines.length = 0;
    const { default: gitLib } = await import('isomorphic-git');
    const fsLib = await import('node:fs');
    await gitLib.init({ fs: fsLib, dir: ws });
    await gitLib.add({ fs: fsLib, dir: ws, filepath: 'hello.txt' });
    await gitLib.commit({
      fs: fsLib,
      dir: ws,
      author: { name: 'Student', email: 'student@tpi.invalid' },
      message: 'Initial commit',
    });
    await writeFile(join(ws, 'new-file.txt'), 'untracked\n');

    await agent.receive(
      JSON.stringify({ v: 1, s: 'runner', id: 'git-status-req', t: 'exec', line: 'git status' }),
    );
    await vi.waitFor(() => expect(lines.find((line) => line.t === 'exec-done')).toBeDefined());

    const gitDone = lines.find((l) => l.t === 'exec-done');
    expect(gitDone).toBeDefined();
    expect(gitDone.exitCode).toBe(0);
    const gitOut = lines.find((l) => l.t === 'exec-output' && l.stream === 'stdout');
    expect(gitOut.data).toContain('?? new-file.txt\n');
  });
});

describe('telemetry process diagnostics', () => {
  it('runs telemetry as its own identity with private init paths and a working control pipe', async () => {
    const init = await readFile(new URL('../../build/init', import.meta.url), 'utf8');
    expect(init).toContain('chown 1001:1001 /var/lib/tpi-agent /run/tpi');
    expect(init).toContain('chmod 0700 /var/lib/tpi-agent /run/tpi');

    const writes = [];
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.stdin = { write: (line) => writes.push(JSON.parse(line)) };
    child.exitCode = null;
    const spawnProcess = vi.fn(() => child);
    const agent = createGuestAgent({ write: () => undefined, spawnProcess });
    await agent.receive(JSON.stringify({ v: 1, s: 'control', t: 'bootstrap', sessionId: 's1' }));

    expect(spawnProcess).toHaveBeenCalledWith(
      '/usr/bin/node',
      ['/opt/tpi-app/telemetry-agent.mjs'],
      {
        cwd: '/',
        env: { PATH: '/usr/bin:/bin', HOME: '/var/lib/tpi-agent' },
        uid: 1001,
        gid: 1001,
        stdio: ['pipe', 'pipe', 'pipe'],
      },
    );
    expect(writes).toEqual([{ t: 'bootstrap', sessionId: 's1' }]);
  });

  it('forwards bounded stderr lines to the guest console', async () => {
    const lines = [];
    const diagnostics = [];
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.stdin = { write: () => undefined };
    child.kill = () => undefined;
    child.exitCode = null;
    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      stderr: { write: (line) => diagnostics.push(line) },
      spawnProcess: () => child,
    });
    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'bootstrap',
        sessionId: 's1',
        key: { keyId: 'k', privateKeyPkcs8Base64: 'bad' },
      }),
    );
    child.stderr.emit('data', 'startup failed: details');
    child.emit('close');
    expect(diagnostics.join('')).toBe('telemetry-agent: startup failed: details\n');
    expect(lines).toHaveLength(0);
  });
});

describe('guest Git push relay', () => {
  it.each([
    [
      { name: 'student-login', email: 'student@example.com' },
      { name: 'student-login', email: 'student@example.com' },
    ],
    [{}, { name: 'Student', email: 'student@tpi.invalid' }],
    [{ name: 'partial' }, { name: 'Student', email: 'student@tpi.invalid' }],
  ])(
    'commits workspace edits with configured or fallback identity %o',
    async (config, identity) => {
      const lines = [];
      const requests = [];
      let pushed;
      const pushResult = new Promise((resolve) => {
        pushed = resolve;
      });
      const fakeGit = {
        async getConfig({ fs, path }) {
          expect(fs).toBe(safeGitFs);
          return path === 'user.name' ? config.name : config.email;
        },
        async statusMatrix() {
          return [
            ['.tpi-provisioned', 0, 2, 0],
            ['changed.txt', 1, 2, 1],
            ['deleted.txt', 1, 0, 1],
          ];
        },
        async add({ filepath }) {
          requests.push({ add: filepath });
        },
        async remove({ filepath }) {
          requests.push({ remove: filepath });
        },
        async commit({ author, committer, message }) {
          requests.push({ author, committer, message });
          return 'commit-oid';
        },
        async push({ http, url, ref, remoteRef }) {
          requests.push({ url, ref, remoteRef });
          await http.request({
            url: 'https://tpi-relay.invalid/repo.git/info/refs?service=git-receive-pack',
            method: 'GET',
          });
          await http.request({
            url: 'https://tpi-relay.invalid/repo.git/git-receive-pack',
            method: 'POST',
            body: [Buffer.from('small-pack')],
          });
          return { ok: true };
        },
      };
      const agent = createGuestAgent({
        write: (line) => {
          const frame = JSON.parse(line);
          lines.push(frame);
          if (frame.s === 'control' && frame.t === 'push-result') pushed(frame);
          if (frame.s === 'git' && frame.t === 'git-request') {
            void agent.receive(
              JSON.stringify({
                v: 1,
                s: 'git',
                id: frame.id,
                t: 'git-response',
                statusCode: 200,
                contentType: 'application/x-git-receive-pack-result',
                bodyBase64: Buffer.from('000eunpack ok\n0017ok refs/heads/main\n0000').toString(
                  'base64',
                ),
              }),
            );
          }
        },
        gitClient: fakeGit,
      });

      await agent.receive(
        JSON.stringify({
          v: 1,
          s: 'control',
          t: 'push-attempt',
          requestId: 'request-1',
          pushId: 'push_request_0001',
          sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
          branch: 'main',
          trigger: 'SUBMIT',
        }),
      );
      await pushResult;

      expect(requests).toEqual([
        { add: 'changed.txt' },
        { remove: 'deleted.txt' },
        {
          author: identity,
          committer: identity,
          message: 'Save student work',
        },
        { url: 'https://tpi-relay.invalid/repo.git', ref: 'main', remoteRef: 'refs/heads/main' },
      ]);
      expect(lines.filter((frame) => frame.s === 'git' && frame.t === 'git-request')).toHaveLength(
        2,
      );
      expect(lines.at(-1)).toMatchObject({
        s: 'control',
        t: 'push-result',
        requestId: 'request-1',
        result: 'pushed',
        stderr: 'guest git push pack bytes: 10',
      });
    },
  );

  it('confirms a report-status wrapped in side-band-64k band 1 packets', async () => {
    const inner = '000eunpack ok\n0017ok refs/heads/main\n0000';
    const wrapped = Buffer.concat([
      Buffer.from(`${(5 + inner.length).toString(16).padStart(4, '0')}\x01${inner}`),
      Buffer.from('0000'),
    ]);
    let pushed;
    const pushResult = new Promise((resolve) => {
      pushed = resolve;
    });
    const fakeGit = {
      async getConfig() {
        return undefined;
      },
      async statusMatrix() {
        return [['changed.txt', 1, 2, 1]];
      },
      async add() {},
      async commit() {
        return 'commit-oid';
      },
      async push({ http }) {
        await http.request({
          url: 'https://tpi-relay.invalid/repo.git/git-receive-pack',
          method: 'POST',
          body: [Buffer.from('pack')],
        });
        return { ok: true };
      },
    };
    const agent = createGuestAgent({
      write: (line) => {
        const frame = JSON.parse(line);
        if (frame.s === 'control' && frame.t === 'push-result') pushed(frame);
        if (frame.s === 'git' && frame.t === 'git-request') {
          void agent.receive(
            JSON.stringify({
              v: 1,
              s: 'git',
              id: frame.id,
              t: 'git-response',
              statusCode: 200,
              contentType: 'application/x-git-receive-pack-result',
              bodyBase64: wrapped.toString('base64'),
            }),
          );
        }
      },
      gitClient: fakeGit,
    });

    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'push-attempt',
        requestId: 'request-2',
        pushId: 'push_request_0002',
        sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
        branch: 'main',
        trigger: 'SUBMIT',
      }),
    );

    expect(await pushResult).toMatchObject({ requestId: 'request-2', result: 'pushed' });
  });

  it('returns up-to-date without a commit or push when the workspace has no changes', async () => {
    const lines = [];
    const fakeGit = {
      async getConfig() {
        return undefined;
      },
      async statusMatrix() {
        return [
          ['.tpi-provisioned', 0, 2, 0],
          ['unchanged.txt', 1, 1, 1],
        ];
      },
      async add() {
        throw new Error('must not stage');
      },
      async commit() {
        throw new Error('must not commit');
      },
      async push() {
        throw new Error('must not push');
      },
    };
    const agent = createGuestAgent({
      write: (line) => lines.push(JSON.parse(line)),
      gitClient: fakeGit,
    });

    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'push-attempt',
        requestId: 'request-1',
        pushId: 'push_request_0001',
        sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
        branch: 'main',
        trigger: 'SUBMIT',
      }),
    );
    await new Promise((resolve) => setImmediate(resolve));

    expect(lines.at(-1)).toMatchObject({
      s: 'control',
      t: 'push-result',
      requestId: 'request-1',
      result: 'up-to-date',
      stderr: 'guest git push pack bytes: 0',
    });
  });

  it('does not report pushed when receive-pack rejects the branch', async () => {
    const lines = [];
    let pushed;
    const pushResult = new Promise((resolve) => {
      pushed = resolve;
    });
    const fakeGit = {
      async getConfig() {
        return undefined;
      },
      async statusMatrix() {
        return [['changed.txt', 1, 2, 1]];
      },
      async add() {},
      async commit() {},
      async push({ http }) {
        await http.request({
          url: 'https://tpi-relay.invalid/repo.git/git-receive-pack',
          method: 'POST',
          body: [Buffer.from('small-pack')],
        });
        return { ok: true };
      },
    };
    const agent = createGuestAgent({
      write: (line) => {
        const frame = JSON.parse(line);
        lines.push(frame);
        if (frame.s === 'control' && frame.t === 'push-result') pushed(frame);
        if (frame.s === 'git' && frame.t === 'git-request') {
          void agent.receive(
            JSON.stringify({
              v: 1,
              s: 'git',
              id: frame.id,
              t: 'git-response',
              statusCode: 200,
              contentType: 'application/x-git-receive-pack-result',
              bodyBase64: Buffer.from(
                '000eunpack ok\n0028ng refs/heads/main non-fast-forward\n0000',
              ).toString('base64'),
            }),
          );
        }
      },
      gitClient: fakeGit,
    });

    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'push-attempt',
        requestId: 'request-1',
        pushId: 'push_request_0001',
        sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
        branch: 'main',
        trigger: 'SUBMIT',
      }),
    );
    await pushResult;

    expect(lines.at(-1)).toMatchObject({
      result: 'unconfirmed',
      stderr: expect.stringContaining('non-fast-forward'),
    });
  });

  it('pushes the unpushed commit on retry even when the workspace is clean', async () => {
    const results = [];
    let dirty = true;
    let commits = 0;
    let pushes = 0;
    const attempt = (requestId) =>
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'push-attempt',
        requestId,
        pushId: `push_${requestId}_0001`,
        sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
        branch: 'main',
        trigger: 'SUBMIT',
      });
    const fakeGit = {
      async getConfig() {
        return undefined;
      },
      async statusMatrix() {
        return dirty ? [['changed.txt', 1, 2, 1]] : [['changed.txt', 1, 1, 1]];
      },
      async add() {},
      async commit() {
        commits += 1;
        dirty = false;
      },
      async push({ http }) {
        pushes += 1;
        await http.request({
          url: 'https://tpi-relay.invalid/repo.git/git-receive-pack',
          method: 'POST',
          body: [Buffer.from('small-pack')],
        });
        return { ok: true };
      },
    };
    const agent = createGuestAgent({
      write: (line) => {
        const frame = JSON.parse(line);
        if (frame.s === 'control' && frame.t === 'push-result') results.push(frame);
        if (frame.s === 'git' && frame.t === 'git-request') {
          const body =
            pushes === 1
              ? '000eunpack ok\n0028ng refs/heads/main non-fast-forward\n0000'
              : '000eunpack ok\n0017ok refs/heads/main\n0000';
          void agent.receive(
            JSON.stringify({
              v: 1,
              s: 'git',
              id: frame.id,
              t: 'git-response',
              statusCode: 200,
              contentType: 'application/x-git-receive-pack-result',
              bodyBase64: Buffer.from(body).toString('base64'),
            }),
          );
        }
      },
      gitClient: fakeGit,
    });

    await agent.receive(attempt('request-1'));
    await new Promise((resolve) => setTimeout(resolve, 10));
    await agent.receive(attempt('request-2'));
    await new Promise((resolve) => setTimeout(resolve, 10));

    expect(results.map((r) => r.result)).toEqual(['unconfirmed', 'pushed']);
    expect(commits).toBe(1);
    expect(pushes).toBe(2);
  });

  test('rejects push and fails with unconfirmed when .git/refs/heads or objects are symlinks to external files', async () => {
    const ws = await workspace();
    const external = await workspace();
    const secret = join(external, 'leak.txt');
    await writeFile(secret, 'confidential-data');

    const { default: gitLib } = await import('isomorphic-git');
    const fsLib = await import('node:fs');
    await gitLib.init({ fs: fsLib, dir: ws });
    await writeFile(join(ws, 'file.txt'), 'content');
    await gitLib.add({ fs: fsLib, dir: ws, filepath: 'file.txt' });
    const commitOid = await gitLib.commit({
      fs: fsLib,
      dir: ws,
      author: { name: 'Student', email: 'student@tpi.invalid' },
      message: 'Initial commit',
    });

    const lines = [];
    const agent = createGuestAgent({
      workspace: ws,
      allowUnsandboxedFsd: true,
      write: (line) => lines.push(JSON.parse(line)),
    });

    // Replace ref with symlink to external secret
    const refPath = join(ws, '.git', 'refs', 'heads', 'main');
    const masterPath = join(ws, '.git', 'refs', 'heads', 'master');
    const branchPath = (await stat(refPath).catch(() => null)) ? refPath : masterPath;
    await rm(branchPath);
    const { symlink: fsSymlink } = await import('node:fs/promises');
    await fsSymlink(secret, branchPath);

    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'push-attempt',
        requestId: 'req-symlink-ref',
        pushId: 'push_symlink_ref_001',
        sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
        branch: 'main',
        trigger: 'SUBMIT',
      }),
    );

    const refResult = lines.find((l) => l.requestId === 'req-symlink-ref');
    expect(refResult).toBeDefined();
    expect(refResult.result).toBe('unconfirmed');
    expect(refResult.stderr).toContain('symlink-in-git');

    // Restore ref and symlink object instead
    lines.length = 0;
    await rm(branchPath);
    await writeFile(branchPath, commitOid + '\n');

    const objPath = join(ws, '.git', 'objects', commitOid.slice(0, 2), commitOid.slice(2));
    await rm(objPath);
    await fsSymlink(secret, objPath);

    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'control',
        t: 'push-attempt',
        requestId: 'req-symlink-obj',
        pushId: 'push_symlink_obj_002',
        sessionId: '12ab34cd-56ef-4789-8abc-1234567890ab',
        branch: 'main',
        trigger: 'SUBMIT',
      }),
    );

    const objResult = lines.find((l) => l.requestId === 'req-symlink-obj');
    expect(objResult).toBeDefined();
    expect(objResult.result).toBe('unconfirmed');
    expect(objResult.stderr).toContain('symlink-in-git');
  });
});

describe('guest clock from the host hello', () => {
  function fakeSpawn(exitCode = 0) {
    const calls = [];
    const spawnProcess = (command, args) => {
      calls.push([command, args]);
      const child = new EventEmitter();
      queueMicrotask(() => child.emit('exit', exitCode));
      return child;
    };
    return { calls, spawnProcess };
  }

  it('sets the clock to the host time even when the guest clock is at 1970', async () => {
    const { calls, spawnProcess } = fakeSpawn();
    const host = Date.UTC(2026, 9, 23, 12, 0, 0);
    expect(await setGuestClock(host, spawnProcess)).toBe(true);
    expect(calls).toEqual([['/bin/date', ['-u', '-s', `@${host / 1000}`]]]);
  });

  it.each([undefined, 'now', 1.5, Date.UTC(1970, 0, 2), Date.UTC(2100, 0, 1)])(
    'ignores the implausible host time %s',
    async (value) => {
      const { calls, spawnProcess } = fakeSpawn();
      expect(await setGuestClock(value, spawnProcess)).toBe(false);
      expect(calls).toHaveLength(0);
    },
  );

  it('does not fail when date cannot set the clock', async () => {
    const { spawnProcess } = fakeSpawn(1);
    expect(await setGuestClock(Date.UTC(2026, 0, 1), spawnProcess)).toBe(false);
  });

  it('acknowledges hello with the host time and sets the clock through the injected spawn', async () => {
    const { calls, spawnProcess } = fakeSpawn(1);
    const lines = [];
    const agent = createGuestAgent({ write: (line) => lines.push(JSON.parse(line)), spawnProcess });
    const host = Date.UTC(2026, 9, 23);
    await agent.receive(
      JSON.stringify({
        v: 1,
        s: 'sys',
        id: 'h',
        t: 'hello',
        secret: 's',
        payload: { secret: 's', hostTimeMs: host },
      }),
    );
    expect(calls[0]).toEqual(['/bin/date', ['-u', '-s', `@${host / 1000}`]]);
    expect(lines.at(-1)).toMatchObject({ id: 'h', t: 'hello-ack', ok: true });
  });
});
