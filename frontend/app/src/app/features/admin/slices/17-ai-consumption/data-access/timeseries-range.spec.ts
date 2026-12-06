import { describe, expect, it } from 'vitest';

import {
  MAX_DATE,
  MIN_DATE,
  dateBounds,
  defaultRange,
  firstAllowedFrom,
  lastAllowedTo,
  localToday,
  previousRange,
  rangeProblemField,
  utcDateOf,
  validateRange,
} from './timeseries-range';

describe('validateRange', () => {
  it('accepts a range of exactly 12 months, the last day included', () => {
    expect(validateRange('2025-10-12', '2026-10-11')).toBeNull();
  });

  it('rejects a range one day longer than 12 months', () => {
    expect(validateRange('2025-10-12', '2026-10-12')).toBe('tooLong');
  });

  it('clamps the end of the month like the server does', () => {
    // 2024-02-29 plus 12 months is 2025-02-28 (no 29th), so the last allowed day is 2025-02-27.
    expect(lastAllowedTo('2024-02-29')).toBe('2025-02-27');
    expect(validateRange('2024-02-29', '2025-02-27')).toBeNull();
    expect(validateRange('2024-02-29', '2025-02-28')).toBe('tooLong');
  });

  it('accepts a single day', () => {
    expect(validateRange('2026-10-01', '2026-10-01')).toBeNull();
  });

  it('rejects a range that ends before it starts', () => {
    expect(validateRange('2026-10-02', '2026-10-01')).toBe('fromAfterTo');
  });

  it('asks for both dates', () => {
    expect(validateRange('', '2026-10-01')).toBe('missing');
    expect(validateRange('2026-10-01', '')).toBe('missing');
  });

  it('rejects dates that do not exist', () => {
    expect(validateRange('2026-02-30', '2026-03-01')).toBe('invalidDate');
    expect(validateRange('2026-13-01', '2026-12-01')).toBe('invalidDate');
    expect(validateRange('01/10/2026', '2026-10-02')).toBe('invalidDate');
  });

  it('rejects years outside 2000-2100', () => {
    expect(validateRange('1999-12-31', '2000-01-10')).toBe('yearOutOfRange');
    expect(validateRange('2100-12-01', '2101-01-01')).toBe('yearOutOfRange');
  });

  it('reads the years 0-99 as written, not as 1900-1999', () => {
    // Year 0 is a leap year; read as 1900 its 29th of February would not exist.
    expect(validateRange('0000-02-29', '2026-10-01')).toBe('yearOutOfRange');
    expect(rangeProblemField('0000-02-29', '2026-10-01', 'yearOutOfRange')).toBe('from');
    expect(validateRange('2026-10-01', '0002-10-12')).toBe('yearOutOfRange');
    expect(rangeProblemField('2026-10-01', '0002-10-12', 'yearOutOfRange')).toBe('to');
  });
});

describe('utcDateOf', () => {
  it('keeps a year below 100 instead of moving it to the 1900s', () => {
    expect(utcDateOf(2, 9, 12).getUTCFullYear()).toBe(2);
    expect(utcDateOf(2026, 9, 12).toISOString()).toBe('2026-10-12T00:00:00.000Z');
  });
});

describe('lastAllowedTo', () => {
  it('is null for an invalid start', () => {
    expect(lastAllowedTo('2026-02-30')).toBeNull();
  });
});

describe('firstAllowedFrom', () => {
  it('firstAllowedFrom_anyEnd_returnsTheEarliestStartTheServerAccepts', () => {
    // GIVEN: ends whose 12 months back fall on months of different lengths
    const ends = ['2026-10-11', '2025-02-27', '2026-03-31', '2025-02-28'];

    // WHEN
    const starts = ends.map(firstAllowedFrom);

    // THEN: each start reaches its end, and one day earlier would be too long
    starts.forEach((start, index) => {
      expect(validateRange(start!, ends[index])).toBeNull();
      const dayBefore = utcDateOf(
        Number(start!.slice(0, 4)),
        Number(start!.slice(5, 7)) - 1,
        Number(start!.slice(8)) - 1,
      )
        .toISOString()
        .slice(0, 10);
      expect(validateRange(dayBefore, ends[index])).toBe('tooLong');
    });
    expect(starts[0]).toBe('2025-10-12');
  });

  it('firstAllowedFrom_invalidEnd_returnsNull', () => {
    // GIVEN
    const end = '2026-02-30';

    // WHEN
    const start = firstAllowedFrom(end);

    // THEN
    expect(start).toBeNull();
  });
});

