import type { ComponentTask, Stack, Toolchain } from '@tpi/contracts';
import { createRunnerService } from '@tpi/core';
import type { ReviewTestView, ReviewTestsView } from '../shared/ipc';

/**
 * Tests of a reviewed submission. It runs the TEST tasks the package persists, one component at a
 * time, inside the same workspace volume and with the same Runner rules as the composition. The
 * output is untrusted: it is parsed only to show progress, never to decide anything.
 */
export interface ReviewTestsInput {
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly stack: Stack;
}

export interface ReviewTestsPort {
  /** Starts the tests; `onUpdate` receives every change, including the terminal one. */
  start(input: ReviewTestsInput, onUpdate: (view: ReviewTestsView) => void): Promise<void>;
  stop(): Promise<void>;
}

export interface ReviewTestsDeps {
  readonly executor: Parameters<typeof createRunnerService>[0]['executor'];
  readonly clock: Parameters<typeof createRunnerService>[0]['clock'];
  readonly schedule: Parameters<typeof createRunnerService>[0]['schedule'];
  readonly newRunId: () => string;
  readonly workspaceRoot?: string;
}

interface TestTask {
  readonly toolchain: Toolchain;
  readonly task: ComponentTask;
}

const ESC = String.fromCharCode(27);
const ANSI = new RegExp(`${ESC}\\[[0-9;]*m`, 'g');
const PLAN = /^1\.\.(\d+)\s*$/;
const PASS = /^(?:ok\s+\d+(?:\s+-\s+)?|PASS\s+|✓\s+|✔\s+)(.*)$/;
const FAIL = /^(?:not ok\s+\d+(?:\s+-\s+)?|FAIL\s+|✗\s+|✘\s+)(.*)$/;
const MAVEN_RUNNING = /^\[INFO\] Running (.+)$/;
const MAVEN_SUMMARY =
  /^\[(?:INFO|ERROR|WARNING)\] Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)/;
/** A runner that found no test files at all: a component without tests, not a failure. */
const NO_TESTS = /no test files? found|no tests? found|no tests? to run|no test is available/i;

const cleanName = (name: string): string => {
  const trimmed = name.replace(ANSI, '').trim();
  // Vitest appends the duration: "greets the name 12ms".
  return trimmed.replace(/\s+\d+(?:\.\d+)?\s*m?s$/, '').trim() || 'test';
};

/** The lines a test runner writes that mean one test passed or failed. */
export function parseTestLine(line: string): { status: 'pass' | 'fail'; name: string } | undefined {
  const text = line.replace(ANSI, '').trim();
  const failed = FAIL.exec(text);
  if (failed !== null) return { status: 'fail', name: cleanName(failed[1] ?? 'test') };
  const passed = PASS.exec(text);
  if (passed !== null) return { status: 'pass', name: cleanName(passed[1] ?? 'test') };
  return undefined;
}

/** TAP's `1..N`: the runner declared how many tests it has. */
export function parseTestPlan(line: string): number | undefined {
  const match = PLAN.exec(line.replace(ANSI, '').trim());
  const total = match === null ? undefined : Number(match[1]);
  return total !== undefined && Number.isInteger(total) && total >= 0 ? total : undefined;
}

/**
 * Accumulates the output of one or more TEST runs into the tests panel view. Pure apart from the
 * callback: the runner adapter only feeds it lines.
 */
