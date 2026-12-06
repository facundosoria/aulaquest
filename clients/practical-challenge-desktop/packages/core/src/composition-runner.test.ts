import { describe, expect, it, vi } from 'vitest';
import { parseStack, type Stack } from '@tpi/contracts';
import { createCancellationToken } from './cancellation';
import {
  createCompositionRunner,
  stackHasServers,
  type CompositionResult,
} from './composition-runner';
import type { ReadinessProbePort } from './ports/readiness-probe';
import type {
  PublishedPort,
  ToolchainExecution,
  ToolchainExecutorPort,
  ToolchainOutcome,
  ToolchainRunSpec,
} from './ports/toolchain-executor';
import { createRunnerService } from './runner-service';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };

type Mutable = Record<string, unknown>;

const component = (alias: string, extra: Mutable = {}): Mutable => ({
  alias,
  image: `maven@${DIGEST}`,
  workdir: `/workspace/components/${alias}`,
  kinds: ['RUN'],
  runnerProfile: 'maven',
  component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
  limits,
  ...extra,
});

const portOf = (alias: string, containerPort: number, hostPort?: number): Mutable => ({
  name: alias,
  containerPort,
  ...(hostPort === undefined ? {} : { hostPort }),
  protocol: 'tcp',
  toolchain: alias,
});

/**
 * `api` <- `web` (browser dev server, the preview), and an unrelated `admin` backend. `api` and
 * `admin` are HTTP services; `web` waits for `api`.
 */
function composition(edit: (toolchains: Mutable[], ports: Mutable[]) => void = () => undefined) {
  const toolchains = [
    component('api', { readiness: { kind: 'TCP', timeoutSec: 2 } }),
    component('web', {
      image: `node@${DIGEST}`,
      runnerProfile: 'node',
      component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
      dependsOn: [{ componentId: 'api' }],
    }),
    component('admin'),
  ];
  const ports = [
    portOf('api', 8080, 18080),
    portOf('web', 4200, 14200),
    portOf('admin', 9090, 19090),
  ];
  edit(toolchains, ports);
  const parsed = parseStack({ schemaVersion: 2, toolchains, ports });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
}

class FakeExecution implements ToolchainExecution {
  readonly finished: Promise<ToolchainOutcome>;
  readonly kill = vi.fn(() => {
    this.end(137);
    return Promise.resolve();
  });
  private resolve!: (outcome: ToolchainOutcome) => void;
  constructor(
    readonly spec: ToolchainRunSpec,
    readonly published: readonly PublishedPort[],
  ) {
    this.finished = new Promise((resolve) => {
      this.resolve = resolve;
    });
  }
  end(exitCode: number): void {
    this.resolve({ exitCode, oomKilled: false });
  }
  publishedPorts(): Promise<readonly PublishedPort[]> {
    return Promise.resolve(this.published);
  }
}

const flush = async (): Promise<void> => {
  for (let i = 0; i < 40; i += 1) await Promise.resolve();
};

function deferredReadiness() {
  let resolve!: (ready: boolean) => void;
  const promise = new Promise<boolean>((settle) => {
    resolve = settle;
  });
  return { promise, resolve };
}

