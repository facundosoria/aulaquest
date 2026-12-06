import { DrawRule } from '../../data-access/content-catalog.models';
import { GradeScale } from '../../data-access/grade-scale';
import { isWithinSumTolerance } from '../../data-access/quiz-points';

/**
 * Question pool, as the composer authors it: a quiz where every student gets K of its questions.
 * The backend knows rules by number; the composer only ever writes this one, over every question.
 */
export const POOL_RULE = 1;

/** The default amount of questions each student gets when the professor turns the draw on. */
export const DEFAULT_DRAW_COUNT = 3;

/**
 * Keeps the amount of questions each student gets between 1 and the questions of the quiz.
 * @param count what was asked for
 * @param questions how many questions the quiz has
 * @returns the amount, at least 1
 */
export function clampDrawCount(count: number, questions: number): number {
  const whole = Number.isFinite(count) ? Math.trunc(count) : 1;
  return Math.min(Math.max(1, whole), Math.max(1, questions));
}

/**
 * What each question is worth: the full score split evenly between the K a student gets, in whole
 * cents and half up. The backend asks every question of a rule to be worth the same, so unlike the
 * automatic split the leftover cents are never handed out one by one.
 * @param fullScore the full score of the quiz, in cents of its scale
 * @param count how many questions each student gets
 * @returns the points of each question, in cents
 */
export function poolShareCents(fullScore: number, count: number): number {
  const parts = Math.max(1, count);
  return Math.floor((2 * fullScore + parts) / (2 * parts));
}

/**
 * Whether K questions of that value add up to the full score within the tolerance the backend
 * accepts (0,005 per question received, up to 0,05). It does not for some amounts: 18 questions of
 * 5,56 are 100,08.
 * @param count how many questions each student gets
 * @param fullScore the full score of the quiz, in cents of its scale
 * @param scale the scale the points are typed in
 * @returns true when the split closes
 */
export function poolPointsFit(count: number, fullScore: number, scale: GradeScale): boolean {
  return (
    count >= 1 &&
    isWithinSumTolerance(poolShareCents(fullScore, count) * count, fullScore, count, scale, true)
  );
}

/** How far from the asked amount the composer looks for one whose split closes. */
const FIT_SEARCH_LIMIT = 100;

/**
 * The amount of questions each student gets that the equal split can close, nearest to the asked one
 * (the lower one when two are equally near). On a scale of 10 only 1, 2, 4, 5, 8, 10... close, so the
 * default of 3 moves to 2.
 * @param count the amount asked for
 * @param fullScore the full score of the quiz, in cents of its scale
 * @param scale the scale the points are typed in
 * @returns the amount that closes, or the one asked for when none does
 */
export function nearestFittingCount(count: number, fullScore: number, scale: GradeScale): number {
  const start = Math.max(1, Math.trunc(count));
  for (let distance = 0; distance <= FIT_SEARCH_LIMIT; distance++) {
    for (const candidate of [start - distance, start + distance]) {
      if (candidate >= 1 && poolPointsFit(candidate, fullScore, scale)) return candidate;
    }
  }
  return start;
}

/**
 * The next amount in a direction that the equal split can close, so the stepper skips the ones the
 * backend would refuse.
 * @param count the current amount
 * @param direction -1 for fewer questions, 1 for more
 * @param questions how many questions the quiz has, the most a student can get
 * @param fullScore the full score of the quiz, in cents of its scale
 * @param scale the scale the points are typed in
 * @returns the amount, or null when there is none between the current one and the end
 */
export function adjacentFittingCount(
  count: number,
  direction: -1 | 1,
  questions: number,
  fullScore: number,
  scale: GradeScale,
): number | null {
  for (let next = count + direction; next >= 1 && next <= questions; next += direction) {
    if (poolPointsFit(next, fullScore, scale)) return next;
  }
  return null;
}

/**
 * The rules the composer sends when the draw is on.
 * @param count how many questions each student gets
 * @returns the single rule, over every question
 */
export function poolRules(count: number): DrawRule[] {
  return [{ rule: POOL_RULE, drawCount: count }];
}

/**
 * The amount of questions each student gets when a saved quiz is exactly what the composer
 * authors: one rule that every question names. Anything else (fixed questions next to the drawn
 * ones, several rules) came through the API and the composer cannot show it.
 * @param rules the rules of the saved quiz
 * @param questionRules the rule each saved question names, undefined when it is fixed
 * @returns the amount, or null when the quiz is not a pool the composer can edit
 */
export function editableDrawCount(
  rules: readonly DrawRule[] | undefined,
  questionRules: readonly (number | undefined)[],
): number | null {
  if (rules?.length !== 1 || questionRules.length === 0) return null;
  const [rule] = rules;
  return questionRules.every(named => named === rule.rule) ? rule.drawCount : null;
}
