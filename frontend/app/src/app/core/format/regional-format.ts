import { formatDate, formatNumber } from '@angular/common';

import {
  DEFAULT_SYSTEM_SETTINGS,
  SUPPORTED_NUMBER_LOCALES,
  SystemNumberLocale,
} from '../config/system-settings';

/** Date pattern used when the configured one (SYS-03) cannot be applied (HU19 CA3). */
export const FALLBACK_DATE_PATTERN = 'dd/MM/yyyy';

/** Date and time pattern used when the configured one (SYS-03) cannot be applied. */
export const FALLBACK_DATE_TIME_PATTERN = 'dd/MM/yyyy HH:mm';

/** Time pattern of the platform: SYS-03 only allows `H`/`h`, `m`, `s` and `a` for the time. */
export const FALLBACK_TIME_PATTERN = 'HH:mm';

/** A value a date formatter accepts: an ISO-8601 text, epoch milliseconds or a `Date`. */
export type DateInput = string | number | Date | null | undefined;

/** A value a number formatter accepts; a numeric text is read as a number. */
export type NumberInput = number | string | null | undefined;

/** Separator characters of a number format and its matching CSV delimiter. */
export interface NumberSeparators {
  readonly thousand: string;
  readonly decimal: string;
  readonly csvDelimiter: string;
}

/** Letters of the time part of a SYS-03 pattern. */
const TIME_LETTERS = /[Hhmsa]/;

/** A calendar day with no time (`yyyy-MM-dd`), which has no zone to convert. */
const CALENDAR_DAY = /^\d{4}-\d{2}-\d{2}$/;

/**
 * A calendar day a backend stored as the instant 00:00 UTC (`2026-10-20T00:00:00Z`, with or without
 * milliseconds, `+00:00` for `Z`).
 */
const MIDNIGHT_UTC_DAY = /^(\d{4}-\d{2}-\d{2})T00:00(?::00(?:\.0+)?)?(?:Z|[+-]00:?00)$/;

/**
 * The `yyyy-MM-dd` day behind a value that is a stored day: a plain calendar day, or a midnight-UTC
 * instant (which is how some endpoints send one). `null` for anything else, a real moment included.
 * Read as an instant in a zone west of UTC, a stored day would show the day before.
 */
export function storedDayOf(value: DateInput): string | null {
  if (typeof value !== 'string') return null;
  const text = value.trim();
  return CALENDAR_DAY.test(text) ? text : (MIDNIGHT_UTC_DAY.exec(text)?.[1] ?? null);
}

/**
 * Locale the formatters can use: Angular only has data for the `SUPPORTED_NUMBER_LOCALES`
 * (any other one throws NG0701), so anything else falls back to the platform default.
 * Languages 'es' and 'en' normalize to 'es-AR' and 'en-US'.
 */
export function supportedLocale(locale: string | null | undefined): SystemNumberLocale {
  if (locale === 'es' || locale === 'es-AR') return 'es-AR';
  if (locale === 'en' || locale === 'en-US') return 'en-US';
  return (SUPPORTED_NUMBER_LOCALES as readonly unknown[]).includes(locale)
    ? (locale as SystemNumberLocale)
    : DEFAULT_SYSTEM_SETTINGS.numberLocale;
}

/**
 * Separators of thousands, decimals, and CSV delimiter for the given or active locale.
 */
export function numberSeparators(locale?: string | null): NumberSeparators {
  const active = supportedLocale(locale);
  if (active === 'es-AR') {
    return { thousand: '.', decimal: ',', csvDelimiter: ';' };
  }
  return { thousand: ',', decimal: '.', csvDelimiter: ',' };
}

/**
 * Splits a SYS-03 pattern into its time and its date, wherever the time sits. The time runs from
 * the first to the last time letter (`H`, `h`, `m`, `s`, `a`), so `HH:mm:ss` and `hh:mm a` stay
 * whole; what is left around it is the date, without the separators that joined the two.
 */
