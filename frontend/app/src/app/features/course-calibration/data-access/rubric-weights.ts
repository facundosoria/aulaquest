/**
 * Weight rules of every rubric editor. They are stricter than llm-service, which takes any
 * number above 0 and up to 100: the teacher writes whole percentages, so a total of exactly 100
 * never depends on rounding. Everything the editors accept, the backend accepts too.
 */

export const MIN_WEIGHT = 1;
export const MAX_WEIGHT = 100;
/** What the weights of a rubric must add up to, with or without decimals. */
export const WEIGHT_TOTAL = 100;

/** Why a weight is rejected. */
export type WeightError = 'required' | 'notInteger' | 'outOfRange';

/**
 * @param weight the typed weight, or null when the field is empty
 * @returns why the weight is rejected, or null when it is a whole number from 1 to 100
 */
export function weightError(weight: number | null | undefined): WeightError | null {
  if (weight === null || weight === undefined || Number.isNaN(weight)) {
    return 'required';
  }
  if (!Number.isInteger(weight)) {
    return 'notInteger';
  }
  return weight < MIN_WEIGHT || weight > MAX_WEIGHT ? 'outOfRange' : null;
}

/**
 * @param dimensions the dimensions of a rubric, each with its weight
 * @returns their total, how much is missing to 100 (negative when it goes over) and whether every
 *   weight is valid and they add up to exactly 100. An empty rubric is never valid.
 */
export function weightTotal(dimensions: readonly { weight?: number | null }[]): {
  total: number;
  missing: number;
  valid: boolean;
} {
  const weights = dimensions.map(dimension => dimension.weight ?? 0);
  // Rounded so an invalid decimal weight still shows a readable total (33.3 + 33.3 + 33.4).
  const total = Math.round(weights.reduce((sum, weight) => sum + weight, 0) * 100) / 100;
  return {
    total,
    missing: Math.round((WEIGHT_TOTAL - total) * 100) / 100,
    valid:
      dimensions.length > 0 &&
      dimensions.every(dimension => weightError(dimension.weight) === null) &&
      total === WEIGHT_TOTAL,
  };
}

/**
 * "Ajustar a 100" for whole weights: scales them proportionally so they add up to exactly 100,
 * giving the rounding leftovers to the largest fractions. A weight that would end below 1 gets 1,
 * taken from the largest ones. While every weight is empty or 0 they stay as they are.
 *
 * @param weights the typed weights, null when empty
 * @returns the adjusted weights, in the same order
 */
export function adjustToWholeTotal(weights: readonly (number | null)[]): (number | null)[] {
  const values = weights.map(weight => Math.max(0, weight ?? 0));
  const sum = values.reduce((total, value) => total + value, 0);
  if (sum === 0) return [...weights];
  const parts = values.map((value, index) => {
    const exact = (value * WEIGHT_TOTAL) / sum;
    return { index, units: Math.floor(exact), fraction: exact - Math.floor(exact) };
  });
  const missing = WEIGHT_TOTAL - parts.reduce((total, part) => total + part.units, 0);
  [...parts]
    .sort((a, b) => b.fraction - a.fraction || a.index - b.index)
    .slice(0, missing)
    .forEach(part => part.units++);
  let lifted = 0;
  for (const part of parts) {
    if (part.units < MIN_WEIGHT) {
      lifted += MIN_WEIGHT - part.units;
      part.units = MIN_WEIGHT;
    }
  }
  while (lifted > 0) {
    const biggest = parts.reduce((max, part) => (part.units > max.units ? part : max));
    if (biggest.units <= MIN_WEIGHT) break;
    biggest.units--;
    lifted--;
  }
  return parts.map(part => part.units);
}
