import { InjectionToken } from '@angular/core';

import { environment } from '../../../../../../environments/environment';

/**
 * Whether the KPI dashboard reads and shows the open comments of a survey. It reads
 * `environment.surveyCommentsEnabled`, off in production until T02 (Cursos) sends the comments in a
 * verified privacy-safe order (deployment and random UUIDs confirmed, tpi-course#287/#292).
 * With it off the block is not created and nothing is asked of T02. A spec provides its own value.
 */
export const SURVEY_COMMENTS_ENABLED = new InjectionToken<boolean>('SURVEY_COMMENTS_ENABLED', {
  providedIn: 'root',
  factory: (): boolean => environment.surveyCommentsEnabled,
});
