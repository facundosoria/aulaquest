import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { CHEST_EDITOR_HELP_TOPICS } from './chest-editor-help';

/** Who wrote the texts; Mercado owns the concept. */
const DEFINED = 'defined by the module team (Group 11, Mercado), 2026-11-04';

/** Evidence behind each help of the chest editor; only the spec reads this file, so it stays out of the bundle. */
export const CHEST_EDITOR_HELP_SOURCES: Readonly<
  Record<keyof typeof CHEST_EDITOR_HELP_TOPICS, HelpSources>
> = {
  showProbabilities: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/chest-prize-probabilities.ts (DEC-044)',
    'defined by the module team (Group 11, Mercado), 2026-10-29',
  ],
  purchaseLimit: [
    'tpi-market-vault: DEC-045 (period of the purchase limit, Buenos Aires time)',
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/chest-editor-form.ts (purchase limit fields)',
    DEFINED,
  ],
  prizes: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/chest-editor-form.ts (MAX_CHEST_PRIZES)',
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/chest-prize-offers.ts (boost by duration is blocked)',
    'tpi-market-vault: DEC-032 (the chest keeps a copy of each prize)',
    DEFINED,
  ],
  rarities: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/chest-prize-probabilities.ts (rarity by weight, then a prize of that rarity)',
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/chest-editor-form.ts (suggestedRarity)',
    DEFINED,
  ],
};
