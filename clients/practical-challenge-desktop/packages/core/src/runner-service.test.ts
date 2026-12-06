import { describe, expect, it, vi } from 'vitest';
import { parseStack, type RunEvent, type Stack } from '@tpi/contracts';
import type { CancellationToken } from './cancellation';
import { PortError } from './errors';
import type { LogChunk } from './ports/container-engine';
import type {
  ToolchainExecution,
  ToolchainExecutorPort,
  ToolchainOutcome,
  ToolchainRunSpec,
} from './ports/toolchain-executor';
import {
  createRunnerService,
  type RunHandle,
  type FrontendRunSnapshot,
  type RunResult,
  type RunnerService,
  type RunSummary,
} from './runner-service';

const DIGEST = `sha256:${'a'.repeat(64)}`;

function stack(timeoutSec = 60): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: `maven@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['BUILD', 'TEST'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec, pids: 128 },
      },
      {
        alias: 'jdk',
        image: `eclipse-temurin@${DIGEST}`,
        workdir: '/work',
        kinds: ['RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec, pids: 128 },
      },
    ],
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  return parsed.value;
}

/** The stack fixture plus one declared service and one declared port (RUN-006, RUN-010). */
function stackWithService(): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: `maven@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['BUILD', 'TEST'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
      },
    ],
    services: [
      {
        alias: 'db',
        image: `postgres@${DIGEST}`,
        env: { POSTGRES_DB: 'app' },
        ports: [5432],
        health: { cmd: 'pg_isready', timeoutSec: 30 },
        limits: { cpus: 1, memoryMb: 512 },
      },
    ],
    ports: [{ name: 'db', containerPort: 5432, hostPort: 15432, protocol: 'tcp' }],
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  return parsed.value;
}

/** A Node RUN whose declared port makes it a long-lived server run. */
function serverStack(timeoutSec = 60): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'node',
        image: `node@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec, pids: 128 },
      },
      {
        alias: 'maven',
        image: `maven@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['BUILD', 'TEST'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
      },
    ],
    ports: [
      {
        name: 'frontend',
        containerPort: 4200,
        hostPort: 14200,
        protocol: 'tcp',
        toolchain: 'node',
      },
    ],
  });
  if (!parsed.ok) throw new Error('bad server stack fixture');
  return parsed.value;
}

/** One controllable execution: tests decide when it prints, ends or fails. */
class FakeExecution implements ToolchainExecution {
  readonly finished: Promise<ToolchainOutcome>;
  readonly kill = vi.fn(() => {
    this.end({ exitCode: 137, oomKilled: false });
    return Promise.resolve();
  });
  private resolve!: (outcome: ToolchainOutcome) => void;
  private reject!: (error: unknown) => void;

  constructor(
    readonly spec: ToolchainRunSpec,
    readonly onOutput: (chunk: LogChunk) => void,
  ) {
    this.finished = new Promise((resolve, reject) => {
      this.resolve = resolve;
      this.reject = reject;
    });
  }

  print(text: string, stream: LogChunk['stream'] = 'stdout'): void {
    this.onOutput({ stream, text });
  }
  end(outcome: ToolchainOutcome): void {
    this.resolve(outcome);
  }
  fail(error: unknown): void {
    this.reject(error);
  }
}

class FakeExecutor implements ToolchainExecutorPort {
  readonly executions: FakeExecution[] = [];
  startError: Error | undefined;
  start = vi.fn<ToolchainExecutorPort['start']>((spec, onOutput) => {
    if (this.startError !== undefined) return Promise.reject(this.startError);
    const execution = new FakeExecution(spec, onOutput);
    this.executions.push(execution);
    return Promise.resolve(execution);
  });
}

interface Harness {
  readonly service: RunnerService;
  readonly executor: FakeExecutor;
  readonly events: RunEvent[];
  readonly updates: RunSummary[];
  advance(ms: number): void;
}

function harness(
  options: {
    timeoutSec?: number;
    maxConcurrentRuns?: number;
    buffer?: number;
    cancelDeadlineMs?: number;
    maxRetainedRuns?: number;
    stack?: Stack;
  } = {},
): Harness {
  const executor = new FakeExecutor();
  const events: RunEvent[] = [];
  const updates: RunSummary[] = [];
  let now = 1_000;
  const tasks: { at: number; callback: () => void }[] = [];
  let counter = 0;
  const service = createRunnerService({
    sessionId: 'sess1',
    stack: options.stack ?? stack(options.timeoutSec),
    workspaceRoot: '/workspace',
    executor,
    clock: { monotonicMs: () => now },
    schedule: (callback, delayMs) => {
      const task = { at: now + delayMs, callback };
      tasks.push(task);
      return () => {
        tasks.splice(tasks.indexOf(task), 1);
      };
    },
    newRunId: () => `run-${String((counter += 1))}`,
    onRunEvent: (event) => events.push(event),
    onRunUpdate: (summary) => updates.push(summary),
    ...(options.maxConcurrentRuns === undefined
      ? {}
      : { maxConcurrentRuns: options.maxConcurrentRuns }),
    ...(options.buffer === undefined ? {} : { maxBufferedChars: options.buffer }),
    ...(options.cancelDeadlineMs === undefined
      ? {}
      : { cancelDeadlineMs: options.cancelDeadlineMs }),
    ...(options.maxRetainedRuns === undefined ? {} : { maxRetainedRuns: options.maxRetainedRuns }),
  });
  return {
    service,
    executor,
    events,
    updates,
    advance: (ms) => {
      now += ms;
      for (const task of tasks.filter((t) => t.at <= now)) {
        tasks.splice(tasks.indexOf(task), 1);
        task.callback();
      }
    },
  };
}

const request = (extra: Record<string, unknown> = {}) => ({
  alias: 'maven',
  kind: 'TEST',
  command: ['mvn', 'test'],
  cwd: '/workspace/app',
  ...extra,
});

function accepted(h: Harness, input: unknown = request()): RunHandle {
  const result = h.service.submit(input);
  if (!result.ok) throw new Error(`rejected: ${result.error.message}`);
  return result.value;
}

/** Lets pending promise callbacks (executor start, finish handling) run. */
const flush = async (): Promise<void> => {
  for (let i = 0; i < 5; i += 1) await Promise.resolve();
};

