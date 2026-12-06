import { HttpContext, HttpHeaders, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { SingleAssignment } from './function-models.models';
import { EvaluationTeam, EvaluationTeamFunction } from './evaluation-team.models';

/** The team of the organization, through the Gateway. */
export const EVALUATION_TEAM_URL = '/llm/model-assignments/evaluation-team';

/** The screen tells these failures itself, so they raise no global toast. */
const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** Reads and assigns the models of the evaluation and calibration team. */
@Injectable({ providedIn: 'root' })
export class EvaluationTeamService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param when whether to fetch
   * @returns the four functions of the team with credential, model, limits and family warning
   */
  resource(when: () => boolean): HttpResourceRef<EvaluationTeam | undefined> {
    return this.http.resource<EvaluationTeam>(() =>
      when() ? { url: EVALUATION_TEAM_URL, context: quiet() } : undefined,
    );
  }

  /**
   * Assigns the model of a team function; the organization of the session owns the assignment.
   *
   * @param fn the second evaluator, the arbiter or the copilot
   * @param deploymentId the model
   * @param idempotencyKey key of this submission
   * @returns the saved assignment
   */
  assign(
    fn: EvaluationTeamFunction,
    deploymentId: string,
    idempotencyKey: string,
  ): Observable<SingleAssignment> {
    return this.http.put<SingleAssignment>(
      `/llm/model-assignments/${fn}`,
      { modelDeploymentId: deploymentId },
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: quiet() },
    );
  }
}
