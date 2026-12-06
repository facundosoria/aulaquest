import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';

import { IntegrityResolution, IntegrityResolutionRequest } from './integrity-resolution.models';

/** Base path of the professor's integrity review (HU115-HU117). */
export const INTEGRITY_PATH = '/theoretical-challenge/corrections/integrity';

/**
 * Builds the endpoint that resolves one integrity alert (HU116).
 * @param evaluationId the evaluation the alert belongs to, as the review detail lists it
 * @param flagId the alert to resolve
 * @returns the `PATCH /corrections/integrity/{evaluationId}/flags/{flagId}` endpoint
 */
export const integrityFlagEndpoint = (evaluationId: string, flagId: string): string =>
  `${INTEGRITY_PATH}/${evaluationId}/flags/${flagId}`;

/**
 * Resolves integrity alerts of the professor's evaluations. The identity comes from the gateway, so the
 * request never carries who decides.
 */
@Injectable({ providedIn: 'root' })
export class IntegrityResolutionService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Discards an alert or annuls its question or its attempt (HU116). Grading is an imperative mutation,
   * so it stays an Observable.
   * @param evaluationId the evaluation the alert belongs to
   * @param flagId the alert to resolve
   * @param request the decision and, to annul, its reason
   * @returns the resolved alert with the grade before and after
   */
  resolve(
    evaluationId: string,
    flagId: string,
    request: IntegrityResolutionRequest,
  ): Observable<IntegrityResolution> {
    return this.httpService.patch<IntegrityResolution, IntegrityResolutionRequest>(
      integrityFlagEndpoint(evaluationId, flagId),
      request,
      { context: skipErrorToast() },
    );
  }
}
