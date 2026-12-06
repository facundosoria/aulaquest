/* eslint-disable @typescript-eslint/require-await -- Async test doubles preserve their port contracts. */
import { describe, expect, it, vi } from 'vitest';
import {
  PortError,
  type AttachRequest,
  type ContainerEnginePort,
  type IdeHandle,
  type IdeProviderPort,
  type ToolchainExecutorPort,
  type ToolchainOutcome,
} from '@tpi/core';
import { parseStack } from '@tpi/contracts';
import { signBridgeFrame, type BridgeFrame, type HostFrame } from './adapters/runner-protocol';
import { loadExampleStack } from './example-stack';
import { createRunnerAwareIdeProvider, type RunnerSessionDeps } from './runner-session';

const handle: IdeHandle = {
  sessionId: 's1',
  containerId: 'tpi-ide-s1',
  url: 'http://127.0.0.1:1/',
  port: 1,
  secret: 'editor-secret',
};

/** Engine whose bridge answers `hello` with a signed `ready`, or never does. */
function fakeEngine(answers: boolean | number) {
  const attached: AttachRequest[] = [];
  const shutdowns: HostFrame[] = [];
  let answerCount = typeof answers === 'number' ? answers : answers ? Number.POSITIVE_INFINITY : 0;
  let sendFrame: ((frame: BridgeFrame) => void) | undefined;
  let sequence = 1;
  const engine = {
    attachProcess: vi.fn((request: AttachRequest) => {
      attached.push(request);
      let finish!: (value: { exitCode: number | null }) => void;
      const done = new Promise<{ exitCode: number | null }>((resolve) => {
        finish = resolve;
      });
      return Promise.resolve({
        write: (text: string) => {
          const frame = JSON.parse(text) as HostFrame;
          if (frame.t === 'hello' && answerCount > 0) {
            answerCount -= 1;
            const ready = signBridgeFrame(frame.secret, 0, { t: 'ready' });
            request.onStdout(`${JSON.stringify(ready)}\n`);
            sequence = 1;
            sendFrame = (bridgeFrame) => {
              request.onStdout(
                `${JSON.stringify(signBridgeFrame(frame.secret, sequence, bridgeFrame))}\n`,
              );
              sequence += 1;
            };
          } else if (frame.t === 'shutdown') {
            shutdowns.push(frame);
          }
        },
        endInput: () => {
          finish({ exitCode: 0 });
        },
        stop: () => {
          finish({ exitCode: null });
        },
        done,
      });
    }),
    inspectContainer: async (id: string) => ({
      id,
      name: id,
      image: `registry.example/tpi-ide@sha256:${'f'.repeat(64)}`,
      state: 'running' as const,
      labels: {},
    }),
  } as unknown as ContainerEnginePort;
  return {
    engine,
    attached,
    shutdowns,
    send: (frame: BridgeFrame): void => {
      sendFrame?.(frame);
    },
  };
}

function fakeProvider() {
  const calls: string[] = [];
  const provider: IdeProviderPort = {
    start: () => {
      calls.push('start');
      return Promise.resolve(handle);
    },
    prepare: (request) => {
      calls.push(`prepare ${String(request.attemptKey)}`);
      return Promise.resolve({
        sessionId: request.sessionId,
        attemptKey: request.attemptKey ?? 'none',
        volume: `tpi-ws-${request.attemptKey ?? 'none'}`,
        ideImage: `tpi-ide@sha256:${'a'.repeat(64)}`,
      });
    },
    launch: () => {
      calls.push('launch');
      return Promise.resolve(handle);
    },
    health: () => Promise.resolve('healthy'),
    healthReport: () => Promise.resolve({ health: 'healthy' }),
    stop: () => {
      calls.push('stop');
      return Promise.resolve();
    },
    resume: () => {
      calls.push('resume');
      return Promise.resolve(handle);
    },
    shutdown: (sessionId) => {
      calls.push('shutdown');
      return Promise.resolve({
        sessionId,
        removed: { containers: [], networks: [], volumes: [] },
        preservedVolumes: [],
        failures: [],
      });
    },
  };
  return { provider, calls };
}

