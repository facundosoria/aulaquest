import {
  err,
  ok,
  PAIRING_CODE_PATTERN,
  REVIEW_LIMITS,
  shortCommitSha,
  type Result,
  type ReviewExchange,
  type ReviewPackage,
  type Stack,
} from '@tpi/contracts';
import type { CompositionPreview, RunSummary } from '@tpi/core';
import { previewTargetsOf } from '@tpi/core';
import type {
  ReviewComponentView,
  ReviewFailureReason,
  ReviewLogsView,
  ReviewRunLogView,
  ReviewTestsView,
  ReviewView,
} from '../shared/ipc';
import { egressResourceNames } from './adapters/docker-egress-gateway';
import type { ReviewPreviewTarget } from './review-preview';
import type { ReviewWorkspace, ReviewWorkspaceFile } from './review-workspace';
import type { ReviewRunner } from './review-runner';
import type { ReviewAuthoringPort, ReviewSessionStatus } from '../shared/review-authoring';
import type { ReviewCodeOpenInput } from './review-code-window';

/**
 * Reviewer mode, main process: exchange the code of a review link, prepare the reviewed workspace,
 * start its composition with the existing Runner, open its preview, and tear everything down on
 * stop, on the TTL or on a failure.
 *
 * Boundaries this controller keeps, by construction:
 * - the review token lives in this closure only: it is never in a view, an IPC payload or a log;
 * - there is no student session and no student token: only the review exchange is called;
 * - there is no submit, no tutor and no telemetry: none of those ports exists here;
 * - one review at a time, and its code is presented to the server once.
 */

/** How the exchange refused (the adapter maps the HTTP answer to this closed set). */
export type ReviewExchangeFailure =
  | { readonly kind: 'network'; readonly timedOut: boolean }
  | { readonly kind: 'invalid-response' }
  | { readonly kind: 'unsupported-stack'; readonly message: string }
  | {
      readonly kind: 'problem';
      readonly status: number;
      readonly slug?: string;
      readonly retryAfterSec?: number;
    };

export type ReviewExchangePort = (
  code: string,
  ticket?: string,
) => Promise<Result<ReviewExchange, ReviewExchangeFailure>>;

/** Docker facts the controller needs: whether the daemon answers and what kind of engine it is. */
export interface ReviewEngineFacts {
  readonly osType: string;
  readonly rootless: boolean;
}

/**
 * Whether reviewer mode may run on this engine. Rootless is NOT activated: the R-01…R-06 gate has
 * not run on a real Linux host yet, so a rootless Linux engine is refused instead of running a
 * composition whose workspace, ports and egress are unproven. Docker Desktop reports its own Linux
 * VM (`osType: 'linux'`, `rootless: false`) and a rootful Linux Engine is accepted, with the
 * standing advisory the ready view carries. An engine that cannot say what it is is accepted: an
 * unknown value is not evidence of rootless.
 */
export function reviewEngineAcceptance(info: ReviewEngineFacts): Result<ReviewEngineFacts, string> {
  if (info.osType === 'linux' && info.rootless) {
    return err(
      'This Linux machine runs rootless Docker, which reviewer mode does not support yet. Use Docker Desktop (Windows or macOS) or a rootful Docker Engine on Linux. The submission can still be reviewed in the browser without running it.',
    );
  }
  return ok({ osType: info.osType, rootless: info.rootless });
}

