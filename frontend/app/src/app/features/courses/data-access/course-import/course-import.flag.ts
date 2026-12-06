import { InjectionToken } from '@angular/core';

import { environment } from '../../../../../environments/environment';

/**
 * Whether the course list offers creating a whole course from one JSON document. It reads
 * `environment.courseJsonImportEnabled`; a spec provides its own value.
 */
export const COURSE_JSON_IMPORT_ENABLED = new InjectionToken<boolean>(
  'COURSE_JSON_IMPORT_ENABLED',
  {
    providedIn: 'root',
    factory: (): boolean => environment.courseJsonImportEnabled,
  },
);
