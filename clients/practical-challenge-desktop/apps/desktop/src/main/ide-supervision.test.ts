import { describe, expect, it, vi } from 'vitest';
import type {
  AppEvent,
  CleanupReport,
  IdeFailingPart,
  IdeHandle,
  IdeHealth,
  IdeProviderPort,
  PreparedWorkspace,
  GuestVmPort,
} from '@tpi/core';
import type { IdeStatus } from '../shared/ipc';
import { createIdeController, type ComponentProbe } from './ide-controller';
import { loadExampleStack } from './example-stack';

const SECOND = 1000;
const START = Date.parse('2026-10-06T12:00:00.000Z');

const handle = (port: number): IdeHandle => ({
  sessionId: 's1',
  containerId: `c${String(port)}`,
  url: `http://127.0.0.1:${String(port)}/`,
  port,
  secret: 'never-leaves-main',
});

const report: CleanupReport = {
  sessionId: 's1',
  removed: { containers: [], networks: [], volumes: [] },
  preservedVolumes: ['tpi-ws-s1'],
  failures: [],
};

const flush = (): Promise<void> => new Promise((resolve) => setImmediate(resolve));

interface Options {
  readonly extraProbes?: readonly ComponentProbe[];
  readonly appendFails?: boolean;
  readonly passDeadlineMs?: number;
  readonly runtime?: 'docker' | 'vm';
  readonly guestVm?: GuestVmPort;
}

/** A controller over a fake provider, a fake engine, a fake clock and a recording event sink. */
async function running(options: Options = {}) {
  const clock = { now: START };
  const world = {
    engineUp: true,
    health: 'healthy' as IdeHealth,
    failing: undefined as IdeFailingPart | undefined,
    ports: [9001, 9002, 9003, 9004, 9005, 9006],
    resumeError: undefined as Error | undefined,
    /** After a resume the IDE dies again at once (a restart storm). */
    diesAfterResume: false,
    healthReportThrows: false,
    scanThrows: false,
    editorHealth: undefined as IdeHealth | undefined,
  };
  const calls: string[] = [];
  const events: AppEvent[] = [];
  const published: IdeStatus[] = [];
  const delays: number[] = [];
  const timers = new Map<number, () => void>();
  let timerId = 0;
  const hold = {
    stop: undefined as Promise<void> | undefined,
    health: undefined as Promise<void> | undefined,
    editorHealth: undefined as Promise<void> | undefined,
  };

  const provider: IdeProviderPort = {
    start: () => Promise.resolve(handle(8443)),
    prepare: (request): Promise<PreparedWorkspace> =>
      Promise.resolve({
        sessionId: request.sessionId,
        attemptKey: 'a-1',
        volume: 'tpi-ws-a-1',
        ideImage: `tpi-ide@sha256:${'a'.repeat(64)}`,
      }),
    launch: () => Promise.resolve(handle(8443)),
    health: () => {
      calls.push('editor-health');
      return (hold.editorHealth ?? Promise.resolve()).then(
        () => world.editorHealth ?? world.health,
      );
    },
    healthReport: () => {
      calls.push('healthReport');
      if (world.healthReportThrows) return Promise.reject(new Error('socket hang up'));
      return (hold.health ?? Promise.resolve()).then(() => ({
        health: world.health,
        ...(world.failing === undefined ? {} : { failing: world.failing }),
      }));
    },
    async stop() {
      calls.push('stop');
      await hold.stop;
    },
    resume() {
      calls.push('resume');
      if (world.resumeError !== undefined) return Promise.reject(world.resumeError);
      world.health = world.diesAfterResume ? 'stopped' : 'healthy';
      world.failing = undefined;
      return Promise.resolve(handle(world.ports.shift() ?? 1));
    },
    shutdown: () => {
      calls.push('shutdown');
      return Promise.resolve(report);
    },
  };

  const controller = createIdeController({
    provider,
    editor: {
      open: (h) => {
        calls.push(`open ${String(h.port)}`);
        return Promise.resolve();
      },
      close: () => {
        calls.push('editor-close');
      },
    },
    publish: (status) => published.push(status),
    schedule: (callback, delayMs) => {
      timerId += 1;
      const id = timerId;
      timers.set(id, callback);
      delays.push(delayMs);
      return () => {
        timers.delete(id);
      };
    },
    ...(options.passDeadlineMs === undefined ? {} : { passDeadlineMs: options.passDeadlineMs }),
    supervision: {
      ...(options.runtime === 'vm'
        ? {
            runtime: 'vm' as const,
            ...(options.guestVm === undefined ? {} : { guestVm: options.guestVm }),
          }
        : {
            runtime: 'docker' as const,
            engine: {
              ping: () => {
                calls.push('ping');
                return Promise.resolve(world.engineUp);
              },
            },
          }),
      events: {
        append: (event) => {
          if (options.appendFails === true) return Promise.reject(new Error('queue full'));
          events.push(event);
          return Promise.resolve('queued');
        },
      },
      now: () => clock.now,
      random: () => 0,
      onEngineReturned: () => {
        calls.push('scan');
        return world.scanThrows ? Promise.reject(new Error('scan failed')) : Promise.resolve();
      },
      ...(options.extraProbes === undefined ? {} : { extraProbes: options.extraProbes }),
    },
  });

  await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
  published.length = 0;
  calls.length = 0;

  /** Fires the scheduled poll once, after `afterMs` of fake time, and lets it finish. */
  const poll = async (afterMs = 15 * SECOND): Promise<void> => {
    clock.now += afterMs;
    const due = [...timers.values()];
    timers.clear();
    for (const callback of due) callback();
    await flush();
  };
  const types = (type: AppEvent['type']): AppEvent[] => events.filter((e) => e.type === type);
  return {
    controller,
    world,
    clock,
    calls,
    events,
    types,
    published,
    delays,
    poll,
    hold,
    pendingTimers: (): number => timers.size,
  };
}

