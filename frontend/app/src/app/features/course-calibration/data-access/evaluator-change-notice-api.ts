import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, SafeResource, safeResource } from '../../../core/http';
import { failureAnswer } from './calibration.models';
import { coursePath, QUIET_WIRE } from './course-calibration-api';

/** What the teacher answers: keep the current evaluator or switch to the one offered. */
export type EvaluatorNoticeDecision = 'KEEP' | 'SWITCH';

/**
 * `GET .../evaluator-change-notice` (200): the admin changed the evaluator the course could use.
 * Field names are the server's wire names (snake_case), kept as the backend contract defines them.
 */
export interface EvaluatorChangeNotice {
  kept_deployment_id: string;
  kept_model: string;
  offered_deployment_id: string;
  offered_model: string;
  created_at: string;
}

/** Code of the 409 when the model the admin offered can no longer be calibrated. */
export const CANDIDATE_NOT_ACTIVATABLE_CODE = 'LLM_CANDIDATE_NOT_ACTIVATABLE';

/**
 * How the screen tells a refused decision: `gone` (404) is told by hiding the notice, and `changed`
 * (409 `CONFLICT`) by reading it again: it was answered elsewhere, or the admin changed the offer.
 */
export type NoticeFailure = 'gone' | 'changed' | 'notActivatable' | 'forbidden' | 'failed';

/**
 * The notice that the admin changed the evaluator model, and the teacher's answer. Quiet: the
 * screen explains its own failures.
 */
@Injectable({ providedIn: 'root' })
export class EvaluatorChangeNoticeService {
  private readonly http = inject(HttpGenericService);

  /** The pending notice of the course; `null` when there is none (204). Idle without a course. */
  noticeResource(courseId: () => string | undefined): SafeResource<EvaluatorChangeNotice | null> {
    return safeResource(
      this.http.resource<EvaluatorChangeNotice | null>(() => {
        const id = courseId();
        return id
          ? { url: `${coursePath(id)}/evaluator-change-notice`, context: QUIET_WIRE.context }
          : undefined;
      }),
    );
  }

  /** Answers the notice; the server closes it, so the next read is a 204. */
  decide(courseId: string, decision: EvaluatorNoticeDecision): Observable<EvaluatorChangeNotice> {
    return this.http.post<EvaluatorChangeNotice>(
      `${coursePath(courseId)}/evaluator-change-notice/decision`,
      { decision },
      QUIET_WIRE,
    );
  }
}

/**
 * @param failure a refused decision
 * @returns what the screen has to tell about it
 */
export function noticeFailureOf(failure: unknown): NoticeFailure {
  const answer = failureAnswer(failure);
  if (answer?.status === 404) return 'gone';
  if (answer?.status === 403) return 'forbidden';
  if (answer?.status === 409) {
    // Answered elsewhere (a retry is a 404) or the admin refreshed the offer: read it again.
    return answer.body?.['code'] === CANDIDATE_NOT_ACTIVATABLE_CODE ? 'notActivatable' : 'changed';
  }
  return 'failed';
}