describe('RunnerService request validation (RUN-002, RUN-003)', () => {
  const rejected = (h: Harness, input: unknown) => {
    const result = h.service.submit(input);
    if (result.ok) throw new Error('expected a rejection');
    return result.error;
  };

  it('rejects an unknown field such as privileged or mounts and starts nothing', () => {
    const h = harness();
    expect(rejected(h, request({ privileged: true }))).toMatchObject({ code: 'unknown-field' });
    expect(rejected(h, request({ mounts: ['/:/host'] })).message).toContain('mounts');
    expect(h.executor.start).not.toHaveBeenCalled();
    expect(h.events).toEqual([]);
  });

  it('rejects a raw image reference, as a field or as the alias', () => {
    const h = harness();
    expect(rejected(h, request({ image: 'alpine:latest' }))).toMatchObject({ code: 'raw-image' });
    expect(rejected(h, request({ alias: 'alpine:latest' }))).toMatchObject({ code: 'raw-image' });
    expect(rejected(h, request({ alias: 'docker.io/library/alpine' }))).toMatchObject({
      code: 'raw-image',
    });
    expect(h.executor.start).not.toHaveBeenCalled();
  });

  it('rejects an alias that is not in the stack', () => {
    const h = harness();
    expect(rejected(h, request({ alias: 'node' }))).toMatchObject({ code: 'unknown-alias' });
    expect(h.executor.start).not.toHaveBeenCalled();
  });

  it('rejects a kind the toolchain does not declare', () => {
    const h = harness();
    expect(rejected(h, request({ kind: 'RUN' }))).toMatchObject({ code: 'kind-not-allowed' });
  });

  it('rejects a working directory outside the workspace, also through ..', () => {
    const h = harness();
    for (const cwd of ['/etc', '/', '/workspace/../etc', '/workspace/..', '/workspace2', 'app']) {
      expect(rejected(h, request({ cwd })).code).toMatch(/cwd-outside-workspace|invalid-request/);
    }
    expect(rejected(h, request({ cwd: '/workspace/../etc' }))).toMatchObject({
      code: 'cwd-outside-workspace',
    });
    expect(h.executor.start).not.toHaveBeenCalled();
  });

  it.each([
    ['not an object', 'mvn test'],
    ['an array', []],
    ['no command', request({ command: undefined })],
    ['an empty command', request({ command: [] })],
    ['a string command', request({ command: 'mvn test' })],
    ['a non-string arg', request({ command: ['mvn', 1] })],
    ['an empty program', request({ command: [''] })],
    ['a NUL byte', request({ command: ['mvn\0'] })],
    ['a bad kind', request({ kind: 'DEPLOY' })],
    ['no alias', request({ alias: '' })],
  ])('rejects a malformed request: %s', (_name, input) => {
    const h = harness();
    expect(rejected(h, input)).toMatchObject({ code: 'invalid-request' });
  });

  it('maps the IDE working directory onto the toolchain workdir', () => {
    const h = harness();
    accepted(h, request({ cwd: '/workspace/app/./sub' }));
    expect(h.executor.start.mock.calls[0]?.[0]).toMatchObject({
      sessionId: 'sess1',
      runId: 'run-1',
      command: ['mvn', 'test'],
      workdir: '/workspace/app/sub',
    });
    accepted(h, request({ alias: 'jdk', kind: 'RUN', cwd: '/workspace' }));
    expect(h.executor.start.mock.calls[1]?.[0]).toMatchObject({ workdir: '/work' });
  });

  it('hands the executor the egress policy derived from stack.network (RUN-015)', () => {
    const h = harness();
    accepted(h);
    expect(h.executor.start.mock.calls[0]?.[0]).toMatchObject({
      egress: {
        mode: 'ALLOWLIST',
        destinations: [
          { host: 'repo.maven.apache.org', ports: [80, 443] },
          { host: 'registry.npmjs.org', ports: [80, 443] },
        ],
      },
    });
  });
});

describe('RUN_STARTED launchedBy (contract 3.8)', () => {
  it('marks a run requested by the assistant terminal as AGENT and defaults to STUDENT', () => {
    const agent = harness();
    accepted(agent, { ...(request() as object), launchedBy: 'AGENT' });
    expect(agent.events[0]).toMatchObject({
      type: 'RUN_STARTED',
      payload: { launchedBy: 'AGENT' },
    });
    const student = harness();
    accepted(student);
    expect(student.events[0]).toMatchObject({ payload: { launchedBy: 'STUDENT' } });
  });

  it.each([
    [['cat', '.env']],
    [['env']],
    [['cat', '.git/config']],
    [['node', '-e', 'console.log(process.env)']],
    [['mvn', 'exec:exec', '-Dexec.executable=cat']],
  ])('refuses an agent run that is not a toolchain task: %j', (command) => {
    const h = harness();
    const result = h.service.submit({ ...request({ command }), launchedBy: 'AGENT' });
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.error.code).toBe('invalid-request');
    expect(h.executor.start).not.toHaveBeenCalled();
    // The same exact command from the student's own terminal is not restricted.
    expect(harness().service.submit(request({ command })).ok).toBe(true);
  });

  it('rejects a launchedBy that is neither STUDENT nor AGENT', () => {
    const h = harness();
    const result = h.service.submit({ ...(request() as object), launchedBy: 'ROOT' });
    expect(result.ok).toBe(false);
  });
});