describe('IDE supervision: the IDE container dies (DSK-015, DSK-024, U7.6)', () => {
  it('shows one banner, emits one ENV_DEGRADED, restarts it and emits IDE_RESTARTED', async () => {
    const t = await running();
    t.world.health = 'stopped';
    await t.poll();

    expect(t.calls).toEqual(['ping', 'healthReport', 'stop', 'resume', 'open 9001']);
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
    expect(t.types('ENV_DEGRADED')[0]).toMatchObject({
      payload: { component: 'IDE', reason: 'ide-exited', detectedAt: '2026-10-06T12:00:15.000Z' },
    });
    expect(t.types('IDE_RESTARTED')).toHaveLength(1);
    expect(t.types('IDE_RESTARTED')[0]).toMatchObject({
      payload: {
        previousStartedAt: '2026-10-06T12:00:00.000Z',
        restartedAt: '2026-10-06T12:00:15.000Z',
      },
    });
    expect(t.events.map((e) => e.type)).toEqual(['ENV_DEGRADED', 'IDE_RESTARTED']);

    const banners = t.published.filter((s) => s.state === 'degraded');
    expect(banners).toHaveLength(1);
    expect(banners[0]).toMatchObject({ component: 'ide', phase: 'recovering' });
    expect(t.controller.status()).toMatchObject({
      state: 'running',
      port: 9001,
      health: 'healthy',
    });
  });

  it('never claims a reason it cannot back: the restart event carries no free text', async () => {
    const t = await running();
    t.world.health = 'stopped';
    await t.poll();
    const restarted = t.types('IDE_RESTARTED')[0];
    expect(restarted?.type === 'IDE_RESTARTED' ? restarted.payload.reason : 'x').toBeUndefined();
  });

  it('keeps polling after the restart and does not emit again while it is healthy', async () => {
    const t = await running();
    t.world.health = 'stopped';
    await t.poll();
    await t.poll();
    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
    expect(t.types('IDE_RESTARTED')).toHaveLength(1);
    expect(t.pendingTimers()).toBe(1);
  });

  it('stays degraded and tries again after its backoff when the restart itself fails', async () => {
    const t = await running();
    t.world.health = 'stopped';
    t.world.resumeError = new Error('port in use');
    await t.poll();
    expect(t.controller.status()).toMatchObject({ state: 'degraded', phase: 'recovering' });
    expect(t.types('IDE_RESTARTED')).toHaveLength(0);

    t.world.resumeError = undefined;
    await t.poll();
    expect(t.controller.status()).toMatchObject({ state: 'running' });
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
    expect(t.types('IDE_RESTARTED')).toHaveLength(1);
  });

  it('stops at the restart budget and asks the student to restart the environment', async () => {
    const t = await running();
    t.world.health = 'stopped';
    t.world.diesAfterResume = true;
    for (let i = 0; i < 6; i += 1) await t.poll(2 * SECOND);

    expect(t.calls.filter((call) => call === 'resume')).toHaveLength(3);
    expect(t.types('IDE_RESTARTED')).toHaveLength(3);
    const status = t.controller.status();
    expect(status).toMatchObject({ state: 'degraded', component: 'ide', phase: 'failed' });
    expect(status.state === 'degraded' ? status.detail : '').toMatch(/Reiniciar el entorno/);
    // No more automatic attempts, and polling goes on only to notice a manual fix.
    const resumes = t.calls.filter((call) => call === 'resume').length;
    await t.poll();
    await t.poll();
    expect(t.calls.filter((call) => call === 'resume')).toHaveLength(resumes);
  });

  it('"Restart the environment" resets the budget and brings the IDE back', async () => {
    const t = await running();
    t.world.health = 'stopped';
    t.world.diesAfterResume = true;
    for (let i = 0; i < 5; i += 1) await t.poll(2 * SECOND);
    expect(t.controller.status()).toMatchObject({ state: 'degraded', phase: 'failed' });

    t.world.diesAfterResume = false;
    const status = await t.controller.resume();
    expect(status).toMatchObject({ state: 'running', health: 'healthy' });
    expect(t.pendingTimers()).toBe(1);
    // The budget starts over: the next death is restarted again.
    t.world.health = 'stopped';
    await t.poll();
    expect(t.controller.status()).toMatchObject({ state: 'running' });
  });
});

