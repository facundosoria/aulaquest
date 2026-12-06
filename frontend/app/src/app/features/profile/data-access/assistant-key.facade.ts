import { HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subject, finalize, switchMap, takeUntil } from 'rxjs';

import { onSessionReset } from '../../../core/auth/session-reset';
import {
  errorBody,
  errorCode,
  errorReason,
  errorStatus,
  isStudentKeyReason,
} from '../../../core/http';
import { retentionClassOf, RetentionClass } from '../../../core/models/llm-retention.model';
import { CoursesService } from '../../courses/data-access/courses.service';
import { ASSISTANT_KEY_COURSES_CHUNK, AssistantKeyService } from './assistant-key.service';
import {
  ASSISTANT_KEY_ERROR_REASONS,
  ASSISTANT_KEY_FIELD_CODES,
  AssistantKeyCourse,
  AssistantKeyCourseView,
  AssistantKeyItem,
  AssistantKeyOverview,
} from './assistant-key.models';

export type AssistantKeyLoadStatus = 'loading' | 'ready' | 'unavailable' | 'error';
export type AssistantKeyOperation = 'save' | 'test' | 'remove' | 'reorder';
export type AssistantKeyCoursesStatus = 'loading' | 'ready' | 'error';

/** What the last operation told the person: a dictionary key, never raw backend text. */
export interface AssistantKeyFeedback {
  readonly tone: 'success' | 'danger';
  readonly key: string;
  readonly params?: Readonly<Record<string, string | number>>;
}

/** A course of the student, with the name the courses service gives it. */
export interface AssistantKeyCourseRow extends AssistantKeyCourse {
  /** `null` while the courses service did not name it. */
  readonly name: string | null;
}

/** What a format error names: the provider and, when the backend validates it, its prefix. */
export interface AssistantKeyFormatContext {
  readonly provider: string;
  readonly prefix: string | null;
}

const FEEDBACK_ROOT = 'profile.assistantKey.feedback';
const ERRORS = `${FEEDBACK_ROOT}.errors`;
const MINUTE_SECONDS = 60;

/**
 * State of the student's "Mi key de IA" screen. It holds the stored keys (masked), the view of
 * which key each course uses and the outcome of each operation, and nothing else: the typed key
 * goes through the methods straight to the request and is never kept here, in a signal or in a log.
 */
@Injectable({ providedIn: 'root' })
export class AssistantKeyFacade {
  private readonly service = inject(AssistantKeyService);
  private readonly courseService = inject(CoursesService);
  private readonly destroyRef = inject(DestroyRef);

  /** Emits when the signed-in person leaves, so every request of the previous session stops. */
  private readonly sessionReset$ = new Subject<void>();
  /** Emits when a newer read of the summary starts or a mutation makes the one in flight stale. */
  private readonly overviewReads$ = new Subject<void>();
  /** Same as {@link overviewReads$}, for the course view. */
  private readonly courseReads$ = new Subject<void>();

  constructor() {
    const unregister = onSessionReset(() => this.reset());
    this.destroyRef.onDestroy(() => {
      unregister();
      this.sessionReset$.complete();
      this.overviewReads$.complete();
      this.courseReads$.complete();
    });
  }

  readonly status = signal<AssistantKeyLoadStatus>('loading');
  readonly overview = signal<AssistantKeyOverview | null>(null);
  readonly busy = signal<AssistantKeyOperation | null>(null);
  readonly feedback = signal<AssistantKeyFeedback | null>(null);
  /** A quiet refresh failed: the data on screen stays and the screen offers to read it again. */
  readonly refreshFailed = signal(false);

