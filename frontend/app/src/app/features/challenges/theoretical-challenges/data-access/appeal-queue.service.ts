import { Injectable, inject } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';
import { Observable } from 'rxjs';

import { HttpGenericService, withSkipErrorToast, skipErrorToast } from '../../../../core/http';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';

import { PendingAppeal, ResolveAppealRequest, ResolvedAppeal } from './appeal.models';
import { CORRECTIONS_PATH } from './manual-correction.service';

/** Base path of the professor's appeals (HU122). */
export const APPEALS_PATH = `${CORRECTIONS_PATH}/appeals`;

/** How many appeals wait for the professor; read by `AppealsCountService`, per challenge. */
export const APPEALS_COUNT_PATH = `${APPEALS_PATH}/count`;

/**
 * Builds the endpoint that resolves one appeal (HU122).
 * @param appealId the appeal, as the queue returned it
 * @returns the `POST /corrections/appeals/{appealId}/resolve` endpoint
 */
export const resolveAppealEndpoint = (appealId: string): string =>
  `${APPEALS_PATH}/${appealId}/resolve`;

/**
 * Access to the professor's appeals (HU122). Like the correction queue it is anonymous (HU56):
 * nothing here reads or sends who the student is nor which attempt the answer came from.
 */
@Injectable({ providedIn: 'root' })
export class AppealQueueService {
  private readonly httpService = inject(HttpGenericService);
  private readonly cohortContext = inject(CohortContextFacade);

  /**
   * The pending appeals of the professor's contents, oldest first. Each page that asks gets its own
   * list, read on every visit, so it never shows the one of an earlier visit. Call it in an injection
   * context.
   * @param challengeId narrows the list to every version of one challenge; the back filters it, since
   * the engine only knows the first content of a challenge
   * @returns the reactive list
   */
  pending(
    challengeId: () => string | undefined = () => undefined,
  ): HttpResourceRef<PendingAppeal[] | undefined> {
    return this.httpService.resource<PendingAppeal[]>(() => {
      // Without a course the back only lists contents outside any course: wait for the one loading.
      if (this.cohortContext.isLoading()) return undefined;
      const cohort = this.cohortContext.cohort()?.id;
      const challenge = challengeId();
      const query = new URLSearchParams({
        ...(cohort ? { cohortId: cohort } : {}),
        ...(challenge ? { challenge_id: challenge } : {}),
      }).toString();
      // The appeal queue shows a failed read in its own error state.
      return withSkipErrorToast(query ? `${APPEALS_PATH}?${query}` : APPEALS_PATH);
    });
  }

  /**
   * Resolves an appeal: keeps the grade or changes it, always with an answer for the student.
   * The screen shows the failure next to the form, so it raises no global toast.
   * @param appealId the appeal to resolve
   * @param request the decision, the new grade (only when modifying) and the answer
   * @returns the resolved appeal
   */
  resolve(appealId: string, request: ResolveAppealRequest): Observable<ResolvedAppeal> {
    return this.httpService.post<ResolvedAppeal, ResolveAppealRequest>(
      resolveAppealEndpoint(appealId),
      request,
      { context: skipErrorToast() },
    );
  }
}