describe('IDE supervision: "Restart the environment" while a pass is running', () => {
  it('waits for the pass in flight instead of ignoring the click', async () => {
    const t = await running();
    t.world.health = 'stopped';
    t.world.diesAfterResume = true;
    for (let i = 0; i < 5; i += 1) await t.poll(2 * SECOND);
    expect(t.controller.status()).toMatchObject({ state: 'degraded', phase: 'failed' });

    // A pass is stuck in the provider when the student clicks.
    let release: () => void = () => undefined;
    t.hold.health = new Promise<void>((resolve) => {
      release = resolve;
    });
    const pass = t.poll(2 * SECOND);
    await flush();
    t.world.diesAfterResume = false;
    const clicked = t.controller.resume();
    await flush();
    release();
    await pass;
    t.hold.health = undefined;
    expect(await clicked).toMatchObject({ state: 'running', health: 'healthy' });
  });
});

describe('IDE supervision: the editor, its gateway and its proxy', () => {
  it('recreates the IDE when the editor gateway could not be brought back after consecutive failures', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    // Single failure: does not restart immediately or emit degraded prematurely
    await t.poll();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);

    // Consecutive failures confirm unresponsiveness
    await t.poll();
    expect(t.calls).toContain('resume');
    expect(t.types('ENV_DEGRADED')[0]).toMatchObject({
      payload: { component: 'IDE', reason: 'editor-gateway-down' },
    });
    expect(t.controller.status()).toMatchObject({ state: 'running' });
  });

  it('does not restart solely because gateway health is stale when the editor itself responds successfully', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'healthy';
    // Even over multiple polls, if the editor responds successfully, do not restart
    await t.poll();
    await t.poll();
    await t.poll();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
  });

  it('requires two failures after a healthy editor probe bypasses a stale gateway report', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'healthy';

    await t.poll();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);

    t.world.editorHealth = 'unhealthy';
    await t.poll();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);

    await t.poll();
    expect(t.calls).toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
  });

  it('re-arms restart exhaustion after a confirmed healthy response', async () => {
    const t = await running();
    t.world.health = 'stopped';
    t.world.diesAfterResume = true;
    // Consume restarts until degraded/exhausted
    await t.poll(2 * SECOND);
    await t.poll(2 * SECOND);
    // Now confirmed healthy response occurs
    t.world.diesAfterResume = false;
    t.world.health = 'healthy';
    await t.poll(2 * SECOND);
    const snapshot = t.controller.supervisionSnapshot();
    // Restart budget for ide/editor should be re-armed (budget reset)
    expect(snapshot?.ide).toMatchObject({ restartsInWindow: 0 });
  });

  it('reports the IDE proxy as SERVICE', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'ide-proxy';
    await t.poll();
    expect(t.types('ENV_DEGRADED')[0]).toMatchObject({
      payload: { component: 'SERVICE', reason: 'ide-proxy-down' },
    });
    expect(t.types('IDE_RESTARTED')).toHaveLength(1);
  });

  it('waits for three silent polls before recreating a running editor that does not answer', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    await t.poll();
    await t.poll();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
    await t.poll();
    expect(t.calls).toContain('resume');
    expect(t.types('ENV_DEGRADED')[0]).toMatchObject({
      payload: { component: 'IDE', reason: 'editor-unresponsive' },
    });
  });

  it('treats an error while asking the provider as an unresponsive editor, not as a crash', async () => {
    const t = await running();
    t.world.healthReportThrows = true;
    await t.poll();
    await t.poll();
    expect(t.controller.status().state).toBe('running');
    expect(t.calls).not.toContain('resume');
  });
});

