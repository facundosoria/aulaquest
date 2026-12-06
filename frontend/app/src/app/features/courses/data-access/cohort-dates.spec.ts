import { addDaysIso, addMonthsIso, formatDisplayDate, parseDisplayDate } from './cohort-dates';

describe('cohort-dates', () => {
  describe('formatDisplayDate', () => {
    it('formats an ISO date as dd/mm/yyyy', () => {
      expect(formatDisplayDate('2027-03-05')).toBe('05/03/2027');
    });

    it('returns an empty string for empty or invalid input', () => {
      expect(formatDisplayDate('')).toBe('');
      expect(formatDisplayDate('05/03/2027')).toBe('');
    });
  });

  describe('parseDisplayDate', () => {
    it('parses dd/mm/yyyy and short or dashed variants', () => {
      expect(parseDisplayDate('05/03/2027')).toBe('2027-03-05');
      expect(parseDisplayDate('5/3/2027')).toBe('2027-03-05');
      expect(parseDisplayDate(' 05-03-2027 ')).toBe('2027-03-05');
    });

    it('returns an empty string for an empty text', () => {
      expect(parseDisplayDate('   ')).toBe('');
    });

    it('returns null for incomplete or impossible dates', () => {
      expect(parseDisplayDate('05/03/27')).toBeNull();
      expect(parseDisplayDate('31/02/2027')).toBeNull();
      expect(parseDisplayDate('01/13/2027')).toBeNull();
      expect(parseDisplayDate('2027-03-05')).toBeNull();
    });
  });

  describe('addMonthsIso', () => {
    it('adds months within the same year and across years', () => {
      expect(addMonthsIso('2027-03-15', 6)).toBe('2027-09-15');
      expect(addMonthsIso('2027-08-01', 6)).toBe('2028-02-01');
    });

    it('clamps the day to the last day of the target month', () => {
      expect(addMonthsIso('2027-08-31', 6)).toBe('2028-02-29');
      expect(addMonthsIso('2026-08-31', 6)).toBe('2027-02-28');
    });

    it('returns an empty string for an invalid date', () => {
      expect(addMonthsIso('', 6)).toBe('');
    });
  });

  describe('addDaysIso', () => {
    it('adds days within the same month and across months/years', () => {
      expect(addDaysIso('2026-10-31', 1)).toBe('2026-11-01');
      expect(addDaysIso('2026-12-31', 1)).toBe('2027-01-01');
      expect(addDaysIso('2026-03-10', 5)).toBe('2026-03-15');
    });

    it('returns an empty string for an invalid date', () => {
      expect(addDaysIso('', 1)).toBe('');
    });
  });
});
