import { ITEM_RECAP_KINDS } from '../../data-access/node-feedback.service';
import type { AttemptSettlementStep } from './attempt-settlement.service';
import { ABSORB_FAILURE_EFFECT, ConsumedItem } from './attempt-summary';

/** One consumed item, with the keys of the name and of the sentence that says what it did. */
export interface ItemRow {
  item: ConsumedItem;
  /** The name to translate when the inventory gives none: the one of its effect. */
  nameKey: string;
  hintKey: string;
}

/**
 * Which boosts had nothing to multiply in a settled attempt: no coins earned for the coin boost, no
 * XP for the XP one. False when the gain is not known yet, so the recap only says so when it is sure,
 * and on a grade change, whose adjustment can net the coins to 0 without the boost lacking a gain.
 * @param step the settlement of the attempt
 * @returns for an item effect, whether its boost had no gain to add to
 */
export const noGainOf = (step: AttemptSettlementStep): ((effect: string) => boolean) => {
  if ((step.kind === 'settled' || step.kind === 'nothing') && step.adjusted) return () => false;
  const coinsUnavailable = 'coinsUnavailable' in step && Boolean(step.coinsUnavailable);
  const coins = coinsUnavailable
    ? null
    : step.kind === 'nothing'
      ? 0
      : step.kind === 'settled' || step.kind === 'timeout'
        ? step.coins
        : null;
  const xp = 'xp' in step ? step.xp : undefined;
  return effect =>
    (effect === 'BOOST_COINS' && typeof coins === 'number' && coins <= 0) ||
    (effect === 'BOOST_XP' && xp === 0);
};

/**
 * The consumed items of an attempt as the result shows them, the same in the classic summary, on
 * the arcade's closing sign and in the items recap, so all of them say the same thing.
 * @param consumed the items the attempt consumed
 * @param shielded whether a shield saved the life, which changes the sentence of that shield
 * @param noGain   which boosts had nothing to multiply: they say so instead of the charge they lost
 * @returns one row per item
 */
export function itemRowsOf(
  consumed: readonly ConsumedItem[],
  shielded: boolean,
  noGain: (effect: string) => boolean = () => false,
): ItemRow[] {
  return consumed.map(item => ({
    item,
    nameKey: Object.hasOwn(ITEM_RECAP_KINDS, item.effect)
      ? `challengeItemRecap.itemNames.${item.effect}`
      : 'challengeItemRecap.itemUsed',
    hintKey:
      shielded && item.effect === ABSORB_FAILURE_EFFECT
        ? 'attemptResult.reward.lives.shielded'
        : item.effect !== ABSORB_FAILURE_EFFECT &&
            Object.hasOwn(ITEM_RECAP_KINDS, item.effect) &&
            noGain(item.effect)
          ? `challengeItemRecap.itemStatus.${item.effect}.noGain`
          : item.remainingUses === 0
            ? 'attemptResult.reward.items.consumed'
            : item.remainingUses !== null && item.maxCharges !== null
              ? 'attemptResult.reward.items.charge'
              : 'attemptResult.reward.items.used',
  }));
}
