import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { HTML_LANG } from '../../../../core/i18n/i18n.models';
import { formatRelativeTime } from '../../../../core/format/relative-time';
import { ProfileDetails } from '../../data-access/profile-details.models';

/** How often the relative dates are recomputed; they never need finer. */
const CLOCK_INTERVAL_MS = 60_000;

/** The two access timestamps of an extended profile. */
type AccessDates = Pick<ProfileDetails, 'lastAccessAt' | 'firstAccessAt'>;

/** One access timestamp: how long ago, plus the exact local date. */
interface AccessMoment {
  relative: string;
  exact: string;
}

/** The date of an access timestamp, or `null` when it is missing or not a date. */
function accessDate(value: string | null): Date | null {
  if (!value) return null;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** Whether the account has any readable access: without one there is nothing to show. */
export function hasAccessActivity(dates: AccessDates): boolean {
  return accessDate(dates.lastAccessAt) !== null || accessDate(dates.firstAccessAt) !== null;
}

/**
 * Read-only last and first access of an account. It has no control of any kind, so it serves the
 * caller's own activity card (which adds its history button around it) and the profile of
 * another account.
 */
@Component({
  selector: 'app-profile-activity-view',
  standalone: true,
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './profile-activity-view.component.html',
  styleUrl: './profile-activity-view.component.css',
})
export class ProfileActivityViewComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly details = input.required<AccessDates>();

  private readonly locale = computed(() => HTML_LANG[this.i18n.lang()]);

  /** Ticks every minute so "2 minutes ago" stays right while the view sits open. */
  private readonly clock = signal(Date.now());

  /** Last and first access; `null` when the user has never signed in. */
  protected readonly activity = computed(() => {
    const { lastAccessAt, firstAccessAt } = this.details();
    const last = this.accessMoment(lastAccessAt);
    const first = this.accessMoment(firstAccessAt);
    return last || first ? { last, first } : null;
  });

  constructor() {
    const clockId = setInterval(() => this.clock.set(Date.now()), CLOCK_INTERVAL_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(clockId));
  }

  private accessMoment(value: string | null): AccessMoment | null {
    const date = accessDate(value);
    if (!date) return null;
    const locale = this.locale();
    return {
      relative: formatRelativeTime(date, { locale, now: this.clock() }),
      exact: this.format.date(date),
    };
  }
}
