/**
 * Starting values for the date controls (`generic-date-field`, `generic-date-time-field` and
 * `generic-input` of type `date` / `datetime-local`). They are built in the browser's local time,
 * the time those controls show and compare their `min` / `max` against, so a field that starts
 * on "today" shows the same day the person sees on their calendar.
 */

function pad(value: number): string {
  return `${value}`.padStart(2, '0');
}

/** A day as a `yyyy-MM-dd` value (the `date` control format), in local time. */
export function localDateValue(at: Date): string {
  return `${at.getFullYear()}-${pad(at.getMonth() + 1)}-${pad(at.getDate())}`;
}

/** Today as a `yyyy-MM-dd` value (the `date` control format), in local time. */
export function todayDateValue(now: Date = new Date()): string {
  return localDateValue(now);
}

/**
 * The current instant as a `yyyy-MM-ddTHH:mm` value (the `datetime-local` control format), in
 * local time. It is rounded up to the next whole minute, and then to the next multiple of
 * `minuteStep`, so a field whose `min` is "now" does not start already in the past.
 *
 * @param now instant to start from; defaults to the current one
 * @param minuteStep minutes the time control moves by (`minuteStep` of `generic-date-time-field`)
 */
export function nowDateTimeValue(now: Date = new Date(), minuteStep = 1): string {
  const at = new Date(now.getTime());
  at.setSeconds(0, 0);
  if (at.getTime() < now.getTime()) at.setMinutes(at.getMinutes() + 1);
  const step = Math.max(1, Math.floor(minuteStep));
  const remainder = at.getMinutes() % step;
  if (remainder !== 0) at.setMinutes(at.getMinutes() + step - remainder);
  return `${localDateValue(at)}T${pad(at.getHours())}:${pad(at.getMinutes())}`;
}

/**
 * The last minute of today as a `yyyy-MM-ddTHH:mm` value (`yyyy-MM-ddT23:59`), in local time: the
 * end of a date-time range that has to include all of today.
 */
export function endOfTodayDateTimeValue(now: Date = new Date()): string {
  return `${localDateValue(now)}T23:59`;
}