function setup(
  stack: Stack,
  options: { published?: readonly PublishedPort[]; check?: ReadinessProbePort['check'] } = {},
) {
  const executions: FakeExecution[] = [];
  // `web`, `admin` and the AUTO port listen at once; `api` (2 s TCP readiness) answers when a test says so.
  const answers = new Map<number, boolean>([
    [14200, true],
    [19090, true],
    [49152, true],
  ]);
  const probe = vi.fn<ReadinessProbePort['check']>(
    options.check ?? ((hostPort) => Promise.resolve(answers.get(hostPort) ?? false)),
  );
  const executor: ToolchainExecutorPort = {
    start: (spec) => {
      const execution = new FakeExecution(spec, options.published ?? []);
      executions.push(execution);
      return Promise.resolve(execution);
    },
  };
  let now = 1_000;
  const tasks: { at: number; callback: () => void }[] = [];
  let counter = 0;
  const runner = createRunnerService({
    sessionId: 'sess1',
    stack,
    workspaceRoot: '/workspace',
    executor,
    readiness: { check: probe },
    clock: { monotonicMs: () => now },
    schedule: (callback, delayMs) => {
      const task = { at: now + delayMs, callback };
      tasks.push(task);
      return () => {
        tasks.splice(tasks.indexOf(task), 1);
      };
    },
    newRunId: () => `run-${String((counter += 1))}`,
    onRunEvent: () => undefined,
  });
  const caller = createCompositionRunner({ stack, workspaceRoot: '/workspace', runner });
  const commands = Object.fromEntries(
    stack.toolchains.map((toolchain) => [toolchain.alias, ['start', toolchain.alias]]),
  );
  return {
    caller,
    runner,
    executions,
    probe,
    answers,
    commands,
    aliases: () => executions.map((execution) => execution.spec.toolchain.alias),
    tick: async (ms: number) => {
      now += ms;
      for (const task of tasks.filter((t) => t.at <= now)) {
        tasks.splice(tasks.indexOf(task), 1);
        task.callback();
      }
      await flush();
    },
  };
}

async function started(promise: ReturnType<ReturnType<typeof setup>['caller']['start']>) {
  const result = await promise;
  if (!result.ok) throw new Error(result.error.message);
  return result.value;
}

const without = (commands: Record<string, string[]>, alias: string): Record<string, string[]> =>
  Object.fromEntries(Object.entries(commands).filter(([key]) => key !== alias));

const outcomes = (result: CompositionResult): Record<string, string> =>
  Object.fromEntries(result.components.map((entry) => [entry.alias, entry.outcome]));

