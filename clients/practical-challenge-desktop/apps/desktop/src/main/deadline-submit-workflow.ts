import { commitShaSchema, type DeadlineUploadClaim, type SessionSubmission } from '@tpi/contracts';
import {
  DEADLINE_UPLOAD_WINDOW_ENDED,
  type DeadlineReceiptMatch,
  type DeadlineSubmitJob,
  type DeadlineSubmitResult,
} from './deadline-submit-coordinator';

/** How often the workflow asks the server for the persisted receipt while it waits. */
export const DEADLINE_RECEIPT_POLL_MS = 2_000;

/**
 * How long after the negotiated upload window the server may still persist the fallback receipt.
 * This covers the server's default 30-second sweep interval and time to persist the freeze. It
 * only extends receipt polling, not the upload permission.
 */
export const DEADLINE_RECEIPT_EXTRA_MS = 45_000;

/** What one app-owned deadline push answered, like the submit/periodic pushes of the runtime. */
export type DeadlinePushResult = 'pushed' | 'up-to-date' | 'unconfirmed';

/** Whether the injected wait reached its delay or was cancelled. */
export type DeadlineWaitOutcome = 'elapsed' | 'aborted';

export const DEADLINE_PREPARE_FAILED = 'deadline-prepare-failed';
export const DEADLINE_COMMIT_FAILED = 'deadline-commit-failed';
export const DEADLINE_CLAIM_REFUSED = 'deadline-claim-refused';
export const DEADLINE_UPLOAD_UNCONFIRMED = 'deadline-upload-unconfirmed';
export const DEADLINE_RECEIPT_MISSING = 'deadline-receipt-missing';
export const DEADLINE_CANCELLED = 'deadline-cancelled';

export interface DeadlinePreparation {
  readonly branch: string;
  readonly editorSaved: boolean;
}

export function deadlineRetryDelayMs(attempt: number): number {
  return 1_000 * 2 ** Math.min(attempt, 3);
}

export interface DeadlineSubmitWorkflowDeps {
  /** Saves editor buffers when possible. An unacknowledged save still permits a disk snapshot. */
  readonly prepare: (job: DeadlineSubmitJob) => Promise<DeadlinePreparation | undefined>;
  /** Commits the files on disk and returns the exact commit, or `undefined` if it could not. */
  readonly sealCommit: (sessionId: string, branch: string) => Promise<string | undefined>;
  /** Reserves this one SHA. `undefined` when the server refuses the claim. */
  readonly claim: (job: DeadlineSubmitJob, sha: string) => Promise<DeadlineUploadClaim | undefined>;
  /** Pushes the sealed SHA under the claim. It never re-commits or asks for a new claim. */
  readonly push: (
    job: DeadlineSubmitJob,
    branch: string,
    uploadId: string,
    sha: string,
    boundMs: number,
  ) => Promise<DeadlinePushResult>;
  /** Reads the persisted submission receipt of the session, if the server already froze it. */
  readonly readReceipt: (job: DeadlineSubmitJob) => Promise<SessionSubmission | undefined>;
  /**
   * Closing action for a persisted receipt: stops the runtime and moves the session to submitted.
   * Receives the exact SHA the app sealed when it had one, so the caller can report a fallback.
   */
  readonly onReceipt: (
    job: DeadlineSubmitJob,
    receipt: SessionSubmission,
    sealedSha?: string,
  ) => void;
  /** The server's time in epoch ms; the window and the retry checks follow it, not the PC clock. */
  readonly serverNowMs: () => number;
  /** Abortable delay: resolves `elapsed` after the delay or `aborted` as soon as the signal aborts. */
  readonly wait: (delayMs: number, signal: AbortSignal) => Promise<DeadlineWaitOutcome>;
}

export interface DeadlineSubmitWorkflow {
  /**
   * One automatic submission job at the academic deadline: prepare, commit, claim, push, receipt.
   * It never deletes or rewrites the workspace and it reports `failed` (the coordinator keeps the
   * lock) when no persisted receipt confirms the attempt.
   */
  run(job: DeadlineSubmitJob): Promise<DeadlineSubmitResult>;
}

/** Compares a persisted receipt to this process's snapshot, when known. */
export function classifyDeadlineReceipt(
  receipt: Pick<SessionSubmission, 'submittedSha'>,
  sealedSha: string | undefined,
): DeadlineReceiptMatch | undefined {
  if (sealedSha === undefined) return undefined;
  return receipt.submittedSha === sealedSha ? 'precise' : 'fallback';
}

function parseInstant(value: string): number | undefined {
  const ms = Date.parse(value);
  return Number.isFinite(ms) ? ms : undefined;
}

/**
 * Reads the signal through a call: TypeScript keeps its `false` narrowing across an `await`, but an
 * abort can land while one is pending.
 */
function aborted(job: DeadlineSubmitJob): boolean {
  return job.signal.aborted;
}

/**
 * The single deadline job of one attempt, kept transport-free: every effect arrives as an injected
 * function and every hop checks the job's `AbortSignal`, so a replaced pairing or an earlier manual
 * receipt cannot upload, close or report anything from a stale job.
 */
