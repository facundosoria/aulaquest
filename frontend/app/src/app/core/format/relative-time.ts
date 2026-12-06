import { DEFAULT_SYSTEM_SETTINGS } from '../config/system-settings';
import { DateInput } from './regional-format';

/** Units a relative time can be written in, from the smallest to the largest. */
export type RelativeTimeUnit = 'second' | 'minute' | 'hour' | 'day' | 'week' | 'month' | 'year';

/** How wide the words are: "5 minutes ago", "5 min. ago" or "5m ago" in English. */
export type RelativeTimeStyle = 'long' | 'short' | 'narrow';

/**
 * A distance in time split for a sentence. `value` is signed like `Intl.RelativeTimeFormat`
 * expects it: negative (or `-0`) is the past, positive is the future.
 */
export interface RelativeTimeParts {
  value: number;
  unit: RelativeTimeUnit;
}

/** Bounds for the unit a distance is written in; a feature sets them to fit its screen. */
export interface RelativeTimeLimits {
  /** Finest unit to use; anything shorter is rounded in it (default `second`). */
  smallestUnit?: RelativeTimeUnit;
  /** Coarsest unit to use; anything longer is counted in it (default `year`). */
  largestUnit?: RelativeTimeUnit;
}

export interface RelativeTimeOptions {
  /** The reference instant to measure against. Defaults to the current moment. */
  now?: Date | number;
  /** BCP 47 language tag (e.g., 'es', 'en', 'es-AR'). Defaults to 'es'. */
  locale?: string;
  /** Whether to use numeric values ('always') or linguistic equivalents ('auto', e.g. 'yesterday'). Defaults to 'auto'. */
  numeric?: Intl.RelativeTimeFormatNumeric;
  /** Length of the formatted message ('long', 'short', 'narrow'). Defaults to 'long'. */
  style?: Intl.RelativeTimeFormatStyle;
}

/** Seconds in each unit; a month is 30 days and a year 365. */
const SECONDS_PER_UNIT: Readonly<Record<RelativeTimeUnit, number>> = {
  second: 1,
  minute: 60,
  hour: 3_600,
  day: 86_400,
  week: 604_800,
  month: 2_592_000,
  year: 31_536_000,
};

/** The units from the largest to the smallest, so the first one that fits is the coarsest. */
const UNITS_LARGEST_FIRST: readonly RelativeTimeUnit[] = [
  'year',
  'month',
  'week',
  'day',
  'hour',
  'minute',
  'second',
];

/**
 * Splits a distance in time into the coarsest sensible unit: 40 minutes stay "40 minutes",
 * 90 minutes become "2 hours" and two days stay "2 days". The count is rounded to a whole
 * number; only the smallest unit may round down to 0, any other one counts at least 1.
 *
 * It decides the unit and the count and nothing else: the wording, the cut-off to a date and
 * the choice of language belong to the caller (see {@link formatRelativeParts}).
 *
 * @param deltaSeconds seconds from now to the instant: negative (or `-0`) for the past
 * @param limits finest and coarsest unit allowed
 * @returns the signed count and its unit, or null when the distance is not a finite number
 */
export function relativeTimeParts(
  deltaSeconds: number,
  limits: RelativeTimeLimits = {},
): RelativeTimeParts | null {
  if (typeof deltaSeconds !== 'number' || !Number.isFinite(deltaSeconds)) {
    return null;
  }
  const smallest = limits.smallestUnit ?? 'second';
  const largest = limits.largestUnit ?? 'year';
  const allowed = UNITS_LARGEST_FIRST.filter(
    unit =>
      SECONDS_PER_UNIT[unit] >= SECONDS_PER_UNIT[smallest] &&
      SECONDS_PER_UNIT[unit] <= SECONDS_PER_UNIT[largest],
  );
  const distance = Math.abs(deltaSeconds);
  const unit = allowed.find(candidate => distance >= SECONDS_PER_UNIT[candidate]) ?? smallest;
  const counted = Math.round(distance / SECONDS_PER_UNIT[unit]);
  const count = unit === smallest ? counted : Math.max(1, counted);
  const isPast = deltaSeconds < 0 || Object.is(deltaSeconds, -0);
  return { value: isPast ? -count : count, unit };
}

/**
 * The language to format with: the given one when the platform has words for it, the platform
 * default otherwise. A tag that is not even well formed makes `Intl` throw, which also lands here.
 */
function formattableLocale(locale: string): string {
  try {
    return Intl.RelativeTimeFormat.supportedLocalesOf(locale).length > 0
      ? locale
      : DEFAULT_SYSTEM_SETTINGS.numberLocale;
  } catch {
    return DEFAULT_SYSTEM_SETTINGS.numberLocale;
  }
}

