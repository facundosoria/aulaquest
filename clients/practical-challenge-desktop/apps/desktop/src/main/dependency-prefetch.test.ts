import { parseStack, type Stack } from '@tpi/contracts';
import {
  PortError,
  type ToolchainExecution,
  type ToolchainExecutorPort,
  type ToolchainOutcome,
  type ToolchainRunSpec,
} from '@tpi/core';
import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';
import { PREFETCH_COMMANDS, prefetchDependencies, prefetchScript } from './dependency-prefetch';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const LIMITS = { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 };

function stackOf(toolchains: readonly { alias: string; image: string }[]): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: toolchains.map((toolchain) => ({
      ...toolchain,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: LIMITS,
    })),
  });
  if (!parsed.ok) throw new Error('bad fixture');
  return parsed.value;
}

/** Executor fake: every run ends with `exitCode`, or never ends when `exitCode` is undefined. */
function fakeExecutor(options: { exitCode?: number; startError?: Error } = {}) {
  const specs: ToolchainRunSpec[] = [];
  const kills: string[] = [];
  const executor: ToolchainExecutorPort = {
    start: vi.fn((spec: ToolchainRunSpec): Promise<ToolchainExecution> => {
      if (options.startError !== undefined) return Promise.reject(options.startError);
      specs.push(spec);
      let end!: (outcome: ToolchainOutcome) => void;
      const finished = new Promise<ToolchainOutcome>((resolve) => {
        end = resolve;
      });
      if (options.exitCode !== undefined) end({ exitCode: options.exitCode, oomKilled: false });
      return Promise.resolve({
        finished,
        kill: () => {
          kills.push(spec.runId);
          end({ exitCode: 137, oomKilled: false });
          return Promise.resolve();
        },
      });
    }),
  };
  return { executor, specs, kills };
}

/** A clock whose timers fire only when `fire` is called. */
function manualSchedule() {
  const timers: (() => void)[] = [];
  return {
    schedule: (callback: () => void) => {
      timers.push(callback);
      return () => {
        const at = timers.indexOf(callback);
        if (at >= 0) timers.splice(at, 1);
      };
    },
    fire: () => {
      for (const timer of timers.splice(0)) timer();
    },
    pending: () => timers.length,
  };
}