  readonly coursesStatus = signal<AssistantKeyCoursesStatus>('loading');
  private readonly courseView = signal<AssistantKeyCourseView | null>(null);
  private readonly courseNames = signal<Readonly<Record<string, string>>>({});
  private courseIds: readonly string[] = [];
  /**
   * Courses a save or test sends: the chunk (at most 30, the server's limit per request) that
   * admits the provider; the first chunk when the overview did not tie it to one.
   */
  private scopeOf(provider: string): readonly string[] {
    return (
      this.overview()?.courseScopes?.[provider] ??
      this.courseIds.slice(0, ASSISTANT_KEY_COURSES_CHUNK)
    );
  }
  /** Quiet reads started by the operation in flight: busy ends only after all of them settle. */
  private pendingRefreshes = 0;
  private operationFinished = false;

  /** Every provider the organization admits (the catalog). */
  readonly providers = computed(() => this.overview()?.admittedProviders ?? []);
  /** Stored keys, primary first. */
  readonly keys = computed(() => this.overview()?.keys ?? []);

  /**
   * Providers a key can be loaded for: the ones some course of the student admits. Empty while
   * the course view is not ready, so nothing is offered that a course would skip.
   */
  readonly offeredProviders = computed(() => {
    const offered = this.courseView()?.offeredProviders;
    return offered ? this.providers().filter(item => offered.includes(item.provider)) : [];
  });

  readonly courses = computed<readonly AssistantKeyCourseRow[]>(() => {
    const names = this.courseNames();
    return (this.courseView()?.courses ?? []).map(course => ({
      ...course,
      name: names[course.courseId] ?? null,
    }));
  });

  /** Stored key of a provider, if any. */
  keyOf(provider: string): AssistantKeyItem | undefined {
    return this.keys().find(item => item.provider === provider);
  }

  /**
   * Label the backend gives a provider (the admitted list first, then the stored key), or its id
   * while neither names it. Providers are dynamic, so nothing here knows their names.
   */
  labelOf(provider: string): string {
    const admitted = this.providers().find(item => item.provider === provider);
    const named = [admitted?.label, admitted?.providerLabel, this.keyOf(provider)?.providerLabel];
    return named.find(name => name !== undefined && name.trim() !== '') ?? provider;
  }

  /** Prefix the key of a provider must start with; `null` when the backend does not validate it. */
  prefixOf(provider: string): string | null {
    const prefix = this.providers().find(item => item.provider === provider)?.keyPrefix;
    return prefix !== undefined && prefix !== '' ? prefix : null;
  }

  /** Retention of what a provider receives; an unknown or missing value is the least favorable. */
  retentionOf(provider: string): RetentionClass {
    return retentionClassOf(
      this.providers().find(item => item.provider === provider)?.retentionClass,
    );
  }

  /** Whether the provider of a stored key is still offered by the organization. */
  isKeyOffered(provider: string): boolean {
    return this.keyOf(provider)?.offered !== false;
  }

  /** Whether a course of the student admits the provider, so its key can be loaded or replaced. */
  isOffered(provider: string): boolean {
    return this.courseView()?.offeredProviders.includes(provider) ?? false;
  }

  private hasLoaded = false;

  /** Back to the initial state, so the next person on this tab never sees the previous one's keys. */
  private reset(): void {
    this.sessionReset$.next();
    this.overviewReads$.next();
    this.courseReads$.next();
    this.pendingRefreshes = 0;
    this.operationFinished = false;
    this.hasLoaded = false;
    this.courseIds = [];
    this.status.set('loading');
    this.overview.set(null);
    this.busy.set(null);
    this.feedback.set(null);
    this.refreshFailed.set(false);
    this.coursesStatus.set('loading');
    this.courseView.set(null);
    this.courseNames.set({});
  }

  ensureLoaded(): void {
    if (!this.hasLoaded) this.load();
  }