function build(
  answers: boolean | number = true,
  executor: ToolchainExecutorPort = { start: vi.fn<ToolchainExecutorPort['start']>() },
) {
  const engine = fakeEngine(answers);
  const inner = fakeProvider();
  const events: string[] = [];
  const egressShutdowns: string[] = [];
  const provider = createRunnerAwareIdeProvider({
    provider: inner.provider,
    engine: engine.engine,
    executor,
    egress: {
      shutdown: (sessionId) => {
        egressShutdowns.push(sessionId);
        return Promise.resolve();
      },
    },
    stack: loadExampleStack(),
    clock: { monotonicMs: () => 0 },
    schedule: () => () => undefined,
    newRunId: () => 'r1',
    generateSecret: () => 'bridge-secret',
    bridgeReadyTimeoutMs: 50,
    onRunEvent: (event) => events.push(event.type),
    onRunUpdate: () => undefined,
  });
  return { provider, engine, inner, events, egressShutdowns };
}

describe('createRunnerAwareIdeProvider', () => {
  it('attaches the Runner bridge to the IDE container once the IDE is up', async () => {
    const { provider, engine, inner } = build();
    expect(provider.runs()).toEqual([]);
    const result = await provider.start({ sessionId: 's1' });
    expect(result).toBe(handle);
    expect(inner.calls).toEqual(['start']);
    expect(engine.attached).toHaveLength(1);
    expect(engine.attached[0]).toMatchObject({ containerId: 'tpi-ide-s1', sessionId: 's1' });
  });

  it('prepares without a bridge and attaches it only when the IDE launches', async () => {
    const { provider, engine, inner } = build();
    await provider.prepare({ sessionId: 's1', attemptKey: 'a-77' });
    expect(engine.attached).toHaveLength(0);
    await provider.launch('s1');
    expect(inner.calls).toEqual(['prepare a-77', 'launch']);
    expect(engine.attached).toHaveLength(1);
  });

  it('undoes a launch whose bridge cannot start', async () => {
    const { provider, inner } = build(false);
    await provider.prepare({ sessionId: 's1', attemptKey: 'a-77' });
    await expect(provider.launch('s1')).rejects.toMatchObject({ reason: 'runner-bridge' });
    expect(inner.calls).toEqual(['prepare a-77', 'launch', 'shutdown']);
  });

  it.each(['start', 'prepare-launch'] as const)(
    'starts telemetry with the paired stack through %s and retains it on resume',
    async (mode) => {
      const engine = fakeEngine(true);
      const inner = fakeProvider();
      const telemetry = {
        start: vi
          .fn<NonNullable<RunnerSessionDeps['telemetryAgent']>['start']>()
          .mockResolvedValue(undefined),
        capture: vi.fn(async () => undefined),
        stop: vi.fn(async () => undefined),
      };
      const stack = loadExampleStack();
      const provider = createRunnerAwareIdeProvider({
        provider: inner.provider,
        engine: engine.engine,
        executor: { start: vi.fn<ToolchainExecutorPort['start']>() },
        telemetryAgent: telemetry,
        stack,
        clock: { monotonicMs: () => 0 },
        schedule: () => () => undefined,
        newRunId: () => 'r1',
        generateSecret: () => 'bridge-secret',
        bridgeReadyTimeoutMs: 50,
        onRunEvent: () => undefined,
        onRunUpdate: () => undefined,
      });

      const reportedStack = { ...stack, pairingMetadata: { futureField: 'preserve-for-hash' } };
      const request = { sessionId: 's1', attemptKey: 'a-77', stack, reportedStack };
      if (mode === 'prepare-launch') {
        await provider.prepare(request);
        expect(telemetry.start).not.toHaveBeenCalled();
        expect(engine.attached).toHaveLength(0);
        await provider.launch('s1');
      } else {
        await provider.start(request);
      }

      expect(telemetry.start).toHaveBeenCalledWith({
        sessionId: 's1',
        containerId: 'tpi-ide-s1',
        stack,
        reportedStack,
        ideImageDigest: `sha256:${'f'.repeat(64)}`,
      });
      await provider.stop('s1');
      await provider.resume('s1');
      expect(telemetry.start).toHaveBeenCalledTimes(2);
      expect(telemetry.start.mock.calls[1]).toEqual(telemetry.start.mock.calls[0]);
      await provider.shutdown('s1');
    },
  );

  it('fails the IDE start and cleans the session up when the bridge cannot start', async () => {
    const { provider, inner } = build(false);
    await expect(provider.start({ sessionId: 's1' })).rejects.toBeInstanceOf(PortError);
    expect(inner.calls).toEqual(['start', 'shutdown']);
  });

  it('re-attaches the bridge on resume and stops it on stop and shutdown', async () => {
    const { provider, engine, inner } = build();
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    expect(engine.shutdowns).toHaveLength(1);
    await provider.resume('s1');
    expect(engine.attached).toHaveLength(2);
    await provider.shutdown('s1');
    expect(engine.shutdowns).toHaveLength(2);
    expect(inner.calls).toEqual(['start', 'stop', 'resume', 'shutdown']);
    expect(provider.runs()).toEqual([]);
  });

  it('stops watching the egress proxy when the session ends, not when the IDE only stops', async () => {
    const { provider, egressShutdowns } = build();
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    await provider.resume('s1');
    expect(egressShutdowns).toEqual([]);
    await provider.shutdown('s1');
    expect(egressShutdowns).toEqual(['s1']);
  });

  it('passes health straight through', async () => {
    const { provider } = build();
    expect(await provider.health('s1')).toBe('healthy');
  });

  it('rolls the resumed IDE back when the bridge cannot attach', async () => {
    // Only the first attach answers: the resume attach times out.
    const { provider, inner } = build(1);
    await provider.start({ sessionId: 's1' });
    await expect(provider.resume('s1')).rejects.toBeInstanceOf(PortError);
    expect(inner.calls).toEqual(['start', 'resume', 'stop']);
  });

  it('stops the bridge before cancelling the active run on IDE stop', async () => {
    const engine = fakeEngine(true);
    const inner = fakeProvider();
    let shutdownsAtKill = -1;
    let finishRun!: (outcome: { exitCode: number; oomKilled: boolean }) => void;
    const executor: ToolchainExecutorPort = {
      start: () =>
        Promise.resolve({
          finished: new Promise<{ exitCode: number; oomKilled: boolean }>((resolve) => {
            finishRun = resolve;
          }),
          kill: () => {
            shutdownsAtKill = engine.shutdowns.length;
            finishRun({ exitCode: 137, oomKilled: false });
            return Promise.resolve();
          },
        }),
    };
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor,
      stack: loadExampleStack(),
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
    });
    await provider.start({ sessionId: 's1' });
    engine.send({
      t: 'req',
      conn: 1,
      op: 'run',
      request: { alias: 'maven', kind: 'TEST', command: ['mvn', 'test'], cwd: '/workspace' },
    });
    await Promise.resolve();
    await provider.stop('s1');
    // The shutdown frame was already written when the run was killed.
    expect(shutdownsAtKill).toBe(1);
    expect(inner.calls).toEqual(['start', 'stop']);
  });
});

