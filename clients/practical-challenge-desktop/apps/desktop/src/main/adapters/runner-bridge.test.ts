import { describe, expect, it, vi } from 'vitest';
import { parseStack, type Stack } from '@tpi/contracts';
import {
  AssistantError,
  PortError,
  createRunnerService,
  type AiAssistantPort,
  type AssistantStreamEvent,
  type ContainerInfo,
  type AttachRequest,
  type RunHandle,
  type RunListener,
  type RunnerService,
  type RunResult,
} from '@tpi/core';
import { loadExampleStack } from '../example-stack';
import { defaultCommand, inferKind } from '../../../../../images/ide/runner/tpi-run-args.mjs';
import { createRunnerBridge, BRIDGE_COMMAND, BRIDGE_USER } from './runner-bridge';
import { signBridgeFrame, type BridgeFrame, type HostFrame } from './runner-protocol';
import { createTutorController, type TutorBridgeHandler } from '../tutor-controller';
import {
  createAiAssistantController,
  type AssistantBridgeHandler,
} from '../ai-assistant-controller';
import {
  AssistantChatsError,
  type AssistantChatsBridgeHandler,
} from '../assistant-chats-controller';
import { RobotSkinsError, type RobotSkinsBridgeHandler } from '../robot-skins-controller';
import { createFakeAiTutor } from '../../../../../packages/core/src/testing/fake-ai-tutor';

/** The bridge process as the engine adapter would hand it out, remote-controlled by the test. */
function fakeBridgeProcess() {
  const writes: HostFrame[] = [];
  const state = { ended: false, stopped: false };
  let request!: AttachRequest;
  let finish!: (value: { exitCode: number | null }) => void;
  const done = new Promise<{ exitCode: number | null }>((resolve) => {
    finish = resolve;
  });
  const engine = {
    inspectContainer: vi.fn(() =>
      Promise.resolve<ContainerInfo>({
        id: 'tpi-ide-s1',
        name: 'tpi-ide-s1',
        image: 'ide',
        state: 'running',
        labels: {},
      }),
    ),
    attachProcess: vi.fn((req: AttachRequest) => {
      request = req;
      return Promise.resolve({
        write: (text: string) => {
          for (const line of text.split('\n').filter((l) => l !== '')) {
            writes.push(JSON.parse(line) as HostFrame);
          }
        },
        endInput: () => {
          state.ended = true;
        },
        stop: () => {
          state.stopped = true;
          finish({ exitCode: null });
        },
        done,
      });
    }),
  };
  let n = 0;
  const secret = (): string => {
    const hello = writes.find((w) => w.t === 'hello');
    if (hello?.t !== 'hello') throw new Error('no hello yet');
    return hello.secret;
  };
  return {
    engine,
    writes,
    state,
    request: () => request,
    /** Emits a correctly signed frame, like the real bridge. */
    emit(frame: BridgeFrame) {
      request.onStdout(`${JSON.stringify(signBridgeFrame(secret(), n, frame))}\n`);
      n += 1;
    },
    /** Emits raw text as the bridge's stdout. */
    raw: (text: string) => {
      request.onStdout(text);
    },
    signedWith: (key: string, frame: BridgeFrame, seq: number) =>
      `${JSON.stringify(signBridgeFrame(key, seq, frame))}\n`,
    /** Resolves once the host has sent `hello` (the bridge is attached and being greeted). */
    whenHello: () =>
      vi.waitFor(() => {
        expect(writes.some((w) => w.t === 'hello')).toBe(true);
      }),
    exit: (code: number | null) => {
      finish({ exitCode: code });
    },
    stderr: (text: string) => {
      request.onStderr(text);
    },
    sent: (conn: number) =>
      writes
        .filter((w) => w.t === 'to' && w.conn === conn)
        .map((w) => (w.t === 'to' ? w.frame : w)),
    closed: (conn: number) => writes.some((w) => w.t === 'close' && w.conn === conn),
  };
}

function fakeRun(runId = 'run-1') {
  const listeners = new Set<RunListener>();
  const unsubscribed = vi.fn();
  const cancel = vi.fn();
  const run: RunHandle = {
    runId,
    alias: 'maven',
    kind: 'TEST',
    finished: new Promise<RunResult>(() => undefined),
    subscribe: (listener) => {
      listeners.add(listener);
      return () => {
        unsubscribed();
        listeners.delete(listener);
      };
    },
    cancel,
  };
  return {
    run,
    cancel,
    unsubscribed,
    print: (text: string) => {
      for (const l of listeners) l.onOutput({ stream: 'stdout', text });
    },
    finish: (result: RunResult) => {
      for (const l of listeners) l.onFinish(result);
    },
  };
}

function fakeRunner(run?: ReturnType<typeof fakeRun>) {
  const submit = vi.fn<RunnerService['submit']>(() =>
    run === undefined
      ? { ok: false, error: { code: 'unknown-alias', message: 'Toolchain "x" is not declared.' } }
      : { ok: true, value: run.run },
  );
  const get = vi.fn<RunnerService['get']>((runId) =>
    runId === run?.run.runId ? run.run : undefined,
  );
  const service = { submit, get } as unknown as RunnerService;
  return { service, submit, get };
}

