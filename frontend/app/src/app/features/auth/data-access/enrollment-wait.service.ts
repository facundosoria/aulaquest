import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import {
  EMPTY,
  Observable,
  catchError,
  concat,
  defaultIfEmpty,
  defer,
  exhaustMap,
  filter,
  map,
  merge,
  of,
  take,
  tap,
  timer,
  timeout,
} from 'rxjs';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { CourseEnrollmentsApiService } from '../../accounting/data-access/course-http/course-enrollments-api.service';

/**
 * How a wait for the student's enrollment ended. `timeout`: Course answered but the enrollment
 * is not there yet. `unreachable`: no read ever got an answer, so nothing is known about it.
 */
export type EnrollmentWaitOutcome = 'enrolled' | 'timeout' | 'unreachable';

/** Tuning of {@link EnrollmentWaitService.waitForEnrollment}; both values are in milliseconds. */
export interface EnrollmentWaitOptions {
  intervalMs?: number;
  timeoutMs?: number;
  baseline?: ReadonlySet<string> | null;
  targetCohortId?: string | null;
}

/** Pause between two polls of `GET /course/enrollments/me`. */
export const ENROLLMENT_WAIT_INTERVAL_MS = 1500;

/** How long to keep polling before giving up. */
export const ENROLLMENT_WAIT_TIMEOUT_MS = 20_000;

/**
 * Waits for Course to register the enrollment that a redeemed invitation triggers.
 * The enrollment is asynchronous (users outbox -> Kafka -> course), so the first reads
 * right after `redeem` can legitimately come back empty.
 */
@Injectable({ providedIn: 'root' })
export class EnrollmentWaitService {
  private readonly enrollmentsApi = inject(CourseEnrollmentsApiService);

  /** Reads the student's current enrollments once for reuse by the initial wait and retries. */
  loadBaseline(): Observable<ReadonlySet<string> | null> {
    return this.enrollmentsApi.getMyEnrollments(new HttpContext().set(SKIP_ERROR_TOAST, true)).pipe(
      take(1),
      timeout({ first: ENROLLMENT_WAIT_INTERVAL_MS }),
      map(enrollments => new Set(enrollments.map(enrollment => enrollment.enrollmentId))),
      catchError(() => of(null)),
      defaultIfEmpty(null),
    );
  }

  /**
   * Polls until the target cohort is present when one is supplied. Without a target, an
   * enrollment outside the supplied baseline ends the wait; if no baseline is supplied, the
   * first successful poll becomes the baseline so existing courses do not end the wait early.
   * Emits one outcome and completes; unsubscribing stops the polling.
   */
  waitForEnrollment(options: EnrollmentWaitOptions = {}): Observable<EnrollmentWaitOutcome> {
    const intervalMs = options.intervalMs ?? ENROLLMENT_WAIT_INTERVAL_MS;
    const timeoutMs = options.timeoutMs ?? ENROLLMENT_WAIT_TIMEOUT_MS;
    const targetCohortId = options.targetCohortId ?? null;

    return defer(() => {
      let baseline: ReadonlySet<string> | null = options.baseline ?? null;
      let answered = false;
      const poll$ = concat(of(undefined), timer(intervalMs, intervalMs)).pipe(
        exhaustMap(() =>
          this.enrollmentsApi
            .getMyEnrollments(new HttpContext().set(SKIP_ERROR_TOAST, true))
            .pipe(catchError(() => EMPTY)),
        ),
        tap(() => (answered = true)),
        filter(enrollments => {
          if (targetCohortId !== null && targetCohortId !== '') {
            return enrollments.some(enrollment => enrollment.cohortId === targetCohortId);
          }

          const ids = enrollments.map(enrollment => enrollment.enrollmentId);
          if (baseline === null) {
            baseline = new Set(ids);
            return false;
          }
          const known = baseline;
          return ids.some(id => !known.has(id));
        }),
        map((): EnrollmentWaitOutcome => 'enrolled'),
      );
      const timeout$ = timer(timeoutMs).pipe(
        map((): EnrollmentWaitOutcome => (answered ? 'timeout' : 'unreachable')),
      );

      return merge(poll$, timeout$).pipe(take(1));
    });
  }
}