describe('the libraries of the stack before the editor opens', () => {
  function withPrefetch() {
    const engine = fakeEngine(true);
    const inner = fakeProvider();
    const specs: { runId: string; command: readonly string[] }[] = [];
    let finish!: () => void;
    const executor: ToolchainExecutorPort = {
      start: vi.fn<ToolchainExecutorPort['start']>(async (spec) => {
        specs.push({ runId: spec.runId, command: spec.command });
        return {
          finished: new Promise<ToolchainOutcome>((resolve) => {
            finish = () => {
              resolve({ exitCode: 0, oomKilled: false });
            };
          }),
          kill: () => Promise.resolve(),
        };
      }),
    };
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor,
      stack: loadExampleStack(),
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
      dependencyPrefetch: { timeoutMs: 1000 },
    });
    return {
      provider,
      specs,
      finish: () => {
        finish();
      },
      inner,
    };
  }

  it('resolves a new start only once the libraries are in, and shows no run of the student', async () => {
    const { provider, specs, finish } = withPrefetch();
    let started = false;
    const starting = provider.start({ sessionId: 's1' }).then((result) => {
      started = true;
      return result;
    });
    await vi.waitFor(() => {
      expect(specs).toHaveLength(1);
    });
    expect(specs[0]).toEqual({
      runId: expect.stringMatching(/^prefetch-maven-0-[0-9a-f]{6}$/) as string,
      command: expect.arrayContaining([
        'sh',
        'mvn',
        '--batch-mode',
        '--quiet',
        'dependency:go-offline',
      ]) as unknown,
    });
    expect(started).toBe(false);

    finish();
    expect(await starting).toBe(handle);
    // Not a run of the Runner: nothing in its list, so nothing in the panel or the run events.
    expect(provider.runs()).toEqual([]);
  });

  it('does not repeat it on resume: the volume of the session still has them', async () => {
    const { provider, specs, finish } = withPrefetch();
    const starting = provider.start({ sessionId: 's1' });
    await vi.waitFor(() => {
      expect(specs).toHaveLength(1);
    });
    finish();
    await starting;
    await provider.stop('s1');
    await provider.resume('s1');
    expect(specs).toHaveLength(1);
  });
});

