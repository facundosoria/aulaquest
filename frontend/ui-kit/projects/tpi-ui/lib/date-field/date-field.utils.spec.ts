import { describe, expect, it } from 'vitest';
import {
  addDays,
  addMonths,
  clampIso,
  daysInMonth,
  endOfMonth,
  isoOfLocalDate,
  isWithin,
  maskDisplay,
  monthWeeks,
  parseDisplay,
  parseIso,
  pastedToDisplay,
  startOfMonth,
  toDisplay,
  toIso,
  weekdayIndex,
} from './date-field.utils';

describe('date field utils', () => {
  it('knows the length of every month, leap years included', () => {
    expect(daysInMonth(2026, 2)).toBe(28);
    expect(daysInMonth(2028, 2)).toBe(29);
    expect(daysInMonth(1900, 2)).toBe(28);
    expect(daysInMonth(2000, 2)).toBe(29);
    expect(daysInMonth(2026, 4)).toBe(30);
    expect(daysInMonth(2026, 12)).toBe(31);
  });

  it('parses only real ISO days', () => {
    expect(parseIso('2026-10-22')).toEqual({ year: 2026, month: 10, day: 22 });
    expect(parseIso('2026-02-30')).toBeNull();
    expect(parseIso('2026-13-01')).toBeNull();
    expect(parseIso('2026-1-1')).toBeNull();
    expect(parseIso('')).toBeNull();
  });

  it('shows dates as dd/mm/yyyy and reads them back', () => {
    expect(toDisplay('2026-03-05')).toBe('05/03/2026');
    expect(toDisplay('not a date')).toBe('');
    expect(parseDisplay('05/03/2026')).toBe('2026-03-05');
    expect(parseDisplay('29/02/2028')).toBe('2028-02-29');
  });

  it('rejects incomplete, impossible and mm/dd/yyyy-looking dates', () => {
    expect(parseDisplay('05/03/20')).toBeNull();
    expect(parseDisplay('')).toBeNull();
    expect(parseDisplay('29/02/2026')).toBeNull();
    expect(parseDisplay('31/04/2026')).toBeNull();
    expect(parseDisplay('03/25/2026')).toBeNull();
    expect(parseDisplay('5/3/2026')).toBeNull();
    expect(parseDisplay('00/10/2026')).toBeNull();
  });

  it('masks what is typed into dd/mm/yyyy as the digits arrive', () => {
    expect(maskDisplay('')).toBe('');
    expect(maskDisplay('2')).toBe('2');
    expect(maskDisplay('22')).toBe('22');
    expect(maskDisplay('221')).toBe('22/1');
    expect(maskDisplay('2210')).toBe('22/10');
    expect(maskDisplay('22102')).toBe('22/10/2');
    expect(maskDisplay('22102026')).toBe('22/10/2026');
    expect(maskDisplay('22/10/2026')).toBe('22/10/2026');
    expect(maskDisplay('22-10-2026 extra 99')).toBe('22/10/2026');
    expect(maskDisplay('abc')).toBe('');
  });

  it('reads pasted dates in known layouts instead of digit by digit', () => {
    expect(pastedToDisplay('1/2/2026')).toBe('01/02/2026');
    expect(pastedToDisplay('22-10-2026')).toBe('22/10/2026');
    expect(pastedToDisplay('22.10.2026')).toBe('22/10/2026');
    expect(pastedToDisplay(' 22/10/2026 ')).toBe('22/10/2026');
    expect(pastedToDisplay('2026-10-22')).toBe('22/10/2026');
    expect(pastedToDisplay('2026/1/2')).toBe('02/01/2026');
    expect(pastedToDisplay('2026-10-22T10:30:00')).toBe('22/10/2026');
    expect(pastedToDisplay('22/10/2026 18:00')).toBe('22/10/2026');
  });

  it('leaves text that is not a known layout to the digit mask', () => {
    expect(pastedToDisplay('221020')).toBeNull();
    expect(pastedToDisplay('22/10')).toBeNull();
    expect(pastedToDisplay('hola')).toBeNull();
    expect(pastedToDisplay('')).toBeNull();
    expect(pastedToDisplay('22/10/26')).toBeNull();
  });

  it('moves by days across month and year borders', () => {
    expect(addDays('2026-10-31', 1)).toBe('2026-11-01');
    expect(addDays('2026-01-01', -1)).toBe('2025-12-31');
    expect(addDays('2026-03-01', -1)).toBe('2026-02-28');
    expect(addDays('2026-10-22', 7)).toBe('2026-10-29');
    expect(addDays('2026-10-22', -7)).toBe('2026-10-15');
  });

  it('moves by months keeping the day, or the last one of a shorter month', () => {
    expect(addMonths('2026-01-31', 1)).toBe('2026-02-28');
    expect(addMonths('2028-01-31', 1)).toBe('2028-02-29');
    expect(addMonths('2026-12-15', 1)).toBe('2027-01-15');
    expect(addMonths('2026-01-15', -1)).toBe('2025-12-15');
    expect(addMonths('2026-10-22', 12)).toBe('2027-10-22');
    expect(addMonths('2028-02-29', 12)).toBe('2029-02-28');
  });

  it('never leaves years 1 to 9999 when moving, so the grid always has a month to show', () => {
    expect(addMonths('0001-01-15', -1)).toBe('0001-01-15');
    expect(addMonths('0001-03-31', -12)).toBe('0001-01-31');
    expect(addMonths('9999-12-15', 1)).toBe('9999-12-15');
    expect(addMonths('9999-10-31', 12)).toBe('9999-12-31');
    expect(addDays('0001-01-01', -1)).toBe('0001-01-01');
    expect(addDays('0001-01-03', -7)).toBe('0001-01-01');
    expect(addDays('9999-12-31', 1)).toBe('9999-12-31');
    expect(addDays('9999-12-25', 30)).toBe('9999-12-31');
    for (const iso of [addMonths('0001-01-01', -5), addDays('9999-12-31', 400)]) {
      expect(parseIso(iso)).not.toBeNull();
    }
  });

  it('numbers weekdays from Monday', () => {
    expect(weekdayIndex('2026-10-19')).toBe(0); // Monday
    expect(weekdayIndex('2026-10-22')).toBe(3); // Thursday
    expect(weekdayIndex('2026-10-25')).toBe(6); // Sunday
  });

  it('clamps to the range, with either bound open', () => {
    expect(clampIso('2026-01-01', '2026-03-01', '2026-07-31')).toBe('2026-03-01');
    expect(clampIso('2026-09-01', '2026-03-01', '2026-07-31')).toBe('2026-07-31');
    expect(clampIso('2026-05-01', '2026-03-01', '2026-07-31')).toBe('2026-05-01');
    expect(clampIso('2099-05-01', '', '')).toBe('2099-05-01');
    expect(isWithin('2026-03-01', '2026-03-01', '')).toBe(true);
    expect(isWithin('2026-02-28', '2026-03-01', '')).toBe(false);
    expect(isWithin('2026-08-01', '', '2026-07-31')).toBe(false);
  });

  it('finds the borders of a month', () => {
    expect(startOfMonth('2026-10-22')).toBe('2026-10-01');
    expect(endOfMonth('2026-10-22')).toBe('2026-10-31');
    expect(endOfMonth('2028-02-10')).toBe('2028-02-29');
  });

  it('lays a month out as Monday-first weeks padded with nulls', () => {
    const weeks = monthWeeks(2026, 10); // 1 Oct 2026 is a Thursday
    expect(weeks.every(week => week.length === 7)).toBe(true);
    expect(weeks[0]).toEqual([
      null,
      null,
      null,
      '2026-10-01',
      '2026-10-02',
      '2026-10-03',
      '2026-10-04',
    ]);
    expect(weeks.at(-1)).toEqual([
      '2026-10-26',
      '2026-10-27',
      '2026-10-28',
      '2026-10-29',
      '2026-10-30',
      '2026-10-31',
      null,
    ]);
    expect(weeks.flat().filter(Boolean)).toHaveLength(31);
    // February 2027 starts on a Monday and ends on a Sunday: exactly four full weeks.
    expect(monthWeeks(2027, 2)).toHaveLength(4);
  });

  it('formats the local day without a time zone shift', () => {
    expect(isoOfLocalDate(new Date(2026, 9, 22, 23, 59))).toBe('2026-10-22');
    expect(isoOfLocalDate(new Date(2026, 0, 1, 0, 0))).toBe('2026-01-01');
    expect(toIso({ year: 5, month: 3, day: 9 })).toBe('0005-03-09');
  });
});