describe('dateBounds', () => {
  it('dateBounds_validRange_limitsEachDateByTheOtherAndTwelveMonths', () => {
    // GIVEN
    const from = '2026-01-05';
    const to = '2026-10-20';

    // WHEN
    const bounds = dateBounds(from, to);

    // THEN
    expect(bounds).toEqual({
      fromMin: '2025-10-21',
      fromMax: '2026-10-20',
      toMin: '2026-01-05',
      toMax: '2027-01-04',
    });
  });

  it('dateBounds_unreadableDates_keepOnlyTheYearsTheServerAccepts', () => {
    // GIVEN
    const from = '';
    const to = '2026-02-30';

    // WHEN
    const bounds = dateBounds(from, to);

    // THEN
    expect(bounds).toEqual({
      fromMin: MIN_DATE,
      fromMax: MAX_DATE,
      toMin: MIN_DATE,
      toMax: MAX_DATE,
    });
    expect([MIN_DATE, MAX_DATE]).toEqual(['2000-01-01', '2100-12-31']);
  });

  it('dateBounds_rangeNearTheLastYear_neverOffersADateAfter2100', () => {
    // GIVEN
    const from = '2100-06-01';
    const to = '2100-07-01';

    // WHEN
    const bounds = dateBounds(from, to);

    // THEN
    expect(bounds.toMax).toBe(MAX_DATE);
  });
});

describe('defaultRange', () => {
  // Local instants (month is zero-based), so the tests read the same in any time zone.
  it('covers the last three calendar months up to today', () => {
    expect(defaultRange(new Date(2026, 9, 12, 15, 0))).toEqual({
      from: '2026-08-01',
      to: '2026-10-12',
    });
  });

  it("ends on today's date of the admin's calendar, not tomorrow in UTC", () => {
    // 22:00 in Buenos Aires is already the 13th in UTC; "Hasta" must not open on tomorrow.
    expect(defaultRange(new Date(2026, 9, 12, 22, 0)).to).toBe('2026-10-12');
    expect(localToday(new Date(2026, 9, 12, 23, 59))).toBe('2026-10-12');
  });

  it('goes back across the year', () => {
    expect(defaultRange(new Date(2026, 0, 15, 12, 0))).toEqual({
      from: '2025-11-01',
      to: '2026-01-15',
    });
  });

  it('always fits in the 12-month limit', () => {
    const { from, to } = defaultRange(new Date(2026, 2, 31, 12, 0));
    expect(validateRange(from, to)).toBeNull();
  });
});

describe('rangeProblemField', () => {
  it('points at the date that is missing, unreadable or out of the years', () => {
    expect(rangeProblemField('', '2026-10-01', 'missing')).toBe('from');
    expect(rangeProblemField('2026-10-01', '', 'missing')).toBe('to');
    expect(rangeProblemField('2026-02-30', '2026-03-01', 'invalidDate')).toBe('from');
    expect(rangeProblemField('2026-03-01', '2026-02-30', 'invalidDate')).toBe('to');
    expect(rangeProblemField('1999-12-31', '2000-01-10', 'yearOutOfRange')).toBe('from');
    expect(rangeProblemField('2100-12-01', '2101-01-01', 'yearOutOfRange')).toBe('to');
  });

  it('shows a reversed or too long range on "Hasta", the date usually moved to fix it', () => {
    expect(rangeProblemField('2026-10-02', '2026-10-01', 'fromAfterTo')).toBe('to');
    expect(rangeProblemField('2025-10-12', '2026-10-12', 'tooLong')).toBe('to');
  });
});

describe('previousRange', () => {
  it('is the range of the same length that ends the day before', () => {
    expect(previousRange('2026-08-01', '2026-10-12')).toEqual({
      from: '2026-05-20',
      to: '2026-07-31',
    });
    expect(previousRange('2026-10-05', '2026-10-05')).toEqual({
      from: '2026-10-04',
      to: '2026-10-04',
    });
  });

  it('crosses a 29th of February with the same number of days', () => {
    expect(previousRange('2025-03-01', '2026-02-28')).toEqual({
      from: '2024-03-01',
      to: '2025-02-28',
    });
  });

  it('is null when the same days before would break the 12-month limit of the server', () => {
    // 366 days ending on a 29th of February fit in 12 months; the same days before, ending on
    // 28 February 2023, start on 28 February 2022 and go one day over.
    expect(previousRange('2023-03-01', '2024-02-29')).toBeNull();
  });

  it('is null for an invalid range or one that would start before 2000', () => {
    expect(previousRange('2026-10-02', '2026-10-01')).toBeNull();
    expect(previousRange('2000-01-01', '2000-01-10')).toBeNull();
  });
});
