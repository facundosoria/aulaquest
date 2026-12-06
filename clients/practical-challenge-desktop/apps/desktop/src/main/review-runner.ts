import type { Stack } from '@tpi/contracts';
import { err, ok, type Result } from '@tpi/contracts';
import {
  createCompositionRunner,
  createRunnerService,
  deriveEgressPolicy,
  type Clock,
  type ComponentReport,
  type CompositionPreview,
  type CompositionRejection,
  type CompositionResult,
  type ReadinessProbePort,
  type RunSummary,
  type ToolchainExecutorPort,
  type ToolchainRunSpec,
} from '@tpi/core';

/**
 * The Runner of a reviewer session. It is the SAME Runner the student flow uses
 * (`createRunnerService` + `createCompositionRunner`), with a synthetic UUID session id and an
 * `a-<uuid>` attempt key, the stack of the reviewed package and `/workspace`; nothing else about it
 * is special, so every Runner rule (hardened containers, internal network, digest pinning,
 * readiness, dependency order) applies unchanged.
 *
 * It is not the microVM runtime: there is no guest and no guest composition. Without a Docker
 * engine the composition fails and the reviewer sees an actionable message.
 */

export interface ReviewRunnerStartInput {
  readonly sessionId: string;
  /** The attempt key of the synthetic session: its workspace volume is `tpi-ws-<attemptKey>`. */
  readonly attemptKey: string;
  readonly stack: Stack;
}

export interface ReviewRunnerStartResult {
  readonly status: CompositionResult['status'];
  readonly components: readonly ComponentReport[];
  readonly previews: readonly CompositionPreview[];
}

export interface ReviewRunner {
  start(
    input: ReviewRunnerStartInput,
  ): Promise<Result<ReviewRunnerStartResult, CompositionRejection>>;
  /** Aborts a start in flight and cancels every run the composition left active. */
  stop(): Promise<void>;
  /** The runs of the composition so far (empty once the review is stopped). */
  runs(): readonly RunSummary[];
}

export interface ReviewRunnerDeps {
  readonly executor: ToolchainExecutorPort;
  /** Checks the readiness a v2 component declares; without it such a component is never ready. */
  readonly readiness?: ReadinessProbePort;
  readonly clock: Pick<Clock, 'monotonicMs'>;
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly newRunId: () => string;
  /** Workspace root as the components see it. Default `/workspace`. */
  readonly workspaceRoot?: string;
  /** Every run state change, for the reviewer's log panel. Never a telemetry sink. */
  readonly onRunUpdate?: (summary: RunSummary) => void;
}

export function createReviewRunner(deps: ReviewRunnerDeps): ReviewRunner {
  const workspaceRoot = deps.workspaceRoot ?? '/workspace';
  let current:
    | {
        /** Absent for a v1 stack: a language alone has no composition of components. */
        readonly composition?: ReturnType<typeof createCompositionRunner>;
        readonly runner: ReturnType<typeof createRunnerService>;
      }
    | undefined;
  /** The `npm ci` of a frontend composition, before the runner of the review exists. */
  let installExecution: { kill(): Promise<void> } | undefined;

  async function stop(): Promise<void> {
    const selected = current;
    current = undefined;
    const installing = installExecution;
    installExecution = undefined;
    await installing?.kill().catch(() => undefined);
    if (selected === undefined) return;
    await selected.composition?.stop().catch(() => undefined);
    await selected.runner.cancelAll().catch(() => undefined);
  }

  /**
   * Installs the frontend dependencies the archive cannot carry. The extracted workspace has the
   * lockfile but no `node_modules`, so `npm start` would exit 127; one bounded run fills it before
   * the composition starts. The install is a RUN for stacks whose toolchain does not allow BUILD.
   */
  async function installFrontendDependencies(
    input: ReviewRunnerStartInput,
  ): Promise<Result<void, ReturnType<typeof rejectFrontend>>> {
    if (input.stack.schemaVersion !== 2) return ok(undefined);
    const frontend = input.stack.toolchains.find(
      (toolchain) =>
        toolchain.component?.mode === 'BROWSER_DEV_SERVER' &&
        toolchain.command?.[0] === 'npm' &&
        toolchain.command[1] === 'start',
    );
    if (frontend === undefined) return ok(undefined);
    const spec: ToolchainRunSpec = {
      sessionId: input.sessionId,
      attemptKey: input.attemptKey,
      runId: deps.newRunId(),
      kind: 'BUILD',
      toolchain: frontend,
      command: ['npm', 'ci'],
      workdir: frontend.workdir,
      egress: deriveEgressPolicy(input.stack.network),
      services: [],
      ports: [],
    };
    try {
      const execution = await deps.executor.start(spec, () => undefined);
      installExecution = execution;
      const finished = await execution.finished;
      if (finished.exitCode !== 0) {
        return err(
          rejectFrontend(
            `The frontend dependencies could not be installed (exit ${String(finished.exitCode)}).`,
          ),
        );
      }
      return ok(undefined);
    } catch (error) {
      const message = error instanceof Error ? error.message : 'unknown error';
      return err(rejectFrontend(`The frontend dependencies could not be installed: ${message}`));
    } finally {
      installExecution = undefined;
    }
  }

  function rejectFrontend(message: string): {
    readonly code: 'prepare-failed';
    readonly message: string;
  } {
    return { code: 'prepare-failed', message };
  }

  return {
    async start(input) {
      await stop();
      const runner = createRunnerService({
        sessionId: input.sessionId,
        attemptKey: input.attemptKey,
        stack: input.stack,
        workspaceRoot,
        executor: deps.executor,
        ...(deps.readiness === undefined ? {} : { readiness: deps.readiness }),
        clock: deps.clock,
        schedule: deps.schedule,
        newRunId: deps.newRunId,
        // No telemetry, no student session: the events stop at this process.
        onRunEvent: () => undefined,
        ...(deps.onRunUpdate === undefined ? {} : { onRunUpdate: deps.onRunUpdate }),
      });
      const prepared = await installFrontendDependencies(input);
      if (!prepared.ok) {
        await stop();
        return prepared;
      }
      if (input.stack.schemaVersion !== 2) {
        // A v1 stack is a toolchain, not a composition: there is no component to start. The review
        // still opens with its code, tests and comments; it simply declares no preview.
        current = { runner };
        return ok({ status: 'ready', components: [], previews: [] });
      }
      const composition = createCompositionRunner({
        stack: input.stack,
        workspaceRoot,
        runner,
      });
      current = { composition, runner };
      // No command override: the reviewed package's persisted RUN definitions are authoritative.
      const started = await composition.start({});
      if (!started.ok) {
        await stop();
        return err(started.error);
      }
      return ok({
        status: started.value.status,
        components: started.value.components,
        previews: started.value.previews,
      });
    },

    stop,

    runs: () => current?.runner.list() ?? [],
  };
}
