import { createHash } from 'node:crypto';
import {
  backendOriginOf,
  createImageProvisioner,
  createSessionResourceCleaner,
  createImagesStep,
  createReportStep,
  createRepositoryStep,
  createSetupOrchestrator,
  createWorkspaceStep,
  type ActivationGate,
  type AppEventSink,
  type ContainerEnginePort,
  type HostSystemPort,
  type PlatformImageSources,
  type RepositoryProvisioner,
  type SessionTokenAccessor,
  type SetupCleanupPort,
  type SetupOrchestrator,
  type SetupSessionLoader,
  type SetupSessionSource,
  type SetupStepPort,
  type SetupStepId,
  type StepFailure,
  type StepOutcome,
  type SetupActivationView,
  type SetupStateStorePort,
  type SetupSteps,
  type VerifiedImage,
} from '@tpi/core';
import { parseDigest, parsePinnedImage } from '@tpi/contracts';
import type { SessionLifecycleStatus } from '@tpi/contracts';
import { loadExampleStack, type ExampleStackName } from './example-stack';
import type { IdeController } from './ide-controller';
import { describeRepositoryProvider } from './repository-provider';
import { createEditorStep } from './setup-steps';
import { unsupportedVmStackReason } from './vm-stack-support';
import { createHttpSessionLifecycle, type SessionLifecycleApi } from './adapters/session-api-http';

export interface AppSetupDeps {
  readonly runtime?: 'docker' | 'vm';
  /** The pairing's state machine (`active` triggers the setup, its end cancels it). */
  readonly session: SetupSessionSource;
  /** The session stored by the exchange: `SessionController.pairedSession`. */
  readonly paired: SetupSessionLoader;
  /** The requirement checks passed (the main process re-reads them, never trusting the renderer). */
  readonly checksPassed: () => boolean;
  /** Resolves when the startup leftover scan finished (design 2.3, ordering fix). */
  readonly startupReady: () => Promise<unknown>;
  readonly ide: IdeController;
  readonly store: SetupStateStorePort;
  /**
   * Docker: images are checked, pulled and read back, the repository provisioner runs on it (the
   * same guarded engine), and the engine version goes into the report.
   */
  readonly engine: ContainerEnginePort;
  /**
   * The disk the images and the workspace live on (checked before the first download), and the host
   * system, which picks the group fix shown when Docker refuses the user midway (DSK-031). The app
   * passes its real host system; a host without `os` gets the generic message.
   */
  readonly host: Pick<HostSystemPort, 'freeDiskBytes'> & Partial<Pick<HostSystemPort, 'os'>>;
  /** Where the IDE, editor gateway and egress proxy images come from in this build. */
  readonly imageSources: PlatformImageSources;
  /** Where `ENV_REPORTED`, `ENV_DEGRADED` and `IDE_RESTARTED` go (telemetry's transport is not ours). */
  readonly events: AppEventSink;
  /**
   * The repository provisioner of this build (DSK-018): the fixture mock in development, and
   * `undefined` in a packaged build until the Git owner's adapter exists, which makes the repository
   * step fail with `repository-provider-missing` (never a silent skip).
   */
  readonly provisioner: RepositoryProvisioner | undefined;
  /** The token accessor of the session token keeper, for the provisioner (in memory, never kept). */
  readonly credentials: SessionTokenAccessor;
  /**
   * Public session lifecycle client (heartbeat + status). Omitted: this build creates the real one
   * from `apiGatewayUrl`. `false` disables it (a test that does not exercise it).
   */
  readonly lifecycle?: SessionLifecycleApi | false;
  /** Asks the token keeper whether the session still stands (after a rejected token). */
  readonly verifySession: () => Promise<'active' | 'ended'>;
  /**
   * Every successful lifecycle status read of the CURRENT authenticated session, with the server's
   * `Date` header when the answer carried it. This is the deadline coordinator's input: it is fed from
   * the activation poll, from the status probe at the start of the lifecycle and after every successful
   * heartbeat. Absent: no status is forwarded and the setup keeps its previous behavior.
   */
  readonly onLifecycleStatus?: (status: SessionLifecycleStatus, serverDateMs?: number) => void;
  /**
   * Whether the deadline coordinator already locked this session (the academic cutoff passed and it is
   * sealing or delivering). The activation gate asks it before the repository and editor steps, so a
   * fresh IDE is not started after the cutoff. The session is not marked lost on that answer, so the
   * sealed work can still be delivered.
   */
  readonly isDeadlineLocked?: (sessionId: string) => boolean;
  /** Moves the session to `lost` when the provisioner learned it ended (DSK-018, DSK-006). */
  readonly markSessionLost?: () => Promise<void>;
  /** `API_GATEWAY_URL`: the one backend the repository must live on (P2) and the provisioner may reach. */
  readonly apiGatewayUrl: string;
  /** Version of the app and description of the OS, as the pairing reports them. */
  readonly appVersion: string;
  readonly os: string;
  /**
   * `TPI_DEV_STACK_SUBSTITUTE`: the example stack runs instead of the delivered one, and only when a
   * delivered image does not exist. Ignored in a packaged build (the configuration refuses the
   * variable there already; this is the second lock).
   */
  readonly devStackSubstitute: boolean;
  /** Which example stack that is (`example` is Maven, `example-node` is Node). Default `maven`. */
  readonly devStackExample?: ExampleStackName;
  readonly packaged: boolean;
  /** P8: the repository call is aborted after this long. Default 15 minutes. */
  readonly repositoryTimeoutMs?: number;
  readonly onWarning: (message: string) => void;
  readonly onStepFailure?: (step: SetupStepId, failure: StepFailure) => void;
  /** Overrides, for tests. */
  readonly steps?: Partial<SetupSteps>;
  readonly schedule?: (callback: () => void, delayMs: number) => () => void;
  readonly now?: () => number;
  readonly random?: () => number;
  readonly vmEngineVersion?: () => Promise<string>;
  readonly vmGuestImageDigest?: string;
  readonly resolveVmGuestImageDigest?: () => Promise<string>;
}

