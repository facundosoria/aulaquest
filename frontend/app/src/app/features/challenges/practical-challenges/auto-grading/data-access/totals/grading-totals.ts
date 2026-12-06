import { METHODS_CARD_TYPE_ID, TestCard } from '../cards/test-card.model';

/** Sandbox cap on methods across all suites (`GradingYamlParser`). */
export const MAX_TOTAL_METHODS = 500;

/** Sandbox cap on classes across all suites (`GradingYamlParser`). */
export const MAX_TOTAL_CLASSES = 500;

/**
 * Most tests a configuration can have: the single source for the add buttons, the bulk adds, the
 * split and the `tooManyTests` limit error.
 */
export const MAX_TESTS = 100;

/** What the weights of all the tests must add up to, as percentages of the grade. */
export const WEIGHT_TOTAL = 100;

/** Largest weight one test can have: all of the grade. */
export const MAX_WEIGHT = WEIGHT_TOTAL;

/** Most decimals a weight can have: the even split keeps 5 so every test weighs exactly the same. */
export const WEIGHT_DECIMALS = 5;

/** Rounding gap tolerated around {@link WEIGHT_TOTAL}, so 33.33333 x 3 = 99.99999 is valid. */
const WEIGHT_TOLERANCE = 0.01;

/** Counters shown in the header of the tests section. */
export interface GradingTotals {
  readonly tests: number;
  readonly methods: number;
  readonly classes: number;
  /** Sum of the weights of the cards, which must be {@link WEIGHT_TOTAL}. */
  readonly points: number;
}

/** Total caps that the cards exceed. */
export type TotalsLimitError = 'tooManyMethods' | 'tooManyClasses' | 'tooManyTests';

/**
 * Gives every card exactly the same weight, `100 / n` rounded to {@link WEIGHT_DECIMALS} decimals
 * (3 cards: 33.33333 each). The remainder is not handed out, so the sum can fall a hair short of
 * 100 (at most 0.0005 with {@link MAX_TESTS} cards), which {@link weightsSumError} tolerates. The
 * smallest weight is 1, at {@link MAX_TESTS} cards.
 * @param n number of cards
 * @returns the weight of each card in order, or `null` when `n` is 0 or above {@link MAX_TESTS}
 */
export function splitEvenly(n: number): number[] | null {
  if (!Number.isInteger(n) || n < 1 || n > MAX_TESTS) {
    return null;
  }

  const factor = 10 ** WEIGHT_DECIMALS;
  const weight = Math.round((WEIGHT_TOTAL / n) * factor) / factor;
  return Array.from({ length: n }, () => weight);
}

/** The weights do not add up to {@link WEIGHT_TOTAL}: by how much, and in which direction. */
export interface WeightsSumError {
  /** `over` when they add up to more than 100, `missing` when to less. */
  readonly kind: 'over' | 'missing';
  /** Sum of the weights, rounded to 2 decimals. */
  readonly total: number;
  /** Distance from 100, rounded to 2 decimals. */
  readonly amount: number;
}

/**
 * Checks that the weights of the cards add up to 100 (a card without a weight counts 0). A sum within
 * {@link WEIGHT_TOLERANCE} of 100 is valid, so rounded splits like 33.33 x 3 pass.
 * @param cards test cards
 * @returns how far the sum is from 100, or `null` when it is valid or there are no cards
 */
export function weightsSumError(cards: readonly TestCard[]): WeightsSumError | null {
  if (cards.length === 0) {
    return null;
  }

  const factor = 10 ** WEIGHT_DECIMALS;
  const rawSum = cards.reduce((sum, card) => {
    const p = card.points;
    return sum + (typeof p === 'number' && Number.isFinite(p) ? p : 0);
  }, 0);
  const gap = Math.round((rawSum - WEIGHT_TOTAL) * factor) / factor;
  if (Math.abs(gap) <= WEIGHT_TOLERANCE) {
    return null;
  }

  const { points: total } = computeTotals(cards);
  return { kind: gap > 0 ? 'over' : 'missing', total, amount: Math.abs(gap) };
}

/**
 * Methods selected across the cards; whole-class cards compile without methods, so they count none.
 * @param cards test cards
 * @returns the number of selected methods
 */
export function methodsCount(cards: readonly TestCard[]): number {
  return cards
    .filter(card => card.typeId === METHODS_CARD_TYPE_ID)
    .reduce((sum, card) => sum + card.methods.length, 0);
}

/**
 * Counters of the tests section: cards, methods, classes and the sum of weights (a null weight counts 0).
 * @param cards test cards
 * @returns the totals
 */
export function computeTotals(cards: readonly TestCard[]): GradingTotals {
  const rawPoints = cards.reduce((sum, card) => {
    const p = card.points;
    return sum + (typeof p === 'number' && Number.isFinite(p) ? p : 0);
  }, 0);
  return {
    tests: cards.length,
    methods: methodsCount(cards),
    classes: cards.filter(card => card.className !== '').length,
    // Rounded once here so every consumer (header, percentages) gets a clean number instead of an
    // accumulated float artifact (e.g. 0.1 + 0.2 lands on 0.30000000000000004).
    points: Math.round(rawPoints * 100) / 100,
  };
}

/**
 * Total caps of the Sandbox the cards exceed.
 * @param totals counters of the tests section
 * @returns the exceeded caps, empty when all fit
 */
export function totalsLimitErrors(totals: GradingTotals): TotalsLimitError[] {
  const errors: TotalsLimitError[] = [];

  if (totals.methods > MAX_TOTAL_METHODS) {
    errors.push('tooManyMethods');
  }
  if (totals.classes > MAX_TOTAL_CLASSES) {
    errors.push('tooManyClasses');
  }
  if (totals.tests > MAX_TESTS) {
    errors.push('tooManyTests');
  }

  return errors;
}
