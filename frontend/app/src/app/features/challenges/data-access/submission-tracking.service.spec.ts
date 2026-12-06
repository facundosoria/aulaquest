import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { MiniProfileService } from '../../../core/services/mini-profile.service';
import {
  TrackingAttempt,
  TrackingContext,
  TrackingHeader,
  TrackingPage,
  TrackingPageQuery,
  TrackingSummary,
} from './submission-tracking.models';
import { SubmissionTrackingService } from './submission-tracking.service';

const context: TrackingContext = { challengeId: 'challenge-1', cohortId: 'cohort-1' };
const root = '/api/engine-challenge/challenges/challenge-1';
const courses = '/api/course/course-cohorts/cohort-1';
const participantsPath = courses + '/participants';
const latestAttemptsPath =
  '/api/engine-challenge/courses/cohort-1/challenges/challenge-1/students/latest-attempts';
const attemptsPath = '/api/engine-challenge/courses/cohort-1/challenges/challenge-1/attempts';
const summaryPath = attemptsPath + '/summary';

const baseQuery = (overrides: Partial<TrackingPageQuery> = {}): TrackingPageQuery => ({
  context,
  page: 0,
  size: 20,
  search: '',
  sort: 'name',
  hideNotStarted: false,
  ...overrides,
});

const rawAttempt = (id: string, studentId: string, extra: object = {}): object => ({
  attempt_id: id,
  student_id: studentId,
  course_id: 'cohort-1',
  challenge_id: 'challenge-1',
  attempt_number: 1,
  status: 'STARTED',
  started_at: '2026-10-03T10:00:00',
  ...extra,
});

