import { TestBed } from '@angular/core/testing';

import { Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import {
  BackendCourseEnrollment,
  CourseEnrollmentsApiService,
} from '../../accounting/data-access/course-http/course-enrollments-api.service';
import {
  ENROLLMENT_WAIT_TIMEOUT_MS,
  EnrollmentWaitOutcome,
  EnrollmentWaitOptions,
  EnrollmentWaitService,
} from './enrollment-wait.service';

function targetOptions(
  options: {
    intervalMs?: number;
    timeoutMs?: number;
    baseline?: ReadonlySet<string> | null;
  } = {},
): EnrollmentWaitOptions {
  return { ...options, targetCohortId: 'cohort-target' };
}

const ENROLLMENT: BackendCourseEnrollment = {
  enrollmentId: 'enrollment-1',
  cohortId: 'cohort-1',
  courseBaseName: 'Metodología de Sistemas de Información',
  courseBaseDescription: null,
  cohortStatus: 'ACTIVE',
  startDate: '2026-03-01',
  endDate: '2026-07-31',
  enrollmentStatus: 'VALIDATED',
  enrolledDatetime: '2026-10-17T12:00:00.000Z',
};

const NEW_ENROLLMENT: BackendCourseEnrollment = {
  ...ENROLLMENT,
  enrollmentId: 'enrollment-2',
  cohortId: 'cohort-2',
  courseBaseName: 'Programación IV',
};

describe('EnrollmentWaitService', () => {
  let service: EnrollmentWaitService;
  let getMyEnrollments: ReturnType<typeof vi.fn<CourseEnrollmentsApiService['getMyEnrollments']>>;

  beforeEach(() => {
    vi.useFakeTimers();

    const api = {
      getMyEnrollments: vi.fn<CourseEnrollmentsApiService['getMyEnrollments']>(),
    };
    getMyEnrollments = api.getMyEnrollments;

    TestBed.configureTestingModule({
      providers: [EnrollmentWaitService, { provide: CourseEnrollmentsApiService, useValue: api }],
    });
    service = TestBed.inject(EnrollmentWaitService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
  });

  it('emits enrolled when an enrollment shows up after an empty first query', async () => {
    getMyEnrollments
      .mockReturnValueOnce(of([]))
      .mockReturnValueOnce(of([]))
      .mockReturnValueOnce(of([ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];
    let completed = false;

    service.waitForEnrollment().subscribe({
      next: outcome => outcomes.push(outcome),
      complete: () => (completed = true),
    });
    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(3000);

    expect(getMyEnrollments).toHaveBeenCalledTimes(3);
    expect(outcomes).toEqual(['enrolled']);
    expect(completed).toBe(true);
  });

  it('does not treat enrollments that already existed as the new one', async () => {
    getMyEnrollments.mockReturnValue(of([ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(6000);

    expect(getMyEnrollments.mock.calls.length).toBeGreaterThan(1);
    expect(outcomes).toEqual([]);
  });

  it('emits enrolled when a new enrollment joins the ones the student already had', async () => {
    getMyEnrollments
      .mockReturnValueOnce(of([ENROLLMENT]))
      .mockReturnValueOnce(of([ENROLLMENT]))
      .mockReturnValueOnce(of([ENROLLMENT, NEW_ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(3000);

    expect(getMyEnrollments).toHaveBeenCalledTimes(3);
    expect(outcomes).toEqual(['enrolled']);
  });

  it('detects an enrollment on the first poll when a baseline is supplied', () => {
    getMyEnrollments.mockReturnValue(of([ENROLLMENT, NEW_ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service
      .waitForEnrollment({ baseline: new Set([ENROLLMENT.enrollmentId]) })
      .subscribe(outcome => outcomes.push(outcome));

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    expect(outcomes).toEqual(['enrolled']);
  });

  it('waits for the target cohort and ignores enrollments from other cohorts', async () => {
    const targetEnrollment: BackendCourseEnrollment = {
      ...ENROLLMENT,
      enrollmentId: 'enrollment-target',
      cohortId: 'cohort-target',
    };
    getMyEnrollments
      .mockReturnValueOnce(of([NEW_ENROLLMENT]))
      .mockReturnValueOnce(of([targetEnrollment]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service
      .waitForEnrollment(
        targetOptions({ intervalMs: 1000, baseline: new Set([ENROLLMENT.enrollmentId]) }),
      )
      .subscribe(outcome => outcomes.push(outcome));

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    expect(outcomes).toEqual([]);
    await vi.advanceTimersByTimeAsync(1000);

    expect(getMyEnrollments).toHaveBeenCalledTimes(2);
    expect(outcomes).toEqual(['enrolled']);
  });

  it('emits enrolled on the first poll when the target cohort is already present', () => {
    const targetEnrollment: BackendCourseEnrollment = {
      ...ENROLLMENT,
      cohortId: 'cohort-target',
    };
    getMyEnrollments.mockReturnValue(of([targetEnrollment]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment(targetOptions()).subscribe(outcome => outcomes.push(outcome));

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    expect(outcomes).toEqual(['enrolled']);
  });

  it('detects a target cohort on a retry after the first wait times out', async () => {
    const targetEnrollment: BackendCourseEnrollment = {
      ...ENROLLMENT,
      cohortId: 'cohort-target',
    };
    getMyEnrollments.mockReturnValueOnce(of([])).mockReturnValueOnce(of([targetEnrollment]));
    const options = targetOptions({ timeoutMs: 500 });
    const wait$ = service.waitForEnrollment(options);
    const firstOutcomes: EnrollmentWaitOutcome[] = [];
    wait$.subscribe(outcome => firstOutcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(500);

    expect(firstOutcomes).toEqual(['timeout']);

    const retryOutcomes: EnrollmentWaitOutcome[] = [];
    wait$.subscribe(outcome => retryOutcomes.push(outcome));

    expect(getMyEnrollments).toHaveBeenCalledTimes(2);
    expect(retryOutcomes).toEqual(['enrolled']);
  });

  it('does not treat only the supplied baseline enrollments as new', async () => {
    getMyEnrollments.mockReturnValue(of([ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service
      .waitForEnrollment({ baseline: new Set([ENROLLMENT.enrollmentId]) })
      .subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(ENROLLMENT_WAIT_TIMEOUT_MS);

    expect(outcomes).toEqual(['timeout']);
  });

  it('loads the enrollment ids from the baseline query', () => {
    getMyEnrollments.mockReturnValue(of([ENROLLMENT, NEW_ENROLLMENT]));
    let baseline: ReadonlySet<string> | null | undefined;

    service.loadBaseline().subscribe(value => (baseline = value));

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    expect(baseline).toEqual(new Set([ENROLLMENT.enrollmentId, NEW_ENROLLMENT.enrollmentId]));
  });

  it('returns null when the baseline query fails', () => {
    getMyEnrollments.mockReturnValue(throwError(() => new Error('Temporary failure')));
    let baseline: ReadonlySet<string> | null | undefined;

    service.loadBaseline().subscribe(value => (baseline = value));

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    expect(baseline).toBeNull();
  });

  it('emits timeout when the student only ever has the enrollments from before', async () => {
    getMyEnrollments.mockReturnValue(of([ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(20_000);

    expect(outcomes).toEqual(['timeout']);
  });

  it('emits timeout after the configured default duration', async () => {
    getMyEnrollments.mockReturnValue(of([]));
    const outcomes: EnrollmentWaitOutcome[] = [];
    let completed = false;

    service.waitForEnrollment().subscribe({
      next: outcome => outcomes.push(outcome),
      complete: () => (completed = true),
    });
    await vi.advanceTimersByTimeAsync(19_999);
    expect(outcomes).toEqual([]);

    await vi.advanceTimersByTimeAsync(1);

    expect(outcomes).toEqual(['timeout']);
    expect(completed).toBe(true);
    const queryCountAtTimeout = getMyEnrollments.mock.calls.length;
    await vi.advanceTimersByTimeAsync(3000);
    expect(getMyEnrollments).toHaveBeenCalledTimes(queryCountAtTimeout);
  });

  it('emits unreachable when no query ever answers, instead of a plain timeout', async () => {
    getMyEnrollments.mockReturnValue(throwError(() => new Error('Service down')));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(20_000);

    expect(getMyEnrollments.mock.calls.length).toBeGreaterThan(1);
    expect(outcomes).toEqual(['unreachable']);
  });

  it('emits unreachable when the only query hangs until the deadline', async () => {
    getMyEnrollments.mockReturnValue(new Subject<BackendCourseEnrollment[]>());
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(20_000);

    expect(outcomes).toEqual(['unreachable']);
  });

  it('keeps emitting timeout when some query answered before the later ones failed', async () => {
    getMyEnrollments
      .mockReturnValueOnce(of([]))
      .mockReturnValue(throwError(() => new Error('Service down')));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(20_000);

    expect(outcomes).toEqual(['timeout']);
  });

  it('forgets that a query answered when the wait is subscribed again', async () => {
    getMyEnrollments.mockReturnValueOnce(of([]));
    const first: EnrollmentWaitOutcome[] = [];
    service.waitForEnrollment({ timeoutMs: 1000 }).subscribe(outcome => first.push(outcome));
    await vi.advanceTimersByTimeAsync(1000);

    getMyEnrollments.mockReturnValue(throwError(() => new Error('Service down')));
    const second: EnrollmentWaitOutcome[] = [];
    service.waitForEnrollment({ timeoutMs: 1000 }).subscribe(outcome => second.push(outcome));
    await vi.advanceTimersByTimeAsync(1000);

    expect(first).toEqual(['timeout']);
    expect(second).toEqual(['unreachable']);
  });

  it('continues polling after a transient query error', async () => {
    getMyEnrollments
      .mockReturnValueOnce(throwError(() => new Error('Temporary failure')))
      .mockReturnValueOnce(of([]))
      .mockReturnValueOnce(of([ENROLLMENT]));
    const outcomes: EnrollmentWaitOutcome[] = [];
    let receivedError = false;

    service.waitForEnrollment().subscribe({
      next: outcome => outcomes.push(outcome),
      error: () => (receivedError = true),
    });
    await vi.advanceTimersByTimeAsync(3000);

    expect(getMyEnrollments).toHaveBeenCalledTimes(3);
    expect(outcomes).toEqual(['enrolled']);
    expect(receivedError).toBe(false);
  });

  it('does not start overlapping queries when one takes longer than the interval', async () => {
    const firstRequest = new Subject<BackendCourseEnrollment[]>();
    getMyEnrollments.mockReturnValueOnce(firstRequest).mockReturnValue(of([]));

    service.waitForEnrollment().subscribe();
    await vi.advanceTimersByTimeAsync(4500);
    expect(getMyEnrollments).toHaveBeenCalledTimes(1);

    firstRequest.next([]);
    firstRequest.complete();
    await vi.advanceTimersByTimeAsync(1500);

    expect(getMyEnrollments).toHaveBeenCalledTimes(2);
  });

  it('stops polling and clears timers when unsubscribed', async () => {
    getMyEnrollments.mockReturnValue(of([]));
    const outcomes: EnrollmentWaitOutcome[] = [];
    const subscription = service.waitForEnrollment().subscribe(outcome => outcomes.push(outcome));

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    subscription.unsubscribe();
    await vi.advanceTimersByTimeAsync(25_000);

    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    expect(outcomes).toEqual([]);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('uses custom interval and timeout options', async () => {
    getMyEnrollments.mockReturnValue(of([]));
    const outcomes: EnrollmentWaitOutcome[] = [];

    service
      .waitForEnrollment({ intervalMs: 500, timeoutMs: 1300 })
      .subscribe(outcome => outcomes.push(outcome));
    await vi.advanceTimersByTimeAsync(499);
    expect(getMyEnrollments).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(500);
    expect(getMyEnrollments).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(301);

    expect(outcomes).toEqual(['timeout']);
    expect(getMyEnrollments).toHaveBeenCalledTimes(3);
  });

  it('starts a fresh wait for every subscription', () => {
    getMyEnrollments.mockReturnValue(of([]));
    const wait$ = service.waitForEnrollment();

    wait$.subscribe();
    wait$.subscribe();

    expect(getMyEnrollments).toHaveBeenCalledTimes(2);
  });
});
