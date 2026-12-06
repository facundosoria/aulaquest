import {
  endOfTodayDateTimeValue,
  localDateValue,
  nowDateTimeValue,
  todayDateValue,
} from './date-input-value';

describe('date-input-value', () => {
  it('writes a local day as yyyy-MM-dd', () => {
    expect(localDateValue(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05');
  });

  it('writes today in local time', () => {
    expect(todayDateValue(new Date(2026, 10, 3, 0, 0))).toBe('2026-11-03');
  });

  it('keeps an exact minute as it is', () => {
    expect(nowDateTimeValue(new Date(2026, 10, 3, 9, 7, 0, 0))).toBe('2026-11-03T09:07');
  });

  it('rounds a started minute up to the next one', () => {
    expect(nowDateTimeValue(new Date(2026, 10, 3, 9, 7, 1))).toBe('2026-11-03T09:08');
  });

  it('rounds up to the next multiple of the minute step', () => {
    expect(nowDateTimeValue(new Date(2026, 10, 3, 9, 7, 0), 15)).toBe('2026-11-03T09:15');
    expect(nowDateTimeValue(new Date(2026, 10, 3, 9, 45, 0), 15)).toBe('2026-11-03T09:45');
  });

  it('moves to the next day when rounding passes midnight', () => {
    expect(nowDateTimeValue(new Date(2026, 10, 3, 23, 59, 30))).toBe('2026-11-04T00:00');
  });

  it('ends today on its last minute', () => {
    expect(endOfTodayDateTimeValue(new Date(2026, 10, 3, 8, 0))).toBe('2026-11-03T23:59');
  });
});
