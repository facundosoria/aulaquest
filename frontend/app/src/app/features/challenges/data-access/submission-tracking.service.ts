import { HttpContext, HttpHeaders } from '@angular/common/http';
import { inject, Injectable, ResourceRef } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, catchError, forkJoin, map, of, switchMap } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST, skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { MiniProfileService } from '../../../core/services/mini-profile.service';
import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';
import {
  COHORT_PARTICIPANTS_ENDPOINT,
  CohortParticipant,
  CohortParticipantPageResponse,
} from '../../courses/data-access/cohort-participant.models';
import { ChallengeVariant } from '../practical-challenges/data-access/challenge-variants.models';
import { variantsEndpoint } from '../practical-challenges/data-access/challenge-variants.service';
import { ChallengesService } from './challenges.service';
import {
  CourseAttemptItem,
  EngineTrackingSummary,
  StudentLatestAttemptItem,
  TrackingAttempt,
  TrackingChallenge,
  TrackingContext,
  TrackingEngineSort,
  TrackingHeader,
  TrackingPage,
  TrackingPageQuery,
  TrackingRow,
  TrackingSummary,
  combineTrackingSummary,
  courseAttemptsEndpoint,
  isVariantAttempt,
  studentLatestAttemptsEndpoint,
  toTrackingAttempt,
  trackingSummaryEndpoint,
  usesAttemptsView,
} from './submission-tracking.models';

/** Header carrying the total count on Motor's paged list responses. */
const TOTAL_COUNT_HEADER = 'X-Total-Count';

/** Maximum page size and student-search cap accepted by Courses participants and Motor. */
export const TRACKING_MAX_PAGE_SIZE = 100;

const participantsEndpoint = (cohortId: string): string =>
  COHORT_PARTICIPANTS_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));

/**
 * Server-paged submission tracking: header metadata, aggregate summary, per-student table pages
 * (roster-driven or attempts-driven), lazy per-student attempt history, and professor actions.
 */
@Injectable({ providedIn: 'root' })
export class SubmissionTrackingService {
  private readonly http = inject(HttpGenericService);
  private readonly challengeLookup = inject(ChallengesService);
  private readonly miniProfiles = inject(MiniProfileService);
  private readonly challenges = '/engine-challenge/challenges';

  /** Challenge and cohort header; loaded once per context. */
  headerResource(
    context: () => TrackingContext | undefined,
  ): ResourceRef<TrackingHeader | undefined> {
    return rxResource({
      params: () => ({ context: context() }),
      stream: ({ params }) => (params.context ? this.loadHeader(params.context) : of(undefined)),
    });
  }

  /** Per-student summary counts combining Motor's summary with validated cohort enrollment count. */
  summaryResource(
    context: () => TrackingContext | undefined,
  ): ResourceRef<TrackingSummary | undefined> {
    return rxResource({
      params: () => ({ context: context() }),
      stream: ({ params }) => (params.context ? this.loadSummary(params.context) : of(undefined)),
    });
  }

  /** One server page of students, driven by either the roster or Motor's latest-attempts view. */
  pageResource(query: () => TrackingPageQuery | undefined): ResourceRef<TrackingPage | undefined> {
    return rxResource({
      params: () => ({ query: query() }),
      stream: ({ params }) => (params.query ? this.loadPage(params.query) : of(undefined)),
    });
  }

  /**
   * Loads challenge summary and cohort metadata quietly: the tracking page renders load errors in
   * place, so the global error toast must not repeat them.
   */
  loadHeader(context: TrackingContext): Observable<TrackingHeader> {
    const cohortPath = '/course/course-cohorts/' + encodeURIComponent(context.cohortId);
    return forkJoin({
      challenge: this.challengeHeader(context.challengeId),
      cohort: this.http.get<CourseCohortDetail>(cohortPath, { context: skipErrorToast() }),
    }).pipe(map(({ challenge, cohort }) => ({ context, challenge, cohort })));
  }

  /**
   * Combines Motor's `attempts/summary` with the cohort's validated student count (`size=1`,
   * reading `totalElements`) so `notStarted` and `total` come from the server without downloading
   * the roster.
   */
  loadSummary(context: TrackingContext): Observable<TrackingSummary> {
    return forkJoin({
      engine: this.http.get<EngineTrackingSummary>(
        trackingSummaryEndpoint(context.cohortId, context.challengeId),
        { context: skipErrorToast() },
      ),
      enrolled: this.http
        .get<CohortParticipantPageResponse>(participantsEndpoint(context.cohortId), {
          params: { role: 'STUDENT', status: 'VALIDATED', page: 0, size: 1 },
          context: skipErrorToast(),
        })
        .pipe(map(roster => roster.totalElements)),
    }).pipe(map(({ engine, enrolled }) => combineTrackingSummary(engine, enrolled)));
  }

  /** Loads one page of per-student tracking rows from either the roster or Motor. */
  loadPage(query: TrackingPageQuery): Observable<TrackingPage> {
    return usesAttemptsView(query) ? this.loadAttemptsPage(query) : this.loadRosterPage(query);
  }