export function createTestsCollector(emit: (view: ReviewTestsView) => void) {
  const tests = new Map<string, ReviewTestView>();
  const plans = new Map<string, number>();
  const mavenActive = new Map<string, string>();
  const noTests = new Set<string>();
  let partial = '';
  let runningComponent: string | undefined;
  let finished = false;

  const counts = (): { passed: number; failed: number } => ({
    passed: [...tests.values()].filter((test) => test.status === 'pass').length,
    failed: [...tests.values()].filter((test) => test.status === 'fail').length,
  });

  const knownTotal = (): number | undefined => {
    if (plans.size === 0) return undefined;
    let total = 0;
    for (const plan of plans.values()) total += plan;
    return Math.max(total, tests.size);
  };

  const publish = (): void => {
    const { passed, failed } = counts();
    const total = knownTotal();
    emit({
      kind: finished ? (failed > 0 ? 'failed' : 'done') : 'running',
      passed,
      failed,
      tests: [...tests.values()],
      ...(total === undefined ? {} : { total }),
    });
  };

  const dropPlaceholder = (component: string): void => {
    tests.delete(`${component}:__running`);
  };

  return {
    beginRun(component: string): void {
      runningComponent = component;
      noTests.delete(component);
      partial = '';
      // Maven prints nothing until it compiled and reached Surefire: show that the suite started.
      tests.set(`${component}:__running`, {
        id: `${component}:__running`,
        name: 'Starting tests…',
        component,
        status: 'running',
      });
      publish();
    },

    push(text: string): void {
      partial += text;
      const lines = partial.split(/\r?\n/);
      partial = lines.pop() ?? '';
      for (const line of lines) {
        const textLine = line.replace(ANSI, '').trim();
        if (runningComponent !== undefined && NO_TESTS.test(textLine)) {
          noTests.add(runningComponent);
          continue;
        }
        if (runningComponent !== undefined) {
          const mavenRunning = MAVEN_RUNNING.exec(textLine);
          if (mavenRunning !== null) {
            dropPlaceholder(runningComponent);
            const className = mavenRunning[1] ?? 'Maven tests';
            const id = `${runningComponent}:${className}`;
            mavenActive.set(runningComponent, id);
            tests.set(id, {
              id,
              name: className,
              component: runningComponent,
              status: 'running',
            });
            publish();
            continue;
          }
          const mavenSummary = MAVEN_SUMMARY.exec(textLine);
          if (mavenSummary !== null) {
            dropPlaceholder(runningComponent);
            // A final Surefire summary may arrive after the class summary already closed it. Update
            // that class instead of adding a second, artificial "Maven tests" row.
            const previous = [...tests.values()]
              .filter((test) => test.component === runningComponent && test.status !== 'running')
              .at(-1);
            const id =
              mavenActive.get(runningComponent) ?? previous?.id ?? `${runningComponent}:maven`;
            const failed = Number(mavenSummary[2] ?? 0) + Number(mavenSummary[3] ?? 0) > 0;
            const current = tests.get(id) ?? {
              id,
              name: 'Maven tests',
              component: runningComponent,
              status: 'running' as const,
            };
            tests.set(id, { ...current, status: failed ? 'fail' : 'pass' });
            mavenActive.delete(runningComponent);
            publish();
            continue;
          }
        }
        const plan = parseTestPlan(line);
        if (plan !== undefined && runningComponent !== undefined) {
          dropPlaceholder(runningComponent);
          plans.set(runningComponent, plan);
          publish();
          continue;
        }
        const parsed = parseTestLine(line);
        if (parsed === undefined || runningComponent === undefined) continue;
        dropPlaceholder(runningComponent);
        const id = `${runningComponent}:${parsed.name}`;
        tests.set(id, {
          id,
          name: parsed.name,
          component: runningComponent,
          status: parsed.status,
        });
        publish();
      }
    },

    endRun(component: string, exitCode: number | null): void {
      // A runner can finish without a trailing newline: the last line still counts.
      if (partial !== '') this.push('\n');
      dropPlaceholder(component);
      // A runner that prints no recognizable line still reports a result: one synthetic test.
      // A component whose runner said it has no test files is not a failure: it adds no row.
      if (
        !noTests.has(component) &&
        ![...tests.values()].some((test) => test.component === component)
      ) {
        const id = `${component}:tests`;
        tests.set(id, {
          id,
          name: 'Component tests',
          component,
          status: exitCode === 0 ? 'pass' : 'fail',
        });
      }
      // Parsed rows do not hide a crash: a non-zero exit with only passes is still a failure.
      if (exitCode !== null && exitCode !== 0 && !noTests.has(component)) {
        const alreadyFailed = [...tests.values()].some(
          (test) => test.component === component && test.status === 'fail',
        );
        if (!alreadyFailed) {
          const id = `${component}:error`;
          tests.set(id, { id, name: 'Tests failed', component, status: 'fail' });
        }
      }
      if (!plans.has(component)) {
        plans.set(
          component,
          [...tests.values()].filter((test) => test.component === component).length,
        );
      }
      publish();
    },

    finish(): void {
      finished = true;
      publish();
    },
  };
}

const testTasksOf = (stack: Stack): readonly TestTask[] =>
  stack.toolchains.flatMap((toolchain) =>
    (toolchain.tasks ?? [])
      .filter((task) => task.kind === 'TEST')
      .map((task) => ({ toolchain, task })),
  );

const workdirOf = (toolchain: Toolchain, workspaceRoot: string): string =>
  toolchain.workdir === '' ? workspaceRoot : toolchain.workdir;

export function createReviewTests(deps: ReviewTestsDeps): ReviewTestsPort {
  const workspaceRoot = deps.workspaceRoot ?? '/workspace';
  let runner: ReturnType<typeof createRunnerService> | undefined;
  let generation = 0;

  async function stop(): Promise<void> {
    generation += 1;
    const selected = runner;
    runner = undefined;
    await selected?.cancelAll().catch(() => undefined);
  }

  return {
    async start(input, onUpdate) {
      await stop();
      const mine = generation;
      const tasks = testTasksOf(input.stack);
      if (tasks.length === 0) {
        onUpdate({
          kind: 'unavailable',
          passed: 0,
          failed: 0,
          tests: [],
          detail: 'This submission declares no tests.',
        });
        return;
      }
      const collector = createTestsCollector(onUpdate);
      const service = createRunnerService({
        sessionId: input.sessionId,
        attemptKey: input.attemptKey,
        stack: input.stack,
        workspaceRoot,
        executor: deps.executor,
        clock: deps.clock,
        schedule: deps.schedule,
        newRunId: deps.newRunId,
        onRunEvent: () => undefined,
      });
      runner = service;
      onUpdate({ kind: 'running', passed: 0, failed: 0, tests: [] });

      for (const { toolchain, task } of tasks) {
        if (generation !== mine) return;
        const submitted = service.submit({
          alias: toolchain.alias,
          kind: 'TEST',
          command: task.command,
          cwd: workdirOf(toolchain, workspaceRoot),
        });
        if (!submitted.ok) {
          onUpdate({
            kind: 'unavailable',
            passed: 0,
            failed: 0,
            tests: [],
            detail: submitted.error.message,
          });
          await stop();
          return;
        }
        const handle = submitted.value;
        collector.beginRun(toolchain.alias);
        await new Promise<void>((resolve) => {
          const unsubscribe = handle.subscribe({
            onOutput: (chunk) => {
              collector.push(chunk.text);
            },
            onFinish: (result) => {
              unsubscribe();
              collector.endRun(toolchain.alias, result.exitCode);
              resolve();
            },
          });
        });
        if (generation !== mine) return;
      }

      collector.finish();
      await service.cancelAll().catch(() => undefined);
      if (runner === service) runner = undefined;
    },
    stop,
  };
}
