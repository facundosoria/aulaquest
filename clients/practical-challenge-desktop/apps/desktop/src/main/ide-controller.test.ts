import { parseStack, type Stack } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import {
  PortError,
  type CleanupReport,
  type CompositionResult,
  type IdeHandle,
  type IdeProviderPort,
  type PreparedWorkspace,
} from '@tpi/core';
import type { IdeStatus, PreviewEntryStatus } from '../shared/ipc';
import {
  createIdeController,
  describeFailure,
  frontendDeclarationsOf,
  resolvePreviewTargets,
  type IdeController,
  type IdeEditor,
} from './ide-controller';
import { loadExampleStack } from './example-stack';
import type { DeclaredPreview, FrontendDeclaration } from './frontend-preview-controller';

/** The paired session id and the stack its exchange delivered (DSK-016). */
const startOf = (controller: IdeController): Promise<IdeStatus> =>
  controller.launch({ sessionId: 's1', stack: loadExampleStack() }).then((result) => result.status);

const handle = (port: number): IdeHandle => ({
  sessionId: 's1',
  containerId: `c${String(port)}`,
  url: `http://127.0.0.1:${String(port)}/`,
  port,
  secret: 'never-leaves-main',
});

const workspaceOf = (sessionId: string, attemptKey: string): PreparedWorkspace => ({
  sessionId,
  attemptKey,
  volume: `tpi-ws-${attemptKey}`,
  ideImage: `tpi-ide@sha256:${'a'.repeat(64)}`,
});

const report = (failures: CleanupReport['failures'] = []): CleanupReport => ({
  sessionId: 's1',
  removed: { containers: ['tpi-ide-s1'], networks: [], volumes: [] },
  preservedVolumes: ['tpi-ws-s1'],
  failures,
});

function setup(
  options: {
    withSchedule?: boolean;
    notice?: string;
    withFrontend?: boolean;
    closeDeclaredError?: Error;
  } = {},
) {
  const calls: string[] = [];
  const declaredLists: (readonly DeclaredPreview[])[] = [];
  const frontendLists: (readonly FrontendDeclaration[])[] = [];
  const published: IdeStatus[] = [];
  const gate = { release: undefined as (() => void) | undefined, hold: false };
  const behaviour = {
    startError: undefined as Error | undefined,
    prepareError: undefined as Error | undefined,
    stopError: undefined as Error | undefined,
    resumeError: undefined as Error | undefined,
    shutdownError: undefined as Error | undefined,
    openError: undefined as Error | undefined,
    languageError: undefined as Error | undefined,
    /** The language a new container reports it was created with. */
    containerLanguage: undefined as string | undefined,
    /** When set, each language change waits until the test resolves it. */
    languageHolds: undefined as (() => void)[] | undefined,
    shutdownReport: report(),
    ports: [8443, 9443],
    health: (): Promise<'healthy' | 'unhealthy' | 'stopped'> => Promise.resolve('healthy'),
    failing: undefined as 'editor' | 'editor-gateway' | 'ide-proxy' | undefined,
    /** The preview entries the preview controller reports as alive. */
    liveStatuses: [] as readonly PreviewEntryStatus[],
  };
  const timers = new Map<number, () => void>();
  let timerId = 0;
  const opened: IdeHandle[] = [];
  const made = (port: number): IdeHandle =>
    behaviour.containerLanguage === undefined
      ? handle(port)
      : { ...handle(port), language: behaviour.containerLanguage };

  const provider: IdeProviderPort = {
    async start(request) {
      calls.push(`start ${request.sessionId}`);
      request.onProgress?.('workspace');
      if (gate.hold) {
        await new Promise<void>((resolve) => {
          gate.release = resolve;
        });
      }
      if (behaviour.startError !== undefined) throw behaviour.startError;
      return made(behaviour.ports.shift() ?? 1);
    },
    prepare(request) {
      calls.push(`prepare ${request.sessionId} ${String(request.attemptKey)}`);
      request.onProgress?.('workspace');
      if (behaviour.prepareError !== undefined) return Promise.reject(behaviour.prepareError);
      return Promise.resolve(workspaceOf(request.sessionId, request.attemptKey ?? 'none'));
    },
    launch(sessionId, onProgress) {
      calls.push(`launch ${sessionId}`);
      onProgress?.('container');
      if (behaviour.startError !== undefined) return Promise.reject(behaviour.startError);
      return Promise.resolve(made(behaviour.ports.shift() ?? 1));
    },
    async setLanguage(sessionId, language) {
      calls.push(`language ${sessionId} ${language}`);
      const holds = behaviour.languageHolds;
      if (holds !== undefined) await new Promise<void>((resolve) => holds.push(resolve));
      calls.push(`language-done ${language}`);
      if (behaviour.languageError !== undefined) throw behaviour.languageError;
    },
    health: () => behaviour.health(),
    healthReport: async () => ({
      health: await behaviour.health(),
      ...(behaviour.failing === undefined ? {} : { failing: behaviour.failing }),
    }),
    stop(sessionId) {
      calls.push(`stop ${sessionId}`);
      return behaviour.stopError === undefined
        ? Promise.resolve()
        : Promise.reject(behaviour.stopError);
    },
    resume(sessionId) {
      calls.push(`resume ${sessionId}`);
      return behaviour.resumeError === undefined
        ? Promise.resolve(made(behaviour.ports.shift() ?? 1))
        : Promise.reject(behaviour.resumeError);
    },
    shutdown(sessionId) {
      calls.push(`shutdown ${sessionId}`);
      return behaviour.shutdownError === undefined
        ? Promise.resolve(behaviour.shutdownReport)
        : Promise.reject(behaviour.shutdownError);
    },
  };
  const editor: IdeEditor = {
    open(h) {
      calls.push(`open ${String(h.port)}`);
      opened.push(h);
      return behaviour.openError === undefined
        ? Promise.resolve()
        : Promise.reject(behaviour.openError);
    },
    close() {
      calls.push('editor-close');
    },
    languageChanged(language) {
      calls.push(`editor-language-changed ${language}`);
    },
  };
  const controller = createIdeController({
    provider,
    editor,
    ...(options.withFrontend
      ? {
          frontendPreview: {
            start: (id: string, frontends: readonly FrontendDeclaration[] = []) => {
              frontendLists.push(frontends);
              calls.push(
                [
                  'frontend-start',
                  id,
                  ...frontends.map((d) => `${d.alias}@${String(d.order)}${d.path ?? ''}`),
                ].join(' '),
              );
            },
            showDeclared: (targets: readonly DeclaredPreview[]) => {
              declaredLists.push(targets);
              for (const target of targets)
                calls.push(
                  `preview-declared ${target.host} ${String(target.port)} ${target.path ?? '/'}`,
                );
              return Promise.resolve();
            },
            closeDeclared: () => {
              calls.push('preview-close-declared');
              return options.closeDeclaredError === undefined
                ? Promise.resolve()
                : Promise.reject(options.closeDeclaredError);
            },
            stop: () => {
              calls.push('frontend-stop');
              return Promise.resolve();
            },
            closePreview: () => Promise.resolve(),
            statuses: () => behaviour.liveStatuses,
          },
        }
      : {}),
    publish: (status) => published.push(status),
    ...(options.notice === undefined ? {} : { notice: options.notice }),
    ...(options.withSchedule === true
      ? {
          schedule: (callback: () => void): (() => void) => {
            timerId += 1;
            const id = timerId;
            timers.set(id, callback);
            return () => {
              timers.delete(id);
            };
          },
        }
      : {}),
  });
  return {
    controller,
    calls,
    declaredLists,
    frontendLists,
    published,
    behaviour,
    gate,
    opened,
    tick: (): void => {
      const due = [...timers.values()];
      timers.clear();
      for (const callback of due) callback();
    },
    pendingTimers: (): number => timers.size,
  };
}

