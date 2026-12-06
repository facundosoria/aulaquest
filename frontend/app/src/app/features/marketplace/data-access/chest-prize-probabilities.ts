import { ChestRarity, ChestRarityWeights } from './chest.models';
import { chestRarityWeight } from './chest-prize-groups';

/** Hundredths in 100.00 %. */
const WHOLE = 10_000;

/**
 * Probability of each prize, in percent with 2 decimals, as tpi-market shows it
 * (`ChestEvaluator.evaluate` with `ChestProbabilityRounding`, DEC-044): weight of the prize rarity
 * / sum of the weights of the rarities with prizes / prizes of that rarity, rounded as a set by
 * largest remainder so it adds up to exactly 100.00; equal remainders follow list order. A prize
 * that can be drawn is never shown below 0.01: that hundredth is taken from the prize with the
 * largest rounded value at that moment (among equal values, the one with the smallest exact value,
 * and then the last in the list).
 *
 * The step editor has no saved chest to read the probabilities from, so it computes them here and
 * hands them to `chestPrizeSummary` as the detail does with the ones of the backend.
 * @param prizes rarity of each prize, in the order the chest sends them
 * @param weights weight of each rarity
 * @returns the probabilities aligned with `prizes`, or `null` when no rarity with prizes has
 *   weight: the chest cannot be drawn and the backend refuses it
 */
export function chestPrizeProbabilities(
  prizes: readonly { readonly rarity: ChestRarity }[],
  weights: ChestRarityWeights,
): number[] | null {
  const counts = new Map<ChestRarity, number>();
  for (const prize of prizes) counts.set(prize.rarity, (counts.get(prize.rarity) ?? 0) + 1);
  const drawWeight = [...counts.keys()].reduce(
    (sum, rarity) => sum + chestRarityWeight(weights, rarity),
    0,
  );
  if (prizes.length === 0 || drawWeight === 0) return null;

  const numerators = prizes.map(prize => chestRarityWeight(weights, prize.rarity) * WHOLE);
  const denominators = prizes.map(prize => drawWeight * counts.get(prize.rarity)!);
  const cents = numerators.map((numerator, index) => Math.floor(numerator / denominators[index]));
  const remainders = numerators.map((numerator, index) => numerator % denominators[index]);
  distributeLeftover(
    cents,
    remainders,
    denominators,
    WHOLE - cents.reduce((sum, value) => sum + value, 0),
  );
  applyFloor(cents, numerators, denominators);
  return cents.map(value => value / 100);
}

/** Gives one hundredth to each of the `missing` prizes with the largest remainder. */
function distributeLeftover(
  cents: number[],
  remainders: readonly number[],
  denominators: readonly number[],
  missing: number,
): void {
  const candidates = remainders.flatMap((remainder, index) => (remainder > 0 ? [index] : []));
  candidates.sort(
    (left, right) =>
      remainders[right] * denominators[left] - remainders[left] * denominators[right] ||
      left - right,
  );
  for (let rank = 0; rank < missing; rank++) cents[candidates[rank]]++;
}

/** Raises each drawable prize left at 0 to one hundredth, taken from the current donor. */
function applyFloor(
  cents: number[],
  numerators: readonly number[],
  denominators: readonly number[],
): void {
  for (let index = 0; index < cents.length; index++) {
    if (numerators[index] > 0 && cents[index] === 0) {
      cents[donor(cents, numerators, denominators)]--;
      cents[index] = 1;
    }
  }
}

/** The largest rounded value; among equal values, the smallest exact one, then the last. */
function donor(
  cents: readonly number[],
  numerators: readonly number[],
  denominators: readonly number[],
): number {
  let chosen = 0;
  for (let index = 1; index < cents.length; index++) {
    const larger = cents[index] > cents[chosen];
    const tiedAndNotMoreExact =
      cents[index] === cents[chosen] &&
      numerators[index] * denominators[chosen] <= numerators[chosen] * denominators[index];
    if (larger || tiedAndNotMoreExact) chosen = index;
  }
  return chosen;
}