  load(): void {
    this.hasLoaded = true;
    this.status.set('loading');
    this.refreshFailed.set(false);
    this.overviewReads$.next();
    this.service
      .load(this.courseIds)
      .pipe(
        takeUntil(this.sessionReset$),
        takeUntil(this.overviewReads$),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: overview => {
          this.overview.set(withOrderedKeys(overview));
          this.status.set('ready');
        },
        error: (error: unknown) =>
          this.status.set(errorStatus(error) === 404 ? 'unavailable' : 'error'),
      });
  }

  /** Loads the courses the student is enrolled in and which key each one would use. */
  loadCourses(): void {
    this.coursesStatus.set('loading');
    this.courseReads$.next();
    this.courseService
      .getMyCohorts('ACTIVE', 100, { quiet: true })
      .pipe(
        switchMap(cohorts => {
          const known = this.courseIds.join();
          this.courseIds = cohorts.map(cohort => cohort.id);
          // The overview was asked before the courses were known, so it lacks their catalog providers.
          if (this.hasLoaded && this.courseIds.length > 0 && this.courseIds.join() !== known) {
            this.refreshOverview();
          }
          this.courseNames.set(
            Object.fromEntries(cohorts.map(cohort => [cohort.id, cohort.courseBaseName])),
          );
          return this.service.courses(this.courseIds);
        }),
        takeUntil(this.sessionReset$),
        takeUntil(this.courseReads$),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: view => {
          this.courseView.set(view);
          this.coursesStatus.set('ready');
        },
        error: () => this.coursesStatus.set('error'),
      });
  }

  /**
   * Stores or rotates a key. The caller clears its input right after calling: the key lives only
   * in the request.
   */
  save(provider: string, apiKey: string, consentAccepted: boolean): void {
    const overview = this.overview();
    if (!overview || !consentAccepted || !apiKey.trim() || this.busy()) return;
    const prefix = this.prefixOf(provider);
    if (prefix && !apiKey.trim().startsWith(prefix)) {
      this.feedback.set({
        tone: 'danger',
        key: `${ERRORS}.STUDENT_KEY_FORMAT_PREFIX`,
        params: { provider: this.labelOf(provider), prefix },
      });
      return;
    }
    const rotating = this.keyOf(provider) !== undefined;
    this.run(
      'save',
      this.service.save(provider, apiKey, overview.consentVersion, this.scopeOf(provider)),
      item => {
        this.replaceKey(item);
        this.feedback.set({
          tone: 'success',
          key: `${FEEDBACK_ROOT}.${rotating ? 'rotated' : 'saved'}`,
        });
        this.refreshCoursesAfterMutation();
      },
      this.refreshOverviewOn(404),
      provider,
    );
  }

  /**
   * Tests the typed key, or the stored one when `apiKey` is empty. Either answer may change which
   * key the tutor uses, so the summary and the course view are read again after both.
   */
  test(provider: string, apiKey: string): void {
    if (this.busy()) return;
    const typed = apiKey.trim() ? apiKey : undefined;
    this.run(
      'test',
      this.service.test(provider, typed, this.scopeOf(provider)),
      result => {
        this.feedback.set({
          tone: 'success',
          key: `${FEEDBACK_ROOT}.tested`,
          params: { latency: result.latencyMs ?? 0 },
        });
        this.refreshAfterTest();
      },
      () => this.refreshAfterTest(),
      provider,
    );
  }

  /** A test does not answer the new key state, so both views are read again without a spinner. */
  private refreshAfterTest(): void {
    this.refreshOverview();
    this.refreshCoursesAfterMutation();
  }

  remove(provider: string): void {
    if (this.busy()) return;
    this.run(
      'remove',
      this.service.remove(provider),
      () => {
        // The server promotes the backup to primary when the primary goes.
        this.overview.update(current =>
          current
            ? {
                ...current,
                keys: current.keys
                  .filter(item => item.provider !== provider)
                  .map((item, index) => ({ ...item, priority: index === 0 ? 1 : 2 })),
              }
            : current,
        );
        this.feedback.set({ tone: 'success', key: `${FEEDBACK_ROOT}.removed` });
        this.refreshCoursesAfterMutation();
      },
      this.refreshOverviewOn(404),
    );
  }

  /**
   * Sets the order of the stored keys, primary first. The answer carries the keys already
   * ordered, so nothing is reloaded.
   */
  reorder(providers: readonly string[]): void {
    if (this.busy() || providers.length < 2) return;
    this.run(
      'reorder',
      this.service.reorder(providers),
      overview => {
        this.overview.update(current =>
          current ? { ...current, keys: withOrderedKeys(overview).keys } : current,
        );
        this.feedback.set({ tone: 'success', key: `${FEEDBACK_ROOT}.reordered` });
        this.refreshCoursesAfterMutation();
      },
      this.refreshOverviewOn(404, 422),
    );
  }

  dismissFeedback(): void {
    this.feedback.set(null);
  }

  private run<T>(
    operation: AssistantKeyOperation,
    request: Observable<T>,
    onDone: (value: T) => void,
    onFailed?: (error: unknown) => void,
    provider?: string,
  ): void {
    this.operationFinished = false;
    this.busy.set(operation);
    this.feedback.set(null);
    this.refreshFailed.set(false);
    request.pipe(takeUntil(this.sessionReset$), takeUntilDestroyed(this.destroyRef)).subscribe({
      next: value => {
        // A mutation that succeeded wins over any read started before it.
        this.overviewReads$.next();
        this.courseReads$.next();
        if (this.overview() !== null) this.status.set('ready');
        onDone(value);
        this.settleOperation();
      },
      error: (error: unknown) => {
        this.feedback.set({
          tone: 'danger',
          ...errorFeedbackOf(error, operation, this.formatContextOf(provider)),
        });
        onFailed?.(error);
        this.settleOperation();
      },
    });
  }

  /** Name and prefix of the provider an operation is about, to word a format error. */
  private formatContextOf(provider: string | undefined): AssistantKeyFormatContext | undefined {
    return provider
      ? { provider: this.labelOf(provider), prefix: this.prefixOf(provider) }
      : undefined;
  }

  /** The operation ends once every quiet read it started has settled, so the next one is serialized. */
  private settleOperation(): void {
    this.operationFinished = true;
    if (this.pendingRefreshes === 0) this.busy.set(null);
  }

  private endRefresh(): void {
    this.pendingRefreshes--;
    if (this.operationFinished && this.pendingRefreshes === 0 && this.busy() !== null) {
      this.busy.set(null);
    }
  }

  /** The list on screen no longer matches the server: read the keys again, quietly. */
  private refreshOverviewOn(...statuses: number[]): (error: unknown) => void {
    return (error: unknown): void => {
      if (!statuses.includes(errorStatus(error))) return;
      this.refreshOverview();
    };
  }

  /** Reads the keys again without a spinner, so a stale list is replaced without hiding feedback. */
  private refreshOverview(): void {
    this.pendingRefreshes++;
    this.refreshFailed.set(false);
    this.overviewReads$.next();
    this.service
      .load(this.courseIds)
      .pipe(
        takeUntil(this.sessionReset$),
        takeUntil(this.overviewReads$),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endRefresh()),
      )
      .subscribe({
        next: overview => {
          this.overview.set(withOrderedKeys(overview));
          this.status.set('ready');
        },
        error: (failure: unknown) => {
          if (this.overview() === null) {
            this.status.set(errorStatus(failure) === 404 ? 'unavailable' : 'error');
          } else {
            this.refreshFailed.set(true);
          }
        },
      });
  }

  /** Retries the quiet read that failed, keeping the last data and the operation feedback on screen. */
  retryRefresh(): void {
    this.refreshOverview();
  }

  /**
   * After a mutation: refresh the course view if it already loaded, or restart the full load when
   * the first one was still in flight, so canceling it never leaves the screen loading forever.
   */
  private refreshCoursesAfterMutation(): void {
    if (this.courseView() !== null) {
      this.refreshCourses();
    } else if (this.coursesStatus() === 'loading') {
      this.loadCourses();
    }
  }

  /** Re-reads which key each course uses, with the ids already known and without a spinner. */
  private refreshCourses(): void {
    if (this.courseView() === null) return;
    this.pendingRefreshes++;
    this.courseReads$.next();
    this.service
      .courses(this.courseIds)
      .pipe(
        takeUntil(this.sessionReset$),
        takeUntil(this.courseReads$),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endRefresh()),
      )
      .subscribe({
        next: view => {
          this.courseView.set(view);
          this.coursesStatus.set('ready');
        },
        error: () => this.coursesStatus.set('error'),
      });
  }

  private replaceKey(item: AssistantKeyItem): void {
    this.overview.update(current =>
      current
        ? {
            ...current,
            keys: [...current.keys.filter(key => key.provider !== item.provider), item].sort(
              (a, b) => a.priority - b.priority,
            ),
          }
        : current,
    );
  }
}

