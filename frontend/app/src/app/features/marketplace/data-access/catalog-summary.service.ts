import { Injectable, inject } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';

import { HttpGenericService, skipErrorToast } from '../../../core/http';

import { CohortCatalogSummary } from './catalog-summary.models';

/** Upper bound accepted by tpi-market for one summary request. */
export const MAX_SUMMARY_COURSE_IDS = 50;

/**
 * Batched catalog summary of the cohorts shown by the marketplace cohort
 * picker: one request per page of cards instead of one per card.
 *
 * It does not set `SKIP_CASE_CONVERSION`: tpi-market answers in snake_case
 * (`course_id`, `active_offers`, ...) and the global case-converter interceptor
 * turns the keys into camelCase.
 */
@Injectable({ providedIn: 'root' })
export class CatalogSummaryService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query for the summary of `courseIds()`. Stays idle while there
   * are no ids, and re-fetches whenever the set of ids changes. Ids beyond
   * {@link MAX_SUMMARY_COURSE_IDS} are not requested. Quiet on failure: the picker never asked
   * for it and each card shows a dash instead of its figures.
   */
  summaryResource(
    courseIds: () => readonly string[],
  ): HttpResourceRef<CohortCatalogSummary[] | undefined> {
    return this.httpService.resource<CohortCatalogSummary[]>(() => {
      const ids = [...new Set(courseIds())].slice(0, MAX_SUMMARY_COURSE_IDS);
      if (ids.length === 0) {
        return undefined;
      }
      const query = ids.map(id => encodeURIComponent(id)).join(',');
      return {
        url: `/api/market/courses/catalog/summary?courseIds=${query}`,
        context: skipErrorToast(),
      };
    });
  }
}
