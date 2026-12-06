import { Pipe, PipeTransform, inject } from '@angular/core';

import { DateInput, NumberInput } from './regional-format';
import { RegionalFormatService } from './regional-format.service';

/*
 * Impure on purpose, like `TPipe` and `RoleLabelPipe`: the text depends on the system
 * settings, which are read from a signal, so OnPush/zoneless views refresh when an ADMIN
 * changes SYS-02..04. A pure pipe would keep the old format until its input changed.
 */

/** Date and time with the SYS-03 pattern: `{{ entry.occurredAt | appDateTime }}`. */
@Pipe({ name: 'appDateTime', standalone: true, pure: false })
export class AppDateTimePipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  transform(value: DateInput): string {
    return this.format.dateTime(value);
  }
}

/**
 * Day with the date part of SYS-03: `{{ course.startsAt | appDate }}`.
 * A date stored as midnight UTC is read with `{{ at | appDate: 'UTC' }}`, so the SYS-02 zone does not
 * move it to the day before.
 */
@Pipe({ name: 'appDate', standalone: true, pure: false })
export class AppDatePipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  /** @param timeZone IANA zone to read the day in instead of SYS-02 (`'UTC'` for a stored day). */
  transform(value: DateInput, timeZone?: string): string {
    return this.format.date(value, timeZone);
  }
}

/** Time in the SYS-02 zone: `{{ notice.sentAt | appTime }}`. */
@Pipe({ name: 'appTime', standalone: true, pure: false })
export class AppTimePipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  transform(value: DateInput): string {
    return this.format.time(value);
  }
}

/** Number with the SYS-04 separators: `{{ total | appNumber: '1.0-2' }}`. */
@Pipe({ name: 'appNumber', standalone: true, pure: false })
export class AppNumberPipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  transform(value: NumberInput, digitsInfo?: string): string {
    return this.format.number(value, digitsInfo);
  }
}

/** Compact number with K/M/B/T suffixes and up to 2 decimals: `{{ total | appCompactNumber }}`. */
@Pipe({ name: 'appCompactNumber', standalone: true, pure: false })
export class AppCompactNumberPipe implements PipeTransform {
  private readonly format = inject(RegionalFormatService);

  transform(value: NumberInput, maxFractionDigits = 2): string {
    return this.format.compactNumber(value, maxFractionDigits);
  }
}