describe('IDE controller: prepare and launch (DSK-005, DSK-017)', () => {
  it('reports the preview list, empty when there is no preview controller', () => {
    expect(setup().controller.previewStatus()).toEqual({ previews: [] });
  });

  it('subscribes before provider startup and invalidates frontend before IDE/session teardown', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    await startOf(controller);
    expect(calls.indexOf('frontend-start s1')).toBeLessThan(calls.indexOf('start s1'));
    calls.length = 0;
    await controller.stop();
    expect(calls).toEqual(['frontend-stop', 'editor-close', 'stop s1']);
    calls.length = 0;
    await controller.resume();
    expect(calls.indexOf('frontend-start s1')).toBeLessThan(calls.indexOf('resume s1'));
    calls.length = 0;
    await controller.close();
    expect(calls).toEqual(['frontend-stop', 'editor-close', 'shutdown s1']);
  });
  it('prepares the workspace of the attempt first, stays starting, then only launches', async () => {
    const { controller, calls, published } = setup();
    const prepared = await controller.prepare({
      sessionId: 's1',
      attemptKey: 'a-77',
      stack: loadExampleStack(),
    });
    expect(prepared.workspace).toMatchObject({ attemptKey: 'a-77', volume: 'tpi-ws-a-77' });
    expect(prepared.status).toEqual({ state: 'starting', step: 'workspace' });
    expect(controller.status().state).toBe('starting');

    const launched = await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    expect(launched.status).toEqual({
      state: 'running',
      url: 'http://127.0.0.1:8443/',
      port: 8443,
      serversAvailable: false,
    });
    expect(calls).toEqual(['prepare s1 a-77', 'launch s1', 'open 8443']);
    expect(published.map((s) => s.state)).toContain('running');
  });

  it('opens the editor window of an SQL session on launch, and focuses it again on open', async () => {
    const { controller, calls } = setup();
    const launched = await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    expect(launched.status.state).toBe('running');
    expect(calls).toContain('start s1');
    expect(calls.filter((call) => call.startsWith('open'))).toHaveLength(1);
    expect((await controller.open()).state).toBe('running');
    expect(calls.filter((call) => call.startsWith('open'))).toHaveLength(2);
  });

  it('opens the editor of a workspace session, on launch and again on open', async () => {
    const { controller, calls } = setup();
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    await controller.open();
    expect(calls.filter((call) => call.startsWith('open'))).toHaveLength(2);
  });

  it('keeps opening the editor when a workspace session replaces another one', async () => {
    const { controller, calls } = setup();
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    await controller.close();
    await controller.launch({ sessionId: 's2', stack: loadExampleStack() });
    expect(calls.filter((call) => call.startsWith('open'))).toHaveLength(2);
  });

  it('returns what failed while preparing, and ends in error so the setup can classify it', async () => {
    const { controller, behaviour } = setup();
    behaviour.prepareError = new PortError('unavailable', 'no daemon');
    const result = await controller.prepare({
      sessionId: 's1',
      attemptKey: 'a-77',
      stack: loadExampleStack(),
    });
    expect(result.error).toBe(behaviour.prepareError);
    expect(result.workspace).toBeUndefined();
    expect(result.status.state).toBe('error');
  });

  it('does not launch over a workspace prepared for another session', async () => {
    const { controller, calls } = setup();
    await controller.prepare({ sessionId: 's1', attemptKey: 'a-77', stack: loadExampleStack() });
    const result = await controller.launch({ sessionId: 's9', stack: loadExampleStack() });
    expect(result.status.state).toBe('starting');
    expect(calls).toEqual(['prepare s1 a-77']);
  });

  it('forgets a prepared workspace on shutdown, so the next launch prepares by itself', async () => {
    const { controller, calls } = setup();
    await controller.prepare({ sessionId: 's1', attemptKey: 'a-77', stack: loadExampleStack() });
    await controller.shutdown();
    const result = await controller.launch({
      sessionId: 's1',
      attemptKey: 'a-77',
      stack: loadExampleStack(),
    });
    expect(result.status.state).toBe('running');
    expect(calls).toContain('start s1');
  });
});

