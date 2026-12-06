import { Signal, inject, linkedSignal } from '@angular/core';

import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../../../core/services/user-capabilities.service';

/**
 * A permission check that keeps its last answer while the capability snapshot is being read again.
 *
 * After every Users mutation the app refreshes that snapshot, and until it is back `can()` answers
 * `false` for platform capabilities (fail closed). A screen gated on it would flash "no access" and
 * rebuild itself, losing its scroll, filters and chosen area. The last answer is kept only while
 * the snapshot is loading again; once it is ready the answer follows it, and when the snapshot
 * failed to load the check is closed, so a real revocation or an error never keeps an old grant.
 * Call it in an injection context.
 */
export function latched(read: () => boolean): Signal<boolean> {
  const capabilities = inject(UserCapabilitiesService);
  return linkedSignal<{ state: CapabilityLoadState; value: boolean }, boolean>({
    source: () => ({ state: capabilities.state(), value: read() }),
    computation: (next, previous) => {
      if (next.state === 'ready') return next.value;
      if (next.state === 'error') return false;
      return previous?.value ?? next.value;
    },
  });
}
