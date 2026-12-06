import { describe, expect, it, vi } from 'vitest';
import { parseStack, type Stack } from '@tpi/contracts';
import type {
  PublishedPort,
  ToolchainExecution,
  ToolchainExecutorPort,
  ToolchainOutcome,
  ToolchainRunSpec,
} from '@tpi/core';
import { createReviewRunner } from './review-runner';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };

type Mutable = Record<string, unknown>;

function component(alias: string, extra: Mutable = {}): Mutable {
  return {
    alias,
    image: `maven@${DIGEST}`,
    workdir: `/workspace/components/${alias}`,
    kinds: ['RUN'],
    runnerProfile: 'maven',
    component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
    limits,
    command: ['mvn', '-q', '-B', 'spring-boot:run'],
    ...extra,
  };
}

function stackOf(toolchains: Mutable[], ports: Mutable[]): Stack {
  const parsed = parseStack({ schemaVersion: 2, toolchains, ports, network: { egress: 'NONE' } });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
}

function composition(edit: (toolchains: Mutable[]) => void = () => undefined): Stack {
  const toolchains = [
    component('api', { readiness: { kind: 'TCP', timeoutSec: 2 } }),
    component('web', {
      image: `node@${DIGEST}`,
      runnerProfile: 'node',
      component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
      command: ['npx', 'ng', 'serve'],
      dependsOn: [{ componentId: 'api' }],
    }),
  ];
  edit(toolchains);
  return stackOf(toolchains, [
    { name: 'api', containerPort: 8080, hostPort: 18080, protocol: 'tcp', toolchain: 'api' },
    {
      name: 'web',
      containerPort: 4200,
      hostPort: 14200,
      protocol: 'tcp',
      toolchain: 'web',
      preview: true,
    },
  ]);
}

class FakeExecution implements ToolchainExecution {
  readonly finished: Promise<ToolchainOutcome>;
  readonly kill = vi.fn(() => {
    this.end(137);
    return Promise.resolve();
  });
  private settle!: (outcome: ToolchainOutcome) => void;
  constructor(
    readonly spec: ToolchainRunSpec,
    readonly published: readonly PublishedPort[],
  ) {
    this.finished = new Promise((resolve) => {
      this.settle = resolve;
    });
  }
  end(exitCode: number): void {
    this.settle({ exitCode, oomKilled: false });
  }
  publishedPorts(): Promise<readonly PublishedPort[]> {
    return Promise.resolve(this.published);
  }
}

function setup() {
  const executions: FakeExecution[] = [];
  const executor: ToolchainExecutorPort = {
    start: (spec) => {
      const api = spec.toolchain.alias === 'api';
      const execution = new FakeExecution(spec, [
        { containerPort: api ? 8080 : 4200, hostPort: api ? 18080 : 14200 },
      ]);
      executions.push(execution);
      // The frontend dependency install is a short command, not a server: settle it at once.
      if (spec.command.join(' ') === 'npm ci') execution.end(0);
      return Promise.resolve(execution);
    },
  };
  const updates: string[] = [];
  const runner = createReviewRunner({
    executor,
    readiness: { check: () => Promise.resolve(true) },
    clock: { monotonicMs: () => 0 },
    schedule: () => () => undefined,
    newRunId: () => `rr-${String(executions.length + 1)}`,
    onRunUpdate: (summary) => updates.push(`${summary.alias}:${summary.status}`),
  });
  return { runner, executions, updates };
}

