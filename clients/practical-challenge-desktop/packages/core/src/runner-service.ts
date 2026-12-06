import type {
  BuildObservation,
  ComponentReadiness,
  RunEvent,
  RunFinishedPayload,
  RunKind,
  RunTermination,
  Stack,
  TestSummary,
  Toolchain,
} from '@tpi/contracts';
import { err, ok, type Result } from '@tpi/contracts';
import {
  createMavenBuildObserver,
  createNodeBuildObserver,
  type BuildObserver,
} from './build-classification';
import { createCancellationToken } from './cancellation';
import { componentRunEnvOf } from './component-env';
import { awaitedDependenciesOf } from './component-order';
import { deriveEgressPolicy } from './egress-policy';
import { PortError } from './errors';
import type { Clock } from './ports/clock';
import type { LogChunk } from './ports/container-engine';
import type { ReadinessProbePort } from './ports/readiness-probe';
import type {
  PublishedPort,
  ToolchainExecution,
  ToolchainExecutorPort,
} from './ports/toolchain-executor';
import { resolveRunRequest, type ResolvedRunRequest, type RunRejection } from './run-request';
import {
  createSurefireSummaryParser,
  createVitestSummaryParser,
  type TestSummaryParser,
} from './test-summary';
import { toolchainFamily } from './toolchain-family';
import { createDotnetBuildObserver, createDotnetSummaryParser } from './dotnet-output';
import { m } from './messages/index';

export type RunStatus = 'starting' | 'running' | 'finished';

/** What the run log of the UI shows for one run. */
export interface RunSummary {
  readonly runId: string;
  readonly alias: string;
  readonly kind: RunKind;
  readonly command: string;
  readonly status: RunStatus;
  readonly exitCode?: number | null;
  readonly durationMs?: number;
  readonly terminatedBy?: RunTermination;
  readonly build?: BuildObservation;
  /** The loopback ports the engine allocated for a `host_publication: AUTO` server, once known. */
  readonly publishedPorts?: readonly PublishedPort[];
}

export interface RunResult {
  readonly runId: string;
  readonly exitCode: number | null;
  readonly terminatedBy: RunTermination;
  readonly durationMs: number;
  readonly testSummary?: TestSummary;
  /** Language-specific build classification when the run observed a build or test phase. */
  readonly build?: BuildObservation;
  /** Human-readable cause when the run did not end by itself (engine failure). */
  readonly message?: string;
}

export interface RunListener {
  onOutput(chunk: LogChunk): void;
  /** Called once, after all output was delivered. */
  onFinish(result: RunResult): void;
}

export interface RunHandle {
  readonly runId: string;
  readonly alias: string;
  readonly kind: RunKind;
  /**
   * Replays the buffered output from character offset `fromOffset` (default 0) and then follows
   * the run live. A late subscriber of a finished run gets the replay and `onFinish` at once.
   * Returns the unsubscribe function.
   */
  subscribe(listener: RunListener, fromOffset?: number): () => void;
  /** Settles when the run ended, whatever the reason. Never rejects. */
  readonly finished: Promise<RunResult>;
  /**
   * Server runs only: settles `true` once the component is ready (its declared probe answered, or
   * it declares none and its container runs) and `false` when it ended or never became ready.
   * Never rejects. A `BUILD`, `TEST` or `CONSOLE` run has none.
   */
  readonly ready?: Promise<boolean>;
  /** Asks the run to stop; it ends with `terminatedBy=CANCELLED`. */
  cancel(): void;
}

/** Internal preview identity, independent of terminal output and transport. */
export interface FrontendRunSnapshot {
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly runId: string;
  readonly generation: number;
  readonly alias: string;
  readonly toolchain: Toolchain;
  readonly command: readonly string[];
  readonly workdir: string;
  readonly status: RunStatus;
  readonly intentionalStop: boolean;
  readonly terminatedBy?: RunTermination;
  readonly exitCode?: number | null;
}