describe('RunnerService lifecycle and events (RUN-009)', () => {
  it('emits RUN_STARTED then RUN_FINISHED with digest, command, exit code and duration', async () => {
    const h = harness();
    const run = accepted(h);
    expect(h.events.map((e) => e.type)).toEqual(['RUN_STARTED']);
    await flush();
    h.advance(1_500);
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    const result = await run.finished;

    expect(result).toMatchObject({ runId: 'run-1', exitCode: 0, terminatedBy: 'EXIT' });
    expect(h.events).toEqual([
      {
        type: 'RUN_STARTED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'TEST',
          toolchainAlias: 'maven',
          imageDigest: DIGEST,
          command: 'mvn test',
          launchedBy: 'STUDENT',
        },
      },
      {
        type: 'RUN_FINISHED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'TEST',
          toolchainAlias: 'maven',
          imageDigest: DIGEST,
          command: 'mvn test',
          exitCode: 0,
          durationMs: 1_500,
          terminatedBy: 'EXIT',
          build: { outcome: 'SUCCESS', evidence: ['EXIT_ZERO'] },
        },
      },
    ]);
  });

  it('keeps a non-zero exit code as EXIT', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.end({ exitCode: 1, oomKilled: false });
    expect(await run.finished).toMatchObject({ exitCode: 1, terminatedBy: 'EXIT' });
  });

  it('hands the declared services and ports of the stack to the executor (RUN-006, RUN-010)', async () => {
    const declared = stackWithService();
    const h = harness({ stack: declared });
    const run = accepted(h);
    await flush();
    const spec = h.executor.executions[0]?.spec;
    expect(spec?.services).toEqual(declared.services);
    expect(spec?.ports).toEqual(declared.ports);
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    await run.finished;
  });

  it('fails the run with a service error when the declared service cannot start (RUN-010)', async () => {
    const h = harness({ stack: stackWithService() });
    h.executor.startError = new PortError(
      'service',
      'Service "db" did not become healthy within the 30 s configured in stack.services[].health.timeoutSec (health.cmd: "pg_isready").',
    );
    const run = accepted(h);
    const result = await run.finished;
    expect(result).toMatchObject({ exitCode: null, terminatedBy: 'DAEMON_ERROR' });
    const output: string[] = [];
    run.subscribe({ onOutput: (chunk) => output.push(chunk.text), onFinish: () => undefined });
    expect(output.join('')).toContain('Un servicio declarado de la sesión no está disponible.');
    expect(result.message).toContain('"db"');
  });

  it('classifies a Maven compilation error in the result and the finished event', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    const execution = h.executor.executions[0];
    execution?.print('[INFO] --- compiler:3.13.0:compile (default-compile) @ demo ---\n');
    execution?.print('[ERROR] COMPILATION ERROR :\n[ERROR] BUILD FAILURE\n');
    execution?.end({ exitCode: 1, oomKilled: false });

    const result = await run.finished;
    expect(result.build).toMatchObject({
      outcome: 'COMPILE_ERROR',
      lastGoal: 'compiler:3.13.0:compile',
    });
    const finished = h.events.find((event) => event.type === 'RUN_FINISHED');
    expect(finished?.payload).toMatchObject({ build: { outcome: 'COMPILE_ERROR' } });
  });

  it('classifies a Maven test failure as a test failure, not as a compilation error', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    const execution = h.executor.executions[0];
    execution?.print('[INFO] --- surefire:3.2.5:test (default-test) @ demo ---\n');
    execution?.print(
      '[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0\n[ERROR] BUILD FAILURE\n',
    );
    execution?.end({ exitCode: 1, oomKilled: false });

    expect((await run.finished).build?.outcome).toBe('TEST_FAILED');
  });

  it('reports OOM when the engine says the container ran out of memory', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.end({ exitCode: 137, oomKilled: true });
    expect(await run.finished).toMatchObject({ exitCode: 137, terminatedBy: 'OOM' });
  });

  it('adds the Surefire test summary to RUN_FINISHED for TEST runs', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.print('[INFO] Tests run: 4, Failures: 1, Errors: 0, Skipped: 1\n');
    h.executor.executions[0]?.end({ exitCode: 1, oomKilled: false });
    await run.finished;
    expect(h.events[1]).toMatchObject({
      payload: { testSummary: { passed: 2, failed: 1, skipped: 1 } },
    });
  });

  it('finishes with DAEMON_ERROR when the engine fails mid-run', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.fail(new PortError('unavailable', 'daemon went away'));
    const result = await run.finished;
    expect(result).toMatchObject({ exitCode: null, terminatedBy: 'DAEMON_ERROR' });
    expect(result.message).toContain('daemon went away');
    expect(h.events.map((e) => e.type)).toEqual(['RUN_STARTED', 'RUN_FINISHED']);
  });

  it('reports a run that ran out of disk with the disk message, not the generic Docker one', async () => {
    const h = harness();
    h.executor.startError = new PortError(
      'disk-full',
      'write /var/lib/docker/tmp/GetImageBlob: no space left on device',
    );
    const run = accepted(h);
    const seen: string[] = [];
    run.subscribe({ onOutput: (chunk) => seen.push(chunk.text), onFinish: () => undefined });
    const result = await run.finished;
    expect(result).toMatchObject({ exitCode: null, terminatedBy: 'DAEMON_ERROR' });
    expect(seen.join('')).toContain('No hay espacio libre en disco');
    expect(seen.join('')).not.toContain('Docker informó un error');
  });

  it('finishes with DAEMON_ERROR (after RUN_STARTED) when nothing could be started', async () => {
    const h = harness();
    h.executor.startError = new PortError('integrity', 'digest mismatch');
    const run = accepted(h);
    const result = await run.finished;
    expect(result).toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
    expect(result.message).toContain('digest mismatch');
    expect(h.events.map((e) => e.type)).toEqual(['RUN_STARTED', 'RUN_FINISHED']);
    expect(h.service.activeRuns()).toBe(0);
  });

  it('publishes a summary on every state change for the run log', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    await run.finished;
    expect(h.updates.map((u) => u.status)).toEqual(['starting', 'running', 'finished']);
    expect(h.updates.at(-1)).toMatchObject({
      runId: 'run-1',
      alias: 'maven',
      kind: 'TEST',
      exitCode: 0,
      terminatedBy: 'EXIT',
    });
    expect(h.service.list()).toHaveLength(1);
  });
});

