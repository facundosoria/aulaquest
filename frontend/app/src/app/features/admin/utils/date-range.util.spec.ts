import { signal } from '@angular/core';
import { describe, expect, it, vi } from 'vitest';

import {
  DEFAULT_PERIOD_DAYS,
  MAX_PERIOD_DAYS,
  MIN_PERIOD_DAYS,
  PERIOD_TOO_LONG_KEY,
  PERIOD_TOO_SHORT_KEY,
  createLinkedDateRange,
  defaultPeriodStartIsoDate,
  economyWindowBounds,
  extractIsoDate,
  isCourseInRange,
  nowLocalDateTime,
  periodBoundsErrorKey,
  periodDays,
  todayIsoDate,
  validatePeriodBounds,
} from './date-range.util';

describe('date-range.util', () => {
  it('defaultPeriodStartIsoDate_customPeriod_countsBothEndsAcrossTheYear', () => {
    // GIVEN / WHEN
    const start = defaultPeriodStartIsoDate(new Date(2026, 0, 5, 12), 7);

    // THEN
    expect(start).toBe('2025-12-30');
  });

  const sample = new Date(2026, 0, 5, 8, 7, 0);

  it('todayIsoDate_lateYearMonthDay_padsToTwoDigits', () => {
    // GIVEN a single-digit month and day
    const now = new Date(2026, 0, 5, 23, 59);

    // WHEN
    const iso = todayIsoDate(now);

    // THEN
    expect(iso).toBe('2026-01-05');
  });

  it('todayIsoDate_regularInstant_returnsTheLocalDate', () => {
    // GIVEN / WHEN / THEN
    expect(todayIsoDate(sample)).toBe('2026-01-05');
  });

  it('nowLocalDateTime_givenInstant_returnsTheLocalDateTimeToTheMinute', () => {
    // GIVEN / WHEN / THEN
    expect(nowLocalDateTime(sample)).toBe('2026-01-05T08:07');
  });

  it('periodLimits_reportRules_matchTheSys05Values', () => {
    // GIVEN the SYS-05 report limits {min_days: 7, default_days: 30, max_days: 180}

    // WHEN
    const limits = [MIN_PERIOD_DAYS, DEFAULT_PERIOD_DAYS, MAX_PERIOD_DAYS];

    // THEN
    expect(limits).toEqual([7, 30, 180]);
  });

  describe('periodDays', () => {
    const periods: readonly { scenario: string; from: string; to: string; days: number }[] = [
      { scenario: 'singleDay', from: '2026-10-19', to: '2026-10-19', days: 1 },
      { scenario: 'fullWeek', from: '2026-10-13', to: '2026-10-19', days: 7 },
      { scenario: 'oneDayBelowTheMinimum', from: '2026-10-14', to: '2026-10-19', days: 6 },
      { scenario: 'monthBoundary', from: '2026-09-28', to: '2026-10-02', days: 5 },
      { scenario: 'yearBoundary', from: '2025-12-30', to: '2026-01-02', days: 4 },
      { scenario: 'leapDay', from: '2028-02-28', to: '2028-03-01', days: 3 },
      { scenario: 'usSpringForward', from: '2026-03-07', to: '2026-03-09', days: 3 },
      { scenario: 'europeanFallBack', from: '2026-10-24', to: '2026-10-26', days: 3 },
      { scenario: 'longestAllowedPeriod', from: '2026-01-01', to: '2026-06-29', days: 180 },
      { scenario: 'oneDayAboveTheMaximum', from: '2026-01-01', to: '2026-06-30', days: 181 },
      {
        scenario: 'utcMinusThreeMidnightSkewSevenDays',
        from: '2026-10-01T03:00:00.000Z',
        to: '2026-10-08T02:59:59.999Z',
        days: 7,
      },
      {
        scenario: 'utcMinusThreeMidnightSkewMaxDays180',
        from: '2026-05-05T03:00:00.000Z',
        to: '2026-11-01T02:59:59.999Z',
        days: 180,
      },
    ];

    for (const { scenario, from, to, days } of periods) {
      it(`periodDays_${scenario}_countsBothEnds`, () => {
        // GIVEN a first and a last day

        // WHEN
        const counted = periodDays(from, to);

        // THEN
        expect(counted).toBe(days);
      });
    }

    const malformed: readonly { scenario: string; from: string; to: string }[] = [
      { scenario: 'emptyStart', from: '', to: '2026-10-19' },
      { scenario: 'emptyEnd', from: '2026-10-19', to: '' },
      { scenario: 'textStart', from: 'abc', to: '2026-10-19' },
    ];

    for (const { scenario, from, to } of malformed) {
      it(`periodDays_${scenario}_isNotANumber`, () => {
        // GIVEN a date that is not yyyy-MM-dd

        // WHEN
        const counted = periodDays(from, to);

        // THEN
        expect(counted).toBeNaN();
      });
    }

    it('periodDays_endBeforeStart_isBelowOne', () => {
      // GIVEN an inverted period

      // WHEN
      const oneDayBefore = periodDays('2026-10-19', '2026-10-18');
      const manyDaysBefore = periodDays('2026-10-19', '2026-10-10');

      // THEN
      expect(oneDayBefore).toBeLessThan(1);
      expect(manyDaysBefore).toBeLessThan(1);
    });
  });

  describe('validatePeriodBounds', () => {
    const limits = { minDays: 7, defaultDays: 30, maxDays: 180 };

    it('validatePeriodBounds_exactMinDaysAndMaxDays_returnsNull', () => {
      expect(validatePeriodBounds('2026-10-01', '2026-10-07', limits)).toBeNull();
      expect(validatePeriodBounds('2026-01-01', '2026-06-29', limits)).toBeNull();
      expect(
        validatePeriodBounds('2026-05-05T03:00:00.000Z', '2026-11-01T02:59:59.999Z', limits),
      ).toBeNull();
    });

    it('validatePeriodBounds_belowMinOrAboveMax_returnsViolationAndKey', () => {
      expect(validatePeriodBounds('2026-10-01', '2026-10-06', limits)).toBe('PERIOD_TOO_SHORT');
      expect(periodBoundsErrorKey('2026-10-01', '2026-10-06', limits)).toBe(PERIOD_TOO_SHORT_KEY);

      expect(validatePeriodBounds('2026-01-01', '2026-06-30', limits)).toBe('PERIOD_TOO_LONG');
      expect(periodBoundsErrorKey('2026-01-01', '2026-06-30', limits)).toBe(PERIOD_TOO_LONG_KEY);
    });
  });

  describe('createLinkedDateRange', () => {
    it('tracks source changes until either from or to is edited, and re-links on reset', () => {
      const source = signal({ from: '2026-09-20', to: '2026-10-19' });
      const linked = createLinkedDateRange(source);

      expect(linked.from()).toBe('2026-09-20');
      expect(linked.to()).toBe('2026-10-19');

      // Unmodified range follows source changes
      source.set({ from: '2026-10-06', to: '2026-10-19' });
      expect(linked.from()).toBe('2026-10-06');

      // Editing ONLY `to` ("Hasta") marks the range as user-modified and preserves both fields
      linked.to.set('2026-10-15');
      source.set({ from: '2026-08-21', to: '2026-10-19' });
      expect(linked.from()).toBe('2026-10-06');
      expect(linked.to()).toBe('2026-10-15');

      // Resetting restores the current source and re-enables automatic tracking
      linked.reset();
      expect(linked.from()).toBe('2026-08-21');
      expect(linked.to()).toBe('2026-10-19');

      source.set({ from: '2026-10-13', to: '2026-10-19' });
      expect(linked.from()).toBe('2026-10-13');
    });
  });

  describe('defaultPeriodStartIsoDate', () => {
    const starts: readonly { scenario: string; now: Date; start: string }[] = [
      { scenario: 'regularDay', now: new Date(2026, 9, 19, 12), start: '2026-09-20' },
      { scenario: 'yearBoundary', now: new Date(2026, 0, 15, 12), start: '2025-12-17' },
      { scenario: 'leapYear', now: new Date(2028, 2, 1, 12), start: '2028-02-01' },
      { scenario: 'afterUsDaylightSaving', now: new Date(2026, 10, 2, 12), start: '2026-10-04' },
    ];

    for (const { scenario, now, start } of starts) {
      it(`defaultPeriodStartIsoDate_${scenario}_returnsTwentyNineDaysBefore`, () => {
        // GIVEN an instant

        // WHEN
        const iso = defaultPeriodStartIsoDate(now);

        // THEN
        expect(iso).toBe(start);
      });
    }

    it('defaultPeriodStartIsoDate_untilToday_coversTheDefaultNumberOfDays', () => {
      // GIVEN
      const now = new Date(2026, 9, 19, 12);

      // WHEN
      const days = periodDays(defaultPeriodStartIsoDate(now), todayIsoDate(now));

      // THEN
      expect(days).toBe(DEFAULT_PERIOD_DAYS);
    });

    it('defaultPeriodStartIsoDate_withoutArguments_usesCurrentDateByDefault', () => {
      // GIVEN
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 2, 20, 12, 0, 0));
      try {
        // WHEN
        const iso = defaultPeriodStartIsoDate();

        // THEN
        expect(iso).toBe('2026-02-19');
      } finally {
        vi.useRealTimers();
      }
    });
  });

  describe('economyWindowBounds', () => {
    it('economyWindowBounds_twoDays_sendsArgentinaMidnightsWithAnExclusiveEnd', () => {
      // GIVEN / WHEN
      const bounds = economyWindowBounds('2026-10-28', '2026-11-04');

      // THEN `to` is the start of the day after the last one, as the backend excludes it
      expect(bounds).toEqual({
        from: '2026-10-28T00:00:00-03:00',
        to: '2026-11-05T00:00:00-03:00',
      });
    });

    it('economyWindowBounds_lastDayOfTheMonth_movesTheEndToTheNextMonth', () => {
      // GIVEN / WHEN
      const bounds = economyWindowBounds('2026-10-01', '2026-10-31');

      // THEN
      expect(bounds.to).toBe('2026-11-01T00:00:00-03:00');
    });

    it('economyWindowBounds_lastDayOfTheYear_movesTheEndToTheNextYear', () => {
      // GIVEN / WHEN / THEN
      expect(economyWindowBounds(undefined, '2026-12-31').to).toBe('2027-01-01T00:00:00-03:00');
    });

    it('economyWindowBounds_zonedInstants_goThroughUnchanged', () => {
      // GIVEN values that already are instants
      const from = '2026-10-28T00:00:00-03:00';
      const to = '2026-11-05T03:00:00Z';

      // WHEN
      const bounds = economyWindowBounds(from, to);

      // THEN
      expect(bounds).toEqual({ from, to });
    });

    it('economyWindowBounds_localDateTime_usesItsDay', () => {
      // GIVEN / WHEN / THEN
      expect(economyWindowBounds('2026-10-28T10:30', '2026-11-04T18:00')).toEqual({
        from: '2026-10-28T00:00:00-03:00',
        to: '2026-11-05T00:00:00-03:00',
      });
    });

    it('economyWindowBounds_missingOrMalformedDays_leaveTheWindowOpen', () => {
      // GIVEN / WHEN / THEN
      expect(economyWindowBounds()).toEqual({});
      expect(economyWindowBounds('', '  ')).toEqual({});
      expect(economyWindowBounds('soon', '2026-13-45')).toEqual({});
    });
  });

  describe('extractIsoDate and isCourseInRange', () => {
    it('extractIsoDate_normalizesTimestampsAndRejectsMalformedStrings', () => {
      expect(extractIsoDate(' 2026-03-02T12:30:00Z ')).toBe('2026-03-02');
      expect(extractIsoDate('not-a-date')).toBe('');
      expect(extractIsoDate(null)).toBe('');
    });

    it('isCourseInRange_evaluatesOverlapsOpenBoundsAndArchivedWithoutEnd', () => {
      const course = { status: 'ACTIVE', startDate: '2026-03-02', endDate: '2026-07-10' };
      expect(isCourseInRange(course, '2026-06-01', '2026-12-31')).toBe(true);
      expect(isCourseInRange(course, '2026-08-01', '')).toBe(false);
      expect(isCourseInRange(course, '', '2026-02-01')).toBe(false);
      expect(isCourseInRange({ startDate: '', endDate: '' }, '2026-01-01', '2026-12-31')).toBe(
        true,
      );
      expect(
        isCourseInRange(
          { status: 'ARCHIVED', startDate: '2025-03-01', endDate: '' },
          '2026-01-01',
          '',
        ),
      ).toBe(false);
    });
  });
});
