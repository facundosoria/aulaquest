import { describe, expect, it } from 'vitest';

import {
  adjacentFittingCount,
  clampDrawCount,
  editableDrawCount,
  nearestFittingCount,
  poolPointsFit,
  poolRules,
  poolShareCents,
} from './quiz-pool-rules';

const FULL_SCORE = 10000;

describe('quiz-pool-rules', () => {
  it('splits the full score evenly between the questions each student gets', () => {
    expect(poolShareCents(FULL_SCORE, 4)).toBe(2500);
    expect(poolShareCents(FULL_SCORE, 3)).toBe(3333);
    expect(poolShareCents(FULL_SCORE, 6)).toBe(1667);
  });

  it('closes the split for 1 to 17 questions on 100', () => {
    for (let count = 1; count <= 17; count++) {
      expect(poolPointsFit(count, FULL_SCORE, 100), `K = ${count}`).toBe(true);
    }
  });

  it('rejects the amounts whose equal split drifts past the tolerance', () => {
    for (const count of [18, 19, 22, 24, 26, 27, 30]) {
      expect(poolPointsFit(count, FULL_SCORE, 100), `K = ${count}`).toBe(false);
    }
  });

  it('measures the tolerance on 100 also for a quiz graded on 10', () => {
    // 3 x 3,33 is 9,99 on 10, which is 99,9 once stored on 100: past the tolerance.
    expect(poolShareCents(1000, 3)).toBe(333);
    expect(poolPointsFit(3, 1000, 10)).toBe(false);
    expect(poolPointsFit(4, 1000, 10)).toBe(true);
  });

  it('moves the default amount to the nearest one whose split closes', () => {
    expect(nearestFittingCount(3, FULL_SCORE, 100)).toBe(3);
    // On 10 only 1, 2, 4, 5, 8, 10... close: 3 goes to the lower neighbour.
    expect(nearestFittingCount(3, 1000, 10)).toBe(2);
    expect(nearestFittingCount(18, FULL_SCORE, 100)).toBe(17);
  });

  it('steps to the next amount that closes and stops where there is none', () => {
    expect(adjacentFittingCount(17, 1, 19, FULL_SCORE, 100)).toBeNull();
    expect(adjacentFittingCount(17, -1, 19, FULL_SCORE, 100)).toBe(16);
    expect(adjacentFittingCount(2, 1, 10, 1000, 10)).toBe(4);
    expect(adjacentFittingCount(4, -1, 10, 1000, 10)).toBe(2);
    expect(adjacentFittingCount(1, -1, 10, FULL_SCORE, 100)).toBeNull();
  });

  it('keeps the amount between 1 and the questions of the quiz', () => {
    expect(clampDrawCount(0, 5)).toBe(1);
    expect(clampDrawCount(9, 5)).toBe(5);
    expect(clampDrawCount(3, 5)).toBe(3);
    expect(clampDrawCount(Number.NaN, 5)).toBe(1);
    expect(clampDrawCount(3, 0)).toBe(1);
  });

  it('writes one rule over every question', () => {
    expect(poolRules(2)).toEqual([{ rule: 1, drawCount: 2 }]);
  });

  it('edits only a pool of one rule that every question names', () => {
    const rule = { rule: 1, drawCount: 2 };
    expect(editableDrawCount([rule], [1, 1, 1])).toBe(2);
    expect(editableDrawCount([rule], [1, undefined, 1])).toBeNull();
    expect(editableDrawCount([rule, { rule: 2, drawCount: 1 }], [1, 2])).toBeNull();
    expect(editableDrawCount(undefined, [undefined])).toBeNull();
    expect(editableDrawCount([rule], [])).toBeNull();
  });
});