function splitPattern(pattern: string): { date: string; time: string } {
  const first = pattern.search(TIME_LETTERS);
  if (first < 0) return { date: pattern.trim(), time: '' };
  let last = first;
  for (let index = pattern.length - 1; index > first; index--) {
    if (TIME_LETTERS.test(pattern.charAt(index))) {
      last = index;
      break;
    }
  }
  const joiners = /^[\s,:.\-/]+|[\s,:.\-/]+$/g;
  return {
    time: pattern.slice(first, last + 1).trim(),
    date: (pattern.slice(0, first) + ' ' + pattern.slice(last + 1)).replace(joiners, ''),
  };
}

/**
 * Date part of a SYS-03 pattern, for screens that show a day and not a moment:
 * `dd/MM/yyyy HH:mm` → `dd/MM/yyyy`, and also `HH:mm dd/MM/yyyy` → `dd/MM/yyyy`. The time is
 * taken out wherever it is and the separators around it are dropped; without a day, month and
 * year left, it answers {@link FALLBACK_DATE_PATTERN}.
 */
export function datePartOf(pattern: string): string {
  const datePart = splitPattern(pattern).date;
  return datePart.includes('d') && datePart.includes('M') && datePart.includes('y')
    ? datePart
    : FALLBACK_DATE_PATTERN;
}

/**
 * Time part of a SYS-03 pattern: `dd/MM/yyyy HH:mm` → `HH:mm`, `dd/MM/yyyy hh:mm a` →
 * `hh:mm a`. A pattern without hour and minute answers {@link FALLBACK_TIME_PATTERN}.
 */
export function timePartOf(pattern: string): string {
  const timePart = splitPattern(pattern).time;
  return /[Hh]/.test(timePart) && timePart.includes('m') ? timePart : FALLBACK_TIME_PATTERN;
}

/**
 * Time part of a SYS-03 pattern with seconds: `HH:mm` → `HH:mm:ss`, `hh:mm a` → `hh:mm:ss a`.
 * A pattern that already has seconds is returned as it is.
 */
export function withSeconds(timePattern: string): string {
  return timePattern.includes('s') ? timePattern : timePattern.replace(/m+/, '$&:ss');
}

/**
 * Building an `Intl.DateTimeFormat` is costly and the impure `app*` pipes run on every change
 * detection, so a table of rows would build hundreds per tick. There are a handful of zones
 * (SYS-02, `'UTC'`, the browser one), so one formatter per zone is kept. A zone `Intl` rejects
 * throws before it is stored: it is never cached and keeps falling back.
 */
const OFFSET_FORMATS = new Map<string, Intl.DateTimeFormat>();
const DAY_FORMATS = new Map<string, Intl.DateTimeFormat>();

/** Cached formatter that names the offset of a zone (`GMT-03:00`). */
function offsetFormatOf(timeZone: string): Intl.DateTimeFormat {
  let format = OFFSET_FORMATS.get(timeZone);
  if (!format) {
    format = new Intl.DateTimeFormat('en-US', { timeZone, timeZoneName: 'longOffset' });
    OFFSET_FORMATS.set(timeZone, format);
  }
  return format;
}

/** Cached formatter that splits an instant into year, month and day of a zone (browser one if undefined). */
function dayFormatOf(timeZone: string | undefined): Intl.DateTimeFormat {
  const key = timeZone ?? '';
  let format = DAY_FORMATS.get(key);
  if (!format) {
    format = new Intl.DateTimeFormat('en-US', {
      timeZone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    });
    DAY_FORMATS.set(key, format);
  }
  return format;
}

/**
 * Offset of an IANA time zone at one instant, in the `+HHmm` form Angular's `formatDate`
 * reads. Angular does not understand zone names: given "America/Argentina/Cordoba" it falls
 * back, silently, to the browser zone. Computing the offset per instant keeps daylight
 * saving changes right. Answers `undefined` (the browser zone) for an unknown zone.
 */