async function started(
  options: {
    run?: ReturnType<typeof fakeRun>;
    onWarning?: (m: string) => void;
    tutor?: TutorBridgeHandler;
    assistant?: AssistantBridgeHandler;
    chats?: AssistantChatsBridgeHandler;
    robotSkins?: RobotSkinsBridgeHandler;
  } = {},
) {
  const process_ = fakeBridgeProcess();
  const fake = fakeRunner(options.run);
  const bridge = createRunnerBridge({
    engine: process_.engine,
    runner: fake.service,
    generateSecret: () => 'the-session-secret',
    ...(options.tutor === undefined ? {} : { tutor: options.tutor }),
    ...(options.assistant === undefined ? {} : { assistant: options.assistant }),
    ...(options.chats === undefined ? {} : { chats: options.chats }),
    ...(options.robotSkins === undefined ? {} : { robotSkins: options.robotSkins }),
    ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
  });
  const starting = bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' });
  await process_.whenHello();
  process_.emit({ t: 'ready' });
  await starting;
  return { process_, runner: fake, bridge };
}

/** A v2 composition with one dotnet component, as the backend emits for an ASP.NET challenge. */
function v2DotnetStack(): Stack {
  const parsed = parseStack({
    schemaVersion: 2,
    toolchains: [
      {
        alias: 'api',
        image: `dotnet@sha256:${'c'.repeat(64)}`,
        workdir: '/workspace/components/api',
        kinds: ['BUILD', 'RUN', 'TEST'],
        runnerProfile: 'dotnet',
        component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 30, pids: 64 },
      },
    ],
    ports: [
      { name: 'api', containerPort: 8080, hostPort: 8080, protocol: 'tcp', toolchain: 'api' },
    ],
    network: { egress: 'ALLOWLIST', hosts: [] },
  });
  if (!parsed.ok) throw new Error('bad v2 stack fixture');
  return parsed.value;
}

/** A v2 composition with two node frontends in sibling folders: the shim alias needs the cwd. */
function twoFrontendsStack(): Stack {
  const frontend = (alias: string, workdir: string) => ({
    alias,
    image: `node@sha256:${'d'.repeat(64)}`,
    workdir,
    kinds: ['BUILD', 'RUN', 'TEST'],
    runnerProfile: 'node',
    component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
    limits: { cpus: 1, memoryMb: 512, timeoutSec: 30, pids: 64 },
  });
  const parsed = parseStack({
    schemaVersion: 2,
    toolchains: [
      frontend('web', '/workspace/frontend'),
      frontend('angular-frontend', '/workspace/web'),
    ],
    ports: [
      { name: 'web', containerPort: 4200, hostPort: 4200, protocol: 'tcp', toolchain: 'web' },
      {
        name: 'angular',
        containerPort: 4300,
        hostPort: 4300,
        protocol: 'tcp',
        toolchain: 'angular-frontend',
      },
    ],
    network: { egress: 'ALLOWLIST', hosts: [] },
  });
  if (!parsed.ok) throw new Error('bad two frontends stack fixture');
  return parsed.value;
}

