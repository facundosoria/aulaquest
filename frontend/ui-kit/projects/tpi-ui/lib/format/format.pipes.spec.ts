import { describe, expect, it } from 'vitest';
import {
  GenericCurrencyPipe,
  GenericDatePipe,
  GenericFileSizePipe,
  GenericNumberPipe,
  GenericRelativeTimePipe,
} from './format.pipes';

/** Normalises the space separators (non-breaking, narrow) that ICU versions disagree on. */
const plain = (text: string) => text.replace(/\p{Zs}/gu, ' ');

describe('GenericDatePipe', () => {
  const pipe = new GenericDatePipe();
  const date = new Date('2024-03-05T15:07:00Z');

  it('renders empty or invalid values as an empty string', () => {
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
    expect(pipe.transform('')).toBe('');
    expect(pipe.transform('not a date')).toBe('');
    expect(pipe.transform(new Date(NaN))).toBe('');
  });

  it('parses date-only strings as local dates', () => {
    expect(pipe.transform('2024-01-15', { day: 'numeric', month: 'numeric' }, 'en-US')).toBe(
      '1/15',
    );
    expect(pipe.transform('2024-02-31')).toBe('');
  });

  it('formats presets for the Spanish default locale in a fixed time zone', () => {
    expect(pipe.transform(date, 'short', undefined, 'UTC')).toBe('05/03/2024');
    expect(plain(pipe.transform(date, 'time', undefined, 'UTC'))).toMatch(/^15:07$/);
    expect(plain(pipe.transform(date, 'long', 'es-AR', 'UTC'))).toBe('5 de marzo de 2024');
  });

  it('honours locale and time zone', () => {
    expect(pipe.transform(date, 'short', 'en-US', 'UTC')).toBe('03/05/2024');
    expect(pipe.transform(date, 'short', 'es-AR', 'Pacific/Auckland')).toBe('06/03/2024');
    expect(pipe.transform(date, 'short', 'es-AR', 'America/Argentina/Buenos_Aires')).toBe(
      '05/03/2024',
    );
  });

  it('accepts timestamps, ISO strings and custom Intl options', () => {
    expect(pipe.transform(date.getTime(), 'short', 'en-US', 'UTC')).toBe('03/05/2024');
    expect(pipe.transform('2024-03-05T15:07:00Z', 'short', 'en-US', 'UTC')).toBe('03/05/2024');
    expect(pipe.transform(date, { year: 'numeric' }, 'en-US', 'UTC')).toBe('2024');
  });

  it('falls back to the default locale when the locale is invalid', () => {
    expect(pipe.transform(date, 'short', 'not_a_locale!', 'UTC')).toBe('05/03/2024');
  });

  it('falls back to the medium preset for unknown presets', () => {
    expect(pipe.transform(date, 'bogus' as never, 'en-US', 'UTC')).toBe(
      pipe.transform(date, 'medium', 'en-US', 'UTC'),
    );
  });
});

describe('GenericNumberPipe', () => {
  const pipe = new GenericNumberPipe();

  it('renders empty or non-finite values as an empty string', () => {
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
    expect(pipe.transform('')).toBe('');
    expect(pipe.transform('  ')).toBe('');
    expect(pipe.transform('abc')).toBe('');
    expect(pipe.transform(NaN)).toBe('');
    expect(pipe.transform(Infinity)).toBe('');
  });

  it('uses the Spanish separators by default and respects the locale', () => {
    expect(pipe.transform(1234567.891, { maxFractionDigits: 2 })).toBe('1.234.567,89');
    expect(pipe.transform(1234567.891, { maxFractionDigits: 2 }, 'en-US')).toBe('1,234,567.89');
  });

  it('rounds and pads fraction digits', () => {
    expect(pipe.transform(1.005, { maxFractionDigits: 1 }, 'en-US')).toBe('1');
    expect(pipe.transform(2.5, { minFractionDigits: 2 }, 'en-US')).toBe('2.50');
    expect(pipe.transform(0, {}, 'en-US')).toBe('0');
    expect(pipe.transform(-1234.5, {}, 'en-US')).toBe('-1,234.5');
  });

  it('parses numeric strings', () => {
    expect(pipe.transform('42.5', {}, 'en-US')).toBe('42.5');
  });

  it('supports percent and compact styles', () => {
    expect(plain(pipe.transform(0.256, { style: 'percent' }, 'en-US'))).toBe('26%');
    expect(pipe.transform(1500, { compact: true }, 'en-US')).toBe('1.5K');
  });

  it('falls back to the default locale when the locale is invalid', () => {
    expect(pipe.transform(1234.5, {}, 'not_a_locale!')).toBe('1.234,5');
  });
});

describe('GenericCurrencyPipe', () => {
  const pipe = new GenericCurrencyPipe();

  it('renders empty or invalid values as an empty string', () => {
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
    expect(pipe.transform('x')).toBe('');
    expect(pipe.transform(NaN)).toBe('');
  });

  it('defaults to ARS in es-AR', () => {
    expect(plain(pipe.transform(1234.5))).toBe('$ 1.234,50');
  });

  it('formats other currencies and locales', () => {
    expect(pipe.transform(1234.5, 'USD', 'en-US')).toBe('$1,234.50');
    expect(plain(pipe.transform(1234.5, 'EUR', 'de-DE'))).toBe('1.234,50 €');
  });

  it('supports display and fraction digit options', () => {
    expect(pipe.transform(1234.5, 'USD', 'en-US', { fractionDigits: 0 })).toBe('$1,235');
    expect(plain(pipe.transform(10, 'USD', 'en-US', { display: 'code' }))).toBe('USD 10.00');
    expect(pipe.transform(1234, 'JPY', 'en-US')).toBe('¥1,234');
  });

  it('formats negatives and zero', () => {
    expect(pipe.transform(-5, 'USD', 'en-US')).toBe('-$5.00');
    expect(pipe.transform(0, 'USD', 'en-US')).toBe('$0.00');
  });
});

