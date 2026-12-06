import {
  CHEST_WEIGHT_KEYS,
  ChestEditorFormValue,
  ChestEditorPrize,
  ChestPrizeValues,
  chestEditorWeights,
  isChestEditorCoinsPrize,
  isChestEditorXpPrize,
  parseChestRarityWeight,
} from './chest-editor-form';
import { ChestEditorPrizeItem } from './chest-editor-prizes';
import { ChestPrizeSummary, chestPrizeSummary } from './chest-prize-groups';
import { chestPrizeProbabilities } from './chest-prize-probabilities';
import { CHEST_RARITY_ORDER, ChestRarity, ChestRarityWeights } from './chest.models';

/** One prize of a rarity column. */
export interface ChestRarityPrizeRow {
  readonly prize: ChestEditorPrize;
  readonly item: ChestEditorPrizeItem;
  /** Percentage with 2 decimals, as the backend shows it; `null` while there is no draw. */
  readonly probability: number | null;
}

/** One column of the rarities step. */
export interface ChestRarityColumn {
  readonly rarity: ChestRarity;
  readonly weightKey: keyof ChestRarityWeights;
  /** The typed weight, or `null` while it is not a valid one. */
  readonly weight: number | null;
  /** The prizes of the rarity, in the order the chest sends them. */
  readonly rows: readonly ChestRarityPrizeRow[];
  /** Share of the draw in hundredths of a percent; `null` without prizes or without a draw. */
  readonly shareHundredths: number | null;
  /** Weight and no prizes: that weight is left out of the draw (EMPTY_RARITY_WITH_WEIGHT). */
  readonly emptyWithWeight: boolean;
  /** Prizes and weight 0: they never come out (PRIZE_CANNOT_BE_DRAWN). */
  readonly cannotBeDrawn: boolean;
}

/** What a prize of the summary carries: its editor id, to find it again. */
export interface ChestRaritySummaryPrize {
  readonly id: number;
  readonly rarity: ChestRarity;
  readonly itemValue: number;
  readonly probability: number;
  readonly position: number;
}

/** The four columns of the rarities step and the summary of the draw. */
export interface ChestRaritiesView {
  /** From Common to Legendary. */
  readonly columns: readonly ChestRarityColumn[];
  /**
   * Groups and average value, computed by `chestPrizeSummary` as in the chest detail; `null` while
   * a weight is not valid or no rarity with prizes has weight.
   */
  readonly summary: ChestPrizeSummary<ChestRaritySummaryPrize> | null;
}

/**
 * Builds the columns of the rarities step: the prizes of each rarity with their probability
 * (`chestPrizeProbabilities`, as `ChestEvaluator`), the share of each rarity and the average value
 * (`chestPrizeSummary`, as the detail).
 * @param form the editor state
 * @param items the prizes with the name and icon to show, aligned with `form.prizes`
 * @param values value of each offer, from `chestPrizeValues`
 * @returns the columns and the summary
 */
export function chestRaritiesView(
  form: ChestEditorFormValue,
  items: readonly ChestEditorPrizeItem[],
  values: ChestPrizeValues,
): ChestRaritiesView {
  const weights = chestEditorWeights(form);
  const probabilities = weights ? chestPrizeProbabilities(form.prizes, weights) : null;
  const price = Number(form.coinPrice.trim());
  const summary =
    weights && probabilities
      ? chestPrizeSummary({
          coinPrice: Number.isInteger(price) && price > 0 ? price : 0,
          rarityWeights: weights,
          prizes: form.prizes.map((prize, index) => ({
            id: prize.id,
            rarity: prize.rarity,
            itemValue: prizeValue(prize, values),
            probability: probabilities[index],
            position: index,
          })),
        })
      : null;
  const shares = new Map(summary?.groups.map(group => [group.rarity, group.shareHundredths]));

  const columns = CHEST_RARITY_ORDER.map(rarity => {
    const weightKey = CHEST_WEIGHT_KEYS[rarity];
    const weight = parseChestRarityWeight(form.rarityWeights[weightKey]);
    const rows = form.prizes.flatMap((prize, index) =>
      prize.rarity === rarity && items[index]
        ? [{ prize, item: items[index], probability: probabilities?.[index] ?? null }]
        : [],
    );
    return {
      rarity,
      weightKey,
      weight,
      rows,
      shareHundredths: shares.get(rarity) ?? null,
      emptyWithWeight: rows.length === 0 && weight != null && weight > 0,
      cannotBeDrawn: rows.length > 0 && weight === 0,
    };
  });
  return { columns, summary };
}

/**
 * Coins a prize is worth: its amount for a coins prize, 0 for an XP prize (tpi-market counts it as
 * 0 in the average return), the value of its offer otherwise.
 */
function prizeValue(prize: ChestEditorPrize, values: ChestPrizeValues): number {
  if (isChestEditorCoinsPrize(prize)) return prize.coinAmount ?? 0;
  if (isChestEditorXpPrize(prize)) return 0;
  return prize.sourceOfferId == null ? 0 : (values.get(prize.sourceOfferId) ?? 0);
}