describe('composition caller', () => {
  it('starts components in dependency order and waits for readiness before a dependent', async () => {
    const h = setup(composition());
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    // The unrelated backend starts while `web` still waits for `api`.
    expect(h.aliases()).toEqual(['api', 'admin']);
    h.answers.set(18080, true);
    await h.tick(500);
    const result = await started(pending);
    expect(h.aliases()).toEqual(['api', 'admin', 'web']);
    expect(result.status).toBe('ready');
    expect(outcomes(result)).toEqual({ api: 'ready', web: 'ready', admin: 'ready' });
    expect(h.executions[0]?.spec.command).toEqual(['start', 'api']);
    expect(h.executions[0]?.spec.workdir).toBe('/workspace/components/api');
  });

  it('reports host ports, internal endpoints and the Edge preview of the ready components', async () => {
    const h = setup(composition());
    h.answers.set(18080, true);
    const result = await started(h.caller.start({ commands: h.commands }));
    expect(result.components.find((entry) => entry.alias === 'web')?.ports).toEqual([
      { containerPort: 4200, hostPort: 14200 },
    ]);
    expect(result.internal).toEqual([
      { alias: 'api', containerPort: 8080 },
      { alias: 'web', containerPort: 4200 },
      { alias: 'admin', containerPort: 9090 },
    ]);
    expect(result.previews).toEqual([{ alias: 'web', containerPort: 4200, hostPort: 14200 }]);
  });

  it('reports the port the engine allocated for a host_publication AUTO component', async () => {
    const stack = composition((toolchains, ports) => {
      toolchains[2] = component('admin', { hostPublication: 'AUTO' });
      ports[2] = portOf('admin', 9090);
    });
    const h = setup(stack, { published: [{ containerPort: 9090, hostPort: 49152 }] });
    h.answers.set(18080, true);
    const result = await started(h.caller.start({ commands: h.commands }));
    expect(result.components.find((entry) => entry.alias === 'admin')?.ports).toEqual([
      { containerPort: 9090, hostPort: 49152 },
    ]);
  });

  it('keeps the unrelated components going when one fails, and reports each one', async () => {
    const h = setup(composition());
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    // `api` never answers its probe: it times out (2 s), its dependent is skipped.
    await h.tick(1_500);
    await h.tick(1_500);
    const result = await started(pending);
    expect(result.status).toBe('partial');
    expect(outcomes(result)).toEqual({ api: 'failed', web: 'skipped', admin: 'ready' });
    const api = result.components.find((entry) => entry.alias === 'api');
    expect(api?.reasonCode).toBe('not-ready');
    expect(api?.ports).toEqual([]);
    const web = result.components.find((entry) => entry.alias === 'web');
    expect(web?.reasonCode).toBe('dependency-not-ready');
    expect(web?.runId).toBeUndefined();
    // The component that never got ready does not linger, and `web` was never started.
    expect(h.executions[0]?.kill).toHaveBeenCalled();
    expect(h.aliases()).toEqual(['api', 'admin']);
    // The preview component is not ready: there is no preview, and the internal view omits it.
    expect(result.previews).toEqual([]);
    expect(result.internal).toEqual([{ alias: 'admin', containerPort: 9090 }]);
  });

  it('reports a component that ends before it is ready as exited', async () => {
    const h = setup(composition());
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    h.executions[0]?.end(1);
    await flush();
    const result = await started(pending);
    const api = result.components.find((entry) => entry.alias === 'api');
    expect(api?.outcome).toBe('failed');
    expect(api?.reasonCode).toBe('exited');
    expect(outcomes(result).web).toBe('skipped');
  });

  it('reports a component the Runner refuses, without starting the ones that need it', async () => {
    const h = setup(composition());
    h.answers.set(18080, true);
    await started(h.caller.start({ commands: h.commands }));
    // The same servers are still running: a second start is refused per component, not thrown.
    const second = await started(h.caller.start({ commands: h.commands }));
    expect(second.status).toBe('failed');
    expect(second.components.every((entry) => entry.reasonCode !== undefined)).toBe(true);
    expect(second.components[0]?.reasonCode).toBe('rejected');
    expect(h.executions).toHaveLength(3);
  });

  it('stops what it started and starts nothing else when the caller aborts', async () => {
    const h = setup(composition());
    h.answers.set(19090, false);
    const signal = createCancellationToken();
    const pending = h.caller.start({ commands: h.commands, signal });
    await flush();
    signal.abort();
    await flush();
    const result = await started(pending);
    expect(result.status).toBe('cancelled');
    expect(outcomes(result)).toEqual({ api: 'cancelled', web: 'cancelled', admin: 'cancelled' });
    expect(h.executions[0]?.kill).toHaveBeenCalled();
    expect(h.aliases()).toEqual(['api', 'admin']);
  });
});

