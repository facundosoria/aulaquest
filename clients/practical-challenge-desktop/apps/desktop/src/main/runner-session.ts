import {
  err,
  isDigest,
  parsePinnedImage,
  type Result,
  type RunEvent,
  type Stack,
} from '@tpi/contracts';
import {
  PortError,
  createCompositionRunner,
  createRunnerService,
  type Clock,
  type CompositionRejection,
  type CompositionResult,
  type CompositionRunner,
  type CompositionStopResult,
  type FrontendRunSnapshot,
  type ContainerEnginePort,
  type EgressGatewayPort,
  type IdeHandle,
  type IdeProviderPort,
  type IdeStartRequest,
  type IdeStartStep,
  type PreparedWorkspace,
  type ReadinessProbePort,
  type RunnerService,
  type RunSummary,
  type ToolchainExecutorPort,
} from '@tpi/core';
import { createRunnerBridge, type RunnerBridge } from './adapters/runner-bridge';
import { prefetchDependencies } from './dependency-prefetch';
import type { AssistantBridgeHandler } from './ai-assistant-controller';
import type { AssistantChatsBridgeHandler } from './assistant-chats-controller';
import type { RobotSkinsBridgeHandler } from './robot-skins-controller';
import type { TutorBridgeHandler } from './tutor-controller';

export interface RunnerSessionDeps {
  readonly tutor?: TutorBridgeHandler;
  readonly assistant?: AssistantBridgeHandler;
  /** The saved assistant chats (`chats` frames of the bridge). */
  readonly chats?: AssistantChatsBridgeHandler;
  /** The robot skins (`robot-skins` frames of the bridge). */
  readonly robotSkins?: RobotSkinsBridgeHandler;
  readonly provider: IdeProviderPort;
  readonly setSubmitPushTrigger?: (sessionId: string, requestId: string) => void;
  readonly engine: ContainerEnginePort;
  readonly executor: ToolchainExecutorPort;
  /** Checks the `readiness` a v2 component declares; without it such a component is never ready. */
  readonly readiness?: ReadinessProbePort;
  /** Told when the session ends so it stops watching the egress proxy and flushes its events. */
  readonly egress?: Pick<EgressGatewayPort, 'shutdown'>;
  /**
   * The stack of a session whose start request carries none (demos and tests). The app always sends
   * the stack delivered by the pairing exchange (DSK-016), so this is never the app's source.
   */
  readonly stack?: Stack;
  /** Runs and feeds the protected IDE telemetry process beside the Runner bridge. */
  readonly telemetryAgent?: {
    start(target: {
      readonly sessionId: string;
      readonly containerId: string;
      readonly stack: Stack;
      readonly reportedStack?: Readonly<Record<string, unknown>>;
      readonly ideImageDigest: string;
    }): Promise<void>;
    capture(sessionId: string, event: RunEvent): Promise<void>;
    stop(sessionId: string): Promise<void>;
  };
  readonly clock: Pick<Clock, 'monotonicMs'>;
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly newRunId: () => string;
  readonly generateSecret: () => string;
  /** `RUN_STARTED`/`RUN_FINISHED` (CON-104). The telemetry transport hooks in here later. */
  readonly onRunEvent: (event: RunEvent) => void;
  readonly onRunUpdate: (summary: RunSummary) => void;
  readonly onWarning?: (message: string) => void;
  /** Workspace root as the IDE sees it. Default `/workspace`. */
  readonly workspaceRoot?: string;
  readonly maxConcurrentRuns?: number;
  /** How long a cancel waits for the runs to settle before giving up on them. Default 10 s. */
  readonly cancelDeadlineMs?: number;
  /** Finished runs kept with their output. Default 20. */
  readonly maxRetainedRuns?: number;
  /** How long to wait for the bridge to come up. Default 15 s. */
  readonly bridgeReadyTimeoutMs?: number;
  /**
   * Fetches the libraries of the stack (Maven, npm, NuGet) once the IDE of a new start is up, before
   * the start resolves (see `prefetchDependencies`), so that code completion knows them when the
   * student opens the editor. A Resume does not repeat it: the volumes still have them.
   * Absent: nothing is prefetched.
   */
  readonly dependencyPrefetch?: { readonly timeoutMs: number };
}

