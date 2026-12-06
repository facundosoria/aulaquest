import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { PracticalChallengeResponse } from './challenge-authoring.models';
import {
  CreateRecalculationRequest,
  GradingRecalculation,
  RecalculationOutcome,
  RecalculationPreview,
  ResolutionKind,
  ResolveRecalculationRequest,
} from './grading-recalculation.models';
import { PRACTICAL_CHALLENGE_API_PATH, challengeEndpoint } from './practical-challenges.service';

/**
 * Endpoint of the recalculations of one challenge row (the base or a variant).
 * @param challengeId id of the row
 * @returns the endpoint that previews and starts a recalculation
 */
export const recalculationsEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/grading-recalculations`;

/**
 * Endpoint of one recalculation, with its outcomes.
 * @param recalculationId id of the recalculation
 * @returns the endpoint that reads it
 */
export const recalculationEndpoint = (recalculationId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/grading-recalculations/${encodeURIComponent(recalculationId)}`;

/**
 * Endpoint that decides one conflict of a recalculation.
 * @param recalculationId id of the recalculation
 * @param attemptId id of the attempt in conflict
 * @returns the resolution endpoint
 */
export const recalculationResolutionEndpoint = (
  recalculationId: string,
  attemptId: string,
): string =>
  `${recalculationEndpoint(recalculationId)}/items/${encodeURIComponent(attemptId)}/resolution`;

/**
 * Grade recalculation of a challenge row after its grading plan changed (challenge-pools.md, section 7.3).
 *
 * Every call is an Observable the page decides when to make. The backend answers its refusals (422, 403, 404, 409)
 * with a problem body the page explains, so the generic error toast is skipped.
 */
@Injectable({ providedIn: 'root' })
export class GradingRecalculationService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reads the title of the row, so the page can name what it recalculates.
   * @param challengeId id of the row
   * @returns the challenge
   */
  challenge(challengeId: string): Observable<PracticalChallengeResponse> {
    return this.httpService.get<PracticalChallengeResponse>(challengeEndpoint(challengeId), {
      context: this.ownErrors(),
    });
  }

  /**
   * Shows what a recalculation with the plan version would change. Changes nothing.
   * @param challengeId id of the row
   * @param planVersionId the active plan version of the row
   * @returns the affected attempts and the problems, grouped by the version each attempt was graded with
   */
  preview(challengeId: string, planVersionId: string): Observable<RecalculationPreview> {
    return this.httpService.get<RecalculationPreview>(
      `${recalculationsEndpoint(challengeId)}/preview`,
      // Query parameters are not converted by the case converter, so the wire name is written here.
      { params: { plan_version_id: planVersionId }, context: this.ownErrors() },
    );
  }

  /**
   * Starts the recalculation. The backend answers 201 with every outcome.
   * @param challengeId id of the row
   * @param request the active plan version and the reason
   * @returns the recalculation with its outcomes
   */
  recalculate(
    challengeId: string,
    request: CreateRecalculationRequest,
  ): Observable<GradingRecalculation> {
    return this.httpService.post<GradingRecalculation, CreateRecalculationRequest>(
      recalculationsEndpoint(challengeId),
      request,
      { context: this.ownErrors() },
    );
  }

  /**
   * Reads a recalculation again, with its outcomes.
   * @param recalculationId id of the recalculation
   * @returns the recalculation
   */
  read(recalculationId: string): Observable<GradingRecalculation> {
    return this.httpService.get<GradingRecalculation>(recalculationEndpoint(recalculationId), {
      context: this.ownErrors(),
    });
  }

  /**
   * Decides a conflict. Keeping the manual grade appends nothing; taking the recalculated one appends a revision.
   * @param recalculationId id of the recalculation
   * @param attemptId id of the attempt in conflict
   * @param resolution the decision
   * @returns the outcome, now resolved
   */
  resolve(
    recalculationId: string,
    attemptId: string,
    resolution: ResolutionKind,
  ): Observable<RecalculationOutcome> {
    return this.httpService.post<RecalculationOutcome, ResolveRecalculationRequest>(
      recalculationResolutionEndpoint(recalculationId, attemptId),
      { resolution },
      { context: this.ownErrors() },
    );
  }

  private ownErrors(): HttpContext {
    return new HttpContext().set(SKIP_ERROR_TOAST, true);
  }
}
