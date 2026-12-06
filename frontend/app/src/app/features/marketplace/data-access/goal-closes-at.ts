import { parseMarketDateTime } from './offer-publication';

const INPUT_DATE_TIME = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/;

const pad = (value: number): string => String(value).padStart(2, '0');

/**
 * Converts the value of a `datetime-local` input (the browser's local time)
 * into a tpi-market date-time: the same instant in UTC, without offset
 * (`2026-10-25T20:00` in Argentina → `2026-10-25T23:00:00`).
 *
 * tpi-market reads a goal's `closes_at` as UTC (see `parseMarketDateTime`),
 * so sending the local time as is would close the goal earlier by the
 * browser's offset. The offset applied is the one of that date, not today's.
 * No `Z` and no milliseconds: the value has the shape tpi-market returns.
 *
 * @returns the UTC date-time, or `undefined` when the value is empty or not a real date
 */
export function toMarketDateTime(localValue: string): string | undefined {
  const match = INPUT_DATE_TIME.exec(localValue);
  if (!match) {
    return undefined;
  }
  const [year, month, day, hours, minutes, seconds = 0] = match
    .slice(1)
    .map(part => (part === undefined ? undefined : Number(part))) as number[];
  if (hours > 23 || minutes > 59 || seconds > 59) {
    return undefined;
  }
  const date = new Date(year, month - 1, day, hours, minutes, seconds);
  // The Date constructor rolls over out-of-range parts (February 30 → March 2).
  if (date.getFullYear() !== year || date.getMonth() !== month - 1 || date.getDate() !== day) {
    return undefined;
  }
  return (
    `${date.getUTCFullYear()}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())}` +
    `T${pad(date.getUTCHours())}:${pad(date.getUTCMinutes())}:${pad(date.getUTCSeconds())}`
  );
}

/**
 * Converts a tpi-market date-time (UTC without offset, or with an explicit
 * offset) into the value of a `datetime-local` input, in the browser's local
 * time and to the minute, which is what the input shows.
 *
 * @returns the input value, or `''` when there is nothing readable
 */
export function toLocalDateTimeInput(marketValue: string | null | undefined): string {
  const date = parseMarketDateTime(marketValue);
  if (!date) {
    return '';
  }
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}`
  );
}