const sha256Hex = (text: string): string => createHash('sha256').update(text, 'utf8').digest('hex');

/** What the public lifecycle status says, in the shape the setup view shows (revision 1). */
function activationOf(status: SessionLifecycleStatus): SetupActivationView {
  const deadline = status.deadline ?? status.activationDeadline ?? undefined;
  return {
    state: status.activationState ?? 'PENDING',
    ...(deadline === undefined ? {} : { deadline }),
    ...(typeof status.technicalAbortReason === 'string'
      ? { technicalAbortReason: status.technicalAbortReason }
      : {}),
    ...(status.cleanupState === undefined || status.cleanupState === null
      ? {}
      : { cleanupState: status.cleanupState }),
    ...(typeof status.cleanupReason === 'string' ? { cleanupReason: status.cleanupReason } : {}),
    ...(typeof status.technicalDeadlineAt === 'string'
      ? { technicalDeadlineAt: status.technicalDeadlineAt }
      : {}),
    ...(status.acceptsLateDelivery === true ? { acceptsLateDelivery: true } : {}),
  };
}

/** Poll period of the cheap activation status while the repository/desktop are pending. */
const ACTIVATION_POLL_MS = 3_000;
const HEARTBEAT_FALLBACK_SEC = 20;
/** A heartbeat failure is retried with capped backoff; it never ends the session by itself. */
const HEARTBEAT_MAX_BACKOFF_MS = 30_000;
/** Support code of the activation gate when the deadline coordinator locked the session. */
export const DEADLINE_LOCKED_REASON = 'deadline-locked';

interface LifecycleRuntime {
  readonly gate: ActivationGate;
}

/**
 * Keeps the paired session connected before the IDE/clone exists and answers the activation wait:
 *
 * - heartbeat: the existing telemetry heartbeat lives inside the IDE container, so an app-first
 *   session would look offline until the clone. This public heartbeat (assessment session token) is
 *   the pre-clone liveness signal; it starts as soon as the session is active, never after setup.
 * - wait: reads the public lifecycle status (cheap, no clone container) until the server says the
 *   attempt is activated or technically aborted. A network error or a client timeout never aborts or
 *   refunds: only the server's terminal reason does.
 * - status feed: when `onLifecycleStatus` is present (the deadline coordinator), every successful status
 *   read of the current session is forwarded with the server's `Date`: one probe when the lifecycle
 *   starts, one after every successful heartbeat, and the activation poll's own reads. `isDeadlineLocked`
 *   then stops a fresh clone/IDE after the cutoff. A peer without the lifecycle route is never probed.
 */
