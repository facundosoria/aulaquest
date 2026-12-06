const ISO_DAY = /^(\d{4})-(\d{2})-(\d{2})$/;

/**
 * Day of a class (`yyyy-MM-dd`) the way a person says it: `sábado 21/11` in `es-AR`,
 * `Saturday 11/21` in `en`. The day is read from the text and formatted in UTC, so a date-only
 * value never moves a day. Returns `null` when the text is not a valid day.
 */
export function attendanceClassDay(classDate: string, locale: string): string | null {
  const match = ISO_DAY.exec(classDate);
  if (!match) return null;
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
  if (Number.isNaN(date.getTime())) return null;
  const weekday = new Intl.DateTimeFormat(locale, { weekday: 'long', timeZone: 'UTC' }).format(
    date,
  );
  const dayMonth = new Intl.DateTimeFormat(locale, {
    day: 'numeric',
    month: 'numeric',
    timeZone: 'UTC',
  }).format(date);
  return `${weekday} ${dayMonth}`;
}
