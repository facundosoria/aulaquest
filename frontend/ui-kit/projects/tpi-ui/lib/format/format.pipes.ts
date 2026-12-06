import { Pipe, PipeTransform } from '@angular/core';

/** Locale used when a pipe does not receive one (or receives an invalid one). */
export const GENERIC_FORMAT_DEFAULT_LOCALE = 'es-AR';

/** Currency used by `genericCurrency` when none is given. */
export const GENERIC_FORMAT_DEFAULT_CURRENCY = 'ARS';

/** Accepted inputs of the date based pipes. */
export type GenericDateInput = Date | number | string | null | undefined;

/** Accepted numeric inputs of the number based pipes. */
export type GenericNumberInput = number | string | null | undefined;

/** Builds an `Intl` formatter, falling back to the default locale when `locale` is invalid. */
function withLocale<T>(locale: string | null | undefined, build: (locale: string) => T): T {
  try {
    return build(locale || GENERIC_FORMAT_DEFAULT_LOCALE);
  } catch (error) {
    if (error instanceof RangeError && locale) {
      return build(GENERIC_FORMAT_DEFAULT_LOCALE);
    }
    throw error;
  }
}

/** Matches `yyyy-mm-dd` date-only strings. */
const DATE_ONLY = /^\d{4}-\d{2}-\d{2}$/;

/** Converts a date-like value to a valid `Date`, or `null` when it is empty or invalid. */
function toDate(value: GenericDateInput): Date | null {
  if (value === null || value === undefined || value === '') return null;
  let date: Date;
  if (value instanceof Date) {
    date = value;
  } else if (typeof value === 'string' && DATE_ONLY.test(value.trim())) {
    // `new Date('2024-01-15')` is UTC midnight, which renders as the previous day in negative offsets.
    const [year, month, day] = value.trim().split('-').map(Number);
    date = new Date(year, month - 1, day);
    if (date.getMonth() !== month - 1) return null;
  } else {
    date = new Date(value);
  }
  return Number.isNaN(date.getTime()) ? null : date;
}

