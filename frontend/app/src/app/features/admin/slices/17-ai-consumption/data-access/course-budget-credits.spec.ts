import { describe, expect, it } from 'vitest';

import {
  courseCreditsTotalError,
  creditsToUsd,
  minimumCourseCredits,
  parseCreditsTotal,
  usdToCredits,
} from './course-budget-credits';

describe('course budget in credits', () => {
  it('converts credits to the exact USD total the service stores, and back', () => {
    expect(creditsToUsd('200000')).toBe('2.0000');
    expect(creditsToUsd('10')).toBe('0.0001');
    expect(creditsToUsd('1234560')).toBe('12.3456');
    expect(creditsToUsd('0')).toBe('0.0000');
    expect(usdToCredits('2.0000')).toBe('200000');
    expect(usdToCredits('12.3456')).toBe('1234560');
    expect(usdToCredits('3')).toBe('300000');
    expect(usdToCredits('0.5')).toBe('50000');
  });

  it('refuses what does not convert exactly', () => {
    expect(creditsToUsd('15')).toBeNull();
    expect(creditsToUsd('-10')).toBeNull();
    expect(usdToCredits('1.23456')).toBeNull();
    expect(usdToCredits('abc')).toBeNull();
  });

  it('reads a typed total with or without group separators', () => {
    expect(parseCreditsTotal('200.000')).toBe('200000');
    expect(parseCreditsTotal(' 200 000 ')).toBe('200000');
    expect(parseCreditsTotal('0050')).toBe('50');
    expect(parseCreditsTotal('12.5x')).toBeNull();
    expect(parseCreditsTotal('200,5')).toBeNull();
    for (const value of ['1.000.500', '1,000,500', '1 000 500', '1000500'])
      expect(parseCreditsTotal(value)).toBe('1000500');
    for (const value of ['1.000,500', '1,000.500']) expect(parseCreditsTotal(value)).toBeNull();
    expect(parseCreditsTotal('99999999999990')).toBeNull();
  });

  it('asks for a multiple of ten and at least what is given out and in Market', () => {
    expect(courseCreditsTotalError('200000', '150000')).toBeNull();
    expect(courseCreditsTotalError('200005', null)).toBe('invalid');
    expect(courseCreditsTotalError('', null)).toBe('invalid');
    expect(courseCreditsTotalError('100000', '150000')).toBe('belowMinimum');
    expect(courseCreditsTotalError('150000', '150000')).toBeNull();
    // An unknown minimum never blocks.
    expect(courseCreditsTotalError('10', null)).toBeNull();
  });

  it('takes the minimum from what is given out plus Market, or only what is given out', () => {
    expect(minimumCourseCredits('100000', '50000')).toBe('150000');
    expect(minimumCourseCredits('100000', null)).toBe('100000');
    expect(minimumCourseCredits(null, '50000')).toBeNull();
  });
});