export function offsetAt(instant: Date, timeZone: string): string | undefined {
  try {
    const zoneName = offsetFormatOf(timeZone)
      .formatToParts(instant)
      .find(part => part.type === 'timeZoneName')?.value;
    if (!zoneName) return undefined;
    // "GMT-03:00" → "-0300"; plain "GMT" is UTC.
    const match = /^GMT(?:([+-])(\d{2}):?(\d{2}))?$/.exec(zoneName);
    if (!match) return undefined;
    return match[1] ? `${match[1]}${match[2]}${match[3]}` : '+0000';
  } catch {
    return undefined;
  }
}

/**
 * Whether a date input means "no date": nothing, an empty text, or a number that is not a moment
 * (`0` is how a backend says "never", and `NaN` or an infinite number comes out of a bad
 * calculation). Read as an instant, `0` would show 31/12/1969 and `NaN` would show the text "NaN".
 */
function isBlank(value: DateInput): value is null | undefined | '' | 0 {
  if (value === null || value === undefined || value === '') return true;
  return typeof value === 'number' && (value === 0 || !Number.isFinite(value));
}

/** The instant behind a date input, or null when it is empty or cannot be read. */
function toInstant(value: DateInput): Date | null {
  if (isBlank(value)) return null;
  const instant = value instanceof Date ? value : new Date(value);
  return Number.isNaN(instant.getTime()) ? null : instant;
}

/**
 * Calendar day of an instant in an IANA time zone as `yyyy-MM-dd`: a stable key to group or
 * compare days, never text for the screen (it does not follow SYS-03 nor SYS-04). Two instants
 * share a key exactly when the zone's wall clock shows the same day for both. A calendar day with
 * no time is returned as it is; an empty or unreadable value answers `''`. An unknown zone uses
 * the browser one.
 */
export function dayKeyOf(value: DateInput, timeZone: string): string {
  if (typeof value === 'string' && CALENDAR_DAY.test(value.trim())) return value.trim();
  const instant = toInstant(value);
  if (!instant) return '';
  const read = (zone: string | undefined): string => {
    const parts = dayFormatOf(zone).formatToParts(instant);
    const part = (type: string): string => parts.find(p => p.type === type)?.value ?? '';
    return `${part('year').padStart(4, '0')}-${part('month')}-${part('day')}`;
  };
  try {
    return read(timeZone);
  } catch {
    return read(undefined);
  }
}

/**
 * The calendar day before a `yyyy-MM-dd` key. It is civil-calendar arithmetic (`Date.UTC`), not
 * "24 hours earlier", so a daylight saving change of 23 or 25 hours cannot skip or repeat a day.
 * A text that is not a day answers `''`.
 */