export interface ReviewControllerDeps {
  readonly exchange: ReviewExchangePort;
  /**
   * Resolves `ok` when the daemon answers. Rootless is not activated: a rootful Linux engine is
   * accepted with the warning the ready view carries.
   */
  readonly docker: () => Promise<Result<ReviewEngineFacts, string>>;
  readonly workspace: Pick<ReviewWorkspace, 'prepare' | 'cleanup'>;
  readonly runner: Pick<ReviewRunner, 'start' | 'stop'>;
  readonly preview: {
    open(
      sessionId: string,
      targets: readonly ReviewPreviewTarget[],
      options?: { readonly apiOrigin?: string },
    ): Promise<Result<void, { readonly message: string }>>;
    close(): Promise<void>;
  };
  /** The read-only code window of the verified archive. */
  readonly code?: {
    open(input: ReviewCodeOpenInput): Promise<void>;
    /** Saves the pending draft in the renderer before the window is destroyed. */
    flush?(): Promise<void>;
    close(): Promise<void>;
  };
  /** Authoring of the review round, created once the exchange hands the review token. */
  readonly authoring?: (input: {
    readonly token: string;
    readonly attemptId: string;
  }) => ReviewAuthoringPort;
  /** Tests declared by the submission's stack. */
  readonly tests?: {
    start(
      input: {
        readonly sessionId: string;
        readonly attemptKey: string;
        readonly stack: Stack;
      },
      onUpdate: (view: ReviewTestsView) => void,
    ): Promise<void>;
    stop(): Promise<void>;
  };
  readonly clock: { nowMs(): number };
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  /** `review-<uuid>`: the synthetic session of the review. */
  readonly newReviewId: () => string;
  /** Default: `a-<review id>`, the valid attempt key the Runner and the engine accept. */
  readonly newAttemptKey?: (reviewId: string) => string;
  /** TTL cap of one review. Default `REVIEW_LIMITS.ttlMs` (four hours). */
  readonly ttlMs?: number;
  readonly onWarning?: (message: string) => void;
  /**
   * Development only: the image the extraction runs in, instead of the first toolchain of the
   * package. A backend that announces placeholder digests cannot be pulled, and the extraction is
   * the first step of the review.
   */
  readonly devExtractionImage?: string;
}

export interface ReviewController {
  view(): ReviewView;
  logs(): ReviewLogsView;
  /** A review link (`author`'s sibling) or the code typed on the screen. */
  launch(code: string, ticket?: string): Promise<ReviewView>;
  /** A malformed review link arrived: nothing is exchanged. */
  rejectLink(): void;
  /** Stops the review: preview, components and labelled resources. */
  stop(reason?: 'user' | 'ttl'): Promise<ReviewView>;
  /** Same as `stop`, worded for leaving the screen. */
  close(): Promise<ReviewView>;
  /** Reopens the preview of the ready review. */
  openPreview(): Promise<void>;
  /** Opens the read-only code window of the ready review. */
  openCode(): Promise<void>;
  /** Lifecycle of the review token, shared with the review screen and the code window. */
  session(): ReviewSessionStatus;
  /** Extends the review token by one step; the renderer words the conflict. */
  extendSession(): Promise<ReviewSessionStatus>;
  onSessionChange(listener: (status: ReviewSessionStatus) => void): () => void;
  /** The tests panel of the review. */
  tests(): ReviewTestsView;
  /** Runs the tests the submission declares; the progress arrives through `onTestsChange`. */
  startTests(): Promise<ReviewTestsView>;
  onTestsChange(listener: (view: ReviewTestsView) => void): () => void;
  /** Records a run state change of the review (the Runner's `onRunUpdate`). */
  recordRun(summary: RunSummary): void;
  onChange(listener: (view: ReviewView) => void): () => void;
}

/** Sentinel of the active review: what the state machine remembers between transitions. */
interface Session {
  readonly reviewId: string;
  readonly attemptKey: string;
}

type State =
  | { readonly kind: 'idle' }
  | { readonly kind: 'launching' }
  | { readonly kind: 'preparing'; readonly reviewPackage: ReviewPackage }
  | {
      readonly kind: 'starting';
      readonly reviewPackage: ReviewPackage;
      readonly components: readonly ReviewComponentView[];
    }
  | {
      readonly kind: 'ready';
      readonly reviewPackage: ReviewPackage;
      readonly components: readonly ReviewComponentView[];
      readonly files: number;
      readonly bytes: number;
      readonly expiresAtMs: number;
      readonly notice?: string;
    }
  | { readonly kind: 'stopping' }
  | { readonly kind: 'stopped'; readonly reason: 'user' | 'ttl' | 'failed' }
  | {
      readonly kind: 'failed';
      readonly reason: ReviewFailureReason;
      readonly message: string;
      readonly components?: readonly ReviewComponentView[];
    };

const ACTIVE: ReadonlySet<State['kind']> = new Set([
  'launching',
  'preparing',
  'starting',
  'ready',
  'stopping',
]);

const MAX_LOG_LINES = 200;

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

