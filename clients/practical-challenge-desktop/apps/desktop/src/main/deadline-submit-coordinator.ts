import type { Schedule } from '@tpi/core';

/**
 * The negotiated deadline-upload window of one attempt: the academic deadline, where editing stops,
 * and the end of the window in which the sealed snapshot may still be uploaded. `undefined` means
 * the attempt is not eligible and nothing automatic happens.
 */
export interface DeadlineSubmitWindow {
  readonly attemptId: string;
  readonly sessionId: string;
  /** ISO-8601 instant: the academic deadline. Editing is locked from here on. */
  readonly deadline: string;
  /** ISO-8601 instant: no upload starts after it. */
  readonly uploadUntil: string;
}

/** What the run operation is doing, as it advances. It can never go back to an earlier phase. */
export type DeadlineSubmitProgress = 'sealing' | 'uploading' | 'waiting';

/** What {@link DeadlineSubmitCoordinatorDeps.run} receives: one binding, one signal, one report. */
export interface DeadlineSubmitJob {
  readonly attemptId: string;
  readonly sessionId: string;
  readonly deadline: string;
  readonly uploadUntil: string;
  /** Aborted when the binding is replaced or cancelled; work that settles later is ignored. */
  readonly signal: AbortSignal;
  /** Reports `uploading`/`waiting` while the run advances; ignored after it settled or went stale. */
  readonly onProgress: (phase: DeadlineSubmitProgress) => void;
}

/** Whether a persisted receipt names the exact commit the app sealed. */
export type DeadlineReceiptMatch = 'precise' | 'fallback';

/** The outcome of a run: only a server receipt counts as `verified`. */
export type DeadlineSubmitResult =
  | {
      readonly outcome: 'verified';
      readonly submittedSha?: string;
      /** Freeze mode of the receipt, as the server reports it (`MANUAL`, `AUTO_DEADLINE`, ...). */
      readonly mode?: string;
      /** Compares against the sealed commit when this process knows it. */
      readonly match?: DeadlineReceiptMatch;
    }
  | { readonly outcome: 'failed'; readonly reason: string };

export type DeadlineSubmitPhase =
  'idle' | 'armed' | 'sealing' | 'uploading' | 'waiting' | 'verified' | 'failed';

/** The state the shell and the UIs read. `locked` is set from the deadline on and never goes back. */
export interface DeadlineSubmitState {
  readonly phase: DeadlineSubmitPhase;
  /** True from the deadline on, including every failed outcome: editing, run and submit stay shut. */
  readonly locked: boolean;
  /** The binding the state belongs to; absent while idle. */
  readonly window?: DeadlineSubmitWindow;
  /** The SHA of the confirmed receipt, when the server reported one. */
  readonly submittedSha?: string;
  /** Freeze mode of that receipt (`MANUAL`, `AUTO_DEADLINE`, ...). */
  readonly mode?: string;
  /** Whether the receipt names the sealed commit or is a fallback/no-work freeze. */
  readonly match?: DeadlineReceiptMatch;
  /** Why the automatic submission failed. */
  readonly reason?: string;
}

/** A sealed binding whose upload window had already closed when it was evaluated. */
export const DEADLINE_UPLOAD_WINDOW_ENDED = 'deadline-upload-window-ended';

export interface DeadlineSubmitCoordinatorDeps {
  /** The server's time in epoch ms; the timer and the upload bound follow it, not the PC clock. */
  readonly serverNowMs: () => number;
  /** The timer: runs the callback after the delay and returns its cancellation. */
  readonly schedule: Schedule;
  /**
   * Seals the workspace, uploads the sealed snapshot and waits for the receipt. Called at most once
   * per binding; a bounded retry of an already sealed snapshot belongs inside it.
   */
  readonly run: (job: DeadlineSubmitJob) => Promise<DeadlineSubmitResult>;
  /** Every state change, in order. The lock is emitted before the run starts. */
  readonly onChange: (state: DeadlineSubmitState) => void;
}

