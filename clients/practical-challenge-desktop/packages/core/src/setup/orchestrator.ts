import { parseStack, stackFromWire, type Stack } from '@tpi/contracts';
import { backoffDelayMs, DEFAULT_BACKOFF } from '../backoff';
import { createCancellationToken, type CancellationToken } from '../cancellation';
import { buildEnvDegradedEvent } from '../environment-events';
import { SessionEndedError } from '../errors';
import type { AppEventSink } from '../ports/app-event-sink';
import type { HostOs } from '../ports/host-system';
import type { Schedule } from '../ports/scheduler';
import type { StoredSession } from '../ports/secure-storage';
import {
  WORKSPACE_PROVISIONING_BUDGET_MS,
  WORKSPACE_PROVISIONING_DEFAULT_RETRY_AFTER_SEC,
  WORKSPACE_PROVISIONING_JITTER_MS,
  WORKSPACE_PROVISIONING_MAX_RETRY_AFTER_MS,
} from '../repository-provisioning';
import { deriveAttemptIdentity, stackHashOf, type AttemptIdentity } from './attempt';
import { boundedBy } from './deadline';
import { validateRepoTarget, type RepoPolicy } from './repo-target';
import { toSetupView } from './view';
import {
  SETUP_STEP_IDS,
  STATE_OF_STEP,
  type SetupActivationView,
  type SetupCancelCause,
  type SetupCleanupPort,
  type SetupContext,
  type SetupDetail,
  type SetupFailure,
  type SetupFailureClass,
  type SetupRecord,
  type SetupSessionLoader,
  type SetupSessionSource,
  type SetupState,
  type SetupStateStorePort,
  type SetupStepId,
  type SetupStepStatus,
  type SetupSteps,
  type SetupView,
  type StepFailure,
  type StepOutcome,
} from './types';
import { m } from '../messages/index';

/**
 * The environment setup that runs by itself after pairing (DSK-005, DSK-006, DSK-012, DSK-016,
 * DSK-020; design `environment-setup`, sections 2 and 3).
 *
 * The orchestrator owns the SEQUENCE and nothing else: validate the delivered challenge, then ask
 * the five step ports in order (images, workspace, repository, editor, report). It never touches
 * Docker, Git or files; the ports do. It guarantees:
 *
 * - gating: a run starts only for an `active` paired session whose requirement checks passed;
 * - single flight: a trigger while a run is in progress answers the current view;
 * - cancellation: abort the step, wait for it up to 10 s, remove the session's containers, keep
 *   volumes (design 2.5);
 * - session binding: every resource is labelled with the PAIRED session id; the workspace follows the
 *   attempt identity (design 3);
 * - ordering: the startup leftover scan finishes before the first step (design 2.3).
 */

/** Total attempts of a step that said `retry: 'yes'` (IDE-019): the first call and two retries. */
const MAX_ATTEMPTS = 3;
/** How long a cancel waits for a step to settle after the abort (design 2.5). */
const ABORT_GRACE_MS = 10_000;
/** The event sink gets this long to take an event the setup produces (DSK-019: never block readiness). */
const EVENT_SINK_BUDGET_MS = 5_000;
/** A logout during REPORTING waits this long for the report to stop after the abort. */
const REPORT_END_GRACE_MS = 2_000;
/** IDE-019 backoff for the retries the app originates: cap 60 s (design 2.2). */
const STEP_BACKOFF = { ...DEFAULT_BACKOFF, capMs: 60_000 };
/** The reason of a repository the backend is still creating: its own retry budget, not MAX_ATTEMPTS. */
const WORKSPACE_PROVISIONING_REASON = 'workspace-provisioning';
/** Wait between two tries of that class: the capped `Retry-After` plus up to 1 s of jitter. */
const WORKSPACE_BACKOFF = {
  baseMs: WORKSPACE_PROVISIONING_JITTER_MS,
  capMs: WORKSPACE_PROVISIONING_JITTER_MS,
  maxRetryAfterMs: WORKSPACE_PROVISIONING_MAX_RETRY_AFTER_MS,
};

const STEPS_AFTER_VALIDATE = ['images', 'workspace', 'repository', 'editor', 'report'] as const;

export type SetupStartDecision = 'ok' | 'no-active-session' | 'checks-not-passed';

/**
 * Result of waiting for authoritative READY + a live desktop before the repository clone. The gate
 * is absent for legacy attempts, which keep the old sequence untouched.
 */
export type ActivationWaitOutcome =
  | { readonly kind: 'ready'; readonly activation: SetupActivationView }
  | { readonly kind: 'aborted'; readonly activation: SetupActivationView; readonly reason: string }
  | { readonly kind: 'session-ended' };

export interface ActivationGate {
  /**
   * Resolves when the attempt is activated (repository READY and the desktop connected), when the
   * server recorded a terminal technical abort, or when the session ended. A client-side timeout is
   * never a server cancellation: the gate reports what the server says and keeps the identity.
   */
  wait(options: {
    readonly signal: CancellationToken;
    readonly onProgress: (activation: SetupActivationView) => void;
  }): Promise<ActivationWaitOutcome>;
  /**
   * After the session was lost while this gate was waiting: the terminal technical abort the server
   * recorded, when there is one. The status read stays available after revocation for this reason.
   */
  terminal?(): Promise<
    { readonly activation: SetupActivationView; readonly reason: string } | undefined
  >;
}