describe('RunnerService limits (RUN-007, RUN-012)', () => {
  it('kills the run at timeoutSec and reports TIMEOUT', async () => {
    const h = harness({ timeoutSec: 5 });
    const run = accepted(h);
    await flush();
    h.advance(4_999);
    expect(h.executor.executions[0]?.kill).not.toHaveBeenCalled();
    h.advance(1);
    const result = await run.finished;
    expect(h.executor.executions[0]?.kill).toHaveBeenCalledTimes(1);
    expect(result).toMatchObject({ exitCode: 137, terminatedBy: 'TIMEOUT', durationMs: 5_000 });
    expect(h.events[1]).toMatchObject({ payload: { terminatedBy: 'TIMEOUT' } });
  });

  it('arms the timeout at submit: a run stuck preparing the image still times out', async () => {
    const h = harness({ timeoutSec: 5 });
    let release!: (execution: ToolchainExecution) => void;
    h.executor.start.mockImplementationOnce(
      () =>
        new Promise<ToolchainExecution>((resolve) => {
          release = resolve;
        }),
    );
    const run = accepted(h);
    h.advance(5_000);
    const execution = new FakeExecution({} as ToolchainRunSpec, () => undefined);
    release(execution);
    const result = await run.finished;
    expect(result).toMatchObject({ exitCode: 137, terminatedBy: 'TIMEOUT' });
    expect(execution.kill).toHaveBeenCalledTimes(1);
  });

  it('cancels a run that is still preparing the image and reports CANCELLED', async () => {
    const h = harness({ timeoutSec: 60 });
    let rejectStart!: (error: unknown) => void;
    let signal: CancellationToken | undefined;
    h.executor.start.mockImplementationOnce((_spec, _onOutput, given) => {
      signal = given;
      return new Promise<ToolchainExecution>((_resolve, reject) => {
        rejectStart = reject;
      });
    });
    const run = accepted(h);
    run.cancel();
    expect(signal?.aborted).toBe(true);
    rejectStart(new PortError('timeout', 'Docker was cancelled while trying to pull maven.'));
    const result = await run.finished;
    expect(result).toMatchObject({ exitCode: null, terminatedBy: 'CANCELLED' });
    expect(result.message).toContain('cancelled');
  });

  it('gives up waiting for a run that refuses to settle after the cancel deadline', async () => {
    const h = harness({ timeoutSec: 60, cancelDeadlineMs: 10_000 });
    const run = accepted(h);
    await flush();
    const hanging = h.executor.executions[0];
    hanging?.kill.mockImplementation(() => Promise.resolve());
    run.cancel();
    const cancelled = h.service.cancelActive();
    h.advance(10_000);
    await expect(cancelled).resolves.toBeUndefined();
    // The container is still there; the session cleanup removes it afterwards.
    expect(h.service.activeRuns()).toBe(1);
  });

  it('evicts the oldest finished runs beyond the retention cap', async () => {
    const h = harness({ timeoutSec: 60, maxRetainedRuns: 2 });
    const finishedIds: string[] = [];
    for (let i = 0; i < 3; i += 1) {
      const run = accepted(h);
      await flush();
      h.executor.executions.at(-1)?.end({ exitCode: 0, oomKilled: false });
      await run.finished;
      finishedIds.push(run.runId);
    }
    const listed = h.service.list().map((summary) => summary.runId);
    expect(listed).toEqual(finishedIds.slice(1));
    expect(h.service.get(finishedIds[0] ?? '')).toBeUndefined();
  });

  it('cancels a running run and reports CANCELLED', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    run.cancel();
    const result = await run.finished;
    expect(h.executor.executions[0]?.kill).toHaveBeenCalledTimes(1);
    expect(result).toMatchObject({ terminatedBy: 'CANCELLED' });
    expect(h.events[1]).toMatchObject({ payload: { terminatedBy: 'CANCELLED' } });
  });

  it('cancels a run that is still being prepared as soon as it starts', async () => {
    const h = harness();
    let release!: (execution: ToolchainExecution) => void;
    h.executor.start.mockImplementationOnce(
      () =>
        new Promise<ToolchainExecution>((resolve) => {
          release = resolve;
        }),
    );
    const run = accepted(h);
    run.cancel();
    const execution = new FakeExecution({} as ToolchainRunSpec, () => undefined);
    release(execution);
    const result = await run.finished;
    expect(execution.kill).toHaveBeenCalledTimes(1);
    expect(result.terminatedBy).toBe('CANCELLED');
  });

  it('cancels by run id and ignores unknown or finished runs', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    expect(h.service.cancel('nope')).toBe(false);
    expect(h.service.cancel(run.runId)).toBe(true);
    await run.finished;
    expect(h.service.cancel(run.runId)).toBe(false);
  });

  it('caps concurrent runs and frees the slot when one finishes', async () => {
    const h = harness({ maxConcurrentRuns: 2 });
    const first = accepted(h);
    accepted(h);
    const third = h.service.submit(request());
    expect(third.ok).toBe(false);
    if (!third.ok) expect(third.error.code).toBe('too-many-runs');
    expect(h.events.filter((e) => e.type === 'RUN_STARTED')).toHaveLength(2);

    await flush();
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    await first.finished;
    expect(h.service.submit(request()).ok).toBe(true);
  });

  it('names the container port on the events of a declared-port server and on no other run', async () => {
    const h = harness({ stack: serverStack() });
    const server = accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    await flush();
    server.cancel();
    await server.finished;
    const oneShot = accepted(h, request());
    await flush();
    h.executor.executions[1]?.end({ exitCode: 0, oomKilled: false });
    await oneShot.finished;

    const serverEvents = h.events.filter((event) => event.payload.runId === server.runId);
    expect(serverEvents.map((event) => event.type)).toEqual(['RUN_STARTED', 'RUN_FINISHED']);
    for (const event of serverEvents) expect(event.payload).toMatchObject({ serverPort: 4200 });
    const oneShotEvents = h.events.filter((event) => event.payload.runId === oneShot.runId);
    expect(oneShotEvents).toHaveLength(2);
    for (const event of oneShotEvents) expect(event.payload).not.toHaveProperty('serverPort');
  });

  it('counts a declared-port RUN separately from ordinary run slots', async () => {
    const h = harness({ stack: serverStack(), maxConcurrentRuns: 2 });
    const server = accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    accepted(h, request({ kind: 'BUILD', command: ['mvn', 'package'] }));
    accepted(h, request());

    expect(h.service.activeRuns()).toBe(3);
    expect(h.executor.start).toHaveBeenCalledTimes(3);
    server.cancel();
    await expect(server.finished).resolves.toMatchObject({ terminatedBy: 'CANCELLED' });
  });

  it('runs a component by its persisted mode: a server only when it is not CONSOLE', async () => {
    const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };
    const component = (alias: string, mode: string, role = 'BACKEND') => ({
      alias,
      image: `maven@${DIGEST}`,
      workdir: `/workspace/components/${alias}`,
      kinds: ['RUN'],
      runnerProfile: 'maven',
      component: { function: role, mode },
      limits,
    });
    const parsed = parseStack({
      schemaVersion: 2,
      toolchains: [component('api', 'HTTP_SERVICE'), component('job', 'CONSOLE')],
      ports: [
        { name: 'api', containerPort: 8080, hostPort: 18080, protocol: 'tcp', toolchain: 'api' },
      ],
    });
    if (!parsed.ok) throw new Error('bad v2 fixture');
    const h = harness({ stack: parsed.value, maxConcurrentRuns: 1 });
    const at = (alias: string) =>
      request({
        alias,
        kind: 'RUN',
        command: ['mvn', 'exec:java'],
        cwd: `/workspace/components/${alias}`,
      });

    accepted(h, at('api'));
    const secondServer = h.service.submit(at('api'));
    expect(secondServer.ok).toBe(false);
    if (!secondServer.ok) expect(secondServer.error.code).toBe('server-already-running');

    // Two console runs of the same component are ordinary runs: the server slot is not theirs.
    accepted(h, at('job'));
    await flush();
    expect(h.executor.start.mock.calls.map(([spec]) => spec.networkAlias)).toEqual([
      'api',
      undefined,
    ]);
    expect(h.executor.start.mock.calls[1]?.[0].workdir).toBe('/workspace/components/job');
  });

  it('rejects a second active server for the same alias and accepts it after termination', async () => {
    const h = harness({ stack: serverStack() });
    const input = request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] });
    const first = accepted(h, input);

    const duplicate = h.service.submit(input);
    expect(duplicate.ok).toBe(false);
    if (!duplicate.ok) expect(duplicate.error.code).toBe('server-already-running');
    expect(h.events.filter((event) => event.type === 'RUN_STARTED')).toHaveLength(1);

    await flush();
    h.executor.executions[0]?.end({ exitCode: 1, oomKilled: false });
    await first.finished;
    expect(h.service.submit(input).ok).toBe(true);
  });

  it('passes a DNS alias only to declared-port server runs', async () => {
    const h = harness({ stack: serverStack() });
    accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    accepted(h, request({ kind: 'BUILD', command: ['mvn', 'package'] }));
    await flush();

    expect(h.executor.executions[0]?.spec.networkAlias).toBe('node');
    expect(h.executor.executions[1]?.spec.networkAlias).toBeUndefined();
  });

  describe('backend URLs of a frontend dev server', () => {
    const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };
    const component = (alias: string, role: 'BACKEND' | 'FRONTEND', mode: string) => ({
      alias,
      image: `${role === 'FRONTEND' ? 'node' : 'maven'}@${DIGEST}`,
      workdir: `/workspace/components/${alias}`,
      kinds: ['BUILD', 'RUN'],
      runnerProfile: role === 'FRONTEND' ? 'node' : 'maven',
      component: { function: role, mode },
      limits,
    });
    const port = (alias: string, containerPort: number) => ({
      name: alias,
      containerPort,
      hostPort: 10_000 + containerPort,
      protocol: 'tcp',
      toolchain: alias,
    });
    const composition = (): Stack => {
      const parsed = parseStack({
        schemaVersion: 2,
        toolchains: [
          component('api', 'BACKEND', 'HTTP_SERVICE'),
          component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        ],
        ports: [port('api', 8080), port('web', 4200)],
      });
      if (!parsed.ok) throw new Error('bad v2 fixture');
      return parsed.value;
    };
    const at = (alias: string, kind: string, extra: Record<string, unknown> = {}) => ({
      ...(request({
        alias,
        kind,
        command: ['npm', 'start'],
        cwd: `/workspace/components/${alias}`,
      }) as object),
      ...extra,
    });
    const URLS = { TPI_SERVICE_API_URL: 'http://api:8080', TPI_API_TARGET: 'http://api:8080' };

    it('hands the backend URLs to the RUN of the dev server', async () => {
      const h = harness({ stack: composition() });
      accepted(h, at('web', 'RUN'));
      await flush();
      expect(h.executor.executions[0]?.spec.env).toEqual(URLS);
    });

    it('hands them to a run the AI agent launched too', async () => {
      const h = harness({ stack: composition() });
      accepted(h, at('web', 'RUN', { launchedBy: 'AGENT' }));
      await flush();
      expect(h.executor.executions[0]?.spec.env).toEqual(URLS);
    });

    it('adds nothing to a BUILD of the frontend, to a backend RUN, or to a v1 server', async () => {
      const h = harness({ stack: composition() });
      accepted(h, at('web', 'BUILD'));
      accepted(h, at('api', 'RUN'));
      await flush();
      expect(h.executor.executions[0]?.spec.env).toBeUndefined();
      expect(h.executor.executions[1]?.spec.env).toBeUndefined();

      const v1 = harness({ stack: serverStack() });
      accepted(v1, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
      await flush();
      expect(v1.executor.executions[0]?.spec.env).toBeUndefined();
    });
  });

  it('keeps a declared-port server alive past the ordinary timeout', async () => {
    const h = harness({ stack: serverStack(7_200) });
    const server = accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    await flush();
    h.advance(7_200_000);
    expect(h.executor.executions[0]?.kill).not.toHaveBeenCalled();
    server.cancel();
    await expect(server.finished).resolves.toMatchObject({ terminatedBy: 'CANCELLED' });
  });

  it('releases the server alias after an engine failure', async () => {
    const h = harness({ stack: serverStack() });
    const input = request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] });
    const server = accepted(h, input);
    await flush();
    h.executor.executions[0]?.fail(new PortError('unavailable', 'daemon stopped'));

    await expect(server.finished).resolves.toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
    expect(h.service.submit(input).ok).toBe(true);
  });

  it('cancelAll cancels a server and refuses a replacement during session cleanup', async () => {
    const h = harness({ stack: serverStack() });
    const input = request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] });
    const server = accepted(h, input);
    await flush();

    await h.service.cancelAll();
    await expect(server.finished).resolves.toMatchObject({ terminatedBy: 'CANCELLED' });
    const replacement = h.service.submit(input);
    expect(replacement.ok).toBe(false);
    if (!replacement.ok) expect(replacement.error.code).toBe('shutting-down');
  });

  it('cancelActive removes a server and permits a replacement after IDE restart', async () => {
    const h = harness({ stack: serverStack() });
    const input = request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] });
    const server = accepted(h, input);
    await flush();

    await h.service.cancelActive();
    await expect(server.finished).resolves.toMatchObject({ terminatedBy: 'CANCELLED' });
    expect(h.service.submit(input).ok).toBe(true);
  });

  it('cancelActive stops every run but keeps accepting new ones (IDE stop)', async () => {
    const h = harness();
    const a = accepted(h);
    await flush();
    await h.service.cancelActive();
    expect((await a.finished).terminatedBy).toBe('CANCELLED');
    expect(h.service.submit(request()).ok).toBe(true);
  });

  it('cancelAll stops every run and refuses new ones (session end)', async () => {
    const h = harness();
    const a = accepted(h);
    const b = accepted(h);
    await flush();
    await h.service.cancelAll();
    expect((await a.finished).terminatedBy).toBe('CANCELLED');
    expect((await b.finished).terminatedBy).toBe('CANCELLED');
    const late = h.service.submit(request());
    expect(late.ok).toBe(false);
    if (!late.ok) expect(late.error.code).toBe('shutting-down');
  });
});

