import { ItemKind } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { ChestPrizeResponse } from './chest.models';
import { chestPrizeKind, chestPrizeLabel } from './chest-prize-display';
import { ItemIcon, itemIconOf } from './item-icon';

/** One prize sprite as the professor set it up: the item type (or coins), its shape and colour. */
export interface ChestPrizeIcon {
  readonly key: number;
  readonly name: string;
  readonly kind: ItemKind;
  readonly icon: ItemIcon;
}

/**
 * Sprites a chest card or row shows at most; the rest is a "+N". Four, so that the sprites and
 * the counter fit the narrow prizes box of a card.
 */
export const CHEST_PRIZE_ICON_LIMIT = 4;

/**
 * Sprites of the first prizes of a chest, in their order, with the icon each offer stored. A
 * coins prize is drawn as a coin and named by its amount.
 * @param prizes the chest prizes
 * @param i18n translation port, to name coins prizes in the active language
 * @param limit how many to return
 * @returns the icons to draw and how many prizes were left out
 */
export function chestPrizeIcons(
  prizes: readonly ChestPrizeResponse[],
  i18n: I18nPort,
  limit = CHEST_PRIZE_ICON_LIMIT,
): { readonly icons: readonly ChestPrizeIcon[]; readonly hidden: number } {
  const sorted = [...prizes].sort((a, b) => a.position - b.position);
  return {
    icons: sorted.slice(0, limit).map(prize => ({
      key: prize.prizeId,
      name: chestPrizeLabel(prize, prize.name, i18n),
      kind: chestPrizeKind(prize),
      icon: itemIconOf(prize.itemType, prize, prize),
    })),
    hidden: Math.max(0, sorted.length - limit),
  };
}