describe('IDE controller', () => {
  it('starts, reports progress, opens the editor and ends up running without the secret', async () => {
    const { controller, calls, published } = setup();
    const status = await startOf(controller);

    expect(status).toEqual({
      state: 'running',
      url: 'http://127.0.0.1:8443/',
      port: 8443,
      serversAvailable: false,
    });
    expect(published.map((s) => s.state)).toEqual(['starting', 'starting', 'running']);
    expect(published[1]).toEqual({ state: 'starting', step: 'workspace' });
    expect(calls).toEqual(['start s1', 'open 8443']);
    expect(JSON.stringify(published)).not.toContain('never-leaves-main');
    expect(controller.status()).toEqual(status);
  });

  it('turns a failed start into a readable error and allows trying again', async () => {
    const { controller, behaviour, calls } = setup();
    behaviour.startError = new PortError('not-found', 'The IDE image is not built.');
    const failed = await startOf(controller);
    expect(failed).toEqual({
      state: 'error',
      message:
        'No se pudo iniciar el editor: Falta una imagen, un contenedor o una red necesarios.',
    });
    expect(calls).toContain('editor-close');

    behaviour.startError = undefined;
    expect((await startOf(controller)).state).toBe('running');
  });

  it('fails the start when the editor window cannot be opened', async () => {
    const { controller, behaviour } = setup();
    behaviour.openError = new PortError('denied', 'The editor rejected the session secret.');
    const status = await startOf(controller);
    expect(status).toMatchObject({ state: 'error' });
    expect(JSON.stringify(status)).not.toContain('never-leaves-main');
  });

  it('stops, then resumes over the same session, possibly on another port', async () => {
    const { controller, calls } = setup();
    await startOf(controller);
    expect(await controller.stop()).toEqual({ state: 'stopped' });
    const resumed = await controller.resume();
    expect(resumed).toEqual({
      state: 'running',
      url: 'http://127.0.0.1:9443/',
      port: 9443,
      serversAvailable: false,
    });
    expect(calls).toEqual([
      'start s1',
      'open 8443',
      'editor-close',
      'stop s1',
      'resume s1',
      'open 9443',
    ]);
  });

  it('reports stop and resume failures', async () => {
    const { controller, behaviour } = setup();
    await startOf(controller);
    behaviour.stopError = new PortError('unknown', 'stop failed');
    expect(await controller.stop()).toMatchObject({
      state: 'error',
      message: 'No se pudo detener el editor: Docker informó un error.',
    });

    behaviour.stopError = undefined;
    await controller.close();
    await startOf(controller);
    await controller.stop();
    behaviour.resumeError = new PortError('unknown', 'resume failed');
    expect(await controller.resume()).toMatchObject({
      state: 'error',
      message: 'No se pudo reanudar el editor: Docker informó un error.',
    });
  });

  it('closes the session: containers go, the workspace is preserved, status is idle', async () => {
    const { controller, calls, published } = setup();
    await startOf(controller);
    expect(await controller.close()).toEqual({ state: 'idle' });
    expect(published.map((s) => s.state)).toContain('closing');
    expect(calls.slice(-2)).toEqual(['editor-close', 'shutdown s1']);
    // Nothing left to close, stop or resume.
    expect(await controller.close()).toEqual({ state: 'idle' });
    expect(await controller.stop()).toEqual({ state: 'idle' });
    expect(await controller.resume()).toEqual({ state: 'idle' });
  });

  it('surfaces resources that could not be removed when closing', async () => {
    const { controller, behaviour } = setup();
    behaviour.shutdownReport = report([{ kind: 'container', name: 'tpi-ide-s1', message: 'busy' }]);
    await startOf(controller);
    expect(await controller.close()).toMatchObject({
      state: 'error',
      message: expect.stringContaining('tpi-ide-s1') as unknown,
    });
    behaviour.shutdownError = new PortError('unavailable', 'daemon gone');
    expect(await controller.close()).toMatchObject({ state: 'error' });
  });

  it('reopens the editor only while running', async () => {
    const { controller, calls, behaviour } = setup();
    expect(await controller.open()).toEqual({ state: 'idle' });
    await startOf(controller);
    expect((await controller.open()).state).toBe('running');
    expect(calls.filter((c) => c.startsWith('open'))).toHaveLength(2);
    behaviour.openError = new PortError('unavailable', 'no answer');
    expect(await controller.open()).toMatchObject({ state: 'error' });
  });

  it('ignores a second start while the first one is running', async () => {
    const { controller, calls, gate } = setup();
    gate.hold = true;
    const first = startOf(controller);
    await new Promise((resolve) => setImmediate(resolve));
    expect((await startOf(controller)).state).toBe('starting');
    gate.release?.();
    expect((await first).state).toBe('running');
    expect(calls.filter((c) => c.startsWith('start'))).toHaveLength(1);
    // Starting again while running changes nothing.
    expect((await startOf(controller)).state).toBe('running');
  });

  it('shutdown at quit closes the editor and cleans the session, even when cleanup fails', async () => {
    const quiet = setup();
    await quiet.controller.shutdown();
    expect(quiet.calls).toEqual(['editor-close']);

    const { controller, calls, behaviour } = setup();
    await startOf(controller);
    await controller.shutdown();
    expect(calls.filter((c) => c === 'shutdown s1')).toHaveLength(2);

    const broken = setup();
    await startOf(broken.controller);
    broken.behaviour.shutdownError = new PortError('unavailable', 'daemon gone');
    await expect(broken.controller.shutdown()).resolves.toBeUndefined();
    expect(behaviour.shutdownError).toBeUndefined();
  });

  it('shutdown waits for a start in flight and cleans after it', async () => {
    const { controller, calls, gate } = setup();
    gate.hold = true;
    const starting = startOf(controller);
    await new Promise((resolve) => setImmediate(resolve));
    const closing = controller.shutdown();
    await new Promise((resolve) => setImmediate(resolve));
    gate.release?.();
    await Promise.all([starting, closing]);
    expect(calls.at(-1)).toBe('shutdown s1');
  });

  it('closes the editor again after the start in flight settled, so no window is left behind (M4)', async () => {
    const { controller, calls, gate } = setup();
    gate.hold = true;
    const starting = startOf(controller);
    await new Promise((resolve) => setImmediate(resolve));
    const closing = controller.shutdown();
    await new Promise((resolve) => setImmediate(resolve));
    gate.release?.();
    await Promise.all([starting, closing]);
    // The start finished while the app was quitting and opened the editor: the last word is a close.
    expect(calls.indexOf('open 8443')).toBeGreaterThan(-1);
    expect(calls.lastIndexOf('editor-close')).toBeGreaterThan(calls.indexOf('open 8443'));
    expect(controller.status()).toEqual({ state: 'idle' });
  });

  it('polls the health while running and shows an unresponsive editor (DSK-015)', async () => {
    const { controller, published, behaviour, tick } = setup({ withSchedule: true });
    behaviour.health = () => Promise.resolve('unhealthy');
    await startOf(controller);
    tick();
    await Promise.resolve();
    await Promise.resolve();
    expect(published.at(-1)).toEqual({
      state: 'running',
      url: 'http://127.0.0.1:8443/',
      port: 8443,
      serversAvailable: false,
      health: 'unhealthy',
    });
  });

  it('carries a standing notice on the running status (an unusable backend address)', async () => {
    const { controller } = setup({ notice: 'The backend address cannot be allowed.' });
    expect(await startOf(controller)).toMatchObject({
      state: 'running',
      notice: 'The backend address cannot be allowed.',
    });
    const quiet = setup();
    expect(await startOf(quiet.controller)).not.toHaveProperty('notice');
  });

  it('adds a sticky notice while running, once per message, and keeps it across a resume', async () => {
    const { controller, published } = setup();
    controller.addNotice('too early: nothing is running yet');
    await startOf(controller);
    expect(published.at(-1)).toMatchObject({ notice: 'too early: nothing is running yet' });

    controller.addNotice('Blocked connections may no longer be reported.');
    controller.addNotice('Blocked connections may no longer be reported.');
    expect(published.at(-1)).toMatchObject({
      state: 'running',
      notice: 'too early: nothing is running yet Blocked connections may no longer be reported.',
    });
    const count = published.length;
    controller.addNotice('Blocked connections may no longer be reported.');
    expect(published).toHaveLength(count);

    await controller.stop();
    const resumed = await controller.resume();
    expect(resumed).toMatchObject({
      notice: 'too early: nothing is running yet Blocked connections may no longer be reported.',
    });
  });

  it('names the part that failed and updates the status when it changes', async () => {
    const { controller, published, behaviour, tick } = setup({ withSchedule: true });
    behaviour.health = () => Promise.resolve('unhealthy');
    behaviour.failing = 'editor-gateway';
    await startOf(controller);
    tick();
    await Promise.resolve();
    await Promise.resolve();
    expect(published.at(-1)).toMatchObject({ health: 'unhealthy', failing: 'editor-gateway' });
    // Still unhealthy but another part: the screen must not keep blaming the gateway.
    behaviour.failing = 'ide-proxy';
    tick();
    await Promise.resolve();
    await Promise.resolve();
    expect(published.at(-1)).toMatchObject({ health: 'unhealthy', failing: 'ide-proxy' });
  });

  it('turns a vanished container into an error and stops polling', async () => {
    const { controller, published, behaviour, tick, pendingTimers } = setup({ withSchedule: true });
    behaviour.health = () => Promise.resolve('stopped');
    await startOf(controller);
    tick();
    await Promise.resolve();
    await Promise.resolve();
    expect(published.at(-1)).toMatchObject({
      state: 'error',
      message: expect.stringContaining('ya no está corriendo') as unknown,
    });
    expect(pendingTimers()).toBe(0);
  });
});

