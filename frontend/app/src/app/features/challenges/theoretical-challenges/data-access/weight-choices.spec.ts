import { describe, expect, it } from 'vitest';

import {
  formatWeight,
  formatWeightShare,
  isNearTotal,
  isValidWeight,
  MOODLE_WEIGHTS,
  roundWeight,
  splitEvenly,
  splitExactly,
  splitPool,
  sumsToHundred,
  sumUnits,
  weightChoices,
} from './weight-choices';

describe('weight choices', () => {
  describe('MOODLE_WEIGHTS', () => {
    it('is the fixed Moodle list, from 100 down to -100, with 0 in the middle', () => {
      expect(MOODLE_WEIGHTS).toHaveLength(41);
      expect(MOODLE_WEIGHTS.slice(0, 4)).toEqual([100, 90, 83.33333, 80]);
      expect(MOODLE_WEIGHTS[20]).toBe(0);
      expect(MOODLE_WEIGHTS.slice(-3)).toEqual([-83.33333, -90, -100]);
    });

    it('has negatives that mirror the positives', () => {
      const positives = MOODLE_WEIGHTS.filter(v => v > 0);
      const negatives = MOODLE_WEIGHTS.filter(v => v < 0).map(v => -v);
      expect(negatives.sort((a, b) => b - a)).toEqual([...positives].sort((a, b) => b - a));
    });
  });

  describe('weightChoices', () => {
    it('offers the fixed list, highest first', () => {
      const values = weightChoices({ allowNegative: false, current: null });
      expect(values.slice(0, 4)).toEqual([100, 90, 83.33333, 80]);
      expect([...values].sort((a, b) => b - a)).toEqual(values);
    });

    it('shows the even shares with five decimals and 0 among the positives', () => {
      const values = weightChoices({ allowNegative: false, current: null });
      expect(values).toEqual(
        expect.arrayContaining([50, 33.33333, 16.66667, 14.28571, 12.5, 11.11111, 5, 0]),
      );
      expect(values).not.toContain(-5);
    });

    it('adds the negatives of the fixed list when allowNegative is set', () => {
      const values = weightChoices({ allowNegative: true, current: null });
      expect(values).toEqual(expect.arrayContaining([-5, -33.33333, -100, 0]));
      expect(values.filter(v => v === 0)).toHaveLength(1);
      expect(values).toHaveLength(MOODLE_WEIGHTS.length);
    });

    it('adds the current value when the list does not have it, once', () => {
      const values = weightChoices({ allowNegative: false, current: 33.34 });
      expect(values.filter(v => v === 33.34)).toHaveLength(1);
      expect(values).not.toContain(33.33);
    });

    it('adds a value that is not in the list, such as an old 33.33', () => {
      const values = weightChoices({ allowNegative: true, current: 33.33 });
      expect(values).toContain(33.33);
      expect(values.filter(v => v === 33.33)).toHaveLength(1);
      expect(values.indexOf(33.33)).toBeGreaterThan(values.indexOf(33.33333));
    });

    it('does not duplicate a current value the list already has', () => {
      const values = weightChoices({ allowNegative: false, current: 50 });
      expect(values.filter(v => v === 50)).toHaveLength(1);
    });

    it('keeps negatives out of the list when allowNegative is not set, even for a negative current', () => {
      const values = weightChoices({ allowNegative: false, current: null });
      expect(values.every(v => v >= 0)).toBe(true);
    });
  });

  describe('sumsToHundred', () => {
    it('accepts three even shares of 33.33333 as 100, within the tolerance', () => {
      expect(sumsToHundred([33.33333, 33.33333, 33.33333])).toBe(true);
      expect(sumsToHundred([33.33333, 33.33333, 33.33334])).toBe(true);
    });

    it('accepts three shares of 33.33 (99.99) and three of 33.33333, within the 0.05 tolerance', () => {
      expect(sumsToHundred([33.33, 33.33, 33.33])).toBe(true);
      expect(sumsToHundred([33.33333, 33.33333, 33.33333])).toBe(true);
    });

    it('accepts a sum up to 0.05 away from 100 and rejects more', () => {
      expect(sumsToHundred([99.95])).toBe(true);
      expect(sumsToHundred([100.05])).toBe(true);
      expect(sumsToHundred([99.94])).toBe(false);
      expect(sumsToHundred([100.06])).toBe(false);
    });

    it('does not fail on float noise', () => {
      expect(sumsToHundred([0.1, 0.2, 99.7])).toBe(true);
    });
  });

  describe('isNearTotal', () => {
    it('accepts a sum up to 0.05 away from the total and rejects more', () => {
      expect(isNearTotal(99.95, 100)).toBe(true);
      expect(isNearTotal(100.05, 100)).toBe(true);
      expect(isNearTotal(99.99, 100)).toBe(true);
      expect(isNearTotal(99.9, 100)).toBe(false);
      expect(isNearTotal(100.06, 100)).toBe(false);
    });
  });

  describe('sumUnits', () => {
    it('adds in units of 0.00001, exact for five decimals', () => {
      expect(sumUnits([33.33333, 33.33333, 33.33334])).toBe(10_000_000);
    });
  });

  describe('roundWeight', () => {
    it('rounds to five decimals', () => {
      expect(roundWeight(100 / 3)).toBe(33.33333);
      expect(roundWeight(12.5)).toBe(12.5);
    });
  });

  describe('formatWeight', () => {
    it('uses a comma, up to five decimals and drops trailing zeros', () => {
      expect(formatWeight(33.33333)).toBe('33,33333');
      expect(formatWeight(83.33333)).toBe('83,33333');
      expect(formatWeight(12.5)).toBe('12,5');
      expect(formatWeight(50)).toBe('50');
      expect(formatWeight(-25)).toBe('-25');
    });
  });

  describe('formatWeightShare', () => {
    it('shows at most two decimals in the locale, without trailing zeros', () => {
      expect(formatWeightShare(33.33333, 'es')).toBe('33,33');
      expect(formatWeightShare(71.66666, 'es')).toBe('71,67');
      expect(formatWeightShare(50, 'es')).toBe('50');
      expect(formatWeightShare(33.33333, 'en')).toBe('33.33');
    });

    it('leaves the saved weight alone: formatWeight keeps five decimals', () => {
      expect(formatWeight(33.33333)).toBe('33,33333');
    });
  });

  describe('splitEvenly', () => {
    it('gives each part the share rounded down to five decimals', () => {
      expect(splitEvenly(3)).toEqual([33.33333, 33.33333, 33.33333]);
      expect(splitEvenly(4)).toEqual([25, 25, 25, 25]);
    });

    it('shares any pool the same way, rounded down to five decimals', () => {
      expect(splitPool(40, 2)).toEqual([20, 20]);
      expect(splitPool(66.67, 3)).toEqual([22.22333, 22.22333, 22.22333]);
    });
  });

  describe('splitExactly', () => {
    it('adds the leftover units to the last parts, so the sum is exactly 100', () => {
      expect(splitExactly(3)).toEqual([33.33333, 33.33333, 33.33334]);
      expect(splitExactly(7)).toEqual([
        14.28571, 14.28571, 14.28571, 14.28571, 14.28572, 14.28572, 14.28572,
      ]);
      expect(sumUnits(splitExactly(7))).toBe(10_000_000);
    });

    it('returns nothing without rows', () => {
      expect(splitExactly(0)).toEqual([]);
    });
  });

  describe('isValidWeight', () => {
    it('accepts decimals with at most five places in -100..100', () => {
      expect(isValidWeight(33.33333)).toBe(true);
      expect(isValidWeight(-25)).toBe(true);
      expect(isValidWeight(100)).toBe(true);
      expect(isValidWeight(-83.33333)).toBe(true);
    });

    it('rejects out of range, more than five decimals and non-numbers', () => {
      expect(isValidWeight(100.01)).toBe(false);
      expect(isValidWeight(-101)).toBe(false);
      expect(isValidWeight(33.333333)).toBe(false);
      expect(isValidWeight(Number.NaN)).toBe(false);
    });
  });
});
