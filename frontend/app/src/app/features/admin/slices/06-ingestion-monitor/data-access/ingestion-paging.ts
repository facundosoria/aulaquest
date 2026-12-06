import { computed, linkedSignal, Signal, WritableSignal } from '@angular/core';

import { offsetAt } from '../../../../../core/format';
import { IngestionSort } from './ingestion-monitor.model';

/** Longest custom date range the backend accepts (`IngestionMonitorServiceImpl.MAX_PERIOD`). */
export const MAX_INGESTION_RANGE_DAYS = 31;

const DAY_MS = 24 * 60 * 60 * 1000;
const ISO_DAY = /^(\d{4})-(\d{2})-(\d{2})$/;

/** Why a custom date range cannot be queried. */
export type IngestionDateRangeProblem = 'inverted' | 'tooLong';

/** Days since the epoch of a `YYYY-MM-DD` day, or `null` when it is not a real calendar day. */
function dayNumber(day: string): number | null {
  const match = ISO_DAY.exec(day.trim());
  if (!match) {
    return null;
  }
  const [year, month, date] = [Number(match[1]), Number(match[2]), Number(match[3])];
  const time = Date.UTC(year, month - 1, date);
  return new Date(time).toISOString().slice(0, 10) === day.trim() ? time / DAY_MS : null;
}

/** Next calendar day after a valid `YYYY-MM-DD` key. */
function nextDayKey(day: string): string {
  const num = dayNumber(day);
  return num === null ? '' : new Date((num + 1) * DAY_MS).toISOString().slice(0, 10);
}

/**
 * Start of a `YYYY-MM-DD` civil day in the platform time zone (SYS-02) as a UTC ISO instant.
 *
 * @param day calendar day `YYYY-MM-DD`
 * @param timeZone IANA time zone from SYS-02 (e.g. `America/Argentina/Cordoba`)
 */
export function startOfDayInZone(day: string, timeZone: string): string | null {
  const num = dayNumber(day);
  if (num === null) {
    return null;
  }
  const probe = new Date(num * DAY_MS + 12 * 60 * 60 * 1000);
  const offset = offsetAt(probe, timeZone) ?? '-0300';
  const formattedOffset = `${offset.slice(0, 3)}:${offset.slice(3, 5)}`;
  const instant = new Date(`${day.trim()}T00:00:00${formattedOffset}`);
  return Number.isNaN(instant.getTime()) ? null : instant.toISOString();
}

/**
 * Exclusive end of a `YYYY-MM-DD` civil day in the platform time zone (SYS-02): the start of the
 * following civil day.
 */
export function endOfDayExclusiveInZone(day: string, timeZone: string): string | null {
  const next = nextDayKey(day);
  return next === '' ? null : startOfDayInZone(next, timeZone);
}

/**
 * Validates the custom date range (`dateFrom` / `dateTo`) against the backend's 31-day cap and order:
 * - Both set: checks `from <= to` and `end - start + 1 <= 31` days (inclusive civil days, so exclusive
 *   `to` minus `from` is at most 31 days).
 * - Only `dateFrom` set: checks that `from` up to the current `to` instant is valid and at most 31 days.
 */
export function ingestionDateRangeProblem(
  dateFrom: string,
  dateTo: string,
  fallbackTo: string,
  timeZone: string,
): IngestionDateRangeProblem | null {
  const fromText = dateFrom.trim();
  const toText = dateTo.trim();
  if (fromText !== '' && toText !== '') {
    const start = dayNumber(fromText);
    const end = dayNumber(toText);
    if (start === null || end === null) {
      return null;
    }
    if (start > end) {
      return 'inverted';
    }
    return end - start + 1 > MAX_INGESTION_RANGE_DAYS ? 'tooLong' : null;
  }
  if (fromText !== '' && toText === '') {
    const startIso = startOfDayInZone(fromText, timeZone);
    if (startIso === null) {
      return null;
    }
    const startMs = Date.parse(startIso);
    const endMs = Date.parse(fallbackTo);
    if (Number.isNaN(endMs)) {
      return null;
    }
    if (startMs >= endMs) {
      return 'inverted';
    }
    return endMs - startMs > MAX_INGESTION_RANGE_DAYS * DAY_MS ? 'tooLong' : null;
  }
  return null;
}