describe('launch', () => {
  it('starts the IDE of the paired session with the stack it delivered, and says which step it is in', async () => {
    const { controller } = setup();
    const steps: string[] = [];
    const result = await controller.launch({
      sessionId: 's1',
      stack: loadExampleStack(),
      onStep: (step) => steps.push(step),
    });
    expect(result.status.state).toBe('running');
    expect(steps).toEqual(['workspace']);
    expect(result.error).toBeUndefined();
  });

  it('hands the provider the paired session id and the stack', async () => {
    const seen: unknown[] = [];
    const controller = createIdeController({
      provider: {
        start: (request) => {
          seen.push({ sessionId: request.sessionId, alias: request.stack?.toolchains[0]?.alias });
          return Promise.resolve(handle(1));
        },
        prepare: (request) => Promise.resolve(workspaceOf(request.sessionId, 'x')),
        launch: () => Promise.resolve(handle(1)),
        health: () => Promise.resolve('healthy'),
        healthReport: () => Promise.resolve({ health: 'healthy' }),
        stop: () => Promise.resolve(),
        resume: () => Promise.resolve(handle(1)),
        shutdown: () => Promise.resolve(report()),
      },
      editor: { open: () => Promise.resolve(), close: () => undefined },
      publish: () => undefined,
    });
    await controller.launch({ sessionId: 'paired-session', stack: loadExampleStack() });
    expect(seen).toEqual([{ sessionId: 'paired-session', alias: 'maven' }]);
  });

  it('returns what failed, so the setup can classify it', async () => {
    const { controller, behaviour } = setup();
    const error = new PortError('unavailable', 'no daemon');
    behaviour.startError = error;
    const result = await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    expect(result.status.state).toBe('error');
    expect(result.error).toBe(error);
  });

  it('goes back to idle after a shutdown, so the next session starts clean', async () => {
    const { controller, published } = setup();
    await startOf(controller);
    await controller.shutdown();
    expect(controller.status()).toEqual({ state: 'idle' });
    expect(published.at(-1)).toEqual({ state: 'idle' });
  });
});