/** Converts a numeric-like value to a finite number, or `null` when it is empty or invalid. */
function toNumber(value: GenericNumberInput): number | null {
  if (value === null || value === undefined) return null;
  if (typeof value === 'string' && value.trim() === '') return null;
  const parsed = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

/** Date presets of {@link GenericDatePipe}. */
export type GenericDateFormat = 'short' | 'medium' | 'long' | 'time' | 'datetime';

const DATE_PRESETS: Record<GenericDateFormat, Intl.DateTimeFormatOptions> = {
  short: { day: '2-digit', month: '2-digit', year: 'numeric' },
  medium: { day: 'numeric', month: 'short', year: 'numeric' },
  long: { day: 'numeric', month: 'long', year: 'numeric' },
  time: { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' },
  datetime: {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  },
};

/**
 * Formats a date with `Intl.DateTimeFormat`.
 *
 * Invalid or empty values render as `''`. Pass `timeZone` for deterministic output; without
 * it the runtime time zone is used.
 */
@Pipe({ name: 'genericDate' })
export class GenericDatePipe implements PipeTransform {
  transform(
    value: GenericDateInput,
    format: GenericDateFormat | Intl.DateTimeFormatOptions = 'medium',
    locale: string = GENERIC_FORMAT_DEFAULT_LOCALE,
    timeZone?: string,
  ): string {
    const date = toDate(value);
    if (!date) return '';
    const options =
      typeof format === 'string' ? (DATE_PRESETS[format] ?? DATE_PRESETS.medium) : format;
    return withLocale(locale, l =>
      new Intl.DateTimeFormat(l, timeZone ? { ...options, timeZone } : options).format(date),
    );
  }
}

/** Options of {@link GenericNumberPipe}. */
export interface GenericNumberOptions {
  /** Minimum fraction digits. */
  readonly minFractionDigits?: number;
  /** Maximum fraction digits. Defaults to the `Intl` default. */
  readonly maxFractionDigits?: number;
  /** Use `'percent'` to format a ratio (0.25 becomes 25 %). */
  readonly style?: 'decimal' | 'percent';
  /** Compact notation (1.2 K). */
  readonly compact?: boolean;
}

/** Formats a number with `Intl.NumberFormat`. Invalid or empty values render as `''`. */
@Pipe({ name: 'genericNumber' })
export class GenericNumberPipe implements PipeTransform {
  transform(
    value: GenericNumberInput,
    options: GenericNumberOptions = {},
    locale: string = GENERIC_FORMAT_DEFAULT_LOCALE,
  ): string {
    const num = toNumber(value);
    if (num === null) return '';
    return withLocale(locale, l =>
      new Intl.NumberFormat(l, {
        style: options.style ?? 'decimal',
        minimumFractionDigits: options.minFractionDigits,
        maximumFractionDigits: options.maxFractionDigits,
        notation: options.compact ? 'compact' : 'standard',
      }).format(num),
    );
  }
}

/** Options of {@link GenericCurrencyPipe}. */
export interface GenericCurrencyOptions {
  /** How the currency is shown. Defaults to `'symbol'`. */
  readonly display?: 'symbol' | 'narrowSymbol' | 'code' | 'name';
  /** Fixed fraction digits. Defaults to the currency standard. */
  readonly fractionDigits?: number;
}

/** Formats an amount as currency with `Intl.NumberFormat`. Invalid or empty values render as `''`. */
@Pipe({ name: 'genericCurrency' })
export class GenericCurrencyPipe implements PipeTransform {
  transform(
    value: GenericNumberInput,
    currency: string = GENERIC_FORMAT_DEFAULT_CURRENCY,
    locale: string = GENERIC_FORMAT_DEFAULT_LOCALE,
    options: GenericCurrencyOptions = {},
  ): string {
    const num = toNumber(value);
    if (num === null) return '';
    return withLocale(locale, l =>
      new Intl.NumberFormat(l, {
        style: 'currency',
        currency,
        currencyDisplay: options.display ?? 'symbol',
        minimumFractionDigits: options.fractionDigits,
        maximumFractionDigits: options.fractionDigits,
      }).format(num),
    );
  }
}

/** Options of {@link GenericFileSizePipe}. */
export interface GenericFileSizeOptions {
  /** Unit step: `1024` (default) or `1000`. */
  readonly base?: 1000 | 1024;
  /** Maximum fraction digits of non-byte values. Defaults to `1`. */
  readonly fractionDigits?: number;
}

const FILE_SIZE_UNITS = ['B', 'KB', 'MB', 'GB', 'TB', 'PB'] as const;

/**
 * Formats a byte count as a human readable size (`1.5 MB`).
 *
 * Negative, non-finite or empty values render as `''`. A value that rounds up to the next
 * unit (1023.99 KB) is promoted to it (1 MB).
 */
@Pipe({ name: 'genericFileSize' })
export class GenericFileSizePipe implements PipeTransform {
  transform(
    value: GenericNumberInput,
    options: GenericFileSizeOptions = {},
    locale: string = GENERIC_FORMAT_DEFAULT_LOCALE,
  ): string {
    const bytes = toNumber(value);
    if (bytes === null || bytes < 0) return '';
    const base = options.base ?? 1024;
    const digits = Math.max(0, options.fractionDigits ?? 1);
    const factor = 10 ** digits;

    let unit = 0;
    let size = bytes;
    while (size >= base && unit < FILE_SIZE_UNITS.length - 1) {
      size /= base;
      unit++;
    }
    if (
      unit > 0 &&
      Math.round(size * factor) / factor >= base &&
      unit < FILE_SIZE_UNITS.length - 1
    ) {
      size /= base;
      unit++;
    }
    const formatted = withLocale(locale, l =>
      new Intl.NumberFormat(l, {
        minimumFractionDigits: 0,
        maximumFractionDigits: unit === 0 ? 0 : digits,
      }).format(size),
    );
    return `${formatted} ${FILE_SIZE_UNITS[unit]}`;
  }
}

const SECOND = 1000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

/**
 * Formats a date relative to `now` ("hace 3 horas", "mañana") with `Intl.RelativeTimeFormat`.
 *
 * Pass `now` explicitly for deterministic output; it defaults to `Date.now()`. Invalid or empty
 * values render as `''`. In templates, expose the absolute value next to it, for example
 * `<time [attr.datetime]="iso" [title]="when | genericDate:'datetime'">`.
 */
@Pipe({ name: 'genericRelativeTime' })
export class GenericRelativeTimePipe implements PipeTransform {
  transform(
    value: GenericDateInput,
    now: GenericDateInput = Date.now(),
    locale: string = GENERIC_FORMAT_DEFAULT_LOCALE,
  ): string {
    const date = toDate(value);
    const reference = toDate(now);
    if (!date || !reference) return '';
    const diff = date.getTime() - reference.getTime();
    const abs = Math.abs(diff);

    let unit: Intl.RelativeTimeFormatUnit;
    let amount: number;
    if (abs < MINUTE) {
      unit = 'second';
      amount = diff / SECOND;
    } else if (abs < HOUR) {
      unit = 'minute';
      amount = diff / MINUTE;
    } else if (abs < DAY) {
      unit = 'hour';
      amount = diff / HOUR;
    } else if (abs < 7 * DAY) {
      unit = 'day';
      amount = diff / DAY;
    } else if (abs < 30 * DAY) {
      unit = 'week';
      amount = diff / (7 * DAY);
    } else if (abs < 365 * DAY) {
      unit = 'month';
      amount = diff / (30 * DAY);
    } else {
      unit = 'year';
      amount = diff / (365 * DAY);
    }
    const rounded = Math.trunc(amount);
    return withLocale(locale, l =>
      new Intl.RelativeTimeFormat(l, { numeric: 'auto' }).format(rounded === 0 ? 0 : rounded, unit),
    );
  }
}
