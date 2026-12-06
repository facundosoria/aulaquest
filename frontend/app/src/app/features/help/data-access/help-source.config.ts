import { InjectionToken } from '@angular/core';

import { environment } from '../../../../environments/environment';

/**
 * Where the Help Center reads its guides from. `false` keeps the guides written by hand; `true`
 * reads the manual of the person's audience from llm-service. The single switch of the migration
 * (`environment.helpFromManual`); a spec provides its own value.
 */
export const HELP_FROM_MANUAL = new InjectionToken<boolean>('HELP_FROM_MANUAL', {
  providedIn: 'root',
  factory: (): boolean => environment.helpFromManual,
});
