import { err, ok, type Result, type Stack } from '@tpi/contracts';
import { createCancellationToken, type CancellationToken } from './cancellation';
import { awaitedDependenciesOf, componentStartOrder } from './component-order';
import { previewTargetsOf } from './component-preview';
import { resolveRunRequest, type RunRejection } from './run-request';
import type { RunHandle, RunnerService } from './runner-service';

export type CompositionRejectionCode =
  | 'invalid-request'
  | 'no-session'
  | 'unsupported-stack'
  | 'unknown-component'
  | 'missing-command'
  | 'invalid-command'
  | 'prepare-failed'
  | 'in-progress';

/** The whole composition was refused before any component started. */
export interface CompositionRejection {
  readonly code: CompositionRejectionCode;
  readonly message: string;
}

export type ComponentOutcome = 'ready' | 'failed' | 'skipped' | 'cancelled';

export type ComponentReasonCode =
  'rejected' | 'not-ready' | 'exited' | 'dependency-not-ready' | 'cancelled';

/** A loopback port of the host that reaches a container port of the component. */
export interface CompositionPort {
  readonly containerPort: number;
  readonly hostPort: number;
}

export interface ComponentReport {
  readonly alias: string;
  readonly outcome: ComponentOutcome;
  /** The Runner run of the component; absent when it was never submitted. */
  readonly runId?: string;
  readonly reasonCode?: ComponentReasonCode;
  readonly reason?: string;
  /** Host ports of a ready component (declared, or allocated by the engine for `AUTO`). */
  readonly ports: readonly CompositionPort[];
}

/** How another component of the session reaches a ready one: `<alias>:<containerPort>`. */
export interface InternalEndpoint {
  readonly alias: string;
  readonly containerPort: number;
}

/** The server the preview window opens (the Edge preview goes through the preview gateway). */
export interface CompositionPreview {
  readonly alias: string;
  readonly containerPort: number;
  readonly hostPort?: number;
}

export interface CompositionResult {
  /** `ready`: every component; `partial`: some; `failed`: none; `cancelled`: the caller aborted. */
  readonly status: 'ready' | 'partial' | 'failed' | 'cancelled';
  /** One entry per server component, in stable topological order, not completion order. */
  readonly components: readonly ComponentReport[];
  readonly internal: readonly InternalEndpoint[];
  /** One entry per ready component that is a preview target, in component order. */
  readonly previews: readonly CompositionPreview[];
}

export interface CompositionStartRequest {
  /**
   * The argv of each server component, keyed by its alias. Like any `RUN` request it goes through
   * the Runner validation and never to a shell. Desktop invents no command: the caller owns them.
   */
  readonly commands?: Readonly<Record<string, readonly string[]>>;
  /** Aborting stops what this call started and starts nothing else. */
  readonly signal?: CancellationToken;
}

export interface CompositionRunner {
  /**
   * Starts independent server components concurrently, waits only for each component's own
   * dependencies to be ready before submitting it and reports the outcome per
   * component. One failed component does not stop the unrelated ones: its dependents are
   * `skipped` and the rest keep going. Never rejects once the request is accepted.
   */
  start(input: unknown): Promise<Result<CompositionResult, CompositionRejection>>;
  /**
   * Tears the composition down: aborts a start in flight (it starts nothing else and settles first)
   * and cancels every run a start of this caller left active, ready or not. Never rejects; with
   * nothing running it resolves with an empty list.
   */
  stop(): Promise<CompositionStopResult>;
}

export interface CompositionStopResult {
  /** The components whose run was cancelled, in the order they had been started. */
  readonly stopped: readonly string[];
}

export interface CompositionRunnerDeps {
  readonly stack: Stack;
  readonly workspaceRoot: string;
  readonly runner: RunnerService;
}

const reject = (
  code: CompositionRejectionCode,
  message: string,
): Result<never, CompositionRejection> => err({ code, message });