describe('createRunnerBridge', () => {
  it('given a Java-only stack, an npm request returns unknown-alias and never executes (HU23-C)', async () => {
    const process_ = fakeBridgeProcess();
    const start = vi.fn();
    const onRunEvent = vi.fn();
    const runner = createRunnerService({
      sessionId: 's1',
      stack: loadExampleStack('maven'),
      workspaceRoot: '/workspace',
      executor: { start },
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'must-not-run',
      onRunEvent,
    });
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner,
      generateSecret: () => 'the-session-secret',
    });
    const starting = bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' });
    await process_.whenHello();
    process_.emit({ t: 'ready' });
    await starting;
    try {
      const command = defaultCommand('node', ['install']);
      if (command === undefined) throw new Error('npm command missing');
      process_.emit({
        t: 'req',
        conn: 7,
        op: 'run',
        request: { alias: 'node', command, kind: inferKind('node', command), cwd: '/workspace' },
      });
      expect(process_.sent(7)).toEqual([
        { t: 'error', code: 'unknown-alias', message: expect.stringContaining('node') as unknown },
      ]);
      expect(process_.closed(7)).toBe(true);
      expect(start).not.toHaveBeenCalled();
      expect(onRunEvent).not.toHaveBeenCalled();
      expect(runner.list()).toEqual([]);
    } finally {
      await bridge.stop();
    }
  });

  it('given a v2 stack with one dotnet component, a dotnet request runs in the component (v2 shim)', async () => {
    const process_ = fakeBridgeProcess();
    const start = vi.fn(() => new Promise<never>(() => undefined));
    const onRunEvent = vi.fn();
    const runner = createRunnerService({
      sessionId: 's1',
      stack: v2DotnetStack(),
      workspaceRoot: '/workspace',
      executor: { start },
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'run-v2',
      onRunEvent,
    });
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner,
      generateSecret: () => 'the-session-secret',
    });
    const starting = bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' });
    await process_.whenHello();
    process_.emit({ t: 'ready' });
    await starting;
    try {
      process_.emit({
        t: 'req',
        conn: 7,
        op: 'run',
        request: {
          alias: 'dotnet',
          kind: 'BUILD',
          command: ['dotnet', 'build'],
          cwd: '/workspace',
        },
      });
      expect(process_.sent(7)).toMatchObject([
        { t: 'accepted', runId: 'run-v2', alias: 'api', kind: 'BUILD' },
      ]);
      await vi.waitFor(() => {
        expect(start).toHaveBeenCalled();
      });
      expect(start).toHaveBeenCalledWith(
        expect.objectContaining({
          runId: 'run-v2',
          command: ['dotnet', 'build'],
          workdir: '/workspace/components/api',
          toolchain: expect.objectContaining({ alias: 'api' }) as unknown,
        }),
        expect.anything(),
        expect.anything(),
      );
      expect(onRunEvent).toHaveBeenCalledWith(
        expect.objectContaining({
          payload: expect.objectContaining({ toolchainAlias: 'api' }) as unknown,
        }),
      );
      expect(runner.list()).toMatchObject([{ alias: 'api', kind: 'BUILD' }]);
    } finally {
      await bridge.stop();
    }
  });

  it('given two frontends, an npm request from the folder of one runs in that component (shim by cwd)', async () => {
    const process_ = fakeBridgeProcess();
    const start = vi.fn(() => new Promise<never>(() => undefined));
    const runner = createRunnerService({
      sessionId: 's1',
      stack: twoFrontendsStack(),
      workspaceRoot: '/workspace',
      executor: { start },
      clock: { monotonicMs: () => 0 },
      schedule: () => () => undefined,
      newRunId: () => 'run-web',
      onRunEvent: vi.fn(),
    });
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner,
      generateSecret: () => 'the-session-secret',
    });
    const starting = bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' });
    await process_.whenHello();
    process_.emit({ t: 'ready' });
    await starting;
    try {
      process_.emit({
        t: 'req',
        conn: 7,
        op: 'run',
        request: { alias: 'node', kind: 'BUILD', command: ['npm', 'ci'], cwd: '/workspace/web' },
      });
      expect(process_.sent(7)).toMatchObject([
        { t: 'accepted', runId: 'run-web', alias: 'angular-frontend', kind: 'BUILD' },
      ]);
      await vi.waitFor(() => {
        expect(start).toHaveBeenCalled();
      });
      expect(start).toHaveBeenCalledWith(
        expect.objectContaining({
          command: ['npm', 'ci'],
          workdir: '/workspace/web',
          toolchain: expect.objectContaining({ alias: 'angular-frontend' }) as unknown,
        }),
        expect.anything(),
        expect.anything(),
      );
    } finally {
      await bridge.stop();
    }
  });

  it.each([
    ['conflict', 'exited', 'ide-exited'],
    ['conflict', 'dead', 'ide-exited'],
    ['unknown', 'running', 'runner-bridge'],
  ] as const)(
    'classifies attachment rejection %s with IDE %s as %s',
    async (code, state, reason) => {
      const process_ = fakeBridgeProcess();
      process_.engine.attachProcess.mockRejectedValue(new PortError(code, 'raw secret'));
      process_.engine.inspectContainer.mockResolvedValue({
        id: 'tpi-ide-s1',
        name: 'tpi-ide-s1',
        image: 'ide',
        state,
        labels: {},
      });
      const bridge = createRunnerBridge({
        engine: process_.engine,
        runner: fakeRunner().service,
        generateSecret: () => 's',
      });
      await expect(
        bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' }),
      ).rejects.toMatchObject({ reason });
      expect(bridge.running).toBe(false);
    },
  );

  it.each(['unavailable', 'timeout'] as const)(
    'preserves a daemon %s attachment error',
    async (code) => {
      const process_ = fakeBridgeProcess();
      const error = new PortError(code, 'daemon');
      process_.engine.attachProcess.mockRejectedValue(error);
      const bridge = createRunnerBridge({
        engine: process_.engine,
        runner: fakeRunner().service,
        generateSecret: () => 's',
      });
      await expect(bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' })).rejects.toBe(
        error,
      );
      expect(process_.engine.inspectContainer).not.toHaveBeenCalled();
    },
  );

  it.each([
    ['not-found', 'ide-exited'],
    ['denied', 'runner-bridge'],
  ] as const)('handles failed container inspection %s as %s', async (code, reason) => {
    const process_ = fakeBridgeProcess();
    process_.engine.attachProcess.mockRejectedValue(new PortError('conflict', 'attach'));
    process_.engine.inspectContainer.mockRejectedValue(new PortError(code, 'inspect'));
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner: fakeRunner().service,
      generateSecret: () => 's',
    });
    await expect(
      bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' }),
    ).rejects.toMatchObject({ reason });
  });

  it('preserves a daemon failure discovered while checking the attachment race', async () => {
    const process_ = fakeBridgeProcess();
    process_.engine.attachProcess.mockRejectedValue(new PortError('conflict', 'attach'));
    const error = new PortError('unavailable', 'daemon');
    process_.engine.inspectContainer.mockRejectedValue(error);
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner: fakeRunner().service,
      generateSecret: () => 's',
    });
    await expect(bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' })).rejects.toBe(error);
  });

  it('routes signed tutor messages with the host session and never submits them to the Runner', async () => {
    const tutor = createTutorController({ api: createFakeAiTutor(), newRequestId: () => 'r1' });
    tutor.setSession('s1', 'SOCRATIC_TUTOR');
    const { process_, runner } = await started({ tutor });
    process_.emit({
      t: 'req',
      conn: 20,
      op: 'tutor',
      request: { action: 'send', message: 'Help me think' },
    });
    await vi.waitFor(() => {
      expect(process_.closed(20)).toBe(true);
    });
    expect(process_.sent(20)).toMatchObject([
      { t: 'tutor-state', state: { sessionId: 's1', status: 'completed' } },
    ]);
    expect(runner.submit).not.toHaveBeenCalled();
  });

  it('fails closed when the tutor is absent and hides internal adapter errors', async () => {
    const absent = await started();
    absent.process_.emit({ t: 'req', conn: 20, op: 'tutor', request: { action: 'state' } });
    expect(absent.process_.sent(20)).toMatchObject([{ t: 'error', code: 'tutor-unavailable' }]);
    const present = await started({
      tutor: { handle: () => Promise.reject(new Error('private-token')) },
    });
    present.process_.emit({ t: 'req', conn: 21, op: 'tutor', request: { action: 'state' } });
    await vi.waitFor(() => {
      expect(present.process_.closed(21)).toBe(true);
    });
    expect(JSON.stringify(present.process_.sent(21))).not.toContain('private-token');
    expect(present.runner.submit).not.toHaveBeenCalled();
  });

  it('maps TutorError disabled to tutor-disabled frame when tutor is disabled', async () => {
    const disabledTutor = createTutorController({
      api: createFakeAiTutor(),
      newRequestId: () => 'r1',
    });
    disabledTutor.setSession('s1', 'NONE');
    const { process_ } = await started({ tutor: disabledTutor });
    process_.emit({
      t: 'req',
      conn: 22,
      op: 'tutor',
      request: { action: 'send', message: 'Hello' },
    });
    await vi.waitFor(() => {
      expect(process_.closed(22)).toBe(true);
    });
    expect(process_.sent(22)).toMatchObject([
      { t: 'error', code: 'tutor-disabled', message: 'Este desafío no tiene tutor habilitado.' },
    ]);
  });

  it('drops a late tutor result after the IDE connection vanishes', async () => {
    let reject!: (error: Error) => void;
    const { process_ } = await started({
      tutor: {
        handle: () =>
          new Promise((_resolve, fail) => {
            reject = fail;
          }),
      },
    });
    process_.emit({ t: 'req', conn: 20, op: 'tutor', request: { action: 'state' } });
    process_.emit({ t: 'gone', conn: 20 });
    reject(new Error('late'));
    await Promise.resolve();
    expect(process_.sent(20)).toEqual([]);
  });

  it('attaches the bridge as tpiagent in the session container and hands over the secret on stdin', async () => {
    const { process_, bridge } = await started();
    expect(bridge.running).toBe(true);
    expect(process_.request()).toMatchObject({
      containerId: 'tpi-ide-s1',
      sessionId: 's1',
      user: BRIDGE_USER,
      command: BRIDGE_COMMAND,
    });
    // The secret never appears in the command line or environment of the exec.
    expect(JSON.stringify(process_.request().command)).not.toContain('the-session-secret');
    expect(process_.writes[0]).toEqual({ t: 'hello', v: 1, secret: 'the-session-secret' });
  });

  it('dispatches a run request untouched, then streams output and the result back', async () => {
    const run = fakeRun();
    const { process_, runner } = await started({ run });
    const request = {
      alias: 'maven',
      kind: 'TEST',
      command: ['mvn', 'test'],
      cwd: '/workspace',
      privileged: true,
    };
    process_.emit({ t: 'req', conn: 7, op: 'run', request });

    // Validation belongs to the Runner: the bridge host passes the raw request through.
    expect(runner.submit).toHaveBeenCalledWith(request);
    run.print('hello\n');
    run.finish({ runId: 'run-1', exitCode: 0, terminatedBy: 'EXIT', durationMs: 42 });

    expect(process_.sent(7)).toEqual([
      { t: 'accepted', runId: 'run-1', alias: 'maven', kind: 'TEST' },
      { t: 'out', stream: 'stdout', data: 'hello\n' },
      { t: 'done', runId: 'run-1', exitCode: 0, terminatedBy: 'EXIT', durationMs: 42 },
    ]);
    expect(process_.closed(7)).toBe(true);
  });

  it('answers a rejected request with an error frame and starts nothing', async () => {
    const { process_ } = await started();
    process_.emit({ t: 'req', conn: 1, op: 'run', request: { alias: 'nope' } });
    expect(process_.sent(1)).toEqual([
      { t: 'error', code: 'unknown-alias', message: 'Toolchain "x" is not declared.' },
    ]);
    expect(process_.closed(1)).toBe(true);
  });

  it('cancels the run of a connection on request, and when the client that started it vanishes', async () => {
    const run = fakeRun();
    const { process_ } = await started({ run });
    process_.emit({ t: 'req', conn: 1, op: 'run', request: {} });
    process_.emit({ t: 'cancel', conn: 1 });
    expect(run.cancel).toHaveBeenCalledTimes(1);

    // Its terminal was closed: the run goes with it (a server would otherwise live on unseen).
    process_.emit({ t: 'req', conn: 2, op: 'run', request: {} });
    process_.emit({ t: 'gone', conn: 2 });
    expect(run.cancel).toHaveBeenCalledTimes(2);
    expect(run.unsubscribed).toHaveBeenCalledTimes(1);
  });

  it('leaves the run going when a client that only attached to it vanishes', async () => {
    const run = fakeRun();
    const { process_ } = await started({ run });
    process_.emit({ t: 'req', conn: 3, op: 'attach', runId: 'run-1' });
    process_.emit({ t: 'gone', conn: 3 });
    expect(run.cancel).not.toHaveBeenCalled();
  });

  it('cancels nothing when the client goes after its run finished', async () => {
    const run = fakeRun();
    const { process_ } = await started({ run });
    process_.emit({ t: 'req', conn: 4, op: 'run', request: {} });
    run.finish({ runId: 'run-1', exitCode: 0, terminatedBy: 'EXIT', durationMs: 5 });
    process_.emit({ t: 'gone', conn: 4 });
    expect(run.cancel).not.toHaveBeenCalled();
  });

  it('lets a client attach to a run by id and reports unknown ids', async () => {
    const run = fakeRun();
    const { process_, runner } = await started({ run });
    process_.emit({ t: 'req', conn: 3, op: 'attach', runId: 'run-1' });
    expect(runner.get).toHaveBeenCalledWith('run-1');
    expect(process_.sent(3)[0]).toMatchObject({ t: 'accepted', runId: 'run-1' });

    process_.emit({ t: 'req', conn: 4, op: 'attach', runId: 'ghost' });
    expect(process_.sent(4)).toEqual([
      { t: 'error', code: 'unknown-run', message: 'No such run.' },
    ]);
    process_.emit({ t: 'req', conn: 5, op: 'attach', runId: 42 });
    expect(process_.sent(5)[0]).toMatchObject({ t: 'error', code: 'unknown-run' });
  });

  it('ignores frames without a valid signature, with another secret, or replayed (RUN-001)', async () => {
    const warnings: string[] = [];
    const run = fakeRun();
    const { process_, runner } = await started({ run, onWarning: (m) => warnings.push(m) });
    const req: BridgeFrame = { t: 'req', conn: 9, op: 'run', request: {} };

    // Signed with a secret of another session.
    process_.raw(process_.signedWith('secret-of-a-previous-session', req, 1));
    // Unsigned, garbage and a forged MAC.
    process_.raw(`${JSON.stringify(req)}\n`);
    process_.raw('not json\n');
    process_.raw(`${JSON.stringify({ ...req, n: 1, mac: 'f'.repeat(64) })}\n`);
    expect(runner.submit).not.toHaveBeenCalled();
    expect(warnings.length).toBe(4);

    // A genuine frame works once; sending the same bytes again is a replay.
    const genuine = process_.signedWith('the-session-secret', req, 1);
    process_.raw(genuine);
    expect(runner.submit).toHaveBeenCalledTimes(1);
    process_.raw(genuine);
    expect(runner.submit).toHaveBeenCalledTimes(1);
  });

  it('discards an oversized frame instead of buffering it', async () => {
    const warnings: string[] = [];
    const { process_ } = await started({ onWarning: (m) => warnings.push(m) });
    process_.raw('x'.repeat(600 * 1024));
    process_.raw('\n');
    expect(warnings.some((w) => w.includes('oversized'))).toBe(true);
  });

  it('fails to start, with the cause, when the bridge dies early', async () => {
    const process_ = fakeBridgeProcess();
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner: fakeRunner().service,
      generateSecret: () => 's',
    });
    const starting = bridge.start({ sessionId: 's1', containerId: 'tpi-ide-s1' });
    await process_.whenHello();
    process_.stderr('node: not found');
    process_.exit(127);
    await expect(starting).rejects.toMatchObject({
      code: 'unavailable',
      reason: 'runner-bridge',
      message: expect.stringContaining('node: not found') as unknown,
    });
    expect(bridge.running).toBe(false);
  });

  it('fails to start when the bridge never answers', async () => {
    const process_ = fakeBridgeProcess();
    const bridge = createRunnerBridge({
      engine: process_.engine,
      runner: fakeRunner().service,
      generateSecret: () => 's',
      readyTimeoutMs: 20,
    });
    await expect(bridge.start({ sessionId: 's1', containerId: 'c' })).rejects.toMatchObject({
      code: 'timeout',
      reason: 'runner-bridge',
    });
    expect(process_.state.stopped).toBe(true);
  });

  it('shuts the bridge down on stop and forgets its connections', async () => {
    const run = fakeRun();
    const { process_, bridge } = await started({ run });
    process_.emit({ t: 'req', conn: 1, op: 'run', request: {} });
    const stopping = bridge.stop();
    process_.exit(0);
    await stopping;
    expect(process_.writes.at(-1)).toEqual({ t: 'shutdown' });
    expect(process_.state.ended).toBe(true);
    expect(bridge.running).toBe(false);
    expect(run.unsubscribed).toHaveBeenCalledTimes(1);
    expect(run.cancel).not.toHaveBeenCalled();
  });

  it('restarts cleanly: a second start stops the first bridge', async () => {
    const first = fakeBridgeProcess();
    const second = fakeBridgeProcess();
    const engines = [first.engine, second.engine];
    const bridge = createRunnerBridge({
      engine: {
        inspectContainer: first.engine.inspectContainer,
        attachProcess: (req) => (engines.shift() ?? second.engine).attachProcess(req),
      },
      runner: fakeRunner().service,
      generateSecret: () => 's',
    });
    const one = bridge.start({ sessionId: 's1', containerId: 'a' });
    await first.whenHello();
    first.emit({ t: 'ready' });
    await one;
    const two = bridge.start({ sessionId: 's1', containerId: 'b' });
    await vi.waitFor(() => {
      expect(first.writes.at(-1)).toEqual({ t: 'shutdown' });
    });
    first.exit(0);
    await vi.waitFor(() => {
      expect(second.engine.attachProcess).toHaveBeenCalled();
    });
    await second.whenHello();
    second.emit({ t: 'ready' });
    await two;
    expect(first.writes.at(-1)).toEqual({ t: 'shutdown' });
    expect(bridge.running).toBe(true);
  });

  it('detects a sequence gap and stops the desynced bridge (it cannot be recovered in place)', async () => {
    const warnings: string[] = [];
    const { process_ } = await started({ onWarning: (m) => warnings.push(m) });
    const req: BridgeFrame = { t: 'req', conn: 9, op: 'run', request: {} };
    // Valid MAC but a sequence the host is not expecting: the channel is desynced.
    process_.raw(process_.signedWith('the-session-secret', req, 5));
    expect(warnings.some((w) => w.includes('sequence jumped'))).toBe(true);
    expect(process_.state.stopped).toBe(true);
  });

  it('re-attaches once after an unexpected bridge death and warns', async () => {
    const warnings: string[] = [];
    const processes: ReturnType<typeof fakeBridgeProcess>[] = [];
    const engine = {
      inspectContainer: fakeBridgeProcess().engine.inspectContainer,
      attachProcess: (req: AttachRequest) => {
        const process_ = fakeBridgeProcess();
        processes.push(process_);
        return process_.engine.attachProcess(req);
      },
    };
    const bridge = createRunnerBridge({
      engine,
      runner: fakeRunner().service,
      generateSecret: () => 's',
      reattachDelayMs: 0,
      onWarning: (m) => warnings.push(m),
    });
    const starting = bridge.start({ sessionId: 's1', containerId: 'a' });
    await vi.waitFor(() => {
      expect(processes).toHaveLength(1);
    });
    await processes[0]?.whenHello();
    processes[0]?.emit({ t: 'ready' });
    await starting;

    processes[0]?.exit(1);
    await vi.waitFor(() => {
      expect(processes).toHaveLength(2);
    });
    await processes[1]?.whenHello();
    processes[1]?.emit({ t: 'ready' });
    await vi.waitFor(() => {
      expect(bridge.running).toBe(true);
    });
    expect(warnings.some((w) => w.includes('stopped unexpectedly'))).toBe(true);
    expect(warnings.some((w) => w.includes('re-attached'))).toBe(true);
  });
});

