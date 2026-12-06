import { InjectionToken } from '@angular/core';

import { environment } from '../../../../../environments/environment';

/**
 * Whether the base challenge editor offers the variants tab (the variant pool of a practical
 * challenge). It reads `environment.variantsEnabled`; a spec provides its own value.
 */
export const CHALLENGE_VARIANTS_ENABLED = new InjectionToken<boolean>(
  'CHALLENGE_VARIANTS_ENABLED',
  {
    providedIn: 'root',
    factory: () => environment.variantsEnabled,
  },
);
