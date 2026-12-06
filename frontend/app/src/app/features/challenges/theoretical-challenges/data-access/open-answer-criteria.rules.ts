import {
  MAX_CRITERION_DESCRIPTION,
  MAX_CRITERION_NAME,
  MAX_GRADING_INSTRUCTIONS_LENGTH,
} from './open-answer-rubric.models';
import { OpenAnswerGradingCriterion } from './theory-bank.models';
import { isNearTotal } from './weight-choices';

/**
 * What a weighted criterion and a penalty share: the same fields and limits. Only the weights
 * differ: those of the criteria add up to exactly 100, those of the penalties to at most 100.
 */
export type WeightedRow = Pick<
  OpenAnswerGradingCriterion,
  'key' | 'name' | 'description' | 'weight'
>;

/**
 * Which list a row belongs to. It is also the prefix of the back's codes and of the field path:
 * `criteria_weight_invalid` at `criterion.criteria[0].weight`, `penalties_weight_invalid` at
 * `criterion.penalties[0].weight`.
 */
export type RowKind = 'criteria' | 'penalties';

/**
 * A weight as a professor reads it: the locale's separators and at most two decimals.
 * @param value the weight (or sum) in points
 * @param locale the BCP 47 locale to format with
 * @returns the formatted number
 */
export const formatWeight = (value: number, locale: string): string =>
  new Intl.NumberFormat(locale, { maximumFractionDigits: 2 }).format(value);

/** What the weights of a rubric add up to, in hundredths: 100 with two decimals (D24). */
export const FULL_WEIGHT_HUNDREDTHS = 10_000;

/** The longest key the back accepts for a criterion, in code points (D24). */
export const MAX_CRITERION_KEY = 40;

/** The key a name with nothing usable gets, before the `_2` suffix of a repeat. */
const FALLBACK_KEY = 'criterion';

/**
 * Length of a text in code points, as the back counts it: an emoji is 1, not 2.
 * @param text the text to measure
 * @returns how many code points it has
 */
export const codePointLength = (text: string): number => [...text].length;

/**
 * Builds the key of a new criterion from its name (D24): lowercase, no accents, anything other
 * than a lowercase letter, a digit or `_` becomes `_`, at most 40 code points, and `_2`, `_3`...
 * when another criterion already has it. The professor never types it.
 * @param name the name of the criterion
 * @param taken the keys the other criteria of the question already have
 * @returns a key that matches `^[\p{Ll}\p{Nd}_]{1,40}$` and is not in `taken`
 */
export const criterionKey = (name: string, taken: Iterable<string>): string => {
  const base =
    name
      .toLowerCase()
      .normalize('NFD')
      .replace(/\p{M}/gu, '')
      .replace(/[^\p{Ll}\p{Nd}_]+/gu, '_')
      .replace(/^_+|_+$/g, '') || FALLBACK_KEY;
  const used = new Set(taken);
  const fit = (suffix: string): string =>
    [...base].slice(0, MAX_CRITERION_KEY - suffix.length).join('') + suffix;
  let key = fit('');
  for (let n = 2; used.has(key); n++) {
    key = fit(`_${n}`);
  }
  return key;
};

/**
 * Adds the weights in hundredths, so 33.3 + 33.3 + 33.4 is exactly 10000 and not 99.99999.
 * A weight that is not a number counts as 0.
 * @param criteria the criteria of the rubric
 * @returns the sum of the weights, in hundredths
 */
export const weightsSumHundredths = (criteria: readonly Pick<WeightedRow, 'weight'>[]): number =>
  criteria.reduce(
    (sum, each) => sum + (Number.isFinite(each.weight) ? Math.round(each.weight * 100) : 0),
    0,
  );

/**
 * Whether a sum of criteria weights, in hundredths, is 100 within the 0,05 the back accepts: a
 * professor who splits 100 in thirds types 33,33 each, and 99,99 is not an error.
 * @param hundredths the sum, in hundredths of a point
 * @returns true when the sum is within 0,05 of 100
 */
export const addsUpToFull = (hundredths: number): boolean => isNearTotal(hundredths / 100, 100);

/** Whether the weights add up to 100 within the tolerance of 0,05 (D24). */
export const weightsAddUp = (criteria: readonly OpenAnswerGradingCriterion[]): boolean =>
  addsUpToFull(weightsSumHundredths(criteria));

/** Whether the weights of the penalties add up to at most 100, compared in hundredths. */
export const penaltiesFit = (penalties: readonly Pick<WeightedRow, 'weight'>[]): boolean =>
  weightsSumHundredths(penalties) <= FULL_WEIGHT_HUNDREDTHS;

/** Whether one weight is more than 0 and up to 100 (D24). */
export const weightIsValid = (weight: number): boolean =>
  Number.isFinite(weight) && weight > 0 && weight <= 100;

/**
 * Whether one weight has at most 2 decimals, as the back stores it (CI-69). Trailing zeros do
 * not count: `50.10` is a number like `50.1`. The tolerance only absorbs binary float noise.
 * @param weight the weight to check
 * @returns true when it fits in hundredths
 */
export const weightFitsHundredths = (weight: number): boolean => {
  const hundredths = weight * 100;
  return Math.abs(hundredths - Math.round(hundredths)) < 1e-6;
};

/**
 * The text the back caps at 4000 code points: every name and description of the criteria and of
 * the penalties plus the general instruction (D24), trimmed as the form sends them.
 * @param criteria the criteria of the rubric
 * @param generalInstructions the general instruction
 * @param penalties the penalties of the question
 * @returns its length in code points
 */
export const criteriaTextLength = (
  criteria: readonly WeightedRow[],
  generalInstructions: string,
  penalties: readonly WeightedRow[] = [],
): number =>
  [...criteria, ...penalties].reduce(
    (sum, each) =>
      sum + codePointLength(each.name.trim()) + codePointLength(each.description.trim()),
    codePointLength(generalInstructions.trim()),
  );

/** The problems of one criterion the front can tell before sending, as i18n code suffixes. */
export type CriterionField = 'name' | 'description' | 'weight';

/**
 * What the front warns about one criterion or penalty before sending. Empty fields are left to
 * the back, so a row just added is not red; the back's 400 stays the source of truth.
 * @param criterion the row to check
 * @param field the field to check
 * @param kind whether it is a criterion or a penalty: it prefixes the code
 * @returns the code of the problem (as the back names it), or null when there is none
 */
export const criterionProblem = (
  criterion: WeightedRow,
  field: CriterionField,
  kind: RowKind = 'criteria',
): string | null => {
  switch (field) {
    case 'name':
      return codePointLength(criterion.name.trim()) > MAX_CRITERION_NAME
        ? `${kind}_name_too_long`
        : null;
    case 'description':
      return codePointLength(criterion.description.trim()) > MAX_CRITERION_DESCRIPTION
        ? `${kind}_description_too_long`
        : null;
    case 'weight':
      if (!weightIsValid(criterion.weight)) {
        return `${kind}_weight_invalid`;
      }
      return weightFitsHundredths(criterion.weight) ? null : `${kind}_weight_scale`;
  }
};

/** Whether the whole text of the rubric fits in the 4000 code points of the back. */
export const criteriaTextFits = (
  criteria: readonly WeightedRow[],
  generalInstructions: string,
  penalties: readonly WeightedRow[] = [],
): boolean =>
  criteriaTextLength(criteria, generalInstructions, penalties) <= MAX_GRADING_INSTRUCTIONS_LENGTH;