/* eslint-disable @typescript-eslint/unbound-method -- asserting on vi.fn() mocks */
describe('AI assistant frames (ai, ai-response, ai-delta, ai-end)', () => {
  const stepBody = (stream: boolean) => ({
    step_id: 'step-1',
    turn_id: 'turn-1',
    body: { model: 'x', stream, messages: [{ role: 'user', content: 'How do I sum a map?' }] },
  });
  const completion = {
    id: 'step_7c9e',
    object: 'chat.completion' as const,
    created: 1,
    model: 'tpi-assistant',
    choices: [
      {
        index: 0,
        message: { role: 'assistant' as const, content: 'Use entrySet().' },
        finish_reason: 'stop',
      },
    ],
  };
  function assistantWith(policy: string, api: Partial<AiAssistantPort> = {}) {
    const fullApi: AiAssistantPort = {
      complete: vi.fn(() => Promise.resolve(completion)),
      stream: vi.fn(() => Promise.resolve()),
      cancel: vi.fn(() => Promise.resolve()),
      ...api,
    };
    const assistant = createAiAssistantController({ api: fullApi });
    assistant.setSession('s1', policy);
    return { assistant, api: fullApi };
  }

  it('answers a signed ai request with one ai-response frame and closes the connection', async () => {
    const { assistant, api } = assistantWith('ASSISTED');
    const { process_, runner } = await started({ assistant });
    process_.emit({ t: 'req', conn: 30, op: 'ai', request: stepBody(false) });
    await vi.waitFor(() => {
      expect(process_.closed(30)).toBe(true);
    });
    expect(process_.sent(30)).toEqual([{ t: 'ai-response', response: completion }]);
    expect(api.complete).toHaveBeenCalledWith(
      expect.objectContaining({ sessionId: 's1', stepId: 'step-1' }),
      expect.any(AbortSignal),
    );
    // A step that answered is not cancelled on the platform when its connection is dropped.
    expect(api.cancel).not.toHaveBeenCalled();
    expect(runner.submit).not.toHaveBeenCalled();
  });

  it('refuses NONE and SOCRATIC_TUTOR without any network call', async () => {
    for (const policy of ['NONE', 'SOCRATIC_TUTOR', 'MYSTERY']) {
      const { assistant, api } = assistantWith(policy);
      const { process_ } = await started({ assistant });
      process_.emit({ t: 'req', conn: 31, op: 'ai', request: stepBody(false) });
      await vi.waitFor(() => {
        expect(process_.closed(31)).toBe(true);
      });
      expect(process_.sent(31)).toMatchObject([
        { t: 'error', code: 'ai-policy-denied', status: 403 },
      ]);
      expect(api.complete).not.toHaveBeenCalled();
    }
  });

  it('rejects extra keys such as a session id or a token, and never forwards them', async () => {
    const { assistant, api } = assistantWith('AGENT');
    const { process_ } = await started({ assistant });
    process_.emit({
      t: 'req',
      conn: 32,
      op: 'ai',
      request: { ...stepBody(false), session_id: 'other', authorization: 'Bearer x' },
    });
    await vi.waitFor(() => {
      expect(process_.closed(32)).toBe(true);
    });
    expect(process_.sent(32)).toMatchObject([{ t: 'error', code: 'ai-invalid-request' }]);
    expect(api.complete).not.toHaveBeenCalled();
  });

  it('fails closed when the host has no assistant', async () => {
    const { process_ } = await started();
    process_.emit({ t: 'req', conn: 33, op: 'ai', request: stepBody(false) });
    await vi.waitFor(() => {
      expect(process_.closed(33)).toBe(true);
    });
    expect(process_.sent(33)).toMatchObject([{ t: 'error', code: 'ai-unavailable' }]);
  });

  it('never acts on an ai frame that is not signed with the session secret', async () => {
    const warnings: string[] = [];
    const { assistant, api } = assistantWith('AGENT');
    const { process_ } = await started({ assistant, onWarning: (m) => warnings.push(m) });
    process_.raw(
      process_.signedWith('wrong', { t: 'req', conn: 34, op: 'ai', request: stepBody(false) }, 0),
    );
    expect(api.complete).not.toHaveBeenCalled();
    expect(warnings.some((w) => w.includes('failed authentication'))).toBe(true);
  });

  it('turns an answer that does not fit one frame into ai-too-large', async () => {
    const big = {
      ...completion,
      choices: [
        {
          index: 0,
          message: { role: 'assistant' as const, content: 'x'.repeat(600_000) },
          finish_reason: 'stop',
        },
      ],
    };
    const { assistant } = assistantWith('ASSISTED', { complete: () => Promise.resolve(big) });
    const { process_ } = await started({ assistant });
    process_.emit({ t: 'req', conn: 35, op: 'ai', request: stepBody(false) });
    await vi.waitFor(() => {
      expect(process_.closed(35)).toBe(true);
    });
    expect(process_.sent(35)).toMatchObject([{ t: 'error', code: 'ai-too-large', status: 413 }]);
  });

  it('relays the streamed events in order and ends with ai-end', async () => {
    const events: AssistantStreamEvent[] = [
      { type: 'text_delta', stepId: 'a', text: 'You can ' },
      {
        type: 'tool_call',
        stepId: 'a',
        toolCall: { id: 'c1', name: 'read_file', arguments: '{}' },
        allowed: true,
      },
      { type: 'usage', stepId: 'a', promptTokens: 1, completionTokens: 2 },
      { type: 'end', stepId: 'a', finishReason: 'tool_calls' },
    ];
    const { assistant } = assistantWith('AGENT', {
      stream: (_request, onEvent) => {
        events.forEach(onEvent);
        return Promise.resolve();
      },
    });
    const { process_ } = await started({ assistant });
    process_.emit({ t: 'req', conn: 36, op: 'ai', request: stepBody(true) });
    await vi.waitFor(() => {
      expect(process_.closed(36)).toBe(true);
    });
    expect(process_.sent(36)).toEqual([
      ...events.map((event) => ({ t: 'ai-delta', event })),
      { t: 'ai-end' },
    ]);
  });

  it('cuts a long text delta into frames below the frame limit', async () => {
    const { assistant } = assistantWith('AGENT', {
      stream: (_request, onEvent) => {
        onEvent({ type: 'text_delta', stepId: 'a', text: 'y'.repeat(20_000) });
        return Promise.resolve();
      },
    });
    const { process_ } = await started({ assistant });
    process_.emit({ t: 'req', conn: 37, op: 'ai', request: stepBody(true) });
    await vi.waitFor(() => {
      expect(process_.closed(37)).toBe(true);
    });
    const sent = process_.sent(37);
    expect(sent.filter((f) => f.t === 'ai-delta').length).toBeGreaterThan(1);
    const text = sent
      .map((f) => (f.t === 'ai-delta' && f.event.type === 'text_delta' ? f.event.text : ''))
      .join('');
    expect(text).toBe('y'.repeat(20_000));
  });

  it('stops a step that relays more than the per-step cap', async () => {
    const { assistant } = assistantWith('AGENT', {
      stream: (_request, onEvent) => {
        for (let i = 0; i < 100; i += 1) {
          onEvent({ type: 'text_delta', stepId: 'a', text: 'z'.repeat(30_000) });
        }
        return Promise.resolve();
      },
    });
    const { process_ } = await started({ assistant });
    process_.emit({ t: 'req', conn: 38, op: 'ai', request: stepBody(true) });
    await vi.waitFor(() => {
      expect(process_.closed(38)).toBe(true);
    });
    const frames = process_.sent(38);
    expect(frames.at(-1)).toMatchObject({ t: 'error', code: 'ai-too-large' });
    expect(frames.some((f) => f.t === 'ai-end')).toBe(false);
  });

  it.each(['cancel', 'gone'] as const)(
    'aborts the HTTP call of a phase 2 step on a %s frame and cancels it on the platform',
    async (frameType) => {
      let aborted = false;
      const cancel = vi.fn(() => Promise.resolve());
      const { assistant } = assistantWith('AGENT', {
        cancel,
        complete: (_request, signal) =>
          new Promise((_resolve, reject) => {
            signal?.addEventListener('abort', () => {
              aborted = true;
              reject(new AssistantError('cancelled'));
            });
          }),
      });
      const { process_ } = await started({ assistant });
      process_.emit({ t: 'req', conn: 40, op: 'ai', request: stepBody(false) });
      expect(aborted).toBe(false);
      process_.emit({ t: frameType, conn: 40 });
      await vi.waitFor(() => {
        expect(aborted).toBe(true);
      });
      expect(cancel).toHaveBeenCalledWith('s1', 'step-1');
      expect(process_.sent(40).some((frame) => frame.t === 'ai-response')).toBe(false);
    },
  );

  it('cancels the step on a cancel frame: aborts the stream and cancels it on the platform', async () => {
    let aborted = false;
    const cancel = vi.fn(() => Promise.resolve());
    const { assistant } = assistantWith('AGENT', {
      cancel,
      stream: (_request, _onEvent, signal) =>
        new Promise((_resolve, reject) => {
          signal.addEventListener('abort', () => {
            aborted = true;
            reject(new AssistantError('cancelled'));
          });
        }),
    });
    const { process_ } = await started({ assistant });
    process_.emit({ t: 'req', conn: 39, op: 'ai', request: stepBody(true) });
    process_.emit({ t: 'cancel', conn: 39 });
    await vi.waitFor(() => {
      expect(aborted).toBe(true);
    });
    expect(cancel).toHaveBeenCalledWith('s1', 'step-1');
  });
});