/**
 * Resolves the effective `[from, to)` window of a list. When the admin picks a valid custom date
 * (`dateFrom` and/or `dateTo`), those civil days in `timeZone` replace the corresponding bound(s).
 * When only `dateTo` is set and the global period is `all` (or starts more than 31 days before `to`),
 * `from` is capped to the start of the `dateTo` day when `from` would otherwise be invalid, or
 * resolved from `dateTo` alone as that single day if `fallbackFrom` is before `to - 31d`.
 */
export function resolveCustomWindow(
  dateFrom: string,
  dateTo: string,
  fallback: IngestionWindow,
  timeZone: string,
): IngestionWindow | null {
  if (ingestionDateRangeProblem(dateFrom, dateTo, fallback.to, timeZone) !== null) {
    return null;
  }
  const fromIso = dateFrom.trim() !== '' ? startOfDayInZone(dateFrom, timeZone) : null;
  const toIso = dateTo.trim() !== '' ? endOfDayExclusiveInZone(dateTo, timeZone) : null;
  if (fromIso === null && toIso === null) {
    return fallback;
  }
  const resolvedTo = toIso ?? fallback.to;
  if (fromIso !== null) {
    return { from: fromIso, to: resolvedTo };
  }
  // Only `dateTo` was chosen: if `fallback.from` is valid and within 31 days of `resolvedTo`, keep it;
  // otherwise start at the beginning of the `dateTo` day so the backend does not reject with 400.
  const fallbackFromMs = Date.parse(fallback.from);
  const resolvedToMs = Date.parse(resolvedTo);
  const validFallbackFrom =
    !Number.isNaN(fallbackFromMs) &&
    !Number.isNaN(resolvedToMs) &&
    fallbackFromMs < resolvedToMs &&
    resolvedToMs - fallbackFromMs <= MAX_INGESTION_RANGE_DAYS * DAY_MS;
  return {
    from: validFallbackFrom ? fallback.from : (startOfDayInZone(dateTo, timeZone) ?? fallback.from),
    to: resolvedTo,
  };
}

/** The sort a header arrow of the kit's table asks for, as the backend reads it. */
export function sortOf(event: { key: string; direction: 'asc' | 'desc' }): IngestionSort {
  return { column: event.key, direction: event.direction === 'asc' ? 'ASC' : 'DESC' };
}

/** The period a list reads: from inclusive, to exclusive, both as ISO instants to the second. */
export interface IngestionWindow {
  from: string;
  to: string;
}

/**
 * The window a list asks for. The first page follows the moving period; a later page keeps the
 * window the first page last used, `to` included, so a row received meanwhile does not shift the
 * offsets and repeat a row. Going back to the first page (a filter or the period changed) follows
 * the period again.
 */
export function stableWindow(
  window: () => IngestionWindow,
  page: () => number,
): WritableSignal<IngestionWindow> {
  return linkedSignal<{ window: IngestionWindow; page: number }, IngestionWindow>({
    source: () => ({ window: window(), page: page() }),
    computation: (current, previous) =>
      current.page === 0 || previous === undefined ? current.window : previous.value,
  });
}

/**
 * The page on screen for the query named by `key`. A reload of the same query, even a failed one,
 * keeps the last page; another query (filters, page or period) never shows the rows of the old one,
 * neither while it loads nor when its request fails.
 */
export function pageOfQuery<T>(
  key: () => string,
  value: () => T | undefined,
): Signal<T | undefined> {
  // `stale` is what the resource held when the query changed: it answered the old query, so it is
  // not shown until a different response arrives.
  const state = linkedSignal<
    { key: string; value: T | undefined },
    { page: T | undefined; stale: T | undefined }
  >({
    source: () => ({ key: key(), value: value() }),
    computation: (current, previous) => {
      if (previous === undefined) {
        return { page: current.value, stale: undefined };
      }
      if (current.key !== previous.source.key) {
        return { page: undefined, stale: current.value };
      }
      if (current.value !== undefined && current.value !== previous.value.stale) {
        return { page: current.value, stale: undefined };
      }
      return previous.value;
    },
  });
  return computed(() => state().page);
}