/**
 * Writes a distance in time that {@link relativeTimeParts} already split, in the given language,
 * e.g. "hace 5 min" or "5 min. ago". The count is always spelled out ("hace 1 día", never "ayer").
 * To write an instant directly, with "ayer" and "ahora", use {@link formatRelativeTime}.
 *
 * @param parts the signed count and unit, from {@link relativeTimeParts}
 * @param locale language of the words, e.g. `es` or `en-US`; one the platform cannot format falls
 *   back to the platform default
 * @param style width of the words
 */
/**
 * A single relative phrase with linguistic forms ("hoy", "ayer", "ahora").
 * The count is signed like {@link formatRelativeParts}: negative is the past.
 */
export function formatAutoRelative(
  value: number,
  unit: RelativeTimeUnit,
  locale: string,
  style: RelativeTimeStyle = 'long',
): string {
  const numeric = 'auto';
  try {
    return new Intl.RelativeTimeFormat(formattableLocale(locale), { numeric, style }).format(
      value,
      unit,
    );
  } catch {
    return new Intl.RelativeTimeFormat(DEFAULT_SYSTEM_SETTINGS.numberLocale, {
      numeric,
      style,
    }).format(value, unit);
  }
}

export function formatRelativeParts(
  parts: RelativeTimeParts,
  locale: string,
  style: RelativeTimeStyle = 'long',
): string {
  return new Intl.RelativeTimeFormat(formattableLocale(locale), {
    numeric: 'always',
    style,
  }).format(parts.value, parts.unit);
}

const MINUTE_SECONDS = SECONDS_PER_UNIT.minute;
const HOUR_SECONDS = SECONDS_PER_UNIT.hour;
const DAY_SECONDS = SECONDS_PER_UNIT.day;
const WEEK_SECONDS = SECONDS_PER_UNIT.week;
const MONTH_SECONDS = SECONDS_PER_UNIT.month;
const YEAR_SECONDS = SECONDS_PER_UNIT.year;

/**
 * Transforms a date or timestamp into a localized relative time string using Intl.RelativeTimeFormat.
 *
 * Examples (with numeric: 'auto'):
 * - < 60s: "ahora" (es) / "now" (en)
 * - 5 min ago: "hace 5 minutos" (es) / "5 minutes ago" (en)
 * - 2 hours ago: "hace 2 horas" (es) / "2 hours ago" (en)
 * - 1 day ago: "ayer" (es) / "yesterday" (en)
 * - 3 days ago: "hace 3 días" (es) / "3 days ago" (en)
 *
 * @param value Instant as ISO string, timestamp number, or Date object.
 * @param options Configuration options including reference time and locale.
 * @returns Formatted relative time string, or empty string if input is invalid or empty.
 */
export function formatRelativeTime(value: DateInput, options?: RelativeTimeOptions): string {
  if (value === null || value === undefined || value === '') {
    return '';
  }

  const then =
    value instanceof Date ? value.getTime() : typeof value === 'number' ? value : Date.parse(value);
  if (Number.isNaN(then)) {
    return '';
  }

  const reference = options?.now;
  const now =
    reference instanceof Date
      ? reference.getTime()
      : typeof reference === 'number'
        ? reference
        : Date.now();

  // A server clock slightly ahead of the browser client must not read as the future.
  const elapsedSeconds = Math.max((now - then) / 1000, 0);

  const locale = options?.locale ?? 'es';
  const numeric = options?.numeric ?? 'auto';
  const style = options?.style ?? 'long';

  let formatter: Intl.RelativeTimeFormat;
  try {
    formatter = new Intl.RelativeTimeFormat(locale, { numeric, style });
  } catch {
    formatter = new Intl.RelativeTimeFormat('es', { numeric, style });
  }

  if (elapsedSeconds < MINUTE_SECONDS) {
    return formatter.format(0, 'second');
  }
  if (elapsedSeconds < HOUR_SECONDS) {
    return formatter.format(-Math.floor(elapsedSeconds / MINUTE_SECONDS), 'minute');
  }
  if (elapsedSeconds < DAY_SECONDS) {
    return formatter.format(-Math.floor(elapsedSeconds / HOUR_SECONDS), 'hour');
  }
  if (elapsedSeconds < WEEK_SECONDS) {
    return formatter.format(-Math.floor(elapsedSeconds / DAY_SECONDS), 'day');
  }
  if (elapsedSeconds < MONTH_SECONDS) {
    return formatter.format(-Math.floor(elapsedSeconds / WEEK_SECONDS), 'week');
  }
  if (elapsedSeconds < YEAR_SECONDS) {
    return formatter.format(-Math.floor(elapsedSeconds / MONTH_SECONDS), 'month');
  }
  return formatter.format(-Math.floor(elapsedSeconds / YEAR_SECONDS), 'year');
}
