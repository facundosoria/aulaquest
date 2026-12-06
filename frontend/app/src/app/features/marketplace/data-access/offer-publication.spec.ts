import { spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  formatPublicationExpiry,
  isPublicationExpired,
  parseMarketDateTime,
  publicationState,
  publicationStatusView,
} from './offer-publication';

const NOW = new Date(Date.UTC(2026, 9, 4, 12, 0, 0));

const i18n = spanishI18n();
const format = { dateTime: (): string => '11/10/2026 09:30' };

describe('parseMarketDateTime', () => {
  it('reads a LocalDateTime without offset as UTC (tpi-market runs in UTC)', () => {
    expect(parseMarketDateTime('2026-10-11T18:30:00')).toEqual(
      new Date(Date.UTC(2026, 9, 11, 18, 30, 0)),
    );
  });

  it('keeps the seconds and ignores fractional seconds', () => {
    expect(parseMarketDateTime('2026-10-11T18:30:45.123456')).toEqual(
      new Date(Date.UTC(2026, 9, 11, 18, 30, 45)),
    );
  });

  it('accepts a value without seconds', () => {
    expect(parseMarketDateTime('2026-10-11T18:30')).toEqual(
      new Date(Date.UTC(2026, 9, 11, 18, 30, 0)),
    );
  });

  it('honours an explicit offset', () => {
    expect(parseMarketDateTime('2026-10-11T18:30:00Z')?.getTime()).toBe(
      Date.UTC(2026, 9, 11, 18, 30),
    );
  });

  it('returns undefined for missing or malformed values', () => {
    expect(parseMarketDateTime(undefined)).toBeUndefined();
    expect(parseMarketDateTime(null)).toBeUndefined();
    expect(parseMarketDateTime('')).toBeUndefined();
    expect(parseMarketDateTime('mañana')).toBeUndefined();
  });
});

describe('isPublicationExpired', () => {
  it('is false when the offer has no deadline', () => {
    expect(isPublicationExpired(undefined, NOW)).toBe(false);
  });

  it('is false before the deadline and true from the deadline on', () => {
    expect(isPublicationExpired('2026-10-04T12:01:00', NOW)).toBe(false);
    expect(isPublicationExpired('2026-10-04T12:00:00', NOW)).toBe(true);
    expect(isPublicationExpired('2026-10-01T08:00:00', NOW)).toBe(true);
  });

  it('compares at second precision, like the backend', () => {
    expect(isPublicationExpired('2026-10-04T12:00:30', NOW)).toBe(false);
    expect(isPublicationExpired('2026-10-04T11:59:59', NOW)).toBe(true);
  });
});

describe('publicationState', () => {
  it('follows the active flag while the publication runs', () => {
    expect(publicationState({ active: true }, NOW)).toBe('ACTIVE');
    expect(publicationState({ active: false }, NOW)).toBe('INACTIVE');
    expect(
      publicationState({ active: true, publicationExpiresAt: '2026-12-01T00:00:00' }, NOW),
    ).toBe('ACTIVE');
  });

  it('reports EXPIRED once the deadline passed, whatever the active flag says', () => {
    expect(
      publicationState({ active: true, publicationExpiresAt: '2026-10-01T00:00:00' }, NOW),
    ).toBe('EXPIRED');
    expect(
      publicationState({ active: false, publicationExpiresAt: '2026-10-01T00:00:00' }, NOW),
    ).toBe('EXPIRED');
  });
});

describe('publicationStatusView', () => {
  it('gives a Spanish label and a tone for each state', () => {
    expect(publicationStatusView(i18n, { active: true }, NOW)).toEqual({
      state: 'ACTIVE',
      label: 'Activa',
      tone: 'success',
    });
    expect(publicationStatusView(i18n, { active: false }, NOW).label).toBe('Inactiva');
    expect(
      publicationStatusView(
        i18n,
        { active: true, publicationExpiresAt: '2026-10-01T00:00:00' },
        NOW,
      ).label,
    ).toBe('Vencida');
  });

  it('uses the state already resolved by the container', () => {
    expect(
      publicationStatusView(i18n, { active: true, publicationState: 'EXPIRED' }, NOW).label,
    ).toBe('Vencida');
  });
});

describe('formatPublicationExpiry', () => {
  it('formats the deadline as dd/mm/aaaa and hh:mm in the browser time zone', () => {
    expect(formatPublicationExpiry(format, '2026-10-11T12:30:00')).toBe('11/10/2026 09:30');
  });

  it('is empty when there is no deadline', () => {
    expect(formatPublicationExpiry(format, undefined)).toBe('');
  });
});