describe('the submit push trigger and the telemetry agent', () => {
  it('refuses to trigger a submit push when the Git proxy is not wired', () => {
    const { provider } = build();

    expect(() => {
      provider.setSubmitPushTrigger('s1', 'r1');
    }).toThrow(/cannot trigger a submit push/);
  });

  it('hands the submit push trigger to the Git proxy', () => {
    const engine = fakeEngine(true);
    const inner = fakeProvider();
    const triggers: [string, string][] = [];
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor: { start: vi.fn<ToolchainExecutorPort['start']>() },
      setSubmitPushTrigger: (sessionId, requestId) => {
        triggers.push([sessionId, requestId]);
      },
      stack: loadExampleStack(),
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
    });

    provider.setSubmitPushTrigger('s1', 'r1');

    expect(triggers).toEqual([['s1', 'r1']]);
  });

  it('warns when the telemetry agent cannot durably capture a Runner event', async () => {
    const engine = fakeEngine(true);
    const inner = fakeProvider();
    const warnings: string[] = [];
    const telemetry = {
      start: vi.fn(async () => undefined),
      capture: vi.fn(async () => {
        throw new Error('the agent is gone');
      }),
      stop: vi.fn(async () => undefined),
    };
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor: {
        start: () =>
          Promise.resolve({
            finished: Promise.resolve({ exitCode: 0, oomKilled: false }),
            kill: () => Promise.resolve(),
          }),
      },
      telemetryAgent: telemetry,
      stack: loadExampleStack(),
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
      onWarning: (message) => warnings.push(message),
    });
    await provider.start({ sessionId: 's1' });

    engine.send({
      t: 'req',
      conn: 1,
      op: 'run',
      request: { alias: 'maven', kind: 'TEST', command: ['mvn', 'test'], cwd: '/workspace' },
    });
    await new Promise((resolve) => setImmediate(resolve));
    await new Promise((resolve) => setImmediate(resolve));

    expect(telemetry.capture).toHaveBeenCalled();
    expect(warnings).toContain('The telemetry agent could not durably capture a Runner event.');
  });

  it('refuses to start the IDE when its image is not pinned by digest', async () => {
    const engine = fakeEngine(true);
    (
      engine.engine as unknown as {
        inspectContainer: (id: string) => Promise<{ image: string }>;
      }
    ).inspectContainer = async () => ({ image: 'registry.example/tpi-ide:latest' });
    const inner = fakeProvider();
    const telemetry = {
      start: vi.fn(async () => undefined),
      capture: vi.fn(async () => undefined),
      stop: vi.fn(async () => undefined),
    };
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor: { start: vi.fn<ToolchainExecutorPort['start']>() },
      telemetryAgent: telemetry,
      stack: loadExampleStack(),
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
    });

    await expect(provider.start({ sessionId: 's1' })).rejects.toMatchObject({ code: 'integrity' });
    expect(telemetry.start).not.toHaveBeenCalled();
    expect(inner.calls).toEqual(['start', 'shutdown']);
  });

  it('passes the health report straight through', async () => {
    const { provider } = build();

    await expect(provider.healthReport('s1')).resolves.toEqual({ health: 'healthy' });
  });

  it('rolls the resumed IDE back even when the provider cannot stop it', async () => {
    const engine = fakeEngine(1);
    const inner = fakeProvider();
    inner.provider.stop = () => Promise.reject(new Error('the container is stuck'));
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor: { start: vi.fn<ToolchainExecutorPort['start']>() },
      stack: loadExampleStack(),
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
    });
    await provider.start({ sessionId: 's1' });

    // The resume attach times out: the bridge error is the one the caller sees.
    await expect(provider.resume('s1')).rejects.toMatchObject({ reason: 'runner-bridge' });
  });
});

