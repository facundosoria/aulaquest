import { InjectionToken, inject } from '@angular/core';

import { BackofficeCourseParametersApi } from './backoffice-course-parameters.api';
import { CourseParametersApi } from './course-parameters.models';

/**
 * Port of the course parameters editor. The module that embeds the editor provides its own
 * implementation, which owns the data of each course:
 *
 * ```ts
 * providers: [{ provide: COURSE_PARAMETERS_API, useClass: CourseCohortParametersApi }]
 * ```
 *
 * Without a provider it falls back to the Backoffice implementation, which only knows the
 * defaults of the system, so the editor shows them read-only.
 */
export const COURSE_PARAMETERS_API = new InjectionToken<CourseParametersApi>(
  'COURSE_PARAMETERS_API',
  { providedIn: 'root', factory: (): CourseParametersApi => inject(BackofficeCourseParametersApi) },
);
