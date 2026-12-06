import type { RegionalFormatService } from '../../../core/format/regional-format.service';
import { formatAutoRelative } from '../../../core/format/relative-time';
import type { UserNotification } from './models/notification.model';

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
/** Below this, a notice reads as "now" instead of "0 minutes ago". */
const JUST_NOW = 45_000;
/** From this age on, a notice shows its date instead of "n days ago". */
const DATE_FROM = 7 * DAY;

/**
 * What these helpers need from the regional formatter. They are plain functions, so the caller
 * hands it over and every date follows the system settings (SYS-02 zone, SYS-03 pattern).
 */
export type NotificationFormatter = Pick<RegionalFormatService, 'date' | 'dateTime' | 'dayKey'>;

/** Notices of one calendar day, as the history lists them under a day heading. */
export interface NotificationDayGroup {
  /** Calendar day in the SYS-02 zone, `yyyy-MM-dd`. */
  readonly key: string;
  /** Day heading in the active language: "hoy", "ayer" or the date. */
  readonly label: string;
  /** Unread notices of the group. */
  readonly unread: number;
  readonly items: readonly UserNotification[];
}

function capitalize(text: string): string {
  return text.length === 0 ? text : text[0].toLocaleUpperCase() + text.slice(1);
}

function parse(value: string): Date | null {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** Whole calendar days between two `yyyy-MM-dd` keys; civil arithmetic, so daylight saving cannot skew it. */
function daysBetweenKeys(earlier: string, later: string): number {
  const utc = (key: string): number => {
    const [year, month, day] = key.split('-').map(Number);
    return Date.UTC(year, month - 1, day);
  };
  return Math.round((utc(later) - utc(earlier)) / DAY);
}

/** Whole calendar days between two dates, counted in the SYS-02 zone and not in the browser's. */
function calendarDaysBetween(format: NotificationFormatter, earlier: Date, later: Date): number {
  return daysBetweenKeys(format.dayKey(earlier), format.dayKey(later));
}

/**
 * How long ago a notice arrived, as people say it: "Ahora", "Hace 4 min", "Ayer", and the
 * date (SYS-03) once it is a week old. `short` abbreviates the units, for the bell panel.
 * An unreadable date is returned as it came.
 */
export function relativeTime(
  value: string,
  now: Date,
  locale: string,
  format: NotificationFormatter,
  style: 'long' | 'short' = 'long',
): string {
  const date = parse(value);
  if (!date) {
    return value;
  }
  const elapsed = Math.max(0, now.getTime() - date.getTime());
  if (elapsed < JUST_NOW) {
    return capitalize(formatAutoRelative(0, 'second', locale, style));
  }
  if (elapsed < HOUR) {
    return capitalize(
      formatAutoRelative(-Math.max(1, Math.floor(elapsed / MINUTE)), 'minute', locale, style),
    );
  }
  if (elapsed < DAY && calendarDaysBetween(format, date, now) === 0) {
    return capitalize(formatAutoRelative(-Math.floor(elapsed / HOUR), 'hour', locale, style));
  }
  if (elapsed < DATE_FROM) {
    return capitalize(
      formatAutoRelative(
        -Math.max(1, calendarDaysBetween(format, date, now)),
        'day',
        locale,
        style,
      ),
    );
  }
  return format.date(date);
}

/** Full date and time of a notice (SYS-03, SYS-02), for the tooltip of its relative time. */
export function absoluteTime(value: string, format: NotificationFormatter): string {
  const date = parse(value);
  if (!date) {
    return value;
  }
  return format.dateTime(date);
}

/** Heading of a calendar day: "hoy", "ayer", or its date with the SYS-03 pattern. */
export function dayLabel(
  date: Date,
  now: Date,
  locale: string,
  format: NotificationFormatter,
): string {
  const days = calendarDaysBetween(format, date, now);
  if (days === 0 || days === 1) {
    return formatAutoRelative(-days, 'day', locale);
  }
  return format.date(date);
}

/**
 * Splits a page of notices into calendar days, keeping the order the backend sent them in
 * (newest first). A notice with an unreadable date joins the group before it.
 */
export function groupByDay(
  items: readonly UserNotification[],
  now: Date,
  locale: string,
  format: NotificationFormatter,
): NotificationDayGroup[] {
  const groups: { key: string; label: string; items: UserNotification[] }[] = [];
  for (const item of items) {
    const date = parse(item.createdAt);
    const key = date ? format.dayKey(date) : (groups.at(-1)?.key ?? 'unknown');
    let group = groups.at(-1);
    if (group?.key !== key) {
      group = { key, label: date ? dayLabel(date, now, locale, format) : '', items: [] };
      groups.push(group);
    }
    group.items.push(item);
  }
  return groups.map(group => ({
    ...group,
    unread: group.items.filter(item => !item.isRead).length,
  }));
}