  /**
   * Loads every attempt of one student for the expanded row detail. Quiet: the detail shows its
   * own inline error and retry button. Filters defensively by `studentId` as well so the detail
   * never shows another student's attempts even if an older backend ignores `student_ids`.
   */
  studentHistory(context: TrackingContext, studentId: string): Observable<TrackingAttempt[]> {
    return this.http
      .get<CourseAttemptItem[]>(courseAttemptsEndpoint(context.cohortId, context.challengeId), {
        params: { student_ids: studentId },
        context: skipErrorToast(),
      })
      .pipe(
        map(items =>
          items
            .filter(item => item.studentId === studentId)
            .map(item => toTrackingAttempt(context, item))
            .sort(newestAttemptFirst),
        ),
      );
  }

  /** The tracking page explains every failure next to the reason, so no global toast repeats it. */
  annul(context: TrackingContext, attemptId: string, reason: string): Observable<unknown> {
    return this.http.post(
      this.challenges +
        '/' +
        encodeURIComponent(context.challengeId) +
        '/intentos/' +
        encodeURIComponent(attemptId) +
        '/anulacion',
      { reason: reason.trim() },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /** Records a professor's manual grade for a submitted or pending-manual attempt. */
  grade(context: TrackingContext, attemptId: string, score: number): Observable<void> {
    return this.http.post<void>(
      this.challenges +
        '/' +
        encodeURIComponent(context.challengeId) +
        '/intentos/' +
        encodeURIComponent(attemptId) +
        '/calificacion',
      { score },
    );
  }

  /**
   * Roster view (default, name order, includes not started): one page of validated students from
   * Courses joined with Motor's `students/latest-attempts` for only that page's ids.
   */
  private loadRosterPage(query: TrackingPageQuery): Observable<TrackingPage> {
    const search = query.search.trim();
    const params: Record<string, string | number> = {
      role: 'STUDENT',
      status: 'VALIDATED',
      sort: 'NAME',
      page: query.page,
      size: Math.min(query.size, TRACKING_MAX_PAGE_SIZE),
    };
    if (search) params['search'] = search;

    return this.http
      .get<CohortParticipantPageResponse>(participantsEndpoint(query.context.cohortId), {
        params,
        context: skipErrorToast(),
      })
      .pipe(
        switchMap(roster => {
          const participants = roster.content ?? [];
          if (!participants.length) {
            return of<TrackingPage>({
              rows: [],
              total: roster.totalElements,
              variantPool: null,
            });
          }
          const studentIds = participants.map(person => person.userId);
          return this.http
            .get<StudentLatestAttemptItem[]>(
              studentLatestAttemptsEndpoint(query.context.cohortId, query.context.challengeId),
              {
                params: {
                  student_ids: studentIds.join(','),
                  page: 0,
                  size: studentIds.length,
                },
                context: skipErrorToast(),
              },
            )
            .pipe(
              switchMap(entries => {
                const byStudent = new Map(entries.map(entry => [entry.studentId, entry]));
                const rows: TrackingRow[] = participants.map(person => {
                  const entry = byStudent.get(person.userId);
                  return {
                    id: person.userId,
                    studentId: person.userId,
                    name: participantDisplayName(person),
                    studentNumber: nonBlank(person.studentNumber),
                    enrolled: true,
                    attempt: entry ? toTrackingAttempt(query.context, entry.latestAttempt) : null,
                    attemptCount: entry?.attemptCount ?? 0,
                  };
                });
                return this.attachVariantPool(query.context, rows, roster.totalElements);
              }),
            );
        }),
      );
  }

  /**
   * Attempts view (non-name sort, `hideNotStarted`, or status filter): Motor pages students with
   * attempts directly, and names for the returned page are resolved through `MiniProfileService`
   * (or from the participant search when a search term is active).
   */
  private loadAttemptsPage(query: TrackingPageQuery): Observable<TrackingPage> {
    const sort: TrackingEngineSort = query.sort === 'name' ? 'started_at_desc' : query.sort;
    const search = query.search.trim();
    if (!search) {
      return this.readEnginePage(query.context, {
        page: query.page,
        size: Math.min(query.size, TRACKING_MAX_PAGE_SIZE),
        sort,
        statuses: query.statuses,
      });
    }
    return this.http
      .get<CohortParticipantPageResponse>(participantsEndpoint(query.context.cohortId), {
        params: {
          role: 'STUDENT',
          status: 'VALIDATED',
          sort: 'NAME',
          search,
          page: 0,
          size: TRACKING_MAX_PAGE_SIZE,
        },
        context: skipErrorToast(),
      })
      .pipe(
        switchMap(roster => {
          if (roster.totalElements > TRACKING_MAX_PAGE_SIZE) {
            return of<TrackingPage>({
              rows: [],
              total: 0,
              variantPool: null,
              tooBroad: true,
            });
          }
          const participants = roster.content ?? [];
          if (!participants.length) {
            return of<TrackingPage>({ rows: [], total: 0, variantPool: null });
          }
          const participantsById = new Map(participants.map(person => [person.userId, person]));
          return this.readEnginePage(
            query.context,
            {
              page: query.page,
              size: Math.min(query.size, TRACKING_MAX_PAGE_SIZE),
              sort,
              statuses: query.statuses,
              studentIds: [...participantsById.keys()],
            },
            participantsById,
          );
        }),
      );
  }

  private readEnginePage(
    context: TrackingContext,
    options: {
      page: number;
      size: number;
      sort: TrackingEngineSort;
      statuses?: readonly string[];
      studentIds?: readonly string[];
    },
    participantsById?: ReadonlyMap<string, CohortParticipant>,
  ): Observable<TrackingPage> {
    const params: Record<string, string | number> = {
      sort: options.sort,
      page: options.page,
      size: options.size,
    };
    if (options.studentIds?.length) params['student_ids'] = options.studentIds.join(',');
    if (options.statuses?.length) params['status'] = options.statuses.join(',');

    return this.http
      .getResponse<StudentLatestAttemptItem[]>(
        studentLatestAttemptsEndpoint(context.cohortId, context.challengeId),
        { params, context: skipErrorToast() },
      )
      .pipe(
        switchMap(response => {
          const items = response.body ?? [];
          const total = totalOf(response.headers, items.length);
          if (!items.length) {
            return of<TrackingPage>({ rows: [], total, variantPool: null });
          }
          const missingIds = items
            .map(item => item.studentId)
            .filter(id => {
              const person = participantsById?.get(id);
              return !(person && participantDisplayName(person));
            });
          const names$: Observable<ReadonlyMap<string, string>> = missingIds.length
            ? this.miniProfiles.names(missingIds)
            : of(new Map<string, string>());
          return names$.pipe(
            switchMap(foundNames => {
              const rows: TrackingRow[] = items.map(item => {
                const person = participantsById?.get(item.studentId);
                const name =
                  (person ? participantDisplayName(person) : null) ??
                  foundNames.get(item.studentId) ??
                  null;
                return {
                  id: item.studentId,
                  studentId: item.studentId,
                  name,
                  studentNumber: nonBlank(person?.studentNumber),
                  enrolled: true,
                  attempt: toTrackingAttempt(context, item.latestAttempt),
                  attemptCount: item.attemptCount,
                };
              });
              return this.attachVariantPool(context, rows, total);
            }),
          );
        }),
      );
  }

  /** Reads the variant pool only when at least one row in the page ran on a variant. */
  private attachVariantPool(
    context: TrackingContext,
    rows: TrackingRow[],
    total: number,
  ): Observable<TrackingPage> {
    const needsPool = rows.some(row => row.attempt !== null && isVariantAttempt(row.attempt));
    if (!needsPool) {
      return of({ rows, total, variantPool: null });
    }
    return this.http
      .get<ChallengeVariant[]>(variantsEndpoint(context.challengeId), {
        context: skipErrorToast(),
      })
      .pipe(
        catchError(() => of(null)), // error-toast-exempt: pool names are optional; fallback uses short variant id
        map(variantPool => ({ rows, total, variantPool })),
      );
  }

  private challengeHeader(challengeId: string): Observable<TrackingChallenge> {
    return this.challengeLookup
      .getChallengeSummary(challengeId, { context: skipErrorToast() })
      .pipe(
        map(summary => ({
          id: summary.challengeId,
          title: summary.title?.trim() || null,
          currentVersion: summary.currentVersion ?? null,
          type: summary.type,
        })),
      );
  }
}

function nonBlank(value: string | null | undefined): string | null {
  const trimmed = value?.trim();
  return trimmed && trimmed.length > 0 ? trimmed : null;
}

function participantDisplayName(participant: CohortParticipant): string | null {
  const full = participant.fullName?.trim();
  if (full) return full;
  const composed = [participant.firstName, participant.lastName]
    .map(part => part?.trim())
    .filter(Boolean)
    .join(' ');
  return composed || null;
}

function totalOf(headers: HttpHeaders, fallback: number): number {
  const raw = headers.get(TOTAL_COUNT_HEADER);
  const total = raw === null ? Number.NaN : Number(raw);
  return Number.isInteger(total) && total >= 0 ? total : fallback;
}

function newestAttemptFirst(a: TrackingAttempt, b: TrackingAttempt): number {
  if (a.attemptNumber !== null && b.attemptNumber !== null && a.attemptNumber !== b.attemptNumber) {
    return b.attemptNumber - a.attemptNumber;
  }
  const preparingA = a.status === 'PROVISIONING' && !a.startedAt;
  const preparingB = b.status === 'PROVISIONING' && !b.startedAt;
  if (preparingA !== preparingB) return preparingA ? -1 : 1;
  const timeA = a.startedAt ?? a.submittedAt ?? a.completedAt ?? '';
  const timeB = b.startedAt ?? b.submittedAt ?? b.completedAt ?? '';
  return timeB.localeCompare(timeA) || a.attemptId.localeCompare(b.attemptId);
}