function createLifecycleRuntime(
  deps: Pick<
    AppSetupDeps,
    'session' | 'paired' | 'credentials' | 'onWarning' | 'onLifecycleStatus' | 'isDeadlineLocked'
  > & {
    readonly schedule: (callback: () => void, delayMs: number) => () => void;
  },
  lifecycle: SessionLifecycleApi,
): LifecycleRuntime {
  const warn = deps.onWarning;
  let active = false;
  const isActive = (): boolean => active;
  let heartbeatDelayMs = HEARTBEAT_FALLBACK_SEC * 1_000;
  let heartbeatFailures = 0;
  let cancelHeartbeat: (() => void) | undefined;
  let heartbeatSessionId: string | undefined;
  let sessionId: string | undefined;
  let token: string | undefined;
  /**
   * The server's terminal technical abort, kept with the session it was read for. A replacement
   * pairing (the server replaced a failed attempt) is a new session on another attempt: the abort of
   * the previous one must never fail the new run.
   */
  let terminal:
    | {
        readonly sessionId: string;
        readonly activation: SetupActivationView;
        readonly reason: string;
      }
    | undefined;

  /** True when a different session than `forSession` is the active one now (a stale read). */
  const replaced = (forSession: string): boolean => {
    const current = deps.session.get();
    return current.kind === 'active' && current.sessionId !== forSession;
  };

  /** Whether `forSession` is still the current authenticated session of the app. */
  const isCurrent = (forSession: string): boolean => {
    const current = deps.session.get();
    return current.kind === 'active' && current.sessionId === forSession;
  };

  /**
   * Forwards one successful status read of the current session. A read made for a replaced or already
   * ended session is dropped: the coordinator must never see another session's deadline.
   */
  function notifyStatus(
    status: SessionLifecycleStatus,
    forSession: string,
    serverDateMs?: number,
  ): void {
    if (deps.onLifecycleStatus === undefined || !isCurrent(forSession)) return;
    deps.onLifecycleStatus(status, serverDateMs);
  }

  /** The deadline coordinator locked this session: its cutoff passed and no editor may start again. */
  const deadlineLocked = (forSession: string): boolean =>
    deps.isDeadlineLocked?.(forSession) === true && isCurrent(forSession);

  /**
   * Keys the abort on the session the read was made for (the requesting credentials), never on the
   * response body, and drops it when that session was replaced while the read was in flight.
   */
  const rememberTerminal = (status: SessionLifecycleStatus, forSession: string): boolean => {
    if (status.activationState !== 'ABORTED') return false;
    if (replaced(forSession)) return false;
    const activation = activationOf(status);
    terminal = {
      sessionId: forSession,
      activation,
      reason: activation.technicalAbortReason ?? 'technical-abort',
    };
    return true;
  };

  /** The remembered abort, only when it belongs to `forSession`. */
  const terminalOf = (
    forSession: string | undefined,
  ): { readonly activation: SetupActivationView; readonly reason: string } | undefined =>
    terminal !== undefined && forSession !== undefined && terminal.sessionId === forSession
      ? { activation: terminal.activation, reason: terminal.reason }
      : undefined;

  async function readStatus(credentials: {
    readonly sessionId: string;
    readonly token: string;
  }): Promise<SessionLifecycleStatus | undefined> {
    try {
      const result = await lifecycle.status(credentials);
      if (!result.ok) return undefined;
      rememberTerminal(result.value, credentials.sessionId);
      notifyStatus(result.value, credentials.sessionId, result.serverDateMs);
      return result.value;
    } catch {
      return undefined;
    }
  }

  async function credentials(): Promise<
    { readonly sessionId: string; readonly token: string } | undefined
  > {
    const state = deps.session.get();
    if (state.kind !== 'active') return undefined;
    try {
      const value = await deps.credentials.token(60_000);
      sessionId = state.sessionId;
      token = value;
      return { sessionId: state.sessionId, token: value };
    } catch {
      return undefined;
    }
  }

  /**
   * One status read outside the activation poll: the first one when the lifecycle starts (a restored,
   * already ACTIVE session) and one after every successful heartbeat, so the deadline coordinator sees
   * the current status before the IDE is armed and after a recovery. It reuses the heartbeat lifecycle:
   * no extra scheduler is added, and an older peer that does not support it is never probed.
   */
  async function probeStatus(): Promise<void> {
    if (!isActive()) return;
    const held = await credentials();
    // Re-read through the accessor: a stop during the token access must not read a dead session.
    if (held === undefined || !isActive()) return;
    await readStatus(held);
  }

  function scheduleHeartbeat(delayMs: number): void {
    cancelHeartbeat?.();
    cancelHeartbeat = deps.schedule(() => {
      void beat();
    }, delayMs);
  }

  async function beat(): Promise<void> {
    if (!active) return;
    const held = await credentials();
    if (held === undefined) {
      stopHeartbeat();
      return;
    }
    let result: Awaited<ReturnType<SessionLifecycleApi['heartbeat']>>;
    try {
      result = await lifecycle.heartbeat(held);
    } catch {
      heartbeatFailures += 1;
      scheduleHeartbeat(Math.min(HEARTBEAT_MAX_BACKOFF_MS, heartbeatDelayMs * 2));
      return;
    }
    if (!isActive()) return;
    if (result.ok) {
      heartbeatFailures = 0;
      // A recovery or a change of the deadline reaches the coordinator on the same lifecycle.
      if (deps.onLifecycleStatus !== undefined) void probeStatus();
      scheduleHeartbeat(heartbeatDelayMs);
      return;
    }
    const error = result.error;
    const revoked =
      error.kind === 'problem' &&
      (error.status === 401 ||
        error.status === 403 ||
        [
          'session-revoked',
          'session-expired',
          'session-token-invalid',
          'attempt-not-active',
        ].includes(error.slug ?? ''));
    if (revoked) {
      // The status route stays readable after revocation: capture the technical reason before the
      // token keeper wipes the token, then let the losing screen show it.
      await readStatus(held);
      stopHeartbeat();
      return;
    }
    if (
      error.kind === 'problem' &&
      (error.status === 404 || error.status === 405) &&
      ['route-not-found', 'method-not-allowed'].includes(error.slug ?? '')
    ) {
      // Older backend without the lifecycle route: keep the legacy flow, do not probe forever.
      warn('The session lifecycle route is not available behind the gateway.');
      stopHeartbeat();
      return;
    }
    if (
      error.kind === 'problem' &&
      error.status >= 400 &&
      error.status < 500 &&
      ![408, 425, 429].includes(error.status)
    ) {
      // A definitive refusal (scope, attempt state, contract) is not fixed by retrying.
      warn('The session heartbeat was refused; it will not be retried.');
      stopHeartbeat();
      return;
    }
    heartbeatFailures += 1;
    const delay = Math.min(
      HEARTBEAT_MAX_BACKOFF_MS,
      heartbeatDelayMs * 2 ** Math.min(heartbeatFailures, 4),
    );
    scheduleHeartbeat(delay);
  }

  function startHeartbeat(): void {
    if (active) return;
    const state = deps.session.get();
    if (state.kind !== 'active') return;
    active = true;
    heartbeatFailures = 0;
    sessionId = state.sessionId;
    heartbeatSessionId = state.sessionId;
    void deps.paired.load().then(
      (stored) => {
        if (!active) return;
        // An older peer without the lifecycle capability has no route to call: keep its legacy flow.
        if (stored?.activationSupported !== true && stored?.activationRequired !== true) {
          active = false;
          return;
        }
        const interval = stored.heartbeatIntervalSec;
        if (Number.isFinite(interval) && interval > 0) {
          heartbeatDelayMs = interval * 1_000;
        }
        scheduleHeartbeat(heartbeatDelayMs);
        // The coordinator gets the current status before the first interval elapses, so a restored
        // session is judged before the activation wait (and the IDE) goes any further.
        if (deps.onLifecycleStatus !== undefined) void probeStatus();
      },
      () => {
        if (active) active = false;
      },
    );
  }

  function stopHeartbeat(): void {
    active = false;
    cancelHeartbeat?.();
    cancelHeartbeat = undefined;
  }

  deps.session.subscribe((state) => {
    if (state.kind !== 'active') {
      stopHeartbeat();
      // A lost session keeps its own abort (it explains the loss); an abort of any other session is stale.
      if (
        state.kind === 'lost' &&
        state.sessionId !== undefined &&
        terminal !== undefined &&
        terminal.sessionId !== state.sessionId
      ) {
        terminal = undefined;
      }
      return;
    }
    // A replacement pairing is a new session: never keep sending the previous session id, and
    // never answer its wait with the abort of the previous session.
    if (terminal !== undefined && terminal.sessionId !== state.sessionId) terminal = undefined;
    if (active && heartbeatSessionId === state.sessionId) return;
    stopHeartbeat();
    startHeartbeat();
  });
  if (deps.session.get().kind === 'active') startHeartbeat();

  async function terminalRead(): Promise<
    { readonly activation: SetupActivationView; readonly reason: string } | undefined
  > {
    // One bounded status read after the session was revoked, using the last token seen. The ids are
    // captured first: a replacement pairing during the read must not be judged with the old ones.
    const forSession = sessionId;
    const forToken = token;
    if (forSession === undefined || replaced(forSession)) return undefined;
    const known = terminalOf(forSession);
    if (known !== undefined) return known;
    if (forToken === undefined) return undefined;
    await readStatus({ sessionId: forSession, token: forToken });
    return replaced(forSession) ? undefined : terminalOf(forSession);
  }

  /**
   * Tells the server the app finished preparing (images and workspace) and is ready to clone, so
   * the clock can start right before the clone. It answers whether the signal needs no more tries:
   * it was accepted, or the server cannot take it (an older backend without the route, a definitive
   * refusal). A network error, a timeout, a 5xx, a 429 or a 401 (the status read handles the end of
   * the session) are tried again on the next activation poll; none of them aborts the wait.
   */
  async function sendReady(credentials: {
    readonly sessionId: string;
    readonly token: string;
  }): Promise<boolean> {
    let result: Awaited<ReturnType<SessionLifecycleApi['ready']>>;
    try {
      result = await lifecycle.ready(credentials);
    } catch {
      return false;
    }
    if (result.ok) return true;
    const error = result.error;
    if (
      error.kind === 'problem' &&
      (error.status === 404 || error.status === 405) &&
      ['route-not-found', 'method-not-allowed'].includes(error.slug ?? '')
    ) {
      // Older backend without the readiness route: it activates on the connection alone.
      warn('The desktop readiness route is not available behind the gateway.');
      return true;
    }
    if (
      error.kind === 'problem' &&
      error.status >= 400 &&
      error.status < 500 &&
      ![401, 408, 425, 429].includes(error.status)
    ) {
      warn('The desktop readiness signal was refused; it will not be retried.');
      return true;
    }
    return false;
  }

  /** Sleeps until the delay elapses or the run is aborted; one abort listener is registered per wait. */
  function wait(aborted: Promise<void>, delayMs: number): Promise<void> {
    return new Promise((resolve) => {
      let settled = false;
      const finish = (): void => {
        if (settled) return;
        settled = true;
        resolve();
      };
      const cancel = deps.schedule(finish, delayMs);
      void aborted.then(() => {
        if (settled) return;
        cancel();
        finish();
      });
    });
  }

  const gate: ActivationGate = {
    async wait({ signal, onProgress }) {
      const stored = await deps.paired.load();
      if (stored === undefined) return { kind: 'session-ended' };
      if (stored.activationRequired !== true && stored.activationState !== 'PENDING') {
        const legacyActivation: SetupActivationView = {
          state: stored.activationState === 'ACTIVE' ? 'ACTIVE' : 'NOT_REQUIRED',
          ...(stored.attemptDeadline === undefined || stored.attemptDeadline === null
            ? {}
            : { deadline: stored.attemptDeadline }),
        };
        // Legacy/not-opted-in peer: keep today's synchronous behavior. A peer that does support the
        // lifecycle route still gets one bounded status read first (no additional scheduler), so the
        // deadline coordinator sees the cutoff before the IDE is armed, even with no activation wait.
        if (
          (deps.onLifecycleStatus !== undefined || deps.isDeadlineLocked !== undefined) &&
          stored.activationSupported === true
        ) {
          const held = await credentials();
          const status = held === undefined ? undefined : await readStatus(held);
          if (held !== undefined && status !== undefined) {
            if (deadlineLocked(held.sessionId)) {
              return {
                kind: 'aborted',
                activation: activationOf(status),
                reason: DEADLINE_LOCKED_REASON,
              };
            }
            const abortedNow = terminalOf(held.sessionId);
            if (abortedNow !== undefined) {
              return {
                kind: 'aborted',
                activation: abortedNow.activation,
                reason: abortedNow.reason,
              };
            }
          }
        }
        return { kind: 'ready', activation: legacyActivation };
      }
      sessionId = stored.sessionId;
      const known = terminalOf(stored.sessionId);
      if (known !== undefined) {
        const current = deps.session.get();
        if (current.kind !== 'active' || current.sessionId !== stored.sessionId) {
          // The session is gone: only the remembered abort can explain why.
          return { kind: 'aborted', activation: known.activation, reason: known.reason };
        }
        // The session still stands (a Retry): the cached abort may be stale, so forget it and let
        // the server status below decide again.
        terminal = undefined;
      }
      const aborted = new Promise<void>((resolve) => {
        signal.onAbort(() => {
          resolve();
        });
      });
      const signalAborted = (): boolean => signal.aborted;
      // The readiness signal of this wait: sent before the first status read and on every poll until
      // the server takes it, and again for a new session (a replacement pairing). Each new wait, after
      // a restart or a retry, sends it again; the server keeps the first moment.
      let readyFor: string | undefined;

      for (;;) {
        if (signalAborted()) return { kind: 'session-ended' };
        const held = await credentials();
        if (held === undefined) {
          const ended = await terminalRead();
          return ended === undefined
            ? { kind: 'session-ended' }
            : { kind: 'aborted', activation: ended.activation, reason: ended.reason };
        }
        if (readyFor !== held.sessionId && (await sendReady(held))) {
          readyFor = held.sessionId;
        }
        if (signalAborted()) return { kind: 'session-ended' };
        const result = await lifecycle.status(held);
        if (signalAborted()) return { kind: 'session-ended' };
        if (result.ok) {
          const status = result.value;
          rememberTerminal(status, held.sessionId);
          notifyStatus(status, held.sessionId, result.serverDateMs);
          const activation = activationOf(status);
          const abortedNow = terminalOf(held.sessionId);
          if (abortedNow !== undefined) {
            return {
              kind: 'aborted',
              activation: abortedNow.activation,
              reason: abortedNow.reason,
            };
          }
          // The cutoff already passed and the coordinator is sealing or delivering: a fresh clone and
          // IDE must not start. The session is not marked lost, so its sealed work can still go out.
          if (deadlineLocked(held.sessionId)) {
            return { kind: 'aborted', activation, reason: DEADLINE_LOCKED_REASON };
          }
          if (
            status.sessionState === 'REVOKED' ||
            status.sessionState === 'EXPIRED' ||
            status.sessionState === 'ENDED'
          ) {
            const ended = await terminalRead();
            return ended === undefined
              ? { kind: 'session-ended' }
              : { kind: 'aborted', activation: ended.activation, reason: ended.reason };
          }
          if (activation.state === 'ACTIVE' || activation.state === 'NOT_REQUIRED') {
            onProgress(activation);
            return { kind: 'ready', activation };
          }
          onProgress({
            ...activation,
            state: 'PENDING',
            phase:
              status.workspaceStatus === 'PROVISIONING'
                ? 'preparing-repository'
                : 'waiting-desktop',
          });
        } else if (result.error.kind === 'problem' && result.error.status === 401) {
          const ended = await terminalRead();
          return ended === undefined
            ? { kind: 'session-ended' }
            : { kind: 'aborted', activation: ended.activation, reason: ended.reason };
        }
        // Network, proxy and 5xx answers keep the same attempt pending; only the server's terminal
        // state ends it. A client timeout never cancels or refunds.
        await wait(aborted, ACTIVATION_POLL_MS);
      }
    },
    terminal: terminalRead,
  };

  return { gate };
}

