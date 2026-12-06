import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import {
  catchError,
  EMPTY,
  finalize,
  forkJoin,
  Observable,
  of,
  Subscription,
  switchMap,
  tap,
} from 'rxjs';

import { OrganizationScopedStorageService } from '../../../core/organization/organization-scoped-storage.service';

import { Criterion, toDimensionInputs } from './authoring-criteria';
import { failureAnswer } from './calibration.models';
import { isFinishedJob, isTransientFailure, pollJob } from './job-polling';
import {
  clearPendingJob,
  PendingAuthoringJob,
  pendingJobStorage,
  readPendingJob,
  savePendingJob,
} from './pending-job';
import { hasStaleWeights } from './prompt-parts';
import { authoringErrorCode, blockedUntilOf, RubricAuthoringService } from './rubric-authoring-api';
import {
  AssistFailureCode,
  PreflightResult,
  RubricAssistInput,
  RubricAssistJob,
  RubricBundle,
} from './rubric-authoring.models';

/**
 * Where the prompt dialog is: loading the suggested prompt, editing it, waiting for the AI or
 * holding its proposal (it cannot be closed then), told what is missing, blocked for a while,
 * finished or failed.
 */
export type RequestPhase =
  | 'closed'
  | 'loading'
  | 'edit'
  | 'checking'
  | 'proposing'
  | 'missing'
  | 'blocked'
  | 'ready'
  | 'failed';

/** Why the request stopped, as a key of `calibrationFlow.prompt.failure`. */
export type RequestFailure =
  | AssistFailureCode
  | 'CONNECTION'
  | 'JOB_ACTIVE'
  | 'PREFLIGHT_REQUIRED'
  | 'FORBIDDEN'
  | 'NOT_ENABLED'
  | 'UNKNOWN';

/**
 * The prompt names weights that are not those of the criteria: `loaded` when a saved text was
 * opened with them, `send` when the teacher tried to send it.
 */
export type WeightsWarning = 'loaded' | 'send';

/** What the request needs from the flow. */
export interface RequestInput {
  courseId: string;
  rubricName: string;
  criteria: Criterion[];
  caseCount: number;
  templateId: string;
}

/**
 * The platform AI request of the "Con IA de la plataforma" mode, behind the prompt dialog: the
 * suggested prompt, the cheap check of each criterion (preflight) and, when it is enough, the
 * proposal of levels and cases. The running job is kept in this browser so the teacher can leave
 * and resume it from the hub.
 */
@Injectable()
export class PlatformAiRequest {
  private readonly api = inject(RubricAuthoringService);
  private readonly storage = pendingJobStorage(inject(OrganizationScopedStorageService));
  private running: Subscription | null = null;
  /** The suggestion being asked for: its answer is dropped if the dialog closes or opens again. */
  private regeneration: Subscription | null = null;
  private input: RequestInput | null = null;

  readonly phase = signal<RequestPhase>('closed');
  readonly prompt = signal('');
  readonly attemptsUsed = signal(0);
  readonly missing = signal<{ key: string; reason: string }[]>([]);
  readonly blockedUntil = signal<number | null>(null);
  readonly failure = signal<RequestFailure | null>(null);
  readonly sentAt = signal<number | null>(null);
  /** The bundle the AI proposed, once `ready`. */
  readonly proposal = signal<RubricBundle | null>(null);
  /** Why the text is under a weights warning, or null. */
  readonly weightsWarning = signal<WeightsWarning | null>(null);
  /** The text on display is the prompt saved for the base rubric. */
  readonly preloaded = signal(false);
  readonly regenerating = signal(false);
  readonly regenerateFailed = signal(false);

