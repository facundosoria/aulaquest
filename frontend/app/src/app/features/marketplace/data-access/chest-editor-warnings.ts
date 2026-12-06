import {
  CHEST_WEIGHT_KEYS,
  ChestEditorFormValue,
  chestEditorWeights,
  isChestEditorItemPrize,
} from './chest-editor-form';
import { ChestEditorPrizeItem } from './chest-editor-prizes';
import { ChestRaritySummaryPrize } from './chest-editor-rarities';
import { ChestPrizeSummary } from './chest-prize-groups';
import { CHEST_RARITY_ORDER, ChestWarning } from './chest.models';

/** What the warnings of the editor read, besides the form. */
export interface ChestEditorWarningContext {
  /** The prizes with their kind, aligned with `form.prizes`. */
  readonly items: readonly ChestEditorPrizeItem[];
  /** Summary of the rarities step, `null` while there is no draw. */
  readonly summary: ChestPrizeSummary<ChestRaritySummaryPrize> | null;
  /** Offers that are sold out today, by id. */
  readonly soldOutOfferIds: ReadonlySet<number>;
  /** Offers whose saved prize keeps its copy (DEC-032): tpi-market does not copy them again. */
  readonly keptOfferIds: ReadonlySet<number>;
}

/**
 * The warnings tpi-market would answer for the chest as the editor holds it, so the review step
 * shows them before saving. Same codes, same rule and same order as `ChestEvaluator` (prize worth
 * more than the chest, life prize, prize that cannot be drawn, rarity with weight and no prizes,
 * average return above the price), followed by `OFFER_SOLD_OUT`, which `ChestPrizeResolver` adds
 * only for an offer it copies now. `prizePosition` is the index of the prize, as in the request.
 * No `message` is filled: the screen writes its own text with `chestWarningText`.
 *
 * The backend evaluates nothing while a weight is not valid or no rarity with prizes has weight
 * (the rarities step does not let it through), so neither does this function.
 * @param form the editor state
 * @param context the prizes, the summary and the offers the warnings read
 * @returns the warnings, in contract order
 */
export function chestEditorWarnings(
  form: ChestEditorFormValue,
  context: ChestEditorWarningContext,
): readonly ChestWarning[] {
  const weights = chestEditorWeights(form);
  const { summary } = context;
  if (!weights || !summary?.average) return [];

  const price = Number(form.coinPrice.trim());
  const values = new Map(
    summary.groups.flatMap(group => group.prizes.map(prize => [prize.position, prize.itemValue])),
  );
  const warning = (
    code: ChestWarning['code'],
    extra: Partial<Pick<ChestWarning, 'prizePosition' | 'rarity'>> = {},
  ): ChestWarning => ({ code, message: '', ...extra });

  const warnings: ChestWarning[] = [];
  form.prizes.forEach((_, position) => {
    if ((values.get(position) ?? 0) > price) {
      warnings.push(warning('PRIZE_WORTH_MORE_THAN_CHEST', { prizePosition: position }));
    }
  });
  context.items.forEach((item, position) => {
    if (item.kind === 'heart') {
      warnings.push(warning('LIFE_PRIZE_AT_CAP', { prizePosition: position }));
    }
  });
  form.prizes.forEach((prize, position) => {
    if (weights[CHEST_WEIGHT_KEYS[prize.rarity]] === 0) {
      warnings.push(
        warning('PRIZE_CANNOT_BE_DRAWN', { prizePosition: position, rarity: prize.rarity }),
      );
    }
  });
  for (const rarity of CHEST_RARITY_ORDER) {
    const empty = !form.prizes.some(prize => prize.rarity === rarity);
    if (weights[CHEST_WEIGHT_KEYS[rarity]] > 0 && empty) {
      warnings.push(warning('EMPTY_RARITY_WITH_WEIGHT', { rarity }));
    }
  }
  if (summary.average.abovePrice) {
    warnings.push(warning('AVERAGE_RETURN_ABOVE_PRICE'));
  }
  form.prizes.forEach((prize, position) => {
    const offerId = prize.sourceOfferId;
    if (
      isChestEditorItemPrize(prize) &&
      offerId != null &&
      context.soldOutOfferIds.has(offerId) &&
      !context.keptOfferIds.has(offerId)
    ) {
      warnings.push(warning('OFFER_SOLD_OUT', { prizePosition: position }));
    }
  });
  return warnings;
}
