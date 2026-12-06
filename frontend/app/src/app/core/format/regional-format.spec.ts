import '@angular/compiler';
import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { beforeAll, describe, expect, it, vi } from 'vitest';

import {
  FALLBACK_DATE_PATTERN,
  FALLBACK_TIME_PATTERN,
  datePartOf,
  dayKeyOf,
  formatAmount,
  formatCompactAmount,
  formatInstant,
  formatPlatformNumber,
  numberSeparators,
  offsetAt,
  previousDayKey,
  supportedLocale,
  timePartOf,
  withSeconds,
} from './regional-format';

const CORDOBA = 'America/Argentina/Cordoba';
/** 20/10/2026 17:30 UTC, 14:30 in Córdoba (UTC-3, no daylight saving). */
const INSTANT = '2026-10-20T17:30:00Z';

describe('regional-format', () => {
  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  describe('supportedLocale', () => {
    it('keeps a locale the front has data for', () => {
      expect(supportedLocale('en-US')).toBe('en-US');
      expect(supportedLocale('es-AR')).toBe('es-AR');
    });

    it('normalizes language codes to supported number locales', () => {
      expect(supportedLocale('es')).toBe('es-AR');
      expect(supportedLocale('en')).toBe('en-US');
    });

    it('falls back to es-AR for a locale without registered data, so nothing throws NG0701', () => {
      expect(supportedLocale('pt-BR')).toBe('es-AR');
      expect(supportedLocale('')).toBe('es-AR');
      expect(supportedLocale(null)).toBe('es-AR');
    });
  });

  describe('numberSeparators', () => {
    it('returns thousands, decimal separators and csv delimiter for es-AR', () => {
      expect(numberSeparators('es-AR')).toEqual({
        thousand: '.',
        decimal: ',',
        csvDelimiter: ';',
      });
      expect(numberSeparators('es')).toEqual({
        thousand: '.',
        decimal: ',',
        csvDelimiter: ';',
      });
    });

    it('returns thousands, decimal separators and csv delimiter for en-US', () => {
      expect(numberSeparators('en-US')).toEqual({
        thousand: ',',
        decimal: '.',
        csvDelimiter: ',',
      });
      expect(numberSeparators('en')).toEqual({
        thousand: ',',
        decimal: '.',
        csvDelimiter: ',',
      });
    });

    it('defaults to es-AR when locale is null or empty', () => {
      expect(numberSeparators(null)).toEqual({
        thousand: '.',
        decimal: ',',
        csvDelimiter: ';',
      });
    });
  });

  describe('formatPlatformNumber', () => {
    it('formats with default locale when none is given', () => {
      expect(formatPlatformNumber(1234.5)).toBe('1.234,5');
    });

    it('formats with the given locale and digits info', () => {
      expect(formatPlatformNumber(1234.5, '1.2-2', 'en-US')).toBe('1,234.50');
    });
  });

  describe('datePartOf', () => {
    it('cuts the time part and its separators', () => {
      expect(datePartOf('dd/MM/yyyy HH:mm')).toBe('dd/MM/yyyy');
      expect(datePartOf('yyyy-MM-dd HH:mm:ss')).toBe('yyyy-MM-dd');
      expect(datePartOf('dd.MM.yyyy, hh:mm a')).toBe('dd.MM.yyyy');
    });

    it('keeps a pattern that is only a date', () => {
      expect(datePartOf('dd/MM/yyyy')).toBe('dd/MM/yyyy');
    });

    it('answers dd/MM/yyyy when no day, month and year are left', () => {
      expect(datePartOf('HH:mm')).toBe(FALLBACK_DATE_PATTERN);
      expect(datePartOf('')).toBe(FALLBACK_DATE_PATTERN);
    });

    it('finds the date when the time comes first', () => {
      expect(datePartOf('HH:mm dd/MM/yyyy')).toBe('dd/MM/yyyy');
      expect(datePartOf('hh:mm a, dd.MM.yyyy')).toBe('dd.MM.yyyy');
      expect(datePartOf('HH:mm:ss - yyyy-MM-dd')).toBe('yyyy-MM-dd');
    });
  });

  describe('withSeconds', () => {
    it('adds the seconds after the minutes of a 24-hour and a 12-hour time', () => {
      expect(withSeconds('HH:mm')).toBe('HH:mm:ss');
      expect(withSeconds('hh:mm a')).toBe('hh:mm:ss a');
    });

    it('keeps a time that already has seconds', () => {
      expect(withSeconds('HH:mm:ss')).toBe('HH:mm:ss');
    });
  });

  describe('timePartOf', () => {
    it('takes the time part of the pattern', () => {
      expect(timePartOf('dd/MM/yyyy HH:mm')).toBe('HH:mm');
      expect(timePartOf('dd/MM/yyyy hh:mm a')).toBe('hh:mm a');
    });

    it('takes only the time when the date comes after it', () => {
      expect(timePartOf('HH:mm dd/MM/yyyy')).toBe('HH:mm');
      expect(timePartOf('hh:mm a, dd.MM.yyyy')).toBe('hh:mm a');
      expect(timePartOf('HH:mm:ss - yyyy-MM-dd')).toBe('HH:mm:ss');
    });

    it('answers HH:mm for a pattern without hour and minute', () => {
      expect(timePartOf('dd/MM/yyyy')).toBe(FALLBACK_TIME_PATTERN);
    });
  });

  describe('dayKeyOf', () => {
    it('reads the calendar day in the given zone, not in the browser one', () => {
      // 00:30 UTC is still the 19th in Buenos Aires and already the 20th in Madrid.
      expect(dayKeyOf('2026-10-20T00:30:00Z', 'America/Argentina/Buenos_Aires')).toBe('2026-10-19');
      expect(dayKeyOf('2026-10-20T00:30:00Z', 'Europe/Madrid')).toBe('2026-10-20');
      expect(dayKeyOf('2026-10-20T12:00:00Z', 'America/Argentina/Buenos_Aires')).toBe('2026-10-20');
    });

    it('accepts epoch milliseconds and dates', () => {
      const instant = new Date('2026-10-20T12:00:00Z');
      expect(dayKeyOf(instant, 'UTC')).toBe('2026-10-20');
      expect(dayKeyOf(instant.getTime(), 'UTC')).toBe('2026-10-20');
    });

    it('keeps a calendar day as it is and answers an empty text for nothing readable', () => {
      expect(dayKeyOf('2026-10-20', 'America/Argentina/Buenos_Aires')).toBe('2026-10-20');
      expect(dayKeyOf(null, 'UTC')).toBe('');
      expect(dayKeyOf('not a date', 'UTC')).toBe('');
    });

    it('does not throw for an unknown zone', () => {
      expect(dayKeyOf('2026-10-20T12:00:00Z', 'Nowhere/Zone')).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    });
  });

  describe('previousDayKey', () => {
    it('steps over month, year and leap-day boundaries', () => {
      expect(previousDayKey('2026-10-20')).toBe('2026-10-19');
      expect(previousDayKey('2026-03-01')).toBe('2026-02-28');
      expect(previousDayKey('2024-03-01')).toBe('2024-02-29');
      expect(previousDayKey('2026-01-01')).toBe('2025-12-31');
    });

    it('answers an empty text for something that is not a day key', () => {
      expect(previousDayKey('20/10/2026')).toBe('');
    });
  });

  describe('offsetAt', () => {
    it('gives the offset of an IANA zone in the form Angular reads', () => {
      expect(offsetAt(new Date(INSTANT), CORDOBA)).toBe('-0300');
      expect(offsetAt(new Date(INSTANT), 'UTC')).toBe('+0000');
    });

    it('follows daylight saving, because the offset is taken at the instant', () => {
      expect(offsetAt(new Date('2026-01-15T12:00:00Z'), 'Europe/Madrid')).toBe('+0100');
      expect(offsetAt(new Date('2026-07-15T12:00:00Z'), 'Europe/Madrid')).toBe('+0200');
    });

    it('answers undefined for an unknown zone, so the browser zone is used', () => {
      expect(offsetAt(new Date(INSTANT), 'Nowhere/Zone')).toBeUndefined();
    });
  });

  describe('formatInstant', () => {
    it('formats with the pattern, the locale and the zone, whatever the browser zone is', () => {
      expect(formatInstant(INSTANT, 'dd/MM/yyyy HH:mm', 'es-AR', CORDOBA)).toBe('20/10/2026 14:30');
      expect(formatInstant(INSTANT, 'dd/MM/yyyy HH:mm', 'es-AR', 'UTC')).toBe('20/10/2026 17:30');
      expect(formatInstant(INSTANT, 'yyyy-MM-dd HH:mm', 'en-US', CORDOBA)).toBe('2026-10-20 14:30');
    });

    it('writes 12 hours with the AM/PM marker when the pattern asks for it', () => {
      // es-AR writes the marker as "p. m." with a narrow no-break space (U+202F)
      expect(formatInstant(INSTANT, 'dd/MM/yyyy hh:mm a', 'es-AR', CORDOBA)).toBe(
        '20/10/2026 02:30 p. m.',
      );
      expect(formatInstant(INSTANT, 'dd/MM/yyyy hh:mm a', 'en-US', CORDOBA)).toBe(
        '20/10/2026 02:30 PM',
      );
      expect(formatInstant('2026-10-20T03:05:00Z', 'hh:mm a', 'en-US', 'UTC')).toBe('03:05 AM');
    });

    it('accepts epoch milliseconds and Date objects', () => {
      const instant = new Date(INSTANT);
      expect(formatInstant(instant.getTime(), 'dd/MM/yyyy HH:mm', 'es-AR', CORDOBA)).toBe(
        '20/10/2026 14:30',
      );
      expect(formatInstant(instant, 'dd/MM/yyyy HH:mm', 'es-AR', CORDOBA)).toBe('20/10/2026 14:30');
    });

    it('keeps a calendar day on its day instead of moving it to the zone', () => {
      expect(formatInstant('2026-10-20', 'dd/MM/yyyy', 'es-AR', CORDOBA)).toBe('20/10/2026');
    });

    it('formats with es-AR when the locale has no registered data', () => {
      expect(formatInstant(INSTANT, 'dd/MM/yyyy HH:mm', 'pt-BR', CORDOBA)).toBe('20/10/2026 14:30');
    });

    it('answers an empty text for an empty value and the raw text for an unreadable one', () => {
      expect(formatInstant(null, 'dd/MM/yyyy', 'es-AR', CORDOBA)).toBe('');
      expect(formatInstant(undefined, 'dd/MM/yyyy', 'es-AR', CORDOBA)).toBe('');
      expect(formatInstant('', 'dd/MM/yyyy', 'es-AR', CORDOBA)).toBe('');
      expect(formatInstant('not a date', 'dd/MM/yyyy', 'es-AR', CORDOBA)).toBe('not a date');
    });

    it('treats 0, NaN and infinite numbers as an empty value, not as 1970 or "NaN"', () => {
      // GIVEN a backend that sends 0 for "never" and a calculation that ended in NaN
      for (const empty of [0, Number.NaN, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY]) {
        // WHEN / THEN the screen shows nothing instead of 31/12/1969 or "NaN"
        expect(formatInstant(empty, 'dd/MM/yyyy HH:mm', 'es-AR', CORDOBA)).toBe('');
        expect(dayKeyOf(empty, CORDOBA)).toBe('');
      }
    });

    it('retries with the fallback pattern when Angular rejects the configured one', () => {
      // GIVEN SYS-03 holds a pattern longer than Angular accepts
      const rejected = 'y'.repeat(300);

      // WHEN
      const text = formatInstant(INSTANT, rejected, 'es-AR', CORDOBA, FALLBACK_DATE_PATTERN);

      // THEN the screen shows the agreed fallback instead of breaking
      expect(text).toBe('20/10/2026');
    });
  });

  describe('Intl formatter cache', () => {
    it('builds one formatter per zone for the offset, not one per call', () => {
      // GIVEN a zone no other test of this file has used
      const zone = 'Pacific/Auckland';
      const create = vi.spyOn(Intl, 'DateTimeFormat');

      // WHEN the same zone is read for several instants (a table of rows does exactly that)
      offsetAt(new Date('2026-01-15T12:00:00Z'), zone);
      offsetAt(new Date('2026-07-15T12:00:00Z'), zone);
      offsetAt(new Date('2026-10-20T12:00:00Z'), zone);

      // THEN only the first call built a formatter, and the offsets still follow daylight saving
      expect(create).toHaveBeenCalledTimes(1);
      expect(offsetAt(new Date('2026-01-15T12:00:00Z'), zone)).toBe('+1300');
      expect(offsetAt(new Date('2026-07-15T12:00:00Z'), zone)).toBe('+1200');
      create.mockRestore();
    });

    it('builds one formatter per zone for the day key, not one per call', () => {
      const zone = 'Asia/Kolkata';
      const create = vi.spyOn(Intl, 'DateTimeFormat');

      dayKeyOf('2026-10-20T12:00:00Z', zone);
      dayKeyOf('2026-10-21T12:00:00Z', zone);
      const keys = [dayKeyOf('2026-10-20T20:00:00Z', zone)];

      expect(create).toHaveBeenCalledTimes(1);
      // 20:00 UTC is already the next morning in India (UTC+5:30)
      expect(keys).toEqual(['2026-10-21']);
      create.mockRestore();
    });

    it('does not keep a formatter for a zone Intl rejects, and still falls back', () => {
      expect(offsetAt(new Date(INSTANT), 'Nowhere/Zone')).toBeUndefined();
      expect(offsetAt(new Date(INSTANT), 'Nowhere/Zone')).toBeUndefined();
      expect(dayKeyOf(INSTANT, 'Nowhere/Zone')).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    });
  });

  describe('offsetAt without a readable zone name', () => {
    it('answers undefined when Intl gives no timeZoneName part', () => {
      // GIVEN an Intl implementation that omits the zone name (defensive path)
      const parts = vi
        .spyOn(Intl.DateTimeFormat.prototype, 'formatToParts')
        .mockReturnValue([{ type: 'literal', value: 'x' }] as Intl.DateTimeFormatPart[]);

      // WHEN / THEN the browser zone is used instead of a wrong offset
      expect(offsetAt(new Date(INSTANT), CORDOBA)).toBeUndefined();
      parts.mockRestore();
    });

    it('answers undefined for a zone name Angular cannot read', () => {
      // GIVEN a timeZoneName part outside the GMT(+HH:mm) shape
      const parts = vi
        .spyOn(Intl.DateTimeFormat.prototype, 'formatToParts')
        .mockReturnValue([{ type: 'timeZoneName', value: 'XYZ' }] as Intl.DateTimeFormatPart[]);

      // WHEN / THEN
      expect(offsetAt(new Date(INSTANT), CORDOBA)).toBeUndefined();
      parts.mockRestore();
    });
  });

  describe('formatAmount', () => {
    it('uses the separators of the locale', () => {
      expect(formatAmount(1234.5, 'es-AR')).toBe('1.234,5');
      expect(formatAmount(1234.5, 'en-US')).toBe('1,234.5');
    });

    it('applies the digits info', () => {
      expect(formatAmount(1234.5, 'es-AR', '1.2-2')).toBe('1.234,50');
    });

    it('reads a numeric text as a number', () => {
      expect(formatAmount('1234.5', 'es-AR')).toBe('1.234,5');
    });

    it('answers an empty text for an empty value and the raw text for one that is not a number', () => {
      expect(formatAmount(null, 'es-AR')).toBe('');
      expect(formatAmount('', 'es-AR')).toBe('');
      expect(formatAmount('abc', 'es-AR')).toBe('abc');
    });

    it('still formats the number when the digits info is malformed', () => {
      expect(formatAmount(1234.5, 'es-AR', 'not-digits')).toBe('1.234,5');
    });

    it('formats with es-AR when the locale has no registered data', () => {
      expect(formatAmount(1234.5, 'pt-BR')).toBe('1.234,5');
    });
  });

  describe('formatCompactAmount', () => {
    it('keeps values below 1,000 without suffix and with up to 2 decimals', () => {
      expect(formatCompactAmount(0, 'es-AR')).toBe('0');
      expect(formatCompactAmount(950, 'es-AR')).toBe('950');
      expect(formatCompactAmount(12.345, 'es-AR')).toBe('12,35');
    });

    it('abbreviates thousands, millions, billions and trillions with up to 2 decimals', () => {
      expect(formatCompactAmount(1_000, 'es-AR')).toBe('1K');
      expect(formatCompactAmount(1_500, 'es-AR')).toBe('1,5K');
      expect(formatCompactAmount(1_256_000, 'es-AR')).toBe('1,26M');
      expect(formatCompactAmount(1_256_000, 'en-US')).toBe('1.26M');
      expect(formatCompactAmount(2_500_000_000, 'es-AR')).toBe('2,5B');
      expect(formatCompactAmount(3_100_000_000_000, 'es-AR')).toBe('3,1T');
    });

    it('steps up to the next unit when rounding reaches 1000', () => {
      expect(formatCompactAmount(999.999, 'es-AR')).toBe('1K');
      expect(formatCompactAmount(999_999, 'es-AR')).toBe('1M');
      expect(formatCompactAmount(999_999_999, 'es-AR')).toBe('1B');
    });

    it('handles negative numbers, empty values and non-numeric strings', () => {
      expect(formatCompactAmount(-1_500_000, 'es-AR')).toBe('-1,5M');
      expect(formatCompactAmount(null, 'es-AR')).toBe('');
      expect(formatCompactAmount('', 'es-AR')).toBe('');
      expect(formatCompactAmount('abc', 'es-AR')).toBe('abc');
    });
  });
});