describe('prefetchDependencies', () => {
  it('resolves the dependencies of a Maven toolchain in its workdir, outside the Runner', async () => {
    const fake = fakeExecutor({ exitCode: 0 });
    const clock = manualSchedule();
    const stack = stackOf([{ alias: 'maven', image: `maven@${DIGEST}` }]);

    const results = await prefetchDependencies(
      { executor: fake.executor, schedule: clock.schedule, timeoutMs: 1000 },
      { sessionId: 's1', attemptKey: 'a-77', stack },
    );

    expect(results).toEqual(['resolved']);
    expect(fake.specs).toHaveLength(1);
    expect(fake.specs[0]).toMatchObject({
      sessionId: 's1',
      attemptKey: 'a-77',
      runId: expect.stringMatching(/^prefetch-maven-0-[0-9a-f]{6}$/) as string,
      kind: 'BUILD',
      // The tool runs where the project is, found by a fixed script (see below).
      command: [
        'sh',
        '-c',
        prefetchScript('maven'),
        'tpi-prefetch-maven',
        'mvn',
        '--batch-mode',
        '--quiet',
        'dependency:go-offline',
      ],
      workdir: '/workspace',
      // Nothing to start: no service and no published port.
      services: [],
      ports: [],
    });
    // Same egress as the student's runs: the policy of the stack.
    expect(fake.specs[0]?.egress).toBeDefined();
    // It only resolves: it never compiles the project or runs its tests.
    // (npm: no lifecycle scripts either, see the node test.)
    expect(PREFETCH_COMMANDS.maven).not.toContain('test');
    expect(PREFETCH_COMMANDS.maven).not.toContain('compile');
    expect(clock.pending()).toBe(0);
  });

  it('does nothing for a toolchain of an unknown tool', async () => {
    const fake = fakeExecutor({ exitCode: 0 });
    const results = await prefetchDependencies(
      { executor: fake.executor, schedule: manualSchedule().schedule, timeoutMs: 1000 },
      { sessionId: 's1', stack: stackOf([{ alias: 'jdk', image: `eclipse-temurin@${DIGEST}` }]) },
    );
    expect(results).toEqual([]);
    expect(fake.specs).toEqual([]);
  });

  it('installs the npm packages of a Node toolchain from its lockfile, as `npm ci` does', async () => {
    const fake = fakeExecutor({ exitCode: 0 });
    const results = await prefetchDependencies(
      { executor: fake.executor, schedule: manualSchedule().schedule, timeoutMs: 1000 },
      { sessionId: 's1', stack: stackOf([{ alias: 'node', image: `node@${DIGEST}` }]) },
    );
    expect(results).toEqual(['resolved']);
    expect(fake.specs[0]).toMatchObject({
      runId: expect.stringMatching(/^prefetch-node-0-[0-9a-f]{6}$/) as string,
      command: [
        'sh',
        '-c',
        prefetchScript('node'),
        'tpi-prefetch-node',
        'npm',
        'ci',
        '--ignore-scripts',
        '--no-audit',
        '--no-fund',
        '--loglevel=error',
      ],
      workdir: '/workspace',
    });
  });

  it('restores the NuGet packages of a C# toolchain without building it', async () => {
    const fake = fakeExecutor({ exitCode: 0 });
    const results = await prefetchDependencies(
      { executor: fake.executor, schedule: manualSchedule().schedule, timeoutMs: 1000 },
      {
        sessionId: 's1',
        stack: stackOf([{ alias: 'dotnet', image: `registry.example/csharp@${DIGEST}` }]),
      },
    );
    expect(results).toEqual(['resolved']);
    expect(fake.specs[0]).toMatchObject({
      runId: expect.stringMatching(/^prefetch-dotnet-0-[0-9a-f]{6}$/) as string,
      command: [
        'sh',
        '-c',
        prefetchScript('dotnet'),
        'tpi-prefetch-dotnet',
        'dotnet',
        'restore',
        '--verbosity',
        'quiet',
      ],
    });
    expect(PREFETCH_COMMANDS.dotnet).not.toContain('build');
  });

  it('kills a prefetch that takes too long and lets the start go on', async () => {
    const fake = fakeExecutor();
    const clock = manualSchedule();
    const warnings: string[] = [];
    const prefetching = prefetchDependencies(
      {
        executor: fake.executor,
        schedule: clock.schedule,
        timeoutMs: 1000,
        onWarning: (message) => warnings.push(message),
      },
      { sessionId: 's1', stack: stackOf([{ alias: 'maven', image: `maven@${DIGEST}` }]) },
    );
    await vi.waitFor(() => {
      expect(clock.pending()).toBe(1);
    });
    clock.fire();

    expect(await prefetching).toEqual(['timeout']);
    expect(fake.kills).toHaveLength(1);
    expect(fake.kills[0]).toMatch(/^prefetch-maven-0-[0-9a-f]{6}$/);
    expect(warnings).toEqual([
      'Prefetching the maven libraries of "maven" took too long and was stopped.',
    ]);
  });

  it('never throws: a failed or impossible prefetch is only a warning', async () => {
    const warnings: string[] = [];
    const stack = stackOf([{ alias: 'maven', image: `maven@${DIGEST}` }]);
    const onWarning = (message: string): void => {
      warnings.push(message);
    };

    const failed = fakeExecutor({ exitCode: 1 });
    expect(
      await prefetchDependencies(
        {
          executor: failed.executor,
          schedule: manualSchedule().schedule,
          timeoutMs: 1000,
          onWarning,
        },
        { sessionId: 's1', stack },
      ),
    ).toEqual(['failed']);

    const refused = fakeExecutor({ startError: new PortError('unavailable', 'no daemon') });
    expect(
      await prefetchDependencies(
        {
          executor: refused.executor,
          schedule: manualSchedule().schedule,
          timeoutMs: 1000,
          onWarning,
        },
        { sessionId: 's1', stack },
      ),
    ).toEqual(['failed']);

    expect(warnings).toEqual([
      'Prefetching the maven libraries of "maven" ended with exit code 1.',
      'Prefetching the maven libraries of "maven" could not run (PortError).',
    ]);
  });

  it('fetches for every toolchain of a known tool, all at once', async () => {
    const fake = fakeExecutor({ exitCode: 0 });
    const stack = stackOf([
      { alias: 'maven', image: `maven@${DIGEST}` },
      { alias: 'jdk', image: `eclipse-temurin@${DIGEST}` },
      { alias: 'node', image: `node@${DIGEST}` },
      { alias: 'mvn2', image: `maven@${DIGEST}` },
    ]);
    const results = await prefetchDependencies(
      { executor: fake.executor, schedule: manualSchedule().schedule, timeoutMs: 1000 },
      { sessionId: 's1', stack },
    );
    expect(results).toEqual(['resolved', 'resolved', 'resolved']);
    expect(fake.specs.map((spec) => [spec.toolchain.alias, spec.runId.slice(0, -7)])).toEqual([
      ['maven', 'prefetch-maven-0'],
      ['node', 'prefetch-node-2'],
      ['mvn2', 'prefetch-maven-3'],
    ]);
    expect(new Set(fake.specs.map((spec) => spec.runId)).size).toBe(3);
  });

  it('starts every toolchain before any of them ends', async () => {
    const fake = fakeExecutor();
    const clock = manualSchedule();
    const prefetching = prefetchDependencies(
      { executor: fake.executor, schedule: clock.schedule, timeoutMs: 1000 },
      {
        sessionId: 's1',
        stack: stackOf([
          { alias: 'maven', image: `maven@${DIGEST}` },
          { alias: 'node', image: `node@${DIGEST}` },
        ]),
      },
    );
    await vi.waitFor(() => {
      expect(clock.pending()).toBe(2);
    });
    expect(fake.specs).toHaveLength(2);
    clock.fire();
    expect(await prefetching).toEqual(['timeout', 'timeout']);
  });
});