export interface RunnerAwareIdeProvider extends IdeProviderPort {
  discoverFrontendListener(
    sessionId: string,
    runId: string,
    generation: number,
  ): ReturnType<RunnerService['discoverFrontendListener']>;
  subscribeFrontendRuns(
    sessionId: string,
    listener: (state: FrontendRunSnapshot) => void,
  ): () => void;
  cancelFrontendRun(sessionId: string, runId: string, generation: number): boolean;
  /** Every run of the current session, oldest first (empty when no session is active). */
  runs(): readonly RunSummary[];
  setSubmitPushTrigger(sessionId: string, requestId: string): void;
  /**
   * Starts the server components of the session stack in dependency order, waits for their
   * readiness and reports each component (see `CompositionRunner`). The commands come from the
   * caller; Desktop adds none. A session without a Runner is refused.
   */
  startComposition(
    sessionId: string,
    input: unknown,
  ): Promise<Result<CompositionResult, CompositionRejection>>;
  /**
   * Same as `startComposition` for the current session (the one `runs()` reports). Without a
   * session it resolves to a `no-session` rejection instead of failing, because the renderer can
   * ask at any time.
   */
  startCurrentComposition(input: unknown): Promise<Result<CompositionResult, CompositionRejection>>;
  /**
   * Tears down the composition of the current session: aborts a start in flight and cancels every
   * run a composition start left active (ready or not). Other runs of the session are untouched.
   * Without a session, or with nothing running, it resolves with an empty list.
   */
  stopCurrentComposition(): Promise<CompositionStopResult>;
}

interface SessionRunner {
  stopped: boolean;
  readonly runner: RunnerService;
  readonly bridge: RunnerBridge;
  readonly stack: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
  /** One per session, so a start in flight can be stopped and its runs torn down. */
  readonly composition: CompositionRunner;
}

function imageDigestOf(engine: ContainerEnginePort, containerId: string): Promise<string> {
  return engine.inspectContainer(containerId).then((container) => {
    if (isDigest(container.image)) return container.image;
    const parsed = parsePinnedImage(container.image);
    if (!parsed.ok)
      throw new PortError('integrity', 'The IDE container image is not digest pinned.');
    return parsed.value.digest;
  });
}

/**
 * Decorates the IDE provider so every IDE start also starts the Runner bridge in the container and
 * loads the session stack (W5, DSK-007). The bridge is attached after the IDE answers and torn down
 * with it: stopping the IDE cancels the active runs, shutting the session down also refuses new
 * ones. A bridge that cannot start fails the IDE start (and cleans up), because a student without a
 * Runner could not build or test anything.
 */
