/**
 * Runtime supervision against a REAL Docker daemon (DSK-015, DSK-024, U7.6): the container that plays
 * the IDE is killed with `docker kill` and the supervisor must notice it, report it once, start it
 * again and, when it keeps dying, stop at the restart budget. It skips cleanly without a daemon (CI
 * has none): run it with `TPI_SKIP_IMAGE_BUILD=1 npm run test:integration -- ide-supervision`.
 *
 * Daemon loss is NOT simulated here: stopping Docker is never done from a test (the unit tests cover
 * it with fakes). Safety: everything this file creates is named `tpirs<random>-...` and labelled with
 * a throwaway session; teardown force-removes exactly those containers and nothing else.
 */
import { randomBytes } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { sessionLabels, type AppEvent, type IdeHandle, type IdeProviderPort } from '@tpi/core';
import { createDockerEngine } from './adapters/docker-engine';
import { createDockerProbe } from './adapters/docker-probe';
import { runCommand } from './adapters/exec';
import { docker } from '../../scripts/support/docker-cli';
import { createIdeController } from './ide-controller';
import { loadExampleStack } from './example-stack';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
/** A small image that is already on the machine: the test never pulls. */
const IMAGE = 'alpine:latest';
const hasImage =
  reachable && (await runCommand('docker', ['image', 'inspect', IMAGE])).exitCode === 0;
if (!reachable)
  console.warn('[integration] No Docker daemon reachable: skipping supervision tests.');
else if (!hasImage)
  console.warn(`[integration] ${IMAGE} is not local: skipping supervision tests.`);

const run = `tpirs${randomBytes(3).toString('hex')}`;
const sessionId = `${run}-s`;
const containerName = `${run}-ide`;
const engine = createDockerEngine(deps);

const sleep = (ms: number): Promise<void> => new Promise((resolve) => setTimeout(resolve, ms));

async function waitFor(
  what: string,
  condition: () => boolean | Promise<boolean>,
  timeoutMs = 30_000,
): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (!(await condition())) {
    if (Date.now() > deadline) throw new Error(`Timed out waiting for ${what}`);
    await sleep(100);
  }
}

async function isRunning(): Promise<boolean> {
  const result = await runCommand('docker', [
    'inspect',
    '--format',
    '{{.State.Running}}',
    containerName,
  ]);
  return result.exitCode === 0 && new TextDecoder().decode(result.stdout).trim() === 'true';
}

/** The IDE of this test is a long-sleeping container; a "restart" is a fresh one with the same name. */
function containerProvider(): IdeProviderPort & { starts: () => number } {
  let started = 0;
  const handle = (): IdeHandle => ({
    sessionId,
    containerId: containerName,
    url: 'http://127.0.0.1:1/',
    port: 1,
    secret: 'unused',
  });
  const create = async (): Promise<IdeHandle> => {
    await runCommand('docker', ['rm', '-f', containerName]);
    const labels = Object.entries(sessionLabels(sessionId)).flatMap(([k, v]) => [
      '--label',
      `${k}=${v}`,
    ]);
    await docker('run', '-d', '--name', containerName, ...labels, IMAGE, 'sleep', '600');
    started += 1;
    return handle();
  };
  return {
    starts: () => started,
    start: () => create(),
    prepare: () => Promise.reject(new Error('unused')),
    launch: () => create(),
    health: async () => ((await isRunning()) ? 'healthy' : 'stopped'),
    async healthReport() {
      // The real engine decides: the container is looked at through the adapter of the app.
      try {
        const info = await engine.inspectContainer(containerName);
        return { health: info.state === 'running' ? 'healthy' : 'stopped' };
      } catch {
        return { health: 'stopped' };
      }
    },
    stop: async () => {
      await runCommand('docker', ['rm', '-f', containerName]);
    },
    resume: () => create(),
    shutdown: async () => {
      await runCommand('docker', ['rm', '-f', containerName]);
      return {
        sessionId,
        removed: { containers: [containerName], networks: [], volumes: [] },
        preservedVolumes: [],
        failures: [],
      };
    },
  };
}

describe.skipIf(!hasImage)('IDE supervision against a real daemon (docker kill)', () => {
  const events: AppEvent[] = [];
  const provider = containerProvider();
  const controller = createIdeController({
    provider,
    editor: { open: () => Promise.resolve(), close: () => undefined },
    publish: () => undefined,
    schedule: (callback, delayMs) => {
      const timer = setTimeout(callback, delayMs);
      return () => {
        clearTimeout(timer);
      };
    },
    healthIntervalMs: 400,
    supervision: {
      engine: createDockerProbe(deps),
      events: {
        append: (event) => {
          events.push(event);
          return Promise.resolve('queued');
        },
      },
      now: () => Date.now(),
      // No jitter: the test must not wait for a backoff.
      random: () => 0,
    },
  });

  beforeAll(async () => {
    const result = await controller.launch({ sessionId, stack: loadExampleStack() });
    expect(result.status.state).toBe('running');
    expect(await isRunning()).toBe(true);
  });

  afterAll(async () => {
    await controller.shutdown();
    // Only what this file created, by its unique name.
    await runCommand('docker', ['rm', '-f', containerName]);
  });

  it('notices a killed container, reports it once, starts it again and says so', async () => {
    await docker('kill', containerName);
    await waitFor('IDE_RESTARTED', () => events.some((e) => e.type === 'IDE_RESTARTED'));

    expect(events.filter((e) => e.type === 'ENV_DEGRADED')).toHaveLength(1);
    expect(events.find((e) => e.type === 'ENV_DEGRADED')).toMatchObject({
      payload: { component: 'IDE', reason: 'ide-exited' },
    });
    expect(events.filter((e) => e.type === 'IDE_RESTARTED')).toHaveLength(1);
    expect(await isRunning()).toBe(true);
    await waitFor('running status', () => controller.status().state === 'running');
  });

  it('stops restarting a container that keeps dying and asks for a manual restart', async () => {
    // Two more deaths use the rest of the budget (3 restarts in 10 minutes), the next one is refused.
    for (let death = 0; death < 3; death += 1) {
      const before = provider.starts();
      await waitFor('a running container', isRunning);
      await docker('kill', containerName);
      if (death < 2) await waitFor('a restart', () => provider.starts() > before);
    }
    await waitFor('the failed state', () => {
      const status = controller.status();
      return status.state === 'degraded' && status.phase === 'failed';
    });
    expect(events.filter((e) => e.type === 'IDE_RESTARTED')).toHaveLength(3);

    // No further automatic attempt while it stays failed.
    const starts = provider.starts();
    await sleep(1_500);
    expect(provider.starts()).toBe(starts);
  });

  it('"Restart the environment" brings it back and resets the budget', async () => {
    const status = await controller.resume();
    expect(status.state).toBe('running');
    expect(await isRunning()).toBe(true);
  });
});
