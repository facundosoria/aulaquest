const ISO_DAY = /^(\d{4})-(\d{2})-(\d{2})/;

function dayFormat(locale: string, timeZone?: string): Intl.DateTimeFormat {
  return new Intl.DateTimeFormat(locale, {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    timeZone,
  });
}

/**
 * A calendar day `yyyy-MM-dd` (a time may follow it) written the way `locale` writes it:
 * `24/10/2026` in `es-AR`, `10/24/2026` in `en`. The day is read from the text and formatted in
 * UTC, never in local time, so a date-only value does not move a day west of UTC.
 * Returns `null` when the text does not start with a valid day.
 */
export function formatIsoDay(value: string | null | undefined, locale: string): string | null {
  const match = ISO_DAY.exec(value ?? '');
  if (!match) return null;
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
  return Number.isNaN(date.getTime()) ? null : dayFormat(locale, 'UTC').format(date);
}

/** An instant as the day it is in the user's time zone, written the way `locale` writes it. */
export function formatInstantDay(value: Date | string | number, locale: string): string | null {
  const date = value instanceof Date ? value : new Date(value);
  return Number.isNaN(date.getTime()) ? null : dayFormat(locale).format(date);
}