export function createRunnerAwareIdeProvider(deps: RunnerSessionDeps): RunnerAwareIdeProvider {
  const sessions = new Map<string, SessionRunner>();
  /** The stack each session started with, so a Resume brings the same Runner configuration back. */
  const stacks = new Map<string, Stack>();
  /** The attempt each session works on: the Runner's toolchains mount that attempt's workspace. */
  const attempts = new Map<string, string>();
  const reportedStacks = new Map<string, Readonly<Record<string, unknown>>>();
  let latest: SessionRunner | undefined;
  const frontendSubscriptions = new Map<
    string,
    Set<{
      listener: (state: FrontendRunSnapshot) => void;
      unsubscribe?: () => void;
    }>
  >();

  const attemptOf = (sessionId: string): { attemptKey?: string } => {
    const attemptKey = attempts.get(sessionId);
    return attemptKey === undefined ? {} : { attemptKey };
  };

  function sessionRunner(sessionId: string): SessionRunner {
    let state = sessions.get(sessionId);
    if (state === undefined) {
      const stack = stacks.get(sessionId) ?? deps.stack;
      const reportedStack = reportedStacks.get(sessionId);
      if (stack === undefined) {
        throw new PortError('denied', 'The session has no stack to run builds with.');
      }
      const runner = createRunnerService({
        sessionId,
        stack,
        ...attemptOf(sessionId),
        workspaceRoot: deps.workspaceRoot ?? '/workspace',
        executor: deps.executor,
        ...(deps.readiness === undefined ? {} : { readiness: deps.readiness }),
        clock: deps.clock,
        schedule: deps.schedule,
        newRunId: deps.newRunId,
        onRunEvent: (event) => {
          deps.onRunEvent(event);
          if (deps.telemetryAgent !== undefined) {
            void deps.telemetryAgent.capture(sessionId, event).catch(() => {
              deps.onWarning?.('The telemetry agent could not durably capture a Runner event.');
            });
          }
        },
        onRunUpdate: deps.onRunUpdate,
        ...(deps.maxConcurrentRuns === undefined
          ? {}
          : { maxConcurrentRuns: deps.maxConcurrentRuns }),
        ...(deps.cancelDeadlineMs === undefined ? {} : { cancelDeadlineMs: deps.cancelDeadlineMs }),
        ...(deps.maxRetainedRuns === undefined ? {} : { maxRetainedRuns: deps.maxRetainedRuns }),
      });
      const bridge = createRunnerBridge({
        ...(deps.tutor === undefined ? {} : { tutor: deps.tutor }),
        ...(deps.assistant === undefined ? {} : { assistant: deps.assistant }),
        ...(deps.chats === undefined ? {} : { chats: deps.chats }),
        ...(deps.robotSkins === undefined ? {} : { robotSkins: deps.robotSkins }),
        engine: deps.engine,
        runner,
        generateSecret: deps.generateSecret,
        ...(deps.bridgeReadyTimeoutMs === undefined
          ? {}
          : { readyTimeoutMs: deps.bridgeReadyTimeoutMs }),
        ...(deps.onWarning === undefined ? {} : { onWarning: deps.onWarning }),
      });
      const composition = createCompositionRunner({
        stack,
        workspaceRoot: deps.workspaceRoot ?? '/workspace',
        runner,
      });
      state = {
        stopped: false,
        runner,
        bridge,
        stack,
        composition,
        ...(reportedStack === undefined ? {} : { reportedStack }),
      };
      sessions.set(sessionId, state);
      for (const subscription of frontendSubscriptions.get(sessionId) ?? []) {
        subscription.unsubscribe = runner.subscribeFrontendRuns(subscription.listener);
      }
    }
    latest = state;
    return state;
  }

  function attach(handle: IdeHandle): Promise<void> {
    const state = sessionRunner(handle.sessionId);
    state.stopped = false;
    return state.bridge.start({
      sessionId: handle.sessionId,
      containerId: handle.containerId,
    });
  }

  async function release(sessionId: string, final: boolean): Promise<void> {
    const state = sessions.get(sessionId);
    if (state !== undefined) state.stopped = true;
    // Stop the bridge BEFORE cancelling: no new `req` frame can arrive while the runs end, so a
    // run cannot start during stop (the student's tpi-run gets its connection closed).
    await state?.bridge.stop();
    if (state !== undefined) {
      // A composition start in flight would submit its next component once the current run ends:
      // abort it first, so the session stops with nothing half started.
      await state.composition.stop();
      if (final) {
        sessions.delete(sessionId);
        stacks.delete(sessionId);
        attempts.delete(sessionId);
        reportedStacks.delete(sessionId);
        if (latest === state) latest = undefined;
        await state.runner.cancelAll();
        for (const subscription of frontendSubscriptions.get(sessionId) ?? [])
          subscription.unsubscribe?.();
        frontendSubscriptions.delete(sessionId);
      } else {
        await state.runner.cancelActive();
      }
    }
    // After the runs ended (their last denials are attributed), before the containers go away.
    if (final) await deps.egress?.shutdown(sessionId);
    await deps.telemetryAgent?.stop(sessionId);
  }

  /** Remembers what the Runner of this session needs before the provider prepares or starts it. */
  function remember(request: IdeStartRequest): void {
    if (request.stack !== undefined) stacks.set(request.sessionId, request.stack);
    if (request.reportedStack !== undefined)
      reportedStacks.set(request.sessionId, request.reportedStack);
    // The key the provider falls back to when the request has none; both name the same volume.
    attempts.set(request.sessionId, request.attemptKey ?? `s-${request.sessionId}`);
  }

  /**
   * After a new start: the libraries of the stack, so the start (and the setup step that waits on it)
   * only resolves once they are there. It never fails the start.
   */
  async function prefetchAfter(started: Promise<IdeHandle>): Promise<IdeHandle> {
    const handle = await started;
    const prefetch = deps.dependencyPrefetch;
    const stack = stacks.get(handle.sessionId) ?? deps.stack;
    if (prefetch === undefined || stack === undefined) return handle;
    await prefetchDependencies(
      {
        executor: deps.executor,
        schedule: deps.schedule,
        timeoutMs: prefetch.timeoutMs,
        ...(deps.onWarning === undefined ? {} : { onWarning: deps.onWarning }),
      },
      { sessionId: handle.sessionId, ...attemptOf(handle.sessionId), stack },
    ).catch(() => undefined);
    return handle;
  }

  /** The bridge is attached after the IDE answers; without it the start is undone (RUN-001). */
  async function attachOrUndo(handle: IdeHandle): Promise<IdeHandle> {
    try {
      const state = sessionRunner(handle.sessionId);
      if (deps.telemetryAgent !== undefined) {
        const ideImageDigest = await imageDigestOf(deps.engine, handle.containerId);
        await deps.telemetryAgent.start({
          sessionId: handle.sessionId,
          containerId: handle.containerId,
          stack: state.stack,
          ...(state.reportedStack === undefined ? {} : { reportedStack: state.reportedStack }),
          ideImageDigest,
        });
      }
      await attach(handle);
    } catch (error) {
      await release(handle.sessionId, true);
      await deps.provider.shutdown(handle.sessionId).catch(() => undefined);
      throw error;
    }
    return handle;
  }

  return {
    runs: () => latest?.runner.list() ?? [],
    subscribeFrontendRuns(sessionId, listener) {
      const subscriptions = frontendSubscriptions.get(sessionId) ?? new Set();
      frontendSubscriptions.set(sessionId, subscriptions);
      const subscription: { listener: typeof listener; unsubscribe?: () => void } = { listener };
      subscriptions.add(subscription);
      const runner = sessions.get(sessionId)?.runner;
      if (runner !== undefined) subscription.unsubscribe = runner.subscribeFrontendRuns(listener);
      return () => {
        subscription.unsubscribe?.();
        subscriptions.delete(subscription);
        if (subscriptions.size === 0 && frontendSubscriptions.get(sessionId) === subscriptions) {
          frontendSubscriptions.delete(sessionId);
        }
      };
    },
    cancelFrontendRun(sessionId, runId, generation) {
      return sessions.get(sessionId)?.runner.cancelFrontendRun(runId, generation) ?? false;
    },
    async discoverFrontendListener(sessionId, runId, generation) {
      const state = sessions.get(sessionId);
      if (state === undefined)
        throw new PortError('unavailable', 'Frontend session is not available.');
      const current = () => sessions.get(sessionId) === state && !state.stopped;
      if (!current()) throw new PortError('unavailable', 'Frontend session is stopped.');
      const target = await state.runner.discoverFrontendListener(runId, generation);
      if (!current()) throw new PortError('unavailable', 'Frontend session is stale.');
      return target;
    },

    startCurrentComposition(input) {
      if (latest === undefined) {
        return Promise.resolve(
          err({
            code: 'no-session' as const,
            message: 'The session has no Runner: start the IDE first.',
          }),
        );
      }
      return latest.composition.start(input);
    },

    stopCurrentComposition() {
      return latest?.composition.stop() ?? Promise.resolve({ stopped: [] });
    },

    startComposition(sessionId, input) {
      const state = sessions.get(sessionId);
      if (state === undefined) {
        return Promise.reject(
          new PortError('denied', 'The session has no Runner: start the IDE first.'),
        );
      }
      return state.composition.start(input);
    },

    setSubmitPushTrigger(sessionId, requestId) {
      if (deps.setSubmitPushTrigger === undefined) {
        throw new PortError('unavailable', 'The Git proxy cannot trigger a submit push.');
      }
      deps.setSubmitPushTrigger(sessionId, requestId);
    },

    prepare(request): Promise<PreparedWorkspace> {
      remember(request);
      return deps.provider.prepare(request);
    },

    async launch(sessionId, onProgress?: (step: IdeStartStep) => void) {
      return prefetchAfter(attachOrUndo(await deps.provider.launch(sessionId, onProgress)));
    },

    async start(request) {
      remember(request);
      return prefetchAfter(attachOrUndo(await deps.provider.start(request)));
    },

    health: (sessionId) => deps.provider.health(sessionId),

    healthReport: (sessionId) => deps.provider.healthReport(sessionId),

    setLanguage: (sessionId, language) =>
      deps.provider.setLanguage?.(sessionId, language) ??
      Promise.reject(new PortError('unavailable', 'This IDE provider cannot change the language.')),

    async stop(sessionId) {
      await release(sessionId, false);
      await deps.provider.stop(sessionId);
    },

    async resume(sessionId) {
      const runnerSession = sessionRunner(sessionId);
      const handle = await deps.provider.resume(sessionId);
      try {
        if (deps.telemetryAgent !== undefined) {
          const ideImageDigest = await imageDigestOf(deps.engine, handle.containerId);
          await deps.telemetryAgent.start({
            sessionId,
            containerId: handle.containerId,
            stack: runnerSession.stack,
            ...(runnerSession.reportedStack === undefined
              ? {}
              : { reportedStack: runnerSession.reportedStack }),
            ideImageDigest,
          });
        }
        await attach(handle);
      } catch (error) {
        // Roll back: the resumed IDE must not be left running without a bridge (RUN-001).
        await release(sessionId, false).catch(() => undefined);
        await deps.provider.stop(sessionId).catch(() => undefined);
        throw error;
      }
      return handle;
    },

    async shutdown(sessionId) {
      await release(sessionId, true);
      return deps.provider.shutdown(sessionId);
    },
  };
}
