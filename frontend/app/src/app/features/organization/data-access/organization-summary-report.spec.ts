import {
  ORGANIZATION_SUMMARY_MAX_DAYS,
  coursesInPeriod,
  defaultSummaryPeriod,
  isoDay,
  summaryCourseOf,
  summaryPeriodLimits,
  summaryPeriodProblem,
} from './organization-summary-report';

describe('organization summary report', () => {
  const today = new Date(2026, 10, 7);

  describe('isoDay', () => {
    it('formats a day as YYYY-MM-DD with two digits', () => {
      expect(isoDay(new Date(2026, 0, 5))).toBe('2026-01-05');
    });
  });

  describe('defaultSummaryPeriod', () => {
    it('covers the last thirty days, today included', () => {
      expect(defaultSummaryPeriod(today)).toEqual({ from: '2026-10-09', to: '2026-11-07' });
    });
  });

  describe('summaryPeriodProblem', () => {
    it('accepts a period that ends today', () => {
      expect(summaryPeriodProblem({ from: '2026-10-09', to: '2026-11-07' }, today)).toBeNull();
    });

    it('asks for both dates', () => {
      expect(summaryPeriodProblem({ from: '', to: '2026-11-07' }, today)).toBe('required');
    });

    it('refuses a period that ends before it starts', () => {
      expect(summaryPeriodProblem({ from: '2026-11-07', to: '2026-10-09' }, today)).toBe(
        'inverted',
      );
    });

    it('refuses a period that ends in the future', () => {
      expect(summaryPeriodProblem({ from: '2026-10-09', to: '2026-11-08' }, today)).toBe('future');
    });

    it('accepts exactly the largest period and refuses one day more', () => {
      const from = new Date(2026, 10, 7 - (ORGANIZATION_SUMMARY_MAX_DAYS - 1));
      expect(summaryPeriodProblem({ from: isoDay(from), to: '2026-11-07' }, today)).toBeNull();

      const tooLong = new Date(2026, 10, 7 - ORGANIZATION_SUMMARY_MAX_DAYS);
      expect(summaryPeriodProblem({ from: isoDay(tooLong), to: '2026-11-07' }, today)).toBe(
        'tooLong',
      );
    });
  });

  describe('summaryPeriodLimits', () => {
    it('keeps "Desde" up to "Hasta" and "Hasta" from "Desde", both up to today', () => {
      expect(summaryPeriodLimits({ from: '2026-10-09', to: '2026-11-01' }, today)).toEqual({
        fromMax: '2026-11-01',
        toMin: '2026-10-09',
        toMax: '2026-11-07',
      });
    });

    it('lets "Desde" go to a distant past in one step: the longest period does not tie it', () => {
      // GIVEN the default period, and the ADMIN wants a report of 2025
      const limits = summaryPeriodLimits({ from: '2026-10-09', to: '2026-11-07' }, today);

      // THEN: nothing keeps "Desde" from January 2025; the period it makes is refused as too long,
      // with its message, until "Hasta" follows
      expect(Object.keys(limits)).not.toContain('fromMin');
      expect(summaryPeriodProblem({ from: '2025-01-01', to: '2026-11-07' }, today)).toBe('tooLong');
    });

    it('lets "Hasta" go up to today whatever "Desde" is', () => {
      expect(summaryPeriodLimits({ from: '2025-01-01', to: '2025-02-01' }, today).toMax).toBe(
        '2026-11-07',
      );
    });

    it('never offers a future day to "Desde", even when "Hasta" was typed in the future', () => {
      expect(summaryPeriodLimits({ from: '2026-10-09', to: '2026-12-01' }, today).fromMax).toBe(
        '2026-11-07',
      );
    });

    it('leaves "Hasta" open below while "Desde" is missing', () => {
      expect(summaryPeriodLimits({ from: '', to: '' }, today)).toEqual({
        fromMax: '2026-11-07',
        toMin: undefined,
        toMax: '2026-11-07',
      });
    });

    it('offers a period of one day', () => {
      const limits = summaryPeriodLimits({ from: '2026-11-07', to: '2026-11-07' }, today);
      expect(limits.fromMax).toBe('2026-11-07');
      expect(limits.toMin).toBe('2026-11-07');
    });
  });

  describe('coursesInPeriod', () => {
    const period = { from: '2026-10-09', to: '2026-11-07' };

    it('keeps a course that starts or ends inside the period, both days included', () => {
      const startsOnFirstDay = {
        id: 'a',
        name: 'A',
        startDate: '2026-10-09',
        endDate: '2027-03-01',
      };
      const endsOnLastDay = { id: 'b', name: 'B', startDate: '2026-03-01', endDate: '2026-11-07' };

      expect(coursesInPeriod([startsOnFirstDay, endsOnLastDay], period)).toEqual([
        startsOnFirstDay,
        endsOnLastDay,
      ]);
    });

    it('leaves out a course without dates or with both dates outside the period', () => {
      const undated = { id: 'a', name: 'A' };
      const before = { id: 'b', name: 'B', startDate: '2026-03-01', endDate: '2026-10-08' };
      const spanning = { id: 'c', name: 'C', startDate: '2026-03-01', endDate: '2027-03-01' };

      expect(coursesInPeriod([undated, before, spanning], period)).toEqual([]);
    });
  });

  describe('summaryCourseOf', () => {
    it('keeps the id, the status and the planned dates of the cohort', () => {
      const course = summaryCourseOf({
        id: 'c-1',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-10',
        endDate: '2026-12-15',
      });

      expect(course).toEqual({
        id: 'c-1',
        name: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-10',
        endDate: '2026-12-15',
      });
    });
  });
});
