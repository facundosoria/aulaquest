import { describe, expect, it } from 'vitest';

import { historyPeriodRange } from './git-history-period';

describe('historyPeriodRange', () => {
  const fixedNow = new Date('2026-11-15T18:30:00.000Z');

  it('returns an empty range for "all"', () => {
    const range = historyPeriodRange('all', '2026-11-01', '2026-11-10', fixedNow);
    expect(range).toEqual({});
  });

  it('computes 24h span from the provided instant', () => {
    const range = historyPeriodRange('24h', null, null, fixedNow);
    const expected = new Date(fixedNow.getTime() - 24 * 60 * 60 * 1000).toISOString();
    expect(range.from).toBe(expected);
    expect(range.to).toBeUndefined();
  });

  it('computes 7d span from the provided instant', () => {
    const range = historyPeriodRange('7d', null, null, fixedNow);
    const expected = new Date(fixedNow.getTime() - 7 * 24 * 60 * 60 * 1000).toISOString();
    expect(range.from).toBe(expected);
    expect(range.to).toBeUndefined();
  });

  it('computes 30d span from the provided instant', () => {
    const range = historyPeriodRange('30d', null, null, fixedNow);
    const expected = new Date(fixedNow.getTime() - 30 * 24 * 60 * 60 * 1000).toISOString();
    expect(range.from).toBe(expected);
    expect(range.to).toBeUndefined();
  });

  it('computes custom range with local start and end of day', () => {
    const range = historyPeriodRange('custom', '2026-11-10', '2026-11-14', fixedNow);
    const expectedFrom = new Date(2026, 10, 10, 0, 0, 0, 0).toISOString();
    const expectedTo = new Date(2026, 10, 14, 23, 59, 59, 999).toISOString();
    expect(range.from).toBe(expectedFrom);
    expect(range.to).toBe(expectedTo);
  });

  it('omits empty dates in custom period', () => {
    expect(historyPeriodRange('custom', '', '', fixedNow)).toEqual({});
    expect(historyPeriodRange('custom', null, null, fixedNow)).toEqual({});
  });

  it('supports custom period with only "from"', () => {
    const range = historyPeriodRange('custom', '2026-11-10', '', fixedNow);
    const expectedFrom = new Date(2026, 10, 10, 0, 0, 0, 0).toISOString();
    expect(range.from).toBe(expectedFrom);
    expect(range.to).toBeUndefined();
  });

  it('supports custom period with only "to"', () => {
    const range = historyPeriodRange('custom', '', '2026-11-14', fixedNow);
    const expectedTo = new Date(2026, 10, 14, 23, 59, 59, 999).toISOString();
    expect(range.from).toBeUndefined();
    expect(range.to).toBe(expectedTo);
  });

  it('ignores invalid dates in custom period', () => {
    const range = historyPeriodRange('custom', 'invalid-date', 'not-a-date', fixedNow);
    expect(range).toEqual({});
  });
});
