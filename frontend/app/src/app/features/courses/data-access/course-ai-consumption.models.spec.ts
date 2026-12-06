import { describe, expect, it } from 'vitest';

import { courseAiDefaultRange, courseAiRangeError } from './course-ai-consumption.models';

describe('course AI input validation', () => {
  it('uses the UTC month even when the browser date is still the previous month', () => {
    expect(courseAiDefaultRange(new Date('2026-10-31T23:30:00-03:00'))).toEqual({
      from: '2026-11-01',
      to: '2026-11-01',
    });
  });

  it.each(['', '2026-02-30', '2026-13-01', '1999-01-01', '2101-01-01', '2026-1-01'])(
    'rejects invalid calendar date %s',
    date => {
      expect(courseAiRangeError(date, '2026-12-31')).toBe('invalidDate');
    },
  );

  it('accepts leap day and 366 inclusive days but rejects 367', () => {
    expect(courseAiRangeError('2024-01-01', '2024-12-31')).toBeNull();
    expect(courseAiRangeError('2024-01-01', '2025-01-01')).toBe('rangeTooLong');
    expect(courseAiRangeError('2024-02-29', '2024-02-29')).toBeNull();
    expect(courseAiRangeError('2026-10-02', '2026-10-01')).toBe('reversedRange');
  });
});
