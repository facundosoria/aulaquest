import { describe, expect, it, vi } from 'vitest';
import { parseStack, type RunKind } from '@tpi/contracts';
import {
  PortError,
  createCancellationToken,
  createFakeGuestVm,
  type EgressPolicy,
  type LogChunk,
  type ServiceSupervisorPort,
  type ToolchainRunSpec,
} from '@tpi/core';
import { buildRunnerLine, createVmToolchainExecutor } from './vm-toolchain-executor';

const DIGEST = `sha256:${'a'.repeat(64)}`;

const stack = parseStack({
  schemaVersion: 1,
  toolchains: [
    {
      alias: 'maven',
      image: `maven@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'TEST'],
      limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
    },
    {
      alias: 'node',
      image: `node@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'TEST', 'RUN'],
      limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
    },
  ],
});
if (!stack.ok) throw new Error('bad fixture');
const [mavenToolchain, nodeToolchain] = stack.value.toolchains;
if (mavenToolchain === undefined || nodeToolchain === undefined) throw new Error('bad fixture');

const ALLOWLIST: EgressPolicy = {
  mode: 'ALLOWLIST',
  destinations: [{ host: 'repo.maven.apache.org', ports: [80, 443] }],
};

const runSpec = (
  overrides: Partial<ToolchainRunSpec> & { kind?: RunKind } = {},
): ToolchainRunSpec => ({
  sessionId: 's1',
  runId: 'r1',
  kind: 'TEST',
  toolchain: mavenToolchain,
  command: ['mvn', 'test'],
  workdir: '/workspace/app',
  egress: ALLOWLIST,
  services: [],
  ports: [],
  ...overrides,
});

const nodeSpec = (kind: RunKind): ToolchainRunSpec =>
  runSpec({ kind, toolchain: nodeToolchain, command: ['npm', 'test'] });

describe('buildRunnerLine (C2 grammar, explicit kind and toolchain)', () => {
  it('maps each kind to its subcommand with the family named explicitly', () => {
    expect(buildRunnerLine('BUILD', 'maven', ['mvn', 'compile'])).toBe(
      'tpi-run build --toolchain maven',
    );
    expect(buildRunnerLine('RUN', 'node', ['npm', 'start'])).toBe('tpi-run run --toolchain node');
  });

  it('never infers TEST from the words of the command', () => {
    expect(buildRunnerLine('BUILD', 'node', ['npm', 'run', 'build:test'])).toBe(
      'tpi-run build --toolchain node',
    );
  });

  it('turns a Maven -Dtest selector into --class and --method, and a bare class into --class', () => {
    expect(
      buildRunnerLine('TEST', 'maven', ['mvn', '-B', 'test', '-Dtest=ar.edu.utn.FooTest#suma']),
    ).toBe('tpi-run test --toolchain maven --class ar.edu.utn.FooTest --method suma');
    expect(buildRunnerLine('TEST', 'maven', ['mvn', 'test', '-Dtest=ar.edu.utn.FooTest'])).toBe(
      'tpi-run test --toolchain maven --class ar.edu.utn.FooTest',
    );
    expect(buildRunnerLine('TEST', 'maven', ['mvn', 'test'])).toBe(
      'tpi-run test --toolchain maven',
    );
  });

  it('ignores a -Dtest selector for node, which the grammar refuses', () => {
    expect(buildRunnerLine('TEST', 'node', ['npm', 'test', '-Dtest=x'])).toBe(
      'tpi-run test --toolchain node',
    );
  });
});

