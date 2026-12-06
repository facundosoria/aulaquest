import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { type Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import type { ChallengeCopyOperation, ChallengeCopyRequest } from './challenge-copy.models';

/** Copy of a Motor challenge into a course cohort (F-06), with its asynchronous operation. */
@Injectable({ providedIn: 'root' })
export class ChallengeCopyService {
  private readonly http = inject(HttpGenericService);
  /** The Motor base the UI already talks to; the gateway routes `/api/engine-challenge/**`. */
  private readonly endpoint = '/engine-challenge/challenges';

  /**
   * Starts (or replays) the copy of a challenge into a cohort.
   *
   * @param challengeId the source challenge
   * @param destinationCourseCohortId the course the copy belongs to
   * @param idempotencyKey key kept while the same copy is retried (8..128 ASCII characters)
   * @returns the operation: `COMPLETED` (201, or 200 when it already existed), `PENDING` (202) or
   *   `FAILED` (200)
   */
  copyToCohort(
    challengeId: string,
    destinationCourseCohortId: string,
    idempotencyKey: string,
  ): Observable<ChallengeCopyOperation> {
    const body: ChallengeCopyRequest = { destinationCourseCohortId };
    return this.http.post<ChallengeCopyOperation>(
      `${this.endpoint}/${encodeURIComponent(challengeId)}/copy-to-cohort`,
      body,
      {
        headers: { 'Idempotency-Key': idempotencyKey },
        context: quiet(),
      },
    );
  }

  /**
   * Reads one copy operation; the screen polls it while it is `PENDING`.
   *
   * @param operationId the operation the copy answered with
   */
  copyOperation(operationId: string): Observable<ChallengeCopyOperation> {
    return this.http.get<ChallengeCopyOperation>(
      `${this.endpoint}/copy-operations/${encodeURIComponent(operationId)}`,
      { context: quiet() },
    );
  }
}

/** A copy failure is told by the wizard in its own words, never by the global toast on top. */
function quiet(): HttpContext {
  return skipErrorToast();
}
