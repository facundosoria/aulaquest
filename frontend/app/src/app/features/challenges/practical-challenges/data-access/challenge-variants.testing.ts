import { signal } from '@angular/core';

import { ChallengeVariantRow, VariantsLoadState } from './challenge-variants.models';

/**
 * Stand-in for `ChallengeVariantsService` in the specs of the editor page: an empty pool, not a
 * base, and no requests. A spec that needs a base overrides the signals it cares about.
 * @returns the fields the page reads, with no-op actions
 */
export const challengeVariantsStub = () => ({
  rows: signal<ChallengeVariantRow[]>([]),
  baseRow: signal<ChallengeVariantRow | undefined>(undefined),
  isBaseSelected: signal(false),
  isVariantSelected: signal(false),
  loadState: signal<VariantsLoadState>('ready'),
  creating: signal(false),
  retryingId: signal<string | null>(null),
  removingId: signal<string | null>(null),
  actionError: signal<null>(null),
  focusRowId: signal<string | null>(null),
  select: (): void => undefined,
  reload: (): void => undefined,
  createVariant: (_name?: string): void => undefined,
  retryVariant: (): void => undefined,
  removeVariant: (): void => undefined,
});
