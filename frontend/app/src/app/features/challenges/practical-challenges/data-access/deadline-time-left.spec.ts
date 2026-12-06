import { describe, expect, it } from 'vitest';

import { FakeI18nPort, spanishSubset } from '../../../../core/i18n/i18n-testing';

import { formatTimeLeft, timeLeftUntil } from './deadline-time-left';

const NOW = Date.parse('2026-10-13T12:00:00Z');
const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

const at = (offsetMs: number): string => new Date(NOW + offsetMs).toISOString();
const i18n = new FakeI18nPort(spanishSubset('attemptLaunch'));
const say = (offsetMs: number): string => {
  const left = timeLeftUntil(at(offsetMs), NOW);
  expect(left).not.toBeNull();
  return formatTimeLeft(i18n, left ?? { past: true, days: 0, hours: 0, minutes: 0 });
};

describe('timeLeftUntil', () => {
  it('returns null without a deadline or with one that is not a date', () => {
    expect(timeLeftUntil(null, NOW)).toBeNull();
    expect(timeLeftUntil(undefined, NOW)).toBeNull();
    expect(timeLeftUntil('', NOW)).toBeNull();
    expect(timeLeftUntil('not a date', NOW)).toBeNull();
  });

  it('splits the time left into whole days, hours and minutes', () => {
    expect(timeLeftUntil(at(17 * DAY + 4 * HOUR + 39 * MINUTE + 59_000), NOW)).toEqual({
      past: false,
      days: 17,
      hours: 4,
      minutes: 39,
    });
  });

  it('drops the seconds, so under a minute is all zeros but not past', () => {
    expect(timeLeftUntil(at(59_000), NOW)).toEqual({
      past: false,
      days: 0,
      hours: 0,
      minutes: 0,
    });
  });

  it('is past at the deadline and after it', () => {
    expect(timeLeftUntil(at(0), NOW)?.past).toBe(true);
    expect(timeLeftUntil(at(-3 * DAY), NOW)?.past).toBe(true);
  });
});

describe('formatTimeLeft', () => {
  it('writes days and hours for more than a day', () => {
    expect(say(17 * DAY + 4 * HOUR + 10 * MINUTE)).toBe('faltan 17 días 4 h');
  });

  it('uses the singular for one day and leaves out zero hours', () => {
    expect(say(DAY + 5 * MINUTE)).toBe('faltan 1 día');
    expect(say(2 * DAY + HOUR)).toBe('faltan 2 días 1 h');
  });

  it('writes hours and minutes under a day, leaving out zero minutes', () => {
    expect(say(3 * HOUR + 20 * MINUTE)).toBe('faltan 3 h 20 min');
    expect(say(3 * HOUR + 30_000)).toBe('faltan 3 h');
  });

  it('writes only minutes under an hour', () => {
    expect(say(12 * MINUTE + 30_000)).toBe('faltan 12 min');
    expect(say(MINUTE)).toBe('faltan 1 min');
  });

  it('says so under a minute', () => {
    expect(say(59_000)).toBe('falta menos de 1 min');
  });

  it('says the deadline passed', () => {
    expect(say(-1)).toBe('el plazo venció');
    expect(say(0)).toBe('el plazo venció');
  });
});