/**
 * Runs the script of `family` in a folder made of `files`, with a fake tool that prints where it ran
 * and its arguments, as the toolchain container would run it in the workdir.
 */
function runScript(
  family: 'maven' | 'node' | 'dotnet',
  files: readonly string[],
  toolExit = 0,
): { readonly calls: readonly string[]; readonly status: number } {
  const root = mkdtempSync(join(tmpdir(), 'tpi-prefetch-'));
  try {
    for (const file of files) {
      mkdirSync(join(root, file, '..'), { recursive: true });
      writeFileSync(join(root, file), '');
    }
    const tool = `echo "$(pwd | sed "s|^${root}|.|")|$*"; exit ${String(toolExit)}`;
    try {
      const out = execFileSync(
        'sh',
        ['-c', prefetchScript(family) ?? '', 'x', 'sh', '-c', tool, 'tool', 'restore'],
        { cwd: root, encoding: 'utf8' },
      );
      return { calls: out.split('\n').filter((line) => line !== ''), status: 0 };
    } catch (error) {
      const failure = error as { stdout: string; status: number };
      return {
        calls: failure.stdout.split('\n').filter((line) => line !== ''),
        status: failure.status,
      };
    }
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

describe.skipIf(process.platform === 'win32')('the script that finds the project', () => {
  it('restores the solution of a C# project in a folder of the workspace', () => {
    expect(
      runScript('dotnet', [
        'components/api/Exercise.slnx',
        'components/api/src/Exercise/Exercise.csproj',
        'components/api/visible/VisibleTests.csproj',
      ]),
    ).toEqual({ calls: ['./components/api|restore Exercise.slnx'], status: 0 });
  });

  it('falls back to the C# projects when there is no solution, passing each one', () => {
    expect(runScript('dotnet', ['src/App/App.csproj', 'tests/AppTests/AppTests.csproj'])).toEqual({
      calls: ['./src/App|restore App.csproj', './tests/AppTests|restore AppTests.csproj'],
      status: 0,
    });
  });

  it('runs Maven once at the root of a multi-module project, and npm ci next to each lockfile', () => {
    expect(runScript('maven', ['pom.xml', 'core/pom.xml', 'web/pom.xml']).calls).toEqual([
      '.|restore',
    ]);
    expect(
      runScript('node', ['web/package-lock.json', 'api/package-lock.json', 'api/package.json'])
        .calls,
    ).toEqual(['./api|restore', './web|restore']);
  });

  it('never looks into dependencies, build output or hidden folders', () => {
    expect(
      runScript('node', [
        'node_modules/x/package-lock.json',
        '.git/package-lock.json',
        'web/package-lock.json',
      ]).calls,
    ).toEqual(['./web|restore']);
    expect(runScript('dotnet', ['src/App/obj/Fake.csproj', 'src/App/App.csproj']).calls).toEqual([
      './src/App|restore App.csproj',
    ]);
  });

  it('does nothing (and succeeds) without a project, and fails when a fetch fails', () => {
    expect(runScript('dotnet', ['README.md'])).toEqual({ calls: [], status: 0 });
    expect(runScript('maven', ['pom.xml'], 1)).toEqual({ calls: ['.|restore'], status: 1 });
  });

  it('passes file names as arguments, never as shell code', () => {
    expect(runScript('dotnet', ['a b/$(touch pwned) x.csproj']).calls).toEqual([
      './a b|restore $(touch pwned) x.csproj',
    ]);
  });
});