export interface RunnerService {
  discoverFrontendListener(
    runId: string,
    generation: number,
  ): ReturnType<NonNullable<ToolchainExecution['discoverFrontendListener']>>;
  /** Replays every current frontend (one per component alias) immediately, then follows authoritative changes. */
  subscribeFrontendRuns(listener: (state: FrontendRunSnapshot) => void): () => void;
  /** Generation guard before canonical exact-run cancellation. */
  cancelFrontendRun(runId: string, generation: number): boolean;
  /**
   * Validates `input` (RUN-002) and starts the run in the background. `RUN_STARTED` is emitted
   * before this returns. A rejected request starts nothing and emits nothing.
   */
  submit(input: unknown): Result<RunHandle, RunRejection>;
  get(runId: string): RunHandle | undefined;
  /** Every run of this session, oldest first. */
  list(): readonly RunSummary[];
  /** True when a running run was asked to stop. */
  cancel(runId: string): boolean;
  activeRuns(): number;
  /** Stops every active run and waits for them; new runs are still accepted (IDE stop/resume). */
  cancelActive(): Promise<void>;
  /** Session end: like `cancelActive`, and refuses new runs from then on. */
  cancelAll(): Promise<void>;
}

export interface RunnerServiceDeps {
  readonly sessionId: string;
  /**
   * The attempt whose workspace volume the toolchains mount (DSK-017). Absent: the session-keyed
   * fallback (`s-<sessionId>`), which is also what an IDE started without an attempt uses.
   */
  readonly attemptKey?: string;
  readonly stack: Stack;
  /** Workspace root as the IDE sees it (`/workspace`). */
  readonly workspaceRoot: string;
  readonly executor: ToolchainExecutorPort;
  /**
   * Checks a server's declared `readiness`. Without it a component that declares one is never
   * reported ready (it cannot be verified), so whatever depends on it does not start.
   */
  readonly readiness?: ReadinessProbePort;
  readonly clock: Pick<Clock, 'monotonicMs'>;
  /** Runs `callback` once after `delayMs`; returns the function that cancels it. */
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly newRunId: () => string;
  /** Receives `RUN_STARTED`/`RUN_FINISHED` (CON-104); the telemetry transport comes later. */
  readonly onRunEvent: (event: RunEvent) => void;
  readonly onRunUpdate?: (summary: RunSummary) => void;
  /** RUN-012. Default 2. */
  readonly maxConcurrentRuns?: number;
  /** Output kept per run for replay (RUN-008). Default 1 MiB of text. */
  readonly maxBufferedChars?: number;
  /**
   * How long `cancelActive` waits for the runs to settle before giving up on them. The containers
   * are killed by the session cleanup anyway. Default 10 s.
   */
  readonly cancelDeadlineMs?: number;
  /** Finished runs kept with their buffered output, newest first. Default 20. */
  readonly maxRetainedRuns?: number;
}

export const DEFAULT_MAX_CONCURRENT_RUNS = 2;
export const DEFAULT_MAX_BUFFERED_CHARS = 1024 * 1024;
export const DEFAULT_CANCEL_DEADLINE_MS = 10_000;
export const DEFAULT_MAX_RETAINED_RUNS = 20;
/** Pause between two readiness checks of a starting server. */
export const READINESS_POLL_MS = 500;
/**
 * The readiness of a v2 server component that declares none: its container running proves nothing,
 * so its own port must accept a TCP connection, within the longest timeout a stack may declare.
 */
export const DEFAULT_COMPONENT_READINESS: ComponentReadiness = { kind: 'TCP', timeoutSec: 300 };

/**
 * What proves a server run ready. A v2 component (it has a persisted role) always needs a check: the
 * one it declares, else `DEFAULT_COMPONENT_READINESS`. A v1 toolchain keeps its rule: it is ready
 * once its container runs (`undefined`).
 */
function requiredReadinessOf(
  toolchain: Stack['toolchains'][number],
): ComponentReadiness | undefined {
  if (toolchain.component === undefined) return undefined;
  return toolchain.readiness ?? DEFAULT_COMPONENT_READINESS;
}
/** A server may stay alive longer than an ordinary command, but never beyond one hour. */
export const MAX_SERVER_TIMEOUT_SEC = 3_600;

