import { Pipe, PipeTransform, inject } from '@angular/core';

import { formatRelativeTime as formatRelativeTimeCore } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';

/**
 * Transforms an ISO date string into a localized relative time description
 * (e.g., "hace 5 minutos", "hace 2 horas", "hace 3 días") using Intl.RelativeTimeFormat.
 */
@Pipe({
  name: 'relativeTime',
})
export class RelativeTimePipe implements PipeTransform {
  private readonly i18n = inject(I18nPort);

  transform(value: string | number | Date | null | undefined): string {
    if (!value) return '';
    return formatRelativeTime(value, new Date(), this.i18n.lang());
  }
}

/**
 * Formats difference between target date and current date into localized relative text.
 * Delegated to core/format/formatRelativeTime to eliminate duplicate relative time implementations
 * and avoid hardcoded language string literals.
 */
export function formatRelativeTime(
  date: Date | string | number | null | undefined,
  now: Date = new Date(),
  lang = 'es',
): string {
  return formatRelativeTimeCore(date, { now, locale: lang });
}
