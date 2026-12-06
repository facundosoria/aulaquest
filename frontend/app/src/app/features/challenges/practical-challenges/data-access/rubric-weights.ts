import { RUBRIC_DIMENSIONS, RubricWeights } from './rubric-authoring.models';
import { RUBRIC_AREAS, RubricArea, RubricAreaWeights } from './rubric-document.models';

/** Sum the weights sent to the backend must reach. */
export const RUBRIC_WEIGHT_TOTAL = 100;

/**
 * Normalizes relative weights to integers from 0 to 100 that add up to exactly
 * 100, using the largest remainder (Hamilton) method: every key gets the floor
 * of its share and the missing points go to the biggest fractional parts, ties
 * resolved in key order. A zero weight stays zero and a key outside `applicable`
 * counts as zero.
 * @param raw relative weights, as positioned on the sliders
 * @param keys every key of the weights, in presentation order
 * @param applicable keys that can carry weight
 * @returns the normalized weights, or null when every weight is 0
 */
export function normalizeRelativeWeights<K extends string>(
  raw: Readonly<Record<K, number>>,
  keys: readonly K[],
  applicable: readonly K[] = keys,
): Record<K, number> | null {
  const values = keys.map(key =>
    applicable.includes(key) ? Math.max(0, Math.round(raw[key])) : 0,
  );
  const sum = values.reduce((total, value) => total + value, 0);
  if (sum === 0) {
    return null;
  }

  // Integer arithmetic keeps the remainders exact: share = value * 100 / sum.
  const shares = values.map((value, index) => ({
    index,
    points: Math.floor((value * RUBRIC_WEIGHT_TOTAL) / sum),
    remainder: (value * RUBRIC_WEIGHT_TOTAL) % sum,
  }));
  const missing = RUBRIC_WEIGHT_TOTAL - shares.reduce((total, share) => total + share.points, 0);
  [...shares]
    .sort((a, b) => b.remainder - a.remainder || a.index - b.index)
    .slice(0, missing)
    .forEach(share => share.points++);

  return Object.fromEntries(keys.map((key, index) => [key, shares[index].points])) as Record<
    K,
    number
  >;
}

/**
 * Normalizes the weights of the four base dimensions. See {@link normalizeRelativeWeights}.
 * @param raw relative weights, as positioned on the sliders
 * @param applicable dimensions that can carry weight
 * @returns the normalized weights, or null when every weight is 0
 */
export function normalizeRubricWeights(
  raw: RubricWeights,
  applicable = RUBRIC_DIMENSIONS,
): RubricWeights | null {
  return normalizeRelativeWeights(raw, RUBRIC_DIMENSIONS, applicable);
}

/**
 * Normalizes the weights of the five areas of the document: the four base dimensions and the
 * criteria block. See {@link normalizeRelativeWeights}.
 * @param raw relative weights, as positioned on the sliders
 * @param applicable areas that can carry weight
 * @returns the normalized weights, or null when every weight is 0
 */
export function normalizeAreaWeights(
  raw: RubricAreaWeights,
  applicable: readonly RubricArea[] = RUBRIC_AREAS,
): RubricAreaWeights | null {
  return normalizeRelativeWeights(raw, RUBRIC_AREAS, applicable);
}

/**
 * Rescales stored weights so the biggest one reads 100 and the others keep
 * their proportion, to show the sliders full.
 *
 * DISPLAY ONLY. The backend stores weights that add up to 100, so on reopening
 * they would look half empty (25/25/25/25). The rescale keeps the PROPORTION,
 * not the absolute values, and is never persisted: saving normalizes whatever
 * the sliders hold back to a sum of 100 with {@link normalizeRelativeWeights}.
 * @param weights stored weights
 * @param keys every key of the weights
 * @returns the weights to position the sliders at; unchanged when all are 0
 */
export function rescaleWeightsForDisplay<K extends string>(
  weights: Readonly<Record<K, number>>,
  keys: readonly K[],
): Record<K, number> {
  const max = Math.max(...keys.map(key => weights[key]));
  const scale = (value: number): number =>
    max <= 0 ? value : Math.round((value * RUBRIC_WEIGHT_TOTAL) / max);
  return Object.fromEntries(keys.map(key => [key, scale(weights[key])])) as Record<K, number>;
}

/**
 * Rescales the stored weights of the four base dimensions for display only.
 * See {@link rescaleWeightsForDisplay}.
 * @param weights stored weights
 * @returns the weights to position the sliders at; unchanged when all are 0
 */
export function rescaleRubricWeightsForDisplay(weights: RubricWeights): RubricWeights {
  return rescaleWeightsForDisplay(weights, RUBRIC_DIMENSIONS);
}
