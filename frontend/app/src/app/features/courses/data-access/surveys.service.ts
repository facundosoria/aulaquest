import { HttpResourceRef } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { EMPTY, Observable, catchError, filter, shareReplay, tap } from 'rxjs';

import { onSessionReset } from '../../../core/auth/session-reset';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { EvaluationFormResponse, PendingSurvey, SubmitSurveyRequest } from './survey.models';

/** Pending surveys of the signed-in student. */
const PENDING_SURVEYS_URL = '/course/students/me/pending-surveys';

/**
 * Data access service for Academic Evaluation and NPS Surveys.
 * Manages survey form loading, response submission, and pending survey blocking state.
 */
@Injectable({ providedIn: 'root' })
export class SurveysService {
  private readonly httpService = inject(HttpGenericService);
  private pendingNavigation: { id: number; request: Observable<PendingSurvey[]> } | null = null;
  /**
   * Bumped by {@link clearPendingSurveys}. A check started before a reset is from the previous
   * session: its late answer must not write that student's surveys back, nor redirect.
   */
  private sessionGeneration = 0;

  constructor() {
    // Signing out does not reload the app: the next student must not inherit these surveys.
    onSessionReset(() => this.clearPendingSurveys());
  }

  /** Active list of pending surveys for the current student. */
  readonly pendingSurveys = signal<PendingSurvey[]>([]);

  /**
   * Whether the pending surveys were read in this session. Until then {@link pendingSurveys} is
   * empty because nobody asked, not because the student has none.
   */
  readonly pendingSurveysKnown = signal(false);
  /** Navigation whose background check already started, so its guards start a single one. */
  private watchedNavigationId: number | undefined;

  /** Whether the student currently has at least one pending survey blocking progression. */
  readonly hasPendingSurveys = computed(() => this.pendingSurveys().length > 0);

  /**
   * Retrieves the list of pending surveys for the authenticated student. Quiet: the guard runs it
   * on every navigation and lets the student through on a failure, and the screens that list the
   * surveys show their own error, so a failure must not toast.
   */
  getPendingSurveys(): Observable<PendingSurvey[]> {
    return this.httpService.get<PendingSurvey[]>(PENDING_SURVEYS_URL, {
      context: skipErrorToast(),
    });
  }

  /**
   * Pending surveys of the student as a resource, for a screen that lists them: quiet like
   * {@link getPendingSurveys}, since the screen shows its own error. The screen hands what it
   * read to {@link pendingSurveys} with {@link keepPendingSurveys}.
   * @param enabled reads only while it returns `true` (e.g. while a home widget is shown)
   */
  pendingSurveysResource(
    enabled: () => boolean = () => true,
  ): HttpResourceRef<PendingSurvey[] | undefined> {
    return this.httpService.resource<PendingSurvey[]>(() =>
      enabled() ? { url: PENDING_SURVEYS_URL, context: skipErrorToast() } : undefined,
    );
  }

  /**
   * Keeps the pending surveys a screen read, as {@link refreshPendingSurveys} does.
   * @param surveys the pending surveys of the student
   */
  keepPendingSurveys(surveys: readonly PendingSurvey[]): void {
    this.pendingSurveys.set([...surveys]);
    this.pendingSurveysKnown.set(true);
  }

  /**
   * Refreshes the cached pending surveys signal from the backend.
   * Preserves errors and does NOT fail open when the backend request fails.
   */
  refreshPendingSurveys(navigationId?: number): Observable<PendingSurvey[]> {
    if (navigationId !== undefined && this.pendingNavigation?.id === navigationId) {
      return this.pendingNavigation.request;
    }
    const generation = this.sessionGeneration;
    const request = this.getPendingSurveys().pipe(
      tap(surveys => {
        if (generation !== this.sessionGeneration) return;
        this.pendingSurveys.set(surveys ?? []);
        this.pendingSurveysKnown.set(true);
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.pendingNavigation = navigationId === undefined ? null : { id: navigationId, request };
    return request;
  }

  /**
   * Checks the pending surveys again without holding a navigation back, for a student already
   * known to have none. It emits only when the check finds a survey; a failure completes in
   * silence, since the next navigation checks again. The guards of one navigation share a single
   * check: every call after the first one for the same navigation completes without emitting. A
   * check that answers after a session reset completes without emitting too.
   *
   * @param navigationId identifier of the navigation in course, if any
   */
  watchForNewPendingSurveys(navigationId?: number): Observable<PendingSurvey[]> {
    if (navigationId !== undefined && this.watchedNavigationId === navigationId) {
      return EMPTY;
    }
    this.watchedNavigationId = navigationId;
    const generation = this.sessionGeneration;
    return this.refreshPendingSurveys(navigationId).pipe(
      filter(surveys => generation === this.sessionGeneration && surveys.length > 0),
      catchError(() => EMPTY),
    );
  }

  /**
   * Evaluation form of a cohort as a resource; it loads while `cohortId` returns an id. Quiet:
   * the survey screen shows its own error.
   *
   * @param cohortId identifier of the archived course cohort, or undefined to stay idle
   */
  surveyForm(
    cohortId: () => string | undefined,
  ): HttpResourceRef<EvaluationFormResponse | undefined> {
    return this.httpService.resource<EvaluationFormResponse>(() => {
      const id = cohortId();
      return id
        ? { url: `/course/course-cohorts/${id}/survey`, context: skipErrorToast() }
        : undefined;
    });
  }

  /**
   * Submits anonymous survey responses for a cohort.
   *
   * @param cohortId identifier of the course cohort
   * @param payload collection of question answers
   */
  submitResponses(cohortId: string, payload: SubmitSurveyRequest): Observable<void> {
    return this.httpService
      .post<void>(`/course/course-cohorts/${cohortId}/survey/responses`, payload, {
        context: skipErrorToast(),
      })
      .pipe(
        tap(() => {
          this.pendingSurveys.update(current => current.filter(s => s.cohortId !== cohortId));
        }),
      );
  }

  /**
   * Clears the pending surveys state.
   */
  clearPendingSurveys(): void {
    this.sessionGeneration++;
    this.pendingSurveys.set([]);
    this.pendingSurveysKnown.set(false);
    this.pendingNavigation = null;
    this.watchedNavigationId = undefined;
  }
}