/** Actionable text of a refused exchange. Never echoes the code or the body. */
export function describeExchangeFailure(failure: ReviewExchangeFailure): {
  readonly reason: ReviewFailureReason;
  readonly message: string;
} {
  switch (failure.kind) {
    case 'network':
      return {
        reason: 'network',
        message: failure.timedOut
          ? 'The server took too long to answer. Try again.'
          : 'The server could not be reached. Check the connection and try again.',
      };
    case 'invalid-response':
      return {
        reason: 'exchange',
        message: 'The server answered in a way this version of the app does not understand.',
      };
    case 'unsupported-stack':
      return { reason: 'unsupported-stack', message: failure.message };
    case 'problem': {
      if (failure.status === 404 || failure.status === 410) {
        return {
          reason: 'exchange',
          message:
            'This review code is not valid anymore: it was used or it expired. Ask for a new one.',
        };
      }
      if (failure.status === 401 || failure.status === 403) {
        return {
          reason: 'exchange',
          message: 'The server did not allow this review. Ask for a new review link.',
        };
      }
      if (failure.status === 429) {
        return {
          reason: 'exchange',
          message:
            failure.retryAfterSec === undefined
              ? 'Too many attempts. Wait a moment and try again.'
              : `Too many attempts. Try again in ${String(failure.retryAfterSec)} seconds.`,
        };
      }
      return {
        reason: 'exchange',
        message:
          failure.status >= 500
            ? `The server failed (HTTP ${String(failure.status)}). Try again later.`
            : `The server refused the review (HTTP ${String(failure.status)}).`,
      };
    }
  }
}

/** What the screen shows about one component of the composition. */
export function componentViewsOf(
  stack: Stack,
  components: readonly { alias: string; outcome: string; reason?: string }[],
): readonly ReviewComponentView[] {
  return components.map((component) => {
    const declared = stack.toolchains.find(
      (toolchain) => toolchain.alias.toLowerCase() === component.alias.toLowerCase(),
    );
    return {
      alias: component.alias,
      mode: declared?.component?.mode ?? 'CONSOLE',
      outcome: component.outcome as ReviewComponentView['outcome'],
      ...(component.reason === undefined ? {} : { reason: component.reason }),
    };
  });
}

const technologyOf = (stack: Stack, alias: string): string | undefined => {
  const toolchain = stack.toolchains.find(
    (candidate) => candidate.alias.toLowerCase() === alias.toLowerCase(),
  );
  switch (toolchain?.runnerProfile) {
    case 'maven':
      return 'Java';
    case 'node':
      return 'Node';
    case 'dotnet':
      return '.NET';
    default:
      return undefined;
  }
};

/**
 * Every preview the reviewer can open: the frontend dev server first, then each backend that
 * declares a preview. A failed component has no preview, so only reported and declared ones are
 * included.
 */
export function reviewPreviewsOf(
  stack: Stack,
  previews: readonly CompositionPreview[],
  sessionId: string,
): readonly ReviewPreviewTarget[] {
  const declared = previewTargetsOf(stack);
  // The preview window is for a frontend. The reviewed backend is queried from the code window's
  // Postman-style API tab; opening its Swagger UI as a preview is not the reviewer experience.
  const declaredFrontends = declared.filter((target) => target.mode === 'BROWSER_DEV_SERVER');
  const reported = previews.filter((preview) => {
    const toolchain = stack.toolchains.find(
      (candidate) => candidate.alias.toLowerCase() === preview.alias.toLowerCase(),
    );
    return toolchain?.component?.mode === 'BROWSER_DEV_SERVER';
  });
  // The composition reports the ports it actually published; the stack's declaration is the
  // fallback for a backend that did not include the preview flag in its port mapping.
  const candidates =
    reported.length > 0
      ? reported.map((preview) => ({
          alias: preview.alias,
          containerPort: preview.containerPort,
          declared: declared.find(
            (target) => target.alias.toLowerCase() === preview.alias.toLowerCase(),
          ),
        }))
      : declaredFrontends.map((target) => ({
          alias: target.alias,
          containerPort: target.port.containerPort,
          declared: target,
        }));
  const targets = candidates.map((candidate) => ({
    alias: candidate.alias,
    containerPort: candidate.containerPort,
    internalNetwork: egressResourceNames(sessionId).internal,
    ...(candidate.declared?.path === undefined ? {} : { path: candidate.declared.path }),
    ...(candidate.declared?.mode === undefined ? {} : { mode: candidate.declared.mode }),
    ...(technologyOf(stack, candidate.alias) === undefined
      ? {}
      : { technology: technologyOf(stack, candidate.alias) }),
  }));
  if (targets.length > 0) return targets;
  // Last resort: a backend that omits the port of its dev server still declares the component and
  // its run command. The port in that command is the container port the preview must reach.
  const frontend = stack.toolchains.find(
    (toolchain) => toolchain.component?.mode === 'BROWSER_DEV_SERVER',
  );
  if (frontend === undefined) return [];
  const containerPort = portOfCommand(frontend.command) ?? 4200;
  return [
    {
      alias: frontend.alias,
      containerPort,
      internalNetwork: egressResourceNames(sessionId).internal,
      ...(frontend.previewPath === undefined ? {} : { path: frontend.previewPath }),
      mode: 'BROWSER_DEV_SERVER',
      ...(technologyOf(stack, frontend.alias) === undefined
        ? {}
        : { technology: technologyOf(stack, frontend.alias) }),
    },
  ];
}