export function createDeadlineSubmitWorkflow(
  deps: DeadlineSubmitWorkflowDeps,
): DeadlineSubmitWorkflow {
  const cancelled = (): DeadlineSubmitResult => ({
    outcome: 'failed',
    reason: DEADLINE_CANCELLED,
  });

  async function readReceipt(job: DeadlineSubmitJob): Promise<SessionSubmission | undefined> {
    try {
      return await deps.readReceipt(job);
    } catch {
      // A receipt read that fails is "not yet": polling either sees it or reports the failure.
      return undefined;
    }
  }

  function confirm(
    job: DeadlineSubmitJob,
    receipt: SessionSubmission,
    sealedSha: string | undefined,
  ): DeadlineSubmitResult {
    // A stale job must not close the runtime of the pairing that replaced it.
    if (aborted(job)) return cancelled();
    try {
      deps.onReceipt(job, receipt, sealedSha);
    } catch {
      // Closing is best effort: a persisted receipt still counts as confirmed.
    }
    const match = classifyDeadlineReceipt(receipt, sealedSha);
    return {
      outcome: 'verified',
      ...(receipt.submittedSha === undefined ? {} : { submittedSha: receipt.submittedSha }),
      mode: receipt.mode,
      ...(match === undefined ? {} : { match }),
    };
  }

  /**
   * Waits for a persisted receipt until the window plus the small extra. It reads before checking
   * the clock, so a restarted instance still confirms a receipt that is already there.
   */
  async function awaitReceipt(
    job: DeadlineSubmitJob,
    sealedSha: string | undefined,
    boundMs: number,
    failure: string,
  ): Promise<DeadlineSubmitResult> {
    job.onProgress('waiting');
    const until = boundMs + DEADLINE_RECEIPT_EXTRA_MS;
    for (;;) {
      if (aborted(job)) return cancelled();
      const receipt = await readReceipt(job);
      if (aborted(job)) return cancelled();
      if (receipt !== undefined) return confirm(job, receipt, sealedSha);
      const now = deps.serverNowMs();
      if (!Number.isFinite(now) || now >= until) {
        return { outcome: 'failed', reason: failure };
      }
      const waited = await deps.wait(Math.min(DEADLINE_RECEIPT_POLL_MS, until - now), job.signal);
      if (waited === 'aborted' || aborted(job)) return cancelled();
    }
  }

  async function run(job: DeadlineSubmitJob): Promise<DeadlineSubmitResult> {
    job.onProgress('sealing');
    const negotiatedBound = parseInstant(job.uploadUntil) ?? 0;
    let branch: string | undefined;
    try {
      branch = (await deps.prepare(job))?.branch;
    } catch {
      branch = undefined;
    }
    if (aborted(job)) return cancelled();

    if (branch === undefined || branch.trim() === '') {
      // There is no matching workspace, or this process never observed the attempt before cutoff.
      return awaitReceipt(job, undefined, negotiatedBound, DEADLINE_PREPARE_FAILED);
    }

    // A manual submit already in flight may have frozen the attempt.
    const existing = await readReceipt(job);
    if (aborted(job)) return cancelled();
    if (existing !== undefined) return confirm(job, existing, undefined);

    let commitSha: string | undefined;
    try {
      commitSha = await deps.sealCommit(job.sessionId, branch);
    } catch {
      commitSha = undefined;
    }
    if (aborted(job)) return cancelled();
    if (commitSha === undefined || !commitShaSchema.safeParse(commitSha).success) {
      return awaitReceipt(job, undefined, negotiatedBound, DEADLINE_COMMIT_FAILED);
    }
    const sealedSha = commitSha;

    if (!insideWindow(negotiatedBound)) {
      return awaitReceipt(job, sealedSha, negotiatedBound, DEADLINE_UPLOAD_WINDOW_ENDED);
    }

    let claim: DeadlineUploadClaim | undefined;
    try {
      claim = await deps.claim(job, sealedSha);
    } catch {
      claim = undefined;
    }
    if (aborted(job)) return cancelled();
    const claimBound = claim === undefined ? undefined : parseInstant(claim.uploadUntil);
    if (claim === undefined || claim.uploadId.trim() === '' || claimBound === undefined) {
      return awaitReceipt(job, sealedSha, negotiatedBound, DEADLINE_CLAIM_REFUSED);
    }
    const uploadId = claim.uploadId;
    const bound = Math.min(negotiatedBound, claimBound);
    if (!insideWindow(bound)) {
      return awaitReceipt(job, sealedSha, bound, DEADLINE_UPLOAD_WINDOW_ENDED);
    }

    job.onProgress('uploading');
    for (let attempt = 0; !aborted(job) && insideWindow(bound); attempt += 1) {
      let pushed: DeadlinePushResult;
      try {
        pushed = await deps.push(job, branch, uploadId, sealedSha, bound);
      } catch {
        pushed = 'unconfirmed';
      }
      if (aborted(job)) return cancelled();
      if (pushed === 'pushed' || pushed === 'up-to-date') {
        return awaitReceipt(job, sealedSha, bound, DEADLINE_RECEIPT_MISSING);
      }
      // The response may have been lost after the server accepted the push.
      const receipt = await readReceipt(job);
      if (receipt !== undefined) return confirm(job, receipt, sealedSha);
      const remaining = bound - deps.serverNowMs();
      if (!(remaining > 0)) break;
      if (
        (await deps.wait(Math.min(deadlineRetryDelayMs(attempt), remaining), job.signal)) ===
        'aborted'
      ) {
        return cancelled();
      }
    }
    return awaitReceipt(job, sealedSha, bound, DEADLINE_UPLOAD_UNCONFIRMED);
  }

  function insideWindow(bound: number): boolean {
    const now = deps.serverNowMs();
    return Number.isFinite(now) && now < bound;
  }

  return { run };
}
