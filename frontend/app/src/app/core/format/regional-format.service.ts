import { Injectable, computed, inject } from '@angular/core';

import { SystemSettingsService } from '../config/system-settings';
import {
  DateInput,
  FALLBACK_DATE_PATTERN,
  FALLBACK_TIME_PATTERN,
  NumberInput,
  NumberSeparators,
  datePartOf,
  dayKeyOf,
  formatAmount,
  formatCompactAmount,
  formatInstant,
  numberSeparators,
  previousDayKey,
  storedDayOf,
  timePartOf,
  withSeconds,
} from './regional-format';

/**
 * Formats dates and numbers the way the active system settings say (HU19, S3-12):
 * the pattern of SYS-03, the zone of SYS-02 and the locale of SYS-04.
 *
 * Every method reads `SystemSettingsService.settings()`, a signal, so a template or a
 * `computed` that calls it updates by itself when an ADMIN changes a setting. Until the
 * settings arrive it formats with their defaults (`dd/MM/yyyy HH:mm`, Córdoba, es-AR).
 */
@Injectable({ providedIn: 'root' })
export class RegionalFormatService {
  private readonly systemSettings = inject(SystemSettingsService);

  /** Active number locale from system settings (SYS-04). */
  readonly numberLocale = computed(() => this.systemSettings.settings().numberLocale);

  /** Separators (thousand, decimal, csvDelimiter) for the active number locale. */
  readonly separators = computed(() => numberSeparators(this.numberLocale()));

  /** Date and time of an instant with the SYS-03 pattern, e.g. `20/10/2026 14:30`. */
  dateTime(value: DateInput): string {
    const { dateTimeFormat, numberLocale, timeZone } = this.systemSettings.settings();
    return formatInstant(value, dateTimeFormat, numberLocale, timeZone);
  }

  /**
   * Day of an instant with the date part of SYS-03, e.g. `20/10/2026`.
   *
   * @param timeZone IANA zone to read the day in instead of SYS-02 (`'UTC'` for a date stored
   *   as midnight UTC)
   */
  date(value: DateInput, timeZone?: string): string {
    const { dateTimeFormat, numberLocale, timeZone: systemZone } = this.systemSettings.settings();
    // A day stored as midnight UTC is a day, not a moment: the SYS-02 zone must not move it back.
    const stored = timeZone === undefined ? storedDayOf(value) : null;
    return formatInstant(
      stored ?? value,
      datePartOf(dateTimeFormat),
      numberLocale,
      timeZone ?? systemZone,
      FALLBACK_DATE_PATTERN,
    );
  }

  /**
   * Time of an instant with the time part of SYS-03, in the SYS-02 zone, e.g. `14:30`.
   *
   * @param timeZone IANA zone to read the clock in instead of SYS-02 (the zone of another person)
   */
  time(value: DateInput, timeZone?: string): string {
    const { dateTimeFormat, numberLocale, timeZone: systemZone } = this.systemSettings.settings();
    return formatInstant(
      value,
      timePartOf(dateTimeFormat),
      numberLocale,
      timeZone ?? systemZone,
      FALLBACK_TIME_PATTERN,
    );
  }

  /** Time of an instant with seconds, e.g. `14:30:05` (or `02:30:05 PM` if SYS-03 is 12h). */
  timeWithSeconds(value: DateInput): string {
    const { dateTimeFormat, numberLocale, timeZone } = this.systemSettings.settings();
    return formatInstant(
      value,
      withSeconds(timePartOf(dateTimeFormat)),
      numberLocale,
      timeZone,
      withSeconds(FALLBACK_TIME_PATTERN),
    );
  }

  /**
   * Calendar day of an instant in the SYS-02 zone as `yyyy-MM-dd`: a stable key to group or
   * compare days, not text for the screen. `''` for an empty or unreadable value.
   */
  dayKey(value: DateInput): string {
    return dayKeyOf(value, this.systemSettings.settings().timeZone);
  }

  /**
   * Calendar day of a value as `yyyy-MM-dd`: a stored day (`2026-10-20`, or midnight UTC) keeps its
   * own day, and a real instant gives its day in the SYS-02 zone. A key to compare or group days,
   * not text for the screen. `''` for an empty or unreadable value.
   */
  calendarDay(value: DateInput): string {
    return storedDayOf(value) ?? this.dayKey(value);
  }

  /** Key of today in the SYS-02 zone, never the browser's: they differ at night in another zone. */
  todayKey(now: Date = new Date()): string {
    return this.dayKey(now);
  }

  /**
   * Keys of today and of the day before it in the SYS-02 zone. Yesterday is the previous civil day
   * of today's date there, never `now` minus 24 hours, so a daylight saving change cannot skip or
   * repeat a day.
   *
   * @param now instant that counts as "now"
   */
  todayAndYesterdayKeys(now: Date = new Date()): { today: string; yesterday: string } {
    const today = this.dayKey(now);
    return { today, yesterday: previousDayKey(today) };
  }

  /**
   * A number with the SYS-04 separators, e.g. `1.234,5` in es-AR.
   *
   * @param value number to format
   * @param digitsInfo Angular digits info, e.g. `1.0-2`
   */
  number(value: NumberInput, digitsInfo?: string): string {
    return formatAmount(value, this.numberLocale(), digitsInfo);
  }

  /**
   * A compact number with `K`, `M`, `B` or `T` suffix and up to `maxFractionDigits` decimals
   * (default 2) using the SYS-04 separators, e.g. `1,25M` in es-AR.
   */
  compactNumber(value: NumberInput, maxFractionDigits = 2): string {
    return formatCompactAmount(value, this.numberLocale(), maxFractionDigits);
  }

  /** Separators (thousand, decimal, csvDelimiter) for the active number locale. */
  numberSeparators(): NumberSeparators {
    return this.separators();
  }
}
