import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { EMPTY, Observable, catchError, expand, map, of, switchMap, timer } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { PRACTICAL_CHALLENGE_API_PATH } from '../../data-access/practical-challenges.service';

import {
  CohortRetestOverview,
  ConfirmRetestRequest,
  CreateRetestRequest,
  GradeReview,
  RetestBatch,
  RetestBatchesResponse,
  RetestCandidatesResponse,
  RetestPlan,
  isInProgress,
  normalizeCohortRetestEntry,
  normalizeRetestBatch,
  normalizeRetestCandidate,
  normalizeRetestPlan,
} from './challenge-retest.models';

/**
 * Endpoint of the retest of a challenge.
 * @param challengeId challenge identifier
 * @returns the base endpoint of the retest routes of the challenge
 */
export const retestEndpoint = (challengeId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/challenges/${encodeURIComponent(challengeId)}`;

/**
 * Endpoint of the batches of a challenge.
 * @param challengeId challenge identifier
 * @returns the endpoint that asks for and lists the batches
 */
export const retestBatchesEndpoint = (challengeId: string): string =>
  `${retestEndpoint(challengeId)}/retest-batches`;

/**
 * Endpoint that tells a student whether the grade of an attempt was revised.
 * @param attemptId attempt identifier
 * @returns the grade review endpoint
 */
export const gradeReviewEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/grade-review`;

/**
 * Endpoint of the retest overview of a course.
 * @param cohortId course cohort identifier
 * @returns the endpoint that tells, challenge by challenge, what the retest has to say
 */
export const cohortRetestOverviewEndpoint = (cohortId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/cohorts/${encodeURIComponent(cohortId)}/retest-overview`;

/** Time between two reads of an open batch that is still running, for the notices outside the retest page. */
export const OPEN_BATCH_POLL_MS = 10000;

/** Header the backend uses to answer the same batch to a repeated request. */
export const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';

/**
 * Retest of the submitted attempts of a challenge after its professor changed the tests or the rubric (el equipo del módulo).
 *
 * Every call is an event-driven Observable: the screen decides when to read, so it can poll a running batch and
 * stop. The backend answers the failures it explains (`409` a batch that is not ready, `404` a challenge that is
 * not the caller's) and the screen shows them, so the generic error toast is skipped.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeRetestService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Lists the submitted attempts of the challenge with what decides whether each can run again.
   * @param challengeId challenge identifier
   * @returns the attempts, oldest first
   */
  candidates(challengeId: string): Observable<RetestCandidatesResponse> {
    return this.httpService
      .get<RetestCandidatesResponse>(`${retestEndpoint(challengeId)}/retest-candidates`, {
        context: this.ownErrors(),
      })
      .pipe(map(response => ({ candidates: response.candidates.map(normalizeRetestCandidate) })));
  }

  /**
   * Reads what a retest of the challenge would do now: how many attempts have an older revision, how the system
   * will run them and the most AI calls it can make. A `404` (the feature is off or the challenge is not the
   * caller's) is the caller's to treat as "nothing to show".
   * @param challengeId challenge identifier
   * @returns the plan
   */
  plan(challengeId: string): Observable<RetestPlan> {
    return this.httpService
      .get<RetestPlan>(`${retestEndpoint(challengeId)}/retest-plan`, { context: this.ownErrors() })
      .pipe(map(normalizeRetestPlan));
  }

  /**
   * Reads, for every challenge of a course, how many attempts have an older revision and how its open batch
   * stands. A `404` (the feature is off or the caller has no access) is the caller's to treat as "nothing to show".
   * @param cohortId course cohort identifier
   * @returns one entry per challenge that has something to say
   */
  cohortOverview(cohortId: string): Observable<CohortRetestOverview> {
    return this.httpService
      .get<CohortRetestOverview>(cohortRetestOverviewEndpoint(cohortId), {
        context: this.ownErrors(),
      })
      .pipe(
        map(response => ({
          challenges: (response.challenges ?? []).map(normalizeCohortRetestEntry),
        })),
      );
  }

  /**
   * Lists the batches of the challenge, the newest first, with their headers only.
   * @param challengeId challenge identifier
   * @returns the batches, without their attempts
   */
  batches(challengeId: string): Observable<RetestBatchesResponse> {
    return this.httpService
      .get<RetestBatchesResponse>(retestBatchesEndpoint(challengeId), {
        context: this.ownErrors(),
      })
      .pipe(map(response => ({ batches: response.batches.map(normalizeRetestBatch) })));
  }

  /**
   * Asks for a batch. A repeated call with the same key and body answers with the batch already created.
   * @param challengeId challenge identifier
   * @param request the attempts to take (all the outdated ones when none) and an optional reason
   * @param idempotencyKey key of this intention, reused when the professor retries the same request
   * @returns the batch that was queued, without its summary yet
   */
  request(
    challengeId: string,
    request: CreateRetestRequest,
    idempotencyKey: string,
  ): Observable<RetestBatch> {
    return this.httpService
      .post<RetestBatch, CreateRetestRequest>(retestBatchesEndpoint(challengeId), request, {
        headers: { [IDEMPOTENCY_KEY_HEADER]: idempotencyKey },
        context: this.ownErrors(),
      })
      .pipe(map(normalizeRetestBatch));
  }

  /**
   * Reads a batch with its summary and the outcome of each attempt.
   * @param challengeId challenge identifier
   * @param batchId batch identifier
   * @returns the batch
   */
  batch(challengeId: string, batchId: string): Observable<RetestBatch> {
    return this.httpService
      .get<RetestBatch>(`${retestBatchesEndpoint(challengeId)}/${encodeURIComponent(batchId)}`, {
        context: this.ownErrors(),
      })
      .pipe(map(normalizeRetestBatch));
  }

  /**
   * Reads the newest batch of the challenge that was not confirmed yet, with its summary and attempts.
   * @param challengeId challenge identifier
   * @returns the open batch, or null when every batch was confirmed or there is none
   */
  openBatch(challengeId: string): Observable<RetestBatch | null> {
    return this.batches(challengeId).pipe(
      switchMap(response => {
        const open = response.batches.find(batch => batch.confirmedAt == null);
        return open === undefined ? of(null) : this.batch(challengeId, open.batchId);
      }),
    );
  }

  /**
   * Follows the open batch of the challenge: reads it now and again while its attempts run, then stops. A failed
   * read in between keeps the last answer and tries again on the next turn, so a short outage never freezes it.
   * @param challengeId challenge identifier
   * @param intervalMs time between two reads while the batch runs
   * @returns the open batch on every read, or null when there is none
   */
  watchOpenBatch(
    challengeId: string,
    intervalMs = OPEN_BATCH_POLL_MS,
  ): Observable<RetestBatch | null> {
    return this.openBatch(challengeId).pipe(
      expand(batch =>
        batch !== null && isInProgress(batch)
          ? timer(intervalMs).pipe(
              switchMap(() =>
                // error-toast-exempt: a notice; the next turn reads again.
                this.batch(challengeId, batch.batchId).pipe(catchError(() => of(batch))),
              ),
            )
          : EMPTY,
      ),
    );
  }

  /**
   * Puts a failed attempt of a batch back in the queue, when the failure is one a retry can change.
   * @param challengeId challenge identifier
   * @param batchId batch identifier
   * @param attemptId attempt of the failed item
   * @returns the batch with the item queued again
   */
  retry(challengeId: string, batchId: string, attemptId: string): Observable<RetestBatch> {
    return this.httpService
      .post<RetestBatch, Record<string, never>>(
        `${retestBatchesEndpoint(challengeId)}/${encodeURIComponent(batchId)}/attempts/${encodeURIComponent(attemptId)}/retry`,
        {},
        { context: this.ownErrors() },
      )
      .pipe(map(normalizeRetestBatch));
  }

  /**
   * Confirms the batch once: every attempt with a new grade gets it as the next grade revision.
   * @param challengeId challenge identifier
   * @param batchId batch identifier
   * @param request the attempts to leave out
   * @returns the batch with the final state of each attempt
   */
  confirm(
    challengeId: string,
    batchId: string,
    request: ConfirmRetestRequest,
  ): Observable<RetestBatch> {
    return this.httpService
      .post<RetestBatch, ConfirmRetestRequest>(
        `${retestBatchesEndpoint(challengeId)}/${encodeURIComponent(batchId)}/confirm`,
        request,
        { context: this.ownErrors() },
      )
      .pipe(map(normalizeRetestBatch));
  }

  /**
   * Tells a student, or the professor who teaches the attempt, whether the grade was revised by a retest.
   * @param attemptId attempt identifier
   * @returns whether, when, why and how many times; never who revised it
   */
  gradeReview(attemptId: string): Observable<GradeReview> {
    return this.httpService.get<GradeReview>(gradeReviewEndpoint(attemptId), {
      context: this.ownErrors(),
    });
  }

  private ownErrors(): HttpContext {
    return new HttpContext().set(SKIP_ERROR_TOAST, true);
  }
}
