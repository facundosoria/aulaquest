import { describe, expect, it } from 'vitest';
import { categoryVar, isThemeCategory } from './category-colors';

describe('category colours', () => {
  it('accepts exactly the integers 1 to 8', () => {
    for (let category = 1; category <= 8; category++) {
      expect(isThemeCategory(category)).toBe(true);
    }
  });

  it('rejects out-of-range, fractional and non-number values', () => {
    for (const value of [0, 9, -1, 1.5, NaN, Infinity, '3', null, undefined, {}]) {
      expect(isThemeCategory(value)).toBe(false);
    }
  });

  it('builds the CSS variable for a supported category', () => {
    expect(categoryVar(1)).toBe('var(--category-1)');
    expect(categoryVar(8)).toBe('var(--category-8)');
  });

  it('returns null for every unsupported value, so callers can fall back to a default', () => {
    expect(categoryVar(0)).toBeNull();
    expect(categoryVar('2')).toBeNull();
    expect(categoryVar(undefined)).toBeNull();
  });
});