describe('composition caller concurrent readiness', () => {
  const controlled = (stack = composition()) => {
    const api = deferredReadiness();
    const admin = deferredReadiness();
    const h = setup(stack, {
      check: (port) => {
        if (port === 18080) return api.promise;
        if (port === 19090) return admin.promise;
        return Promise.resolve(true);
      },
    });
    const submit = vi.spyOn(h.runner, 'submit');
    return { ...h, api, admin, submit };
  };

  it('submits independent backends before either is ready and reports topological rather than completion order', async () => {
    const h = controlled();
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    expect(h.submit.mock.calls.map(([request]) => (request as { alias: string }).alias)).toEqual([
      'api',
      'admin',
    ]);
    expect(h.probe.mock.calls.map(([port]) => port)).toEqual([18080, 19090]);

    // Finish the later root first; the final report must not follow completion order.
    h.admin.resolve(true);
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    h.api.resolve(true);
    const result = await started(pending);
    expect(h.aliases()).toEqual(['api', 'admin', 'web']);
    expect(result.components.map((entry) => entry.alias)).toEqual(['api', 'web', 'admin']);
    expect(result.internal.map((entry) => entry.alias)).toEqual(['api', 'web', 'admin']);
    expect(result.status).toBe('ready');
    await h.caller.stop();
  });

  it.each(['api', 'admin'] as const)(
    'waits for both backends when %s becomes ready first',
    async (first) => {
      const h = controlled(
        composition((toolchains) => {
          toolchains[1] = {
            ...toolchains[1],
            dependsOn: [{ componentId: 'api' }, { componentId: 'admin' }],
          };
        }),
      );
      const pending = h.caller.start({ commands: h.commands });
      await flush();
      expect(h.aliases()).toEqual(['api', 'admin']);
      h[first].resolve(true);
      await flush();
      expect(h.submit).toHaveBeenCalledTimes(2);
      expect(h.aliases()).toEqual(['api', 'admin']);
      h[first === 'api' ? 'admin' : 'api'].resolve(true);
      const result = await started(pending);
      expect(h.aliases()).toEqual(['api', 'admin', 'web']);
      expect(result.components.map((entry) => entry.alias)).toEqual(['api', 'admin', 'web']);
      expect(result.status).toBe('ready');
      await h.caller.stop();
    },
  );

  it('starts the fast branch dependent without waiting for an unrelated slow root', async () => {
    const h = controlled(
      composition((toolchains) => {
        toolchains[1] = { ...toolchains[1], dependsOn: [{ componentId: 'admin' }] };
      }),
    );
    let settled = false;
    const pending = h.caller.start({ commands: h.commands }).then((result) => {
      settled = true;
      return result;
    });
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    h.admin.resolve(true);
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin', 'web']);
    expect(settled).toBe(false);
    h.api.resolve(true);
    expect((await started(pending)).status).toBe('ready');
    await h.caller.stop();
  });

  it('skips only the failed branch descendants while an independent branch progresses', async () => {
    const h = controlled(
      composition((toolchains, ports) => {
        toolchains.push(
          component('leaf', { dependsOn: [{ componentId: 'web' }] }),
          component('worker', { dependsOn: [{ componentId: 'admin' }] }),
        );
        ports.push(portOf('leaf', 8081, 18081), portOf('worker', 8082, 18082));
      }),
    );
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    h.executions.find((execution) => execution.spec.toolchain.alias === 'api')?.end(1);
    await flush();
    h.admin.resolve(true);
    const result = await started(pending);
    expect(h.aliases()).toEqual(['api', 'admin', 'worker']);
    expect(outcomes(result)).toEqual({
      api: 'failed',
      web: 'skipped',
      admin: 'ready',
      leaf: 'skipped',
      worker: 'ready',
    });
    expect(result.status).toBe('partial');
    expect(result.components.find((entry) => entry.alias === 'api')?.reasonCode).toBe('exited');
    for (const alias of ['web', 'leaf']) {
      expect(result.components.find((entry) => entry.alias === alias)).toMatchObject({
        outcome: 'skipped',
        reasonCode: 'dependency-not-ready',
        ports: [],
      });
      expect(result.components.find((entry) => entry.alias === alias)?.runId).toBeUndefined();
    }
    h.api.resolve(true);
    await flush();
    expect(h.submit).toHaveBeenCalledTimes(3);
    await h.caller.stop();
  });

  it.each(['abort', 'stop'] as const)(
    '%s settles all concurrent handles and never submits after cancellation',
    async (mode) => {
      const h = controlled();
      const signal = createCancellationToken();
      const pending = h.caller.start({ commands: h.commands, signal });
      await flush();
      expect(h.aliases()).toEqual(['api', 'admin']);
      if (mode === 'abort') signal.abort();
      else await expect(h.caller.stop()).resolves.toEqual({ stopped: ['api', 'admin'] });
      const result = await started(pending);
      expect(result.status).toBe('cancelled');
      expect(outcomes(result)).toEqual({ api: 'cancelled', web: 'cancelled', admin: 'cancelled' });
      expect(result.components.map((entry) => entry.alias)).toEqual(['api', 'web', 'admin']);
      for (const execution of h.executions) expect(execution.kill).toHaveBeenCalledTimes(1);
      expect(h.runner.activeRuns()).toBe(0);

      // A probe that answers after teardown cannot revive a dependent or create another handle.
      h.api.resolve(true);
      h.admin.resolve(true);
      await flush();
      expect(h.submit).toHaveBeenCalledTimes(2);
      expect(h.aliases()).toEqual(['api', 'admin']);
      await expect(h.caller.stop()).resolves.toEqual({ stopped: [] });
    },
  );
  it.each(['abort', 'stop'] as const)(
    '%s waits for an already-ready root to finish while another root is still starting',
    async (mode) => {
      const h = controlled();
      const signal = createCancellationToken();
      let startSettled = false;
      const pending = h.caller.start({ commands: h.commands, signal }).then((result) => {
        startSettled = true;
        return result;
      });
      await flush();
      h.admin.resolve(true);
      await flush();
      const admin = h.executions.find((execution) => execution.spec.toolchain.alias === 'admin');
      if (admin === undefined) throw new Error('The independent backend was not started.');
      await expect(h.runner.get(admin.spec.runId)?.ready).resolves.toBe(true);
      expect(h.submit).toHaveBeenCalledTimes(2);

      // Readiness is not process completion: keep this ready root alive during teardown.
      const allowExit = deferredReadiness();
      admin.kill.mockImplementation(async () => {
        await allowExit.promise;
        admin.end(137);
      });
      let stopSettled = false;
      const stopping =
        mode === 'stop'
          ? h.caller.stop().then((result) => {
              stopSettled = true;
              return result;
            })
          : undefined;
      if (mode === 'abort') signal.abort();
      await flush();
      expect(admin.kill).toHaveBeenCalledTimes(1);
      expect(startSettled).toBe(false);
      expect(stopSettled).toBe(false);
      expect(h.submit).toHaveBeenCalledTimes(2);

      allowExit.resolve(true);
      expect((await started(pending)).status).toBe('cancelled');
      if (stopping !== undefined) {
        await expect(stopping).resolves.toEqual({ stopped: ['api', 'admin'] });
      }
      expect(h.runner.activeRuns()).toBe(0);
      expect(h.runner.list().every((run) => run.terminatedBy === 'CANCELLED')).toBe(true);
      h.api.resolve(true);
      await flush();
      expect(h.submit).toHaveBeenCalledTimes(2);
      expect(h.aliases()).toEqual(['api', 'admin']);
      await expect(h.caller.stop()).resolves.toEqual({ stopped: [] });
    },
  );
});

