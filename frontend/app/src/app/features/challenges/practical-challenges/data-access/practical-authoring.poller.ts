import { DOCUMENT } from '@angular/common';
import { HttpContext } from '@angular/common/http';
import { DestroyRef, Injectable, computed, effect, inject, signal } from '@angular/core';

import { HttpGenericService } from '../../../../core/http';
import {
  SKIP_ERROR_TOAST,
  SKIP_SERVICE_UNAVAILABLE_RETRY,
} from '../../../../core/interceptors/auth.interceptor';

import {
  PracticalAuthoringOperation,
  isPracticalAuthoringOperationActive,
} from './practical-authoring.models';
import {
  PracticalAuthoringError,
  practicalAuthoringOperationEndpoint,
  toPracticalAuthoringError,
} from './practical-authoring.service';

/** First wait between two operation reads. */
export const PRACTICAL_AUTHORING_POLL_INITIAL_MS = 2000;

/** Longest wait between two operation reads once the backoff saturates. */
export const PRACTICAL_AUTHORING_POLL_MAX_MS = 30_000;

const POLL_BACKOFF_FACTOR = 2;

interface PollTarget {
  readonly challengeId: string;
  readonly operationId: string;
}

/**
 * Tracks one authoring operation for the lifetime of the page that provides it.
 *
 * The operation read is an `httpResource` keyed by the tracked ids and a request
 * version. A timer only advances that version after the previous read settled,
 * so two reads never overlap; the resource aborts an in-flight request when the
 * context changes or the poller stops. Polling runs only while the operation is
 * PENDING_DISPATCH, ACCEPTED or GENERATING, at 2 s with bounded backoff,
 * honouring `Retry-After`, pausing while the document is hidden and resuming
 * with one read when it becomes visible again. READY, FAILED, EXPIRED,
 * CANCELLED or a 403/404/410 stop it; reaching `expires_at` locally publishes
 * the operation as EXPIRED (without touching the backend) and also stops it.
 * Destroying the page (the poller is provided there) cancels the timer and read.
 */
@Injectable()
export class PracticalAuthoringPoller {
  private readonly httpService = inject(HttpGenericService);
  private readonly document = inject(DOCUMENT);

  private readonly target = signal<PollTarget | undefined>(undefined);
  private readonly requestVersion = signal(0);
  private readonly stateOperation = signal<PracticalAuthoringOperation | undefined>(undefined);
  private readonly statePolling = signal(false);
  private readonly stateLastError = signal<PracticalAuthoringError | undefined>(undefined);

  /** Last known operation state, including the create response before the first read. */
  readonly operation = this.stateOperation.asReadonly();
  /** True while the operation is active and the poller may issue another read. */
  readonly polling = this.statePolling.asReadonly();
  /** Last transient read failure, cleared by the next successful read. */
  readonly lastError = this.stateLastError.asReadonly();
  /** Proposal id announced by the operation, when READY. */
  readonly proposalId = computed(() => this.operation()?.proposalId ?? undefined);

  private readonly operationResource = this.httpService.resource<PracticalAuthoringOperation>(
    () => {
      const target = this.target();
      if (!target || this.requestVersion() === 0) return undefined;
      return {
        url: practicalAuthoringOperationEndpoint(target.challengeId, target.operationId),
        context: new HttpContext()
          .set(SKIP_ERROR_TOAST, true)
          .set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
      };
    },
  );

  private timer: ReturnType<typeof setTimeout> | undefined;
  private nextDelayMs = PRACTICAL_AUTHORING_POLL_INITIAL_MS;
  private settledVersion = -1;
  private sawLoading = false;
  private readInFlight = false;
  private resumeOnVisible = false;
  private stopped = true;
  private destroyed = false;

  constructor() {
    const destroyRef = inject(DestroyRef);
    destroyRef.onDestroy(() => {
      this.destroyed = true;
      this.stop();
    });
    this.document.addEventListener('visibilitychange', this.onVisibilityChange);
    destroyRef.onDestroy(() =>
      this.document.removeEventListener('visibilitychange', this.onVisibilityChange),
    );

    effect(() => {
      const version = this.requestVersion();
      const status = this.operationResource.status();
      if (this.stopped || this.destroyed || version === 0) return;
      if (status === 'loading' || status === 'reloading') {
        this.sawLoading = true;
        return;
      }
      if (!this.sawLoading || this.settledVersion === version) return;
      this.settledVersion = version;
      this.sawLoading = false;
      this.readInFlight = false;
      if (status === 'resolved') {
        this.applyOperation();
      } else if (status === 'error') {
        this.applyFailure();
      }
      this.resumeAfterSettle();
    });
  }

