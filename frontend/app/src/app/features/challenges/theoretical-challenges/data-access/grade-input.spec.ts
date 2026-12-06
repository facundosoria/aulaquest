import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../core/i18n/i18n-testing';

import { gradeError, hasTooManyDecimals, typedCents } from './grade-input';

describe('grade input', () => {
  const i18n = spanishI18n();

  it('reads a grade with a comma or a dot', () => {
    expect(typedCents('2,25')).toBe(225);
    expect(typedCents(' 2.5 ')).toBe(250);
  });

  it('does not read what is not a plain number: letters, exponents, hex', () => {
    for (const text of ['abc', '1e2', '0x10', '1,2,3', '--1', '']) {
      expect(typedCents(text)).toBeNaN();
    }
    expect(typedCents('.5')).toBe(50);
    expect(typedCents('-1')).toBe(-100);
  });

  it('flags more decimals than the service keeps, instead of rounding them', () => {
    expect(hasTooManyDecimals('99,999')).toBe(true);
    expect(hasTooManyDecimals('20.001')).toBe(true);
    expect(hasTooManyDecimals('99,99')).toBe(false);
    expect(hasTooManyDecimals('100')).toBe(false);
    expect(gradeError(i18n, '1e2', { points: 25, gradeScale: 100 })).toBeTruthy();
  });

  it('accepts a grade within the maximum of the scale', () => {
    expect(gradeError(i18n, '2,5', { points: 25, gradeScale: 10 })).toBeNull();
    expect(gradeError(i18n, '25', { points: 25, gradeScale: 100 })).toBeNull();
  });

  it('asks for a grade, a range and two decimals at most', () => {
    expect(gradeError(i18n, ' ', { points: 25, gradeScale: 100 })).toBeTruthy();
    expect(gradeError(i18n, '26', { points: 25, gradeScale: 100 })).toContain('25,00');
    expect(gradeError(i18n, '1,255', { points: 25, gradeScale: 100 })).toBeTruthy();
  });
});