describe('composition caller readiness and dependency kinds', () => {
  it('runs an HTTP_SERVICE as a server on its alias, and only calls it ready once its port answers', async () => {
    const h = setup(composition());
    h.answers.set(18080, true);
    h.answers.set(19090, false);
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    expect(
      h.executions.find((execution) => execution.spec.toolchain.alias === 'admin')?.spec
        .networkAlias,
    ).toBe('admin');
    // `admin` declares no readiness: its container running is not enough.
    await h.tick(300_000);
    const result = await started(pending);
    const admin = result.components.find((entry) => entry.alias === 'admin');
    expect(admin).toMatchObject({ outcome: 'failed', reasonCode: 'not-ready', ports: [] });
    expect(h.probe).toHaveBeenCalledWith(19090, { kind: 'TCP', timeoutSec: 300 });
    expect(result.status).toBe('partial');
  });

  it('skips the dependent of an HTTP_API whose target never got ready', async () => {
    const h = setup(
      composition((toolchains) => {
        toolchains[1] = {
          ...toolchains[1],
          dependsOn: [{ componentId: 'api', kind: 'HTTP_API', proxyPrefix: '/api' }],
        };
      }),
    );
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    await h.tick(1_500);
    await h.tick(1_500);
    const result = await started(pending);
    expect(outcomes(result)).toEqual({ api: 'failed', web: 'skipped', admin: 'ready' });
  });

  it('starts the dependent of a START_AFTER on a CONSOLE component: nothing to wait for', async () => {
    const stack = composition((toolchains) => {
      toolchains.push(component('batch', { component: { function: 'BACKEND', mode: 'CONSOLE' } }));
      toolchains[2] = component('admin', {
        dependsOn: [{ componentId: 'batch', kind: 'START_AFTER' }],
      });
    });
    const h = setup(stack);
    h.answers.set(18080, true);
    const result = await started(h.caller.start({ commands: without(h.commands, 'batch') }));
    expect(outcomes(result)).toEqual({ api: 'ready', web: 'ready', admin: 'ready' });
  });
});