export interface DeadlineSubmitCoordinator {
  state(): DeadlineSubmitState;
  /**
   * Replaces the negotiated window. An eligible window arms the deadline; an absent or unreadable
   * one cancels any pending timer and in-flight run and returns to idle. A window with the same
   * `(attemptId, sessionId, deadline)` keeps its progress and is never submitted twice.
   */
  update(window: DeadlineSubmitWindow | undefined): void;
  /**
   * Re-reads the server time after a suspend, a clock correction or a status refresh: arms the
   * deadline when it is still ahead, starts the one run when it has passed inside the upload
   * window, and never duplicates a submit that already started.
   */
  reevaluate(): void;
  /**
   * A persisted receipt of this session arrived after the automatic job stopped (for example through
   * the authenticated lifecycle status): the same terminal transition as a manual receipt, carrying
   * the optional SHA, mode and precise/fallback match of the receipt. A window reported alongside
   * the receipt lets a restarted process verify it without arming a job. Ignored for another session.
   */
  noteSubmission(
    sessionId: string,
    result: Extract<DeadlineSubmitResult, { outcome: 'verified' }>,
    receiptWindow?: DeadlineSubmitWindow,
  ): void;
  /**
   * A manual SUBMIT of this session was confirmed before the deadline: cancels the pending or
   * in-flight automatic work and leaves the binding locked with a verified receipt.
   */
  noteManualSubmission(sessionId: string): void;
  /** Stops every timer and aborts in-flight work; later calls are ignored. */
  dispose(): void;
}

const PROGRESS_RANK: Readonly<Record<DeadlineSubmitProgress, number>> = {
  sealing: 0,
  uploading: 1,
  waiting: 2,
};

function parseInstant(value: string): number | undefined {
  const ms = Date.parse(value);
  return Number.isFinite(ms) ? ms : undefined;
}

interface Binding {
  readonly window: DeadlineSubmitWindow;
  readonly deadlineMs: number;
  readonly uploadUntilMs: number;
  /** The identity that makes a window stale: attempt, session and academic deadline. */
  readonly identity: string;
}

/** An absent, unnamed, unreadable or malformed window is not eligible. */
function bindingOf(candidate: DeadlineSubmitWindow | undefined): Binding | undefined {
  if (candidate === undefined) return undefined;
  if (candidate.attemptId.trim() === '' || candidate.sessionId.trim() === '') return undefined;
  const deadlineMs = parseInstant(candidate.deadline);
  const uploadUntilMs = parseInstant(candidate.uploadUntil);
  if (deadlineMs === undefined || uploadUntilMs === undefined) return undefined;
  const window: DeadlineSubmitWindow = {
    attemptId: candidate.attemptId,
    sessionId: candidate.sessionId,
    deadline: candidate.deadline,
    uploadUntil: candidate.uploadUntil,
  };
  return {
    window,
    deadlineMs,
    uploadUntilMs,
    identity: JSON.stringify([window.attemptId, window.sessionId, window.deadline]),
  };
}

/**
 * Owns the automatic submission at the academic deadline in the main process: one timer, one
 * in-flight run and one lock per `(attemptId, sessionId, deadline)` binding. Kept free of Electron,
 * Git and HTTP so the fake-clock tests can decide every transition.
 */
