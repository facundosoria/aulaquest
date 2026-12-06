import type { RegionalFormatService } from '../format/regional-format.service';

/** Name of a country in the given locale, falling back to its ISO code. */
export function countryName(code: string, locale = 'es-AR'): string {
  try {
    return new Intl.DisplayNames([locale], { type: 'region' }).of(code) ?? code;
  } catch {
    return code;
  }
}

/**
 * Current time in an IANA zone, written with the time part of SYS-03 (24 or 12 hours as the
 * system settings say, not as the language does), or `null` when there is no zone or the browser
 * does not know it. The zone is the one of the person, so it is not SYS-02.
 */
export function localTimeIn(
  timeZone: string | null | undefined,
  format: Pick<RegionalFormatService, 'time'>,
  now: number,
): string | null {
  if (!timeZone) return null;
  try {
    // A zone the browser does not know would make `time` fall back to another zone: say nothing.
    new Intl.DateTimeFormat(undefined, { timeZone });
  } catch {
    return null;
  }
  return format.time(now, timeZone);
}
