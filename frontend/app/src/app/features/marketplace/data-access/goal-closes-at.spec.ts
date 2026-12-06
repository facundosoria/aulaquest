import { toLocalDateTimeInput, toMarketDateTime } from './goal-closes-at';
import { parseMarketDateTime } from './offer-publication';

const MARKET_FORMAT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/;

/** True when the runner is in Argentina (UTC-3 all year), as on the team's machines. */
const inArgentina =
  new Date(2026, 0, 15).getTimezoneOffset() === 180 &&
  new Date(2026, 6, 15).getTimezoneOffset() === 180;

describe('toMarketDateTime', () => {
  it('sends the local time picked in the input as the same instant in UTC', () => {
    const sent = toMarketDateTime('2026-10-25T20:00');

    expect(sent).toMatch(MARKET_FORMAT);
    expect(parseMarketDateTime(sent)?.getTime()).toBe(new Date(2026, 9, 25, 20, 0).getTime());
  });

  it('keeps the seconds when the input has them', () => {
    const sent = toMarketDateTime('2026-10-25T20:00:30');

    expect(parseMarketDateTime(sent)?.getTime()).toBe(new Date(2026, 9, 25, 20, 0, 30).getTime());
  });

  it('returns undefined for an empty or malformed value', () => {
    expect(toMarketDateTime('')).toBeUndefined();
    expect(toMarketDateTime('25/10/2026 20:00')).toBeUndefined();
    expect(toMarketDateTime('2026-13-25T20:00')).toBeUndefined();
    expect(toMarketDateTime('2026-02-30T20:00')).toBeUndefined();
    expect(toMarketDateTime('2026-10-25T20:61')).toBeUndefined();
  });
});

describe('toLocalDateTimeInput', () => {
  it('shows a tpi-market value (UTC, no offset) in local time', () => {
    const shown = toLocalDateTimeInput('2026-10-25T23:00:00');

    expect(shown).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
    expect(new Date(shown).getTime()).toBe(Date.UTC(2026, 9, 25, 23, 0));
  });

  it('honours an explicit offset', () => {
    expect(toLocalDateTimeInput('2026-10-25T23:00:00Z')).toBe(
      toLocalDateTimeInput('2026-10-25T23:00:00'),
    );
    expect(toLocalDateTimeInput('2026-10-25T20:00:00-03:00')).toBe(
      toLocalDateTimeInput('2026-10-25T23:00:00'),
    );
  });

  it('drops seconds and fractions, which the input does not show', () => {
    expect(toLocalDateTimeInput('2026-10-25T23:00:30.123456')).toBe(
      toLocalDateTimeInput('2026-10-25T23:00:00'),
    );
  });

  it('returns an empty value when there is nothing readable', () => {
    expect(toLocalDateTimeInput(undefined)).toBe('');
    expect(toLocalDateTimeInput(null)).toBe('');
    expect(toLocalDateTimeInput('')).toBe('');
    expect(toLocalDateTimeInput('not a date')).toBe('');
  });

  it('round-trips with toMarketDateTime', () => {
    expect(toMarketDateTime(toLocalDateTimeInput('2026-10-26T00:30:00'))).toBe(
      '2026-10-26T00:30:00',
    );
  });
});

// Exact values only make sense in Argentina; a UTC runner (CI) skips them.
if (inArgentina) {
  describe('in Argentina (UTC-3)', () => {
    it('sends 20:00 as 23:00 UTC', () => {
      expect(toMarketDateTime('2026-10-25T20:00')).toBe('2026-10-25T23:00:00');
    });

    it('crosses midnight when the UTC time falls on the next day', () => {
      expect(toMarketDateTime('2026-10-25T21:30')).toBe('2026-10-26T00:30:00');
    });

    it('shows 23:00 UTC as 20:00', () => {
      expect(toLocalDateTimeInput('2026-10-25T23:00:00')).toBe('2026-10-25T20:00');
    });
  });
}