describe('the stack of the session (DSK-016)', () => {
  const GRADLE = 'gradle@sha256:' + 'a'.repeat(64);
  const stackWith = (alias: string, image: string) => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias,
          image,
          workdir: '/workspace',
          kinds: ['BUILD'],
          limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 100 },
        },
      ],
    });
    if (!parsed.ok) throw new Error('the test stack is valid');
    return parsed.value;
  };

  function buildWithoutDefault() {
    const engine = fakeEngine(true);
    const inner = fakeProvider();
    const started: string[] = [];
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor: {
        start: (spec) => {
          started.push(spec.toolchain.image);
          return Promise.resolve({
            finished: Promise.resolve({ exitCode: 0, oomKilled: false }),
            kill: () => Promise.resolve(),
          });
        },
      },
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
    });
    return { provider, engine, inner, started };
  }

  const runGradle = (engine: ReturnType<typeof fakeEngine>): void => {
    engine.send({
      t: 'req',
      conn: 1,
      op: 'run',
      request: { alias: 'gradle', kind: 'BUILD', command: ['gradle', 'build'], cwd: '/workspace' },
    });
  };

  it('runs builds with the stack of the start request, not a built-in one', async () => {
    const { provider, engine, started } = buildWithoutDefault();
    await provider.start({ sessionId: 's1', stack: stackWith('gradle', GRADLE) });
    runGradle(engine);
    await new Promise((resolve) => setImmediate(resolve));
    expect(started).toEqual([GRADLE]);
  });

  it('brings the same stack back on resume', async () => {
    const { provider, engine, started } = buildWithoutDefault();
    await provider.start({ sessionId: 's1', stack: stackWith('gradle', GRADLE) });
    await provider.stop('s1');
    await provider.resume('s1');
    runGradle(engine);
    await new Promise((resolve) => setImmediate(resolve));
    expect(started).toEqual([GRADLE]);
  });

  it('refuses to start a session that has no stack at all, and cleans up', async () => {
    const { provider, inner } = buildWithoutDefault();
    await expect(provider.start({ sessionId: 's1' })).rejects.toBeInstanceOf(PortError);
    expect(inner.calls).toEqual(['start', 'shutdown']);
  });
});

