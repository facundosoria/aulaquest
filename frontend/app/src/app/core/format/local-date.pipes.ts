import { Pipe, PipeTransform, inject } from '@angular/core';

import { DateInput } from './regional-format';
import { RegionalFormatService } from './regional-format.service';

/*
 * Impure on purpose, like `TPipe`: the text depends on the system settings, which are read from
 * a signal, so OnPush/zoneless views refresh when an ADMIN changes SYS-02..04.
 *
 * These are the same as `appDate` and `appDateTime`: they follow the system settings (SYS-03), not
 * the language. They stay as names so existing templates keep working.
 */

/**
 * Day with the date part of SYS-03: `{{ at | localDay }}` is `24/10/2026`.
 *
 * @deprecated Alias of `appDate`; use `appDate` in new templates.
 */
@Pipe({ name: 'localDay', standalone: true, pure: false })
export class LocalDayPipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  /** @param timeZone IANA zone to read the day in (`'UTC'` for a date stored as midnight UTC). */
  transform(value: DateInput, timeZone?: string): string {
    return this.format.date(value, timeZone);
  }
}

/**
 * Day and time with the SYS-03 pattern: `{{ at | localDateTime }}` is `24/10/2026 15:45`.
 *
 * @deprecated Alias of `appDateTime`; use `appDateTime` in new templates.
 */
@Pipe({ name: 'localDateTime', standalone: true, pure: false })
export class LocalDateTimePipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  transform(value: DateInput): string {
    return this.format.dateTime(value);
  }
}
