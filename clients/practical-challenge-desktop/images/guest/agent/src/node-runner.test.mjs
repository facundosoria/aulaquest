import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { EventEmitter } from 'node:events';
import { createExecDispatcher } from './exec-dispatcher.mjs';
import { createNodeRunner } from './node-runner.mjs';
import { NPM_CI_ARGS, NPM_SPEC_REGEX, npmArgsFor } from './node-runner.mjs';

const NODE_TOOLCHAIN = {
  nodeHome: '/run/tpi-stack/node/node',
  npmCache: '/tmp/student/npm-cache',
  node: '/run/tpi-stack/node/node/bin/node',
  npm: '/run/tpi-stack/node/node/bin/npm',
};

const MAVEN_TOOLCHAIN = {
  javaHome: '/run/tpi-stack/maven/jdk',
  mvn: '/run/tpi-stack/maven/maven/bin/mvn',
  mavenHome: '/run/tpi-stack/maven/maven',
  repoLocal: '/tmp/student/m2',
  extraArgs: ['-Dmaven.repo.local=/tmp/student/m2'],
};

describe('node runner', () => {
  let lines;
  let child;
  let spawnSandboxed;
  let toolchainResolver;
  let fsImpl;
  let fsClient;
  let killSpy;

  const sent = (frame) => lines.push(frame);
  const doneFrame = () => lines.find((l) => l.t === 'exec-done');

  function makeDispatcher(overrides = {}) {
    return createExecDispatcher({
      workspace: '/workspace',
      send: sent,
      spawnSandboxed,
      toolchainResolver,
      fsImpl,
      fsClient,
      defaultFamily: () => 'node',
      declaredPorts: () => [],
      ...overrides,
    });
  }

  beforeEach(() => {
    vi.useFakeTimers();
    lines = [];
    child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.pid = 4242;
    child.kill = vi.fn();
    spawnSandboxed = vi.fn(() => ({
      child,
      timer: undefined,
      runCgroupPath: '/sys/fs/cgroup/tpi/run-cgroup-node',
    }));
    toolchainResolver = vi.fn((family = 'maven') =>
      family === 'node' ? NODE_TOOLCHAIN : MAVEN_TOOLCHAIN,
    );
    fsImpl = {
      mkdtemp: vi.fn(async () => '/tmp/tpi-home-node'),
      rm: vi.fn(async () => undefined),
      chmod: vi.fn(async () => undefined),
      lchown: vi.fn(async () => undefined),
      readdir: vi.fn(async () => []),
      readFile: vi.fn(async () => ''),
      stat: vi.fn(async () => ({ isFile: () => true })),
    };
    fsClient = { writeFileSync: vi.fn(), rmdirSync: vi.fn() };
    killSpy = vi.spyOn(process, 'kill').mockImplementation(() => true);
  });

  afterEach(() => {
    killSpy.mockRestore();
    vi.useRealTimers();
  });

  describe('npm argument mapping (C5)', () => {
    it('maps build, test and run to npm run build, npm test and npm start', () => {
      expect(npmArgsFor('build')).toEqual(['run', 'build']);
      expect(npmArgsFor('test')).toEqual(['test']);
      expect(npmArgsFor('run')).toEqual(['start']);
    });

    it('maps install without a spec to npm ci that prefers the cache, and a spec to npm install', () => {
      expect(npmArgsFor('install')).toEqual(['ci', '--prefer-offline', '--no-audit', '--no-fund']);
      expect(NPM_CI_ARGS).toEqual(['ci', '--prefer-offline', '--no-audit', '--no-fund']);
      expect(npmArgsFor('install', 'vitest@^2')).toEqual([
        'install',
        'vitest@^2',
        '--no-audit',
        '--no-fund',
      ]);
    });

    it('accepts scoped and versioned package specs and refuses shell metacharacters', () => {
      expect(NPM_SPEC_REGEX.test('vitest')).toBe(true);
      expect(NPM_SPEC_REGEX.test('@types/node@^22.1.0')).toBe(true);
      expect(NPM_SPEC_REGEX.test('left-pad; rm -rf /')).toBe(false);
      expect(NPM_SPEC_REGEX.test('a|b')).toBe(false);
    });
  });

  describe('npm aliases', () => {
    it.each([
      ['npm test', ['test']],
      ['npm start', ['start']],
      ['npm ci', NPM_CI_ARGS],
      ['npm install vitest@^2', ['install', 'vitest@^2', '--no-audit', '--no-fund']],
    ])('runs %s through the bounded runner', async (line, expected) => {
      const pending = makeDispatcher().handleExec({ line });
      await vi.advanceTimersByTimeAsync(1);
      expect(spawnSandboxed.mock.calls[0][0].args).toEqual(expected);
      child.emit('close', 0, null);
      await pending;
    });

    it('runs only a script declared in workspace package.json', async () => {
      fsImpl.readFile.mockResolvedValue(JSON.stringify({ scripts: { 'check:app': 'vitest run' } }));
      const pending = makeDispatcher().handleExec({ line: 'npm run check:app' });
      await vi.advanceTimersByTimeAsync(1);
      expect(fsImpl.readFile).toHaveBeenCalledWith('/workspace/package.json', 'utf8');
      expect(spawnSandboxed.mock.calls[0][0].args).toEqual(['run', 'check:app']);
      child.emit('close', 0, null);
      await pending;
    });

    it('rejects an undeclared script without spawning', async () => {
      fsImpl.readFile.mockResolvedValue(JSON.stringify({ scripts: { build: 'tsc' } }));
      await makeDispatcher().handleExec({ line: 'npm run hidden' });
      expect(spawnSandboxed).not.toHaveBeenCalled();
      expect(doneFrame()).toMatchObject({ terminatedBy: 'REJECTED', reason: 'argumento-invalido' });
    });
  });

  describe('tpi-run build/test/run with the node toolchain', () => {
    it('runs npm run build from the node layer with a clean, hardened env', async () => {
      const dispatcher = makeDispatcher();
      const pending = dispatcher.handleExec({ line: 'tpi-run build --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      expect(spawnSandboxed).toHaveBeenCalledOnce();
      const call = spawnSandboxed.mock.calls[0][0];
      expect(call.command).toBe('/run/tpi-stack/node/node/bin/npm');
      expect(call.args).toEqual(['run', 'build']);
      expect(call.profile).toBe('build');
      expect(call.bindTcpPorts).toEqual([]);
      expect(call.cwd).toBe('/workspace');
      expect(call.readOnlyPaths).toContain('/run/tpi-stack/node/node');
      expect(call.readWritePaths).toEqual(['/tmp/student/npm-cache']);
      expect(call.env).toEqual({
        PATH: '/run/tpi-stack/node/node/bin:/usr/bin:/bin',
        HOME: '/tmp/tpi-home-node',
        npm_config_cache: '/tmp/student/npm-cache',
        npm_config_proxy: 'http://127.0.0.1:3128',
        npm_config_https_proxy: 'http://127.0.0.1:3128',
        npm_config_update_notifier: 'false',
        npm_config_fund: 'false',
        npm_config_audit: 'false',
        npm_config_userconfig: '/dev/null',
        npm_config_globalconfig: '/dev/null',
      });
      expect(call.env).not.toHaveProperty('MAVEN_OPTS');

      child.stdout.emit('data', Buffer.from('built\n'));
      child.emit('close', 0, null);
      await pending;

      expect(lines.find((l) => l.t === 'exec-output' && l.data === 'built\n')).toBeDefined();
      expect(doneFrame()).toMatchObject({ exitCode: 0, terminatedBy: 'EXIT', truncated: false });
    });

    it('maps test to npm test and reports the exit code', async () => {
      const dispatcher = makeDispatcher();
      const pending = dispatcher.handleExec({ line: 'tpi-run test --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      expect(spawnSandboxed.mock.calls[0][0].args).toEqual(['test']);
      child.emit('close', 1, null);
      await pending;

      expect(doneFrame()).toMatchObject({ exitCode: 1, terminatedBy: 'EXIT' });
    });

    it('takes the toolchain from the frame when the line does not name one', async () => {
      const dispatcher = makeDispatcher({ defaultFamily: () => 'maven' });
      const pending = dispatcher.handleExec({
        t: 'exec',
        line: 'tpi-run build',
        toolchain: 'node',
      });
      await vi.advanceTimersByTimeAsync(1);

      expect(toolchainResolver).toHaveBeenCalledWith('node');
      expect(spawnSandboxed.mock.calls[0][0].command).toBe('/run/tpi-stack/node/node/bin/npm');
      child.emit('close', 0, null);
      await pending;
    });

    it('uses the stack default family when the request names no toolchain', async () => {
      const dispatcher = makeDispatcher();
      const pending = dispatcher.handleExec({ line: 'tpi-run build' });
      await vi.advanceTimersByTimeAsync(1);

      expect(spawnSandboxed.mock.calls[0][0].command).toBe('/run/tpi-stack/node/node/bin/npm');
      child.emit('close', 0, null);
      await pending;
    });

    it('refuses a frame toolchain that disagrees with the grammar toolchain', async () => {
      const dispatcher = makeDispatcher();
      await dispatcher.handleExec({
        t: 'exec',
        line: 'tpi-run build --toolchain maven',
        toolchain: 'node',
      });

      expect(spawnSandboxed).not.toHaveBeenCalled();
      expect(doneFrame()).toMatchObject({ terminatedBy: 'REJECTED', reason: 'argumento-invalido' });
    });

    it('refuses with toolchain-no-disponible when the stack has no node layer', async () => {
      toolchainResolver.mockImplementation(() => undefined);
      const dispatcher = makeDispatcher();
      await dispatcher.handleExec({ line: 'tpi-run build --toolchain node' });

      expect(spawnSandboxed).not.toHaveBeenCalled();
      expect(doneFrame()).toMatchObject({
        terminatedBy: 'REJECTED',
        reason: 'toolchain-no-disponible',
      });
    });
  });

  describe('install', () => {
    it('runs npm ci from the lockfile, preferring the cache and going through the relay for misses', async () => {
      const dispatcher = makeDispatcher();
      const pending = dispatcher.handleExec({ line: 'tpi-run install --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      expect(spawnSandboxed.mock.calls[0][0].args).toEqual([
        'ci',
        '--prefer-offline',
        '--no-audit',
        '--no-fund',
      ]);
      child.emit('close', 0, null);
      await pending;
    });

    it('installs a package spec through the egress relay, with the same hardening', async () => {
      const dispatcher = makeDispatcher();
      const pending = dispatcher.handleExec({
        line: 'tpi-run install --toolchain node vitest@^2',
      });
      await vi.advanceTimersByTimeAsync(1);

      const call = spawnSandboxed.mock.calls[0][0];
      expect(call.args).toEqual(['install', 'vitest@^2', '--no-audit', '--no-fund']);
      expect(call.env).toMatchObject({
        npm_config_proxy: 'http://127.0.0.1:3128',
        npm_config_https_proxy: 'http://127.0.0.1:3128',
        npm_config_fund: 'false',
      });
      child.emit('close', 0, null);
      await pending;
      expect(doneFrame()).toMatchObject({ terminatedBy: 'EXIT', exitCode: 0 });
    });

    it('refuses a spec outside the package alphabet before anything starts (the runner checks what the grammar checked)', async () => {
      const sent = [];
      const runner = createNodeRunner({
        workspace: '/workspace',
        send: (frame) => sent.push(frame),
        sendOutputChunks: (execId, stream, text) =>
          sent.push({ t: 'exec-output', execId, stream, data: String(text) }),
        spawnSandboxed,
        toolchainResolver: () => NODE_TOOLCHAIN,
        fsImpl,
        releaseExec: () => undefined,
        onStateChange: () => undefined,
      });

      await runner.run({
        execId: 'e1',
        parsed: { subcommand: 'install', args: { spec: 'left-pad; rm -rf /' } },
        execRecord: { outputSink: undefined },
      });

      expect(spawnSandboxed).not.toHaveBeenCalled();
      expect(sent.at(-1)).toMatchObject({
        t: 'exec-done',
        terminatedBy: 'REJECTED',
        reason: 'argumento-invalido',
      });
    });

    it('refuses install when the request resolves to the maven family', async () => {
      const dispatcher = makeDispatcher({ defaultFamily: () => 'maven' });
      await dispatcher.handleExec({ line: 'tpi-run install' });

      expect(spawnSandboxed).not.toHaveBeenCalled();
      expect(doneFrame()).toMatchObject({ terminatedBy: 'REJECTED', reason: 'argumento-invalido' });
    });
  });

  describe('server lifecycle', () => {
    it('runs npm start with the declared port as a server: no timeout, bind only that port', async () => {
      const dispatcher = makeDispatcher({ declaredPorts: () => [5173] });
      const pending = dispatcher.handleExec({ line: 'tpi-run run --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      const call = spawnSandboxed.mock.calls[0][0];
      expect(call.args).toEqual(['start']);
      expect(call.profile).toBe('server');
      expect(call.bindTcpPorts).toEqual([5173]);
      expect(dispatcher.getActiveExecId()).not.toBeNull();

      child.emit('close', null, 'SIGKILL');
      await pending;
      expect(dispatcher.getActiveExecId()).toBeNull();
    });

    it('runs npm start as an ordinary build-profile run when no port is declared', async () => {
      const dispatcher = makeDispatcher();
      const pending = dispatcher.handleExec({ line: 'tpi-run run --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      expect(spawnSandboxed.mock.calls[0][0].profile).toBe('build');
      child.emit('close', 0, null);
      await pending;
    });

    it('kills the whole process group when the session ends', async () => {
      const dispatcher = makeDispatcher({ declaredPorts: () => [5173] });
      const pending = dispatcher.handleExec({ line: 'tpi-run run --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      dispatcher.killActive();

      expect(killSpy).toHaveBeenCalledWith(-4242, 'SIGKILL');
      child.emit('close', null, 'SIGKILL');
      await pending;
      expect(doneFrame()).toMatchObject({ terminatedBy: 'SIGNAL', exitCode: null });
    });

    it('falls back to the direct child when the process group is already gone', async () => {
      killSpy.mockImplementation(() => {
        throw new Error('ESRCH');
      });
      const dispatcher = makeDispatcher({ declaredPorts: () => [5173] });
      const pending = dispatcher.handleExec({ line: 'tpi-run run --toolchain node' });
      await vi.advanceTimersByTimeAsync(1);

      dispatcher.killActive();

      expect(child.kill).toHaveBeenCalledWith('SIGKILL');
      child.emit('close', null, 'SIGKILL');
      await pending;
    });

    it('does nothing on session end when no run is active', () => {
      const dispatcher = makeDispatcher();
      dispatcher.killActive();

      expect(killSpy).not.toHaveBeenCalled();
    });
  });

  describe('maven regression', () => {
    it('keeps tpi-run build on the maven toolchain when the stack is composite', async () => {
      const dispatcher = makeDispatcher({ defaultFamily: () => 'maven' });
      const pending = dispatcher.handleExec({ line: 'tpi-run build' });
      await vi.advanceTimersByTimeAsync(1);

      expect(toolchainResolver).toHaveBeenCalledWith('maven');
      expect(spawnSandboxed.mock.calls[0][0].command).toBe(MAVEN_TOOLCHAIN.mvn);
      child.emit('close', 0, null);
      await pending;
    });
  });
});

describe('node runner stack limits', () => {
  it('gives a server the stack limits from the exec frame', async () => {
    const child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.pid = 77;
    const spawnSandboxed = vi.fn(() => ({ child, timer: undefined }));
    const fsImpl = {
      mkdtemp: vi.fn(async () => '/tmp/tpi-home-limits'),
      rm: vi.fn(async () => undefined),
      chmod: vi.fn(async () => undefined),
      lchown: vi.fn(async () => undefined),
    };
    vi.useFakeTimers();
    const dispatcher = createExecDispatcher({
      workspace: '/workspace',
      send: () => undefined,
      spawnSandboxed,
      toolchainResolver: () => NODE_TOOLCHAIN,
      fsImpl,
      fsClient: { writeFileSync: vi.fn(), rmdirSync: vi.fn() },
      declaredPorts: () => [5173],
    });
    const limits = { cpus: 1.5, memoryMb: 1024, pids: 256 };

    const pending = dispatcher.handleExec({
      t: 'exec',
      line: 'tpi-run run --toolchain node',
      toolchain: 'node',
      limits,
    });
    await vi.advanceTimersByTimeAsync(1);

    expect(spawnSandboxed.mock.calls[0][0]).toMatchObject({ profile: 'server', limits });
    child.emit('close', null, 'SIGKILL');
    await pending;
    vi.useRealTimers();
  });
});
