/**
 * Weights are summed in units of 0.00001 percent (cien-milésimas): 33.33333 is 3333333 units, so
 * 33.33333 + 33.33333 + 33.33334 is exactly 10000000 and no float noise creeps in.
 */
const UNITS = 100_000;

/** How far from 100 a sum of weights may be and still count as 100: 0.05 points, in units. */
const SUM_TOLERANCE_UNITS = 5000;

/**
 * The fixed list of weights Moodle offers, from the highest to the lowest. Its negatives are the
 * mirror of its positives. The list does not depend on how many rows the question has.
 */
export const MOODLE_WEIGHTS: readonly number[] = [
  100, 90, 83.33333, 80, 75, 70, 66.66667, 60, 50, 40, 33.33333, 30, 25, 20, 16.66667, 14.28571,
  12.5, 11.11111, 10, 5, 0, -5, -10, -11.11111, -12.5, -14.28571, -16.66667, -20, -25, -30,
  -33.33333, -40, -50, -60, -66.66667, -70, -75, -80, -83.33333, -90, -100,
];

/**
 * A weight in units: the integer that the arithmetic runs on, free of float noise.
 * @param value a weight in percent
 * @returns the weight times 100000, rounded
 */
export const toUnits = (value: number): number => Math.round(value * UNITS);

/**
 * The weight a units count stands for, as the stored number: 3333333 is 33.33333.
 * @param units an integer count of units
 * @returns the weight in percent
 */
export const fromUnits = (units: number): number => units / UNITS;

/**
 * A weight rounded to a number of decimals: five for the question weights, two for the criteria.
 * @param value a weight in percent
 * @param decimals how many decimals it keeps
 * @returns the same weight with at most that many decimals
 */
export const roundTo = (value: number, decimals: number): number => {
  const scale = 10 ** decimals;
  return Math.round(value * scale) / scale;
};

/**
 * A weight rounded to five decimals, the most a question weight keeps.
 * @param value a weight in percent
 * @returns the same weight with at most five decimals
 */
export const roundWeight = (value: number): number => roundTo(value, 5);

/**
 * Whether a weight has at most five decimals. The tolerance only absorbs binary float noise.
 * @param weight the weight in percent
 * @returns true when it fits in units
 */
export const weightFitsPrecision = (weight: number): boolean => {
  const units = weight * UNITS;
  return Math.abs(units - Math.round(units)) < 1e-6;
};

/**
 * The values of a list plus the current one, rounded to `decimals`, without duplicates and from the
 * highest to the lowest. The current value is added only when it is a finite number.
 * @param values  the values the list offers
 * @param current the value the row holds now, or null
 * @param decimals how many decimals the values keep
 * @returns the values in descending order
 */
export const withCurrent = (
  values: Iterable<number>,
  current: number | null,
  decimals: number,
): number[] => {
  const all = new Set<number>(values);
  if (current !== null && Number.isFinite(current)) all.add(roundTo(current, decimals));
  return [...all].sort((a, b) => b - a);
};

/**
 * The values a weight select offers: the fixed Moodle list, with the negatives only when
 * `allowNegative` (without them, the positives and 0). The `current` value is added when the list
 * does not have it.
 * @param options.allowNegative whether penalties (negative weights) are offered
 * @param options.current       the value the row holds now, or null
 * @returns the values from the highest to the lowest, without duplicates
 */
export const weightChoices = (options: {
  allowNegative: boolean;
  current: number | null;
}): number[] =>
  withCurrent(
    MOODLE_WEIGHTS.filter(value => options.allowNegative || value >= 0),
    options.current,
    5,
  );

/**
 * Whether a sum of weights or points is within 0.05 of a total: the one tolerance the
 * multiple-choice weights and the cloze points share.
 * @param sum the sum, in percent or points (five decimals at most)
 * @param total the total it has to add up to
 * @returns true when the two are at most 0.05 apart
 */
export const isNearTotal = (sum: number, total: number): boolean =>
  Math.abs(toUnits(sum) - toUnits(total)) <= SUM_TOLERANCE_UNITS;

/**
 * Whether some weights add up to 100 within the tolerance of 0.05, as the service checks the
 * positive weights of a question.
 * @param values the weights to add
 * @returns true when the sum is within 0.05 of 100
 */
export const sumsToHundred = (values: readonly number[]): boolean =>
  isNearTotal(fromUnits(sumUnits(values)), 100);

/**
 * The sum of some weights in units, exact for five decimals.
 * @param values the weights to add
 * @returns the sum as an integer count of units
 */
export const sumUnits = (values: readonly number[]): number =>
  values.reduce((sum, value) => sum + toUnits(value), 0);

const percentFormat = new Intl.NumberFormat('es', { maximumFractionDigits: 5 });

/**
 * A weight as the professor reads it: a comma as decimal separator, at most five decimals and no
 * trailing zeros ("83,33333", "12,5", "50").
 * @param value the weight in percent
 * @returns the formatted number
 */
export const formatWeight = (value: number): string => percentFormat.format(value);

/**
 * A share of the score as the professor reads it on screen: at most two decimals in the active
 * locale, no trailing zeros ("33,33", "71,67", "50"). Display only: what is sent and saved keeps
 * five decimals. Same format as the criteria weights of open-answer-criteria.rules.
 * @param value the weight in percent
 * @param locale the BCP 47 locale to format with
 * @returns the formatted number
 */
export const formatWeightShare = (value: number, locale: string): string =>
  new Intl.NumberFormat(locale, { maximumFractionDigits: 2 }).format(value);

/**
 * Even shares of a pool among `rows` parts, each rounded down to five decimals; 3 rows give
 * 33.33333 each, which add up to 99.99999 (the tolerance covers the 0.00001).
 * @param pool what is shared, in percent (five decimals at most)
 * @param rows how many parts
 * @returns one share per part
 */
export const splitPool = (pool: number, rows: number): number[] =>
  Array.from({ length: rows }, () => fromUnits(Math.floor(toUnits(pool) / rows)));

/**
 * Even shares of 100 among `rows` parts, rounded down to five decimals.
 * @param rows how many parts
 * @returns one share per part
 */
export const splitEvenly = (rows: number): number[] => splitPool(100, rows);

/**
 * Even shares of 100 among `rows` parts that add up to exactly 100: each share is rounded down to
 * `decimals` and the leftover units go one each to the last parts (3 rows give 33.33333, 33.33333,
 * 33.33334 with five decimals).
 * @param rows how many parts
 * @param decimals how many decimals each share keeps (five for the question weights, two for the criteria)
 * @returns one share per part, in order
 */
export const splitExactly = (rows: number, decimals = 5): number[] => {
  if (rows <= 0) return [];
  const scale = 10 ** decimals;
  const full = 100 * scale;
  const base = Math.floor(full / rows);
  const leftover = full - base * rows;
  return Array.from(
    { length: rows },
    (_, index) => (base + (index >= rows - leftover ? 1 : 0)) / scale,
  );
};

/**
 * Whether a weight is one the service accepts: a finite number from -100 to 100 with at most
 * five decimals.
 * @param weight the weight in percent
 * @returns true when it can be sent
 */
export const isValidWeight = (weight: number): boolean =>
  Number.isFinite(weight) && weight >= -100 && weight <= 100 && weightFitsPrecision(weight);