interface BufferedChunk {
  readonly stream: LogChunk['stream'];
  text: string;
  /** Offset of the first character of `text` in the whole output of the run. */
  start: number;
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

/** Student-facing sentence per `PortError` code; the raw cause follows in the run log. */
const FRIENDLY_FAILURE: Readonly<Record<string, string>> = {
  get unavailable() {
    return m('runnerService.no-se-puede-llegar-a');
  },
  get timeout() {
    return m('runnerService.docker-tardo-demasiado-en-responder');
  },
  get denied() {
    return m('runnerService.la-politica-de-seguridad-rechazo');
  },
  get conflict() {
    return m('runnerService.un-recurso-de-la-sesion');
  },
  get 'not-found'() {
    return m('runnerService.falta-una-imagen-un-contenedor');
  },
  get integrity() {
    return m('runnerService.la-imagen-no-coincide-con');
  },
  get 'disk-full'() {
    return m('runnerService.no-hay-espacio-libre-en-disco');
  },
  get 'invalid-response'() {
    return m('runnerService.docker-respondio-algo-inesperado');
  },
  get configuration() {
    return m('runnerService.la-pila-de-la-sesion');
  },
  get service() {
    return m('runnerService.un-servicio-declarado-de-la');
  },
  get unknown() {
    return m('runnerService.docker-informo-un-error');
  },
};

function describeRunFailure(error: unknown): string {
  if (error instanceof PortError) {
    const friendly = FRIENDLY_FAILURE[error.code] ?? m('runnerService.docker-informo-un-error');
    return `${friendly} (${error.message})`;
  }
  return messageOf(error);
}

/** Match the supported direct shim invocations, not an advisory RUN kind alone. */
function isFrontendInvocation(command: readonly string[]): boolean {
  const [tool, ...args] = command;
  if (tool === 'npm') {
    return args[0] === 'start' || (args[0] === 'run' && args[1] === 'start');
  }
  if (tool !== 'npx') return false;
  for (let index = 0; index < args.length; index += 1) {
    const arg = args[index];
    if (arg === '--') return args[index + 1] === 'ng' && args[index + 2] === 'serve';
    if (arg === '-p' || arg === '--package') {
      index += 1;
      continue;
    }
    // --call/-c execute shell text rather than the direct Angular invocation.
    if (arg === '-c' || arg === '--call' || arg?.startsWith('--call=')) return false;
    if (arg?.startsWith('-')) continue;
    return arg === 'ng' && args[index + 1] === 'serve';
  }
  return false;
}

export function createRunnerService(deps: RunnerServiceDeps): RunnerService {
  const maxConcurrent = deps.maxConcurrentRuns ?? DEFAULT_MAX_CONCURRENT_RUNS;
  const maxBuffered = deps.maxBufferedChars ?? DEFAULT_MAX_BUFFERED_CHARS;
  const cancelDeadlineMs = deps.cancelDeadlineMs ?? DEFAULT_CANCEL_DEADLINE_MS;
  const maxRetained = deps.maxRetainedRuns ?? DEFAULT_MAX_RETAINED_RUNS;
  const runs = new Map<string, RunHandle & { summary: RunSummary }>();
  const active = new Set<string>();
  const ordinaryActive = new Set<string>();
  /** RUN servers do not consume ordinary slots, but each DNS alias has one owner at a time. */
  const activeServers = new Map<string, string>();
  /** Whether the active server run of each alias is ready (`depends_on` waits on it). */
  const servers = new Map<
    string,
    { readonly runId: string; readonly ready: Promise<boolean>; settle(ready: boolean): void }
  >();
  let shuttingDown = false;
  let generation = 0;
  /** One current frontend snapshot per component alias (lowercased), in first-seen order. */
  const frontends = new Map<string, FrontendRunSnapshot>();
  const frontendDiscovery = new Map<
    string,
    NonNullable<ToolchainExecution['discoverFrontendListener']>
  >();
  const frontendListeners = new Set<(state: FrontendRunSnapshot) => void>();
  function notifyFrontend(
    listener: (state: FrontendRunSnapshot) => void,
    state: FrontendRunSnapshot,
  ): void {
    try {
      listener(state);
    } catch {
      // Optional observers must not interrupt authoritative state transitions or exact-run cleanup.
    }
  }
  function publishFrontend(state: FrontendRunSnapshot): void {
    const key = state.alias.toLowerCase();
    frontends.set(key, state);
    for (const listener of [...frontendListeners]) {
      // A synchronous observer may publish cancellation or a newer generation.
      // Its nested publication already notified the remaining observers; never replay stale state.
      if (frontends.get(key) !== state) break;
      if (frontendListeners.has(listener)) notifyFrontend(listener, state);
    }
  }
  /** The current snapshot of `runId`, when that run still holds its alias slot. */
  function heldFrontend(runId: string): FrontendRunSnapshot | undefined {
    for (const state of frontends.values()) if (state.runId === runId) return state;
    return undefined;
  }
  function cancel(runId: string): boolean {
    if (!active.has(runId)) return false;
    runs.get(runId)?.cancel();
    return true;
  }

  function registerServer(alias: string, runId: string): void {
    let settle: (ready: boolean) => void = () => undefined;
    const ready = new Promise<boolean>((resolve) => {
      settle = resolve;
    });
    servers.set(alias.toLowerCase(), { runId, ready, settle });
  }

  function readyOf(alias: string | undefined): { readonly ready?: Promise<boolean> } {
    const entry = alias === undefined ? undefined : servers.get(alias.toLowerCase());
    return entry === undefined ? {} : { ready: entry.ready };
  }

  function serverAliasOf(resolved: ResolvedRunRequest): string | undefined {
    if (resolved.request.kind !== 'RUN') return undefined;
    const alias = resolved.toolchain.alias;
    // A v2 component says how it runs; only a v1 toolchain is a server because a port targets it.
    const mode = resolved.toolchain.component?.mode;
    if (mode !== undefined) return mode === 'CONSOLE' ? undefined : alias;
    return deps.stack.ports.some(
      (mapping) => mapping.toolchain?.toLowerCase() === alias.toLowerCase(),
    )
      ? alias
      : undefined;
  }

  /** Evicts the oldest finished runs once the cap is exceeded (active runs are never evicted). */
  function pruneFinishedRuns(): void {
    for (const [runId] of runs) {
      if (runs.size <= maxRetained) return;
      if (!active.has(runId)) runs.delete(runId);
    }
  }

  function startRun(
    runId: string,
    resolved: ResolvedRunRequest,
    serverAlias?: string,
  ): RunHandle & { summary: RunSummary } {
    const { request, toolchain, workdir } = resolved;
    const frontendGeneration =
      serverAlias !== undefined &&
      toolchainFamily(toolchain) === 'node' &&
      isFrontendInvocation(request.command)
        ? ++generation
        : undefined;
    // Each component alias owns its own frontend slot; another alias never supersedes it.
    const frontendKey = toolchain.alias.toLowerCase();
    const imageDigest = toolchain.image.slice(toolchain.image.indexOf('@') + 1);
    const command = request.command.join(' ');
    const serverPort =
      serverAlias === undefined
        ? undefined
        : deps.stack.ports.find(
            (mapping) => mapping.toolchain?.toLowerCase() === serverAlias.toLowerCase(),
          )?.containerPort;
    const base = {
      runId,
      kind: request.kind,
      toolchainAlias: request.alias,
      imageDigest,
      command,
      ...(serverPort === undefined ? {} : { serverPort }),
    };
    const startedAt = deps.clock.monotonicMs();

    const buffer: BufferedChunk[] = [];
    let total = 0;
    let buffered = 0;
    const listeners = new Set<RunListener>();
    const family = toolchainFamily(toolchain);
    const summaryParser: TestSummaryParser | undefined =
      request.kind === 'TEST'
        ? family === 'node'
          ? createVitestSummaryParser()
          : family === 'dotnet'
            ? createDotnetSummaryParser()
            : family === 'maven'
              ? createSurefireSummaryParser()
              : undefined
        : undefined;
    // A `mvn test` run also compiles: the observer separates a compilation error from a test
    // failure instead of treating every non-zero exit as a broken build.
    const buildObserver: BuildObserver | undefined =
      request.kind === 'RUN'
        ? undefined
        : family === 'node'
          ? createNodeBuildObserver()
          : family === 'dotnet'
            ? createDotnetBuildObserver()
            : family === 'maven'
              ? createMavenBuildObserver()
              : undefined;

    let execution: ToolchainExecution | undefined;
    frontendDiscovery.set(runId, async () => {
      if (
        execution?.discoverFrontendListener === undefined ||
        stopReason !== undefined ||
        result !== undefined
      )
        throw new PortError('unavailable', 'Frontend execution is not available.');
      return execution.discoverFrontendListener();
    });
    let stopReason: 'CANCELLED' | 'TIMEOUT' | undefined;
    let result: RunResult | undefined;
    // Aborting kills a pull that is still in flight when the run is cancelled or times out.
    const cancellation = createCancellationToken();
    // Ordinary commands are bounded by the toolchain limit. Declared-port servers are
    // session-scoped processes: they stay alive until the student stops the run or the
    // session shuts down (IDE close/submission), so the preview remains available.
    const cancelTimer =
      serverAlias === undefined
        ? deps.schedule(() => {
            stop('TIMEOUT');
          }, toolchain.limits.timeoutSec * 1000)
        : () => undefined;
    let resolveFinished!: (value: RunResult) => void;
    const finished = new Promise<RunResult>((resolve) => {
      resolveFinished = resolve;
    });

    const handle: RunHandle & { summary: RunSummary } = {
      runId,
      alias: request.alias,
      kind: request.kind,
      summary: {
        runId,
        alias: request.alias,
        kind: request.kind,
        command,
        status: 'starting',
      },
      finished,
      ...readyOf(serverAlias),
      subscribe(listener, fromOffset = 0) {
        for (const chunk of buffer) {
          const end = chunk.start + chunk.text.length;
          if (end <= fromOffset) continue;
          const skip = Math.max(0, fromOffset - chunk.start);
          listener.onOutput({ stream: chunk.stream, text: chunk.text.slice(skip) });
        }
        if (result !== undefined) {
          listener.onFinish(result);
          return () => undefined;
        }
        listeners.add(listener);
        return () => {
          listeners.delete(listener);
        };
      },
      cancel() {
        stop('CANCELLED');
      },
    };

    function update(patch: Partial<RunSummary>): void {
      handle.summary = { ...handle.summary, ...patch };
      deps.onRunUpdate?.(handle.summary);
      if (
        frontendGeneration !== undefined &&
        (frontends.get(frontendKey) === undefined ||
          (frontends.get(frontendKey)?.generation ?? 0) <= frontendGeneration)
      ) {
        publishFrontend({
          sessionId: deps.sessionId,
          attemptKey: deps.attemptKey ?? 's-' + deps.sessionId,
          runId,
          generation: frontendGeneration,
          alias: toolchain.alias,
          toolchain,
          command: [...request.command],
          workdir,
          status: handle.summary.status,
          intentionalStop: stopReason === 'CANCELLED',
          ...(handle.summary.terminatedBy === undefined
            ? {}
            : { terminatedBy: handle.summary.terminatedBy }),
          ...(handle.summary.exitCode === undefined ? {} : { exitCode: handle.summary.exitCode }),
        });
      }
    }

    function onOutput(chunk: LogChunk): void {
      if (chunk.text === '') return;
      summaryParser?.push(chunk.text);
      buildObserver?.push(chunk.text);
      buffer.push({ stream: chunk.stream, text: chunk.text, start: total });
      total += chunk.text.length;
      buffered += chunk.text.length;
      // Bounded replay buffer: drop the oldest output, keep the newest.
      while (buffered > maxBuffered) {
        const head = buffer[0];
        if (head === undefined) break;
        const excess = buffered - maxBuffered;
        if (head.text.length <= excess) {
          buffer.shift();
          buffered -= head.text.length;
        } else {
          head.text = head.text.slice(excess);
          head.start += excess;
          buffered -= excess;
        }
      }
      for (const listener of [...listeners]) listener.onOutput(chunk);
    }

    function stop(reason: 'CANCELLED' | 'TIMEOUT'): void {
      if (result !== undefined || stopReason !== undefined) return;
      stopReason = reason;
      const held = frontends.get(frontendKey);
      if (held?.runId === runId && held.generation === frontendGeneration) {
        publishFrontend({ ...held, intentionalStop: reason === 'CANCELLED' });
      }
      // Kills a pull that is still in flight; an execution that exists gets killed too.
      cancellation.abort();
      if (execution !== undefined) {
        void execution.kill().catch(() => undefined);
      }
    }

    function finish(exitCode: number | null, terminatedBy: RunTermination, message?: string): void {
      frontendDiscovery.delete(runId);
      cancelTimer();
      const durationMs = Math.max(0, Math.round(deps.clock.monotonicMs() - startedAt));
      const testSummary = summaryParser?.summary();
      const build = buildObserver?.observation({
        exitCode,
        terminatedBy,
        ...(testSummary === undefined ? {} : { testSummary }),
      });
      result = {
        runId,
        exitCode,
        terminatedBy,
        durationMs,
        ...(testSummary === undefined ? {} : { testSummary }),
        ...(build === undefined ? {} : { build }),
        ...(message === undefined ? {} : { message }),
      };
      const payload: RunFinishedPayload = {
        ...base,
        exitCode,
        durationMs,
        terminatedBy,
        ...(testSummary === undefined ? {} : { testSummary }),
        ...(build === undefined ? {} : { build }),
      };
      active.delete(runId);
      ordinaryActive.delete(runId);
      if (serverAlias !== undefined && activeServers.get(serverAlias.toLowerCase()) === runId) {
        activeServers.delete(serverAlias.toLowerCase());
      }
      if (serverAlias !== undefined) {
        const entry = servers.get(serverAlias.toLowerCase());
        if (entry?.runId === runId) {
          entry.settle(false);
          servers.delete(serverAlias.toLowerCase());
        }
      }
      update({
        status: 'finished',
        exitCode,
        durationMs,
        terminatedBy,
        ...(build === undefined ? {} : { build }),
      });
      deps.onRunEvent({ type: 'RUN_FINISHED', typeVersion: 1, payload });
      for (const listener of [...listeners]) listener.onFinish(result);
      listeners.clear();
      resolveFinished(result);
      pruneFinishedRuns();
    }

    /** Why this run cannot start yet: a component it depends on is gone or never became ready. */
    async function dependencyBlocker(): Promise<string | undefined> {
      if (request.kind !== 'RUN') return undefined;
      const aborted = new Promise<boolean>((resolve) => {
        cancellation.onAbort(() => {
          resolve(false);
        });
      });
      for (const componentId of awaitedDependenciesOf(deps.stack, toolchain)) {
        const entry = servers.get(componentId.toLowerCase());
        if (entry === undefined)
          return m('runnerService.el-componente-componentid-no-esta', { componentId: componentId });
        onOutput({ stream: 'stdout', text: `[tpi-run] esperando a "${componentId}"...\n` });
        const ready = await Promise.race([entry.ready, aborted]);
        if (cancellation.aborted) return undefined;
        if (!ready)
          return m('runnerService.el-componente-componentid-no-llego', {
            componentId: componentId,
          });
      }
      return undefined;
    }

    /** Settles the readiness of this server run: ready once its declared probe answers, else not ready. */
    async function establishReadiness(started: ToolchainExecution): Promise<void> {
      if (serverAlias === undefined) return;
      const entry = servers.get(serverAlias.toLowerCase());
      const settle = (ready: boolean): void => {
        if (entry?.runId === runId) entry.settle(ready);
      };
      const mapping = deps.stack.ports.find(
        (candidate) => candidate.toolchain?.toLowerCase() === serverAlias.toLowerCase(),
      );
      let hostPort = mapping?.hostPort;
      if (mapping !== undefined && mapping.hostPort === 0) {
        hostPort = undefined;
        try {
          const published = (await started.publishedPorts?.()) ?? [];
          const own = published.find((port) => port.containerPort === mapping.containerPort);
          if (own !== undefined) {
            hostPort = own.hostPort;
            update({ publishedPorts: published });
            onOutput({
              stream: 'stdout',
              text: m('runnerService.tpi-run-serveralias-publicado-en', {
                serverAlias,
                port: String(own.hostPort),
              }),
            });
          }
        } catch {
          // The port stays unknown: a declared readiness then cannot be verified.
        }
      }
      const readiness = requiredReadinessOf(toolchain);
      if (readiness === undefined) {
        settle(true);
        return;
      }
      if (hostPort === undefined || hostPort === 0 || deps.readiness === undefined) {
        onOutput({
          stream: 'stderr',
          text: m('runnerService.tpi-run-no-se-puede'),
        });
        settle(false);
        return;
      }
      const deadline = deps.clock.monotonicMs() + readiness.timeoutSec * 1000;
      for (;;) {
        if (result !== undefined || cancellation.aborted) {
          settle(false);
          return;
        }
        if (await deps.readiness.check(hostPort, readiness)) {
          onOutput({ stream: 'stdout', text: m('runnerService.tpi-run-el-componente-esta') });
          settle(true);
          return;
        }
        if (deps.clock.monotonicMs() >= deadline) {
          onOutput({
            stream: 'stderr',
            text: m('runnerService.tpi-run-el-componente-no', {
              timeoutSec: String(readiness.timeoutSec),
            }),
          });
          settle(false);
          return;
        }
        await new Promise<void>((resolve) => {
          deps.schedule(resolve, READINESS_POLL_MS);
        });
      }
    }

    async function run(): Promise<void> {
      // Only a component with dependencies waits: every other run starts in the same tick as before.
      const blocker =
        awaitedDependenciesOf(deps.stack, toolchain).length > 0
          ? await dependencyBlocker()
          : undefined;
      if (blocker !== undefined) {
        onOutput({
          stream: 'stderr',
          text: m('runnerService.tpi-run-no-se-pudo', { blocker: blocker }),
        });
        finish(null, stopReason ?? 'DAEMON_ERROR', blocker);
        return;
      }
      if (cancellation.aborted) {
        finish(null, stopReason ?? 'CANCELLED');
        return;
      }
      const componentEnv = componentRunEnvOf(deps.stack, toolchain, request.kind);
      try {
        execution = await deps.executor.start(
          {
            sessionId: deps.sessionId,
            ...(deps.attemptKey === undefined ? {} : { attemptKey: deps.attemptKey }),
            runId,
            kind: request.kind,
            toolchain,
            command: request.command,
            workdir,
            egress: deriveEgressPolicy(deps.stack.network),
            services: deps.stack.services,
            ports: deps.stack.ports,
            ...(serverAlias === undefined ? {} : { networkAlias: serverAlias }),
            ...(Object.keys(componentEnv).length === 0 ? {} : { env: componentEnv }),
          },
          onOutput,
          cancellation,
        );
      } catch (error) {
        onOutput({
          stream: 'stderr',
          text: m('runnerService.tpi-run-no-se-pudo-2', { error: describeRunFailure(error) }),
        });
        // A cancel/timeout while pulling is not an engine failure: report how it really ended.
        finish(null, stopReason ?? 'DAEMON_ERROR', messageOf(error));
        return;
      }
      update({ status: 'running' });
      void establishReadiness(execution);
      if (stopReason !== undefined) {
        void execution.kill().catch(() => undefined);
      }
      try {
        const outcome = await execution.finished;
        const terminatedBy: RunTermination = stopReason ?? (outcome.oomKilled ? 'OOM' : 'EXIT');
        finish(outcome.exitCode, terminatedBy);
      } catch (error) {
        onOutput({
          stream: 'stderr',
          text: `[tpi-run] container engine failure: ${describeRunFailure(error)}\n`,
        });
        finish(null, stopReason ?? 'DAEMON_ERROR', messageOf(error));
      }
    }

    runs.set(runId, handle);
    deps.onRunEvent({
      type: 'RUN_STARTED',
      typeVersion: 1,
      payload: { ...base, launchedBy: request.launchedBy ?? 'STUDENT' },
    });
    update({});
    void run();
    return handle;
  }

  async function cancelActive(): Promise<void> {
    const pending = [...active].map((id) => runs.get(id)).filter((run) => run !== undefined);
    for (const run of pending) run.cancel();
    if (pending.length === 0) return;
    // A run that refuses to settle must not block IDE stop or quit: the session cleanup kills
    // its container anyway. The deadline returns control to the caller.
    let cancelDeadline: (() => void) | undefined;
    const deadline =
      cancelDeadlineMs > 0
        ? new Promise<void>((resolve) => {
            cancelDeadline = deps.schedule(resolve, cancelDeadlineMs);
          })
        : undefined;
    try {
      await Promise.race([
        Promise.all(pending.map((run) => run.finished)),
        ...(deadline === undefined ? [] : [deadline]),
      ]);
    } finally {
      cancelDeadline?.();
    }
  }

  return {
    submit(input) {
      if (shuttingDown) {
        return err({
          code: 'shutting-down',
          message: m('runnerService.la-sesion-se-esta-cerrando'),
        });
      }
      const resolved = resolveRunRequest(input, deps.stack, deps.workspaceRoot);
      if (!resolved.ok) return resolved;
      const serverAlias = serverAliasOf(resolved.value);
      if (serverAlias !== undefined && activeServers.has(serverAlias.toLowerCase())) {
        return err({
          code: 'server-already-running',
          message: m('runnerService.ya-hay-un-servidor-activo', { serverAlias: serverAlias }),
        });
      }
      if (serverAlias === undefined && ordinaryActive.size >= maxConcurrent) {
        return err({
          code: 'too-many-runs',
          message: m('runnerService.como-maximo-maxconcurrent-corridas-pueden', {
            maxConcurrent: String(maxConcurrent),
          }),
        });
      }
      const missing =
        resolved.value.request.kind === 'RUN'
          ? awaitedDependenciesOf(deps.stack, resolved.value.toolchain).find(
              (componentId) => !servers.has(componentId.toLowerCase()),
            )
          : undefined;
      if (missing !== undefined) {
        return err({
          code: 'dependency-not-running',
          message: m('runnerService.el-componente-alias-depende-de', {
            alias: resolved.value.toolchain.alias,
            missing: missing,
          }),
        });
      }
      const runId = deps.newRunId();
      active.add(runId);
      if (serverAlias === undefined) ordinaryActive.add(runId);
      else {
        activeServers.set(serverAlias.toLowerCase(), runId);
        registerServer(serverAlias, runId);
      }
      const handle = startRun(runId, resolved.value, serverAlias);
      runs.set(runId, handle);
      return ok(handle);
    },

    get: (runId) => runs.get(runId),

    list: () => [...runs.values()].map((run) => run.summary),

    cancel,
    async discoverFrontendListener(runId, expectedGeneration) {
      const current = () => {
        const held = heldFrontend(runId);
        return (
          held?.generation === expectedGeneration &&
          !held.intentionalStop &&
          held.status === 'running' &&
          active.has(runId)
        );
      };
      const discover = frontendDiscovery.get(runId);
      if (!current() || discover === undefined)
        throw new PortError('unavailable', 'Frontend execution is stale.');
      const target = await discover();
      if (
        !current() ||
        frontendDiscovery.get(runId) !== discover ||
        target.runId !== runId ||
        target.sessionId !== deps.sessionId
      )
        throw new PortError('unavailable', 'Frontend execution is stale.');
      return target;
    },
    subscribeFrontendRuns(listener) {
      frontendListeners.add(listener);
      for (const state of [...frontends.values()]) notifyFrontend(listener, state);
      return () => {
        frontendListeners.delete(listener);
      };
    },
    cancelFrontendRun(runId, expectedGeneration) {
      if (heldFrontend(runId)?.generation !== expectedGeneration) return false;
      return cancel(runId);
    },

    activeRuns: () => active.size,

    cancelActive,

    async cancelAll() {
      shuttingDown = true;
      await cancelActive();
    },
  };
}