describe('SubmissionTrackingService', () => {
  let service: SubmissionTrackingService;
  let http: HttpTestingController;
  const namesOf = vi.fn((ids: readonly string[]) =>
    of(new Map(ids.map(id => [id, `Name ${id}`] as const))),
  );

  beforeEach(() => {
    namesOf.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: MiniProfileService, useValue: { names: namesOf } },
      ],
    });
    service = TestBed.inject(SubmissionTrackingService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('rosterViewJoinsParticipantsWithLatestAttempts', () => {
    let result: TrackingPage | undefined;
    service.loadPage(baseQuery({ page: 1, size: 20, search: 'Ana' })).subscribe(v => (result = v));

    const participantsReq = http.expectOne(
      `${participantsPath}?role=STUDENT&status=VALIDATED&sort=NAME&page=1&size=20&search=Ana`,
    );
    expect(participantsReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    participantsReq.flush({
      content: [
        {
          id: 'p1',
          user_id: 's1',
          full_name: 'Ana Perez',
          student_number: '40510',
          role: 'STUDENT',
          status: 'VALIDATED',
        },
        {
          id: 'p2',
          user_id: 's2',
          first_name: 'Luis',
          last_name: 'Gomez',
          role: 'STUDENT',
          status: 'VALIDATED',
        },
      ],
      page: 1,
      size: 20,
      total_elements: 45,
      total_pages: 3,
    });

    const latestReq = http.expectOne(`${latestAttemptsPath}?student_ids=s1,s2&page=0&size=2`);
    expect(latestReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    latestReq.flush([
      {
        student_id: 's1',
        attempt_count: 3,
        latest_attempt: rawAttempt('a3', 's1', {
          attempt_number: 3,
          status: 'COMPLETED',
          score: 8,
          effective_score: 6.4,
          verdict: 'PASSED',
          late: true,
        }),
      },
    ]);

    expect(namesOf).not.toHaveBeenCalled();
    expect(result?.total).toBe(45);
    expect(result?.rows).toHaveLength(2);
    expect(result?.rows[0]).toMatchObject({
      id: 's1',
      studentId: 's1',
      name: 'Ana Perez',
      studentNumber: '40510',
      enrolled: true,
      attemptCount: 3,
    });
    expect(result?.rows[0]?.attempt).toMatchObject({
      attemptId: 'a3',
      attemptNumber: 3,
      status: 'COMPLETED',
      score: 8,
      effectiveScore: 6.4,
      verdict: 'PASSED',
      late: true,
    });
    expect(result?.rows[1]).toEqual({
      id: 's2',
      studentId: 's2',
      name: 'Luis Gomez',
      studentNumber: null,
      enrolled: true,
      attemptCount: 0,
      attempt: null,
    });
  });

  it('skips the engine request when the roster page is empty', () => {
    let result: TrackingPage | undefined;
    service.loadPage(baseQuery()).subscribe(v => (result = v));

    http
      .expectOne(`${participantsPath}?role=STUDENT&status=VALIDATED&sort=NAME&page=0&size=20`)
      .flush({ content: [], page: 0, size: 20, total_elements: 0, total_pages: 0 });

    http.expectNone(() => true);
    expect(result).toEqual({ rows: [], total: 0, variantPool: null });
  });

  it('attemptsViewPagesOnTheEngineAndNamesThePage', () => {
    let result: TrackingPage | undefined;
    service
      .loadPage(baseQuery({ page: 2, size: 10, sort: 'score_desc', statuses: ['COMPLETED'] }))
      .subscribe(v => (result = v));

    const req = http.expectOne(
      `${latestAttemptsPath}?sort=score_desc&page=2&size=10&status=COMPLETED`,
    );
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(
      [
        {
          student_id: 's10',
          attempt_count: 2,
          latest_attempt: rawAttempt('a10', 's10', { status: 'COMPLETED', score: 95 }),
        },
      ],
      { headers: { 'X-Total-Count': '27' } },
    );

    expect(namesOf).toHaveBeenCalledWith(['s10']);
    expect(result?.total).toBe(27);
    expect(result?.rows).toHaveLength(1);
    expect(result?.rows[0]).toMatchObject({
      id: 's10',
      studentId: 's10',
      name: 'Name s10',
      attemptCount: 2,
    });
    expect(result?.rows[0]?.attempt).toMatchObject({ attemptId: 'a10', score: 95 });
  });

  it('uses started_at_desc on the engine when hideNotStarted is enabled under name sort', () => {
    let result: TrackingPage | undefined;
    service
      .loadPage(baseQuery({ hideNotStarted: true, sort: 'name' }))
      .subscribe(v => (result = v));

    http
      .expectOne(`${latestAttemptsPath}?sort=started_at_desc&page=0&size=20`)
      .flush([], { headers: { 'X-Total-Count': '0' } });

    expect(result).toEqual({ rows: [], total: 0, variantPool: null });
  });

  it('asks to refine and sends no engine request when an attempts-view search exceeds 100 students', () => {
    let result: TrackingPage | undefined;
    service.loadPage(baseQuery({ sort: 'status', search: 'Mar' })).subscribe(v => (result = v));

    http
      .expectOne(
        `${participantsPath}?role=STUDENT&status=VALIDATED&sort=NAME&search=Mar&page=0&size=100`,
      )
      .flush({ content: [], page: 0, size: 100, total_elements: 101, total_pages: 2 });

    http.expectNone(req => req.url.includes('latest-attempts'));
    expect(result?.tooBroad).toBe(true);
    expect(result?.rows).toEqual([]);
  });

  it('summaryCombinesEngineCountsWithEnrolledTotal', () => {
    let result: TrackingSummary | undefined;
    service.loadSummary(context).subscribe(v => (result = v));

    const summaryReq = http.expectOne(summaryPath);
    const participantsReq = http.expectOne(
      `${participantsPath}?role=STUDENT&status=VALIDATED&page=0&size=1`,
    );
    expect(summaryReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(participantsReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    summaryReq.flush({
      students_with_attempts: 12,
      solving: 2,
      pending: 4,
      finished: 6,
    });
    participantsReq.flush({
      content: [],
      page: 0,
      size: 1,
      total_elements: 30,
      total_pages: 30,
    });

    expect(result).toEqual({
      total: 30,
      solving: 2,
      pending: 4,
      finished: 6,
      notStarted: 18,
      other: 0,
    });
  });

  it('reads the variant pool only when an attempt in the page ran on a variant', () => {
    let result: TrackingPage | undefined;
    service.loadPage(baseQuery({ sort: 'status' })).subscribe(v => (result = v));

    http.expectOne(`${latestAttemptsPath}?sort=status&page=0&size=20`).flush(
      [
        {
          student_id: 's1',
          attempt_count: 1,
          latest_attempt: rawAttempt('a1', 's1', { variant_id: 'variant-2' }),
        },
      ],
      { headers: { 'X-Total-Count': '1' } },
    );

    const poolReq = http.expectOne('/api/practical-challenge/challenges/challenge-1/variants');
    expect(poolReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    poolReq.flush([
      {
        id: 'variant-2',
        challenge_id: 'challenge-1',
        provisioning_status: 'READY',
        creation_datetime: '2026-10-01T10:00:00Z',
      },
    ]);

    expect(result?.variantPool).toHaveLength(1);
    expect(result?.variantPool?.[0]?.id).toBe('variant-2');
  });

  it('loads one student attempt history lazily and keeps only that student sorted newest first', () => {
    let history: TrackingAttempt[] | undefined;
    service.studentHistory(context, 's1').subscribe(v => (history = v));

    const req = http.expectOne(`${attemptsPath}?student_ids=s1`);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush([
      rawAttempt('a1', 's1', { attempt_number: 1, status: 'COMPLETED', score: 40 }),
      rawAttempt('a2', 's1', { attempt_number: 2, status: 'STARTED' }),
      rawAttempt('other', 's2', { attempt_number: 1, status: 'STARTED' }),
    ]);

    expect(history?.map(item => item.attemptId)).toEqual(['a2', 'a1']);
  });

  it('loads challenge summary and cohort header quietly', () => {
    let header: TrackingHeader | undefined;
    service.loadHeader(context).subscribe(v => (header = v));

    const challengeReq = http.expectOne(`${root}/summary`);
    const cohortReq = http.expectOne(courses);
    expect(challengeReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(cohortReq.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    challengeReq.flush({
      challenge_id: 'challenge-1',
      title: 'Real challenge',
      status: 'PUBLISHED',
      current_version: 2,
      type: 'PRACTICAL',
    });
    cohortReq.flush({ id: 'cohort-1', course_base_name: 'Algoritmos' });

    expect(header?.challenge.title).toBe('Real challenge');
    expect(header?.cohort.courseBaseName).toBe('Algoritmos');
  });

  it('uses the real annulment endpoint and preserves the reason', () => {
    service.annul(context, 'attempt-1', '  Teacher decision  ').subscribe();
    const request = http.expectOne(root + '/intentos/attempt-1/anulacion');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ reason: 'Teacher decision' });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ status: 'FAILED', closure_reason: 'CANCELLED' });
  });

  it('uses the engine manual grading endpoint with the score', () => {
    service.grade(context, 'attempt-1', 85.5).subscribe();
    const request = http.expectOne(root + '/intentos/attempt-1/calificacion');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ score: 85.5 });
    request.flush(null);
  });

  it('does not query without context and cancels outstanding header requests when context clears', () => {
    const selected = signal<TrackingContext | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.headerResource(selected));
    TestBed.tick();
    http.expectNone(() => true);

    selected.set(context);
    TestBed.tick();
    const pending = http.match(() => true);
    expect(pending).toHaveLength(2);

    selected.set(undefined);
    TestBed.tick();
    expect(pending.every(request => request.cancelled)).toBe(true);
    expect(resource.value()).toBeUndefined();
  });
});