  /**
   * The dialog can be closed except while the AI works or its proposal waits to be reviewed: that
   * answer cost the course AI budget, so it is not dropped with a click outside.
   */
  readonly closable = computed(() => !['checking', 'proposing', 'ready'].includes(this.phase()));

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.running?.unsubscribe();
      this.regeneration?.unsubscribe();
    });
  }

  /**
   * Opens the dialog with the attempts already used and a prompt: `initial` when the flow already
   * has one (the text written before, or the last prompt saved for the base rubric), else the one
   * the server suggests. A text whose weights are not those of the criteria is kept, with a warning
   * that offers to regenerate it: it is never replaced without asking.
   *
   * @param preloaded `initial` is the prompt saved for the base rubric, not one typed here
   */
  open(input: RequestInput, initial: string | null = null, preloaded = false): void {
    this.regeneration?.unsubscribe();
    this.input = input;
    this.failure.set(null);
    this.missing.set([]);
    this.resetWarning();
    this.phase.set('loading');
    const dimensions = toDimensionInputs(input.criteria);
    const text = initial?.trim() ? initial : null;
    this.run(
      forkJoin({
        preview: text
          ? of(null)
          : this.api.previewPrompt(input.courseId, dimensions, input.caseCount),
        lock: this.api.lock().pipe(catchError(() => of(null))),
      }).pipe(
        tap(({ preview, lock }) => {
          this.prompt.set(text ?? preview?.user_prompt ?? '');
          this.preloaded.set(!!text && preloaded);
          if (text && hasStaleWeights(text, input.criteria)) this.weightsWarning.set('loaded');
          this.attemptsUsed.set(lock?.attempts_used ?? 0);
          const until = lock?.blocked && lock.blocked_until ? Date.parse(lock.blocked_until) : null;
          this.blockedUntil.set(until);
          this.phase.set(until && until > Date.now() ? 'blocked' : 'edit');
        }),
        catchError((failure: unknown) => this.fail(failure)),
      ),
    );
  }

  setPrompt(text: string): void {
    this.prompt.set(text);
    // The teacher changed the text: the warning about it is checked again when it is sent.
    if (this.weightsWarning() === 'send') this.weightsWarning.set(null);
  }

  /** Keeps the text with its weights and hides the warning; it is checked again on send. */
  keepText(): void {
    this.resetWarning();
  }

  /**
   * Replaces the text with the one the server suggests for the current criteria, because the
   * teacher asked for it. A failure keeps the text as it was and says so.
   */
  regenerate(): void {
    const input = this.input;
    if (!input || this.regenerating() || this.phase() !== 'edit') return;
    this.regenerating.set(true);
    this.regenerateFailed.set(false);
    // error-toast-exempt: the warning callout says the text could not be regenerated and stays as it was.
    this.regeneration = this.api
      .previewPrompt(input.courseId, toDimensionInputs(input.criteria), input.caseCount)
      .pipe(finalize(() => this.regenerating.set(false)))
      .subscribe({
        next: preview => {
          if (this.phase() !== 'edit') return;
          this.prompt.set(preview.user_prompt);
          this.preloaded.set(false);
          this.resetWarning();
        },
        error: () => this.regenerateFailed.set(true),
      });
  }

  private resetWarning(): void {
    this.weightsWarning.set(null);
    this.regenerateFailed.set(false);
  }

  /** Back to the editable prompt after "missing", or once the block is over. */
  backToEdit(): void {
    this.failure.set(null);
    this.phase.set('edit');
  }

  close(): void {
    if (!this.closable()) return;
    this.running?.unsubscribe();
    this.regeneration?.unsubscribe();
    this.phase.set('closed');
  }

  /** The teacher took the proposal: only now is there nothing left to resume. */
  finish(): void {
    if (this.input) clearPendingJob(this.input.courseId, this.storage);
    this.phase.set('closed');
  }

  /** Follows again the job of this dialog after losing the connection with the server. */
  keepWaiting(): void {
    const courseId = this.input?.courseId;
    if (!courseId || !this.resume(courseId)) this.backToEdit();
  }

  /** @returns whether leaving now loses nothing: the job is kept in this browser to resume it */
  canResumeLater(): boolean {
    const courseId = this.input?.courseId;
    return (
      ['checking', 'proposing', 'ready'].includes(this.phase()) &&
      !!courseId &&
      !!readPendingJob(courseId, this.storage)
    );
  }

  /**
   * Sends the prompt: first the check of each criterion, then, if it is enough, the proposal. A
   * text that names other weights than the criteria is held with a warning, unless `anyway`.
   */
  send(anyway = false): void {
    const input = this.input;
    if (!input || !this.prompt().trim() || this.regenerating()) return;
    if (!anyway && hasStaleWeights(this.prompt(), input.criteria)) {
      this.regenerateFailed.set(false);
      this.weightsWarning.set('send');
      return;
    }
    this.resetWarning();
    const body: RubricAssistInput = {
      user_prompt: this.prompt().trim(),
      dimensions: toDimensionInputs(input.criteria),
      case_count: input.caseCount,
    };
    this.failure.set(null);
    this.phase.set('checking');
    this.sentAt.set(Date.now());
    const previous = readPendingJob(input.courseId, this.storage);
    const sameRequest =
      previous?.kind === 'preflight' &&
      !previous.id &&
      JSON.stringify({
        user_prompt: previous.userPrompt,
        dimensions: toDimensionInputs(previous.criteria),
        case_count: previous.caseCount,
      }) === JSON.stringify(body);
    const key = sameRequest ? previous.idempotencyKey! : crypto.randomUUID();
    this.remember(input, 'preflight', undefined, undefined, key);
    this.run(this.submitPreflight(input, body, key));
  }

  /** Picks up a request left running in this browser (after leaving or reloading). */
  resume(courseId: string): PendingAuthoringJob | null {
    const pending = readPendingJob(courseId, this.storage);
    if (!pending) return null;
    this.input = {
      courseId,
      rubricName: pending.rubricName,
      criteria: pending.criteria,
      caseCount: pending.caseCount,
      templateId: pending.templateId,
    };
    this.failure.set(null);
    this.resetWarning();
    // The request was sent as it is: it goes on with its own text, never regenerated in silence.
    this.prompt.set(pending.userPrompt);
    this.preloaded.set(false);
    this.sentAt.set(pending.startedAt);
    const body: RubricAssistInput = {
      user_prompt: pending.userPrompt,
      dimensions: toDimensionInputs(pending.criteria),
      case_count: pending.caseCount,
    };
    if (pending.kind === 'preflight') {
      this.phase.set('checking');
      this.run(
        pending.id
          ? this.followPreflight(this.input, body, pending.id)
          : this.submitPreflight(this.input, body, pending.idempotencyKey!),
      );
    } else {
      this.phase.set('proposing');
      this.run(
        pending.id
          ? this.followProposal(courseId, pending.id)
          : this.submitProposal(this.input, body, pending.preflightId!, pending.idempotencyKey!),
      );
    }
    return pending;
  }

  private submitPreflight(
    input: RequestInput,
    body: RubricAssistInput,
    key: string,
  ): Observable<never> {
    return this.api.requestPreflight(body, key).pipe(
      tap(job => this.remember(input, 'preflight', job.id, undefined, key)),
      switchMap(job => this.followPreflight(input, body, job.id)),
      catchError((failure: unknown) => this.failFollowing(failure)),
    );
  }

  private followPreflight(
    input: RequestInput,
    body: RubricAssistInput,
    id: string,
  ): Observable<never> {
    return pollJob(() => this.api.preflight(id)).pipe(
      switchMap(job => {
        if (!isFinishedJob(job.status)) return EMPTY;
        if (job.status === 'FAILED') return this.jobFailed(input.courseId, job);
        if (job.result?.sufficient) return this.propose(input, body, job.id);
        return this.insufficient(input.courseId, job);
      }),
      catchError((failure: unknown) => this.failFollowing(failure)),
    );
  }

  private propose(
    input: RequestInput,
    body: RubricAssistInput,
    preflightId: string,
  ): Observable<never> {
    this.phase.set('proposing');
    const key = crypto.randomUUID();
    this.remember(input, 'proposal', undefined, preflightId, key);
    return this.submitProposal(input, body, preflightId, key);
  }

  private submitProposal(
    input: RequestInput,
    body: RubricAssistInput,
    preflightId: string,
    key: string,
  ): Observable<never> {
    return this.api.requestProposal({ ...body, preflight_id: preflightId }, key).pipe(
      tap(job => this.remember(input, 'proposal', job.id, preflightId, key)),
      switchMap(job => this.followProposal(input.courseId, job.id)),
      catchError((failure: unknown) => this.failFollowing(failure)),
    );
  }

  private followProposal(courseId: string, id: string): Observable<never> {
    return pollJob(() => this.api.proposal(id)).pipe(
      switchMap(job => {
        if (!isFinishedJob(job.status)) return EMPTY;
        if (job.status === 'FAILED' || !job.result) return this.jobFailed(courseId, job);
        // The job stays on record until `finish()`: a reload here finds the proposal again.
        this.proposal.set(job.result);
        this.attemptsUsed.set(0);
        this.phase.set('ready');
        return EMPTY;
      }),
      catchError((failure: unknown) => this.failFollowing(failure)),
    );
  }

  private insufficient(courseId: string, job: RubricAssistJob<PreflightResult>): Observable<never> {
    clearPendingJob(courseId, this.storage);
    this.missing.set(
      (job.result?.missing ?? []).map(item => ({ key: item.dimension_key, reason: item.reason })),
    );
    return this.api.lock().pipe(
      catchError(() => of(null)),
      tap(lock => {
        this.attemptsUsed.set(lock?.attempts_used ?? this.attemptsUsed() + 1);
        const until = lock?.blocked && lock.blocked_until ? Date.parse(lock.blocked_until) : null;
        this.blockedUntil.set(until);
        this.phase.set(until && until > Date.now() ? 'blocked' : 'missing');
      }),
      switchMap(() => EMPTY),
    );
  }

  private jobFailed(courseId: string, job: RubricAssistJob<unknown>): Observable<never> {
    clearPendingJob(courseId, this.storage);
    this.failure.set(job.failure_code ?? 'UNKNOWN');
    this.phase.set('failed');
    return EMPTY;
  }

  /**
   * A job on record failed to be followed. It is forgotten only when the server spoke about it: a
   * lost connection or a job still active leave it there, because the record is the only way back
   * to it (the server cannot list the active request yet, pending P4).
   */
  private failFollowing(failure: unknown): Observable<never> {
    const keep =
      isTransientFailure(failure) || authoringErrorCode(failure) === 'AUTHORING_JOB_ACTIVE';
    if (!keep && this.input) clearPendingJob(this.input.courseId, this.storage);
    if (isTransientFailure(failure) && !isBlocked(failure)) {
      this.failure.set('CONNECTION');
      this.phase.set('failed');
      return EMPTY;
    }
    return this.fail(failure);
  }

  /** A request that created nothing failed: any job on record is another one, and stays. */
  private fail(failure: unknown): Observable<never> {
    const code = authoringErrorCode(failure);
    if (code === 'EVALUATION_AUTHORING_BLOCKED') {
      this.blockedUntil.set(blockedUntilOf(failure, Date.now()));
      this.phase.set('blocked');
      return EMPTY;
    }
    this.failure.set(
      code === 'AUTHORING_JOB_ACTIVE'
        ? 'JOB_ACTIVE'
        : code === 'AUTHORING_PREFLIGHT_REQUIRED'
          ? 'PREFLIGHT_REQUIRED'
          : failureStatus(failure),
    );
    this.phase.set('failed');
    return EMPTY;
  }

  private remember(
    input: RequestInput,
    kind: PendingAuthoringJob['kind'],
    id: string | undefined,
    preflightId?: string,
    idempotencyKey?: string,
  ): void {
    savePendingJob(
      input.courseId,
      {
        kind,
        id,
        preflightId,
        idempotencyKey,
        rubricName: input.rubricName,
        caseCount: input.caseCount,
        userPrompt: this.prompt().trim(),
        criteria: input.criteria,
        templateId: input.templateId,
        startedAt: this.sentAt() ?? Date.now(),
      },
      this.storage,
    );
  }

  private run(work: Observable<unknown>): void {
    this.running?.unsubscribe();
    this.running = work.subscribe();
  }
}

const isBlocked = (failure: unknown): boolean =>
  authoringErrorCode(failure) === 'EVALUATION_AUTHORING_BLOCKED';

function failureStatus(failure: unknown): RequestFailure {
  const status = failureAnswer(failure)?.status;
  if (status === 403) return 'FORBIDDEN';
  if (status === 404) return 'NOT_ENABLED';
  return 'UNKNOWN';
}
