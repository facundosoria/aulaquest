import {
  MONTHS_OFFERED,
  filtersForMonth,
  formatMonth,
  isMonthKey,
  monthKeyOf,
  monthKeysOffered,
} from './summary-month';

describe('isMonthKey', () => {
  it('accepts a year and a month written as YYYY-MM', () => {
    // GIVEN months of the calendar, the first and the last included
    // WHEN they are checked
    // THEN
    expect(isMonthKey('2026-01')).toBe(true);
    expect(isMonthKey('2026-12')).toBe(true);
  });

  it('refuses anything else', () => {
    // GIVEN values that look like a month but are not one
    // WHEN they are checked
    // THEN
    expect(isMonthKey('2026-13')).toBe(false);
    expect(isMonthKey('2026-00')).toBe(false);
    expect(isMonthKey('2026-1')).toBe(false);
    expect(isMonthKey('2026-10-01')).toBe(false);
    expect(isMonthKey(undefined)).toBe(false);
  });
});

describe('monthKeyOf', () => {
  it('names the month by its UTC day, not by the local one', () => {
    // GIVEN the last instant of October in UTC, which is already November in UTC+1 and later
    const lastInstant = new Date(Date.UTC(2026, 9, 31, 23, 59, 59));

    // WHEN
    const month = monthKeyOf(lastInstant);

    // THEN
    expect(month).toBe('2026-10');
  });

  it('keeps the month on its first instant in UTC, whatever the local zone says', () => {
    // GIVEN the first instant of November in UTC, which is still October in UTC-3
    const firstInstant = new Date(Date.UTC(2026, 10, 1, 0, 0, 0));

    // WHEN
    const month = monthKeyOf(firstInstant);

    // THEN
    expect(month).toBe('2026-11');
  });
});

describe('monthKeysOffered', () => {
  it('offers the current month and the eleven before it, newest first', () => {
    // GIVEN the 12th of October 2026
    const now = new Date(Date.UTC(2026, 9, 12));

    // WHEN
    const months = monthKeysOffered(now);

    // THEN
    expect(months.length).toBe(MONTHS_OFFERED);
    expect(months[0]).toBe('2026-10');
    expect(months[1]).toBe('2026-09');
    expect(months[11]).toBe('2025-11');
  });

  it('crosses the year boundary without skipping or repeating a month', () => {
    // GIVEN the 3rd of February 2026
    const now = new Date(Date.UTC(2026, 1, 3));

    // WHEN
    const months = monthKeysOffered(now, 4);

    // THEN
    expect(months).toEqual(['2026-02', '2026-01', '2025-12', '2025-11']);
  });
});

describe('filtersForMonth', () => {
  const now = new Date(Date.UTC(2026, 9, 12, 15, 0, 0));

  it('leaves the dates out for the current month, so the service measures up to today', () => {
    // GIVEN the month of "now"
    // WHEN the filters are built
    const filters = filtersForMonth('2026-10', false, now);

    // THEN
    expect(filters).toEqual({ includeNonAi: false });
  });

  it('asks for a past month from its first day to its last one, in UTC', () => {
    // GIVEN a past month of 30 days
    // WHEN
    const filters = filtersForMonth('2026-09', true, now);

    // THEN
    expect(filters).toEqual({ from: '2026-09-01', to: '2026-09-30', includeNonAi: true });
  });

  it('ends a month of 31 days on its day 31', () => {
    // GIVEN
    // WHEN
    const filters = filtersForMonth('2026-08', false, now);

    // THEN
    expect(filters.to).toBe('2026-08-31');
  });

  it('ends February on the 29th in a leap year and on the 28th otherwise', () => {
    // GIVEN a leap year and a common one
    // WHEN
    const leap = filtersForMonth('2024-02', false, now);
    const common = filtersForMonth('2025-02', false, now);

    // THEN
    expect(leap.to).toBe('2024-02-29');
    expect(common.to).toBe('2025-02-28');
  });

  it('decides "current month" by the UTC calendar of now', () => {
    // GIVEN 23:30 UTC on the last day of September: in UTC-3 it is still September 30th, in UTC+2
    // already October; the service measures in UTC, so the current month is September
    const lateSeptember = new Date(Date.UTC(2026, 8, 30, 23, 30, 0));

    // WHEN
    const filters = filtersForMonth('2026-09', false, lateSeptember);

    // THEN
    expect(filters).toEqual({ includeNonAi: false });
  });

  it('falls back to the current month when the key is not a month', () => {
    // GIVEN a value that is not a month
    // WHEN
    const filters = filtersForMonth('not-a-month', true, now);

    // THEN
    expect(filters).toEqual({ includeNonAi: true });
  });
});

describe('formatMonth', () => {
  it('writes the month and the year in the language of the user, with a capital letter', () => {
    // GIVEN October 2026
    // WHEN it is written in Spanish and in English
    const spanish = formatMonth('2026-10', 'es-AR');
    const english = formatMonth('2026-10', 'en');

    // THEN
    expect(spanish).toBe('Octubre de 2026');
    expect(english).toBe('October 2026');
  });

  it('does not shift the month with the local zone', () => {
    // GIVEN the first month of a year, the one a zone behind UTC would push to the year before
    // WHEN
    const text = formatMonth('2026-01', 'es-AR');

    // THEN
    expect(text).toBe('Enero de 2026');
  });

  it('gives back what it cannot read', () => {
    // GIVEN a value that is not a month
    // WHEN
    const text = formatMonth('whatever', 'es-AR');

    // THEN
    expect(text).toBe('whatever');
  });
});