describe('AI failure frames carry the detail of the platform', () => {
  it('sends the ai- prefixed code with the cap numbers, the level and the next-turn source', async () => {
    const stream = vi.fn(() =>
      Promise.reject(
        new AssistantError('token-cap-reached', undefined, {
          usedTokens: 100,
          capTokens: 200,
          assistance: 'AGENT',
          nextTurnSource: 'SYSTEM',
        }),
      ),
    );
    const assistant = createAiAssistantController({
      api: { complete: vi.fn(), stream, cancel: vi.fn(() => Promise.resolve()) },
    });
    assistant.setSession('s1', 'AGENT');
    const { process_ } = await started({ assistant });
    process_.emit({
      t: 'req',
      conn: 60,
      op: 'ai',
      request: {
        step_id: 'step-1',
        turn_id: 'turn-1',
        body: { model: 'x', stream: true, messages: [{ role: 'user', content: 'hi' }] },
      },
    });
    await vi.waitFor(() => {
      expect(process_.closed(60)).toBe(true);
    });
    expect(process_.sent(60)).toMatchObject([
      {
        t: 'error',
        code: 'ai-token-cap-reached',
        usedTokens: 100,
        capTokens: 200,
        assistance: 'AGENT',
        nextTurnSource: 'SYSTEM',
      },
    ]);
  });
});

