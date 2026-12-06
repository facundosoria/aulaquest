import { formatCents, GradeScale } from './grade-scale';

/** Points of one question of a quiz being composed: the value its row shows, in the quiz scale ("12,5"). */
export interface QuizPointsEntry {
  pointsInput: string;
}

/** Up to 3 integer digits and 2 decimals, with comma or dot. */
export const POINTS_PATTERN = /^-?\d{1,3}([.,]\d{1,2})?$/;

/**
 * Cents of a points text; 0 when it is not a number.
 * @param raw the points as typed
 * @returns the value in cents
 */
export const toCents = (raw: string): number => {
  const parsed = Number(raw.replace(',', '.'));
  return Number.isFinite(parsed) ? Math.round(parsed * 100) : 0;
};

/** Maximum accepted rounding shortfall from the full score: 0,05 points, in cents. */
const MAX_SUM_TOLERANCE_CENTS = 5;

/** The full score the tolerance is measured on, in cents. */
export const FULL_SCORE_CENTS = 10000;

/**
 * How far the points of N questions may stay from the full score, in cents on 100: 0,005 per
 * question up to 0,05. Whole cents only, so N/2 cents become floor(N/2).
 * @param questions how many questions the quiz has
 * @returns the tolerance in cents on 100
 */
export const sumToleranceCents = (questions: number): number =>
  Math.min(Math.floor(questions / 2), MAX_SUM_TOLERANCE_CENTS);

/**
 * Whether the points add up to the full score within the rounding tolerance. Fixed compositions
 * reject overshoots and normalize shortfalls when building the request; question pools opt into
 * overshoots because their equal per-question share can round above 100. Compared in whole cents.
 * @param totalCents the sum of the points, in cents of the scale
 * @param fullScoreCents the full score, in cents of the scale
 * @param questions how many questions the quiz has
 * @param scale the scale the points are typed in
 * @returns true when the difference is within the tolerance
 */
export const isWithinSumTolerance = (
  totalCents: number,
  fullScoreCents: number,
  questions: number,
  scale: GradeScale,
  allowOvershoot = false,
): boolean =>
  (allowOvershoot || totalCents <= fullScoreCents) &&
  Math.abs(totalCents - fullScoreCents) * (100 / scale) <= sumToleranceCents(questions);

/** Why the text of a points value is not one: empty, not of the pattern, or not above 0. */
export type PointsFormatProblem = 'empty' | 'invalid' | 'notPositive';

/**
 * Checks the text of a points value: that it is written as a number of the pattern and is above 0.
 * @param raw the points as typed
 * @returns the problem, or null when the text is a valid positive amount
 */
export const pointsFormatProblem = (raw: string): PointsFormatProblem | null => {
  const trimmed = raw.trim();
  if (!trimmed) return 'empty';
  if (!POINTS_PATTERN.test(trimmed)) return 'invalid';
  return toCents(trimmed) <= 0 ? 'notPositive' : null;
};

/**
 * Splits the full score evenly between the questions, each one getting the same amount rounded to
 * the cent. The editor accepts a small shortfall (33,33 x 3 is 99,99), then adds its residual cent
 * to the final question in the save request. Nothing is typed by hand.
 * @param entries the questions, in order
 * @param fullScore the full score of the quiz, in cents
 * @param locale the locale the points are written in
 * @returns the same entries with their points set
 */
export function rebalancePoints<T extends QuizPointsEntry>(
  entries: readonly T[],
  fullScore: number,
  locale?: string,
): T[] {
  const count = entries.length;
  if (count === 0) return [];
  // Half up, in whole cents: (2 x pool + count) / (2 x count), rounded down.
  const share = Math.floor((2 * fullScore + count) / (2 * count));
  // With many questions the equal rounded shares can drift past what the backend accepts (22 x 4,55);
  // only then the leftover cents are handed out one by one so the total stays exact.
  const allowedDrift = Math.floor((fullScore * sumToleranceCents(count)) / FULL_SCORE_CENTS);
  // A rounded share may land above the score (e.g. 6 x 16,67). A small shortfall is accepted, but an
  // overshoot never is, so distribute those leftover cents instead of a total the save rejects.
  const spread = share * count > fullScore || Math.abs(share * count - fullScore) > allowedDrift;
  const base = Math.floor(fullScore / count);
  let leftover = fullScore - base * count;
  return entries.map(entry => {
    const cents = spread ? base + (leftover > 0 ? 1 : 0) : share;
    if (spread && leftover > 0) leftover--;
    return { ...entry, pointsInput: formatCents(cents, locale) };
  });
}
