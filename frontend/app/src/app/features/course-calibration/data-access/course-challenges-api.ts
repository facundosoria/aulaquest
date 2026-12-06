import { inject, Injectable } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { catchError, map, of } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { CohortChallengesService } from '../../community/data-access/cohort-challenges.service';
import { CalibrationResource, coursePath, QUIET_WIRE, safe } from './course-calibration-api';
import { CourseChallengeCalibrations } from './course-challenges.models';

/**
 * Reads how each challenge of a course is graded (`GET /courses/{id}/calibration/challenges`), and
 * the names Roadmap gives them: llm-service answers the ids only.
 */
@Injectable({ providedIn: 'root' })
export class CourseChallengesCalibrationService {
  private readonly http = inject(HttpGenericService);
  private readonly cohortChallenges = inject(CohortChallengesService);

  /**
   * @param courseId course cohort, or undefined to stay idle
   * @returns the challenges with their calibration; the screen shows its own failure
   */
  challengesResource(
    courseId: () => string | undefined,
  ): CalibrationResource<CourseChallengeCalibrations> {
    return safe(
      this.http.resource<CourseChallengeCalibrations>(() => {
        const id = courseId();
        return id
          ? { url: `${coursePath(id)}/calibration/challenges`, context: QUIET_WIRE.context }
          : undefined;
      }),
    );
  }

  /**
   * @param courseId course cohort, or undefined to stay idle
   * @returns the names by challenge id; empty when Roadmap does not answer (the section then says
   *   "Desafío sin nombre" instead of failing)
   */
  titlesResource(courseId: () => string | undefined): CalibrationResource<Map<string, string>> {
    return safe(
      rxResource<Map<string, string>, string | undefined>({
        params: courseId,
        stream: ({ params }) =>
          this.cohortChallenges.list(params).pipe(
            map(
              list =>
                new Map(list.flatMap(item => (item.title ? [[item.challengeId, item.title]] : []))),
            ),
            catchError(() => of(new Map<string, string>())),
          ),
      }),
    );
  }
}
