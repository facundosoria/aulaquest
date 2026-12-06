import { InjectionToken } from '@angular/core';

import { environment } from '../../../environments/environment';

/**
 * Base path of the backend API (`/api`). Feature code that cannot go through
 * `HttpGenericService` (a `sendBeacon` or `keepalive` fetch on page exit) builds
 * its URLs from this token instead of reading `environment` itself.
 */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: (): string => environment.apiUrl,
});