describe('frontend run provider seam', () => {
  it('forwards executor-owned discovery only for the live session and generation', async () => {
    let finish!: (outcome: { exitCode: number; oomKilled: boolean }) => void;
    const finished = new Promise<{ exitCode: number; oomKilled: boolean }>((resolve) => {
      finish = resolve;
    });
    const target = {
      host: '172.18.0.3',
      port: 4201,
      internalNetwork: 'owned',
      sessionId: 's1',
      runId: 'r1',
      containerId: 'private',
    };
    const discoverFrontendListener = vi.fn(() => Promise.resolve(target));
    const { provider, engine } = build(true, {
      start: () =>
        Promise.resolve({
          finished,
          discoverFrontendListener,
          kill: () => {
            finish({ exitCode: 137, oomKilled: false });
            return Promise.resolve();
          },
        }),
    });
    await expect(provider.discoverFrontendListener('s1', 'r1', 1)).rejects.toThrow();
    await provider.start({ sessionId: 's1', stack: loadExampleStack('composed') });
    engine.send({
      t: 'req',
      conn: 1,
      op: 'run',
      request: { alias: 'node', kind: 'RUN', command: ['npm', 'start'], cwd: '/workspace' },
    });
    await new Promise((resolve) => setImmediate(resolve));
    expect(await provider.discoverFrontendListener('s1', 'r1', 1)).toEqual(target);
    await expect(provider.discoverFrontendListener('foreign', 'r1', 1)).rejects.toThrow();
    await expect(provider.discoverFrontendListener('s1', 'r1', 0)).rejects.toThrow();
    await provider.stop('s1');
    await expect(provider.discoverFrontendListener('s1', 'r1', 1)).rejects.toThrow();
    expect(discoverFrontendListener).toHaveBeenCalledOnce();
  });
  it('allows subscribing before session start and cancelling only a matching session identity', async () => {
    const { provider } = build();
    const listener = vi.fn();
    const unsubscribe = provider.subscribeFrontendRuns('s1', listener);
    expect(provider.cancelFrontendRun('foreign', 'r1', 1)).toBe(false);
    await provider.start({ sessionId: 's1' });
    unsubscribe();
    expect(listener).not.toHaveBeenCalled();
    expect(provider.cancelFrontendRun('s1', 'missing', 1)).toBe(false);
  });
});

