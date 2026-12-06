import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';

import { ChallengeRetestService } from './challenge-retest.service';

/**
 * Wire contract of the retest API: HTTP bodies travel snake_case while this code keeps camelCase. The REAL case
 * converter is registered, so these specs fail if the interceptor is removed or a name on the wire changes: they
 * prove the conversion, not a camelCase mock.
 */
describe('challenge retest wire contract (snake_case)', () => {
  const BASE = '/api/practical-challenge/assessment/challenges/challenge-1';
  let http: HttpTestingController;
  let service: ChallengeRetestService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ChallengeRetestService);
  });

  afterEach(() => http.verify());

  it('reads the candidates as camelCase', async () => {
    const pending = firstValueFrom(service.candidates('challenge-1'));

    const request = http.expectOne(`${BASE}/retest-candidates`);
    expect(request.request.method).toBe('GET');
    request.flush({
      candidates: [
        {
          attempt_id: 'attempt-1',
          student_id: 'student-1',
          grading_kind: 'ENGINE',
          course_cohort_id: 'cohort-1',
          submitted_sha: 'a'.repeat(40),
          tests_sha_used: 'b'.repeat(40),
          current_quality: 70,
          current_revision: 1,
          outdated: true,
          eligible: true,
          skip_reason: null,
          rubric_outdated: false,
          attempt_ordinal: 2,
          submitted_at: '2026-10-20T10:00:00Z',
        },
      ],
    });

    const [candidate] = (await pending).candidates;
    expect(candidate.attemptId).toBe('attempt-1');
    expect(candidate.gradingKind).toBe('ENGINE');
    expect(candidate.currentQuality).toBe(70);
    expect(candidate.rubricOutdated).toBe(false);
    expect(candidate.skipReason).toBeNull();
    expect(candidate.attemptOrdinal).toBe(2);
    expect(candidate.submittedAt).toBe('2026-10-20T10:00:00Z');
    expect(candidate.countsForGrade).toBeNull();
  });

  it('asks for a batch with the idempotency key as a header and the body in snake_case', async () => {
    const pending = firstValueFrom(
      service.request(
        'challenge-1',
        {
          attemptIds: ['attempt-1'],
          reason: 'Fixed case 3',
        },
        'key-1',
      ),
    );

    const request = http.expectOne(`${BASE}/retest-batches`);
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-1');
    expect(request.request.body).toEqual({
      attempt_ids: ['attempt-1'],
      reason: 'Fixed case 3',
    });
    request.flush({
      batch_id: 'batch-1',
      challenge_id: 'challenge-1',
      tests_sha: 'c'.repeat(40),
      reason: 'Fixed case 3',
      llm_policy: 'REINFER_CHANGED',
      rubric_mode: 'CURRENT',
      requested_by_user_id: 'professor-1',
      requested_at: '2026-10-30T12:00:00Z',
      summary: null,
      items: null,
    });

    const batch = await pending;
    expect(batch.batchId).toBe('batch-1');
    expect(batch.llmPolicy).toBe('REINFER_CHANGED');
    expect(batch.confirmedAt).toBeNull();
    expect(batch.confirmedByUserId).toBeNull();
  });

  it('normalizes an open batch whose nullable header keys are missing, as the deployed backend sends it', async () => {
    const pending = firstValueFrom(service.batch('challenge-1', 'batch-1'));

    const request = http.expectOne(`${BASE}/retest-batches/batch-1`);
    request.flush({
      batch_id: 'batch-1',
      challenge_id: 'challenge-1',
      tests_sha: 'c'.repeat(40),
      reason: 'Fixed case 3',
      llm_policy: 'KEEP',
      rubric_mode: 'PINNED',
      requested_by_user_id: 'professor-1',
      requested_at: '2026-10-30T12:00:00Z',
      summary: {
        total: 1,
        waiting: 0,
        running: 0,
        ready: 1,
        rising: 1,
        falling: 0,
        unchanged: 0,
        no_longer_compiling: 0,
        failed: 0,
        skipped: 0,
        first_graded: 0,
        awaiting_ai: 0,
        ai_calls: 0,
        finished: true,
      },
      items: [
        {
          attempt_id: 'attempt-1',
          grading_kind: 'ENGINE',
          status: 'DISPATCHED',
          previous_quality: 60,
          change: 'UP',
          proposed_quality: 80,
        },
      ],
    });

    const batch = await pending;
    expect(batch.confirmedAt).toBeNull();
    expect(batch.confirmedByUserId).toBeNull();
    expect(batch.items?.[0].reasonCode).toBeNull();
    expect(batch.items?.[0].previousRevision).toBeNull();
    expect(batch.items?.[0].runStatus).toBeNull();
    expect(batch.items?.[0].regradeId).toBeNull();
    expect(batch.items?.[0].adjustmentId).toBeNull();
    expect(batch.items?.[0].aiState).toBeNull();
    expect(batch.items?.[0].aiCalls).toBeNull();
    expect(batch.items?.[0].failureDetail).toBeNull();
  });

  it('reads the summary, the attempts and the AI state of a batch as camelCase', async () => {
    const pending = firstValueFrom(service.batch('challenge-1', 'batch-1'));

    const request = http.expectOne(`${BASE}/retest-batches/batch-1`);
    expect(request.request.method).toBe('GET');
    request.flush({
      batch_id: 'batch-1',
      challenge_id: 'challenge-1',
      tests_sha: 'c'.repeat(40),
      reason: 'Fixed case 3',
      llm_policy: 'REINFER_CHANGED',
      rubric_mode: 'PINNED',
      requested_by_user_id: 'professor-1',
      requested_at: '2026-10-30T12:00:00Z',
      summary: {
        total: 1,
        waiting: 0,
        running: 0,
        ready: 0,
        rising: 0,
        falling: 0,
        unchanged: 0,
        no_longer_compiling: 0,
        failed: 0,
        skipped: 0,
        first_graded: 0,
        awaiting_ai: 1,
        ai_calls: 3,
        finished: false,
      },
      items: [
        {
          attempt_id: 'attempt-1',
          grading_kind: 'PLAN',
          status: 'DISPATCHED',
          reason_code: null,
          previous_quality: 50,
          previous_revision: 1,
          run_status: 'COMPLETED',
          proposed_quality: null,
          change: 'UNKNOWN',
          regrade_id: 'regrade-1',
          adjustment_id: null,
          ai_state: 'AWAITING_AUTHORIZATION',
          ai_calls: 3,
          attempt_ordinal: 2,
          submitted_at: '2026-10-20T10:00:00Z',
        },
      ],
    });

    const batch = await pending;
    expect(batch.summary?.awaitingAi).toBe(1);
    expect(batch.summary?.aiCalls).toBe(3);
    expect(batch.summary?.noLongerCompiling).toBe(0);
    expect(batch.items?.[0].aiState).toBe('AWAITING_AUTHORIZATION');
    expect(batch.items?.[0].previousQuality).toBe(50);
    expect(batch.items?.[0].attemptOrdinal).toBe(2);
    expect(batch.items?.[0].submittedAt).toBe('2026-10-20T10:00:00Z');
  });

  it('confirms with the excluded attempts in snake_case', async () => {
    const pending = firstValueFrom(
      service.confirm('challenge-1', 'batch-1', { excludedAttemptIds: ['attempt-2'] }),
    );

    const request = http.expectOne(`${BASE}/retest-batches/batch-1/confirm`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ excluded_attempt_ids: ['attempt-2'] });
    request.flush({
      batch_id: 'batch-1',
      confirmed_at: '2026-10-30T13:00:00Z',
      summary: null,
      items: [],
    });

    expect((await pending).confirmedAt).toBe('2026-10-30T13:00:00Z');
  });

  it('reads whether the grade of an attempt was revised, never who revised it', async () => {
    const pending = firstValueFrom(service.gradeReview('attempt-1'));

    const request = http.expectOne(
      '/api/practical-challenge/assessment/attempts/attempt-1/grade-review',
    );
    expect(request.request.method).toBe('GET');
    request.flush({
      reviewed: true,
      reviewed_at: '2026-10-30T12:00:00Z',
      reason_kind: 'RUBRIC_CHANGED',
      review_count: 2,
    });

    expect(await pending).toEqual({
      reviewed: true,
      reviewedAt: '2026-10-30T12:00:00Z',
      reasonKind: 'RUBRIC_CHANGED',
      reviewCount: 2,
    });
  });

  it('reads the retest plan as camelCase', async () => {
    const pending = firstValueFrom(service.plan('challenge-1'));

    const request = http.expectOne(`${BASE}/retest-plan`);
    expect(request.request.method).toBe('GET');
    request.flush({
      published_revision: 3,
      outdated: 12,
      sandbox_only: 9,
      may_need_ai: 3,
      max_ai_calls: 6,
      skipped_by_reason: { ADJUSTED_BY_PROFESSOR: 1 },
    });

    const plan = await pending;
    expect(plan.publishedRevision).toBe(3);
    expect(plan.outdated).toBe(12);
    expect(plan.sandboxOnly).toBe(9);
    expect(plan.mayNeedAi).toBe(3);
    expect(plan.maxAiCalls).toBe(6);
  });

  it('reads the retest overview of a course as camelCase, with null for what the backend omits', async () => {
    const pending = firstValueFrom(service.cohortOverview('cohort-1'));

    const request = http.expectOne(
      '/api/practical-challenge/assessment/cohorts/cohort-1/retest-overview',
    );
    expect(request.request.method).toBe('GET');
    request.flush({
      challenges: [
        {
          challenge_id: 'c1',
          published_revision: 2,
          outdated: 4,
          open_batch_id: 'b1',
          open_batch_phase: 'RUNNING',
          done: 3,
          total: 10,
        },
        { challenge_id: 'c2', outdated: 0, done: 0, total: 0 },
      ],
    });

    const { challenges } = await pending;
    expect(challenges[0].challengeId).toBe('c1');
    expect(challenges[0].publishedRevision).toBe(2);
    expect(challenges[0].openBatchId).toBe('b1');
    expect(challenges[0].openBatchPhase).toBe('RUNNING');
    expect(challenges[0].done).toBe(3);
    expect(challenges[0].total).toBe(10);
    expect(challenges[1].openBatchId).toBeNull();
    expect(challenges[1].openBatchPhase).toBeNull();
    expect(challenges[1].publishedRevision).toBeNull();
  });
});
