import { HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, Signal, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, finalize, takeUntil, timer } from 'rxjs';

import { onSessionReset } from '../../../core/auth/session-reset';
import { errorBody, errorCode, errorStatus } from '../../../core/http';
import { AssistantKeyFacade, AssistantKeyFeedback, errorFeedbackOf } from './assistant-key.facade';
import {
  AssistantKeyItem,
  ChatGptCodexDeviceAuthorization,
  ChatGptCodexPoll,
} from './assistant-key.models';
import { AssistantKeyService } from './assistant-key.service';

/** Step of the device login the card renders. */
export type ChatGptCodexLoginPhase =
  'idle' | 'starting' | 'waiting' | 'connected' | 'expired' | 'error';

const CODEX_ERRORS = 'profile.assistantKey.codex.errors';
const NETWORK_ERROR = 'profile.assistantKey.feedback.errors.network';
const POLL_MAX_FAILURES = 3;
const MAX_INTERVAL_MS = 60_000;
const DEFAULT_EXPIRY_MS = 15 * 60 * 1000;
const MIN_TRUSTED_EXPIRY_MS = 60 * 1000;
const MINUTE_SECONDS = 60;

/**
 * Device login of the student's ChatGPT account (Codex). The backend answers a code and a page;
 * this facade polls them until the account is connected, and tells every outcome as a dictionary
 * key. The login handle lives only in this object while the attempt runs: it never reaches a
 * public signal, a log, the storage or a URL.
 */
@Injectable()
export class ChatGptCodexLoginFacade {
  private readonly service = inject(AssistantKeyService);
  private readonly keys = inject(AssistantKeyFacade);
  private readonly destroyRef = inject(DestroyRef);

  private readonly phaseSignal = signal<ChatGptCodexLoginPhase>('idle');
  private readonly userCodeSignal = signal<string | null>(null);
  private readonly verificationUriSignal = signal<string | null>(null);
  private readonly expiresAtSignal = signal<string | null>(null);
  private readonly errorSignal = signal<AssistantKeyFeedback | null>(null);
  private readonly connectedKeySignal = signal<AssistantKeyItem | null>(null);

  /** Opaque, single use: kept in memory only, never in a signal, log, storage or URL. */
  private handle: string | null = null;
  private intervalMs = 0;
  private expiresAtMs = 0;
  private failures = 0;
  private inFlight = false;
  /** Emits to end every timer and request of the attempt in flight. */
  private stop$ = new Subject<void>();

  readonly phase: Signal<ChatGptCodexLoginPhase> = this.phaseSignal.asReadonly();
  /** Only in `waiting`. */
  readonly userCode: Signal<string | null> = this.userCodeSignal.asReadonly();
  /** Only in `waiting`. */
  readonly verificationUri: Signal<string | null> = this.verificationUriSignal.asReadonly();
  /** ISO, only in `waiting`. */
  readonly expiresAt: Signal<string | null> = this.expiresAtSignal.asReadonly();
  /** Only in `error` and `expired`, always with `tone: 'danger'`. */
  readonly error: Signal<AssistantKeyFeedback | null> = this.errorSignal.asReadonly();
  /** Only in `connected`. */
  readonly connectedKey: Signal<AssistantKeyItem | null> = this.connectedKeySignal.asReadonly();

  constructor() {
    const unregister = onSessionReset(() => this.cancel());
    this.destroyRef.onDestroy(() => {
      unregister();
      this.cancel();
    });
  }

  /** Starts the login with the consent version of the loaded overview. */
  start(): void {
    const phase = this.phaseSignal();
    if (phase === 'starting' || phase === 'waiting') return;
    const consentVersion = this.keys.overview()?.consentVersion;
    if (!consentVersion) {
      this.fail({ key: `${CODEX_ERRORS}.generic` });
      return;
    }
    this.halt();
    this.errorSignal.set(null);
    this.connectedKeySignal.set(null);
    this.phaseSignal.set('starting');
    this.service
      .startCodexLogin(consentVersion)
      .pipe(takeUntil(this.stop$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: authorization => this.onStarted(authorization),
        error: (error: unknown) => this.fail(this.startError(error)),
      });
  }

  /** Any phase back to `idle`: the backend has no endpoint to cancel, so nothing is called. */
  cancel(): void {
    this.halt();
    this.errorSignal.set(null);
    this.connectedKeySignal.set(null);
    this.phaseSignal.set('idle');
  }

  /** Starts again after `error` or `expired`; a no-op in any other phase. */
  retry(): void {
    const phase = this.phaseSignal();
    if (phase !== 'error' && phase !== 'expired') return;
    this.start();
  }

  /** Back to `idle` after the success, so the card offers the login again. */
  dismiss(): void {
    if (this.phaseSignal() !== 'connected') return;
    this.cancel();
  }