describe('composition caller teardown', () => {
  it('stops every run a start left up and reports their aliases', async () => {
    const h = setup(composition());
    h.answers.set(18080, true);
    await started(h.caller.start({ commands: h.commands }));
    const stopped = await h.caller.stop();
    expect(stopped.stopped).toEqual(['api', 'admin', 'web']);
    for (const execution of h.executions) expect(execution.kill).toHaveBeenCalled();
    expect(h.runner.activeRuns()).toBe(0);
    // Nothing is left to stop.
    await expect(h.caller.stop()).resolves.toEqual({ stopped: [] });
  });

  it('tears down a partial start: the ready ones stop, the failed one was already stopped', async () => {
    const h = setup(composition());
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    await h.tick(1_500);
    await h.tick(1_500);
    expect((await started(pending)).status).toBe('partial');
    expect((await h.caller.stop()).stopped).toEqual(['admin']);
    expect(h.runner.activeRuns()).toBe(0);
  });

  it('aborts a start in flight: it starts nothing else and settles before stop resolves', async () => {
    const h = setup(composition());
    h.answers.set(19090, false);
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    const stopped = await h.caller.stop();
    expect(stopped.stopped).toEqual(['api', 'admin']);
    const result = await started(pending);
    expect(result.status).toBe('cancelled');
    expect(outcomes(result)).toEqual({ api: 'cancelled', web: 'cancelled', admin: 'cancelled' });
    expect(h.aliases()).toEqual(['api', 'admin']);
  });

  it('refuses a second start while one is still in flight', async () => {
    const h = setup(composition());
    const first = h.caller.start({ commands: h.commands });
    await flush();
    const second = await h.caller.start({ commands: h.commands });
    expect(second.ok).toBe(false);
    if (!second.ok) expect(second.error.code).toBe('in-progress');
    await h.caller.stop();
    await first;
  });

  it('refuses a signal that is not a cancellation token (e.g. one cloned over IPC)', async () => {
    const h = setup(composition());
    const result = await h.caller.start({ commands: h.commands, signal: { aborted: false } });
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.error.code).toBe('invalid-request');
    expect(h.executions).toHaveLength(0);
  });
});

describe('composition caller validation', () => {
  const rejects = async (
    h: ReturnType<typeof setup>,
    input: unknown,
    code: string,
  ): Promise<void> => {
    const result = await h.caller.start(input);
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.error.code).toBe(code);
    expect(h.executions).toHaveLength(0);
  };

  it('refuses a v1 stack: it has no component roles', async () => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias: 'maven',
          image: `maven@${DIGEST}`,
          workdir: '/workspace',
          kinds: ['RUN'],
          limits,
        },
      ],
    });
    if (!parsed.ok) throw new Error('bad fixture');
    const h = setup(parsed.value);
    await rejects(h, { commands: { maven: ['mvn'] } }, 'unsupported-stack');
  });

  it('refuses anything but a commands object, and unknown fields', async () => {
    const h = setup(composition());
    await rejects(h, null, 'invalid-request');
    await rejects(h, { commands: [] }, 'invalid-request');
    await rejects(h, { commands: h.commands, shell: 'sh' }, 'invalid-request');
    await rejects(h, { commands: h.commands, image: 'node:20' }, 'invalid-request');
  });

  it('refuses a component the stack does not declare as a server, before starting any', async () => {
    const h = setup(composition());
    await rejects(h, { commands: { ...h.commands, ghost: ['x'] } }, 'unknown-component');
    await rejects(h, { commands: { ...h.commands, 'node:20': ['x'] } }, 'unknown-component');
  });

  it('refuses a missing or invalid command, before starting any', async () => {
    const h = setup(composition());
    const withoutAdmin = without(h.commands, 'admin');
    await rejects(h, { commands: withoutAdmin }, 'missing-command');
    await rejects(h, { commands: { ...h.commands, admin: [] } }, 'invalid-command');
    await rejects(h, { commands: { ...h.commands, admin: [''] } }, 'invalid-command');
    await rejects(h, { commands: { ...h.commands, admin: ['ok', 7] } }, 'invalid-command');
  });

  it('matches command overrides by alias without changing the persisted role', async () => {
    const h = setup(composition());
    const result = h.caller.start({
      commands: Object.fromEntries(
        Object.entries(h.commands).map(([alias, command]) => [alias.toUpperCase(), command]),
      ),
    });
    await h.tick(0);
    h.answers.set(18080, true);
    await h.tick(500);
    const value = await started(result);
    expect(value.status).toBe('ready');
    expect(h.aliases()).toEqual(['api', 'admin', 'web']);
  });

  it('does not treat a CONSOLE component as a server to start', async () => {
    const stack = composition((toolchains) => {
      toolchains.push(component('batch', { component: { function: 'BACKEND', mode: 'CONSOLE' } }));
    });
    const h = setup(stack);
    await rejects(h, { commands: { ...h.commands } }, 'unknown-component');
    const servers = without(h.commands, 'batch');
    h.answers.set(18080, true);
    const result = await started(h.caller.start({ commands: servers }));
    expect(Object.keys(outcomes(result))).toEqual(['api', 'web', 'admin']);
  });
});

