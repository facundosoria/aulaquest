import { describe, expect, it, vi } from 'vitest';
import { parseStack, type ComponentReadiness, type Stack } from '@tpi/contracts';
import { componentStartOrder } from './component-order';
import type { LogChunk } from './ports/container-engine';
import type { ReadinessProbePort } from './ports/readiness-probe';
import type {
  PublishedPort,
  ToolchainExecution,
  ToolchainExecutorPort,
  ToolchainOutcome,
  ToolchainRunSpec,
} from './ports/toolchain-executor';
import {
  createRunnerService,
  DEFAULT_COMPONENT_READINESS,
  READINESS_POLL_MS,
  type RunHandle,
  type RunnerService,
  type RunSummary,
} from './runner-service';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };

type Mutable = Record<string, unknown>;

/** `api` (HTTP, port 8080) <- `web` (browser dev server, port 4200): the web depends on the api. */
function composition(
  edit: (api: Mutable, web: Mutable, ports: Mutable[]) => void = () => undefined,
): Stack {
  const api: Mutable = {
    alias: 'api',
    image: `maven@${DIGEST}`,
    workdir: '/workspace/components/api',
    kinds: ['RUN'],
    runnerProfile: 'maven',
    component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
    limits,
  };
  const web: Mutable = {
    alias: 'web',
    image: `node@${DIGEST}`,
    workdir: '/workspace/components/web',
    kinds: ['RUN'],
    runnerProfile: 'node',
    component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
    dependsOn: [{ componentId: 'api' }],
    limits,
  };
  const ports: Mutable[] = [
    { name: 'api', containerPort: 8080, hostPort: 18080, protocol: 'tcp', toolchain: 'api' },
    { name: 'web', containerPort: 4200, hostPort: 14200, protocol: 'tcp', toolchain: 'web' },
  ];
  edit(api, web, ports);
  const parsed = parseStack({ schemaVersion: 2, toolchains: [api, web], ports });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
}