/** Reads the port a dev-server command binds (`--port 5173`, `-p 5173`). */
function portOfCommand(command: readonly string[] | undefined): number | undefined {
  if (command === undefined) return undefined;
  for (let index = 0; index < command.length - 1; index++) {
    const flag = command[index];
    if (flag !== '--port' && flag !== '-p') continue;
    const value = Number(command[index + 1]);
    if (Number.isInteger(value) && value > 0 && value <= 65535) return value;
  }
  return undefined;
}

/**
 * The preview the reviewer opens first: the frontend dev server when the composition declares one,
 * otherwise the first preview the composition reports. Its route is the component's own
 * `preview_path`.
 */
export function reviewPreviewOf(
  stack: Stack,
  previews: readonly CompositionPreview[],
  sessionId: string,
): ReviewPreviewTarget | undefined {
  return reviewPreviewsOf(stack, previews, sessionId)[0];
}

const INACTIVE_SESSION: ReviewSessionStatus = {
  active: false,
  expiresAt: null,
  extendableAt: null,
  canExtend: false,
  maxExpiresAt: null,
};

/** How often the desktop asks the server whether the web extended the review token. */
const SESSION_POLL_MS = 60_000;
/** The warning/extension window used when the server status is not available yet. */
const SESSION_EXTEND_WINDOW_MS = 15 * 60 * 1000;

const fallbackSession = (expiresAt: string): ReviewSessionStatus => {
  const expires = Date.parse(expiresAt);
  if (Number.isNaN(expires)) return INACTIVE_SESSION;
  return {
    active: true,
    expiresAt: new Date(expires).toISOString(),
    extendableAt: new Date(expires - SESSION_EXTEND_WINDOW_MS).toISOString(),
    canExtend: false,
    maxExpiresAt: null,
  };
};