export function previousDayKey(key: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(key);
  if (!match) return '';
  const previous = new Date(0);
  previous.setUTCFullYear(Number(match[1]), Number(match[2]) - 1, Number(match[3]) - 1);
  const year = String(previous.getUTCFullYear()).padStart(4, '0');
  const month = String(previous.getUTCMonth() + 1).padStart(2, '0');
  const day = String(previous.getUTCDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/**
 * Formats an instant with a pattern, a locale and an IANA time zone.
 *
 * - An empty value answers `''`, and one that cannot be read answers its own text, so a
 *   screen never shows "Invalid Date" nor breaks.
 * - A pattern or a locale Angular rejects is retried with `fallbackPattern` and the
 *   platform locale.
 *
 * @param value instant to format
 * @param pattern Angular `DatePipe` pattern, e.g. SYS-03
 * @param locale locale with registered data, e.g. SYS-04
 * @param timeZone IANA zone, e.g. SYS-02; unknown zones use the browser one
 * @param fallbackPattern pattern used when `pattern` fails
 */
export function formatInstant(
  value: DateInput,
  pattern: string,
  locale: string,
  timeZone: string,
  fallbackPattern: string = FALLBACK_DATE_TIME_PATTERN,
): string {
  const instant = toInstant(value);
  if (!instant) {
    return isBlank(value) ? '' : String(value);
  }
  // "2026-10-20" is a calendar day, not an instant: shifting it to a zone west of UTC
  // would show the day before. Angular reads that form as a local date already.
  const offset =
    typeof value === 'string' && CALENDAR_DAY.test(value.trim())
      ? undefined
      : offsetAt(instant, timeZone);
  const input = offset === undefined && typeof value === 'string' ? value.trim() : instant;
  try {
    return formatDate(input, pattern, supportedLocale(locale), offset);
  } catch {
    return formatDate(input, fallbackPattern, DEFAULT_SYSTEM_SETTINGS.numberLocale, offset);
  }
}

/**
 * Formats a number with the separators of a locale (`1.234,5` in es-AR, `1,234.5` in en-US).
 * An empty value answers `''` and a text that is not a number answers itself.
 *
 * @param value number to format
 * @param locale locale with registered data, e.g. SYS-04
 * @param digitsInfo Angular digits info, e.g. `1.0-2`
 */
export function formatAmount(value: NumberInput, locale: string, digitsInfo?: string): string {
  if (value === null || value === undefined || value === '') return '';
  const amount = typeof value === 'number' ? value : Number(value);
  if (!Number.isFinite(amount)) return String(value);
  try {
    return formatNumber(amount, supportedLocale(locale), digitsInfo);
  } catch {
    try {
      return formatNumber(amount, supportedLocale(locale));
    } catch {
      return new Intl.NumberFormat(supportedLocale(locale)).format(amount);
    }
  }
}

/**
 * Formats a number with the platform number locale separators (SYS-04).
 * If locale is omitted, defaults to the default system setting numberLocale.
 */
export function formatPlatformNumber(
  value: NumberInput,
  digitsInfo?: string,
  locale?: string | null,
): string {
  return formatAmount(value, supportedLocale(locale), digitsInfo);
}

const COMPACT_UNITS: readonly { readonly threshold: number; readonly suffix: string }[] = [
  { threshold: 1e12, suffix: 'T' },
  { threshold: 1e9, suffix: 'B' },
  { threshold: 1e6, suffix: 'M' },
  { threshold: 1e3, suffix: 'K' },
];

/**
 * Formats large numbers in compact notation (`K`, `M`, `B`, `T`) with up to `maxFractionDigits`
 * decimals (default 2, capped at 2) using the active regional separators (SYS-04).
 * Numbers below 1,000 keep their regular formatted value.
 */
export function formatCompactAmount(
  value: NumberInput,
  locale: string,
  maxFractionDigits = 2,
): string {
  if (value === null || value === undefined || value === '') return '';
  const amount = typeof value === 'number' ? value : Number(value);
  if (!Number.isFinite(amount)) return String(value);

  const clampedDigits = Math.max(0, Math.min(2, Math.trunc(maxFractionDigits)));
  const digitsInfo = `1.0-${clampedDigits}`;
  const abs = Math.abs(amount);

  const sign = amount < 0 ? '-' : '';
  const factor = 10 ** clampedDigits;

  if (abs < 1e3) {
    const rounded = Math.round(abs * factor) / factor;
    if (rounded >= 1e3) {
      return `${sign}${formatAmount(1, locale, digitsInfo)}K`;
    }
    return formatAmount(amount, locale, digitsInfo);
  }

  for (let i = 0; i < COMPACT_UNITS.length; i++) {
    const unit = COMPACT_UNITS[i];
    if (abs >= unit.threshold) {
      const scaled = Math.round((abs / unit.threshold) * factor) / factor;
      if (scaled >= 1000 && i > 0) {
        const nextUnit = COMPACT_UNITS[i - 1];
        const nextScaled = Math.round((abs / nextUnit.threshold) * factor) / factor;
        return `${sign}${formatAmount(nextScaled, locale, digitsInfo)}${nextUnit.suffix}`;
      }
      return `${sign}${formatAmount(scaled, locale, digitsInfo)}${unit.suffix}`;
    }
  }

  return formatAmount(amount, locale, digitsInfo);
}