class FakeExecution implements ToolchainExecution {
  readonly finished: Promise<ToolchainOutcome>;
  readonly kill = vi.fn(() => {
    this.resolve({ exitCode: 137, oomKilled: false });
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
  publishedPorts(): Promise<readonly PublishedPort[]> {
    return Promise.resolve(this.published);
  }
}

interface Harness {
  readonly service: RunnerService;
  readonly started: ToolchainRunSpec[];
  readonly executions: FakeExecution[];
  readonly updates: RunSummary[];
  readonly probe: ReturnType<typeof vi.fn<ReadinessProbePort['check']>>;
  tick(ms: number): Promise<void>;
}

function harness(
  stack: Stack,
  options: {
    answers?: boolean[];
    published?: readonly PublishedPort[];
    noProbe?: boolean;
    check?: ReadinessProbePort['check'];
  } = {},
): Harness {
  const started: ToolchainRunSpec[] = [];
  const executions: FakeExecution[] = [];
  const updates: RunSummary[] = [];
  const answers = [...(options.answers ?? [])];
  const probe = vi.fn<ReadinessProbePort['check']>(
    options.check ?? (() => Promise.resolve(answers.shift() ?? false)),
  );
  const executor: ToolchainExecutorPort = {
    start: (spec) => {
      started.push(spec);
      const execution = new FakeExecution(spec, options.published ?? []);
      executions.push(execution);
      return Promise.resolve(execution);
    },
  };
  let now = 1_000;
  const tasks: { at: number; callback: () => void }[] = [];
  let counter = 0;
  const service = createRunnerService({
    sessionId: 'sess1',
    stack,
    workspaceRoot: '/workspace',
    executor,
    ...(options.noProbe === true ? {} : { readiness: { check: probe } }),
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
    onRunUpdate: (summary) => updates.push(summary),
  });
  return {
    service,
    started,
    executions,
    updates,
    probe,
    tick: async (ms) => {
      now += ms;
      for (const task of tasks.filter((t) => t.at <= now)) {
        tasks.splice(tasks.indexOf(task), 1);
        task.callback();
      }
      await flush();
    },
  };
}

const flush = async (): Promise<void> => {
  for (let i = 0; i < 20; i += 1) await Promise.resolve();
};

const runOf = (alias: string) => ({
  alias,
  kind: 'RUN',
  command: ['start'],
  cwd: `/workspace/components/${alias}`,
});

function accepted(h: Harness, alias: string): RunHandle {
  const result = h.service.submit(runOf(alias));
  if (!result.ok) throw new Error(result.error.message);
  return result.value;
}

const outputOf = (handle: RunHandle): string => {
  let text = '';
  handle.subscribe({
    onOutput: (chunk: LogChunk) => (text += chunk.text),
    onFinish: () => undefined,
  });
  return text;
};

function deferredReadiness() {
  let resolve!: (ready: boolean) => void;
  const promise = new Promise<boolean>((settle) => {
    resolve = settle;
  });
  return { promise, resolve };
}

/** Two independent backends and a frontend with explicitly selected dependencies. */
function parallelComposition(dependencies: string[] = ['api', 'admin']): Stack {
  const base = composition();
  const parsed = parseStack({
    ...base,
    toolchains: [
      ...base.toolchains.map((toolchain) =>
        toolchain.alias === 'web'
          ? { ...toolchain, dependsOn: dependencies.map((componentId) => ({ componentId })) }
          : toolchain,
      ),
      { ...base.toolchains[0], alias: 'admin', workdir: '/workspace/components/admin' },
    ],
    ports: [
      ...base.ports,
      { name: 'admin', containerPort: 9090, hostPort: 19090, protocol: 'tcp', toolchain: 'admin' },
    ],
  });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
}

describe('Runner concurrent component readiness', () => {
  const controlled = (dependencies?: string[]) => {
    const api = deferredReadiness();
    const admin = deferredReadiness();
    const h = harness(parallelComposition(dependencies), {
      check: (port) => {
        if (port === 18080) return api.promise;
        if (port === 19090) return admin.promise;
        return Promise.resolve(true);
      },
    });
    return { ...h, api, admin, aliases: () => h.started.map((spec) => spec.toolchain.alias) };
  };

  it.each(['api', 'admin'] as const)(
    'starts independent backends together but waits for both when %s is ready first',
    async (first) => {
      const h = controlled();
      const api = accepted(h, 'api');
      const admin = accepted(h, 'admin');
      const web = accepted(h, 'web');
      await flush();
      expect(h.aliases()).toEqual(['api', 'admin']);
      expect(h.probe.mock.calls.map(([port]) => port)).toEqual([18080, 19090]);
      h[first].resolve(true);
      await flush();
      expect(h.aliases()).toEqual(['api', 'admin']);
      h[first === 'api' ? 'admin' : 'api'].resolve(true);
      await flush();
      expect(h.aliases()).toEqual(['api', 'admin', 'web']);
      await expect(api.ready).resolves.toBe(true);
      await expect(admin.ready).resolves.toBe(true);
      await expect(web.ready).resolves.toBe(true);
      await h.service.cancelActive();
    },
  );

  it('does not impose a readiness barrier on an unrelated slow backend', async () => {
    const h = controlled(['api']);
    accepted(h, 'api');
    const admin = accepted(h, 'admin');
    const web = accepted(h, 'web');
    let adminReady = false;
    void admin.ready?.then(() => {
      adminReady = true;
    });
    await flush();
    h.api.resolve(true);
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin', 'web']);
    await expect(web.ready).resolves.toBe(true);
    expect(adminReady).toBe(false);
    h.admin.resolve(true);
    await h.service.cancelActive();
  });

  it('fails a waiting dependent without stopping an unrelated backend', async () => {
    const h = controlled(['api']);
    const api = accepted(h, 'api');
    const admin = accepted(h, 'admin');
    const web = accepted(h, 'web');
    await flush();
    api.cancel();
    await expect(web.finished).resolves.toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
    h.admin.resolve(true);
    await flush();
    await expect(admin.ready).resolves.toBe(true);
    expect(h.aliases()).toEqual(['api', 'admin']);
    expect(h.executions[1]?.kill).not.toHaveBeenCalled();
    h.api.resolve(true);
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    await h.service.cancelActive();
  });

  it('cancels both starting backends and a queued dependent without a late start', async () => {
    const h = controlled();
    const handles = [accepted(h, 'api'), accepted(h, 'admin'), accepted(h, 'web')];
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    await h.service.cancelActive();
    for (const handle of handles) {
      await expect(handle.finished).resolves.toMatchObject({ terminatedBy: 'CANCELLED' });
      await expect(handle.ready).resolves.toBe(false);
    }
    for (const execution of h.executions) expect(execution.kill).toHaveBeenCalledTimes(1);
    expect(h.service.activeRuns()).toBe(0);
    h.api.resolve(true);
    h.admin.resolve(true);
    await flush();
    expect(h.aliases()).toEqual(['api', 'admin']);
    expect(h.service.activeRuns()).toBe(0);
  });
});

describe('componentStartOrder', () => {
  it('puts a component after the ones it depends on and keeps the declared order otherwise', () => {
    expect(componentStartOrder(composition())).toEqual(['api', 'web']);
    const reversed = composition((api, web) => {
      delete web['dependsOn'];
      api['dependsOn'] = [{ componentId: 'web' }];
    });
    expect(componentStartOrder(reversed)).toEqual(['web', 'api']);
  });

  it('returns a v1 stack as declared', () => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: ['b', 'a'].map((alias) => ({
        alias,
        image: `maven@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['RUN'],
        limits,
      })),
    });
    if (!parsed.ok) throw new Error('bad fixture');
    expect(componentStartOrder(parsed.value)).toEqual(['b', 'a']);
  });
});

describe('Runner dependency ordering (depends_on)', () => {
  it('refuses to start a component whose dependency is not running', () => {
    const h = harness(composition());
    const result = h.service.submit(runOf('web'));
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error.code).toBe('dependency-not-running');
      expect(result.error.message).toContain('"api"');
    }
    expect(h.started).toHaveLength(0);
  });

  it('does not hold back a BUILD or TEST of a component that has dependencies', async () => {
    const stack = composition((_api, web) => {
      web['kinds'] = ['RUN', 'BUILD'];
    });
    const build = harness(stack).service.submit({ ...runOf('web'), kind: 'BUILD' });
    expect(build.ok).toBe(true);
    await flush();
  });

  it('starts the dependent only once the dependency is ready, in dependency order', async () => {
    const h = harness(
      composition((api) => {
        api['readiness'] = { kind: 'HTTP', path: '/health', timeoutSec: 30 };
      }),
      { answers: [false, false, true] },
    );
    accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api']);
    expect(outputOf(web)).toContain('esperando a "api"');

    await h.tick(READINESS_POLL_MS);
    await h.tick(READINESS_POLL_MS);
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api', 'web']);
    expect(h.probe.mock.calls.filter(([port]) => port === 18080)).toHaveLength(3);
    expect(h.probe).toHaveBeenCalledWith(18080, { kind: 'HTTP', path: '/health', timeoutSec: 30 });
  });

  it('never reports ready a v2 server only because its container started: it probes its port', async () => {
    const h = harness(composition(), { answers: [false, true] });
    const api = accepted(h, 'api');
    accepted(h, 'web');
    await flush();
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api']);
    expect(h.probe).toHaveBeenCalledWith(18080, DEFAULT_COMPONENT_READINESS);

    await h.tick(READINESS_POLL_MS);
    await expect(api.ready).resolves.toBe(true);
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api', 'web']);
  });

  it('is never ready without a probe when the v2 server declares no readiness either', async () => {
    const h = harness(composition(), { noProbe: true });
    const api = accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    await expect(api.ready).resolves.toBe(false);
    await expect(web.finished).resolves.toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
  });

  it('keeps v1: a toolchain a port targets is ready once its container runs, never probed', async () => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        { alias: 'app', image: `maven@${DIGEST}`, workdir: '/workspace', kinds: ['RUN'], limits },
      ],
      ports: [{ name: 'app', containerPort: 8080, hostPort: 18080, toolchain: 'app' }],
    });
    if (!parsed.ok) throw new Error('bad fixture');
    const h = harness(parsed.value);
    const result = h.service.submit({
      alias: 'app',
      kind: 'RUN',
      command: ['start'],
      cwd: '/workspace',
    });
    if (!result.ok) throw new Error(result.error.message);
    await flush();
    await expect(result.value.ready).resolves.toBe(true);
    expect(h.probe).not.toHaveBeenCalled();
  });

  it('waits once for a target named by both an HTTP_API and a START_AFTER', async () => {
    const h = harness(
      composition((_api, web) => {
        web['dependsOn'] = [
          { componentId: 'api', kind: 'HTTP_API', proxyPrefix: '/api' },
          { componentId: 'api', kind: 'START_AFTER' },
        ];
      }),
      { answers: [true] },
    );
    accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api', 'web']);
    expect(outputOf(web).match(/esperando a "api"/g)).toHaveLength(1);
  });

  it('does not hold a run back on a START_AFTER of a CONSOLE component: nothing to wait for', async () => {
    const parsed = parseStack({
      schemaVersion: 2,
      toolchains: [
        {
          alias: 'ledger',
          image: `dotnet@${DIGEST}`,
          workdir: '/workspace/components/ledger',
          kinds: ['RUN'],
          runnerProfile: 'dotnet',
          component: { function: 'BACKEND', mode: 'CONSOLE' },
          limits,
        },
        {
          alias: 'web',
          image: `node@${DIGEST}`,
          workdir: '/workspace/components/web',
          kinds: ['RUN'],
          runnerProfile: 'node',
          component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
          dependsOn: [{ componentId: 'ledger', kind: 'START_AFTER' }],
          limits,
        },
      ],
      ports: [{ name: 'web', containerPort: 4200, hostPort: 14200, toolchain: 'web' }],
    });
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
    const h = harness(parsed.value);
    accepted(h, 'web');
    await flush();
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['web']);
  });

  it('fails the dependent, starting nothing, when the readiness times out', async () => {
    const h = harness(
      composition((api) => {
        api['readiness'] = { kind: 'TCP', timeoutSec: 1 };
      }),
    );
    const api = accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    await h.tick(READINESS_POLL_MS);
    await h.tick(READINESS_POLL_MS);
    await h.tick(READINESS_POLL_MS);

    const outcome = await web.finished;
    expect(outcome).toMatchObject({ exitCode: null, terminatedBy: 'DAEMON_ERROR' });
    expect(outcome.message).toContain('no llegó a estar listo');
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api']);
    expect(outputOf(api)).toContain('no estuvo listo en 1 s');
    // The dependency keeps running: only the dependent is refused.
    expect(h.executions[0]?.kill).not.toHaveBeenCalled();
  });

  it('fails the dependent when the dependency ends before it is ready', async () => {
    const h = harness(
      composition((api) => {
        api['readiness'] = { kind: 'TCP', timeoutSec: 30 };
      }),
    );
    const api = accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    api.cancel();
    await api.finished;
    await expect(web.finished).resolves.toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api']);
  });

  it('cancels a dependent that is still waiting without starting it', async () => {
    const h = harness(
      composition((api) => {
        api['readiness'] = { kind: 'TCP', timeoutSec: 30 };
      }),
    );
    accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    web.cancel();
    await expect(web.finished).resolves.toMatchObject({ terminatedBy: 'CANCELLED' });
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api']);
  });

  it('never reports ready a readiness it cannot verify (no probe wired)', async () => {
    const h = harness(
      composition((api) => {
        api['readiness'] = { kind: 'TCP', timeoutSec: 30 };
      }),
      { noProbe: true },
    );
    accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    await expect(web.finished).resolves.toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
    expect(h.started.map((spec) => spec.toolchain.alias)).toEqual(['api']);
  });
});

describe('Runner host_publication AUTO', () => {
  const auto = composition((api, _web, ports) => {
    api['hostPublication'] = 'AUTO';
    api['readiness'] = { kind: 'TCP', timeoutSec: 30 } satisfies ComponentReadiness;
    delete ports[0]?.['hostPort'];
  });

  it('hands the executor the port with host port 0 and probes the one the engine allocated', async () => {
    const h = harness(auto, {
      answers: [true],
      published: [{ containerPort: 8080, hostPort: 49153 }],
    });
    const api = accepted(h, 'api');
    await flush();
    expect(h.started[0]?.ports.find((mapping) => mapping.toolchain === 'api')?.hostPort).toBe(0);
    expect(h.probe).toHaveBeenCalledWith(49153, { kind: 'TCP', timeoutSec: 30 });
    expect(outputOf(api)).toContain('api publicado en 127.0.0.1:49153');
    expect(h.updates.at(-1)?.publishedPorts).toEqual([{ containerPort: 8080, hostPort: 49153 }]);
  });

  it('is never ready when the engine did not report the allocated port', async () => {
    const h = harness(auto, { answers: [true], published: [] });
    accepted(h, 'api');
    const web = accepted(h, 'web');
    await flush();
    await expect(web.finished).resolves.toMatchObject({ terminatedBy: 'DAEMON_ERROR' });
    expect(h.probe).not.toHaveBeenCalled();
  });
});
