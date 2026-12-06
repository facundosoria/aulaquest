import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { EventEmitter } from 'node:events';
import { createExecDispatcher } from './exec-dispatcher.mjs';
import { toolchainFor } from './stack-layer.mjs';

describe('exec-dispatcher', () => {
  let lines;
  let sent;
  let mockSpawnSandboxed;
  let child;
  let toolchainResolver;
  let fsImpl;
  let fsClient;

  beforeEach(() => {
    vi.useFakeTimers();
    lines = [];
    sent = (frame) => lines.push(frame);
    child = new EventEmitter();
    child.stdout = new EventEmitter();
    child.stderr = new EventEmitter();
    child.pid = 9876;
    child.kill = vi.fn();

    mockSpawnSandboxed = vi.fn(() => ({
      child,
      timer: setTimeout(() => {}, 600000),
      runCgroupPath: '/sys/fs/cgroup/tpi/run-cgroup-1',
    }));

    toolchainResolver = vi.fn(() => ({
      mvn: '/opt/maven/bin/mvn',
      javaHome: '/opt/java',
      mavenHome: '/opt/maven',
      repoLocal: '/opt/m2/repository',
      extraArgs: ['-s', '/opt/tpi/settings.xml', '-gs', '/opt/tpi/global-settings.xml'],
    }));

    fsImpl = {
      mkdtemp: vi.fn(async () => '/tmp/tpi-home-123'),
      rm: vi.fn(async () => undefined),
      readdir: vi.fn(async () => []),
      readFile: vi.fn(async () => ''),
      chmod: vi.fn(async () => undefined),
      lchown: vi.fn(async () => undefined),
      stat: vi.fn(async () => ({ isFile: () => true })),
    };

    fsClient = {
      writeFileSync: vi.fn(),
      rmdirSync: vi.fn(),
    };
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it.each([
    ['mvn compile', ['compile']],
    ['mvn test -Dtest=DemoTest', ['test', '-Dtest=DemoTest']],
    ['mvn -q clean package', ['clean', 'package']],
  ])('runs %s with the existing Maven sandbox', async (line, goals) => {
    const dispatcher = createExecDispatcher({
      workspace: '/workspace',
      send: sent,
      spawnSandboxed: mockSpawnSandboxed,
      toolchainResolver,
      fsImpl,
      fsClient,
    });
    const pending = dispatcher.handleExec({ line });
    await vi.advanceTimersByTimeAsync(1);
    const args = mockSpawnSandboxed.mock.calls[0][0].args;
    expect(args).toEqual(expect.arrayContaining(goals));
    expect(
      args.filter((arg) =>
        ['clean', 'compile', 'test', 'package', '-Dtest=DemoTest'].includes(arg),
      ),
    ).toEqual(goals);
    child.emit('close', 0, null);
    await pending;
    expect(lines.find((frame) => frame.t === 'exec-done')).toMatchObject({ exitCode: 0 });
  });

  describe('syntax and rejection handling', () => {
    it('keeps a validated host correlation id on the terminal response', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      await dispatcher.handleExec({
        execId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a102',
        line: 'rm -rf /',
      });

      expect(lines).toHaveLength(2);
      expect(lines[0].execId).toBe('d9428888-122b-4a3b-8b5a-55b1e3f6a102');
      expect(lines[1].execId).toBe('d9428888-122b-4a3b-8b5a-55b1e3f6a102');
    });

    it('emits canonical command and rejection output evidence, escaping controls', async () => {
      const evidence = {
        emitPtyCommand: vi.fn(async () => 'd9428888-122b-4a3b-8b5a-55b1e3f6a301'),
      };
      const sink = { write: vi.fn(async () => undefined), finish: vi.fn(async () => undefined) };
      evidence.createOutputSink = vi.fn(() => sink);
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
        evidence,
      });

      await dispatcher.handleExec({ line: 'tpi-run build\u0001' });

      expect(evidence.emitPtyCommand).toHaveBeenCalledWith('tpi-run build\\x01');
      expect(sink.write).toHaveBeenCalledWith('sintaxis-no-permitida\n');
      expect(sink.finish).toHaveBeenCalledOnce();
    });

    it('rejects disallowed command with exec-output and exec-done REJECTED', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      await dispatcher.handleExec({ line: 'rm -rf /' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'comando-no-permitido\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: null,
        terminatedBy: 'REJECTED',
        truncated: false,
        reason: 'comando-no-permitido',
      });
      expect(lines[0].execId).toBe(lines[1].execId);
      expect(mockSpawnSandboxed).not.toHaveBeenCalled();
    });

    it('rejects disallowed syntax (| ; & etc.) with sintaxis-no-permitida', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      await dispatcher.handleExec({ line: 'tpi-run build; ls' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'sintaxis-no-permitida\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: null,
        terminatedBy: 'REJECTED',
        truncated: false,
        reason: 'sintaxis-no-permitida',
      });
    });

    it('rejects invalid arguments with argumento-invalido', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      // --method without --class
      await dispatcher.handleExec({ line: 'tpi-run test --method myMethod' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'argumento-invalido\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: null,
        terminatedBy: 'REJECTED',
        truncated: false,
        reason: 'argumento-invalido',
      });
    });

    it('rejects stubbed commands (ls, tree, cat, git) with comando-no-implementado and reason no-implementado', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      await dispatcher.handleExec({ line: 'ls' });

      expect(lines).toHaveLength(2);
      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'comando-no-implementado\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        exitCode: null,
        terminatedBy: 'REJECTED',
        truncated: false,
        reason: 'no-implementado',
      });
    });
  });

  describe('concurrency and busy handling', () => {
    it('returns ocupado when another exec is active', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      // Start first exec (it won't close until child emits close)
      const p1 = dispatcher.handleExec({ line: 'tpi-run build' });
      await vi.advanceTimersByTimeAsync(1);

      // Attempt second exec
      await dispatcher.handleExec({ line: 'tpi-run test' });

      // Check second exec lines
      const busyOutput = lines.find((l) => l.t === 'exec-output' && l.data === 'ocupado\n');
      const busyDone = lines.find((l) => l.t === 'exec-done' && l.reason === 'ocupado');

      expect(busyOutput).toBeDefined();
      expect(busyDone).toMatchObject({
        terminatedBy: 'REJECTED',
        exitCode: null,
        truncated: false,
        reason: 'ocupado',
      });
      expect(busyOutput.execId).toBe(busyDone.execId);

      // Close child
      child.emit('close', 0, null);
      await p1;
    });

    it('returns ocupado when activeChecker indicates run in progress', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
        activeChecker: () => true, // runner is busy
      });

      await dispatcher.handleExec({ line: 'tpi-run build' });

      expect(lines[0]).toMatchObject({
        s: 'runner',
        t: 'exec-output',
        stream: 'stderr',
        data: 'ocupado\n',
      });
      expect(lines[1]).toMatchObject({
        s: 'runner',
        t: 'exec-done',
        terminatedBy: 'REJECTED',
        exitCode: null,
        truncated: false,
        reason: 'ocupado',
      });
      expect(mockSpawnSandboxed).not.toHaveBeenCalled();
    });
  });

  describe('tpi-run execution', () => {
    it('emits one canonical command and output evidence for accepted execution', async () => {
      const evidence = {
        emitPtyCommand: vi.fn(async () => 'd9428888-122b-4a3b-8b5a-55b1e3f6a301'),
      };
      const sink = { write: vi.fn(async () => undefined), finish: vi.fn(async () => undefined) };
      evidence.createOutputSink = vi.fn(() => sink);
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
        evidence,
      });
      const run = dispatcher.handleExec({ line: '  tpi-run   build  ' });
      await vi.advanceTimersByTimeAsync(1);
      child.stdout.emit('data', Buffer.from('BUILD SUCCESS\n'));
      child.emit('close', 0, null);
      await run;

      expect(evidence.emitPtyCommand).toHaveBeenCalledWith('tpi-run build');
      expect(sink.write).toHaveBeenCalledWith(Buffer.from('BUILD SUCCESS\n'));
      expect(sink.finish).toHaveBeenCalledOnce();
    });

    it('grants the writable /tmp overlay repository as read-write and keeps the layer repo read-only', async () => {
      const run = async (repoLocal) => {
        toolchainResolver.mockReturnValue({
          mvn: '/opt/maven/bin/mvn',
          javaHome: '/opt/java',
          mavenHome: '/opt/maven',
          repoLocal,
          extraArgs: [],
        });
        const dispatcher = createExecDispatcher({
          workspace: '/workspace',
          send: sent,
          spawnSandboxed: mockSpawnSandboxed,
          toolchainResolver,
          fsImpl,
          fsClient,
        });
        const exec = dispatcher.handleExec({ line: 'tpi-run build' });
        await vi.advanceTimersByTimeAsync(1);
        child.emit('close', 0, null);
        await exec;
        return mockSpawnSandboxed.mock.calls.at(-1)[0];
      };

      const overlay = await run('/tmp/student/m2');
      expect(overlay.readWritePaths).toEqual(['/tmp/student/m2']);
      expect(overlay.readOnlyPaths).not.toContain('/tmp/student/m2');

      const layer = await run('/run/tpi-stack/m2');
      expect(layer.readWritePaths).toEqual([]);
      expect(layer.readOnlyPaths).toContain('/run/tpi-stack/m2');
    });

    it('grants the overlay repository the real stack toolchain points Maven at', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver: () =>
          toolchainFor({
            maven: {
              javaHome: '/run/tpi-stack/jdk',
              mavenHome: '/run/tpi-stack/maven',
              repoLocal: '/tmp/student/m2',
            },
          }),
        fsImpl,
        fsClient,
      });
      const exec = dispatcher.handleExec({ line: 'tpi-run build' });
      await vi.advanceTimersByTimeAsync(1);
      child.emit('close', 0, null);
      await exec;

      const spawned = mockSpawnSandboxed.mock.calls.at(-1)[0];
      expect(spawned.args).toContain('-Dmaven.repo.local=/tmp/student/m2');
      expect(spawned.readWritePaths).toEqual(['/tmp/student/m2']);
    });

    it('executes tpi-run build with exact canonical argv, clean env, and chunked output', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      const p = dispatcher.handleExec({ line: 'tpi-run build' });
      await vi.advanceTimersByTimeAsync(1);

      expect(mockSpawnSandboxed).toHaveBeenCalledTimes(1);
      const call = mockSpawnSandboxed.mock.calls[0][0];
      expect(call.command).toBe('/opt/maven/bin/mvn');
      expect(call.args).toEqual([
        '-s',
        '/opt/tpi/maven/settings.xml',
        '-gs',
        '/opt/tpi/maven/settings.xml',
        '-B',
        '-q',
        'compile',
        '-s',
        '/opt/tpi/settings.xml',
        '-gs',
        '/opt/tpi/global-settings.xml',
      ]);
      expect(call.cwd).toBe('/workspace');
      expect(call.homeDir).toBe('/tmp/tpi-home-123');
      expect(call.env.MAVEN_SKIP_RC).toBe('true');
      expect(call.env.MAVEN_OPTS).toBe('-Djansi.tmpdir=/tmp/tpi-home-123');
      expect(call.env.JAVA_TOOL_OPTIONS).toBeUndefined();

      // Emit stdout chunk > 16 KiB to test chunking
      const largeData = 'A'.repeat(20 * 1024);
      child.stdout.emit('data', Buffer.from(largeData));

      // Emit close
      child.emit('close', 0, null);
      await p;

      const outputFrames = lines.filter((l) => l.t === 'exec-output');
      expect(outputFrames.length).toBe(2);
      expect(outputFrames[0].data.length).toBe(16 * 1024);
      expect(outputFrames[1].data.length).toBe(4 * 1024);

      const doneFrame = lines.find((l) => l.t === 'exec-done');
      expect(doneFrame).toMatchObject({
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      });

      // Cleanup ephemeral home and cgroup.kill called
      expect(fsImpl.rm).toHaveBeenCalledWith('/tmp/tpi-home-123', { recursive: true, force: true });
      expect(fsClient.writeFileSync).toHaveBeenCalledWith(
        '/sys/fs/cgroup/tpi/run-cgroup-1/cgroup.kill',
        '1',
      );
      expect(fsClient.rmdirSync).toHaveBeenCalledWith('/sys/fs/cgroup/tpi/run-cgroup-1');
    });

    it('compiles quietly, then runs Main with the toolchain Java and removes both cgroups', async () => {
      const children = [];
      mockSpawnSandboxed.mockImplementation(() => {
        const next = new EventEmitter();
        next.stdout = new EventEmitter();
        next.stderr = new EventEmitter();
        next.pid = 9000 + children.length;
        next.kill = vi.fn();
        children.push(next);
        return {
          child: next,
          timer: setTimeout(() => {}, 600000),
          runCgroupPath: `/sys/fs/cgroup/tpi/run-cgroup-${children.length}`,
        };
      });
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });
      const execution = dispatcher.handleExec({ line: 'tpi-run run' });
      await vi.advanceTimersByTimeAsync(1);
      expect(mockSpawnSandboxed.mock.calls[0][0].args).toContain('-q');
      children[0].emit('close', 0, null);
      await vi.advanceTimersByTimeAsync(1);
      expect(mockSpawnSandboxed).toHaveBeenCalledTimes(2);
      expect(mockSpawnSandboxed.mock.calls[1][0]).toMatchObject({
        command: '/opt/java/bin/java',
        args: ['-cp', 'target/classes', 'ar.edu.utn.Main'],
        stdin: 'ignore',
      });
      expect(fsClient.writeFileSync).toHaveBeenCalledWith(
        '/sys/fs/cgroup/tpi/run-cgroup-1/cgroup.kill',
        '1',
      );
      expect(fsClient.rmdirSync).toHaveBeenCalledWith('/sys/fs/cgroup/tpi/run-cgroup-1');
      expect(fsImpl.rm).not.toHaveBeenCalled();
      children[1].stdout.emit('data', 'hello\n');
      children[1].emit('close', 0, null);
      await execution;
      expect(fsClient.writeFileSync).toHaveBeenCalledWith(
        '/sys/fs/cgroup/tpi/run-cgroup-2/cgroup.kill',
        '1',
      );
      expect(fsClient.rmdirSync).toHaveBeenCalledWith('/sys/fs/cgroup/tpi/run-cgroup-2');
      expect(fsImpl.rm).toHaveBeenCalledWith('/tmp/tpi-home-123', {
        recursive: true,
        force: true,
      });
      expect(lines.find((frame) => frame.t === 'exec-done')).toMatchObject({
        exitCode: 0,
        terminatedBy: 'EXIT',
      });
    });

    it('does not start Java after compile failure and preserves its exit code', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });
      const execution = dispatcher.handleExec({ line: 'tpi-run run' });
      await vi.advanceTimersByTimeAsync(1);
      child.emit('close', 7, null);
      await execution;
      expect(mockSpawnSandboxed).toHaveBeenCalledOnce();
      expect(lines.find((frame) => frame.t === 'exec-done')).toMatchObject({ exitCode: 7 });
    });

    it('reports a missing Main class in Spanish', async () => {
      fsImpl.stat.mockRejectedValue(Object.assign(new Error('missing'), { code: 'ENOENT' }));
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });
      const execution = dispatcher.handleExec({ line: 'tpi-run run' });
      await vi.advanceTimersByTimeAsync(1);
      child.emit('close', 0, null);
      await vi.advanceTimersByTimeAsync(1);
      await execution;
      expect(mockSpawnSandboxed).toHaveBeenCalledOnce();
      expect(lines.find((frame) => frame.t === 'exec-output')?.data).toContain(
        'No se encontró la clase principal ar.edu.utn.Main. Revisá que exista src/main/java/ar/edu/utn/Main.java.',
      );
    });

    it('executes tpi-run test with --class and --method mapped to -Dtest=<FQN>#<method>', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      const p = dispatcher.handleExec({
        line: 'tpi-run test --class com.example.MyTest --method testFeature',
      });
      await vi.advanceTimersByTimeAsync(1);

      expect(mockSpawnSandboxed).toHaveBeenCalledTimes(1);
      const call = mockSpawnSandboxed.mock.calls[0][0];
      expect(call.args).toEqual([
        '-s',
        '/opt/tpi/maven/settings.xml',
        '-gs',
        '/opt/tpi/maven/settings.xml',
        '-B',
        'test',
        '-s',
        '/opt/tpi/settings.xml',
        '-gs',
        '/opt/tpi/global-settings.xml',
        '-Dtest=com.example.MyTest#testFeature',
      ]);

      child.emit('close', 0, null);
      await p;
    });

    it('executes tpi-run test with --class only mapped to -Dtest=<FQN>', async () => {
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      const p = dispatcher.handleExec({
        line: 'tpi-run test --class com.example.MyTest',
      });
      await vi.advanceTimersByTimeAsync(1);

      expect(mockSpawnSandboxed).toHaveBeenCalledTimes(1);
      const call = mockSpawnSandboxed.mock.calls[0][0];
      expect(call.args).toEqual([
        '-s',
        '/opt/tpi/maven/settings.xml',
        '-gs',
        '/opt/tpi/maven/settings.xml',
        '-B',
        'test',
        '-s',
        '/opt/tpi/settings.xml',
        '-gs',
        '/opt/tpi/global-settings.xml',
        '-Dtest=com.example.MyTest',
      ]);

      child.emit('close', 0, null);
      await p;
    });
  });

  describe('cancellation', () => {
    it('cancels the Java phase of tpi-run run with SIGINT and reports SIGNAL', async () => {
      const killSpy = vi.spyOn(process, 'kill').mockImplementation(() => true);
      const children = [];
      mockSpawnSandboxed.mockImplementation(() => {
        const next = new EventEmitter();
        next.stdout = new EventEmitter();
        next.stderr = new EventEmitter();
        next.pid = 9876 + children.length;
        next.kill = vi.fn();
        children.push(next);
        return {
          child: next,
          timer: setTimeout(() => {}, 600000),
          runCgroupPath: `/sys/fs/cgroup/tpi/run-cgroup-${children.length}`,
        };
      });
      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });
      const execution = dispatcher.handleExec({ line: 'tpi-run run' });
      await vi.advanceTimersByTimeAsync(1);
      children[0].emit('close', 0, null);
      await vi.advanceTimersByTimeAsync(1);
      const execId = dispatcher.getActiveExecId();
      dispatcher.handleCancel({ execId });
      expect(killSpy).toHaveBeenCalledWith(-9877, 'SIGINT');
      children[1].emit('close', null, 'SIGINT');
      await execution;
      expect(lines.find((frame) => frame.t === 'exec-done')).toMatchObject({
        exitCode: null,
        terminatedBy: 'SIGNAL',
      });
      killSpy.mockRestore();
    });

    it('cancels active exec with SIGINT to process group and SIGKILL after 5 seconds', async () => {
      const killSpy = vi.spyOn(process, 'kill').mockImplementation(() => true);

      const dispatcher = createExecDispatcher({
        workspace: '/workspace',
        send: sent,
        spawnSandboxed: mockSpawnSandboxed,
        toolchainResolver,
        fsImpl,
        fsClient,
      });

      const p = dispatcher.handleExec({ line: 'tpi-run build' });
      await vi.advanceTimersByTimeAsync(1);

      const activeExecId = dispatcher.getActiveExecId();
      expect(activeExecId).toBeTruthy();

      // Cancel with unknown execId is ignored
      dispatcher.handleCancel({ execId: 'unknown-id' });
      expect(killSpy).not.toHaveBeenCalled();

      // Cancel with current execId sends SIGINT to -pid
      dispatcher.handleCancel({ execId: activeExecId });
      expect(killSpy).toHaveBeenCalledWith(-9876, 'SIGINT');

      // Advance timers by 4.9s: SIGKILL not called yet
      await vi.advanceTimersByTimeAsync(4900);
      expect(killSpy).not.toHaveBeenCalledWith(-9876, 'SIGKILL');

      // Advance past 5s: SIGKILL is sent
      await vi.advanceTimersByTimeAsync(200);
      expect(killSpy).toHaveBeenCalledWith(-9876, 'SIGKILL');

      // Process closes with signal
      child.emit('close', null, 'SIGKILL');
      await p;

      const doneFrame = lines.find((l) => l.t === 'exec-done');
      expect(doneFrame).toMatchObject({
        execId: activeExecId,
        exitCode: null,
        terminatedBy: 'SIGNAL',
        truncated: false,
      });

      killSpy.mockRestore();
    });
  });
});
