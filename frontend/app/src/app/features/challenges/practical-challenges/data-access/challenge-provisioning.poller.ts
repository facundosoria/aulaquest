import { DestroyRef, Injectable, inject, signal } from '@angular/core';

import { ApiError } from '../../../../core/models/problem-details.model';
import { httpStatus } from './attempt-workspace.state';
import {
  CHALLENGE_PROVISIONING_PROBLEM,
  ChallengeProvisioningStatus,
} from './challenge-authoring.models';
import { ChallengeAuthoringService } from './challenge-authoring.service';

/**
 * Tells whether a failed read was refused because the challenge repository is still being
 * created (`409 challenge-provisioning`): an expected state the page waits out, not an error.
 * It reads the problem type of an `ApiError` or of the body of an HTTP error response.
 * @param error error of the failed read
 * @returns whether the read was refused while the repository is being created
 */
export const isChallengeProvisioningConflict = (error: unknown): boolean => {
  if (httpStatus(error) !== 409) return false;
  const type =
    error instanceof ApiError
      ? error.problem.type
      : (error as { error?: { type?: unknown } } | null)?.error?.type;
  return typeof type === 'string' && type.endsWith(CHALLENGE_PROVISIONING_PROBLEM);
};

/** First wait between two status reads. */
export const PROVISIONING_POLL_INITIAL_MS = 1000;

/** Longest wait between two status reads once the backoff saturates. */
export const PROVISIONING_POLL_MAX_MS = 3000;

const POLL_BACKOFF_FACTOR = 1.5;
const MAX_RETRY_AFTER_MS = 10_000;

interface ProvisioningDetail {
  readonly retryable: boolean;
  readonly errorCode: string | null;
  readonly baselineMatches: boolean | null;
}

/**
 * Tracks the repository provisioning of one challenge for the lifetime of the
 * page that provides it: it holds the state the editor reacts to and polls
 * `provisioning-status` (1 s, backing off to 3 s) only while the repository is
 * being created. READY and FAILED stop the polling, and so does destroying the
 * page. Without any signal of provisioning nothing is ever requested.
 *
 * Exception to the "no manual subscribe to GET" rule, on purpose: this is a bounded polling loop
 * with a backoff, a cancellation on destroy and a stop condition (READY or FAILED). An
 * `httpResource` re-fetches when its signals change, it has no notion of a delay between
 * reads, a growing interval or an end state, so the loop is driven here and each read goes
 * through the service as a plain Observable. Every subscription is guarded by a generation
 * counter, so a stale answer never overwrites a newer state and nothing outlives the page.
 */
@Injectable()
export class ChallengeProvisioningPoller {
  private readonly service = inject(ChallengeAuthoringService);

  private readonly stateStatus = signal<ChallengeProvisioningStatus | null>(null);
  private readonly stateErrorCode = signal<string | null>(null);
  private readonly stateRetryable = signal(true);
  private readonly stateBaselineMatches = signal<boolean | null>(null);
  private readonly stateRetrying = signal(false);
  private readonly stateRetryFailed = signal(false);

  /** Current repository state; null until an authoring source provides a status. */
  readonly status = this.stateStatus.asReadonly();
  /** Error code reported with FAILED. */
  readonly errorCode = this.stateErrorCode.asReadonly();
  /** Whether a FAILED provisioning can be retried. */
  readonly retryable = this.stateRetryable.asReadonly();
  /** Backend hint: false when the generated tree differs from the snapshot. */
  readonly baselineMatches = this.stateBaselineMatches.asReadonly();
  /** True while the retry request is in flight. */
  readonly retrying = this.stateRetrying.asReadonly();
  /** True when the last retry request was rejected or failed. */
  readonly retryFailed = this.stateRetryFailed.asReadonly();

