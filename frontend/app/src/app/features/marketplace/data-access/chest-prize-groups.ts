import { ChestRarity, ChestRarityWeights, rarityRank } from './chest.models';

/** What the grouping reads from a prize: the detail passes `ChestPrizeResponse`, the step editor its own rows. */
export interface ChestGroupablePrize {
  readonly rarity: ChestRarity;
  /** Value in coins; `null` for an XP prize, which counts as 0 like in tpi-market. */
  readonly itemValue: number | null;
  /** Percentage with 2 decimals, rounded by the backend as a set (DEC-044). */
  readonly probability: number;
  readonly position: number;
}

/** What the grouping reads from a chest. */
export interface ChestGroupableChest<P extends ChestGroupablePrize> {
  readonly coinPrice: number;
  readonly rarityWeights: ChestRarityWeights;
  readonly prizes: readonly P[];
}

/** Prizes of one rarity, as the detail and the review step show them. */
export interface ChestPrizeGroup<P extends ChestGroupablePrize> {
  readonly rarity: ChestRarity;
  readonly weight: number;
  /**
   * Share of the draw in hundredths of a percent (2500 = 25 %): the sum of the `probability` of
   * its prizes, so it always matches them and all the groups add up to 100 %.
   */
  readonly shareHundredths: number;
  /** False when the rarity has weight 0: its prizes never come out (PRIZE_CANNOT_BE_DRAWN). */
  readonly drawable: boolean;
  /** Prizes in the order the professor chose (`position`). */
  readonly prizes: readonly P[];
}

/** Average value of a draw against the chest price. */
export interface ChestAverageValue {
  /** Average value in hundredths of a coin (3833 = 38.33 coins). */
  readonly valueHundredths: number;
  /** Average value over the price, in hundredths of a percent (7667 = 76.67 %). */
  readonly percentOfPriceHundredths: number;
  /** Same comparison as the backend warning AVERAGE_RETURN_ABOVE_PRICE. */
  readonly abovePrice: boolean;
}

/** Prizes grouped by rarity plus the average value of the draw. */
export interface ChestPrizeSummary<P extends ChestGroupablePrize> {
  /** Rarities with prizes, from Legendary to Common; a rarity without prizes takes no part in the draw. */
  readonly groups: readonly ChestPrizeGroup<P>[];
  /** Null when no rarity with prizes has weight: there is no draw to average. */
  readonly average: ChestAverageValue | null;
}

const WEIGHT_KEYS: Readonly<Record<ChestRarity, keyof ChestRarityWeights>> = {
  COMMON: 'common',
  RARE: 'rare',
  EPIC: 'epic',
  LEGENDARY: 'legendary',
};

/** Weight of a rarity in a chest. */
export function chestRarityWeight(weights: ChestRarityWeights, rarity: ChestRarity): number {
  return weights[WEIGHT_KEYS[rarity]];
}

/**
 * Groups the prizes of a chest by rarity, from Legendary to Common, and computes the average value
 * of a draw. Pure: the detail page and the review step of the editor only paint what it returns.
 */
export function chestPrizeSummary<P extends ChestGroupablePrize>(
  chest: ChestGroupableChest<P>,
): ChestPrizeSummary<P> {
  const byRarity = new Map<ChestRarity, P[]>();
  for (const prize of chest.prizes) {
    const list = byRarity.get(prize.rarity) ?? [];
    list.push(prize);
    byRarity.set(prize.rarity, list);
  }
  const groups = [...byRarity.entries()]
    .sort(([a], [b]) => rarityRank(b) - rarityRank(a))
    .map(([rarity, prizes]) => {
      const weight = chestRarityWeight(chest.rarityWeights, rarity);
      return {
        rarity,
        weight,
        shareHundredths: prizes.reduce((sum, p) => sum + Math.round(p.probability * 100), 0),
        drawable: weight > 0,
        prizes: [...prizes].sort((a, b) => a.position - b.position),
      };
    });
  return { groups, average: averageValue(chest.coinPrice, groups) };
}

/**
 * Exact average value, as `ChestEvaluator.averageReturnAbovePrice` computes it: from the weights,
 * never from the rounded probabilities, which can land on the other side of the price.
 * Average = sum(weight * valueSum / count) / drawWeight, kept as a BigInt fraction over the least
 * common multiple of the counts. A value above the price is rounded up, so it never shows equal
 * to the price while the warning says it is above.
 */
function averageValue<P extends ChestGroupablePrize>(
  price: number,
  groups: readonly ChestPrizeGroup<P>[],
): ChestAverageValue | null {
  const drawWeight = groups.reduce((sum, g) => sum + BigInt(g.weight), 0n);
  if (drawWeight === 0n || price <= 0) {
    return null;
  }
  const multiple = groups.reduce((m, g) => lcm(m, BigInt(g.prizes.length)), 1n);
  const expected = groups.reduce((sum, g) => {
    const valueSum = g.prizes.reduce((s, p) => s + BigInt(p.itemValue ?? 0), 0n);
    return sum + BigInt(g.weight) * valueSum * (multiple / BigInt(g.prizes.length));
  }, 0n);
  const denominator = drawWeight * multiple;
  const priceTimesDenominator = BigInt(price) * denominator;
  const abovePrice = expected > priceTimesDenominator;
  return {
    valueHundredths: roundHundredths(expected * 100n, denominator, abovePrice),
    percentOfPriceHundredths: roundHundredths(
      expected * 10_000n,
      priceTimesDenominator,
      abovePrice,
    ),
    abovePrice,
  };
}

/** Rounds a non-negative fraction half up, or up when `up` is set. */
function roundHundredths(numerator: bigint, denominator: bigint, up: boolean): number {
  const quotient = numerator / denominator;
  const remainder = numerator % denominator;
  if (remainder === 0n) {
    return Number(quotient);
  }
  const roundsUp = up || remainder * 2n >= denominator;
  return Number(roundsUp ? quotient + 1n : quotient);
}

function lcm(a: bigint, b: bigint): bigint {
  return (a / gcd(a, b)) * b;
}

function gcd(a: bigint, b: bigint): bigint {
  return b === 0n ? a : gcd(b, a % b);
}