/** The overview with the keys primary first, whatever order the server listed them in. */
function withOrderedKeys(overview: AssistantKeyOverview): AssistantKeyOverview {
  return { ...overview, keys: [...overview.keys].sort((a, b) => a.priority - b.priority) };
}

/** Seconds the server asks to wait, from the body or the `Retry-After` header. */
function retryAfterOf(error: unknown): number | null {
  const body = errorBody(error);
  const value = body?.['retryAfter'] ?? body?.['retry_after'];
  const header = error instanceof HttpErrorResponse ? error.headers?.get('Retry-After') : null;
  const seconds = Number(value ?? header);
  return Number.isFinite(seconds) && seconds > 0 ? Math.ceil(seconds) : null;
}

/** `errors[].code` of a validation problem. */
function fieldCodesOf(error: unknown): string[] {
  const errors = errorBody(error)?.['errors'];
  if (!Array.isArray(errors)) return [];
  return errors.flatMap(entry => {
    const code = (entry as { code?: unknown } | null)?.code;
    return typeof code === 'string' ? [code] : [];
  });
}

/**
 * Dictionary key (and params) of a failure. `code` and `reason` are different fields: a 424 is
 * told by its `reason`, a 429 by its `code` plus how long to wait, a 422 by the code of the field
 * that failed. A 404 or a 422 that has no field code is told by what the person was doing.
 */
