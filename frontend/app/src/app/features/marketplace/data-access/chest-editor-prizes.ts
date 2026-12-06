import { ItemKind } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { auctionItemKind } from './auction-manage-view';
import { ItemType } from './catalog-manage.models';
import type { mapOffer } from './catalog-manage.service';
import {
  ChestEditorPrize,
  isChestEditorCoinsPrize,
  isChestEditorXpPrize,
} from './chest-editor-form';
import { chestPrizeLabel } from './chest-prize-display';
import { ChestPrizeResponse, ChestRarity, isItemPrize } from './chest.models';
import { ItemIcon, itemIconOf } from './item-icon';

/** A course offer as the manage listing sends it (`purpose=CHEST_PRIZE`, one page at a time). */
export type ChestCatalogOffer = Parameters<typeof mapOffer>[0];

/** What the editor knows of a course offer to name and draw a prize of it. */
export interface ChestEditorOfferInfo {
  readonly id: number;
  readonly name: string;
  readonly itemType: ItemType;
  readonly icon: ItemIcon;
}

/** One prize of the editor as the lists draw it. */
export interface ChestEditorPrizeItem {
  /** Editor id of the prize. */
  readonly id: number;
  readonly sourceOfferId: number | null;
  readonly name: string;
  readonly kind: ItemKind;
  readonly icon: ItemIcon;
  readonly rarity: ChestRarity;
}

/**
 * The editor prizes, in their order, with the name and icon to show. A prize of the saved chest is
 * shown by its frozen copy: tpi-market keeps it while the offer is sent again
 * (`ChestPrizeMerger`, DEC-032), so a paused, edited or deleted offer does not matter. Any other
 * prize is shown by the offer as it was when it was picked. A coins prize is the coin and an XP
 * prize the XP sprite, both named by their amount (DEC-035 H6, DEC-033): they have no offer.
 * @param prizes the editor prizes
 * @param savedPrizes prizes of the chest being edited; empty when creating
 * @param offers the course offers the editor knows: the picked ones and the visible page
 * @param i18n translation port, to name the coins and XP prizes in the active language
 * @returns one item per prize
 */
export function chestEditorPrizeItems(
  prizes: readonly ChestEditorPrize[],
  savedPrizes: readonly ChestPrizeResponse[],
  offers: readonly ChestEditorOfferInfo[],
  i18n: I18nPort,
  currentIcons: ReadonlyMap<number, ItemIcon> = new Map(),
): ChestEditorPrizeItem[] {
  // Coins and XP prizes have no offer, so they are not keyed by it.
  const saved = new Map(
    savedPrizes.filter(prize => isItemPrize(prize)).map(prize => [prize.sourceOfferId, prize]),
  );
  const current = new Map(offers.map(offer => [offer.id, offer]));
  return prizes.map(prize => {
    if (isChestEditorCoinsPrize(prize)) {
      return {
        id: prize.id,
        sourceOfferId: null,
        name: chestPrizeLabel({ rewardKind: 'COINS', coinAmount: prize.coinAmount }, '', i18n),
        kind: 'coin',
        icon: itemIconOf(undefined, null),
        rarity: prize.rarity,
      };
    }
    if (isChestEditorXpPrize(prize)) {
      return {
        id: prize.id,
        sourceOfferId: null,
        name: chestPrizeLabel({ rewardKind: 'XP', xpAmount: prize.xpAmount }, '', i18n),
        kind: 'xp',
        icon: itemIconOf(undefined, null),
        rarity: prize.rarity,
      };
    }
    const offerId = prize.sourceOfferId;
    const copy = offerId == null ? undefined : saved.get(offerId);
    if (copy) {
      return {
        id: prize.id,
        sourceOfferId: offerId,
        name: copy.name,
        kind: auctionItemKind(copy.itemType ?? undefined),
        // The offer's icon as the shop shows it today; the saved copy when the offer is unknown.
        icon:
          (offerId == null ? undefined : currentIcons.get(offerId)) ??
          itemIconOf(copy.itemType, copy, copy),
        rarity: prize.rarity,
      };
    }
    const offer = offerId == null ? undefined : current.get(offerId);
    return {
      id: prize.id,
      sourceOfferId: offerId,
      name: offer?.name ?? '',
      kind: auctionItemKind(offer?.itemType),
      icon: offer?.icon ?? itemIconOf(undefined, null),
      rarity: prize.rarity,
    };
  });
}
