import { effect, inject, untracked } from '@angular/core';

import { OrganizationScopedStorageService } from './organization-scoped-storage.service';

/**
 * Runs `reset` when the active organization or account changes, never on the first value.
 * A screen uses it to drop drafts, open drawers and feedback that belong to the previous scope,
 * so nothing typed for organization A shows up under organization B.
 *
 * Call it from an injection context (a field initializer or the constructor).
 */
export function resetOnOrganizationScopeChange(reset: () => void): void {
  const scope = inject(OrganizationScopedStorageService).scope;
  let previous: string | undefined;
  effect(() => {
    const current = scope();
    const changed = previous !== undefined && previous !== current;
    previous = current;
    if (changed) untracked(reset);
  });
}