  private onStarted(authorization: ChatGptCodexDeviceAuthorization): void {
    if (!authorization.verificationUri.startsWith('https://')) {
      this.fail({ key: `${CODEX_ERRORS}.generic` });
      return;
    }
    // The server clock may differ from this one: a code that looks expired or about to expire the
    // moment it arrives gets the default lifetime from now, and the 410 of the poll has the last word.
    const parsed = Date.parse(authorization.expiresAt);
    const remaining = parsed - Date.now();
    this.expiresAtMs =
      Number.isNaN(parsed) || remaining < MIN_TRUSTED_EXPIRY_MS
        ? Date.now() + DEFAULT_EXPIRY_MS
        : parsed;
    this.expiresAtSignal.set(new Date(this.expiresAtMs).toISOString());
    this.handle = authorization.loginHandle;
    this.userCodeSignal.set(authorization.userCode);
    this.verificationUriSignal.set(authorization.verificationUri);
    this.intervalMs = Math.max(1, authorization.intervalSeconds) * 1000;
    this.failures = 0;
    this.phaseSignal.set('waiting');
    this.scheduleExpiry(this.expiresAtMs - Date.now());
    this.schedulePoll(this.intervalMs);
  }

  /** One request at a time: a tick with a poll in flight does nothing, its answer reschedules. */
  private poll(): void {
    if (this.phaseSignal() !== 'waiting') return;
    if (this.inFlight || this.handle === null) return;
    this.inFlight = true;
    this.service
      .pollCodexLogin(this.handle)
      .pipe(
        takeUntil(this.stop$),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => (this.inFlight = false)),
      )
      .subscribe({
        next: (poll: ChatGptCodexPoll) => {
          if (poll.status === 'CONNECTED') {
            this.connect(poll.key ?? null);
            return;
          }
          this.failures = 0;
          this.schedulePoll(this.intervalMs);
        },
        error: (error: unknown) => this.onPollFailed(error),
      });
  }

  private onPollFailed(error: unknown): void {
    const status = errorStatus(error);
    if (status === 410) {
      this.expire();
      return;
    }
    if (status === 429) {
      this.intervalMs = Math.min(this.intervalMs * 2, MAX_INTERVAL_MS);
      this.schedulePoll(this.intervalMs);
      return;
    }
    if (status === 0 || status >= 500) {
      this.failures++;
      if (this.failures >= POLL_MAX_FAILURES) {
        this.fail({ key: `${CODEX_ERRORS}.pollFailed` });
        return;
      }
      this.schedulePoll(this.intervalMs);
      return;
    }
    this.fail({ key: `${CODEX_ERRORS}.generic` });
  }

  private connect(key: AssistantKeyItem | null): void {
    this.halt();
    this.connectedKeySignal.set(key);
    this.phaseSignal.set('connected');
    this.keys.load();
    this.keys.loadCourses();
  }

  private expire(): void {
    this.halt();
    this.phaseSignal.set('expired');
    this.errorSignal.set({ tone: 'danger', key: `${CODEX_ERRORS}.expired` });
  }

  private fail(feedback: Pick<AssistantKeyFeedback, 'key' | 'params'>): void {
    this.halt();
    this.phaseSignal.set('error');
    this.errorSignal.set({ tone: 'danger', ...feedback });
  }

  private schedulePoll(ms: number): void {
    timer(ms)
      .pipe(takeUntil(this.stop$))
      // error-toast-exempt: poll() counts its own failures in onPollFailed (error/expired state).
      .subscribe(() => this.poll());
  }

  private scheduleExpiry(ms: number): void {
    timer(Math.max(0, ms))
      .pipe(takeUntil(this.stop$))
      .subscribe(() => this.expire());
  }

  /** Stops timers and request of the attempt and forgets the handle, code, page and expiry. */
  private halt(): void {
    this.stop$.next();
    this.stop$.complete();
    this.stop$ = new Subject<void>();
    this.inFlight = false;
    this.failures = 0;
    this.handle = null;
    this.userCodeSignal.set(null);
    this.verificationUriSignal.set(null);
    this.expiresAtSignal.set(null);
  }

  /** Failure of the start, told by its status first and by its `code`/`reason` after. */
  private startError(error: unknown): Pick<AssistantKeyFeedback, 'key' | 'params'> {
    const status = errorStatus(error);
    const code = errorCode(error);
    if (status === 0) return { key: NETWORK_ERROR };
    if (status === 429 || code === 'LLM_STUDENT_KEY_RATE_LIMITED') {
      const seconds = retryAfterOf(error);
      if (seconds === null) return { key: `${CODEX_ERRORS}.inProgress.unknown` };
      return seconds < MINUTE_SECONDS
        ? { key: `${CODEX_ERRORS}.inProgress.seconds`, params: { count: seconds } }
        : {
            key: `${CODEX_ERRORS}.inProgress.minutes`,
            params: { count: Math.ceil(seconds / MINUTE_SECONDS) },
          };
    }
    if (status >= 500) return { key: `${CODEX_ERRORS}.startFailed` };
    // Only a 422 carries a reason about the key (consent, format); any other 4xx is not about "saving".
    if (status === 422) return errorFeedbackOf(error, 'save');
    return { key: `${CODEX_ERRORS}.generic` };
  }
}

/** Seconds the server asks to wait, from the body or the `Retry-After` header. */
function retryAfterOf(error: unknown): number | null {
  const body = errorBody(error);
  const header = error instanceof HttpErrorResponse ? error.headers?.get('Retry-After') : null;
  for (const value of [body?.['retryAfter'], body?.['retry_after'], header]) {
    const seconds = Number(value);
    if (value != null && Number.isFinite(seconds) && seconds > 0) return Math.ceil(seconds);
  }
  return null;
}
