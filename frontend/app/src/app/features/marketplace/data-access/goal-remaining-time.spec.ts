import { describe, expect, it } from 'vitest';

import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { goalRemainingTimeText, remainingTimeText } from './goal-remaining-time';

const HOUR = 3600;
const DAY = 24 * HOUR;

/** The Spanish text the helper resolves to, or `null` when there is nothing to show. */
function spanish(remainingSeconds: number): string | null {
  const text = remainingTimeText(remainingSeconds);
  return text ? spanishI18n().t(text.key, text.params) : null;
}

describe('remainingTimeText', () => {
  it('returns null when there is no time left', () => {
    expect(remainingTimeText(0)).toBeNull();
    expect(remainingTimeText(-5)).toBeNull();
  });

  it('counts whole days from two days on', () => {
    expect(spanish(3 * DAY + 100)).toBe('quedan 3 días');
    expect(spanish(2 * DAY)).toBe('quedan 2 días');
  });

  it('says one day between 24 and 48 hours instead of counting hours', () => {
    expect(spanish(DAY)).toBe('queda 1 día');
    expect(spanish(DAY + 2 * HOUR)).toBe('queda 1 día');
    expect(spanish(2 * DAY - 1)).toBe('queda 1 día');
  });

  it('counts whole hours under a day', () => {
    expect(spanish(5 * HOUR + 59)).toBe('quedan 5 horas');
    expect(spanish(2 * HOUR)).toBe('quedan 2 horas');
  });

  it('uses the singular for exactly one hour left', () => {
    expect(spanish(HOUR)).toBe('queda 1 hora');
    expect(spanish(2 * HOUR - 1)).toBe('queda 1 hora');
  });

  it('says less than an hour below one hour', () => {
    expect(spanish(HOUR - 1)).toBe('queda menos de 1 hora');
    expect(spanish(1)).toBe('queda menos de 1 hora');
  });

  it('has the same wording in English', () => {
    const en = englishI18n();
    const english = (seconds: number): string => {
      const text = remainingTimeText(seconds);
      return text ? en.t(text.key, text.params) : '';
    };

    expect(english(3 * DAY)).toBe('3 days left');
    expect(english(DAY)).toBe('1 day left');
    expect(english(5 * HOUR)).toBe('5 hours left');
    expect(english(HOUR)).toBe('1 hour left');
    expect(english(60)).toBe('less than 1 hour left');
  });
});

describe('goalRemainingTimeText', () => {
  const closesAt = '2026-12-01T12:00:00';
  const closing = new Date(Date.UTC(2026, 11, 1, 12, 0, 0));
  const before = (seconds: number): Date => new Date(closing.getTime() - seconds * 1000);

  it('measures an OPEN goal against the given clock', () => {
    const text = goalRemainingTimeText({ status: 'OPEN', closesAt }, before(3 * DAY));

    expect(text && spanishI18n().t(text.key, text.params)).toBe('quedan 3 días');
  });

  it('shows nothing once the deadline has passed', () => {
    expect(goalRemainingTimeText({ status: 'OPEN', closesAt }, before(0))).toBeNull();
    expect(goalRemainingTimeText({ status: 'OPEN', closesAt }, before(-60))).toBeNull();
  });

  it.each(['DRAFT', 'SETTLING', 'FUNDED', 'FAILED', 'CANCELLED', 'FORFEITING'] as const)(
    'shows nothing for a %s goal',
    status => {
      expect(goalRemainingTimeText({ status, closesAt }, before(3 * DAY))).toBeNull();
    },
  );

  it('shows nothing when the closing date cannot be read', () => {
    expect(goalRemainingTimeText({ status: 'OPEN', closesAt: 'not-a-date' })).toBeNull();
  });
});