/** The components of a stack that run as servers (every v2 component that is not a console program). */
export function serverComponentsOf(stack: Pick<Stack, 'toolchains'>): readonly string[] {
  return stack.toolchains
    .filter(
      (toolchain) => toolchain.component !== undefined && toolchain.component.mode !== 'CONSOLE',
    )
    .map((toolchain) => toolchain.alias);
}

/** Whether "start the servers" can do anything for this stack: v2 with at least one server component. */
export function stackHasServers(stack: Pick<Stack, 'schemaVersion' | 'toolchains'>): boolean {
  return stack.schemaVersion === 2 && serverComponentsOf(stack).length > 0;
}

export function createCompositionRunner(deps: CompositionRunnerDeps): CompositionRunner {
  const { stack, runner, workspaceRoot } = deps;
  const byAlias = new Map(stack.toolchains.map((toolchain) => [toolchain.alias, toolchain]));
  const isServer = (alias: string): boolean => {
    const component = byAlias.get(alias)?.component;
    return component !== undefined && component.mode !== 'CONSOLE';
  };
  /** The token of the start in flight (one at a time), and its promise for `stop()` to await. */
  let inFlight: CancellationToken | undefined;
  let settling: Promise<unknown> = Promise.resolve();
  /** Runs a start of this caller left active, by handle, with their alias, in start order. */
  const live = new Map<RunHandle, string>();
  const track = (alias: string, handle: RunHandle): void => {
    live.set(handle, alias);
    void handle.finished.then(
      () => live.delete(handle),
      () => live.delete(handle),
    );
  };

  function parse(input: unknown): Result<CompositionStartRequest, CompositionRejection> {
    if (stack.schemaVersion !== 2) {
      return reject('unsupported-stack', 'Only a stack v2 describes a composition of components.');
    }
    if (input === null || typeof input !== 'object' || Array.isArray(input)) {
      return reject('invalid-request', 'The request must be an object.');
    }
    const record = input as Record<string, unknown>;
    const unknown = Object.keys(record).filter((key) => key !== 'commands' && key !== 'signal');
    if (unknown.length > 0) {
      return reject('invalid-request', `Unknown request field(s): ${unknown.join(', ')}.`);
    }
    const commands = record['commands'];
    if (
      commands !== undefined &&
      (commands === null || typeof commands !== 'object' || Array.isArray(commands))
    ) {
      return reject('invalid-request', '"commands" must be an object of argv per component.');
    }
    const signal = record['signal'] as CancellationToken | undefined;
    // Only an in-process caller can hand a token; one cloned over IPC has lost its functions.
    if (
      signal !== undefined &&
      typeof (signal as Partial<CancellationToken>).onAbort !== 'function'
    ) {
      return reject('invalid-request', '"signal" must be a cancellation token.');
    }
    return ok({
      ...(commands === undefined
        ? {}
        : { commands: commands as CompositionStartRequest['commands'] }),
      ...(signal === undefined ? {} : { signal }),
    } as CompositionStartRequest);
  }

  const describe = (alias: string, error: RunRejection): string =>
    `Component "${alias}" cannot start: ${error.message}`;

  const persistedCommandOf = (alias: string): readonly string[] | undefined => {
    const toolchain = byAlias.get(alias);
    if (toolchain?.command !== undefined) return toolchain.command;
    return toolchain?.tasks?.find((entry) => entry.kind === 'RUN')?.command;
  };

  /** Checks every component before starting any, so a bad request never leaves half a stack up. */
  function validate(request: CompositionStartRequest): CompositionRejection | undefined {
    for (const alias of Object.keys(request.commands ?? {})) {
      const declaredAlias = [...byAlias.keys()].find(
        (candidate) => candidate.toLowerCase() === alias.toLowerCase(),
      );
      if (declaredAlias === undefined || !isServer(declaredAlias)) {
        return {
          code: 'unknown-component',
          message: `"${alias}" is not a server component of this stack.`,
        };
      }
    }
    const servers = componentStartOrder(stack).filter(isServer);
    if (servers.length === 0) {
      return { code: 'invalid-request', message: 'The stack has no server component to start.' };
    }
    for (const alias of servers) {
      const overrideAlias = Object.keys(request.commands ?? {}).find(
        (candidate) => candidate.toLowerCase() === alias.toLowerCase(),
      );
      const command =
        (overrideAlias === undefined ? undefined : request.commands?.[overrideAlias]) ??
        persistedCommandOf(alias);
      if (command === undefined) {
        return {
          code: 'missing-command',
          message: `Component "${alias}" has no persisted RUN command.`,
        };
      }
      if (!Array.isArray(command)) {
        return { code: 'invalid-command', message: `Component "${alias}" has an invalid command.` };
      }
      const resolved = resolveRunRequest(runOf(alias, request, command), stack, workspaceRoot);
      if (!resolved.ok)
        return { code: 'invalid-command', message: describe(alias, resolved.error) };
    }
    return undefined;
  }

  function runOf(
    alias: string,
    request: CompositionStartRequest,
    command?: readonly string[],
  ): unknown {
    const overrideAlias = Object.keys(request.commands ?? {}).find(
      (candidate) => candidate.toLowerCase() === alias.toLowerCase(),
    );
    return {
      alias,
      kind: 'RUN',
      command:
        command ??
        (overrideAlias === undefined ? undefined : request.commands?.[overrideAlias]) ??
        persistedCommandOf(alias),
      cwd: byAlias.get(alias)?.workdir,
    };
  }

  function portsOf(alias: string, runId: string): readonly CompositionPort[] {
    const allocated = runner.list().find((run) => run.runId === runId)?.publishedPorts ?? [];
    return stack.ports
      .filter((mapping) => mapping.toolchain?.toLowerCase() === alias.toLowerCase())
      .flatMap((mapping) => {
        const hostPort =
          mapping.hostPort === 0
            ? allocated.find((port) => port.containerPort === mapping.containerPort)?.hostPort
            : mapping.hostPort;
        return hostPort === undefined || hostPort === 0
          ? []
          : [{ containerPort: mapping.containerPort, hostPort }];
      });
  }

  async function start(
    request: CompositionStartRequest,
  ): Promise<Result<CompositionResult, CompositionRejection>> {
    const refused = validate(request);
    if (refused !== undefined) return err(refused);

    // Aborted by the caller's signal or by `stop()`.
    const signal = createCancellationToken();
    request.signal?.onAbort(() => {
      signal.abort();
    });
    inFlight = signal;
    const aborted = (): boolean => signal.aborted;
    const handles: RunHandle[] = [];
    signal.onAbort(() => {
      for (const handle of handles) handle.cancel();
    });
    const reports = new Map<string, ComponentReport>();
    const order = componentStartOrder(stack).filter(isServer);

    const report = (
      alias: string,
      outcome: ComponentOutcome,
      extra: Partial<ComponentReport> = {},
    ): void => {
      reports.set(alias.toLowerCase(), { alias, outcome, ports: [], ...extra });
    };

    async function startComponent(alias: string): Promise<void> {
      const dependencies = awaitedDependenciesOf(stack, byAlias.get(alias) ?? {});
      if (dependencies.length > 0) {
        await Promise.all(
          dependencies.flatMap((dependency) => pending.get(dependency.toLowerCase()) ?? []),
        );
      }
      if (aborted()) {
        report(alias, 'cancelled', { reasonCode: 'cancelled', reason: 'The start was cancelled.' });
        return;
      }
      // A START_AFTER on a CONSOLE component orders the start but has nothing to wait for.
      const blocker = dependencies.find(
        (componentId) => reports.get(componentId.toLowerCase())?.outcome !== 'ready',
      );
      if (blocker !== undefined) {
        report(alias, 'skipped', {
          reasonCode: 'dependency-not-ready',
          reason: `"${blocker}" is not ready.`,
        });
        return;
      }
      let submitted: ReturnType<RunnerService['submit']>;
      try {
        submitted = runner.submit(runOf(alias, request));
      } catch (error) {
        report(alias, 'failed', {
          reasonCode: 'rejected',
          reason:
            error instanceof Error ? error.message : 'The component was rejected by the Runner.',
        });
        return;
      }
      if (!submitted.ok) {
        report(alias, 'failed', { reasonCode: 'rejected', reason: submitted.error.message });
        return;
      }
      const handle = submitted.value;
      handles.push(handle);
      track(alias, handle);
      if (aborted()) handle.cancel();
      let ready: boolean;
      try {
        ready = (await handle.ready) === true;
      } catch (error) {
        report(alias, 'failed', {
          runId: handle.runId,
          reasonCode: 'not-ready',
          reason: error instanceof Error ? error.message : 'The component readiness check failed.',
        });
        handle.cancel();
        await handle.finished;
        return;
      }
      if (ready && !aborted()) {
        report(alias, 'ready', { runId: handle.runId, ports: portsOf(alias, handle.runId) });
        return;
      }
      // Never ready: the run is the composition's own, so it does not linger half started.
      handle.cancel();
      const result = await handle.finished;
      if (aborted()) {
        report(alias, 'cancelled', {
          runId: handle.runId,
          reasonCode: 'cancelled',
          reason: 'The start was cancelled.',
        });
      } else {
        const exited = result.terminatedBy === 'EXIT' || result.terminatedBy === 'OOM';
        report(alias, 'failed', {
          runId: handle.runId,
          reasonCode: exited ? 'exited' : 'not-ready',
          reason:
            result.message ??
            (exited
              ? `The component ended (${result.terminatedBy}) before it was ready.`
              : 'The component did not become ready.'),
        });
      }
    }

    // Topological traversal registers each dependency before its dependents. Roots submit
    // immediately; each other task waits only for its own dependencies, never a global layer.
    const pending = new Map<string, Promise<void>>();
    for (const alias of order) pending.set(alias.toLowerCase(), startComponent(alias));
    await Promise.all(pending.values());
    if (aborted()) await Promise.all(handles.map((handle) => handle.finished));

    const components = order.flatMap((alias) => reports.get(alias.toLowerCase()) ?? []);
    const readyOnes = components.filter((component) => component.outcome === 'ready');
    const previews = previewTargetsOf(stack).flatMap((target) => {
      const report = components.find(
        (component) =>
          component.outcome === 'ready' &&
          component.alias.toLowerCase() === target.alias.toLowerCase(),
      );
      if (report === undefined) return [];
      const hostPort = report.ports.find(
        (port) => port.containerPort === target.port.containerPort,
      )?.hostPort;
      return [
        {
          alias: report.alias,
          containerPort: target.port.containerPort,
          ...(hostPort === undefined ? {} : { hostPort }),
        },
      ];
    });
    const status = aborted()
      ? 'cancelled'
      : readyOnes.length === components.length
        ? 'ready'
        : readyOnes.length === 0
          ? 'failed'
          : 'partial';
    return ok({
      status,
      components,
      internal: readyOnes.flatMap((component) =>
        stack.ports
          .filter((mapping) => mapping.toolchain?.toLowerCase() === component.alias.toLowerCase())
          .map((mapping) => ({ alias: component.alias, containerPort: mapping.containerPort })),
      ),
      previews,
    });
  }

  return {
    start(input) {
      if (inFlight !== undefined) {
        return Promise.resolve(
          reject(
            'in-progress',
            'A composition start is already in progress: stop it or wait for it.',
          ),
        );
      }
      const parsed = parse(input);
      if (!parsed.ok) return Promise.resolve(parsed);
      const pending = start(parsed.value).finally(() => {
        inFlight = undefined;
      });
      settling = pending;
      return pending;
    },

    async stop() {
      const before = [...live.entries()];
      inFlight?.abort();
      // The start in flight cancels what it was waiting on and starts nothing else.
      await settling.catch(() => undefined);
      const after = [...live.entries()];
      for (const [handle] of after) handle.cancel();
      // Keyed by handle: a run active before and after the abort counts once, in start order.
      const stopped = new Map([...before, ...after]);
      await Promise.all(
        [...stopped.keys()].map((handle) => handle.finished.catch(() => undefined)),
      );
      return { stopped: [...stopped.values()] };
    },
  };
}