describe('IDE supervision: the Docker engine (DSK-012, DSK-015)', () => {
  it('emits exactly one ENV_DEGRADED for a five minute outage and re-checks when Docker returns', async () => {
    const t = await running();
    t.world.engineUp = false;
    for (let elapsed = 0; elapsed < 5 * 60 * SECOND; elapsed += 5 * SECOND)
      await t.poll(5 * SECOND);

    expect(
      t.types('ENV_DEGRADED').map((e) => (e.type === 'ENV_DEGRADED' ? e.payload : {})),
    ).toEqual([
      { component: 'DOCKER', reason: 'daemon-unavailable', detectedAt: '2026-10-06T12:00:10.000Z' },
    ]);
    // No container call while the engine does not answer.
    expect(t.calls.filter((call) => call !== 'ping')).toEqual([]);
    expect(t.controller.status()).toMatchObject({
      state: 'degraded',
      component: 'engine',
      phase: 'waiting',
    });
    const banner = t.controller.status();
    expect(banner.state === 'degraded' ? banner.detail : '').toMatch(/Iniciá Docker/);

    // Docker is back and the IDE survived.
    t.world.engineUp = true;
    t.calls.length = 0;
    await t.poll(5 * SECOND);
    expect(t.calls).toEqual(['ping', 'scan', 'healthReport']);
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
    expect(t.types('IDE_RESTARTED')).toHaveLength(0);
    expect(t.controller.status()).toMatchObject({ state: 'running', health: 'healthy' });
  });

  it('prepares the IDE again over the same workspace when Docker came back without it', async () => {
    const t = await running();
    t.world.engineUp = false;
    await t.poll();
    await t.poll();
    t.world.engineUp = true;
    t.world.health = 'stopped';
    t.calls.length = 0;
    await t.poll();
    // The leftover scan runs before anything is rebuilt, then the same resume path as a dead IDE.
    expect(t.calls).toEqual(['ping', 'scan', 'healthReport', 'stop', 'resume', 'open 9001']);
    expect(t.types('IDE_RESTARTED')).toHaveLength(1);
    expect(t.controller.status()).toMatchObject({ state: 'running' });
  });

  it('survives a scan that throws when the daemon returns', async () => {
    const t = await running();
    t.world.engineUp = false;
    await t.poll();
    await t.poll();
    t.world.engineUp = true;
    t.world.scanThrows = true;
    t.calls.length = 0;
    await t.poll();
    expect(t.calls).toEqual(['ping', 'scan', 'healthReport']);
    expect(t.controller.status().state).toBe('running');
  });

  it('polls faster while the engine is lost and at the normal pace otherwise', async () => {
    const t = await running();
    expect(t.delays.at(-1)).toBe(15_000);
    t.world.engineUp = false;
    await t.poll();
    await t.poll();
    expect(t.delays.at(-1)).toBe(5_000);
    t.world.engineUp = true;
    await t.poll();
    expect(t.delays.at(-1)).toBe(15_000);
  });

  it('does not call the engine a failure on one missed ping', async () => {
    const t = await running();
    t.world.engineUp = false;
    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
    expect(t.controller.status().state).toBe('running');
    t.world.engineUp = true;
    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
  });
});