export function createDeadlineSubmitCoordinator(
  deps: DeadlineSubmitCoordinatorDeps,
): DeadlineSubmitCoordinator {
  let phase: DeadlineSubmitPhase = 'idle';
  let binding: Binding | undefined;
  let cancelTimer: (() => void) | undefined;
  let controller: AbortController | undefined;
  /** Whether the one run of this binding already started (it may have failed already). */
  let started = false;
  let submittedSha: string | undefined;
  let mode: string | undefined;
  let match: DeadlineReceiptMatch | undefined;
  let reason: string | undefined;
  /** Bumped on every cancellation: callbacks and settlements of an older binding are ignored. */
  let generation = 0;
  let emitted: string | undefined;
  let disposed = false;

  function state(): DeadlineSubmitState {
    return {
      phase,
      locked: phase !== 'idle' && phase !== 'armed',
      ...(binding === undefined ? {} : { window: binding.window }),
      ...(submittedSha === undefined ? {} : { submittedSha }),
      ...(mode === undefined ? {} : { mode }),
      ...(match === undefined ? {} : { match }),
      ...(reason === undefined ? {} : { reason }),
    };
  }

  function emit(): void {
    const next = state();
    const signature = JSON.stringify(next);
    if (signature === emitted) return;
    emitted = signature;
    deps.onChange(next);
  }

  function clearTimer(): void {
    cancelTimer?.();
    cancelTimer = undefined;
  }

  function settleFailure(owner: number, error: unknown): void {
    if (owner !== generation) return;
    controller = undefined;
    submittedSha = undefined;
    mode = undefined;
    match = undefined;
    reason = error instanceof Error ? error.message : String(error);
    phase = 'failed';
    emit();
  }

  function settle(owner: number, result: DeadlineSubmitResult): void {
    if (owner !== generation) return;
    controller = undefined;
    if (result.outcome === 'verified') {
      phase = 'verified';
      submittedSha = result.submittedSha;
      mode = result.mode;
      match = result.match;
      reason = undefined;
    } else {
      phase = 'failed';
      submittedSha = undefined;
      mode = undefined;
      match = undefined;
      reason = result.reason;
    }
    emit();
  }

  function begin(now: number): void {
    if (binding === undefined) return;
    if (now >= binding.uploadUntilMs) {
      // The window is exclusive at its end (the server requires `now < uploadUntil`): lock, but
      // never claim or upload past the bound.
      phase = 'failed';
      reason = DEADLINE_UPLOAD_WINDOW_ENDED;
      emit();
      return;
    }
    phase = 'sealing';
    started = true;
    // Locked and announced before any save or upload starts.
    emit();
    const owner = generation;
    const abort = new AbortController();
    controller = abort;
    const onProgress = (next: DeadlineSubmitProgress): void => {
      if (owner !== generation || !started) return;
      if (phase !== 'sealing' && phase !== 'uploading' && phase !== 'waiting') return;
      if (PROGRESS_RANK[next] <= PROGRESS_RANK[phase]) return;
      phase = next;
      emit();
    };
    let pending: Promise<DeadlineSubmitResult>;
    try {
      pending = deps.run({
        attemptId: binding.window.attemptId,
        sessionId: binding.window.sessionId,
        deadline: binding.window.deadline,
        uploadUntil: binding.window.uploadUntil,
        signal: abort.signal,
        onProgress,
      });
    } catch (error) {
      settleFailure(owner, error);
      return;
    }
    void pending.then(
      (result) => {
        settle(owner, result);
      },
      (error: unknown) => {
        settleFailure(owner, error);
      },
    );
  }

  function onTimer(): void {
    cancelTimer = undefined;
    reevaluate();
  }

  function reevaluate(): void {
    if (disposed || binding === undefined) return;
    if (started || phase === 'failed' || phase === 'verified') return;
    const now = deps.serverNowMs();
    if (!Number.isFinite(now)) return;
    if (now < binding.deadlineMs) {
      clearTimer();
      cancelTimer = deps.schedule(onTimer, binding.deadlineMs - now);
      return;
    }
    clearTimer();
    begin(now);
  }

  function cancelWork(): void {
    generation += 1;
    clearTimer();
    controller?.abort();
    controller = undefined;
    started = false;
    submittedSha = undefined;
    mode = undefined;
    match = undefined;
    reason = undefined;
  }

  function update(candidate: DeadlineSubmitWindow | undefined): void {
    if (disposed) return;
    const next = bindingOf(candidate);
    if (next === undefined) {
      if (binding === undefined && phase === 'idle') return;
      cancelWork();
      binding = undefined;
      phase = 'idle';
      emit();
      return;
    }
    if (binding !== undefined && binding.identity === next.identity) {
      // The same attempt, session and deadline: refresh the window text and the upload bound, but
      // never restart what already started. `reevaluate` still catches a passed deadline.
      binding = next;
      emit();
      reevaluate();
      return;
    }
    cancelWork();
    binding = next;
    phase = 'armed';
    emit();
    reevaluate();
  }

  function noteSubmission(
    sessionId: string,
    result: Extract<DeadlineSubmitResult, { outcome: 'verified' }>,
    receiptWindow?: DeadlineSubmitWindow,
  ): void {
    if (disposed || phase === 'verified') return;
    const known = binding ?? bindingOf(receiptWindow);
    if (known === undefined || known.window.sessionId !== sessionId) return;
    cancelWork();
    binding = known;
    // The attempt is over: the binding stays locked and no automatic run may start any more.
    phase = 'verified';
    submittedSha = result.submittedSha;
    mode = result.mode;
    match = result.match;
    emit();
  }

  /** A manual SUBMIT receipt: the same terminal transition, tagged with its mode. */
  function noteManualSubmission(sessionId: string): void {
    noteSubmission(sessionId, { outcome: 'verified', mode: 'MANUAL' });
  }

  function dispose(): void {
    if (disposed) return;
    disposed = true;
    cancelWork();
    binding = undefined;
    phase = 'idle';
  }

  return { state, update, reevaluate, noteSubmission, noteManualSubmission, dispose };
}