export function errorFeedbackOf(
  error: unknown,
  operation: AssistantKeyOperation,
  format?: AssistantKeyFormatContext,
): Pick<AssistantKeyFeedback, 'key' | 'params'> {
  const status = errorStatus(error);
  const code = errorCode(error);
  const reason = errorReason(error);
  if (
    reason !== null &&
    (code === null || code === 'LLM_STUDENT_KEY' || status === 422) &&
    isStudentKeyReason(reason)
  ) {
    // The screen has its own copy for some reasons; the rest use the shared per-reason message.
    return {
      key: (ASSISTANT_KEY_ERROR_REASONS as readonly string[]).includes(reason)
        ? `${ERRORS}.${reason}`
        : `errors.byReason.${reason}`,
    };
  }
  if (status === 429 || code === 'LLM_STUDENT_KEY_RATE_LIMITED') {
    const action = operation === 'test' ? 'test' : 'save';
    const seconds = retryAfterOf(error);
    if (seconds === null) return { key: `${ERRORS}.rateLimited.${action}.unknown` };
    return seconds < MINUTE_SECONDS
      ? { key: `${ERRORS}.rateLimited.${action}.seconds`, params: { count: seconds } }
      : {
          key: `${ERRORS}.rateLimited.${action}.minutes`,
          params: { count: Math.ceil(seconds / MINUTE_SECONDS) },
        };
  }
  if (status === 422) {
    const field = fieldCodesOf(error).find(item =>
      (ASSISTANT_KEY_FIELD_CODES as readonly string[]).includes(item),
    );
    if (field === 'STUDENT_KEY_FORMAT' && format?.prefix) {
      return {
        key: `${ERRORS}.STUDENT_KEY_FORMAT_PREFIX`,
        params: { provider: format.provider, prefix: format.prefix },
      };
    }
    if (field) return { key: `${ERRORS}.${field}` };
    return { key: `${ERRORS}.unprocessable.${operation}` };
  }
  if (status === 404) return { key: `${ERRORS}.notFound.${operation}` };
  if (status === 0) return { key: `${ERRORS}.network` };
  return { key: `${ERRORS}.generic` };
}