export function createReviewController(deps: ReviewControllerDeps): ReviewController {
  const ttlMs = deps.ttlMs ?? REVIEW_LIMITS.ttlMs;
  const listeners = new Set<(view: ReviewView) => void>();
  const testsListeners = new Set<(view: ReviewTestsView) => void>();
  const sessionListeners = new Set<(status: ReviewSessionStatus) => void>();
  const usedCodes = new Set<string>();
  const lines: string[] = [];
  const runs = new Map<string, ReviewRunLogView>();
  let testsView: ReviewTestsView = { kind: 'idle', passed: 0, failed: 0, tests: [] };
  let testsGeneration = 0;
  let state: State = { kind: 'idle' };
  let session: Session | undefined;
  /** The review token: in this closure for the life of the review and nowhere else. */
  let token: string | undefined;
  let authoring: ReviewAuthoringPort | undefined;
  /** Bumped by every launch and every stop: an in-flight launch stops at its next checkpoint. */
  let generation = 0;
  let expiresAtMs: number | undefined;
  /** Absolute cap of the local review, set at the exchange and never pushed by a poll. */
  let localCapMs: number | undefined;
  let ttlCancel: (() => void) | undefined;
  let sessionPollCancel: (() => void) | undefined;
  let sessionStatus: ReviewSessionStatus = INACTIVE_SESSION;
  let previewTargets: readonly ReviewPreviewTarget[] = [];
  /** The verified files of the review, kept only for the read-only code window. */
  let workspaceFiles: readonly ReviewWorkspaceFile[] | undefined;
  /** Loopback port of the reviewed backend, for the Postman-style API tab. */
  let apiPort: number | undefined;

  const log = (line: string): void => {
    lines.push(`${new Date(deps.clock.nowMs()).toISOString()} ${line}`);
    if (lines.length > MAX_LOG_LINES) lines.splice(0, lines.length - MAX_LOG_LINES);
  };

  const setTests = (next: ReviewTestsView): void => {
    testsView = next;
    for (const listener of [...testsListeners]) listener(testsView);
  };

  const resetTests = (): void => {
    testsGeneration += 1;
    void deps.tests?.stop().catch(() => undefined);
    if (testsView.kind !== 'idle') {
      setTests({ kind: 'idle', passed: 0, failed: 0, tests: [] });
    }
  };

  const view = (): ReviewView => {
    switch (state.kind) {
      case 'idle':
        return { kind: 'idle' };
      case 'launching':
        return { kind: 'launching' };
      case 'preparing':
        return {
          kind: 'preparing',
          attemptId: state.reviewPackage.attemptId,
          submittedSha: state.reviewPackage.submittedSha,
          archiveBytes: state.reviewPackage.archive.bytes,
        };
      case 'starting':
        return {
          kind: 'starting',
          attemptId: state.reviewPackage.attemptId,
          submittedSha: state.reviewPackage.submittedSha,
          components: state.components,
        };
      case 'ready':
        return {
          kind: 'ready',
          attemptId: state.reviewPackage.attemptId,
          submittedSha: state.reviewPackage.submittedSha,
          components: state.components,
          files: state.files,
          bytes: state.bytes,
          expiresAt: new Date(state.expiresAtMs).toISOString(),
          previewAvailable: previewTargets.length > 0,
          ...(state.notice === undefined ? {} : { notice: state.notice }),
        };
      case 'stopping':
        return { kind: 'stopping' };
      case 'stopped':
        return { kind: 'stopped', reason: state.reason };
      case 'failed':
        return {
          kind: 'failed',
          reason: state.reason,
          message: state.message,
          ...(state.components === undefined ? {} : { components: state.components }),
        };
    }
  };

  const notify = (): ReviewView => {
    const current = view();
    for (const listener of [...listeners]) listener(current);
    return current;
  };

  /**
   * Releases everything of the review: preview, components, then every labelled resource.
   * @param workspaceId review whose volume must be removed when the session was already cleared
   */
  async function cleanup(workspaceId?: string): Promise<void> {
    ttlCancel?.();
    ttlCancel = undefined;
    sessionPollCancel?.();
    sessionPollCancel = undefined;
    previewTargets = [];
    workspaceFiles = undefined;
    apiPort = undefined;
    // The runs of the review that just ended do not belong to the next one.
    runs.clear();
    resetTests();
    // Save the draft while the token is still valid, then delete the token. A manual close must not
    // leave a usable token behind, and the comment round stays in the server draft.
    await deps.code?.flush?.().catch(() => undefined);
    const currentAuthoring = authoring;
    if (currentAuthoring !== undefined) {
      await currentAuthoring.revoke().catch((error: unknown) => {
        deps.onWarning?.(`The review token could not be revoked: ${messageOf(error)}`);
      });
    }
    publishSession(INACTIVE_SESSION);
    await deps.code?.close().catch(() => undefined);
    await deps.preview.close().catch(() => undefined);
    await deps.runner.stop().catch((error: unknown) => {
      deps.onWarning?.(`The review composition could not be stopped: ${messageOf(error)}`);
    });
    const selected = session;
    session = undefined;
    token = undefined;
    authoring = undefined;
    expiresAtMs = undefined;
    localCapMs = undefined;
    const reviewId = workspaceId ?? selected?.reviewId;
    if (reviewId !== undefined) {
      await deps.workspace.cleanup(reviewId).catch((error: unknown) => {
        deps.onWarning?.(`The review resources could not be removed: ${messageOf(error)}`);
      });
    }
  }

  function publishSession(next: ReviewSessionStatus): void {
    sessionStatus = next;
    const expires = next.active && next.expiresAt !== null ? Date.parse(next.expiresAt) : NaN;
    if (!Number.isNaN(expires)) {
      const capped = localCapMs === undefined ? expires : Math.min(expires, localCapMs);
      expiresAtMs = capped;
      if (state.kind === 'ready') {
        state = { ...state, expiresAtMs: capped };
        armTtl();
      }
    }
    for (const listener of [...sessionListeners]) listener(sessionStatus);
  }

  async function refreshSession(): Promise<ReviewSessionStatus> {
    if (authoring === undefined) return sessionStatus;
    try {
      const next = await authoring.session();
      if (!next.active) {
        publishSession(INACTIVE_SESSION);
        log('The review token is no longer active.');
        void stop('ttl');
        return sessionStatus;
      }
      publishSession(next);
    } catch {
      // A poll failure is not an outage of the review: the TTL timer and the next poll retry.
    }
    return sessionStatus;
  }

  function scheduleSessionPoll(): void {
    sessionPollCancel?.();
    sessionPollCancel = deps.schedule(() => {
      void refreshSession().finally(() => {
        if (authoring !== undefined) scheduleSessionPoll();
      });
    }, SESSION_POLL_MS);
  }

  async function extendSession(): Promise<ReviewSessionStatus> {
    if (authoring === undefined) return sessionStatus;
    const next = await authoring.extend();
    publishSession(next);
    log(`The review was extended until ${next.expiresAt ?? 'its cap'}.`);
    return sessionStatus;
  }

  /**
   * Revokes a token whose exchange completed after the review was stopped. The authoring port is
   * the only place that owns the token, so it is built just for the revocation and discarded.
   * @param exchanged successful exchange result
   */
  async function revokeExchangedToken(
    exchanged: Awaited<ReturnType<ReviewExchangePort>>,
  ): Promise<void> {
    if (!exchanged.ok || deps.authoring === undefined) return;
    const port = deps.authoring({
      token: exchanged.value.token,
      attemptId: exchanged.value.reviewPackage.attemptId,
    });
    await port.revoke().catch((error: unknown) => {
      deps.onWarning?.(`The review token could not be revoked: ${messageOf(error)}`);
    });
  }

  /**
   * Frees the resources of a launch that was overtaken by a stop or another review, without touching
   * the shared windows, runner or session when a newer review already owns them.
   * @param reviewId review id of the stale launch
   */
  async function cleanupLaunch(reviewId: string): Promise<void> {
    const newer = session !== undefined && session.reviewId !== reviewId;
    await deps.workspace.cleanup(reviewId).catch((error: unknown) => {
      deps.onWarning?.(`The review resources could not be removed: ${messageOf(error)}`);
    });
    if (newer) return;
    // No newer review: this launch still owns the shared resources; release them.
    await deps.code?.close().catch(() => undefined);
    await deps.preview.close().catch(() => undefined);
    await deps.runner.stop().catch((error: unknown) => {
      deps.onWarning?.(`The review composition could not be stopped: ${messageOf(error)}`);
    });
    if (session?.reviewId === reviewId) session = undefined;
    token = undefined;
    authoring = undefined;
    expiresAtMs = undefined;
    localCapMs = undefined;
    publishSession(INACTIVE_SESSION);
  }

  async function fail(
    reason: ReviewFailureReason,
    message: string,
    components?: readonly ReviewComponentView[],
  ): Promise<ReviewView> {
    await cleanup();
    state = {
      kind: 'failed',
      reason,
      message,
      ...(components === undefined ? {} : { components }),
    };
    log(`Review failed (${reason}): ${message}`);
    return notify();
  }

  function armTtl(): void {
    ttlCancel?.();
    ttlCancel = undefined;
    if (expiresAtMs === undefined) return;
    const remaining = Math.max(0, expiresAtMs - deps.clock.nowMs());
    ttlCancel = deps.schedule(() => {
      log('The review session reached its TTL.');
      void stop('ttl');
    }, remaining);
  }

  async function stop(reason: 'user' | 'ttl' | 'failed'): Promise<ReviewView> {
    if (!ACTIVE.has(state.kind)) return view();
    // A launch in flight sees the bump at its next checkpoint and stops creating things.
    generation += 1;
    state = { kind: 'stopping' };
    notify();
    await cleanup();
    state = { kind: 'stopped', reason };
    log(reason === 'ttl' ? 'The review was closed by its TTL.' : 'The review was closed.');
    return notify();
  }

  async function launch(code: string, ticket?: string): Promise<ReviewView> {
    if (ACTIVE.has(state.kind)) {
      // One review at a time: an open review is never torn down silently by a second link.
      log('A review is already open: stop it before opening another one.');
      return view();
    }
    const mine = ++generation;
    /** The review was stopped (or another one started) while this launch was awaiting something. */
    const stale = (): boolean => mine !== generation;
    if (!PAIRING_CODE_PATTERN.test(code)) {
      return fail('invalid-code', 'The review code is not valid. Ask for a new link on the web.');
    }
    if (usedCodes.has(code)) {
      return fail(
        'code-used',
        'This review link was already used on this computer. Ask for a new one.',
      );
    }
    state = { kind: 'launching' };
    notify();
    log('Exchanging the review code.');

    const docker = await deps.docker();
    if (stale()) return view();
    if (!docker.ok) {
      // Docker was checked before the code travels: a machine without Docker does not burn it.
      return fail('docker-unavailable', docker.error);
    }

    const reviewId = deps.newReviewId();
    const attemptKey = deps.newAttemptKey?.(reviewId) ?? `a-${reviewId}`;
    session = { reviewId, attemptKey };

    const exchanged = await deps.exchange(code, ticket);
    if (stale()) {
      // The review was stopped (or another one started) while the exchange was in flight. Never
      // call fail() here: the current session may belong to the new review.
      await revokeExchangedToken(exchanged);
      return view();
    }
    if (!exchanged.ok) {
      // A transient failure did not consume the code: the teacher may retry with the same link.
      const described = describeExchangeFailure(exchanged.error);
      return fail(described.reason, described.message);
    }
    // The server confirmed the one-time code: a second launch must not present it again.
    usedCodes.add(code);
    token = exchanged.value.token;
    const reviewPackage = exchanged.value.reviewPackage;
    authoring = deps.authoring?.({
      token,
      attemptId: reviewPackage.attemptId,
    });
    const serverExpiry = Date.parse(exchanged.value.expiresAt);
    localCapMs = deps.clock.nowMs() + ttlMs;
    expiresAtMs = Math.min(
      Number.isNaN(serverExpiry) ? Number.POSITIVE_INFINITY : serverExpiry,
      localCapMs,
    );
    publishSession(fallbackSession(new Date(expiresAtMs).toISOString()));
    void refreshSession();
    log(
      `Review package of attempt ${reviewPackage.attemptId} at commit ${shortCommitSha(reviewPackage.submittedSha)}.`,
    );

    state = { kind: 'preparing', reviewPackage };
    notify();
    const extractionImage = deps.devExtractionImage ?? reviewPackage.extractionImage;
    if (deps.devExtractionImage !== undefined) {
      log(`Extracting with the development image ${extractionImage}.`);
    }
    const prepared = await deps.workspace.prepare({
      sessionId: reviewId,
      attemptKey,
      archive: reviewPackage.archive,
      token,
      image: extractionImage,
    });
    // Stopped while the package was being prepared: free only what this launch owns.
    if (stale()) {
      await cleanupLaunch(reviewId);
      return view();
    }
    if (!prepared.ok) return fail('workspace', prepared.error.message);
    workspaceFiles = prepared.value.entries;
    log(
      `Workspace ready: ${String(prepared.value.files)} files, ${String(prepared.value.bytes)} bytes.`,
    );

    state = { kind: 'starting', reviewPackage, components: [] };
    notify();
    let started: Awaited<ReturnType<ReviewRunner['start']>>;
    try {
      started = await deps.runner.start({
        sessionId: reviewId,
        attemptKey,
        stack: reviewPackage.stack,
      });
    } catch (error) {
      if (stale()) {
        await cleanupLaunch(reviewId);
        return view();
      }
      deps.onWarning?.(`The review composition failed: ${messageOf(error)}`);
      return fail(
        'composition',
        'The components of this submission could not be started. Check that Docker is running and try again.',
      );
    }
    if (stale()) {
      await cleanupLaunch(reviewId);
      return view();
    }
    if (!started.ok) {
      return fail('composition', started.error.message);
    }
    const components = componentViewsOf(reviewPackage.stack, started.value.components);
    for (const component of components) {
      log(`Component ${component.alias} (${component.mode}): ${component.outcome}`);
    }
    // The API is the HTTP service of the composition, never the frontend dev server: only the
    // service is reached through the preview's API tab.
    const backend = started.value.components.find((component) => {
      const declared = reviewPackage.stack.toolchains.find(
        (toolchain) => toolchain.alias.toLowerCase() === component.alias.toLowerCase(),
      );
      return declared?.component?.mode === 'HTTP_SERVICE' && component.ports.length > 0;
    });
    apiPort = backend?.ports[0]?.hostPort;
    if (started.value.status !== 'ready') {
      return fail(
        'composition',
        'Not every component of this submission started, so there is nothing to review. The component list says which one failed.',
        components,
      );
    }

    const targets = reviewPreviewsOf(reviewPackage.stack, started.value.previews, reviewId);
    if (targets.length === 0) {
      log('This submission declares no preview.');
    } else {
      previewTargets = targets;
      const opened = await deps.preview.open(
        reviewId,
        targets,
        apiPort === undefined ? {} : { apiOrigin: `http://127.0.0.1:${String(apiPort)}` },
      );
      if (!opened.ok) {
        deps.onWarning?.(opened.error.message);
        log(`The preview could not be opened: ${opened.error.message}`);
      }
    }

    const notice =
      docker.value.osType === 'linux' && !docker.value.rootless
        ? 'Docker Engine on this Linux machine runs rootful. The review containers are hardened, labelled and on a private network, but the daemon itself is not rootless.'
        : undefined;
    const expires = expiresAtMs;
    state = {
      kind: 'ready',
      reviewPackage,
      components,
      files: prepared.value.files,
      bytes: prepared.value.bytes,
      expiresAtMs: expires,
      ...(notice === undefined ? {} : { notice }),
    };
    armTtl();
    scheduleSessionPoll();
    log(`Review ready until ${new Date(expires).toISOString()}.`);
    return notify();
  }

  return {
    view,
    logs: () => ({ runs: [...runs.values()], lines: [...lines] }),

    session: () => sessionStatus,

    extendSession,

    onSessionChange(listener) {
      sessionListeners.add(listener);
      return () => {
        sessionListeners.delete(listener);
      };
    },

    tests: () => testsView,

    startTests() {
      if (state.kind !== 'ready' || session === undefined) return Promise.resolve(testsView);
      if (deps.tests === undefined) {
        setTests({
          kind: 'unavailable',
          passed: 0,
          failed: 0,
          tests: [],
          detail: 'Tests are not available in this build.',
        });
        return Promise.resolve(testsView);
      }
      const selected = session;
      const stack = state.reviewPackage.stack;
      const generationAtStart = ++testsGeneration;
      setTests({ kind: 'running', passed: 0, failed: 0, tests: [] });
      void deps.tests
        .start({ sessionId: selected.reviewId, attemptKey: selected.attemptKey, stack }, (next) => {
          if (testsGeneration !== generationAtStart || session !== selected) return;
          setTests(next);
        })
        .catch((error: unknown) => {
          if (testsGeneration !== generationAtStart) return;
          setTests({
            kind: 'unavailable',
            passed: 0,
            failed: 0,
            tests: [],
            detail: messageOf(error),
          });
        });
      return Promise.resolve(testsView);
    },

    onTestsChange(listener) {
      testsListeners.add(listener);
      return () => {
        testsListeners.delete(listener);
      };
    },

    launch,

    rejectLink() {
      if (ACTIVE.has(state.kind)) {
        log('A malformed review link arrived; the open review is untouched.');
        notify();
        return;
      }
      state = {
        kind: 'failed',
        reason: 'invalid-code',
        message: 'The review link is not valid. Ask for a new one on the web.',
      };
      log('A malformed review link was ignored.');
      notify();
    },

    stop: (reason = 'user') => stop(reason),

    close: () => stop('user'),

    async openPreview() {
      const selected = session;
      if (state.kind !== 'ready' || selected === undefined || previewTargets.length === 0) return;
      const opened = await deps.preview.open(
        selected.reviewId,
        previewTargets,
        apiPort === undefined ? {} : { apiOrigin: `http://127.0.0.1:${String(apiPort)}` },
      );
      if (!opened.ok) log(`The preview could not be opened: ${opened.error.message}`);
    },

    async openCode() {
      if (state.kind !== 'ready' || workspaceFiles === undefined || authoring === undefined) {
        return;
      }
      await deps.code
        ?.open({
          files: workspaceFiles,
          authoring,
          tests: {
            view: () => this.tests(),
            start: () => this.startTests(),
            onChange: (listener) => this.onTestsChange(listener),
          },
          attemptId: state.reviewPackage.attemptId,
          submittedSha: state.reviewPackage.submittedSha,
          initialTab: 'code',
          session: {
            view: () => sessionStatus,
            extend: () => extendSession(),
            onChange: (listener) => {
              sessionListeners.add(listener);
              return () => {
                sessionListeners.delete(listener);
              };
            },
          },
        })
        .catch((error: unknown) => {
          deps.onWarning?.(`The code window could not be opened: ${messageOf(error)}`);
        });
    },

    recordRun(summary: RunSummary) {
      runs.set(summary.runId, {
        runId: summary.runId,
        alias: summary.alias,
        command: summary.command,
        status: summary.status,
        ...(summary.exitCode === undefined || summary.exitCode === null
          ? {}
          : { exitCode: summary.exitCode }),
        ...(summary.terminatedBy === undefined ? {} : { terminatedBy: summary.terminatedBy }),
        ...(summary.durationMs === undefined ? {} : { durationMs: summary.durationMs }),
      });
    },

    onChange(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}
