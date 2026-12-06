import { Tone } from '@2026-p4-fe/ui';

import { ChestRarity, compareRarity } from '../../data-access/chest.models';

/**
 * Kit tone of the badge of each chest rarity (US-12002, DEC-031). All four take `primary`: its
 * colours come from variables, so `chestRarityBadgeStyle` paints it grey, blue, violet or amber.
 * The other tones cannot carry the rarity colour: `secondary` shares the variables of `primary`
 * (Rare and Epic would look alike) and the sober appearance paints `gold` with fixed colours.
 * TODO(ui-kit#382): rarity tones in the kit.
 */
export const CHEST_RARITY_TONES: Readonly<Record<ChestRarity, Tone>> = {
  COMMON: 'primary',
  RARE: 'primary',
  EPIC: 'primary',
  LEGENDARY: 'primary',
};

/**
 * Colour of each chest rarity (DEC-031): grey, blue, violet and amber, the same in every theme and
 * appearance. The accent tokens change with the theme (the secondary accent is teal or grey in the
 * sober appearance), so Rare and Epic do not use them; the kit's categorical palette is fixed.
 * TODO(ui-kit#382): rarity tones in the kit, so the badges need no variables of their own.
 */
export const CHEST_RARITY_TOKENS: Readonly<Record<ChestRarity, string>> = {
  COMMON: 'var(--text-muted)',
  RARE: 'var(--category-1)',
  EPIC: 'var(--category-5)',
  LEGENDARY: 'var(--category-6)',
};

/**
 * Returns the kit tone of the badge of a chest rarity; `primary` also when it is null or unknown,
 * so `chestRarityBadgeStyle` (grey for an unknown rarity) still colours it.
 */
export function chestRarityTone(rarity: string | undefined | null): Tone {
  if (!rarity || !(rarity in CHEST_RARITY_TONES)) {
    return 'primary';
  }
  return CHEST_RARITY_TONES[rarity as ChestRarity];
}

/**
 * Returns the CSS variable token corresponding to a chest rarity tier.
 * Defaults to 'var(--text-muted)' if null, undefined or unknown.
 */
export function chestRarityToken(rarity: string | undefined | null): string {
  if (!rarity || !(rarity in CHEST_RARITY_TOKENS)) {
    return 'var(--text-muted)';
  }
  return CHEST_RARITY_TOKENS[rarity as ChestRarity];
}

/**
 * Colours of a `generic-badge` with the `primary` tone (`chestRarityTone`) for a chest rarity, set
 * on the badge itself through the variables of that tone: a soft tint for the fill, and the colour
 * mixed with the text colour for the label and the border, as the kit recommends for its
 * categorical palette (never the bright colour alone on text).
 * TODO(ui-kit#382): drop it once the kit has rarity tones.
 */
export function chestRarityBadgeStyle(rarity: string | undefined | null): Record<string, string> {
  const color = chestRarityToken(rarity);
  const fill = `color-mix(in srgb, ${color} 16%, var(--bg-surface))`;
  const text = `color-mix(in srgb, ${color} 55%, var(--text-primary))`;
  const border = `color-mix(in srgb, ${color} 50%, var(--bg-surface))`;
  return { '--badge-bg': fill, '--badge-text': text, '--badge-border': border };
}

/**
 * Returns the CSS class name for styling a chest rarity badge or glow (e.g. 'rarity-common').
 */
export function chestRarityClass(rarity: string | undefined | null): string {
  if (!rarity) {
    return 'rarity-common';
  }
  return `rarity-${String(rarity).toLowerCase()}`;
}

/**
 * Returns the i18n dictionary key for a chest rarity label.
 */
export function chestRarityLabelKey(rarity: string | undefined | null): string {
  if (!rarity) {
    return 'marketplace.chests.rarity.common';
  }
  return `marketplace.chests.rarity.${String(rarity).toLowerCase()}`;
}

/**
 * Finds the highest rarity among a list of items/prizes.
 * Defaults to 'COMMON' if empty or invalid.
 */
export function bestPrizeRarity(
  prizes: readonly { readonly rarity?: ChestRarity | null }[] | undefined | null,
): ChestRarity {
  if (!prizes || prizes.length === 0) {
    return 'COMMON';
  }
  return prizes.reduce<ChestRarity>((best, item) => {
    if (!item.rarity) return best;
    return compareRarity(item.rarity, best) > 0 ? item.rarity : best;
  }, 'COMMON');
}
