import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import {
  EMPTY,
  Observable,
  Subscription,
  catchError,
  concat,
  defaultIfEmpty,
  finalize,
  ignoreElements,
  map,
  of,
  tap,
  timeout,
  timer,
} from 'rxjs';

import { API_BASE_URL } from '../../../../core/http';
import { httpStatusOf } from '../../../../core/interceptors/auth.interceptor';
import { camelToSnake, transformKeys } from '../../../../core/utils/case-converter.util';
import { StudentAttemptService } from './student-attempt.service';

export type IntegrityEventType =
  | 'VISIBILITY_HIDDEN'
  | 'VISIBILITY_VISIBLE'
  | 'WINDOW_BLUR'
  | 'WINDOW_FOCUS'
  | 'PASTE'
  | 'COPY'
  | 'INPUT_DELTA'
  | 'ANSWER_SNAPSHOT';

export interface IntegrityEvent {
  seq: number;
  type: IntegrityEventType;
  clientTs: string;
  itemVersionId: number | null;
  data: Record<string, unknown>;
}

const BATCH_SIZE = 200;
/** Wait before retrying a throttled batch whose Retry-After header is not available. */
const DEFAULT_RETRY_AFTER_SECONDS = 5;
const FLUSH_MS = 10_000;
/** Backoff of a batch that could not be delivered: 1 s, 2 s, 4 s... up to this ceiling. */
const MAX_BACKOFF_SECONDS = 30;
/** Statuses worth retrying: no answer, an expired session and a back that is down or restarting. */
/** Statuses the back gives for a batch it will never accept: sending it again is pointless. */
const DISCARDED_STATUSES = new Set([400, 404, 409]);
const RETRYABLE_STATUSES = new Set([0, 401, 500, 502, 503, 504]);
/** The JSON frame around the events (`{"events":[` and `]}`), in bytes. */
const BODY_FRAME_BYTES = 13;
const BEACON_LIMIT_BYTES = 60_000;
/** The back refuses a body above 256 KiB (413, which drops the whole batch); stay under it. */
const MAX_BODY_BYTES = 250_000;
/** How long a delivery waits for the last events before it goes on without them. */
const DRAIN_TIMEOUT_MS = 3000;

interface Batch {
  events: IntegrityEvent[];
  /** Each event already serialized (snake_case), so the body is joined, not serialized again. */
  parts: string[];
  bytes: number;
}

/** Queues telemetry for one attempt and sends idempotent batches. */
@Injectable({ providedIn: 'root' })
export class IntegrityTelemetryService {
  private readonly attempts = inject(StudentAttemptService);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly queue: IntegrityEvent[] = [];
  private readonly copiedText = new Set<string>();
  private attemptId: string | null = null;
  private activeItem: (() => number | null) | null = null;
  private sequence = 0;
  private interval: ReturnType<typeof setInterval> | undefined;
  private sending = false;
  private retryTimer: Subscription | null = null;
  private retryBatch: IntegrityEvent[] | null = null;
  private failures = 0;
  /** Changes with every start/stop: a late answer of a previous attempt is ignored. */
  private generation = 0;
  private inFlight: Subscription | null = null;
  /** A delivery is waiting for the queue to be accepted: the normal flush stays out of its way. */
  private draining = false;
  /** Events a fallback fetch is sending on exit; they stay queued until it confirms them. */
  private readonly exitSending = new Set<number>();

  start(attemptId: string, activeItem: () => number | null): void {
    this.stop();
    this.attemptId = attemptId;
    this.activeItem = activeItem;
    try {
      this.sequence = Number(sessionStorage.getItem(this.sequenceKey(attemptId))) || 0;
    } catch {
      this.sequence = 0;
    }
    if (typeof window === 'undefined' || typeof document === 'undefined') return;
    this.interval = setInterval(() => this.flush(), FLUSH_MS);
    document.addEventListener('visibilitychange', this.onVisibilityChange);
    document.addEventListener('copy', this.onClipboardCopy);
    document.addEventListener('cut', this.onClipboardCopy);
    window.addEventListener('blur', this.onBlur);
    window.addEventListener('focus', this.onFocus);
    window.addEventListener('pagehide', this.onPageHide);
  }

