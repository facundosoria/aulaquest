import { describe, expect, it } from 'vitest';

import {
  criterionWeightChoices,
  roundCriterionWeight,
  splitCriterionWeights,
} from './criterion-weights';

describe('criterion weights (two decimals)', () => {
  describe('criterionWeightChoices', () => {
    it('offers multiples of 5 and the even shares of 100 among the rows, positive, highest first', () => {
      const values = criterionWeightChoices({ rows: 3, current: null });
      expect(values.slice(0, 4)).toEqual([100, 95, 90, 85]);
      expect(values).toContain(50);
      expect(values).toContain(33.33);
      expect(values).not.toContain(0);
      expect(values).not.toContain(-5);
      expect([...values].sort((a, b) => b - a)).toEqual(values);
    });

    it('includes the shares for 2 to rows parts, rounded to two decimals', () => {
      const values = criterionWeightChoices({ rows: 8, current: null });
      expect(values).toEqual(expect.arrayContaining([50, 33.33, 25, 20, 16.67, 14.29, 12.5]));
    });

    it('adds the current value when the list does not have it, once', () => {
      const values = criterionWeightChoices({ rows: 3, current: 33.34 });
      expect(values.filter(v => v === 33.34)).toHaveLength(1);
      expect(values[0]).toBe(100);
    });

    it('does not duplicate a current value the list already has', () => {
      const values = criterionWeightChoices({ rows: 3, current: 50 });
      expect(values.filter(v => v === 50)).toHaveLength(1);
    });
  });

  describe('roundCriterionWeight', () => {
    it('rounds to two decimals', () => {
      expect(roundCriterionWeight(100 / 3)).toBe(33.33);
      expect(roundCriterionWeight(12.5)).toBe(12.5);
    });
  });

  describe('splitCriterionWeights', () => {
    it('gives every criterion the same rounded share', () => {
      expect(splitCriterionWeights(3)).toEqual([33.33, 33.33, 33.33]);
      expect(splitCriterionWeights(4)).toEqual([25, 25, 25, 25]);
      expect(splitCriterionWeights(7)).toEqual(Array.from({ length: 7 }, () => 14.29));
    });

    it('stays within the 0,05 tolerance of 100 for every count of criteria', () => {
      for (let rows = 1; rows <= 10; rows++) {
        const sum = splitCriterionWeights(rows).reduce((acc, each) => acc + each * 100, 0);
        expect(Math.abs(Math.round(sum) - 10_000)).toBeLessThanOrEqual(5);
      }
    });

    it('returns nothing without rows', () => {
      expect(splitCriterionWeights(0)).toEqual([]);
    });
  });
});
