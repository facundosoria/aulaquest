import { describe, expect, it } from 'vitest';

import {
  equalSplit,
  exceedsDistributable,
  marketCredits,
  multiplyCredits,
  wholeCredits,
} from './credit-distribution';

describe('credit distribution', () => {
  it('splits the available credits in equal parts rounded down to tens, with the leftover', () => {
    expect(equalSplit('500000', 30)).toEqual({
      perStudent: '16660',
      students: 30,
      total: '499800',
      leftover: '200',
    });
    expect(equalSplit('1000', 4)).toEqual({
      perStudent: '250',
      students: 4,
      total: '1000',
      leftover: '0',
    });
    // Exact far past Number.MAX_SAFE_INTEGER.
    expect(equalSplit('90000000000000000000', 3)?.perStudent).toBe('30000000000000000000');
  });

  it('returns a zero share when there is too little to give everyone ten credits', () => {
    expect(equalSplit('90', 10)).toEqual({
      perStudent: '0',
      students: 10,
      total: '0',
      leftover: '90',
    });
    expect(equalSplit('0', 3)?.perStudent).toBe('0');
  });

  it('has no split without students or without a whole amount', () => {
    expect(equalSplit('1000', 0)).toBeNull();
    expect(equalSplit('1000', -1)).toBeNull();
    expect(equalSplit('1000.5', 2)).toBeNull();
    expect(equalSplit('', 2)).toBeNull();
  });

  it('tells when an amount for every recipient exceeds the available credits', () => {
    expect(exceedsDistributable('20000', 30, '500000')).toBe(true);
    expect(exceedsDistributable('16660', 30, '500000')).toBe(false);
    expect(exceedsDistributable('500000', 1, '500000')).toBe(false);
    // An invalid amount, no recipients or an unknown availability never block here.
    expect(exceedsDistributable('abc', 3, '10')).toBe(false);
    expect(exceedsDistributable('100', 0, '10')).toBe(false);
    expect(exceedsDistributable('100', 3, undefined)).toBe(false);
  });

  it('counts open and closing pools and skips closed or unknown states', () => {
    const pools = [
      ...Array.from({ length: 14 }, () => ({ state: 'OPEN', allocatedCredits: 50000 })),
      { state: 'CLOSING', allocatedCredits: 70000 },
      { state: 'CLOSED', allocatedCredits: 5000 },
      { state: 'CANCELLED', allocatedCredits: 7500 },
    ];
    expect(marketCredits(pools)).toBe('770000');
    expect(marketCredits([])).toBe('0');
  });

  it('reads and multiplies whole credits exactly', () => {
    expect(wholeCredits(' 120 ')).toBe(120n);
    expect(wholeCredits('-5')).toBeNull();
    expect(wholeCredits(null)).toBeNull();
    expect(multiplyCredits('5000', 40)).toBe('200000');
    expect(multiplyCredits('5000', '3')).toBe('15000');
    expect(multiplyCredits('5000', 1.5)).toBeNull();
  });
});