/**
 * Assembles the setup of this build: the real orchestrator with every step real.
 *
 * - `images` resolves the platform images and pulls them, with every image of the stack and of the
 *   repository provisioner, by digest; `report` hands `ENV_REPORTED` to the event sink (W8-c).
 * - `workspace` prepares the ATTEMPT's workspace through the IDE controller (volumes named after the
 *   attempt, the IDE proxy, containers of another session on the same attempt removed) and
 *   `repository` puts the repository into it through the `RepositoryProvisioner` port (W8-d).
 * - `editor` starts the IDE over that workspace for the paired session and its delivered stack.
 * - The leftover cleanup is the controller's `shutdown`: containers and networks of the session go,
 *   every workspace volume stays (DSK-009, DSK-012).
 */
export function createAppSetup(deps: AppSetupDeps): SetupOrchestrator {
  const isVm = deps.runtime === 'vm';
  const cleaner = isVm ? undefined : createSessionResourceCleaner(deps.engine);
  const cleanup: SetupCleanupPort = {
    shutdown: async (sessionId) => {
      await deps.ide.shutdown();
      // A cold controller has no session yet: remove only this session's labelled leftovers too.
      if (cleaner !== undefined) {
        const report = await cleaner.cleanup(sessionId);
        if (report.failures.length > 0)
          deps.onWarning('Some session leftovers could not be removed.');
      }
    },
  };
  const now = deps.now ?? (() => Date.now());
  const schedule =
    deps.schedule ??
    ((callback: () => void, delayMs: number) => {
      const timer = setTimeout(callback, delayMs);
      return () => {
        clearTimeout(timer);
      };
    });
  const lifecycle =
    deps.lifecycle === false
      ? undefined
      : (deps.lifecycle ?? createHttpSessionLifecycle({ baseUrl: deps.apiGatewayUrl }));
  const sessionLifecycle =
    lifecycle === undefined
      ? undefined
      : createLifecycleRuntime(
          {
            session: deps.session,
            paired: deps.paired,
            credentials: deps.credentials,
            schedule,
            onWarning: deps.onWarning,
            ...(deps.onLifecycleStatus === undefined
              ? {}
              : { onLifecycleStatus: deps.onLifecycleStatus }),
            ...(deps.isDeadlineLocked === undefined
              ? {}
              : { isDeadlineLocked: deps.isDeadlineLocked }),
          },
          lifecycle,
        );
  const imageProvisioner = isVm
    ? undefined
    : createImageProvisioner({ engine: deps.engine, host: deps.host, onWarning: deps.onWarning });
  // P2: the repository must live on the backend. A plain http loopback backend is only accepted by an
  // unpackaged build (the local mock server).
  const repoPolicy = { apiGatewayUrl: deps.apiGatewayUrl, allowInsecureLoopback: !deps.packaged };
  const backendOrigin = isVm
    ? deps.apiGatewayUrl
    : (backendOriginOf(deps.apiGatewayUrl, {
        viewedFromContainer: false,
        developmentException: !deps.packaged,
      }) ?? deps.apiGatewayUrl);
  const vmImages = (): SetupStepPort => ({
    async run(context): Promise<StepOutcome> {
      const paired = await deps.paired.load();
      const unsupported = unsupportedVmStackReason(context.stack, paired?.exerciseKind);
      if (unsupported !== undefined)
        return {
          kind: 'failed',
          failure: { reason: unsupported, failureClass: 'CHALLENGE_CONFIG', retry: 'no' },
        };
      const digest = deps.vmGuestImageDigest ?? (await deps.resolveVmGuestImageDigest?.());
      const guest = digest === undefined ? undefined : parseDigest(digest);
      if (guest === undefined || !guest.ok)
        return {
          kind: 'failed',
          failure: {
            reason: 'guest-image-missing',
            failureClass: 'ENVIRONMENT_BROKEN',
            retry: 'no',
          },
        };
      const images: VerifiedImage[] = [
        {
          reference: `tpi-guest@${guest.value}`,
          digest: guest.value,
          role: 'ide',
          origin: 'registry',
          pulled: false,
        },
        ...context.stack.toolchains.flatMap((item) => {
          const parsed = parsePinnedImage(item.image);
          return parsed.ok
            ? [
                {
                  reference: item.image,
                  digest: parsed.value.digest,
                  role: 'toolchain' as const,
                  origin: 'registry' as const,
                  pulled: false,
                },
              ]
            : [];
        }),
        ...context.stack.services.flatMap((item) => {
          const parsed = parsePinnedImage(item.image);
          return parsed.ok
            ? [
                {
                  reference: item.image,
                  digest: parsed.value.digest,
                  role: 'service' as const,
                  origin: 'registry' as const,
                  pulled: false,
                },
              ]
            : [];
        }),
      ];
      return { kind: 'done', images };
    },
  });
  const steps: SetupSteps = {
    images: isVm
      ? vmImages()
      : createImagesStep({
          provisioner:
            imageProvisioner ??
            (() => {
              throw new Error('Container image provisioner is unavailable.');
            })(),
          sources: deps.imageSources,
          // Never in a packaged build: a student cannot weaken a real assessment with an environment variable.
          ...(deps.devStackSubstitute && !deps.packaged
            ? { substituteStack: () => loadExampleStack(deps.devStackExample) }
            : {}),
          extraImages: () => deps.provisioner?.requiredImages() ?? [],
          onWarning: deps.onWarning,
        }),
    workspace: createWorkspaceStep({
      prepare: async (request) => {
        const result = await deps.ide.prepare(request);
        return {
          ...(result.workspace === undefined ? {} : { workspace: result.workspace }),
          ...(result.error === undefined ? {} : { error: result.error }),
        };
      },
      onWarning: deps.onWarning,
    }),
    repository: createRepositoryStep({
      provisioner: deps.provisioner,
      credentials: deps.credentials,
      engine: deps.engine,
      policy: repoPolicy,
      backendOrigin,
      packaged: deps.packaged,
      schedule,
      verifySession: deps.verifySession,
      ...(deps.repositoryTimeoutMs === undefined
        ? {}
        : { callTimeoutMs: deps.repositoryTimeoutMs }),
      onWarning: deps.onWarning,
    }),
    editor: createEditorStep(deps.ide),
    report: createReportStep({
      events: deps.events,
      appVersion: deps.appVersion,
      os: deps.os,
      dockerVersion: async () =>
        isVm
          ? (deps.vmEngineVersion?.() ?? Promise.resolve('vm-unknown'))
          : (await deps.engine.version()).engineVersion,
      hashText: sha256Hex,
      now,
      processStartedAtMs: now(),
      schedule,
      // Only a development build may report the id of a locally built image (flagged in the annotations).
      allowLocalBuildOrigin: !deps.packaged,
      onWarning: deps.onWarning,
    }),
    ...deps.steps,
  };
  const providerNotice = describeRepositoryProvider(deps.provisioner);
  return createSetupOrchestrator({
    session: deps.session,
    paired: deps.paired,
    checksPassed: deps.checksPassed,
    startupReady: deps.startupReady,
    steps,
    ...(sessionLifecycle === undefined ? {} : { activation: sessionLifecycle.gate }),
    cleanup,
    store: deps.store,
    events: deps.events,
    ...(deps.host.os === undefined ? {} : { os: deps.host.os() }),
    hashText: sha256Hex,
    now,
    schedule,
    random: deps.random ?? (() => Math.random()),
    onWarning: deps.onWarning,
    ...(deps.onStepFailure === undefined ? {} : { onStepFailure: deps.onStepFailure }),
    repoPolicy,
    ...(deps.markSessionLost === undefined ? {} : { markSessionLost: deps.markSessionLost }),
    ...(providerNotice === undefined ? {} : { notices: [providerNotice] }),
  });
}