describe('IDE supervision: sleep and wake (DSK-015, DSK-024)', () => {
  it('pauses the probes on suspend', async () => {
    const t = await running();
    t.controller.powerSuspended();
    expect(t.pendingTimers()).toBe(0);
    t.world.engineUp = false;
    t.world.health = 'stopped';
    await t.poll(10 * 60 * SECOND);
    expect(t.calls).toEqual([]);
  });

  it('clears gateway confirmation across sleep and wake grace', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    await t.poll();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);

    t.controller.powerSuspended();
    t.clock.now += 10 * 60 * SECOND;
    t.controller.powerResumed();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    await t.poll(31 * SECOND);
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);

    await t.poll();
    expect(t.calls).toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
  });

  it('abandons a held editor-health probe after sleep and wake invalidate its pass', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    let release: () => void = () => undefined;
    t.hold.editorHealth = new Promise<void>((resolve) => {
      release = resolve;
    });
    const polling = t.poll();
    await flush();
    expect(t.calls).toContain('editor-health');

    t.controller.powerSuspended();
    t.controller.powerResumed();
    t.clock.now += 31 * SECOND;
    t.hold.editorHealth = undefined;
    release();
    await polling;
    await flush();
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);

    await t.poll(31 * SECOND);
    expect(t.calls).not.toContain('resume');
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
  });

  it('shutdown invalidates a held second gateway editor-health probe', async () => {
    const probeCalls: string[] = [];
    const t = await running({
      extraProbes: [
        {
          component: 'toolchain-proxy',
          check: () => {
            probeCalls.push('check');
            return Promise.resolve(false);
          },
          recover: () => {
            probeCalls.push('recover');
            return Promise.resolve(true);
          },
        },
      ],
    });
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    await t.poll();
    probeCalls.length = 0;
    t.events.length = 0;
    let release: () => void = () => undefined;
    t.hold.editorHealth = new Promise<void>((resolve) => {
      release = resolve;
    });
    const polling = t.poll();
    await flush();
    expect(t.calls.filter((call) => call === 'editor-health')).toHaveLength(2);

    const shuttingDown = t.controller.shutdown();
    await flush();
    t.hold.editorHealth = undefined;
    release();
    await Promise.all([polling, shuttingDown]);

    expect(t.calls.filter((call) => call === 'resume')).toHaveLength(0);
    expect(t.calls.filter((call) => call === 'stop')).toHaveLength(0);
    expect(probeCalls).toEqual([]);
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
    expect(t.events.filter((event) => event.type === 'IDE_RESTARTED')).toHaveLength(0);
    expect(t.controller.status()).toEqual({ state: 'idle' });
  });

  it('emits nothing when the engine and the IDE answer within the grace period after the wake', async () => {
    const t = await running();
    t.controller.powerSuspended();
    t.world.engineUp = false;
    t.world.health = 'stopped';
    t.clock.now += 10 * 60 * SECOND;
    t.controller.powerResumed();
    expect(t.pendingTimers()).toBe(1);

    // Still waking up at +15 s: the probes fail but are not counted.
    await t.poll(15 * SECOND);
    expect(t.events).toEqual([]);
    expect(t.calls).not.toContain('resume');
    expect(t.controller.status().state).toBe('running');

    // Everything answers at +25 s.
    t.world.engineUp = true;
    t.world.health = 'healthy';
    await t.poll(10 * SECOND);
    expect(t.events).toEqual([]);
    expect(t.controller.status()).toMatchObject({ state: 'running' });
  });

  it('recreates the IDE and says so when it did not survive the sleep', async () => {
    const t = await running();
    t.controller.powerSuspended();
    t.clock.now += 10 * 60 * SECOND;
    t.controller.powerResumed();
    t.world.health = 'stopped';
    await t.poll(15 * SECOND);
    expect(t.events).toEqual([]);
    // Past the 30 s grace and still dead: a real outage.
    await t.poll(20 * SECOND);
    expect(t.events.map((e) => e.type)).toEqual(['ENV_DEGRADED', 'IDE_RESTARTED']);
    expect(t.controller.status()).toMatchObject({ state: 'running' });
  });

  it('keeps the grace period even if the machine suspends twice', async () => {
    const t = await running();
    t.controller.powerSuspended();
    t.controller.powerResumed();
    t.controller.powerSuspended();
    t.controller.powerResumed();
    t.world.engineUp = false;
    await t.poll(10 * SECOND);
    await t.poll(10 * SECOND);
    expect(t.events).toEqual([]);
  });

  it('does not start polling on resume when there is no running IDE', async () => {
    const t = await running();
    await t.controller.stop();
    t.controller.powerSuspended();
    t.controller.powerResumed();
    expect(t.pendingTimers()).toBe(0);
  });

  it('clears gateway confirmation failures when stopped and resumed', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    await t.poll();
    await t.controller.stop();
    await t.controller.resume();

    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
    expect(t.calls.filter((call) => call === 'resume')).toHaveLength(1);

    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
    expect(t.calls.filter((call) => call === 'resume')).toHaveLength(2);
  });

  it('clears gateway confirmation failures after close before a new launch', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    await t.poll();
    await t.controller.close();
    await t.controller.launch({ sessionId: 's2', stack: loadExampleStack() });

    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
    expect(t.calls.filter((call) => call === 'resume')).toHaveLength(0);
  });

  it('clears gateway confirmation failures during shutdown', async () => {
    const t = await running();
    t.world.health = 'unhealthy';
    t.world.failing = 'editor-gateway';
    t.world.editorHealth = 'unhealthy';
    await t.poll();
    await t.controller.shutdown();
    expect(t.controller.status()).toEqual({ state: 'idle' });
  });
});

