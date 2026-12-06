import {
  HttpErrorResponse,
  HttpResourceRef,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CohortPracticalSummary } from './cohort-practical-summary.models';
import {
  CohortPracticalSummaryService,
  cohortPracticalSummaryEndpoint,
} from './cohort-practical-summary.service';

const settle = async (): Promise<void> => {
  await new Promise(resolve => setTimeout(resolve));
  TestBed.tick();
};

/** The answer of Prácticos as it travels: snake_case, no envelope (tpi-practical-challenge#293). */
const WIRE_SUMMARY = {
  course_id: 'cohort-1',
  generated_at: '2026-10-31T12:00:00Z',
  status: 'AVAILABLE',
  attempts: { total: 120, submitted: 96, in_progress: 18, late: 9, pending_review: 14 },
  time_to_submit_minutes: { average: 142, median: 130 },
  tutor: { students_using: 31, interactions_total: 540, average_per_attempt: 4.5 },
  challenges: [
    { challenge_id: 'ch-1', title: null, submitted: 30, late: 3, average_score: 72.1 },
    { challenge_id: 'ch-2', title: 'Refactor', submitted: 12, late: 0, average_score: null },
  ],
};

describe('cohortPracticalSummaryEndpoint', () => {
  it('cohortPracticalSummaryEndpoint_cohortId_pointsAtTheAttemptSummary', () => {
    expect(cohortPracticalSummaryEndpoint('c 1')).toBe(
      '/practical-challenge/courses/c%201/attempts/summary',
    );
  });
});

describe('CohortPracticalSummaryService', () => {
  let service: CohortPracticalSummaryService;
  let http: HttpTestingController;
  const url = '/api/practical-challenge/courses/cohort-1/attempts/summary';

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CohortPracticalSummaryService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /** Reads the summary of cohort-1 and answers it with `body`. */
  async function answered(
    body: Record<string, unknown>,
  ): Promise<HttpResourceRef<CohortPracticalSummary | undefined>> {
    const cohortId = signal<string | undefined>('cohort-1');
    const summary = TestBed.runInInjectionContext(() => service.summaryResource(cohortId));
    TestBed.tick();
    http.expectOne(url).flush(body);
    await settle();
    return summary;
  }

  it('summaryResource_noCohortYet_sendsNoRequest', () => {
    const cohortId = signal<string | undefined>(undefined);

    TestBed.runInInjectionContext(() => service.summaryResource(cohortId));
    TestBed.tick();

    http.expectNone(() => true);
  });

  it('summaryResource_cohortKnown_readsTheSummaryWithoutTheGlobalToast', () => {
    const cohortId = signal<string | undefined>('cohort-1');
    TestBed.runInInjectionContext(() => service.summaryResource(cohortId));

    TestBed.tick();

    const request = http.expectOne(url);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(WIRE_SUMMARY);
  });

  it('summaryResource_wireBody_isReadAsCamelCase', async () => {
    const summary = await answered(WIRE_SUMMARY);

    expect(summary.value()).toEqual({
      courseId: 'cohort-1',
      generatedAt: '2026-10-31T12:00:00Z',
      status: 'AVAILABLE',
      attempts: { total: 120, submitted: 96, inProgress: 18, late: 9, pendingReview: 14 },
      timeToSubmitMinutes: { average: 142, median: 130 },
      tutor: { studentsUsing: 31, interactionsTotal: 540, averagePerAttempt: 4.5 },
      challenges: [
        // A backend before the AI retries sends no AI counts: they are read as null, never zero.
        {
          challengeId: 'ch-1',
          title: null,
          submitted: 30,
          late: 3,
          averageScore: 72.1,
          aiPending: null,
          aiReviewRequired: null,
          teacherKeyFallbacks: null,
        },
        {
          challengeId: 'ch-2',
          title: 'Refactor',
          submitted: 12,
          late: 0,
          averageScore: null,
          aiPending: null,
          aiReviewRequired: null,
          teacherKeyFallbacks: null,
        },
      ],
    });
  });

  it('summaryResource_noData_keepsTheMissingTimesAndAveragesNullNeverZero', async () => {
    const summary = await answered({
      ...WIRE_SUMMARY,
      status: 'NO_DATA',
      attempts: { total: 0, submitted: 0, in_progress: 0, late: 0, pending_review: 0 },
      time_to_submit_minutes: { average: null, median: null },
      tutor: { students_using: 0, interactions_total: 0, average_per_attempt: null },
      challenges: [],
    });

    expect(summary.value()?.status).toBe('NO_DATA');
    expect(summary.value()?.timeToSubmitMinutes).toEqual({ average: null, median: null });
    expect(summary.value()?.tutor.averagePerAttempt).toBeNull();
    expect(summary.value()?.challenges).toEqual([]);
  });

  it('summaryResource_missingOrNonNumericCount_isNull', async () => {
    const { time_to_submit_minutes: _removed, ...withoutTimes } = WIRE_SUMMARY;

    const summary = await answered({
      ...withoutTimes,
      attempts: { total: '120', submitted: 96 },
    });

    expect(summary.value()?.attempts.total).toBeNull();
    expect(summary.value()?.attempts.late).toBeNull();
    expect(summary.value()?.attempts.submitted).toBe(96);
    expect(summary.value()?.timeToSubmitMinutes).toEqual({ average: null, median: null });
  });

  it('summaryResource_emptyChallengeTitle_normalizesToNull', async () => {
    const summary = await answered({
      ...WIRE_SUMMARY,
      challenges: [{ challenge_id: 'ch-empty', title: '   ', submitted: 5 }],
    });

    expect(summary.value()?.challenges[0].title).toBeNull();
  });

  it('summaryResource_challengeWithoutId_isDropped', async () => {
    const summary = await answered({
      ...WIRE_SUMMARY,
      challenges: [{ title: 'No id', submitted: 1 }, ...WIRE_SUMMARY.challenges],
    });

    expect(summary.value()?.challenges.map(challenge => challenge.challengeId)).toEqual([
      'ch-1',
      'ch-2',
    ]);
  });

  it('summaryResource_bodyWithoutCourseOrKnownStatus_isAFailedRead', async () => {
    const unknownStatus = await answered({ ...WIRE_SUMMARY, status: 'SOMETHING_ELSE' });
    expect(unknownStatus.error()).toBeTruthy();
  });

  it('summaryResource_notATeacherOfTheCourse_reportsThe403', async () => {
    const cohortId = signal<string | undefined>('cohort-1');
    const summary = TestBed.runInInjectionContext(() => service.summaryResource(cohortId));
    TestBed.tick();

    http.expectOne(url).flush({ code: 'ACCESS_DENIED' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    expect((summary.error() as HttpErrorResponse).status).toBe(403);
  });
});