  stop(): void {
    if (this.attemptId && this.queue.length > 0) this.flushOnExit();
    if (this.interval !== undefined) clearInterval(this.interval);
    this.interval = undefined;
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', this.onVisibilityChange);
      document.removeEventListener('copy', this.onClipboardCopy);
      document.removeEventListener('cut', this.onClipboardCopy);
    }
    if (typeof window !== 'undefined') {
      window.removeEventListener('blur', this.onBlur);
      window.removeEventListener('focus', this.onFocus);
      window.removeEventListener('pagehide', this.onPageHide);
    }
    this.retryTimer?.unsubscribe();
    this.retryTimer = null;
    this.generation++;
    this.inFlight?.unsubscribe();
    this.inFlight = null;
    this.sending = false;
    this.draining = false;
    this.exitSending.clear();
    this.attemptId = null;
    this.activeItem = null;
    this.copiedText.clear();
    this.queue.length = 0;
    this.sequence = 0;
    this.retryBatch = null;
    this.failures = 0;
  }

  record(
    type: IntegrityEventType,
    data: Record<string, unknown> = {},
    itemVersionId?: number,
  ): void {
    if (!this.attemptId) return;
    this.queue.push({
      seq: this.sequence++,
      type,
      clientTs: new Date().toISOString(),
      itemVersionId: itemVersionId ?? this.activeItem?.() ?? null,
      data,
    });
    try {
      sessionStorage.setItem(this.sequenceKey(this.attemptId), String(this.sequence));
    } catch {
      // Sequence numbers remain monotonic for the current page when storage is unavailable.
    }
    if (this.queue.length >= BATCH_SIZE) this.flush();
  }

  markCopied(text: string): void {
    const normalized = text.trim();
    if (normalized) this.copiedText.add(normalized);
  }

  wasCopied(text: string): boolean {
    return this.copiedText.has(text.trim());
  }

  flush(): void {
    // A batch waiting out a Retry-After or a backoff is not sent again by the periodic flush.
    if (this.sending || this.draining || this.retryTimer || !this.attemptId || !this.queue.length) {
      return;
    }
    const attemptId = this.attemptId;
    const batch = this.retryBatch ?? this.batchAt(this.queue, 0, MAX_BODY_BYTES).events;
    const generation = this.generation;
    this.sending = true;
    this.inFlight = this.attempts.sendTelemetry(attemptId, batch).subscribe({
      next: () => {
        if (generation === this.generation) this.accept(batch);
      },
      error: error => {
        if (generation === this.generation) this.failed(batch, error);
      },
    });
  }

  /**
   * Sends what is queued and waits for the answer, so a delivery does not overtake its last
   * events (the back refuses telemetry of a delivered attempt). It never fails and never waits
   * more than a few seconds: the delivery goes on whatever happens here.
   */
  drain(): Observable<void> {
    const attemptId = this.attemptId;
    if (!attemptId || !this.queue.length || this.draining) return of(undefined);
    const generation = this.generation;
    // One sender at a time: the normal send in flight (and any wait before its retry) gives way,
    // and everything still queued goes in the drain. The back deduplicates by seq.
    this.inFlight?.unsubscribe();
    this.inFlight = null;
    this.sending = false;
    this.retryTimer?.unsubscribe();
    this.retryTimer = null;
    this.retryBatch = null;
    this.draining = true;
    const requests: Observable<unknown>[] = [];
    for (let start = 0; start < this.queue.length;) {
      const { events } = this.batchAt(this.queue, start, MAX_BODY_BYTES);
      start += events.length;
      requests.push(
        this.attempts.sendTelemetry(attemptId, events).pipe(
          tap(() => {
            if (generation === this.generation) this.dropSent(events);
          }),
          // What fails stays queued for the exit flush; the delivery does not wait for retries.
          catchError(() => EMPTY),
        ),
      );
    }
    return concat(...requests).pipe(
      ignoreElements(),
      timeout({ first: DRAIN_TIMEOUT_MS }),
      catchError(() => EMPTY),
      defaultIfEmpty(undefined),
      // What the back did not confirm in time still goes out by beacon/fetch before the delivery
      // is sent, not after it has closed the attempt.
      tap(() => {
        if (generation === this.generation) this.flushOnExit();
      }),
      map(() => undefined),
      finalize(() => {
        if (generation === this.generation) this.draining = false;
      }),
    );
  }

  /** Uses cookie-authenticated sendBeacon; fetch with keepalive is the jsdom/unsupported fallback. */
  flushOnExit(): void {
    if (!this.attemptId || !this.queue.length || typeof navigator === 'undefined') return;
    // What a fallback fetch is already sending is not sent twice.
    const waiting = this.queue.filter(event => !this.exitSending.has(event.seq));
    const batches: Batch[] = [];
    for (let start = 0; start < waiting.length;) {
      const batch = this.batchAt(waiting, start, BEACON_LIMIT_BYTES);
      batches.push(batch);
      start += batch.events.length;
    }
    const endpoint = `${this.apiBaseUrl}/theoretical-challenge/attempts/${this.attemptId}/telemetry`;
    const generation = this.generation;
    const sent: IntegrityEvent[] = [];
    for (const { events, parts } of batches) {
      const body = `{"events":[${parts.join(',')}]}`;
      const payload = new Blob([body], { type: 'application/json' });
      const sentWithBeacon =
        typeof navigator.sendBeacon === 'function' && navigator.sendBeacon(endpoint, payload);
      if (sentWithBeacon) {
        sent.push(...events);
      } else if (typeof fetch === 'function') {
        // HttpGenericService uses cookie credentials; no Authorization header is added by an interceptor.
        // The events leave the queue only when the back answers; a failed fetch keeps them.
        for (const event of events) this.exitSending.add(event.seq);
        void fetch(endpoint, {
          method: 'POST',
          keepalive: true,
          headers: { 'Content-Type': 'application/json' },
          credentials: 'include',
          body,
        })
          .then(response => {
            if (
              generation === this.generation &&
              (response.ok || DISCARDED_STATUSES.has(response.status))
            ) {
              this.dropSent(events);
            }
          })
          .catch(() => undefined)
          .finally(() => {
            for (const event of events) this.exitSending.delete(event.seq);
          });
      }
    }
    this.dropSent(sent);
  }

  /** Takes sent events out of the queue (by seq, which is unique within an attempt). */
  private dropSent(events: readonly IntegrityEvent[]): void {
    if (!events.length) return;
    const sent = new Set(events.map(event => event.seq));
    for (let index = this.queue.length - 1; index >= 0; index--) {
      if (sent.has(this.queue[index].seq)) this.queue.splice(index, 1);
    }
  }

  /**
   * The events from `start` that fit one request: at most BATCH_SIZE and `limitBytes`. Each one
   * is serialized once and the size is added up, so the cost is linear in the queue.
   */
  private batchAt(source: readonly IntegrityEvent[], start: number, limitBytes: number): Batch {
    const batch: Batch = { events: [], parts: [], bytes: BODY_FRAME_BYTES };
    for (let index = start; index < source.length && batch.events.length < BATCH_SIZE; index++) {
      const event = source[index];
      const part = JSON.stringify(transformKeys(event, camelToSnake));
      const bytes = new Blob([part]).size + 1;
      if (batch.events.length && batch.bytes + bytes > limitBytes) break;
      batch.events.push(event);
      batch.parts.push(part);
      batch.bytes += bytes;
    }
    return batch;
  }

  pending(): readonly IntegrityEvent[] {
    return [...this.queue];
  }

  private readonly onVisibilityChange = (): void => {
    const hidden = document.visibilityState === 'hidden';
    this.record(hidden ? 'VISIBILITY_HIDDEN' : 'VISIBILITY_VISIBLE');
    if (hidden) this.flushOnExit();
  };
  private readonly onBlur = (): void => this.record('WINDOW_BLUR');
  private readonly onFocus = (): void => this.record('WINDOW_FOCUS');
  private readonly onPageHide = (): void => this.flushOnExit();
  private readonly onClipboardCopy = (event: ClipboardEvent): void => {
    const target = event.target;
    const field =
      target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement
        ? target
        : document.activeElement instanceof HTMLInputElement ||
            document.activeElement instanceof HTMLTextAreaElement
          ? document.activeElement
          : null;
    const start = field?.selectionStart;
    const end = field?.selectionEnd;
    const text = field
      ? start !== null && start !== undefined && end !== null && end !== undefined && end > start
        ? field.value.slice(start, end)
        : ''
      : (document.getSelection()?.toString() ?? '');
    this.markCopied(text);
  };

  private accept(batch: readonly IntegrityEvent[]): void {
    this.dropSent(batch);
    this.sending = false;
    this.retryBatch = null;
    this.failures = 0;
    if (this.queue.length >= BATCH_SIZE) this.flush();
  }

  private failed(batch: readonly IntegrityEvent[], error: unknown): void {
    this.sending = false;
    // The interceptor turns a problem body into an ApiError, so the status is read from either form.
    const status = httpStatusOf(error) ?? -1;
    if (DISCARDED_STATUSES.has(status)) {
      this.accept(batch);
      return;
    }
    if (status === 429 || RETRYABLE_STATUSES.has(status)) {
      this.retryBatch = [...batch];
      const backoff = Math.min(2 ** this.failures, MAX_BACKOFF_SECONDS);
      this.failures++;
      const seconds = status === 429 ? this.retryAfterSeconds(error) : backoff;
      this.retryTimer?.unsubscribe();
      this.retryTimer = timer(seconds * 1000).subscribe(() => {
        this.retryTimer = null;
        this.flush();
      });
      return;
    }
    // Anything else (403, 413, 422...) will not get better by sending it again.
    this.accept(batch);
  }

  private retryAfterSeconds(error: unknown): number {
    // An ApiError (what the interceptor throws in production) carries no headers: it waits the
    // default; only a raw response, as the service spec builds it, has the Retry-After to read.
    const header = error instanceof HttpErrorResponse ? error.headers.get('Retry-After') : null;
    if (!header) return DEFAULT_RETRY_AFTER_SECONDS;
    const seconds = Number(header);
    if (Number.isFinite(seconds)) return Math.max(0, seconds);
    const date = Date.parse(header);
    return Number.isNaN(date) ? 1 : Math.max(0, (date - Date.now()) / 1000);
  }

  private sequenceKey(attemptId: string): string {
    return `tc.integrity-seq.${attemptId}`;
  }
}