describe('RunnerService output (RUN-008)', () => {
  it('streams output live to a subscriber and signals the end', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    const seen: string[] = [];
    let finished: RunResult | undefined;
    run.subscribe({
      onOutput: (chunk) => seen.push(`${chunk.stream}:${chunk.text}`),
      onFinish: (result) => {
        finished = result;
      },
    });
    h.executor.executions[0]?.print('one\n');
    h.executor.executions[0]?.print('oops\n', 'stderr');
    expect(seen).toEqual(['stdout:one\n', 'stderr:oops\n']);
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    await run.finished;
    expect(finished).toMatchObject({ terminatedBy: 'EXIT' });
  });

  it('does not lose output when nobody is listening: a late subscriber gets the replay', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.print('a\n');
    h.executor.executions[0]?.print('b\n');
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    await run.finished;

    const seen: string[] = [];
    const finished = vi.fn();
    run.subscribe({ onOutput: (c) => seen.push(c.text), onFinish: finished });
    expect(seen).toEqual(['a\n', 'b\n']);
    expect(finished).toHaveBeenCalledTimes(1);
  });

  it('replays from an offset and stops delivering after unsubscribe', async () => {
    const h = harness();
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.print('abcdef');
    const seen: string[] = [];
    const stop = run.subscribe(
      { onOutput: (c) => seen.push(c.text), onFinish: () => undefined },
      2,
    );
    expect(seen).toEqual(['cdef']);
    stop();
    h.executor.executions[0]?.print('zzz');
    expect(seen).toEqual(['cdef']);
  });

  it('bounds the buffer: the oldest output is dropped, never the newest', async () => {
    const h = harness({ buffer: 10 });
    const run = accepted(h);
    await flush();
    h.executor.executions[0]?.print('0123456789');
    h.executor.executions[0]?.print('ABCDE');
    const seen: string[] = [];
    run.subscribe({ onOutput: (c) => seen.push(c.text), onFinish: () => undefined });
    expect(seen.join('')).toBe('56789ABCDE');
  });

  it('looks runs up by id', () => {
    const h = harness();
    const run = accepted(h);
    expect(h.service.get(run.runId)).toBe(run);
    expect(h.service.get('missing')).toBeUndefined();
  });
});

