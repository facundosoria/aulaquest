import { describe, expect, it } from 'vitest';

import { formatInstantDay, formatIsoDay } from './day-format';

describe('formatIsoDay', () => {
  it('writes the day in the order of the locale', () => {
    expect(formatIsoDay('2026-10-24', 'es-AR')).toBe('24/10/2026');
    expect(formatIsoDay('2026-10-24', 'en')).toBe('10/24/2026');
  });

  it('reads the day of a datetime without shifting it', () => {
    expect(formatIsoDay('2027-03-01T00:00:00', 'es-AR')).toBe('01/03/2027');
    expect(formatIsoDay('2027-07-31T23:59:59', 'en')).toBe('07/31/2027');
  });

  it('returns null when the text is not a day', () => {
    expect(formatIsoDay('', 'en')).toBeNull();
    expect(formatIsoDay(null, 'en')).toBeNull();
    expect(formatIsoDay('24/10/2026', 'en')).toBeNull();
  });
});

describe('formatInstantDay', () => {
  it('formats an instant in the order of the locale', () => {
    const noon = new Date(2026, 9, 24, 12, 0, 0);
    expect(formatInstantDay(noon, 'es-AR')).toBe('24/10/2026');
    expect(formatInstantDay(noon, 'en')).toBe('10/24/2026');
  });

  it('returns null for an invalid date', () => {
    expect(formatInstantDay('nope', 'en')).toBeNull();
  });
});
