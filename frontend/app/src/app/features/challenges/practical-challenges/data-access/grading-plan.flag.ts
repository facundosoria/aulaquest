import { InjectionToken } from '@angular/core';

import { environment } from '../../../../../environments/environment';

/**
 * Whether the rubric tab edits the hybrid grading plan (`/grading-plan`) instead of the legacy
 * rubric. It reads `environment.gradingPlanEnabled`; a spec provides its own value.
 */
export const GRADING_PLAN_ENABLED = new InjectionToken<boolean>('GRADING_PLAN_ENABLED', {
  providedIn: 'root',
  factory: () => environment.gradingPlanEnabled,
});