describe('preview target', () => {
  it('uses the declared toolchain port and its internal network', () => {
    expect(resolvePreviewTargets(loadExampleStack('composed'), 's1')).toEqual([
      {
        alias: 'node',
        host: 'node',
        port: 4200,
        internalNetwork: 'tpi-egi-s1',
      },
    ]);
  });

  it('is unavailable when the stack does not declare a toolchain port', () => {
    expect(resolvePreviewTargets(loadExampleStack(), 's1')).toEqual([]);
  });

  describe('v2 components', () => {
    const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };
    const digest = `sha256:${'c'.repeat(64)}`;
    const component = (alias: string, role: string, mode: string, extra: object = {}) => ({
      alias,
      image: `${role === 'FRONTEND' ? 'node' : 'maven'}@${digest}`,
      workdir: `/workspace/components/${alias}`,
      kinds: ['RUN'],
      runnerProfile: role === 'FRONTEND' ? 'node' : 'maven',
      component: { function: role, mode },
      limits,
      ...extra,
    });
    const port = (alias: string, containerPort: number, extra: object = {}) => ({
      name: alias,
      containerPort,
      hostPort: 10_000 + containerPort,
      protocol: 'tcp',
      toolchain: alias,
      ...extra,
    });
    const stackOf = (toolchains: object[], ports: object[]) => {
      const parsed = parseStack({ schemaVersion: 2, toolchains, ports });
      if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
      return parsed.value;
    };

    it('resolves one preview target per flagged component', () => {
      const stack = stackOf(
        [
          component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' }),
          component('java-backend', 'BACKEND', 'HTTP_SERVICE'),
          component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        ],
        [
          port('web', 4200),
          port('java-backend', 8081, { preview: true }),
          port('api', 8080, { preview: true }),
        ],
      );
      expect(resolvePreviewTargets(stack, 's1')).toEqual([
        {
          alias: 'api',
          host: 'api',
          port: 8080,
          internalNetwork: 'tpi-egi-s1',
          path: '/swagger-ui/index.html',
          mode: 'HTTP_SERVICE',
        },
        {
          alias: 'java-backend',
          host: 'java-backend',
          port: 8081,
          internalNetwork: 'tpi-egi-s1',
          mode: 'HTTP_SERVICE',
        },
      ]);
    });

    it('opens the port flagged as the preview, not the first one a toolchain owns', () => {
      const stack = stackOf(
        [
          component('api-a', 'BACKEND', 'HTTP_SERVICE'),
          component('web-a', 'FRONTEND', 'BROWSER_DEV_SERVER'),
          component('web-b', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        ],
        [port('api-a', 8080), port('web-a', 4200), port('web-b', 4200, { preview: true })],
      );
      expect(resolvePreviewTargets(stack, 's1')).toEqual([
        {
          alias: 'web-b',
          host: 'web-b',
          port: 4200,
          internalNetwork: 'tpi-egi-s1',
          mode: 'BROWSER_DEV_SERVER',
        },
      ]);
    });

    it('previews the same target whether the host port is fixed or allocated (AUTO)', () => {
      const fixed = stackOf(
        [component('web', 'FRONTEND', 'BROWSER_DEV_SERVER')],
        [port('web', 4200, { preview: true })],
      );
      const withoutHostPort = { ...port('web', 4200, { preview: true }), hostPort: undefined };
      const auto = stackOf(
        [{ ...component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'), hostPublication: 'AUTO' }],
        [withoutHostPort],
      );
      expect(auto.ports[0]?.hostPort).toBe(0);
      expect(resolvePreviewTargets(auto, 's1')).toEqual(resolvePreviewTargets(fixed, 's1'));
    });

    it('never previews a backend: without a flag it takes the only browser dev server', () => {
      const stack = stackOf(
        [
          component('api-a', 'BACKEND', 'HTTP_SERVICE'),
          component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        ],
        [port('api-a', 8080), port('web', 4200)],
      );
      expect(resolvePreviewTargets(stack, 's1').map((target) => target.host)).toEqual(['web']);
    });

    it('is unavailable when there is no browser dev server, or several and none flagged', () => {
      const onlyApi = stackOf(
        [component('api-a', 'BACKEND', 'HTTP_SERVICE')],
        [port('api-a', 8080)],
      );
      expect(resolvePreviewTargets(onlyApi, 's1')).toEqual([]);
      const twoWebs = stackOf(
        [
          component('web-a', 'FRONTEND', 'BROWSER_DEV_SERVER'),
          component('web-b', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        ],
        [port('web-a', 4200), port('web-b', 4200)],
      );
      expect(resolvePreviewTargets(twoWebs, 's1')).toEqual([]);
    });

    it('lists every dev server in start order, each with its own route', () => {
      const component = (alias: string, mode: 'BROWSER_DEV_SERVER' | 'HTTP_SERVICE') => ({
        alias,
        component: { function: 'FRONTEND', mode },
      });
      const target = (
        alias: string,
        mode: 'BROWSER_DEV_SERVER' | 'HTTP_SERVICE',
        path?: string,
      ) => ({
        alias,
        host: alias,
        port: 4200,
        internalNetwork: 'n',
        mode,
        ...(path === undefined ? {} : { path }),
      });
      const stack = {
        toolchains: [
          component('api', 'HTTP_SERVICE'),
          component('Web-A', 'BROWSER_DEV_SERVER'),
          component('web-b', 'BROWSER_DEV_SERVER'),
        ],
      } as unknown as Stack;
      expect(
        frontendDeclarationsOf(stack, [
          target('api', 'HTTP_SERVICE', '/docs'),
          target('web-a', 'BROWSER_DEV_SERVER', '/a'),
        ]),
      ).toEqual([
        { alias: 'Web-A', order: 1, path: '/a' },
        { alias: 'web-b', order: 2 },
      ]);
      expect(frontendDeclarationsOf(stack, [])).toEqual([
        { alias: 'Web-A', order: 1 },
        { alias: 'web-b', order: 2 },
      ]);
      expect(frontendDeclarationsOf({ toolchains: [] }, [])).toEqual([]);
    });
  });
});

describe('IDE controller: the preview route of the composition', () => {
  const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };
  const digest = `sha256:${'e'.repeat(64)}`;
  const stackOf = (toolchains: object[], ports: object[]): Stack => {
    const parsed = parseStack({ schemaVersion: 2, toolchains, ports });
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
    return parsed.value;
  };
  const component = (alias: string, role: 'BACKEND' | 'FRONTEND', mode: string, extra = {}) => ({
    alias,
    image: `${role === 'FRONTEND' ? 'node' : 'maven'}@${digest}`,
    workdir: `/workspace/components/${alias}`,
    kinds: ['RUN'],
    runnerProfile: role === 'FRONTEND' ? 'node' : 'maven',
    component: { function: role, mode },
    limits,
    ...extra,
  });
  const port = (alias: string, containerPort: number, extra = {}) => ({
    name: alias,
    containerPort,
    hostPort: 10_000 + containerPort,
    protocol: 'tcp',
    toolchain: alias,
    ...extra,
  });

  it('hands the dev server its declared route', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    const stack = stackOf(
      [component('web', 'FRONTEND', 'BROWSER_DEV_SERVER', { previewPath: '/app' })],
      [port('web', 4200)],
    );
    await controller.launch({ sessionId: 's1', stack });
    expect(calls).toContain('frontend-start s1 web@0/app');
  });

  it('hands every dev server its own route and place in the composition order', async () => {
    const { controller, frontendLists } = setup({ withFrontend: true });
    const stack = stackOf(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE'),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER', { previewPath: '/app' }),
        component('angular-frontend', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('api', 8080), port('web', 4200, { preview: true }), port('angular-frontend', 4201)],
    );
    await controller.launch({ sessionId: 's1', stack });
    expect(frontendLists.at(-1)).toEqual([
      { alias: 'web', order: 1, path: '/app' },
      { alias: 'angular-frontend', order: 2 },
    ]);
  });

  it('never hands a backend route to the dev server window', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    const stack = stackOf(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' }),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('api', 8080, { preview: true }), port('web', 4200)],
    );
    await controller.launch({ sessionId: 's1', stack });
    expect(calls).toContain('frontend-start s1 web@1');
    expect(calls.some((call) => call.includes('/swagger-ui'))).toBe(false);
  });

  /** What `startCurrentComposition` answers for a composition whose components came up. */
  const composed = (
    previews: readonly { alias: string; containerPort: number }[] = [],
    components: readonly string[] = previews.map((entry) => entry.alias),
  ): CompositionResult => ({
    status: 'ready',
    components: components.map((alias) => ({
      alias,
      outcome: 'ready' as const,
      ports: [],
    })),
    internal: [],
    previews,
  });

  it('opens the preview the composition declares, with the route the component declares', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    const stack = stackOf(
      [component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' })],
      [port('api', 8080)],
    );
    await controller.launch({ sessionId: 's1', stack });
    await controller.openCompositionPreview(composed([{ alias: 'api', containerPort: 8080 }]));
    expect(calls).toContain('preview-declared api 8080 /swagger-ui/index.html');
  });

  it('opens every ready backend preview of a composition in one call, in component order', async () => {
    const { controller, declaredLists } = setup({ withFrontend: true });
    const stack = stackOf(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' }),
        component('java-backend', 'BACKEND', 'HTTP_SERVICE'),
        component('third', 'BACKEND', 'HTTP_SERVICE'),
      ],
      [
        port('api', 8080, { preview: true }),
        port('java-backend', 8081, { preview: true }),
        port('third', 8082, { preview: true }),
      ],
    );
    await controller.launch({ sessionId: 's1', stack });
    await controller.openCompositionPreview(
      composed(
        [
          { alias: 'API', containerPort: 8080 },
          { alias: 'java-backend', containerPort: 8081 },
          { alias: 'third', containerPort: 8082 },
        ],
        ['third', 'api', 'java-backend'],
      ),
    );
    expect(declaredLists).toHaveLength(1);
    expect(
      declaredLists[0]?.map((entry) => [entry.alias, entry.order, entry.host, entry.port]),
    ).toEqual([
      ['API', 1, 'API', 8080],
      ['java-backend', 2, 'java-backend', 8081],
      ['third', 0, 'third', 8082],
    ]);
    expect(declaredLists[0]?.[0]?.path).toBe('/swagger-ui/index.html');
    expect(declaredLists[0]?.[0]?.internalNetwork).toBe('tpi-egi-s1');
  });

  it('skips a dev server preview and still opens the backends', async () => {
    const { controller, declaredLists } = setup({ withFrontend: true });
    const stack = stackOf(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE'),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('api', 8080, { preview: true }), port('web', 4200, { preview: true })],
    );
    await controller.launch({ sessionId: 's1', stack });
    await controller.openCompositionPreview(
      composed([
        { alias: 'api', containerPort: 8080 },
        { alias: 'web', containerPort: 4200 },
      ]),
    );
    expect(declaredLists).toHaveLength(1);
    expect(declaredLists[0]?.map((entry) => entry.alias)).toEqual(['api']);
  });

  it('opens nothing for a component that is not ready or that the stack does not flag', async () => {
    const { controller, declaredLists } = setup({ withFrontend: true });
    const stack = stackOf(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE'),
        component('java-backend', 'BACKEND', 'HTTP_SERVICE'),
      ],
      [port('api', 8080, { preview: true }), port('java-backend', 8081, { preview: true })],
    );
    await controller.launch({ sessionId: 's1', stack });
    // `java-backend` is not ready (absent from `previews`); `stranger` is not a component of the stack.
    await controller.openCompositionPreview(
      composed([
        { alias: 'api', containerPort: 8080 },
        { alias: 'stranger', containerPort: 9000 },
      ]),
    );
    expect(declaredLists.map((list) => list.map((entry) => entry.alias))).toEqual([['api']]);
    declaredLists.length = 0;
    await controller.openCompositionPreview(composed([{ alias: 'stranger', containerPort: 9000 }]));
    expect(declaredLists).toEqual([]);
    await controller.openCompositionPreview(composed());
    expect(declaredLists).toEqual([]);
  });

  it('closes the backend previews when the composition is stopped and leaves the frontend preview', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    await controller.launch({
      sessionId: 's1',
      stack: stackOf([component('cli', 'BACKEND', 'CONSOLE')], []),
    });
    calls.length = 0;
    await controller.closeCompositionPreviews();
    expect(calls).toEqual(['preview-close-declared']);
  });

  it('closing previews never fails the stop', async () => {
    const { controller } = setup({ withFrontend: true, closeDeclaredError: new Error('dispose') });
    await expect(controller.closeCompositionPreviews()).resolves.toBeUndefined();
  });

  describe('reopening a closed backend preview (A3)', () => {
    const twoBackends = stackOf(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' }),
        component('java-backend', 'BACKEND', 'HTTP_SERVICE'),
      ],
      [port('api', 8080, { preview: true }), port('java-backend', 8081, { preview: true })],
    );
    const live = (alias: string): PreviewEntryStatus => ({
      id: `preview:${alias}`,
      alias,
      kind: 'backend',
      state: 'ready',
    });
    const composedBoth = composed(
      [
        { alias: 'api', containerPort: 8080 },
        { alias: 'java-backend', containerPort: 8081 },
      ],
      ['api', 'java-backend'],
    );

    it('lists a closed backend preview after its tab is closed and after the editor window is closed', async () => {
      const { controller, behaviour } = setup({ withFrontend: true });
      await controller.launch({ sessionId: 's1', stack: twoBackends });
      await controller.openCompositionPreview(composedBoth);
      // The student closed the tab of java-backend: only api is alive.
      behaviour.liveStatuses = [live('api')];
      expect(controller.previewStatus()).toEqual({
        previews: [
          live('api'),
          { id: 'preview:java-backend', alias: 'java-backend', kind: 'backend', state: 'closed' },
        ],
      });
      // The editor window was closed: nothing is alive, both stay reachable, in tab order.
      behaviour.liveStatuses = [];
      expect(controller.previewStatus().previews.map((p) => [p.id, p.state])).toEqual([
        ['preview:api', 'closed'],
        ['preview:java-backend', 'closed'],
      ]);
    });

    it('lists the live frontends before the backends, closed ones included, each in composition order', async () => {
      const { controller, behaviour } = setup({ withFrontend: true });
      await controller.launch({ sessionId: 's1', stack: twoBackends });
      await controller.openCompositionPreview(composedBoth);
      const frontend = (alias: string): PreviewEntryStatus => ({
        id: `preview:${alias}`,
        alias,
        kind: 'frontend',
        state: 'ready',
      });
      behaviour.liveStatuses = [frontend('web'), frontend('angular-frontend'), live('api')];
      expect(controller.previewStatus().previews.map((p) => [p.id, p.state])).toEqual([
        ['preview:web', 'ready'],
        ['preview:angular-frontend', 'ready'],
        ['preview:api', 'ready'],
        ['preview:java-backend', 'closed'],
      ]);
    });

    it('reopens a known id through the same gateway path', async () => {
      const { controller, behaviour, declaredLists, calls } = setup({ withFrontend: true });
      await controller.launch({ sessionId: 's1', stack: twoBackends });
      await controller.openCompositionPreview(composedBoth);
      declaredLists.length = 0;
      calls.length = 0;
      behaviour.liveStatuses = [live('api')];
      await controller.reopenCompositionPreview('preview:java-backend');
      expect(calls).toContain('open 8443');
      expect(declaredLists).toHaveLength(1);
      expect(declaredLists[0]).toEqual([
        {
          alias: 'java-backend',
          order: 1,
          host: 'java-backend',
          port: 8081,
          internalNetwork: 'tpi-egi-s1',
        },
      ]);
    });

    it('refuses an id the session never declared', async () => {
      const { controller, behaviour, declaredLists } = setup({ withFrontend: true });
      await expect(controller.reopenCompositionPreview('preview:api')).rejects.toThrow();
      await controller.launch({ sessionId: 's1', stack: twoBackends });
      await controller.openCompositionPreview(composedBoth);
      declaredLists.length = 0;
      behaviour.liveStatuses = [live('api')];
      for (const id of ['preview:stranger', 'preview', 'http://evil', 'preview:api']) {
        await expect(controller.reopenCompositionPreview(id)).rejects.toThrow();
      }
      expect(declaredLists).toEqual([]);
    });

    it('forgets the previews when the composition or the session stops', async () => {
      const { controller } = setup({ withFrontend: true });
      const closedIds = () => controller.previewStatus().previews.map((p) => p.id);
      await controller.launch({ sessionId: 's1', stack: twoBackends });
      await controller.openCompositionPreview(composedBoth);
      expect(closedIds()).toEqual(['preview:api', 'preview:java-backend']);
      await controller.closeCompositionPreviews();
      expect(closedIds()).toEqual([]);
      await expect(controller.reopenCompositionPreview('preview:api')).rejects.toThrow();

      await controller.openCompositionPreview(composedBoth);
      await controller.stop();
      expect(closedIds()).toEqual([]);

      await controller.resume();
      await controller.openCompositionPreview(composedBoth);
      expect(closedIds()).toEqual(['preview:api', 'preview:java-backend']);
      await controller.close();
      expect(closedIds()).toEqual([]);
    });
  });

  it('opens nothing when the composition declares no previewable component', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    await controller.launch({
      sessionId: 's1',
      stack: stackOf([component('cli', 'BACKEND', 'CONSOLE')], []),
    });
    await controller.openCompositionPreview(composed());
    expect(calls.some((call) => call.startsWith('preview-declared'))).toBe(false);
  });

  it('leaves the window to a dev server that is the preview target', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    const stack = stackOf(
      [component('web', 'FRONTEND', 'BROWSER_DEV_SERVER', { previewPath: '/app' })],
      [port('web', 4200)],
    );
    await controller.launch({ sessionId: 's1', stack });
    await controller.openCompositionPreview(composed([{ alias: 'web', containerPort: 4200 }]));
    expect(calls.some((call) => call.startsWith('preview-declared'))).toBe(false);
  });

  it('opens nothing when the IDE is not running', async () => {
    const { controller, calls } = setup({ withFrontend: true });
    await controller.openCompositionPreview(composed([{ alias: 'api', containerPort: 8080 }]));
    expect(calls.some((call) => call.startsWith('preview-declared'))).toBe(false);
  });
});

