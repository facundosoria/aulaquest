import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable, catchError, forkJoin, map, of } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import type { GradingPlanState } from '../../../challenges/practical-challenges/data-access/grading-plan.models';
import { gradingPlanEndpoint } from '../../../challenges/practical-challenges/data-access/grading-plan.service';

/** Path of the legacy grading rubric of a practical challenge (Desafíos prácticos). */
const rubricPath = (challengeId: string): string =>
  `/practical-challenge/challenges/${encodeURIComponent(challengeId)}/llm-grading-rubric`;

/** Whether the linked challenge already has criteria an AI corrector could grade with. */
export type CorrectorRubricStatus = 'ready' | 'missing' | 'failed';

/**
 * Whether the challenge a roadmap node links to already has something an AI corrector can grade
 * with.
 *
 * The rubric lives in two places. The legacy rubric (`llm-grading-rubric`) answers 204 for every
 * challenge now that the criteria live in the grading plan, whose AI items (`NON_DETERMINISTIC`)
 * are the real rubric. The challenge is `ready` when either one has something to grade with, so a
 * challenge whose plan has AI items never shows the "no rubric" warning. It never creates or
 * changes anything; a challenge with neither is `missing`, and when no source says `ready` and one
 * could not be read, the answer is `failed` so the editor offers a retry instead of a false
 * "missing".
 *
 * `ready` is as far as this contract goes: the grading service still needs its own prompt version
 * approved before the corrector runs, and no endpoint the frontend reads says so. Do not infer it
 * here: a wrong `missing` would block a node whose corrector works, and a wrong `ready` would
 * promise a corrector that never runs.
 */
@Injectable({ providedIn: 'root' })
export class AiCorrectorRubricService {
  private readonly http = inject(HttpGenericService);

  /**
   * Reads the legacy rubric and the active grading plan of the linked challenge.
   * @param challengeId challenge the node links to
   * @returns `ready` when either has criteria, `missing` when neither does, or `failed` when it
   *   could not be told
   */
  hasRubric(challengeId: string): Observable<CorrectorRubricStatus> {
    return forkJoin([this.legacyRubric(challengeId), this.activePlanHasAi(challengeId)]).pipe(
      map(([legacy, plan]): CorrectorRubricStatus => {
        if (legacy === 'ready' || plan === 'ready') return 'ready';
        return legacy === 'failed' || plan === 'failed' ? 'failed' : 'missing';
      }),
    );
  }

  private legacyRubric(challengeId: string): Observable<CorrectorRubricStatus> {
    return this.http
      .get<{ criteria?: readonly unknown[] } | null>(rubricPath(challengeId), {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        map((rubric): CorrectorRubricStatus =>
          Array.isArray(rubric?.criteria) && rubric.criteria.length > 0 ? 'ready' : 'missing',
        ),
        catchError(failureStatus),
      );
  }

  /** The plan new attempts use: `ready` when at least one of its items is graded by the AI. */
  private activePlanHasAi(challengeId: string): Observable<CorrectorRubricStatus> {
    return this.http
      .get<GradingPlanState | null>(gradingPlanEndpoint(challengeId), {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        map((plan): CorrectorRubricStatus =>
          plan?.active?.document?.items?.some(item => item.source === 'NON_DETERMINISTIC')
            ? 'ready'
            : 'missing',
        ),
        catchError(failureStatus),
      );
  }
}

/** A read that failed: a 404 says there is nothing there, anything else could not be told. */
function failureStatus(error: unknown): Observable<CorrectorRubricStatus> {
  return of(statusOf(error) === 404 ? 'missing' : 'failed');
}

/**
 * Status of an HTTP failure, as an `HttpErrorResponse` or as the problem details the interceptors
 * may leave behind.
 * @param error whatever the request threw
 * @returns the status code, or null when it carries none
 */
function statusOf(error: unknown): number | null {
  if (error instanceof HttpErrorResponse) return error.status;
  const problem = (error as { problem?: { status?: number } } | null)?.problem;
  return typeof problem?.status === 'number' ? problem.status : null;
}
