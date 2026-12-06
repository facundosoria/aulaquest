import { InjectionToken } from '@angular/core';

import { environment } from '../../../../environments/environment';

/**
 * Whether the cohort summary reads and shows the free-text comments of the survey. It reads
 * `environment.surveyCommentsEnabled`, the same switch as the comments of the KPI dashboard, off in
 * production until Courses sends the comments in an order that does not tell when each one was
 * written (tpi-course#287): shuffling them here only hides that order on screen, the network still
 * shows it. With it off the block is not created and nothing is asked of Courses. A spec provides
 * its own value.
 */
export const COHORT_SURVEY_COMMENTS_ENABLED = new InjectionToken<boolean>(
  'COHORT_SURVEY_COMMENTS_ENABLED',
  {
    providedIn: 'root',
    factory: (): boolean => environment.surveyCommentsEnabled,
  },
);