  private challengeId: string | undefined;
  private timer: ReturnType<typeof setTimeout> | undefined;
  private nextDelayMs = PROVISIONING_POLL_INITIAL_MS;
  private generation = 0;
  private settledReady = false;
  private destroyed = false;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      this.stop();
    });
  }

  /**
   * Feeds what some other source (create response, challenge detail, template
   * headers) says about the repository. PROVISIONING starts the polling,
   * FAILED shows the failure, and READY initializes an unverified challenge
   * without overriding an active provisioning phase. A READY already observed
   * from the status endpoint is never undone by a stale read.
   * @param challengeId challenge the information is about
   * @param status reported provisioning status
   * @param errorCode reported error code, if any
   */
  observe(
    challengeId: string,
    status: ChallengeProvisioningStatus,
    errorCode: string | null = null,
  ): void {
    this.bind(challengeId);
    if (this.settledReady) {
      return;
    }
    if (status === 'READY') {
      if (this.stateStatus() === null) {
        this.stateStatus.set('READY');
      }
      return;
    }
    if (status === 'FAILED') {
      this.fail(errorCode, this.stateRetryable());
      return;
    }
    this.begin();
  }

  /**
   * Switches to PROVISIONING because the backend refused a write with
   * `challenge-provisioning`, honouring its `Retry-After` for the first read.
   * @param challengeId challenge the write was about
   * @param retryAfterSeconds value of the `Retry-After` header, if any
   */
  markProvisioning(challengeId: string, retryAfterSeconds?: number): void {
    this.bind(challengeId);
    this.settledReady = false;
    this.begin(retryAfterSeconds);
  }

  /**
   * Asks the backend to retry a FAILED provisioning and resumes the polling.
   */
  retry(): void {
    const id = this.challengeId;
    if (!id || this.stateRetrying()) {
      return;
    }
    this.stateRetrying.set(true);
    this.stateRetryFailed.set(false);
    this.service.retryProvisioning(id).subscribe({
      next: response => {
        this.stateRetrying.set(false);
        if (this.destroyed || id !== this.challengeId) {
          return;
        }
        this.settledReady = false;
        if (response.status === 'PROVISIONING') {
          this.begin();
        } else {
          this.apply(response.status, response);
        }
      },
      error: (error: unknown) => {
        this.stateRetrying.set(false);
        if (this.destroyed || id !== this.challengeId) {
          return;
        }
        // 409 `challenge-not-failed`: it already moved on, so read the real state.
        if (httpStatus(error) === 409) {
          this.settledReady = false;
          this.begin();
          return;
        }
        this.stateRetryFailed.set(true);
      },
    });
  }

  /**
   * Stops any scheduled or in-flight read.
   */
  stop(): void {
    this.generation++;
    if (this.timer !== undefined) {
      clearTimeout(this.timer);
      this.timer = undefined;
    }
  }

  private bind(challengeId: string): void {
    if (this.challengeId === challengeId) {
      return;
    }
    this.stop();
    this.challengeId = challengeId;
    this.settledReady = false;
    this.stateStatus.set(null);
    this.stateErrorCode.set(null);
    this.stateRetryable.set(true);
    this.stateBaselineMatches.set(null);
    this.stateRetryFailed.set(false);
    this.nextDelayMs = PROVISIONING_POLL_INITIAL_MS;
  }

  private begin(retryAfterSeconds?: number): void {
    this.stateStatus.set('PROVISIONING');
    this.stateErrorCode.set(null);
    if (this.timer !== undefined) {
      return;
    }
    this.nextDelayMs = PROVISIONING_POLL_INITIAL_MS;
    const hinted =
      retryAfterSeconds !== undefined && retryAfterSeconds > 0
        ? Math.min(retryAfterSeconds * 1000, MAX_RETRY_AFTER_MS)
        : undefined;
    this.schedule(hinted ?? this.nextDelayMs);
  }

  private schedule(delayMs: number): void {
    if (this.destroyed) {
      return;
    }
    const generation = ++this.generation;
    this.timer = setTimeout(() => {
      this.timer = undefined;
      this.poll(generation);
    }, delayMs);
  }

  private poll(generation: number): void {
    const id = this.challengeId;
    if (!id || generation !== this.generation) {
      return;
    }
    this.service.provisioningStatus(id).subscribe({
      next: response => {
        if (generation !== this.generation || this.destroyed) {
          return;
        }
        this.apply(response.status, response);
      },
      error: (error: unknown) => {
        if (generation !== this.generation || this.destroyed) {
          return;
        }
        const status = httpStatus(error);
        if (status === 404 || status === 403) {
          this.fail(status === 404 ? 'not-found' : 'access-denied', false);
          return;
        }
        this.scheduleNext();
      },
    });
  }

  private apply(status: ChallengeProvisioningStatus, detail: ProvisioningDetail): void {
    if (status === 'FAILED') {
      this.fail(detail.errorCode, detail.retryable);
      return;
    }
    if (status === 'PROVISIONING') {
      this.stateStatus.set('PROVISIONING');
      this.stateErrorCode.set(null);
      this.scheduleNext();
      return;
    }
    this.stop();
    this.settledReady = true;
    this.stateBaselineMatches.set(detail.baselineMatches);
    this.stateErrorCode.set(null);
    this.stateStatus.set('READY');
  }

  private scheduleNext(): void {
    this.nextDelayMs = Math.min(this.nextDelayMs * POLL_BACKOFF_FACTOR, PROVISIONING_POLL_MAX_MS);
    this.schedule(this.nextDelayMs);
  }

  private fail(errorCode: string | null, retryable: boolean): void {
    this.stop();
    this.stateErrorCode.set(errorCode);
    this.stateRetryable.set(retryable);
    this.stateStatus.set('FAILED');
  }
}