describe('describeFailure', () => {
  it('never lets the raw text of the engine or the server reach the screen (M4)', () => {
    const raw = new PortError(
      'unknown',
      'Error response from daemon: Bearer abc.def /var/lib/docker/x',
    );
    const text = describeFailure(raw, 'No se pudo iniciar el editor');
    expect(text).toBe('No se pudo iniciar el editor: Docker informó un error.');
    for (const code of ['unavailable', 'timeout', 'denied', 'conflict', 'not-found'] as const) {
      expect(describeFailure(new PortError(code, 'C:/secret/path token=xyz'), 'x')).not.toMatch(
        /secret|token=xyz|C:/,
      );
    }
  });

  it('tells the student how to free Docker networks when the address pools are exhausted', () => {
    expect(
      describeFailure(new PortError('address-pool-exhausted', 'fully subnetted /var/x'), 'x'),
    ).toMatch(/default-address-pools/);
  });

  it('explains an unreachable Docker and hides unknown error details', () => {
    expect(describeFailure(new PortError('unavailable', 'no daemon'), 'Could not start')).toMatch(
      /No se puede llegar a Docker/,
    );
    expect(describeFailure(new Error('secret=abc'), 'Could not start')).toBe(
      'Could not start: error inesperado.',
    );
  });
});