describe('startComposition', () => {
  const DIGEST = `sha256:${'b'.repeat(64)}`;
  const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };

  function v2Stack() {
    const parsed = parseStack({
      schemaVersion: 2,
      toolchains: [
        {
          alias: 'api',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/api',
          kinds: ['RUN'],
          runnerProfile: 'maven',
          component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
          limits,
        },
      ],
      ports: [
        { name: 'api', containerPort: 8080, hostPort: 18080, protocol: 'tcp', toolchain: 'api' },
      ],
    });
    if (!parsed.ok) throw new Error('bad fixture');
    return parsed.value;
  }

  function composed(listening: () => boolean = () => true) {
    const engine = fakeEngine(true);
    const inner = fakeProvider();
    const specs: string[][] = [];
    const killed: string[][] = [];
    const executor: ToolchainExecutorPort = {
      start: async (spec) => {
        specs.push([...spec.command]);
        let end!: (outcome: { exitCode: number; oomKilled: boolean }) => void;
        const finished = new Promise<{ exitCode: number; oomKilled: boolean }>((resolve) => {
          end = resolve;
        });
        return {
          finished,
          kill: async () => {
            killed.push([...spec.command]);
            end({ exitCode: 137, oomKilled: false });
          },
        };
      },
    };
    const provider = createRunnerAwareIdeProvider({
      provider: inner.provider,
      engine: engine.engine,
      executor,
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'r1',
      generateSecret: () => 'bridge-secret',
      readiness: { check: () => Promise.resolve(listening()) },
      bridgeReadyTimeoutMs: 50,
      onRunEvent: () => undefined,
      onRunUpdate: () => undefined,
    });
    return { provider, specs, killed };
  }

  it('tears down what the current composition left up, and has nothing to stop without one', async () => {
    const { provider, killed } = composed();
    await expect(provider.stopCurrentComposition()).resolves.toEqual({ stopped: [] });
    await provider.start({ sessionId: 's1', stack: v2Stack() });
    const result = await provider.startCurrentComposition({
      commands: { api: ['mvn', 'spring-boot:run'] },
    });
    expect(result.ok && result.value.status).toBe('ready');
    await expect(provider.stopCurrentComposition()).resolves.toEqual({ stopped: ['api'] });
    expect(killed).toEqual([['mvn', 'spring-boot:run']]);
    expect(provider.runs().every((run) => run.status === 'finished')).toBe(true);
    await provider.shutdown('s1');
  });

  it('starts from the persisted RUN command when the caller supplies none', async () => {
    const { provider, specs } = composed();
    const stack = v2Stack();
    const withTask = {
      ...stack,
      toolchains: stack.toolchains.map((toolchain) => ({
        ...toolchain,
        tasks: [{ kind: 'RUN' as const, command: ['mvn', '-q', 'spring-boot:run'] }],
      })),
    };
    await provider.start({ sessionId: 's1', stack: withTask });
    const result = await provider.startCurrentComposition({});
    expect(result.ok && result.value.status).toBe('ready');
    expect(specs).toEqual([['mvn', '-q', 'spring-boot:run']]);
    await provider.shutdown('s1');
  });

  it('aborts a composition still waiting for readiness when the IDE stops', async () => {
    const { provider, specs, killed } = composed(() => false);
    await provider.start({ sessionId: 's1', stack: v2Stack() });
    const pending = provider.startCurrentComposition({
      commands: { api: ['mvn', 'spring-boot:run'] },
    });
    await vi.waitFor(() => {
      expect(specs).toHaveLength(1);
    });
    await provider.stop('s1');
    const result = await pending;
    expect(result.ok && result.value.status).toBe('cancelled');
    expect(killed).toEqual([['mvn', 'spring-boot:run']]);
    expect(specs).toHaveLength(1);
    await provider.shutdown('s1');
  });

  it('is refused for a session that has no Runner yet', async () => {
    const { provider, specs } = composed();
    await expect(provider.startComposition('s1', { commands: {} })).rejects.toMatchObject({
      code: 'denied',
    });
    expect(specs).toEqual([]);
  });

  it('starts the components of the session stack through the session Runner', async () => {
    const { provider, specs } = composed();
    await provider.start({ sessionId: 's1', stack: v2Stack() });
    const result = await provider.startComposition('s1', {
      commands: { api: ['mvn', 'spring-boot:run'] },
    });
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.value.status).toBe('ready');
      expect(result.value.components[0]).toMatchObject({ alias: 'api', outcome: 'ready' });
    }
    expect(specs).toEqual([['mvn', 'spring-boot:run']]);
    await provider.shutdown('s1');
  });

  it('refuses a command the stack does not allow before starting anything', async () => {
    const { provider, specs } = composed();
    await provider.start({ sessionId: 's1', stack: v2Stack() });
    const result = await provider.startComposition('s1', { commands: { api: [] } });
    expect(result.ok).toBe(false);
    expect(specs).toEqual([]);
    await provider.shutdown('s1');
  });

  it('starts the current session composition, and says so when there is no session', async () => {
    const { provider, specs } = composed();
    const none = await provider.startCurrentComposition({ commands: {} });
    expect(none).toMatchObject({ ok: false, error: { code: 'no-session' } });
    await provider.start({ sessionId: 's1', stack: v2Stack() });
    const result = await provider.startCurrentComposition({
      commands: { api: ['mvn', 'spring-boot:run'] },
    });
    expect(result.ok && result.value.status).toBe('ready');
    expect(specs).toEqual([['mvn', 'spring-boot:run']]);
    await provider.shutdown('s1');
  });
});