describe('GenericFileSizePipe', () => {
  const pipe = new GenericFileSizePipe();

  it('renders empty, negative or invalid values as an empty string', () => {
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
    expect(pipe.transform(-1)).toBe('');
    expect(pipe.transform(NaN)).toBe('');
    expect(pipe.transform('abc')).toBe('');
  });

  it('renders bytes without fraction digits', () => {
    expect(pipe.transform(0)).toBe('0 B');
    expect(pipe.transform(1023, {}, 'en-US')).toBe('1,023 B');
    expect(pipe.transform(999.6, {}, 'en-US')).toBe('1,000 B');
  });

  it('scales by 1024 by default', () => {
    expect(pipe.transform(1024, {}, 'en-US')).toBe('1 KB');
    expect(pipe.transform(1536, {}, 'en-US')).toBe('1.5 KB');
    expect(pipe.transform(5 * 1024 ** 2, {}, 'en-US')).toBe('5 MB');
    expect(pipe.transform(1024 ** 3, {}, 'en-US')).toBe('1 GB');
    expect(pipe.transform(1024 ** 4, {}, 'en-US')).toBe('1 TB');
  });

  it('caps at the largest unit', () => {
    expect(pipe.transform(1024 ** 6, {}, 'en-US')).toBe('1,024 PB');
  });

  it('supports base 1000', () => {
    expect(pipe.transform(1500, { base: 1000 }, 'en-US')).toBe('1.5 KB');
    expect(pipe.transform(1_000_000, { base: 1000 }, 'en-US')).toBe('1 MB');
  });

  it('honours fraction digits and locale', () => {
    expect(pipe.transform(1234, { fractionDigits: 2 }, 'en-US')).toBe('1.21 KB');
    expect(pipe.transform(1234, { fractionDigits: 0 }, 'en-US')).toBe('1 KB');
    expect(pipe.transform(1536)).toBe('1,5 KB');
  });

  it('promotes values that round up to the next unit', () => {
    expect(pipe.transform(1024 * 1024 - 1, {}, 'en-US')).toBe('1 MB');
    expect(pipe.transform(1024 * 1023.96, { fractionDigits: 1 }, 'en-US')).toBe('1 MB');
  });
});

describe('GenericRelativeTimePipe', () => {
  it('treats date-only strings as local midnight', () => {
    const now = new Date(2024, 0, 15, 12, 0, 0);
    expect(new GenericRelativeTimePipe().transform('2024-01-16', now, 'en-US')).toBe('in 12 hours');
  });

  const pipe = new GenericRelativeTimePipe();
  const now = new Date('2024-06-15T12:00:00Z');
  const at = (ms: number) => new Date(now.getTime() + ms);
  const S = 1000;
  const M = 60 * S;
  const H = 60 * M;
  const D = 24 * H;

  it('renders empty or invalid values as an empty string', () => {
    expect(pipe.transform(null, now)).toBe('');
    expect(pipe.transform(undefined, now)).toBe('');
    expect(pipe.transform('nope', now)).toBe('');
    expect(pipe.transform(now, 'nope')).toBe('');
  });

  it('describes the present', () => {
    expect(pipe.transform(now, now, 'en-US')).toBe('now');
    expect(pipe.transform(at(-500), now, 'en-US')).toBe('now');
  });

  it('describes the past', () => {
    expect(pipe.transform(at(-30 * S), now, 'en-US')).toBe('30 seconds ago');
    expect(pipe.transform(at(-5 * M), now, 'en-US')).toBe('5 minutes ago');
    expect(pipe.transform(at(-3 * H), now, 'en-US')).toBe('3 hours ago');
    expect(pipe.transform(at(-2 * D), now, 'en-US')).toBe('2 days ago');
    expect(pipe.transform(at(-14 * D), now, 'en-US')).toBe('2 weeks ago');
    expect(pipe.transform(at(-90 * D), now, 'en-US')).toBe('3 months ago');
    expect(pipe.transform(at(-800 * D), now, 'en-US')).toBe('2 years ago');
  });

  it('describes the future', () => {
    expect(pipe.transform(at(5 * M), now, 'en-US')).toBe('in 5 minutes');
    expect(pipe.transform(at(D), now, 'en-US')).toBe('tomorrow');
    expect(pipe.transform(at(-D), now, 'en-US')).toBe('yesterday');
    expect(pipe.transform(at(400 * D), now, 'en-US')).toBe('next year');
  });

  it('truncates instead of rounding up at unit edges', () => {
    expect(pipe.transform(at(-(59 * M + 59 * S)), now, 'en-US')).toBe('59 minutes ago');
    expect(pipe.transform(at(-(H + 59 * M)), now, 'en-US')).toBe('1 hour ago');
  });

  it('uses the Spanish default locale', () => {
    expect(pipe.transform(at(-3 * H), now)).toBe('hace 3 horas');
    expect(pipe.transform(at(D), now)).toBe('mañana');
  });

  it('accepts timestamps and ISO strings', () => {
    expect(pipe.transform(now.getTime() - 5 * M, now.getTime(), 'en-US')).toBe('5 minutes ago');
    expect(pipe.transform('2024-06-15T11:55:00Z', '2024-06-15T12:00:00Z', 'en-US')).toBe(
      '5 minutes ago',
    );
  });

  it('defaults now to the current time', () => {
    expect(pipe.transform(new Date(), undefined, 'en-US')).toBe('now');
  });
});