export interface SetupOrchestratorDeps {
  /** The pairing's state machine: the session must be `active`, and its end cancels the setup. */
  readonly session: SetupSessionSource;
  /** The paired session as stored by the exchange (carries `stackWire`, the attempt id and the repo). */
  readonly paired: SetupSessionLoader;
  /** The requirement checks passed right now (re-read on every trigger: the renderer is never trusted). */
  readonly checksPassed: () => boolean;
  /** Resolves when the startup leftover scan finished. It may reject: that is logged, not fatal. */
  readonly startupReady?: () => Promise<unknown>;
  readonly steps: SetupSteps;
  /** Present only for attempts that opted into async activation (revision 1). */
  readonly activation?: ActivationGate;
  readonly cleanup: SetupCleanupPort;
  readonly store: SetupStateStorePort;
  /** Lowercase hex SHA-256 of the UTF-8 bytes of a string (the core has no crypto of its own). */
  readonly hashText: (text: string) => string;
  /** Wall clock in epoch milliseconds, for the record. */
  readonly now: () => number;
  readonly schedule: Schedule;
  /** A number in `[0, 1)` for the backoff jitter. */
  readonly random: () => number;
  /** A line for the developer log: never a secret, a URL or a value of the stack. */
  readonly onWarning: (message: string) => void;
  /** Diagnostic callback; failure details are not persisted or exposed to the renderer. */
  readonly onStepFailure?: (step: SetupStepId, failure: StepFailure) => void;
  /**
   * The volume name this build really uses for an attempt key. Defaults to `tpi-ws-<key>` (the design's
   * attempt-keyed volume); a build whose provider still names volumes differently says so here.
   */
  readonly workspaceVolume?: (attemptKey: string, sessionId: string) => string;
  /**
   * P2 of the repository port: where `repo.url` may point (the backend) and which branch names are
   * valid. A challenge whose repository is not acceptable fails in `VALIDATING` as `repo-not-allowed`
   * before anything is downloaded. Without it the repository is not checked here (tests).
   */
  readonly repoPolicy?: RepoPolicy;
  /** Static notices for the student (for example "the repository is a local fixture"). */
  readonly notices?: readonly string[];
  /**
   * Moves the session to `lost` when a step (the repository provisioner, DSK-018) learned that it
   * ended while the session state still says `active`: the student then sees the lost-session screen
   * with "Open in web" and no Retry (DSK-006). Not called when the session is already not active.
   */
  readonly markSessionLost?: () => Promise<void>;
  /**
   * Where `ENV_DEGRADED` goes when the Docker daemon stops during the setup (DSK-015). Optional: a
   * build without telemetry simply reports nothing.
   */
  readonly events?: AppEventSink;
  /**
   * The host system: a Docker daemon that refuses the user midway is explained with that system's
   * group fix (DSK-031). Without it the message is the generic one.
   */
  readonly os?: HostOs;
}

export interface SetupOrchestrator {
  view(): SetupView;
  /** Whether a trigger would start a run now. */
  canStart(): SetupStartDecision;
  /** Starts a run when allowed; otherwise (or while one is in flight, or READY) answers the current view. */
  start(): Promise<SetupView>;
  /** The student's Retry after FAILED or CANCELLED. The same gate as `start`. */
  retry(): Promise<SetupView>;
  /** Cancels a run in `VALIDATING` to `STARTING_IDE`; ignored while reporting, READY, FAILED and idle. */
  cancel(cause: SetupCancelCause): Promise<SetupView>;
  /** Removes the session's containers and goes back to IDLE (READY, FAILED, CANCELLED). Never while running. */
  release(): Promise<SetupView>;
  /** The requirement checks may have changed: starts a run when the gate is now open and nothing ran. */
  checksChanged(): void;
  subscribe(listener: (view: SetupView) => void): () => void;
  /** Resolves when no run, cancellation or cleanup is in flight. For tests and the headless demo. */
  whenSettled(): Promise<void>;
  /** Waits for the observed session end teardown, including reporting grace and cleanup. */
  whenSessionEnded(): Promise<void>;
}

interface RecordBase {
  readonly sessionId: string;
  readonly attempt: AttemptIdentity;
  readonly stackHash?: string;
  provisionedAt?: string;
  ideStartedAt?: string;
  reportedHash?: string;
}

interface Run {
  readonly token: CancellationToken;
  readonly sessionId: string;
  promise: Promise<void>;
  /** A step port was reached: the run may have created containers, so a stop removes them. */
  touched: boolean;
  /** The run is inside the activation gate: a lost session may still carry a technical abort. */
  activationPending?: boolean;
  step: SetupStepId;
  base?: RecordBase;
  cancelling?: Promise<void>;
  cancellationPending?: boolean;
}

const pendingStatuses = (): Record<SetupStepId, SetupStepStatus> => ({
  validate: 'pending',
  images: 'pending',
  workspace: 'pending',
  repository: 'pending',
  editor: 'pending',
  report: 'pending',
});

