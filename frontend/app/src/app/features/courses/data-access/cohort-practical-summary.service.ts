import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  CohortPracticalSummary,
  parseCohortPracticalSummary,
} from './cohort-practical-summary.models';

/**
 * Path of the attempt summary of one cohort in Prácticos, relative to `environment.apiUrl`.
 *
 * @param cohortId cohort whose practical attempts are read; Prácticos calls it `courseId`.
 * @returns the path of the summary.
 */
export const cohortPracticalSummaryEndpoint = (cohortId: string): string =>
  `/practical-challenge/courses/${encodeURIComponent(cohortId)}/attempts/summary`;

/**
 * Reads the practical attempt figures of a cohort. Prácticos answers ADMIN, GESTOR and the
 * PROFESSOR who teaches the cohort; anyone else gets a 403, and a 503 when it cannot confirm the
 * course. The block of the summary tab explains its own failure, so the global toast stays quiet.
 *
 * The query is an `httpResource` that sends nothing while the cohort id is `undefined`. It must be
 * created in an injection context.
 */
@Injectable({ providedIn: 'root' })
export class CohortPracticalSummaryService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param cohortId id of the cohort, or `undefined` while it is not ready to be read.
   */
  summaryResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<CohortPracticalSummary | undefined> {
    return this.http.resource<CohortPracticalSummary>(
      () => {
        const id = cohortId();
        return id
          ? {
              url: cohortPracticalSummaryEndpoint(id),
              context: new HttpContext().set(SKIP_ERROR_TOAST, true),
            }
          : undefined;
      },
      { parse: parseCohortPracticalSummary },
    );
  }
}
