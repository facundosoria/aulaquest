import { Granularity, TimeseriesPoint } from './ai-consumption.models';
import { DecimalUsd } from './decimal-usd';
import { parseIsoDate, utcDateOf } from './timeseries-range';

const ZERO_USD = /^-?0+(?:\.0+)?$/;

/** Whether a decimal amount is zero, read from its text. */
export function isZeroUsd(amount: DecimalUsd): boolean {
  return ZERO_USD.test(amount.trim());
}

/**
 * Value of a cost for the chart. The only place the amount becomes a `number`, and only to draw a
 * bar: it is never added, compared or sent back.
 */
export function toChartValue(amount: DecimalUsd): number {
  const value = Number(amount);
  return Number.isFinite(value) ? value : 0;
}

/** Shapes of the dates of the screen: full date, day and month, month and year. */
type DateShape = 'date' | 'dayMonth' | 'monthYear';

const DATE_SHAPES: Record<DateShape, Intl.DateTimeFormatOptions> = {
  date: { day: '2-digit', month: '2-digit', year: 'numeric' },
  dayMonth: { day: '2-digit', month: '2-digit' },
  monthYear: { month: 'short', year: 'numeric' },
};

/**
 * Date formatters by locale and shape, created once: a range of days formats hundreds of dates
 * and an `Intl.DateTimeFormat` is costly to build.
 */
const DATE_FORMATS = new Map<string, Intl.DateTimeFormat>();

function dateFormatOf(locale: string, shape: DateShape): Intl.DateTimeFormat {
  const key = `${locale}|${shape}`;
  let format = DATE_FORMATS.get(key);
  if (!format) {
    format = new Intl.DateTimeFormat(locale, { ...DATE_SHAPES[shape], timeZone: 'UTC' });
    DATE_FORMATS.set(key, format);
  }
  return format;
}

/**
 * Formats a UTC date with two-digit day and month in the order of the locale. Some locales (es-AR)
 * ignore `2-digit` for the month when the year is left out, so the numeric parts are padded here.
 */
function formatUtcParts(date: Date, locale: string, shape: DateShape): string {
  return dateFormatOf(locale, shape)
    .formatToParts(date)
    .map(part =>
      (part.type === 'day' || part.type === 'month') && /^\d$/.test(part.value)
        ? `0${part.value}`
        : part.value,
    )
    .join('');
}

/** A `yyyy-MM-dd` date at 00:00 UTC, or `null` when it is not a real day (2026-02-30). */
function utcDate(iso: string): Date | null {
  const date = parseIsoDate(iso);
  return date ? utcDateOf(date.year, date.month - 1, date.day) : null;
}

/**
 * Formats a period date in UTC. A plain `new Date('2026-10-01')` shown in the browser time zone
 * (UTC-3) would read 30/09; formatting with `timeZone: 'UTC'` keeps the date the server sent.
 *
 * @param iso Date from llm-service, `yyyy-MM-dd`.
 * @param locale Active locale.
 * @returns The date as `dd/MM/yyyy` in `es-AR`; the text as it came when it is not a date.
 */
export function formatUtcDate(iso: string, locale: string): string {
  const date = utcDate(iso);
  return date ? formatUtcParts(date, locale, 'date') : iso;
}

/**
 * Short label of a period for the chart axis: the day (`01/10`), the first day of the week
 * (`28/09`) or the month (`oct 2026`), always in UTC.
 *
 * @param point Period to label.
 * @param granularity How the series is grouped.
 * @param locale Active locale.
 */
export function periodLabel(
  point: TimeseriesPoint,
  granularity: Granularity,
  locale: string,
): string {
  const date = utcDate(point.periodStart);
  if (!date) {
    return point.periodStart;
  }
  return granularity === 'month'
    ? formatUtcParts(date, locale, 'monthYear')
    : formatUtcParts(date, locale, 'dayMonth');
}

/**
 * Whether the range has no consumption at all. The server sends every period, also the empty ones,
 * so an empty range is a list of zeros, not an empty list (both count as empty here).
 */
export function hasNoConsumption(points: readonly TimeseriesPoint[]): boolean {
  return points.every(point => point.calls === 0 && isZeroUsd(point.costUsd));
}