describe('IDE supervision: never concurrent with an IDE operation', () => {
  it('skips the poll while an operation is in flight and resumes polling after it', async () => {
    const t = await running();
    let release: () => void = () => undefined;
    t.hold.stop = new Promise<void>((resolve) => {
      release = resolve;
    });
    const stopping = t.controller.stop();
    await flush();
    t.world.health = 'stopped';
    t.calls.length = 0;
    await t.poll();
    expect(t.calls).toEqual([]);
    release();
    await stopping;
    expect(t.controller.status()).toEqual({ state: 'stopped' });
    expect(t.pendingTimers()).toBe(0);
  });

  it('does not touch a stopped IDE: the student stopped it on purpose', async () => {
    const t = await running();
    await t.controller.stop();
    t.world.health = 'stopped';
    await t.poll();
    expect(t.events).toEqual([]);
  });
});

describe('IDE supervision: a pass has a deadline (review P2-5)', () => {
  it('abandons a pass that never ends, counts it unhealthy and releases the single flight', async () => {
    const t = await running({ passDeadlineMs: 60 * SECOND });
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    try {
      let answer: () => void = () => undefined;
      // The provider never answers the health report: the pass would hold the flight for good.
      t.hold.health = new Promise<void>((resolve) => {
        answer = resolve;
      });
      await t.poll();
      expect(t.calls).toEqual(['ping', 'healthReport']);
      expect(t.pendingTimers()).toBe(0);

      await vi.advanceTimersByTimeAsync(59 * SECOND);
      await flush();
      expect(t.pendingTimers()).toBe(0);

      await vi.advanceTimersByTimeAsync(2 * SECOND);
      await flush();
      // The pass ended and the next one is scheduled. One timeout is one failed probe of the editor, and
      // the policy confirms a dead editor only after three, so nothing is announced or restarted yet.
      expect(t.pendingTimers()).toBe(1);
      expect(t.types('ENV_DEGRADED')).toHaveLength(0);

      // The abandoned pass wakes up late: it must not act (no restart) on its stale view.
      answer();
      await flush();
      expect(t.calls).toEqual(['ping', 'healthReport']);

      // The single flight is free: a student operation is not queued behind the dead pass.
      t.hold.health = undefined;
      await t.controller.stop();
      expect(t.calls).toContain('stop');
    } finally {
      vi.useRealTimers();
    }
  });

  it('treats repeated timeouts as an unhealthy editor: announces it and restarts the IDE', async () => {
    const t = await running({ passDeadlineMs: 60 * SECOND });
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    try {
      t.hold.health = new Promise<void>(() => undefined);
      for (let pass = 0; pass < 3; pass += 1) {
        await t.poll();
        await vi.advanceTimersByTimeAsync(61 * SECOND);
        await flush();
      }
      expect(t.types('ENV_DEGRADED')).toHaveLength(1);
      expect(t.calls).toContain('resume');
      expect(t.types('IDE_RESTARTED')).toHaveLength(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('does not wait for the deadline when the pass ends in time', async () => {
    const t = await running({ passDeadlineMs: 60 * SECOND });
    await t.poll();
    expect(t.calls).toEqual(['ping', 'healthReport']);
    expect(t.pendingTimers()).toBe(1);
    expect(t.types('ENV_DEGRADED')).toHaveLength(0);
  });

  it('supervises a healthy VM guest and never emits Docker wording', async () => {
    const guestVm: GuestVmPort = {
      start: () => Promise.resolve({ vmId: 'vm-s1', sessionId: 's1' }),
      stop: () => Promise.resolve(),
      health: (vmId) => {
        expect(vmId).toBe('vm-s1');
        return Promise.resolve('healthy');
      },
      channel: () => {
        throw new Error('unused');
      },
    };
    const t = await running({ runtime: 'vm', guestVm });
    await t.poll();
    expect(t.controller.status()).toMatchObject({ state: 'running', health: 'healthy' });
    expect(t.calls).not.toContain('ping');
    expect(JSON.stringify(t.published)).not.toContain('Docker');
  });
});

describe('IDE supervision: the proxy of the toolchains', () => {
  const probe = (state: { ok: boolean; recovered: number }): ComponentProbe => ({
    component: 'toolchain-proxy',
    check: () => Promise.resolve(state.ok),
    recover: () => {
      state.recovered += 1;
      state.ok = true;
      return Promise.resolve(true);
    },
  });

  it('emits one ENV_DEGRADED{TOOLCHAIN}, recovers it and leaves the IDE status alone', async () => {
    const state = { ok: false, recovered: 0 };
    const t = await running({ extraProbes: [probe(state)] });
    await t.poll();
    expect(t.types('ENV_DEGRADED')[0]).toMatchObject({
      payload: { component: 'TOOLCHAIN', reason: 'toolchain-proxy-down' },
    });
    expect(state.recovered).toBe(1);
    expect(t.types('IDE_RESTARTED')).toHaveLength(0);
    expect(t.published.filter((s) => s.state === 'degraded')).toEqual([]);
    expect(t.controller.status()).toMatchObject({ state: 'running' });
    await t.poll();
    expect(t.types('ENV_DEGRADED')).toHaveLength(1);
  });

  it('is not probed while the engine is lost', async () => {
    const checks: number[] = [];
    const t = await running({
      extraProbes: [
        {
          component: 'toolchain-proxy',
          check: () => {
            checks.push(1);
            return Promise.resolve(true);
          },
          recover: () => Promise.resolve(true),
        },
      ],
    });
    t.world.engineUp = false;
    await t.poll();
    await t.poll();
    expect(checks).toEqual([]);
  });
});

describe('IDE supervision: robustness', () => {
  it('restarts the IDE even when the event queue refuses the events', async () => {
    const t = await running({ appendFails: true });
    t.world.health = 'stopped';
    await t.poll();
    expect(t.calls).toContain('resume');
    expect(t.controller.status()).toMatchObject({ state: 'running' });
  });

  it('is off without supervision dependencies: the unsupervised poll keeps its behaviour', async () => {
    const polls: number[] = [];
    const controller = createIdeController({
      provider: {
        start: () => Promise.resolve(handle(1)),
        prepare: () => Promise.reject(new Error('unused')),
        launch: () => Promise.resolve(handle(1)),
        health: () => Promise.resolve('healthy'),
        healthReport: () => {
          polls.push(1);
          return Promise.resolve({ health: 'stopped' as const });
        },
        stop: () => Promise.resolve(),
        resume: () => Promise.reject(new Error('must not resume')),
        shutdown: () => Promise.resolve(report),
      },
      editor: { open: () => Promise.resolve(), close: () => undefined },
      publish: () => undefined,
      schedule: (callback) => {
        setImmediate(callback);
        return () => undefined;
      },
    });
    await controller.launch({ sessionId: 's1', stack: loadExampleStack() });
    await flush();
    await flush();
    expect(controller.status().state).toBe('error');
  });

  it('exposes the supervision state for diagnostics', async () => {
    const t = await running();
    t.world.health = 'stopped';
    t.world.diesAfterResume = true;
    await t.poll();
    const snapshot = t.controller.supervisionSnapshot();
    expect(snapshot?.ide).toMatchObject({ restartsInWindow: 1 });
    expect(snapshot?.engine).toMatchObject({ phase: 'healthy' });
  });
});