describe('review runner', () => {
  it('starts the composition of the package with its persisted commands', async () => {
    const { runner, executions } = setup();
    const started = await runner.start({
      sessionId: 'review-1',
      attemptKey: 'a-review-1',
      stack: composition(),
    });
    expect(started.ok).toBe(true);
    if (!started.ok) return;
    expect(started.value.status).toBe('ready');
    expect(started.value.components.map((component) => component.alias).sort()).toEqual([
      'api',
      'web',
    ]);
    expect(started.value.previews).toEqual([
      { alias: 'web', containerPort: 4200, hostPort: 14200 },
    ]);
    // The synthetic session and the attempt are the same: the toolchains mount `tpi-ws-review-1`.
    expect(executions.map((execution) => execution.spec.sessionId)).toEqual([
      'review-1',
      'review-1',
    ]);
    expect(executions.map((execution) => execution.spec.attemptKey)).toEqual([
      'a-review-1',
      'a-review-1',
    ]);
    // Desktop invents no command: the persisted RUN definition went to the Runner untouched.
    expect(executions.map((execution) => execution.spec.command.join(' ')).sort()).toEqual([
      'mvn -q -B spring-boot:run',
      'npx ng serve',
    ]);
    // The run carries the component alias of the stack, as any other run of the Runner does.
    expect(executions.map((execution) => execution.spec.toolchain.alias).sort()).toEqual([
      'api',
      'web',
    ]);
  });

  it('opens a v1 package, which has no composition to start', async () => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        { alias: 'maven', image: `maven@${DIGEST}`, workdir: '/workspace', kinds: ['RUN'], limits },
      ],
      network: { egress: 'NONE' },
    });
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
    const { runner, executions } = setup();

    const started = await runner.start({
      sessionId: 'review-1',
      attemptKey: 'a-review-1',
      stack: parsed.value,
    });

    // A language stack declares no component: the code review still opens, with no preview.
    expect(started).toEqual({ ok: true, value: { status: 'ready', components: [], previews: [] } });
    expect(executions).toEqual([]);
  });

  it('installs the frontend dependencies before the composition', async () => {
    const stack = composition((toolchains) => {
      const web = toolchains[1] as Mutable;
      web['command'] = ['npm', 'start', '--', '--host', '0.0.0.0'];
    });
    const { runner, executions } = setup();

    const started = await runner.start({
      sessionId: 'review-1',
      attemptKey: 'a-review-1',
      stack,
    });

    if (!started.ok) console.log('START-ERROR', started.error);
    expect(started.ok).toBe(true);
    expect(executions[0]?.spec.command).toEqual(['npm', 'ci']);
    expect(executions.map((execution) => execution.spec.command.join(' '))).toEqual([
      'npm ci',
      'mvn -q -B spring-boot:run',
      'npm start -- --host 0.0.0.0',
    ]);
  });

  it('stops the composition and every run it left active', async () => {
    const { runner, executions } = setup();
    await runner.start({ sessionId: 'review-1', attemptKey: 'a-review-1', stack: composition() });
    await runner.stop();
    expect(executions).toHaveLength(2);
    for (const execution of executions) {
      expect(execution.kill).toHaveBeenCalled();
    }
    expect(runner.runs()).toEqual([]);
  });

  it('stops the previous composition before starting the next review', async () => {
    const { runner, executions } = setup();
    await runner.start({ sessionId: 'review-1', attemptKey: 'a-review-1', stack: composition() });
    const first = [...executions];
    await runner.start({ sessionId: 'review-2', attemptKey: 'a-review-2', stack: composition() });
    for (const execution of first) expect(execution.kill).toHaveBeenCalled();
    expect(executions[executions.length - 1]?.spec.sessionId).toBe('review-2');
  });

  it('refuses a package whose server component has no persisted RUN command', async () => {
    const stack = composition((toolchains) => {
      delete toolchains[0]?.['command'];
    });
    const { runner, executions } = setup();
    const started = await runner.start({ sessionId: 'review-1', attemptKey: 'a-review-1', stack });
    expect(started.ok).toBe(false);
    if (started.ok) return;
    expect(started.error.code).toBe('missing-command');
    // Nothing was submitted for a composition refused before starting.
    expect(executions).toEqual([]);
  });

  it('reports the run states to the reviewer log, and to nowhere else', async () => {
    const { runner, executions, updates } = setup();
    await runner.start({ sessionId: 'review-1', attemptKey: 'a-review-1', stack: composition() });
    expect(executions).toHaveLength(2);
    // The review lists the runs of the composition while it is open.
    expect(
      runner
        .runs()
        .map((run) => run.alias)
        .sort(),
    ).toEqual(['api', 'web']);
    // End both components: the Runner reports the end of each run to the reviewer log.
    for (const execution of executions) execution.end(0);
    await Promise.resolve();
    await Promise.resolve();
    expect(updates.some((update) => update.endsWith(':finished'))).toBe(true);
    expect(Object.keys(runner).sort()).toEqual(['runs', 'start', 'stop']);
  });
});