  /**
   * Starts or refreshes the tracked operation. Re-observing the same active
   * operation keeps the current cadence; observing another operation cancels
   * the previous timer and read. Terminal states never start a timer.
   * @param operation operation returned by the create call or a previous read
   */
  observe(operation: PracticalAuthoringOperation): void {
    const same =
      this.target()?.challengeId === operation.challengeId &&
      this.target()?.operationId === operation.operationId;
    this.stateOperation.set(operation);
    this.stateLastError.set(undefined);

    if (!isPracticalAuthoringOperationActive(operation.status)) {
      this.stop();
      return;
    }
    if (same && !this.stopped) return;

    this.stop();
    this.stopped = false;
    this.nextDelayMs = PRACTICAL_AUTHORING_POLL_INITIAL_MS;
    this.settledVersion = -1;
    this.sawLoading = false;
    this.statePolling.set(true);
    this.target.set({ challengeId: operation.challengeId, operationId: operation.operationId });
    this.requestVersion.set(0);

    const remaining = this.remainingMs(operation);
    if (remaining !== undefined && remaining <= PRACTICAL_AUTHORING_POLL_INITIAL_MS) {
      this.scheduleStop(remaining);
      return;
    }
    this.schedule(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
  }

  /**
   * Stops the timer and aborts the in-flight read. Also called when the page is
   * destroyed and when the tracked operation reaches a terminal state.
   */
  stop(): void {
    this.stopped = true;
    this.statePolling.set(false);
    this.clearTimer();
    this.abortRead();
    this.target.set(undefined);
    this.requestVersion.set(0);
    this.settledVersion = -1;
    this.sawLoading = false;
    this.readInFlight = false;
    this.resumeOnVisible = false;
  }

  private applyOperation(): void {
    const operation = this.operationResource.value();
    if (!operation) {
      // A resolved read without a body is transient: keep the target and retry instead of
      // stopping polling, so a hidden in-flight read cannot end the resume path.
      this.scheduleNext(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
      return;
    }
    const target = this.target();
    if (!target) return;
    if (
      operation.challengeId !== target.challengeId ||
      operation.operationId !== target.operationId
    ) {
      return;
    }
    this.stateOperation.set(operation);
    this.stateLastError.set(undefined);
    if (!isPracticalAuthoringOperationActive(operation.status)) {
      this.finish();
      return;
    }
    if (this.remainingMs(operation) === 0) {
      this.expire();
      return;
    }
    this.scheduleNext(this.retryAfterMs(this.operationResource.headers()?.get('Retry-After')));
  }

  private applyFailure(): void {
    const failure = toPracticalAuthoringError(
      this.operationResource.error(),
      'GET practical authoring operation',
    );
    this.stateLastError.set(failure);
    if (failure.status === 403 || failure.status === 404 || failure.status === 410) {
      this.finish();
      return;
    }
    if (this.remainingMs(this.operation()) === 0) {
      this.expire();
      return;
    }
    this.scheduleNext(this.retryAfterMs(failure.retryAfter));
  }

  private scheduleNext(retryAfterMs?: number): void {
    if (this.stopped || this.destroyed) return;
    this.nextDelayMs = Math.min(
      this.nextDelayMs * POLL_BACKOFF_FACTOR,
      PRACTICAL_AUTHORING_POLL_MAX_MS,
    );
    const delay = retryAfterMs ?? this.nextDelayMs;
    const remaining = this.remainingMs(this.operation());
    if (remaining !== undefined && delay >= remaining) {
      this.scheduleStop(remaining);
      return;
    }
    this.schedule(delay);
  }

  private schedule(delayMs: number): void {
    if (this.stopped || this.destroyed || this.isHidden()) return;
    this.clearTimer();
    this.timer = setTimeout(() => {
      this.timer = undefined;
      this.pollNow();
    }, delayMs);
  }

  private scheduleStop(delayMs: number): void {
    if (this.stopped || this.destroyed || this.isHidden()) return;
    this.clearTimer();
    this.timer = setTimeout(() => {
      this.timer = undefined;
      this.expire();
    }, delayMs);
  }

  private pollNow(): void {
    if (this.stopped || this.destroyed || this.isHidden()) return;
    if (this.remainingMs(this.operation()) === 0) {
      this.expire();
      return;
    }
    this.clearTimer();
    this.sawLoading = false;
    this.readInFlight = true;
    this.requestVersion.update(version => version + 1);
  }

  /**
   * Publishes the local expiry of an active operation and stops polling. It is
   * not a backend cancellation: the operation simply reached its `expires_at`,
   * so the UI must leave the active state instead of waiting forever.
   */
  private expire(): void {
    const operation = this.stateOperation();
    if (operation && isPracticalAuthoringOperationActive(operation.status)) {
      this.stateOperation.set({ ...operation, status: 'EXPIRED' });
    }
    this.finish();
  }

  private finish(): void {
    this.stopped = true;
    this.statePolling.set(false);
    this.clearTimer();
    this.abortRead();
    this.target.set(undefined);
    this.requestVersion.set(0);
    this.readInFlight = false;
    this.resumeOnVisible = false;
  }

  /** Issues the read that was held back while a visible event arrived during an in-flight read. */
  private resumeAfterSettle(): void {
    if (!this.resumeOnVisible) return;
    this.resumeOnVisible = false;
    if (this.stopped || this.destroyed || this.isHidden()) return;
    this.pollNow();
  }

  private abortRead(): void {
    this.operationResource.set(undefined);
  }

  private clearTimer(): void {
    if (this.timer !== undefined) {
      clearTimeout(this.timer);
      this.timer = undefined;
    }
  }

  private remainingMs(operation: PracticalAuthoringOperation | undefined): number | undefined {
    if (!operation) return undefined;
    const expiresAt = Date.parse(operation.expiresAt);
    if (Number.isNaN(expiresAt)) return undefined;
    return Math.max(0, expiresAt - Date.now());
  }

  private retryAfterMs(raw: string | null | undefined): number | undefined {
    if (!raw) return undefined;
    const seconds = Number(raw);
    if (Number.isFinite(seconds)) return seconds > 0 ? seconds * 1000 : undefined;
    const date = Date.parse(raw);
    if (Number.isNaN(date)) return undefined;
    const delay = date - Date.now();
    return delay > 0 ? delay : undefined;
  }

  private isHidden(): boolean {
    return this.document.visibilityState === 'hidden';
  }

  private readonly onVisibilityChange = (): void => {
    if (this.stopped || this.destroyed) return;
    if (this.isHidden()) {
      this.clearTimer();
      return;
    }
    if (this.readInFlight) {
      this.clearTimer();
      this.resumeOnVisible = true;
      return;
    }
    this.clearTimer();
    this.pollNow();
  };
}