describe('createVmToolchainExecutor (RUN-016, RUN-017, RUN-018)', () => {
  it('sends one exec frame with the explicit kind and toolchain, then streams its output and exit', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    const logs: LogChunk[] = [];
    const execution = await executor.start(
      runSpec({
        command: ['mvn', '-B', 'test', '-Dtest=ar.edu.utn.FooTest#suma'],
      }),
      (chunk) => logs.push(chunk),
    );

    const fakeChannel = guestVm.getChannel('vm-s1');
    expect(fakeChannel.sentFrames).toEqual([
      {
        v: 1,
        s: 'runner',
        t: 'exec',
        line: 'tpi-run test --toolchain maven --class ar.edu.utn.FooTest --method suma',
        toolchain: 'maven',
        limits: { cpus: 1.5, memoryMb: 1024, pids: 256 },
      },
    ]);

    fakeChannel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'e1',
      stream: 'stdout',
      data: '[INFO] Compiling...\n',
    });
    fakeChannel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'e1',
      stream: 'stderr',
      data: 'Warning notice\n',
    });
    fakeChannel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: 'e1',
      exitCode: 0,
      terminatedBy: 'EXIT',
      truncated: false,
    });

    expect(await execution.finished).toEqual({ exitCode: 0, oomKilled: false });
    expect(logs).toEqual([
      { stream: 'stdout', text: '[INFO] Compiling...\n' },
      { stream: 'stderr', text: 'Warning notice\n' },
    ]);
  });

  it('runs a node RUN with the node toolchain named in the frame', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    await executor.start(nodeSpec('RUN'), () => {});

    expect(guestVm.getChannel('vm-s1').sentFrames).toEqual([
      {
        v: 1,
        s: 'runner',
        t: 'exec',
        line: 'tpi-run run --toolchain node',
        toolchain: 'node',
        limits: { cpus: 1.5, memoryMb: 1024, pids: 256 },
      },
    ]);
  });

  it('reports an exit of 137 as an out-of-memory kill', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    const execution = await executor.start(runSpec(), () => {});
    guestVm.getChannel('vm-s1').receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: 'e1',
      exitCode: 137,
      terminatedBy: 'EXIT',
      truncated: false,
    });

    expect(await execution.finished).toEqual({ exitCode: 137, oomKilled: true });
  });

  it('settles a rejected line as a failed run with the guest reason', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    const execution = await executor.start(runSpec(), () => {});
    guestVm.getChannel('vm-s1').receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: 'e1',
      exitCode: null,
      terminatedBy: 'REJECTED',
      truncated: false,
      reason: 'argumento-invalido',
    });

    expect(await execution.finished).toEqual({ exitCode: 1, oomKilled: false });
  });

  it('ignores frames of another exec than the one it started', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });
    const logs: LogChunk[] = [];

    const execution = await executor.start(runSpec(), (chunk) => logs.push(chunk));
    const channel = guestVm.getChannel('vm-s1');
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'e1',
      stream: 'stdout',
      data: 'a',
    });
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'other',
      stream: 'stdout',
      data: 'x',
    });
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: 'e1',
      exitCode: 0,
      terminatedBy: 'EXIT',
    });

    expect(await execution.finished).toEqual({ exitCode: 0, oomKilled: false });
    expect(logs).toEqual([{ stream: 'stdout', text: 'a' }]);
  });

  it('verifies image digest before execution (RUN-016)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const executor = createVmToolchainExecutor({ guestVm });

    const invalidSpec = {
      ...runSpec(),
      toolchain: { ...mavenToolchain, image: 'maven:latest' },
    };

    await expect(executor.start(invalidSpec, () => {})).rejects.toThrow(PortError);
  });

  it('refuses to start when cancellation token is aborted', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const executor = createVmToolchainExecutor({ guestVm });
    const token = createCancellationToken();
    token.abort();

    await expect(executor.start(runSpec(), () => {}, token)).rejects.toThrow(PortError);
  });

  it('integrates with service supervisor and starts declared services (RUN-018)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const ensureStarted = vi.fn().mockResolvedValue(undefined);
    const services: ServiceSupervisorPort = {
      ensureStarted,
      publishToolchainPorts: vi.fn(),
    };

    const executor = createVmToolchainExecutor({ guestVm, services });
    const spec = runSpec();
    const execution = await executor.start(spec, () => {});

    expect(ensureStarted).toHaveBeenCalledTimes(1);
    expect(ensureStarted).toHaveBeenCalledWith(
      spec.sessionId,
      spec.services,
      spec.ports,
      undefined,
    );

    guestVm.getChannel('vm-s1').receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: 'e1',
      exitCode: 0,
      terminatedBy: 'EXIT',
    });

    await execution.finished;
  });

  it('fails the run when service supervisor fails to start', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const ensureStarted = vi
      .fn()
      .mockRejectedValue(new PortError('service', 'Service failed to boot'));
    const services: ServiceSupervisorPort = {
      ensureStarted,
      publishToolchainPorts: vi.fn(),
    };

    const executor = createVmToolchainExecutor({ guestVm, services });
    await expect(executor.start(runSpec(), () => {})).rejects.toThrow(PortError);
  });

  it('cancels the guest exec by its execId once the guest has named it', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    const execution = await executor.start(runSpec(), () => {});
    const channel = guestVm.getChannel('vm-s1');
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'e1',
      stream: 'stdout',
      data: 'up\n',
    });

    await execution.kill();

    expect(await execution.finished).toEqual({ exitCode: 137, oomKilled: false });
    expect(channel.sentFrames).toContainEqual({ v: 1, s: 'runner', t: 'cancel', execId: 'e1' });
  });

  it('sends the cancel as soon as the guest names the exec when kill came first', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    const execution = await executor.start(runSpec(), () => {});
    const channel = guestVm.getChannel('vm-s1');
    await execution.kill();
    expect(
      channel.sentFrames.some((frame) => typeof frame !== 'string' && frame.t === 'cancel'),
    ).toBe(false);

    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'e9',
      stream: 'stdout',
      data: '',
    });

    expect(channel.sentFrames).toContainEqual({ v: 1, s: 'runner', t: 'cancel', execId: 'e9' });
  });

  it('kills execution when cancellation token aborts mid-flight', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });
    const token = createCancellationToken();

    const execution = await executor.start(runSpec(), () => {}, token);
    token.abort();

    expect(await execution.finished).toEqual({ exitCode: 137, oomKilled: false });
  });

  it('rejects finished when guest returns an error frame', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    const execution = await executor.start(runSpec(), () => {});
    guestVm.getChannel('vm-s1').receiveFrame({
      v: 1,
      s: 'runner',
      t: 'error',
      message: 'Internal toolchain failure',
    });

    await expect(execution.finished).rejects.toThrow(PortError);
  });

  it('refuses to start when guest VM is stopped or unhealthy', async () => {
    const guestVm = createFakeGuestVm('stopped');
    const executor = createVmToolchainExecutor({ guestVm });

    await expect(executor.start(runSpec(), () => {})).rejects.toThrow(PortError);
  });
});

describe('createVmToolchainExecutor stack limits', () => {
  it('sends the limits of the toolchain of the session stack with the exec frame', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const executor = createVmToolchainExecutor({ guestVm });

    await executor.start(runSpec(), () => {});

    expect(guestVm.getChannel('vm-s1').sentFrames).toContainEqual(
      expect.objectContaining({
        t: 'exec',
        limits: { cpus: 1.5, memoryMb: 1024, pids: 256 },
      }),
    );
  });
});