describe('IDE language', () => {
  it('changes the language of the running IDE and tells the editor window', async () => {
    const { controller, calls } = setup();
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    await controller.setLanguage('pt-br');
    expect(calls).toContain('language s1 pt-br');
    expect(calls.at(-1)).toBe('editor-language-changed pt-br');
  });

  it('does nothing while no IDE is running', async () => {
    const { controller, calls } = setup();
    await controller.setLanguage('es');
    expect(calls).toEqual([]);
  });

  it('does not tell the window, and does not throw, when the IDE could not change it', async () => {
    const { controller, calls, behaviour } = setup();
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    behaviour.languageError = new Error('boom');
    await expect(controller.setLanguage('es')).resolves.toBeUndefined();
    expect(calls.some((call) => call.startsWith('editor-language-changed'))).toBe(false);
  });

  it('applies a language chosen while the IDE starts before its page opens', async () => {
    const { controller, calls, behaviour, gate, opened } = setup();
    behaviour.containerLanguage = 'es';
    gate.hold = true;
    const launching = controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    await controller.setLanguage('en');
    expect(calls.some((call) => call.startsWith('language'))).toBe(false);
    gate.release?.();
    await launching;
    expect(calls.indexOf('language s1 en')).toBeLessThan(calls.indexOf('open 8443'));
    expect(opened.at(-1)?.language).toBe('en');
  });

  it('does not touch a new container that already speaks the chosen language', async () => {
    const { controller, calls, behaviour, opened } = setup();
    behaviour.containerLanguage = 'en';
    await controller.setLanguage('en');
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    expect(calls.some((call) => call.startsWith('language'))).toBe(false);
    expect(opened.at(-1)?.language).toBe('en');
  });

  it('applies quick changes in order, so the last one is the language that stays', async () => {
    const { controller, calls, behaviour } = setup();
    behaviour.containerLanguage = 'es';
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    const holds: (() => void)[] = [];
    behaviour.languageHolds = holds;
    const flush = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));
    const first = controller.setLanguage('en');
    await flush();
    const second = controller.setLanguage('pt-br');
    const third = controller.setLanguage('es');
    const fourth = controller.setLanguage('pt-br');
    await flush();
    // Only the first change runs; the others wait for it and then apply the latest choice once.
    expect(holds).toHaveLength(1);
    holds.shift()?.();
    await first;
    await flush();
    holds.shift()?.();
    await Promise.all([second, third, fourth]);
    const language = calls.filter(
      (call) => call.startsWith('language') || call.startsWith('editor-'),
    );
    expect(language).toEqual([
      'language s1 en',
      'language-done en',
      'editor-language-changed en',
      'language s1 pt-br',
      'language-done pt-br',
      'editor-language-changed pt-br',
    ]);
  });

  it('tries a failed change again when the editor is opened', async () => {
    const { controller, calls, behaviour } = setup();
    behaviour.containerLanguage = 'es';
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    behaviour.languageError = new Error('boom');
    await controller.setLanguage('en');
    behaviour.languageError = undefined;
    calls.length = 0;
    await controller.open();
    expect(calls).toEqual([
      'language s1 en',
      'language-done en',
      'editor-language-changed en',
      'open 8443',
    ]);
  });

  it('opens the editor anyway when a change times out, and applies the next change', async () => {
    const { controller, calls, behaviour, opened } = setup();
    behaviour.containerLanguage = 'es';
    await controller.setLanguage('en');
    behaviour.languageError = new PortError('timeout', 'Changing the IDE language timed out.');
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    // The page loads in the language its container really has, and the IDE runs.
    expect(controller.status().state).toBe('running');
    expect(opened.at(-1)?.language).toBe('es');
    behaviour.languageError = undefined;
    calls.length = 0;
    await controller.setLanguage('pt-br');
    expect(calls).toEqual([
      'language s1 pt-br',
      'language-done pt-br',
      'editor-language-changed pt-br',
    ]);
  });

  it('catches up with a language chosen while the IDE was stopped, on resume', async () => {
    const { controller, calls, behaviour, opened } = setup();
    behaviour.containerLanguage = 'es';
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    await controller.stop();
    await controller.setLanguage('pt-br');
    await controller.resume();
    expect(calls.indexOf('language s1 pt-br')).toBeLessThan(calls.lastIndexOf('open 9443'));
    expect(opened.at(-1)?.language).toBe('pt-br');
  });
});