describe('stackHasServers', () => {
  it('is false for a v1 stack, which declares no components', () => {
    expect(stackHasServers({ schemaVersion: 1, toolchains: [] })).toBe(false);
  });

  it('is false for a v2 stack whose components are all console programs', () => {
    const toolchains = [
      { alias: 'app', component: { mode: 'CONSOLE' } },
    ] as unknown as Stack['toolchains'];
    expect(stackHasServers({ schemaVersion: 2, toolchains })).toBe(false);
  });

  it('is true for a v2 stack with a server component', () => {
    const toolchains = [
      { alias: 'api', component: { mode: 'HTTP_SERVICE' } },
    ] as unknown as Stack['toolchains'];
    expect(stackHasServers({ schemaVersion: 2, toolchains })).toBe(true);
  });
});

describe('composition previews', () => {
  const flagged = (flags: Record<string, boolean>) =>
    composition((_toolchains, ports) => {
      for (const entry of ports) {
        if (flags[entry.name as string]) entry.preview = true;
      }
    });

  it('reports one preview per ready preview component, in component order', async () => {
    const h = setup(flagged({ admin: true, api: true }));
    h.answers.set(18080, true);
    const result = await started(h.caller.start({ commands: h.commands }));
    expect(result.previews).toEqual([
      { alias: 'api', containerPort: 8080, hostPort: 18080 },
      { alias: 'admin', containerPort: 9090, hostPort: 19090 },
    ]);
  });

  it('keeps the preview of the ready backend when the other one failed', async () => {
    const h = setup(flagged({ admin: true, api: true }));
    const pending = h.caller.start({ commands: h.commands });
    await flush();
    await h.tick(1_500);
    await h.tick(1_500);
    const result = await started(pending);
    expect(outcomes(result).api).toBe('failed');
    expect(result.previews).toEqual([{ alias: 'admin', containerPort: 9090, hostPort: 19090 }]);
  });

  it('carries the allocated host port of each preview', async () => {
    const stack = composition((toolchains, ports) => {
      toolchains[2] = component('admin', { hostPublication: 'AUTO' });
      ports[2] = { ...portOf('admin', 9090), preview: true };
    });
    const h = setup(stack, { published: [{ containerPort: 9090, hostPort: 49152 }] });
    h.answers.set(18080, true);
    const result = await started(h.caller.start({ commands: h.commands }));
    expect(result.previews).toEqual([{ alias: 'admin', containerPort: 9090, hostPort: 49152 }]);
  });

  it('reports no preview when the start was cancelled', async () => {
    const h = setup(flagged({ admin: true, api: true }));
    h.answers.set(19090, false);
    const signal = createCancellationToken();
    const pending = h.caller.start({ commands: h.commands, signal });
    await flush();
    signal.abort();
    await flush();
    const result = await started(pending);
    expect(result.status).toBe('cancelled');
    expect(result.previews).toEqual([]);
  });
});