/** A function, so a check after an `await` is not narrowed to the value it had before it. */
const isAborted = (current: Run): boolean => current.token.aborted;

const isRunningState = (state: SetupState): boolean =>
  state.kind !== 'IDLE' &&
  state.kind !== 'READY' &&
  state.kind !== 'FAILED' &&
  state.kind !== 'CANCELLED';

export function createSetupOrchestrator(deps: SetupOrchestratorDeps): SetupOrchestrator {
  let state: SetupState = { kind: 'IDLE' };
  let statuses = pendingStatuses();
  let detail: SetupDetail | undefined;
  let retrying: { step: SetupStepId; attempt: number; of: number } | undefined;
  let preparing: SetupView['preparing'];
  let activation: SetupActivationView | undefined;
  /** Worded when the view is built, so a notice on screen follows a change of language. */
  let runNotices: (() => string)[] = [];
  let run: Run | undefined;
  let lastSessionKind = deps.session.get().kind;
  /** The session a run was already started for: a gate that opens later never restarts what ran. */
  let startedFor: string | undefined;
  let pendingCleanup: Promise<void> = Promise.resolve();
  let cleanupInFlight: Promise<void> | undefined;
  let sessionEnding: Promise<void> = Promise.resolve();
  const inflight = new Set<Promise<unknown>>();
  const listeners = new Set<(view: SetupView) => void>();

  // -------------------------------------------------------------------------------------------
  // View
  // -------------------------------------------------------------------------------------------

  const view = (): SetupView =>
    toSetupView({
      state,
      cancelling: run?.cancellationPending === true,
      statuses,
      ...(detail === undefined ? {} : { detail }),
      ...(retrying === undefined ? {} : { retrying }),
      ...(preparing === undefined ? {} : { preparing }),
      ...(activation === undefined ? {} : { activation }),
      notices: [...(deps.notices ?? []), ...runNotices.map((notice) => notice())],
      sessionActive: deps.session.get().kind === 'active',
      checksPassed: deps.checksPassed(),
      ...(deps.os === undefined ? {} : { os: deps.os }),
    });

  function publish(): void {
    const current = view();
    for (const listener of [...listeners]) {
      try {
        listener(current);
      } catch {
        // A broken listener must not stop the sequence or the other listeners.
      }
    }
  }

  const warn = (message: string): void => {
    try {
      deps.onWarning(message);
    } catch {
      // Logging is best effort.
    }
  };

  function track<T>(promise: Promise<T>): Promise<T> {
    inflight.add(promise);
    const forget = (): void => {
      inflight.delete(promise);
    };
    promise.then(forget, forget);
    return promise;
  }

  function canStart(): SetupStartDecision {
    if (deps.session.get().kind !== 'active') return 'no-active-session';
    return deps.checksPassed() ? 'ok' : 'checks-not-passed';
  }

  // -------------------------------------------------------------------------------------------
  // Persistence (an index: Docker is the source of truth)
  // -------------------------------------------------------------------------------------------

  async function persist(
    current: Run,
    extra: { failure?: SetupFailure; cancelled?: SetupCancelCause } = {},
  ): Promise<void> {
    const base = current.base;
    if (base === undefined) return;
    const record: SetupRecord = {
      version: 1,
      sessionId: base.sessionId,
      attemptKey: base.attempt.key,
      attemptKeySource: base.attempt.source,
      workspaceVolume: base.attempt.workspaceVolume,
      ...(base.stackHash === undefined ? {} : { stackHash: base.stackHash }),
      lastStep: current.step,
      ...(extra.failure === undefined
        ? {}
        : {
            failure: {
              step: extra.failure.step,
              reason: extra.failure.reason,
              failureClass: extra.failure.failureClass,
              retryable: extra.failure.retryable,
            },
          }),
      ...(extra.cancelled === undefined ? {} : { cancelled: extra.cancelled }),
      ...(base.provisionedAt === undefined ? {} : { provisionedAt: base.provisionedAt }),
      ...(base.ideStartedAt === undefined ? {} : { ideStartedAt: base.ideStartedAt }),
      ...(base.reportedHash === undefined ? {} : { reportedHash: base.reportedHash }),
      updatedAt: new Date(deps.now()).toISOString(),
    };
    try {
      await deps.store.save(record);
    } catch {
      warn('The setup record could not be written; the sequence goes on without it.');
    }
  }

  async function loadPrevious(): Promise<SetupRecord | undefined> {
    try {
      return await deps.store.load();
    } catch {
      warn('The setup record could not be read; the sequence goes on without it.');
      return undefined;
    }
  }

  // -------------------------------------------------------------------------------------------
  // Cleanup and cancellation
  // -------------------------------------------------------------------------------------------

  /** Removes the session's containers and networks; volumes stay (DSK-009). Never rejects. */
  function startCleanup(sessionId: string): Promise<void> {
    const clean = async (): Promise<void> => {
      try {
        await deps.cleanup.shutdown(sessionId);
      } catch {
        warn('The cleanup of the session containers failed; the next start cleans them by label.');
      }
    };
    const cleaning = cleanupInFlight === undefined ? clean() : cleanupInFlight.then(clean);
    cleanupInFlight = cleaning;
    pendingCleanup = cleaning;
    void cleaning.then(() => {
      if (cleanupInFlight === cleaning) cleanupInFlight = undefined;
    });
    return track(cleaning);
  }

  /** The abort grace period: resolves `true` when `promise` settled, `false` after 10 s. */
  function settledWithin(promise: Promise<void>, ms: number): Promise<boolean> {
    return new Promise((resolve) => {
      const stopTimer = deps.schedule(() => {
        resolve(false);
      }, ms);
      const done = (): void => {
        stopTimer();
        resolve(true);
      };
      promise.then(done, done);
    });
  }

  /** Records the cancellation: step reverted to pending, containers removed when something ran. */
  async function settleCancelled(current: Run, cause: SetupCancelCause): Promise<void> {
    if (current.touched) await startCleanup(current.sessionId);
    if (statuses[current.step] === 'active') statuses = { ...statuses, [current.step]: 'pending' };
    detail = undefined;
    retrying = undefined;
    state = { kind: 'CANCELLED', cause };
    await persist(current, { cancelled: cause });
    current.cancellationPending = false;
    publish();
  }

  /** Cancels `current` from outside its own flow: abort, wait up to 10 s, then settle. */
  function cancelRun(current: Run, cause: SetupCancelCause): Promise<void> {
    if (current.cancelling !== undefined) return current.cancelling;
    current.cancellationPending = true;
    const cancelling = Promise.resolve().then(async () => {
      const settled = await settledWithin(current.promise, ABORT_GRACE_MS);
      if (!settled) {
        warn(
          'The step did not settle within 10 seconds after the abort; continuing with the cleanup.',
        );
      }
      await settleCancelled(current, cause);
    });
    current.cancelling = track(cancelling);
    publish();
    current.token.abort();
    return current.cancelling;
  }

  /** The run cancels itself (a step reported the end of the session). */
  async function cancelFromInside(current: Run, cause: SetupCancelCause): Promise<void> {
    if (current.cancelling !== undefined) {
      await current.cancelling;
      return;
    }
    current.cancellationPending = true;
    current.cancelling = track(Promise.resolve().then(() => settleCancelled(current, cause)));
    publish();
    current.token.abort();
    await current.cancelling;
  }

  // -------------------------------------------------------------------------------------------
  // The run
  // -------------------------------------------------------------------------------------------

  function wait(current: Run, ms: number): Promise<void> {
    return new Promise((resolve) => {
      const stopTimer = deps.schedule(() => {
        resolve();
      }, ms);
      current.token.onAbort(() => {
        stopTimer();
        resolve();
      });
    });
  }

  /** The leftover scan finishes first (design 2.3). A cancel or a failing scan does not block it. */
  function waitForStartup(current: Run): Promise<void> {
    if (deps.startupReady === undefined) return Promise.resolve();
    const ready = deps.startupReady();
    return new Promise((resolve) => {
      current.token.onAbort(resolve);
      ready.then(
        () => {
          resolve();
        },
        () => {
          if (isAborted(current) || run !== current) {
            resolve();
            return;
          }
          warn('The startup scan of leftovers failed; setup cleans this session by label itself.');
          void startCleanup(current.sessionId).then(resolve);
        },
      );
    });
  }

  async function markSessionLost(current: Run): Promise<void> {
    const session = deps.session.get();
    if (
      deps.markSessionLost === undefined ||
      session.kind !== 'active' ||
      session.sessionId !== current.sessionId
    ) {
      return;
    }
    try {
      await deps.markSessionLost();
    } catch {
      warn('The session could not be marked as lost.');
    }
  }

  async function failRun(current: Run, failure: SetupFailure): Promise<void> {
    if (isAborted(current) || state.kind === 'FAILED') return;
    statuses = { ...statuses, [failure.step]: 'failed' };
    detail = undefined;
    retrying = undefined;
    // The cleanup starts BEFORE the failure is shown: `pendingCleanup` is set at once, so a Retry that
    // arrives in the very callback that publishes FAILED waits for it instead of overtaking it and
    // having its new containers removed by the old run's cleanup.
    const cleaning = current.touched ? startCleanup(current.sessionId) : undefined;
    state = { kind: 'FAILED', failure };
    publish();
    await persist(current, { failure });
    await cleaning;
    await reportDegradation(failure);
  }

  /**
   * `ENV_DEGRADED` (DSK-015): only for a daemon or IDE that stopped unexpectedly.
   * Configuration, network and authentication failures are not degradations. Best effort: the
   * failure is already shown, and a sink that is down must not hide it.
   */
  async function reportDegradation(failure: SetupFailure): Promise<void> {
    const component =
      failure.reason === 'daemon-unavailable'
        ? 'DOCKER'
        : failure.step === 'editor' && failure.reason === 'ide-exited'
          ? 'IDE'
          : undefined;
    if (deps.events === undefined || component === undefined) return;
    try {
      const handed = await boundedBy(
        deps.events.append(
          buildEnvDegradedEvent({
            component,
            reason: failure.reason,
            detectedAtMs: deps.now(),
          }),
        ),
        { ms: EVENT_SINK_BUDGET_MS, schedule: deps.schedule },
      );
      if (handed.kind === 'timeout') {
        warn('The environment degradation was not answered by the event sink in time.');
      }
    } catch {
      warn('The environment degradation could not be reported.');
    }
  }

  const failureOf = (
    step: SetupStepId,
    reason: string,
    failureClass: SetupFailureClass,
    retryable = false,
    retryAfterSec?: number,
    disk?: SetupFailure['disk'],
  ): SetupFailure => ({
    step,
    reason,
    failureClass,
    retryable,
    ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
    ...(disk === undefined ? {} : { disk }),
  });

  /**
   * The backend is still creating the repository (`workspace-provisioning`): waits `Retry-After`
   * (capped, plus jitter) and says to call the step again, until the class budget is spent. That
   * budget is wall-clock time and independent of the 3 attempts of the other retryable reasons.
   */
  async function waitForWorkspace(
    current: Run,
    id: SetupStepId,
    failure: StepFailure,
    progress: { since: number; tries: number } | undefined,
  ): Promise<{ progress: { since: number; tries: number }; again: boolean }> {
    const now = deps.now();
    const next = { since: progress?.since ?? now, tries: (progress?.tries ?? 0) + 1 };
    const retryAfterSec =
      failure.retryAfterSec !== undefined && failure.retryAfterSec > 0
        ? failure.retryAfterSec
        : WORKSPACE_PROVISIONING_DEFAULT_RETRY_AFTER_SEC;
    const delayMs = backoffDelayMs(0, WORKSPACE_BACKOFF, deps.random, retryAfterSec);
    if (now - next.since + delayMs > WORKSPACE_PROVISIONING_BUDGET_MS) {
      return { progress: next, again: false };
    }
    retrying = undefined;
    detail = undefined;
    preparing = {
      step: id,
      attempt: next.tries,
      elapsedSec: Math.floor((now - next.since) / 1000),
      budgetSec: Math.floor(WORKSPACE_PROVISIONING_BUDGET_MS / 1000),
    };
    publish();
    await wait(current, delayMs);
    return { progress: next, again: !isAborted(current) };
  }

  /** One step with the in-step retries of IDE-019. Every exception becomes an outcome. */
  async function runStep(
    current: Run,
    id: Exclude<SetupStepId, 'validate'>,
    context: SetupContext,
  ): Promise<StepOutcome> {
    // A `workspace-provisioning` answer never spends one of the MAX_ATTEMPTS tries.
    let provisioning: { since: number; tries: number } | undefined;
    try {
      for (let attempt = 1; ;) {
        let outcome: StepOutcome;
        try {
          outcome = await deps.steps[id].run(context, {
            signal: current.token,
            onDetail: (next) => {
              if (isAborted(current) || current.step !== id) return;
              detail = next;
              publish();
            },
          });
        } catch (error) {
          if (error instanceof SessionEndedError) {
            outcome = { kind: 'session-ended' };
          } else {
            // Name only: a message may carry a path or a value that must not reach a log.
            warn(`The ${id} step threw ${error instanceof Error ? error.name : 'a non-error'}.`);
            outcome = {
              kind: 'failed',
              failure: { reason: 'internal', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' },
            };
          }
        }
        if (isAborted(current) || outcome.kind !== 'failed') return outcome;

        const { failure } = outcome;
        try {
          deps.onStepFailure?.(id, failure);
        } catch {
          // Diagnostics must not affect setup.
        }
        if (failure.reason === WORKSPACE_PROVISIONING_REASON) {
          if (deps.session.get().kind !== 'active') return { kind: 'session-ended' };
          const waited = await waitForWorkspace(current, id, failure, provisioning);
          provisioning = waited.progress;
          if (!waited.again) return outcome;
          continue;
        }

        const limit = failure.retry === 'yes' ? MAX_ATTEMPTS : failure.retry === 'once' ? 2 : 1;
        if (attempt >= limit) return outcome;
        // A `once` failure (a rejected token) is retried only while the session still stands.
        if (deps.session.get().kind !== 'active') return { kind: 'session-ended' };

        retrying = { step: id, attempt: attempt + 1, of: limit };
        detail = undefined;
        publish();
        await wait(
          current,
          backoffDelayMs(attempt - 1, STEP_BACKOFF, deps.random, failure.retryAfterSec),
        );
        if (isAborted(current)) return outcome;
        retrying = undefined;
        attempt += 1;
      }
    } finally {
      preparing = undefined;
    }
  }

  async function validate(
    current: Run,
    previous: SetupRecord | undefined,
  ): Promise<SetupContext | 'stopped'> {
    const stored: StoredSession | undefined = await deps.paired.load();
    if (isAborted(current)) return 'stopped';
    if (stored === undefined || stored.sessionId !== current.sessionId) {
      await cancelFromInside(current, 'session-ended');
      return 'stopped';
    }

    const attempt = deriveAttemptIdentity(
      {
        sessionId: current.sessionId,
        attemptId: stored.attemptId,
      },
      deps.hashText,
    );
    const identity: AttemptIdentity =
      deps.workspaceVolume === undefined
        ? attempt
        : { ...attempt, workspaceVolume: deps.workspaceVolume(attempt.key, current.sessionId) };

    const wire = stored.stackWire;
    let stackHash: string | undefined;
    let parsed: Stack | undefined;
    if (wire !== undefined) {
      try {
        stackHash = stackHashOf(wire, deps.hashText);
      } catch {
        warn('The delivered stack is not JSON data, so it cannot be hashed.');
      }
      try {
        const result = parseStack(stackFromWire(wire));
        if (result.ok) {
          parsed = result.value;
        } else {
          // Paths only, never values: the stack is the teacher's, but a path is enough to find it.
          warn(
            `The delivered stack is invalid at: ${result.error.issues.map((i) => i.path || '(root)').join(', ')}.`,
          );
        }
      } catch {
        warn('The delivered stack could not be read.');
      }
    }

    const sameAttempt = previous?.attemptKey === identity.key;
    current.base = {
      sessionId: current.sessionId,
      attempt: identity,
      ...(stackHash === undefined ? {} : { stackHash }),
      // Milestones of the same attempt survive a new session; the report hash is per session.
      ...(sameAttempt && previous.provisionedAt !== undefined
        ? { provisionedAt: previous.provisionedAt }
        : {}),
      ...(sameAttempt && previous.ideStartedAt !== undefined
        ? { ideStartedAt: previous.ideStartedAt }
        : {}),
      // Never restore report delivery evidence from a student-editable store.
    };

    if (wire === undefined) {
      await failRun(current, failureOf('validate', 'pair-again', 'SESSION_ENDED'));
      return 'stopped';
    }
    if (parsed === undefined || stackHash === undefined) {
      await failRun(current, failureOf('validate', 'stack-invalid', 'CHALLENGE_CONFIG'));
      return 'stopped';
    }
    if (deps.repoPolicy !== undefined && !validateRepoTarget(stored.repo, deps.repoPolicy).ok) {
      // Never the address itself in a log: it embeds the session.
      warn('The delivered repository is not acceptable for this backend.');
      await failRun(current, failureOf('validate', 'repo-not-allowed', 'CHALLENGE_CONFIG'));
      return 'stopped';
    }

    if (
      previous !== undefined &&
      previous.attemptKey !== identity.key &&
      identity.source === 'session-fallback' &&
      (previous.provisionedAt !== undefined ||
        SETUP_STEP_IDS.indexOf(previous.lastStep) >= SETUP_STEP_IDS.indexOf('workspace'))
    ) {
      runNotices = [...runNotices, () => m('setupOrchestrator.se-conservo-un-espacio-de')];
    }

    return Object.freeze({
      sessionId: current.sessionId,
      attempt: identity,
      repo: {
        url: stored.repo.url,
        branch: stored.repo.branch,
        ...(stored.repo.authorLogin === undefined ? {} : { authorLogin: stored.repo.authorLogin }),
        ...(stored.repo.authorEmail === undefined ? {} : { authorEmail: stored.repo.authorEmail }),
      },
      // The delivered stack runs until the images step says it had to substitute it (development only).
      stack: parsed,
      deliveredStack: parsed,
      stackWire: wire,
      stackHash,
      ...(current.base.reportedHash === undefined
        ? {}
        : { reportedHash: current.base.reportedHash }),
      ...(sameAttempt && previous.ideStartedAt !== undefined
        ? { previousIdeStartedAt: previous.ideStartedAt }
        : {}),
      ...(sameAttempt && previous.provisionedAt !== undefined
        ? { previousProvisionedAt: previous.provisionedAt }
        : {}),
    });
  }

  /**
   * Waits for READY + a server-observed live desktop before the clone (revision 1). This is not the
   * two-minute preparation limit: after READY the server's technical lifetime / absolute deadline
   * bound the wait, and the gate only reports what the server says. Keeps the same attempt identity:
   * an app-first session is already connected by its heartbeat.
   */
  const isFailedState = (): boolean => state.kind === 'FAILED';

  /** Server technical reasons are UPPER_SNAKE; the student support code uses lowercase hyphens. */
  const supportReason = (reason: string): string => reason.toLowerCase().replaceAll('_', '-');

  async function waitForActivation(current: Run): Promise<boolean> {
    const gate = deps.activation;
    if (gate === undefined) return true;
    current.activationPending = true;
    state = { kind: 'PROVISIONING_REPOSITORY' };
    statuses = { ...statuses, repository: 'active' };
    detail = { kind: 'activation', phase: 'preparing-repository' };
    publish();

    let outcome: ActivationWaitOutcome;
    try {
      outcome = await gate.wait({
        signal: current.token,
        onProgress: (next) => {
          if (isAborted(current)) return;
          activation = next;
          if (next.phase !== undefined) detail = { kind: 'activation', phase: next.phase };
          publish();
        },
      });
    } catch {
      warn('The activation wait failed unexpectedly.');
      outcome = {
        kind: 'aborted',
        activation: { state: 'ABORTED', technicalAbortReason: 'activation-wait-failed' },
        reason: 'activation-wait-failed',
      };
    } finally {
      current.activationPending = false;
    }

    detail = undefined;
    retrying = undefined;
    if (outcome.kind === 'session-ended') {
      // A terminal technical abort already failed the run before this wait was aborted: never
      // overwrite that truthful state with a generic session-ended cancellation.
      if (isFailedState()) return false;
      await cancelFromInside(current, 'session-ended');
      await markSessionLost(current);
      return false;
    }
    activation = outcome.activation;
    if (outcome.kind === 'ready') {
      statuses = { ...statuses, repository: 'pending' };
      publish();
      return true;
    }
    if (isFailedState()) {
      current.token.abort();
      return false;
    }
    await failRun(
      current,
      failureOf('repository', supportReason(outcome.reason), 'ATTEMPT_CLOSED', false),
    );
    return false;
  }

  /** The terminal technical abort the gate saw, when the session was lost while waiting. */
  async function activationTerminal(): Promise<
    { readonly activation: SetupActivationView; readonly reason: string } | undefined
  > {
    if (deps.activation?.terminal === undefined) {
      return undefined;
    }
    try {
      return await deps.activation.terminal();
    } catch {
      return undefined;
    }
  }

  async function execute(current: Run): Promise<void> {
    try {
      await pendingCleanup;
      await waitForStartup(current);
      if (isAborted(current)) return;
      const previous = await loadPrevious();
      if (isAborted(current)) return;

      const validated = await validate(current, previous);
      if (validated === 'stopped') return;
      let context: SetupContext = validated;
      statuses = { ...statuses, validate: 'done' };
      publish();

      for (const id of STEPS_AFTER_VALIDATE) {
        if (isAborted(current)) return;
        current.step = id;
        current.touched = true;
        state = { kind: STATE_OF_STEP[id] };
        statuses = { ...statuses, [id]: 'active' };
        detail = undefined;
        retrying = undefined;
        publish();
        await persist(current);
        if (isAborted(current)) return;

        const outcome = await runStep(current, id, context);
        if (isAborted(current)) return;
        detail = undefined;
        retrying = undefined;

        if (outcome.kind === 'session-ended') {
          if (id === 'report') {
            statuses = { ...statuses, report: 'skipped' };
            continue;
          }
          await cancelFromInside(current, 'session-ended');
          // After the cancellation settled (it never waits for the end of this very run): a step that
          // learned the session is over while the state still says `active` makes it `lost`.
          await markSessionLost(current);
          return;
        }
        if (outcome.kind === 'failed') {
          if (id === 'report') {
            // The report never blocks readiness: it is kept pending and handed later (design 8).
            warn(`The environment report was not handed over (${outcome.failure.reason}).`);
            statuses = { ...statuses, report: 'skipped' };
            continue;
          }
          await failRun(
            current,
            failureOf(
              id,
              outcome.failure.reason,
              outcome.failure.failureClass,
              outcome.failure.retry !== 'no',
              outcome.failure.retryAfterSec,
              outcome.failure.disk,
            ),
          );
          return;
        }

        statuses = { ...statuses, [id]: outcome.kind === 'done' ? 'done' : 'skipped' };
        if (outcome.notice !== undefined) runNotices = [...runNotices, outcome.notice];
        if (outcome.kind === 'done') {
          // What the step learned travels on; a context nobody changed stays the very same object.
          if (
            outcome.stack !== undefined ||
            outcome.images !== undefined ||
            outcome.workspace !== undefined
          ) {
            context = Object.freeze({
              ...context,
              ...(outcome.stack === undefined ? {} : { stack: outcome.stack }),
              ...(outcome.images === undefined ? {} : { images: outcome.images }),
              ...(outcome.workspace === undefined ? {} : { workspace: outcome.workspace }),
            });
          }
          if (current.base !== undefined && outcome.reportedHash !== undefined) {
            current.base.reportedHash = outcome.reportedHash;
          }
        }
        const at = new Date(deps.now()).toISOString();
        if (current.base !== undefined && outcome.kind === 'done') {
          if (id === 'repository') current.base.provisionedAt ??= at;
          if (id === 'editor') current.base.ideStartedAt = at;
        }
        if (id === 'workspace') {
          if (isAborted(current)) return;
          if (!(await waitForActivation(current))) return;
        }
      }

      await persist(current);
      if (isAborted(current)) return;
      state = { kind: 'READY' };
      publish();
    } catch {
      if (isAborted(current)) return;
      warn(`The setup sequence failed unexpectedly at the ${current.step} step.`);
      await failRun(current, failureOf(current.step, 'internal', 'ENVIRONMENT_BROKEN'));
    }
  }

  function trigger(): Promise<SetupView> {
    if (
      run?.cancellationPending === true ||
      isRunningState(state) ||
      state.kind === 'READY' ||
      canStart() !== 'ok'
    ) {
      return Promise.resolve(view());
    }
    const active = deps.session.get();
    if (active.kind !== 'active') return Promise.resolve(view());

    const current: Run = {
      token: createCancellationToken(),
      sessionId: active.sessionId,
      promise: Promise.resolve(),
      touched: false,
      step: 'validate',
    };
    run = current;
    startedFor = active.sessionId;
    statuses = { ...pendingStatuses(), validate: 'active' };
    detail = undefined;
    retrying = undefined;
    activation = undefined;
    runNotices = [];
    state = { kind: 'VALIDATING' };
    publish();
    current.promise = track(execute(current));
    return Promise.resolve(view());
  }

  // -------------------------------------------------------------------------------------------
  // The session ends (lost, logout, blocked)
  // -------------------------------------------------------------------------------------------

  function toIdle(): void {
    state = { kind: 'IDLE' };
    statuses = pendingStatuses();
    detail = undefined;
    retrying = undefined;
    activation = undefined;
    runNotices = [];
    publish();
  }

  async function sessionEnded(kind: string): Promise<void> {
    const current = run;
    // CANCELLED can already be the internal state while its record is still being saved.
    // Join the external cancellation task, rather than clearing its guard or waiting on
    // the run itself (an internally initiated cancellation is part of that run).
    if (current?.cancellationPending === true && current.cancelling !== undefined) {
      await current.cancelling;
      if (kind !== 'lost') toIdle();
      else publish();
      return;
    }
    if (current !== undefined && isRunningState(state)) {
      if (state.kind === 'REPORTING') {
        // A hand-off: it gets a moment to stop (the report step honours the abort and bounds its
        // sink), then the sequence is treated as READY. A wedged sink must not hold a logout.
        current.cancellationPending = true;
        publish();
        current.token.abort();
        if (!(await settledWithin(current.promise, REPORT_END_GRACE_MS))) {
          warn(
            'The report did not stop within 2 seconds after the abort; going on with the cleanup.',
          );
        }
      } else {
        // A technical abort revokes the session too: prefer the server's terminal reason over a
        // generic lost/logout screen, and never grant anything from a client-side timeout.
        const terminal = await activationTerminal();
        if (terminal !== undefined) {
          activation = terminal.activation;
          if (state.kind !== 'FAILED') {
            await failRun(
              current,
              failureOf('repository', supportReason(terminal.reason), 'ATTEMPT_CLOSED', false),
            );
          }
          current.token.abort();
          return;
        }
        await cancelRun(current, 'session-ended');
        // A lost session keeps showing why; a logout or a block has nothing left to show.
        if (kind !== 'lost') toIdle();
        else publish();
        return;
      }
    }
    // READY, or a REPORTING that was cut short by the abort above: the containers go either way.
    if ((state.kind === 'READY' || state.kind === 'REPORTING') && current !== undefined) {
      current.cancellationPending = true;
      publish();
      await startCleanup(current.sessionId);
    }
    if (current !== undefined) current.cancellationPending = false;
    if (state.kind !== 'IDLE') toIdle();
    else publish();
  }

  function onSessionChange(next: ReturnType<SetupSessionSource['get']>): void {
    const previousKind = lastSessionKind;
    lastSessionKind = next.kind;
    if (next.kind === 'active') {
      if (previousKind !== 'active') {
        void trigger();
      } else {
        publish();
      }
      return;
    }
    if (previousKind === 'active') {
      // Publish the join promise before sessionEnded publishes a view: external listeners may
      // reenter during that publication and must join this teardown, not the previous one.
      let resolveEnding!: () => void;
      let rejectEnding!: (reason: unknown) => void;
      sessionEnding = track(
        new Promise<void>((resolve, reject) => {
          resolveEnding = resolve;
          rejectEnding = reject;
        }),
      );
      void sessionEnded(next.kind).then(() => {
        // A new session may have become active while the old one was being torn down.
        if (deps.session.get().kind === 'active') void trigger();
        resolveEnding();
      }, rejectEnding);
      return;
    }
    if (run?.cancellationPending === true) publish();
    else if (next.kind === 'unpaired' && state.kind !== 'IDLE' && !isRunningState(state)) toIdle();
    else publish();
  }

  deps.session.subscribe(onSessionChange);

  // -------------------------------------------------------------------------------------------
  // The public surface
  // -------------------------------------------------------------------------------------------

  return {
    view,
    canStart,
    start: trigger,
    retry: trigger,
    async cancel(cause) {
      const current = run;
      if (current?.cancellationPending === true && current.cancelling !== undefined) {
        await current.cancelling;
        return view();
      }
      if (current === undefined || !isRunningState(state) || state.kind === 'REPORTING') {
        return view();
      }
      await cancelRun(current, cause);
      return view();
    },
    async release() {
      const current = run;
      if (current?.cancellationPending === true || isRunningState(state) || state.kind === 'IDLE')
        return view();
      if (current !== undefined) await startCleanup(current.sessionId);
      toIdle();
      return view();
    },
    checksChanged() {
      const session = deps.session.get();
      // Only a session that has not been prepared yet: after a Close the student asks again by hand.
      if (
        state.kind === 'IDLE' &&
        canStart() === 'ok' &&
        session.kind === 'active' &&
        startedFor !== session.sessionId
      ) {
        void trigger();
      } else {
        publish();
      }
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    whenSessionEnded: () => sessionEnding,
    async whenSettled() {
      while (inflight.size > 0) {
        await Promise.allSettled([...inflight]);
      }
    },
  };
}