describe('saved assistant chats frames (chats, chats-state)', () => {
  it('answers with the host session and never submits to the Runner', async () => {
    const handle = vi.fn(() => Promise.resolve({ items: [], persistent: true }));
    const { process_, runner } = await started({ chats: { handle } });
    process_.emit({ t: 'req', conn: 50, op: 'chats', request: { action: 'list' } });
    await vi.waitFor(() => {
      expect(process_.closed(50)).toBe(true);
    });
    expect(handle).toHaveBeenCalledWith('s1', { action: 'list' });
    expect(process_.sent(50)).toEqual([
      { t: 'chats-state', result: { items: [], persistent: true } },
    ]);
    expect(runner.submit).not.toHaveBeenCalled();
  });

  it('fails closed without a handler, words refusals and hides internal errors', async () => {
    const absent = await started();
    absent.process_.emit({ t: 'req', conn: 51, op: 'chats', request: { action: 'list' } });
    expect(absent.process_.sent(51)).toMatchObject([{ t: 'error', code: 'chats-unavailable' }]);

    const refused = await started({
      chats: { handle: () => Promise.reject(new AssistantChatsError('invalid', 'bad id')) },
    });
    refused.process_.emit({ t: 'req', conn: 52, op: 'chats', request: { action: 'load' } });
    await vi.waitFor(() => {
      expect(refused.process_.closed(52)).toBe(true);
    });
    expect(refused.process_.sent(52)).toMatchObject([{ t: 'error', code: 'chats-invalid' }]);

    const warnings: string[] = [];
    const broken = await started({
      chats: { handle: () => Promise.reject(new Error('/home/user/secret path')) },
      onWarning: (message) => warnings.push(message),
    });
    broken.process_.emit({ t: 'req', conn: 53, op: 'chats', request: { action: 'list' } });
    await vi.waitFor(() => {
      expect(broken.process_.closed(53)).toBe(true);
    });
    expect(broken.process_.sent(53)).toMatchObject([{ t: 'error', code: 'chats-unavailable' }]);
    expect(JSON.stringify(broken.process_.sent(53))).not.toContain('secret');
    expect(warnings.some((w) => w.includes('chats request failed'))).toBe(true);
  });
});