/** Maven and Node toolchains side by side: each run uses the extractors of its own toolchain. */
function mixedStack(timeoutSec = 60): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: ['maven', 'node', 'dotnet', 'custom'].map((alias) => ({
      alias,
      image: `${alias}@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 1, memoryMb: 512, timeoutSec, pids: 128 },
    })),
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  return parsed.value;
}

const VITEST_FAILING_OUTPUT = [
  ' FAIL  src/greeter.test.ts > greet > greets the given name\n',
  ' Test Files  1 failed (1)\n',
  '      Tests  1 failed | 1 passed | 1 todo (3)\n',
].join('');
const SUREFIRE_FAILING_OUTPUT = [
  '[INFO] --- surefire:3.2.5:test (default-test) @ demo ---\n',
  '[ERROR] Tests run: 4, Failures: 1, Errors: 0, Skipped: 1\n',
  '[ERROR] BUILD FAILURE\n',
].join('');

describe('RunnerService output extractors per toolchain (RUN-009, RUN-014)', () => {
  async function finish(h: Harness, input: unknown, output: string, exitCode: number) {
    const run = accepted(h, input);
    await flush();
    h.executor.executions[0]?.print(output);
    h.executor.executions[0]?.end({ exitCode, oomKilled: false });
    await run.finished;
    return h.events[1];
  }

  it('uses .NET totals and build observation for the declared dotnet alias', async () => {
    const event = await finish(
      harness({ stack: mixedStack() }),
      request({ alias: 'dotnet', command: ['dotnet', 'test'] }),
      'Failed! - Failed: 1, Passed: 1, Skipped: 0, Total: 2\n',
      1,
    );
    expect(event).toMatchObject({
      payload: {
        toolchainAlias: 'dotnet',
        testSummary: { failed: 1, passed: 1, skipped: 0 },
        build: { outcome: 'TEST_FAILED' },
      },
    });
  });

  it('includes split all-skipped .NET totals in the result and RUN_FINISHED event', async () => {
    const h = harness({ stack: mixedStack() });
    const run = accepted(h, request({ alias: 'dotnet', command: ['dotnet', 'test'] }));
    await flush();
    h.executor.executions[0]?.print('Skip');
    h.executor.executions[0]?.print('ped! - Failed: 0, Passed: 0, Skipped: 1, Total: 1');
    h.executor.executions[0]?.end({ exitCode: 0, oomKilled: false });
    const expected = {
      testSummary: { passed: 0, failed: 0, skipped: 1 },
      build: { outcome: 'SUCCESS' },
    };
    expect(await run.finished).toMatchObject(expected);
    expect(h.events[1]).toMatchObject({
      type: 'RUN_FINISHED',
      payload: { toolchainAlias: 'dotnet', ...expected },
    });
  });

  it('never interprets unknown tools as Maven', async () => {
    const event = await finish(
      harness({ stack: mixedStack() }),
      request({ alias: 'custom', command: ['custom', 'test'] }),
      SUREFIRE_FAILING_OUTPUT,
      1,
    );
    expect(event?.payload).not.toHaveProperty('testSummary');
    expect(event?.payload).not.toHaveProperty('build');
  });

  it('summarises and classifies a Node TEST run with the Vitest and Node extractors', async () => {
    const h = harness({ stack: mixedStack() });
    const event = await finish(
      h,
      request({ alias: 'node', command: ['npm', 'test'] }),
      VITEST_FAILING_OUTPUT,
      1,
    );

    expect(event).toMatchObject({
      type: 'RUN_FINISHED',
      payload: {
        toolchainAlias: 'node',
        exitCode: 1,
        testSummary: { passed: 1, failed: 1, skipped: 1 },
        build: { outcome: 'TEST_FAILED', evidence: ['VITEST_FAILURE'] },
      },
    });
  });

  it('classifies a Node BUILD run: TypeScript error, registry failure and success', async () => {
    const build = (output: string, exitCode: number) =>
      finish(
        harness({ stack: mixedStack() }),
        request({ alias: 'node', kind: 'BUILD', command: ['npm', 'run', 'build'] }),
        output,
        exitCode,
      );

    expect(
      (await build("src/a.ts(3,5): error TS2322: Type 'string' is not assignable.\n", 2))?.payload,
    ).toMatchObject({ build: { outcome: 'COMPILE_ERROR' } });
    expect(
      (await build('npm error code E404\nnpm error 404 Not Found\n', 1))?.payload,
    ).toMatchObject({ build: { outcome: 'DEPENDENCY' } });
    const success = (await build('added 61 packages\n', 0))?.payload;
    expect(success).toMatchObject({ build: { outcome: 'SUCCESS' } });
    expect(success).not.toHaveProperty('testSummary');
  });

  it('does not observe a Node RUN run, like a Maven one', async () => {
    const h = harness({ stack: mixedStack() });
    const event = await finish(
      h,
      request({ alias: 'node', kind: 'RUN', command: ['node', 'app.js'] }),
      'hello\n',
      0,
    );

    expect(event?.type).toBe('RUN_FINISHED');
    expect(event?.payload).not.toHaveProperty('build');
    expect(event?.payload).not.toHaveProperty('testSummary');
  });

  it('keeps the Maven extractors on the Maven toolchain, whatever it prints', async () => {
    const maven = await finish(
      harness({ stack: mixedStack() }),
      request(),
      SUREFIRE_FAILING_OUTPUT,
      1,
    );
    expect(maven).toMatchObject({
      payload: {
        toolchainAlias: 'maven',
        testSummary: { passed: 2, failed: 1, skipped: 1 },
        build: {
          outcome: 'TEST_FAILED',
          lastGoal: 'surefire:3.2.5:test',
          evidence: ['SUREFIRE_FAILURE', 'BUILD_FAILURE'],
        },
      },
    });

    const mavenWithVitestOutput = await finish(
      harness({ stack: mixedStack() }),
      request(),
      VITEST_FAILING_OUTPUT,
      1,
    );
    expect(mavenWithVitestOutput?.payload).not.toHaveProperty('testSummary');
    expect(mavenWithVitestOutput).toMatchObject({
      payload: { build: { outcome: 'UNKNOWN', evidence: ['NO_MARKERS'] } },
    });
  });

  it('reports the termination of a Node run, not what its output says', async () => {
    const h = harness({ stack: mixedStack(5) });
    const run = accepted(h, request({ alias: 'node', command: ['npm', 'test'] }));
    await flush();
    h.executor.executions[0]?.print('npm error code E404\n');
    h.advance(5_000);
    await run.finished;

    expect(h.events[1]).toMatchObject({
      payload: { terminatedBy: 'TIMEOUT', build: { outcome: 'TIMEOUT' } },
    });
  });
});

describe('frontend lifecycle seam', () => {
  it('forwards only current live execution discovery and rejects a result after cancellation', async () => {
    const h = harness({ stack: serverStack() });
    const run = accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    await flush();
    let complete!: (value: {
      host: string;
      port: number;
      internalNetwork: string;
      sessionId: string;
      runId: string;
      containerId: string;
    }) => void;
    const listener = {
      host: '172.18.0.3',
      port: 4201,
      internalNetwork: 'owned',
      sessionId: 'sess1',
      runId: run.runId,
      containerId: 'owned',
    };
    const execution = h.executor.executions[0];
    if (execution === undefined) throw new Error('Missing execution');
    Object.assign(execution, {
      discoverFrontendListener: vi.fn(
        () =>
          new Promise((resolve) => {
            complete = resolve;
          }),
      ),
    });
    await expect(h.service.discoverFrontendListener(run.runId, 0)).rejects.toThrow();
    const pending = h.service.discoverFrontendListener(run.runId, 1);
    h.service.cancelFrontendRun(run.runId, 1);
    complete(listener);
    await expect(pending).rejects.toThrow();
    await run.finished;
    await expect(h.service.discoverFrontendListener(run.runId, 1)).rejects.toThrow();
  });
  it('replays identity and terminal reasons while preserving unrelated runs', async () => {
    const h = harness({ stack: serverStack() });
    const build = accepted(h);
    const frontend = accepted(
      h,
      request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }),
    );
    const seen: FrontendRunSnapshot[] = [];
    const unsubscribe = h.service.subscribeFrontendRuns((state) => seen.push(state));
    expect(seen[0]).toMatchObject({
      sessionId: 'sess1',
      attemptKey: 's-sess1',
      runId: frontend.runId,
      alias: 'node',
      command: ['npm', 'start'],
      workdir: '/workspace/app',
      generation: 1,
      status: 'starting',
    });
    unsubscribe();
    await flush();
    expect(h.executor.executions.every((run) => run.kill.mock.calls.length === 0)).toBe(true);
    expect(h.service.cancelFrontendRun(frontend.runId, 0)).toBe(false);
    expect(h.service.cancelFrontendRun(frontend.runId, 1)).toBe(true);
    await frontend.finished;
    expect(h.service.get(build.runId)).toBeDefined();
    expect(h.executor.executions[0]?.kill).not.toHaveBeenCalled();
    const terminal: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => terminal.push(state));
    expect(terminal[0]).toMatchObject({
      status: 'finished',
      terminatedBy: 'CANCELLED',
      intentionalStop: true,
    });
    const next = accepted(
      h,
      request({ alias: 'node', kind: 'RUN', command: ['npm', 'run', 'start'] }),
    );
    expect(terminal.at(-1)).toMatchObject({ runId: next.runId, generation: 2 });
    expect(h.service.cancelFrontendRun(frontend.runId, 1)).toBe(false);
    await flush();
    h.executor.executions[2]?.end({ exitCode: 1, oomKilled: false });
    await next.finished;
    expect(terminal.at(-1)).toMatchObject({ terminatedBy: 'EXIT', intentionalStop: false });
  });
  it('publishes the frontend snapshot of a run the AI agent launched, like a student run', async () => {
    const h = harness({ stack: serverStack() });
    const seen: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => seen.push(state));
    const run = accepted(h, {
      ...(request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }) as object),
      launchedBy: 'AGENT',
    });
    expect(seen.at(-1)).toMatchObject({ runId: run.runId, status: 'starting' });
    await flush();
    expect(h.service.cancelFrontendRun(run.runId, seen.at(-1)?.generation ?? 0)).toBe(true);
  });
  it('reports startup failure without log inference', async () => {
    const h = harness({ stack: serverStack() });
    h.executor.startError = new Error('unavailable');
    const seen: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => seen.push(state));
    const run = accepted(
      h,
      request({ alias: 'node', kind: 'RUN', command: ['npx', 'ng', 'serve'] }),
    );
    await run.finished;
    expect(seen.map((state) => state.status)).toEqual(['starting', 'finished']);
    expect(seen.at(-1)).toMatchObject({ terminatedBy: 'DAEMON_ERROR', intentionalStop: false });
  });
});

describe('frontend lifecycle authority regressions', () => {
  it('never delivers a superseded snapshot after reentrant exact cancellation', async () => {
    const h = harness({ stack: serverStack() });
    h.service.subscribeFrontendRuns((state) => {
      if (!state.intentionalStop) h.service.cancelFrontendRun(state.runId, state.generation);
    });
    const seen: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => seen.push(state));
    const run = accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    await run.finished;
    expect(seen.length).toBeGreaterThan(0);
    expect(seen.every((state) => state.intentionalStop)).toBe(true);
    expect(seen.at(-1)).toMatchObject({ status: 'finished', terminatedBy: 'CANCELLED' });
    // Cancelled before the container started: nothing is started, so nothing is left to kill. The
    // pre-start abort check (`cancellation.aborted`) replaces the old start-then-kill path.
    expect(h.executor.executions).toHaveLength(0);
  });

  it.each([
    [['node', 'worker.js'], false],
    [['npm', 'exec', 'ng', 'serve'], false],
    [['npm', 'run', 'build'], false],
    [['npx', 'ng', 'build'], false],
    [['ng', 'serve'], false],
    [['npm', 'start'], true],
    [['npm', 'run', 'start'], true],
    [['npx', 'ng', 'serve'], true],
    [['npx', '-y', '--package', '@angular/cli', 'ng', 'serve', '--port', '4201'], true],
  ] as const)('selects supported actual invocation %j: %s', async (command, eligible) => {
    const h = harness({ stack: serverStack() });
    const seen: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => seen.push(state));
    const run = accepted(h, request({ alias: 'node', kind: 'RUN', command }));
    expect(seen.length > 0).toBe(eligible);
    if (eligible) expect(seen[0]?.command).toEqual(command);
    h.service.cancel(run.runId);
    await run.finished;
  });
});

describe('frontend observer failure isolation', () => {
  it('completes exact cancellation and notifies later observers when a stop observer throws', async () => {
    const h = harness({ stack: serverStack() });
    h.service.subscribeFrontendRuns((state) => {
      if (state.intentionalStop) throw new Error('preview observer failed');
    });
    const seen: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => seen.push(state));
    const build = accepted(h);
    const run = accepted(h, request({ alias: 'node', kind: 'RUN', command: ['npm', 'start'] }));
    await flush();
    expect(() => h.service.cancelFrontendRun(run.runId, 1)).not.toThrow();
    expect(h.executor.start.mock.calls[1]?.[2]?.aborted).toBe(true);
    expect(h.executor.executions[1]?.kill).toHaveBeenCalledTimes(1);
    expect(h.executor.executions[0]?.kill).not.toHaveBeenCalled();
    expect(h.service.get(build.runId)).toBeDefined();
    expect(seen.at(-1)).toMatchObject({ runId: run.runId, intentionalStop: true });
    await run.finished;
    expect(seen.at(-1)).toMatchObject({
      status: 'finished',
      terminatedBy: 'CANCELLED',
      intentionalStop: true,
    });
  });
});

describe('two dev servers keep one frontend slot each', () => {
  function twoDevServers(): Stack {
    const toolchain = (alias: string) => ({
      alias,
      image: `node@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['RUN'],
      limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
    });
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [toolchain('web'), toolchain('angular-frontend')],
      ports: [
        { name: 'web', containerPort: 4200, hostPort: 14200, protocol: 'tcp', toolchain: 'web' },
        {
          name: 'angular',
          containerPort: 4200,
          hostPort: 14201,
          protocol: 'tcp',
          toolchain: 'angular-frontend',
        },
      ],
    });
    if (!parsed.ok) throw new Error('bad two dev servers fixture');
    return parsed.value;
  }

  const target = (runId: string) => ({
    host: '172.18.0.3',
    port: 4200,
    internalNetwork: 'owned',
    sessionId: 'sess1',
    runId,
    containerId: 'owned',
  });
  function startBoth(h: ReturnType<typeof harness>) {
    const first = accepted(h, request({ alias: 'web', kind: 'RUN', command: ['npm', 'start'] }));
    const second = accepted(
      h,
      request({ alias: 'angular-frontend', kind: 'RUN', command: ['npm', 'start'] }),
    );
    return { first, second };
  }
  function wireDiscovery(h: ReturnType<typeof harness>, owners: readonly { runId: string }[]) {
    h.executor.executions.forEach((execution, index) => {
      const owner = owners[index];
      if (owner === undefined) return;
      Object.assign(execution, {
        discoverFrontendListener: vi.fn(() => Promise.resolve(target(owner.runId))),
      });
    });
  }

  it('keeps both dev servers published, discoverable and cancellable by their own run', async () => {
    const h = harness({ stack: twoDevServers() });
    const seen: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => seen.push(state));
    const { first, second } = startBoth(h);
    await flush();
    wireDiscovery(h, [first, second]);
    const last = (runId: string) => seen.filter((state) => state.runId === runId).at(-1);
    expect(last(first.runId)).toMatchObject({ alias: 'web', generation: 1, status: 'running' });
    expect(last(second.runId)).toMatchObject({
      alias: 'angular-frontend',
      generation: 2,
      status: 'running',
    });
    await expect(h.service.discoverFrontendListener(first.runId, 1)).resolves.toMatchObject({
      runId: first.runId,
    });
    await expect(h.service.discoverFrontendListener(second.runId, 2)).resolves.toMatchObject({
      runId: second.runId,
    });
    expect(h.service.cancelFrontendRun(first.runId, 1)).toBe(true);
    expect(h.service.cancelFrontendRun(second.runId, 2)).toBe(true);
    await first.finished;
    await second.finished;
  });

  it('replays every current snapshot, one per alias, to a late subscriber', async () => {
    const h = harness({ stack: twoDevServers() });
    const { first, second } = startBoth(h);
    await flush();
    const replay: FrontendRunSnapshot[] = [];
    const unsubscribe = h.service.subscribeFrontendRuns((state) => replay.push(state));
    unsubscribe();
    expect(replay.map((state) => [state.alias, state.runId, state.generation])).toEqual([
      ['web', first.runId, 1],
      ['angular-frontend', second.runId, 2],
    ]);
  });

  it('cancelling one dev server leaves the other running and discoverable', async () => {
    const h = harness({ stack: twoDevServers() });
    const { first, second } = startBoth(h);
    await flush();
    wireDiscovery(h, [first, second]);
    expect(h.service.cancelFrontendRun(first.runId, 1)).toBe(true);
    await first.finished;
    expect(h.executor.executions[0]?.kill).toHaveBeenCalledTimes(1);
    expect(h.executor.executions[1]?.kill).not.toHaveBeenCalled();
    await expect(h.service.discoverFrontendListener(first.runId, 1)).rejects.toThrow(
      'Frontend execution is stale.',
    );
    await expect(h.service.discoverFrontendListener(second.runId, 2)).resolves.toMatchObject({
      runId: second.runId,
    });
    const replay: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => replay.push(state));
    expect(replay.find((state) => state.alias === 'web')).toMatchObject({
      status: 'finished',
      intentionalStop: true,
    });
    expect(replay.find((state) => state.alias === 'angular-frontend')).toMatchObject({
      status: 'running',
      intentionalStop: false,
    });
    h.service.cancelFrontendRun(second.runId, 2);
    await second.finished;
  });

  it('still lets a newer run of the same alias replace the older one, leaving the other alias alone', async () => {
    const h = harness({ stack: twoDevServers() });
    const { first, second } = startBoth(h);
    await flush();
    wireDiscovery(h, [first, second]);
    expect(h.service.cancelFrontendRun(first.runId, 1)).toBe(true);
    await first.finished;
    const again = accepted(h, request({ alias: 'web', kind: 'RUN', command: ['npm', 'start'] }));
    await flush();
    const replay: FrontendRunSnapshot[] = [];
    h.service.subscribeFrontendRuns((state) => replay.push(state));
    expect(replay.map((state) => [state.alias, state.runId, state.generation])).toEqual([
      ['web', again.runId, 3],
      ['angular-frontend', second.runId, 2],
    ]);
    expect(h.service.cancelFrontendRun(first.runId, 1)).toBe(false);
    await expect(h.service.discoverFrontendListener(first.runId, 1)).rejects.toThrow(
      'Frontend execution is stale.',
    );
    expect(h.service.cancelFrontendRun(second.runId, 2)).toBe(true);
    expect(h.service.cancelFrontendRun(again.runId, 3)).toBe(true);
    await second.finished;
    await again.finished;
  });
});