describe('robot skins frames (robot-skins, robot-skins-state)', () => {
  it('answers with the host session and never submits to the Runner', async () => {
    const result = {
      equipped: 'ROBOT_SKIN_RED',
      owned: ['ROBOT_SKIN_RED'],
      default: 'ROBOT_SKIN_BLUE',
    } as const;
    const handle = vi.fn(() => Promise.resolve(result));
    const { process_, runner } = await started({ robotSkins: { handle } });
    process_.emit({ t: 'req', conn: 60, op: 'robot-skins', request: { action: 'get' } });
    await vi.waitFor(() => {
      expect(process_.closed(60)).toBe(true);
    });
    expect(handle).toHaveBeenCalledWith('s1', { action: 'get' });
    expect(process_.sent(60)).toEqual([{ t: 'robot-skins-state', result }]);
    expect(runner.submit).not.toHaveBeenCalled();
  });

  it('fails closed without a handler and words each failure with a stable code', async () => {
    const absent = await started();
    absent.process_.emit({ t: 'req', conn: 61, op: 'robot-skins', request: { action: 'get' } });
    expect(absent.process_.sent(61)).toMatchObject([
      { t: 'error', code: 'robot-skins-unavailable' },
    ]);

    const cases: [Error, string][] = [
      [new RobotSkinsError('not-owned', 'upstream says /secret'), 'robot-skin-not-owned'],
      [new RobotSkinsError('invalid', 'bad'), 'robot-skin-invalid'],
      [new RobotSkinsError('unavailable', 'down'), 'robot-skins-unavailable'],
      [new Error('/home/user/secret path'), 'robot-skins-unavailable'],
    ];
    let conn = 62;
    for (const [error, code] of cases) {
      const own = conn++;
      const { process_ } = await started({
        robotSkins: { handle: () => Promise.reject(error) },
      });
      process_.emit({ t: 'req', conn: own, op: 'robot-skins', request: { action: 'get' } });
      await vi.waitFor(() => {
        expect(process_.closed(own)).toBe(true);
      });
      expect(process_.sent(own)).toMatchObject([{ t: 'error', code }]);
      expect(JSON.stringify(process_.sent(own))).not.toContain('secret');
    }
  });
});
